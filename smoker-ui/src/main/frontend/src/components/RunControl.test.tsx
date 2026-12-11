import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import {
  detail,
  json,
  liveApi,
  liveScenario,
  liveState,
  mockApi,
  open,
  RUN_ID,
  runningDetail,
  runningSession,
  stubEventSource,
} from '../test-utils.tsx'

const RUN = `/api/v1/sessions/s/runs/${RUN_ID}`
const SESSION = '/api/v1/sessions/s'
let streams: ReturnType<typeof stubEventSource>

beforeEach(() => {
  streams = stubEventSource()
})
afterEach(() => {
  vi.unstubAllGlobals()
})

const bar = () => screen.getByRole('banner')
/** Waits for the top bar, then for the element in it. */
const inBar = async (role: string, options: { name: string | RegExp }) => within(await screen.findByRole('banner')).findByRole(role, options)
const posts = (fetchMock: { mock: { calls: unknown[][] } }) => fetchMock.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === 'POST')

async function liveAt(path = '/sessions/s', extra: Record<string, () => Response> = {}) {
  const api = liveApi(runningDetail(), extra)
  const router = open(path)
  await waitFor(() => expect(streams).toHaveLength(1))
  return { ...api, router, es: streams[0] }
}

// Overview.test.tsx: theRunButtonStartsARunAndOpensItsPage
it('Run all starts a run and opens its workbench', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi({
    [SESSION]: () => json(detail()),
    'POST /api/v1/sessions/s/runs': () => json({ id: RUN_ID }, 201),
    [RUN]: () => json({ error: 'stop here' }, 500),
  })
  const router = open('/sessions/s')
  await user.click(await inBar('button', { name: 'Run all' }))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe(`/sessions/s/runs/${RUN_ID}`))
  expect(posts(fetchMock)).toHaveLength(1)
  expect(JSON.parse(String((posts(fetchMock)[0][1] as RequestInit).body))).toEqual({})
  // The session data loads again, so the run control can see the new run.
  await vi.waitFor(() => expect(fetchMock.mock.calls.filter((c) => c[0] === SESSION).length).toBeGreaterThanOrEqual(2))
})

// Overview.test.tsx: theButtonDoesNotActWhileTheRequestIsOpen
it('theButtonDoesNotActWhileTheRequestIsOpen', async () => {
  let release: (r: Response) => void = () => {}
  const fetchMock = mockApi({
    [SESSION]: () => json(detail()),
    'POST /api/v1/sessions/s/runs': () => new Promise<Response>((resolve) => (release = resolve)) as unknown as Response,
    '/api/v1/sessions/s/runs/r1': () => json({ error: 'x' }, 500),
  })
  const router = open('/sessions/s')
  const button = await inBar('button', { name: 'Run all' })
  button.click()
  button.click()
  expect(posts(fetchMock)).toHaveLength(1)
  release(json({ id: 'r1' }, 201))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/runs/r1'))
  expect(posts(fetchMock)).toHaveLength(1)
})

// Overview.test.tsx: aRefusedStartShowsTheTextOfTheServerAndTheButtonWorksAgain (the text has no server prefix, spec section 13)
it('a refused start shows its reason', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi({
    [SESSION]: () => json(detail()),
    'POST /api/v1/sessions/s/runs': () => json({ error: 'run: a run is in progress' }, 409),
    '/api/v1/sessions/s/runs': () => json([]),
  })
  const router = open('/sessions/s')
  await user.click(await inBar('button', { name: 'Run all' }))
  expect((await screen.findByRole('alert')).textContent).toBe('a run is in progress')
  expect(router.state.location.pathname).toBe('/sessions/s')
  // The session loads again, so a run that started from a terminal shows in the top bar (final review M-2).
  await vi.waitFor(() => expect(fetchMock.mock.calls.filter((c) => c[0] === SESSION).length).toBeGreaterThanOrEqual(2))
  const button = within(bar()).getByRole('button', { name: 'Run all' })
  expect(button).toBeEnabled()
  await user.click(button)
  await vi.waitFor(() => expect(posts(fetchMock)).toHaveLength(2))
})

