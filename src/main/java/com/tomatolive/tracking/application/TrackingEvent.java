package com.tomatolive.tracking.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

/**
 * One SSE message. Sent as an unnamed event whose JSON has a "type" field
 * (snapshot | status | rider_assigned | location | eta), so EventSource.onmessage and raw parsers both see it.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrackingEvent(
        String type,
        UUID orderId,
        String status,
        UUID riderId,
        Double lat,
        Double lng,
        Long etaSeconds,
        String phase,
        Instant at) {}
