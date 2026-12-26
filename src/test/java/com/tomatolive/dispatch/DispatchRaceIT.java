package com.tomatolive.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.tomatolive.common.geo.Geo;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.TestActors;
import com.tomatolive.support.TestActors.Actor;
import com.tomatolive.support.TestActors.Actors;
import com.tomatolive.support.TestApi;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * The scoring scenario: 100 riders (capacity 2), 300 orders made READY concurrently, riders accepting
 * in parallel and delivering to free slots. Zero double assignment, zero capacity violations.
 */
class DispatchRaceIT extends AbstractIntegrationTest {

    private static final int RIDERS = Integer.getInteger("race.riders", 100);
    private static final int ORDERS = Integer.getInteger("race.orders", 300);

    @Test
    void manyOrdersManyRiders_zeroDoubleAssignment() throws Exception {
        double[] c = TestActors.isolatedCenter();
        Actors a = actors.create(RIDERS, 20, ORDERS, 0, 2, c[0], c[1]);
        GeoPoint center = new GeoPoint(c[0], c[1]);

        Map<UUID, UUID> winnerByOrder = new ConcurrentHashMap<>();
        AtomicInteger doubleWins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        AtomicBoolean running = new AtomicBoolean(true);

        try (ExecutorService riders = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Actor rider : a.riders()) {
                riders.submit(() -> riderLoop(rider, center, running, winnerByOrder, doubleWins, conflicts));
            }

            List<Future<?>> creations = new ArrayList<>();
            try (ExecutorService creators = Executors.newFixedThreadPool(30)) {
                for (int i = 0; i < ORDERS; i++) {
                    Actor customer = a.customer(i);
                    Actor restaurant = a.restaurant(i % a.restaurants().size());
                    creations.add(creators.submit(() -> readyOrder(customer, restaurant)));
                }
            }
            for (Future<?> f : creations) {
                f.get();
            }

            List<UUID> restaurantIds = a.restaurants().stream().map(Actor::id).toList();
            await().atMost(Duration.ofMinutes(3)).pollInterval(Duration.ofSeconds(1))
                    .until(() -> delivered(restaurantIds) == ORDERS);
            running.set(false);
        }

        assertThat(doubleWins.get()).as("two riders won the same order").isZero();
        assertThat(winnerByOrder).hasSize(ORDERS);
        assertThat(invariantViolations()).allSatisfy((name, count) -> assertThat(count).as(name).isZero());
        System.out.printf("Race finished: %d orders, %d riders, %d accept conflicts (409)%n",
                ORDERS, RIDERS, conflicts.get());
    }

    private void riderLoop(
            Actor rider,
            GeoPoint center,
            AtomicBoolean running,
            Map<UUID, UUID> winnerByOrder,
            AtomicInteger doubleWins,
            AtomicInteger conflicts) {
        GeoPoint position = Geo.jitter(center, 1.0);
        long lastPing = 0;
        while (running.get()) {
            try {
                if (System.currentTimeMillis() - lastPing > 5000) {
                    ping(rider, position);
                    lastPing = System.currentTimeMillis();
                }
                for (JsonNode offer : offers(rider)) {
                    UUID orderId = UUID.fromString(offer.get("order_id").asText());
                    TestApi.Response r = accept(rider, offer.get("offer_id").asText());
                    if (r.status() == 200) {
                        if (winnerByOrder.putIfAbsent(orderId, rider.id()) != null) {
                            doubleWins.incrementAndGet();
                        }
                        changeStatus(rider, orderId, "PICKED_UP");
                        changeStatus(rider, orderId, "DELIVERED");
                    } else {
                        conflicts.incrementAndGet();
                    }
                }
                Thread.sleep(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException | AssertionError e) {
                // keep the rider alive; the final assertions decide
            }
        }
    }

    private long delivered(List<UUID> restaurantIds) {
        return jdbc.sql("SELECT count(*) FROM orders WHERE status = 'DELIVERED' AND restaurant_id IN (:ids)")
                .param("ids", restaurantIds)
                .query(Long.class)
                .single();
    }
}
