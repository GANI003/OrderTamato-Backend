package com.tomatolive.order.infrastructure;

import com.tomatolive.common.geo.GeoPoint;
import java.math.BigDecimal;
import java.util.UUID;

public record NewOrder(
        UUID id,
        UUID customerId,
        UUID restaurantId,
        BigDecimal total,
        GeoPoint drop,
        String idempotencyKey,
        String requestHash) {}
