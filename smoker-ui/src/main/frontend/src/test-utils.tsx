import { act, render } from '@testing-library/react'
import { StrictMode } from 'react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { vi } from 'vitest'
import { routes } from './router.tsx'
import type { RecordState, RecStep, RunDetail, RunLive, SessionDetail, SessionSummary } from './types.ts'

export function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

/** The mocked fetch. A test gives it an answer for each address, with the method in front for a change: `PUT /api/v1/...`. */
export function mockApi(answers: Record<string, () => Response | Promise<Response>>) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const key = init?.method && init.method !== 'GET' ? `${init.method} ${url}` : url
    const answer = answers[key]
    return Promise.resolve(answer ? answer() : json({ error: `no answer for ${key}` }, 500))
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

/** The body of the last call that matches the key. */
export function bodyOf(fetchMock: ReturnType<typeof mockApi>, method: string, url: string): Record<string, unknown> {
  const call = fetchMock.mock.calls.filter((c) => c[1]?.method === method && c[0] === url).at(-1)
  return JSON.parse(String(call?.[1]?.body))
}

export function open(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<RouterProvider router={router} />)
  return router
}

/** Like `open`, in `<StrictMode>` (effects run twice at the start), and with the `unmount` of the page. */
export function openStrict(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  const { unmount } = render(
    <StrictMode>
      <RouterProvider router={router} />
    </StrictMode>,
  )
  return { router, unmount }
}

export function summary(extra: Partial<SessionSummary> = {}): SessionSummary {
  return { id: 's', name: 'p2.product', path: 'C:\\work\\p2', state: 'ok', scenarioCount: 12, ...extra }
}

export function detail(extra: Partial<SessionDetail> = {}): SessionDetail {
  return {
    summary: summary(),
    session: { name: 'p2.product', suite: 'suite.json', keepRuns: 20, lintBaseline: '' },
    suite: { app: 'java -jar p2.jar', workDir: 'C:\\work\\p2', agentConfig: { log: ['app.log'], failLevel: 'ERROR', quietMs: 300 }, scenarios: ['a.json'] },
    basic: { app: 'java -jar p2.jar', workDir: 'C:\\work\\p2', log: ['app.log'], failLevel: 'ERROR' },
    runCommand: 'java -jar "smoker-cli.jar" run --session "C:\\work\\p2" --agent "agent.jar"',
    scenariosDir: 'C:\\work\\p2\\scenarios',
    withoutGolden: 3,
    names: { unnamed: 5, newCount: 2 },
    run: { canRun: true },
    record: { canRecord: true },
    ...extra,
  }
}

/** A past time as ms, so the card shows a date and not `today`. */
export const longAgo = new Date(2024, 0, 15, 9, 30).getTime()

export const RUN_ID = '20240115-093000'

export function runDetail(extra: Partial<RunDetail> = {}, scenarios: RunDetail['scenarios'] = []): RunDetail {
  return {
    summary: { id: RUN_ID, startedAt: longAgo, finishedAt: longAgo + 180_000, status: 'PASS', total: scenarios.length, failed: 0 },
    commandErrors: [],
    scenarios,
    ...extra,
  }
}

export const runScenarioRow = (key: string, extra: Partial<RunDetail['scenarios'][number]> = {}): RunDetail['scenarios'][number] => ({
  key, name: key, status: 'PASS', warnings: [], steps: 3, stepList: [], approve: { state: 'none' }, ...extra,
})

/** A test `EventSource`. It records its address; a test sends `state`, `end` and `error` through it. */
export class FakeEventSource {
  static CLOSED = 2
  static instances: FakeEventSource[] = []
  readyState = 1
  private listeners = new Map<string, ((event: { data?: string }) => void)[]>()
  readonly url: string
  constructor(url: string) {
    this.url = url
    FakeEventSource.instances.push(this)
  }
  addEventListener(type: string, listener: (event: { data?: string }) => void) {
    this.listeners.set(type, [...(this.listeners.get(type) ?? []), listener])
  }
  close() {
    this.readyState = FakeEventSource.CLOSED
  }
  get closed() {
    return this.readyState === FakeEventSource.CLOSED
  }
  private emit(type: string, data?: string) {
    if (this.closed && type !== 'error') return
    act(() =>
      this.listeners.get(type)?.forEach((listener) => {
        listener({ data })
      }),
    )
  }
  state(live: RunLive | RecordState) {
    this.emit('state', JSON.stringify(live))
  }
  end() {
    this.emit('end', '{}')
  }
  /** A connection error. The browser connects again by itself, unless the failure is permanent (`CLOSED`). */
  error(permanent = false) {
    if (permanent) this.readyState = FakeEventSource.CLOSED
    this.emit('error')
  }
}

