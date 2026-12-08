import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { bodyOf, detail, json, longAgo, mockApi, open, RUN_ID, runDetail, runScenarioRow } from '../test-utils.tsx'
import type { RunStep, ScenarioDetail, ScenarioStep } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const base = `/sessions/s/runs/${RUN_ID}/orders-create/s004`
const stepUrl = `/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/steps/s004`
const historyUrl = '/api/v1/sessions/s/scenarios/orders-create/steps/s004'
const scenarioUrl = '/api/v1/sessions/s/scenarios/orders-create'
const changed = 'CHANGED [Orders]/#orders.total .text: expected="total 10" actual="total 9"'

const run = runDetail({}, [
  runScenarioRow('orders-create', {
    name: 'Orders create',
    status: 'FAIL',
    stepList: [{ id: 's004', name: 'set quantity', status: 'FAIL', durationMs: 5, differences: 1, logHits: 0 }],
  }),
])

function step(extra: Partial<RunStep>, query = '', answers: Record<string, () => Response> = {}) {
  const body: RunStep = { id: 's004', name: 'set quantity', status: 'FAIL', durationMs: 5, differences: [], logHits: [], approve: { state: 'none' }, canIgnore: true, ...extra }
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(run),
    [stepUrl]: () => json(body),
    ...answers,
  })
  const router = open(base + query)
  return { router, fetchMock }
}

const tabs = () => screen.getAllByRole('tab').map((t) => t.textContent)
const head = (name: string | RegExp) => screen.findByRole('heading', { level: 1, name })

test('theHeadHasTheStepIdAndTheCountAndTheFactsHaveTheNameAndTheActionInMonospace', async () => {
  step({ action: 'SET_CELL #orders.table [2, qty] = "5"', differences: [changed] })
  expect(await head('s004 · 1 difference')).toBeInTheDocument()
  const panel = screen.getByRole('tabpanel')
  expect(within(panel).getByText('set quantity')).toBeInTheDocument()
  expect(within(panel).getByText('SET_CELL #orders.table [2, qty] = "5"')).toHaveClass('mono')
})

test('theHeadCountsTheLogHitsOrNamesTheStatus', async () => {
  step({ logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }, { timestamp: longAgo, source: 'stdout', line: 'y' }] })
  expect(await head('s004 · 2 log hits')).toBeInTheDocument()
})

test('theTabLabelsHaveTheCounts', async () => {
  step({ differences: [changed], logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }, { timestamp: longAgo, source: 'stdout', line: 'y' }] })
  await screen.findByRole('tab', { name: /Differences/ })
  expect(tabs()).toEqual(['Differences · 1', 'Log hits · 2', 'Screenshot'])
})

test('threadDumpAndErrorShowOnlyWhenPresent', async () => {
  step({ threadDump: '"main" prio=5', error: 'boom', differences: [changed] })
  await screen.findByRole('tab', { name: /Differences/ })
  expect(tabs()).toEqual(['Differences · 1', 'Log hits · 0', 'Screenshot', 'Thread dump', 'Error'])
})

test('expectedIsNeutralAndActualHasTheFailureClass', async () => {
  step({ differences: [changed] })
  expect(await screen.findByText('[Orders]/#orders.total')).toBeInTheDocument()
  const expected = screen.getByText('"total 10"')
  const actual = screen.getByText('"total 9"')
  expect(expected).not.toHaveClass('val--actual')
  expect(actual).toHaveClass('val--actual')
  expect(expected.parentElement).toHaveTextContent(/^-/)
  expect(actual.parentElement).toHaveTextContent(/^\+/)
  expect(screen.getByText('Expected')).toBeInTheDocument()
  expect(screen.getByText('Actual')).toBeInTheDocument()
  expect(screen.getByText('· text')).toBeInTheDocument()
})

test('linesThatDoNotParseShowAsTheyAre', async () => {
  const lines = ['MISSING [Orders]/#old', 'UNEXPECTED [Orders]/#new', 'WARN odd thing', 'WAIT_FOR #a text ~ "x" (timeout)', 'CHANGED broken actual= actual=']
  step({ differences: lines })
  await screen.findByRole('tab', { name: /Differences/ })
  for (const line of lines) expect(screen.getByText(line)).toHaveClass('mono')
})

