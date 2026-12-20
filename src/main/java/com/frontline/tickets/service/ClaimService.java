package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.dto.ClaimTransitionResponse;
import com.frontline.tickets.dto.TicketTypeResponse;
import com.frontline.tickets.exception.IdempotencyInFlightException;
import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.exception.SoldOutException;
import com.frontline.tickets.model.Claim;
import com.frontline.tickets.model.IdempotencyRecord;
import com.frontline.tickets.model.IdempotencyRecord.Completed;
import com.frontline.tickets.model.IdempotencyRecord.InProgress;
import com.frontline.tickets.model.IdempotencyScope;
import com.frontline.tickets.model.RequestFingerprint;
import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.IdempotencyRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Owns the claim business rules: a ticket is never issued twice for one Idempotency-Key, and a
 * ticket type never issues more claims than its capacity.
 */
@Service
public class ClaimService {

    private final TicketTypeService ticketTypes;
    private final ClaimRepository claims;
    private final IdempotencyRepository idempotencyKeys;
    private final Clock clock;
    private final Map<Long, ReentrantLock> capacityLocks = new ConcurrentHashMap<>();

    public ClaimService(TicketTypeService ticketTypes, ClaimRepository claims,
                        IdempotencyRepository idempotencyKeys, Clock clock) {
        this.ticketTypes = ticketTypes;
        this.claims = claims;
        this.idempotencyKeys = idempotencyKeys;
        this.clock = clock;
    }

    public ClaimOutcome claim(ClaimCommand command) {
        TicketTypeResponse ticketType = requireTicketType(command.ticketType());
        IdempotencyScope scope = new IdempotencyScope(ticketType.id(), command.idempotencyKey());
        RequestFingerprint fingerprint = RequestFingerprint.of(command.canonicalForm());
        return idempotencyKeys.reserve(scope, fingerprint)
                .map(holder -> answerRepeat(holder, fingerprint, ticketType.id()))
                .orElseGet(() -> issueReserved(scope, ticketType, command));
    }

    public List<ClaimResponse> list(TicketTypeRef ref) {
        requireTicketType(ref);
        return claims.findByTicketTypeId(ref.ticketTypeId()).stream()
                .map(ClaimService::toResponse)
                .toList();
    }

    public ClaimResponse get(TicketTypeRef ref, Long claimId) {
        return toResponse(requireClaim(ref, claimId));
    }

    // Cancelling frees capacity (only ISSUED claims count) but never removes the claim, and a
    // repeated cancellation returns the same state without growing the history.
    public ClaimResponse cancel(TicketTypeRef ref, Long claimId) {
        Claim claim = requireClaim(ref, claimId);
        Instant at = clock.instant();
        return toResponse(claims.recordTransition(claim.id(), current -> current.cancel(at)));
    }

    private Claim requireClaim(TicketTypeRef ref, Long claimId) {
        requireTicketType(ref);
        return claims.findById(claimId)
                .filter(claim -> claim.ticketTypeId().equals(ref.ticketTypeId()))
                .orElseThrow(() -> new NotFoundException(
                        "Claim " + claimId + " not found for ticket type " + ref.ticketTypeId()));
    }

    // Reuses the existing lookup so claims report unknown events/types exactly as ticket types do.
    private TicketTypeResponse requireTicketType(TicketTypeRef ref) {
        return ticketTypes.get(ref.eventId(), ref.ticketTypeId());
    }

    // The fingerprint check comes first: a different body is a client bug whatever the key's state.
    private ClaimOutcome answerRepeat(IdempotencyRecord holder, RequestFingerprint fingerprint,
                                      Long ticketTypeId) {
        if (!holder.fingerprint().equals(fingerprint)) {
            throw new IdempotencyKeyReusedException(ticketTypeId);
        }
        return switch (holder) {
            case InProgress stillRunning -> throw new IdempotencyInFlightException(ticketTypeId);
            case Completed completed -> new ClaimOutcome.Replayed(loadIssued(completed.claimId()));
        };
    }

    // Any failure frees the key, so the client may retry once the cause (e.g. sold out) clears.
    private ClaimOutcome issueReserved(IdempotencyScope scope, TicketTypeResponse ticketType,
                                       ClaimCommand command) {
        try {
            Claim issued = issueWithinCapacity(ticketType, command);
            idempotencyKeys.complete(scope, issued.id());
            return new ClaimOutcome.Issued(toResponse(issued));
        } catch (RuntimeException failure) {
            idempotencyKeys.release(scope);
            throw failure;
        }
    }

    // Count-then-append is check-then-act, so it runs under one lock per ticket type.
    private Claim issueWithinCapacity(TicketTypeResponse ticketType, ClaimCommand command) {
        ReentrantLock lock =
                capacityLocks.computeIfAbsent(ticketType.id(), id -> new ReentrantLock());
        lock.lock();
        try {
            if (claims.countIssued(ticketType.id()) >= ticketType.capacity()) {
                throw new SoldOutException(ticketType.id(), ticketType.capacity());
            }
            return claims.append(Claim.issue(ticketType.eventId(), ticketType.id(),
                    command.buyerEmail().trim(), clock.instant()));
        } finally {
            lock.unlock();
        }
    }

    private ClaimResponse loadIssued(Long claimId) {
        return claims.findById(claimId)
                .map(ClaimService::toResponse)
                .orElseThrow(() -> new IllegalStateException(
                        "Idempotency record points at missing claim " + claimId));
    }

    static ClaimResponse toResponse(Claim claim) {
        List<ClaimTransitionResponse> history = claim.history().stream()
                .map(step -> new ClaimTransitionResponse(step.status(), step.at()))
                .toList();
        return new ClaimResponse(claim.id(), claim.eventId(), claim.ticketTypeId(),
                claim.buyerEmail(), claim.status(), claim.claimedAt(), history);
    }
}
