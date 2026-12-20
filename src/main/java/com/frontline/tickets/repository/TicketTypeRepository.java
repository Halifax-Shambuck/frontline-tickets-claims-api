package com.frontline.tickets.repository;

import com.frontline.tickets.model.TicketType;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Repository
public class TicketTypeRepository {

    private final Map<Long, TicketType> store = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    public TicketTypeRepository() {
        save(new TicketType(null, 1L, "General admission", new BigDecimal("150.00"), 500));
        save(new TicketType(null, 1L, "Early bird", new BigDecimal("100.00"), 50));
        save(new TicketType(null, 2L, "Conference pass", new BigDecimal("300.00"), 5));
    }

    public List<TicketType> findAll() {
        return store.values().stream().sorted(Comparator.comparing(TicketType::getId)).toList();
    }

    public List<TicketType> findByEventId(Long eventId) {
        return findAll().stream().filter(t -> t.getEventId().equals(eventId)).toList();
    }

    public Optional<TicketType> findById(Long id) { return Optional.ofNullable(store.get(id)); }

    public TicketType save(TicketType t) {
        Long id = t.getId() != null ? t.getId() : sequence.incrementAndGet();
        TicketType saved = new TicketType(id, t.getEventId(), t.getName(), t.getPrice(), t.getCapacity());
        store.put(id, saved);
        return saved;
    }

    public void deleteById(Long id) { store.remove(id); }
}
