package com.tomatolive.geocode.application;

import com.tomatolive.common.geo.GeoPoint;

public record GeocodeResult(double lat, double lng, String displayName) {

    public GeoPoint toGeoPoint() {
        return new GeoPoint(lat, lng);
    }
}