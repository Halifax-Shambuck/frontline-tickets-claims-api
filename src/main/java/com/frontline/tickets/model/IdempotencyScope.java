package com.frontline.tickets.model;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Keys are unique per ticket type, so the same key sent to two tiers means two different claims.
 * Once callers are authenticated, the caller id joins this scope.
 */
public record IdempotencyScope(Long ticketTypeId, String key) {

    // Single source of truth for the key format: the controller validates the header with it too.
    // Long, URL-safe keys keep collisions improbable; the cap bounds memory per stored key.
    public static final String KEY_PATTERN = "[A-Za-z0-9-]{16,128}";
    public static final String KEY_RULE = "must be 16-128 characters of letters, digits or '-'";
    private static final Pattern VALID_KEY = Pattern.compile(KEY_PATTERN);

    public IdempotencyScope {
        Objects.requireNonNull(ticketTypeId, "ticketTypeId");
        if (key == null || !VALID_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Idempotency key " + KEY_RULE);
        }
    }
}
