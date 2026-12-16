import { act, cleanup, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import {
  detail,
  json,
  liveApi,
  liveScenario,
  liveState,
  mockApi,
  open,
  openStrict,
  RUN_ID,
  runDetail,
  runningDetail,
  runningSession,
  runScenarioRow,
  stubEventSource,
  summary,
} from '../test-utils.tsx'
import type { RunDetail } from '../types.ts'

const RUN = `/api/v1/sessions/s/runs/${RUN_ID}`
const SESSION = '/api/v1/sessions/s'
let streams: ReturnType<typeof stubEventSource>

beforeEach(() => {
  streams = stubEventSource()
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  localStorage.clear()
})

function live(first: RunDetail = runningDetail(), extra: Record<string, () => Response> = {}, path = `/sessions/s/runs/${RUN_ID}`) {
  const api = liveApi(first, extra)
  const router = open(path)
  return { ...api, router }
}

const loads = (fetchMock: { mock: { calls: unknown[][] } }, url: string) => fetchMock.mock.calls.filter((c) => c[0] === url).length
const runLoads = (fetchMock: { mock: { calls: unknown[][] } }) => loads(fetchMock, RUN)

async function stream() {
  await waitFor(() => expect(streams).toHaveLength(1))
  return streams[0]
}

/** The row of a scenario in panel 1 of the live workbench. */
/** The link of a scenario row in panel 1: its name is the first text of `.r__name`. */
const rowOf = (key: string) =>
  Array.from(screen.getByRole('navigation', { name: 'Scenarios' }).querySelectorAll<HTMLElement>('a.r__main')).find(
    (a) => a.querySelector('.r__name')?.firstChild?.textContent === key,
  )
async function row(key: string): Promise<HTMLElement> {
  await waitFor(() => expect(rowOf(key)).toBeDefined())
  return rowOf(key) as HTMLElement
}
const liveFacts = () => screen.queryByTestId('runline')

it('opens one stream for a session with an active run and none without one', async () => {
  liveApi()
  open('/sessions/s')
  const es = await stream()
  expect(es.url).toBe(`${RUN}/events`)
  cleanup()

  mockApi({ [SESSION]: () => json(detail()) })
  open('/sessions/s')
  await screen.findByRole('button', { name: 'Run all' })
  expect(streams).toHaveLength(1)
})

it('two components that read the live run give one EventSource', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  expect(await screen.findByRole('link', { name: 'Running… 0/1' })).toBeInTheDocument()
  expect(await row('a')).toBeInTheDocument()
  expect(streams).toHaveLength(1)
})

// RunLive.test.tsx: endClosesTheStreamAndLoadsTheRunAgain
it('closes the stream at end and loads the session and the run again', async () => {
  const { state, fetchMock, router } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  const before = runLoads(fetchMock)
  const sessionBefore = loads(fetchMock, SESSION)
  state.run = runDetail({}, [runScenarioRow('a')])
  es.end()
  expect(es.closed).toBe(true)
  await waitFor(() => expect(router.state.location.pathname).toBe(`/sessions/s/runs/${RUN_ID}/a`))
  expect(await screen.findByRole('heading', { level: 1, name: 'a' })).toBeInTheDocument()
  expect(liveFacts()).toBeNull()
  expect(runLoads(fetchMock)).toBe(before + 1)
  expect(loads(fetchMock, SESSION)).toBe(sessionBefore + 1)
  expect(streams).toHaveLength(1)
  expect(screen.getByRole('button', { name: 'Run all' })).toBeEnabled()
})

// RunLive.test.tsx: aRunThatStaysInProgressAfterEndIsLoadedAgainOnlyAFewTimes
it('gives up after ten loads', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'done', status: 'PASS' })]))
  await screen.findByText('Finishing…')
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  es.end()
  for (let i = 0; i < 40; i++) await act(async () => { await vi.advanceTimersByTimeAsync(1000) })
  const count = runLoads(fetchMock)
  expect(count).toBeLessThanOrEqual(12)
  expect(screen.getAllByRole('alert').some((a) => /did not end/.test(a.textContent ?? ''))).toBe(true)
  for (let i = 0; i < 20; i++) await act(async () => { await vi.advanceTimersByTimeAsync(1000) })
  expect(runLoads(fetchMock)).toBe(count)
  expect(streams).toHaveLength(1)
})

it('afterAnErrorThePageLoadsTheRunOnceAndKeepsTheStreamWhileItRuns', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  const before = runLoads(fetchMock)
  es.error()
  await waitFor(() => expect(runLoads(fetchMock)).toBe(before + 1))
  expect(es.closed).toBe(false)
  expect(await row('a')).toBeInTheDocument()
  expect(screen.queryByText(/no connection/i)).toBeNull()
})

