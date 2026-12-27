package com.tomatolive.order.application;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.geocode.application.GeocodingService;
import com.tomatolive.identity.application.DirectoryService;
import com.tomatolive.identity.application.RestaurantInfo;
import com.tomatolive.order.api.OrderResponse;
import com.tomatolive.order.infrastructure.OrderEventRepository;
import com.tomatolive.order.infrastructure.OrderEventRow;
import com.tomatolive.order.infrastructure.OrderItemRepository;
import com.tomatolive.order.infrastructure.OrderRepository;
import com.tomatolive.order.infrastructure.OrderRow;
import com.tomatolive.tracking.application.EtaEstimate;
import com.tomatolive.tracking.application.EtaService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read side of orders, used by controllers, tracking and AI support. */
@Service
@Transactional(readOnly = true)
public class OrderQueryService {

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderEventRepository orderEvents;
    private final OrderAccessPolicy access;
    private final DirectoryService directory;
    private final EtaService eta;
    private final GeocodingService geocodingService;

    public OrderQueryService(
            OrderRepository orders,
            OrderItemRepository items,
            OrderEventRepository orderEvents,
            OrderAccessPolicy access,
            DirectoryService directory,
            EtaService eta,
            GeocodingService geocodingService) {
        this.orders = orders;
        this.items = items;
        this.orderEvents = orderEvents;
        this.access = access;
        this.directory = directory;
        this.eta = eta;
        this.geocodingService = geocodingService;
    }

    public OrderResponse getForUser(CurrentUser user, UUID orderId) {
        OrderRow order = require(orderId);
        access.checkCanView(user, order);
        return toResponse(order);
    }

    public OrderRow require(UUID orderId) {
        return orders.findById(orderId)
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
    }

    public Optional<OrderRow> find(UUID orderId) {
        return orders.findById(orderId);
    }

    public List<OrderRow> recentForCustomer(UUID customerId, int limit) {
        return orders.findRecentForCustomer(customerId, limit);
    }

    public List<UUID> activeOrderIdsForRider(UUID riderId) {
        return orders.activeOrderIdsForRider(riderId);
    }

    public List<OrderEventRow> timeline(UUID orderId) {
        return orderEvents.findByOrderId(orderId);
    }

    public OrderResponse toResponse(OrderRow order) {
        List<OrderResponse.Item> orderItems = items.findByOrderId(order.id()).stream()
                .map(i -> new OrderResponse.Item(i.name(), i.qty(), i.price()))
                .toList();
        GeoPoint pickupGeoPoint = directory.findRestaurant(order.restaurantId()).map(RestaurantInfo::location).orElse(null);
        String pickup = geocodingService.reverseGeocode(pickupGeoPoint.lat(), pickupGeoPoint.lng());
        String droping = geocodingService.reverseGeocode(order.drop().lat(), order.drop().lng());
        EtaEstimate estimate = eta.estimate(order);
        return new OrderResponse(
                order.id(),
                order.status().name(),
                order.total(),
                order.paymentStatus().name(),
                order.customerId(),
                order.restaurantId(),
                order.riderId(),
                orderItems,
                pickup,
                droping,
                estimate.seconds(),
                estimate.phase(),
                order.createdAt(),
                order.updatedAt());
    }
}
