package com.tomatolive.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.tomatolive.location.application.LocationStore;
import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.TestApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class EvalActorsIT extends AbstractIntegrationTest {

    @Autowired
    LocationStore locationStore;

    @Test
    void returnsExactShapeFromTheBrief() {
        TestApi.Response r = api.post("/api/eval/actors", null, Map.of(
                "riders", 3, "restaurants", 2, "customers", 2,
                "near", Map.of("lat", 13.08, "lng", 80.27), "rider_capacity", 3));

        assertThat(r.status()).isEqualTo(200);
        assertThat(fieldNames(r.body())).containsExactlyInAnyOrder("riders", "restaurants", "customers");
        assertThat(r.body().get("riders")).hasSize(3);
        assertThat(r.body().get("restaurants")).hasSize(2);
        assertThat(r.body().get("customers")).hasSize(2);

        JsonNode rider = r.body().get("riders").get(0);
        assertThat(fieldNames(rider)).containsExactlyInAnyOrder("id", "token", "capacity");
        assertThat(rider.get("capacity").asInt()).isEqualTo(3);
        assertThat(fieldNames(r.body().get("restaurants").get(0))).containsExactlyInAnyOrder("id", "token");
        assertThat(fieldNames(r.body().get("customers").get(0))).containsExactlyInAnyOrder("id", "token");
    }

    @Test
    void tokensAuthenticate() {
        var a = actors.create(0, 0, 1, 0, 2);
        TestApi.Response r = api.get("/api/orders/" + UUID.randomUUID(), a.customer(0).token());
        assertThat(r.status()).isEqualTo(404); // authenticated, the order just does not exist
    }

    @Test
    void ridersAreSeededOnline() {
        var a = actors.create(1, 0, 0, 0, 2);
        assertThat(locationStore.find(a.rider(0).id())).hasValueSatisfying(p -> assertThat(p.online()).isTrue());
    }

    @Test
    void invalidCapacity_returns400() {
        TestApi.Response r = api.post("/api/eval/actors", null, Map.of("riders", 1, "rider_capacity", 0));
        assertThat(r.status()).isEqualTo(400);
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
