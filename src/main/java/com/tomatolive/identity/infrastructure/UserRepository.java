package com.tomatolive.identity.infrastructure;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.common.security.Role;
import java.sql.Types;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, Role role, String name, GeoPoint home) {
        jdbc.sql("""
                        INSERT INTO app_users (id, role, name, home_lat, home_lng)
                        VALUES (:id, :role, :name, :homeLat, :homeLng)
                        """)
                .param("id", id)
                .param("role", role.name())
                .param("name", name)
                .param("homeLat", home == null ? null : home.lat(), Types.DOUBLE)
                .param("homeLng", home == null ? null : home.lng(), Types.DOUBLE)
                .update();
    }

    public Optional<GeoPoint> findHome(UUID userId) {
        return jdbc.sql("SELECT home_lat, home_lng FROM app_users WHERE id = :id AND home_lat IS NOT NULL")
                .param("id", userId)
                .query((rs, n) -> new GeoPoint(rs.getDouble("home_lat"), rs.getDouble("home_lng")))
                .optional();
    }
}
