package com.tomatolive.common.geo;

import java.util.concurrent.ThreadLocalRandom;

/** Small geographic helpers. Pure functions, no Spring. */
public final class Geo {

    public static final double EARTH_RADIUS_KM = 6371.0088;
    private static final double KM_PER_DEGREE_LAT = 111.32;

    private Geo() {}

    /** Great-circle distance between two points in kilometres. */
    public static double haversineKm(GeoPoint a, GeoPoint b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.lat()))
                        * Math.cos(Math.toRadians(b.lat()))
                        * Math.sin(dLng / 2)
                        * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1.0, Math.sqrt(h)));
    }

    /** A random point uniformly distributed within {@code maxKm} of {@code center}. */
    public static GeoPoint jitter(GeoPoint center, double maxKm) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double distanceKm = maxKm * Math.sqrt(random.nextDouble());
        double bearing = random.nextDouble(0, 2 * Math.PI);
        double cosLat = Math.max(0.01, Math.cos(Math.toRadians(center.lat())));
        double lat = center.lat() + (distanceKm / KM_PER_DEGREE_LAT) * Math.cos(bearing);
        double lng = center.lng() + (distanceKm / (KM_PER_DEGREE_LAT * cosLat)) * Math.sin(bearing);
        return new GeoPoint(Math.max(-90, Math.min(90, lat)), normalizeLng(lng));
    }

    private static double normalizeLng(double lng) {
        double normalized = ((lng + 180) % 360 + 360) % 360 - 180;
        return normalized == -180 ? 180 : normalized;
    }
}
