import { useState, type CSSProperties, type FormEvent } from 'react'
import { api, coins, errorText, type ItemType, type Level } from '../api'
import { usePolling } from '../usePolling'
import { useMarketStream } from '../useMarketStream'
import { CandleChart } from './CandleChart'
import { Notice, RarityTag } from './ui'

function Side({ levels, kind }: { levels: Level[]; kind: 'ask' | 'bid' }) {
  const most = Math.max(1, ...levels.map((l) => l.orders))
  return (
    <table className={`book book-${kind}`}>
      <caption>{kind === 'ask' ? 'Sell listings (asks)' : 'Buy orders (bids)'}</caption>
      <thead>
        <tr>
          <th scope="col">Price</th>
          <th scope="col">Orders</th>
        </tr>
      </thead>
      <tbody>
        {levels.length === 0 && (
          <tr>
            <td colSpan={2} className="muted">
              none
            </td>
          </tr>
        )}
        {levels.map((l) => (
          <tr key={l.price} style={{ '--depth': `${(l.orders / most) * 100}%` } as CSSProperties}>
            <td className="num">{l.price}</td>
            <td className="num">{l.orders}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function BidForm({ itemType, onPlaced }: { itemType: string; onPlaced: () => void }) {
  const [message, setMessage] = useState<{ text: string; error: boolean }>()
  const [busy, setBusy] = useState(false)

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const maxPrice = Number(new FormData(e.currentTarget).get('maxPrice'))
    setBusy(true)
    try {
      const order = await api.placeBuyOrder(itemType, maxPrice)
      setMessage({ text: `Buy order for up to ${coins(order.maxPrice)} sent. Its result shows under My orders.`, error: false })
      onPlaced()
    } catch (err) {
      setMessage({ text: errorText(err), error: true })
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={submit} aria-labelledby="bid-title" className="inline-form">
      <h3 id="bid-title">Buy one</h3>
      <div className="field">
        <label htmlFor="maxPrice">Max price</label>
        <input id="maxPrice" name="maxPrice" type="number" min={1} max={1000000000} step={1} required inputMode="numeric" />
      </div>
      <button type="submit" disabled={busy}>
        Place buy order
      </button>
      <Notice text={message?.text} tone={message?.error ? 'error' : 'ok'} />
    </form>
  )
}

export function Market({
  types,
  itemType,
  onTypeChange,
  canTrade,
  onOrderPlaced,
}: {
  types: ItemType[]
  itemType: string | undefined
  onTypeChange: (t: string) => void
  canTrade: boolean
  onOrderPlaced: () => void
}) {
  const { snapshot, state } = useMarketStream(itemType)
  const lastPrice = snapshot?.ticker.lastPrice ?? null
  const candles = usePolling(
    () => (itemType ? api.candles(itemType) : Promise.resolve([])),
    5000,
    `candles-${itemType}-${lastPrice}`,
  )
  const type = types.find((t) => t.typeId === itemType)
  const ticker = snapshot?.ticker

  return (
    <section className="card market" aria-labelledby="market-title">
      <header className="market-head">
        <div>
          <h2 id="market-title">Market</h2>
          <label htmlFor="itemType" className="visually-hidden">
            Item type
          </label>
          <select id="itemType" value={itemType ?? ''} onChange={(e) => onTypeChange(e.target.value)}>
            {types.length === 0 && <option value="">no item types yet</option>}
            {types.map((t) => (
              <option key={t.typeId} value={t.typeId}>
                {t.name}
              </option>
            ))}
          </select>{' '}
          <RarityTag rarity={type?.rarity} />
        </div>
        <span className={`stream stream-${state}`} role="status">
          {state === 'live' ? 'live' : state === 'connecting' ? 'connecting…' : 'reconnecting…'}
        </span>
      </header>

      {ticker && (
        <dl className="ticker">
          <div>
            <dt>Last</dt>
            <dd>{ticker.lastPrice ?? '–'}</dd>
          </div>
          <div>
            <dt>Best ask</dt>
            <dd>{ticker.bestAsk ?? '–'}</dd>
          </div>
          <div>
            <dt>Best bid</dt>
            <dd>{ticker.bestBid ?? '–'}</dd>
          </div>
          <div>
            <dt>24h high / low</dt>
            <dd>
              {ticker.high24h ?? '–'} / {ticker.low24h ?? '–'}
            </dd>
          </div>
          <div>
            <dt>24h trades</dt>
            <dd>{ticker.trades24h}</dd>
          </div>
        </dl>
      )}

      <CandleChart candles={candles.value ?? []} />

      <div className="book-grid">
        <Side levels={snapshot?.book.asks ?? []} kind="ask" />
        <Side levels={snapshot?.book.bids ?? []} kind="bid" />
        <table className="trades">
          <caption>Last trades</caption>
          <thead>
            <tr>
              <th scope="col">Price</th>
              <th scope="col">Seller → buyer</th>
              <th scope="col">Time</th>
            </tr>
          </thead>
          <tbody>
            {(snapshot?.lastTrades ?? []).slice(0, 8).map((t) => (
              <tr key={t.tradeId}>
                <td className="num">{t.price}</td>
                <td>
                  {t.sellerId} → {t.buyerId}
                </td>
                <td className="muted">{new Date(t.createdAt).toLocaleTimeString()}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {canTrade && itemType && <BidForm itemType={itemType} onPlaced={onOrderPlaced} />}
    </section>
  )
}
