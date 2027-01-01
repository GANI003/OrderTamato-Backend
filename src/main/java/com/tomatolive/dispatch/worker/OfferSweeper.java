package com.tomatolive.dispatch.worker;

import com.tomatolive.dispatch.application.ExpiryService;
import com.tomatolive.dispatch.infrastructure.OfferRef;
import com.tomatolive.dispatch.infrastructure.OfferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every second: expire offers older than 30 s, free the rider slot, put the order back in the queue. */
@Component
@ConditionalOnProperty(name = "app.dispatch.enabled", havingValue = "true", matchIfMissing = true)
public class OfferSweeper {

    private static final Logger log = LoggerFactory.getLogger(OfferSweeper.class);

    private final OfferRepository offers;
    private final ExpiryService expiry;

    public OfferSweeper(OfferRepository offers, ExpiryService expiry) {
        this.offers = offers;
        this.expiry = expiry;
    }

    @Scheduled(fixedDelayString = "${app.dispatch.sweep-interval-ms:1000}")
    public void sweep() {
        for (OfferRef ref : offers.findExpiredPending(200)) {
            try {
                expiry.expireOne(ref); // own short transaction per offer
            } catch (RuntimeException e) {
                log.warn("Could not expire offer {}: {}", ref.offerId(), e.getMessage());
            }
        }
    }
}
