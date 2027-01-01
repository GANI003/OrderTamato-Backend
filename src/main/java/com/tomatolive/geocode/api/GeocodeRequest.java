package com.tomatolive.geocode.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record GeocodeRequest(@NotBlank @Size(max = 200) String query) {}