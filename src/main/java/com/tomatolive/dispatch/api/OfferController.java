package com.tomatolive.dispatch.api;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.common.security.Role;
import com.tomatolive.dispatch.application.OfferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/riders/{riderId}/offers")
@Tag(name = "Riders")
public class OfferController {

    private final OfferService offers;

    public OfferController(OfferService offers) {
        this.offers = offers;
    }

    @GetMapping
    @Operation(summary = "Pending, unexpired offers for this rider")
    public OffersResponse list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID riderId) {
        CurrentUser user = CurrentUser.from(jwt);
        if (!user.is(Role.ADMIN) && !(user.is(Role.RIDER) && user.id().equals(riderId))) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Riders can only see their own offers");
        }
        return new OffersResponse(offers.pendingFor(riderId).stream()
                .map(o -> new OffersResponse.OfferView(o.offerId(), o.orderId(), o.expiresAt()))
                .toList());
    }

    @PostMapping("/{offerId}/accept")
    @Operation(summary = "Accept an offer within 30 s. Exactly one winner per order; late accepts get 409.")
    public AcceptOfferResponse accept(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID riderId, @PathVariable UUID offerId) {
        requireSelf(jwt, riderId);
        OfferService.AcceptResult result = offers.accept(riderId, offerId);
        return new AcceptOfferResponse(result.offerId(), result.orderId(), result.riderId(), "ACCEPTED");
    }

    @PostMapping("/{offerId}/decline")
    @Operation(summary = "Decline an offer so it moves to the next rider immediately")
    public Map<String, Object> decline(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID riderId, @PathVariable UUID offerId) {
        requireSelf(jwt, riderId);
        offers.decline(riderId, offerId);
        return Map.of("offer_id", offerId, "status", "DECLINED");
    }

    private static void requireSelf(Jwt jwt, UUID riderId) {
        if (!CurrentUser.from(jwt).id().equals(riderId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Riders can only act on their own offers");
        }
    }
}
