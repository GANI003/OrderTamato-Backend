package com.tomatolive.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.support.TestActors.Actors;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** M7 without an LLM key: the deterministic path must still be grounded in the database. */
class SupportIT extends AbstractIntegrationTest {

    @Test
    void answerMatchesTheDatabase_forEveryStatusWeCanReach() {
        Actors a = actors.create(0, 1, 1, 0, 2);
        UUID orderId = placeOrder(a.customer(0), a.restaurant(0));

        assertGrounded(a, orderId, "PLACED", "PAYMENT_PENDING");
        pay(orderId, "250");
        changeStatus(a.restaurant(0), orderId, "ACCEPTED");
        assertGrounded(a, orderId, "ACCEPTED", "ON_TIME");
        changeStatus(a.restaurant(0), orderId, "CANCELLED");
        assertGrounded(a, orderId, "CANCELLED", "CANCELLED");
    }

    @Test
    void withoutOrderId_usesTheLatestOrder() {
        Actors a = actors.create(0, 1, 1, 0, 2);
        placeOrder(a.customer(0), a.restaurant(0));
        UUID latest = placeOrder(a.customer(0), a.restaurant(0));

        TestApi.Response r = api.post("/api/support/ask", a.customer(0).token(), Map.of("question", "where is my food?"));

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("order_id")).isEqualTo(latest.toString());
    }

    @Test
    void readyOrderWithNoRiderNearby_isClassified() {
        double[] c = TestActors.isolatedCenter();
        Actors a = actors.create(0, 1, 1, 0, 2, c[0], c[1]);
        UUID orderId = readyOrder(a.customer(0), a.restaurant(0));
        assertGrounded(a, orderId, "READY", "NO_RIDER_NEARBY");
    }

    @Test
    void anotherCustomersOrder_isRefused() {
        Actors a = actors.create(0, 1, 2, 0, 2);
        UUID orderId = placeOrder(a.customer(0), a.restaurant(0));
        TestApi.Response r = api.post("/api/support/ask", a.customer(1).token(),
                Map.of("order_id", orderId.toString(), "question", "status?"));
        assertThat(r.status()).isEqualTo(403);
    }

    @Test
    void ridersCannotUseCustomerSupport() {
        Actors a = actors.create(1, 0, 0, 0, 2);
        assertThat(api.post("/api/support/ask", a.rider(0).token(), Map.of("question", "hi")).status()).isEqualTo(403);
    }

    @Test
    void emptyQuestion_returns400() {
        Actors a = actors.create(0, 0, 1, 0, 2);
        assertThat(api.post("/api/support/ask", a.customer(0).token(), Map.of("question", "")).status()).isEqualTo(400);
    }

    private void assertGrounded(Actors a, UUID orderId, String expectedStatus, String expectedReason) {
        TestApi.Response r = api.post("/api/support/ask", a.customer(0).token(),
                Map.of("order_id", orderId.toString(), "question", "Why is my order late?"));
        assertThat(r.status()).as("body %s", r.body()).isEqualTo(200);
        String dbStatus = jdbc.sql("SELECT status FROM orders WHERE id = :id").param("id", orderId).query(String.class).single();
        assertThat(r.text("status")).isEqualTo(dbStatus).isEqualTo(expectedStatus);
        assertThat(r.text("delay_reason")).isEqualTo(expectedReason);
        assertThat(r.body().get("grounded").asBoolean()).isTrue();
        assertThat(r.text("source")).isEqualTo("fallback");
        assertThat(r.text("answer")).isNotBlank();
    }
}
