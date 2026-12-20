package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.exception.IdempotencyInFlightException;
import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.exception.SoldOutException;
import com.frontline.tickets.model.ClaimStatus;
import com.frontline.tickets.model.IdempotencyScope;
import com.frontline.tickets.model.RequestFingerprint;
import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.IdempotencyRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import com.frontline.tickets.support.MutableClock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Sociable tests: real repositories and the real TicketTypeService over the seeded data, with
 * only time controlled. Seed: event 2 owns ticket type 3 ("Conference pass", capacity 5).
 */
class ClaimServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:00:00Z");
    private static final TicketTypeRef CONFERENCE_PASS = new TicketTypeRef(2L, 3L);
    private static final int CONFERENCE_PASS_CAPACITY = 5;
    private static final String AMA = "ama@example.com";
    private static final int CONCURRENT_BUYERS = 20;

    private final MutableClock clock = new MutableClock(NOW);
    private final ClaimRepository claims = new ClaimRepository();
    private final IdempotencyRepository idempotencyKeys = new IdempotencyRepository(clock);
    private final ClaimService service = new ClaimService(
            new TicketTypeService(new TicketTypeRepository(), new EventRepository()),
            claims, idempotencyKeys, clock);

    @Test
    void issuesAClaimForAnAvailableTicketType() {
        ClaimOutcome outcome = service.claim(command(newKey(), "  " + AMA + " "));

        ClaimResponse claim = assertInstanceOf(ClaimOutcome.Issued.class, outcome).claim();
        assertAll(
                () -> assertEquals(1L, claim.id()),
                () -> assertEquals(2L, claim.eventId()),
                () -> assertEquals(3L, claim.ticketTypeId()),
                () -> assertEquals(AMA, claim.buyerEmail()),
                () -> assertEquals(ClaimStatus.ISSUED, claim.status()),
                () -> assertEquals(NOW, claim.claimedAt()),
                () -> assertEquals(1, claim.history().size()));
    }

    @Test
    void storesTheSameNormalisedEmailThatTheRetryFingerprintUses() {
        ClaimResponse claim = service.claim(command(newKey(), " Ama@Example.COM ")).claim();

        assertAll(
                () -> assertEquals(AMA, claim.buyerEmail()),
                () -> assertEquals(AMA, claims.findById(claim.id()).orElseThrow().buyerEmail()));
    }

    @Test
    void identicalRetryReplaysTheSameClaimWithoutIssuingAnother() {
        String key = newKey();
        ClaimResponse first = service.claim(command(key, AMA)).claim();

        ClaimOutcome retry = service.claim(command(key, AMA));

        assertAll(
                () -> assertEquals(first,
                        assertInstanceOf(ClaimOutcome.Replayed.class, retry).claim()),
                () -> assertEquals(1, claims.findByTicketTypeId(3L).size()),
                () -> assertEquals(1L, claims.countIssued(3L)));
    }

    @Test
    void retryWithDifferentlyCasedEmailIsStillTheSamePurchase() {
        String key = newKey();
        service.claim(command(key, AMA));

        ClaimOutcome retry = service.claim(command(key, " Ama@Example.COM"));

        assertAll(
                () -> assertInstanceOf(ClaimOutcome.Replayed.class, retry),
                () -> assertEquals(1L, claims.countIssued(3L)));
    }

    @Test
    void reusingAKeyForADifferentBuyerIsRefused() {
        String key = newKey();
        service.claim(command(key, AMA));

        IdempotencyKeyReusedException error = assertThrows(IdempotencyKeyReusedException.class,
                () -> service.claim(command(key, "kofi@example.com")));

        assertAll(
                () -> assertEquals("This Idempotency-Key was already used for a different claim"
                        + " on ticket type 3; use a new key for a new claim", error.getMessage()),
                () -> assertEquals(1L, claims.countIssued(3L)));
    }

    @Test
    void sameKeyWhileTheFirstRequestIsInFlightIsRefused() {
        ClaimCommand command = command(newKey(), AMA);
        idempotencyKeys.reserve(scopeOf(command), RequestFingerprint.of(command.canonicalForm()));

        IdempotencyInFlightException error = assertThrows(IdempotencyInFlightException.class,
                () -> service.claim(command));

        assertAll(
                () -> assertEquals("A claim with this Idempotency-Key for ticket type 3 is still"
                        + " being processed; retry with the same key shortly", error.getMessage()),
                () -> assertEquals(0L, claims.countIssued(3L)));
    }

    @Test
    void aDifferentBodyIsRefusedAs422EvenWhileTheKeyIsInFlight() {
        ClaimCommand original = command(newKey(), AMA);
        idempotencyKeys.reserve(scopeOf(original), RequestFingerprint.of(original.canonicalForm()));

        ClaimCommand different = command(original.idempotencyKey(), "kofi@example.com");

        assertThrows(IdempotencyKeyReusedException.class, () -> service.claim(different));
    }

    @Test
    void refusesOnceCapacityIsReached() {
        fillConferencePass();

        SoldOutException error = assertThrows(SoldOutException.class,
                () -> service.claim(command(newKey(), "late@example.com")));

        assertAll(
                () -> assertEquals("Ticket type 3 is sold out (capacity 5)", error.getMessage()),
                () -> assertEquals(CONFERENCE_PASS_CAPACITY, claims.countIssued(3L)));
    }

    @Test
    void aSoldOutAttemptReleasesItsKeySoARetryIsReEvaluatedNotInFlight() {
        fillConferencePass();
        ClaimCommand late = command(newKey(), "late@example.com");
        assertThrows(SoldOutException.class, () -> service.claim(late));

        assertThrows(SoldOutException.class, () -> service.claim(late));
    }

    @Test
    void sameKeyOnAnotherTicketTypeIsAnIndependentClaim() {
        String key = newKey();
        service.claim(command(key, AMA));

        ClaimOutcome other = service.claim(new ClaimCommand(new TicketTypeRef(1L, 1L), key, AMA));

        assertInstanceOf(ClaimOutcome.Issued.class, other);
    }

    @ParameterizedTest(name = "event {0}, ticket type {1} -> {2}")
    @CsvSource(delimiter = ';', value = {
            "99; 3; Event 99 not found",
            "2; 99; Ticket type 99 not found for event 2",
            "1; 3; Ticket type 3 not found for event 1"})
    void unknownOrMismatchedTicketTypeIsNotFound(Long eventId, Long ticketTypeId, String message) {
        ClaimCommand command = new ClaimCommand(new TicketTypeRef(eventId, ticketTypeId),
                newKey(), AMA);

        NotFoundException error = assertThrows(NotFoundException.class,
                () -> service.claim(command));

        assertEquals(message, error.getMessage());
    }

    @Test
    void listReturnsTheTicketTypesClaimsOldestFirst() {
        ClaimResponse first = service.claim(command(newKey(), AMA)).claim();
        service.claim(new ClaimCommand(new TicketTypeRef(1L, 1L), newKey(), AMA));
        ClaimResponse third = service.claim(command(newKey(), "kofi@example.com")).claim();

        assertEquals(List.of(first, third), service.list(CONFERENCE_PASS));
    }

    @Test
    void listForAnUnknownTicketTypeIsNotFound() {
        assertThrows(NotFoundException.class, () -> service.list(new TicketTypeRef(2L, 99L)));
    }

    @Test
    void getReturnsTheClaim() {
        ClaimResponse issued = service.claim(command(newKey(), AMA)).claim();

        assertEquals(issued, service.get(CONFERENCE_PASS, issued.id()));
    }

    @Test
    void getDoesNotFindAnotherTicketTypesClaim() {
        ClaimResponse elsewhere =
                service.claim(new ClaimCommand(new TicketTypeRef(1L, 1L), newKey(), AMA)).claim();

        NotFoundException error = assertThrows(NotFoundException.class,
                () -> service.get(CONFERENCE_PASS, elsewhere.id()));

        assertEquals("Claim 1 not found for ticket type 3", error.getMessage());
    }

    @Test
    void getForAnUnknownClaimIsNotFound() {
        assertThrows(NotFoundException.class, () -> service.get(CONFERENCE_PASS, 42L));
    }

    @Test
    void concurrentBuyersNeverExceedCapacity() throws Exception {
        List<Callable<ClaimOutcome>> buyers = new ArrayList<>();
        for (int i = 0; i < CONCURRENT_BUYERS; i++) {
            String email = "buyer" + i + "@example.com";
            buyers.add(() -> service.claim(command(newKey(), email)));
        }

        List<Future<ClaimOutcome>> results = runTogether(buyers);

        assertAll(
                () -> assertEquals(CONFERENCE_PASS_CAPACITY, countSucceeded(results)),
                () -> assertEquals(CONFERENCE_PASS_CAPACITY, claims.countIssued(3L)));
    }

    @Test
    void concurrentRetriesOfOnePurchaseIssueExactlyOneTicket() throws Exception {
        ClaimCommand purchase = command(newKey(), AMA);
        List<Callable<ClaimOutcome>> retries = new ArrayList<>();
        for (int i = 0; i < CONCURRENT_BUYERS; i++) {
            retries.add(() -> service.claim(purchase));
        }

        runTogether(retries);

        assertAll(
                () -> assertEquals(1, claims.findByTicketTypeId(3L).size()),
                () -> assertEquals(1L, claims.countIssued(3L)));
    }

    @Test
    void cancelAppendsACancelledTransitionAtTheCurrentTime() {
        ClaimResponse issued = service.claim(command(newKey(), AMA)).claim();
        clock.advance(Duration.ofMinutes(5));

        ClaimResponse cancelled = service.cancel(CONFERENCE_PASS, issued.id());

        assertAll(
                () -> assertEquals(ClaimStatus.CANCELLED, cancelled.status()),
                () -> assertEquals(NOW, cancelled.claimedAt()),
                () -> assertEquals(2, cancelled.history().size()),
                () -> assertEquals(NOW.plus(Duration.ofMinutes(5)),
                        cancelled.history().get(1).at()),
                () -> assertEquals(0L, claims.countIssued(3L)));
    }

    @Test
    void repeatedCancelReturnsTheSameStateAndDoesNotGrowHistory() {
        ClaimResponse issued = service.claim(command(newKey(), AMA)).claim();
        ClaimResponse first = service.cancel(CONFERENCE_PASS, issued.id());
        clock.advance(Duration.ofMinutes(5));

        ClaimResponse repeat = service.cancel(CONFERENCE_PASS, issued.id());

        assertAll(
                () -> assertEquals(first, repeat),
                () -> assertEquals(2, repeat.history().size()));
    }

    @Test
    void cancellingFreesASeatOnASoldOutTicketType() {
        fillConferencePass();
        service.cancel(CONFERENCE_PASS, 1L);

        ClaimOutcome resale = service.claim(command(newKey(), "late@example.com"));

        assertAll(
                () -> assertInstanceOf(ClaimOutcome.Issued.class, resale),
                () -> assertEquals(CONFERENCE_PASS_CAPACITY, claims.countIssued(3L)),
                () -> assertEquals(CONFERENCE_PASS_CAPACITY + 1,
                        claims.findByTicketTypeId(3L).size()));
    }

    @Test
    void cancellingAnotherTicketTypesClaimIsNotFound() {
        ClaimResponse elsewhere =
                service.claim(new ClaimCommand(new TicketTypeRef(1L, 1L), newKey(), AMA)).claim();

        NotFoundException error = assertThrows(NotFoundException.class,
                () -> service.cancel(CONFERENCE_PASS, elsewhere.id()));

        assertAll(
                () -> assertEquals("Claim 1 not found for ticket type 3", error.getMessage()),
                () -> assertEquals(ClaimStatus.ISSUED, claims.findById(1L).orElseThrow().status()));
    }

    @Test
    void cancellingAnUnknownClaimIsNotFound() {
        assertThrows(NotFoundException.class, () -> service.cancel(CONFERENCE_PASS, 42L));
    }

    private void fillConferencePass() {
        for (int i = 0; i < CONFERENCE_PASS_CAPACITY; i++) {
            service.claim(command(newKey(), "buyer" + i + "@example.com"));
        }
    }

    private static List<Future<ClaimOutcome>> runTogether(List<Callable<ClaimOutcome>> tasks)
            throws InterruptedException {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            return executor.invokeAll(tasks);
        }
    }

    // Losers fail with sold out or in-flight; anything else is a real failure and is rethrown.
    private static long countSucceeded(List<Future<ClaimOutcome>> results)
            throws InterruptedException {
        long succeeded = 0;
        for (Future<ClaimOutcome> result : results) {
            try {
                result.get();
                succeeded++;
            } catch (ExecutionException failure) {
                assertInstanceOf(SoldOutException.class, failure.getCause());
            }
        }
        return succeeded;
    }

    private static ClaimCommand command(String key, String email) {
        return new ClaimCommand(CONFERENCE_PASS, key, email);
    }

    private static IdempotencyScope scopeOf(ClaimCommand command) {
        return new IdempotencyScope(command.ticketType().ticketTypeId(), command.idempotencyKey());
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }
}
