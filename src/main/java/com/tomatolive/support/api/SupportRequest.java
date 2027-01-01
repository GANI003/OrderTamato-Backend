package com.tomatolive.support.api;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** {"order_id": optional, "question": "..."} ("message" accepted as an alias). Latest order is used if no id. */
public record SupportRequest(
        @JsonAlias("orderId") UUID orderId,
        @NotBlank @Size(max = 1000) @JsonAlias({"message", "text"}) String question) {}
