import { useParams } from 'react-router'
import { useRunData } from './RunRoute.tsx'
import { RunLivePage } from './RunLive.tsx'
import { RunWorkbench } from './RunWorkbench.tsx'

/**
 * A run: the live page on the address of a run in progress (until WP-16 Task 7), else the run workbench. A scenario or
 * a step of a run in progress (a done row of the live page) opens in the workbench.
 */
export function RunPage() {
  const data = useRunData()
  const { key } = useParams()
  return 'run' in data && data.run.summary.running && key === undefined ? <RunLivePage /> : <RunWorkbench />
}
