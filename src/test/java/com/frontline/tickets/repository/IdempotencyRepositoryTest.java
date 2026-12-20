package com.frontline.tickets.repository;

import com.frontline.tickets.model.IdempotencyRecord;
import com.frontline.tickets.model.IdempotencyRecord.Completed;
import com.frontline.tickets.model.IdempotencyRecord.InProgress;
import com.frontline.tickets.model.IdempotencyScope;
import com.frontline.tickets.model.RequestFingerprint;
import com.frontline.tickets.support.MutableClock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdempotencyRepositoryTest {

    private static final Instant START = Instant.parse("2026-12-20T10:00:00Z");
    // Clients generate a fresh UUID per purchase intent, so tests do the same.
    private static final IdempotencyScope SCOPE =
            new IdempotencyScope(3L, UUID.randomUUID().toString());
    private static final RequestFingerprint FINGERPRINT =
            RequestFingerprint.of("3|ama@example.com");
    private static final int CONCURRENT_CALLERS = 50;

    private final MutableClock clock = new MutableClock(START);
    private final IdempotencyRepository keys = new IdempotencyRepository(clock);

    @Test
    void firstReserveWinsTheKey() {
        assertTrue(keys.reserve(SCOPE, FINGERPRINT).isEmpty());
    }

    @Test
    void secondReserveSeesTheInProgressHolder() {
        keys.reserve(SCOPE, FINGERPRINT);

        IdempotencyRecord holder = keys.reserve(SCOPE, FINGERPRINT).orElseThrow();

        InProgress inProgress = assertInstanceOf(InProgress.class, holder);
        assertAll(
                () -> assertEquals(FINGERPRINT, inProgress.fingerprint()),
                () -> assertEquals(START, inProgress.createdAt()));
    }

    @Test
    void sameKeyOnAnotherTicketTypeIsIndependent() {
        keys.reserve(SCOPE, FINGERPRINT);

        IdempotencyScope otherType = new IdempotencyScope(1L, SCOPE.key());

        assertTrue(keys.reserve(otherType, FINGERPRINT).isEmpty());
    }

    @Test
    void completeRecordsTheIssuedClaim() {
        keys.reserve(SCOPE, FINGERPRINT);
        keys.complete(SCOPE, 7L);

        IdempotencyRecord holder = keys.reserve(SCOPE, FINGERPRINT).orElseThrow();

        Completed completed = assertInstanceOf(Completed.class, holder);
        assertAll(
                () -> assertEquals(7L, completed.claimId()),
                () -> assertEquals(FINGERPRINT, completed.fingerprint()),
                () -> assertEquals(START, completed.createdAt()));
    }

    @Test
    void completeWithoutAReservationFails() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> keys.complete(SCOPE, 7L));

        assertAll(
                () -> assertEquals("No in-progress reservation for a key on ticket type 3",
                        error.getMessage()),
                () -> assertFalse(error.getMessage().contains(SCOPE.key())));
    }

    @Test
    void completeTwiceFails() {
        keys.reserve(SCOPE, FINGERPRINT);
        keys.complete(SCOPE, 7L);

        assertThrows(IllegalStateException.class, () -> keys.complete(SCOPE, 8L));
        Completed kept = (Completed) keys.reserve(SCOPE, FINGERPRINT).orElseThrow();
        assertEquals(7L, kept.claimId());
    }

    @Test
    void releaseFreesAnInProgressKey() {
        keys.reserve(SCOPE, FINGERPRINT);

        keys.release(SCOPE);

        assertTrue(keys.reserve(SCOPE, FINGERPRINT).isEmpty());
    }

    @Test
    void releaseNeverRemovesACompletedKey() {
        keys.reserve(SCOPE, FINGERPRINT);
        keys.complete(SCOPE, 7L);

        keys.release(SCOPE);

        assertInstanceOf(Completed.class, keys.reserve(SCOPE, FINGERPRINT).orElseThrow());
    }

    @ParameterizedTest(name = "{0}s after reserving, key still held: {1}")
    @CsvSource({"0, true", "86399, true", "86400, false", "90000, false"})
    void keysExpireExactlyAtTheTtl(long secondsLater, boolean stillHeld) {
        keys.reserve(SCOPE, FINGERPRINT);
        clock.advance(Duration.ofSeconds(secondsLater));

        Optional<IdempotencyRecord> holder = keys.reserve(SCOPE, FINGERPRINT);

        assertEquals(stillHeld, holder.isPresent());
    }

    @Test
    void ttlIsTwentyFourHours() {
        assertEquals(Duration.ofHours(24), IdempotencyRepository.TTL);
    }

    @Test
    void exactlyOneOfManyConcurrentCallersWinsTheKey() throws Exception {
        List<Future<Optional<IdempotencyRecord>>> attempts = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < CONCURRENT_CALLERS; i++) {
                attempts.add(executor.submit(() -> keys.reserve(SCOPE, FINGERPRINT)));
            }
        }

        assertEquals(1, countWinners(attempts));
    }

    private static long countWinners(List<Future<Optional<IdempotencyRecord>>> attempts)
            throws InterruptedException, ExecutionException {
        long winners = 0;
        for (Future<Optional<IdempotencyRecord>> attempt : attempts) {
            if (attempt.get().isEmpty()) {
                winners++;
            }
        }
        return winners;
    }
}
