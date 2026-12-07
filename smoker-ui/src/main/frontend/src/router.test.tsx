import { act, render, screen, waitFor, within } from '@testing-library/react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import { paths } from './lib/paths.ts'
import { routes } from './router.tsx'
import userEvent from '@testing-library/user-event'
import { detail, json as answer, mockApi, RUN_ID, runDetail, runScenarioRow, stubEventSource } from './test-utils.tsx'

const fetchMock = vi.fn()
let slow: Promise<Response>
let finishSlow: () => void

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

const session = {
  summary: { id: 's', name: 'p2.product', path: 'C:\\w', state: 'ok', scenarioCount: 1 },
  basic: { app: '', workDir: '', log: [], failLevel: 'ERROR' },
  runCommand: '',
  scenariosDir: '',
  withoutGolden: 0,
  names: { unnamed: 0, newCount: 0 },
  run: { canRun: false, reason: 'noAgent' },
  record: { canRecord: false, reason: 'noAgent' },
}

beforeEach(() => {
  slow = new Promise((resolve) => {
    finishSlow = () => resolve(json({ summary: { id: 'slow', startedAt: 1, finishedAt: 0, status: 'PASS', total: 0, failed: 0 }, commandErrors: [], scenarios: [] }))
  })
  fetchMock.mockReset()
  fetchMock.mockImplementation((url: string) => {
    if (url === '/api/v1/sessions') return Promise.resolve(json([]))
    if (url === '/api/v1/sessions/s') return Promise.resolve(json(session))
    if (url === '/api/v1/sessions/s/names') return Promise.resolve(json({ error: 'lint: file not readable' }, 500))
    if (url === '/api/v1/sessions/s/runs') return Promise.resolve(json([]))
    if (url === '/api/v1/sessions/s/runs/slow') return slow
    if (url === '/api/v1/sessions/s/runs/1')
      return Promise.resolve(json({ summary: { id: '1', startedAt: 1, finishedAt: 2, status: 'PASS', total: 1, failed: 0 }, commandErrors: [], scenarios: [runScenarioRow('k')] }))
    if (url === '/api/v1/sessions/s/runs/1/scenarios/k/steps/s001')
      return Promise.resolve(json({ id: 's001', name: 'first', status: 'PASS', durationMs: 1, differences: [], logHits: [], approve: { state: 'none' }, canIgnore: false }))
    if (url === '/api/v1/sessions/s/runs/1/scenarios/k/steps/s002')
      return Promise.resolve(json({ id: 's002', name: 'second', status: 'PASS', durationMs: 1, differences: [], logHits: [], approve: { state: 'none' }, canIgnore: false }))
    if (url === '/api/v1/sessions/s/scenarios') return Promise.resolve(json([]))
    if (url.startsWith('/api/v1/sessions/s/scenarios/'))
      return Promise.resolve(json({ key: 'k', name: decodeURIComponent(url.split('/').pop() as string), file: 'f', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [], fields: [] }, steps: [] }))
    if (url === '/api/v1/sessions/gone') return Promise.resolve(json({ error: 'session: no session with the id gone' }, 404))
    return Promise.resolve(json({ summary: { id: 'slow', startedAt: 1, finishedAt: 0, status: 'PASS', total: 0, failed: 0 }, commandErrors: [], scenarios: [] }))
  })
  vi.stubGlobal('fetch', fetchMock)
})
afterEach(() => {
  vi.unstubAllGlobals()
})

function open(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<RouterProvider router={router} />)
  return router
}

test('the home page shows its title', async () => {
  open(paths.home)
  expect(await screen.findByRole('heading', { name: 'Sessions' })).toBeInTheDocument()
})

test('the five session pages and a detail page show the navigation of the top bar', async () => {
  const router = open(paths.runs('s'))
  expect(await screen.findByRole('heading', { name: 'Runs' })).toBeInTheDocument()
  const nav = screen.getByRole('navigation', { name: 'Session' })
  expect(nav).toHaveTextContent('WorkplaceScenariosRunsNamesSettings')
  expect(within(nav).getByRole('link', { name: 'Runs' })).toHaveAttribute('aria-current', 'page')
  await act(async () => {
    await router.navigate(paths.runStep('s', '1', 'k', 's001'))
  })
  expect(await screen.findByRole('heading', { level: 1, name: 's001 · Passed' })).toBeInTheDocument()
  expect(within(screen.getByRole('navigation', { name: 'Session' })).getByRole('link', { name: 'Runs' })).toHaveAttribute('aria-current', 'page')
  expect(screen.queryByRole('navigation', { name: 'Breadcrumb' })).toBeNull()
})

test('a move from one step of a run to another loads the session and the run one time', async () => {
  const router = open(paths.runStep('s', '1', 'k', 's001'))
  expect(await screen.findByRole('heading', { level: 1, name: 's001 · Passed' })).toBeInTheDocument()
  await act(async () => {
    await router.navigate(paths.runStep('s', '1', 'k', 's002'))
  })
  expect(await screen.findByRole('heading', { level: 1, name: 's002 · Passed' })).toBeInTheDocument()
  const calls = fetchMock.mock.calls.map((c) => c[0])
  expect(calls.filter((u: string) => u === '/api/v1/sessions/s')).toHaveLength(1)
  expect(calls.filter((u: string) => u === '/api/v1/sessions/s/runs/1')).toHaveLength(1)
  expect(calls).toContain('/api/v1/sessions/s/runs/1/scenarios/k/steps/s002')
})

