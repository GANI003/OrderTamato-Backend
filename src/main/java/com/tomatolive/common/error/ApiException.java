package com.tomatolive.common.error;

/** Throw this from any layer; the global handler turns it into the standard error JSON. */
public class ApiException extends RuntimeException {

    private final ErrorCode code;

    public ApiException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }
}
