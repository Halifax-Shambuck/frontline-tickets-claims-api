package com.frontline.tickets.dto;

import java.math.BigDecimal;

public record TicketTypeResponse(Long id, Long eventId, String name, BigDecimal price, int capacity) {
}
