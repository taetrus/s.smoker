import { Outlet, useParams, useRouteLoaderData } from 'react-router'
import { paths } from '../lib/paths.ts'
import { formatTime } from '../lib/time.ts'
import type { RunDetail } from '../types.ts'
import { sessionCrumbs, useSession } from './SessionLayout.tsx'

/** The id of the route that loads one run. */
export const RUN_ROUTE = 'run'

/** The loader gives the run, or the failure: the pages below have their own data and can show without the run. */
export type RunData = { run: RunDetail } | { error: unknown }

export const useRunData = () => useRouteLoaderData(RUN_ROUTE) as RunData

/** The run, or undefined when it could not load. */
export function useRun(): RunDetail | undefined {
  const data = useRunData()
  return 'run' in data ? data.run : undefined
}

/** The run id of the address. */
export const useRunId = () => useParams().runId as string

/** The route of one run. The key makes the pages below start new for another run. */
export function RunRoute() {
  return <Outlet key={useRunId()} />
}

/** Sessions > session name > Runs > time of the run: the start of the breadcrumb of the pages below a run. Without the run: its id. */
export function useRunCrumbs() {
  const session = useSession()
  const run = useRun()
  const runId = useRunId()
  return [
    ...sessionCrumbs(session),
    { label: 'Runs', to: paths.runs(session.summary.id) },
    { label: run ? formatTime(run.summary.startedAt, Date.now()) : runId, to: paths.run(session.summary.id, runId) },
  ]
}
