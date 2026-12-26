package com.tomatolive.dispatch.application;

import com.tomatolive.dispatch.domain.OfferCreated;
import com.tomatolive.dispatch.infrastructure.DispatchAuditRepository;
import com.tomatolive.dispatch.infrastructure.DispatchJobRepository;
import com.tomatolive.dispatch.infrastructure.DispatchJobRow;
import com.tomatolive.dispatch.infrastructure.DispatchOrderRepository;
import com.tomatolive.dispatch.infrastructure.OfferRepository;
import com.tomatolive.dispatch.infrastructure.OrderDispatchView;
import com.tomatolive.dispatch.infrastructure.RiderSlotRepository;
import com.tomatolive.location.application.LocationStore;
import com.tomatolive.location.application.NearbyRider;
import com.tomatolive.order.domain.OrderStatus;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One dispatch step for one job, in one short transaction. Called by the worker pool (a different bean,
 * so the @Transactional proxy applies).
 */
@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);

    private final DispatchJobRepository jobs;
    private final DispatchOrderRepository orders;
    private final OfferRepository offers;
    private final RiderSlotRepository riders;
    private final DispatchAuditRepository audit;
    private final LocationStore locations;
    private final SurgeMonitor surge;
    private final DispatchProperties props;
    private final ApplicationEventPublisher events;

    public DispatchService(
            DispatchJobRepository jobs,
            DispatchOrderRepository orders,
            OfferRepository offers,
            RiderSlotRepository riders,
            DispatchAuditRepository audit,
            LocationStore locations,
            SurgeMonitor surge,
            DispatchProperties props,
            ApplicationEventPublisher events) {
        this.jobs = jobs;
        this.orders = orders;
        this.offers = offers;
        this.riders = riders;
        this.audit = audit;
        this.locations = locations;
        this.surge = surge;
        this.props = props;
        this.events = events;
    }

    /** @return false when no job was due (the worker then sleeps briefly) */
    @Transactional
    public boolean processNextJob() {
        Optional<DispatchJobRow> claimed = jobs.claimNextDue(); // row stays locked until commit
        if (claimed.isEmpty()) {
            return false;
        }
        DispatchJobRow job = claimed.get();
        UUID orderId = job.orderId();

        OrderDispatchView order = orders.find(orderId).orElse(null);
        if (order == null || order.status() != OrderStatus.READY) {
            jobs.markCancelled(orderId);
            return true;
        }
        if (order.riderId() != null) {
            jobs.markAssigned(orderId);
            return true;
        }
        if (offers.hasPendingForOrder(orderId)) { // defensive: never two live offers
            jobs.markOffered(orderId);
            return true;
        }

        double radiusKm = radiusFor(job.attempts());
        Set<UUID> recentlyOffered = offers.riderIdsOfferedSince(orderId, props.reofferAfter());
        List<NearbyRider> candidates =
                locations.findNearbyOnline(order.restaurant(), radiusKm, props.candidateLimit());

        for (NearbyRider candidate : rank(candidates, order)) {
            if (recentlyOffered.contains(candidate.riderId())) {
                continue;
            }
            // Atomic reservation: succeeds only while the rider has a free slot.
            if (riders.tryReserveSlot(candidate.riderId())) {
                UUID offerId = offers.insertPending(orderId, candidate.riderId(), props.offerTtl());
                jobs.markOffered(orderId);
                audit.append(orderId, "OFFERED", candidate.riderId(), "SYSTEM",
                        String.format("offer %s, %.2f km", offerId, candidate.distanceKm()));
                events.publishEvent(new OfferCreated(orderId, offerId, candidate.riderId()));
                log.debug("Order {} offered to rider {} ({} km)", orderId, candidate.riderId(), candidate.distanceKm());
                return true;
            }
        }

        String note = candidates.isEmpty() ? "no online rider within " + radiusKm + " km" : "no free rider available";
        jobs.retryLater(orderId, props.retryDelay(), note);
        return true;
    }

    private double radiusFor(int attempts) {
        DispatchProperties.Surge surgeConfig = props.surge();
        if (!surgeConfig.enabled() || surge.factor() <= surgeConfig.threshold()) {
            return props.radiusKm();
        }
        double widened = props.radiusKm() + 2.5 * (attempts / 3);
        return Math.min(surgeConfig.maxRadiusKm(), widened);
    }

    /** Nearest first; with batching on, riders already waiting at this restaurant go first. */
    private List<NearbyRider> rank(List<NearbyRider> candidates, OrderDispatchView order) {
        if (!props.batching().enabled() || candidates.isEmpty()) {
            return candidates;
        }
        Set<UUID> waitingHere = orders.ridersWaitingAt(order.restaurantId());
        return candidates.stream()
                .sorted(Comparator.comparing((NearbyRider r) -> waitingHere.contains(r.riderId()) ? 0 : 1)
                        .thenComparingDouble(NearbyRider::distanceKm))
                .toList();
    }
}
