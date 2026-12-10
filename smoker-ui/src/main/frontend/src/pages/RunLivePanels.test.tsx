import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import {
  json,
  liveApi,
  liveScenario,
  liveState,
  longAgo,
  open,
  RUN_ID,
  runDetail,
  runningDetail,
  runningSession,
  runScenarioRow,
  stubEventSource,
} from '../test-utils.tsx'
import type { RunDetail, RunStepEntry } from '../types.ts'

const RUN = `/api/v1/sessions/s/runs/${RUN_ID}`
const base = `/sessions/s/runs/${RUN_ID}`
let streams: ReturnType<typeof stubEventSource>

beforeEach(() => {
  streams = stubEventSource()
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  delete (Element.prototype as { scrollIntoView?: unknown }).scrollIntoView
})

const step = (id: string, extra: Partial<RunStepEntry> = {}): RunStepEntry => ({
  id, name: `name ${id}`, action: `CLICK #${id}`, status: 'PASS', durationMs: 700, differences: 0, logHits: 0, ...extra,
})
const stepAnswer = (id: string) => () => json({ id, status: 'PASS', durationMs: 1, differences: [], logHits: [], approve: { state: 'none' }, canIgnore: false })
const loginScenario = () =>
  json({
    key: 'login', name: 'Login screen', status: 'FAIL', warnings: [], hasDetails: true, approve: { state: 'none' },
    steps: [step('s001'), step('s002', { status: 'FAIL', differences: 1 })],
  })

function live(path = base, extra: Record<string, () => Response> = {}, first: RunDetail = runningDetail()) {
  const api = liveApi(first, extra)
  const router = open(path)
  return { ...api, router }
}

async function stream() {
  await waitFor(() => expect(streams).toHaveLength(1))
  return streams[0]
}

const scenarios = () => screen.getByRole('navigation', { name: 'Scenarios' })
const steps = () => screen.getByRole('navigation', { name: 'Steps' })
/** The link of a scenario row in panel 1: its name is the first text of `.r__name`. */
const rowOf = (key: string) =>
  Array.from(screen.getByRole('navigation', { name: 'Scenarios' }).querySelectorAll<HTMLElement>('a.r__main')).find(
    (a) => a.querySelector('.r__name')?.firstChild?.textContent === key,
  )
async function row(key: string): Promise<HTMLElement> {
  await waitFor(() => expect(rowOf(key)).toBeDefined())
  return rowOf(key) as HTMLElement
}
const stepRow = (id: string) => within(steps()).getByText(id).closest('li') as HTMLElement
const line = () => screen.getByTestId('runline')
const clock = () => screen.getByTestId('runclock')
const path = (router: ReturnType<typeof open>) => decodeURIComponent(router.state.location.pathname)

// RunLive.test.tsx: theRowsFollowTheState. Each row selects its scenario now (spec 9.3), also a running or a waiting one.
it('theRowsFollowTheState', async () => {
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
  const login = await row('login')
  expect(login).toHaveAttribute('href', `${base}/login`)
  expect(login).toHaveTextContent('Passed')
  expect(await row('orders-create')).toHaveTextContent('s004 failed')
  const edit = await row('orders-edit')
  expect(edit).toHaveTextContent('Running · 1/6')
  expect(edit).toHaveAttribute('aria-current', 'true')
  expect(await row('orders-delete')).toHaveTextContent('Waiting')
  expect(within(scenarios()).getAllByRole('link')).toHaveLength(4)
  expect(line()).toHaveTextContent('step 2 of 6: CLICK Save')
})

it('theRowsShowAnEmptyStepNameTheStartupAndAnUnknownKey', async () => {
  live()
  const es = await stream()
  es.state(
    liveState([
      liveScenario('a', { state: 'running', steps: 5, doneSteps: 0, currentStep: { id: 'startup', name: 'application start' } }),
      liveScenario('new-one', { name: '' }),
    ]),
  )
  await row('a')
  expect(line()).toHaveTextContent('application start')
  expect(line()).not.toHaveTextContent('step 1 of 5')
  expect(await row('new-one')).toBeInTheDocument()
  es.state(liveState([liveScenario('a', { state: 'running', steps: 5, doneSteps: 2, currentStep: { id: 's003', name: '' } }), liveScenario('new-one', { name: '' })]))
  expect(line()).toHaveTextContent('step 3 of 5')
  expect(line()).not.toHaveTextContent('undefined')
})

