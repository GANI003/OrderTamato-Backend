#!/usr/bin/env bash
# Usage: ./scripts/smoke.sh https://yourname.duckdns.org   (default http://localhost:8080)
set -euo pipefail
BASE=${1:-http://localhost:8080}
SECRET=${WEBHOOK_SECRET:-whsec_aiopen_r2_test}
for tool in curl jq openssl; do command -v $tool >/dev/null || { echo "missing $tool"; exit 1; }; done
fail() { echo "FAIL: $*"; exit 1; }

echo "1) /docs"
[ "$(curl -s -L -o /dev/null -w '%{http_code}' "$BASE/docs")" = "200" ] || fail "docs"

echo "2) eval actors"
ACTORS=$(curl -fsS -X POST "$BASE/api/eval/actors" -H 'Content-Type: application/json' \
  -d '{"riders":2,"restaurants":1,"customers":1,"near":{"lat":13.0827,"lng":80.2707},"rider_capacity":2}')
CUST=$(jq -r '.customers[0].token' <<<"$ACTORS")
REST_ID=$(jq -r '.restaurants[0].id' <<<"$ACTORS")
REST=$(jq -r '.restaurants[0].token' <<<"$ACTORS")

echo "3) idempotent create"
KEY="smoke-$(date +%s%N)"
BODY="{\"restaurant_id\":\"$REST_ID\",\"items\":[{\"name\":\"Dosa\",\"qty\":2,\"price\":125}]}"
create() { curl -fsS -X POST "$BASE/api/orders" -H "Authorization: Bearer $CUST" \
  -H "Idempotency-Key: $KEY" -H 'Content-Type: application/json' -d "$BODY" | jq -r .id; }
O1=$(create); O2=$(create)
[ "$O1" = "$O2" ] || fail "idempotency ($O1 vs $O2)"

echo "4) illegal transition PLACED -> DELIVERED"
CODE=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/orders/$O1/status" \
  -H "Authorization: Bearer $REST" -H 'Content-Type: application/json' -d '{"status":"DELIVERED"}')
[ "$CODE" = "409" ] || fail "PLACED->DELIVERED returned $CODE"

echo "5) signed webhook, replay, forged"
T=$(date +%s)
PAYLOAD="{\"id\":\"evt_smoke_$T\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"$O1\",\"amount\":250}}"
SIG=$(printf '%s.%s' "$T" "$PAYLOAD" | openssl dgst -sha256 -hmac "$SECRET" -hex | awk '{print $NF}')
hook() { curl -s -o /tmp/hook.json -w '%{http_code}' -X POST "$BASE/api/payments/webhook" \
  -H "X-Signature: $1" -H 'Content-Type: application/json' --data-binary "$PAYLOAD"; }
[ "$(hook "t=$T,v1=$SIG")" = "200" ] || fail "valid webhook: $(cat /tmp/hook.json)"
hook "t=$T,v1=$SIG" >/dev/null; jq -e '.duplicate == true' /tmp/hook.json >/dev/null || fail "replay"
[ "$(hook "t=$T,v1=deadbeef")" = "401" ] || fail "forged webhook accepted"

echo "6) accept after payment"
CODE=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/orders/$O1/status" \
  -H "Authorization: Bearer $REST" -H 'Content-Type: application/json' -d '{"status":"ACCEPTED"}')
[ "$CODE" = "200" ] || fail "accept after payment returned $CODE"

echo "7) offers endpoint shape"
RIDER=$(jq -r '.riders[0].id' <<<"$ACTORS"); RIDER_T=$(jq -r '.riders[0].token' <<<"$ACTORS")
curl -fsS "$BASE/api/riders/$RIDER/offers" -H "Authorization: Bearer $RIDER_T" | jq -e 'has("offers")' >/dev/null || fail "offers shape"

echo "ALL SMOKE CHECKS PASSED"
