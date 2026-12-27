# Tomato Live — Backend

**What we built in 3 lines:** A Spring Boot backend for food delivery dispatch: customers place orders,
restaurants prepare them, and a background worker auto-assigns the nearest available rider within a
30-second accept window — all state changes are concurrency-safe, with a signed payment webhook, live
order tracking over SSE, and an AI support endpoint grounded in real order data.

**Live demo:** https://YOUR-DOMAIN-HERE
**API docs:** https://YOUR-DOMAIN-HERE/docs

## Feature status

| Requirement | Status |
|---|---|
| M1 Auth, roles, validation, one error format | ✅ Done |
| M2 State machine, cancellation, idempotent orders | ✅ Done |
| M3 Redis location store, nearest rider, 60s offline rule | ✅ Done |
| M4 Dispatch, 30s offers, zero double assignment | ✅ Done |
| M5 Live tracking (SSE) + ETA | ✅ Done |
| M6 Signed, replay-safe payment webhook | ✅ Done |
| M7 AI support (tool calls, grounded answers) | ✅ Done |
| G1 Race/concurrency integration tests | ✅ Done |
| G2 Simulator (100 riders, 200+ orders) | ✅ Done |
| Bonus: rate limiting, batching, surge radius | ✅ Done |

## Setup (local)

```bash
docker compose up -d                        # Postgres + Redis
cp deploy/.env.example .env                 # not required locally; defaults work
mvn verify                                  # run all tests (Testcontainers)
EVAL_ENABLED=true mvn spring-boot:run       # app on http://localhost:8080
```

Full instructions: [`RUNBOOK.md`](RUNBOOK.md). Every endpoint documented: [`API_REFERENCE.md`](API_REFERENCE.md).
Architecture and data model: [`ARCHITECTURE.md`](ARCHITECTURE.md). AI assistance disclosure: [`AI_USAGE_LOG.md`](AI_USAGE_LOG.md).

## Environment variables

See [`deploy/.env.example`](deploy/.env.example) for every variable with a description. No real secrets
are committed anywhere in this repo — only placeholder values.

## Test logins (get your own tokens)

There is no signup/login endpoint — the brief defines a test hook instead. Create actors and get tokens:

```bash
curl -X POST https://YOUR-DOMAIN-HERE/api/eval/actors \
  -H 'Content-Type: application/json' \
  -d '{"riders":2,"restaurants":1,"customers":1,"admins":1,"near":{"lat":13.0827,"lng":80.2707},"rider_capacity":2}'
```

The response gives you an `id` and a `token` for each customer, restaurant, rider and admin. Use the token
as `Authorization: Bearer <token>` on every other call. Full walkthrough with every endpoint used in order:
[`FULL_FLOW_WALKTHROUGH.md`](FULL_FLOW_WALKTHROUGH.md).

## Assumptions (the brief leaves these open)

| Question | Our default |
|---|---|
| `POST /api/orders` body | `{"restaurant_id","items":[{"name","qty","price"}],"drop":{"lat","lng"}}` |
| Who moves to ACCEPTED | Webhook marks PAID; restaurant accepts only if PAID |
| Replayed webhook event id | 200 `{"duplicate": true}`, no change |
| Dispatch radius | 5 km, configurable via `DISPATCH_RADIUS_KM` |
| Cancellation | Customer: PLACED only. Restaurant: PLACED/ACCEPTED. Admin: any time before PICKED_UP |