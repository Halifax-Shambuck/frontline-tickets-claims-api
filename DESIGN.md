# DESIGN.md: Claim-a-ticket

This note was written and committed **before any code change**. It sets the contract for the new
feature: the resource, URIs, verbs, status codes, and exactly what happens when the same request
arrives twice.

## 1. Constraints from the brief
- The existing `/api/events/**` and `/api/events/{eventId}/ticket-types/**` endpoints, their status
  codes and their response bodies must stay **exactly** as they are. All changes are additive.
- A buyer claims a ticket, and the API issues it.
- When the event is sold out, the API refuses clearly.
- The same claim sent twice must **never** issue a second ticket.
- Claim history is never lost, so a disputed purchase can always be reconstructed.
- Tiered categories (standard, VIP, each with its own capacity and price) are coming soon. The claim
  feature must absorb them without a rewrite.

## 2. Trace of an existing request (read before designing)
`POST /api/events/1/ticket-types` with `{"name":"VIP","price":450.00,"capacity":40}`:

1. **`TicketTypeController.create`**
   - Spring deserialises the body into `TicketTypeRequest`.
   - `@Valid` runs `@NotBlank`/`@NotNull`/`@DecimalMin`/`@Min`. If one fails,
     `MethodArgumentNotValidException` goes to `GlobalExceptionHandler.invalid`, which returns
     **400** with `ApiError.fields{name→message}`. The service is never called.
2. **`TicketTypeService.create`**
   - `requireEvent(1)` calls `EventRepository.existsById`. If the event is missing, it throws
     `NotFoundException`, which becomes **404**.
   - It builds `new TicketType(null, 1, ...)`.
3. **`TicketTypeRepository.save`**
   - The id is null, so it takes `sequence.incrementAndGet()` (4, because 3 are seeded).
   - It stores an immutable copy in a `ConcurrentHashMap`.
4. **Back in the service:** `toResponse` maps the entity to the `TicketTypeResponse` record. The
   entity never leaves the service.
5. **Back in the controller:** `ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")` builds
   the Location. It returns **201** with `Location: .../api/events/1/ticket-types/4`.

The new feature copies this pattern: validation at the boundary, business rules in the service,
storage in a repository, and DTOs going out.

**Seed data that matters here:**
- event 1 "Highlife Night" has ticket types 1 (capacity 500) and 2 (capacity 50)
- event 2 "Tech in Kumasi" has ticket type 3 "Conference pass" (capacity **5**)

## 3. Resource model
A **claim** is one issued ticket of one **ticket type**. It is a sub-resource of the ticket type,
because the ticket type already owns the `capacity` and `price` that a claim draws from.

```
Event 1──* TicketType 1──* Claim 1──* ClaimTransition (ISSUED, CANCELLED)
```

**Claim fields:**
- `id`
- `eventId`
- `ticketTypeId`
- `buyerEmail`: stored trimmed and lowercased, the same form the retry fingerprint uses
- `status` (`ISSUED` | `CANCELLED`)
- `history`: a list of `{status, at}` that only ever grows

The claim time is `history[0].at`. A cancellation time is the time of the `CANCELLED` entry.

**Tiers:** a VIP tier is simply another ticket type, with its own capacity and price. A claim always
names its `ticketTypeId`, so capacity is checked per tier automatically. Adding tiers needs **no
change** to the claim URIs, DTOs, service rule or tests.

## 4. Endpoints
Base: `/api/events/{eventId}/ticket-types/{ticketTypeId}/claims`

| Verb | URI | Headers | Body | Success |
|---|---|---|---|---|
| POST | `/claims` | `Idempotency-Key` **required** | `{"buyerEmail":"ama@example.com"}` | **201** + `Location: .../claims/{claimId}` + claim body |
| GET | `/claims` | (none) | (none) | **200**, every claim for the type, oldest first, including cancelled ones |
| GET | `/claims/{claimId}` | (none) | (none) | **200**, the claim with its full history |
| PUT | `/claims/{claimId}/cancellation` | (none) | (none) | **200**, the claim in `CANCELLED` (this is the improvement, see §9) |

