package com.tomatolive.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/**
 * The one error format (RFC 9457 Problem Details shape, plus code/trace_id/timestamp).
 * Serialised as snake_case by the global Jackson setting.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        String type,
        String title,
        int status,
        String detail,
        String instance,
        String code,
        String traceId,
        Instant timestamp,
        List<FieldViolation> errors) {

    public record FieldViolation(String field, String message) {}
}