it('afterAnErrorARunThatIsNotInProgressGivesTheNormalPage', async () => {
  const { state, router } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  state.run = runDetail({}, [runScenarioRow('a')])
  es.error()
  await waitFor(() => expect(router.state.location.pathname).toBe(`/sessions/s/runs/${RUN_ID}/a`))
  expect(await screen.findByRole('heading', { level: 1, name: 'a' })).toBeInTheDocument()
  expect(liveFacts()).toBeNull()
  // React runs the cleanup that closes the stream after the new page shows.
  await waitFor(() => expect(es.closed).toBe(true))
})

it('afterAnErrorStatus401GivesTheTokenStateAndClosesTheStream', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  fetchMock.mockImplementation((url: string) =>
    Promise.resolve(url === RUN ? json({ error: 'ui: token needed' }, 401) : json(runningSession())),
  )
  es.error()
  expect(await screen.findByRole('heading', { level: 1, name: 'This page needs the link of the server' })).toBeInTheDocument()
  // React runs the cleanup that closes the stream after the new page shows.
  await waitFor(() => expect(es.closed).toBe(true))
})

it('aServerThatIsGoneKeepsTheLastStateAndShowsNoConnection', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  await screen.findByText('name s001')
  fetchMock.mockImplementation(() => Promise.reject(new TypeError('Failed to fetch')))
  const before = fetchMock.mock.calls.length
  es.error()
  expect(await within(screen.getByRole('main')).findByText(/no connection to the server/i)).toBeInTheDocument()
  expect(await row('a')).toBeInTheDocument()
  expect(es.closed).toBe(false)
  // One load for one error, no loop.
  await new Promise((r) => setTimeout(r, 100))
  expect(fetchMock.mock.calls.length - before).toBe(1)
})

it('aPermanentFailureOfTheStreamShowsThatTheLiveStateIsNotAvailable', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  es.error(true)
  expect(await within(screen.getByRole('main')).findByText(/live state is not available/i)).toHaveTextContent('Reload this page')
  expect(await row('a')).toBeInTheDocument()
})

it('theStreamAddressHasTheToken', async () => {
  localStorage.setItem('smoker.token', 'abc 1')
  live()
  const es = await stream()
  expect(es.url).toBe(`${RUN}/events?token=abc%201`)
})

// RunLive.test.tsx: leavingThePageClosesTheStream. The session frame owns the stream (spec 8.4): another page of the session keeps it.
it('leaving the session closes the stream', async () => {
  const { router } = live(runningDetail(), { '/api/v1/sessions': () => json([]), '/api/v1/sessions/s/runs': () => json([]) })
  const es = await stream()
  await screen.findByText('Starting…')
  await act(() => router.navigate('/sessions/s/runs'))
  expect(es.closed).toBe(false)
  await act(() => router.navigate('/'))
  expect(es.closed).toBe(true)
  expect(streams).toHaveLength(1)
})

it('a change from session A to session B while both have a run in progress keeps one stream for the active run', async () => {
  // final review M-16
  const other = detail({
    summary: summary({ id: 't', name: 'other' }),
    run: { canRun: false, reason: 'active', activeRun: { sessionId: 't', sessionName: 'other', runId: 'r2' } },
  })
  const { router } = live(runningDetail(), {
    '/api/v1/sessions/t': () => json(other),
    '/api/v1/sessions/t/runs': () => json([]),
    '/api/v1/sessions/t/runs/r2': () => json(runningDetail({ summary: { ...runningDetail().summary, id: 'r2' } })),
    '/api/v1/sessions/s/runs': () => json([]),
  }, '/sessions/s')
  const a = await stream()
  expect(a.url).toContain('/sessions/s/runs/')
  await act(() => router.navigate('/sessions/t'))
  await waitFor(() => expect(streams).toHaveLength(2))
  expect(a.closed).toBe(true)
  expect(streams[1].url).toContain('/sessions/t/runs/r2/events')
  expect(streams[1].closed).toBe(false)
  await act(() => router.navigate('/sessions/s'))
  await waitFor(() => expect(streams).toHaveLength(3))
  expect(streams[1].closed).toBe(true)
  expect(streams[2].url).toContain(`/sessions/s/runs/${RUN_ID}/events`)
  expect(streams.filter((es) => !es.closed)).toHaveLength(1)
})

it('aRunThatIsNotInProgressOpensNoStream', async () => {
  live(runDetail({}, [runScenarioRow('a')]))
  await screen.findByRole('heading', { level: 1, name: 'a' })
  expect(streams).toHaveLength(0)
})

const gone = () => Promise.reject(new TypeError('Failed to fetch'))

it('theConnectionSignGoesWhenTheStreamDeliversAgain', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  await screen.findByText('name s001')
  fetchMock.mockImplementation(gone)
  es.error()
  expect(await within(screen.getByRole('main')).findByText(/no connection to the server/i)).toBeInTheDocument()
  es.state(liveState([liveScenario('a', { state: 'running', doneSteps: 1 })]))
  expect(screen.queryByText(/no connection to the server/i)).toBeNull()
})

