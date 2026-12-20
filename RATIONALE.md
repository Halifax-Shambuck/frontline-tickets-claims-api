# RATIONALE.md: why the claim feature is built this way

The contract is set out in [DESIGN.md](DESIGN.md), which was committed before any code. This note
explains the **decisions** behind it, so they can be defended. It also records where the
implementation refined the design.

## 1. Retry safety: why a client-generated `Idempotency-Key`

**The problem:** a buyer's browser times out and resends `POST .../claims`. The server cannot tell
whether that request is the same purchase retried or a second purchase. Only the client knows.
So the client has to say so, and that is what the key is for.

| Option | Why not (or why) |
|---|---|
| Natural key `(ticketTypeId, buyerEmail)` | It would wrongly block a buyer's genuine second ticket |
| Client-chosen claim id + `PUT` | This *is* idempotent, but it moves id generation to the client and breaks this API's existing style (server-assigned ids, POST + 201 + Location) |
| **`Idempotency-Key` header on POST (chosen)** | It keeps server-assigned ids, tells "the same purchase retried" apart from "a new purchase", and is the established pattern for payments |

**How it is made safe, not just declared safe:**
- **Atomic reservation.** The key is reserved with `ConcurrentHashMap.putIfAbsent`, so of two
  identical requests arriving together, exactly one wins. Tested: 50 threads give 1 winner, and
  20 concurrent retries of one purchase give 1 claim.
- **Fingerprinting.** The key is bound to a SHA-256 fingerprint of the canonical request
  (`ticketTypeId|lowercase(trim(email))`), so one key can never stand for two different claims.
  The store keeps the hash, not the email.
- **A completed key replays the original result.** The response is the same 201, the same body and
  the same Location, with no new claim and no capacity used. `Idempotent-Replayed: true` lets
  support logs and clients see that it was a replay.
- **A failed attempt releases its key,** so a retry after a seat frees up is evaluated again rather
  than being stuck. A *completed* key is never released.
- **Keys expire after 24 hours.** Retries happen within seconds, and the store must not grow
  forever. Claims themselves never expire.
- **Where the rules live:** all of them are in `ClaimService`. The controller only maps HTTP.

**Exact state after an identical retry:**
- The claims store is unchanged (1 claim).
- The key store is unchanged: `Completed(claimId=1)`.
- `countIssued` is unchanged.
- The response is 201 with the identical body and Location, plus `Idempotent-Replayed: true`.

## 2. Status codes: why each one

| Outcome | Status | Reason |
|---|---|---|
| Claim issued | **201** + Location | A new resource was created; Location names it |
| Identical retry of a finished claim | **201** (replay) | The client must see the outcome it missed, so it gets the same answer it would have got. A 200 would make clients special-case retries |
| Body invalid, or key missing or malformed | **400** | The request is malformed; `fields` names each problem, the header included |
| Unknown event, ticket type or claim | **404** | The resource does not exist. Messages match the existing endpoints, because the service reuses `TicketTypeService.get` |
| Sold out | **409** `SOLD_OUT` | The request is valid but conflicts with the resource's current state, and it can succeed later after a cancellation |
| Same key while the first request is still running | **409** `IDEMPOTENCY_KEY_IN_FLIGHT` | It conflicts with an in-progress request. The client should retry the same key shortly |
| Same key, different body | **422** `IDEMPOTENCY_KEY_REUSED` | The request is well-formed but semantically wrong: one key cannot mean two claims |

**Why a `code` field:**
- Two outcomes share 409 but need opposite reactions: *stop and tell the buyer* versus *wait and
  retry*.
- Adding a field to `ApiError` is additive, so existing clients and the existing `$.fields.*` tests
  are unaffected.
- RFC 9457 `ProblemDetail` was **not** adopted, because the website already parses `ApiError`.

**Why 404 (not 410 Gone, not a cascade delete) for claims under a deleted ticket type:**
- The parent already answers 404, and a sub-resource must not contradict it.
- 410 would change existing behaviour.
- A cascade delete would destroy history.
- Ticket-type ids are never reused, so orphaned claims can never reattach to a new type.

## 3. How the coming tiers fit without a rewrite

The founder is about to add tiered categories (standard, VIP) with their own capacity and price.
In this API **a tier is a ticket type**, and `TicketType` already carries `capacity` and `price`.

- A claim always names its `ticketTypeId`, so capacity is checked per tier automatically.
- The capacity lock is **per ticket type**, so a VIP rush never blocks standard sales.
- Idempotency keys are scoped per ticket type, so a key on VIP cannot collide with one on standard.
- **Adding a tier is a `POST /api/events/{id}/ticket-types`. It needs zero changes** to the claim
  URIs, DTOs, service rules or tests.

