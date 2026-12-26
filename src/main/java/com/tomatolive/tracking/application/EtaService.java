package com.tomatolive.tracking.application;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.identity.application.DirectoryService;
import com.tomatolive.identity.application.RestaurantInfo;
import com.tomatolive.location.application.LocationStore;
import com.tomatolive.location.application.RiderPosition;
import com.tomatolive.order.infrastructure.OrderRow;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class EtaService {

    private final EtaCalculator calculator;
    private final DirectoryService directory;
    private final LocationStore locations;
    private final Clock clock;

    public EtaService(EtaProperties props, DirectoryService directory, LocationStore locations, Clock clock) {
        this.calculator = new EtaCalculator(props);
        this.directory = directory;
        this.locations = locations;
        this.clock = clock;
    }

    public EtaEstimate estimate(OrderRow order) {
        GeoPoint restaurant = directory.findRestaurant(order.restaurantId())
                .map(RestaurantInfo::location)
                .orElse(null);
        GeoPoint rider = order.riderId() == null
                ? null
                : locations.find(order.riderId()).map(RiderPosition::point).orElse(null);
        Instant acceptedAt = order.acceptedAt() == null ? null : order.acceptedAt().toInstant();
        return calculator.estimate(order.status(), acceptedAt, restaurant, order.drop(), rider, clock.instant());
    }
}