test('longValueWraps', async () => {
  const long = '"' + 'x'.repeat(5000) + '"'
  step({ differences: [`CHANGED p .text: expected="a" actual=${long}`], threadDump: 't'.repeat(5000) })
  const actual = await screen.findByText(long)
  expect(actual).toHaveClass('val')
})

test('theFirstTabIsSelectedByDefault', async () => {
  step({ differences: [changed], logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }] })
  expect(await screen.findByRole('tab', { name: /Differences/ })).toHaveAttribute('aria-selected', 'true')
  expect(screen.getByRole('tabpanel')).toHaveTextContent('total 10')
})

test('noDifferencesAndAnErrorSelectsTheError', async () => {
  step({ error: 'boom', logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }] })
  expect(await screen.findByRole('tab', { name: 'Error' })).toHaveAttribute('aria-selected', 'true')
  expect(screen.getByRole('tabpanel')).toHaveTextContent('boom')
})

test('noDifferencesAndLogHitsSelectsTheLogHits', async () => {
  step({ logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }] })
  expect(await screen.findByRole('tab', { name: /Log hits/ })).toHaveAttribute('aria-selected', 'true')
})

test('theQueryOpensATabAndAnUnknownValueGivesTheDefault', async () => {
  step({ differences: [changed], logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }] }, '?tab=log')
  expect(await screen.findByRole('tab', { name: /Log hits/ })).toHaveAttribute('aria-selected', 'true')
})

test('anUnknownTabValueGivesTheDefault', async () => {
  step({ differences: [changed] }, '?tab=nope')
  expect(await screen.findByRole('tab', { name: /Differences/ })).toHaveAttribute('aria-selected', 'true')
})

test('aTabChangeReplacesTheHistoryEntryAndKeepsTheData', async () => {
  const { router, fetchMock } = step({ differences: [changed], logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }] })
  await screen.findByRole('tab', { name: /Differences/ })
  await waitFor(() => expect(fetchMock.mock.calls.map((c) => c[0])).toContain(historyUrl))
  const length = window.history.length
  const calls = fetchMock.mock.calls.length
  await userEvent.click(screen.getByRole('tab', { name: /Log hits/ }))
  expect(router.state.location.search).toBe('?tab=log')
  expect(screen.getByRole('tab', { name: /Log hits/ })).toHaveAttribute('aria-selected', 'true')
  expect(router.state.historyAction).toBe('REPLACE')
  expect(window.history.length).toBe(length)
  expect(fetchMock.mock.calls.length).toBe(calls)
})

const hit = (n: number) => Array.from({ length: n }, (_, i) => `line ${i + 1}`).join('\n')

test('logHitShowsItsFirstLineAndOpens', async () => {
  step({ logHits: [{ timestamp: longAgo, source: 'file:demo.log', text: hit(2000) }] })
  const first = await screen.findByText('line 1')
  expect(first).toBeVisible()
  expect(screen.getByText('file:demo.log')).toBeVisible()
  const full = screen.getByRole('tabpanel').querySelector('pre') as HTMLElement
  expect(full).not.toBeVisible()
  await userEvent.click(first)
  expect(full).toBeVisible()
  expect(full.textContent).toContain('line 2000')
  expect(full).toHaveClass('longtext')
})

test('aHitWithOnlyALineShowsTheLine', async () => {
  step({ logHits: [{ timestamp: longAgo, source: 'stdout', line: 'ERROR it broke' }] })
  expect(await screen.findAllByText('ERROR it broke')).not.toHaveLength(0)
})

test('theThreadDumpIsAFocusableScrollRegion', async () => {
  step({ threadDump: '"main" prio=5', differences: [changed] })
  await userEvent.click(await screen.findByRole('tab', { name: 'Thread dump' }))
  const region = screen.getByRole('region', { name: 'Thread dump' })
  expect(region).toHaveAttribute('tabindex', '0')
  expect(region.tagName).toBe('PRE')
})

test('screenshotIsAnImageInALink', async () => {
  step({ screenshot: '/api/v1/sessions/s/files/a%20b.png', differences: [changed] })
  await userEvent.click(await screen.findByRole('tab', { name: 'Screenshot' }))
  const image = screen.getByRole('img', { name: 'Screenshot of step s004' })
  expect(image).toHaveAttribute('src', '/api/v1/sessions/s/files/a%20b.png')
  expect(image.closest('a')).toHaveAttribute('href', '/api/v1/sessions/s/files/a%20b.png')
})

