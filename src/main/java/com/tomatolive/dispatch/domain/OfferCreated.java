package com.tomatolive.dispatch.domain;

import java.util.UUID;

public record OfferCreated(UUID orderId, UUID offerId, UUID riderId) {}
