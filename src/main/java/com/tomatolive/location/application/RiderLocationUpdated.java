package com.tomatolive.location.application;

import com.tomatolive.common.geo.GeoPoint;
import java.time.Instant;
import java.util.UUID;

/** Published on every ping. The tracking module (drop 3) listens to recompute ETA and push SSE. */
public record RiderLocationUpdated(UUID riderId, GeoPoint point, Instant at) {}
