import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, longAgo, mockApi, open } from '../test-utils.tsx'
import type { ScenarioStep } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const changed = 'CHANGED [Orders]/#orders.total .text: expected="total 0" actual="total 10"'

function step(extra: Partial<ScenarioStep>, query = '', key = 'orders-create', stepId = 's004') {
  const body: ScenarioStep = { id: stepId, name: 'set quantity', action: 'SET_TEXT #orders.qty = "5"', changes: [], history: [], ...extra }
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}/steps/${encodeURIComponent(stepId)}`]: () => json(body),
  })
  const router = open(`/sessions/s/scenarios/${encodeURIComponent(key)}/${encodeURIComponent(stepId)}${query}`)
  return { router, fetchMock }
}

test('theTabsAreGoldenChangesAndHistoryAndTheActionIsMonospace', async () => {
  step({ changes: [changed] })
  await screen.findByRole('heading', { level: 1, name: 'set quantity' })
  expect(screen.getAllByRole('tab').map((t) => t.textContent)).toEqual(['Golden changes', 'History'])
  expect(screen.getByRole('tab', { name: 'Golden changes' })).toHaveAttribute('aria-selected', 'true')
  expect(screen.getByText('SET_TEXT #orders.qty = "5"')).toHaveClass('mono')
  expect(screen.getAllByRole('tabpanel')).toHaveLength(1)
})

test('aGoldenChangeShowsTheTwoValuesWithoutTheFailureClass', async () => {
  step({ changes: [changed] })
  expect(await screen.findByText('[Orders]/#orders.total')).toBeInTheDocument()
  expect(screen.getByText('Before')).toBeInTheDocument()
  expect(screen.getByText('After')).toBeInTheDocument()
  expect(screen.getByText('"total 0"')).not.toHaveClass('val--actual')
  expect(screen.getByText('"total 10"')).not.toHaveClass('val--actual')
  expect(screen.getByText('"total 10"')).toHaveClass('mono')
})

test('aLineThatDoesNotParseShowsAsItIsInMonospace', async () => {
  step({ changes: ['MISSING [Orders]/#old', 'CHANGED broken actual= actual='] })
  expect(await screen.findByText('MISSING [Orders]/#old')).toHaveClass('mono')
  expect(screen.getByText('CHANGED broken actual= actual=')).toHaveClass('mono')
})

test('theFirstStepShowsTheFirstGoldenText', async () => {
  step({ changes: ['first golden: no earlier step to compare'] })
  expect(await screen.findByText('first golden: no earlier step to compare')).toBeInTheDocument()
})

test('noChangeSaysSo', async () => {
  step({ changes: [] })
  expect(await screen.findByText('The golden of this step is the same as the step before.')).toBeInTheDocument()
})

const history: ScenarioStep['history'] = [
  { runId: '20240116-100000', startedAt: longAgo + 86_400_000, status: 'FAIL' },
  { runId: '20240115-093000', startedAt: longAgo, status: 'PASS' },
  { runId: '20240114-090000', startedAt: longAgo - 86_400_000, status: 'NONE' },
]

test('eachHistoryRowHasTheStatusTheTimeAndALinkToTheStepOfThatRun', async () => {
  step({ history, changes: [changed] }, '?tab=history')
  const rows = await screen.findAllByRole('link', { name: /Jan 2024/ })
  expect(rows).toHaveLength(3)
  expect(rows[0]).toHaveAttribute('href', '/sessions/s/runs/20240116-100000/orders-create/s004')
  expect(rows[0]).toHaveTextContent('16 Jan 2024 09:30')
  expect(within(rows[0]).getByText('Failed')).toBeInTheDocument()
  expect(rows[0]).toHaveClass('row--fail')
  expect(within(rows[1]).getByText('Passed')).toBeInTheDocument()
})

test('aStepThatWasNotInTheRunSaysSoWithoutAFailureTintAndLinksToTheRun', async () => {
  step({ history }, '?tab=history')
  const rows = await screen.findAllByRole('link', { name: /Jan 2024/ })
  expect(within(rows[2]).getByText('Not in this run')).toBeInTheDocument()
  expect(rows[2]).not.toHaveClass('row--fail')
  expect(rows[2]).toHaveAttribute('href', '/sessions/s/runs/20240114-090000')
})

test('noHistoryIsAPlainText', async () => {
  step({ history: [] }, '?tab=history')
  expect(await screen.findByText('No run has kept this step yet.')).toBeInTheDocument()
})

test('aTabChangeReplacesTheEntryAndLoadsNothing', async () => {
  const { router, fetchMock } = step({ history, changes: [changed] })
  await screen.findByRole('tab', { name: 'History' })
  const calls = fetchMock.mock.calls.length
  await userEvent.click(screen.getByRole('tab', { name: 'History' }))
  expect(router.state.location.search).toBe('?tab=history')
  expect(router.state.historyAction).toBe('REPLACE')
  expect(fetchMock.mock.calls.length).toBe(calls)
})

test('anUnknownTabGivesTheDefault', async () => {
  step({ changes: [changed] }, '?tab=nope')
  expect(await screen.findByRole('tab', { name: 'Golden changes' })).toHaveAttribute('aria-selected', 'true')
})

test('breadcrumbHasTheScenarioAndTheStepAndThereAreNoSessionTabs', async () => {
  step({ changes: [changed] })
  await screen.findByRole('heading', { level: 1, name: 'set quantity' })
  const nav = screen.getByRole('navigation', { name: 'Breadcrumb' })
  expect(within(nav).getAllByRole('link', { name: 'orders-create' })[0]).toHaveAttribute('href', '/sessions/s/scenarios/orders-create')
  expect(within(nav).getByText('s004')).toHaveAttribute('aria-current', 'page')
  expect(screen.queryByRole('navigation', { name: 'p2.product' })).toBeNull()
})

test('aMoveToAnotherStepKeepsNoStateOfTheFirst', async () => {
  const a: ScenarioStep = { id: 's001', name: 'first', action: 'KEY ENTER', changes: [], history }
  const b: ScenarioStep = { id: 's002', name: 'second', action: 'KEY TAB', changes: [changed], history }
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    '/api/v1/sessions/s/scenarios/k/steps/s001': () => json(a),
    '/api/v1/sessions/s/scenarios/k/steps/s002': () => json(b),
  })
  const router = open('/sessions/s/scenarios/k/s001?tab=history')
  await screen.findByRole('heading', { level: 1, name: 'first' })
  await router.navigate('/sessions/s/scenarios/k/s002')
  await screen.findByRole('heading', { level: 1, name: 'second' })
  expect(screen.getByRole('tab', { name: 'Golden changes' })).toHaveAttribute('aria-selected', 'true')
})

test('aKeyAndAStepWithSpecialCharactersReachTheApiOnce', async () => {
  step({ id: 's 1', changes: [changed] }, '', 'a b#c%', 's 1')
  expect(await screen.findByRole('heading', { level: 1, name: 'set quantity' })).toBeInTheDocument()
})

test('aChangeOfTheQueryLoadsNothing', async () => {
  const { router, fetchMock } = step({ changes: [changed] })
  await screen.findByRole('heading', { level: 1, name: 'set quantity' })
  const calls = fetchMock.mock.calls.filter((c) => String(c[0]).includes('/steps/')).length
  await router.navigate('/sessions/s/scenarios/orders-create/s004?x=1')
  expect(fetchMock.mock.calls.filter((c) => String(c[0]).includes('/steps/')).length).toBe(calls)
})

test('theKeyApplicationStartReachesTheApiOnceEncoded', async () => {
  step({ changes: [changed], history: [{ runId: 'r1', startedAt: longAgo, status: 'PASS' }] }, '?tab=history', '(application start)', 'startup')
  const row = await screen.findByRole('link', { name: /Jan 2024/ })
  expect(row).toHaveAttribute('href', '/sessions/s/runs/r1/(application%20start)/startup')
})

test('aHistoryWithANotInThisRunRowHasAWideStatusColumn', async () => {
  // "Not in this run" is wider than the 96 px status column and would run into the time.
  step({ history }, '?tab=history')
  await screen.findAllByRole('link', { name: /Jan 2024/ })
  expect(document.querySelector('ul.rows')).toHaveClass('rows--wide')
})

test('aHistoryWithoutANotInThisRunRowKeepsTheNormalColumn', async () => {
  step({ history: history.slice(0, 2) }, '?tab=history')
  await screen.findAllByRole('link', { name: /Jan 2024/ })
  expect(document.querySelector('ul.rows')).not.toHaveClass('rows--wide')
})

test('aStepWithoutANameHasTheIdAsTitle', async () => {
  step({ name: undefined })
  expect(await screen.findByRole('heading', { level: 1, name: 's004' })).toBeInTheDocument()
  expect(document.body).not.toHaveTextContent('undefined')
})
