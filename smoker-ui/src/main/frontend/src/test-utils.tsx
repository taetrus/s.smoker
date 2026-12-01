import { render } from '@testing-library/react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { vi } from 'vitest'
import { routes } from './router.tsx'
import type { RunDetail, SessionDetail, SessionSummary } from './types.ts'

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
  key, name: key, status: 'PASS', warnings: [], steps: 3, ...extra,
})