test('theScreenshotButtonInTheHeadOpensTheTab', async () => {
  const { router } = step({ screenshot: '/api/v1/sessions/s/files/a.png', differences: [changed] })
  await head('s004 · 1 difference')
  await userEvent.click(screen.getByRole('button', { name: 'Screenshot' }))
  expect(router.state.location.search).toBe('?tab=screenshot')
  expect(screen.getByRole('img', { name: 'Screenshot of step s004' })).toBeInTheDocument()
})

test('aStepWithoutAScreenshotHasNoScreenshotButton', async () => {
  step({ differences: [changed] })
  await head('s004 · 1 difference')
  expect(screen.queryByRole('button', { name: 'Screenshot' })).toBeNull()
})

test('theScreenshotAddressHasTheToken', async () => {
  localStorage.setItem('smoker.token', 'abc')
  try {
    step({ screenshot: '/api/v1/sessions/s/files/a.png', differences: [changed] })
    await userEvent.click(await screen.findByRole('tab', { name: 'Screenshot' }))
    const image = screen.getByRole('img', { name: 'Screenshot of step s004' })
    expect(image).toHaveAttribute('src', '/api/v1/sessions/s/files/a.png?token=abc')
    expect(image.closest('a')).toHaveAttribute('href', '/api/v1/sessions/s/files/a.png?token=abc')
  } finally {
    localStorage.clear()
  }
})

test('aFailedImageSaysSo', async () => {
  step({ screenshot: '/x.png', differences: [changed] })
  await userEvent.click(await screen.findByRole('tab', { name: 'Screenshot' }))
  fireEvent.error(screen.getByRole('img'))
  expect(screen.getByText('The screenshot could not be loaded.')).toBeInTheDocument()
  expect(screen.queryByRole('img')).toBeNull()
})

test('noScreenshotSaysSo', async () => {
  step({ differences: [changed] })
  await userEvent.click(await screen.findByRole('tab', { name: 'Screenshot' }))
  expect(screen.getByText('This step has no screenshot.')).toBeInTheDocument()
})

test('theAppBarMarksRuns', async () => {
  step({ differences: [changed] })
  await head('s004 · 1 difference')
  const nav = screen.getByRole('navigation', { name: 'Session' })
  expect(within(nav).getByRole('link', { name: 'Runs' })).toHaveAttribute('aria-current', 'page')
})

test('aFailedLoadOfTheRunDoesNotHideTheStep', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json({ error: 'run: result.json is not readable' }, 500),
    [stepUrl]: () => json({ id: 's004', name: 'set quantity', status: 'FAIL', durationMs: 5, differences: [changed], logHits: [], approve: { state: 'none' } }),
  })
  open(base)
  await head('s004 · 1 difference')
  expect(screen.getByText('[Orders]/#orders.total')).toBeInTheDocument()
  expect(within(screen.getByRole('navigation', { name: 'Session' })).getByRole('link', { name: 'Runs' })).toHaveAttribute('aria-current', 'page')
})

test('aFailedLoadOfTheStepShowsTheFailureInPanel3AndKeepsTheOtherPanels', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(run),
    [stepUrl]: () => json({ error: 'no step s004 in scenario orders-create' }, 404),
  })
  open(base)
  expect(await screen.findByRole('alert')).toHaveTextContent('no step s004 in scenario orders-create')
  expect(screen.getByRole('heading', { level: 1, name: 'Not found' })).toBeInTheDocument()
  expect(screen.getByRole('navigation', { name: 'Scenarios' })).toBeInTheDocument()
  expect(screen.getByRole('navigation', { name: 'Steps' })).toBeInTheDocument()
})

