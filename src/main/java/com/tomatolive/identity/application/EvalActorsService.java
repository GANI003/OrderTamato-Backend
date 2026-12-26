package com.tomatolive.identity.application;

import com.tomatolive.common.geo.Geo;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.common.security.Role;
import com.tomatolive.common.security.TokenService;
import com.tomatolive.identity.api.EvalActorsRequest;
import com.tomatolive.identity.api.EvalActorsResponse;
import com.tomatolive.identity.api.EvalActorsResponse.Actor;
import com.tomatolive.identity.api.EvalActorsResponse.RiderActor;
import com.tomatolive.identity.infrastructure.RestaurantRepository;
import com.tomatolive.identity.infrastructure.RiderRepository;
import com.tomatolive.identity.infrastructure.UserRepository;
import com.tomatolive.location.application.LocationService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "app.eval.enabled", havingValue = "true")
public class EvalActorsService {

    private static final int DEFAULT_CAPACITY = 2;
    private static final double RIDER_SPREAD_KM = 1.5;
    private static final double RESTAURANT_SPREAD_KM = 1.5;
    private static final double CUSTOMER_SPREAD_KM = 3.0;

    private final UserRepository users;
    private final RestaurantRepository restaurants;
    private final RiderRepository riders;
    private final TokenService tokens;
    private final LocationService locations;

    public EvalActorsService(
            UserRepository users,
            RestaurantRepository restaurants,
            RiderRepository riders,
            TokenService tokens,
            LocationService locations) {
        this.users = users;
        this.restaurants = restaurants;
        this.riders = riders;
        this.tokens = tokens;
        this.locations = locations;
    }

    @Transactional
    public EvalActorsResponse create(EvalActorsRequest request) {
        GeoPoint near = request.near() != null ? request.near() : new GeoPoint(0.0, 0.0);
        int capacity = request.riderCapacity() != null ? request.riderCapacity() : DEFAULT_CAPACITY;

        List<RiderActor> riderActors = new ArrayList<>();
        Map<UUID, GeoPoint> riderStartPositions = new LinkedHashMap<>();
        for (int i = 0; i < count(request.riders()); i++) {
            UUID id = UUID.randomUUID();
            users.insert(id, Role.RIDER, "rider-" + shortId(id), null);
            riders.insert(id, capacity);
            riderActors.add(new RiderActor(id, tokens.issue(id, Role.RIDER), capacity));
            riderStartPositions.put(id, Geo.jitter(near, RIDER_SPREAD_KM));
        }

        List<Actor> restaurantActors = new ArrayList<>();
        for (int i = 0; i < count(request.restaurants()); i++) {
            UUID id = UUID.randomUUID();
            String name = "restaurant-" + shortId(id);
            users.insert(id, Role.RESTAURANT, name, null);
            restaurants.insert(id, name, Geo.jitter(near, RESTAURANT_SPREAD_KM));
            restaurantActors.add(new Actor(id, tokens.issue(id, Role.RESTAURANT)));
        }

        List<Actor> customerActors = new ArrayList<>();
        for (int i = 0; i < count(request.customers()); i++) {
            UUID id = UUID.randomUUID();
            users.insert(id, Role.CUSTOMER, "customer-" + shortId(id), Geo.jitter(near, CUSTOMER_SPREAD_KM));
            customerActors.add(new Actor(id, tokens.issue(id, Role.CUSTOMER)));
        }

        List<Actor> adminActors = new ArrayList<>();
        for (int i = 0; i < count(request.admins()); i++) {
            UUID id = UUID.randomUUID();
            users.insert(id, Role.ADMIN, "admin-" + shortId(id), null);
            adminActors.add(new Actor(id, tokens.issue(id, Role.ADMIN)));
        }

        // Seed a first position so new riders are online (for 60 s) even before their first ping.
        // Redis is not part of the DB transaction; a stray entry for a rolled-back rider is harmless.
        riderStartPositions.forEach(locations::record);

        return new EvalActorsResponse(riderActors, restaurantActors, customerActors, adminActors);
    }

    private static int count(Integer value) {
        return value == null ? 0 : value;
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }
}
