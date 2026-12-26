package com.tomatolive.order.infrastructure;

import java.time.OffsetDateTime;

public record OrderEventRow(
        String type, String fromStatus, String toStatus, String actorRole, String detail, OffsetDateTime createdAt) {}
