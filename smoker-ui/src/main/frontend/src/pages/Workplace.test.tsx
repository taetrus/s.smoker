import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import {
  detail,
  json,
  liveApi,
  liveScenario,
  liveState,
  longAgo,
  mockApi,
  open,
  RUN_ID,
  runDetail,
  runningDetail,
  runScenarioRow,
  stubEventSource,
  summary,
} from '../test-utils.tsx'
import type { RunDetail, RunStepEntry, RunSummary, SessionDetail } from '../types.ts'

const SESSION = '/api/v1/sessions/s'
const RUNS = '/api/v1/sessions/s/runs'
let streams: ReturnType<typeof stubEventSource>

beforeEach(() => {
  streams = stubEventSource()
})
afterEach(() => vi.unstubAllGlobals())

const step = (id: string, extra: Partial<RunStepEntry> = {}): RunStepEntry => ({
  id, status: 'PASS', durationMs: 100, differences: 0, logHits: 0, ...extra,
})
const summaryOf = (run: RunDetail): RunSummary => run.summary

/** A finished run with a failed scenario, a scenario with no golden and a passed one. */
const failedRun = () =>
  runDetail({ summary: { id: RUN_ID, startedAt: longAgo, finishedAt: longAgo + 14_200, status: 'FAIL', total: 3, failed: 1, firstFailed: 'greet' } }, [
    runScenarioRow('table', { steps: 4 }),
    runScenarioRow('locale', { status: 'NO_GOLDEN', approve: { state: 'open', steps: ['s001', 's002'] } }),
    runScenarioRow('greet', {
      status: 'FAIL',
      steps: 5,
      firstFailedStep: { id: 's003', differences: 1, logHits: 0 },
      stepList: [step('s001'), step('s003', { status: 'FAIL', differences: 1 })],
    }),
  ])

/** The workplace of session `s`: the session, the run list and the newest run (when there is one). */
function workplace(d: SessionDetail, runs: RunSummary[] = [], last?: RunDetail | (() => Response)) {
  const answers: Record<string, () => Response> = { [SESSION]: () => json(d), [RUNS]: () => json(runs) }
  if (runs[0]) answers[`${RUNS}/${runs[0].id}`] = typeof last === 'function' ? last : () => json(last ?? runDetail())
  const fetchMock = mockApi(answers)
  const router = open('/sessions/s')
  return { fetchMock, router }
}

const panel = (name: string | RegExp) => screen.findByRole('region', { name })
/** The reason row of a disabled `Run` in panel 1 (the alert rows of panel 1 are `.arow`). */
const reasonRow = (todo: HTMLElement) => todo.querySelector('.arow')
const quiet = (extra: Partial<SessionDetail> = {}) => detail({ withoutGolden: 0, names: { unnamed: 0, newCount: 0 }, ...extra })

it('one click on the first row of Needs action shows the failed step', async () => {
  const user = userEvent.setup()
  const run = failedRun()
  const { router } = workplace(detail(), [summaryOf(run)], run)
  const todo = await panel(/Needs action/)
  const rows = within(todo).getAllByRole('link')
  expect(rows[0]).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/greet/s003`)
  expect(rows[0]).toHaveTextContent('greet')
  expect(rows[0]).toHaveTextContent('s003 · 1 difference')
  // The approve row, and no row for the 3 scenarios without a golden (an approve row shows). Then the new names.
  expect(rows[1]).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/locale`)
  expect(rows[1]).toHaveTextContent('Approve 2 steps')
  expect(within(todo).queryByText('3 scenarios have no golden')).toBeNull()
  expect(rows[2]).toHaveAttribute('href', '/sessions/s/names')
  expect(rows[2]).toHaveTextContent('2 new names')
  expect(rows).toHaveLength(3)
  expect(todo.querySelector('.ph')).toHaveTextContent('3')
  // The head of Needs action is a label: the h1 of Last run is the first heading (audit 2026-12-06).
  expect(screen.getAllByRole('heading')[0].tagName).toBe('H1')
  await user.click(rows[0])
  await waitFor(() => expect(router.state.location.pathname).toBe(`/sessions/s/runs/${RUN_ID}/greet/s003`))
})

