package com.tomatolive.payment.application;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentEvent(String id, String type, UUID orderId, BigDecimal amount) {}
