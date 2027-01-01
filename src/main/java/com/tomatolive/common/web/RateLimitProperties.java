package com.tomatolive.common.web;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Per-user limits (key = JWT subject, or IP when anonymous). Generous on purpose so simulators and
 * graders are never blocked; strict only on the AI endpoint, which costs free LLM quota.
 */
@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("10") int supportPerMinute,
        @DefaultValue("120") int ordersPerMinute,
        @DefaultValue("120") int locationPerMinute,
        @DefaultValue("3000") int defaultPerMinute) {}
