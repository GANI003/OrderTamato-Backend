package com.tomatolive.order.api;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.tomatolive.common.geo.GeoPoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * {"restaurant_id", "items":[{"name","qty","price"}], "drop":{"lat","lng"}}.
 * Lenient on purpose (the brief does not fix this body): unknown fields are ignored, camelCase aliases
 * are accepted, and "total" is used only when no items are sent.
 */
public record CreateOrderRequest(
        @NotNull @JsonAlias("restaurantId") UUID restaurantId,
        @Size(max = 50) List<@Valid @NotNull Item> items,
        @Valid GeoPoint drop,
        @Size(max = 200) String dropPlace,
        @DecimalMin("0.0") @Digits(integer = 10, fraction = 2) BigDecimal total) {

    public record Item(
            @NotBlank @Size(max = 120) String name,
            @NotNull @Min(1) @Max(100) @JsonAlias({"quantity"}) Integer qty,
            @NotNull @DecimalMin("0.0") @Digits(integer = 8, fraction = 2) BigDecimal price) {}
}
