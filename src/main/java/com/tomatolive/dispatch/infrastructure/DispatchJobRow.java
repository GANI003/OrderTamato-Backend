package com.tomatolive.dispatch.infrastructure;

import java.util.UUID;

public record DispatchJobRow(UUID orderId, int attempts) {}
