package com.tomatolive.common.error;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Maps every exception to the single error format. Nothing leaves the API without going through here. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ApiErrorFactory errors;

    public GlobalExceptionHandler(ApiErrorFactory errors) {
        this.errors = errors;
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApi(ApiException ex, HttpServletRequest request) {
        return errors.response(ex.code(), ex.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleInvalidBody(MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<ApiError.FieldViolation> violations = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ApiError.FieldViolation(toSnakeCase(fe.getField()), fe.getDefaultMessage()))
                .toList();
        return validationFailed(violations, request);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiError> handleInvalidParameters(
            HandlerMethodValidationException ex, HttpServletRequest request) {
        List<ApiError.FieldViolation> violations = ex.getAllErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .map(message -> new ApiError.FieldViolation("request", message))
                .toList();
        return validationFailed(violations, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(
            ConstraintViolationException ex, HttpServletRequest request) {
        List<ApiError.FieldViolation> violations = ex.getConstraintViolations().stream()
                .map(v -> new ApiError.FieldViolation(toSnakeCase(v.getPropertyPath().toString()), v.getMessage()))
                .toList();
        return validationFailed(violations, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpServletRequest request) {
        return errors.response(
                ErrorCode.MALFORMED_JSON, "Request body is missing or is not valid JSON", request.getRequestURI());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        return errors.response(
                ErrorCode.INVALID_PARAMETER, "Invalid value for parameter '" + ex.getName() + "'", request.getRequestURI());
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiError> handleMissingHeader(MissingRequestHeaderException ex, HttpServletRequest request) {
        return errors.response(
                ErrorCode.MISSING_HEADER, "Missing required header " + ex.getHeaderName(), request.getRequestURI());
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleLockFailure(PessimisticLockingFailureException ex, HttpServletRequest request) {
        log.warn("Lock conflict on {}: {}", request.getRequestURI(), ex.getMessage());
        return errors.response(
                ErrorCode.CONCURRENT_UPDATE,
                "Another request changed this resource at the same time; please retry",
                request.getRequestURI());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.warn("Integrity violation on {}: {}", request.getRequestURI(), ex.getMostSpecificCause().getMessage());
        return errors.response(
                ErrorCode.CONCURRENT_UPDATE, "Request conflicts with the current state of the data", request.getRequestURI());
    }

    /** Spring MVC's own exceptions (404 route, 405, 415...) implement ErrorResponse; everything else is a 500. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleOther(Exception ex, HttpServletRequest request) {
        if (ex instanceof ErrorResponse errorResponse) {
            HttpStatusCode status = errorResponse.getStatusCode();
            return errors.response(
                    status,
                    ApiErrorFactory.codeFor(status),
                    errorResponse.getBody().getDetail(),
                    request.getRequestURI(),
                    null);
        }
        log.error("Unhandled error on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return errors.response(ErrorCode.INTERNAL_ERROR, "Unexpected server error", request.getRequestURI());
    }

    private ResponseEntity<ApiError> validationFailed(List<ApiError.FieldViolation> violations, HttpServletRequest request) {
        ErrorCode code = ErrorCode.VALIDATION_FAILED;
        return errors.response(code.status(), code.name(), "Request validation failed", request.getRequestURI(), violations);
    }

    static String toSnakeCase(String path) {
        return path.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase();
    }
}
