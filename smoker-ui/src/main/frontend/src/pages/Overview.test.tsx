import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, longAgo, mockApi, open, summary } from '../test-utils.tsx'
import type { SessionDetail } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

function overview(d: SessionDetail) {
  mockApi({ '/api/v1/sessions/s': () => json(d) })
  open('/sessions/s')
}

const failedRun = { id: '20240115-093000', startedAt: longAgo, finishedAt: longAgo + 1000, status: 'FAIL' as const, total: 12, failed: 1, firstFailed: 'orders-create' }

test('threeBlocksWithOneFactAndOneLinkEach', async () => {
  overview(detail({ summary: summary({ lastRun: failedRun }) }))
  await screen.findByRole('heading', { name: 'Overview' })
  const blocks = Array.from(document.querySelectorAll<HTMLElement>('section.block'))
  expect(blocks.map((b) => within(b).getByRole('heading').textContent)).toEqual(['Last run', 'Scenarios', 'Names'])
  for (const b of blocks) expect(within(b).getAllByRole('link')).toHaveLength(1)
  expect(blocks[0]).toHaveTextContent('1 of 12 scenarios failed')
  expect(blocks[0]).toHaveTextContent('15 Jan 2024 09:30')
  expect(within(blocks[0]).getByRole('link')).toHaveAttribute('href', '/sessions/s/runs/20240115-093000')
  expect(blocks[1]).toHaveTextContent('12 scenarios, 3 without a golden')
  expect(within(blocks[1]).getByRole('link')).toHaveAttribute('href', '/sessions/s/scenarios')
  expect(blocks[2]).toHaveTextContent('5 without a name, 2 new since the baseline')
  expect(within(blocks[2]).getByRole('link')).toHaveAttribute('href', '/sessions/s/names')
})

test('sayPlainWhenNothingIsOpen', async () => {
  overview(detail({ withoutGolden: 0, names: { unnamed: 0, newCount: 0 } }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('No run yet')).toBeInTheDocument()
  expect(screen.getByText('12 scenarios. Each has a golden.')).toBeInTheDocument()
  expect(screen.getByText('No component without a name found.')).toBeInTheDocument()
  expect(screen.queryByText(/Each component has a name/)).toBeNull()
})

test('aSessionWithoutScenarioSaysSo', async () => {
  overview(detail({ summary: summary({ scenarioCount: 0 }), withoutGolden: 0 }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('No scenario yet')).toBeInTheDocument()
})

test('runCommandHasACopyButton', async () => {
  const user = userEvent.setup()
  const writeText = vi.fn().mockResolvedValue(undefined)
  const d = detail()
  overview(d)
  await screen.findByRole('heading', { name: 'Overview' })
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
  expect(document.querySelector('code')?.textContent).toBe(d.runCommand)
  await user.click(screen.getByRole('button', { name: 'Copy command' }))
  expect(writeText).toHaveBeenCalledWith(d.runCommand)
})

test('aSessionWhoseFolderIsMissingShowsTheProblemAndALinkToSettings', async () => {
  overview(detail({ summary: summary({ state: 'missing', scenarioCount: 0, error: 'session: folder not found' }), session: undefined, suite: undefined }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByRole('alert')).toHaveTextContent('session: folder not found')
  expect(screen.getByRole('link', { name: 'Open settings' })).toBeInTheDocument()
})

const noScenario = () =>
  detail({ summary: summary({ state: 'invalid', scenarioCount: 0, noScenario: true, error: "suite: 'scenarios' has no scenario" }), withoutGolden: 0, names: { unnamed: 0, newCount: 0 } })

test('aNewEmptySessionShowsAHintWithALinkAndNoAlert', async () => {
  overview(noScenario())
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.queryByRole('alert')).toBeNull()
  const hint = document.querySelector('.hint')
  expect(hint).toHaveTextContent('This session has no scenario yet.')
  expect(hint).not.toHaveTextContent('has no scenario\'')
  expect(within(hint as HTMLElement).getByRole('link', { name: 'Open the Scenarios page' })).toHaveAttribute('href', '/sessions/s/scenarios')
  expect(document.querySelector('.alert, .tint-warn, .alert--fail')).toBeNull()
})

test.each([
  'session: unknown field \'extra\'',
  'suite: C:\\work\\p2\\suite.json is not valid JSON: EOF',
  'suite: scenario file not found: C:\\work\\p2\\gone.json',
])('other damage (%s) shows the alert with the error', async (error) => {
  overview(detail({ summary: summary({ state: 'invalid', scenarioCount: 0, error }), withoutGolden: 0 }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByRole('alert')).toHaveTextContent(error)
  expect(document.querySelector('.hint')).toBeNull()
})

test('aDamagedSessionSaysThatScenariosAndNamesAreNotKnown', async () => {
  const error = "session: unknown field 'extra'"
  overview(detail({ summary: summary({ state: 'invalid', scenarioCount: 0, error, lastRun: failedRun }), session: undefined, suite: undefined, withoutGolden: 0, names: { unnamed: 0, newCount: 0 } }))
  await screen.findByRole('heading', { name: 'Overview' })
  const blocks = Array.from(document.querySelectorAll<HTMLElement>('section.block'))
  expect(blocks[0]).toHaveTextContent('1 of 12 scenarios failed')
  expect(blocks[1]).toHaveTextContent('Not known: the session files are damaged.')
  expect(blocks[2]).toHaveTextContent('Not known: the session files are damaged.')
  expect(screen.queryByText('No scenario yet')).toBeNull()
  expect(screen.queryByText('No component without a name found.')).toBeNull()
})

test('aDamagedSessionWithAReadableListShowsTheCount', async () => {
  overview(detail({ summary: summary({ state: 'invalid', scenarioCount: 2, error: 'suite: scenario file not found: gone.json' }), withoutGolden: 0 }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('2 scenarios. Each has a golden.')).toBeInTheDocument()
  expect(screen.queryByText(/Not known/)).toBeNull()
})

test('aCommandThatAShellCouldChangeIsNotShownAndHasNoCopyButton', async () => {
  overview(detail({ runCommand: '' }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('The path of this session has a character that a shell can change. Write the command by hand.')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Copy command' })).toBeNull()
  expect(document.querySelector('code')).toBeNull()
})

const canRun = { canRun: true }

test('theRunButtonStartsARunAndOpensItsPage', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail({ run: canRun })),
    'POST /api/v1/sessions/s/runs': () => json({ id: '20240115-093000' }, 201),
    '/api/v1/sessions/s/runs/20240115-093000': () => json({ error: 'stop here' }, 500),
  })
  const router = open('/sessions/s')
  await user.click(await screen.findByRole('button', { name: 'Run' }))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/runs/20240115-093000'))
  const posts = fetchMock.mock.calls.filter((c) => c[1]?.method === 'POST')
  expect(posts).toHaveLength(1)
  expect(JSON.parse(String(posts[0][1]?.body))).toEqual({})
})

test('theButtonDoesNotActWhileTheRequestIsOpen', async () => {
  let release: (r: Response) => void = () => {}
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail({ run: canRun })),
    'POST /api/v1/sessions/s/runs': () => new Promise<Response>((resolve) => (release = resolve)) as unknown as Response,
    '/api/v1/sessions/s/runs/r1': () => json({ error: 'x' }, 500),
  })
  const router = open('/sessions/s')
  const button = await screen.findByRole('button', { name: 'Run' })
  button.click()
  button.click()
  expect(fetchMock.mock.calls.filter((c) => c[1]?.method === 'POST')).toHaveLength(1)
  release(json({ id: 'r1' }, 201))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/runs/r1'))
  expect(fetchMock.mock.calls.filter((c) => c[1]?.method === 'POST')).toHaveLength(1)
})