// Overview.test.tsx: threeBlocksWithOneFactAndOneLinkEach (the counts of the blocks are now rows of Needs action)
it('no golden and new names are rows with a link and a count', async () => {
  workplace(detail({ withoutGolden: 1, names: { unnamed: 5, newCount: 1 } }), [summaryOf(runDetail())], runDetail({}, [runScenarioRow('a')]))
  const todo = await panel(/Needs action/)
  expect(within(todo).getByRole('link', { name: /1 scenario has no golden/ })).toHaveAttribute('href', '/sessions/s/scenarios')
  expect(within(todo).getByRole('link', { name: /1 new name/ })).toHaveAttribute('href', '/sessions/s/names')
})

it('shows the verdict and the scenarios of the last run', async () => {
  const run = failedRun()
  workplace(detail(), [summaryOf(run)], run)
  const last = await panel(/Last run/)
  expect(within(last).getByRole('heading', { level: 1 })).toHaveTextContent('Last run · 15 Jan 2024 09:30')
  expect(last.querySelector('.verdict b')).toHaveTextContent('1 failed')
  expect(last.querySelector('.verdict span')).toHaveTextContent('1 no golden · 1 passed · 14.2 s')
  const rows = within(within(last).getByRole('navigation', { name: 'Scenarios' })).getAllByRole('link')
  expect(rows.map((r) => r.getAttribute('href'))).toEqual(['greet', 'locale', 'table'].map((k) => `/sessions/s/runs/${RUN_ID}/${k}`))
  expect(rows[0]).toHaveTextContent('s003 · 1 difference')
  expect(rows[1]).toHaveTextContent('no golden')
  expect(rows[2]).toHaveTextContent('4 steps')
  // The status is the name of the mark, so it does not show by colour only.
  expect(within(rows[0]).getByRole('img', { name: 'Failed' })).toBeInTheDocument()
})

// Overview.test.tsx: sayPlainWhenNothingIsOpen
it('shows No run yet. Start a run. without a run', async () => {
  workplace(quiet())
  const todo = await panel(/Needs action/)
  expect(within(todo).getByText('No run yet. Start a run.')).toBeInTheDocument()
  expect(within(todo).queryByText('Nothing to do.')).toBeNull()
  // One text for the state: the Last run panel does not say it again.
  expect(within(await panel('Last run')).queryByText(/No run yet/)).toBeNull()
})

it('without a run and with rows in Needs action, Last run says No run yet', async () => {
  workplace(detail())
  expect(within(await panel('Last run')).getByText('No run yet')).toBeInTheDocument()
  expect(within(await panel(/Needs action/)).queryByText('No run yet. Start a run.')).toBeNull()
})

it('shows Nothing to do. after a passed run', async () => {
  const run = runDetail({}, [runScenarioRow('a'), runScenarioRow('b')])
  workplace(quiet(), [summaryOf(run)], run)
  const todo = await panel(/Needs action/)
  expect(within(todo).getByText('Nothing to do.')).toBeInTheDocument()
  expect(within(todo).queryAllByRole('link')).toHaveLength(0)
  expect((await panel(/Last run/)).querySelector('.verdict b')).toHaveTextContent('Passed')
})

it('shows the ten newest runs and All runs', async () => {
  const runs: RunSummary[] = Array.from({ length: 12 }, (_, i) => ({
    id: `r${12 - i}`, startedAt: longAgo - i * 3_600_000, finishedAt: longAgo - i * 3_600_000 + 1000, status: i === 0 ? 'FAIL' : 'PASS', total: 6, failed: i === 0 ? 2 : 0,
  }))
  runs[1] = { ...runs[1], status: 'ERROR', stopped: true }
  runs[2] = { ...runs[2], status: 'NO_RESULT', total: 0 }
  workplace(quiet(), runs, runDetail({ summary: runs[0] }, [runScenarioRow('a', { status: 'FAIL' })]))
  const list = await panel('Runs')
  const rows = within(within(list).getByRole('navigation', { name: 'Runs' })).getAllByRole('link')
  expect(rows).toHaveLength(10)
  expect(rows[0]).toHaveAttribute('href', '/sessions/s/runs/r12')
  expect(rows[0]).toHaveTextContent('15 Jan 2024 09:30')
  expect(rows[0].querySelector('.mono')).toHaveTextContent('15 Jan 2024 09:30')
  expect(rows[0]).toHaveTextContent('2/6')
  expect(within(rows[0]).getByRole('img', { name: 'Failed' })).toBeInTheDocument()
  expect(rows[1]).toHaveTextContent('Stopped')
  expect(rows[1]).not.toHaveTextContent('/6')
  expect(rows[2]).toHaveTextContent('No result')
  expect(rows[3]).toHaveTextContent('0/6')
  expect(within(list).getByRole('link', { name: 'All runs' })).toHaveAttribute('href', '/sessions/s/runs')
})

