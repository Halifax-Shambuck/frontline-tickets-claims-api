# Frontline Tickets: Events API

Starter repository for the **Spring Web Fundamentals** applied lab, extended with a **retry-safe
claim-a-ticket feature**. Read the lab brief alongside this repository. It explains the business,
what you must deliver, and how your work is assessed.

## What this is

The working, layered Spring Boot API (Spring Boot 4.1, JDK 21) that Frontline Tickets' website
uses to list events and the ticket types on sale. It has controller, service and repository layers,
request and response DTOs with validation, and a global error handler. It stores data in memory.

The extension lets a buyer **claim a ticket**:
- The API issues it.
- It refuses clearly when the ticket type is sold out.
- It **never issues a second ticket when the same claim arrives twice**.
- It keeps every claim's history.

## Running it

Needs JDK 21 and Maven.

```bash
mvn spring-boot:run      # starts the API on http://localhost:8080
mvn test                 # runs all tests, including the OpenAPI drift check
```

- The API description is at `http://localhost:8080/swagger-ui.html`.
- The exported spec is [`docs/openapi.yaml`](docs/openapi.yaml). A test keeps it equal to the code.
  After an intended API change, regenerate it with:
  `mvn test -Dtest=OpenApiSpecDriftTest -Dopenapi.update=true`

## The endpoints

These existing endpoints are unchanged in behaviour:

| Method | Path | What it does |
| --- | --- | --- |
| GET | `/api/events` | List the events |
| GET | `/api/events/{id}` | Fetch one event |
| POST | `/api/events` | Add an event |
| PUT | `/api/events/{id}` | Change an event |
| DELETE | `/api/events/{id}` | Remove an event |
| GET | `/api/events/{eventId}/ticket-types` | List an event's ticket types |
| GET | `/api/events/{eventId}/ticket-types/{id}` | Fetch one ticket type |
| POST | `/api/events/{eventId}/ticket-types` | Add a ticket type (a tier, such as standard or VIP) |
| PUT | `/api/events/{eventId}/ticket-types/{id}` | Change a ticket type |
| DELETE | `/api/events/{eventId}/ticket-types/{id}` | Remove a ticket type |

These endpoints are new. Base: `/api/events/{eventId}/ticket-types/{ticketTypeId}/claims`

| Method | Path | What it does | Statuses |
| --- | --- | --- | --- |
| POST | `/claims` + `Idempotency-Key` header | Claim a ticket, safe to retry | 201, 400, 404, 409, 422 |
| GET | `/claims` | Claim history of the ticket type, oldest first | 200, 404 |
| GET | `/claims/{claimId}` | One claim with its status history | 200, 404 |
| PUT | `/claims/{claimId}/cancellation` | Cancel; frees the seat and keeps the history (idempotent) | 200, 404 |

### Example
```bash
curl -i -X POST http://localhost:8080/api/events/2/ticket-types/3/claims \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: $(uuidgen)" \
  -d '{"buyerEmail":"ama@example.com"}'
```
Send it again with the **same** key and you get the same claim back (`201`,
`Idempotent-Replayed: true`). No second ticket is issued.

## Documents

| Document | What it holds |
| --- | --- |
| [DESIGN.md](DESIGN.md) | The API design note, committed before any code: resource model, URIs, verbs, status codes, and the exact behaviour when a request arrives twice |
| [RATIONALE.md](RATIONALE.md) | Why this retry-safety mechanism and these status codes, how tiers fit without a rewrite, and the improvement beyond the brief |
| [TESTING.md](TESTING.md) | What the tests cover, mutation and coverage checks, and the honest gaps |
| [docs/openapi.yaml](docs/openapi.yaml) | The exported OpenAPI spec, kept in sync by a test |
| `docs/baseline-test-output.txt`, `docs/final-test-output.txt` | `mvn test` before any change and at the end |
