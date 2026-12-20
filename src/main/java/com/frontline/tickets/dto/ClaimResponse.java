package com.frontline.tickets.dto;

import com.frontline.tickets.model.ClaimStatus;

import java.time.Instant;
import java.util.List;

// Deliberately exposes no Idempotency-Key, fingerprint or lock state: those are server internals.
public record ClaimResponse(Long id, Long eventId, Long ticketTypeId, String buyerEmail,
                            ClaimStatus status, Instant claimedAt,
                            List<ClaimTransitionResponse> history) {

    public ClaimResponse {
        history = List.copyOf(history);
    }
}
