import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { json, longAgo, mockApi, open, summary } from '../test-utils.tsx'
import type { RunSummary, SessionSummary } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const run = (extra: Partial<RunSummary>): RunSummary => ({
  id: '1', startedAt: longAgo, finishedAt: longAgo + 1000, status: 'PASS', total: 4, failed: 0, ...extra,
})

function home(list: SessionSummary[]) {
  return mockApi({ '/api/v1/sessions': () => json(list) })
}

test('failedSessionsComeFirst', async () => {
  home([
    summary({ id: 'a', name: 'alpha', lastRun: run({ startedAt: longAgo + 5000 }) }),
    summary({ id: 'b', name: 'bravo', lastRun: run({ status: 'FAIL', failed: 1, total: 12, firstFailed: 'orders-create' }) }),
    summary({ id: 'c', name: 'charlie', lastRun: run({ status: 'NO_GOLDEN' }) }),
    summary({ id: 'd', name: 'delta' }),
    summary({ id: 'e', name: 'echo', state: 'missing', scenarioCount: 0 }),
    summary({ id: 'f', name: 'foxtrot', lastRun: run({ status: 'HANG', failed: 1, firstFailed: 'x' }) }),
  ])
  open('/')
  await screen.findByRole('heading', { name: 'Sessions' })
  const names = screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent)
  expect(names).toEqual(['bravo', 'foxtrot', 'charlie', 'alpha', 'delta', 'echo'])
})

test('sameRankSortsByTheNewestRunThenByName', async () => {
  home([
    summary({ id: 'a', name: 'old', lastRun: run({}) }),
    summary({ id: 'c', name: 'zeta', lastRun: run({ startedAt: longAgo + 9000 }) }),
    summary({ id: 'b', name: 'beta', lastRun: run({ startedAt: longAgo + 9000 }) }),
  ])
  open('/')
  await screen.findByRole('heading', { name: 'Sessions' })
  expect(screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent)).toEqual(['beta', 'zeta', 'old'])
})

test('failedCardHasTheFirstFailedScenarioAndTheTime', async () => {
  home([summary({ lastRun: run({ status: 'FAIL', failed: 1, total: 12, firstFailed: 'orders-create' }) })])
  open('/')
  const card = await screen.findByRole('link', { name: /p2\.product/ })
  expect(card).toHaveAttribute('href', '/sessions/s')
  expect(within(card).getByText('Failed')).toBeInTheDocument()
  expect(within(card).getByText('1 of 12 scenarios')).toBeInTheDocument()
  expect(card).toHaveTextContent('orders-create')
  expect(card).toHaveTextContent('15 Jan 2024 09:30')
})

test('aCardOfARunOfSomeScenariosNamesThem', async () => {
  home([summary({ lastRun: run({ total: 1, only: ['orders-create'] }) })])
  open('/')
  const card = await screen.findByRole('link', { name: /p2\.product/ })
  expect(card).toHaveTextContent('only orders-create')
})

test('aPassedCardShowsOnlyTheTime', async () => {
  home([summary({ lastRun: run({}) })])
  open('/')
  const card = await screen.findByRole('link', { name: /p2\.product/ })
  expect(card).toHaveTextContent('4 scenarios')
  expect(card).toHaveTextContent('15 Jan 2024 09:30')
  expect(card).not.toHaveTextContent('orders-create')
})

test('aSessionWithoutARunSaysNoRun', async () => {
  home([summary()])
  open('/')
  const card = await screen.findByRole('link', { name: /p2\.product/ })
  expect(within(card).getByText('No run')).toBeInTheDocument()
  expect(card).toHaveTextContent('12 scenarios')
})

test('aListOfSessionsAndTheNewSessionLink', async () => {
  home([summary({ lastRun: run({ status: 'FAIL', failed: 1 }) })])
  open('/')
  await screen.findByRole('heading', { level: 1, name: 'Sessions' })
  expect(within(screen.getByRole('navigation', { name: 'Sessions' })).getAllByRole('listitem')).toHaveLength(1)
  expect(screen.getByRole('link', { name: 'New session' })).toHaveAttribute('href', '/sessions/new')
})

test('missingFolderShowsThePathAndRemove', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi({
    '/api/v1/sessions': () => json([summary({ state: 'missing', scenarioCount: 0 })]),
    'DELETE /api/v1/sessions/s': () => new Response(null, { status: 204 }),
  })
  open('/')
  const heading = await screen.findByRole('heading', { name: 'p2.product' })
  const card = heading.closest('li') as HTMLElement
  expect(within(card).queryByRole('link')).toBeNull()
  expect(card).toHaveTextContent('C:\\work\\p2')
  await user.click(within(card).getByRole('button', { name: 'Remove from the list' }))
  expect(card).toHaveTextContent('No file is deleted')
  await user.click(within(card).getByRole('button', { name: 'Remove' }))
  expect(fetchMock).toHaveBeenCalledWith('/api/v1/sessions/s', expect.objectContaining({ method: 'DELETE' }))
})

