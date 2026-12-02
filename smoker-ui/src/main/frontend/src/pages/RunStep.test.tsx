import { fireEvent, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, longAgo, mockApi, open, RUN_ID, runDetail, runScenarioRow } from '../test-utils.tsx'
import type { RunStep } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const base = `/sessions/s/runs/${RUN_ID}/orders-create/s004`
const changed = 'CHANGED [Orders]/#orders.total .text: expected="total 10" actual="total 9"'

function step(extra: Partial<RunStep>, query = '') {
  const body: RunStep = { id: 's004', name: 'set quantity', status: 'FAIL', durationMs: 5, differences: [], logHits: [], approve: { state: 'none' }, ...extra }
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow('orders-create', { name: 'Orders create' })])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/steps/s004`]: () => json(body),
  })
  const router = open(base + query)
  return { router, fetchMock }
}

const tabs = () => screen.getAllByRole('tab').map((t) => t.textContent)

test('titleIsTheStepNameAndTheActionIsInMonospace', async () => {
  step({ action: 'SET_CELL #orders.table [2, qty] = "5"', differences: [changed] })
  const title = await screen.findByRole('heading', { level: 1, name: /set quantity/ })
  expect(title).toHaveTextContent('set quantity')
  expect(within(title).getByText('Failed')).toBeInTheDocument()
  expect(screen.getByText('SET_CELL #orders.table [2, qty] = "5"')).toHaveClass('mono')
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
  const full = document.querySelector('pre') as HTMLElement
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

test('breadcrumbEndsWithTheStep', async () => {
  step({ differences: [changed] })
  await screen.findByRole('heading', { level: 1, name: /set quantity/ })
  const nav = screen.getByRole('navigation', { name: 'Breadcrumb' })
  expect(within(nav).getAllByRole('link', { name: 'Orders create' })[0]).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/orders-create`)
  expect(within(nav).getByText('s004')).toHaveAttribute('aria-current', 'page')
})

test('aFailedLoadOfTheRunDoesNotHideTheStep', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json({ error: 'run: result.json is not readable' }, 500),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/steps/s004`]: () => json({ id: 's004', name: 'set quantity', status: 'FAIL', durationMs: 5, differences: [changed], logHits: [], approve: { state: 'none' } }),
  })
  open(base)
  await screen.findByRole('heading', { level: 1, name: /set quantity/ })
  expect(screen.getByText('[Orders]/#orders.total')).toBeInTheDocument()
  const nav = screen.getByRole('navigation', { name: 'Breadcrumb' })
  expect(within(nav).getAllByRole('link', { name: RUN_ID })[0]).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}`)
  expect(within(nav).getAllByRole('link', { name: 'orders-create' })[0]).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/orders-create`)
  expect(within(nav).getByText('s004')).toHaveAttribute('aria-current', 'page')
})

test('aFailedLoadOfTheStepShowsTheFailureOnTheStepPage', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow('orders-create')])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/steps/s004`]: () => json({ error: 'step: not found' }, 404),
  })
  open(base)
  expect(await screen.findByRole('alert')).toHaveTextContent('step: not found')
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
  expect(await screen.findByRole('heading', { level: 1, name: /the step/ })).toBeInTheDocument()
  expect(fetchMock.mock.calls.map((c) => c[0])).toContain(`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/${k}/steps/${st}`)
  const nav = screen.getByRole('navigation', { name: 'Breadcrumb' })
  expect(within(nav).getAllByRole('link', { name: key })[0]).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/${k}`)
})

test('aStepWithoutANameHasTheIdAsTitle', async () => {
  step({ name: undefined })
  expect(await screen.findByRole('heading', { level: 1, name: /s004/ })).toBeInTheDocument()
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
})

test('approveSendsTheRequestAndLoadsThePageAgain', async () => {
  const { fetchMock } = step({ approve: { state: 'open', steps: ['s004'] }, differences: [changed] })
  const approveUrl = `/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/approve`
  const answers = fetchMock.getMockImplementation()!
  fetchMock.mockImplementation((url: string, init?: RequestInit) =>
    url === approveUrl && init?.method === 'POST'
      ? Promise.resolve(json({ approved: ['s004'], changed: [], warnings: [] }))
      : answers(url, init),
  )
  await userEvent.click(await screen.findByRole('button', { name: 'Approve this step' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  expect(await screen.findByText('Approved. Run the session again to see the new status.')).toBeInTheDocument()
  const loads = fetchMock.mock.calls.filter((c) => c[0] === `/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/steps/s004`)
  expect(loads.length).toBeGreaterThan(1)
})
