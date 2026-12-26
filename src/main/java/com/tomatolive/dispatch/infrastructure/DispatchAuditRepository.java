package com.tomatolive.dispatch.infrastructure;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Writes dispatch milestones into the order timeline (order_events), used by support and debugging. */
@Repository
public class DispatchAuditRepository {

    private final JdbcClient jdbc;

    public DispatchAuditRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void append(UUID orderId, String type, UUID riderId, String actorRole, String detail) {
        jdbc.sql("""
                        INSERT INTO order_events (order_id, type, actor_id, actor_role, detail)
                        VALUES (:orderId, :type, :riderId, :actorRole, :detail)
                        """)
                .param("orderId", orderId)
                .param("type", type)
                .param("riderId", riderId)
                .param("actorRole", actorRole)
                .param("detail", detail)
                .update();
    }
}
