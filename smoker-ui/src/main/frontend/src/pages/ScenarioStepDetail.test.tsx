import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, longAgo, open } from '../test-utils.tsx'
import type { ScenarioDetail, ScenarioStep } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const changed = 'CHANGED [Orders]/#orders.total .text: expected="total 0" actual="total 10"'

/** The session, the list, the scenario with the steps of `steps`, and each step. */
function api(key: string, steps: ScenarioStep[]) {
  const scenario: ScenarioDetail = {
    key, name: 'Orders create', file: 'f', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [], fields: [] },
    steps: steps.map((s) => ({ id: s.id, name: s.name, action: s.action, golden: true, beforeWait: false })),
  }
  const answers: Record<string, () => Response> = {
    '/api/v1/sessions/s': () => json(detail()),
    '/api/v1/sessions/s/scenarios': () => json([{ key, name: 'Orders create', steps: steps.length, golden: true }]),
    [`/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}`]: () => json(scenario),
  }
  for (const s of steps) answers[`/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}/steps/${encodeURIComponent(s.id)}`] = () => json(s)
  const fetchMock = vi.fn((url: string) => Promise.resolve(answers[url] ? answers[url]() : json({ error: `no answer for ${url}` }, 404)))
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

function step(extra: Partial<ScenarioStep>, query = '', key = 'orders-create', stepId = 's004') {
  const body: ScenarioStep = { id: stepId, name: 'set quantity', action: 'SET_TEXT #orders.qty = "5"', changes: [], history: [], ...extra }
  const fetchMock = api(key, [body])
  const router = open(`/sessions/s/scenarios/${encodeURIComponent(key)}/${encodeURIComponent(stepId)}${query}`)
  return { router, fetchMock }
}

const stepCalls = (fetchMock: ReturnType<typeof api>) => fetchMock.mock.calls.filter((c) => String(c[0]).includes('/steps/')).length

// ScenarioStep.test.tsx: theTabsAreGoldenChangesAndHistoryAndTheActionIsMonospace (no tabs: the action, `Changes of <id>`, `History`)
test('theDetailHasTheActionTheChangesAndTheHistoryAndTheActionIsMonospace', async () => {
  step({ changes: [changed] })
  const head = await screen.findByRole('heading', { level: 2, name: 's004 · set quantity' })
  const p3 = head.closest('section') as HTMLElement
  expect(within(p3).getAllByRole('heading', { level: 3 }).map((h) => h.textContent)).toEqual(['Changes of s004', 'History'])
  expect(within(p3).getByText('Action').nextSibling).toHaveTextContent('SET_TEXT #orders.qty = "5"')
  expect(within(p3).getByText('SET_TEXT #orders.qty = "5"')).toHaveClass('mono')
  expect(screen.queryByRole('tab')).toBeNull()
  // The step row of panel 2 is selected.
  expect(within(screen.getByRole('navigation', { name: 'Steps' })).getByRole('link', { name: /s004/ })).toHaveAttribute('aria-current', 'true')
  await waitFor(() => expect(document.title).toBe('Orders create · s004 - s.smoker'))
})

// ScenarioStep.test.tsx: aGoldenChangeShowsTheTwoValuesWithoutTheFailureClass
test('aGoldenChangeShowsTheTwoValuesWithoutTheFailureClass', async () => {
  step({ changes: [changed] })
  expect(await screen.findByText('[Orders]/#orders.total')).toBeInTheDocument()
  expect(screen.getByText('Before')).toBeInTheDocument()
  expect(screen.getByText('After')).toBeInTheDocument()
  expect(screen.getByText('"total 0"')).not.toHaveClass('val--actual')
  expect(screen.getByText('"total 10"')).not.toHaveClass('val--actual')
  expect(screen.getByText('"total 10"')).toHaveClass('mono')
})

// ScenarioStep.test.tsx: aLineThatDoesNotParseShowsAsItIsInMonospace
test('aLineThatDoesNotParseShowsAsItIsInMonospace', async () => {
  step({ changes: ['MISSING [Orders]/#old', 'CHANGED broken actual= actual='] })
  expect(await screen.findByText('MISSING [Orders]/#old')).toHaveClass('mono')
  expect(screen.getByText('CHANGED broken actual= actual=')).toHaveClass('mono')
})

