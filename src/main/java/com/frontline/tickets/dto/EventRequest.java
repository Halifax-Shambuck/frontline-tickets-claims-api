package com.frontline.tickets.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

public record EventRequest(@NotBlank String name, @NotBlank String venue, @NotNull LocalDateTime startsAt) {
}
