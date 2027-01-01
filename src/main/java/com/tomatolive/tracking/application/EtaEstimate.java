package com.tomatolive.tracking.application;

/** phase: AWAITING_RESTAURANT, PREPARING, AWAITING_RIDER, RIDER_TO_RESTAURANT, TO_CUSTOMER, DELIVERED, CANCELLED */
public record EtaEstimate(long seconds, String phase) {}