- **Why POST for the claim:** the server assigns the claim id, and a claim is not a replacement of
  something the client names. POST is not idempotent by HTTP semantics, so the retry safety is added
  explicitly (§6).
- **Why GETs need no key:** GET is safe and idempotent by definition, so a key would add nothing.

## 5. Status codes

| Situation | Status | `ApiError.code` | Why this code |
|---|---|---|---|
| Claim issued | 201 + Location | n/a | A new resource was created |
| Same key, same body, original finished | 201, the **identical** body and Location, plus `Idempotent-Replayed: true` | n/a | The client sees the outcome it missed. The extra header lets logs tell a replay apart |
| Body invalid (blank or malformed email) | 400 | `VALIDATION_FAILED` | The request is malformed; `fields.buyerEmail` says why |
| `Idempotency-Key` missing or malformed | 400 | `VALIDATION_FAILED` | Same shape; `fields["Idempotency-Key"]` says why |
| Unknown event, ticket type (or type of another event), or claim | 404 | `NOT_FOUND` | The resource does not exist |
| Ticket type sold out | 409 | `SOLD_OUT` | The request is valid but conflicts with the current state of the resource. A retry can succeed after a cancellation |
| Same key, original still being processed | 409 | `IDEMPOTENCY_KEY_IN_FLIGHT` | The request conflicts with one still in progress. The client should retry shortly |
| Same key, **different** body | 422 | `IDEMPOTENCY_KEY_REUSED` | The request is well-formed but semantically wrong: one key cannot stand for two claims |

**The `Idempotent-Replayed` header is part of the contract.**
- `Idempotent-Replayed: true` appears **only** on a replayed 201. A first-time 201 never carries it.
- It is an additive response header, so existing clients ignore it safely.
- It lets support logs and clients tell "the ticket was issued just now" apart from "you already
  had this ticket".
- `ClaimApiTest` checks that it is present on the replay and absent on the first response.
- The OpenAPI spec documents it as a response header.

**Why two different 409s:** clients must react differently. `SOLD_OUT` means *stop and tell the
buyer*. `IDEMPOTENCY_KEY_IN_FLIGHT` means *wait and retry the same key*. Both share one status, so a
machine-readable `code` tells them apart.

## 6. Retry safety: exactly what happens when the same request arrives twice

### Mechanism: a client-generated `Idempotency-Key` header
- **Lifetime:** the browser generates a key (a UUIDv4 is recommended) **once per purchase intent**,
  and sends the same key on every retry of that purchase.
- **Format:** 16 to 128 characters of `[A-Za-z0-9-]`. Short or guessable keys are rejected with 400.
  The rule is enforced at the HTTP boundary **and** by the domain type `IdempotencyScope`, from one
  shared pattern, so an oversized key can never be stored.
- **Scope:** the key is unique per `(ticketTypeId, key)`. The same key on another ticket type is a
  different claim.
  - *Limitation:* there is no authentication, so keys cannot yet be scoped per caller. Once auth
    exists, the scope becomes `(callerId, ticketTypeId, key)`. That change happens inside the
    service, and the contract stays the same.
- **Fingerprint:** SHA-256 (hex) of the canonical form `ticketTypeId|lowercase(trim(buyerEmail))`.
  Trimming and lowercasing mean `" Ama@Example.com"` and `"ama@example.com"` count as the same claim.
  The idempotency store keeps only the hash, not a second copy of the email.

### State machine (it lives in `ClaimService`, not the controller)
The store is `IdempotencyRepository`, a `ConcurrentHashMap` keyed by the scope.

1. **Existence check.** The event and ticket type must exist, else 404. Nothing is stored for a 404.
2. **Reserve the key.** `putIfAbsent(scope, IN_PROGRESS(fingerprint, createdAt))` is atomic, so
   exactly one of two concurrent identical requests wins.