// ScenarioStep.test.tsx: theFirstStepShowsTheFirstGoldenText
test('theFirstStepShowsTheFirstGoldenText', async () => {
  step({ changes: ['first golden: no earlier step to compare'] })
  expect(await screen.findByText('first golden: no earlier step to compare')).toBeInTheDocument()
})

// ScenarioStep.test.tsx: noChangeSaysSo
test('noChangeSaysSo', async () => {
  step({ changes: [] })
  expect(await screen.findByText('The golden of this step is the same as the step before.')).toBeInTheDocument()
})

const history: ScenarioStep['history'] = [
  { runId: '20240116-100000', startedAt: longAgo + 86_400_000, status: 'FAIL' },
  { runId: '20240115-093000', startedAt: longAgo, status: 'PASS' },
  { runId: '20240114-090000', startedAt: longAgo - 86_400_000, status: 'NONE' },
]
const historyRows = () => within(screen.getByRole('navigation', { name: 'History' })).getAllByRole('link')

// ScenarioStep.test.tsx: eachHistoryRowHasTheStatusTheTimeAndALinkToTheStepOfThatRun
test('eachHistoryRowHasTheStatusTheTimeAndALinkToTheStepOfThatRun', async () => {
  step({ history, changes: [changed] })
  await screen.findByRole('navigation', { name: 'History' })
  const rows = historyRows()
  expect(rows).toHaveLength(3)
  expect(rows[0]).toHaveAttribute('href', '/sessions/s/runs/20240116-100000/orders-create/s004')
  expect(rows[0]).toHaveTextContent('16 Jan 2024 09:30')
  expect(within(rows[0]).getByText('Failed')).toBeInTheDocument()
  expect(rows[0].closest('li')).toHaveClass('r--fail')
  expect(within(rows[1]).getByText('Passed')).toBeInTheDocument()
})

// ScenarioStep.test.tsx: aStepThatWasNotInTheRunSaysSoWithoutAFailureTintAndLinksToTheRun
test('aStepThatWasNotInTheRunSaysSoWithoutAFailureTintAndLinksToTheRun', async () => {
  step({ history })
  await screen.findByRole('navigation', { name: 'History' })
  const rows = historyRows()
  expect(within(rows[2]).getByText('Not in this run')).toBeInTheDocument()
  expect(rows[2].closest('li')).not.toHaveClass('r--fail')
  expect(rows[2]).toHaveAttribute('href', '/sessions/s/runs/20240114-090000')
})

// ScenarioStep.test.tsx: noHistoryIsAPlainText
test('noHistoryIsAPlainText', async () => {
  step({ history: [] })
  expect(await screen.findByText('No run has kept this step yet.')).toBeInTheDocument()
})

// ScenarioStep.test.tsx: aTabChangeReplacesTheEntryAndLoadsNothing (no tabs: a query loads nothing and shows both sections)
test('aQueryOfTheOldTabsShowsBothSectionsAndLoadsNothing', async () => {
  const { router, fetchMock } = step({ history, changes: [changed] })
  await screen.findByText('[Orders]/#orders.total')
  const calls = fetchMock.mock.calls.length
  await router.navigate('/sessions/s/scenarios/orders-create/s004?tab=history')
  expect(screen.getByText('[Orders]/#orders.total')).toBeInTheDocument()
  expect(historyRows()).toHaveLength(3)
  expect(fetchMock.mock.calls.length).toBe(calls)
})

// ScenarioStep.test.tsx: anUnknownTabGivesTheDefault
test('anUnknownTabShowsTheDetail', async () => {
  step({ changes: [changed] }, '?tab=nope')
  expect(await screen.findByRole('heading', { level: 3, name: 'Changes of s004' })).toBeInTheDocument()
  expect(screen.getByText('[Orders]/#orders.total')).toBeInTheDocument()
})

