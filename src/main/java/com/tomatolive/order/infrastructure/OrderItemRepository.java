package com.tomatolive.order.infrastructure;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderItemRepository {

    private final JdbcClient jdbc;

    public OrderItemRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insertAll(UUID orderId, List<OrderItemRow> items) {
        for (OrderItemRow item : items) {
            jdbc.sql("INSERT INTO order_items (order_id, name, qty, price) VALUES (:orderId, :name, :qty, :price)")
                    .param("orderId", orderId)
                    .param("name", item.name())
                    .param("qty", item.qty())
                    .param("price", item.price())
                    .update();
        }
    }

    public List<OrderItemRow> findByOrderId(UUID orderId) {
        return jdbc.sql("SELECT name, qty, price FROM order_items WHERE order_id = :orderId ORDER BY id")
                .param("orderId", orderId)
                .query((rs, n) -> new OrderItemRow(rs.getString("name"), rs.getInt("qty"), rs.getBigDecimal("price")))
                .list();
    }
}
