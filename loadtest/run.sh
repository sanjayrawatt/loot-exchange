#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
export PATH="$PATH:/Applications/Docker.app/Contents/Resources/bin"
RATE="${RATE:-50}"
DURATION="${DURATION:-60s}"
CHAOS="${CHAOS:-0}"
VIRTUAL_THREADS="${VIRTUAL_THREADS:-true}"
LOGS="${LOGS:-/tmp/loot-loadtest}"
export ADMIN_PASSWORD="${ADMIN_PASSWORD:-loadtest-admin}"
SERVICES="auth-service market-service item-service wallet-service"
mkdir -p "$LOGS"

jar() { echo "$1/target/$1-0.1.0-SNAPSHOT.jar"; }

start() {
  local heap="-Xmx384m"
  [ "$1" = auth-service ] && heap="-Xmx256m"
  (cd "$1" && java $heap -jar "target/$1-0.1.0-SNAPSHOT.jar" \
    --spring.threads.virtual.enabled="$VIRTUAL_THREADS" >> "$LOGS/$1.log" 2>&1) &
}

wait_up() {
  for _ in $(seq 1 90); do
    curl -sf "localhost:$1/actuator/health" >/dev/null && return 0
    sleep 1
  done
  echo "service on port $1 did not start" >&2
  exit 1
}

kill_service() { pkill -9 -f "target/$1-0.1.0-SNAPSHOT.jar" 2>/dev/null || true; }

stop_all() {
  for s in $SERVICES; do kill_service "$s"; done
  wait 2>/dev/null || true
}
trap stop_all EXIT

./mvnw -q -DskipTests package
docker compose down -v >/dev/null 2>&1
docker compose up -d --wait >/dev/null
rm -f "$LOGS"/*.log

for s in $SERVICES; do start "$s"; done
wait_up 8084; wait_up 8081; wait_up 8082; wait_up 8083
python3 loadtest/market_check.py seed
docker run --rm -v "$PWD/loadtest:/scripts" -e RATE=10 -e DURATION=10s -e RUN_ID=warmup \
  grafana/k6:1.8.3 run --quiet /scripts/market.js > "$LOGS/k6-warmup.txt" 2>&1

docker run --rm -v "$PWD/loadtest:/scripts" -e RATE="$RATE" -e DURATION="$DURATION" \
  grafana/k6:1.8.3 run --quiet /scripts/market.js > "$LOGS/k6.txt" 2>&1 &
K6=$!

if [ "$CHAOS" = "1" ]; then
  sleep 15; echo "chaos: kill -9 wallet-service";  kill_service wallet-service
  sleep 40; echo "chaos: start wallet-service";    start wallet-service
  sleep 5;  echo "chaos: kill -9 item-service";    kill_service item-service
  sleep 10; echo "chaos: start item-service";      start item-service
  sleep 5;  echo "chaos: kill -9 auth-service";    kill_service auth-service
  sleep 10; echo "chaos: start auth-service";      start auth-service
  sleep 5;  echo "chaos: kill -9 market-service";  kill_service market-service
  sleep 5;  echo "chaos: start market-service";    start market-service
fi

wait $K6 || true
wait_up 8084; wait_up 8081; wait_up 8082; wait_up 8083
grep -E "http_req_duration|http_reqs|http_req_failed|checks_succeeded|checks_failed|listings_placed|bids_placed|double_submits|dupe_attempts|cancels_accepted|dropped|\{ name:" "$LOGS/k6.txt" || cat "$LOGS/k6.txt"
python3 loadtest/market_check.py check
