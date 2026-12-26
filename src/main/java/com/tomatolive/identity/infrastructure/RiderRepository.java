package com.tomatolive.identity.infrastructure;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RiderRepository {

    private final JdbcClient jdbc;

    public RiderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, int capacity) {
        jdbc.sql("INSERT INTO riders (id, capacity, used_slots) VALUES (:id, :capacity, 0)")
                .param("id", id)
                .param("capacity", capacity)
                .update();
    }
}
