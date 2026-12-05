# loot-exchange

> Being rebuilt from `checkout-saga` into a game item marketplace. Done: JWT login (auth-service), unique items with
> escrow (item-service), coin holds with a market fee and a ledger (wallet-service), listings, buy orders, price-time
> matching, settlement and trade offers (market-service), live market data, the marketplace load + chaos test with
> an anti-duping checker, and the trading UI. The diagrams further down still show the earlier checkout flow.

## Marketplace API (current)

```bash
docker compose up -d --wait && ./mvnw -q -DskipTests install
ADMIN_PASSWORD=admin-dev-pass ./mvnw -pl auth-service spring-boot:run   # 8084
./mvnw -pl market-service spring-boot:run   # 8081
./mvnw -pl item-service spring-boot:run     # 8082
./mvnw -pl wallet-service spring-boot:run   # 8083

login() { curl -s -X POST localhost:8084/auth/$1 -H 'Content-Type: application/json' \
  -d "{\"playerId\":\"$2\",\"password\":\"$3\"}" | jq -r .accessToken; }
ADMIN=$(login login admin admin-dev-pass)
ALICE=$(login signup alice alice-password)
BOB=$(login signup bob bob-password)

curl -X PUT localhost:8082/item-types/dragon-blade -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"name":"Dragon Blade","rarity":"LEGENDARY"}'
curl -X POST localhost:8082/items -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"typeId":"dragon-blade","ownerId":"alice"}'
curl -X PUT localhost:8083/wallets/bob -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"available":10000}'
curl -X POST localhost:8081/listings -H "Authorization: Bearer $ALICE" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: l1' -d '{"itemId":"<itemId>","price":4000}'
curl -X POST localhost:8081/buy-orders -H "Authorization: Bearer $BOB" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: b1' -d '{"itemType":"dragon-blade","maxPrice":5000}'
curl localhost:8081/trades
```

