package com.tomatolive.dispatch.application;

public record DispatchState(boolean pendingOffer, long expiredOffers, int onlineRidersNearby) {}
