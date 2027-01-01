package com.tomatolive.support;

import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.tomatolive.admin.application.AdminService;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.support.TestActors.Actor;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Boots the whole app on a random port against REAL Postgres and Redis (Testcontainers).
 * Containers start once per test run and are shared by all integration test classes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    protected static final String WEBHOOK_SECRET = "whsec_aiopen_r2_test";

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected StringRedisTemplate redis;

    @Autowired
    protected AdminService adminService;

    protected TestApi api;
    protected TestActors actors;

    @BeforeEach
    void setUpClients() {
        api = new TestApi(port);
        actors = new TestActors(api);
    }

    // ---------------------------------------------------------------- shared flows

    protected TestApi.Response createOrder(Actor customer, UUID restaurantId, String idempotencyKey) {
        Map<String, Object> body = Map.of(
                "restaurant_id", restaurantId.toString(),
                "items", List.of(Map.of("name", "Dosa", "qty", 2, "price", 125)));
        Map<String, String> headers = idempotencyKey == null ? Map.of() : Map.of("Idempotency-Key", idempotencyKey);
        return api.post("/api/orders", customer.token(), body, headers);
    }

    protected UUID placeOrder(Actor customer, Actor restaurant) {
        TestApi.Response response = createOrder(customer, restaurant.id(), "key-" + UUID.randomUUID());
        if (response.status() != 201) {
            throw new AssertionError("order creation failed: " + response.body());
        }
        return UUID.fromString(response.text("id"));
    }

    protected TestApi.Response changeStatus(Actor actor, UUID orderId, String status) {
        return api.post("/api/orders/" + orderId + "/status", actor.token(), Map.of("status", status));
    }

    protected static byte[] paymentBody(String eventId, UUID orderId, String amount) {
        String json = "{\"id\":\"" + eventId + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId
                + "\",\"amount\":" + amount + "}}";
        return json.getBytes(StandardCharsets.UTF_8);
    }

    protected TestApi.Response sendWebhook(byte[] body, String signatureHeader) {
        Map<String, String> headers = signatureHeader == null ? Map.of() : Map.of("X-Signature", signatureHeader);
        return api.post("/api/payments/webhook", null, body, headers);
    }

    protected UUID readyOrder(Actor customer, Actor restaurant) {
        UUID orderId = placeOrder(customer, restaurant);
        expectStatus(pay(orderId, "250"), 200);
        expectStatus(changeStatus(restaurant, orderId, "ACCEPTED"), 200);
        expectStatus(changeStatus(restaurant, orderId, "READY"), 200);
        return orderId;
    }

    protected void ping(Actor rider, GeoPoint point) {
        expectStatus(api.post("/api/riders/" + rider.id() + "/location", rider.token(),
                Map.of("lat", point.lat(), "lng", point.lng())), 200);
    }

    protected GeoPoint restaurantLocation(UUID restaurantId) {
        return jdbc.sql("SELECT lat, lng FROM restaurants WHERE id = :id")
                .param("id", restaurantId)
                .query((rs, n) -> new GeoPoint(rs.getDouble("lat"), rs.getDouble("lng")))
                .single();
    }

    /** A point roughly {@code km} kilometres north of {@code p}. */
    protected static GeoPoint north(GeoPoint p, double km) {
        return new GeoPoint(p.lat() + km / 111.32, p.lng());
    }

    protected List<JsonNode> offers(Actor rider) {
        TestApi.Response r = api.get("/api/riders/" + rider.id() + "/offers", rider.token());
        expectStatus(r, 200);
        List<JsonNode> list = new ArrayList<>();
        r.body().get("offers").forEach(list::add);
        return list;
    }

    protected Optional<JsonNode> offerFor(Actor rider, UUID orderId) {
        return offers(rider).stream().filter(o -> o.get("order_id").asText().equals(orderId.toString())).findFirst();
    }

    protected JsonNode awaitOffer(Actor rider, UUID orderId) {
        return await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(100))
                .until(() -> offerFor(rider, orderId), Optional::isPresent)
                .get();
    }

    protected TestApi.Response accept(Actor rider, String offerId) {
        return api.post("/api/riders/" + rider.id() + "/offers/" + offerId + "/accept", rider.token(), Map.of());
    }

    protected int usedSlots(UUID riderId) {
        return jdbc.sql("SELECT used_slots FROM riders WHERE id = :id").param("id", riderId).query(Integer.class).single();
    }

    protected Map<String, Long> invariantViolations() {
        return adminService.invariantViolations();
    }

    protected static void expectStatus(TestApi.Response r, int status) {
        if (r.status() != status) {
            throw new AssertionError("expected HTTP " + status + " but got " + r.status() + ": " + r.body());
        }
    }

    protected TestApi.Response pay(UUID orderId, String amount) {
        byte[] body = paymentBody("evt_" + UUID.randomUUID(), orderId, amount);
        return sendWebhook(body, Signatures.header(WEBHOOK_SECRET, Instant.now().getEpochSecond(), body));
    }
}
