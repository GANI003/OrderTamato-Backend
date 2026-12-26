package com.tomatolive.dispatch.application;

import com.tomatolive.dispatch.infrastructure.DispatchJobRepository;
import com.tomatolive.location.application.LocationStore;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** surge factor = orders waiting for a rider / riders online. Recomputed every 5 s (bonus feature). */
@Component
public class SurgeMonitor {

    private final DispatchJobRepository jobs;
    private final LocationStore locations;
    private volatile double factor;
    private volatile long onlineRiders;

    public SurgeMonitor(DispatchJobRepository jobs, LocationStore locations) {
        this.jobs = jobs;
        this.locations = locations;
    }

    @Scheduled(fixedDelay = 5000)
    public void refresh() {
        long queued = jobs.countQueued();
        onlineRiders = locations.countOnline();
        factor = (double) queued / Math.max(1, onlineRiders);
    }

    public double factor() {
        return factor;
    }

    public long onlineRiders() {
        return onlineRiders;
    }
}
