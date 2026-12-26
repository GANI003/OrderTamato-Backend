package com.tomatolive.dispatch.infrastructure;

import java.util.UUID;

public record OfferRef(UUID offerId, UUID orderId, UUID riderId) {}
