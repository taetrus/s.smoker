import { act, render, screen } from '@testing-library/react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { paths } from './lib/paths.ts'
import { routes } from './router.tsx'
import { stubEventSource } from './test-utils.tsx'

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
      return Promise.resolve(json({ summary: { id: '1', startedAt: 1, finishedAt: 2, status: 'FAIL', total: 1, failed: 1 }, commandErrors: [], scenarios: [] }))
    if (url === '/api/v1/sessions/s/runs/1/scenarios/k/steps/s001')
      return Promise.resolve(json({ id: 's001', name: 'first', status: 'PASS', durationMs: 1, differences: [], logHits: [], approve: { state: 'none' } }))
    if (url.startsWith('/api/v1/sessions/s/scenarios/'))
      return Promise.resolve(json({ key: 'k', name: decodeURIComponent(url.split('/').pop() as string), file: 'f', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [] }, steps: [] }))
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

test('the five tab pages show the session tabs, a detail page does not', async () => {
  open(paths.runs('s'))
  expect(await screen.findByRole('heading', { name: 'Runs' })).toBeInTheDocument()
  const tabs = screen.getByRole('navigation', { name: 'p2.product' })
  expect(tabs).toHaveTextContent('OverviewScenariosNamesRunsSettings')
  expect(screen.getByRole('link', { name: 'Runs' })).toHaveAttribute('aria-current', 'page')
})

test('a detail page has the breadcrumb and no session tabs', async () => {
  open(paths.runStep('s', '1', 'k', 's001'))
  expect(await screen.findByRole('heading', { name: /first/ })).toBeInTheDocument()
  expect(screen.queryByRole('navigation', { name: 'p2.product' })).toBeNull()
  expect(screen.getByRole('navigation', { name: 'Breadcrumb' })).toBeInTheDocument()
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
  expect(await screen.findByRole('alert')).toHaveTextContent('session: no session with the id gone')
  expect(screen.getByRole('link', { name: 'Back to sessions' })).toBeInTheDocument()
})

test('an unknown address shows a failure page with a link home', async () => {
  open('/nothing/here')
  expect(await screen.findByRole('alert')).toHaveTextContent('This page does not exist.')
  expect(screen.getByRole('link', { name: 'Back to sessions' })).toHaveAttribute('href', '/')
})

test('a failing loader of a tab page keeps the session tabs and shows the error below them', async () => {
  open(paths.names('s'))
  expect(await screen.findByRole('alert')).toHaveTextContent('lint: file not readable')
  const tabs = screen.getByRole('navigation', { name: 'p2.product' })
  expect(tabs).toHaveTextContent('OverviewScenariosNamesRunsSettings')
  expect(tabs.compareDocumentPosition(screen.getByRole('alert')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

test('a slow navigation keeps the page, marks it busy and shows a quiet sign', async () => {
  const router = open(paths.session('s'))
  expect(await screen.findByRole('heading', { name: 'Overview' })).toBeInTheDocument()
  act(() => {
    void router.navigate(paths.run('s', 'slow'))
  })
  expect(screen.queryByRole('status', { name: 'Loading' })).toBeNull()
  expect(await screen.findByRole('status', { name: 'Loading' })).toBeInTheDocument()
  expect(screen.getByRole('heading', { name: 'Overview' })).toBeInTheDocument()
  expect(screen.getByRole('heading', { name: 'Overview' }).closest('[aria-busy]')).toHaveAttribute('aria-busy', 'true')
  await act(async () => {
    finishSlow()
  })
  expect(await screen.findByRole('heading', { name: 'No scenario ran' })).toBeInTheDocument()
  expect(screen.queryByRole('status', { name: 'Loading' })).toBeNull()
})

test('theEditRouteWinsOverTheStepRoute', async () => {
  fetchMock.mockImplementation((url: string) => {
    if (url === '/api/v1/sessions/s') return Promise.resolve(json(session))
    if (url === '/api/v1/sessions/s/scenarios/k/edit')
      return Promise.resolve(json({ version: 'v', scenario: { name: 'K', steps: [] }, golden: [], canSave: true }))
    return Promise.resolve(json({ error: `no answer for ${url}` }, 500))
  })
  const router = createMemoryRouter(routes, { initialEntries: ['/sessions/s/scenarios/k/edit'] })
  render(<RouterProvider router={router} />)
  expect(await screen.findByRole('heading', { level: 1, name: 'Edit K' })).toBeInTheDocument()
})

test('theEditRouteOfAKeyWithABlankAndANonAsciiCharacter', async () => {
  const key = 'orders create ü.json'
  expect(paths.scenarioEdit('s', key)).toBe('/sessions/s/scenarios/orders%20create%20%C3%BC.json/edit')
  fetchMock.mockImplementation((url: string) => {
    if (url === '/api/v1/sessions/s') return Promise.resolve(json(session))
    if (url === '/api/v1/sessions/s/scenarios/orders%20create%20%C3%BC.json/edit')
      return Promise.resolve(json({ version: 'v', scenario: { name: 'Orders', steps: [] }, golden: [], canSave: true }))
    return Promise.resolve(json({ error: `no answer for ${url}` }, 500))
  })
  const router = createMemoryRouter(routes, { initialEntries: [paths.scenarioEdit('s', key)] })
  render(<RouterProvider router={router} />)
  expect(await screen.findByRole('heading', { level: 1, name: 'Edit Orders' })).toBeInTheDocument()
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
  expect(streams).toHaveLength(1)
  expect(streams[0].url).toContain('/api/v1/sessions/s/record/events')
})
