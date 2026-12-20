package com.frontline.tickets.model;

import java.time.LocalDateTime;

public class Event {
    private final Long id;
    private final String name;
    private final String venue;
    private final LocalDateTime startsAt;

    public Event(Long id, String name, String venue, LocalDateTime startsAt) {
        this.id = id;
        this.name = name;
        this.venue = venue;
        this.startsAt = startsAt;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getVenue() { return venue; }
    public LocalDateTime getStartsAt() { return startsAt; }
}
