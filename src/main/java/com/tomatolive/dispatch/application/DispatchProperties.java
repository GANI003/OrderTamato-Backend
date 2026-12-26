package com.tomatolive.dispatch.application;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * offerTtl: how long a rider has to accept (30 s by requirement).
 * reofferAfter: a rider who let an offer expire is not offered the same order again within this window.
 */
@Validated
@ConfigurationProperties(prefix = "app.dispatch")
public record DispatchProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("5") @Positive double radiusKm,
        @DefaultValue("30s") Duration offerTtl,
        @DefaultValue("4") @Min(1) int workers,
        @DefaultValue("200ms") Duration idlePoll,
        @DefaultValue("2s") Duration retryDelay,
        @DefaultValue("1000") long sweepIntervalMs,
        @DefaultValue("2m") Duration reofferAfter,
        @DefaultValue("25") @Min(1) int candidateLimit,
        @DefaultValue Batching batching,
        @DefaultValue Surge surge) {

    /** Bonus: prefer a rider who already carries an order from the same restaurant. */
    public record Batching(@DefaultValue("false") boolean enabled) {}

    /** Bonus: when demand outruns free riders, widen the search radius step by step. */
    public record Surge(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("1.5") double threshold,
            @DefaultValue("10") double maxRadiusKm) {}
}
