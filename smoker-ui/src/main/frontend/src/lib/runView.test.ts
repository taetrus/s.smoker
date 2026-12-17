import { expect, it } from 'vitest'
import { longAgo, RUN_ID, runDetail, runScenarioRow } from '../test-utils.tsx'
import type { RunDetail, RunStepEntry, RunSummary } from '../types.ts'
import { entryMark, failedScenario, failures, firstTarget, nextFailure, isFinal, orderScenarios, scenarioValue, verdict } from './runView.ts'

const step = (id: string, extra: Partial<RunStepEntry> = {}): RunStepEntry => ({
  id, status: 'PASS', durationMs: 100, differences: 0, logHits: 0, ...extra,
})
const keys = (list: { key: string }[]) => list.map((e) => e.key)

it('orders failed, no golden, passed, not run and keeps the order of the run inside a group', () => {
  const list = [
    runScenarioRow('p1'),
    runScenarioRow('n1', { status: 'ERROR', notRun: true }),
    runScenarioRow('g1', { status: 'NO_GOLDEN' }),
    runScenarioRow('f1', { status: 'FAIL' }),
    runScenarioRow('p2'),
    runScenarioRow('f2', { status: 'HANG' }),
    runScenarioRow('g2', { status: 'NO_GOLDEN' }),
    runScenarioRow('f3', { status: 'ERROR' }),
    runScenarioRow('n2', { status: 'ERROR', notRun: true }),
  ]
  expect(keys(orderScenarios(list))).toEqual(['f1', 'f2', 'f3', 'g1', 'g2', 'p1', 'p2', 'n1', 'n2'])
  expect(keys(list)[0]).toBe('p1') // the input stays as it is
})

it('lists each failed step, and the scenario for a failure without a failed step', () => {
  const run = runDetail({}, [
    runScenarioRow('pass', { stepList: [step('s001')] }),
    runScenarioRow('greet', { status: 'FAIL', stepList: [step('s001'), step('s002', { status: 'FAIL' }), step('s003', { status: 'ERROR' })] }),
    runScenarioRow('boom', { status: 'ERROR', error: 'app exit code 2', stepList: [] }),
    runScenarioRow('fresh', { status: 'NO_GOLDEN', stepList: [step('s001', { status: 'NO_GOLDEN' })] }),
  ])
  expect(failures(run)).toEqual([{ key: 'greet', stepId: 's002' }, { key: 'greet', stepId: 's003' }, { key: 'boom' }])
})

it('a scenario that did not run is not a failure', () => {
  const notRun = runScenarioRow('xtail', { status: 'ERROR', error: 'not run: the run was stopped', notRun: true })
  expect(failedScenario(notRun)).toBe(false)
  expect(failedScenario(runScenarioRow('a', { status: 'ERROR' }))).toBe(true)
  expect(failures(runDetail({}, [notRun]))).toEqual([])
})

it('the first target is the first failure, else the first scenario, else null', () => {
  expect(firstTarget(runDetail({}, [runScenarioRow('a'), runScenarioRow('b', { status: 'FAIL', stepList: [step('s003', { status: 'FAIL' })] })]))).toEqual({ key: 'b', stepId: 's003' })
  expect(firstTarget(runDetail({}, [runScenarioRow('a', { status: 'PASS' }), runScenarioRow('g', { status: 'NO_GOLDEN' })]))).toEqual({ key: 'g' })
  expect(firstTarget(runDetail({}, []))).toBeNull()
})

const three = runDetail({}, [
  runScenarioRow('a', { status: 'FAIL', stepList: [step('s001'), step('s002', { status: 'FAIL' }), step('s003'), step('s004', { status: 'FAIL' })] }),
  runScenarioRow('p', { stepList: [step('s001')] }),
  runScenarioRow('b', { status: 'ERROR', stepList: [] }),
])

