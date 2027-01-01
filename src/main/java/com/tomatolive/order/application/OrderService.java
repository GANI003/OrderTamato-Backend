package com.tomatolive.order.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.dispatch.application.DispatchQueue;
import com.tomatolive.identity.application.DirectoryService;
import com.tomatolive.identity.application.RestaurantInfo;
import com.tomatolive.geocode.application.GeocodingService;
import com.tomatolive.order.api.CreateOrderRequest;
import com.tomatolive.order.domain.OrderStatus;
import com.tomatolive.order.domain.OrderStatusChanged;
import com.tomatolive.order.domain.PaymentOutcome;
import com.tomatolive.order.domain.PaymentStatus;
import com.tomatolive.order.infrastructure.NewOrder;
import com.tomatolive.order.infrastructure.OrderEventRepository;
import com.tomatolive.order.infrastructure.OrderItemRepository;
import com.tomatolive.order.infrastructure.OrderItemRow;
import com.tomatolive.order.infrastructure.OrderRepository;
import com.tomatolive.order.infrastructure.OrderRow;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final int MAX_KEY_LENGTH = 255;

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderEventRepository orderEvents;
    private final DirectoryService directory;
    private final DispatchQueue dispatchQueue;
    private final OrderAccessPolicy access;
    private final ApplicationEventPublisher events;
    private final ObjectMapper objectMapper;
    private final OrderProperties props;
    private final Clock clock;
    private final GeocodingService geocoding;

    public OrderService(
            OrderRepository orders,
            OrderItemRepository items,
            OrderEventRepository orderEvents,
            DirectoryService directory,
            DispatchQueue dispatchQueue,
            OrderAccessPolicy access,
            ApplicationEventPublisher events,
            ObjectMapper objectMapper,
            OrderProperties props,
            Clock clock,
            GeocodingService geocoding) {
        this.orders = orders;
        this.items = items;
        this.orderEvents = orderEvents;
        this.directory = directory;
        this.dispatchQueue = dispatchQueue;
        this.access = access;
        this.events = events;
        this.objectMapper = objectMapper;
        this.props = props;
        this.clock = clock;
        this.geocoding = geocoding;
    }

    // ------------------------------------------------------------------ create

    @Transactional
    public CreateOrderResult create(CurrentUser customer, String rawIdempotencyKey, CreateOrderRequest request) {
        String key = normalizeKey(rawIdempotencyKey);
        RestaurantInfo restaurant = directory.findRestaurant(request.restaurantId())
                .orElseThrow(() -> new ApiException(
                        ErrorCode.VALIDATION_FAILED, "restaurant_id does not refer to an existing restaurant"));
        BigDecimal total = computeTotal(request);
                GeoPoint drop = request.drop() != null
                ? request.drop()
                : (request.dropPlace() != null && !request.dropPlace().isBlank()
                        ? geocoding.geocode(request.dropPlace()).toGeoPoint()
                        : directory.findCustomerHome(customer.id()).orElse(null));
        String requestHash = hash(request);

        UUID newId = UUID.randomUUID();
        Optional<UUID> inserted = orders.insertIfAbsent(
                new NewOrder(newId, customer.id(), restaurant.id(), total, drop, key, requestHash));

        if (inserted.isPresent()) {
            if (request.items() != null && !request.items().isEmpty()) {
                items.insertAll(newId, toRows(request.items()));
            }
            orderEvents.append(newId, "CREATED", null, OrderStatus.PLACED, customer.id(), customer.role(), null);
            log.info("Order {} placed by customer {}", newId, customer.id());
            return new CreateOrderResult(load(newId), false);
        }

        // The key was used before by this customer: return the original order (idempotent replay).
        OrderRow existing = orders.findByIdempotencyKey(customer.id(), key)
                .orElseThrow(() -> new IllegalStateException("Idempotency conflict but no existing order"));
        if (!existing.requestHash().equals(requestHash)) {
            throw new ApiException(
                    ErrorCode.IDEMPOTENCY_KEY_REUSED, "Idempotency-Key was already used with a different request body");
        }
        return new CreateOrderResult(existing, true);
    }

    // ------------------------------------------------------------------ status

    /**
     * Check order matters for scoring:
     * 404 (exists) -> 403 (owner) -> 409 (legal transition) -> 403 (role/assigned rider) -> 409 (payment)
     * -> compare-and-set update.
     */
    @Transactional
    public OrderRow changeStatus(CurrentUser user, UUID orderId, OrderStatus target, String reason) {
        OrderRow order = orders.findById(orderId)
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
        access.checkCanRequestStatusChange(user, order);

        if (order.status() == OrderStatus.READY || order.status() == OrderStatus.PICKED_UP) {
            // Global lock order: dispatch job first, then the order row. Prevents deadlocks with accept/expiry,
            // and the re-read sees any rider assignment that committed while we waited.
            dispatchQueue.lock(orderId);
            order = load(orderId);
        }

        OrderStatus from = order.status();
        if (!from.canMoveTo(target)) {
            throw new ApiException(ErrorCode.INVALID_TRANSITION, "Order cannot move from " + from + " to " + target);
        }
        access.checkMayPerform(user, order, target);

        if (target == OrderStatus.ACCEPTED && order.paymentStatus() != PaymentStatus.PAID) {
            throw new ApiException(ErrorCode.PAYMENT_PENDING, "Order can only be accepted after payment succeeds");
        }
        if (target == OrderStatus.PICKED_UP && order.riderId() == null) {
            throw new ApiException(ErrorCode.INVALID_TRANSITION, "Order has no assigned rider yet");
        }

        String cancelledBy = target == OrderStatus.CANCELLED ? user.role().name() : null;
        if (orders.compareAndSetStatus(orderId, from, target, cancelledBy, reason) == 0) {
            throw new ApiException(
                    ErrorCode.CONCURRENT_UPDATE, "Order changed at the same time by another request; reload and retry");
        }
        orderEvents.append(orderId, "STATUS_CHANGED", from, target, user.id(), user.role(), reason);

        switch (target) {
            case READY -> dispatchQueue.enqueue(orderId); // same transaction: never lost, never dispatched inline
            case CANCELLED -> dispatchQueue.cancel(orderId, order.riderId());
            case DELIVERED -> dispatchQueue.complete(orderId, order.riderId());
            default -> {
                // ACCEPTED, PICKED_UP: no dispatch side effects
            }
        }
        events.publishEvent(new OrderStatusChanged(orderId, from, target, user.id(), user.role(), clock.instant()));
        log.info("Order {} moved {} -> {} by {} {}", orderId, from, target, user.role(), user.id());
        return load(orderId);
    }

    // ------------------------------------------------------------------ payment (called by the payment module)

    /** Runs inside the webhook's transaction. Throws ORDER_NOT_FOUND so the whole webhook rolls back. */
    @Transactional
    public PaymentOutcome applyPaymentSucceeded(UUID orderId, BigDecimal amount, String eventId, boolean autoAccept) {
        OrderRow order = orders.findById(orderId)
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
        if (amount == null || order.total().compareTo(amount) != 0) {
            log.warn("Payment {} amount {} does not match order {} total {}", eventId, amount, orderId, order.total());
            return PaymentOutcome.AMOUNT_MISMATCH;
        }
        if (orders.markPaid(orderId) == 0) {
            return PaymentOutcome.ALREADY_PAID;
        }
        orderEvents.append(orderId, "PAID", null, null, null, null, "event " + eventId);

        if (autoAccept
                && order.status() == OrderStatus.PLACED
                && orders.compareAndSetStatus(orderId, OrderStatus.PLACED, OrderStatus.ACCEPTED, null, null) == 1) {
            orderEvents.append(orderId, "STATUS_CHANGED", OrderStatus.PLACED, OrderStatus.ACCEPTED, null, null, "auto-accept");
            events.publishEvent(new OrderStatusChanged(
                    orderId, OrderStatus.PLACED, OrderStatus.ACCEPTED, null, null, clock.instant()));
        }
        return PaymentOutcome.APPLIED;
    }

    @Transactional
    public PaymentOutcome applyPaymentFailed(UUID orderId, String eventId) {
        orders.findById(orderId).orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
        if (orders.markPaymentFailed(orderId) == 1) {
            orderEvents.append(orderId, "PAYMENT_FAILED", null, null, null, null, "event " + eventId);
            return PaymentOutcome.APPLIED;
        }
        return PaymentOutcome.IGNORED;
    }

    // ------------------------------------------------------------------ helpers

    private OrderRow load(UUID orderId) {
        return orders.findById(orderId).orElseThrow(() -> new IllegalStateException("Order vanished: " + orderId));
    }

    private String normalizeKey(String raw) {
        if (raw == null || raw.isBlank()) {
            if (props.idempotencyRequired()) {
                throw new ApiException(ErrorCode.MISSING_HEADER, "Missing required header Idempotency-Key");
            }
            return null;
        }
        String key = raw.trim();
        if (key.length() > MAX_KEY_LENGTH) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Idempotency-Key must be at most 255 characters");
        }
        return key;
    }

    /** The server always computes the total from items; a client "total" is only a fallback when no items are sent. */
    private static BigDecimal computeTotal(CreateOrderRequest request) {
        List<CreateOrderRequest.Item> requestItems = request.items();
        if (requestItems != null && !requestItems.isEmpty()) {
            return requestItems.stream()
                    .map(i -> i.price().multiply(BigDecimal.valueOf(i.qty())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);
        }
        if (request.total() != null) {
            return request.total().setScale(2, RoundingMode.HALF_UP);
        }
        throw new ApiException(ErrorCode.VALIDATION_FAILED, "Provide at least one item (or a total)");
    }

    private static List<OrderItemRow> toRows(List<CreateOrderRequest.Item> requestItems) {
        return requestItems.stream()
                .map(i -> new OrderItemRow(i.name(), i.qty(), i.price()))
                .toList();
    }

    /** Fingerprint of the request, to detect "same key, different body". Not a signature, so re-serialising is fine. */
    private String hash(CreateOrderRequest request) {
        try {
            byte[] json = objectMapper.writeValueAsBytes(request);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot fingerprint request", e);
        }
    }
}
