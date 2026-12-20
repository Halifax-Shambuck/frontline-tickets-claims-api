# TESTING.md: what is covered, and what is not

## How to run
```bash
mvn test          # all tests, including the OpenAPI drift check (no server needed)
mvn test -Dtest=OpenApiSpecDriftTest -Dopenapi.update=true   # regenerate docs/openapi.yaml
```

## Result
- **Baseline** (starter, `docs/baseline-test-output.txt`): 12 run, 0 failures. Run twice, so the
  result is deterministic.
- **Final** (`docs/final-test-output.txt`): 135 run, **0 failures, 0 errors, 1 skipped**.
  - The skipped test is the spec *writer*, which runs only with `-Dopenapi.update=true`.
  - The original 12 tests still pass, and their files are byte-identical to the starter.

## What the tests cover

| Test class | Kind | Proves |
|---|---|---|
| `ClaimApiTest` (31) | HTTP contract via MockMvc, with a fresh seeded context per test | See the breakdown below |
| `ClaimServiceTest` (25) | Sociable unit tests: real repositories, real `TicketTypeService`, controlled `Clock`, no mocks | See the breakdown below |
| `ClaimRepositoryTest` (12) | Unit | Sequential ids; no id allowed on append; **`appendWithinCapacity` refuses when full and stores nothing**; a cancelled claim frees its seat; **20 concurrent appends on capacity 5 → exactly 5 stored**; filtering and order; `countIssued` ignores cancelled claims; the history can only grow; **20 concurrent cancels → exactly 2 history entries** |
| `IdempotencyRepositoryTest` (14) | Unit | Reserve, complete and release semantics; a completed key is never released; error messages never contain the key; the TTL boundary at 86399s (held) and 86400s (expired); **50 concurrent reservations → 1 winner** |
| `ClaimTest`, `RequestFingerprintTest`, `IdempotencyScopeTest` (30) | Unit | Immutability and defensive copies; cancelling twice is a no-op; the official SHA-256 test vector; **keys accepted at 16 and 128 characters, rejected at 15, 129 and 100,000 characters and with blank or non-URL-safe characters** |
| `GlobalExceptionHandlerTest` (9) | Unit | Each domain exception gives its status and `code`; every `ErrorCode` gives its status |
| `OpenApiSpecDriftTest` (1 + 1 writer) | Contract | `docs/openapi.yaml` equals the generated spec. It fails with a regenerate command on drift or when the file is missing, and tolerates CRLF line endings |
| `EventApiTest`, `TicketTypeApiTest` (12) | Existing contract | Unchanged and green |

**`ClaimApiTest` (31) proves:**
- the happy path: 201 + Location + body, with no `Idempotent-Replayed` header
- a mixed-case email is stored and returned lowercased
- **an identical retry: 201, the same id and Location, `Idempotent-Replayed: true`, and still 1
  claim**
- the error paths:
  - 422 for a reused key
  - 409 in-flight, from a pre-seeded reservation
  - 409 sold out
  - 404 ×3 on POST
  - 400 for a missing, malformed or over-long key, and for an invalid email
  - header and body errors reported together
- GET one and GET list, plus 404 ×2
- cancellation:
  - cancel → 200
  - **a repeat cancel gives a strictly equal body, and the history stays at 2**
  - 404 ×2
  - sold out → cancel → a new buyer gets 201
- capacity changed through the existing PUT *between* requests is honoured, whether raised or
  lowered

**`ClaimServiceTest` (25) proves:**
- the business rules at service level: issue, replay, case-insensitive email matching, the stored
  email being the same normalised form the fingerprint uses, 422,
  in-flight 409 via the public `reserve()` seam, and sold out
- that a sold-out attempt releases its key
- that keys are scoped per ticket type
- the 404s, and list/get/cancel
- **20 concurrent buyers on capacity 5 → exactly 5 issued**
- **20 concurrent retries of one purchase → exactly 1 claim**

### Mutation checks (done by hand; PIT is not configured)
Each mutant was applied temporarily, the tests were run, and the original code was restored.