it('next and previous failure do not wrap', () => {
  expect(nextFailure(three, { key: 'a', stepId: 's002' }, 1)).toEqual({ key: 'a', stepId: 's004' })
  expect(nextFailure(three, { key: 'a', stepId: 's004' }, 1)).toEqual({ key: 'b' })
  expect(nextFailure(three, { key: 'b' }, 1)).toBeNull()
  expect(nextFailure(three, { key: 'b' }, -1)).toEqual({ key: 'a', stepId: 's004' })
  expect(nextFailure(three, { key: 'a', stepId: 's002' }, -1)).toBeNull()
})

it('from a target that is not a failure the next failure is the one after it in the order of the panels', () => {
  expect(nextFailure(three, { key: 'a', stepId: 's003' }, 1)).toEqual({ key: 'a', stepId: 's004' })
  expect(nextFailure(three, { key: 'a', stepId: 's003' }, -1)).toEqual({ key: 'a', stepId: 's002' })
  expect(nextFailure(three, { key: 'a' }, 1)).toEqual({ key: 'a', stepId: 's002' })
  expect(nextFailure(three, { key: 'a' }, -1)).toBeNull()
  // `p` passed, so it comes after the failed `b` in the panels
  expect(nextFailure(three, { key: 'p', stepId: 's001' }, 1)).toBeNull()
  expect(nextFailure(three, { key: 'p', stepId: 's001' }, -1)).toEqual({ key: 'b' })
  // not in the run: the first or the last failure
  expect(nextFailure(three, { key: 'gone' }, 1)).toEqual({ key: 'a', stepId: 's002' })
  expect(nextFailure(three, { key: 'gone' }, -1)).toEqual({ key: 'b' })
})

const summary = (extra: Partial<RunDetail['summary']> = {}): RunDetail['summary'] => ({
  id: RUN_ID, startedAt: longAgo, finishedAt: longAgo + 14_200, status: 'FAIL', total: 6, failed: 2, ...extra,
})
const rows = (spec: string) => [...spec].map((c, i) =>
  c === 'F' ? runScenarioRow(`f${i}`, { status: 'FAIL' })
    : c === 'G' ? runScenarioRow(`g${i}`, { status: 'NO_GOLDEN' })
      : c === 'E' ? runScenarioRow(`e${i}`, { status: 'ERROR', error: 'run stopped by the user' })
        : c === 'N' ? runScenarioRow(`n${i}`, { status: 'ERROR', error: 'not run: the run was stopped', notRun: true })
          : runScenarioRow(`p${i}`))

it.each([
  ['2 FAIL, 1 NO_GOLDEN, 3 PASS', runDetail({ summary: summary() }, rows('FFGPPP')), { text: '2 failed', tone: 'fail', second: '1 no golden · 3 passed · 14.2 s' }],
  ['1 NO_GOLDEN, 2 PASS', runDetail({ summary: summary({ status: 'NO_GOLDEN', finishedAt: longAgo + 3_000 }) }, rows('GPP')), { text: '1 no golden', tone: 'warn', second: '2 passed · 3.0 s' }],
  ['all PASS', runDetail({ summary: summary({ status: 'PASS', finishedAt: longAgo + 125_000 }) }, rows('PPP')), { text: 'Passed', tone: 'plain', second: '3 passed · 2 min' }],
  ['stopped', runDetail({ summary: summary({ status: 'ERROR', stopped: true }) }, rows('PENN')), { text: 'Stopped', tone: 'plain', second: '1 failed · 1 passed · 2 not run · 14.2 s' }],
  ['NO_RESULT', runDetail({ summary: summary({ status: 'NO_RESULT', finishedAt: 0 }) }, []), { text: 'No result', tone: 'plain', second: '' }],
  ['NO_RESULT before stopped', runDetail({ summary: summary({ status: 'NO_RESULT', finishedAt: 0, stopped: true }) }, []), { text: 'No result', tone: 'plain', second: '' }],
])('verdict: %s', (_name, run, expected) => {
  expect(verdict(run)).toEqual(expected)
})