// ScenarioStep.test.tsx: theAppBarMarksScenarios
test('theAppBarMarksScenarios', async () => {
  step({ changes: [changed] })
  await screen.findByRole('heading', { level: 2, name: 's004 · set quantity' })
  const nav = screen.getByRole('navigation', { name: 'Session' })
  expect(within(nav).getByRole('link', { name: 'Scenarios' })).toHaveAttribute('aria-current', 'page')
})

// ScenarioStep.test.tsx: aMoveToAnotherStepKeepsNoStateOfTheFirst (a click on another step loads only that step)
test('aMoveToAnotherStepShowsOnlyTheSecondAndLoadsOnlyIt', async () => {
  const user = userEvent.setup()
  const a: ScenarioStep = { id: 's001', name: 'first', action: 'KEY ENTER', changes: [], history }
  const b: ScenarioStep = { id: 's002', name: 'second', action: 'KEY TAB', changes: [changed], history: [] }
  const fetchMock = api('k', [a, b])
  open('/sessions/s/scenarios/k/s001')
  await screen.findByRole('heading', { level: 2, name: 's001 · first' })
  await user.click(within(screen.getByRole('navigation', { name: 'Steps' })).getByRole('link', { name: /s002/ }))
  await screen.findByRole('heading', { level: 2, name: 's002 · second' })
  expect(screen.getByText('[Orders]/#orders.total')).toBeInTheDocument()
  expect(screen.getByText('No run has kept this step yet.')).toBeInTheDocument()
  expect(screen.queryByRole('heading', { name: 's001 · first' })).toBeNull()
  expect(screen.queryByText('KEY ENTER')).toBeNull()
  expect(fetchMock.mock.calls.filter((c) => c[0] === '/api/v1/sessions/s/scenarios/k')).toHaveLength(1)
  expect(fetchMock.mock.calls.filter((c) => c[0] === '/api/v1/sessions/s/scenarios')).toHaveLength(1)
})

// ScenarioStep.test.tsx: aKeyAndAStepWithSpecialCharactersReachTheApiOnce
test('aKeyAndAStepWithSpecialCharactersReachTheApiOnce', async () => {
  step({ id: 's 1', changes: [changed] }, '', 'a b#c%', 's 1')
  expect(await screen.findByRole('heading', { level: 2, name: 's 1 · set quantity' })).toBeInTheDocument()
})

// Review focus 1: a key with a blank and a non-ASCII character and a step id in the address.
test('aKeyWithABlankAndANonAsciiCharacterAndAStepAreSelected', async () => {
  const key = 'orders create ü'
  step({ history: [{ runId: 'r1', startedAt: longAgo, status: 'PASS' }] }, '', key, 's004')
  await screen.findByRole('heading', { level: 2, name: 's004 · set quantity' })
  const row = within(screen.getByRole('navigation', { name: 'Steps' })).getByRole('link', { name: /s004/ })
  expect(row).toHaveAttribute('aria-current', 'true')
  expect(row).toHaveAttribute('href', `/sessions/s/scenarios/${encodeURIComponent(key)}/s004`)
  expect(historyRows()[0]).toHaveAttribute('href', `/sessions/s/runs/r1/${encodeURIComponent(key)}/s004`)
})

// ScenarioStep.test.tsx: aChangeOfTheQueryLoadsNothing
test('aChangeOfTheQueryLoadsNothing', async () => {
  const { router, fetchMock } = step({ changes: [changed] })
  await screen.findByRole('heading', { level: 2, name: 's004 · set quantity' })
  const calls = stepCalls(fetchMock)
  await router.navigate('/sessions/s/scenarios/orders-create/s004?x=1')
  expect(stepCalls(fetchMock)).toBe(calls)
})

// ScenarioStep.test.tsx: theKeyApplicationStartReachesTheApiOnceEncoded
test('theKeyApplicationStartReachesTheApiOnceEncoded', async () => {
  step({ changes: [changed], history: [{ runId: 'r1', startedAt: longAgo, status: 'PASS' }] }, '', '(application start)', 'startup')
  await screen.findByRole('navigation', { name: 'History' })
  expect(historyRows()[0]).toHaveAttribute('href', '/sessions/s/runs/r1/(application%20start)/startup')
})

