package com.tomatolive.location.application;

import com.tomatolive.common.geo.GeoPoint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Where rider positions live. Implemented with Redis GEO; never one SQL row per ping. */
public interface LocationStore {

    void save(UUID riderId, GeoPoint point, Instant at);

    /** Online riders (pinged within the offline window) inside the radius, nearest first. */
    List<NearbyRider> findNearbyOnline(GeoPoint center, double radiusKm, int limit);

    Optional<RiderPosition> find(UUID riderId);

    long countOnline();
}
