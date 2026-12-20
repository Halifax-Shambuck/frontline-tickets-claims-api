package com.frontline.tickets.repository;

import com.frontline.tickets.model.IdempotencyRecord;
import com.frontline.tickets.model.IdempotencyRecord.InProgress;
import com.frontline.tickets.model.IdempotencyScope;
import com.frontline.tickets.model.RequestFingerprint;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers Idempotency-Keys for a limited time. Only these records expire; claims never do.
 */
@Repository
public class IdempotencyRepository {

    // Client retries happen within seconds or minutes; a day bounds memory with a wide margin.
    public static final Duration TTL = Duration.ofHours(24);

    private final Map<IdempotencyScope, IdempotencyRecord> store = new ConcurrentHashMap<>();
    private final Clock clock;

    public IdempotencyRepository(Clock clock) {
        this.clock = clock;
    }

    /**
     * Atomically claims the key for the caller.
     *
     * @return empty if the caller now holds the key, otherwise the record already holding it
     */
    public Optional<IdempotencyRecord> reserve(IdempotencyScope scope,
                                               RequestFingerprint fingerprint) {
        Instant now = clock.instant();
        purgeExpired(now);
        return Optional.ofNullable(store.putIfAbsent(scope, new InProgress(fingerprint, now)));
    }

    public void complete(IdempotencyScope scope, Long claimId) {
        store.compute(scope, (key, current) -> completeInProgress(scope, current, claimId));
    }

    // A completed key must survive failures elsewhere, so only an in-progress reservation is freed.
    public void release(IdempotencyScope scope) {
        store.computeIfPresent(scope,
                (key, current) -> current instanceof InProgress ? null : current);
    }

    private void purgeExpired(Instant now) {
        store.values().removeIf(entry -> !now.isBefore(entry.createdAt().plus(TTL)));
    }

    private static IdempotencyRecord completeInProgress(IdempotencyScope scope,
                                                        IdempotencyRecord current, Long claimId) {
        if (current instanceof InProgress inProgress) {
            return inProgress.complete(claimId);
        }
        throw new IllegalStateException("No in-progress reservation for key in " + scope);
    }
}
