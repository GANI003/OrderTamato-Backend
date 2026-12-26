package com.tomatolive.support.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.common.security.Role;
import com.tomatolive.dispatch.application.DispatchState;
import com.tomatolive.dispatch.application.DispatchStateQuery;
import com.tomatolive.identity.application.DirectoryService;
import com.tomatolive.identity.application.RestaurantInfo;
import com.tomatolive.location.application.LocationStore;
import com.tomatolive.location.application.RiderPosition;
import com.tomatolive.order.application.OrderQueryService;
import com.tomatolive.order.infrastructure.OrderRow;
import com.tomatolive.support.llm.ToolBox;
import com.tomatolive.tracking.application.EtaEstimate;
import com.tomatolive.tracking.application.EtaService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The functions the LLM may call. Bound to ONE caller: the caller's identity comes from the JWT,
 * never from the model's arguments, so prompt injection cannot read someone else's order.
 */
public final class SupportTools implements ToolBox {

    private final CurrentUser user;
    private final OrderQueryService orders;
    private final DispatchStateQuery dispatchState;
    private final LocationStore locations;
    private final DirectoryService directory;
    private final EtaService eta;
    private final Duration expectedPrep;
    private final Clock clock;
    private final ObjectMapper json;
    private final List<String> used = new ArrayList<>();

    SupportTools(
            CurrentUser user,
            OrderQueryService orders,
            DispatchStateQuery dispatchState,
            LocationStore locations,
            DirectoryService directory,
            EtaService eta,
            Duration expectedPrep,
            Clock clock,
            ObjectMapper json) {
        this.user = user;
        this.orders = orders;
        this.dispatchState = dispatchState;
        this.locations = locations;
        this.directory = directory;
        this.eta = eta;
        this.expectedPrep = expectedPrep;
        this.clock = clock;
        this.json = json;
    }

    // ------------------------------------------------------------------ code path (always used)

    public Optional<OrderRow> accessibleOrder(UUID orderId) {
        return orders.find(orderId).filter(o -> user.is(Role.ADMIN) || o.customerId().equals(user.id()));
    }

    public Optional<OrderRow> latestOrder() {
        return orders.recentForCustomer(user.id(), 1).stream().findFirst();
    }

    public OrderFacts facts(OrderRow order) {
        GeoPoint restaurant = directory.findRestaurant(order.restaurantId()).map(RestaurantInfo::location).orElse(null);
        DispatchState state = dispatchState.stateFor(order.id(), restaurant);
        Boolean riderOnline = order.riderId() == null
                ? null
                : locations.find(order.riderId()).map(RiderPosition::online).orElse(false);
        EtaEstimate estimate = eta.estimate(order);
        DelayReason reason = DelayClassifier.classify(new DelayFacts(
                order.status(),
                order.paymentStatus(),
                toInstant(order.createdAt()),
                toInstant(order.acceptedAt()),
                toInstant(order.pickedUpAt()),
                order.riderId() != null,
                riderOnline,
                state.expiredOffers(),
                state.onlineRidersNearby(),
                expectedPrep,
                clock.instant()));
        return new OrderFacts(
                order.id(),
                order.status().name(),
                order.paymentStatus().name(),
                reason,
                estimate.seconds(),
                estimate.phase(),
                order.riderId() != null,
                riderOnline,
                state.expiredOffers(),
                state.onlineRidersNearby());
    }

    public List<String> used() {
        return List.copyOf(used);
    }

    // ------------------------------------------------------------------ LLM tool interface

    @Override
    public ArrayNode definitions() {
        ArrayNode tools = json.createArrayNode();
        tools.add(tool("list_my_orders", "List the customer's most recent orders (id, status, created_at).", false));
        tools.add(tool("get_order_status", "Current status, payment status and milestone timestamps of an order.", true));
        tools.add(tool("get_order_timeline", "Chronological events of an order (status changes, offers, assignment).", true));
        tools.add(tool("get_dispatch_state", "Rider search state: pending offer, expired offers, online riders nearby.", true));
        tools.add(tool("get_rider_location", "Assigned rider's last position and seconds since the last ping.", true));
        tools.add(tool("get_eta", "Estimated seconds until delivery and the current delivery phase.", true));
        tools.add(tool("classify_delay", "The system's delay reason code for this order, with a description.", true));
        return tools;
    }

