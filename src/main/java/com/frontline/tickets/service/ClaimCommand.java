package com.frontline.tickets.service;

import java.util.Locale;

public record ClaimCommand(TicketTypeRef ticketType, String idempotencyKey, String buyerEmail) {

    private static final String SEPARATOR = "|";

    // One canonical email for both storage and the retry fingerprint, so " Ama@Example.com" and
    // "ama@example.com" are the same purchase and the same recorded buyer.
    String normalisedEmail() {
        return buyerEmail.trim().toLowerCase(Locale.ROOT);
    }

    String canonicalForm() {
        return ticketType.ticketTypeId() + SEPARATOR + normalisedEmail();
    }
}
