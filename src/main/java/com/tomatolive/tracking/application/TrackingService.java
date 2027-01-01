package com.tomatolive.tracking.application;

import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.dispatch.domain.RiderAssigned;
import com.tomatolive.location.application.RiderLocationUpdated;
import com.tomatolive.order.application.OrderAccessPolicy;
import com.tomatolive.order.application.OrderQueryService;
import com.tomatolive.order.domain.OrderStatusChanged;
import com.tomatolive.order.infrastructure.OrderRow;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Turns domain events into SSE messages. Status and assignment events are handled AFTER_COMMIT
 * (clients never see a rolled-back change). Work runs on virtual threads so a slow client never
 * slows down the request that changed the order.
 */
@Service
public class TrackingService {

    private static final Logger log = LoggerFactory.getLogger(TrackingService.class);

    private final TrackingHub hub;
    private final OrderQueryService orders;
    private final OrderAccessPolicy access;
    private final EtaService eta;
    private final Clock clock;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public TrackingService(
            TrackingHub hub, OrderQueryService orders, OrderAccessPolicy access, EtaService eta, Clock clock) {
        this.hub = hub;
        this.orders = orders;
        this.access = access;
        this.eta = eta;
        this.clock = clock;
    }

    public SseEmitter subscribe(CurrentUser user, UUID orderId) {
        OrderRow order = orders.require(orderId);
        access.checkCanView(user, order);
        SseEmitter emitter = hub.subscribe(orderId, event("snapshot", order));
        if (order.status().isTerminal()) {
            emitter.complete();
        }
        return emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onStatusChanged(OrderStatusChanged change) {
        if (hub.hasSubscribers(change.orderId())) {
            executor.execute(() -> pushStatus(change.orderId(), "status"));
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRiderAssigned(RiderAssigned assigned) {
        if (hub.hasSubscribers(assigned.orderId())) {
            executor.execute(() -> pushStatus(assigned.orderId(), "rider_assigned"));
        }
    }

    @EventListener
    public void onRiderMoved(RiderLocationUpdated moved) {
        if (!hub.hasAnySubscribers()) {
            return; // nobody watching: no extra work per ping
        }
        executor.execute(() -> {
            for (UUID orderId : orders.activeOrderIdsForRider(moved.riderId())) {
                if (!hub.hasSubscribers(orderId)) {
                    continue;
                }
                hub.publish(orderId, new TrackingEvent(
                        "location", orderId, null, moved.riderId(), moved.point().lat(), moved.point().lng(),
                        null, null, moved.at()));
                orders.find(orderId).ifPresent(order -> hub.publish(orderId, event("eta", order)));
            }
        });
    }

    private void pushStatus(UUID orderId, String type) {
        try {
            orders.find(orderId).ifPresent(order -> {
                hub.publish(orderId, event(type, order));
                if (order.status().isTerminal()) {
                    hub.complete(orderId);
                } else {
                    hub.publish(orderId, event("eta", order));
                }
            });
        } catch (RuntimeException e) {
            log.warn("Could not push tracking update for order {}: {}", orderId, e.getMessage());
        }
    }

    private TrackingEvent event(String type, OrderRow order) {
        EtaEstimate estimate = eta.estimate(order);
        return new TrackingEvent(
                type, order.id(), order.status().name(), order.riderId(), null, null,
                estimate.seconds(), estimate.phase(), clock.instant());
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
