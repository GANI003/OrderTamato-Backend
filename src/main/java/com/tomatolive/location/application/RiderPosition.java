package com.tomatolive.location.application;

import com.tomatolive.common.geo.GeoPoint;
import java.time.Instant;
import java.util.UUID;

public record RiderPosition(UUID riderId, GeoPoint point, Instant lastSeenAt, boolean online) {}
