package com.frontline.tickets.service;

import com.frontline.tickets.dto.EventRequest;
import com.frontline.tickets.dto.EventResponse;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.model.Event;
import com.frontline.tickets.repository.EventRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class EventService {

    private final EventRepository events;

    public EventService(EventRepository events) { this.events = events; }

    public List<EventResponse> list() { return events.findAll().stream().map(EventService::toResponse).toList(); }

    public EventResponse get(Long id) { return toResponse(find(id)); }

    public EventResponse create(EventRequest r) {
        return toResponse(events.save(new Event(null, r.name(), r.venue(), r.startsAt())));
    }

    public EventResponse update(Long id, EventRequest r) {
        find(id);
        return toResponse(events.save(new Event(id, r.name(), r.venue(), r.startsAt())));
    }

    public void delete(Long id) {
        find(id);
        events.deleteById(id);
    }

    private Event find(Long id) {
        return events.findById(id).orElseThrow(() -> new NotFoundException("Event " + id + " not found"));
    }

    static EventResponse toResponse(Event e) {
        return new EventResponse(e.getId(), e.getName(), e.getVenue(), e.getStartsAt());
    }
}
