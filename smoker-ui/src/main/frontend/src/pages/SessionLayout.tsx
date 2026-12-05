import { Outlet, useParams, useRouteLoaderData } from 'react-router'
import type { SessionDetail } from '../types.ts'

/** The id of the route that loads the session. Pages below it read the session with `useSession`. */
export const SESSION_ROUTE = 'session'

export function useSession(): SessionDetail {
  return useRouteLoaderData(SESSION_ROUTE) as SessionDetail
}

/**
 * The route of one session. A move from one session to another keeps the same route elements,
 * so the key makes each page start new: no form state or open question of the first session reaches the second.
 */
export function SessionRoute() {
  const { id } = useParams()
  return <Outlet key={id} />
}

/** The layout of the five session pages. The top bar of the frame has their navigation (WP-16), so it shows only the page. */
export function SessionLayout() {
  return <Outlet />
}

