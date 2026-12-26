package com.tomatolive.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.tomatolive.common.geo.Geo;
import com.tomatolive.common.geo.GeoPoint;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

class GeoTest {

    @Test
    void oneDegreeOfLatitudeIsAbout111Km() {
        double km = Geo.haversineKm(new GeoPoint(13.0, 80.0), new GeoPoint(14.0, 80.0));
        assertThat(km).isCloseTo(111.2, within(0.5));
    }

    @Test
    void samePointIsZero() {
        GeoPoint p = new GeoPoint(13.08, 80.27);
        assertThat(Geo.haversineKm(p, p)).isZero();
    }

    @RepeatedTest(50)
    void jitterStaysWithinRadius() {
        GeoPoint center = new GeoPoint(13.0827, 80.2707);
        assertThat(Geo.haversineKm(center, Geo.jitter(center, 1.5))).isLessThanOrEqualTo(1.52);
    }
}
