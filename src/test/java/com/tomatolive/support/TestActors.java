package com.tomatolive.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Creates fresh actors through the real eval endpoint, so every test is isolated without cleaning the DB. */
public final class TestActors {

    public static final double CENTER_LAT = 13.0827; // Chennai
    public static final double CENTER_LNG = 80.2707;

    private final TestApi api;

    public TestActors(TestApi api) {
        this.api = api;
    }

    public Actors create(int riders, int restaurants, int customers, int admins, int riderCapacity) {
        return create(riders, restaurants, customers, admins, riderCapacity, CENTER_LAT, CENTER_LNG);
    }

    /** A random spot on the map, so riders created by other tests can never be "nearest". */
    public static double[] isolatedCenter() {
        java.util.concurrent.ThreadLocalRandom r = java.util.concurrent.ThreadLocalRandom.current();
        return new double[] {r.nextDouble(-55, 55), r.nextDouble(-170, 170)};
    }

    public Actors create(
            int riders, int restaurants, int customers, int admins, int riderCapacity, double lat, double lng) {
        Map<String, Object> body = new HashMap<>();
        body.put("riders", riders);
        body.put("restaurants", restaurants);
        body.put("customers", customers);
        body.put("admins", admins);
        body.put("near", Map.of("lat", lat, "lng", lng));
        body.put("rider_capacity", riderCapacity);
        TestApi.Response response = api.post("/api/eval/actors", null, body);
        assertThat(response.status()).as("eval actors: %s", response.body()).isEqualTo(200);
        return new Actors(
                list(response.body().get("riders")),
                list(response.body().get("restaurants")),
                list(response.body().get("customers")),
                list(response.body().get("admins")));
    }

    private static List<Actor> list(JsonNode array) {
        List<Actor> actors = new ArrayList<>();
        if (array != null) {
            array.forEach(n -> actors.add(new Actor(UUID.fromString(n.get("id").asText()), n.get("token").asText())));
        }
        return actors;
    }

    public record Actor(UUID id, String token) {}

    public record Actors(List<Actor> riders, List<Actor> restaurants, List<Actor> customers, List<Actor> admins) {

        public Actor rider(int i) {
            return riders.get(i);
        }

        public Actor restaurant(int i) {
            return restaurants.get(i);
        }

        public Actor customer(int i) {
            return customers.get(i);
        }

        public Actor admin(int i) {
            return admins.get(i);
        }
    }
}
