package com.tomatolive.payment.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * webhookSecret: shared HMAC secret (whsec_aiopen_r2_test on the deployment).
 * tolerance: maximum age (and clock skew) of the signature timestamp.
 * autoAcceptOnPayment: false = webhook marks PAID, restaurant accepts (our documented default).
 */
@Validated
@ConfigurationProperties(prefix = "app.payment")
public record PaymentProperties(@NotBlank String webhookSecret, @NotNull Duration tolerance, boolean autoAcceptOnPayment) {}
