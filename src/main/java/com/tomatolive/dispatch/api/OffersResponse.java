package com.tomatolive.dispatch.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** {"offers":[{"offer_id","order_id","expires_at"}]} — offer_id and order_id are the names the tests expect. */
public record OffersResponse(List<OfferView> offers) {

    public record OfferView(UUID offerId, UUID orderId, OffsetDateTime expiresAt) {}
}
