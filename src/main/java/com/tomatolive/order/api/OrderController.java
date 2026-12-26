package com.tomatolive.order.api;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.order.application.CreateOrderResult;
import com.tomatolive.order.application.OrderQueryService;
import com.tomatolive.order.application.OrderService;
import com.tomatolive.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders")
public class OrderController {

    private final OrderService orders;
    private final OrderQueryService queries;

    public OrderController(OrderService orders, OrderQueryService queries) {
        this.orders = orders;
        this.queries = queries;
    }

    @PostMapping
    @Operation(summary = "Place an order (customer). Same Idempotency-Key returns the same order.")
    public ResponseEntity<OrderResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest body) {
        CreateOrderResult result = orders.create(CurrentUser.from(jwt), idempotencyKey, body);
        OrderResponse response = queries.toResponse(result.order());
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(HttpStatus.CREATED)
                .header("Location", "/api/orders/" + response.id());
        if (result.replayed()) {
            builder.header("Idempotent-Replayed", "true");
        }
        return builder.body(response);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an order (owner customer, its restaurant, assigned rider, admin)")
    public OrderResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return queries.getForUser(CurrentUser.from(jwt), id);
    }

    @PostMapping("/{id}/status")
    @Operation(summary = "Move an order through PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED, or CANCELLED")
    public OrderResponse changeStatus(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody StatusChangeRequest body) {
        OrderStatus target = OrderStatus.parse(body.status())
                .orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown status '" + body.status() + "'"));
        return queries.toResponse(orders.changeStatus(CurrentUser.from(jwt), id, target, body.reason()));
    }
}
