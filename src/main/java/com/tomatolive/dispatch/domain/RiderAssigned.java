package com.tomatolive.dispatch.domain;

import java.time.Instant;
import java.util.UUID;

/** Published inside the accept transaction; listeners use AFTER_COMMIT. */
public record RiderAssigned(UUID orderId, UUID riderId, Instant at) {}
