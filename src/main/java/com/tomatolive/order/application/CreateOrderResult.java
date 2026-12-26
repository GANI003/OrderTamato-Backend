package com.tomatolive.order.application;

import com.tomatolive.order.infrastructure.OrderRow;

/** replayed=true when the Idempotency-Key was already used and the original order is returned. */
public record CreateOrderResult(OrderRow order, boolean replayed) {}
