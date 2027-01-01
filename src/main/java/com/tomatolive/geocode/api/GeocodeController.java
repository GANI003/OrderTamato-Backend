package com.tomatolive.geocode.api;

import com.tomatolive.geocode.application.GeocodeResult;
import com.tomatolive.geocode.application.GeocodingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Geocoding")
public class GeocodeController {

    private final GeocodingService geocoding;

    public GeocodeController(GeocodingService geocoding) {
        this.geocoding = geocoding;
    }

    @PostMapping("/api/geocode")
    @Operation(summary = "Turn a place name into {lat,lng} for use in POST /api/orders' drop field")
    public GeocodeResponse geocode(@Valid @RequestBody GeocodeRequest request) {
        GeocodeResult result = geocoding.geocode(request.query());
        return new GeocodeResponse(result.lat(), result.lng(), result.displayName());
    }
}