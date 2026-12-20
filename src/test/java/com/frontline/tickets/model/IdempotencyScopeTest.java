package com.frontline.tickets.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IdempotencyScopeTest {

    // Clients generate a fresh UUID per purchase intent, so tests do the same.
    private static final String KEY = UUID.randomUUID().toString();

    @Test
    void scopesAreEqualOnlyForTheSameTicketTypeAndKey() {
        assertEquals(new IdempotencyScope(3L, KEY), new IdempotencyScope(3L, KEY));
        assertNotEquals(new IdempotencyScope(3L, KEY), new IdempotencyScope(1L, KEY));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void rejectsABlankKey(String key) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new IdempotencyScope(3L, key));

        assertEquals("Idempotency key must not be blank", error.getMessage());
    }

    @Test
    void rejectsAMissingTicketType() {
        NullPointerException error = assertThrows(NullPointerException.class,
                () -> new IdempotencyScope(null, KEY));

        assertEquals("ticketTypeId", error.getMessage());
    }
}
