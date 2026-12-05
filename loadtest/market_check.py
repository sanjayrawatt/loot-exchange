import json
import os
import random
import subprocess
import sys
import time
import urllib.error
import urllib.request
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor

AUTH = "http://localhost:8084"
ITEMS = "http://localhost:8082"
WALLETS = "http://localhost:8083"
RUN_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".run")
ADMIN_PASSWORD = os.environ.get("ADMIN_PASSWORD", "loadtest-admin")
PLAYERS = int(os.environ.get("PLAYERS", "200"))
TYPES = int(os.environ.get("TYPES", "10"))
ITEMS_PER_PLAYER = int(os.environ.get("ITEMS_PER_PLAYER", "5"))
SETTLE_TIMEOUT_S = 600
FEES = "market-fees"


def coins_for(i):
    return 3_000 if i % 4 == 0 else 200_000


def call(method, url, body=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read() or b"null")


def sql(db, query):
    out = subprocess.run(
        ["docker", "compose", "exec", "-T", "postgres", "psql", "-U", "checkout", "-d", db,
         "-At", "-F", "\t", "-c", query],
        check=True, capture_output=True, text=True).stdout
    return [line.split("\t") for line in out.splitlines() if line]


def seed():
    admin = call("POST", f"{AUTH}/auth/login", {"playerId": "admin", "password": ADMIN_PASSWORD})["accessToken"]
    for t in range(TYPES):
        call("PUT", f"{ITEMS}/item-types/type-{t}", {"name": f"Type {t}", "rarity": "RARE"}, admin)

    def player(i):
        pid = f"lt-p{i}"
        token = call("POST", f"{AUTH}/auth/signup", {"playerId": pid, "password": f"pw-{pid}-load"})["accessToken"]
        call("PUT", f"{WALLETS}/wallets/{pid}", {"available": coins_for(i)}, admin)
        rng = random.Random(i)
        items = {}
        for _ in range(ITEMS_PER_PLAYER):
            item = call("POST", f"{ITEMS}/items", {"typeId": f"type-{rng.randrange(TYPES)}", "ownerId": pid}, admin)
            items[item["itemId"]] = pid
        return pid, token, coins_for(i), items

    # The first request of each service loads most classes; doing it alone avoids a rare virtual-thread
    # stall seen when 16 first requests all hit Spring Boot's nested-jar class loading at once.
    results = [player(0)]
    with ThreadPoolExecutor(8) as pool:
        results += list(pool.map(player, range(1, PLAYERS)))

    os.makedirs(RUN_DIR, exist_ok=True)
    with open(os.path.join(RUN_DIR, "players.json"), "w") as f:
        json.dump([{"id": pid, "token": token} for pid, token, _, _ in results], f)
    with open(os.path.join(RUN_DIR, "seed.json"), "w") as f:
        json.dump({"coins": {pid: coins for pid, _, coins, _ in results},
                   "items": {k: v for _, _, _, items in results for k, v in items.items()}}, f)
    print(f"seeded {PLAYERS} players, {PLAYERS * ITEMS_PER_PLAYER} items in {TYPES} types")


def in_flight():
    market = sql("market_db", """
        SELECT (SELECT COUNT(*) FROM listings WHERE status IN ('PENDING_ESCROW','CANCELLING'))
             + (SELECT COUNT(*) FROM buy_orders WHERE status IN ('PENDING_HOLD','CANCELLING'))
             + (SELECT COUNT(*) FROM trades t JOIN listings l ON l.listing_id = t.listing_id
                WHERE l.status = 'MATCHED' AND t.status <> 'FAILED')
             + (SELECT COUNT(*) FROM trades WHERE status = 'SETTLING')
             + (SELECT COUNT(*) FROM outbox_messages WHERE published_at IS NULL)""")[0][0]
    others = sum(int(sql(db, "SELECT COUNT(*) FROM outbox_messages WHERE published_at IS NULL")[0][0])
                 for db in ("item_db", "wallet_db"))
    return int(market) + others


