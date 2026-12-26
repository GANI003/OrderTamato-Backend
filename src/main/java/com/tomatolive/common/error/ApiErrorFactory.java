package com.tomatolive.common.error;

import com.tomatolive.common.web.RequestIdFilter;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class ApiErrorFactory {

    private static final String TYPE_BASE = "https://tomato-live.dev/errors/";

    private final Clock clock;

    public ApiErrorFactory(Clock clock) {
        this.clock = clock;
    }

    public ApiError build(
            HttpStatusCode status, String code, String detail, String instance, List<ApiError.FieldViolation> errors) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        String title = resolved != null ? resolved.getReasonPhrase() : "Error";
        return new ApiError(
                TYPE_BASE + code.toLowerCase(Locale.ROOT).replace('_', '-'),
                title,
                status.value(),
                detail,
                instance,
                code,
                MDC.get(RequestIdFilter.MDC_KEY),
                clock.instant(),
                errors == null || errors.isEmpty() ? null : errors);
    }

    public ResponseEntity<ApiError> response(
            HttpStatusCode status, String code, String detail, String instance, List<ApiError.FieldViolation> errors) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(build(status, code, detail, instance, errors));
    }

    public ResponseEntity<ApiError> response(ErrorCode code, String detail, String instance) {
        return response(code.status(), code.name(), detail, instance, null);
    }

    public static String codeFor(HttpStatusCode status) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        return resolved != null ? resolved.name() : "HTTP_" + status.value();
    }
}