it.each([
  ['a difference', runScenarioRow('a', { status: 'FAIL', firstFailedStep: { id: 's003', differences: 1, logHits: 2 } }), 's003 · 1 difference'],
  ['log hits', runScenarioRow('a', { status: 'FAIL', firstFailedStep: { id: 's001', differences: 0, logHits: 2 } }), 's001 · 2 log hits'],
  ['a log hit without a failed step', runScenarioRow('a', { status: 'FAIL', stepList: [step('startup', { logHits: 1 })] }), '1 log hit'],
  ['an error without a step', runScenarioRow('a', { status: 'ERROR', error: 'boom' }), 'Error'],
  ['a failed step without counts', runScenarioRow('a', { status: 'HANG', firstFailedStep: { id: 's002', differences: 0, logHits: 0 } }), 's002'],
  ['no golden', runScenarioRow('a', { status: 'NO_GOLDEN' }), 'no golden'],
  ['not run', runScenarioRow('a', { status: 'ERROR', notRun: true }), 'Not run'],
  ['passed', runScenarioRow('a', { steps: 4 }), '4 steps'],
  ['passed, one step', runScenarioRow('a', { steps: 1 }), '1 step'],
])('scenarioValue: %s', (_name, entry, text) => {
  expect(scenarioValue(entry)).toBe(text)
})

it('verdictCountsSkips', () => {
  const skipped = (key: string) => runScenarioRow(key, { status: 'SKIPPED' })
  const passed = verdict(runDetail({}, [runScenarioRow('a'), skipped('b'), skipped('c')]))
  expect(passed.text).toBe('Passed, 2 skipped')
  expect(passed.second).toContain('1 passed')
  const failed = verdict(runDetail({ summary: { id: 'r', startedAt: 0, finishedAt: 0, status: 'FAIL', total: 3, failed: 1 } }, [runScenarioRow('a', { status: 'FAIL' }), skipped('b'), skipped('c')]))
  expect(failed.text).toBe('1 failed, 2 skipped')
  expect(failed.tone).toBe('fail')
  expect(verdict(runDetail({}, [runScenarioRow('a')])).text).toBe('Passed')
})

it('verdictCountsSkippedStepsAsTheReportDoes', () => {
  const rows = [
    runScenarioRow('a', { steps: 4, skippedSteps: 2 }),
    runScenarioRow('b', { status: 'SKIPPED', skippedSteps: 3 }),
    runScenarioRow('c', { status: 'NO_GOLDEN', skippedSteps: 1 }),
  ]
  expect(verdict(runDetail({}, rows)).text).toBe('1 no golden, 4 skipped')
})

it('a skipped scenario shows its reason, else the word, and its skipped steps', () => {
  expect(scenarioValue(runScenarioRow('a', { status: 'SKIPPED', skipReason: 'flaky' }))).toBe('flaky')
  expect(scenarioValue(runScenarioRow('a', { status: 'SKIPPED' }))).toBe('skipped')
  expect(scenarioValue(runScenarioRow('a', { steps: 4, skippedSteps: 1 }))).toBe('4 steps · 1 skipped')
  expect(failedScenario(runScenarioRow('a', { status: 'SKIPPED' }))).toBe(false)
})

it('gives NOT_RUN as the mark of a scenario that did not run, else its status', () => {
  expect(entryMark(runScenarioRow('p1'))).toBe('PASS')
  expect(entryMark(runScenarioRow('f1', { status: 'FAIL' }))).toBe('FAIL')
  expect(entryMark(runScenarioRow('n1', { status: 'ERROR', notRun: true }))).toBe('NOT_RUN')
})

it('calls a run final only when it is not in progress, not stopped and has a result', () => {
  const run: RunSummary = { id: 'r1', startedAt: 0, finishedAt: 1, status: 'FAIL', total: 2, failed: 1 }
  expect(isFinal(run)).toBe(true)
  expect(isFinal({ ...run, running: true })).toBe(false)
  expect(isFinal({ ...run, stopped: true })).toBe(false)
  expect(isFinal({ ...run, status: 'NO_RESULT' })).toBe(false)
})
