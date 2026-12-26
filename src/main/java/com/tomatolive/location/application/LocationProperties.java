package com.tomatolive.location.application;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.location")
public record LocationProperties(@NotNull Duration offlineAfter, long cleanupIntervalMs) {}
