package com.tomatolive.dispatch.infrastructure;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.order.domain.OrderStatus;
import java.util.UUID;

public record OrderDispatchView(UUID orderId, OrderStatus status, UUID riderId, UUID restaurantId, GeoPoint restaurant) {}
