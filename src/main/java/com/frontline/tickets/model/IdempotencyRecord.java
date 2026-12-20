package com.frontline.tickets.model;

import java.time.Instant;
import java.util.Objects;

/**
 * What the server remembers about one Idempotency-Key. Sealed so that every caller must handle
 * both states explicitly, and a new state would fail compilation wherever it is not handled.
 */
public sealed interface IdempotencyRecord {

    RequestFingerprint fingerprint();

    Instant createdAt();

    record InProgress(RequestFingerprint fingerprint, Instant createdAt)
            implements IdempotencyRecord {

        public InProgress {
            Objects.requireNonNull(fingerprint, "fingerprint");
            Objects.requireNonNull(createdAt, "createdAt");
        }

        public Completed complete(Long claimId) {
            return new Completed(fingerprint, createdAt, claimId);
        }
    }

    record Completed(RequestFingerprint fingerprint, Instant createdAt, Long claimId)
            implements IdempotencyRecord {

        public Completed {
            Objects.requireNonNull(fingerprint, "fingerprint");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(claimId, "claimId");
        }
    }
}
