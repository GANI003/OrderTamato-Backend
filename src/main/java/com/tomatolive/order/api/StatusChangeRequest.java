package com.tomatolive.order.api;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** {"status":"READY"}; "reason" is optional (used for cancellations). */
public record StatusChangeRequest(@NotBlank @JsonAlias("state") String status, @Size(max = 255) String reason) {}
