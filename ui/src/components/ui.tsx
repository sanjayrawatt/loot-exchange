import type { Rarity } from '../api'

const GOOD = new Set(['OPEN', 'SOLD', 'FILLED', 'COMPLETED', 'SETTLED', 'OFFERED', 'OWNED'])
const BAD = new Set(['REJECTED', 'FAILED'])
const DONE = new Set(['CANCELLED'])

export function StatusBadge({ status }: { status: string }) {
  const tone = GOOD.has(status) ? 'good' : BAD.has(status) ? 'bad' : DONE.has(status) ? 'done' : 'busy'
  return <span className={`badge badge-${tone}`}>{status.replaceAll('_', ' ').toLowerCase()}</span>
}

export function RarityTag({ rarity }: { rarity: Rarity | undefined }) {
  if (!rarity) return null
  return <span className={`rarity rarity-${rarity.toLowerCase()}`}>{rarity.toLowerCase()}</span>
}

export function Notice({ text, tone }: { text: string | undefined; tone?: 'error' | 'ok' }) {
  return (
    <p className={`notice ${tone === 'error' ? 'notice-error' : ''}`} role="status" aria-live="polite">
      {text ?? ''}
    </p>
  )
}
