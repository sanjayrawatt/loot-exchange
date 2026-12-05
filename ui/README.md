# ui

React page for loot-exchange: sign in, see your items and coins, list items, place buy orders, watch the order
book, ticker, 1-minute candles and last trades update live over Server-Sent Events, and propose or accept item
swaps with other players. Signing in as `admin` shows forms to create item types, mint items and set coins.

```bash
npm install
npm run dev
```

Open http://localhost:5173. The dev server proxies `/api/auth` to auth-service (8084), market paths (`/api/market`,
`/api/listings`, `/api/buy-orders`, `/api/offers`, `/api/me`, `/api/trades`, `/api/events`) to market-service (8081),
`/api/item-types`, `/api/items`, `/api/players` to item-service (8082) and `/api/wallets` to wallet-service (8083),
so all four must be running.

The token from login is kept in `sessionStorage` and sent as `Authorization: Bearer`; a 401 signs you out. The
live stream (`EventSource`) needs no token because market data is public.
