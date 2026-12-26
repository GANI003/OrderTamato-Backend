package com.tomatolive.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.order.domain.OrderStatus;
import com.tomatolive.tracking.application.EtaCalculator;
import com.tomatolive.tracking.application.EtaEstimate;
import com.tomatolive.tracking.application.EtaProperties;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class EtaCalculatorTest {

    private static final GeoPoint RESTAURANT = new GeoPoint(13.0, 80.0);
    private static final GeoPoint DROP = new GeoPoint(13.0 + 5 / 111.32, 80.0); // ~5 km north
    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");

    private final EtaCalculator calc = new EtaCalculator(new EtaProperties(
            20, 1.3, Duration.ofMinutes(15), Duration.ofMinutes(2), Duration.ofMinutes(3), Duration.ofMinutes(5)));

    @Test
    void travelUsesRoadFactorAndAverageSpeed() {
        // 5 km x 1.3 = 6.5 km at 20 km/h = 0.325 h = 1170 s
        EtaEstimate e = calc.estimate(OrderStatus.PICKED_UP, null, RESTAURANT, DROP, RESTAURANT, NOW);
        assertThat(e.seconds()).isBetween(1160L, 1180L);
        assertThat(e.phase()).isEqualTo("TO_CUSTOMER");
    }

    @Test
    void preparingCountsDownFromAcceptance() {
        long justAccepted = calc.estimate(OrderStatus.ACCEPTED, NOW, RESTAURANT, DROP, null, NOW).seconds();
        long tenMinutesLater = calc.estimate(
                OrderStatus.ACCEPTED, NOW, RESTAURANT, DROP, null, NOW.plus(Duration.ofMinutes(10))).seconds();
        assertThat(justAccepted - tenMinutesLater).isEqualTo(600);
    }

    @Test
    void riderGettingCloser_lowersTheEta() {
        GeoPoint far = new GeoPoint(13.0 + 3 / 111.32, 80.0);
        GeoPoint near = new GeoPoint(13.0 + 0.5 / 111.32, 80.0);
        long etaFar = calc.estimate(OrderStatus.READY, NOW, RESTAURANT, DROP, far, NOW).seconds();
        long etaNear = calc.estimate(OrderStatus.READY, NOW, RESTAURANT, DROP, near, NOW).seconds();
        assertThat(etaNear).isLessThan(etaFar);
    }

    @Test
    void finishedOrdersHaveZeroEta() {
        assertThat(calc.estimate(OrderStatus.DELIVERED, NOW, RESTAURANT, DROP, null, NOW).seconds()).isZero();
        assertThat(calc.estimate(OrderStatus.CANCELLED, NOW, RESTAURANT, DROP, null, NOW).seconds()).isZero();
    }

    @Test
    void missingDropPointDoesNotBreak() {
        assertThat(calc.estimate(OrderStatus.PLACED, null, RESTAURANT, null, null, NOW).seconds()).isPositive();
    }
}
