import json
import subprocess
import sys
import time
import urllib.request
from collections import defaultdict

PRODUCTS = 50
CUSTOMERS = 200
STOCK_PER_PRODUCT = 1_000
BALANCE_PER_CUSTOMER = 1_000_000
SETTLE_TIMEOUT_S = 600


def initial_stock(product):
    return STOCK_PER_PRODUCT if product % 5 else 20


def initial_balance(customer):
    return BALANCE_PER_CUSTOMER if customer % 4 else 3_000


def put(url, body):
    req = urllib.request.Request(url, data=json.dumps(body).encode(), method="PUT",
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=10) as r:
        r.read()


def sql(db, query):
    out = subprocess.run(
        ["docker", "compose", "exec", "-T", "postgres", "psql", "-U", "checkout", "-d", db,
         "-At", "-F", "\t", "-c", query],
        check=True, capture_output=True, text=True).stdout
    return [line.split("\t") for line in out.splitlines() if line]


def seed():
    for p in range(PRODUCTS):
        put(f"http://localhost:8082/products/p{p}", {"available": initial_stock(p)})
    for c in range(CUSTOMERS):
        put(f"http://localhost:8083/wallets/c{c}", {"balancePaise": initial_balance(c)})
    print(f"seeded {PRODUCTS} products and {CUSTOMERS} wallets")


def wait_until_settled():
    start = time.time()
    while True:
        open_orders = int(sql("orders_db",
                              "SELECT COUNT(*) FROM orders WHERE status NOT IN ('CONFIRMED','CANCELLED')")[0][0])
        if open_orders == 0:
            return time.time() - start
        if time.time() - start > SETTLE_TIMEOUT_S:
            raise SystemExit(f"FAIL: {open_orders} orders still open after {SETTLE_TIMEOUT_S}s")
        time.sleep(2)


def check():
    settle = wait_until_settled()
    failures = []

    orders = {r[0]: (r[1], r[2], int(r[3])) for r in
              sql("orders_db", "SELECT id, status, customer_id, total_paise FROM orders")}
    reservations = {r[0]: r[1] for r in sql("inventory_db", "SELECT order_id, status FROM reservations")}
    payments = {r[0]: (r[1], int(r[2]), r[3]) for r in
                sql("payment_db", "SELECT order_id, status, amount_paise, coalesce(customer_id,'') FROM payments")}

    for oid, (status, customer, total) in orders.items():
        res = reservations.get(oid)
        pay = payments.get(oid)
        if status == "CONFIRMED":
            if res != "RESERVED":
                failures.append(f"{oid} CONFIRMED but reservation is {res}")
            if pay is None or pay[0] != "CHARGED" or pay[1] != total:
                failures.append(f"{oid} CONFIRMED but payment is {pay}")
        else:
            if res == "RESERVED":
                failures.append(f"{oid} CANCELLED but stock still reserved")
            if pay is not None and pay[0] == "CHARGED":
                failures.append(f"{oid} CANCELLED but money still charged")

    held = defaultdict(int)
    for product, qty in sql("inventory_db", """
            SELECT l.product_id, SUM(l.quantity) FROM reservation_lines l
            JOIN reservations r ON r.order_id = l.order_id WHERE r.status = 'RESERVED' GROUP BY l.product_id"""):
        held[product] = int(qty)
    for product, available, reserved in sql("inventory_db", "SELECT product_id, available, reserved FROM products"):
        p = int(product[1:])
        available, reserved = int(available), int(reserved)
        if available < 0 or reserved < 0:
            failures.append(f"{product} negative stock {available}/{reserved}")
        if available + reserved != initial_stock(p):
            failures.append(f"{product} stock not conserved: {available}+{reserved} != {initial_stock(p)}")
        if reserved != held[product]:
            failures.append(f"{product} reserved {reserved} but RESERVED lines hold {held[product]}")

    charged = defaultdict(int)
    for oid, (status, amount, customer) in payments.items():
        if status == "CHARGED":
            charged[customer] += amount
    for customer, balance in sql("payment_db", "SELECT customer_id, balance_paise FROM wallets"):
        c = int(customer[1:])
        if int(balance) < 0:
            failures.append(f"{customer} negative balance")
        if int(balance) + charged[customer] != initial_balance(c):
            failures.append(f"{customer} money not conserved: {balance}+{charged[customer]} != {initial_balance(c)}")

    by_status = defaultdict(int)
    for status, _, _ in orders.values():
        by_status[status] += 1
    reasons = sql("orders_db", "SELECT coalesce(cancel_reason,'-'), COUNT(*) FROM orders GROUP BY 1 ORDER BY 2 DESC")
    dlt = sql("orders_db", "SELECT COUNT(*) FROM outbox_messages WHERE published_at IS NULL")[0][0]

    print(f"orders: {len(orders)}  " + "  ".join(f"{k}={v}" for k, v in sorted(by_status.items())))
    for reason, count in reasons:
        print(f"  {count:>6}  {reason}")
    print(f"settled {settle:.0f}s after load ended; unpublished outbox rows: {dlt}")
    for status, p50, p95, p99 in sql("orders_db", """
            SELECT status,
                   round(percentile_cont(0.50) WITHIN GROUP (ORDER BY ms)),
                   round(percentile_cont(0.95) WITHIN GROUP (ORDER BY ms)),
                   round(percentile_cont(0.99) WITHIN GROUP (ORDER BY ms))
            FROM (SELECT status, EXTRACT(EPOCH FROM updated_at - created_at) * 1000 AS ms FROM orders) t
            GROUP BY status ORDER BY status"""):
        print(f"saga duration {status:<9} p50={p50}ms p95={p95}ms p99={p99}ms")
    print(f"double charges: {sum(1 for p in payments.values() if p[0] == 'CHARGED') - by_status['CONFIRMED']}")
    if failures:
        print(f"FAIL: {len(failures)} invariant violations")
        for f in failures[:20]:
            print("  " + f)
        sys.exit(1)
    print("PASS: every order is final, stock and money are conserved, no double charge")


if __name__ == "__main__":
    {"seed": seed, "check": check}[sys.argv[1]]()
