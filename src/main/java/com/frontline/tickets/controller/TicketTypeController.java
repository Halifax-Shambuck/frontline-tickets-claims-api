package com.frontline.tickets.controller;

import com.frontline.tickets.dto.TicketTypeRequest;
import com.frontline.tickets.dto.TicketTypeResponse;
import com.frontline.tickets.service.TicketTypeService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/events/{eventId}/ticket-types")
public class TicketTypeController {

    private final TicketTypeService service;

    public TicketTypeController(TicketTypeService service) { this.service = service; }

    @GetMapping
    public List<TicketTypeResponse> list(@PathVariable Long eventId) { return service.listForEvent(eventId); }

    @GetMapping("/{id}")
    public TicketTypeResponse get(@PathVariable Long eventId, @PathVariable Long id) { return service.get(eventId, id); }

    @PostMapping
    public ResponseEntity<TicketTypeResponse> create(@PathVariable Long eventId,
                                                     @Valid @RequestBody TicketTypeRequest request) {
        TicketTypeResponse created = service.create(eventId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public TicketTypeResponse update(@PathVariable Long eventId, @PathVariable Long id,
                                     @Valid @RequestBody TicketTypeRequest request) {
        return service.update(eventId, id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long eventId, @PathVariable Long id) {
        service.delete(eventId, id);
        return ResponseEntity.noContent().build();
    }
}
