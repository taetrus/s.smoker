import { useEffect, useRef } from 'react'
import { Outlet, useParams, useRevalidator, useRouteLoaderData } from 'react-router'
import { useAppPoll } from '../lib/appPoll.ts'
import type { SessionDetail } from '../types.ts'

/** The id of the route that loads the session. Pages below it read the session with `useSession`. */
export const SESSION_ROUTE = 'session'

export function useSession(): SessionDetail {
  return useRouteLoaderData(SESSION_ROUTE) as SessionDetail
}

/** How often the session detail is read again while the machine is busy (WP-14). */
export const REFRESH_MS = 4000

/**
 * While Run is not free for a reason that can end by itself (a run, a recording, or the machine in use), the session detail is
 * read again each 4 s, so a job that waits and a job that ends show. A hidden page does not read, and a read does not start
 * while the last one runs. A free Run is not read again: nothing waits then.
 */
function useSessionRefresh() {
  const { run } = useSession()
  const revalidator = useRevalidator()
  const state = useRef(revalidator)
  state.current = revalidator
  const busy = !run.canRun && (run.reason === 'active' || run.reason === 'activeRecord' || run.reason === 'machine')
  useEffect(() => {
    if (!busy) return
    const timer = setInterval(() => {
      if (document.visibilityState === 'hidden' || state.current.state !== 'idle') return
      void state.current.revalidate()
    }, REFRESH_MS)
    return () => clearInterval(timer)
  }, [busy])
}

/**
 * The route of one session. A move from one session to another keeps the same route elements,
 * so the key makes each page start new: no form state or open question of the first session reaches the second.
 */
export function SessionRoute() {
  const { id } = useParams()
  useSessionRefresh()
  useAppPoll()
  return <Outlet key={id} />
}

/** The layout of the five session pages. The top bar of the frame has their navigation (WP-16), so it shows only the page. */
export function SessionLayout() {
  return <Outlet />
}

