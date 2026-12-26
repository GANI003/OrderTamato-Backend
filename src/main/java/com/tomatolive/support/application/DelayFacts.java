package com.tomatolive.support.application;

import com.tomatolive.order.domain.OrderStatus;
import com.tomatolive.order.domain.PaymentStatus;
import java.time.Duration;
import java.time.Instant;

public record DelayFacts(
        OrderStatus status,
        PaymentStatus paymentStatus,
        Instant createdAt,
        Instant acceptedAt,
        Instant pickedUpAt,
        boolean riderAssigned,
        Boolean riderOnline,
        long expiredOffers,
        int onlineRidersNearby,
        Duration expectedPrep,
        Instant now) {}
