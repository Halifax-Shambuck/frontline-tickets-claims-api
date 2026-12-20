package com.frontline.tickets.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IdempotencyScopeTest {

    // Clients generate a fresh UUID per purchase intent, so tests do the same.
    private static final String KEY = UUID.randomUUID().toString();
    private static final String INVALID_KEY =
            "Idempotency key must be 16-128 characters of letters, digits or '-'";

    @Test
    void scopesAreEqualOnlyForTheSameTicketTypeAndKey() {
        assertAll(
                () -> assertEquals(new IdempotencyScope(3L, KEY), new IdempotencyScope(3L, KEY)),
                () -> assertNotEquals(new IdempotencyScope(3L, KEY),
                        new IdempotencyScope(1L, KEY)));
    }

    @ParameterizedTest(name = "a {0}-character key is accepted")
    @ValueSource(ints = {16, 128})
    void acceptsKeysAtTheLengthBoundaries(int length) {
        String key = "k".repeat(length);

        assertEquals(key, new IdempotencyScope(3L, key).key());
    }

    @ParameterizedTest(name = "a {0}-character key is rejected")
    @ValueSource(ints = {15, 129, 100_000})
    void rejectsKeysOutsideTheLengthBounds(int length) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new IdempotencyScope(3L, "k".repeat(length)));

        assertEquals(INVALID_KEY, error.getMessage());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "has spaces in the key 123", "under_score_is_not_allowed",
            "key/with/slashes/inside"})
    void rejectsBlankOrNonUrlSafeKeys(String key) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new IdempotencyScope(3L, key));

        assertEquals(INVALID_KEY, error.getMessage());
    }

    @Test
    void rejectsAMissingTicketType() {
        NullPointerException error = assertThrows(NullPointerException.class,
                () -> new IdempotencyScope(null, KEY));

        assertEquals("ticketTypeId", error.getMessage());
    }
}