// F-56: a refusal showed the prefix of the server (`session: `).
test('aRefusedRemoveShowsTheTextWithoutTheServerPrefix', async () => {
  const user = userEvent.setup()
  mockApi({
    '/api/v1/sessions': () => json([summary({ state: 'missing', scenarioCount: 0 })]),
    'DELETE /api/v1/sessions/s': () => json({ error: 'session: a run of this session is in progress' }, 409),
  })
  open('/')
  const card = (await screen.findByRole('heading', { name: 'p2.product' })).closest('li') as HTMLElement
  await user.click(within(card).getByRole('button', { name: 'Remove from the list' }))
  await user.click(within(card).getByRole('button', { name: 'Remove' }))
  expect(await within(card).findByRole('alert')).toHaveTextContent(/^a run of this session is in progress$/)
})

test('invalidSessionWithoutScenarioShowsAHint', async () => {
  home([summary({ state: 'invalid', scenarioCount: 0, noScenario: true, error: "suite: 'scenarios' has no scenario" })])
  open('/')
  const card = await screen.findByRole('link', { name: /p2\.product/ })
  expect(card).toHaveTextContent('No scenario yet')
  expect(card).not.toHaveTextContent('has no scenario')
  expect(card).not.toHaveTextContent('not readable')
  expect(screen.getAllByRole('listitem')).toHaveLength(1)
})

test('invalidSessionWithScenariosShowsTheErrorInAnAlertRow', async () => {
  home([summary({ state: 'invalid', scenarioCount: 2, error: 'session: session.json is not readable' })])
  open('/')
  await screen.findByRole('link', { name: /p2\.product/ })
  expect(screen.getByText('session: session.json is not readable')).toBeInTheDocument()
})

test('noSessionShowsTheEmptyState', async () => {
  home([])
  open('/')
  expect(await screen.findByText('No session yet')).toBeInTheDocument()
  const links = screen.getAllByRole('link', { name: 'New session' })
  expect(links).toHaveLength(1)
  expect(links[0]).toHaveAttribute('href', '/sessions/new')
})

test.each([
  ['an unknown field in session.json', 'session: unknown field \'extra\''],
  ['a suite file that is not JSON', 'suite: C:\\work\\p2\\suite.json is not valid JSON: EOF'],
  ['a suite that names a missing file', 'suite: scenario file not found: C:\\work\\p2\\gone.json'],
])('%s shows its error also with no scenario counted', async (_name, error) => {
  home([summary({ state: 'invalid', scenarioCount: 0, error })])
  open('/')
  const card = await screen.findByRole('link', { name: /p2\.product/ })
  expect(screen.getByText(error)).toBeInTheDocument()
  expect(card).not.toHaveTextContent('No scenario yet')
})

test('aSessionListThatCannotBeReadShowsTheErrorText', async () => {
  mockApi({ '/api/v1/sessions': () => json({ error: 'The session list cannot be read: sessions.json (AccessDeniedException)' }, 500) })
  open('/')
  expect(await screen.findByRole('alert')).toHaveTextContent('The session list cannot be read: sessions.json (AccessDeniedException)')
  expect(screen.queryByText('No session yet')).toBeNull()
})

test('aRunInProgressShowsRunning', async () => {
  home([summary({ lastRun: run({ status: 'NO_RESULT', running: true, finishedAt: 0, total: 0 }) })])
  open('/')
  const card = (await screen.findByRole('heading', { name: 'p2.product' })).closest('a') as HTMLElement
  expect(within(card).getByText('Running')).toBeInTheDocument()
  expect(card.closest('li')).not.toHaveClass('r--fail')
})

test('aStoppedRunShowsStoppedAndIsNotAFailure', async () => {
  home([
    summary({ id: 'a', name: 'aaa', lastRun: run({ status: 'PASS' }) }),
    summary({ id: 'b', name: 'bbb', lastRun: run({ status: 'ERROR', stopped: true, total: 5, failed: 2, startedAt: longAgo - 1000 }) }),
  ])
  open('/')
  const card = (await screen.findByRole('heading', { name: 'bbb' })).closest('a') as HTMLElement
  expect(within(card).getByText('Stopped')).toBeInTheDocument()
  expect(within(card).queryByText('Error')).toBeNull()
  expect(card.closest('li')).not.toHaveClass('r--fail')
})
