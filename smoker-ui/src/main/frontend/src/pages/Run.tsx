import { useRunData } from './RunRoute.tsx'
import { RunLivePage } from './RunLive.tsx'
import { RunWorkbench } from './RunWorkbench.tsx'

/**
 * A run: the live page while the run is in progress, on each address of the run (until WP-16 Task 7 brings the live run
 * into the workbench), else the run workbench.
 */
export function RunPage() {
  const data = useRunData()
  return 'run' in data && data.run.summary.running ? <RunLivePage /> : <RunWorkbench />
}
