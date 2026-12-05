import { useState } from 'react'
import { api, errorText, type BuyOrder, type ItemType, type Listing, shortId } from '../api'
import { Notice, StatusBadge } from './ui'

const CANCELLABLE = new Set(['PENDING_ESCROW', 'PENDING_HOLD', 'OPEN'])

export function MyOrders({
  listings,
  buyOrders,
  types,
  onChanged,
}: {
  listings: Listing[] | undefined
  buyOrders: BuyOrder[] | undefined
  types: ItemType[]
  onChanged: () => void
}) {
  const nameOf = (typeId: string | null) => types.find((t) => t.typeId === typeId)?.name ?? typeId
  const [message, setMessage] = useState<{ text: string; error: boolean }>()

  const cancel = async (run: () => Promise<unknown>, label: string) => {
    try {
      await run()
      setMessage({ text: `${label} is being cancelled; the item or coins come back in a moment.`, error: false })
      onChanged()
    } catch (err) {
      setMessage({ text: errorText(err), error: true })
    }
  }

  const rows = [
    ...(listings ?? []).map((l) => ({
      id: l.listingId,
      side: 'Sell',
      what: nameOf(l.itemType) ?? shortId(l.itemId),
      price: l.price,
      status: l.status,
      reason: l.reason,
      at: l.createdAt,
      onCancel: () => cancel(() => api.cancelListing(l.listingId), 'Listing'),
    })),
    ...(buyOrders ?? []).map((b) => ({
      id: b.buyOrderId,
      side: 'Buy',
      what: nameOf(b.itemType),
      price: b.maxPrice,
      status: b.status,
      reason: b.reason,
      at: b.createdAt,
      onCancel: () => cancel(() => api.cancelBuyOrder(b.buyOrderId), 'Buy order'),
    })),
  ].sort((a, b) => b.at.localeCompare(a.at))

  return (
    <section className="card" aria-labelledby="orders-title">
      <h2 id="orders-title">My orders</h2>
      {rows.length === 0 ? (
        <p className="muted">Nothing yet. Sell an item or place a buy order.</p>
      ) : (
        <div className="table-wrapper" tabIndex={0} role="region" aria-label="My orders table">
          <table>
            <thead>
              <tr>
                <th scope="col">Side</th>
                <th scope="col">Item</th>
                <th scope="col">Price</th>
                <th scope="col">Status</th>
                <th scope="col">
                  <span className="visually-hidden">Actions</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.id}>
                  <th scope="row" className={`side side-${r.side.toLowerCase()}`}>
                    {r.side}
                  </th>
                  <td>{r.what}</td>
                  <td className="num">{r.price}</td>
                  <td>
                    <StatusBadge status={r.status} />
                    {r.reason && <div className="muted small">{r.reason}</div>}
                  </td>
                  <td>
                    {CANCELLABLE.has(r.status) && (
                      <button type="button" className="secondary" onClick={r.onCancel}>
                        Cancel
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <Notice text={message?.text} tone={message?.error ? 'error' : 'ok'} />
    </section>
  )
}