// Overview.test.tsx: runCommandHasACopyButton, theCommandStaysBelowWithItsLine
it('the run command is in the fold Run from a terminal', async () => {
  const user = userEvent.setup()
  const writeText = vi.fn().mockResolvedValue(undefined)
  const d = detail()
  workplace(d)
  const list = await panel('Runs')
  const fold = list.querySelector('details') as HTMLDetailsElement
  expect(within(fold).getByText('Run from a terminal')).toBeInTheDocument()
  expect(fold.open).toBe(false)
  expect(fold.querySelector('code')?.textContent).toBe(d.runCommand)
  await user.click(within(fold).getByText('Run from a terminal'))
  expect(fold.open).toBe(true)
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
  await user.click(within(fold).getByRole('button', { name: 'Copy command' }))
  expect(writeText).toHaveBeenCalledWith(d.runCommand)
  // The button `Run all` is in the top bar (spec section 8.3), not in the fold.
  expect(within(fold).queryByRole('button', { name: 'Run all' })).toBeNull()
})

// Overview.test.tsx: aCommandThatAShellCouldChangeIsNotShownAndHasNoCopyButton
it('a command that a shell could change is not shown and has no copy button', async () => {
  workplace(detail({ runCommand: '' }))
  const list = await panel('Runs')
  expect(within(list).getByText('The path of this session has a character that a shell can change. Write the command by hand.')).toBeInTheDocument()
  expect(within(list).queryByRole('button', { name: 'Copy command' })).toBeNull()
  expect(list.querySelector('code')).toBeNull()
})

// Overview.test.tsx: aDamagedSessionWithAReadableListShowsTheCount (the count is gone; the run list and the last run stay)
it('a damaged session shows its error of today', async () => {
  const error = 'suite: scenario file not found: gone.json'
  const run = failedRun()
  workplace(detail({ summary: summary({ state: 'invalid', scenarioCount: 2, error }), run: { canRun: false, reason: 'invalid' } }), [summaryOf(run)], run)
  const last = await panel(/Last run/)
  expect(reasonRow(await panel(/Needs action/))).toBeNull()
  expect(within(last).getByRole('alert')).toHaveTextContent(error)
  expect(within(last).getByRole('link', { name: 'Open settings' })).toHaveAttribute('href', '/sessions/s/settings')
  expect(last.querySelector('.verdict b')).toHaveTextContent('1 failed')
})

// Overview.test.tsx: other damage (%s) shows the alert with the error
it.each([
  "session: unknown field 'extra'",
  'suite: C:\\work\\p2\\suite.json is not valid JSON: EOF',
  'suite: scenario file not found: C:\\work\\p2\\gone.json',
])('other damage (%s) shows the alert with the error', async (error) => {
  workplace(detail({ summary: summary({ state: 'invalid', scenarioCount: 0, error }), withoutGolden: 0, run: { canRun: false, reason: 'invalid' } }))
  const last = await panel('Last run')
  expect(within(last).getByRole('alert')).toHaveTextContent(error)
  expect(document.querySelector('.hint')).toBeNull()
  // Panel 2 explains the state, so panel 1 has no reason row (the server gives `invalid` for each such session).
  expect(reasonRow(await panel(/Needs action/))).toBeNull()
})

// Overview.test.tsx: aDamagedSessionSaysThatScenariosAndNamesAreNotKnown (the server refuses the run list of a damaged session.json)
it('a damaged session whose run list is not readable keeps the page', async () => {
  const error = "session: unknown field 'extra'"
  mockApi({
    [SESSION]: () => json(detail({ summary: summary({ state: 'invalid', scenarioCount: 0, error }), session: undefined, suite: undefined, withoutGolden: 0, names: { unnamed: 0, newCount: 0 }, run: { canRun: false, reason: 'invalid' } })),
    [RUNS]: () => json({ error }, 404),
  })
  open('/sessions/s')
  const last = await panel('Last run')
  expect(within(last).getByRole('alert')).toHaveTextContent(error)
  const list = await panel('Runs')
  expect(within(list).queryByRole('alert')).toBeNull()
  expect(within(list).queryByRole('navigation', { name: 'Runs' })).toBeNull()
  expect(reasonRow(await panel(/Needs action/))).toBeNull()
})

