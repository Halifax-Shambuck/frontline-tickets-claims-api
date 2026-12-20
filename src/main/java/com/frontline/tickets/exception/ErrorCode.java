package com.frontline.tickets.exception;

import org.springframework.http.HttpStatus;

/**
 * Machine-readable reason carried in every error body. Two outcomes can share a status
 * (sold out and in-flight are both 409) yet need different client reactions, so clients
 * branch on this code rather than on the status alone.
 */
public enum ErrorCode {
    NOT_FOUND(HttpStatus.NOT_FOUND),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
    SOLD_OUT(HttpStatus.CONFLICT),
    IDEMPOTENCY_KEY_IN_FLIGHT(HttpStatus.CONFLICT),
    IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_CONTENT);

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
