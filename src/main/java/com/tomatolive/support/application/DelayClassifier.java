package com.tomatolive.support.application;

import com.tomatolive.order.domain.OrderStatus;
import com.tomatolive.order.domain.PaymentStatus;
import java.time.Duration;

/** Rules are checked in order; the first match wins. Pure function, unit-tested row by row. */
public final class DelayClassifier {

    static final Duration RESTAURANT_CONFIRM_LIMIT = Duration.ofMinutes(5);
    static final Duration TRANSIT_LIMIT = Duration.ofMinutes(30);
    static final int EXPIRED_OFFERS_LIMIT = 2;

    private DelayClassifier() {}

    public static DelayReason classify(DelayFacts f) {
        OrderStatus s = f.status();
        if (s == OrderStatus.CANCELLED) {
            return DelayReason.CANCELLED;
        }
        if (s == OrderStatus.DELIVERED) {
            return DelayReason.DELIVERED;
        }
        if (s == OrderStatus.PLACED && f.paymentStatus() != PaymentStatus.PAID) {
            return DelayReason.PAYMENT_PENDING;
        }
        if (s == OrderStatus.PLACED && olderThan(f.createdAt(), RESTAURANT_CONFIRM_LIMIT, f)) {
            return DelayReason.RESTAURANT_NOT_CONFIRMED;
        }
        if (s == OrderStatus.ACCEPTED && olderThan(f.acceptedAt(), f.expectedPrep(), f)) {
            return DelayReason.KITCHEN_DELAY;
        }
        if (s == OrderStatus.READY && !f.riderAssigned() && f.expiredOffers() >= EXPIRED_OFFERS_LIMIT) {
            return DelayReason.RIDERS_NOT_RESPONDING;
        }
        if (s == OrderStatus.READY && !f.riderAssigned() && f.onlineRidersNearby() == 0) {
            return DelayReason.NO_RIDER_NEARBY;
        }
        if ((s == OrderStatus.READY || s == OrderStatus.PICKED_UP)
                && f.riderAssigned()
                && Boolean.FALSE.equals(f.riderOnline())) {
            return DelayReason.RIDER_OFFLINE;
        }
        if (s == OrderStatus.PICKED_UP && olderThan(f.pickedUpAt(), TRANSIT_LIMIT, f)) {
            return DelayReason.TRAFFIC_OR_ROUTE_DELAY;
        }
        return DelayReason.ON_TIME;
    }

    private static boolean olderThan(java.time.Instant since, Duration limit, DelayFacts f) {
        return since != null && Duration.between(since, f.now()).compareTo(limit) > 0;
    }
}
