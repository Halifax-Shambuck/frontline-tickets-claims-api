package com.frontline.tickets.exception;

// The key itself is never echoed back in messages: it identifies a purchase and may end up in logs.
public class IdempotencyInFlightException extends RuntimeException {

    public IdempotencyInFlightException(Long ticketTypeId) {
        super("A claim with this Idempotency-Key for ticket type " + ticketTypeId
                + " is still being processed; retry with the same key shortly");
    }
}
