# Tomato Live — Runbook

Everything you need, in order: get the code running, test it, deploy it, verify it, submit it.
Follow the sections top to bottom. Each step says what you should see; if you see something else,
go to **§13 Troubleshooting**.

---

## Contents

1. What is in the repository
2. Before you start
3. Put the code on GitHub
4. Open it in GitHub Codespaces
5. Build and run all automated tests
6. Run the application
7. Test it by hand (every requirement, step by step)
8. Test it with the scripts (smoke, end-to-end, simulator)
9. Deploy to the internet (Oracle Cloud Always Free)
10. Verify the deployment
11. Optional: connect a real AI model
12. Configuration reference
13. Troubleshooting
14. Requirement → code → proof (for judges and for you)
15. Walkthrough answers
16. Final submission checklist
17. Suggested schedule for the remaining days

---

## 1. What is in the repository

```
tomato-live/
├── RUNBOOK.md                  ← this file
├── README.md                   ← short project overview + assumptions
├── pom.xml                     ← Spring Boot 3.5.6, Java 21
├── docker-compose.yml          ← local Postgres + Redis (development)
├── Dockerfile                  ← production image
├── .devcontainer/              ← Codespaces setup (Java 21, Maven, Docker)
├── .github/workflows/ci.yml    ← runs all tests on every push
├── deploy/                     ← production compose (app + Postgres + Redis + Caddy HTTPS), deploy script
├── scripts/
│   ├── smoke.sh                ← 30-second health check of any deployment
│   ├── e2e.sh                  ← full order lifecycle with dispatch, live tracking, AI, invariants
│   └── invariants.sql          ← the "zero double assignment" queries (run with psql)
├── simulator/                  ← separate Java app: 100 moving riders, 200+ orders (G2)
└── src/main/java/com/tomatolive/
    ├── common/      errors (one format), security (JWT roles), rate limiting, request ids, geo math
    ├── identity/    eval actors endpoint, users, restaurants, riders
    ├── order/       create (idempotent), state machine, cancellation, payment application
    ├── payment/     signed webhook: raw-byte HMAC, 5-minute window, event-id dedupe
    ├── location/    rider pings in Redis GEO, nearest search, 60 s offline rule
    ├── dispatch/    queue worker, offers, accept, 30 s expiry sweeper, rider slots, batching, surge
    ├── tracking/    SSE live stream, ETA calculation
    ├── support/     AI support: tool calls, delay classifier, guardrail, fallback
    └── admin/       invariants and stats endpoints
```

| Requirement | Where |
|---|---|
| M1 auth, roles, validation, one error format | `common/security`, `common/error` |
| M2 state machine, cancellation, idempotency | `order` |
| M3 location store, offline | `location` |
| M4 dispatch, 30 s, parallel safety | `dispatch` |
| M5 live tracking + ETA | `tracking` |
| M6 signed idempotent webhook, accept after payment | `payment`, `order` |
| M7 AI support grounded in data | `support` |
| G1 race tests | `src/test/.../dispatch/DispatchIT`, `DispatchRaceIT` |
| G2 simulator | `simulator/` |
| Bonus | rate limiting (`common/web`), batching + surge (`dispatch`) |

> **Honest note.** This code was written without being able to compile it against the libraries (no
> internet in the authoring sandbox). Every file was syntax-checked, but expect a few small compile or test
> fixes on the first `mvn verify`. §13 lists the likely ones. Fix them one at a time; they are usually
> a single line.

---

## 2. Before you start

You need only a web browser and:

