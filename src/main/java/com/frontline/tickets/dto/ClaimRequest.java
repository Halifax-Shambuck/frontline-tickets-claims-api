package com.frontline.tickets.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "A request to claim one ticket")
public record ClaimRequest(
        // 254 is the longest address SMTP can deliver to (RFC 5321 path limit).
        @Schema(description = "Buyer's email; trimmed and lowercased before it is stored and"
                + " before retries are compared",
                example = "ama@example.com")
        @NotBlank @Email @Size(max = 254) String buyerEmail) {
}