The trade settles at 4000 (the resting listing's price): bob pays 4000 and gets 1000 of his hold back, alice gets
3800, the `market-fees` wallet gets 200, and the item's history shows `alice -> bob`.

### Login and who may do what

`auth-service` signs players up (BCrypt password hash) and issues RS256 JWTs (`sub` = player id, `roles`, `aud`
`loot-exchange`, 1 h). It publishes its public key at `/.well-known/jwks.json`; market, item and wallet are OAuth2
resource servers that fetch that key set, check the signature, issuer, audience and expiry, and never call
auth-service per request.

- The player comes from the token, never from the body: a `sellerId` in a listing body is ignored.
- Only the seller or buyer can cancel their order; only the two players of an offer can see it; a player can read
  only their own wallet and ledger. Creating item types, minting items and setting coins need the `ADMIN` role.
- Market data (`/market/**`, `/trades`) and the item catalog are public; everything else needs a token.
- Player ids such as `admin` and `market-fees` (the fee wallet) are reserved. Signup is one
  `INSERT ... ON CONFLICT DO NOTHING`: with a check-then-save instead, 20 simultaneous signups for one id gave 10-14
  of them a token for the same account.
- The signing key is a PEM file (`JWT_PRIVATE_KEY_LOCATION`); locally it is created once in `auth-service/.secrets/`
  (git-ignored), so tokens survive restarts and every replica signs with the same key.

How it stays correct:

- Try / Confirm / Cancel: a listing puts the item in escrow and a buy order puts coins on hold before either can
  reach the book, so settlement (transfer item, capture hold) cannot fail for business reasons; it is retried with
  backoff until both services confirm.
- Matching takes a Postgres advisory lock per item type, then the best counter order with `FOR UPDATE`. The row lock
  prevents double trades; the advisory lock prevents missed matches when a listing and a bid open at the same moment
  (without it, 1 of 20 simultaneous pairs stayed unmatched).
- Price-time priority, maker price, 5% fee in basis points, no self-trades.

### Live market data

```bash
curl -N localhost:8081/market/dragon-blade/stream          # Server-Sent Events: book, ticker, last trades
curl localhost:8081/market/dragon-blade/ticker             # last price, 24h high/low/volume, best bid/ask
curl 'localhost:8081/market/dragon-blade/candles?interval=1m&limit=60'   # OHLC from trades (date_bin)
```

- When a transaction changes the book or makes a trade, an after-commit hook deletes the cached book in Redis and
  publishes the item type on the Redis channel `market-changes`. Every market-service instance is subscribed, so
  subscribers connected to any instance get the update, not only those on the instance that made the change.
- Each instance batches changes per item type and pushes one snapshot every 250 ms, so a burst of orders becomes one
  message instead of hundreds.
- The book is cached in Redis (cache-aside) for 5 s as a safety net; the after-commit delete is what keeps it fresh.
  If Redis is down, reads fall back to Postgres.
- Open streams are completed when the app starts shutting down; otherwise Boot's graceful shutdown waits 30 s for
  them on every deploy.

### Trade offers between players

Rahul offers his sword and 100 coins for Priya's shield and helmet. Either every item and coin changes hands, or
nothing does:

```bash
curl -X POST localhost:8081/offers -H "Authorization: Bearer $RAHUL" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: o1' -d '{
  "recipientId":"priya",
  "proposerItems":["<swordId>"],"proposerCoins":100,
  "recipientItems":["<shieldId>","<helmetId>"],"recipientCoins":0}'
curl -X POST localhost:8081/offers/<offerId>/accept -H "Authorization: Bearer $PRIYA"
curl localhost:8081/events/<offerId> -H "Authorization: Bearer $PRIYA"
curl localhost:8081/me/offers -H "Authorization: Bearer $PRIYA"
```

```
ESCROWING_PROPOSER --all reserved--> OFFERED --accept--> ESCROWING_RECIPIENT --all reserved--> SWAPPING --all legs done--> COMPLETED
        |                              | decline / cancel / expire        | an item or the coins cannot be reserved
        +------- anything rejected ----+--------------> RELEASING (every escrow and hold is returned) --> CANCELLED
```

The proposer's side is reserved when the offer is made, the recipient's side when they accept; the swap is one
transfer per item plus one capture per coin amount, retried until all are confirmed. Only the recipient can accept
or decline and only the proposer can cancel; offers expire after `market.offer-ttl` (24h).

Order checkout across three Spring Boot services (Order, Inventory, Payment), kept consistent with an orchestrated
saga over Kafka instead of a distributed transaction. Work in progress.

Stack: Java 25 (virtual threads), Spring Boot 4.2, Apache Kafka 4.4 (KRaft), PostgreSQL 16, Flyway, JUnit 6,
Testcontainers, Micrometer + Prometheus, k6, GitHub Actions.

![UI: live order book, candles, inventory and orders](docs/ui.png)

## Architecture

```mermaid
flowchart LR
    UI[React UI / k6] -->|POST /orders| O[market-service<br/>saga orchestrator]
    O --- ODB[(market_db<br/>orders, order_events,<br/>outbox, inbox)]
    I[item-service] --- IDB[(item_db<br/>products, reservations,<br/>outbox, inbox)]
    P[wallet-service] --- PDB[(wallet_db<br/>wallets, payments,<br/>outbox, inbox)]
    O -->|inventory.commands| K{{Kafka}}
    O -->|payment.commands| K
    K -->|inventory.commands| I
    K -->|payment.commands| P
    I -->|inventory.replies| K
    P -->|payment.replies| K
    K -->|replies| O
```

Each service writes its business change and its outgoing message in one local transaction (outbox); a relay
publishes the outbox to Kafka. Each consumer records the message id in the same transaction as its change (inbox),
so a redelivered message is skipped.

### Happy path

```mermaid
sequenceDiagram
    participant C as Client
    participant O as market-service
    participant I as item-service
    participant P as wallet-service
    C->>O: POST /orders (Idempotency-Key)
    O->>O: insert order PENDING + ReserveStock in outbox (1 tx)
    O-->>C: 201 Created
    O->>I: ReserveStock
    I->>I: lock product rows, reserve, StockReserved in outbox
    I->>O: StockReserved
    O->>O: STOCK_RESERVED + ChargePayment in outbox
    O->>P: ChargePayment
    P->>P: lock wallet, debit, PaymentCharged in outbox
    P->>O: PaymentCharged
    O->>O: CONFIRMED
```

### Payment fails or times out

```mermaid
sequenceDiagram
    participant O as market-service
    participant I as item-service
    participant P as wallet-service
    O->>I: ReserveStock
    I->>O: StockReserved
    O->>P: ChargePayment
    Note over P: down, or declines
    O->>O: no reply before step timeout: CANCELLING
    O->>I: ReleaseStock
    O->>P: RefundPayment (sent again with backoff until acknowledged)
    I->>O: StockReleased
    Note over P: comes back: applies the late charge, then the refund
    P->>O: PaymentRefunded
    O->>O: CANCELLED (stock and money back where they started)
```

## Modules

| Module | Port | What it does |
| --- | --- | --- |
| `loot-contracts` | - | Kafka message records (sealed interfaces) and topic names |
| `loot-messaging` | - | Transactional outbox + relay, inbox (processed-message table) for idempotent consumers |
| `market-service` | 8081 | Idempotent `POST /orders`; runs the checkout saga; `GET /orders/{id}/events` shows its timeline |
| `item-service` | 8082 | Reserves / releases stock with row locks; `PUT /products/{id}` to set stock |
| `wallet-service` | 8083 | Charges / refunds a wallet; `PUT /wallets/{customerId}` to set balance |
| `ui` | 5173 | React + TypeScript page: seed demo data, place orders, live saga timeline |
| `loadtest` | - | k6 marketplace load test, chaos runner, anti-duping invariant checker |
| `k8s` | - | Dockerfile + manifests to run everything on a local kind cluster |

## Status

| Part | State |
| --- | --- |
| market-service: `POST /orders` (idempotent), `GET /orders/{id}` | done |
| Kafka, outbox, inbox, item-service, wallet-service | done |
| Saga in market-service, compensations, timeouts with backoff, dead-letter topics | done |
| Metrics, k6 load test, chaos test with invariant checker, GitHub Actions CI | done |
| React UI, Docker images, Kubernetes (kind) | done |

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
stock was released at once, the refund was retried until wallet-service came back, then the late charge and the
refund were both applied and the order ended `CANCELLED` with stock and wallet back to their starting values.

## Results

Measured on one MacBook Air M2 (8 GB) running everything at once: 4 services (`-Xmx384m`, auth `-Xmx256m`),
Postgres, Kafka, Redis and k6. 200 players with real JWTs and 1,000 items in 10 types; each k6 iteration is a sell
(read the inventory, list an owned item), a buy order or a cancel, with prices around each type's reference so that
orders cross. 5% of listings are sent twice with the same `Idempotency-Key` (a double click) and 5% list the same
item twice at the same moment with two keys (a dupe attempt).

`loadtest/market_check.py` waits until nothing is in flight, then checks across the three databases:

- **No duping:** no item created or lost; every item's transfer history starts at the player it was minted for and
  each transfer starts from the previous owner; every trade has exactly one transfer, seller to buyer.
- An item is `ESCROWED` exactly when it has an `OPEN` listing; coins are `HELD` exactly for `OPEN` buy orders.
- Every wallet equals its ledger and its seed plus its trades; the fee wallet holds exactly the fees; total coins are
  conserved. A `FAILED` trade (needs manual review) counts as a violation.

| Run | Requests | HTTP p99 | Trades | Trade settle p50 / p99 | Invariants |
| --- | --- | --- | --- | --- | --- |
| 50 iterations/s for 60s | 4,468 (0 errors) | 536 ms | 959 | 347 ms / 1.4 s | pass |
| 100 iterations/s for 60s | 8,939 (0 errors) | 380 ms | 1,812 | 2.7 s / 8.5 s (settlement queue builds up) | pass |
| 50/s for 120s, `kill -9` wallet (40s), item (10s), auth (10s), market (5s) | 8,023 (19% refused while down) | 570 ms | 934 | 18 s / 48 s | pass |

- Dupe attempts: 81 and 56 per run. No item was ever in two escrows or sold twice; 93 and 77 listings were rejected
  "item already listed" (the dupe attempts plus listings made from a stale inventory read). Every double submit came
  back as the same listing (200, `Idempotent-Replayed: true`).
- In the chaos run 912 buy orders whose coin hold could not be placed while wallet-service was down timed out and were
  cancelled; trades caught by the outage settled once it came back (hence the 48 s p99).
- Proof that the checker catches duping: with the "item already listed" check removed from item-service, one item went
  into two escrows at once; the run failed with 29 violations (11 trades `FAILED`, item never transferred).

Reproduce:

```bash
RATE=50 DURATION=60s ./loadtest/run.sh
RATE=100 DURATION=60s ./loadtest/run.sh
CHAOS=1 RATE=50 DURATION=120s ./loadtest/run.sh
```

Earlier checkout-saga numbers (same core): 200 orders/s with HTTP p99 279 ms; 21,283 orders through a chaos run with 0
lost or double-charged; virtual threads p99 415 ms vs 812 ms for a 200-thread pool at 400 orders/s.

## Run locally

```bash
docker compose up -d --wait
./mvnw -q -DskipTests install
./mvnw -pl market-service spring-boot:run
./mvnw -pl item-service spring-boot:run
./mvnw -pl wallet-service spring-boot:run
```

Run each service in its own terminal.

- Swagger: http://localhost:8081/swagger-ui.html (and 8082, 8083)
- Postgres: `localhost:55440`, user/password `checkout` (local dev only); Kafka: `localhost:59092`; Redis:
  `localhost:56379`

```bash
curl -i -X POST localhost:8081/orders \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-1' \
  -d '{"customerId":"c1","items":[{"productId":"p1","quantity":2,"unitPricePaise":250}]}'
```

Sending the same request again with the same key returns the same order with `200` and `Idempotent-Replayed: true`.
The same key with a different body returns `422`.

### UI

```bash
cd ui && npm install && npm run dev
```

Open http://localhost:5173 and sign in as `admin` (the `ADMIN_PASSWORD` auth-service was started with) to create item
types, mint items for players and give them coins. Then create players on the sign-in page and trade: list an item,
place a buy order, cancel, or propose a swap; the book, ticker, candles and last trades update live over SSE.

### Kubernetes (kind)

```bash
./k8s/up.sh
kubectl -n loot port-forward svc/market-service 8081:8081
```

`up.sh` builds the jars and one image per service, creates a kind cluster named `checkout`, loads the images and
applies `k8s/` (Postgres StatefulSet, Kafka, market-service and item-service with 2 replicas each, wallet-service
with 1). Readiness and liveness probes use Spring Boot's `/actuator/health/readiness` and `/liveness`. Delete with
`kind delete cluster --name checkout`.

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
