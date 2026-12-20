package com.frontline.tickets.service;

/** The (event, ticket type) pair every claim operation is addressed by. */
public record TicketTypeRef(Long eventId, Long ticketTypeId) {
}
