package com.tomatolive.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.order.domain.OrderStatus;
import com.tomatolive.order.domain.PaymentStatus;
import com.tomatolive.support.application.DelayClassifier;
import com.tomatolive.support.application.DelayFacts;
import com.tomatolive.support.application.DelayReason;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class DelayClassifierTest {

    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");
    private static final Duration PREP = Duration.ofMinutes(15);

    private static DelayFacts facts(
            OrderStatus status, PaymentStatus payment, Duration age, boolean riderAssigned, Boolean riderOnline,
            long expiredOffers, int nearby) {
        Instant since = NOW.minus(age);
        return new DelayFacts(status, payment, since, since, since, riderAssigned, riderOnline, expiredOffers, nearby, PREP, NOW);
    }

    @Test
    void finalStates() {
        assertThat(classify(OrderStatus.CANCELLED, PaymentStatus.PAID, 1, false, null, 0, 5)).isEqualTo(DelayReason.CANCELLED);
        assertThat(classify(OrderStatus.DELIVERED, PaymentStatus.PAID, 1, true, true, 0, 5)).isEqualTo(DelayReason.DELIVERED);
    }

    @Test
    void restaurantSide() {
        assertThat(classify(OrderStatus.PLACED, PaymentStatus.PENDING, 1, false, null, 0, 5))
                .isEqualTo(DelayReason.PAYMENT_PENDING);
        assertThat(classify(OrderStatus.PLACED, PaymentStatus.PAID, 6, false, null, 0, 5))
                .isEqualTo(DelayReason.RESTAURANT_NOT_CONFIRMED);
        assertThat(classify(OrderStatus.PLACED, PaymentStatus.PAID, 2, false, null, 0, 5)).isEqualTo(DelayReason.ON_TIME);
        assertThat(classify(OrderStatus.ACCEPTED, PaymentStatus.PAID, 20, false, null, 0, 5))
                .isEqualTo(DelayReason.KITCHEN_DELAY);
        assertThat(classify(OrderStatus.ACCEPTED, PaymentStatus.PAID, 5, false, null, 0, 5)).isEqualTo(DelayReason.ON_TIME);
    }

    @Test
    void riderSide() {
        assertThat(classify(OrderStatus.READY, PaymentStatus.PAID, 1, false, null, 2, 5))
                .isEqualTo(DelayReason.RIDERS_NOT_RESPONDING);
        assertThat(classify(OrderStatus.READY, PaymentStatus.PAID, 1, false, null, 0, 0))
                .isEqualTo(DelayReason.NO_RIDER_NEARBY);
        assertThat(classify(OrderStatus.READY, PaymentStatus.PAID, 1, true, false, 0, 5))
                .isEqualTo(DelayReason.RIDER_OFFLINE);
        assertThat(classify(OrderStatus.PICKED_UP, PaymentStatus.PAID, 45, true, true, 0, 5))
                .isEqualTo(DelayReason.TRAFFIC_OR_ROUTE_DELAY);
        assertThat(classify(OrderStatus.PICKED_UP, PaymentStatus.PAID, 10, true, true, 0, 5)).isEqualTo(DelayReason.ON_TIME);
    }

    private static DelayReason classify(
            OrderStatus status, PaymentStatus payment, int minutesAgo, boolean assigned, Boolean online,
            long expired, int nearby) {
        return DelayClassifier.classify(facts(status, payment, Duration.ofMinutes(minutesAgo), assigned, online, expired, nearby));
    }
}
