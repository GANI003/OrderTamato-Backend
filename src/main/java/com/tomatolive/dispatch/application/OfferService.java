package com.tomatolive.dispatch.application;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.dispatch.domain.OfferStatus;
import com.tomatolive.dispatch.domain.RiderAssigned;
import com.tomatolive.dispatch.infrastructure.DispatchAuditRepository;
import com.tomatolive.dispatch.infrastructure.DispatchJobRepository;
import com.tomatolive.dispatch.infrastructure.DispatchOrderRepository;
import com.tomatolive.dispatch.infrastructure.OfferRef;
import com.tomatolive.dispatch.infrastructure.OfferRepository;
import com.tomatolive.dispatch.infrastructure.PendingOffer;
import com.tomatolive.dispatch.infrastructure.RiderSlotRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OfferService {

    private static final Logger log = LoggerFactory.getLogger(OfferService.class);

    private final OfferRepository offers;
    private final DispatchJobRepository jobs;
    private final DispatchOrderRepository orders;
    private final RiderSlotRepository riders;
    private final DispatchAuditRepository audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public OfferService(
            OfferRepository offers,
            DispatchJobRepository jobs,
            DispatchOrderRepository orders,
            RiderSlotRepository riders,
            DispatchAuditRepository audit,
            ApplicationEventPublisher events,
            Clock clock) {
        this.offers = offers;
        this.jobs = jobs;
        this.orders = orders;
        this.riders = riders;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<PendingOffer> pendingFor(UUID riderId) {
        return offers.findPendingForRider(riderId);
    }

    /**
     * Exactly one winner per order:
     * 1. lock the order's dispatch job (serialises accept / expiry / cancel for this order)
     * 2. re-read the offer under lock
     * 3. conditional updates: offer PENDING and not expired -> ACCEPTED; order unassigned -> this rider
     * Any failure throws, and the whole transaction rolls back.
     */
    @Transactional
    public AcceptResult accept(UUID riderId, UUID offerId) {
        OfferRef ref = offers.findRef(offerId)
                .orElseThrow(() -> new ApiException(ErrorCode.OFFER_NOT_FOUND, "Offer not found"));
        if (!ref.riderId().equals(riderId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "This offer belongs to another rider");
        }

        jobs.lockForOrder(ref.orderId());
        OfferStatus status = offers.lockStatus(offerId)
                .orElseThrow(() -> new ApiException(ErrorCode.OFFER_NOT_FOUND, "Offer not found"));
        switch (status) {
            case PENDING -> {
                // continue below
            }
            case ACCEPTED -> throw new ApiException(ErrorCode.OFFER_ALREADY_ACCEPTED, "Offer was already accepted");
            case EXPIRED -> throw new ApiException(ErrorCode.OFFER_EXPIRED, "Offer expired");
            default -> throw new ApiException(ErrorCode.OFFER_NOT_PENDING, "Offer is " + status);
        }

        if (offers.markAcceptedIfNotExpired(offerId) == 0) {
            // Late accept: the sweeper will mark it EXPIRED, release the slot and re-offer the order.
            throw new ApiException(ErrorCode.OFFER_EXPIRED, "Offer expired");
        }
        if (orders.assignRiderIfUnassigned(ref.orderId(), riderId) == 0) {
            throw new ApiException(ErrorCode.ORDER_NOT_AVAILABLE, "Order is no longer available");
        }
        jobs.markAssigned(ref.orderId());
        audit.append(ref.orderId(), "RIDER_ASSIGNED", riderId, "RIDER", "offer " + offerId);
        events.publishEvent(new RiderAssigned(ref.orderId(), riderId, clock.instant()));
        log.info("Rider {} accepted order {}", riderId, ref.orderId());
        return new AcceptResult(offerId, ref.orderId(), riderId);
    }

    @Transactional
    public void decline(UUID riderId, UUID offerId) {
        OfferRef ref = offers.findRef(offerId)
                .orElseThrow(() -> new ApiException(ErrorCode.OFFER_NOT_FOUND, "Offer not found"));
        if (!ref.riderId().equals(riderId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "This offer belongs to another rider");
        }
        jobs.lockForOrder(ref.orderId());
        if (offers.markDeclinedIfPending(offerId) == 0) {
            throw new ApiException(ErrorCode.OFFER_NOT_PENDING, "Offer is no longer pending");
        }
        riders.releaseSlot(riderId);
        jobs.requeueNow(ref.orderId());
        audit.append(ref.orderId(), "OFFER_DECLINED", riderId, "RIDER", "offer " + offerId);
    }

    public record AcceptResult(UUID offerId, UUID orderId, UUID riderId) {}
}
