package com.frontline.tickets.repository;

import com.frontline.tickets.model.Claim;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.UnaryOperator;

/**
 * Append-only claim store: there is deliberately no delete, a new claim can only be added
 * through a capacity-checked append, and a stored claim may only be replaced by a version whose
 * history extends the stored one.
 */
@Repository
public class ClaimRepository {

    private final Map<Long, Claim> store = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private final Map<Long, ReentrantLock> capacityLocks = new ConcurrentHashMap<>();

    /**
     * Counts the ticket type's issued claims and appends in one atomic step, like a database
     * conditional insert, so two claims for the last seat can never both succeed.
     *
     * @return the stored claim, or empty when the ticket type already has {@code capacity}
     *         issued claims
     */
    public Optional<Claim> appendWithinCapacity(Claim claim, int capacity) {
        ReentrantLock lock =
                capacityLocks.computeIfAbsent(claim.ticketTypeId(), id -> new ReentrantLock());
        lock.lock();
        try {
            if (countIssued(claim.ticketTypeId()) >= capacity) {
                return Optional.empty();
            }
            return Optional.of(append(claim));
        } finally {
            lock.unlock();
        }
    }

    // The transition is applied to the stored claim inside compute, so two concurrent status
    // changes are serialised per claim and each sees the other's result.
    public Claim recordTransition(Long id, UnaryOperator<Claim> transition) {
        return store.compute(id, (key, current) -> applyTransition(key, current, transition));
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

    private Claim append(Claim claim) {
        if (claim.id() != null) {
            throw new IllegalArgumentException(
                    "A new claim must not have an id, got " + claim.id());
        }
        Claim stored = claim.withId(sequence.incrementAndGet());
        store.put(stored.id(), stored);
        return stored;
    }

    private static Claim applyTransition(Long id, Claim current,
                                         UnaryOperator<Claim> transition) {
        if (current == null) {
            throw new IllegalArgumentException("Claim " + id + " does not exist");
        }
        Claim updated = transition.apply(current);
        if (!updated.extendsHistoryOf(current)) {
            throw new IllegalStateException("Claim " + id + " history may only grow");
        }
        return updated;
    }
}
