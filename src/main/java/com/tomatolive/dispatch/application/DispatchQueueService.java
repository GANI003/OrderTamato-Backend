package com.tomatolive.dispatch.application;

import com.tomatolive.dispatch.infrastructure.DispatchJobRepository;
import com.tomatolive.dispatch.infrastructure.OfferRef;
import com.tomatolive.dispatch.infrastructure.OfferRepository;
import com.tomatolive.dispatch.infrastructure.RiderSlotRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DispatchQueueService implements DispatchQueue {

    private final DispatchJobRepository jobs;
    private final OfferRepository offers;
    private final RiderSlotRepository riders;

    public DispatchQueueService(DispatchJobRepository jobs, OfferRepository offers, RiderSlotRepository riders) {
        this.jobs = jobs;
        this.offers = offers;
        this.riders = riders;
    }

    @Override
    @Transactional
    public void enqueue(UUID orderId) {
        jobs.insertIfAbsent(orderId);
    }

    @Override
    @Transactional
    public void lock(UUID orderId) {
        jobs.lockForOrder(orderId);
    }

    @Override
    @Transactional
    public void cancel(UUID orderId, UUID assignedRiderId) {
        jobs.lockForOrder(orderId); // re-entrant if the caller already holds it
        for (OfferRef offer : offers.cancelPendingForOrder(orderId)) {
            riders.releaseSlot(offer.riderId());
        }
        if (assignedRiderId != null) {
            riders.releaseSlot(assignedRiderId);
        }
        jobs.markCancelled(orderId);
    }

    @Override
    @Transactional
    public void complete(UUID orderId, UUID riderId) {
        if (riderId != null) {
            riders.releaseSlot(riderId);
        }
    }
}
