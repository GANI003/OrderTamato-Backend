# Tomato Live — backend

Order dispatch and live tracking backend: Spring Boot 3.5, Java 21, PostgreSQL, Redis, SSE.

**Start here: [RUNBOOK.md](RUNBOOK.md)** — setup, running, testing, deployment, troubleshooting.

## Features

| Requirement | Implementation |
|---|---|
| M1 Auth & roles | JWT (customer, restaurant, rider, admin), validation, one error format (RFC 9457 shape), `/docs` |
| M2 State machine | `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`, cancellation rules, idempotent creation |
| M3 Location store | Redis GEO + last-seen ZSET, nearest-rider search, offline after 60 s, no SQL per ping |
| M4 Dispatch | Postgres queue (`FOR UPDATE SKIP LOCKED`), async worker pool, 30 s offers, sweeper, slot reservation, zero double assignment |
| M5 Live tracking | SSE `GET /api/orders/{id}/track`: snapshot, status, rider_assigned, location, eta |
| M6 Payments | HMAC over raw bytes, 5-minute window, event-id dedupe, accept only after payment |
| M7 AI support | Tool calling on real data, deterministic delay classification, guardrail, fallback |
| G1 / G2 | Race integration tests (300 orders / 100 riders), simulator (`simulator/`) |
| Bonus | Rate limiting, batching (2 orders per rider from the same restaurant), surge-aware radius |

## Architecture

One Spring Boot deployable with modules (`order`, `payment`, `location`, `dispatch`, `tracking`, `support`,
`identity`, `admin`, `common`). The READY status change and the dispatch job are written in one transaction
(transactional outbox); worker threads claim jobs with `SKIP LOCKED`. Every dispatch step for an order runs
under that order's job-row lock; rider capacity is a counter changed only by conditional updates and
protected by a CHECK constraint. Rider positions live only in Redis.

## Quick start

```bash
docker compose up -d                        # Postgres + Redis
mvn verify                                  # all tests (Testcontainers)
EVAL_ENABLED=true mvn spring-boot:run       # http://localhost:8080/docs
./scripts/e2e.sh                            # full lifecycle demo
```

## Assumptions (the brief leaves these open)

| Question | Our default |
|---|---|
| `POST /api/orders` body | `{"restaurant_id","items":[{"name","qty","price"}],"drop":{"lat","lng"}}`; `drop` optional (customer home used); unknown fields ignored; camelCase aliases accepted; `total` used only when no items |
| Status / location bodies | `{"status":"READY"}`, `{"lat":..,"lng":..}` |
| Who moves to ACCEPTED | Webhook marks PAID; restaurant accepts only if PAID (409 `PAYMENT_PENDING`). `PAYMENT_AUTO_ACCEPT=true` flips it |
| Replayed webhook event id | 200 `{"received":true,"duplicate":true}`, no change |
| Webhook timestamp | 401 if more than 5 minutes old or in the future |
| Invalid signature | 401 |
| Dispatch radius | 5 km (`DISPATCH_RADIUS_KM`) |
| Cancellation | Customer: PLACED. Restaurant: PLACED, ACCEPTED. Admin: any time before PICKED_UP |
| Missing `Idempotency-Key` | Order created without dedupe |
| Idempotent replay | 201 with the original body + `Idempotent-Replayed: true`; same key + different body → 422 |
| Eval endpoint | 200; riders seeded with a first location near `near`; optional `admins` count |
| Status-change check order | 404 → 403 (not your order) → 409 (illegal transition) → 403 (role / assigned rider) → 409 (payment) |
| Second accept of an accepted offer | 409 `OFFER_ALREADY_ACCEPTED` |
| SSE format | Unnamed events with JSON `type` field; token via header or `?access_token=` |
| Support request | `{"order_id": optional, "question": "..."}`; latest order used when no id |
| Bonus counting | Assumed once; rate limiting, batching and surge all implemented |
