import { useState, type FormEvent } from 'react'
import { api, ApiError, rupees, type OrderStatus, type OrderSummary } from './api'
import { usePolling } from './usePolling'

const PRODUCTS = ['demo-p1', 'demo-p2', 'demo-p3']
const CUSTOMERS = [
  { id: 'demo-rich', label: 'demo-rich (₹10,000)' },
  { id: 'demo-poor', label: 'demo-poor (₹10)' },
  { id: 'demo-ghost', label: 'demo-ghost (no wallet)' },
]

function StatusBadge({ status }: { status: OrderStatus }) {
  return <span className={`badge badge-${status.toLowerCase()}`}>{status.replace('_', ' ')}</span>
}

function Inventory() {
  const products = usePolling(() => Promise.all(PRODUCTS.map((p) => api.product(p))), 1000, 'products')
  const wallets = usePolling(
    () => Promise.all(CUSTOMERS.slice(0, 2).map((c) => api.wallet(c.id))),
    1000,
    'wallets',
  )
  return (
    <section className="card">
      <h2>Stock and wallets</h2>
      {!products || !wallets ? (
        <p className="muted">Seed demo data first (inventory and payment services must be running).</p>
      ) : (
        <table>
          <tbody>
            {products.map((p) => (
              <tr key={p.productId}>
                <td>{p.productId}</td>
                <td>{p.available} available</td>
                <td className="muted">{p.reserved} reserved</td>
              </tr>
            ))}
            {wallets.map((w) => (
              <tr key={w.customerId}>
                <td>{w.customerId}</td>
                <td colSpan={2}>{rupees(w.balancePaise)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  )
}

function OrderForm({ onPlaced }: { onPlaced: (id: string) => void }) {
  const [customerId, setCustomerId] = useState(CUSTOMERS[0].id)
  const [productId, setProductId] = useState(PRODUCTS[0])
  const [quantity, setQuantity] = useState(1)
  const [message, setMessage] = useState<string>()
  const [busy, setBusy] = useState(false)

  const seed = async () => {
    setBusy(true)
    try {
      await Promise.all([
        ...PRODUCTS.map((p, i) => api.setStock(p, [10, 3, 0][i])),
        api.setBalance('demo-rich', 1_000_000),
        api.setBalance('demo-poor', 1_000),
      ])
      setMessage('Demo data ready: demo-p1 has 10, demo-p2 has 3, demo-p3 is out of stock.')
    } catch (e) {
      setMessage(e instanceof ApiError ? e.message : 'Could not reach the services.')
    } finally {
      setBusy(false)
    }
  }

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    try {
      const order = await api.placeOrder({ customerId, productId, quantity, unitPricePaise: 25_000 })
      setMessage(`Order placed: ${order.id.slice(0, 8)}`)
      onPlaced(order.id)
    } catch (err) {
      setMessage(err instanceof ApiError ? err.message : 'Could not reach market-service.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="card">
      <h2>Place an order</h2>
      <form onSubmit={submit}>
        <label>
          Customer
          <select value={customerId} onChange={(e) => setCustomerId(e.target.value)}>
            {CUSTOMERS.map((c) => (
              <option key={c.id} value={c.id}>
                {c.label}
              </option>
            ))}
          </select>
        </label>
        <label>
          Product
          <select value={productId} onChange={(e) => setProductId(e.target.value)}>
            {PRODUCTS.map((p) => (
              <option key={p}>{p}</option>
            ))}
          </select>
        </label>
        <label>
          Quantity
          <input
            type="number"
            min={1}
            max={1000}
            value={quantity}
            onChange={(e) => setQuantity(Number(e.target.value))}
          />
        </label>
        <p className="muted">Price ₹250.00 each</p>
        <div className="row">
          <button type="submit" disabled={busy}>
            Place order
          </button>
          <button type="button" className="secondary" onClick={seed} disabled={busy}>
            Seed demo data
          </button>
        </div>
      </form>
      {message && <p className="message">{message}</p>}
    </section>
  )
}

function Timeline({ orderId }: { orderId: string }) {
  const events = usePolling(() => api.timeline(orderId), 1000, orderId)
  if (!events || events.length === 0) return <p className="muted">Loading timeline…</p>
  const start = new Date(events[0].at).getTime()
  return (
    <ol className="timeline">
      {events.map((e, i) => (
        <li key={i}>
          <span className="offset">+{((new Date(e.at).getTime() - start) / 1000).toFixed(2)}s</span>
          <StatusBadge status={e.statusAfter} />
          <span>{e.description}</span>
        </li>
      ))}
    </ol>
  )
}

function Orders({ selected, onSelect }: { selected?: string; onSelect: (id: string) => void }) {
  const orders = usePolling(api.recentOrders, 1000, 'orders')
  const counts = (orders ?? []).reduce<Partial<Record<OrderStatus, number>>>((acc, o: OrderSummary) => {
    acc[o.status] = (acc[o.status] ?? 0) + 1
    return acc
  }, {})
  return (
    <section className="card wide">
      <h2>Recent orders</h2>
      <p className="muted">
        {Object.entries(counts)
          .map(([s, n]) => `${s.toLowerCase()}: ${n}`)
          .join(' · ') || 'No orders yet.'}
      </p>
      <table className="orders">
        <thead>
          <tr>
            <th>Order</th>
            <th>Customer</th>
            <th>Total</th>
            <th>Status</th>
            <th>Reason</th>
          </tr>
        </thead>
        <tbody>
          {(orders ?? []).map((o) => (
            <tr key={o.id} className={o.id === selected ? 'selected' : ''} onClick={() => onSelect(o.id)}>
              <td className="mono">{o.id.slice(0, 8)}</td>
              <td>{o.customerId}</td>
              <td>{rupees(o.totalPaise)}</td>
              <td>
                <StatusBadge status={o.status} />
              </td>
              <td className="muted">{o.cancelReason ?? ''}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {selected && (
        <>
          <h3>Saga timeline · {selected.slice(0, 8)}</h3>
          <Timeline orderId={selected} />
        </>
      )}
    </section>
  )
}

export default function App() {
  const [selected, setSelected] = useState<string>()
  return (
    <main>
      <header>
        <h1>checkout-saga</h1>
        <p className="muted">Order → reserve stock → charge payment, with compensation when a step fails.</p>
      </header>
      <div className="grid">
        <div className="stack">
          <OrderForm onPlaced={setSelected} />
          <Inventory />
        </div>
        <Orders selected={selected} onSelect={setSelected} />
      </div>
    </main>
  )
}