3. **If the key was already present:**
   - The fingerprint differs → **422** `IDEMPOTENCY_KEY_REUSED`.
   - The entry is `IN_PROGRESS` → **409** `IDEMPOTENCY_KEY_IN_FLIGHT`.
   - The entry is `COMPLETED(claimId)` → load the claim and **replay 201** with the same body and
     Location. **No new claim is created and no capacity is used.**
4. **If this request won the reservation:** take the per-ticket-type lock. If
   `countIssued(ticketTypeId) >= capacity`, throw **409** `SOLD_OUT`. Otherwise append the claim.
   Then release the lock.
5. **On success,** the entry becomes `COMPLETED(claimId)`.
6. **On any failure** (sold out, or an unexpected error), the entry is **removed**. Failures are not
   cached, so a retry after a cancellation can succeed. The cost is that a retried sold-out request
   is re-evaluated rather than replayed. That is acceptable because it gives the same 409 unless
   capacity has really been freed.

### Example: exact state after an identical retry
Take ticket type 3 (capacity 5, none issued yet). The request is
`POST /api/events/2/ticket-types/3/claims`, `Idempotency-Key: 7d1e...`, body
`{"buyerEmail":"ama@example.com"}`.

| | Response | Claims stored for type 3 | Idempotency entry |
|---|---|---|---|
| 1st request | 201, `Location .../claims/1` | 1 (ISSUED) | `COMPLETED(claimId=1)` |
| Retry, same key and body (the network dropped the first response) | 201, same body, `Location .../claims/1`, `Idempotent-Replayed: true` | **still 1** | unchanged |
| Same key with `bob@example.com` | 422 `IDEMPOTENCY_KEY_REUSED` | still 1 | unchanged |
| A new key, after 5 claims are already issued | 409 `SOLD_OUT` | 5 | the entry for the new key was removed |

### Key expiry (TTL)
- Entries live for **24 hours** from `createdAt`, measured with an injected `java.time.Clock`.
- An expired entry is evicted when its own key is next reserved, which is O(1). A full sweep of
  other expired entries runs at most once per minute, so claims never pay an O(n) scan each.
  *(Refined after the hygiene check; see RATIONALE.md §6.)*
- After expiry, the same key counts as a new purchase. This is a documented trade-off: retries
  happen within seconds or minutes, and an unbounded store would grow forever.
- A stale `IN_PROGRESS` entry, for example after a crash between reserve and complete, also expires
  with the TTL.
- **Only idempotency entries expire. Claims are never deleted.**

### Why this mechanism (alternatives considered)
- **Natural key `(ticketTypeId, buyerEmail)`:** this would wrongly block a buyer from legitimately
  buying two tickets.
- **Client-supplied claim id with PUT:** this is idempotent, but it pushes id generation to the
  client and changes the resource-creation style used elsewhere in this API (server-assigned ids,
  POST + 201).
- **An Idempotency-Key on POST:** this keeps server-assigned ids, separates "same purchase retried"
  from "a second purchase", and is the widely used industry pattern for payments.

## 7. Concurrency
- The capacity rule is check-then-act, so counting and appending run as **one atomic repository
  operation**, `ClaimRepository.appendWithinCapacity(claim, capacity)`. It holds a per-ticket-type
  `ReentrantLock`, like a database conditional insert. There is no other way to add a claim.
  Claims on different ticket types do not block each other.
- `ClaimService` still owns the rule: which capacity applies, and that "full" means 409
  `SOLD_OUT`. *(Refined after the hygiene check; see RATIONALE.md §6.)*
- **Lock order:** the idempotency reservation is lock-free (`putIfAbsent`) and always comes first.
  Then the single ticket-type lock is taken. No code path takes two locks, so deadlock is impossible.
- The lock lives inside one JVM. Running several instances would need a database unique constraint
  or row lock instead. This is stated in TESTING.md.

