package com.tomatolive.identity.application;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.identity.infrastructure.RestaurantRepository;
import com.tomatolive.identity.infrastructure.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only lookups other modules need (restaurants, customer home points). */
@Service
@Transactional(readOnly = true)
public class DirectoryService {

    private final RestaurantRepository restaurants;
    private final UserRepository users;

    public DirectoryService(RestaurantRepository restaurants, UserRepository users) {
        this.restaurants = restaurants;
        this.users = users;
    }

    public Optional<RestaurantInfo> findRestaurant(UUID restaurantId) {
        return restaurants.findById(restaurantId);
    }

    public Optional<GeoPoint> findCustomerHome(UUID customerId) {
        return users.findHome(customerId);
    }
}
