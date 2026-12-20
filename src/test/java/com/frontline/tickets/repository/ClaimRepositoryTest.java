package com.frontline.tickets.repository;

import com.frontline.tickets.model.Claim;
import com.frontline.tickets.model.ClaimStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClaimRepositoryTest {

    private static final Instant AT = Instant.parse("2026-12-20T10:00:00Z");
    private static final int CONCURRENT_CALLERS = 20;
    private static final int CAPACITY = 5;
    private static final int UNLIMITED = Integer.MAX_VALUE;

    private final ClaimRepository claims = new ClaimRepository();

    @Test
    void appendAssignsSequentialIds() {
        Claim first = append(issue(3L, "ama@example.com"));
        Claim second = append(issue(3L, "kofi@example.com"));

        assertAll(
                () -> assertEquals(1L, first.id()),
                () -> assertEquals(2L, second.id()),
                () -> assertEquals(first, claims.findById(1L).orElseThrow()));
    }

    @Test
    void appendRejectsAClaimThatAlreadyHasAnId() {
        Claim withId = issue(3L, "ama@example.com").withId(7L);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> claims.appendWithinCapacity(withId, UNLIMITED));

        assertEquals("A new claim must not have an id, got 7", error.getMessage());
    }

    @Test
    void appendWithinCapacityRefusesOnceTheTicketTypeIsFullAndStoresNothing() {
        for (int i = 0; i < CAPACITY; i++) {
            claims.appendWithinCapacity(issue(3L, "buyer" + i + "@example.com"), CAPACITY);
        }

        Optional<Claim> refused =
                claims.appendWithinCapacity(issue(3L, "late@example.com"), CAPACITY);

        assertAll(
                () -> assertTrue(refused.isEmpty()),
                () -> assertEquals(CAPACITY, claims.findByTicketTypeId(3L).size()));
    }

    @Test
    void appendWithinCapacityCountsOnlyIssuedClaimsOfThatType() {
        Claim toCancel = append(issue(3L, "ama@example.com"));
        append(issue(1L, "other@example.com"));
        claims.recordTransition(toCancel.id(), claim -> claim.cancel(AT.plusSeconds(60)));

        Optional<Claim> resold = claims.appendWithinCapacity(issue(3L, "kofi@example.com"), 1);

        assertTrue(resold.isPresent());
    }

    @Test
    void concurrentAppendsNeverExceedCapacity() throws Exception {
        List<Callable<Optional<Claim>>> buyers = new ArrayList<>();
        for (int i = 0; i < CONCURRENT_CALLERS; i++) {
            Claim claim = issue(3L, "buyer" + i + "@example.com");
            buyers.add(() -> claims.appendWithinCapacity(claim, CAPACITY));
        }

        long stored = 0;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Future<Optional<Claim>> result : executor.invokeAll(buyers)) {
                stored += result.get().isPresent() ? 1 : 0;
            }
        }

        assertEquals(CAPACITY, stored);
        assertEquals(CAPACITY, claims.countIssued(3L));
    }

    @Test
    void findByIdIsEmptyForAnUnknownClaim() {
        assertTrue(claims.findById(99L).isEmpty());
    }

    @Test
    void findByTicketTypeIdReturnsOnlyThatTypeOldestFirst() {
        Claim first = append(issue(3L, "ama@example.com"));
        append(issue(1L, "other@example.com"));
        Claim third = append(issue(3L, "kofi@example.com"));

        assertEquals(List.of(first, third), claims.findByTicketTypeId(3L));
    }

    @Test
    void countIssuedIgnoresCancelledClaimsAndOtherTypes() {
        append(issue(3L, "ama@example.com"));
        Claim toCancel = append(issue(3L, "kofi@example.com"));
        append(issue(1L, "other@example.com"));

        claims.recordTransition(toCancel.id(), claim -> claim.cancel(AT.plusSeconds(60)));

        assertEquals(1L, claims.countIssued(3L));
    }

    @Test
    void recordTransitionStoresTheExtendedHistory() {
        Claim issued = append(issue(3L, "ama@example.com"));

        claims.recordTransition(issued.id(), claim -> claim.cancel(AT.plusSeconds(60)));

        Claim stored = claims.findById(issued.id()).orElseThrow();
        assertAll(
                () -> assertEquals(ClaimStatus.CANCELLED, stored.status()),
                () -> assertEquals(2, stored.history().size()));
    }

    @Test
    void recordTransitionRefusesToRewriteHistory() {
        Claim issued = append(issue(3L, "ama@example.com"));
        claims.recordTransition(issued.id(), claim -> claim.cancel(AT.plusSeconds(60)));

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> claims.recordTransition(issued.id(), cancelled -> issued));

        assertAll(
                () -> assertEquals("Claim 1 history may only grow", error.getMessage()),
                () -> assertEquals(ClaimStatus.CANCELLED,
                        claims.findById(1L).orElseThrow().status()));
    }

    @Test
    void recordTransitionRefusesAnUnknownClaim() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> claims.recordTransition(42L, claim -> claim.cancel(AT)));

        assertEquals("Claim 42 does not exist", error.getMessage());
    }

    @Test
    void concurrentCancellationsOfOneClaimAppendExactlyOneTransition() throws Exception {
        Claim issued = append(issue(3L, "ama@example.com"));
        List<Callable<Claim>> cancellations = new ArrayList<>();
        for (int i = 0; i < CONCURRENT_CALLERS; i++) {
            Instant at = AT.plusSeconds(i + 1);
            cancellations.add(() -> claims.recordTransition(issued.id(), c -> c.cancel(at)));
        }

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Future<Claim> result : executor.invokeAll(cancellations)) {
                assertEquals(ClaimStatus.CANCELLED, result.get().status());
            }
        }

        assertEquals(2, claims.findById(issued.id()).orElseThrow().history().size());
    }

    private Claim append(Claim claim) {
        return claims.appendWithinCapacity(claim, UNLIMITED).orElseThrow();
    }

    private static Claim issue(Long ticketTypeId, String email) {
        return Claim.issue(2L, ticketTypeId, email, AT);
    }
}
