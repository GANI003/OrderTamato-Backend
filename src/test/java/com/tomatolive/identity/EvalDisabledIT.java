package com.tomatolive.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.support.AbstractIntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "app.eval.enabled=false")
class EvalDisabledIT extends AbstractIntegrationTest {

    @Test
    void evalEndpointDoesNotExistWhenFlagIsOff() {
        assertThat(api.post("/api/eval/actors", null, Map.of("riders", 1)).status()).isEqualTo(404);
    }
}
