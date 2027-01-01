package com.tomatolive.location.api;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.location.application.LocationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Riders")
public class LocationController {

    private final LocationService locations;

    public LocationController(LocationService locations) {
        this.locations = locations;
    }

    @PostMapping("/api/riders/{riderId}/location")
    @Operation(summary = "Rider location ping (every ~5 s). Stored in Redis only.")
    public LocationResponse ping(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID riderId, @Valid @RequestBody LocationRequest body) {
        CurrentUser user = CurrentUser.from(jwt);
        if (!user.id().equals(riderId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Riders can only report their own location");
        }
        Instant at = locations.record(riderId, new GeoPoint(body.lat(), body.lng()));
        return new LocationResponse(riderId, true, at);
    }
}
