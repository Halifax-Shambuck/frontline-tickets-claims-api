package com.frontline.tickets.model;

import java.util.Objects;

/**
 * Keys are unique per ticket type, so the same key sent to two tiers means two different claims.
 * Once callers are authenticated, the caller id joins this scope.
 */
public record IdempotencyScope(Long ticketTypeId, String key) {

    public IdempotencyScope {
        Objects.requireNonNull(ticketTypeId, "ticketTypeId");
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Idempotency key must not be blank");
        }
    }
}
