package com.tomatolive.order.infrastructure;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.order.domain.OrderStatus;
import com.tomatolive.order.domain.PaymentStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {

    private static final String COLUMNS = """
            id, customer_id, restaurant_id, rider_id, status, payment_status, total, drop_lat, drop_lng,
            request_hash, created_at, updated_at, paid_at, accepted_at, ready_at, assigned_at,
            picked_up_at, delivered_at, cancelled_at
            """;

    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts the order unless this customer already used this idempotency key.
     * The partial unique index serialises concurrent requests with the same key: exactly one insert wins.
     *
     * @return the new id, or empty if the key was already used
     */
    public Optional<UUID> insertIfAbsent(NewOrder order) {
        return jdbc.sql("""
                        INSERT INTO orders (id, customer_id, restaurant_id, status, payment_status, total,
                                            drop_lat, drop_lng, idempotency_key, request_hash)
                        VALUES (:id, :customerId, :restaurantId, 'PLACED', 'PENDING', :total,
                                :dropLat, :dropLng, :idempotencyKey, :requestHash)
                        ON CONFLICT (customer_id, idempotency_key) WHERE idempotency_key IS NOT NULL
                        DO NOTHING
                        RETURNING id
                        """)
                .param("id", order.id())
                .param("customerId", order.customerId())
                .param("restaurantId", order.restaurantId())
                .param("total", order.total())
                .param("dropLat", order.drop() == null ? null : order.drop().lat(), Types.DOUBLE)
                .param("dropLng", order.drop() == null ? null : order.drop().lng(), Types.DOUBLE)
                .param("idempotencyKey", order.idempotencyKey(), Types.VARCHAR)
                .param("requestHash", order.requestHash(), Types.CHAR)
                .query((rs, n) -> rs.getObject("id", UUID.class))
                .optional();
    }

    public Optional<OrderRow> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE id = :id")
                .param("id", id)
                .query(OrderRepository::mapRow)
                .optional();
    }

    public Optional<OrderRow> findByIdempotencyKey(UUID customerId, String idempotencyKey) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE customer_id = :customerId AND idempotency_key = :key")
                .param("customerId", customerId)
                .param("key", idempotencyKey)
                .query(OrderRepository::mapRow)
                .optional();
    }

    /**
     * Compare-and-set: only succeeds if the order is still in {@code from}.
     * Two concurrent requests cannot both move the same order; the loser gets 0 rows.
     */
    public int compareAndSetStatus(UUID id, OrderStatus from, OrderStatus to, String cancelledBy, String reason) {
        return jdbc.sql("""
                        UPDATE orders
                        SET status = :to,
                            updated_at   = now(),
                            accepted_at  = CASE WHEN :to = 'ACCEPTED'  THEN now() ELSE accepted_at  END,
                            ready_at     = CASE WHEN :to = 'READY'     THEN now() ELSE ready_at     END,
                            picked_up_at = CASE WHEN :to = 'PICKED_UP' THEN now() ELSE picked_up_at END,
                            delivered_at = CASE WHEN :to = 'DELIVERED' THEN now() ELSE delivered_at END,
                            cancelled_at = CASE WHEN :to = 'CANCELLED' THEN now() ELSE cancelled_at END,
                            cancelled_by = CASE WHEN :to = 'CANCELLED' THEN :cancelledBy ELSE cancelled_by END,
                            cancel_reason = CASE WHEN :to = 'CANCELLED' THEN :reason ELSE cancel_reason END
                        WHERE id = :id AND status = :from
                        """)
                .param("id", id)
                .param("from", from.name())
                .param("to", to.name())
                .param("cancelledBy", cancelledBy, Types.VARCHAR)
                .param("reason", reason, Types.VARCHAR)
                .update();
    }

    public int markPaid(UUID id) {
        return jdbc.sql("""
                        UPDATE orders SET payment_status = 'PAID', paid_at = now(), updated_at = now()
                        WHERE id = :id AND payment_status <> 'PAID'
                        """)
                .param("id", id)
                .update();
    }

    public int markPaymentFailed(UUID id) {
        return jdbc.sql("""
                        UPDATE orders SET payment_status = 'FAILED', updated_at = now()
                        WHERE id = :id AND payment_status = 'PENDING'
                        """)
                .param("id", id)
                .update();
    }

    public List<UUID> activeOrderIdsForRider(UUID riderId) {
        return jdbc.sql("SELECT id FROM orders WHERE rider_id = :riderId AND status IN ('READY','PICKED_UP')")
                .param("riderId", riderId)
                .query((rs, n) -> rs.getObject("id", UUID.class))
                .list();
    }

    public List<OrderRow> findRecentForCustomer(UUID customerId, int limit) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE customer_id = :customerId ORDER BY created_at DESC LIMIT :limit")
                .param("customerId", customerId)
                .param("limit", limit)
                .query(OrderRepository::mapRow)
                .list();
    }

    public Map<String, Long> countByStatus() {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.sql("SELECT status, count(*) AS c FROM orders GROUP BY status ORDER BY status")
                .query((rs, n) -> Map.entry(rs.getString("status"), rs.getLong("c")))
                .list()
                .forEach(e -> counts.put(e.getKey(), e.getValue()));
        return counts;
    }

    private static OrderRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        Double dropLat = nullableDouble(rs, "drop_lat");
        Double dropLng = nullableDouble(rs, "drop_lng");
        return new OrderRow(
                rs.getObject("id", UUID.class),
                rs.getObject("customer_id", UUID.class),
                rs.getObject("restaurant_id", UUID.class),
                rs.getObject("rider_id", UUID.class),
                OrderStatus.valueOf(rs.getString("status")),
                PaymentStatus.valueOf(rs.getString("payment_status")),
                rs.getBigDecimal("total"),
                dropLat == null || dropLng == null ? null : new GeoPoint(dropLat, dropLng),
                rs.getString("request_hash"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class),
                rs.getObject("paid_at", OffsetDateTime.class),
                rs.getObject("accepted_at", OffsetDateTime.class),
                rs.getObject("ready_at", OffsetDateTime.class),
                rs.getObject("assigned_at", OffsetDateTime.class),
                rs.getObject("picked_up_at", OffsetDateTime.class),
                rs.getObject("delivered_at", OffsetDateTime.class),
                rs.getObject("cancelled_at", OffsetDateTime.class));
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