/** A fetch whose RUN answers wait for the test. */
function slowRun() {
  const waiting: { resolve: (r: Response) => void; reject: (e: unknown) => void }[] = []
  return {
    waiting,
    answer: (url: string) =>
      url === RUN
        ? new Promise<Response>((resolve, reject) => waiting.push({ resolve, reject }))
        : Promise.resolve(json(runningSession())),
  }
}

it('aSlowFailedLoadThatEndsAfterANewerSuccessShowsNoSign', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  await screen.findByText('name s001')
  const slow = slowRun()
  fetchMock.mockImplementation(slow.answer)
  es.error()
  es.error()
  await waitFor(() => expect(slow.waiting).toHaveLength(2))
  await act(async () => slow.waiting[1].resolve(json(runningDetail())))
  await act(async () => slow.waiting[0].reject(new TypeError('Failed to fetch')))
  await new Promise((r) => setTimeout(r, 20))
  expect(screen.queryByText(/no connection to the server/i)).toBeNull()
})

it('aLoadThatStartedBeforeTheLastStateShowsNoSign', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  await screen.findByText('name s001')
  const slow = slowRun()
  fetchMock.mockImplementation(slow.answer)
  es.error()
  await waitFor(() => expect(slow.waiting).toHaveLength(1))
  es.state(liveState([liveScenario('a', { state: 'running', doneSteps: 1 })]))
  await act(async () => slow.waiting[0].reject(new TypeError('Failed to fetch')))
  await new Promise((r) => setTimeout(r, 20))
  expect(screen.queryByText(/no connection to the server/i)).toBeNull()
})

it('loadsAfterEndDoNotOverlap', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'done', status: 'PASS' })]))
  await screen.findByText('Finishing…')
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  const slow = slowRun()
  fetchMock.mockImplementation(slow.answer)
  es.end()
  await act(async () => { await vi.advanceTimersByTimeAsync(5000) })
  expect(slow.waiting).toHaveLength(1)
  await act(async () => slow.waiting[0].resolve(json(runningDetail())))
  await act(async () => { await vi.advanceTimersByTimeAsync(1100) })
  expect(slow.waiting).toHaveLength(2)
})

it('strictModeKeepsOneOpenStreamAndTheUnmountClosesIt', async () => {
  liveApi()
  const { unmount } = openStrict(`/sessions/s/runs/${RUN_ID}`)
  await screen.findByText('Starting…')
  // The stream opens in an effect after the first render: wait for it (a slow Windows runner failed here).
  await waitFor(() => expect(streams.filter((s) => !s.closed)).toHaveLength(1))
  expect(streams.filter((s) => !s.closed)).toHaveLength(1)
  unmount()
  expect(streams.filter((s) => !s.closed)).toHaveLength(0)
})

it('a run in progress that the session data does not name yet still opens its stream', async () => {
  mockApi({ [SESSION]: () => json(detail()), [RUN]: () => json(runningDetail()) })
  open(`/sessions/s/runs/${RUN_ID}`)
  const es = await stream()
  expect(es.url).toBe(`${RUN}/events`)
})

// The sign is also the description of the link `Running…` in the top bar, so a text search looks in `main` only.

// Review finding 2: the stream lives in the frame, so a failed load of the run must not replace the page of the session.
it('a failed load of the run after an error keeps the frame and the page', async () => {
  const { fetchMock } = live(runningDetail(), {}, '/sessions/s')
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByRole('link', { name: 'Running… 0/1' })
  const before = runLoads(fetchMock)
  fetchMock.mockImplementation((url: string) => Promise.resolve(url === RUN ? json({ error: 'run: broken' }, 500) : json(runningSession())))
  es.error()
  await waitFor(() => expect(runLoads(fetchMock)).toBe(before + 1))
  const link = await screen.findByRole('link', { name: 'Running… 0/1' })
  await waitFor(() => expect(link).toHaveAttribute('title', expect.stringMatching(/live state is not available/)))
  expect(screen.getByRole('region', { name: 'Needs action' })).toBeInTheDocument()
  expect(screen.getByRole('banner')).toBeInTheDocument()
  expect(es.closed).toBe(false)
  // The next state ends the sign.
  es.state(liveState([liveScenario('a', { state: 'running', doneSteps: 1 })]))
  expect(link).not.toHaveAttribute('title')
})

it('a failed load of the run on the run page shows the sign in panel 3', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await row('a')
  await screen.findByText('name s001')
  fetchMock.mockImplementation((url: string) => Promise.resolve(url === RUN ? json({ error: 'run: broken' }, 500) : json(runningSession())))
  es.error()
  expect(await screen.findByRole('alert')).toHaveTextContent(/live state is not available/i)
  expect(await row('a')).toBeInTheDocument()
})
