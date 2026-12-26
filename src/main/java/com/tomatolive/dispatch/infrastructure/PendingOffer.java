package com.tomatolive.dispatch.infrastructure;

import java.time.OffsetDateTime;
import java.util.UUID;

public record PendingOffer(UUID offerId, UUID orderId, OffsetDateTime expiresAt) {}
