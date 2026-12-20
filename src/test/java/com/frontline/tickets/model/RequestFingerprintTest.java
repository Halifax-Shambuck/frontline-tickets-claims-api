package com.frontline.tickets.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RequestFingerprintTest {

    // Published SHA-256 test vector for "abc" (FIPS 180-2).
    private static final String SHA_256_OF_ABC =
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    void ofProducesTheStandardSha256Digest() {
        assertEquals(SHA_256_OF_ABC, RequestFingerprint.of("abc").sha256Hex());
    }

    @Test
    void sameCanonicalRequestGivesEqualFingerprints() {
        assertEquals(RequestFingerprint.of("3|ama@example.com"),
                RequestFingerprint.of("3|ama@example.com"));
    }

    @Test
    void differentCanonicalRequestsGiveDifferentFingerprints() {
        assertNotEquals(RequestFingerprint.of("3|ama@example.com"),
                RequestFingerprint.of("3|kofi@example.com"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"abc", SHA_256_OF_ABC + "0",
            "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD"})
    void rejectsAnythingButALowercaseSha256Hex(String value) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new RequestFingerprint(value));

        assertEquals("Not a lowercase SHA-256 hex digest: " + value, error.getMessage());
    }
}
