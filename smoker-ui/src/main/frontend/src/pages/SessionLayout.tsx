import { Outlet, useParams, useRouteLoaderData } from 'react-router'
import { SessionTabs } from '../components/SessionTabs.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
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

/** The top bar, the session name and the five tabs, above the five tab pages. */
export function SessionLayout() {
  const { summary } = useSession()
  return (
    <>
      <TopBar crumbs={[{ label: 'Sessions', to: paths.home }, { label: summary.name }]} />
      <SessionTabs id={summary.id} name={summary.name} />
      <Outlet />
    </>
  )
}

/** The breadcrumb start of a page below the tabs (one run, one scenario, one step). */
export function sessionCrumbs(session: SessionDetail) {
  return [
    { label: 'Sessions', to: paths.home },
    { label: session.summary.name, to: paths.session(session.summary.id) },
  ]
}

