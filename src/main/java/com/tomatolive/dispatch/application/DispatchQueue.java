package com.tomatolive.dispatch.application;

import java.util.UUID;

/**
 * What the order module needs from dispatch. Every call joins the caller's transaction.
 * Lock order everywhere: dispatch_jobs row -> offers -> orders -> riders (prevents deadlocks).
 */
public interface DispatchQueue {

    /** Transactional outbox: written with the READY status change. Idempotent. */
    void enqueue(UUID orderId);

    /** Takes the per-order dispatch lock (the dispatch_jobs row). No-op if the order has no job. */
    void lock(UUID orderId);

    /** Order cancelled: cancel pending offers, release reserved/assigned rider slots, stop the job. */
    void cancel(UUID orderId, UUID assignedRiderId);

    /** Order delivered: free the rider's slot. */
    void complete(UUID orderId, UUID riderId);
}
