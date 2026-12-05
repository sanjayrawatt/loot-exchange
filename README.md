# loot-exchange

A marketplace for in-game items: players list unique items (weapons, skins, cards), place buy orders, trade at
exchange prices and swap items with each other, paying in an in-game coin wallet. Four Spring Boot services talk
over Kafka with no shared database and no distributed transaction, and the system still guarantees that **an item
is never duplicated or lost and coins are never created or destroyed**, even when a service is `kill -9`'d mid-trade
or a request is sent twice.

Stack: Java 25 (virtual threads), Spring Boot 4.2, Spring Security (OAuth2 resource server, RS256 JWT), Apache Kafka
4.4 (KRaft), PostgreSQL 16, Redis 8, Flyway, JUnit 6, Testcontainers, k6, React 19 + TypeScript, Docker,
Kubernetes (kind), GitHub Actions.

![UI: live order book, candles, inventory and orders](docs/ui.png)

## The hard problem: item duping

"Duping" is the classic game-economy bug: a crash or a double request leaves one item with two players, or coins
appear from nowhere. Here one trade touches three databases (the market's order book, the item owner in
`item_db`, the coins in `wallet_db`), so the guarantee has to come from the protocol, not from a transaction:

- **Try / Confirm / Cancel.** A listing first puts the item in escrow and a buy order first puts coins on hold
  (Try). Only escrowed items and held coins reach the order book, so settling a match (transfer the item, capture
  the coins) cannot fail for a business reason (Confirm) and is retried until both services confirm. Cancelling
  releases the escrow or the hold (Cancel).
- **Transactional outbox.** Every state change and the Kafka command it causes are written in one local
  transaction; a relay publishes the outbox (`FOR UPDATE SKIP LOCKED`, drained in batches).
- **Idempotent consumers.** Each consumer stores the message id in the same transaction as its change (inbox), so
  Kafka's at-least-once delivery cannot apply a command twice. `POST` endpoints take an `Idempotency-Key`.
- **Tombstones.** A release that arrives before the escrow or hold it undoes is remembered, so the late command is
  rejected instead of locking the item or coins forever.
