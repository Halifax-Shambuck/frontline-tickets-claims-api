package com.frontline.tickets.dto;

import java.time.LocalDateTime;

public record EventResponse(Long id, String name, String venue, LocalDateTime startsAt) {
}
