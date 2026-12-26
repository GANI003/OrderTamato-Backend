package com.tomatolive.dispatch.api;

import java.util.UUID;

public record AcceptOfferResponse(UUID offerId, UUID orderId, UUID riderId, String status) {}
