package com.tomatolive.identity.api;

import com.tomatolive.common.geo.GeoPoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Body of POST /api/eval/actors. All counts are optional (default 0); rider_capacity defaults to 2. */
public record EvalActorsRequest(
        @Min(0) @Max(1000) Integer riders,
        @Min(0) @Max(1000) Integer restaurants,
        @Min(0) @Max(5000) Integer customers,
        @Min(0) @Max(10) Integer admins,
        @Valid GeoPoint near,
        @Min(1) @Max(10) Integer riderCapacity) {}