| Mutant | Result |
|---|---|
| Remove the per-ticket-type capacity lock (originally in the service) | Concurrency test **failed 5 of 5 runs** |
| Remove the lock from `ClaimRepository.appendWithinCapacity` (after the hygiene fix) | Repository and service concurrency tests **failed 3 of 3 runs** |
| Remove the "already cancelled → return this" guard | **4 tests failed** across model, repository, service and API |
| Change an OpenAPI annotation | Drift test **failed** with the regenerate message |

### Coverage (JaCoCo 0.8.14, run from the CLI; the pom is unchanged)
- **New claim code:** `ClaimRepository` 33/33 lines and 8/8 branches, `IdempotencyRepository`
  28/28 and 12/12, `IdempotencyScope` 6/6 and 4/4, `ClaimController` 18/18 and 2/2, and
  `ClaimService` 49/50 lines and 4/4 branches.
- **Not covered, deliberately:**
  - `RequestFingerprint`: the `NoSuchAlgorithmException` catch. Every JVM must ship SHA-256, so
    this branch cannot be reached.
  - `GlobalExceptionHandler.parameterName`: the fallbacks for a constrained parameter that is not a
    header, and for `@RequestHeader(name=...)`. No current endpoint has either. They are defensive.
  - `Claim`: the `history == null` constructor guard.
  - `ClaimService.loadIssued`: the "idempotency record points at a missing claim" guard. Claims are
    never deleted, so a completed key always finds its claim. It is defensive.
  - `IdempotencyRepository`'s periodic sweep is executed by the tests (both branches), but its
    effect is memory reclamation only, which the public API cannot observe. Expiry itself is
    tested through the per-key check, which runs on every reserve.
  - Starter code (`EventService`, the existing controllers, `TicketsApiApplication.main`): one line
    each that the starter's own tests never reached. This is pre-existing.

## What is NOT covered or NOT guaranteed (honest gaps)

1. **Nothing is durable.** Claims and idempotency keys live in memory, so a restart loses all of
   them, including the purchase history the brief says must never be lost. Production needs a
   database. The repository classes are the seam where it would go.
2. **Single instance only.** The capacity lock (`ReentrantLock`) and the key reservation
   (`putIfAbsent`) protect one JVM. Two app instances could oversell or double-issue. Running
   several instances needs:
   - a unique constraint on `(ticketTypeId, idempotencyKey)`
   - an atomic conditional insert or row lock for capacity
3. **No authentication.**
   - Keys are scoped per ticket type, not per caller.
   - Any client that knows a claim URI can cancel it.
   - Once auth exists, the key scope becomes `(callerId, ticketTypeId, key)` and cancellation
     becomes owner/admin only (403 otherwise).
4. **Capacity is read once per request, before the lock.** A capacity change made through the
   existing PUT *during* a single claim request is not seen by that request. Changes *between*
   requests are tested and honoured.
5. **Malformed JSON and non-numeric path ids** (for example `/api/events/abc`) return Spring Boot's
   default error body `{timestamp,status,error,path}`, **not** `ApiError`. This is true for
   **every** endpoint, starter and new. It was measured against the running app and left unchanged
   so the existing endpoints' behaviour stays exactly as it was. It is the next contract fix to make.
6. **A reused key after 24 hours counts as a new purchase.** This is by design (the TTL), but a
   client that retries after a day would get a second ticket.
7. **A theoretical gap between append and complete.** If marking a key complete failed after the
   claim was appended, the key would be released while the claim exists, and a retry could then
   issue a second ticket. It can only happen if the reservation vanished mid-request, which needs
   it to be over 24 hours old. Untested.
8. **The transport is not exercised.** MockMvc runs in-process, so these are untested:
   - real sockets and HTTP/2
   - servlet filters and security
   - container timeouts
   - a real client timing out and retrying

   The retry is simulated by sending the same request twice, and concurrency is proven at service
   level with virtual threads, not with an HTTP load test.
9. **No PIT mutation run and no JaCoCo gate in the build.** Coverage and mutation checks above were
   run by hand. Adding `jacoco-maven-plugin` and `pitest-maven` to the pom would make them
   enforced.
10. **Claims for past events are not blocked.** Event 1 in the seed data is already in the past.
11. **Claims of a deleted ticket type are kept but not reachable through the API,** because the
    claim endpoints answer 404 under a missing parent. An admin audit endpoint is the future fix.
