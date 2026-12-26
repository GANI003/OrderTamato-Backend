package com.tomatolive.location;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.location.application.LocationStore;
import com.tomatolive.location.application.NearbyRider;
import com.tomatolive.location.application.RiderPosition;
import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.TestActors.Actors;
import com.tomatolive.support.TestApi;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Point;

/** M3: pings go to Redis GEO (longitude first), nearest query, 60 s offline rule. */
class LocationIT extends AbstractIntegrationTest {

    @Autowired
    LocationStore store;

    @Test
    void ping_isStoredLongitudeFirst() {
        Actors a = actors.create(1, 0, 0, 0, 2);
        UUID riderId = a.rider(0).id();

        TestApi.Response r = api.post(
                "/api/riders/" + riderId + "/location", a.rider(0).token(), Map.of("lat", 13.0827, "lng", 80.2707));

        assertThat(r.status()).isEqualTo(200);
        Point p = redis.opsForGeo().position("rider:geo", riderId.toString()).get(0);
        assertThat(p.getX()).isCloseTo(80.2707, org.assertj.core.data.Offset.offset(1e-4)); // x = longitude
        assertThat(p.getY()).isCloseTo(13.0827, org.assertj.core.data.Offset.offset(1e-4)); // y = latitude
    }

    @Test
    void nearestQuery_returnsOnlineRidersNearestFirst_withinRadius() {
        GeoPoint center = new GeoPoint(40.4168, -3.7038); // far away from other tests' riders
        UUID far = UUID.randomUUID();
        UUID near = UUID.randomUUID();
        UUID middle = UUID.randomUUID();
        UUID outside = UUID.randomUUID();
        Instant now = Instant.now();
        store.save(far, new GeoPoint(40.4168 + 0.027, -3.7038), now); // ~3 km
        store.save(near, new GeoPoint(40.4168 + 0.009, -3.7038), now); // ~1 km
        store.save(middle, new GeoPoint(40.4168 + 0.018, -3.7038), now); // ~2 km
        store.save(outside, new GeoPoint(40.4168 + 0.054, -3.7038), now); // ~6 km

        List<UUID> found = store.findNearbyOnline(center, 5, 50).stream()
                .map(NearbyRider::riderId)
                .filter(Set.of(far, near, middle, outside)::contains)
                .toList();

        assertThat(found).containsExactly(near, middle, far);
    }

    @Test
    void riderSilentFor61Seconds_isOffline_andNotReturned() {
        GeoPoint center = new GeoPoint(-33.8688, 151.2093);
        UUID quiet = UUID.randomUUID();
        store.save(quiet, center, Instant.now());
        redis.opsForZSet().add("rider:seen", quiet.toString(), Instant.now().minusSeconds(61).toEpochMilli());

        assertThat(store.findNearbyOnline(center, 5, 50)).extracting(NearbyRider::riderId).doesNotContain(quiet);
        // the cleanup job may already have removed it; either way it must not be online
        assertThat(store.find(quiet).filter(RiderPosition::online)).isEmpty();
    }

    @Test
    void pingsDoNotWriteToTheDatabase() {
        Actors a = actors.create(1, 0, 0, 0, 2);
        long rowsBefore = totalRows();
        for (int i = 0; i < 50; i++) {
            api.post("/api/riders/" + a.rider(0).id() + "/location", a.rider(0).token(), Map.of("lat", 13.08, "lng", 80.27));
        }
        assertThat(totalRows()).isEqualTo(rowsBefore);
    }

    private long totalRows() {
        return jdbc.sql("""
                        SELECT (SELECT count(*) FROM app_users) + (SELECT count(*) FROM riders)
                             + (SELECT count(*) FROM orders) + (SELECT count(*) FROM order_events)
                        """)
                .query(Long.class)
                .single();
    }
}
