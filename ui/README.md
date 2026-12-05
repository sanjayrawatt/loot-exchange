# ui

Small React page for the checkout saga: seed demo stock and wallets, place orders, watch each order's saga
timeline update live.

```bash
npm install
npm run dev
```

Open http://localhost:5173. The dev server proxies `/api/orders` to order-service (8081), `/api/products` to
inventory-service (8082) and `/api/wallets` to payment-service (8083), so all three must be running.
