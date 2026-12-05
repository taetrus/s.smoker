import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import {
  detail,
  json,
  liveScenario,
  liveState,
  mockApi,
  open,
  openStrict,
  RUN_ID,
  runDetail,
  runningDetail,
  runScenarioRow,
  stubEventSource,
  longAgo,
} from '../test-utils.tsx'
import type { RunDetail } from '../types.ts'

const RUN = `/api/v1/sessions/s/runs/${RUN_ID}`
let streams: ReturnType<typeof stubEventSource>

beforeEach(() => {
  streams = stubEventSource()
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  localStorage.clear()
})

/** The run answer can change during a test: the test sets `current`. */
function live(first: RunDetail = runningDetail(), extra: Record<string, () => Response> = {}) {
  const state = { run: first }
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [RUN]: () => json(state.run),
    ...extra,
  })
  const router = open(`/sessions/s/runs/${RUN_ID}`)
  return { state, fetchMock, router }
}

const runLoads = (fetchMock: ReturnType<typeof mockApi>) => fetchMock.mock.calls.filter((c) => c[0] === RUN).length

async function stream() {
  await waitFor(() => expect(streams).toHaveLength(1))
  return streams[0]
}

test('theRowsFollowTheState', async () => {
  live()
  const es = await stream()
  es.state(
    liveState([
      liveScenario('login', { state: 'done', status: 'PASS', doneSteps: 3 }),
      liveScenario('orders-create', { state: 'done', status: 'FAIL', steps: 9, doneSteps: 9, firstFailedStep: 's004' }),
      liveScenario('orders-edit', { state: 'running', steps: 6, doneSteps: 1, currentStep: { id: 's002', name: 'CLICK Save' } }),
      liveScenario('orders-delete', { steps: 4 }),
    ]),
  )
  const login = await screen.findByRole('link', { name: /login/ })
  expect(login).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/login`)
  expect(login).toHaveTextContent('Passed')
  expect(screen.getByRole('link', { name: /orders-create/ })).toHaveTextContent('s004 failed')
  expect(screen.getAllByRole('link', { name: /orders/ })).toHaveLength(1)
  const edit = screen.getByText('orders-edit').closest('li') as HTMLElement
  expect(edit).toHaveTextContent('step 2 of 6: CLICK Save')
  expect(edit).toHaveTextContent('Running')
  expect(within(edit).queryByRole('link')).toBeNull()
  const wait = screen.getByText('orders-delete').closest('li') as HTMLElement
  expect(wait).toHaveTextContent('4 steps')
  expect(wait).toHaveTextContent('Waiting')
  expect(within(wait).queryByRole('link')).toBeNull()
})

test('theRowsShowAnEmptyStepNameTheStartupAndAnUnknownKey', async () => {
  live()
  const es = await stream()
  es.state(
    liveState([
      liveScenario('a', { state: 'running', steps: 5, doneSteps: 0, currentStep: { id: 'startup', name: 'application start' } }),
      liveScenario('b', { state: 'running', steps: 5, doneSteps: 2, currentStep: { id: 's003', name: '' } }),
      liveScenario('new-one', { name: '' }),
    ]),
  )
  const a = (await screen.findByText('a')).closest('li') as HTMLElement
  expect(a).toHaveTextContent('application start')
  expect(a).not.toHaveTextContent('step 1 of 5')
  expect(screen.getByText('b').closest('li')).toHaveTextContent('step 3 of 5')
  expect(screen.getByText('b').closest('li')).not.toHaveTextContent('undefined')
  expect(screen.getByText('new-one')).toBeInTheDocument()
})

test('theLineShowsStartingRunningStoppingAndFinishing', async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(longAgo + 42_000)
  live()
  const es = await stream()
  const line = () => screen.getByTestId('runline')
  expect(line()).toHaveTextContent('Starting…')

  es.state(liveState([]))
  expect(line()).toHaveTextContent('Starting…')

  const scenarios = (n: number) =>
    Array.from({ length: 20 }, (_, i) =>
      liveScenario(`s${i}`, { state: i < n ? 'done' : i === n ? 'running' : 'waiting', status: i < n ? 'PASS' : undefined }),
    )
  es.state(liveState(scenarios(2)))
  expect(line()).toHaveTextContent('Running · scenario 3 of 20 · 0:42')

  act(() => void vi.advanceTimersByTime(1000))
  expect(line()).toHaveTextContent('Running · scenario 3 of 20 · 0:43')

  es.state(liveState(scenarios(2), { stopRequested: true }))
  expect(line()).toHaveTextContent('Stopping… The application closes after the step in work.')

  es.state(liveState([liveScenario('a', { state: 'done', status: 'PASS' })]))
  expect(line()).toHaveTextContent('Finishing…')
})

test('theClockNeverShowsANegativeTime', async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(longAgo - 5000)
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  expect(screen.getByTestId('runline')).toHaveTextContent('Running · scenario 1 of 1 · 0:00')
})

test('theLineIsAPoliteLiveRegionAndTheClockIsOutsideOfIt', async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(longAgo + 42_000)
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  const region = screen.getByRole('status')
  expect(region).toHaveAttribute('aria-live', 'polite')
  expect(region).toHaveTextContent('Running · scenario 1 of 1')
  expect(region).not.toHaveTextContent('0:42')
  expect(screen.getByTestId('runline')).toHaveTextContent('0:42')
  // The rows are not a live region.
  expect(screen.getByText('a').closest('[aria-live]')).toBeNull()
})

test('attemptTwoShowsAgainInANewJvm', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('b', { attempt: 2, state: 'running', currentStep: { id: 's001', name: 'x' } }), liveScenario('c')]))
  expect((await screen.findByText('b')).closest('li')).toHaveTextContent('again in a new JVM')
  expect(screen.getByText('c').closest('li')).not.toHaveTextContent('new JVM')
})

test('stopAsksInPlace', async () => {
  const user = userEvent.setup()
  const { fetchMock } = live(undefined, { [`POST ${RUN}/stop`]: () => json({}, 202) })
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await user.click(await screen.findByRole('button', { name: 'Stop run' }))
  const group = screen.getByRole('group', { name: 'Stop this run?' })
  expect(group).toHaveTextContent('Stop this run?')
  expect(screen.queryByRole('button', { name: 'Stop run' })).toBeNull()
  expect(within(group).getByRole('button', { name: 'Stop' })).toHaveFocus()

  await user.click(within(group).getByRole('button', { name: 'Continue' }))
  expect(screen.getByRole('button', { name: 'Stop run' })).toHaveFocus()
  expect(fetchMock.mock.calls.some((c) => c[1]?.method === 'POST')).toBe(false)

  await user.click(screen.getByRole('button', { name: 'Stop run' }))
  await user.click(screen.getByRole('button', { name: 'Stop' }))
  expect(fetchMock.mock.calls.filter((c) => c[0] === `${RUN}/stop` && c[1]?.method === 'POST')).toHaveLength(1)
  expect(screen.queryByRole('button', { name: /^Stop/ })).toBeNull()
  expect(screen.getByTestId('runline')).toHaveTextContent('Stopping…')
})

test('noStopButtonWhenTheStopWasRequestedBeforeTheLoad', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })], { stopRequested: true }))
  await screen.findByText(/Stopping…/)
  expect(screen.queryByRole('button', { name: 'Stop run' })).toBeNull()
})

test('aRefusedStopShowsTheServerTextAndKeepsThePage', async () => {
  const user = userEvent.setup()
  live(undefined, { [`POST ${RUN}/stop`]: () => json({ error: 'The run has ended.' }, 409) })
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await user.click(await screen.findByRole('button', { name: 'Stop run' }))
  await user.click(screen.getByRole('button', { name: 'Stop' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('The run has ended.')
  expect(screen.getByRole('button', { name: 'Stop run' })).toBeInTheDocument()
  expect(screen.getByText('a')).toBeInTheDocument()
})

test('endClosesTheStreamAndLoadsTheRunAgain', async () => {
  const { state, fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByText('a')
  const before = runLoads(fetchMock)
  state.run = runDetail({}, [runScenarioRow('a')])
  es.end()
  expect(es.closed).toBe(true)
  expect(await screen.findByRole('heading', { level: 1, name: 'a' })).toBeInTheDocument()
  expect(runLoads(fetchMock)).toBe(before + 1)
  expect(streams).toHaveLength(1)
})

test('aRunThatStaysInProgressAfterEndIsLoadedAgainOnlyAFewTimes', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'done', status: 'PASS' })]))
  await screen.findByText('Finishing…')
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  es.end()
  for (let i = 0; i < 40; i++) await act(async () => { await vi.advanceTimersByTimeAsync(1000) })
  const loads = runLoads(fetchMock)
  expect(loads).toBeLessThanOrEqual(12)
  expect(screen.getByText(/did not end/)).toBeInTheDocument()
  for (let i = 0; i < 20; i++) await act(async () => { await vi.advanceTimersByTimeAsync(1000) })
  expect(runLoads(fetchMock)).toBe(loads)
  expect(streams).toHaveLength(1)
})

test('afterAnErrorThePageLoadsTheRunOnceAndKeepsTheStreamWhileItRuns', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByText('a')
  const before = runLoads(fetchMock)
  es.error()
  await waitFor(() => expect(runLoads(fetchMock)).toBe(before + 1))
  expect(es.closed).toBe(false)
  expect(screen.getByText('a')).toBeInTheDocument()
  expect(screen.queryByText(/no connection/i)).toBeNull()
})

test('afterAnErrorARunThatIsNotInProgressGivesTheNormalPage', async () => {
  const { state } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByText('a')
  state.run = runDetail({}, [runScenarioRow('a')])
  es.error()
  expect(await screen.findByRole('heading', { level: 1, name: 'a' })).toBeInTheDocument()
  // React runs the cleanup that closes the stream after the new page shows.
  await waitFor(() => expect(es.closed).toBe(true))
})

test('afterAnErrorStatus401GivesTheTokenStateAndClosesTheStream', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByText('a')
  fetchMock.mockImplementation((url: string) =>
    Promise.resolve(url === RUN ? json({ error: 'ui: token needed' }, 401) : json(detail())),
  )
  es.error()
  expect(await screen.findByRole('heading', { level: 1, name: 'This page needs the link of the server' })).toBeInTheDocument()
  // React runs the cleanup that closes the stream after the new page shows.
  await waitFor(() => expect(es.closed).toBe(true))
})

test('aServerThatIsGoneKeepsTheLastStateAndShowsNoConnection', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByText('a')
  fetchMock.mockImplementation(() => Promise.reject(new TypeError('Failed to fetch')))
  const before = fetchMock.mock.calls.length
  es.error()
  expect(await screen.findByText(/no connection to the server/i)).toBeInTheDocument()
  expect(screen.getByText('a')).toBeInTheDocument()
  expect(es.closed).toBe(false)
  // One load for one error, no loop.
  await new Promise((r) => setTimeout(r, 100))
  expect(fetchMock.mock.calls.length - before).toBe(1)
})

test('aPermanentFailureOfTheStreamShowsThatTheLiveStateIsNotAvailable', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByText('a')
  es.error(true)
  expect(await screen.findByText(/live state is not available/i)).toHaveTextContent('Reload this page')
  expect(screen.getByText('a')).toBeInTheDocument()
})

test('theStreamAddressHasTheToken', async () => {
  localStorage.setItem('smoker.token', 'abc 1')
  live()
  const es = await stream()
  expect(es.url).toBe(`${RUN}/events?token=abc%201`)
})

test('leavingThePageClosesTheStream', async () => {
  const { router } = live()
  const es = await stream()
  await screen.findByText('Starting…')
  await act(() => router.navigate('/sessions/s/runs'))
  expect(es.closed).toBe(true)
})

test('aRunThatIsNotInProgressOpensNoStream', async () => {
  live(runDetail({}, [runScenarioRow('a')]))
  await screen.findByRole('heading', { level: 1, name: 'a' })
  expect(streams).toHaveLength(0)
})

// Until WP-16 Task 7 a running run shows the live page on each of its addresses: a done row keeps the live page and its stream.
test('aDoneRowKeepsTheLivePageAndItsStreamWhileTheRunIsInProgress', async () => {
  const user = userEvent.setup()
  const { router, fetchMock } = live(runningDetail())
  const es = await stream()
  es.state(liveState([liveScenario('login', { state: 'done', status: 'PASS' })]))
  await user.click(await screen.findByRole('link', { name: /login/ }))
  await waitFor(() => expect(router.state.location.pathname).toBe(`/sessions/s/runs/${RUN_ID}/login`))
  expect(screen.getByRole('link', { name: /login/ })).toBeInTheDocument()
  expect(screen.queryByText('No result')).toBeNull()
  expect(screen.queryByText(/The run has no result/)).toBeNull()
  expect(streams).toHaveLength(1)
  expect(es.closed).toBe(false)
  expect(fetchMock.mock.calls.map((c) => c[0])).not.toContain(`${RUN}/scenarios/login`)
})

const gone = () => Promise.reject(new TypeError('Failed to fetch'))

test('theConnectionSignGoesWhenTheStreamDeliversAgain', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByText('a')
  fetchMock.mockImplementation(gone)
  es.error()
  expect(await screen.findByText(/no connection to the server/i)).toBeInTheDocument()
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
        : Promise.resolve(json(detail())),
  }
}

test('aSlowFailedLoadThatEndsAfterANewerSuccessShowsNoSign', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByText('a')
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

test('aLoadThatStartedBeforeTheLastStateShowsNoSign', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await screen.findByText('a')
  const slow = slowRun()
  fetchMock.mockImplementation(slow.answer)
  es.error()
  await waitFor(() => expect(slow.waiting).toHaveLength(1))
  es.state(liveState([liveScenario('a', { state: 'running', doneSteps: 1 })]))
  await act(async () => slow.waiting[0].reject(new TypeError('Failed to fetch')))
  await new Promise((r) => setTimeout(r, 20))
  expect(screen.queryByText(/no connection to the server/i)).toBeNull()
})

test('theSignsAreAlertsAndTheClockStopsWhileTheStateIsOld', async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(longAgo + 42_000)
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  expect(screen.getByTestId('runline')).toHaveTextContent('0:42')
  es.error(true)
  const sign = await screen.findByRole('alert')
  expect(sign).toHaveTextContent(/live state is not available/i)
  expect(sign).toHaveTextContent(/old/i)
  act(() => void vi.advanceTimersByTime(5000))
  expect(screen.getByTestId('runline')).toHaveTextContent('0:42')
})

test('noStopButtonAfterEnd', async () => {
  const { fetchMock } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'done', status: 'PASS' })]))
  await screen.findByText('Finishing…')
  expect(screen.getByRole('button', { name: 'Stop run' })).toBeInTheDocument()
  fetchMock.mockImplementation(() => new Promise(() => {}))
  es.end()
  expect(screen.queryByRole('button', { name: 'Stop run' })).toBeNull()
})

test('loadsAfterEndDoNotOverlap', async () => {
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

test('aStepWithoutAKnownCountShowsNoStepOneOfZero', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running', steps: 0, currentStep: { id: 's001', name: 'CLICK Save' } })]))
  const row = (await screen.findByText('a')).closest('li') as HTMLElement
  expect(row).toHaveTextContent('CLICK Save')
  expect(row).not.toHaveTextContent('of 0')
})

test('strictModeKeepsOneOpenStreamAndTheUnmountClosesIt', async () => {
  mockApi({ '/api/v1/sessions/s': () => json(detail()), [RUN]: () => json(runningDetail()) })
  const { unmount } = openStrict(`/sessions/s/runs/${RUN_ID}`)
  await screen.findByText('Starting…')
  expect(streams.filter((s) => !s.closed)).toHaveLength(1)
  unmount()
  expect(streams.filter((s) => !s.closed)).toHaveLength(0)
})
