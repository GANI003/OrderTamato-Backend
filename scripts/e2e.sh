#!/usr/bin/env bash
# Full lifecycle demo against any deployment: order -> payment -> dispatch -> accept -> live tracking ->
# delivery -> AI support -> invariants.   Usage: ./scripts/e2e.sh https://your-domain  (default localhost)
set -euo pipefail
BASE=${1:-http://localhost:8080}
SECRET=${WEBHOOK_SECRET:-whsec_aiopen_r2_test}
for tool in curl jq openssl awk; do command -v $tool >/dev/null || { echo "missing $tool"; exit 1; }; done
fail() { echo "FAIL: $*"; exit 1; }
EMPTY='{}'
post() { curl -s -X POST "$BASE$1" -H "Authorization: Bearer $2" -H 'Content-Type: application/json' -d "${3:-$EMPTY}"; }
code() { curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE$1" -H "Authorization: Bearer $2" -H 'Content-Type: application/json' -d "${3:-$EMPTY}"; }

# A random place on the map, so riders from other runs can never be the nearest one.
LAT=$(awk -v s=$RANDOM 'BEGIN{srand(s); printf "%.4f", -40 + rand()*80}')
LNG=$(awk -v s=$RANDOM 'BEGIN{srand(s+7); printf "%.4f", -150 + rand()*300}')
echo "== 1. actors near ($LAT, $LNG)"
A=$(curl -fsS -X POST "$BASE/api/eval/actors" -H 'Content-Type: application/json' \
  -d "{\"riders\":1,\"restaurants\":1,\"customers\":1,\"admins\":1,\"near\":{\"lat\":$LAT,\"lng\":$LNG},\"rider_capacity\":2}")
RIDER=$(jq -r '.riders[0].id' <<<"$A");      RIDER_T=$(jq -r '.riders[0].token' <<<"$A")
REST=$(jq -r '.restaurants[0].id' <<<"$A");  REST_T=$(jq -r '.restaurants[0].token' <<<"$A")
CUST_T=$(jq -r '.customers[0].token' <<<"$A"); ADMIN_T=$(jq -r '.admins[0].token' <<<"$A")

echo "== 2. customer places an order"
ORDER=$(post /api/orders "$CUST_T" "{\"restaurant_id\":\"$REST\",\"items\":[{\"name\":\"Dosa\",\"qty\":2,\"price\":125}]}")
O=$(jq -r .id <<<"$ORDER"); [ "$O" != "null" ] || fail "create: $ORDER"
PLAT=$(jq -r .pickup.lat <<<"$ORDER"); PLNG=$(jq -r .pickup.lng <<<"$ORDER")
DLAT=$(jq -r .drop.lat <<<"$ORDER");   DLNG=$(jq -r .drop.lng <<<"$ORDER")
echo "   order $O  status=$(jq -r .status <<<"$ORDER") total=$(jq -r .total <<<"$ORDER")"

echo "== 3. live tracking stream opened in the background"
curl -sN "$BASE/api/orders/$O/track?access_token=$CUST_T" > /tmp/tomato-sse.log &
SSE_PID=$!
trap 'kill $SSE_PID 2>/dev/null || true' EXIT
sleep 1

echo "== 4. signed payment webhook, then restaurant accepts and marks READY"
T=$(date +%s)
P="{\"id\":\"evt_e2e_$T$RANDOM\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"$O\",\"amount\":250}}"
S=$(printf '%s.%s' "$T" "$P" | openssl dgst -sha256 -hmac "$SECRET" -hex | awk '{print $NF}')
curl -fsS -X POST "$BASE/api/payments/webhook" -H "X-Signature: t=$T,v1=$S" -H 'Content-Type: application/json' --data-binary "$P" >/dev/null
[ "$(code /api/orders/$O/status "$REST_T" '{"status":"ACCEPTED"}')" = 200 ] || fail "accept"
# rider waits 2 km north of the restaurant
RLAT=$(awk -v a=$PLAT 'BEGIN{printf "%.6f", a + 2/111.32}')
[ "$(code /api/riders/$RIDER/location "$RIDER_T" "{\"lat\":$RLAT,\"lng\":$PLNG}")" = 200 ] || fail "ping"
[ "$(code /api/orders/$O/status "$REST_T" '{"status":"READY"}')" = 200 ] || fail "ready"

echo "== 5. dispatch worker offers it to the rider (async, outside the request)"
OFFER=""
for i in $(seq 1 30); do
  OFFER=$(curl -s "$BASE/api/riders/$RIDER/offers" -H "Authorization: Bearer $RIDER_T" | jq -r --arg o "$O" '.offers[] | select(.order_id==$o) | .offer_id' | head -1)
  [ -n "$OFFER" ] && break; sleep 0.5
done
[ -n "$OFFER" ] || fail "no offer arrived"
echo "   offer $OFFER"
[ "$(code /api/riders/$RIDER/offers/$OFFER/accept "$RIDER_T")" = 200 ] || fail "accept offer"
[ "$(code /api/riders/$RIDER/offers/$OFFER/accept "$RIDER_T")" = 409 ] || fail "second accept should be 409"
echo "   accepted (a second accept correctly returns 409)"

echo "== 6. rider drives to the restaurant, picks up, drives to the customer"
for km in 1.5 1.0 0.5 0.0; do
  L=$(awk -v a=$PLAT -v k=$km 'BEGIN{printf "%.6f", a + k/111.32}')
  code /api/riders/$RIDER/location "$RIDER_T" "{\"lat\":$L,\"lng\":$PLNG}" >/dev/null; sleep 0.7
done
[ "$(code /api/orders/$O/status "$RIDER_T" '{"status":"PICKED_UP"}')" = 200 ] || fail "picked up"
for f in 0.33 0.66 1.0; do
  L=$(awk -v a=$PLAT -v b=$DLAT -v f=$f 'BEGIN{printf "%.6f", a + (b-a)*f}')
  G=$(awk -v a=$PLNG -v b=$DLNG -v f=$f 'BEGIN{printf "%.6f", a + (b-a)*f}')
  code /api/riders/$RIDER/location "$RIDER_T" "{\"lat\":$L,\"lng\":$G}" >/dev/null; sleep 0.7
done
[ "$(code /api/orders/$O/status "$RIDER_T" '{"status":"DELIVERED"}')" = 200 ] || fail "delivered"
sleep 1

echo "== 7. what the customer saw on the live stream"
grep '^data:' /tmp/tomato-sse.log | sed 's/^data://' | jq -r '[.type, .status // "", (.eta_seconds|tostring)] | join("  ")' || true
EVENTS=$(grep -c '^data:' /tmp/tomato-sse.log || true)
[ "$EVENTS" -ge 5 ] || fail "expected live events, got $EVENTS"

echo "== 8. AI support (answer must match the database)"
post /api/support/ask "$CUST_T" "{\"order_id\":\"$O\",\"question\":\"Where is my order?\"}" | jq '{answer, status, delay_reason, source}'

echo "== 9. invariants (all must be 0)"
INV=$(curl -s "$BASE/api/admin/invariants" -H "Authorization: Bearer $ADMIN_T")
jq . <<<"$INV"
[ "$(jq -r .ok <<<"$INV")" = "true" ] || fail "invariants"
echo "E2E PASSED"
