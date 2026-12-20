package com.frontline.tickets.service;

import java.util.Locale;

public record ClaimCommand(TicketTypeRef ticketType, String idempotencyKey, String buyerEmail) {

    private static final String SEPARATOR = "|";

    // Trim and lowercase so " Ama@Example.com" and "ama@example.com" count as the same purchase.
    String canonicalForm() {
        return ticketType.ticketTypeId() + SEPARATOR
                + buyerEmail.trim().toLowerCase(Locale.ROOT);
    }
}
