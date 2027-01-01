package com.tomatolive.location.application;

import com.tomatolive.common.geo.GeoPoint;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
public class LocationService {

    private final LocationStore store;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public LocationService(LocationStore store, ApplicationEventPublisher events, Clock clock) {
        this.store = store;
        this.events = events;
        this.clock = clock;
    }

    public Instant record(UUID riderId, GeoPoint point) {
        Instant at = clock.instant();
        store.save(riderId, point, at);
        events.publishEvent(new RiderLocationUpdated(riderId, point, at));
        return at;
    }
}
