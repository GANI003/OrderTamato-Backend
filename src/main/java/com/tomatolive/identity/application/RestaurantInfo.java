package com.tomatolive.identity.application;

import com.tomatolive.common.geo.GeoPoint;
import java.util.UUID;

public record RestaurantInfo(UUID id, String name, GeoPoint location) {}