If tiers later need to differ in behaviour, the place to change is the ticket type, not the claim
flow. Examples are a per-buyer limit for VIP, or a different sale window.

## 4. The improvement beyond the brief: idempotent cancellation that keeps history

`PUT /api/events/{eventId}/ticket-types/{ticketTypeId}/claims/{claimId}/cancellation`

**What the business needs:**
- Refunds and no-shows happen. Without cancellation, a refunded seat stays "sold" forever, which is
  lost revenue on sold-out events.
- Deleting the claim would destroy the dispute trail the founder insists on.

**What it does:**
- It sets the claim to `CANCELLED` and appends `{CANCELLED, at}` to its history. The claim stays.
- Because capacity counts only `ISSUED` claims, the seat is **released for resale**. Tested: sold
  out → cancel → a new buyer gets 201, and the next buyer gets 409 again.

**Why `PUT` and not `DELETE` or `POST`:**
- PUT sets a state, so repeating it is naturally idempotent: the same 200, the same body, and **no
  extra history entry**. No key is needed.
- DELETE would mean the claim is gone, which contradicts "history is never lost".
- POST would need its own Idempotency-Key to be retry-safe.

**Concurrency:** the transition runs inside `ConcurrentHashMap.compute`, so 20 simultaneous
cancels still give exactly one `CANCELLED` entry. An earlier read-then-write version would have
returned 500 on a race; it was caught while designing this step.

**Future:** once auth exists, only the claim's owner or an admin may cancel, and anyone else gets
403. That change is additive, and the URI does not change.

## 5. Backward compatibility: what changed for existing clients

| Existing surface | Change | Breaking? |
|---|---|---|
| All existing URIs, verbs, status codes and bodies | none | no |
| Error bodies | a new `code` field | no (additive) |
| Existing controllers | OpenAPI annotations only, which document the statuses they already return (201, 204, 400, 404) | no |
| `EventApiTest`, `TicketTypeApiTest` | byte-identical to the starter | n/a |

## 6. Where the implementation refined DESIGN.md
All refinements are in the commit history and none changes the contract.

- **`recordTransition(id, transition)`** applies a status change atomically inside `compute`. This
  closes the double-cancel race.
- **The repository *enforces* append-only.** A stored claim can only be replaced by one whose
  history extends it.
- **`IdempotencyRecord` is a sealed type** (`InProgress | Completed`), handled with an exhaustive
  `switch`. A new state would not compile until it is handled.
- **`ErrorCode` carries its HTTP status,** so each code maps to exactly one status.
- **The OpenAPI spec gets a fixed relative server and a title,** so the exported spec is identical
  wherever it is generated.

### Hygiene review fixes
Four findings from the professional hygiene check were fixed together. None changes the contract.

1. **The capacity check is now atomic *in the repository*.** Before, `ClaimService` already
   serialised count-then-append with a per-ticket-type lock, and a deliberate lock-removal test
   proved it. But `countIssued` and `append` were separate public methods, so a future caller could
   combine them unsafely.
   - Now `ClaimRepository.appendWithinCapacity(claim, capacity)` is the **only** way to add a claim
     (`append` is private). It counts and inserts under the ticket type's lock, like a database
     `INSERT … WHERE count < capacity`.
   - It returns `Optional.empty()` when full, a result object for an expected outcome. The service
     turns that into 409 `SOLD_OUT`, so the service keeps the rule and the data owner guarantees
     atomicity.
   - With the lock deliberately removed, the concurrency tests fail 3 of 3 times.
2. **Expiry no longer scans the whole key store on every claim.** The caller's own key is checked
   for expiry in O(1) on every reserve, so correctness never depends on the sweep. The O(n) sweep
   that reclaims other expired keys runs at most once per `SWEEP_INTERVAL` (1 minute). A
   `compareAndSet` on the next-sweep time means only one caller per interval pays for it.
3. **The domain enforces the key format.** `IdempotencyScope` now rejects any key that is not 16 to
   128 characters of `[A-Za-z0-9-]`. Before, it only rejected blank keys and relied on the
   controller.
   - The pattern is one constant, `IdempotencyScope.KEY_PATTERN`. The controller's `@Pattern` and
     the OpenAPI schema use it too, so the rule cannot drift.
   - The cap bounds the memory each stored key can take.
   - While here, an internal error message that printed the whole scope, **including the key**, was
     changed to name only the ticket type, matching the rule that keys never reach logs.
4. **The stored email is the canonical one.** `ClaimCommand.normalisedEmail()` (trimmed and
   lowercased) now feeds **both** the retry fingerprint and the stored `buyerEmail`. Before, the
   stored value kept the client's casing, so one buyer could be recorded as `Ama@Example.com` and
   `ama@example.com`.
