import { useEffect, useRef, useState } from 'react'

export function usePolling<T>(load: () => Promise<T>, intervalMs: number, key: string): T | undefined {
  const [value, setValue] = useState<T>()
  const loadRef = useRef(load)

  useEffect(() => {
    loadRef.current = load
  }, [load])

  useEffect(() => {
    let active = true
    const tick = () =>
      loadRef
        .current()
        .then((v) => active && setValue(v))
        .catch(() => active && setValue(undefined))
    tick()
    const timer = setInterval(tick, intervalMs)
    return () => {
      active = false
      clearInterval(timer)
    }
  }, [key, intervalMs])

  return value
}
