package com.tomatolive.order.api;

import com.tomatolive.common.geo.GeoPoint;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Order JSON. The brief requires id, status and total; the rest is extra context. */
public record OrderResponse(
        UUID id,
        String status,
        BigDecimal total,
        String paymentStatus,
        UUID customerId,
        UUID restaurantId,
        UUID riderId,
        List<Item> items,
        GeoPoint pickup,
        GeoPoint drop,
        Long etaSeconds,
        String etaPhase,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public record Item(String name, int qty, BigDecimal price) {}
}
