# Architecture

## Component diagram

```mermaid
flowchart LR
  C[Customer] -->|REST + SSE| API
  R[Restaurant] -->|REST| API
  D[Rider] -->|ping, poll offers, accept| API
  P[Payment provider] -->|signed webhook| API

  subgraph APP["One Spring Boot deployable"]
    API[HTTP: auth, validation, errors]
    ORD[order: state machine, idempotency]
    PAY[payment: webhook verify + dedupe]
    LOC[location: Redis GEO]
    DSP[dispatch: worker, offers, accept]
    TRK[tracking: SSE + ETA]
    SUP[support: AI tool calls]
  end

  API --> ORD & PAY & LOC & DSP & TRK & SUP
  ORD -->|READY: enqueue job, same tx| PG[(PostgreSQL)]
  DSP -->|claim job: SKIP LOCKED| PG
  LOC --> RD[(Redis GEO)]
  DSP -->|nearest online riders| RD
  ORD -. after commit .-> TRK
  DSP -. after commit .-> TRK
```

## Data model (core tables)

```
orders (id, customer_id, restaurant_id, rider_id, status, payment_status, total, drop_lat/lng, idempotency_key)
order_items (order_id, name, qty, price)
order_events (order_id, type, from_status, to_status, actor_role, created_at)   -- audit trail
payment_events (event_id PK, type, order_id, amount, outcome)                   -- webhook dedupe
dispatch_jobs (order_id PK, status, attempts, next_attempt_at)                  -- the queue + per-order mutex
offers (id, order_id, rider_id, status, expires_at)                            -- 1 pending + 1 accepted max, via partial unique indexes
riders (id, capacity, used_slots)                                              -- used_slots <= capacity via CHECK constraint
restaurants (id, name, lat, lng)
app_users (id, role, home_lat/lng)
```

Rider positions live **only in Redis** (GEO set + last-seen ZSET) — never written to Postgres per ping.

## Key trade-offs

| Decision | Why | Alternative considered |
|---|---|---|
| Postgres table as the dispatch queue (not Kafka) | Job insert happens in the same transaction as the READY status change (transactional outbox) — a job can never be lost or duplicated. 50k orders/day is <1/sec average, far under what one Postgres instance handles | Kafka/RabbitMQ: adds a second system that can disagree with the DB about state |
| Per-order lock = the `dispatch_jobs` row (`FOR UPDATE`) | One mutex per order for offer/accept/expiry/cancel, so they serialize without ever locking the whole table | Application-level distributed lock (Redis): extra moving part, same guarantee |
| Capacity as a plain `used_slots` counter + `CHECK` constraint | The database itself refuses over-assignment even if application code has a bug | Counting live rows on every check: slower, and still needs a lock for correctness |
| Redis GEO for locations, not Postgres/PostGIS | O(log N) writes/searches; a write every 5s per rider is cheap; no SQL row growth from pings | Writing every ping to Postgres: unnecessary table growth and write load |
| SSE instead of WebSockets for tracking | One-way server push is all this needs; simpler, works through plain HTTP/proxies | WebSockets: bidirectional, not needed here, harder to proxy |
| AI only reads via tools bound to the caller's JWT identity | Status/ETA/delay-reason always come from code, never from the model's own claim — a guardrail rejects any contradicting answer | Trusting the model's text directly: cannot guarantee it matches the database |

## Required endpoints and tool names (kept exactly as specified)

- `POST /api/eval/actors` → response shape: `riders[].{id,token,capacity}`, `restaurants[].{id,token}`, `customers[].{id,token}`
- `GET /api/riders/{id}/offers` → `{"offers":[{"offer_id","order_id"}]}`
- `POST /api/payments/webhook` with header `X-Signature: t=<unix>,v1=<hex HMAC-SHA256>`
- AI support tool names: `get_order_status`, `get_order_timeline`, `get_dispatch_state`, `get_rider_location`,
  `get_eta`, `classify_delay`, `list_my_orders` (see `API_REFERENCE.md` §5.11)

Full endpoint-by-endpoint reference: [`API_REFERENCE.md`](API_REFERENCE.md).