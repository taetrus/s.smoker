import { Outlet, useParams, useRouteLoaderData } from 'react-router'
import { paths } from '../lib/paths.ts'
import { formatTime } from '../lib/time.ts'
import type { RunDetail } from '../types.ts'
import { sessionCrumbs, useSession } from './SessionLayout.tsx'

/** The id of the route that loads one run. The scenario page and the step page read the run with `useRun`. */
export const RUN_ROUTE = 'run'

export const useRun = () => useRouteLoaderData(RUN_ROUTE) as RunDetail

/** The route of one run. The key makes the pages below start new for another run. */
export function RunRoute() {
  const { runId } = useParams()
  return <Outlet key={runId} />
}

/** Sessions > session name > Runs > time of the run: the start of the breadcrumb of the pages below a run. */
export function useRunCrumbs() {
  const session = useSession()
  const run = useRun()
  return [
    ...sessionCrumbs(session),
    { label: 'Runs', to: paths.runs(session.summary.id) },
    { label: formatTime(run.summary.startedAt, Date.now()), to: paths.run(session.summary.id, run.summary.id) },
  ]
}
