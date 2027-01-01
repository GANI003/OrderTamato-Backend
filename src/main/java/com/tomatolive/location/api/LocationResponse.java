package com.tomatolive.location.api;

import java.time.Instant;
import java.util.UUID;

public record LocationResponse(UUID riderId, boolean online, Instant recordedAt) {}
