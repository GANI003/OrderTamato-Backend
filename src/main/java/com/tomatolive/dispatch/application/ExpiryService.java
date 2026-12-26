package com.tomatolive.dispatch.application;

import com.tomatolive.dispatch.domain.OfferExpired;
import com.tomatolive.dispatch.infrastructure.DispatchAuditRepository;
import com.tomatolive.dispatch.infrastructure.DispatchJobRepository;
import com.tomatolive.dispatch.infrastructure.OfferRef;
import com.tomatolive.dispatch.infrastructure.OfferRepository;
import com.tomatolive.dispatch.infrastructure.RiderSlotRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExpiryService {

    private final OfferRepository offers;
    private final DispatchJobRepository jobs;
    private final RiderSlotRepository riders;
    private final DispatchAuditRepository audit;
    private final ApplicationEventPublisher events;

    public ExpiryService(
            OfferRepository offers,
            DispatchJobRepository jobs,
            RiderSlotRepository riders,
            DispatchAuditRepository audit,
            ApplicationEventPublisher events) {
        this.offers = offers;
        this.jobs = jobs;
        this.riders = riders;
        this.audit = audit;
        this.events = events;
    }

    /**
     * Expire one offer under the order's lock. If an accept holds the lock right now we skip
     * (SKIP LOCKED) and the next sweep decides; the accept itself checks expiry with the same DB clock.
     */
    @Transactional
    public boolean expireOne(OfferRef ref) {
        if (!jobs.tryLockForOrder(ref.orderId())) {
            return false;
        }
        if (offers.markExpiredIfStillPending(ref.offerId()) == 0) {
            return false;
        }
        riders.releaseSlot(ref.riderId());
        jobs.requeueNow(ref.orderId());
        audit.append(ref.orderId(), "OFFER_EXPIRED", ref.riderId(), "SYSTEM", "offer " + ref.offerId());
        events.publishEvent(new OfferExpired(ref.orderId(), ref.offerId(), ref.riderId()));
        return true;
    }
}
