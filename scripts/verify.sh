#!/usr/bin/env bash
# Checks the outcome of a load-test run through GET /admin/stats/{productId}:
#   remaining = 0, buyers = STOCK, ordersInDb = STOCK  (no overselling, no lost or duplicate orders)
#
#   ./scripts/verify.sh [productId]
#
# Without an argument it uses the productId of the last k6 run (load-test/last-run.json).
# Env: BASE_URL (default http://localhost:8080), STOCK (default 100), TIMEOUT seconds (default 30).
# Waits until the consumers have caught up (ordersInDb stops changing and equals buyers) or TIMEOUT.
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
STOCK="${STOCK:-100}"
TIMEOUT="${TIMEOUT:-30}"
LAST_RUN="$(dirname "$0")/../load-test/last-run.json"

product_id="${1:-}"
if [[ -z "$product_id" && -f "$LAST_RUN" ]]; then
  product_id="$(sed -n 's/.*"productId": *"\([^"]*\)".*/\1/p' "$LAST_RUN" | head -n 1)"
fi
if [[ -z "$product_id" ]]; then
  echo "usage: $0 <productId>   (or run the k6 test first)" >&2
  exit 2
fi

# Extracts an integer field from a flat JSON object: json_int '{"a":1}' a  -> 1
json_int() {
  sed -n "s/.*\"$2\": *\([0-9-]*\).*/\1/p" <<<"$1"
}

echo "Verifying productId=$product_id (expected stock $STOCK) at $BASE_URL"
deadline=$((SECONDS + TIMEOUT))
while :; do
  if ! stats="$(curl -sf "$BASE_URL/admin/stats/$product_id")"; then
    echo "FAIL: GET /admin/stats/$product_id failed (app down or unknown productId)" >&2
    exit 1
  fi
  remaining="$(json_int "$stats" remaining)"
  buyers="$(json_int "$stats" buyers)"
  orders="$(json_int "$stats" ordersInDb)"
  if [[ "$orders" == "$buyers" ]] || (( SECONDS >= deadline )); then
    break
  fi
  echo "  waiting for consumers: ordersInDb=$orders buyers=$buyers"
  sleep 1
done

echo "  remaining=$remaining buyers=$buyers ordersInDb=$orders"
failed=0
check() { # name actual expected
  if [[ "$2" == "$3" ]]; then echo "  OK   $1 = $2"; else echo "  FAIL $1 = $2 (expected $3)"; failed=1; fi
}
check remaining "$remaining" 0
check buyers "$buyers" "$STOCK"
check ordersInDb "$orders" "$STOCK"

if (( failed )); then
  echo "FAILED" >&2
  exit 1
fi
echo "PASSED: exactly $STOCK orders, no overselling, no duplicates"