it('a stream that drops keeps the run control in progress', async () => {
  const { es } = await liveAt()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await inBar('link', { name: 'Running… 0/1' })
  es.error(true)
  await waitFor(() => expect(es.closed).toBe(true))
  const link = within(bar()).getByRole('link', { name: 'Running… 0/1' })
  // The sign of today shows at the link: a warn mark, the tooltip and the description.
  const sign = 'The live state is not available. The rows and the time are old. Reload this page to look again.'
  expect(link).toHaveAttribute('title', sign)
  expect(link).toHaveAccessibleDescription(sign)
  expect(link.querySelector('[data-mark]')).toBeNull()
  expect(screen.queryAllByRole('button', { name: 'Run all' }).filter((b) => !(b as HTMLButtonElement).disabled)).toHaveLength(0)
})

it('after ten loads the top bar shows the sign of the run page on another view (final review M-3)', async () => {
  const { es } = await liveAt('/sessions/s')
  es.state(liveState([liveScenario('a', { state: 'done', status: 'PASS' })]))
  await inBar('link', { name: 'Running… 1/1' })
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  try {
    es.end()
    for (let i = 0; i < 40; i++) await act(async () => { await vi.advanceTimersByTimeAsync(1000) })
  } finally {
    vi.useRealTimers()
  }
  const link = within(bar()).getByRole('link', { name: /^Running…/ })
  const sign = 'The run did not end yet. Reload this page to look again.'
  expect(link).toHaveAttribute('title', sign)
  expect(link).toHaveAccessibleDescription(sign)
  expect(link.querySelector('[data-mark]')).toBeNull()
})

it('Run all is the primary button on the workplace only', async () => {
  mockApi({
    [SESSION]: () => json(detail()),
    '/api/v1/sessions/s/runs': () => json([]),
  })
  const router = open('/sessions/s')
  expect(await inBar('button', { name: 'Run all' })).toHaveClass('btn--primary')
  await act(() => router.navigate('/sessions/s/runs'))
  await screen.findByRole('heading', { name: 'Runs' })
  expect(within(bar()).getByRole('button', { name: 'Run all' })).not.toHaveClass('btn--primary')
})

it('shows Running… 1/3 with a link to the run', async () => {
  const { es } = await liveAt()
  es.state(liveState([liveScenario('a', { state: 'done', status: 'PASS' }), liveScenario('b', { state: 'running' }), liveScenario('c')]))
  const link = await inBar('link', { name: 'Running… 1/3' })
  expect(link).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}`)
  expect(link.querySelector('[data-mark="ring"].pulse')).not.toBeNull()
  expect(within(bar()).queryByRole('button', { name: 'Run all' })).toBeNull()
})

// Overview.test.tsx: aRunOfThisSessionShowsTheLinkAndNoButton. Before the first state the count is not known.
it('aRunOfThisSessionShowsTheLinkAndNoButton', async () => {
  await liveAt()
  expect(await inBar('link', { name: 'Running…' })).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}`)
  expect(within(bar()).queryByRole('button', { name: 'Run all' })).toBeNull()
})

