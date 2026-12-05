import type { RunDetail, SessionDetail } from '../types.ts'
import { paths } from './paths.ts'
import { failedScenario, orderScenarios } from './runView.ts'
import { nameOf } from './text.ts'

/** One row of the panel `Needs action` of the workplace (spec section 8.1). */
export type ActionItem =
  | { kind: 'failed'; key: string; name: string; stepId?: string; differences: number; logHits: number; to: string }
  | { kind: 'approve'; key: string; name: string; steps: number; to: string }
  | { kind: 'noGolden'; count: number; to: string }
  | { kind: 'names'; count: number; to: string }
  | { kind: 'running' }

/**
 * The scenario rows of the last run: a failed scenario (one row, also when it needs an approve), else an open approve.
 * A stopped run gives no failure row (the rule of the Overview; the verdict says `Stopped`).
 */
function scenarioItems(id: string, run: RunDetail): ActionItem[] {
  const runId = run.summary.id
  const stopped = run.summary.stopped === true
  return orderScenarios(run.scenarios).flatMap((e): ActionItem[] => {
    const name = nameOf(e.name, e.key)
    if (failedScenario(e)) {
      if (stopped) return []
      const step = e.firstFailedStep
      return [
        step
          ? { kind: 'failed', key: e.key, name, stepId: step.id, differences: step.differences, logHits: step.logHits, to: paths.runStep(id, runId, e.key, step.id) }
          : { kind: 'failed', key: e.key, name, differences: 0, logHits: e.stepList.reduce((sum, s) => sum + s.logHits, 0), to: paths.runScenario(id, runId, e.key) },
      ]
    }
    if (e.approve.state === 'open') return [{ kind: 'approve', key: e.key, name, steps: e.approve.steps?.length ?? 0, to: paths.runScenario(id, runId, e.key) }]
    return []
  })
}

/** The rows of `Needs action`. While a run is in progress (`live`), one row `running` stands in place of the scenario rows. */
export function needsAction(session: SessionDetail, last: RunDetail | undefined, live: boolean): ActionItem[] {
  const id = session.summary.id
  const items: ActionItem[] = live ? [{ kind: 'running' }] : last ? scenarioItems(id, last) : []
  if (session.withoutGolden > 0 && !items.some((i) => i.kind === 'approve')) items.push({ kind: 'noGolden', count: session.withoutGolden, to: paths.scenarios(id) })
  if (session.names.newCount > 0) items.push({ kind: 'names', count: session.names.newCount, to: paths.names(id) })
  return items
}
