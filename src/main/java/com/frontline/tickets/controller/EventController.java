package com.frontline.tickets.controller;

import com.frontline.tickets.dto.EventRequest;
import com.frontline.tickets.dto.EventResponse;
import com.frontline.tickets.service.EventService;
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

@Tag(name = "Events")
@RestController
@RequestMapping("/api/events")
public class EventController {

    // Documentation only: these describe the statuses the endpoints already return.
    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String NOT_FOUND = "Unknown event. code = NOT_FOUND";
    private static final String BAD_REQUEST =
            "Invalid body; `fields` names each problem. code = VALIDATION_FAILED";

    private final EventService service;

    public EventController(EventService service) { this.service = service; }

    @Operation(summary = "List the events")
    @ApiResponse(responseCode = "200", description = "All events",
            content = @Content(mediaType = JSON,
                    array = @ArraySchema(schema = @Schema(implementation = EventResponse.class))))
    @GetMapping
    public List<EventResponse> list() { return service.list(); }

    @Operation(summary = "Fetch one event")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The event",
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = EventResponse.class))),
            @ApiResponse(responseCode = "404", description = NOT_FOUND,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class)))})
    @GetMapping("/{id}")
    public EventResponse get(@PathVariable Long id) { return service.get(id); }

    @Operation(summary = "Add an event")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Event created",
                    headers = @Header(name = "Location", description = "URI of the event",
                            schema = @Schema(type = "string", format = "uri")),
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = EventResponse.class))),
            @ApiResponse(responseCode = "400", description = BAD_REQUEST,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class)))})
    @PostMapping
    public ResponseEntity<EventResponse> create(@Valid @RequestBody EventRequest request) {
        EventResponse created = service.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "Change an event")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The updated event",
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = EventResponse.class))),
            @ApiResponse(responseCode = "400", description = BAD_REQUEST,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = NOT_FOUND,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class)))})
    @PutMapping("/{id}")
    public EventResponse update(@PathVariable Long id, @Valid @RequestBody EventRequest request) {
        return service.update(id, request);
    }

    @Operation(summary = "Remove an event")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Event removed"),
            @ApiResponse(responseCode = "404", description = NOT_FOUND,
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ApiError.class)))})
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
