import { useEffect, useRef } from 'react'
import { useRevalidator } from 'react-router'
import { getApp } from '../api.ts'

/** How often the state of the running application is read (spec 9.3). */
export const APP_POLL_MS = 4000

/**
 * Reads `GET /api/v1/app` at the start and then each 4 s while the document is visible (one file and one lock on the
 * server). When the text of an answer differs from the last one, the loaders of the page run again one time. A read does not
 * start while the last one runs, and a failed read is ignored. The first answer is only the start value: the page has just loaded.
 */
export function useAppPoll() {
  const revalidator = useRevalidator()
  const latest = useRef(revalidator)
  latest.current = revalidator
  useEffect(() => {
    let last: string | null = null
    let reading = false
    let alive = true
    async function read() {
      if (reading || document.visibilityState === 'hidden') return
      reading = true
      try {
        const text = JSON.stringify(await getApp())
        if (!alive) return
        const changed = last !== null && text !== last
        last = text
        if (changed) void latest.current.revalidate()
      } catch {
        // a failed read changes nothing
      } finally {
        reading = false
      }
    }
    void read()
    const timer = setInterval(() => void read(), APP_POLL_MS)
    return () => {
      alive = false
      clearInterval(timer)
    }
  }, [])
}
