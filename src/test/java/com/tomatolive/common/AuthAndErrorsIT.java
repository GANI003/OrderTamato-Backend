package com.tomatolive.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.TestActors.Actors;
import com.tomatolive.support.TestApi;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** M1: roles -> 403, bad input -> 400, and every error has the same shape. */
class AuthAndErrorsIT extends AbstractIntegrationTest {

    private Actors a;

    @BeforeEach
    void createActors() {
        a = actors.create(2, 1, 1, 0, 2);
    }

    @Test
    void missingToken_returns401InStandardFormat() {
        TestApi.Response r = api.get("/api/orders/" + UUID.randomUUID(), null);
        assertProblem(r, 401, "UNAUTHENTICATED");
        assertThat(r.headers().getContentType().toString()).contains("application/problem+json");
    }

    @Test
    void tamperedToken_returns401() {
        TestApi.Response r = api.get("/api/orders/" + UUID.randomUUID(), a.customer(0).token() + "x");
        assertProblem(r, 401, "UNAUTHENTICATED");
    }

    @Test
    void customerCannotSendRiderLocation_returns403() {
        TestApi.Response r = api.post(
                "/api/riders/" + a.rider(0).id() + "/location", a.customer(0).token(), Map.of("lat", 13.0, "lng", 80.2));
        assertProblem(r, 403, "FORBIDDEN");
    }

    @Test
    void riderCannotSendLocationForAnotherRider_returns403() {
        TestApi.Response r = api.post(
                "/api/riders/" + a.rider(1).id() + "/location", a.rider(0).token(), Map.of("lat", 13.0, "lng", 80.2));
        assertProblem(r, 403, "FORBIDDEN");
    }

    @Test
    void riderCannotCreateOrder_returns403() {
        TestApi.Response r = createOrder(a.rider(0), a.restaurant(0).id(), "k-" + UUID.randomUUID());
        assertProblem(r, 403, "FORBIDDEN");
    }

    @Test
    void invalidLatitude_returns400WithFieldErrors() {
        TestApi.Response r = api.post(
                "/api/riders/" + a.rider(0).id() + "/location", a.rider(0).token(), Map.of("lat", 200, "lng", 80.2));
        assertProblem(r, 400, "VALIDATION_FAILED");
        assertThat(r.body().get("errors").get(0).get("field").asText()).isEqualTo("lat");
    }

    @Test
    void invalidOrderItem_returns400() {
        Map<String, Object> body = Map.of(
                "restaurant_id", a.restaurant(0).id().toString(),
                "items", java.util.List.of(Map.of("name", "Dosa", "qty", 0, "price", 125)));
        TestApi.Response r = api.post("/api/orders", a.customer(0).token(), body);
        assertProblem(r, 400, "VALIDATION_FAILED");
    }

    @Test
    void malformedJson_returns400() {
        TestApi.Response r =
                api.post("/api/riders/" + a.rider(0).id() + "/location", a.rider(0).token(), "{not json");
        assertProblem(r, 400, "MALFORMED_JSON");
    }

    @Test
    void nonUuidPathVariable_returns400() {
        TestApi.Response r = api.get("/api/orders/not-a-uuid", a.customer(0).token());
        assertProblem(r, 400, "INVALID_PARAMETER");
    }

    @Test
    void unknownRoute_returns404InStandardFormat() {
        TestApi.Response r = api.get("/api/does-not-exist", a.customer(0).token());
        assertProblem(r, 404, "NOT_FOUND");
    }

    @Test
    void wrongMethod_returns405InStandardFormat() {
        TestApi.Response r =
                api.send(HttpMethod.DELETE, "/api/orders/" + UUID.randomUUID(), a.customer(0).token(), null, Map.of());
        assertProblem(r, 405, "METHOD_NOT_ALLOWED");
    }

    @Test
    void docsArePublic() {
        TestApi.Response r = api.get("/v3/api-docs", null);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("paths").has("/api/orders")).isTrue();
    }

    static void assertProblem(TestApi.Response r, int status, String code) {
        assertThat(r.status()).as("body: %s", r.body()).isEqualTo(status);
        assertThat(r.body().get("status").asInt()).isEqualTo(status);
        assertThat(r.text("code")).isEqualTo(code);
        assertThat(r.text("type")).startsWith("https://");
        assertThat(r.text("title")).isNotBlank();
        assertThat(r.text("detail")).isNotBlank();
        assertThat(r.text("trace_id")).isNotBlank();
        assertThat(r.text("timestamp")).isNotBlank();
    }
}
