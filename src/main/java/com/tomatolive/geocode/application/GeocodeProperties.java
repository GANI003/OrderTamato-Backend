package com.tomatolive.geocode.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Nominatim's usage policy requires a descriptive User-Agent with contact info — change the email below. */
@ConfigurationProperties(prefix = "app.geocode")
public record GeocodeProperties(
        @DefaultValue("https://nominatim.openstreetmap.org") String baseUrl,
        @DefaultValue("tomato-live/1.0 (youremail@example.com)") String userAgent,
        @DefaultValue("5s") Duration timeout) {}