- **Proof.** A load and chaos test checks, across all three databases, that every item's ownership history is an
  unbroken chain from the player it was minted for (see [Results](#results)).

## Architecture

```mermaid
flowchart LR
    UI[React UI / k6] -->|login| A[auth-service<br/>8084]
    UI -->|Bearer JWT| M[market-service<br/>8081<br/>order book, matching,<br/>settlement, offers]
    UI -->|Bearer JWT| I[item-service<br/>8082]
    UI -->|Bearer JWT| W[wallet-service<br/>8083]
    UI -.->|SSE stream| M
    A --- ADB[(auth_db)]
    M --- MDB[(market_db<br/>listings, buy orders, trades,<br/>offers, outbox, inbox)]
    I --- IDB[(item_db<br/>items, transfers,<br/>outbox, inbox)]
    W --- WDB[(wallet_db<br/>wallets, holds, ledger,<br/>outbox, inbox)]
    M ---|cache + pub/sub| R[(Redis)]
    M -->|item.commands<br/>wallet.commands| K{{Kafka}}
    K --> I
    K --> W
    I -->|item.replies| K
    W -->|wallet.replies| K
    K --> M
    M & I & W -.->|JWKS, cached| A
```

market-service orchestrates; item-service and wallet-service only answer commands. Services never call each other
over HTTP: everything between them goes through Kafka, so any one of them can be down for a while without losing
work.

## How a trade works

```mermaid
sequenceDiagram
    participant S as Seller
    participant B as Buyer
    participant M as market-service
    participant I as item-service
    participant W as wallet-service
    S->>M: POST /listings (item, price)
    M->>I: EscrowItem
    I->>I: lock item row, owner check, OWNED -> ESCROWED
    I->>M: ItemEscrowed
    M->>M: listing OPEN, try to match
    B->>M: POST /buy-orders (type, max price)
    M->>W: HoldFunds
    W->>W: lock wallet, available -> held, ledger entry
    W->>M: FundsHeld
    M->>M: buy order OPEN, match (advisory lock per type + FOR UPDATE), trade SETTLING
    M->>I: TransferItem (seller -> buyer)
    M->>W: CaptureHold (price - fee to seller, fee to market-fees, rest back to buyer)
    I->>M: ItemTransferred
    W->>M: HoldCaptured
    M->>M: trade SETTLED, listing SOLD, buy order FILLED
```

```
listing:    PENDING_ESCROW --escrowed--> OPEN --matched--> MATCHED --settled--> SOLD
                  |                        |
                  +--rejected--> REJECTED  +--cancel--> CANCELLING --released--> CANCELLED
buy order:  PENDING_HOLD --held--> OPEN --matched--> MATCHED --settled--> FILLED   (same reject / cancel paths)
trade:      SETTLING --item transferred and coins captured--> SETTLED
                     (a rejection here would mean a bug: FAILED, kept for manual review)
```

Steps that get no reply are retried with exponential backoff (10 s doubling, capped at 5 min); messages that fail 3
times or are not valid JSON go to `<topic>.DLT`.

## Matching engine

- One order book per item type, **price-time priority**: the best price wins, then the oldest order.
- A trade executes at the resting order's price (maker price); a 5% fee (basis points) goes to the `market-fees`
  wallet; a player cannot trade with themselves.
- Matching takes a Postgres advisory lock per item type, then the best counter order with `FOR UPDATE`. The row lock
  prevents two trades on one order; the advisory lock prevents a missed match when a listing and a bid open at the
  same moment (without it, 1 of 20 simultaneous pairs stayed unmatched).

## Trade offers between players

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

## Login and roles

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

## Live market data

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

Swagger: http://localhost:8081/swagger-ui.html (and 8082, 8083, 8084). Compose ports: Postgres `localhost:55440`
(user/password `checkout`, local dev only), Kafka `localhost:59092`, Redis `localhost:56379`. With an existing
compose volume from before auth-service, create its database once:
`docker compose exec postgres createdb -U checkout auth_db`.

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
kubectl -n loot port-forward svc/auth-service 8084:8084
kubectl -n loot port-forward svc/market-service 8081:8081
```

`up.sh` creates a JWT signing key and a random admin password once in `k8s/.secrets/` (git-ignored) and stores them
as Kubernetes Secrets, builds one image per service (layered jar, non-root user), creates a kind cluster named
`loot`, loads the images and applies `k8s/`: Postgres StatefulSet, Kafka, Redis, auth-service and market-service and
item-service with 2 replicas each, wallet-service with 1. Probes use Spring Boot's `/actuator/health/readiness` and
`/liveness`; it prints the admin password at the end. Delete with `kind delete cluster --name loot`.

Checked on kind: both auth-service pods publish the same key id, so a token from either pod is accepted everywhere;
a listing and a bid settled across the pods (bob 6000, fees 200, item history `alice -> bob`); with auth-service
scaled to 0, requests with existing tokens still returned 200 because the other services cache the key set.

## Modules

| Module | Port | What it does |
| --- | --- | --- |
| `loot-contracts` | - | Kafka commands and replies as sealed interfaces of records, topic names |
| `loot-messaging` | - | Transactional outbox + relay, inbox for idempotent consumers, topics, DLT and error handler |
| `loot-security` | - | Shared resource-server setup: stateless, `roles` claim to `ROLE_*`, public ops endpoints |
| `auth-service` | 8084 | Signup, login, RS256 tokens, JWKS, admin from config |
| `market-service` | 8081 | Listings, buy orders, matching, settlement saga, trade offers, market data, SSE |
| `item-service` | 8082 | Item types, unique items, escrow, transfers with ownership history |
| `wallet-service` | 8083 | Coin wallets, holds, capture with fee, ledger |
| `ui` | 5173 | React + TypeScript trading desk |
| `loadtest` | - | k6 marketplace load, chaos runner, anti-duping invariant checker |
| `k8s` | - | Dockerfile + manifests for a local kind cluster |

## Tests

```bash
./mvnw test
```

80 tests; Docker must be running because integration tests use real Postgres, Kafka and Redis containers. Each race
test was checked by removing the fix and watching it fail:

- 20 listings racing for one item: exactly one escrow.
- 20 simultaneous listing/bid pairs: all matched (without the advisory lock, 1 of 20 stayed unmatched in 1 of 3 runs).
- An offer accepted and cancelled at the same moment ends in exactly one of the two outcomes.
- 20 simultaneous signups for one player id: one account (with check-then-save, 10-14 of them got a token for it).
- Coins are conserved through holds, captures, fees and releases; a duplicate Kafka delivery is applied once.
- Security: forged and unsigned tokens are rejected, the player always comes from the token, only owners can cancel,
  only `ADMIN` can mint items or set coins.

CI (GitHub Actions) runs `./mvnw verify` on every push.