it('theLineShowsStartingRunningStoppingAndFinishing', async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(longAgo + 42_000)
  live()
  const es = await stream()
  await waitFor(() => expect(line()).toHaveTextContent('Starting…'))

  es.state(liveState([]))
  expect(line()).toHaveTextContent('Starting…')

  const all = (n: number) =>
    Array.from({ length: 20 }, (_, i) =>
      liveScenario(`s${i}`, { state: i < n ? 'done' : i === n ? 'running' : 'waiting', status: i < n ? 'PASS' : undefined }),
    )
  es.state(liveState(all(2)))
  expect(line()).toHaveTextContent('Running · scenario 3 of 20')
  expect(clock()).toHaveTextContent('0:42')

  act(() => void vi.advanceTimersByTime(1000))
  expect(clock()).toHaveTextContent('0:43')

  es.state(liveState(all(2), { stopRequested: true }))
  expect(line()).toHaveTextContent('Stopping… The application closes after the step in work.')

  es.state(liveState([liveScenario('a', { state: 'done', status: 'PASS' })]))
  expect(line()).toHaveTextContent('Finishing…')
})

it('theClockNeverShowsANegativeTime', async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(longAgo - 5000)
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  expect(line()).toHaveTextContent('Running · scenario 1 of 1')
  expect(clock()).toHaveTextContent('0:00')
})

it('theLineIsAPoliteLiveRegionAndTheClockIsOutsideOfIt', async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(longAgo + 42_000)
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  const region = screen.getByRole('status')
  expect(region).toHaveAttribute('aria-live', 'polite')
  expect(region).toHaveTextContent('Running · scenario 1 of 1')
  expect(region).not.toHaveTextContent('0:42')
  expect(clock()).toHaveTextContent('0:42')
  expect(line()).toContainElement(clock())
  // The rows are not a live region.
  expect(scenarios().closest('[aria-live]')).toBeNull()
})

// RunLive.test.tsx: attemptTwoShowsAgainInANewJvm (the text is `second try in a new JVM` from WP-16)
it('attemptTwoShowsSecondTryInANewJvm', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('b', { attempt: 2, state: 'running', currentStep: { id: 's001', name: 'x' } }), liveScenario('c')]))
  expect(await row('b')).toHaveTextContent('second try in a new JVM')
  expect(await row('c')).not.toHaveTextContent('new JVM')
  const panel = screen.getByRole('region', { name: /^b · / })
  expect(within(panel).getByText('second try in a new JVM')).toBeInTheDocument()
})

it('aStepWithoutAKnownCountShowsNoStepOneOfZero', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running', steps: 0, currentStep: { id: 's001', name: 'CLICK Save' } })]))
  const a = await row('a')
  expect(line()).toHaveTextContent('CLICK Save')
  expect(line()).not.toHaveTextContent('of 0')
  expect(a).not.toHaveTextContent('0/0')
})

it('theSignsAreAlertsAndTheClockStopsWhileTheStateIsOld', async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(longAgo + 42_000)
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  expect(clock()).toHaveTextContent('0:42')
  await screen.findByText('name s001')
  es.error(true)
  const sign = await screen.findByRole('alert')
  expect(sign).toHaveTextContent(/live state is not available/i)
  expect(sign).toHaveTextContent(/old/i)
  act(() => void vi.advanceTimersByTime(5000))
  expect(clock()).toHaveTextContent('0:42')
})

it('a waiting scenario shows the steps of the scenario file with Waiting', async () => {
  const user = userEvent.setup()
  const { fetchMock, router } = live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running', doneSteps: 1, currentStep: { id: 's002', name: 'x' } }), liveScenario('b')]))
  await user.click(await row('b'))
  await waitFor(() => expect(path(router)).toBe(`${base}/b`))
  expect(await row('b')).toHaveAttribute('aria-current', 'true')
  await waitFor(() => expect(fetchMock.mock.calls.map((c) => c[0])).toContain('/api/v1/sessions/s/scenarios/b'))
  await screen.findByText('name s003')
  for (const id of ['s001', 's002', 's003']) expect(stepRow(id)).toHaveTextContent('Waiting')
  expect(within(steps()).queryAllByRole('link')).toHaveLength(0)
  expect(streams).toHaveLength(1)
})

