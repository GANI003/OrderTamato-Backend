package com.tomatolive.dispatch.infrastructure;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.order.domain.OrderStatus;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The few order columns dispatch needs, plus the conditional rider assignment. */
@Repository
public class DispatchOrderRepository {

    private final JdbcClient jdbc;

    public DispatchOrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<OrderDispatchView> find(UUID orderId) {
        return jdbc.sql("""
                        SELECT o.id, o.status, o.rider_id, o.restaurant_id, r.lat, r.lng
                        FROM orders o JOIN restaurants r ON r.id = o.restaurant_id
                        WHERE o.id = :id
                        """)
                .param("id", orderId)
                .query((rs, n) -> new OrderDispatchView(
                        rs.getObject("id", UUID.class),
                        OrderStatus.valueOf(rs.getString("status")),
                        rs.getObject("rider_id", UUID.class),
                        rs.getObject("restaurant_id", UUID.class),
                        new GeoPoint(rs.getDouble("lat"), rs.getDouble("lng"))))
                .optional();
    }

    /** Never two riders for one order: only succeeds while the order is READY and has no rider. */
    public int assignRiderIfUnassigned(UUID orderId, UUID riderId) {
        return jdbc.sql("""
                        UPDATE orders SET rider_id = :riderId, assigned_at = now(), updated_at = now()
                        WHERE id = :orderId AND rider_id IS NULL AND status = 'READY'
                        """)
                .param("orderId", orderId)
                .param("riderId", riderId)
                .update();
    }

    /** Riders who already hold a not-yet-picked-up order from this restaurant (batching bonus). */
    public Set<UUID> ridersWaitingAt(UUID restaurantId) {
        return new HashSet<>(jdbc.sql("""
                        SELECT DISTINCT rider_id FROM orders
                        WHERE restaurant_id = :restaurantId AND status = 'READY' AND rider_id IS NOT NULL
                        """)
                .param("restaurantId", restaurantId)
                .query((rs, n) -> rs.getObject("rider_id", UUID.class))
                .list());
    }
}
