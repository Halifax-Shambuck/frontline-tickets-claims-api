package com.frontline.tickets.dto;

import com.frontline.tickets.model.ClaimStatus;

import java.time.Instant;

public record ClaimTransitionResponse(ClaimStatus status, Instant at) {
}