/** Puts the test `EventSource` in place of the browser one and forgets the earlier streams. The test calls `vi.unstubAllGlobals()` after it. */
export function stubEventSource() {
  FakeEventSource.instances = []
  vi.stubGlobal('EventSource', FakeEventSource)
  return FakeEventSource.instances
}

export const liveScenario = (key: string, extra: Partial<RunLive['scenarios'][number]> = {}): RunLive['scenarios'][number] => ({
  key, name: key, state: 'waiting', steps: 3, doneSteps: 0, attempt: 1, ...extra,
})

export const liveState = (scenarios: RunLive['scenarios'], extra: Partial<RunLive> = {}): RunLive => ({
  id: RUN_ID, running: true, stopRequested: false, startedAt: longAgo, scenarios, ...extra,
})

/** A run summary that says the run is in progress. */
export const runningDetail = (extra: Partial<RunDetail> = {}): RunDetail =>
  runDetail({ summary: { id: RUN_ID, startedAt: longAgo, finishedAt: 0, status: 'NO_RESULT', total: 0, failed: 0, running: true } , ...extra })

/** One step of a recording. */
export const recStep = (id: string, extra: Partial<RecStep> = {}): RecStep => ({
  id, name: `CLICK #${id}`, type: 'CLICK', action: `CLICK #${id}`, golden: 'ok', ...extra,
})

/** The state of a recording in progress, `ready`, paused, with no step. The JSON of the server omits null members, so this does too. */
export const recordState = (extra: Partial<RecordState> = {}): RecordState => ({
  id: '20261203-081500', key: 'orders-create', name: 'orders create', newScenario: false, inProgress: true, phase: 'ready', responds: true,
  stopRequested: false, startedAt: longAgo, recording: false, picking: 'off', unsaved: false, steps: [], ...extra,
})

/** The session data while a run of the session is in progress: `run.activeRun` names the run. */
export const runningSession = (extra: Partial<SessionDetail> = {}): SessionDetail =>
  detail({ run: { canRun: false, reason: 'active', activeRun: { sessionId: 's', sessionName: 'p2.product', runId: RUN_ID } }, ...extra })

/**
 * The API of session `s` with the run `RUN_ID`. The test can change `state.run`: while it is in progress the session names it
 * as the active run. A scenario file answers with three steps `s001` to `s003`; `extra` answers first (method in front for a change).
 */
export function liveApi(first: RunDetail = runningDetail(), extra: Record<string, () => Response | Promise<Response>> = {}) {
  const state = { run: first }
  const run = `/api/v1/sessions/s/runs/${RUN_ID}`
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const key = init?.method && init.method !== 'GET' ? `${init.method} ${url}` : url
    if (extra[key]) return Promise.resolve(extra[key]())
    if (key === '/api/v1/sessions/s') return Promise.resolve(json(state.run.summary.running ? runningSession() : detail()))
    if (key === run) return Promise.resolve(json(state.run))
    const file = /^\/api\/v1\/sessions\/s\/scenarios\/([^/]+)$/.exec(key)
    if (file) {
      const name = decodeURIComponent(file[1])
      return Promise.resolve(json({
        key: name, name, file: `${name}.json`, startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [] },
        steps: ['s001', 's002', 's003'].map((id) => ({ id, name: `name ${id}`, action: `CLICK #${id}`, golden: true, beforeWait: false })),
      }))
    }
    return Promise.resolve(json({ error: `no answer for ${key}` }, 500))
  })
  vi.stubGlobal('fetch', fetchMock)
  return { state, fetchMock }
}
