package com.tomatolive.support.application;

import java.util.UUID;

/** Facts computed by code from the database. The response's status/delay/eta always come from here. */
public record OrderFacts(
        UUID orderId,
        String status,
        String paymentStatus,
        DelayReason delayReason,
        long etaSeconds,
        String etaPhase,
        boolean riderAssigned,
        Boolean riderOnline,
        long expiredOffers,
        int onlineRidersNearby) {}