// RunLive.test.tsx: stopAsksInPlace. The question opens below the control; after `Stop` the focus goes to the link of the run.
it('Stop run asks, sends the request, and gives the focus to the link', async () => {
  const user = userEvent.setup()
  const { es, fetchMock } = await liveAt(`/sessions/s/runs/${RUN_ID}`, { [`POST ${RUN}/stop`]: () => json({}, 202) })
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  const open = await inBar('button', { name: 'Stop run' })
  expect(open).toHaveAttribute('aria-expanded', 'false')
  await user.click(open)
  expect(open).toHaveAttribute('aria-expanded', 'true')
  const group = screen.getByRole('group', { name: 'Stop this run?' })
  expect(group).toHaveTextContent('Stop this run?')
  expect(within(group).getByRole('button', { name: 'Stop' })).toHaveFocus()

  await user.click(within(group).getByRole('button', { name: 'Continue' }))
  expect(screen.queryByRole('group', { name: 'Stop this run?' })).toBeNull()
  expect(screen.getByRole('button', { name: 'Stop run' })).toHaveFocus()
  expect(posts(fetchMock)).toHaveLength(0)

  await user.click(screen.getByRole('button', { name: 'Stop run' }))
  await user.click(screen.getByRole('button', { name: 'Stop' }))
  expect(fetchMock.mock.calls.filter((c) => c[0] === `${RUN}/stop` && (c[1] as RequestInit | undefined)?.method === 'POST')).toHaveLength(1)
  await waitFor(() => expect(screen.queryByRole('button', { name: /^Stop/ })).toBeNull())
  expect(within(bar()).getByRole('link', { name: 'Running… 0/1' })).toHaveFocus()
  expect(screen.getByTestId('runline')).toHaveTextContent('Stopping…')
})

it('Escape closes the question and gives the focus back to Stop run', async () => {
  const user = userEvent.setup()
  const { es } = await liveAt()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await user.click(await inBar('button', { name: 'Stop run' }))
  expect(screen.getByRole('button', { name: 'Stop' })).toHaveFocus()
  await user.keyboard('{Escape}')
  expect(screen.queryByRole('group', { name: 'Stop this run?' })).toBeNull()
  expect(screen.getByRole('button', { name: 'Stop run' })).toHaveFocus()
})

it('noStopButtonWhenTheStopWasRequestedBeforeTheLoad', async () => {
  const { es } = await liveAt(`/sessions/s/runs/${RUN_ID}`)
  es.state(liveState([liveScenario('a', { state: 'running' })], { stopRequested: true }))
  await screen.findByText(/Stopping…/)
  expect(screen.queryByRole('button', { name: 'Stop run' })).toBeNull()
})