test.each([['a b#c%', 's 1'], ['(application start)', 's001']])('the key %s and the step %s reach the API once encoded', async (key, stepId) => {
  const k = encodeURIComponent(key)
  const st = encodeURIComponent(stepId)
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow(key)])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/${k}/steps/${st}`]: () => json({ id: stepId, name: 'the step', status: 'FAIL', durationMs: 1, differences: [changed], logHits: [], approve: { state: 'none' } }),
  })
  open(`/sessions/s/runs/${RUN_ID}/${k}/${st}`)
  expect(await head(`${stepId} · 1 difference`)).toBeInTheDocument()
  const calls = fetchMock.mock.calls.map((c) => c[0])
  expect(calls).toContain(`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/${k}/steps/${st}`)
  await waitFor(() => expect(fetchMock.mock.calls.map((c) => c[0])).toContain(`/api/v1/sessions/s/scenarios/${k}/steps/${st}`))
})

test('aStepWithoutANameHasTheIdAndTheStatusInTheHead', async () => {
  step({ name: undefined })
  expect(await head('s004 · Failed')).toBeInTheDocument()
  expect(document.body).not.toHaveTextContent('undefined')
})

const newGolden = ['first golden: 12 components in 1 windows', 'CHANGED [Orders]/#orders.total .text: expected="" actual="total 9"']

test('aStepWithoutAGoldenHasTheTabNewGoldenFirst', async () => {
  step({ status: 'NO_GOLDEN', newState: newGolden, approve: { state: 'open', steps: ['s004'] } })
  expect(await screen.findByRole('tab', { name: 'New golden · 2' })).toHaveAttribute('aria-selected', 'true')
  expect(tabs()).toEqual(['New golden · 2', 'Differences · 0', 'Log hits · 0', 'Screenshot'])
  expect(screen.getByText('Before')).toBeInTheDocument()
  expect(screen.getByText('"total 9"')).not.toHaveClass('val--actual')
})

test('aStepWithoutAGoldenAndAFailStatusHasTheTabToo', async () => {
  step({ status: 'FAIL', newState: newGolden, logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }], approve: { state: 'open', steps: ['s004'] } })
  expect(await screen.findByRole('tab', { name: 'New golden · 2' })).toBeInTheDocument()
  expect(tabs()[0]).toBe('New golden · 2')
})

test('aNeededStepHasTheButtonAndAfterAClickTheQuestion', async () => {
  step({ approve: { state: 'open', steps: ['s004'] }, differences: [changed] })
  await userEvent.click(await screen.findByRole('button', { name: 'Approve this step' }))
  expect(screen.getByRole('group', { name: 'Make this state the golden of s004?' })).toBeInTheDocument()
})

test('aLogHitWithAnEqualGoldenSaysThatAnApproveDoesNotRepair', async () => {
  step({ approve: { state: 'none' }, logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }] })
  expect(await screen.findByText('An approve does not repair this step: the log has a hit.')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Approve/ })).toBeNull()
})

test('aLogHitWithTheStateDoneSaysThatAnApproveDoesNotRepair', async () => {
  step({ approve: { state: 'done' }, logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }] })
  expect(await screen.findByText('An approve does not repair this step: the log has a hit.')).toBeInTheDocument()
  expect(screen.queryByText(/Approved/)).toBeNull()
  expect(screen.queryByRole('button', { name: /Approve/ })).toBeNull()
})

test('aWaitTimeoutSaysSo', async () => {
  step({ approve: { state: 'none' }, waitTimeout: true, differences: ['WAIT_FOR #a text ~ "x" (timeout)'] })
  expect(await screen.findByText('An approve does not repair this step: the wait condition did not become true.')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Approve/ })).toBeNull()
})

test('aNeededStepWithALogHitSaysThatTheHitStays', async () => {
  step({ approve: { state: 'open', steps: ['s004'] }, differences: [changed], logHits: [{ timestamp: longAgo, source: 'stdout', line: 'x' }] })
  expect(await screen.findByText('The log hit stays after an approve.')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Approve this step' })).toBeInTheDocument()
  // the step approve is the primary action of panel 3
  expect(screen.getByRole('button', { name: 'Approve this step' })).toHaveClass('btn--primary')
})

test('approveSendsTheRequestAndLoadsThePageAgain', async () => {
  const { fetchMock } = step({ approve: { state: 'open', steps: ['s004'] }, differences: [changed] }, '', {
    [`POST /api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/approve`]: () => json({ approved: ['s004'], changed: [], warnings: [] }),
  })
  await userEvent.click(await screen.findByRole('button', { name: 'Approve this step' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  expect(await screen.findByText('Approved. Run the session again to see the new status.')).toBeInTheDocument()
  await waitFor(() => expect(fetchMock.mock.calls.filter((c) => c[0] === stepUrl).length).toBeGreaterThan(1))
})

test('theStepApproveIsAtTheBottomOfPanel3AloneBelowTheHistory', async () => {
  const history: ScenarioStep = { id: 's004', action: 'CLICK #a', changes: [], history: [{ runId: RUN_ID, startedAt: longAgo, status: 'FAIL' }] }
  step({ approve: { state: 'open', steps: ['s004'] }, differences: [changed] }, '', { [historyUrl]: () => json(history) })
  const button = await screen.findByRole('button', { name: 'Approve this step' })
  const strip = await screen.findByRole('link', { name: /^Run .*: Failed$/ })
  expect(strip.compareDocumentPosition(button) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(button.closest('.write')).not.toBeNull()
})

test('shows the history strip of the step with a link for each run', async () => {
  const history: ScenarioStep = {
    id: 's004', action: 'CLICK #a', changes: [],
    history: [
      { runId: '20240116-100000', startedAt: longAgo + 86_400_000, status: 'PASS' },
      { runId: '20240115-093000', startedAt: longAgo, status: 'FAIL' },
      { runId: '20240114-080000', startedAt: longAgo - 86_400_000, status: 'NONE' },
    ],
  }
  step({ differences: [changed] }, '', { [historyUrl]: () => json(history) })
  // Panel 3 has the h1, so the history heading is an h2 (no skipped level, audit 2026-12-06).
  const strip = (await screen.findByRole('heading', { level: 2, name: 'History' })).parentElement as HTMLElement
  const links = within(strip).getAllByRole('link')
  expect(links.map((l) => l.getAttribute('href'))).toEqual([
    '/sessions/s/runs/20240114-080000',
    `/sessions/s/runs/20240115-093000/orders-create/s004`,
    `/sessions/s/runs/20240116-100000/orders-create/s004`,
  ])
  expect(links[1]).toHaveAccessibleName(/: Failed$/)
})

test('a failed history request shows no error', async () => {
  const { fetchMock } = step({ differences: [changed] }, '', { [historyUrl]: () => json({ error: 'scenario: no scenario orders-create' }, 404) })
  await head('s004 · 1 difference')
  await waitFor(() => expect(fetchMock.mock.calls.map((c) => c[0])).toContain(historyUrl))
  expect(screen.queryByRole('alert')).toBeNull()
  expect(screen.queryByText('History')).toBeNull()
})

const scenario = (undo?: ScenarioDetail['undo']): ScenarioDetail => ({
  key: 'orders-create', name: 'Orders create', file: 'orders-create.json', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1,
  ignore: { paths: [], attributes: [], valuePatterns: [], fields: [] }, steps: [], ...(undo ? { undo } : {}),
})

test('after an approve the undo line shows below the control', async () => {
  const undo = { what: 'approve' as const, text: 'approve of orders-create s004', at: longAgo, can: true }
  const { fetchMock } = step({ approve: { state: 'done' }, differences: [changed] }, '', {
    [scenarioUrl]: () => json(scenario(undo)),
    'POST /api/v1/sessions/s/scenarios/orders-create/undo': () => json(scenario()),
  })
  const done = await screen.findByText('Approved. Run the session again to see the new status.')
  const line = await screen.findByText(/^Last change in the UI: approve of orders-create s004/)
  expect(done.compareDocumentPosition(line) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  await userEvent.click(screen.getByRole('button', { name: 'Undo' }))
  await userEvent.click(screen.getByRole('button', { name: 'Take back' }))
  await waitFor(() => expect(fetchMock.mock.calls.filter((c) => c[0] === stepUrl).length).toBeGreaterThan(1))
  expect(fetchMock.mock.calls.some((c) => c[0] === '/api/v1/sessions/s/scenarios/orders-create/undo' && c[1]?.method === 'POST')).toBe(true)
})

test('a new load of the same step keeps the undo question open and does not read the scenario again', async () => {
  // I-3 of the WP-14 final review: while the machine is busy the session layout loads all data again each 4 s.
  const undo = { what: 'approve' as const, text: 'approve of orders-create s004', at: longAgo, can: true }
  const { router, fetchMock } = step({ approve: { state: 'done' }, differences: [changed] }, '', {
    [scenarioUrl]: () => json(scenario(undo)),
  })
  await userEvent.click(await screen.findByRole('button', { name: 'Undo' }))
  const confirm = screen.getByRole('button', { name: 'Take back' })
  const stepReads = () => fetchMock.mock.calls.filter((c) => c[0] === stepUrl).length
  const before = stepReads()
  await router.revalidate()
  await waitFor(() => expect(stepReads()).toBeGreaterThan(before))
  await waitFor(() => expect(router.state.revalidation).toBe('idle'))
  await new Promise((r) => setTimeout(r, 50))
  expect(screen.getByRole('button', { name: 'Take back' })).toBe(confirm)
  expect(fetchMock.mock.calls.filter((c) => c[0] === scenarioUrl).length).toBe(1)
})

test('an undo of another kind or a failed scenario request shows no undo line', async () => {
  const { fetchMock } = step({ approve: { state: 'done' }, differences: [changed] }, '', {
    [scenarioUrl]: () => json(scenario({ what: 'edit', text: 'edit of orders-create', at: longAgo, can: true })),
  })
  await screen.findByText('Approved. Run the session again to see the new status.')
  await waitFor(() => expect(fetchMock.mock.calls.map((c) => c[0])).toContain(scenarioUrl))
  expect(screen.queryByText(/Last change in the UI/)).toBeNull()
})

test('a step that is not done does not load the scenario', async () => {
  const { fetchMock } = step({ approve: { state: 'open', steps: ['s004'] }, differences: [changed] })
  await screen.findByRole('button', { name: 'Approve this step' })
  await waitFor(() => expect(fetchMock.mock.calls.map((c) => c[0])).toContain(historyUrl))
  expect(fetchMock.mock.calls.map((c) => c[0])).not.toContain(scenarioUrl)
})

test('a refusal shows without the server prefix', async () => {
  step({ approve: { state: 'refused', reason: 'approve: a newer run of this scenario exists' }, differences: [changed] })
  expect(await screen.findByText('a newer run of this scenario exists')).toBeInTheDocument()
  expect(screen.queryByText(/approve:/)).toBeNull()
})

test('approveThenUndoBringsTheApproveBackInPanel2AndPanel3', async () => {
  // I-1 of the final review: a server that gives `done` after the approve and `open` after the undo.
  let golden = false
  const undo = { what: 'approve' as const, text: 'approve of orders-create s004', at: longAgo, can: true }
  const runNow = () =>
    runDetail({}, [
      runScenarioRow('orders-create', {
        name: 'Orders create', status: 'FAIL', approve: golden ? { state: 'done' } : { state: 'open', steps: ['s004'] },
        stepList: [{ id: 's004', name: 'set quantity', status: 'FAIL', durationMs: 5, differences: 1, logHits: 0 }],
      }),
    ])
  step({ differences: [changed] }, '', {
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runNow()),
    [stepUrl]: () => json({ id: 's004', name: 'set quantity', status: 'FAIL', durationMs: 5, differences: [changed], logHits: [], approve: golden ? { state: 'done' } : { state: 'open', steps: ['s004'] } }),
    [scenarioUrl]: () => json(scenario(golden ? undo : undefined)),
    [`POST /api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/approve`]: () => {
      golden = true
      return json({ approved: ['s004'], changed: [], warnings: [] })
    },
    'POST /api/v1/sessions/s/scenarios/orders-create/undo': () => {
      golden = false
      return json(scenario())
    },
  })
  await userEvent.click(await screen.findByRole('button', { name: 'Approve this step' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Undo' }))
  await userEvent.click(screen.getByRole('button', { name: 'Take back' }))
  expect(await screen.findByRole('button', { name: 'Approve this step' })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Approve 1 step' })).toBeInTheDocument()
  expect(screen.queryByText(/^Approved/)).toBeNull()
})

// F-35 (R-79): `Ignore this attribute` beside a CHANGED difference.
const ignoreUrl = `/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/ignore`
const ignoreKey = `POST ${ignoreUrl}`
const modelField = 'CHANGED [Settings]/#@SettingsDialog.modelField .text: expected="a" actual="b"'
const ignored = { added: true, path: '^\\[Settings\\]/#@SettingsDialog\\.modelField$', attribute: 'text' }
const ignoreButtons = () => screen.queryAllByRole('button', { name: 'Ignore this attribute' })

test('onlyAChangedLineThatParsesHasTheIgnoreButton', async () => {
  step({ differences: [modelField, 'MISSING [Orders]/#old', 'UNEXPECTED [Orders]/#new', 'CHANGED broken actual= actual='] })
  await screen.findByText('MISSING [Orders]/#old')
  expect(ignoreButtons()).toHaveLength(1)
  expect(ignoreButtons()[0]).toHaveClass('btn--plain')
})

// Audit 2026-12-08: two buttons with one name; the description names the difference of each button.
test('eachIgnoreButtonIsDescribedByItsDifference', async () => {
  const total = 'CHANGED [Settings]/#@SettingsDialog.total .enabled: expected=true actual=false'
  step({ differences: [modelField, total] })
  await screen.findByText('[Settings]/#@SettingsDialog.total')
  const [first, second] = ignoreButtons()
  expect(first).toHaveAccessibleDescription('[Settings]/#@SettingsDialog.modelField · text')
  expect(second).toHaveAccessibleDescription('[Settings]/#@SettingsDialog.total · enabled')
})

test('aRefusedApproveWithCanIgnoreShowsTheIgnoreButton', async () => {
  // The server state after the own write: the file is newer than the run, so the approve is refused, but an ignore can write.
  step({ differences: [changed], approve: { state: 'refused', reason: 'approve: the scenario changed after this run. Run the session again.' }, canIgnore: true })
  await screen.findByText('[Orders]/#orders.total')
  expect(ignoreButtons()).toHaveLength(1)
})

test('canIgnoreFalseHasNoIgnoreButton', async () => {
  step({ differences: [changed], approve: { state: 'refused', reason: 'approve: a newer run exists' }, canIgnore: false })
  await screen.findByText('[Orders]/#orders.total')
  expect(ignoreButtons()).toHaveLength(0)
})

test('theSecondTextShowsOnlyInTheQuestion', async () => {
  step({ differences: [modelField, 'CHANGED [Orders]/#orders.total .text: expected="1" actual="2"'] })
  await screen.findByText('[Orders]/#orders.total')
  const writes = 'Writes the ignore rule to the scenario file. You can take it back.'
  expect(screen.queryAllByText(writes)).toHaveLength(0)
  await userEvent.click(ignoreButtons()[0])
  expect(within(screen.getByRole('group', { name: 'Ignore text of #@SettingsDialog.modelField in all steps of this scenario?' })).getByText(writes)).toBeInTheDocument()
  expect(screen.getAllByText(writes)).toHaveLength(1)
})

test('aClickAsksWithTheComponentNameAndCancelSendsNothing', async () => {
  const { fetchMock } = step({ differences: [modelField] })
  const button = await screen.findByRole('button', { name: 'Ignore this attribute' })
  await userEvent.click(button)
  const question = 'Ignore text of #@SettingsDialog.modelField in all steps of this scenario?'
  expect(screen.getByRole('group', { name: question })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Cancel' })).toHaveFocus()
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByRole('group', { name: question })).toBeNull()
  expect(screen.getByRole('button', { name: 'Ignore this attribute' })).toHaveFocus()
  expect(fetchMock.mock.calls.some((c) => c[1]?.method === 'POST')).toBe(false)
})

test('ignoreSendsThePathAndTheAttributeShowsTheTextAndTheUndoLine', async () => {
  const undo = { what: 'ignore' as const, text: 'ignored text of #@SettingsDialog.modelField', at: longAgo, can: true }
  let loaded = false
  const { fetchMock } = step({ differences: [modelField] }, '', {
    [ignoreKey]: () => {
      loaded = true
      return json(ignored)
    },
    [scenarioUrl]: () => json(scenario(loaded ? undo : undefined)),
    'POST /api/v1/sessions/s/scenarios/orders-create/undo': () => json(scenario()),
  })
  await userEvent.click(await screen.findByRole('button', { name: 'Ignore this attribute' }))
  await userEvent.click(screen.getByRole('button', { name: 'Ignore' }))
  expect(await screen.findByText('Ignored. The next run does not compare it. You can take it back.')).toBeInTheDocument()
  expect(bodyOf(fetchMock, 'POST', ignoreUrl)).toEqual({ path: '[Settings]/#@SettingsDialog.modelField', attribute: 'text' })
  expect(ignoreButtons()).toHaveLength(0)
  expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('s004 · 1 difference')
  const line = await screen.findByText(/^Last change in the UI: ignored text of #@SettingsDialog.modelField/)
  // P-2 (F-35 Windows check): the line sits in a section of panel 3 with its padding, not at the border of the panel.
  expect(line.closest('.write')).not.toBeNull()
  await userEvent.click(screen.getByRole('button', { name: 'Undo' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Take back' }))
  await waitFor(() => expect(fetchMock.mock.calls.some((c) => c[0] === '/api/v1/sessions/s/scenarios/orders-create/undo' && c[1]?.method === 'POST')).toBe(true))
})

test('anAlreadyThereRuleShowsTheSameText', async () => {
  step({ differences: [modelField] }, '', { [ignoreKey]: () => json({ ...ignored, added: false }), [scenarioUrl]: () => json(scenario()) })
  await userEvent.click(await screen.findByRole('button', { name: 'Ignore this attribute' }))
  await userEvent.click(screen.getByRole('button', { name: 'Ignore' }))
  expect(await screen.findByText('Ignored. The next run does not compare it. You can take it back.')).toBeInTheDocument()
})

test('theItemsLineSendsTheAttributeAsItIs', async () => {
  const { fetchMock } = step({ differences: ['CHANGED [Orders]/#orders.list .items[3]: expected="a" actual="b"'] }, '', { [ignoreKey]: () => json({ ...ignored, attribute: 'items' }), [scenarioUrl]: () => json(scenario()) })
  await userEvent.click(await screen.findByRole('button', { name: 'Ignore this attribute' }))
  expect(screen.getByRole('group', { name: 'Ignore items[3] of #orders.list in all steps of this scenario?' })).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Ignore' }))
  await screen.findByText(/^Ignored\./)
  expect(bodyOf(fetchMock, 'POST', ignoreUrl)).toEqual({ path: '[Orders]/#orders.list', attribute: 'items[3]' })
})

test('aRefusalShowsTheServerTextWithoutItsPrefixAtTheRow', async () => {
  step({ differences: [modelField] }, '', { [ignoreKey]: () => json({ error: 'ignore: the scenario changed after this run' }, 409) })
  await userEvent.click(await screen.findByRole('button', { name: 'Ignore this attribute' }))
  await userEvent.click(screen.getByRole('button', { name: 'Ignore' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('the scenario changed after this run')
  expect(screen.queryByText(/ignore: /)).toBeNull()
  expect(screen.queryByText(/^Ignored\./)).toBeNull()
})

test('aTakeBackOfTheIgnoreBringsTheButtonBackAndRemovesTheSuccessText', async () => {
  const undo = { what: 'ignore' as const, text: 'ignored text of #@SettingsDialog.modelField', at: longAgo, can: true }
  let loaded = false
  let written = false
  // The server: after the ignore and after its undo the file is newer than the run, so the approve is refused; canIgnore stays true.
  const refusedStep: RunStep = {
    id: 's004', name: 'set quantity', status: 'FAIL', durationMs: 5, differences: [modelField], logHits: [],
    approve: { state: 'refused', reason: 'approve: the scenario changed after this run. Run the session again.' }, canIgnore: true,
  }
  step({ differences: [modelField] }, '', {
    [ignoreKey]: () => {
      loaded = true
      written = true
      return json(ignored)
    },
    [scenarioUrl]: () => json(scenario(loaded ? undo : undefined)),
    'POST /api/v1/sessions/s/scenarios/orders-create/undo': () => {
      loaded = false
      return json(scenario())
    },
    [stepUrl]: () => json(written ? refusedStep : { ...refusedStep, approve: { state: 'none' } }),
  })
  await userEvent.click(await screen.findByRole('button', { name: 'Ignore this attribute' }))
  await userEvent.click(screen.getByRole('button', { name: 'Ignore' }))
  await screen.findByText(/^Ignored\./)
  await userEvent.click(await screen.findByRole('button', { name: 'Undo' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Take back' }))
  expect(await screen.findByRole('button', { name: 'Ignore this attribute' })).toBeInTheDocument()
  expect(screen.queryByText(/^Ignored\./)).toBeNull()
  expect(screen.queryByText(/^Last change in the UI/)).toBeNull()
})
