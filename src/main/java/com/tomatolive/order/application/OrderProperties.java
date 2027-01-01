package com.tomatolive.order.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** idempotencyRequired=false: a missing Idempotency-Key creates the order without dedupe (documented). */
@ConfigurationProperties(prefix = "app.orders")
public record OrderProperties(boolean idempotencyRequired) {}
