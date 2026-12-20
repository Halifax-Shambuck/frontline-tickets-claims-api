package com.frontline.tickets.dto;

import com.frontline.tickets.model.ClaimStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

// Deliberately exposes no Idempotency-Key, fingerprint or lock state: those are server internals.
@Schema(description = "An issued ticket. Never deleted; status changes append to `history`.")
public record ClaimResponse(
        Long id,
        Long eventId,
        Long ticketTypeId,
        String buyerEmail,
        @Schema(description = "Current status: the last entry of `history`") ClaimStatus status,
        @Schema(description = "When the ticket was issued: the first entry of `history`")
        Instant claimedAt,
        @Schema(description = "Every status change, oldest first; only ever grows")
        List<ClaimTransitionResponse> history) {

    public ClaimResponse {
        history = List.copyOf(history);
    }
}
