package com.frontline.tickets.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ClaimRequest(
        // 254 is the longest address SMTP can deliver to (RFC 5321 path limit).
        @NotBlank @Email @Size(max = 254) String buyerEmail) {
}
