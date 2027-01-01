package com.tomatolive.payment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.payment.application.PaymentProperties;
import com.tomatolive.payment.application.WebhookSignatureVerifier;
import com.tomatolive.support.Signatures;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class WebhookSignatureVerifierTest {

    private static final String SECRET = "whsec_aiopen_r2_test";
    private static final long NOW = 1_767_000_000L;
    private static final byte[] BODY =
            "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"x\",\"amount\":250}}"
                    .getBytes(StandardCharsets.UTF_8);

    private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(
            new PaymentProperties(SECRET, Duration.ofMinutes(5), false),
            Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC));

    @Test
    void acceptsValidSignature() {
        assertThatCode(() -> verifier.verify(Signatures.header(SECRET, NOW, BODY), BODY)).doesNotThrowAnyException();
    }

    @Test
    void acceptsUppercaseHexAndExtraSchemes() {
        String header = Signatures.header(SECRET, NOW, BODY);
        String hex = header.substring(header.indexOf("v1=") + 3).toUpperCase();
        assertThatCode(() -> verifier.verify("t=" + NOW + ",v0=abc,v1=" + hex, BODY)).doesNotThrowAnyException();
    }

    @Test
    void rejectsWrongSecret() {
        assertCode(() -> verifier.verify(Signatures.header("other", NOW, BODY), BODY), ErrorCode.INVALID_SIGNATURE);
    }

    @Test
    void rejectsTamperedBody() {
        byte[] tampered = new String(BODY, StandardCharsets.UTF_8).replace("250", "1").getBytes(StandardCharsets.UTF_8);
        assertCode(() -> verifier.verify(Signatures.header(SECRET, NOW, BODY), tampered), ErrorCode.INVALID_SIGNATURE);
    }

    @Test
    void rejectsTimestampsOutsideFiveMinutes() {
        assertCode(() -> verifier.verify(Signatures.header(SECRET, NOW - 301, BODY), BODY), ErrorCode.STALE_SIGNATURE);
        assertCode(() -> verifier.verify(Signatures.header(SECRET, NOW + 301, BODY), BODY), ErrorCode.STALE_SIGNATURE);
        assertThatCode(() -> verifier.verify(Signatures.header(SECRET, NOW - 299, BODY), BODY)).doesNotThrowAnyException();
    }

    @Test
    void rejectsMissingOrMalformedHeaders() {
        assertCode(() -> verifier.verify(null, BODY), ErrorCode.INVALID_SIGNATURE);
        assertCode(() -> verifier.verify("", BODY), ErrorCode.INVALID_SIGNATURE);
        assertCode(() -> verifier.verify("v1=abc", BODY), ErrorCode.INVALID_SIGNATURE);
        assertCode(() -> verifier.verify("t=" + NOW, BODY), ErrorCode.INVALID_SIGNATURE);
        assertCode(() -> verifier.verify("t=soon,v1=abc", BODY), ErrorCode.INVALID_SIGNATURE);
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> org.assertj.core.api.Assertions.assertThat(((ApiException) e).code()).isEqualTo(code));
    }
}