it('a running scenario marks its done, its current and its waiting steps', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running', doneSteps: 1, currentStep: { id: 's002', name: 'x' }, attempt: 2, firstFailedStep: 's001' })]))
  await screen.findByText('name s003')
  expect(stepRow('s001')).toHaveTextContent('Failed')
  expect(stepRow('s001').querySelector('[data-mark="cross"]')).not.toBeNull()
  expect(stepRow('s002')).toHaveTextContent('Running')
  expect(stepRow('s002').querySelector('.pulse')).not.toBeNull()
  expect(stepRow('s003')).toHaveTextContent('Waiting')
  es.state(liveState([liveScenario('a', { state: 'running', doneSteps: 2, currentStep: { id: 's003', name: 'x' } })]))
  expect(stepRow('s001').querySelector('svg')).toBeNull()
  expect(stepRow('s001')).toHaveClass('r--done')
  expect(stepRow('s002').querySelector('svg')).toBeNull()
  expect(stepRow('s003')).toHaveTextContent('Running')
})

it('more done steps than the file has gives no error', async () => {
  live()
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running', steps: 9, doneSteps: 9, currentStep: { id: 's010', name: 'x' } })]))
  await screen.findByText('name s003')
  for (const id of ['s001', 's002', 's003']) {
    expect(stepRow(id).querySelector('svg')).toBeNull()
    expect(stepRow(id)).not.toHaveTextContent(/Waiting|Running/)
  }
  expect(line()).toHaveTextContent('9 of 9')
  expect(line()).not.toHaveTextContent(/-\d|NaN/)
  // The step in work has no count: `step 10 of 9` would be wrong.
  expect(line()).not.toHaveTextContent('step 10')
  expect(screen.getByText('Current step').nextElementSibling).toHaveTextContent(/^x$/)
})

// RunLive.test.tsx: aDoneRowKeepsTheLivePageAndItsStreamWhileTheRunIsInProgress (Task 7 opens that scenario)
it('a finished scenario of a run in progress shows its real step marks and links', async () => {
  const user = userEvent.setup()
  const { router, fetchMock } = live(base, { [`${RUN}/scenarios/login`]: loginScenario })
  const es = await stream()
  es.state(liveState([liveScenario('login', { state: 'done', status: 'FAIL', firstFailedStep: 's002', steps: 2, doneSteps: 2 }), liveScenario('x', { state: 'running' })]))
  await user.click(await row('login'))
  await waitFor(() => expect(path(router)).toBe(`${base}/login`))
  expect(await screen.findByRole('region', { name: 'Login screen · 2 steps' })).toBeInTheDocument()
  expect(fetchMock.mock.calls.map((c) => c[0])).toContain(`${RUN}/scenarios/login`)
  const failed = within(steps()).getByRole('link', { name: /s002/ })
  expect(failed).toHaveAttribute('href', `${base}/login/s002`)
  expect(failed.querySelector('[data-mark="cross"]')).not.toBeNull()
  expect(within(steps()).getByRole('link', { name: /s001/ })).toHaveAttribute('href', `${base}/login/s001`)
  expect(screen.queryByText('No result')).toBeNull()
  expect(streams).toHaveLength(1)
  expect(es.closed).toBe(false)
})

const finished = () =>
  runDetail({ summary: { id: RUN_ID, startedAt: longAgo, finishedAt: longAgo + 9000, status: 'FAIL', total: 2, failed: 1 } }, [
    runScenarioRow('login', { stepList: [step('s001')] }),
    runScenarioRow('orders', { status: 'FAIL', steps: 2, firstFailedStep: { id: 's002', differences: 1, logHits: 0 }, stepList: [step('s001'), step('s002', { status: 'FAIL', differences: 1 })] }),
  ])

it('at the end the view goes to the first failed step when no step is selected', async () => {
  const { router, state } = live(`${base}/login`, { [`${RUN}/scenarios/login`]: loginScenario, [`${RUN}/scenarios/orders/steps/s002`]: stepAnswer('s002') })
  const es = await stream()
  es.state(liveState([liveScenario('login', { state: 'done', status: 'PASS' }), liveScenario('orders', { state: 'running' })]))
  await screen.findByRole('region', { name: 'Login screen · 2 steps' })
  state.run = finished()
  es.end()
  await waitFor(() => expect(path(router)).toBe(`${base}/orders/s002`))
  expect(router.state.historyAction).toBe('REPLACE')
  expect(screen.queryByTestId('runline')).toBeNull()
})

