package com.tomatolive.support.application;

/** Deterministic delay categories. The AI may phrase them, but code decides which one applies. */
public enum DelayReason {
    CANCELLED("The order was cancelled."),
    DELIVERED("The order has been delivered."),
    PAYMENT_PENDING("We have not received the payment yet, so the restaurant cannot start."),
    RESTAURANT_NOT_CONFIRMED("The restaurant has not confirmed the order yet."),
    KITCHEN_DELAY("The restaurant is taking longer than usual to prepare it."),
    RIDERS_NOT_RESPONDING("Nearby riders have not accepted the delivery in time, so we are offering it to the next rider."),
    NO_RIDER_NEARBY("No rider is free near the restaurant right now; we keep trying every few seconds."),
    RIDER_OFFLINE("The rider's location has not updated for over a minute."),
    TRAFFIC_OR_ROUTE_DELAY("The rider is on the way but slower than expected."),
    ON_TIME("Everything is on schedule.");

    private final String description;

    DelayReason(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}
