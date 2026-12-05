import { expect, it } from 'vitest'
import { detail, RUN_ID, runDetail, runScenarioRow } from '../test-utils.tsx'
import type { RunStepEntry } from '../types.ts'
import { needsAction } from './needsAction.ts'

const step = (id: string, extra: Partial<RunStepEntry> = {}): RunStepEntry => ({
  id, status: 'PASS', durationMs: 100, differences: 0, logHits: 0, needsApprove: false, ...extra,
})
const quiet = detail({ withoutGolden: 0, names: { unnamed: 0, newCount: 0 } })

it('a failed scenario gives one row, also when it needs an approve', () => {
  const run = runDetail({}, [
    runScenarioRow('pass'),
    runScenarioRow('greet', {
      status: 'FAIL',
      firstFailedStep: { id: 's003', differences: 1, logHits: 0 },
      stepList: [step('s001'), step('s003', { status: 'FAIL', differences: 1 })],
      approve: { state: 'open', steps: ['s003'] },
    }),
    runScenarioRow('boom', { status: 'ERROR', error: 'app exit code 2', stepList: [step('s001', { logHits: 2 })] }),
  ])
  expect(needsAction(quiet, run, false)).toEqual([
    { kind: 'failed', key: 'greet', name: 'greet', stepId: 's003', differences: 1, logHits: 0, to: `/sessions/s/runs/${RUN_ID}/greet/s003` },
    { kind: 'failed', key: 'boom', name: 'boom', differences: 0, logHits: 2, to: `/sessions/s/runs/${RUN_ID}/boom` },
  ])
})

it('a scenario with an open approve that did not fail gives Approve n steps', () => {
  const run = runDetail({}, [
    runScenarioRow('locale', { status: 'NO_GOLDEN', name: 'Locale', approve: { state: 'open', steps: ['s001', 's002'] } }),
    runScenarioRow('done', { status: 'NO_GOLDEN', approve: { state: 'done' } }),
  ])
  expect(needsAction(quiet, run, false)).toEqual([
    { kind: 'approve', key: 'locale', name: 'Locale', steps: 2, to: `/sessions/s/runs/${RUN_ID}/locale` },
  ])
})

it('no golden shows only when no approve row shows', () => {
  const session = detail({ withoutGolden: 3, names: { unnamed: 0, newCount: 0 } })
  const approve = runDetail({}, [runScenarioRow('a', { status: 'NO_GOLDEN', approve: { state: 'open', steps: ['s001'] } })])
  expect(needsAction(session, approve, false).map((i) => i.kind)).toEqual(['approve'])
  expect(needsAction(session, runDetail({}, [runScenarioRow('a')]), false)).toEqual([{ kind: 'noGolden', count: 3, to: '/sessions/s/scenarios' }])
  expect(needsAction(session, undefined, false)).toEqual([{ kind: 'noGolden', count: 3, to: '/sessions/s/scenarios' }])
})

it('new names give a row', () => {
  const session = detail({ withoutGolden: 0, names: { unnamed: 5, newCount: 2 } })
  expect(needsAction(session, undefined, false)).toEqual([{ kind: 'names', count: 2, to: '/sessions/s/names' }])
})

it('a live run gives one row in place of the scenario rows', () => {
  const run = runDetail({}, [runScenarioRow('greet', { status: 'FAIL', firstFailedStep: { id: 's003', differences: 1, logHits: 0 } })])
  expect(needsAction(quiet, run, true)).toEqual([{ kind: 'running' }])
  const session = detail({ withoutGolden: 1, names: { unnamed: 1, newCount: 1 } })
  expect(needsAction(session, run, true).map((i) => i.kind)).toEqual(['running', 'noGolden', 'names'])
})

it('a scenario that did not run gives no row', () => {
  const run = runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 2, status: 'ERROR', total: 2, failed: 2, stopped: true } }, [
    runScenarioRow('xtail', { status: 'ERROR', error: 'not run: the run was stopped', notRun: true }),
  ])
  expect(needsAction(quiet, run, false)).toEqual([])
})

it('no run and nothing to do gives an empty list', () => {
  expect(needsAction(quiet, undefined, false)).toEqual([])
})

it('the scenario rows keep the order of the run view: failed, then no golden', () => {
  const run = runDetail({}, [
    runScenarioRow('g', { status: 'NO_GOLDEN', approve: { state: 'open', steps: ['s001'] } }),
    runScenarioRow('f', { status: 'HANG' }),
  ])
  expect(needsAction(quiet, run, false).map((i) => ('key' in i ? i.key : i.kind))).toEqual(['f', 'g'])
})

it('a stopped run gives no failure row (the verdict says Stopped)', () => {
  const run = runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 2, status: 'ERROR', total: 2, failed: 1, stopped: true } }, [
    runScenarioRow('wait', { status: 'ERROR', error: 'run stopped by the user', firstFailedStep: { id: 's002', differences: 0, logHits: 0 } }),
    runScenarioRow('g', { status: 'NO_GOLDEN', approve: { state: 'open', steps: ['s001'] } }),
  ])
  expect(needsAction(quiet, run, false).map((i) => i.kind)).toEqual(['approve'])
})