it('at the end the view stays on the step that the user selected', async () => {
  const { router, state } = live(`${base}/login/s001`, { [`${RUN}/scenarios/login`]: loginScenario, [`${RUN}/scenarios/login/steps/s001`]: stepAnswer('s001') })
  const es = await stream()
  es.state(liveState([liveScenario('login', { state: 'done', status: 'PASS' }), liveScenario('orders', { state: 'running' })]))
  expect(await screen.findByRole('heading', { level: 1, name: 's001 · Passed' })).toBeInTheDocument()
  state.run = finished()
  es.end()
  await waitFor(() => expect(within(scenarios()).getByRole('link', { name: /orders/ })).toHaveTextContent('s002 · 1 difference'))
  expect(path(router)).toBe(`${base}/login/s001`)
  expect(screen.getByRole('heading', { level: 1, name: 's001 · Passed' })).toBeInTheDocument()
})

it('a live run shows origin and build', async () => {
  const run = runningDetail({ summary: { ...runningDetail().summary, origin: 'ui', build: '/b/current' } })
  live(base, {}, run)
  await stream()
  expect(await screen.findByText('UI · current')).toBeInTheDocument()
})

it('a live run of some scenarios shows only and their names (F-38)', async () => {
  const run = runningDetail({ summary: { ...runningDetail().summary, origin: 'ui', only: ['login'] } })
  live(base, {}, run)
  await stream()
  expect(await screen.findByText('UI · only login')).toBeInTheDocument()
})

it('the live page shows In the running application beside the origin', async () => {
  const run = runningDetail({ summary: { ...runningDetail().summary, origin: 'ui', application: 'started' } })
  live(base, {}, run)
  await stream()
  expect(await screen.findByText('UI · In the running application')).toBeInTheDocument()
})

it('a fresh live run shows no In the running application', async () => {
  live(base, {}, runningDetail({ summary: { ...runningDetail().summary, origin: 'ui' } }))
  await stream()
  await screen.findByText('UI')
  expect(screen.queryByText(/In the running application/)).toBeNull()
})

it('the wait line shows on the live page', async () => {
  const waiting = [{ sessionName: 'spike.master', origin: 'pipeline 88', since: Date.now(), limitS: 60 }]
  live(base, { '/api/v1/sessions/s': () => json({ ...runningSession(), run: { canRun: false, reason: 'active', activeRun: { sessionId: 's', sessionName: 'p2.product', runId: RUN_ID }, waiting } }) })
  await stream()
  expect(await screen.findByText(/1 run waits for this machine/)).toHaveTextContent('spike.master, pipeline 88')
})

it('a skipped step of the scenario file shows Skipped, not Waiting', async () => {
  live(base, {
    '/api/v1/sessions/s/scenarios/a': () =>
      json({
        key: 'a', name: 'a', file: 'a.json', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [] },
        steps: ['s001', 's002', 's003'].map((id) => ({ id, name: `name ${id}`, action: `CLICK #${id}`, golden: true, beforeWait: false, ...(id === 's003' ? { skip: true } : {}) })),
      }),
  })
  const es = await stream()
  es.state(liveState([liveScenario('a', { state: 'running', doneSteps: 1, currentStep: { id: 's002', name: 'x' } })]))
  await screen.findByText('name s003')
  expect(stepRow('s003')).toHaveTextContent('Skipped')
  expect(stepRow('s003')).not.toHaveTextContent('Waiting')
})

it('the steps of a skipped scenario file show Skipped', async () => {
  live(base, {
    '/api/v1/sessions/s/scenarios/a': () =>
      json({
        key: 'a', name: 'a', file: 'a.json', skip: true, startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [] },
        steps: ['s001', 's002', 's003'].map((id) => ({ id, name: `name ${id}`, action: `CLICK #${id}`, golden: true, beforeWait: false })),
      }),
  })
  const es = await stream()
  es.state(liveState([liveScenario('a')]))
  await screen.findByText('name s003')
  for (const id of ['s001', 's002', 's003']) expect(stepRow(id)).toHaveTextContent('Skipped')
})
