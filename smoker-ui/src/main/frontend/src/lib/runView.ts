import { isFailing } from '../components/Status.tsx'
import { statusWords } from '../components/StatusMark.tsx'
import type { RunDetail, RunSummary } from '../types.ts'
import { plural } from './text.ts'
import { formatDuration } from './time.ts'

/** One scenario of a run, as `GET .../runs/{runId}` gives it. */
export type Entry = RunDetail['scenarios'][number]

/** A selection of the run workbench: a scenario, or a step of it. */
export type Target = { key: string; stepId?: string }

/** A failed scenario. A scenario that did not run (the run was stopped) is not a failure (spec section 9.2). */
export const failedScenario = (e: Entry) => isFailing(e.status) && !e.notRun

/** The status mark of a scenario row: `NOT_RUN` for a scenario that did not run, else its status. */
export const entryMark = (e: Entry) => (e.notRun ? 'NOT_RUN' : e.status)

/** A run with a final count: not in progress, not stopped, with a result. */
export const isFinal = (run: RunSummary) => !run.running && !run.stopped && run.status !== 'NO_RESULT'

const rank = (e: Entry) => (e.notRun ? 3 : failedScenario(e) ? 0 : e.status === 'NO_GOLDEN' ? 1 : 2)

/** Failed, then no golden, then the others that ran, then those that did not run; the order of the run inside a group. */
export function orderScenarios(list: Entry[]): Entry[] {
  return list.map((e, i) => ({ e, i })).sort((a, b) => rank(a.e) - rank(b.e) || a.i - b.i).map(({ e }) => e)
}

/** The failures in the order of the panels: each failed step, and a failed scenario without a failed step. */
export function failures(run: RunDetail): Target[] {
  return orderScenarios(run.scenarios)
    .filter(failedScenario)
    .flatMap((e) => {
      const steps = e.stepList.filter((s) => isFailing(s.status))
      return steps.length > 0 ? steps.map((s) => ({ key: e.key, stepId: s.id })) : [{ key: e.key }]
    })
}

/** Where a run opens: its first failure, else its first scenario. */
export function firstTarget(run: RunDetail): Target | null {
  const first = failures(run)[0]
  if (first) return first
  const scenario = orderScenarios(run.scenarios)[0]
  return scenario ? { key: scenario.key } : null
}

const same = (a: Target, b: Target) => a.key === b.key && a.stepId === b.stepId

/** Each place of the panels in order: a scenario, then its steps. */
function places(run: RunDetail): Target[] {
  return orderScenarios(run.scenarios).flatMap((e) => [{ key: e.key }, ...e.stepList.map((s) => ({ key: e.key, stepId: s.id }))])
}

/**
 * The failure after (1) or before (-1) the place `at`, in the order of the panels. No wrap: null at the end.
 * A place that is not in the run gives the first (1) or the last (-1) failure.
 */
export function nextFailure(run: RunDetail, at: Target, dir: 1 | -1): Target | null {
  const list = failures(run)
  const all = places(run)
  const from = all.findIndex((p) => same(p, at))
  if (from < 0) return (dir === 1 ? list[0] : list[list.length - 1]) ?? null
  for (let i = from + dir; i >= 0 && i < all.length; i += dir) {
    const found = list.find((f) => same(f, all[i]))
    if (found) return found
  }
  return null
}

/** `14.2 s` below one minute, else `formatDuration`. */
export const seconds = (ms: number) => (ms < 60_000 ? `${(Math.max(0, ms) / 1000).toFixed(1)} s` : formatDuration(ms))

/** The verdict of a finished run: the first line, its tone, and the second line with the other counts and the duration. */
export function verdict(run: RunDetail): { text: string; tone: 'fail' | 'warn' | 'plain'; second: string } {
  const ran = run.scenarios.filter((e) => !e.notRun)
  const failed = ran.filter(failedScenario).length
  const noGolden = ran.filter((e) => e.status === 'NO_GOLDEN').length
  const passed = ran.filter((e) => e.status === 'PASS').length
  const notRun = run.scenarios.length - ran.length
  // As report.html: each skipped scenario counts once, plus the skipped steps of the other scenarios.
  const skipped = ran.reduce((n, e) => n + (e.status === 'SKIPPED' ? 1 : (e.skippedSteps ?? 0)), 0)
  // First match (spec section 9.2): no result, stopped, failed, no golden, passed.
  const head: { text: string; tone: 'fail' | 'warn' | 'plain'; shows: 'failed' | 'noGolden' | null } =
    run.summary.status === 'NO_RESULT'
      ? { text: 'No result', tone: 'plain', shows: null }
      : run.summary.stopped
        ? { text: 'Stopped', tone: 'plain', shows: null }
        : failed > 0
          ? { text: `${failed} failed`, tone: 'fail', shows: 'failed' }
          : noGolden > 0
            ? { text: `${noGolden} no golden`, tone: 'warn', shows: 'noGolden' }
            : { text: 'Passed', tone: 'plain', shows: null }
  const parts = [
    head.shows !== 'failed' && failed > 0 ? `${failed} failed` : '',
    head.shows !== 'noGolden' && noGolden > 0 ? `${noGolden} no golden` : '',
    passed > 0 ? `${passed} passed` : '',
    notRun > 0 ? `${notRun} not run` : '',
    run.summary.finishedAt > 0 ? seconds(run.summary.finishedAt - run.summary.startedAt) : '',
  ]
  // The skip count comes last; `No result` and `Stopped` have no count.
  const counted = skipped > 0 && run.summary.status !== 'NO_RESULT' && !run.summary.stopped
  return { text: counted ? `${head.text}, ${skipped} skipped` : head.text, tone: head.tone, second: parts.filter((p) => p !== '').join(' · ') }
}

/** The value at the right of a scenario row: where and why it failed, `no golden`, `Not run`, or its step count. */
export function scenarioValue(e: Entry): string {
  if (e.notRun) return 'Not run'
  if (failedScenario(e)) {
    const step = e.firstFailedStep
    if (step) {
      if (step.differences > 0) return `${step.id} · ${plural(step.differences, 'difference')}`
      if (step.logHits > 0) return `${step.id} · ${plural(step.logHits, 'log hit')}`
      return step.id
    }
    const hits = e.stepList.reduce((sum, s) => sum + s.logHits, 0)
    return hits > 0 ? plural(hits, 'log hit') : statusWords[e.status]
  }
  if (e.status === 'NO_GOLDEN') return 'no golden'
  if (e.status === 'SKIPPED') return e.skipReason ?? 'skipped'
  return e.skippedSteps ? `${plural(e.steps, 'step')} · ${e.skippedSteps} skipped` : plural(e.steps, 'step')
}
