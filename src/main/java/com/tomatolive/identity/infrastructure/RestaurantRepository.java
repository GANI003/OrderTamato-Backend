package com.tomatolive.identity.infrastructure;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.identity.application.RestaurantInfo;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RestaurantRepository {

    private final JdbcClient jdbc;

    public RestaurantRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, String name, GeoPoint location) {
        jdbc.sql("INSERT INTO restaurants (id, name, lat, lng) VALUES (:id, :name, :lat, :lng)")
                .param("id", id)
                .param("name", name)
                .param("lat", location.lat())
                .param("lng", location.lng())
                .update();
    }

    public Optional<RestaurantInfo> findById(UUID id) {
        return jdbc.sql("SELECT id, name, lat, lng FROM restaurants WHERE id = :id")
                .param("id", id)
                .query((rs, n) -> new RestaurantInfo(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        new GeoPoint(rs.getDouble("lat"), rs.getDouble("lng"))))
                .optional();
    }
}
