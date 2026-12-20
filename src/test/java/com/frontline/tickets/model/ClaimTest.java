package com.frontline.tickets.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClaimTest {

    private static final Instant ISSUED_AT = Instant.parse("2026-12-20T10:00:00Z");
    private static final Instant CANCELLED_AT = Instant.parse("2026-12-20T11:00:00Z");
    private static final String EMAIL = "ama@example.com";

    @Test
    void issueStartsAsIssuedWithOneTransition() {
        Claim claim = Claim.issue(2L, 3L, EMAIL, ISSUED_AT);

        assertAll(
                () -> assertNull(claim.id()),
                () -> assertEquals(ClaimStatus.ISSUED, claim.status()),
                () -> assertTrue(claim.isIssued()),
                () -> assertEquals(ISSUED_AT, claim.claimedAt()),
                () -> assertEquals(1, claim.history().size()));
    }

    @Test
    void cancelAppendsTransitionAndKeepsTheOriginal() {
        Claim cancelled = Claim.issue(2L, 3L, EMAIL, ISSUED_AT).withId(1L).cancel(CANCELLED_AT);

        assertAll(
                () -> assertEquals(ClaimStatus.CANCELLED, cancelled.status()),
                () -> assertFalse(cancelled.isIssued()),
                () -> assertEquals(ISSUED_AT, cancelled.claimedAt()),
                () -> assertEquals(List.of(
                        new ClaimTransition(ClaimStatus.ISSUED, ISSUED_AT),
                        new ClaimTransition(ClaimStatus.CANCELLED, CANCELLED_AT)),
                        cancelled.history()));
    }

    @Test
    void cancellingTwiceDoesNotGrowTheHistory() {
        Claim once = Claim.issue(2L, 3L, EMAIL, ISSUED_AT).cancel(CANCELLED_AT);

        Claim twice = once.cancel(CANCELLED_AT.plusSeconds(60));

        assertAll(
                () -> assertSame(once, twice),
                () -> assertEquals(2, twice.history().size()));
    }

    @Test
    void historyIsADefensiveUnmodifiableCopy() {
        List<ClaimTransition> source = new ArrayList<>();
        source.add(new ClaimTransition(ClaimStatus.ISSUED, ISSUED_AT));
        Claim claim = new Claim(1L, 2L, 3L, EMAIL, source);

        source.add(new ClaimTransition(ClaimStatus.CANCELLED, CANCELLED_AT));

        assertAll(
                () -> assertEquals(1, claim.history().size()),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> claim.history().add(null)));
    }

    @Test
    void extendsHistoryOfIsTrueOnlyWhenEarlierHistoryIsAPrefix() {
        Claim issued = Claim.issue(2L, 3L, EMAIL, ISSUED_AT).withId(1L);
        Claim cancelled = issued.cancel(CANCELLED_AT);

        assertAll(
                () -> assertTrue(cancelled.extendsHistoryOf(issued)),
                () -> assertTrue(issued.extendsHistoryOf(issued)),
                () -> assertFalse(issued.extendsHistoryOf(cancelled)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void rejectsBlankBuyerEmail(String email) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> Claim.issue(2L, 3L, email, ISSUED_AT));

        assertEquals("buyerEmail must not be blank", error.getMessage());
    }

    @Test
    void rejectsEmptyHistory() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new Claim(1L, 2L, 3L, EMAIL, List.of()));

        assertEquals("history must contain at least the issue transition", error.getMessage());
    }
}
