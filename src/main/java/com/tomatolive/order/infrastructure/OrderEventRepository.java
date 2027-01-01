package com.tomatolive.order.infrastructure;

import com.tomatolive.common.security.Role;
import com.tomatolive.order.domain.OrderStatus;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Append-only audit trail per order. Later used by the AI support timeline tool. */
@Repository
public class OrderEventRepository {

    private final JdbcClient jdbc;

    public OrderEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void append(
            UUID orderId, String type, OrderStatus from, OrderStatus to, UUID actorId, Role actorRole, String detail) {
        jdbc.sql("""
                        INSERT INTO order_events (order_id, type, from_status, to_status, actor_id, actor_role, detail)
                        VALUES (:orderId, :type, :from, :to, :actorId, :actorRole, :detail)
                        """)
                .param("orderId", orderId)
                .param("type", type)
                .param("from", from == null ? null : from.name(), Types.VARCHAR)
                .param("to", to == null ? null : to.name(), Types.VARCHAR)
                .param("actorId", actorId, Types.OTHER)
                .param("actorRole", actorRole == null ? null : actorRole.name(), Types.VARCHAR)
                .param("detail", detail, Types.VARCHAR)
                .update();
    }

    public List<OrderEventRow> findByOrderId(UUID orderId) {
        return jdbc.sql("""
                        SELECT type, from_status, to_status, actor_role, detail, created_at
                        FROM order_events WHERE order_id = :orderId ORDER BY created_at, id
                        """)
                .param("orderId", orderId)
                .query((rs, n) -> new OrderEventRow(
                        rs.getString("type"),
                        rs.getString("from_status"),
                        rs.getString("to_status"),
                        rs.getString("actor_role"),
                        rs.getString("detail"),
                        rs.getObject("created_at", OffsetDateTime.class)))
                .list();
    }
}