it('a run list that is not readable in a valid session shows the problem in its panel', async () => {
  mockApi({ [SESSION]: () => json(detail()), [RUNS]: () => json({ error: 'runs: folder not readable' }, 500) })
  open('/sessions/s')
  expect(within(await panel('Runs')).getByRole('alert')).toHaveTextContent('runs: folder not readable')
  expect(await panel(/Needs action/)).toBeInTheDocument()
})

it('a failed load of the newest run keeps the page and its run list', async () => {
  const run = failedRun()
  workplace(quiet(), [summaryOf(run)], () => json({ error: 'run: broken' }, 500))
  const list = await panel('Runs')
  expect(within(within(list).getByRole('navigation', { name: 'Runs' })).getAllByRole('link')).toHaveLength(1)
  expect(within(await panel(/Needs action/)).getByText('Nothing to do.')).toBeInTheDocument()
})

// Overview.test.tsx: aSessionWhoseFolderIsMissingShowsTheProblemAndALinkToSettings
it('a session whose folder is missing shows the problem and a link to Settings', async () => {
  mockApi({
    [SESSION]: () => json(detail({ summary: summary({ state: 'missing', scenarioCount: 0, error: 'session: folder not found' }), session: undefined, suite: undefined, run: { canRun: false, reason: 'invalid' } })),
    [RUNS]: () => json({ error: 'session: folder not found' }, 404),
  })
  open('/sessions/s')
  const last = await panel('Last run')
  expect(within(last).getByRole('alert')).toHaveTextContent('session: folder not found')
  expect(within(last).getByRole('link', { name: 'Open settings' })).toHaveAttribute('href', '/sessions/s/settings')
  expect(screen.getAllByRole('alert')).toHaveLength(1)
  const todo = await panel(/Needs action/)
  expect(reasonRow(todo)).toBeNull()
  // The run list was not readable, so the page does not say that the session has no run.
  expect(within(todo).queryByText('No run yet. Start a run.')).toBeNull()
  expect(screen.queryByText('No run yet')).toBeNull()
})

// Overview.test.tsx: aNewEmptySessionShowsAHintWithALinkAndNoAlert, aSessionWithoutScenarioSaysSo
it('a new empty session shows a hint with a link and no alert', async () => {
  workplace(detail({ summary: summary({ state: 'invalid', scenarioCount: 0, noScenario: true, error: "suite: 'scenarios' has no scenario" }), withoutGolden: 0, names: { unnamed: 0, newCount: 0 }, run: { canRun: false, reason: 'invalid' } }))
  const last = await panel('Last run')
  expect(screen.queryByRole('alert')).toBeNull()
  const hint = last.querySelector('.hint') as HTMLElement
  expect(hint).toHaveTextContent('This session has no scenario yet.')
  expect(hint).not.toHaveTextContent("has no scenario'")
  expect(within(hint).getByRole('link', { name: 'Open the Scenarios page' })).toHaveAttribute('href', '/sessions/s/scenarios')
  expect(document.querySelector('.arow--fail, .arow--warn')).toBeNull()
  expect(reasonRow(await panel(/Needs action/))).toBeNull()
  // no scenario: Needs action does not ask for a run (WP-16 browser pass D-9)
  expect(within(await panel(/Needs action/)).queryByText(/No run yet/)).toBeNull()
})

// Overview.test.tsx: anInvalidSessionHasADisabledRunButton (spec 8.2: the reason shows in panel 1 too)
it('an invalid session has a disabled Run and the alert of its error, and no second reason row', async () => {
  workplace(detail({ summary: summary({ state: 'invalid', scenarioCount: 0, error: 'suite: broken' }), run: { canRun: false, reason: 'invalid' } }))
  expect(await within(await screen.findByRole('banner')).findByRole('button', { name: 'Run all' })).toBeDisabled()
  expect(within(await panel('Last run')).getByRole('alert')).toHaveTextContent('suite: broken')
  expect(reasonRow(await panel(/Needs action/))).toBeNull()
})

it('the reason invalid without a state row of panel 2 is the first row of Needs action', async () => {
  workplace(detail({ summary: summary({ error: 'suite: broken' }), run: { canRun: false, reason: 'invalid' } }))
  const todo = await panel(/Needs action/)
  expect(reasonRow(todo)).toHaveTextContent('The session files are not valid.')
  expect(within(todo).queryByText(/Nothing to do|No run yet/)).toBeNull()
})

