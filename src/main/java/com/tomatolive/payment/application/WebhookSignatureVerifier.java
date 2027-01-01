package com.tomatolive.payment.application;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Verifies X-Signature: t=unix_seconds,v1=hex(HMAC-SHA256(secret, "t.raw_body")).
 * Always over the RAW request bytes, never over re-serialised JSON.
 */
@Component
public class WebhookSignatureVerifier {

    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;
    private final long toleranceSeconds;
    private final Clock clock;

    public WebhookSignatureVerifier(PaymentProperties props, Clock clock) {
        this.secret = props.webhookSecret().getBytes(StandardCharsets.UTF_8);
        this.toleranceSeconds = props.tolerance().toSeconds();
        this.clock = clock;
    }

    public void verify(String header, byte[] rawBody) {
        if (header == null || header.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_SIGNATURE, "Missing X-Signature header");
        }
        String timestamp = null;
        List<String> signatures = new ArrayList<>();
        for (String part : header.split(",")) {
            String[] keyValue = part.trim().split("=", 2);
            if (keyValue.length != 2) {
                continue;
            }
            switch (keyValue[0].trim()) {
                case "t" -> timestamp = keyValue[1].trim();
                case "v1" -> signatures.add(keyValue[1].trim().toLowerCase(Locale.ROOT));
                default -> {
                    // ignore other schemes so the provider can add new ones
                }
            }
        }
        if (timestamp == null || signatures.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_SIGNATURE, "Malformed X-Signature header");
        }

        long sentAt;
        try {
            sentAt = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw new ApiException(ErrorCode.INVALID_SIGNATURE, "Malformed signature timestamp");
        }
        long now = clock.instant().getEpochSecond();
        if (Math.abs(now - sentAt) > toleranceSeconds) {
            throw new ApiException(ErrorCode.STALE_SIGNATURE, "Signature timestamp is outside the allowed window");
        }

        byte[] expected = HexFormat.of().formatHex(hmac(timestamp, rawBody)).getBytes(StandardCharsets.US_ASCII);
        boolean valid = signatures.stream()
                .anyMatch(candidate -> MessageDigest.isEqual(expected, candidate.getBytes(StandardCharsets.US_ASCII)));
        if (!valid) {
            throw new ApiException(ErrorCode.INVALID_SIGNATURE, "Signature does not match");
        }
    }

    private byte[] hmac(String timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            mac.update(timestamp.getBytes(StandardCharsets.US_ASCII));
            mac.update((byte) '.');
            mac.update(body);
            return mac.doFinal();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