test.each(['a b#c%', '(application start)'])('the key %s reaches the page and the API once encoded', async (key) => {
  open(paths.scenario('s', key))
  expect(await screen.findByRole('heading', { name: key })).toBeInTheDocument()
  const calls = fetchMock.mock.calls.map((c) => c[0])
  expect(calls).toContain('/api/v1/sessions/s/scenarios/' + encodeURIComponent(key))
  expect(calls.filter((u: string) => u.includes('/scenarios/'))).toHaveLength(1)
})

test('a failing loader shows the message and a link home', async () => {
  open(paths.runs('gone'))
  expect(await screen.findByRole('alert')).toHaveTextContent(/^no session with the id gone/)
  expect(screen.getByRole('link', { name: 'Back to sessions' })).toBeInTheDocument()
})

test('an unknown address shows a failure page with a link home', async () => {
  open('/nothing/here')
  expect(await screen.findByRole('alert')).toHaveTextContent('This page does not exist.')
  expect(screen.getByRole('link', { name: 'Back to sessions' })).toHaveAttribute('href', '/')
})

test('a failing loader of a session page keeps the top bar and shows the error below it', async () => {
  open(paths.names('s'))
  expect(await screen.findByRole('alert')).toHaveTextContent(/^file not readable/)
  const nav = screen.getByRole('navigation', { name: 'Session' })
  expect(nav).toHaveTextContent('WorkplaceScenariosRunsNamesSettings')
  expect(nav.compareDocumentPosition(screen.getByRole('alert')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

test('a slow navigation keeps the page, marks it busy and shows a quiet sign', async () => {
  const router = open(paths.session('s'))
  expect(await screen.findByRole('region', { name: 'Needs action' })).toBeInTheDocument()
  act(() => {
    void router.navigate(paths.run('s', 'slow'))
  })
  expect(screen.queryByRole('status', { name: 'Loading' })).toBeNull()
  expect(await screen.findByRole('status', { name: 'Loading' })).toBeInTheDocument()
  expect(screen.getByRole('region', { name: 'Needs action' })).toBeInTheDocument()
  expect(screen.getByRole('region', { name: 'Needs action' }).closest('[aria-busy]')).toHaveAttribute('aria-busy', 'true')
  await act(async () => {
    finishSlow()
  })
  expect(await screen.findByRole('heading', { name: 'No scenario ran' })).toBeInTheDocument()
  expect(screen.queryByRole('status', { name: 'Loading' })).toBeNull()
})

test('theEditRouteWinsOverTheStepRoute', async () => {
  fetchMock.mockImplementation((url: string) => {
    if (url === '/api/v1/sessions/s') return Promise.resolve(json(session))
    // The editor is a part of the scenario workbench: panel 1 loads the list.
    if (url === '/api/v1/sessions/s/scenarios') return Promise.resolve(json([{ key: 'k', name: 'K', steps: 0, golden: true }]))
    if (url === '/api/v1/sessions/s/scenarios/k/edit')
      return Promise.resolve(json({ version: 'v', scenario: { name: 'K', steps: [] }, golden: [], canSave: true }))
    return Promise.resolve(json({ error: `no answer for ${url}` }, 500))
  })
  const router = createMemoryRouter(routes, { initialEntries: ['/sessions/s/scenarios/k/edit'] })
  render(<RouterProvider router={router} />)
  expect(await screen.findByRole('heading', { level: 1, name: 'K · edit' })).toBeInTheDocument()
})

test('theEditRouteOfAKeyWithABlankAndANonAsciiCharacter', async () => {
  const key = 'orders create ü.json'
  expect(paths.scenarioEdit('s', key)).toBe('/sessions/s/scenarios/orders%20create%20%C3%BC.json/edit')
  fetchMock.mockImplementation((url: string) => {
    if (url === '/api/v1/sessions/s') return Promise.resolve(json(session))
    if (url === '/api/v1/sessions/s/scenarios') return Promise.resolve(json([{ key, name: 'Orders', steps: 0, golden: true }]))
    if (url === '/api/v1/sessions/s/scenarios/orders%20create%20%C3%BC.json/edit')
      return Promise.resolve(json({ version: 'v', scenario: { name: 'Orders', steps: [] }, golden: [], canSave: true }))
    return Promise.resolve(json({ error: `no answer for ${url}` }, 500))
  })
  const router = createMemoryRouter(routes, { initialEntries: [paths.scenarioEdit('s', key)] })
  render(<RouterProvider router={router} />)
  expect(await screen.findByRole('heading', { level: 1, name: 'Orders · edit' })).toBeInTheDocument()
})

test('theRecordRouteOpensTheRecordPage', async () => {
  const streams = stubEventSource()
  fetchMock.mockImplementation((url: string) => {
    if (url === '/api/v1/sessions/s') return Promise.resolve(json(session))
    return Promise.resolve(json({ error: `no answer for ${url}` }, 500))
  })
  const router = createMemoryRouter(routes, { initialEntries: [paths.record('s')] })
  render(<RouterProvider router={router} />)
  expect(await screen.findByRole('heading', { level: 1, name: 'Recording' })).toBeInTheDocument()
  // the stream opens in an effect after the first render: wait for it, no timing assumption (a flake under the load of a full build)
  await waitFor(() => expect(streams).toHaveLength(1))
  expect(streams[0].url).toContain('/api/v1/sessions/s/record/events')
})

const count = (mock: ReturnType<typeof mockApi>, url: string) => mock.mock.calls.filter((c) => c[0] === url).length

test('opening the workplace from another section loads the session again', async () => {
  let answers = 0
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => {
      answers += 1
      return answer(detail(answers === 1 ? {} : { withoutGolden: 7 }))
    },
    '/api/v1/sessions/s/runs': () => answer([]),
    '/api/v1/sessions/s/names': () => answer({ counts: { unnamed: 0, proposed: 0, fromFields: 0, fromText: 0, fromLabels: 0, autoNames: 0 }, baseline: { present: false, results: 0, inBaseline: 0, newCount: 0, notFound: 0 }, entries: [] }),
  })
  const router = open(paths.names('s'))
  await screen.findByRole('heading', { name: 'Names' })
  expect(count(fetchMock, '/api/v1/sessions/s')).toBe(1)
  await act(async () => {
    await router.navigate(paths.session('s'))
  })
  expect(await screen.findByText('7 scenarios have no golden')).toBeInTheDocument()
  expect(count(fetchMock, '/api/v1/sessions/s')).toBe(2)
})

test('a tab change makes no request', async () => {
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => answer(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => answer(runDetail({}, [runScenarioRow('k')])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/k/steps/s001`]: () =>
      answer({ id: 's001', name: 'first', status: 'FAIL', durationMs: 1, differences: ['MISSING x'], logHits: [], approve: { state: 'none' }, canIgnore: false }),
  })
  open(paths.runStep('s', RUN_ID, 'k', 's001'))
  await screen.findByRole('tab', { name: /Differences/ })
  // The history of the step and the build list load after the detail: count only after both are in (slow runner).
  await waitFor(() => {
    expect(count(fetchMock, '/api/v1/sessions/s/scenarios/k/steps/s001')).toBe(1)
    expect(count(fetchMock, '/api/v1/sessions/s/builds')).toBe(1)
  })
  const calls = fetchMock.mock.calls.length
  await userEvent.click(screen.getByRole('tab', { name: 'Screenshot' }))
  await userEvent.click(screen.getByRole('tab', { name: /Log hits/ }))
  expect(screen.getByRole('tab', { name: /Log hits/ })).toHaveAttribute('aria-selected', 'true')
  expect(fetchMock.mock.calls.length).toBe(calls)
})

test('a revalidation keeps what the user typed in the settings', async () => {
  const fetchMock = mockApi({ '/api/v1/sessions/s': () => answer(detail()), '/api/v1/sessions': () => answer([]) })
  const router = open(paths.settings('s'))
  const app = await screen.findByLabelText('Application command')
  await userEvent.type(app, ' -Dx=1')
  await act(async () => {
    await router.revalidate()
  })
  expect(count(fetchMock, '/api/v1/sessions/s')).toBe(2)
  expect(screen.getByLabelText('Application command')).toHaveValue('java -jar p2.jar -Dx=1')
  expect(within(screen.getByRole('main')).getByRole('button', { name: 'Save' })).toBeEnabled()
})

describe('the refresh of the session detail', () => {
  afterEach(() => vi.useRealTimers())

  const loads = (calls: { mock: { calls: unknown[][] } }) => calls.mock.calls.filter((c) => c[0] === '/api/v1/sessions/s').length

  test.each(['active', 'activeRecord', 'machine'] as const)('the detail is read again each 4 s while the reason is %s', async (reason) => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const api = mockApi({ '/api/v1/sessions/s': () => answer(detail({ run: { canRun: false, reason } })), '/api/v1/sessions/s/runs': () => answer([]) })
    open('/sessions/s/runs')
    await screen.findByRole('heading', { name: 'Runs' })
    const before = loads(api)
    await act(async () => {
      await vi.advanceTimersByTimeAsync(4100)
    })
    await vi.waitFor(() => expect(loads(api)).toBeGreaterThan(before))
  })

  test('the detail is not read again when Run is free', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const api = mockApi({ '/api/v1/sessions/s': () => answer(detail()), '/api/v1/sessions/s/runs': () => answer([]) })
    open('/sessions/s/runs')
    await screen.findByRole('heading', { name: 'Runs' })
    const before = loads(api)
    await act(async () => {
      await vi.advanceTimersByTimeAsync(9000)
    })
    expect(loads(api)).toBe(before)
  })
})