it('without an agent jar the reason of the disabled Run is the first row of Needs action', async () => {
  workplace(detail({ run: { canRun: false, reason: 'noAgent' } }))
  const todo = await panel(/Needs action/)
  const first = todo.querySelector('.pb > :first-child') as HTMLElement
  expect(first).toHaveTextContent('The server does not know the agent jar. Start ui with --agent <path of smoker-agent.jar>.')
})

// Overview.test.tsx: aRecordingInProgressShowsTheLineAndRunIsNotAvailable
it('a recording in progress shows the line in Needs action and Run is not available', async () => {
  const active = { sessionId: 's', sessionName: 'p2.product', key: 'orders create' }
  workplace(detail({ run: { canRun: false, reason: 'activeRecord', activeRecord: active }, record: { canRecord: false, reason: 'active', activeRecord: active } }))
  const todo = await panel(/Needs action/)
  const first = todo.querySelector('.pb > :first-child') as HTMLElement
  expect(first).toHaveTextContent('A recording is in progress: p2.product › orders create')
  expect(within(first).getByRole('link', { name: 'Open recording' })).toHaveAttribute('href', '/sessions/s/record')
  expect(within(screen.getByRole('banner')).getByRole('button', { name: 'Run all' })).toBeDisabled()
})

// Overview.test.tsx: theLastRunBlockShowsRunningAndStopped
it('a run in progress shows its live rows in Last run and one row in Needs action', async () => {
  const runs = [{ ...runningDetail().summary }]
  liveApi(runningDetail(), { [RUNS]: () => json(runs) })
  open('/sessions/s')
  await waitFor(() => expect(streams).toHaveLength(1))
  streams[0].state(liveState([liveScenario('a', { state: 'done', status: 'PASS', doneSteps: 3 }), liveScenario('b', { state: 'running', doneSteps: 1 })]))
  const last = await panel(/Last run/)
  const rows = await within(last).findAllByRole('link')
  expect(rows.map((r) => r.getAttribute('href'))).toEqual([`/sessions/s/runs/${RUN_ID}/a`, `/sessions/s/runs/${RUN_ID}/b`])
  expect(rows[1]).toHaveTextContent('Running · 1/3')
  expect(last.querySelector('.verdict')).toBeNull()
  const todo = await panel(/Needs action/)
  expect(within(todo).getByText('A run is in progress.')).toBeInTheDocument()
  expect(within(await panel('Runs')).getByRole('link', { name: /Running/ })).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}`)
  // One stream for the session frame: the workplace opens no second one.
  expect(streams).toHaveLength(1)
})

it('the top bar marks Workplace and the tab title names the session', async () => {
  workplace(detail())
  await panel(/Needs action/)
  expect(within(screen.getByRole('navigation', { name: 'Session' })).getByRole('link', { name: 'Workplace' })).toHaveAttribute('aria-current', 'page')
  expect(document.title).toBe('p2.product - s.smoker')
})

it('a stopped run gives no failure rows and the verdict Stopped', async () => {
  const run = runDetail({ summary: { id: RUN_ID, startedAt: longAgo, finishedAt: longAgo + 1000, status: 'ERROR', total: 2, failed: 2, stopped: true } }, [
    runScenarioRow('wait', { status: 'ERROR', error: 'run stopped by the user', firstFailedStep: { id: 's002', differences: 0, logHits: 0 } }),
    runScenarioRow('xtail', { status: 'ERROR', error: 'not run: the run was stopped', notRun: true }),
  ])
  workplace(quiet(), [summaryOf(run)], run)
  const todo = await panel(/Needs action/)
  expect(within(todo).queryAllByRole('link')).toHaveLength(0)
  expect(within(todo).getByText('Nothing to do.')).toBeInTheDocument()
  expect((await panel(/Last run/)).querySelector('.verdict b')).toHaveTextContent('Stopped')
})

it('a run in progress before the first state shows the scenarios of the run without a verdict', async () => {
  const running = runningDetail({ scenarios: [runScenarioRow('a', { steps: 3 })] })
  liveApi(running, { [RUNS]: () => json([running.summary]) })
  open('/sessions/s')
  await waitFor(() => expect(streams).toHaveLength(1))
  const last = await panel(/Last run/)
  const rows = await within(last).findAllByRole('link')
  expect(rows.map((r) => r.getAttribute('href'))).toEqual([`/sessions/s/runs/${RUN_ID}/a`])
  expect(last.querySelector('.verdict')).toBeNull()
  expect(within(await panel(/Needs action/)).getByText('A run is in progress.')).toBeInTheDocument()
})

const withOrigin = (extra: Partial<RunSummary>): RunSummary => ({ ...summaryOf(runDetail()), ...extra })

it('a run shows its origin and its build name', async () => {
  const pipeline = withOrigin({ id: 'r2', origin: 'pipeline 4711, a1b2c3d', build: 'D:\\builds\\p2\\current' })
  const ui = withOrigin({ id: 'r1', startedAt: longAgo - 86_400_000, origin: 'ui' })
  workplace(detail(), [pipeline, ui], runDetail())
  const runs = await panel('Runs')
  const rows = within(within(runs).getByRole('navigation', { name: 'Runs' })).getAllByRole('link')
  expect(rows[0]).toHaveTextContent('pipeline 4711, a1b2c3d · current')
  expect(rows[1]).toHaveTextContent('UI')
  expect(rows[1]).not.toHaveTextContent('current')
})

it('a run without both shows no text for them', async () => {
  workplace(detail(), [summaryOf(runDetail())], runDetail())
  const runs = await panel('Runs')
  expect(runs.querySelector('.r__name small')).toBeNull()
})

it('the wait line shows on the workplace', async () => {
  const waiting = [{ sessionId: 's', sessionName: 'p2.product', origin: 'pipeline 4711, a1b2c3d', since: Date.now(), limitS: 60 }]
  workplace(detail({ run: { canRun: false, reason: 'machine', waiting } }))
  const todo = await panel(/Needs action/)
  expect(within(todo).getByText(/1 run waits for this machine/)).toHaveTextContent('p2.product, pipeline 4711, a1b2c3d (since')
})

it('aSkippedScenarioIsNotInNeedsAction', async () => {
  const run = runDetail({}, [runScenarioRow('table'), runScenarioRow('old', { status: 'SKIPPED', skipReason: 'flaky' })])
  workplace(quiet(), [summaryOf(run)], run)
  const scenarios = await screen.findByRole('navigation', { name: 'Scenarios' })
  const row = within(scenarios).getByRole('link', { name: /old/ })
  expect(row).toHaveTextContent('flaky')
  expect(within(row).getByRole('img', { name: 'Skipped' })).toBeInTheDocument()
  const todo = await panel(/Needs action/)
  expect(todo).not.toHaveTextContent('old')
})

it('after a run of one scenario, Needs action keeps the failures and approves of the newest full run (F-38)', async () => {
  const OLD = '20240115-090000'
  const full = failedRun()
  full.summary = { ...full.summary, id: OLD }
  const only = runDetail({ summary: { id: RUN_ID, startedAt: longAgo + 60_000, finishedAt: longAgo + 70_000, status: 'PASS', total: 1, failed: 0, only: ['table'] } }, [
    runScenarioRow('table', { steps: 4 }),
  ])
  mockApi({ [SESSION]: () => json(quiet()), [RUNS]: () => json([summaryOf(only), summaryOf(full)]), [`${RUNS}/${RUN_ID}`]: () => json(only), [`${RUNS}/${OLD}`]: () => json(full) })
  open('/sessions/s')
  const todo = await panel(/Needs action/)
  const rows = await within(todo).findAllByRole('link')
  expect(rows[0]).toHaveAttribute('href', `/sessions/s/runs/${OLD}/greet/s003`)
  expect(rows[0]).toHaveTextContent('s003 · 1 difference')
  expect(rows[1]).toHaveAttribute('href', `/sessions/s/runs/${OLD}/locale`)
  expect(rows[1]).toHaveTextContent('Approve 2 steps')
  expect(rows).toHaveLength(2)
  expect(todo).not.toHaveTextContent('Nothing to do.')
  const last = await panel(/Last run/)
  expect(within(last).getByText('only table')).toBeInTheDocument()
})

// F-56: the text of the server showed with its prefix (`session: `).
it('an unreadable run list shows the text without the server prefix', async () => {
  mockApi({ [SESSION]: () => json(detail()), [RUNS]: () => json({ error: 'session: the runs folder is not readable' }, 404) })
  open('/sessions/s')
  const runs = await panel('Runs')
  expect(await within(runs).findByRole('alert')).toHaveTextContent(/^the runs folder is not readable$/)
})
