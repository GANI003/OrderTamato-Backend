package com.tomatolive.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.TestActors.Actors;
import com.tomatolive.support.TestApi;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"app.rate-limit.enabled=true", "app.rate-limit.support-per-minute=3"})
class RateLimitIT extends AbstractIntegrationTest {

    @Test
    void supportEndpointIsLimitedPerUser_inTheStandardErrorFormat() {
        Actors a = actors.create(0, 1, 2, 0, 2);
        placeOrder(a.customer(0), a.restaurant(0));
        Map<String, String> body = Map.of("question", "where is my order?");

        for (int i = 0; i < 3; i++) {
            assertThat(api.post("/api/support/ask", a.customer(0).token(), body).status()).isEqualTo(200);
        }
        TestApi.Response limited = api.post("/api/support/ask", a.customer(0).token(), body);

        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.text("code")).isEqualTo("RATE_LIMITED");
        assertThat(limited.headers().getFirst("Retry-After")).isNotBlank();
        // another user has their own bucket
        assertThat(api.post("/api/support/ask", a.customer(1).token(), body).status()).isEqualTo(200);
    }

    @Test
    void evalAndOtherEndpointsAreNotBlocked() {
        for (int i = 0; i < 20; i++) {
            assertThat(api.post("/api/eval/actors", null, Map.of("customers", 1)).status()).isEqualTo(200);
        }
    }
}