## 8. Error contract (an additive extension of the existing `ApiError`)
- Existing shape: `{timestamp, status, error, message, fields}`.
- New shape: `{timestamp, status, error, message, fields, code}`.
- `fields` is unchanged, so existing clients and the `$.fields.*` assertions keep working. Adding a
  response field is a non-breaking change.
- The existing 404 and 400 responses now also carry `code` (`NOT_FOUND`, `VALIDATION_FAILED`). This
  is additive.
- No stack traces or Java class names ever appear in error bodies.
- We do **not** switch to RFC 9457 `ProblemDetail`. The website already parses `ApiError`, and
  replacing the shape would break it.

## 9. Improvement beyond the brief: idempotent cancellation that keeps history
`PUT /api/events/{eventId}/ticket-types/{ticketTypeId}/claims/{claimId}/cancellation`

- **What it does:** it sets the claim to `CANCELLED` and appends `{CANCELLED, at}` to its history.
  Because `countIssued` counts only `ISSUED` claims, the seat is **freed for resale**. The claim
  itself is never deleted.
- **Why PUT:** it sets the cancellation state, so repeating it gives the same result. A second call
  returns **200** with the same body and **does not append another transition**. A retry is therefore
  harmless without any key.
- **Why not DELETE:** DELETE would mean the claim is removed, which contradicts "history is never
  lost".
- **Business value:** refunds and no-shows can release capacity to new buyers, and the dispute trail
  (when the claim was issued and when it was cancelled) stays complete.
- **Different caller (future auth):** today any client that knows the URI can cancel, and this is a
  stated limitation. Once auth exists, only the claim's owner or an admin may cancel, and anyone else
  gets **403**. That change is additive and the URI stays the same.

## 10. Layering
| Layer | New class | Responsibility |
|---|---|---|
| Controller | `ClaimController` | Bind and validate the header and body, call the service, return 201 + Location / 200. No business rules |
| Service | `ClaimService` | Existence checks, the idempotency state machine, the capacity rule (which capacity, sold out → 409), cancellation, mapping to DTOs |
| Repository | `ClaimRepository`, `IdempotencyRepository` | In-memory storage. Atomic capacity-checked append. Claims are never deleted |
| DTO | `ClaimRequest`, `ClaimResponse`, `ClaimTransitionResponse` | The contract. They expose no key, hash or lock state |

Every collaborator is constructor-injected, and a `Clock` bean is injected for timestamps and TTL.

## 11. Known pre-existing issues, deliberately left alone
- The starter uses wildcard imports and seeds data in repository constructors. Changing them risks
  the existing contract for no business value.
- The existing `PUT .../ticket-types/{id}` can lower `capacity` below the number already issued.
  Changing that endpoint's behaviour would break the website's contract. Claims just become sold out
  until capacity rises again.
- Deleting a ticket type does not delete its claims, so the history is preserved. The claim
  endpoints for that type then return **404**. The alternatives were 410 Gone and a cascade delete.
  We chose 404 because:
  - **It is consistent with the parent.** The existing contract answers 404 for a deleted ticket
    type (`TicketTypeApiTest.deletesATicketType`). A sub-resource must not contradict its parent:
    `.../ticket-types/3` returning 404 while `.../ticket-types/3/claims` returns 410 would be
    incoherent.
  - **410 would be a breaking change.** It would need the existing endpoints to start answering 410,
    or `TicketTypeRepository` to keep tombstones of deleted types. Both change existing behaviour or
    code that the website relies on.
  - **A cascade delete would destroy purchase history,** and the brief says history must never be
    lost.
  - **Orphaned claims are safe.** Ticket-type ids come from an `AtomicLong` and are never reused, so
    an orphaned claim can never reappear under a different, new ticket type.
  - **Future option:** an audit endpoint such as `GET /api/claims/{claimId}` (admin only once auth
    exists) could expose orphaned history for disputes. It is out of scope here.
- Event 1 is dated 2026-12-19 (in the past), and claims for past events are not blocked. This is
  out of scope and recorded as a future rule.
