# checkout-saga

Order checkout across three Spring Boot services (Order, Inventory, Payment), kept consistent with an orchestrated
saga over Kafka instead of a distributed transaction. Work in progress.

Stack: Java 25, Spring Boot 4.2, PostgreSQL 16, Flyway, JUnit 6, Testcontainers. Kafka arrives in phase 3.

## Status

| Part | State |
| --- | --- |
| order-service: `POST /orders` (idempotent), `GET /orders/{id}` | done |
| inventory-service, payment-service, Kafka, outbox | next |
| Saga, compensations, timeouts | planned |
| Load + chaos tests, CI, Kubernetes, UI | planned |

## Run locally

```bash
docker compose up -d --wait
./mvnw -pl order-service spring-boot:run
```

- API: http://localhost:8081/swagger-ui.html
- Postgres: `localhost:55440`, user/password `checkout` (local dev only)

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

Docker must be running: integration tests start a real Postgres with Testcontainers. One of them fires 50 concurrent
requests with the same `Idempotency-Key` and checks that exactly one order row exists.
