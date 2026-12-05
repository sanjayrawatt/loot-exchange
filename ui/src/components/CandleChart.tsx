import type { Candle } from '../api'

const W = 640
const H = 180
const PAD = 8

export function CandleChart({ candles }: { candles: Candle[] }) {
  if (candles.length === 0) {
    return <p className="muted chart-empty">No trades yet. The chart fills in as this item trades.</p>
  }
  const ordered = [...candles].sort((a, b) => a.bucket.localeCompare(b.bucket))
  const high = Math.max(...ordered.map((c) => c.high))
  const low = Math.min(...ordered.map((c) => c.low))
  const span = Math.max(high - low, 1)
  const y = (price: number) => PAD + ((high - price) / span) * (H - 2 * PAD)
  const step = (W - 2 * PAD) / Math.max(ordered.length, 20)
  const body = Math.max(step * 0.6, 2)
  const last = ordered[ordered.length - 1]

  return (
    <figure className="chart">
      <svg viewBox={`0 0 ${W} ${H}`} role="img" aria-label={`Price per minute, last ${ordered.length} minutes`}>
        {ordered.map((c, i) => {
          const x = PAD + i * step + step / 2
          const up = c.close >= c.open
          const top = y(Math.max(c.open, c.close))
          const height = Math.max(Math.abs(y(c.open) - y(c.close)), 1.5)
          return (
            <g key={c.bucket} className={up ? 'up' : 'down'}>
              <title>{`${new Date(c.bucket).toLocaleTimeString()}  O ${c.open}  H ${c.high}  L ${c.low}  C ${c.close}  (${c.trades} trades)`}</title>
              <line x1={x} x2={x} y1={y(c.high)} y2={y(c.low)} />
              <rect x={x - body / 2} y={top} width={body} height={height} rx={1} />
            </g>
          )
        })}
      </svg>
      <figcaption className="muted">
        1-minute candles · high {high} · low {low} · last close {last.close}
      </figcaption>
    </figure>
  )
}
