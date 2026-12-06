import { useEffect, useRef } from 'react'
import { useNavigate, useParams } from 'react-router'
import { firstTarget } from '../lib/runView.ts'
import { RunLivePanels } from './RunLivePanels.tsx'
import { useRunData, useRunId } from './RunRoute.tsx'
import { pathOf, RunWorkbench } from './RunWorkbench.tsx'
import { useSession } from './SessionLayout.tsx'

/**
 * A run: the live workbench while the run is in progress, else the run workbench. At the end of the run, when the address
 * selects no step, the view goes to the first failure (else the first scenario) of the loaded run, with replace.
 */
export function RunPage() {
  const data = useRunData()
  const run = 'run' in data ? data.run : undefined
  const running = run?.summary.running === true
  const { key, stepId } = useParams()
  const { summary } = useSession()
  const runId = useRunId()
  const navigate = useNavigate()
  const wasRunning = useRef(running)
  useEffect(() => {
    const ended = wasRunning.current && !running
    wasRunning.current = running
    // The index address goes to the first target by itself (`RunIndex`).
    if (!ended || !run || key === undefined || stepId !== undefined) return
    const target = firstTarget(run)
    if (target) void navigate(pathOf(summary.id, runId, target), { replace: true })
  }, [running, run, key, stepId, navigate, summary.id, runId])
  return running ? <RunLivePanels /> : <RunWorkbench />
}
