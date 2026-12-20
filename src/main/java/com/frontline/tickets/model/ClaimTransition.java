package com.frontline.tickets.model;

import java.time.Instant;
import java.util.Objects;

public record ClaimTransition(ClaimStatus status, Instant at) {

    public ClaimTransition {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(at, "at");
    }
}
