package com.tomatolive.admin.application;

import com.tomatolive.dispatch.application.DispatchProperties;
import com.tomatolive.dispatch.application.SurgeMonitor;
import com.tomatolive.dispatch.infrastructure.DispatchJobRepository;
import com.tomatolive.order.infrastructure.OrderRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Invariant queries: every count must be ZERO. Each query is one SQL statement, so it reads one
 * consistent snapshot even while dispatch is running.
 */
@Service
public class AdminService {

    static final Map<String, String> INVARIANTS = new LinkedHashMap<>();

    static {
        INVARIANTS.put("double_assignment", """
                SELECT order_id FROM offers WHERE status = 'ACCEPTED' GROUP BY order_id HAVING count(*) > 1""");
        INVARIANTS.put("multiple_pending_offers", """
                SELECT order_id FROM offers WHERE status = 'PENDING' GROUP BY order_id HAVING count(*) > 1""");
        INVARIANTS.put("rider_over_capacity", """
                SELECT r.id FROM riders r
                JOIN orders o ON o.rider_id = r.id AND o.status IN ('READY','PICKED_UP')
                GROUP BY r.id, r.capacity HAVING count(*) > r.capacity""");
        INVARIANTS.put("slot_counter_drift", """
                SELECT r.id FROM riders r
                WHERE r.used_slots <>
                      (SELECT count(*) FROM orders o WHERE o.rider_id = r.id AND o.status IN ('READY','PICKED_UP'))
                    + (SELECT count(*) FROM offers f WHERE f.rider_id = r.id AND f.status = 'PENDING')""");
        INVARIANTS.put("rider_mismatch_with_accepted_offer", """
                SELECT o.id FROM orders o JOIN offers f ON f.order_id = o.id AND f.status = 'ACCEPTED'
                WHERE o.rider_id IS DISTINCT FROM f.rider_id""");
        INVARIANTS.put("assigned_without_accepted_offer", """
                SELECT o.id FROM orders o WHERE o.rider_id IS NOT NULL
                AND NOT EXISTS (SELECT 1 FROM offers f WHERE f.order_id = o.id AND f.status = 'ACCEPTED')""");
        INVARIANTS.put("picked_up_without_rider", """
                SELECT id FROM orders WHERE status IN ('PICKED_UP','DELIVERED') AND rider_id IS NULL""");
    }

    private final JdbcClient jdbc;
    private final DispatchJobRepository jobs;
    private final OrderRepository orders;
    private final SurgeMonitor surge;
    private final DispatchProperties dispatchProperties;

    public AdminService(
            JdbcClient jdbc,
            DispatchJobRepository jobs,
            OrderRepository orders,
            SurgeMonitor surge,
            DispatchProperties dispatchProperties) {
        this.jdbc = jdbc;
        this.jobs = jobs;
        this.orders = orders;
        this.surge = surge;
        this.dispatchProperties = dispatchProperties;
    }

    public Map<String, Long> invariantViolations() {
        Map<String, Long> result = new LinkedHashMap<>();
        INVARIANTS.forEach((name, sql) -> result.put(
                name, jdbc.sql("SELECT count(*) FROM (" + sql + ") v").query(Long.class).single()));
        return result;
    }

    public Map<String, Object> stats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("orders_by_status", orders.countByStatus());
        stats.put("dispatch_jobs_by_status", jobs.countByStatus());
        stats.put("online_riders", surge.onlineRiders());
        stats.put("surge_factor", surge.factor());
        stats.put("batching_enabled", dispatchProperties.batching().enabled());
        stats.put("surge_enabled", dispatchProperties.surge().enabled());
        return stats;
    }
}
