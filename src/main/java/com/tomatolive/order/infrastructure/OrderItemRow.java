package com.tomatolive.order.infrastructure;

import java.math.BigDecimal;

public record OrderItemRow(String name, int qty, BigDecimal price) {}
