package com.frontline.tickets.controller;

import com.frontline.tickets.dto.TicketTypeRequest;
import com.frontline.tickets.dto.TicketTypeResponse;
import com.frontline.tickets.service.TicketTypeService;
import com.frontline.tickets.web.GlobalExceptionHandler.ApiError;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@Tag(name = "Ticket types")
@RestController
@RequestMapping("/api/events/{eventId}/ticket-types")
public class TicketTypeController {

    // Documentation only: these describe the statuses the endpoints already return.
    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String NOT_FOUND =
            "Unknown event, or a ticket type of another event. code = NOT_FOUND";
    private static final String BAD_REQUEST =
            "Invalid body; `fields` names each problem. code = VALIDATION_FAILED";

    private final TicketTypeService service;

    public TicketTypeController(TicketTypeService service) { this.service = service; }

    @Operation(summary = "List an event's ticket types")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The event's ticket types",
                    content = @Content(mediaType = JSON, array = @ArraySchema(
                            schema = @Schema(implementation = TicketTypeResponse.class)))),
            @ApiResponse(responseCode = "404", description = NOT_FOUND,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class)))})
    @GetMapping
    public List<TicketTypeResponse> list(@PathVariable Long eventId) { return service.listForEvent(eventId); }

    @Operation(summary = "Fetch one ticket type")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The ticket type",
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = TicketTypeResponse.class))),
            @ApiResponse(responseCode = "404", description = NOT_FOUND,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class)))})
    @GetMapping("/{id}")
    public TicketTypeResponse get(@PathVariable Long eventId, @PathVariable Long id) { return service.get(eventId, id); }

    @Operation(summary = "Add a ticket type (a tier, such as standard or VIP)")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Ticket type created",
                    headers = @Header(name = "Location", description = "URI of the ticket type",
                            schema = @Schema(type = "string", format = "uri")),
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = TicketTypeResponse.class))),
            @ApiResponse(responseCode = "400", description = BAD_REQUEST,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = NOT_FOUND,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class)))})
    @PostMapping
    public ResponseEntity<TicketTypeResponse> create(@PathVariable Long eventId,
                                                     @Valid @RequestBody TicketTypeRequest request) {
        TicketTypeResponse created = service.create(eventId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "Change a ticket type")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The updated ticket type",
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = TicketTypeResponse.class))),
            @ApiResponse(responseCode = "400", description = BAD_REQUEST,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = NOT_FOUND,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class)))})
    @PutMapping("/{id}")
    public TicketTypeResponse update(@PathVariable Long eventId, @PathVariable Long id,
                                     @Valid @RequestBody TicketTypeRequest request) {
        return service.update(eventId, id, request);
    }

    @Operation(summary = "Remove a ticket type",
            description = "Its claims are kept (history is never lost); the claim endpoints for"
                    + " the removed type then answer 404.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Ticket type removed"),
            @ApiResponse(responseCode = "404", description = NOT_FOUND,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class)))})
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long eventId, @PathVariable Long id) {
        service.delete(eventId, id);
        return ResponseEntity.noContent().build();
    }
}
