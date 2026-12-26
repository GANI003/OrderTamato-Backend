package com.tomatolive.tracking.application;

import com.tomatolive.common.geo.Geo;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.order.domain.OrderStatus;
import java.time.Duration;
import java.time.Instant;

/**
 * Pure function, no Spring, fully unit-tested.
 *
 * PLACED            : prep + assign buffer + restaurant->drop
 * ACCEPTED          : remaining prep + assign buffer + restaurant->drop
 * READY, no rider   : assign buffer + rider approach + restaurant->drop
 * READY, rider      : rider->restaurant + pickup handling + restaurant->drop
 * PICKED_UP         : rider->drop
 */
public final class EtaCalculator {

    private final EtaProperties props;

    public EtaCalculator(EtaProperties props) {
        this.props = props;
    }

    public EtaEstimate estimate(
            OrderStatus status, Instant acceptedAt, GeoPoint restaurant, GeoPoint drop, GeoPoint rider, Instant now) {
        long restaurantToDrop = travelSeconds(restaurant, drop);
        return switch (status) {
            case PLACED -> new EtaEstimate(
                    props.defaultPrep().toSeconds() + props.assignBuffer().toSeconds() + restaurantToDrop,
                    "AWAITING_RESTAURANT");
            case ACCEPTED -> new EtaEstimate(
                    remainingPrep(acceptedAt, now) + props.assignBuffer().toSeconds() + restaurantToDrop, "PREPARING");
            case READY -> rider == null
                    ? new EtaEstimate(
                            props.assignBuffer().toSeconds() + props.riderApproach().toSeconds() + restaurantToDrop,
                            "AWAITING_RIDER")
                    : new EtaEstimate(
                            travelSeconds(rider, restaurant) + props.pickupHandling().toSeconds() + restaurantToDrop,
                            "RIDER_TO_RESTAURANT");
            case PICKED_UP -> new EtaEstimate(
                    rider == null ? restaurantToDrop : travelSeconds(rider, drop), "TO_CUSTOMER");
            case DELIVERED -> new EtaEstimate(0, "DELIVERED");
            case CANCELLED -> new EtaEstimate(0, "CANCELLED");
        };
    }

    long travelSeconds(GeoPoint from, GeoPoint to) {
        if (from == null || to == null) {
            return 0;
        }
        double km = Geo.haversineKm(from, to) * props.roadFactor();
        return Math.round(km / props.avgSpeedKmph() * 3600);
    }

    private long remainingPrep(Instant acceptedAt, Instant now) {
        if (acceptedAt == null) {
            return props.defaultPrep().toSeconds();
        }
        long elapsed = Duration.between(acceptedAt, now).toSeconds();
        return Math.max(0, props.defaultPrep().toSeconds() - elapsed);
    }
}
