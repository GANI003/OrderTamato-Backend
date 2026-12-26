package com.tomatolive.order.domain;

import com.tomatolive.common.security.Role;
import java.time.Instant;
import java.util.UUID;

/** Domain event. Listeners use @TransactionalEventListener(AFTER_COMMIT) so they never see rolled-back changes. */
public record OrderStatusChanged(UUID orderId, OrderStatus from, OrderStatus to, UUID actorId, Role actorRole, Instant at) {}
