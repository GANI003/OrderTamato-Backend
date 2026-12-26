package com.tomatolive.dispatch.infrastructure;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** dispatch_jobs is both the queue and the per-order mutex. */
@Repository
public class DispatchJobRepository {

    private final JdbcClient jdbc;

    public DispatchJobRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insertIfAbsent(UUID orderId) {
        jdbc.sql("""
                        INSERT INTO dispatch_jobs (order_id, status, next_attempt_at)
                        VALUES (:orderId, 'QUEUED', now())
                        ON CONFLICT (order_id) DO NOTHING
                        """)
                .param("orderId", orderId)
                .update();
    }

    /** Claims one due job. SKIP LOCKED: other workers skip it instead of waiting, so no job is processed twice. */
    public Optional<DispatchJobRow> claimNextDue() {
        return jdbc.sql("""
                        SELECT order_id, attempts FROM dispatch_jobs
                        WHERE status = 'QUEUED' AND next_attempt_at <= now()
                        ORDER BY next_attempt_at
                        LIMIT 1
                        FOR UPDATE SKIP LOCKED
                        """)
                .query((rs, n) -> new DispatchJobRow(rs.getObject("order_id", UUID.class), rs.getInt("attempts")))
                .optional();
    }

    /** Waits for the per-order lock. Returns the job status, or empty if the order has no job. */
    public Optional<String> lockForOrder(UUID orderId) {
        return jdbc.sql("SELECT status FROM dispatch_jobs WHERE order_id = :orderId FOR UPDATE")
                .param("orderId", orderId)
                .query(String.class)
                .optional();
    }

    /** Takes the per-order lock only if nobody holds it right now. */
    public boolean tryLockForOrder(UUID orderId) {
        return jdbc.sql("SELECT order_id FROM dispatch_jobs WHERE order_id = :orderId FOR UPDATE SKIP LOCKED")
                .param("orderId", orderId)
                .query((rs, n) -> rs.getObject(1, UUID.class))
                .optional()
                .isPresent();
    }

    public void markOffered(UUID orderId) {
        setStatus(orderId, "OFFERED", true);
    }

    public void markAssigned(UUID orderId) {
        setStatus(orderId, "ASSIGNED", false);
    }

    public void markCancelled(UUID orderId) {
        setStatus(orderId, "CANCELLED", false);
    }

    public void requeueNow(UUID orderId) {
        jdbc.sql("""
                        UPDATE dispatch_jobs SET status = 'QUEUED', next_attempt_at = now(), updated_at = now()
                        WHERE order_id = :orderId AND status = 'OFFERED'
                        """)
                .param("orderId", orderId)
                .update();
    }

    public void retryLater(UUID orderId, Duration delay, String note) {
        jdbc.sql("""
                        UPDATE dispatch_jobs
                        SET attempts = attempts + 1,
                            next_attempt_at = now() + make_interval(secs => :seconds),
                            last_note = :note,
                            updated_at = now()
                        WHERE order_id = :orderId
                        """)
                .param("orderId", orderId)
                .param("seconds", delay.toMillis() / 1000.0)
                .param("note", note)
                .update();
    }

    public long countQueued() {
        return jdbc.sql("SELECT count(*) FROM dispatch_jobs WHERE status = 'QUEUED'").query(Long.class).single();
    }

    public Map<String, Long> countByStatus() {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.sql("SELECT status, count(*) AS c FROM dispatch_jobs GROUP BY status ORDER BY status")
                .query((rs, n) -> Map.entry(rs.getString("status"), rs.getLong("c")))
                .list()
                .forEach(e -> counts.put(e.getKey(), e.getValue()));
        return counts;
    }

    private void setStatus(UUID orderId, String status, boolean countAttempt) {
        jdbc.sql("""
                        UPDATE dispatch_jobs
                        SET status = :status,
                            attempts = attempts + CASE WHEN :countAttempt THEN 1 ELSE 0 END,
                            last_note = NULL,
                            updated_at = now()
                        WHERE order_id = :orderId
                        """)
                .param("orderId", orderId)
                .param("status", status)
                .param("countAttempt", countAttempt)
                .update();
    }
}
