package com.frontline.tickets.repository;

import com.frontline.tickets.model.Claim;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Append-only claim store: there is deliberately no delete, and a stored claim may only be
 * replaced by a version whose history extends the stored one.
 */
@Repository
public class ClaimRepository {

    private final Map<Long, Claim> store = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    public Claim append(Claim claim) {
        if (claim.id() != null) {
            throw new IllegalArgumentException(
                    "A new claim must not have an id, got " + claim.id());
        }
        Claim stored = claim.withId(sequence.incrementAndGet());
        store.put(stored.id(), stored);
        return stored;
    }

    public Claim recordTransition(Claim updated) {
        return store.compute(updated.id(), (id, current) -> requireExtension(current, updated));
    }

    public Optional<Claim> findById(Long id) {
        return Optional.ofNullable(store.get(id));
    }

    public List<Claim> findByTicketTypeId(Long ticketTypeId) {
        return store.values().stream()
                .filter(claim -> claim.ticketTypeId().equals(ticketTypeId))
                .sorted(Comparator.comparing(Claim::id))
                .toList();
    }

    public long countIssued(Long ticketTypeId) {
        return store.values().stream()
                .filter(claim -> claim.ticketTypeId().equals(ticketTypeId))
                .filter(Claim::isIssued)
                .count();
    }

    private static Claim requireExtension(Claim current, Claim updated) {
        if (current == null) {
            throw new IllegalArgumentException("Claim " + updated.id() + " does not exist");
        }
        if (!updated.extendsHistoryOf(current)) {
            throw new IllegalStateException("Claim " + updated.id() + " history may only grow");
        }
        return updated;
    }
}
