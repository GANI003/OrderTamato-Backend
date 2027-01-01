package com.tomatolive.tracking.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Simple, explainable ETA model: straight-line distance x road factor at an average city speed. */
@ConfigurationProperties(prefix = "app.eta")
public record EtaProperties(
        @DefaultValue("20") double avgSpeedKmph,
        @DefaultValue("1.3") double roadFactor,
        @DefaultValue("15m") Duration defaultPrep,
        @DefaultValue("2m") Duration pickupHandling,
        @DefaultValue("3m") Duration assignBuffer,
        @DefaultValue("5m") Duration riderApproach) {}
