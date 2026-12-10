import type { RunDetail, SessionDetail } from '../types.ts'
import { paths } from './paths.ts'
import { failedScenario, orderScenarios, type Entry } from './runView.ts'
import { nameOf } from './text.ts'

/** One row of the panel `Needs action` of the workplace (spec section 8.1). */
export type ActionItem =
  | { kind: 'failed'; key: string; name: string; stepId?: string; differences: number; logHits: number; to: string }
  | { kind: 'approve'; key: string; name: string; steps: number; to: string }
  | { kind: 'noGolden'; count: number; to: string }
  | { kind: 'names'; count: number; to: string }
  | { kind: 'running' }

/**
 * The scenario rows of one run: a failed scenario (one row, also when it needs an approve), else an open approve.
 * A stopped run gives no failure row (the rule of the Overview; the verdict says `Stopped`).
 */
function scenarioItems(id: string, run: RunDetail, entries: Entry[]): ActionItem[] {
  const runId = run.summary.id
  const stopped = run.summary.stopped === true
  return orderScenarios(entries).flatMap((e): ActionItem[] => {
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

/**
 * Each scenario with the newest of the runs (newest first) that ran it (F-38, spec 8.2): a run of some scenarios
 * (`only`) does not hide the result of the other scenarios in an earlier run.
 */
export function newestEntries(runs: RunDetail[]): { run: RunDetail; entries: Entry[] }[] {
  const seen = new Set<string>()
  return runs.map((run) => {
    const entries = run.scenarios.filter((e) => !e.notRun && !seen.has(e.key))
    for (const e of entries) seen.add(e.key)
    return { run, entries }
  })
}

/** The entry of the scenario in the newest of the runs that ran it, by the rule of `newestEntries`. */
export function newestEntry(runs: RunDetail[], key: string): Entry | undefined {
  for (const { entries } of newestEntries(runs)) {
    const e = entries.find((x) => x.key === key)
    if (e) return e
  }
  return undefined
}

/**
 * The rows of `Needs action`. While a run is in progress (`live`), one row `running` stands in place of the scenario rows.
 * `earlier`: the runs before `last`, newest first, that give the scenarios that `last` did not run.
 */
export function needsAction(session: SessionDetail, last: RunDetail | undefined, live: boolean, earlier: RunDetail[] = []): ActionItem[] {
  const id = session.summary.id
  const items: ActionItem[] = live
    ? [{ kind: 'running' }]
    : last
      ? newestEntries([last, ...earlier]).flatMap(({ run, entries }) => scenarioItems(id, run, entries))
      : []
  if (session.withoutGolden > 0 && !items.some((i) => i.kind === 'approve')) items.push({ kind: 'noGolden', count: session.withoutGolden, to: paths.scenarios(id) })
  if (session.names.newCount > 0) items.push({ kind: 'names', count: session.names.newCount, to: paths.names(id) })
  return items
}