// ScenarioStep.test.tsx: aHistoryWithANotInThisRunRowHasAWideStatusColumn and ...WithoutANotInThisRunRowKeepsTheNormalColumn
// (the status is the value at the right of the row; it has its own width, so no column can cut it)
test('theStatusOfAHistoryRowIsItsValue', async () => {
  step({ history })
  await screen.findByRole('navigation', { name: 'History' })
  expect(historyRows().map((r) => r.querySelector('.r__value')?.textContent)).toEqual(['Failed', 'Passed', 'Not in this run'])
  expect(historyRows().map((r) => r.querySelector('.r__name')?.textContent)).toEqual(['16 Jan 2024 09:30', '15 Jan 2024 09:30', '14 Jan 2024 09:30'])
})

// ScenarioStep.test.tsx: aStepWithoutANameHasTheIdAsTitle
test('aStepWithoutANameHasTheIdAsTitle', async () => {
  step({ name: undefined })
  expect(await screen.findByRole('heading', { level: 2, name: 's004' })).toBeInTheDocument()
  expect(document.body).not.toHaveTextContent('undefined')
})

// A step that is not in the scenario: panel 3 shows the failure, panels 1 and 2 stay.
test('aMissingStepKeepsPanelsOneAndTwo', async () => {
  api('k', [{ id: 's001', name: 'first', action: 'KEY ENTER', changes: [], history: [] }])
  open('/sessions/s/scenarios/k/s009')
  expect(await screen.findByRole('alert')).toHaveTextContent('no answer for')
  expect(screen.getByRole('heading', { level: 2, name: 'Not found' })).toBeInTheDocument()
  expect(screen.getByRole('navigation', { name: 'Steps' })).toBeInTheDocument()
})

// Below 760 px panel 3 comes first: its head has the link back to panel 2, also for a step that failed to load.
test('theStepDetailHasTheLinkBackToTheSteps', async () => {
  step({ changes: [changed] })
  const head = await screen.findByRole('heading', { level: 2, name: 's004 · set quantity' })
  const link = within(head.closest('section') as HTMLElement).getByRole('link', { name: 'Back to the steps' })
  const target = document.getElementById((link.getAttribute('href') as string).slice(1)) as HTMLElement
  expect(target).toContainElement(screen.getByRole('navigation', { name: 'Steps' }))
  expect(link.compareDocumentPosition(screen.getByRole('heading', { level: 3, name: 'Changes of s004' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

test('aMissingStepHasTheLinkBackToTheSteps', async () => {
  api('k', [{ id: 's001', name: 'first', action: 'KEY ENTER', changes: [], history: [] }])
  open('/sessions/s/scenarios/k/s009')
  const head = await screen.findByRole('heading', { level: 2, name: 'Not found' })
  expect(within(head.closest('section') as HTMLElement).getByRole('link', { name: 'Back to the steps' })).toHaveAttribute('href', '#scenario-steps')
})

// WP-16 browser pass D-9: an unknown step address gives a message in panel 3, not the scenario without a word
test('anUnknownStepAddressSaysNotFound', async () => {
  const fetchMock = api('orders-create', [{ id: 's004', name: 'set quantity', action: 'SET_TEXT #orders.qty = "5"', changes: [], history: [] }])
  fetchMock.mockImplementation((url: string) =>
    Promise.resolve(
      url.endsWith('/steps/s099')
        ? json({ error: 'no step s099 in scenario orders-create' }, 404)
        : url === '/api/v1/sessions/s'
          ? json(detail())
          : url === '/api/v1/sessions/s/scenarios'
            ? json([{ key: 'orders-create', name: 'Orders create', steps: 1, golden: true }])
            : json({ key: 'orders-create', name: 'Orders create', file: 'x.json', steps: [{ id: 's004', name: 'set quantity', action: 'x', golden: true, beforeWait: false }] }),
    ),
  )
  open('/sessions/s/scenarios/orders-create/s099')
  expect(await screen.findByRole('heading', { level: 2, name: 'Not found' })).toBeInTheDocument()
  expect(screen.getByRole('alert')).toHaveTextContent('no step s099 in scenario orders-create')
})
