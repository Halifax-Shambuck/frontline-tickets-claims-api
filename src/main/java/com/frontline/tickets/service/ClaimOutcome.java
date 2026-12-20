package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimResponse;

/**
 * Whether a claim was issued now or is the replay of an earlier identical request. Both answer
 * 201 with the same body; only a replay carries the Idempotent-Replayed header.
 */
public sealed interface ClaimOutcome {

    ClaimResponse claim();

    record Issued(ClaimResponse claim) implements ClaimOutcome {
    }

    record Replayed(ClaimResponse claim) implements ClaimOutcome {
    }
}
