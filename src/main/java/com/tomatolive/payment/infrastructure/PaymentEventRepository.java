package com.tomatolive.payment.infrastructure;

import com.tomatolive.payment.application.PaymentEvent;
import java.sql.Types;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentEventRepository {

    private final JdbcClient jdbc;

    public PaymentEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The event id is the primary key, so a replay inserts nothing.
     * Concurrent identical events: the second waits for the first to commit, then sees the conflict.
     *
     * @return true if this is the first time we see this event
     */
    public boolean insertIfAbsent(PaymentEvent event) {
        return jdbc.sql("""
                        INSERT INTO payment_events (event_id, type, order_id, amount, outcome)
                        VALUES (:id, :type, :orderId, :amount, 'RECEIVED')
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                        .param("id", event.id())
                        .param("type", event.type())
                        .param("orderId", event.orderId(), Types.OTHER)
                        .param("amount", event.amount(), Types.NUMERIC)
                        .update()
                == 1;
    }

    public void setOutcome(String eventId, String outcome) {
        jdbc.sql("UPDATE payment_events SET outcome = :outcome WHERE event_id = :id")
                .param("outcome", outcome)
                .param("id", eventId)
                .update();
    }
}
