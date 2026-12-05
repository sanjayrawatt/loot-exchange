import { useCallback, useEffect, useRef, useState } from 'react'

export interface Polled<T> {
  value: T | undefined
  error: string | undefined
  refresh: () => void
}

export function usePolling<T>(load: () => Promise<T>, intervalMs: number, key: string): Polled<T> {
  const [value, setValue] = useState<T>()
  const [error, setError] = useState<string>()
  const [tick, setTick] = useState(0)
  const loadRef = useRef(load)

  useEffect(() => {
    loadRef.current = load
  }, [load])

  useEffect(() => {
    let active = true
    const run = () =>
      loadRef
        .current()
        .then((v) => {
          if (!active) return
          setValue(v)
          setError(undefined)
        })
        .catch((e: unknown) => active && setError(e instanceof Error ? e.message : String(e)))
    run()
    const timer = setInterval(run, intervalMs)
    return () => {
      active = false
      clearInterval(timer)
    }
  }, [key, intervalMs, tick])

  const refresh = useCallback(() => setTick((t) => t + 1), [])
  return { value, error, refresh }
}
