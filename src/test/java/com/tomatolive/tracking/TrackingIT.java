package com.tomatolive.tracking;

import static com.tomatolive.support.SseTestClient.type;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.SseTestClient;
import com.tomatolive.support.TestActors;
import com.tomatolive.support.TestActors.Actor;
import com.tomatolive.support.TestActors.Actors;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** M5: events arrive without refreshing, and the ETA changes as the rider moves. */
class TrackingIT extends AbstractIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(8);

    @Test
    void snapshotThenStatusEvents() throws Exception {
        Actors a = actors.create(0, 1, 1, 0, 2);
        UUID orderId = placeOrder(a.customer(0), a.restaurant(0));

        try (SseTestClient sse = new SseTestClient(trackUrl(orderId), a.customer(0).token())) {
            JsonNode snapshot = sse.next(type("snapshot"), WAIT).orElseThrow();
            assertThat(snapshot.get("status").asText()).isEqualTo("PLACED");
            assertThat(snapshot.get("eta_seconds").asLong()).isPositive();

            pay(orderId, "250");
            changeStatus(a.restaurant(0), orderId, "ACCEPTED");

            JsonNode status = sse.next(type("status"), WAIT).orElseThrow();
            assertThat(status.get("status").asText()).isEqualTo("ACCEPTED");
        }
    }

    @Test
    void riderMovement_sendsLocationEvents_andEtaDecreases() throws Exception {
        double[] c = TestActors.isolatedCenter();
        Actors a = actors.create(1, 1, 1, 0, 2, c[0], c[1]);
        Actor rider = a.rider(0);
        GeoPoint restaurant = restaurantLocation(a.restaurant(0).id());
        ping(rider, north(restaurant, 3.0));
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        expectStatus(accept(rider, awaitOffer(rider, orderId).get("offer_id").asText()), 200);

        try (SseTestClient sse = new SseTestClient(trackUrl(orderId), a.customer(0).token())) {
            sse.next(type("snapshot"), WAIT).orElseThrow();

            ping(rider, north(restaurant, 2.5));
            JsonNode location = sse.next(type("location"), WAIT).orElseThrow();
            assertThat(location.get("lat").asDouble()).isCloseTo(north(restaurant, 2.5).lat(), org.assertj.core.data.Offset.offset(1e-4));
            long etaFar = sse.next(type("eta"), WAIT).orElseThrow().get("eta_seconds").asLong();

            ping(rider, north(restaurant, 0.5));
            long etaNear = sse.next(type("eta"), WAIT).orElseThrow().get("eta_seconds").asLong();

            assertThat(etaNear).isLessThan(etaFar);
        }
    }

    @Test
    void deliveredOrder_sendsFinalStatus() throws Exception {
        double[] c = TestActors.isolatedCenter();
        Actors a = actors.create(1, 1, 1, 0, 2, c[0], c[1]);
        Actor rider = a.rider(0);
        ping(rider, north(restaurantLocation(a.restaurant(0).id()), 0.5));
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        expectStatus(accept(rider, awaitOffer(rider, orderId).get("offer_id").asText()), 200);
        expectStatus(changeStatus(rider, orderId, "PICKED_UP"), 200);

        try (SseTestClient sse = new SseTestClient(trackUrl(orderId), a.customer(0).token())) {
            sse.next(type("snapshot"), WAIT).orElseThrow();
            expectStatus(changeStatus(rider, orderId, "DELIVERED"), 200);
            JsonNode last = sse.next(type("status"), WAIT).orElseThrow();
            assertThat(last.get("status").asText()).isEqualTo("DELIVERED");
        }
    }

    @Test
    void otherCustomerCannotTrack_returns403() {
        Actors a = actors.create(0, 1, 2, 0, 2);
        UUID orderId = placeOrder(a.customer(0), a.restaurant(0));
        assertThat(api.get("/api/orders/" + orderId + "/track", a.customer(1).token()).status()).isEqualTo(403);
    }

    @Test
    void tokenInQueryParameter_isAccepted() throws Exception {
        Actors a = actors.create(0, 1, 1, 0, 2);
        UUID orderId = placeOrder(a.customer(0), a.restaurant(0));
        String url = trackUrl(orderId) + "?access_token=" + a.customer(0).token();
        try (SseTestClient sse = new SseTestClient(url, null)) {
            assertThat(sse.next(type("snapshot"), WAIT)).isPresent();
        }
    }

    private String trackUrl(UUID orderId) {
        return "http://localhost:" + port + "/api/orders/" + orderId + "/track";
    }
}
