import { useEffect, useState } from 'react'
import type { Snapshot } from './api'

export type StreamState = 'connecting' | 'live' | 'reconnecting'

interface Stream {
  itemType: string
  snapshot?: Snapshot
  state: StreamState
}

export function useMarketStream(itemType: string | undefined) {
  const [stream, setStream] = useState<Stream>()

  useEffect(() => {
    if (!itemType) return
    const source = new EventSource(`/api/market/${encodeURIComponent(itemType)}/stream`)
    const onMarket = (e: MessageEvent<string>) =>
      setStream({ itemType, snapshot: JSON.parse(e.data) as Snapshot, state: 'live' })
    source.addEventListener('market', onMarket)
    source.onerror = () => setStream((s) => ({ itemType, snapshot: s?.itemType === itemType ? s.snapshot : undefined, state: 'reconnecting' }))
    return () => {
      source.removeEventListener('market', onMarket)
      source.close()
    }
  }, [itemType])

  const current = stream?.itemType === itemType ? stream : undefined
  return { snapshot: current?.snapshot, state: current?.state ?? ('connecting' as StreamState) }
}