test('aRefusedStartShowsTheTextOfTheServerAndTheButtonWorksAgain', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail({ run: canRun })),
    'POST /api/v1/sessions/s/runs': () => json({ error: 'run: a run is in progress' }, 409),
  })
  const router = open('/sessions/s')
  await user.click(await screen.findByRole('button', { name: 'Run' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('run: a run is in progress')
  expect(router.state.location.pathname).toBe('/sessions/s')
  const button = screen.getByRole('button', { name: 'Run' })
  expect(button).toBeEnabled()
  await user.click(button)
  await vi.waitFor(() => expect(fetchMock.mock.calls.filter((c) => c[1]?.method === 'POST')).toHaveLength(2))
})

test('aRunOfThisSessionShowsTheLinkAndNoButton', async () => {
  overview(detail({ run: { canRun: false, reason: 'active', activeRun: { sessionId: 's', sessionName: 'p2.product', runId: 'r9' } } }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('A run is in progress.')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Open run' })).toHaveAttribute('href', '/sessions/s/runs/r9')
  expect(screen.queryByRole('button', { name: 'Run' })).toBeNull()
})

test('aRunOfAnotherSessionNamesIt', async () => {
  overview(detail({ run: { canRun: false, reason: 'active', activeRun: { sessionId: 'p1', sessionName: 'p1', runId: 'r7' } } }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('A run of p1 is in progress.')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Open run' })).toHaveAttribute('href', '/sessions/p1/runs/r7')
  expect(screen.queryByRole('button', { name: 'Run' })).toBeNull()
})

test('withoutAnAgentJarTheHintShows', async () => {
  overview(detail({ run: { canRun: false, reason: 'noAgent' } }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('The server does not know the agent jar. Start ui with --agent <path of smoker-agent.jar>.')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Run' })).toBeNull()
})

test('anInvalidSessionHasNoButton', async () => {
  overview(detail({ summary: summary({ state: 'invalid', scenarioCount: 0, error: 'suite: broken' }), run: { canRun: false, reason: 'invalid' } }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.queryByRole('button', { name: 'Run' })).toBeNull()
  expect(screen.getByRole('alert')).toHaveTextContent('suite: broken')
})

test('theCommandStaysBelowWithItsLine', async () => {
  const d = detail({ run: canRun })
  overview(d)
  await screen.findByRole('heading', { name: 'Overview' })
  const section = screen.getByRole('region', { name: 'Run this session' })
  expect(within(section).getByText('or in a terminal:')).toBeInTheDocument()
  expect(section.querySelector('code')?.textContent).toBe(d.runCommand)
  const button = within(section).getByRole('button', { name: 'Run' })
  expect(button.compareDocumentPosition(section.querySelector('code') as Element) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

test('theLastRunBlockShowsRunningAndStopped', async () => {
  overview(detail({ summary: summary({ lastRun: { ...failedRun, status: 'NO_RESULT', running: true, finishedAt: 0, total: 0, failed: 0 } }) }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('Running')).toBeInTheDocument()
})

test('aRecordingInProgressShowsTheLineAndRunIsNotAvailable', async () => {
  overview(detail({
    run: { canRun: false, reason: 'activeRecord', activeRecord: { sessionId: 's', sessionName: 'p2.product', key: 'orders create' } },
    record: { canRecord: false, reason: 'active', activeRecord: { sessionId: 's', sessionName: 'p2.product', key: 'orders create' } },
  }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('A recording is in progress: p2.product › orders create')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Open recording' })).toHaveAttribute('href', '/sessions/s/record')
  expect(screen.queryByRole('button', { name: 'Run' })).toBeNull()
})
