package com.frontline.tickets.model;

import java.math.BigDecimal;

public class TicketType {
    private final Long id;
    private final Long eventId;
    private final String name;
    private final BigDecimal price;
    private final int capacity;

    public TicketType(Long id, Long eventId, String name, BigDecimal price, int capacity) {
        this.id = id;
        this.eventId = eventId;
        this.name = name;
        this.price = price;
        this.capacity = capacity;
    }

    public Long getId() { return id; }
    public Long getEventId() { return eventId; }
    public String getName() { return name; }
    public BigDecimal getPrice() { return price; }
    public int getCapacity() { return capacity; }
}