- A **personal GitHub account** (Codespaces' free monthly hours apply to personal accounts, not organisation accounts).
- For deployment: an **Oracle Cloud** account (free tier; asks for a card for verification) and a free **DuckDNS** subdomain.
- Optional, for real AI answers: a free API key from an OpenAI-compatible provider (§11). Without it, support still works using deterministic answers.

Check your company's policy before using personal accounts or doing personal projects on an office laptop.

---

## 3. Put the code on GitHub

The brief requires a **public** repository **created after the brief unlocked**. Create a new one now.

1. github.com → **New repository** → name `tomato-live` → **Public** → tick **Add a README** (so the repo is not empty) → Create.
2. **Code → Codespaces → Create codespace on main**.
3. In the Codespace, drag `tomato-live-complete.zip` from your computer into the file explorer on the left.
4. In the Codespace terminal:

```bash
unzip -o tomato-live-complete.zip -d /tmp/unz
cp -r /tmp/unz/tomato-live/. .
rm -rf /tmp/unz tomato-live-complete.zip
git add -A
git commit -m "feat: tomato live backend"
git push
```

5. The dev container definition is now in the repo. Rebuild once so Java, Maven and Docker are installed:
   press `F1` (or `Ctrl+Shift+P`) → **Codespaces: Rebuild Container**. Wait 2–4 minutes.

---

## 4. Open it in GitHub Codespaces

After the rebuild, in the terminal:

```bash
java -version        # expect: openjdk 21...
mvn -v               # expect: Apache Maven 3.9.x
docker ps            # expect: a table with tomato-live-postgres-1 and tomato-live-redis-1
```

If `docker ps` shows nothing, start the local database and Redis yourself:

```bash
docker compose up -d
```

**Save your free hours:** stop the codespace when you take a break (github.com → Codespaces → ⋯ → Stop).
In GitHub settings → Codespaces, set the idle timeout to 15 minutes.

---

## 5. Build and run all automated tests

```bash
mvn verify
```

What happens: unit tests run first (fast), then integration tests start their own Postgres and Redis
containers (Testcontainers) and boot the whole app. The first run downloads dependencies and images:
**10–15 minutes**. Later runs: 4–8 minutes. You should end with:

```
[INFO] BUILD SUCCESS
```

What the tests cover:

| Test class | Proves |
|---|---|
| `OrderStatusTest`, `TransitionPolicyTest` | Every legal and illegal transition; who may do what |
| `WebhookSignatureVerifierTest` | Valid / wrong secret / tampered / stale / malformed signatures |
| `EtaCalculatorTest`, `DelayClassifierTest`, `FallbackAnswersTest`, `GeoTest` | ETA math, delay rules, AI guardrail, distances |
| `AuthAndErrorsIT` | 401, 403, 400, 404, 405, all in the same error format; `/docs` public |
| `EvalActorsIT`, `EvalDisabledIT` | Exact response shape; 404 when the flag is off |
| `OrderIT` | Idempotency (incl. 20 parallel requests), 409 on illegal moves, payment before accept, cancellation rules |
| `PaymentWebhookIT` | Forged → 401, replay → no change, raw bytes, 10 parallel identical events applied once |
| `LocationIT` | Longitude-first storage, nearest query, 60 s offline, no SQL writes per ping |
| `DispatchIT` | Nearest rider, 2 s timeout (30 s in prod) → next rider, late accept 409, 10 parallel accepts → 1 winner, capacity, offline riders skipped, cancel/deliver release slots |
| `DispatchRaceIT` | **100 riders, 300 orders, parallel accepts → zero double assignment, all invariants zero** |
| `TrackingIT` | SSE snapshot, status events, location events, ETA decreases, final event, token in URL |
| `SupportIT`, `SupportGuardrailIT` | Answers match the DB; other customers' orders refused; prompt injection and wrong LLM answers blocked |
| `RateLimitIT`, `AdminIT` | 429 in standard format; invariants endpoint |

Useful variations:

```bash
mvn test                                         # unit tests only (seconds)
mvn verify -Dit.test=DispatchIT                  # one integration test class
mvn verify -Dit.test=DispatchRaceIT -Drace.orders=60 -Drace.riders=20   # smaller race while debugging
mvn verify -DskipITs                             # build without integration tests
mvn spotless:apply                               # format the code before committing
```

Test reports (when something fails): `target/failsafe-reports/*.txt` and `target/surefire-reports/*.txt`.

---

## 6. Run the application

```bash
EVAL_ENABLED=true mvn spring-boot:run
```

Wait for `Started TomatoLiveApplication`. Then open the **Ports** tab in Codespaces, find port **8080**,
click the globe icon. Add `/docs` to the URL: Swagger UI opens with every endpoint.

Keep this terminal running. Open a **second terminal** (`+` in the terminal panel) for the next sections.

> In Codespaces, `localhost:8080` works from the Codespace terminal. The forwarded URL
> (`https://<name>-8080.app.github.dev`) is private to your GitHub login by default.

---

## 7. Test it by hand (every requirement, step by step)

Run these in the second terminal. They build on each other: keep the same terminal so the variables stay set.

### 7.0 Setup

```bash
B=http://localhost:8080
A=$(curl -s -X POST $B/api/eval/actors -H 'Content-Type: application/json' \
  -d '{"riders":2,"restaurants":1,"customers":2,"admins":1,"near":{"lat":13.0827,"lng":80.2707},"rider_capacity":2}')
echo "$A" | jq .
R1=$(jq -r '.riders[0].id' <<<"$A");      R1T=$(jq -r '.riders[0].token' <<<"$A")
R2=$(jq -r '.riders[1].id' <<<"$A");      R2T=$(jq -r '.riders[1].token' <<<"$A")
REST=$(jq -r '.restaurants[0].id' <<<"$A"); RT=$(jq -r '.restaurants[0].token' <<<"$A")
CT=$(jq -r '.customers[0].token' <<<"$A");  C2T=$(jq -r '.customers[1].token' <<<"$A")
AT=$(jq -r '.admins[0].token' <<<"$A")
```

**Expect:** JSON with `riders` (`id`, `token`, `capacity: 2`), `restaurants`, `customers`, `admins`.

### 7.1 M1 — auth, roles, validation, one error format

```bash
curl -s $B/api/orders/00000000-0000-0000-0000-000000000000 | jq .                     # no token → 401
curl -s -X POST $B/api/riders/$R1/location -H "Authorization: Bearer $CT" \
  -H 'Content-Type: application/json' -d '{"lat":13,"lng":80}' | jq .                  # customer as rider → 403
curl -s -X POST $B/api/riders/$R1/location -H "Authorization: Bearer $R1T" \
  -H 'Content-Type: application/json' -d '{"lat":200,"lng":80}' | jq .                 # bad input → 400 + errors[]
```

**Expect:** each response has the same fields: `type`, `title`, `status`, `detail`, `instance`, `code`, `trace_id`, `timestamp`.

### 7.2 M2 — idempotent creation and state machine

```bash
KEY=demo-$RANDOM
BODY="{\"restaurant_id\":\"$REST\",\"items\":[{\"name\":\"Dosa\",\"qty\":2,\"price\":125}]}"
O=$(curl -s -X POST $B/api/orders -H "Authorization: Bearer $CT" -H "Idempotency-Key: $KEY" \
  -H 'Content-Type: application/json' -d "$BODY" | tee /dev/stderr | jq -r .id)
curl -s -X POST $B/api/orders -H "Authorization: Bearer $CT" -H "Idempotency-Key: $KEY" \
  -H 'Content-Type: application/json' -d "$BODY" | jq -r .id                            # same id again

curl -s -X POST $B/api/orders/$O/status -H "Authorization: Bearer $RT" \
  -H 'Content-Type: application/json' -d '{"status":"DELIVERED"}' | jq '{status, code}'  # 409 INVALID_TRANSITION
curl -s -X POST $B/api/orders/$O/status -H "Authorization: Bearer $RT" \
  -H 'Content-Type: application/json' -d '{"status":"ACCEPTED"}' | jq '{status, code}'   # 409 PAYMENT_PENDING
```

**Expect:** the second create prints the same id; `total` is `250.00`; illegal move → 409; accept before payment → 409 `PAYMENT_PENDING`.

### 7.3 M6 — signed payment webhook

```bash
T=$(date +%s)
P="{\"id\":\"evt_demo_$RANDOM\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"$O\",\"amount\":250}}"
S=$(printf '%s.%s' "$T" "$P" | openssl dgst -sha256 -hmac whsec_aiopen_r2_test -hex | awk '{print $NF}')
hook() { curl -s -X POST $B/api/payments/webhook -H "X-Signature: $1" -H 'Content-Type: application/json' --data-binary "$P"; echo; }
hook "t=$T,v1=$S"          # {"received":true,"outcome":"APPLIED"}
hook "t=$T,v1=$S"          # {"received":true,"duplicate":true}   (replay: nothing changes)
hook "t=$T,v1=deadbeef"    # 401 INVALID_SIGNATURE
```

Always use `--data-binary` for webhooks: the signature is over the exact bytes.

### 7.4 M3 + M4 — location, dispatch, offers, accept, timeout

```bash
PICK=$(curl -s $B/api/orders/$O -H "Authorization: Bearer $CT" | jq -c .pickup); echo "$PICK"
PLAT=$(jq .lat <<<"$PICK"); PLNG=$(jq .lng <<<"$PICK")
curl -s -X POST $B/api/riders/$R1/location -H "Authorization: Bearer $R1T" -H 'Content-Type: application/json' \
  -d "{\"lat\":$(awk -v a=$PLAT 'BEGIN{print a+0.003}'),\"lng\":$PLNG}"; echo          # rider 1 ≈ 300 m away
curl -s -X POST $B/api/riders/$R2/location -H "Authorization: Bearer $R2T" -H 'Content-Type: application/json' \
  -d "{\"lat\":$(awk -v a=$PLAT 'BEGIN{print a+0.02}'),\"lng\":$PLNG}"; echo           # rider 2 ≈ 2 km away

curl -s -X POST $B/api/orders/$O/status -H "Authorization: Bearer $RT" -H 'Content-Type: application/json' -d '{"status":"ACCEPTED"}' | jq -r .status
curl -s -X POST $B/api/orders/$O/status -H "Authorization: Bearer $RT" -H 'Content-Type: application/json' -d '{"status":"READY"}' | jq -r .status
sleep 1
curl -s $B/api/riders/$R1/offers -H "Authorization: Bearer $R1T" | jq .                   # {"offers":[{"offer_id":..,"order_id":..}]}
```

**Expect:** rider 1 (nearest) has the offer; rider 2 has none. Other riders created in earlier steps near
the same point may also be candidates. To see the **30 s timeout**, do nothing for 31 seconds, then check
rider 2's offers: the order moved to the next rider.

Accept it (use whichever rider has the offer):

```bash
OFF=$(curl -s $B/api/riders/$R1/offers -H "Authorization: Bearer $R1T" | jq -r '.offers[0].offer_id')
curl -s -X POST $B/api/riders/$R1/offers/$OFF/accept -H "Authorization: Bearer $R1T" | jq .   # 200
curl -s -X POST $B/api/riders/$R1/offers/$OFF/accept -H "Authorization: Bearer $R1T" | jq '{status, code}'  # 409
```

### 7.5 M5 — live tracking and ETA

In a **third terminal** (set `B` and `CT` and `O` again, or reuse values):

```bash
curl -N "$B/api/orders/$O/track?access_token=$CT"
```

**Expect:** a `snapshot` event immediately. Back in the second terminal, move the rider and finish the delivery:

```bash
for k in 0.002 0.001 0; do
  curl -s -X POST $B/api/riders/$R1/location -H "Authorization: Bearer $R1T" -H 'Content-Type: application/json' \
    -d "{\"lat\":$(awk -v a=$PLAT -v k=$k 'BEGIN{print a+k}'),\"lng\":$PLNG}" >/dev/null; sleep 1; done
curl -s -X POST $B/api/orders/$O/status -H "Authorization: Bearer $R1T" -H 'Content-Type: application/json' -d '{"status":"PICKED_UP"}' | jq -r .status
curl -s -X POST $B/api/orders/$O/status -H "Authorization: Bearer $R1T" -H 'Content-Type: application/json' -d '{"status":"DELIVERED"}' | jq -r .status
```

**Expect** in the tracking terminal: `location` events, `eta` events whose `eta_seconds` go down, `status`
events (`PICKED_UP`, `DELIVERED`), then the stream closes.

### 7.6 M7 — AI support

```bash
curl -s -X POST $B/api/support/ask -H "Authorization: Bearer $CT" -H 'Content-Type: application/json' \
  -d "{\"order_id\":\"$O\",\"question\":\"Where is my order?\"}" | jq .
curl -s -X POST $B/api/support/ask -H "Authorization: Bearer $C2T" -H 'Content-Type: application/json' \
  -d "{\"order_id\":\"$O\",\"question\":\"Where is my order?\"}" | jq '{status, code}'   # other customer → 403
```

**Expect:** `status` equals the order's real status (`DELIVERED`), `delay_reason`, `eta_seconds`, `tools_used`,
`grounded: true`, `source: "fallback"` (or `"llm"` if you configured §11).

### 7.7 Invariants and stats (admin)

```bash
curl -s $B/api/admin/invariants -H "Authorization: Bearer $AT" | jq .   # "ok": true, every count 0
curl -s $B/api/admin/stats -H "Authorization: Bearer $AT" | jq .
```

---

## 8. Test it with the scripts

With the app running (§6), in another terminal:

```bash
./scripts/smoke.sh http://localhost:8080     # ends with: ALL SMOKE CHECKS PASSED
./scripts/e2e.sh   http://localhost:8080     # ends with: E2E PASSED (prints the live events it received)
```

### Simulator (G2: 100 moving riders, 200 orders)

```bash
mvn -q -f simulator/pom.xml compile exec:java \
  -Dexec.args="--base=http://localhost:8080 --riders=100 --orders=200 --speedup=4"
```

Every 5 s it prints progress. At the end it prints a report:

```
orders delivered         : 200 / 200
READY -> assigned  p50/p95: ... ms
accept_200 / accept_409 / offers_ignored / replay_ignored / forged_rejected / idempotency_ok ...
invariants               : {"ok":true,"violations":{...all 0...}}
RESULT                   : PASS
```

`offers_ignored` are offers riders deliberately let expire, to exercise the 30 s re-offer. With
`--speedup=4` riders move 4× faster, so the run finishes in about 4–6 minutes. For the scoring scenario
(300 orders in about 2 minutes): `--riders=100 --orders=300 --spread-seconds=60 --speedup=8`.

Options: `--riders --restaurants --orders --capacity --lat --lng --speedup --spread-seconds --timeout-minutes --accept-rate --secret`.

---

## 9. Deploy to the internet (Oracle Cloud Always Free)

The brief warns against hosting that sleeps. An Always Free VM never sleeps. Free tier limits change;
at the time of writing the Ampere A1 allowance is 2 OCPUs and 12 GB RAM, enough for everything here.

### 9.1 Create the VM

1. Sign up at oracle.com/cloud/free. Choose a home region close to you (it cannot be changed later).
2. Console → **Compute → Instances → Create instance**.
   - Image: **Ubuntu 24.04**. Shape: **VM.Standard.A1.Flex**, 2 OCPU, 12 GB.
   - Add your SSH public key (Codespace terminal: `ssh-keygen -t ed25519` then `cat ~/.ssh/id_ed25519.pub`).
   - If you get "Out of host capacity": try another availability domain, 1 OCPU / 6 GB, or retry later.
3. Note the **public IP**.
4. Open ports: instance → subnet → **Security List → Add Ingress Rules**: source `0.0.0.0/0`, TCP, ports `80` and `443`.

### 9.2 Free domain

duckdns.org → sign in → create `yourname` → set its IP to the VM's public IP → you now have `yourname.duckdns.org`.

### 9.3 Prepare the server

From the Codespace terminal:

```bash
ssh ubuntu@<PUBLIC_IP>
# on the server:
sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 80 -j ACCEPT
sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 443 -j ACCEPT
sudo netfilter-persistent save
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker ubuntu
exit
```

(Oracle's Ubuntu images block ports with iptables even when the security list allows them; the first
three lines fix that.)

### 9.4 First deployment

```bash
ssh ubuntu@<PUBLIC_IP>
git clone https://github.com/<you>/tomato-live.git && cd tomato-live
cp deploy/.env.example deploy/.env
nano deploy/.env
```

Set at least:

```
DOMAIN=yourname.duckdns.org
DB_PASSWORD=<something long>
JWT_SECRET=<output of: openssl rand -base64 48>
EVAL_ENABLED=true
PAYMENT_WEBHOOK_SECRET=whsec_aiopen_r2_test
```

Then:

```bash
./deploy/deploy.sh
```

The first build takes 5–10 minutes on the VM. It ends with `UP: https://yourname.duckdns.org/docs`.
Caddy obtains the HTTPS certificate automatically on the first request.

### 9.5 Later deployments

Push from the Codespace, then on the server: `cd tomato-live && ./deploy/deploy.sh`.

### 9.6 Useful server commands

```bash
C="docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env"
$C ps                                                        # all four containers "running"
$C logs -f app                                               # application logs
$C exec postgres psql -U tomato -d tomato                    # SQL prompt
$C exec -T postgres psql -U tomato -d tomato < scripts/invariants.sql   # invariant queries
$C exec postgres pg_dump -U tomato tomato > backup.sql       # backup
$C restart app                                               # restart only the app
```

Database data lives in the `pgdata` Docker volume and survives restarts and redeploys.
`docker compose ... down -v` **deletes** it.

### 9.7 If Oracle does not work out

Use any free container host plus free managed Postgres and Redis. Check current limits first: many free
hosts sleep when idle, and free Redis plans often cap commands per day (pings consume them quickly).
If the host sleeps, add an external monitor that calls `/actuator/health` every 5 minutes and mention it
in the README. Decide early; never deploy for the first time on the last day.

---

## 10. Verify the deployment

From the Codespace (not the server):

```bash
D=https://yourname.duckdns.org
curl -s $D/actuator/health                 # {"status":"UP"}
./scripts/smoke.sh $D
./scripts/e2e.sh $D
mvn -q -f simulator/pom.xml compile exec:java -Dexec.args="--base=$D --riders=100 --orders=300 --spread-seconds=60 --speedup=8"
```

All three must pass. Then open `$D/docs` in a browser.

Add a free uptime monitor (for example UptimeRobot) on `$D/actuator/health` so you notice downtime.

---

## 11. Optional: connect a real AI model

Support works without any key: answers are built from database facts (`source: "fallback"`). To get
natural-language answers with real tool calling, use any **OpenAI-compatible** API that supports tools.
Free tiers exist (for example Groq, or Google Gemini through its OpenAI-compatible endpoint); limits and
model names change, so check the provider's documentation.

In `deploy/.env` (or as environment variables locally):

```
LLM_BASE_URL=https://api.groq.com/openai/v1
LLM_API_KEY=<your key>
LLM_MODEL=<a current model id that supports tool calling>
```

Redeploy. Ask a question; the response now shows `source: "llm"` and `tools_used` with the tools the
model called. The guardrail still applies: if the model claims a status the database does not show,
the grounded fallback answer is returned instead. `/api/support/ask` is rate-limited to 10 requests per
minute per user to protect the free quota.

---

## 12. Configuration reference

| Variable | Default | Meaning |
|---|---|---|
| `EVAL_ENABLED` | `false` | Enables `POST /api/eval/actors`. **Must be `true` on the deployment.** |
| `PAYMENT_WEBHOOK_SECRET` | `whsec_aiopen_r2_test` | HMAC secret |
| `PAYMENT_AUTO_ACCEPT` | `false` | `true` = webhook moves the order to ACCEPTED itself |
| `JWT_SECRET` | dev value | At least 32 characters in production |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | local values | Postgres connection |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | Redis connection |
| `DISPATCH_RADIUS_KM` | `5` | Search radius around the restaurant |
| `BATCHING_ENABLED` | `true` | Prefer riders already waiting at the same restaurant (bonus) |
| `SURGE_ENABLED` | `true` | Widen radius when queue ÷ online riders > 1.5 (bonus) |
| `RATE_LIMIT_ENABLED` | `true` | Per-user rate limits (bonus) |
| `LLM_BASE_URL`, `LLM_API_KEY`, `LLM_MODEL` | empty | Optional AI provider |

Fixed in `application.yml`: offer timeout 30 s, offline after 60 s, webhook tolerance 5 min, 4 dispatch
workers, sweeper every 1 s.

---

## 13. Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `mvn: command not found` in Codespaces | The container was not rebuilt after adding `.devcontainer`. `F1` → Codespaces: Rebuild Container. |
| Integration tests fail with "Could not find a valid Docker environment" | Docker is not running in the Codespace. Rebuild the container; check `docker ps`. |
| `Connection refused` to `localhost:5432` when running the app | `docker compose up -d` |
| Compile error mentioning a Spring/Jackson method or class | A library API detail differs from what was written. Read the exact error line; usually a one-line fix (an import or a method name). Fix, re-run `mvn -q compile`. |
| `Could not resolve placeholder` / binding errors at startup | A property name typo in `application.yml`. The error names the property. |
| Startup fails: "Failed to bind properties under 'app.jwt'" | `JWT_SECRET` shorter than 32 characters. |
| A single test is flaky (passes on rerun) | Usually timing on a slow machine. Re-run that class: `mvn verify -Dit.test=Name`. If it keeps failing, raise the `Duration` in its `await` or `next(...)` call. |
| `DispatchRaceIT` times out on Codespaces | The 2-core machine is busy. Run it alone, or smaller: `-Drace.orders=150 -Drace.riders=60`. On the server, use the simulator for the full 300/100. |
| `/docs` shows camelCase fields | The `ModelResolver` bean in `OpenApiConfig` was not picked up; the real API is still snake_case. |
| SSE events arrive late or all at once on the server | A proxy is buffering. The Caddyfile already has `flush_interval -1`; do not add compression for `/track`. |
| 401 on every request to the server | Tokens are signed with `JWT_SECRET`; tokens created before you changed the secret are invalid. Create new actors. |
| 404 on `/api/eval/actors` on the server | `EVAL_ENABLED=true` missing in `deploy/.env`; redeploy. |
| Webhook always 401 | Clock difference > 5 min, a different secret, or the body was changed after signing (use `--data-binary`). |
| No offers ever arrive | Riders must ping within the last 60 s and be within 5 km of the restaurant. Check `GET /api/admin/stats` (`online_riders`) and `dispatch_jobs.last_note` in SQL. |
| Simulator shows `http_429` | Rate limits too strict for your run; set `RATE_LIMIT_ENABLED=false` temporarily or raise limits in `application.yml`. |
| HTTPS certificate not issued | DuckDNS IP wrong, or ports 80/443 closed (security list **and** iptables). `docker compose ... logs caddy`. |

---

## 14. Requirement → code → proof

| ID | Done when (brief) | Mechanism | Automated proof | Manual proof |
|---|---|---|---|---|
| M1 | Wrong role 403, bad input 400, same error format | Resource server JWT, role rules, `GlobalExceptionHandler` + `ProblemWriter` | `AuthAndErrorsIT` | §7.1 |
| M2 | `PLACED → DELIVERED` 409; same key → same order | `OrderStatus.canMoveTo`, compare-and-set UPDATE, partial unique index + `ON CONFLICT` | `OrderIT`, `OrderStatusTest` | §7.2 |
| M3 | Nearest query works; quiet riders get no offers | Redis `GEOADD`/`GEOSEARCH` + last-seen ZSET | `LocationIT`, `DispatchIT.offlineRider_getsNoOffer` | §7.4 |
| M4 | 300 orders / 100 riders, zero double assignment | Per-order lock (`dispatch_jobs` row), `SKIP LOCKED` queue, slot reservation, partial unique indexes, CHECK constraint, DB-clock expiry | `DispatchIT`, `DispatchRaceIT`, `/api/admin/invariants` | §7.4, simulator |
| M5 | Events arrive, ETA changes | SSE hub, after-commit listeners, `EtaCalculator` | `TrackingIT`, `EtaCalculatorTest` | §7.5, `e2e.sh` |
| M6 | Forged rejected, replay changes nothing, accept only after payment | Raw-byte HMAC, 5 min window, event-id primary key, `PAYMENT_PENDING` | `PaymentWebhookIT`, `WebhookSignatureVerifierTest` | §7.3 |
| M7 | Answer matches the database | Tools bound to the caller, deterministic `DelayClassifier`, guardrail, fallback | `SupportIT`, `SupportGuardrailIT` | §7.6 |
| G1 | Race integration tests | Testcontainers + parallel executors | `DispatchIT`, `DispatchRaceIT`, `OrderIT`, `PaymentWebhookIT` | — |
| G2 | Simulator 200 orders / 100 moving riders | `simulator/` | — | §8 |
| Bonus | Working live | Rate limiting, batching, surge | `RateLimitIT` | `/api/admin/stats` |

---

## 15. Walkthrough answers

**How do you prevent double assignment?**
Three layers. (1) Each order's `dispatch_jobs` row is a mutex: offering, accepting, expiring and cancelling
all lock it first, so for one order they happen one at a time; workers claim jobs with
`FOR UPDATE SKIP LOCKED`, so two workers never dispatch the same order. (2) Every write is conditional:
accept only flips an offer that is still `PENDING` and not expired, and assigns the order only
`WHERE rider_id IS NULL AND status = 'READY'`; capacity is reserved with
`UPDATE riders SET used_slots = used_slots + 1 WHERE used_slots < capacity` when the offer is created.
(3) The database refuses violations even if the code were wrong: partial unique indexes allow one pending
and one accepted offer per order, and `CHECK (used_slots <= capacity)`. The race test and the simulator
then run invariant queries that must return zero.

**What happens when a rider accepts after the timeout?**
Expiry uses the database clock, so there is one source of time. The accept's conditional update matches
zero rows and the API returns 409 `OFFER_EXPIRED`. A sweeper runs every second: under the order's lock it
marks the offer `EXPIRED`, releases the reserved slot and re-queues the order; the worker offers it to the
next-nearest online rider not offered recently. If accept and sweeper arrive together, both need the same
lock, so exactly one wins and the other sees its result.

**How do location writes scale?**
Pings never touch SQL: one `GEOADD` and one `ZADD` in Redis, O(log N) each. Nearest search is
`GEOSEARCH ... BYRADIUS 5 km ASC` filtered by last-seen within 60 s (the offline rule). 100 riders = 20
writes/s; 10,000 riders = 2,000 writes/s, far below one Redis node's capacity. Next steps at larger scale:
pipeline both commands, shard the geo key by city zone, batch-persist sampled positions for history.

**Other questions you may get**
- *Why a Postgres queue instead of Kafka?* The job is inserted in the same transaction as the READY change
  (transactional outbox), so it can never be lost or duplicated, and there is no second system to run.
  50,000 orders/day is under 1 order/second on average.
- *Why SSE?* One-way server push over plain HTTP, simpler than WebSockets, works through proxies.
- *How is the AI kept honest?* The model can only read data through tools bound to the logged-in customer;
  status, delay reason and ETA in the response come from code; a guardrail rejects contradicting answers.

---

## 16. Final submission checklist

- [ ] Repository is **public** and was **created after** the brief unlocked.
- [ ] `mvn verify` passes in CI (green tick on the last commit).
- [ ] Public HTTPS URL works; the host never sleeps.
- [ ] `EVAL_ENABLED=true` and `PAYMENT_WEBHOOK_SECRET=whsec_aiopen_r2_test` set on the server.
- [ ] `/docs` opens on the public URL.
- [ ] `smoke.sh`, `e2e.sh` and the simulator (300 orders, 100 riders) pass against the public URL.
- [ ] `/api/admin/invariants` shows `"ok": true` after the simulator.
- [ ] README lists the assumptions (already included) and links to this runbook.
- [ ] Last commit tagged: `git tag v1.0-submission && git push --tags`.
- [ ] No more deployments after submission except critical fixes (re-run `smoke.sh` after any fix).

---

## 17. Suggested schedule for the remaining days

| Day | Goal | Done when |
|---|---|---|
| 1 | Code on GitHub, Codespace running, `mvn verify` green (fix compile/test issues one by one), §7 manual tests done locally | BUILD SUCCESS + all §7 expectations seen |
| 2 | Oracle VM + domain + first deploy; smoke, e2e, simulator against the public URL; fix anything that differs in production | All three pass on the public URL |
| 3 | Optional LLM key, final deploy, tag, submit. Study §15 and read `OfferService`, `DispatchService`, `ExpiryService`, `WebhookSignatureVerifier`, `OrderService.changeStatus` until you can explain every line | Submitted; you can answer every walkthrough question without notes |

If you fall behind, cut in this order: LLM key (fallback already works), simulator extras, bonus flags
(set them to `false`). Never cut: dispatch safety, eval hooks, webhook security, deployment.
