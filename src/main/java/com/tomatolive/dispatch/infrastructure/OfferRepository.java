package com.tomatolive.dispatch.infrastructure;

import com.tomatolive.dispatch.domain.OfferStatus;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Expiry always uses the DATABASE clock (now()), so there is one source of time.
 * Partial unique indexes allow at most one PENDING and one ACCEPTED offer per order.
 */
@Repository
public class OfferRepository {

    private final JdbcClient jdbc;

    public OfferRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public UUID insertPending(UUID orderId, UUID riderId, Duration ttl) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO offers (id, order_id, rider_id, status, expires_at)
                        VALUES (:id, :orderId, :riderId, 'PENDING', now() + make_interval(secs => :ttlSeconds))
                        """)
                .param("id", id)
                .param("orderId", orderId)
                .param("riderId", riderId)
                .param("ttlSeconds", ttl.toMillis() / 1000.0)
                .update();
        return id;
    }

    public Optional<OfferRef> findRef(UUID offerId) {
        return jdbc.sql("SELECT id, order_id, rider_id FROM offers WHERE id = :id")
                .param("id", offerId)
                .query((rs, n) -> new OfferRef(
                        rs.getObject("id", UUID.class),
                        rs.getObject("order_id", UUID.class),
                        rs.getObject("rider_id", UUID.class)))
                .optional();
    }

    public Optional<OfferStatus> lockStatus(UUID offerId) {
        return jdbc.sql("SELECT status FROM offers WHERE id = :id FOR UPDATE")
                .param("id", offerId)
                .query((rs, n) -> OfferStatus.valueOf(rs.getString("status")))
                .optional();
    }

    public int markAcceptedIfNotExpired(UUID offerId) {
        return jdbc.sql("""
                        UPDATE offers SET status = 'ACCEPTED', responded_at = now()
                        WHERE id = :id AND status = 'PENDING' AND expires_at > now()
                        """)
                .param("id", offerId)
                .update();
    }

    public int markExpiredIfStillPending(UUID offerId) {
        return jdbc.sql("""
                        UPDATE offers SET status = 'EXPIRED', responded_at = now()
                        WHERE id = :id AND status = 'PENDING' AND expires_at <= now()
                        """)
                .param("id", offerId)
                .update();
    }

    public int markDeclinedIfPending(UUID offerId) {
        return jdbc.sql("""
                        UPDATE offers SET status = 'DECLINED', responded_at = now()
                        WHERE id = :id AND status = 'PENDING'
                        """)
                .param("id", offerId)
                .update();
    }

    /** Cancels every pending offer of an order and returns them, so their rider slots can be released. */
    public List<OfferRef> cancelPendingForOrder(UUID orderId) {
        return jdbc.sql("""
                        UPDATE offers SET status = 'CANCELLED', responded_at = now()
                        WHERE order_id = :orderId AND status = 'PENDING'
                        RETURNING id, order_id, rider_id
                        """)
                .param("orderId", orderId)
                .query((rs, n) -> new OfferRef(
                        rs.getObject("id", UUID.class),
                        rs.getObject("order_id", UUID.class),
                        rs.getObject("rider_id", UUID.class)))
                .list();
    }

    public List<OfferRef> findExpiredPending(int limit) {
        return jdbc.sql("""
                        SELECT id, order_id, rider_id FROM offers
                        WHERE status = 'PENDING' AND expires_at <= now()
                        ORDER BY expires_at
                        LIMIT :limit
                        """)
                .param("limit", limit)
                .query((rs, n) -> new OfferRef(
                        rs.getObject("id", UUID.class),
                        rs.getObject("order_id", UUID.class),
                        rs.getObject("rider_id", UUID.class)))
                .list();
    }

    public List<PendingOffer> findPendingForRider(UUID riderId) {
        return jdbc.sql("""
                        SELECT id, order_id, expires_at FROM offers
                        WHERE rider_id = :riderId AND status = 'PENDING' AND expires_at > now()
                        ORDER BY created_at
                        """)
                .param("riderId", riderId)
                .query((rs, n) -> new PendingOffer(
                        rs.getObject("id", UUID.class),
                        rs.getObject("order_id", UUID.class),
                        rs.getObject("expires_at", OffsetDateTime.class)))
                .list();
    }

    public Set<UUID> riderIdsOfferedSince(UUID orderId, Duration window) {
        return new HashSet<>(jdbc.sql("""
                        SELECT DISTINCT rider_id FROM offers
                        WHERE order_id = :orderId AND created_at > now() - make_interval(secs => :seconds)
                        """)
                .param("orderId", orderId)
                .param("seconds", window.toMillis() / 1000.0)
                .query((rs, n) -> rs.getObject("rider_id", UUID.class))
                .list());
    }

    public boolean hasPendingForOrder(UUID orderId) {
        return jdbc.sql("SELECT count(*) FROM offers WHERE order_id = :orderId AND status = 'PENDING'")
                        .param("orderId", orderId)
                        .query(Long.class)
                        .single()
                > 0;
    }

    public long countExpiredForOrder(UUID orderId) {
        return jdbc.sql("SELECT count(*) FROM offers WHERE order_id = :orderId AND status = 'EXPIRED'")
                .param("orderId", orderId)
                .query(Long.class)
                .single();
    }
}
