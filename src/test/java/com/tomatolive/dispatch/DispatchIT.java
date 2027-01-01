package com.tomatolive.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.TestActors;
import com.tomatolive.support.TestActors.Actor;
import com.tomatolive.support.TestActors.Actors;
import com.tomatolive.support.TestApi;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/** M4: nearest online rider, 30 s offers (2 s in tests), one winner, capacity, slot release. */
class DispatchIT extends AbstractIntegrationTest {

    /** Riders placed at known distances from the restaurant: rider(0) 2 km, rider(1) 0.3 km, rider(2) 1 km. */
    private Actors scenario(int capacity) {
        double[] c = TestActors.isolatedCenter();
        Actors a = actors.create(3, 1, 3, 1, capacity, c[0], c[1]);
        GeoPoint restaurant = restaurantLocation(a.restaurant(0).id());
        ping(a.rider(0), north(restaurant, 2.0));
        ping(a.rider(1), north(restaurant, 0.3));
        ping(a.rider(2), north(restaurant, 1.0));
        return a;
    }

    @Test
    void readyOrder_isOfferedToTheNearestOnlineRider() {
        Actors a = scenario(2);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));

        JsonNode offer = awaitOffer(a.rider(1), orderId);

        assertThat(offer.has("offer_id")).isTrue();
        assertThat(offerFor(a.rider(0), orderId)).isEmpty();
        assertThat(offerFor(a.rider(2), orderId)).isEmpty();
        assertThat(usedSlots(a.rider(1).id())).isEqualTo(1); // slot reserved at offer time
    }

    @Test
    void ignoredOffer_expires_andMovesToTheNextNearestRider() {
        Actors a = scenario(2);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        awaitOffer(a.rider(1), orderId);

        awaitOffer(a.rider(2), orderId); // after the 2 s test TTL

        assertThat(offerFor(a.rider(1), orderId)).isEmpty();
        assertThat(usedSlots(a.rider(1).id())).isZero(); // slot released by the sweeper
    }

    @Test
    void acceptAfterTimeout_returns409() throws Exception {
        Actors a = scenario(2);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        String offerId = awaitOffer(a.rider(1), orderId).get("offer_id").asText();

        Thread.sleep(2600);
        TestApi.Response late = accept(a.rider(1), offerId);

        assertThat(late.status()).isEqualTo(409);
        assertThat(late.text("code")).isEqualTo("OFFER_EXPIRED");
    }

    @RepeatedTest(5)
    void parallelAcceptsOfTheSameOffer_exactlyOneWins() throws Exception {
        Actors a = scenario(2);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        String offerId = awaitOffer(a.rider(1), orderId).get("offer_id").asText();

        int threads = 10;
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return accept(a.rider(1), offerId).status();
                }));
            }
            go.countDown();
        }
        List<Integer> codes = futures.stream().map(DispatchIT::join).toList();

        assertThat(codes).filteredOn(c -> c == 200).hasSize(1);
        assertThat(codes).filteredOn(c -> c == 409).hasSize(threads - 1);
        assertThat(riderOf(orderId)).isEqualTo(a.rider(1).id());
        assertThat(invariantViolations()).allSatisfy((name, count) -> assertThat(count).as(name).isZero());
    }

    @Test
    void riderCannotAcceptAnotherRidersOffer_returns403() {
        Actors a = scenario(2);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        String offerId = awaitOffer(a.rider(1), orderId).get("offer_id").asText();

        TestApi.Response wrongToken = api.post(
                "/api/riders/" + a.rider(1).id() + "/offers/" + offerId + "/accept", a.rider(0).token(), "{}");
        TestApi.Response otherRidersPath = accept(a.rider(0), offerId);

        assertThat(wrongToken.status()).isEqualTo(403);
        assertThat(otherRidersPath.status()).isEqualTo(403);
    }

    @Test
    void riderIsNeverOfferedMoreThanCapacity() {
        double[] c = TestActors.isolatedCenter();
        Actors a = actors.create(1, 1, 4, 0, 2, c[0], c[1]);
        Actor rider = a.rider(0);
        ping(rider, north(restaurantLocation(a.restaurant(0).id()), 0.5));
        for (int i = 0; i < 4; i++) {
            readyOrder(a.customer(i), a.restaurant(0));
        }

        await().atMost(Duration.ofSeconds(10)).until(() -> offers(rider).size() == 2);

        // offers expire after 2 s in tests, so only upper bounds are stable here
        assertThat(offers(rider).size()).isLessThanOrEqualTo(2);
        assertThat(usedSlots(rider.id())).isLessThanOrEqualTo(2);
        assertThat(invariantViolations()).allSatisfy((name, count) -> assertThat(count).as(name).isZero());
    }

    @Test
    void offlineRider_getsNoOffer() throws Exception {
        double[] c = TestActors.isolatedCenter();
        Actors a = actors.create(1, 1, 1, 0, 2, c[0], c[1]);
        Actor rider = a.rider(0);
        ping(rider, north(restaurantLocation(a.restaurant(0).id()), 0.5));
        redis.opsForZSet().add("rider:seen", rider.id().toString(), Instant.now().minusSeconds(61).toEpochMilli());

        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        Thread.sleep(1500);

        assertThat(offerFor(rider, orderId)).isEmpty();
        assertThat(jobStatus(orderId)).isEqualTo("QUEUED");
    }

    @Test
    void fullDelivery_assignsRider_andReleasesTheSlotAtTheEnd() {
        Actors a = scenario(2);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        Actor rider = a.rider(1);
        String offerId = awaitOffer(rider, orderId).get("offer_id").asText();

        TestApi.Response accepted = accept(rider, offerId);
        assertThat(accepted.status()).isEqualTo(200);
        assertThat(accepted.text("order_id")).isEqualTo(orderId.toString());
        assertThat(riderOf(orderId)).isEqualTo(rider.id());
        assertThat(jobStatus(orderId)).isEqualTo("ASSIGNED");

        expectStatus(changeStatus(rider, orderId, "PICKED_UP"), 200);
        assertThat(usedSlots(rider.id())).isEqualTo(1);
        expectStatus(changeStatus(rider, orderId, "DELIVERED"), 200);
        assertThat(usedSlots(rider.id())).isZero();
        assertThat(api.get("/api/orders/" + orderId, a.customer(0).token()).text("status")).isEqualTo("DELIVERED");
    }

    @Test
    void adminCancelsReadyOrderWithPendingOffer_offerCancelled_andSlotReleased() {
        Actors a = scenario(2);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        String offerId = awaitOffer(a.rider(1), orderId).get("offer_id").asText();

        expectStatus(changeStatus(a.admin(0), orderId, "CANCELLED"), 200);

        assertThat(usedSlots(a.rider(1).id())).isZero();
        assertThat(offerStatus(offerId)).isEqualTo("CANCELLED");
        assertThat(accept(a.rider(1), offerId).status()).isEqualTo(409);
    }

    @Test
    void declinedOffer_goesToTheNextRiderImmediately() {
        Actors a = scenario(2);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        String offerId = awaitOffer(a.rider(1), orderId).get("offer_id").asText();

        expectStatus(api.post("/api/riders/" + a.rider(1).id() + "/offers/" + offerId + "/decline",
                a.rider(1).token(), "{}"), 200);

        awaitOffer(a.rider(2), orderId);
        assertThat(usedSlots(a.rider(1).id())).isZero();
    }

    @RepeatedTest(3)
    void acceptRacingTheSweeperAtExpiry_staysConsistent() throws Exception {
        Actors a = scenario(2);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        String offerId = awaitOffer(a.rider(1), orderId).get("offer_id").asText();
        OffsetDateTime expiresAt = jdbc.sql("SELECT expires_at FROM offers WHERE id = :id")
                .param("id", UUID.fromString(offerId))
                .query(OffsetDateTime.class)
                .single();
        long waitMs = Duration.between(Instant.now(), expiresAt.toInstant()).toMillis() - 20;
        if (waitMs > 0) {
            Thread.sleep(waitMs);
        }

        int code = accept(a.rider(1), offerId).status();
        Thread.sleep(600);

        String status = offerStatus(offerId);
        if (code == 200) {
            assertThat(status).isEqualTo("ACCEPTED");
            assertThat(riderOf(orderId)).isEqualTo(a.rider(1).id());
        } else {
            assertThat(code).isEqualTo(409);
            assertThat(status).isEqualTo("EXPIRED");
        }
        assertThat(invariantViolations()).allSatisfy((name, count) -> assertThat(count).as(name).isZero());
    }

    @Test
    void offersEndpoint_isPrivateToTheRider() {
        Actors a = scenario(2);
        assertThat(api.get("/api/riders/" + a.rider(1).id() + "/offers", a.rider(0).token()).status())
                .isEqualTo(403);
        assertThat(api.get("/api/riders/" + a.rider(1).id() + "/offers", a.admin(0).token()).status())
                .isEqualTo(200);
    }

    private UUID riderOf(UUID orderId) {
        return jdbc.sql("SELECT rider_id FROM orders WHERE id = :id").param("id", orderId).query(UUID.class).single();
    }

    private String jobStatus(UUID orderId) {
        return jdbc.sql("SELECT status FROM dispatch_jobs WHERE order_id = :id")
                .param("id", orderId)
                .query(String.class)
                .single();
    }

    private String offerStatus(String offerId) {
        return jdbc.sql("SELECT status FROM offers WHERE id = :id")
                .param("id", UUID.fromString(offerId))
                .query(String.class)
                .single();
    }

    private static <T> T join(Future<T> future) {
        try {
            return future.get();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
