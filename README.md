# checkout-saga

Order checkout across three Spring Boot services (Order, Inventory, Payment), kept consistent with an orchestrated
saga over Kafka instead of a distributed transaction. Work in progress.

Stack: Java 25 (virtual threads), Spring Boot 4.2, Apache Kafka 4.4 (KRaft), PostgreSQL 16, Flyway, JUnit 6,
Testcontainers, Micrometer + Prometheus, k6, GitHub Actions.

## Modules

| Module | Port | What it does |
| --- | --- | --- |
| `checkout-contracts` | - | Kafka message records (sealed interfaces) and topic names |
| `checkout-messaging` | - | Transactional outbox + relay, inbox (processed-message table) for idempotent consumers |
| `order-service` | 8081 | Idempotent `POST /orders`; runs the checkout saga; `GET /orders/{id}/events` shows its timeline |
| `inventory-service` | 8082 | Reserves / releases stock with row locks; `PUT /products/{id}` to set stock |
| `payment-service` | 8083 | Charges / refunds a wallet; `PUT /wallets/{customerId}` to set balance |

## Status

| Part | State |
| --- | --- |
| order-service: `POST /orders` (idempotent), `GET /orders/{id}` | done |
| Kafka, outbox, inbox, inventory-service, payment-service | done |
| Saga in order-service, compensations, timeouts with backoff, dead-letter topics | done |
| Metrics, k6 load test, chaos test with invariant checker, GitHub Actions CI | done |
| Kubernetes (kind), UI | planned |

## The saga

```
PENDING --StockReserved--> STOCK_RESERVED --PaymentCharged--> CONFIRMED
   |                           |
   | StockRejected             | PaymentDeclined, or no reply before the step timeout
   v                           v
CANCELLED <--all acks--- CANCELLING  (ReleaseStock, plus RefundPayment if payment may have happened)
   ^
   +-- no stock reply before the step timeout also goes to CANCELLING (ReleaseStock)
```

- Order service is the orchestrator. Every transition locks the order row, writes the next commands to the outbox
  and appends a timeline event, all in one local transaction.
- Replies are deduplicated by message id (inbox), and a reply that does not fit the current state is ignored, so
  duplicates and late replies are harmless.
- A deadline scanner (`FOR UPDATE SKIP LOCKED`) moves stuck orders to `CANCELLING`. Compensations that are not
  acknowledged are sent again with exponential backoff (10s, 20s, 40s ... capped at 5 min).
- A release or refund that reaches a service before the reserve or charge it undoes leaves a tombstone, so the late
  command is rejected instead of holding stock or money.
- Messages that fail 3 times, or are not valid JSON, go to `<topic>.DLT`.

Payment-service outage, run on compose (`saga.step-timeout=8s`): the order timed out while waiting for payment,
stock was released at once, the refund was retried until payment-service came back, then the late charge and the
refund were both applied and the order ended `CANCELLED` with stock and wallet back to their starting values.

## Results

Measured on one MacBook Air M2 (8 GB) running everything at once: 3 services (`-Xmx384m`), Postgres, Kafka and k6.
`loadtest/checkout_check.py` checks every run across the three databases: every order ends `CONFIRMED` or
`CANCELLED`, a confirmed order has reserved stock and a charge for its exact total, a cancelled one holds neither,
`available + reserved` equals the seeded stock for every product, and `balance + charged` equals the seeded balance
for every wallet.

| Run | Orders | HTTP p99 | Saga p50 / p99 (confirmed) | Invariants |
| --- | --- | --- | --- | --- |
| 200 orders/s for 60s | 12,202 | 279 ms | 1.4 s / 3.7 s | pass |
| 300 orders/s for 60s | 18,203 | 174 ms | 11.4 s / 13.5 s (saga queue builds up) | pass |
| 200 orders/s for 120s, `kill -9` payment (40s), inventory (10s), order (5s) | 21,283 | 530 ms | - | pass, 0 double charges, 0 stuck orders |

What the runs changed:

- Virtual threads vs a 200-thread Tomcat pool at 400 orders/s: p99 415 ms vs 812 ms, p95 174 ms vs 460 ms.
- Kafka `session.timeout.ms` 45s -> 10s: after a `kill -9`, the partitions of the dead consumer were reassigned 35s
  sooner; stock-step timeouts in the chaos run fell from 2,995 to 466.
- Outbox relay drains full batches in a loop, listeners run 3 consumers (one per partition), and order-service's
  Hikari pool went 10 -> 30 after `hikaricp_connections_pending` showed 217 requests waiting for a connection.
- Above ~250 orders/s the bottleneck is the single shared Postgres on the laptop: inventory processed 150-200
  messages/s while orders were being inserted at 400/s, and 500/s once the inserts stopped.

Reproduce:

```bash
RATE=200 DURATION=60s ./loadtest/run.sh
CHAOS=1 RATE=200 DURATION=120s ./loadtest/run.sh
VIRTUAL_THREADS=false RATE=400 DURATION=30s ./loadtest/run.sh
```

## Run locally

```bash
docker compose up -d --wait
./mvnw -q -DskipTests install
./mvnw -pl order-service spring-boot:run
./mvnw -pl inventory-service spring-boot:run
./mvnw -pl payment-service spring-boot:run
```

Run each service in its own terminal.

- Swagger: http://localhost:8081/swagger-ui.html (and 8082, 8083)
- Postgres: `localhost:55440`, user/password `checkout` (local dev only); Kafka: `localhost:59092`

```bash
curl -i -X POST localhost:8081/orders \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-1' \
  -d '{"customerId":"c1","items":[{"productId":"p1","quantity":2,"unitPricePaise":250}]}'
```

Sending the same request again with the same key returns the same order with `200` and `Idempotent-Replayed: true`.
The same key with a different body returns `422`.

## Tests

```bash
./mvnw test
```

Docker must be running: integration tests start real Postgres and Kafka containers. Some of them:

- 50 concurrent `POST /orders` with the same `Idempotency-Key` create exactly one order and one outbox row.
- 20 concurrent reservations for a product with 5 units reserve exactly 5 (without the row lock: 2-3 units lost).
- 20 concurrent charges of 100 on a wallet of 500 charge exactly 5 times; balance never goes negative.
- A duplicate Kafka delivery is processed once; a release / refund that arrives before its reserve / charge blocks
  the late command.
