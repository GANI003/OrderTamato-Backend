package com.tomatolive.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.TestActors.Actor;
import com.tomatolive.support.TestActors.Actors;
import com.tomatolive.support.TestApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** M2: state machine, cancellation rules, idempotent creation; M6: accept only after payment. */
class OrderIT extends AbstractIntegrationTest {

    private Actors a;
    private Actor customer;
    private Actor restaurant;

    @BeforeEach
    void createActors() {
        a = actors.create(1, 2, 2, 1, 2);
        customer = a.customer(0);
        restaurant = a.restaurant(0);
    }

    // ------------------------------------------------------------ creation + idempotency

    @Test
    void create_returns201_withComputedTotal() {
        TestApi.Response r = createOrder(customer, restaurant.id(), "k-" + UUID.randomUUID());

        assertThat(r.status()).isEqualTo(201);
        assertThat(r.text("id")).isNotBlank();
        assertThat(r.text("status")).isEqualTo("PLACED");
        assertThat(r.body().get("total").decimalValue()).isEqualByComparingTo("250");
        assertThat(r.text("payment_status")).isEqualTo("PENDING");
        assertThat(r.body().has("paymentStatus")).isFalse(); // snake_case only
    }

    @Test
    void sameKeyTwice_returnsSameOrder_andOneRow() {
        String key = "k-" + UUID.randomUUID();
        TestApi.Response first = createOrder(customer, restaurant.id(), key);
        TestApi.Response second = createOrder(customer, restaurant.id(), key);

        assertThat(second.status()).isEqualTo(201);
        assertThat(second.text("id")).isEqualTo(first.text("id"));
        assertThat(second.headers().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(countOrders(customer.id())).isEqualTo(1);
    }

    @Test
    void sameKeyInParallel_createsExactlyOneOrder() throws Exception {
        String key = "k-" + UUID.randomUUID();
        int threads = 20;
        CountDownLatch go = new CountDownLatch(1);
        List<Future<TestApi.Response>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return createOrder(customer, restaurant.id(), key);
                }));
            }
            go.countDown();
        }
        Set<String> ids = futures.stream().map(OrderIT::join).map(r -> {
            assertThat(r.status()).isEqualTo(201);
            return r.text("id");
        }).collect(Collectors.toSet());

        assertThat(ids).hasSize(1);
        assertThat(countOrders(customer.id())).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentBody_returns422() {
        String key = "k-" + UUID.randomUUID();
        createOrder(customer, restaurant.id(), key);
        TestApi.Response r = createOrder(customer, a.restaurant(1).id(), key);
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.text("code")).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void twoCustomersWithSameKey_getTwoOrders() {
        String key = "k-" + UUID.randomUUID();
        TestApi.Response first = createOrder(customer, restaurant.id(), key);
        TestApi.Response second = createOrder(a.customer(1), restaurant.id(), key);
        assertThat(second.text("id")).isNotEqualTo(first.text("id"));
    }

    @Test
    void noItemsAndNoTotal_returns400() {
        TestApi.Response r = api.post("/api/orders", customer.token(), Map.of("restaurant_id", restaurant.id().toString()));
        assertThat(r.status()).isEqualTo(400);
    }

    @Test
    void unknownRestaurant_returns400() {
        TestApi.Response r = createOrder(customer, UUID.randomUUID(), null);
        assertThat(r.status()).isEqualTo(400);
    }

    @Test
    void camelCaseRestaurantIdIsAccepted() {
        Map<String, Object> body = Map.of(
                "restaurantId", restaurant.id().toString(),
                "items", List.of(Map.of("name", "Idli", "qty", 1, "price", 40)));
        assertThat(api.post("/api/orders", customer.token(), body).status()).isEqualTo(201);
    }

    // ------------------------------------------------------------ state machine

    @Test
    void placedToDelivered_returns409_forAdminRestaurantAndRider() {
        UUID orderId = placeOrder(customer, restaurant);
        for (Actor actor : List.of(a.admin(0), restaurant, a.rider(0))) {
            TestApi.Response r = changeStatus(actor, orderId, "DELIVERED");
            assertThat(r.status()).as("actor %s", actor.id()).isEqualTo(409);
            assertThat(r.text("code")).isEqualTo("INVALID_TRANSITION");
        }
    }

    @Test
    void skippingAStep_returns409() {
        UUID orderId = placeOrder(customer, restaurant);
        pay(orderId, "250");
        assertThat(changeStatus(restaurant, orderId, "READY").status()).isEqualTo(409);
    }

    @Test
    void acceptBeforePayment_returns409_thenSucceedsAfterPayment() {
        UUID orderId = placeOrder(customer, restaurant);

        TestApi.Response early = changeStatus(restaurant, orderId, "ACCEPTED");
        assertThat(early.status()).isEqualTo(409);
        assertThat(early.text("code")).isEqualTo("PAYMENT_PENDING");

        assertThat(pay(orderId, "250").status()).isEqualTo(200);
        TestApi.Response accepted = changeStatus(restaurant, orderId, "ACCEPTED");
        assertThat(accepted.status()).isEqualTo(200);
        assertThat(accepted.text("status")).isEqualTo("ACCEPTED");
    }

    @Test
    void ready_enqueuesDispatchJob_insideTheSameTransaction() {
        UUID orderId = placeOrder(customer, restaurant);
        pay(orderId, "250");
        changeStatus(restaurant, orderId, "ACCEPTED");

        TestApi.Response ready = changeStatus(restaurant, orderId, "READY");

        assertThat(ready.status()).isEqualTo(200);
        String jobStatus = jdbc.sql("SELECT status FROM dispatch_jobs WHERE order_id = :id")
                .param("id", orderId)
                .query(String.class)
                .single();
        // the worker runs asynchronously and may already have offered it
        assertThat(jobStatus).isIn("QUEUED", "OFFERED", "ASSIGNED");
    }

    @Test
    void customerRolesCannotPerformRestaurantSteps_returns403() {
        UUID orderId = placeOrder(customer, restaurant);
        pay(orderId, "250");
        TestApi.Response r = changeStatus(customer, orderId, "ACCEPTED");
        assertThat(r.status()).isEqualTo(403);
    }

    @Test
    void otherRestaurantCannotChangeOrder_returns403() {
        UUID orderId = placeOrder(customer, restaurant);
        pay(orderId, "250");
        assertThat(changeStatus(a.restaurant(1), orderId, "ACCEPTED").status()).isEqualTo(403);
    }

    @Test
    void unassignedRiderCannotPickUp_returns403() {
        UUID orderId = readyOrder();
        assertThat(changeStatus(a.rider(0), orderId, "PICKED_UP").status()).isEqualTo(403);
    }

    @Test
    void unknownStatusValue_returns400() {
        UUID orderId = placeOrder(customer, restaurant);
        assertThat(changeStatus(restaurant, orderId, "FLYING").status()).isEqualTo(400);
    }

    @Test
    void concurrentAccepts_onlyOneWins() throws Exception {
        UUID orderId = placeOrder(customer, restaurant);
        pay(orderId, "250");
        CountDownLatch go = new CountDownLatch(1);
        List<Future<TestApi.Response>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (Actor actor : List.of(restaurant, a.admin(0))) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return changeStatus(actor, orderId, "ACCEPTED");
                }));
            }
            go.countDown();
        }
        List<Integer> codes = futures.stream().map(OrderIT::join).map(TestApi.Response::status).toList();
        assertThat(codes).containsExactlyInAnyOrder(200, 409);
    }

    // ------------------------------------------------------------ cancellation rules

    @Test
    void customerCanCancelPlacedOrder() {
        UUID orderId = placeOrder(customer, restaurant);
        TestApi.Response r = changeStatus(customer, orderId, "CANCELLED");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("status")).isEqualTo("CANCELLED");
    }

    @Test
    void customerCannotCancelAcceptedOrder_returns403() {
        UUID orderId = acceptedOrder();
        assertThat(changeStatus(customer, orderId, "CANCELLED").status()).isEqualTo(403);
    }

    @Test
    void restaurantCanCancelAcceptedOrder() {
        UUID orderId = acceptedOrder();
        assertThat(changeStatus(restaurant, orderId, "CANCELLED").status()).isEqualTo(200);
    }

    @Test
    void restaurantCannotCancelReadyOrder_butAdminCan() {
        UUID orderId = readyOrder();
        assertThat(changeStatus(restaurant, orderId, "CANCELLED").status()).isEqualTo(403);
        assertThat(changeStatus(a.admin(0), orderId, "CANCELLED").status()).isEqualTo(200);
        String jobStatus = jdbc.sql("SELECT status FROM dispatch_jobs WHERE order_id = :id")
                .param("id", orderId)
                .query(String.class)
                .single();
        assertThat(jobStatus).isEqualTo("CANCELLED");
    }

    @Test
    void cancelledOrderIsFinal_returns409() {
        UUID orderId = placeOrder(customer, restaurant);
        changeStatus(customer, orderId, "CANCELLED");
        assertThat(changeStatus(a.admin(0), orderId, "ACCEPTED").status()).isEqualTo(409);
    }

    // ------------------------------------------------------------ reading

    @Test
    void ownerAndAdminCanRead_otherCustomerGets403() {
        UUID orderId = placeOrder(customer, restaurant);
        assertThat(api.get("/api/orders/" + orderId, customer.token()).status()).isEqualTo(200);
        assertThat(api.get("/api/orders/" + orderId, a.admin(0).token()).status()).isEqualTo(200);
        assertThat(api.get("/api/orders/" + orderId, a.customer(1).token()).status()).isEqualTo(403);
    }

    // ------------------------------------------------------------ helpers

    private UUID acceptedOrder() {
        UUID orderId = placeOrder(customer, restaurant);
        pay(orderId, "250");
        assertThat(changeStatus(restaurant, orderId, "ACCEPTED").status()).isEqualTo(200);
        return orderId;
    }

    private UUID readyOrder() {
        UUID orderId = acceptedOrder();
        assertThat(changeStatus(restaurant, orderId, "READY").status()).isEqualTo(200);
        return orderId;
    }

    private long countOrders(UUID customerId) {
        return jdbc.sql("SELECT count(*) FROM orders WHERE customer_id = :c")
                .param("c", customerId)
                .query(Long.class)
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
