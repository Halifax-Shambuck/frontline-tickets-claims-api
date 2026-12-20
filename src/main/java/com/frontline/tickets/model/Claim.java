package com.frontline.tickets.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One issued ticket of one ticket type. Immutable: a status change produces a new Claim whose
 * history extends the old one, so a disputed purchase can always be reconstructed.
 */
public record Claim(Long id, Long eventId, Long ticketTypeId, String buyerEmail,
                    List<ClaimTransition> history) {

    public Claim {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(ticketTypeId, "ticketTypeId");
        if (buyerEmail == null || buyerEmail.isBlank()) {
            throw new IllegalArgumentException("buyerEmail must not be blank");
        }
        if (history == null || history.isEmpty()) {
            throw new IllegalArgumentException(
                    "history must contain at least the issue transition");
        }
        history = List.copyOf(history);
    }

    public static Claim issue(Long eventId, Long ticketTypeId, String buyerEmail, Instant at) {
        List<ClaimTransition> history = List.of(new ClaimTransition(ClaimStatus.ISSUED, at));
        return new Claim(null, eventId, ticketTypeId, buyerEmail, history);
    }

    public Claim withId(Long newId) {
        return new Claim(newId, eventId, ticketTypeId, buyerEmail, history);
    }

    // Cancelling twice must not grow the history, so a repeated cancellation is harmless.
    public Claim cancel(Instant at) {
        if (status() == ClaimStatus.CANCELLED) {
            return this;
        }
        List<ClaimTransition> extended = new ArrayList<>(history);
        extended.add(new ClaimTransition(ClaimStatus.CANCELLED, at));
        return new Claim(id, eventId, ticketTypeId, buyerEmail, extended);
    }

    public ClaimStatus status() {
        return history.getLast().status();
    }

    public Instant claimedAt() {
        return history.getFirst().at();
    }

    public boolean isIssued() {
        return status() == ClaimStatus.ISSUED;
    }

    public boolean extendsHistoryOf(Claim previous) {
        List<ClaimTransition> earlier = previous.history();
        return history.size() >= earlier.size()
                && history.subList(0, earlier.size()).equals(earlier);
    }
}