it('aRefusedStopShowsTheServerTextAndKeepsThePage', async () => {
  const user = userEvent.setup()
  const { es } = await liveAt(`/sessions/s/runs/${RUN_ID}`, { [`POST ${RUN}/stop`]: () => json({ error: 'The run has ended.' }, 409) })
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await user.click(await inBar('button', { name: 'Stop run' }))
  await user.click(screen.getByRole('button', { name: 'Stop' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('The run has ended.')
  expect(screen.getByRole('button', { name: 'Stop run' })).toBeInTheDocument()
  expect(within(screen.getByRole('navigation', { name: 'Scenarios' })).getByText('a')).toBeInTheDocument()
})

it('noStopButtonAfterEnd', async () => {
  const { es, fetchMock } = await liveAt(`/sessions/s/runs/${RUN_ID}`)
  es.state(liveState([liveScenario('a', { state: 'done', status: 'PASS' })]))
  await screen.findByText('Finishing…')
  expect(screen.getByRole('button', { name: 'Stop run' })).toBeInTheDocument()
  fetchMock.mockImplementation(() => new Promise(() => {}))
  es.end()
  expect(screen.queryByRole('button', { name: 'Stop run' })).toBeNull()
})

// Overview.test.tsx: aRecordingInProgressShowsTheLineAndRunIsNotAvailable
it('a recording in progress disables Run all and shows the text of today', async () => {
  mockApi({
    [SESSION]: () =>
      json(detail({
        run: { canRun: false, reason: 'activeRecord', activeRecord: { sessionId: 's', sessionName: 'p2.product', key: 'orders create' } },
        record: { canRecord: false, reason: 'active', activeRecord: { sessionId: 's', sessionName: 'p2.product', key: 'orders create' } },
      })),
  })
  open('/sessions/s')
  expect(await inBar('button', { name: 'Run all' })).toBeDisabled()
  expect(within(bar()).getByRole('link', { name: 'A recording is in progress.' })).toHaveAttribute('href', '/sessions/s/record')
  expect(streams).toHaveLength(0)
})

// Overview.test.tsx: aRunOfAnotherSessionNamesIt
it('aRunOfAnotherSessionNamesIt', async () => {
  mockApi({ [SESSION]: () => json(detail({ run: { canRun: false, reason: 'active', activeRun: { sessionId: 'p1', sessionName: 'p1', runId: 'r7' } } })) })
  open('/sessions/s')
  expect(await inBar('button', { name: 'Run all' })).toBeDisabled()
  expect(within(bar()).getByRole('link', { name: 'A run of p1 is in progress.' })).toHaveAttribute('href', '/sessions/p1/runs/r7')
  expect(streams).toHaveLength(0)
})

// Overview.test.tsx: withoutAnAgentJarTheHintShows (spec 8.2: the reason is a tooltip of the control)
it('withoutAnAgentJarRunIsDisabledWithItsReason', async () => {
  mockApi({ [SESSION]: () => json(detail({ run: { canRun: false, reason: 'noAgent' } })) })
  open('/sessions/s')
  const button = await inBar('button', { name: 'Run all' })
  expect(button).toBeDisabled()
  expect(button).toHaveAttribute('title', 'The server does not know the agent jar. Start ui with --agent <path of smoker-agent.jar>.')
})

it('anInvalidSessionHasADisabledRunWithItsReason', async () => {
  mockApi({ [SESSION]: () => json(detail({ run: { canRun: false, reason: 'invalid' } })) })
  open('/sessions/s')
  const button = await inBar('button', { name: 'Run all' })
  expect(button).toBeDisabled()
  expect(button).toHaveAttribute('title', 'The session files are not valid.')
})

const BUILDS = '/api/v1/sessions/s/builds'
const withBuilds = (builds: object) => ({
  [SESSION]: () => json(detail()),
  [BUILDS]: () => json(builds),
  'POST /api/v1/sessions/s/runs': () => json({ id: RUN_ID }, 201),
  [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json({ error: 'stop here' }, 500),
})
const list = [
  { name: '4711', modifiedAt: 1000 },
  { name: '4712', modifiedAt: 2000 },
]

it('Run all sends the chosen build', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi(withBuilds({ token: true, default: { name: 'cur', path: 'p', exists: true }, list }))
  open('/sessions/s')
  await user.selectOptions(await within(await screen.findByRole('banner')).findByLabelText('Build'), '4712')
  await user.click(await inBar('button', { name: 'Run all' }))
  await vi.waitFor(() => expect(posts(fetchMock)).toHaveLength(1))
  expect(JSON.parse(String((posts(fetchMock)[0][1] as RequestInit).body))).toEqual({ build: '4712' })
})

it('Run all with the default sends no build', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi(withBuilds({ token: true, default: { name: 'cur', path: 'p', exists: true }, list }))
  open('/sessions/s')
  await user.click(await inBar('button', { name: 'Run all' }))
  await vi.waitFor(() => expect(posts(fetchMock)).toHaveLength(1))
  expect(JSON.parse(String((posts(fetchMock)[0][1] as RequestInit).body))).toEqual({})
})

it('no build disables Run all with the reason', async () => {
  mockApi(withBuilds({ token: true, list: [] }))
  open('/sessions/s')
  expect(await inBar('button', { name: 'Run all' })).toBeDisabled()
  expect(within(bar()).getByText('No build: set a build folder in Settings.')).toBeInTheDocument()
})

it('a 400 with the field build shows its text beside Run all', async () => {
  const user = userEvent.setup()
  mockApi({
    ...withBuilds({ token: true, default: { name: 'cur', path: 'p', exists: true }, list }),
    'POST /api/v1/sessions/s/runs': () => json({ error: 'run: the build 9 is not in the list', field: 'build' }, 400),
  })
  open('/sessions/s')
  await user.click(await inBar('button', { name: 'Run all' }))
  expect((await within(await screen.findByRole('banner')).findByRole('alert')).textContent).toBe('the build 9 is not in the list')
})

it.each([
  ['with a default', { name: 'cur', path: 'p', exists: true }, {}],
  ['without a default', undefined, { build: '4712' }],
])('a build that left the list is no longer sent (%s)', async (_n, def, expected) => {
  const user = userEvent.setup()
  let builds: object = { token: true, ...(def ? { default: def } : {}), list }
  const fetchMock = mockApi({ ...withBuilds(builds), [SESSION]: () => json(detail()), [BUILDS]: () => json(builds) })
  const router = open('/sessions/s')
  await user.selectOptions(await within(await screen.findByRole('banner')).findByLabelText('Build'), '4711')
  builds = { token: true, ...(def ? { default: def } : {}), list: [list[1]] }
  await act(() => router.revalidate())
  await waitFor(() => expect((within(bar()).getByLabelText('Build') as HTMLSelectElement).value).toBe(def ? '' : '4712'))
  await user.click(await inBar('button', { name: 'Run all' }))
  await vi.waitFor(() => expect(posts(fetchMock)).toHaveLength(1))
  expect(JSON.parse(String((posts(fetchMock)[0][1] as RequestInit).body))).toEqual(expected)
})

it.each([
  ['a failed read of the builds', () => json({ error: 'boom' }, 500)],
  ['a token that left the suite', () => json({ token: false, list: [] })],
])('after %s the old choice is not sent (WP-14 final review M-1)', async (_n, later) => {
  const user = userEvent.setup()
  let builds: () => Response = () => json({ token: true, default: { name: 'cur', path: 'p', exists: true }, list })
  const fetchMock = mockApi({ ...withBuilds({}), [BUILDS]: () => builds() })
  const router = open('/sessions/s')
  await user.selectOptions(await within(await screen.findByRole('banner')).findByLabelText('Build'), '4711')
  builds = later
  await act(() => router.revalidate())
  await waitFor(() => expect(within(bar()).queryByLabelText('Build')).toBeNull())
  await user.click(await inBar('button', { name: 'Run all' }))
  await vi.waitFor(() => expect(posts(fetchMock)).toHaveLength(1))
  expect(JSON.parse(String((posts(fetchMock)[0][1] as RequestInit).body))).toEqual({})
})

it('the reason machine shows its text', async () => {
  mockApi({ [SESSION]: () => json(detail({ run: { canRun: false, reason: 'machine' } })) })
  open('/sessions/s')
  const button = await inBar('button', { name: 'Run all' })
  expect(button).toBeDisabled()
  expect(button).toHaveAttribute('title', 'This machine is in use.')
  expect(within(bar()).getByText('This machine is in use.')).toBeInTheDocument()
})

// WP-15, R-84 (spec 10.3): the run control with a running application.
// Today at 13:02 local time: a fixed date shows as "yesterday" after midnight and breaks the expected text.
const SINCE = (() => { const d = new Date(); d.setHours(13, 2, 0, 0); return d.toISOString() })()
const ownApp = (extra: Record<string, unknown> = {}) => ({
  available: true, state: 'running' as const, kind: 'started' as const, own: true, session: { id: 's', name: 'p2.product' }, since: SINCE, build: 'second', ...extra,
})
const APP_BUILDS = { token: true, default: { name: 'current', path: 'x', exists: true }, list: [{ name: 'second', modifiedAt: 5 }] }

it('an own running application hides the build select and shows In the running application', async () => {
  mockApi({
    [SESSION]: () => json(detail({ run: { canRun: true, running: true }, app: ownApp() })),
    [`${SESSION}/builds`]: () => json(APP_BUILDS),
  })
  open('/sessions/s')
  const run = await inBar('button', { name: 'Run all' })
  expect(run).toBeEnabled()
  expect(within(bar()).queryByRole('combobox')).toBeNull()
  expect(bar().querySelector('.runctl__app')).toHaveTextContent('In the running application second')
})

it('an own running application without a build name shows only In the running application', async () => {
  mockApi({
    [SESSION]: () => json(detail({ run: { canRun: true, running: true }, app: ownApp({ kind: 'connected', build: undefined }) })),
    [`${SESSION}/builds`]: () => json({ token: false, list: [] }),
  })
  open('/sessions/s')
  await inBar('button', { name: 'Run all' })
  expect(within(bar()).getByText('In the running application')).toBeInTheDocument()
})

it('a start then sends no build', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi({
    [SESSION]: () => json(detail({ run: { canRun: true, running: true }, app: ownApp() })),
    [`${SESSION}/builds`]: () => json({ token: true, list: [{ name: 'second', modifiedAt: 5 }] }),
    'POST /api/v1/sessions/s/runs': () => json({ id: RUN_ID }, 201),
    [RUN]: () => json({ error: 'stop here' }, 500),
  })
  open('/sessions/s')
  await user.click(await inBar('button', { name: 'Run all' }))
  await vi.waitFor(() => expect(posts(fetchMock)).toHaveLength(1))
  expect(JSON.parse(String((posts(fetchMock)[0][1] as RequestInit).body))).toEqual({})
})

it('a foreign running application disables Run all with the reason An application of the session "walk" is running.', async () => {
  mockApi({
    [SESSION]: () =>
      json(detail({ run: { canRun: false, reason: 'application' }, app: { available: true, state: 'running', kind: 'started', own: false, session: { id: 'w', name: 'walk' } } })),
    [`${SESSION}/builds`]: () => json({ token: false, list: [] }),
  })
  open('/sessions/s')
  const run = await inBar('button', { name: 'Run all' })
  expect(run).toBeDisabled()
  const reason = 'An application of the session "walk" is running.'
  expect(run).toHaveAttribute('title', reason)
  expect(within(bar()).getByText(reason)).toBeInTheDocument()
})

it('a held lock without a record disables Run all with its own reason', async () => {
  mockApi({
    [SESSION]: () => json(detail({ run: { canRun: false, reason: 'application' }, app: { available: true, state: 'held', own: false } })),
    [`${SESSION}/builds`]: () => json({ token: false, list: [] }),
  })
  open('/sessions/s')
  const run = await inBar('button', { name: 'Run all' })
  expect(run).toBeDisabled()
  const reason = 'An application holds the application lock and has no record.'
  expect(run).toHaveAttribute('title', reason)
  expect(within(bar()).getByText(reason)).toBeInTheDocument()
})

it('the stop question has The application stays open. only for a run with application', async () => {
  const user = userEvent.setup()
  const own = { [SESSION]: () => json(runningSession({ run: { canRun: false, reason: 'active', running: true, activeRun: { sessionId: 's', sessionName: 'p2.product', runId: RUN_ID } } })) }
  const first = await liveAt('/sessions/s', own)
  first.es.state(liveState([liveScenario('a', { state: 'running' })]))
  await user.click(await inBar('button', { name: 'Stop run' }))
  expect(screen.getByRole('group', { name: 'Stop this run?' })).toHaveTextContent('The application stays open.')
})

it('the stop question of a fresh run has no sentence about the application', async () => {
  const user = userEvent.setup()
  const { es } = await liveAt()
  es.state(liveState([liveScenario('a', { state: 'running' })]))
  await user.click(await inBar('button', { name: 'Stop run' }))
  expect(screen.getByRole('group', { name: 'Stop this run?' })).not.toHaveTextContent('The application stays open.')
})
