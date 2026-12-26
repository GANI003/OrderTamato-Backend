package com.tomatolive.support.api;

import java.util.List;
import java.util.UUID;

/** status, delay_reason and eta_seconds come from the database, never from the model. */
public record SupportResponse(
        String answer,
        UUID orderId,
        String status,
        String delayReason,
        Long etaSeconds,
        List<String> toolsUsed,
        boolean grounded,
        String source) {}
