package com.frontline.tickets.exception;

public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException(Long ticketTypeId) {
        super("This Idempotency-Key was already used for a different claim on ticket type "
                + ticketTypeId + "; use a new key for a new claim");
    }
}