    @Override
    public String execute(String name, String argumentsJson) {
        used.add(name);
        try {
            if ("list_my_orders".equals(name)) {
                ArrayNode list = json.createArrayNode();
                if (user.is(Role.CUSTOMER)) {
                    orders.recentForCustomer(user.id(), 5).forEach(o -> list.addObject()
                            .put("order_id", o.id().toString())
                            .put("status", o.status().name())
                            .put("created_at", String.valueOf(o.createdAt())));
                }
                return json.createObjectNode().set("orders", list).toString();
            }
            JsonNode args = json.readTree(argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson);
            UUID orderId = UUID.fromString(args.path("order_id").asText());
            Optional<OrderRow> maybeOrder = accessibleOrder(orderId);
            if (maybeOrder.isEmpty()) {
                return "{\"error\":\"order not found or not yours\"}";
            }
            OrderRow order = maybeOrder.get();
            return switch (name) {
                case "get_order_status" -> orderStatus(order).toString();
                case "get_order_timeline" -> timeline(order).toString();
                case "get_dispatch_state" -> dispatch(order).toString();
                case "get_rider_location" -> riderLocation(order).toString();
                case "get_eta" -> {
                    EtaEstimate e = eta.estimate(order);
                    yield json.createObjectNode().put("eta_seconds", e.seconds()).put("phase", e.phase()).toString();
                }
                case "classify_delay" -> {
                    DelayReason reason = facts(order).delayReason();
                    yield json.createObjectNode()
                            .put("delay_reason", reason.name())
                            .put("description", reason.description())
                            .toString();
                }
                default -> "{\"error\":\"unknown tool\"}";
            };
        } catch (Exception e) {
            return "{\"error\":\"invalid arguments\"}";
        }
    }

    private ObjectNode orderStatus(OrderRow o) {
        return json.createObjectNode()
                .put("order_id", o.id().toString())
                .put("status", o.status().name())
                .put("payment_status", o.paymentStatus().name())
                .put("rider_assigned", o.riderId() != null)
                .put("created_at", String.valueOf(o.createdAt()))
                .put("accepted_at", String.valueOf(o.acceptedAt()))
                .put("ready_at", String.valueOf(o.readyAt()))
                .put("picked_up_at", String.valueOf(o.pickedUpAt()))
                .put("delivered_at", String.valueOf(o.deliveredAt()))
                .put("cancelled_at", String.valueOf(o.cancelledAt()));
    }

    private ObjectNode timeline(OrderRow o) {
        ArrayNode events = json.createArrayNode();
        orders.timeline(o.id()).forEach(e -> events.addObject()
                .put("type", e.type())
                .put("from", e.fromStatus())
                .put("to", e.toStatus())
                .put("by", e.actorRole())
                .put("at", String.valueOf(e.createdAt())));
        return (ObjectNode) json.createObjectNode().set("events", events);
    }

    private ObjectNode dispatch(OrderRow o) {
        OrderFacts f = facts(o);
        return json.createObjectNode()
                .put("rider_assigned", f.riderAssigned())
                .put("expired_offers", f.expiredOffers())
                .put("online_riders_nearby", f.onlineRidersNearby());
    }

    private ObjectNode riderLocation(OrderRow o) {
        ObjectNode node = json.createObjectNode();
        if (o.riderId() == null) {
            return node.put("rider_assigned", false);
        }
        locations.find(o.riderId()).ifPresentOrElse(
                p -> node.put("rider_assigned", true)
                        .put("lat", p.point().lat())
                        .put("lng", p.point().lng())
                        .put("online", p.online())
                        .put("seconds_since_last_ping",
                                Duration.between(p.lastSeenAt(), clock.instant()).toSeconds()),
                () -> node.put("rider_assigned", true).put("online", false));
        return node;
    }

    private ObjectNode tool(String name, String description, boolean needsOrderId) {
        ObjectNode fn = json.createObjectNode();
        fn.put("type", "function");
        ObjectNode function = fn.putObject("function");
        function.put("name", name);
        function.put("description", description);
        ObjectNode parameters = function.putObject("parameters");
        parameters.put("type", "object");
        ObjectNode properties = parameters.putObject("properties");
        if (needsOrderId) {
            properties.putObject("order_id").put("type", "string").put("description", "The order id (UUID)");
            parameters.putArray("required").add("order_id");
        }
        return fn;
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
