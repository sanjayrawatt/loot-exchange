#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
export PATH="$PATH:/Applications/Docker.app/Contents/Resources/bin"
RATE="${RATE:-100}"
DURATION="${DURATION:-60s}"
CHAOS="${CHAOS:-0}"
VIRTUAL_THREADS="${VIRTUAL_THREADS:-true}"
LOGS="${LOGS:-/tmp/checkout-loadtest}"
JVM="-Xmx384m"
mkdir -p "$LOGS"

jar() { echo "$1/target/$1-0.1.0-SNAPSHOT.jar"; }

start() {
  java $JVM -jar "$(jar "$1")" --spring.threads.virtual.enabled="$VIRTUAL_THREADS" \
    > "$LOGS/$1.log" 2>&1 &
}

wait_up() {
  for _ in $(seq 1 90); do
    curl -sf "localhost:$1/actuator/health" >/dev/null && return 0
    sleep 1
  done
  echo "service on port $1 did not start" >&2
  exit 1
}

kill_service() { pkill -9 -f "$(jar "$1")" 2>/dev/null || true; }

stop_all() {
  for s in order-service inventory-service payment-service; do kill_service "$s"; done
  wait 2>/dev/null || true
}
trap stop_all EXIT

./mvnw -q -DskipTests package
docker compose down -v >/dev/null 2>&1
docker compose up -d --wait >/dev/null

start order-service; start inventory-service; start payment-service
wait_up 8081; wait_up 8082; wait_up 8083
python3 loadtest/checkout_check.py seed
docker run --rm -v "$PWD/loadtest:/scripts" -e RATE=20 -e DURATION=10s -e RUN_ID=warmup \
  grafana/k6:1.8.3 run --quiet /scripts/orders.js > "$LOGS/k6-warmup.txt" 2>&1

docker run --rm -v "$PWD/loadtest:/scripts" -e RATE="$RATE" -e DURATION="$DURATION" \
  grafana/k6:1.8.3 run --quiet /scripts/orders.js > "$LOGS/k6.txt" 2>&1 &
K6=$!

if [ "$CHAOS" = "1" ]; then
  sleep 15; echo "chaos: kill -9 payment-service";   kill_service payment-service
  sleep 40; echo "chaos: start payment-service";     start payment-service
  sleep 5;  echo "chaos: kill -9 inventory-service"; kill_service inventory-service
  sleep 10; echo "chaos: start inventory-service";   start inventory-service
  sleep 5;  echo "chaos: kill -9 order-service";     kill_service order-service
  sleep 5;  echo "chaos: start order-service";       start order-service
fi

wait $K6 || true
wait_up 8081; wait_up 8082; wait_up 8083
grep -E "http_req_duration|http_reqs|orders_accepted|checks_succeeded|checks_failed|http_req_failed|dropped" "$LOGS/k6.txt" || cat "$LOGS/k6.txt"
python3 loadtest/checkout_check.py check
