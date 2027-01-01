package com.tomatolive.location.application;

import java.util.UUID;

public record NearbyRider(UUID riderId, double distanceKm) {}
