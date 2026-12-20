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
import java.util.concurrent.atomic.AtomicReference;

/**
 * Remembers Idempotency-Keys for a limited time. Only these records expire; claims never do.
 */
@Repository
public class IdempotencyRepository {

    // Client retries happen within seconds or minutes; a day bounds memory with a wide margin.
    public static final Duration TTL = Duration.ofHours(24);
    // The full scan is O(n), so it runs at most once per interval instead of on every claim.
    public static final Duration SWEEP_INTERVAL = Duration.ofMinutes(1);

    private final Map<IdempotencyScope, IdempotencyRecord> store = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> nextSweepAt = new AtomicReference<>(Instant.MIN);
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
        evictIfExpired(scope, now);
        sweepIfDue(now);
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

    // O(1): the caller's own key is always checked, so expiry never depends on the sweep.
    private void evictIfExpired(IdempotencyScope scope, Instant now) {
        store.computeIfPresent(scope, (key, current) -> isExpired(current, now) ? null : current);
    }

    // Reclaims memory held by other expired keys; compareAndSet lets one caller per interval scan.
    private void sweepIfDue(Instant now) {
        Instant due = nextSweepAt.get();
        if (now.isBefore(due) || !nextSweepAt.compareAndSet(due, now.plus(SWEEP_INTERVAL))) {
            return;
        }
        store.values().removeIf(entry -> isExpired(entry, now));
    }

    private static boolean isExpired(IdempotencyRecord entry, Instant now) {
        return !now.isBefore(entry.createdAt().plus(TTL));
    }

    // The key is never put into messages: it identifies a purchase and messages reach logs.
    private static IdempotencyRecord completeInProgress(IdempotencyScope scope,
                                                        IdempotencyRecord current, Long claimId) {
        if (current instanceof InProgress inProgress) {
            return inProgress.complete(claimId);
        }
        throw new IllegalStateException(
                "No in-progress reservation for a key on ticket type " + scope.ticketTypeId());
    }
}
