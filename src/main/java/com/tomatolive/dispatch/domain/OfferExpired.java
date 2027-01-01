package com.tomatolive.dispatch.domain;

import java.util.UUID;

public record OfferExpired(UUID orderId, UUID offerId, UUID riderId) {}
