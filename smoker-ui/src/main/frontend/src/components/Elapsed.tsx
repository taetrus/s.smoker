import { useEffect, useState } from 'react'

const two = (n: number) => String(n).padStart(2, '0')

/** `0:42`, `12:05`, `1:02:03`. Never negative. */
export function clock(ms: number): string {
  const seconds = Math.max(0, Math.floor(ms / 1000))
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  return h > 0 ? `${h}:${two(m)}:${two(seconds % 60)}` : `${m}:${two(seconds % 60)}`
}

/**
 * The time since `since`, one tick each second. Only this leaf renders again at each tick, not the panels around it.
 * `stoppedAt`: the clock stops at this time (the state of the run is old).
 */
export function Elapsed({ since, stoppedAt }: { since: number; stoppedAt: number | null }) {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    if (stoppedAt !== null) return
    setNow(Date.now())
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [stoppedAt])
  return <span className="mono" data-testid="runclock">{clock((stoppedAt ?? now) - since)}</span>
}
