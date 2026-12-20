package com.frontline.tickets.controller;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.service.ClaimCommand;
import com.frontline.tickets.service.ClaimOutcome;
import com.frontline.tickets.service.ClaimService;
import com.frontline.tickets.service.TicketTypeRef;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/** HTTP mapping only: every claim rule lives in ClaimService. */
@RestController
@RequestMapping("/api/events/{eventId}/ticket-types/{ticketTypeId}/claims")
public class ClaimController {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";
    // Long, URL-safe keys keep accidental collisions between purchases practically impossible.
    private static final String KEY_PATTERN = "[A-Za-z0-9-]{16,128}";
    private static final String KEY_RULE = "must be 16-128 characters of letters, digits or '-'";

    private final ClaimService service;

    public ClaimController(ClaimService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ClaimResponse> claim(
            @PathVariable Long eventId,
            @PathVariable Long ticketTypeId,
            @RequestHeader(IDEMPOTENCY_KEY) @Pattern(regexp = KEY_PATTERN, message = KEY_RULE)
            String idempotencyKey,
            @Valid @RequestBody ClaimRequest request) {
        TicketTypeRef ticketType = new TicketTypeRef(eventId, ticketTypeId);
        ClaimOutcome outcome = service.claim(
                new ClaimCommand(ticketType, idempotencyKey, request.buyerEmail()));
        URI location = locationOf(outcome.claim());
        return switch (outcome) {
            case ClaimOutcome.Issued issued -> ResponseEntity.created(location).body(issued.claim());
            case ClaimOutcome.Replayed replayed -> ResponseEntity.created(location)
                    .header(IDEMPOTENT_REPLAYED, Boolean.TRUE.toString())
                    .body(replayed.claim());
        };
    }

    @GetMapping
    public List<ClaimResponse> list(@PathVariable Long eventId, @PathVariable Long ticketTypeId) {
        return service.list(new TicketTypeRef(eventId, ticketTypeId));
    }

    @GetMapping("/{claimId}")
    public ClaimResponse get(@PathVariable Long eventId, @PathVariable Long ticketTypeId,
                             @PathVariable Long claimId) {
        return service.get(new TicketTypeRef(eventId, ticketTypeId), claimId);
    }

    private static URI locationOf(ClaimResponse claim) {
        return ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(claim.id()).toUri();
    }
}