def wait_until_quiet():
    start = time.time()
    while True:
        left = in_flight()
        if left == 0:
            return time.time() - start
        if time.time() - start > SETTLE_TIMEOUT_S:
            raise SystemExit(f"FAIL: {left} orders, trades or messages still in flight after {SETTLE_TIMEOUT_S}s")
        time.sleep(2)


def percentiles(db, query):
    row = sql(db, f"""
        SELECT COUNT(*),
               round(percentile_cont(0.50) WITHIN GROUP (ORDER BY ms)),
               round(percentile_cont(0.95) WITHIN GROUP (ORDER BY ms)),
               round(percentile_cont(0.99) WITHIN GROUP (ORDER BY ms))
        FROM ({query}) t""")[0]
    return f"n={row[0]} p50={row[1]}ms p95={row[2]}ms p99={row[3]}ms"


def check_items(seed_items, failures):
    items = {r[0]: (r[1], r[2], r[3] or None) for r in
             sql("item_db", "SELECT item_id, owner_id, state, escrow_saga_id FROM items")}
    if set(items) != set(seed_items):
        failures.append(f"items created or lost: {len(items)} in DB, {len(seed_items)} minted")

    transfers = defaultdict(list)
    by_trade = {}
    for item_id, trade_id, src, dst in sql("item_db",
                                           "SELECT item_id, trade_id, from_player, to_player FROM item_transfers ORDER BY id"):
        transfers[item_id].append((src, dst))
        by_trade[trade_id] = (item_id, src, dst)

    for item_id, first_owner in seed_items.items():
        owner = first_owner
        for src, dst in transfers.get(item_id, []):
            if src != owner:
                failures.append(f"DUPE item {item_id}: transferred from {src} while owned by {owner}")
            owner = dst
        if item_id in items and items[item_id][0] != owner:
            failures.append(f"item {item_id}: owner {items[item_id][0]} but history ends at {owner}")

    trades = sql("market_db", """
        SELECT t.trade_id, t.item_id, t.seller_id, t.buyer_id, t.status, l.item_id, l.seller_id
        FROM trades t JOIN listings l ON l.listing_id = t.listing_id""")
    for trade_id, item_id, seller, buyer, status, listed_item, listed_by in trades:
        if status != "SETTLED":
            failures.append(f"trade {trade_id} is {status}")
        if (item_id, seller) != (listed_item, listed_by):
            failures.append(f"trade {trade_id} does not match its listing")
        if by_trade.get(trade_id) != (item_id, seller, buyer):
            failures.append(f"trade {trade_id}: item transfer is {by_trade.get(trade_id)}")
    if len(by_trade) != len(trades):
        failures.append(f"{len(by_trade)} item transfers but {len(trades)} trades")

    escrowed = {(i, saga) for i, (_, state, saga) in items.items() if state == "ESCROWED"}
    open_listings = {(r[0], r[1]) for r in sql("market_db", "SELECT item_id, listing_id FROM listings WHERE status = 'OPEN'")}
    if escrowed != open_listings:
        failures.append(f"escrow mismatch: {len(escrowed - open_listings)} escrowed items without an open listing, "
                        f"{len(open_listings - escrowed)} open listings without escrow")
    return trades, transfers


def check_coins(seed_coins, failures):
    wallets = {r[0]: (int(r[1]), int(r[2])) for r in sql("wallet_db", "SELECT player_id, available, held FROM wallets")}
    ledger = {r[0]: (int(r[1]), int(r[2])) for r in sql("wallet_db", """
        SELECT player_id, SUM(available_delta), SUM(held_delta) FROM ledger_entries GROUP BY player_id""")}
    flows = defaultdict(int)
    fees = 0
    for buyer, seller, price, fee in sql("market_db", "SELECT buyer_id, seller_id, price, fee FROM trades"):
        flows[buyer] -= int(price)
        flows[seller] += int(price) - int(fee)
        fees += int(fee)
    open_bids = defaultdict(int)
    for buyer, amount in sql("market_db",
                             "SELECT buyer_id, SUM(max_price) FROM buy_orders WHERE status = 'OPEN' GROUP BY buyer_id"):
        open_bids[buyer] = int(amount)
    held_holds = {r[0] for r in sql("wallet_db", "SELECT hold_id FROM holds WHERE status = 'HELD'")}
    open_bid_ids = {r[0] for r in sql("market_db", "SELECT buy_order_id FROM buy_orders WHERE status = 'OPEN'")}
    for buyer, amount in sql("market_db", """
            SELECT b.buyer_id, SUM(b.max_price) FROM buy_orders b JOIN trades t ON t.buy_order_id = b.buy_order_id
            WHERE t.status = 'FAILED' AND NOT t.funds_captured GROUP BY b.buyer_id"""):
        open_bids[buyer] += int(amount)
    open_bid_ids |= {r[0] for r in sql("market_db", """
            SELECT buy_order_id FROM trades WHERE status = 'FAILED' AND NOT funds_captured""")}
    if held_holds != open_bid_ids:
        failures.append(f"holds mismatch: {len(held_holds - open_bid_ids)} holds without an open bid, "
                        f"{len(open_bid_ids - held_holds)} open bids without a hold")

    for pid, initial in seed_coins.items():
        available, held = wallets.get(pid, (0, 0))
        da, dh = ledger.get(pid, (0, 0))
        if initial + da != available or dh != held:
            failures.append(f"{pid}: wallet {available}/{held} does not match its ledger")
        if held != open_bids[pid]:
            failures.append(f"{pid}: held {held} but open bids total {open_bids[pid]}")
        if available + held != initial + flows[pid]:
            failures.append(f"{pid}: coins {available}+{held} != {initial} {flows[pid]:+} from trades")
    fee_wallet = wallets.get(FEES, (0, 0))
    if fee_wallet != (fees, 0):
        failures.append(f"fee wallet {fee_wallet} != fees {fees}")
    total = sum(a + h for a, h in wallets.values())
    if total != sum(seed_coins.values()):
        failures.append(f"coins not conserved: {total} != {sum(seed_coins.values())}")
    return total, fees


def check():
    with open(os.path.join(RUN_DIR, "seed.json")) as f:
        seeded = json.load(f)
    quiet = wait_until_quiet()
    failures = []
    trades, _ = check_items(seeded["items"], failures)
    total, fees = check_coins(seeded["coins"], failures)

    print(f"quiet {quiet:.0f}s after load ended")
    for table, col in (("listings", "listing"), ("buy_orders", "buy order")):
        rows = sql("market_db", f"SELECT status, COUNT(*) FROM {table} GROUP BY 1 ORDER BY 1")
        print(f"{col}s: " + "  ".join(f"{s}={n}" for s, n in rows))
    for reason, n in sql("market_db", """
            SELECT reason, COUNT(*) FROM (SELECT reason FROM listings WHERE status = 'REJECTED'
                                          UNION ALL SELECT reason FROM buy_orders WHERE status = 'REJECTED') r
            GROUP BY 1 ORDER BY 2 DESC"""):
        print(f"  rejected {n:>6}  {reason}")
    print(f"trades: {len(trades)}  coins in circulation: {total}  fees: {fees}")
    print("trade settle  " + percentiles("market_db",
                                         "SELECT EXTRACT(EPOCH FROM settled_at - created_at) * 1000 AS ms FROM trades"))
    print("listing open  " + percentiles("market_db", """
        SELECT EXTRACT(EPOCH FROM MIN(e.at) - l.created_at) * 1000 AS ms
        FROM listings l JOIN market_events e ON e.subject_id = l.listing_id AND e.status_after = 'OPEN'
        GROUP BY l.listing_id, l.created_at"""))
    if failures:
        print(f"FAIL: {len(failures)} invariant violations")
        for f in failures[:20]:
            print("  " + f)
        sys.exit(1)
    print("PASS: no item duplicated or lost, every transfer follows the owner chain, escrow = open listings, "
          "holds = open bids, coins and fees conserved")


if __name__ == "__main__":
    try:
        {"seed": seed, "check": check}[sys.argv[1]]()
    except urllib.error.HTTPError as e:
        raise SystemExit(f"{e.code} {e.url}: {e.read().decode()[:300]}")
