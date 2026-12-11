import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { forgetBuildChoices } from '../lib/buildChoice.ts'
import type { AppState, SessionDetail } from '../types.ts'
import { detail, json, mockApi, open, stubEventSource } from '../test-utils.tsx'

const SESSION = '/api/v1/sessions/s'
const NO_PID = 4_000_000_000_000
// Today at 13:02 local time: a fixed date shows as "yesterday" after midnight and breaks the expected text.
const SINCE = (() => { const d = new Date(); d.setHours(13, 2, 0, 0); return d.toISOString() })()

const app = (extra: Partial<AppState> = {}): AppState => ({ available: true, state: 'none', own: false, ...extra })
const started = (extra: Partial<AppState> = {}) =>
  app({ state: 'running', kind: 'started', own: true, session: { id: 's', name: 'p2.product' }, since: SINCE, build: 'default', ...extra })
const connected = (extra: Partial<AppState> = {}) =>
  app({ state: 'running', kind: 'connected', own: true, session: { id: 's', name: 'p2.product' }, since: SINCE, pid: NO_PID, name: 'p2.product', ...extra })

type Posts = Record<string, () => Response>
function show(a: AppState | undefined, extra: Partial<SessionDetail> = {}, posts: Posts = {}) {
  const d = detail({ ...(a ? { app: a } : {}), ...extra })
  return mockApi({
    [SESSION]: () => json(d),
    [`${SESSION}/builds`]: () => json({ token: false, list: [] }),
    'POST /api/v1/app/close': () => json({}, 202),
    'POST /api/v1/app/disconnect': () => json({}, 202),
    'POST /api/v1/app/restart': () => json({}, 202),
    [`POST ${SESSION}/app/start`]: () => json({}, 202),
    ...posts,
  })
}
const line = () => screen.findByRole('region', { name: 'Application' })
const inLine = async (name: string) => within(await line()).findByRole('button', { name })
const posts = (f: ReturnType<typeof mockApi>) => f.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === 'POST')

beforeEach(() => {
  forgetBuildChoices()
  stubEventSource()
})
afterEach(() => vi.unstubAllGlobals())

it('without a kept application the line says that each job starts its own, with Start and Connect', async () => {
  show(app())
  open('/sessions/s')
  expect(await line()).toHaveTextContent('Starts with each run and recording')
  // the application of a run or of a recording is on the screen then: the line does not say that none runs
  expect(await line()).not.toHaveTextContent('Not running')
  expect(await inLine('Start and keep running')).toBeEnabled()
  expect(await inLine('Connect…')).toBeEnabled()
})

it('Start and keep running sends the build of the build choice', async () => {
  const user = userEvent.setup()
  const f = show(app(), {}, {})
  f.mockImplementation((url: string, init?: RequestInit) => {
    if (url === `${SESSION}/builds`) return Promise.resolve(json({ token: true, default: { name: 'current', path: 'x', exists: true }, list: [{ name: 'second', modifiedAt: 5 }] }))
    if (url === SESSION) return Promise.resolve(json(detail({ app: app() })))
    if (init?.method === 'POST') return Promise.resolve(json({}, 202))
    return Promise.resolve(json({ error: 'x' }, 500))
  })
  open('/sessions/s')
  await user.selectOptions(await screen.findByRole('combobox'), 'second')
  await user.click(await inLine('Start and keep running'))
  await waitFor(() => expect(posts(f)).toHaveLength(1))
  expect(posts(f)[0][0]).toBe(`${SESSION}/app/start`)
  expect(JSON.parse(String((posts(f)[0][1] as RequestInit).body))).toEqual({ build: 'second' })
})

it('starting shows no button', async () => {
  show(app({ state: 'working', busy: 'start' }))
  open('/sessions/s')
  expect(await line()).toHaveTextContent('Starting…')
  expect(within(await line()).queryAllByRole('button')).toHaveLength(0)
})

it('restarting shows Restarting…', async () => {
  show(app({ state: 'working', busy: 'restart', kind: 'started', own: true }))
  open('/sessions/s')
  expect(await line()).toHaveTextContent('Restarting…')
  expect(within(await line()).queryAllByRole('button')).toHaveLength(0)
})

it('a started application shows Restart and Close', async () => {
  show(started())
  open('/sessions/s')
  expect(await line()).toHaveTextContent(/Running · started here 13:02 · build default/)
  expect(await inLine('Restart')).toBeEnabled()
  expect(await inLine('Close')).toBeEnabled()
})

it('a connected application shows the pid, the name, Restart and Disconnect', async () => {
  show(connected())
  open('/sessions/s')
  expect(await line()).toHaveTextContent(new RegExp(`Running · connected 13:02 · pid ${NO_PID} · p2.product`))
  expect(await inLine('Restart')).toBeEnabled()
  expect(await inLine('Disconnect')).toBeEnabled()
})

it('the application of another session shows a link and no button', async () => {
  show(started({ own: false, session: { id: 'walk', name: 'walk' } }))
  open('/sessions/s')
  const l = await line()
  expect(l).toHaveTextContent('Running for the session "walk"')
  expect(within(l).getByRole('link', { name: 'walk' })).toHaveAttribute('href', '/sessions/walk')
  expect(within(l).queryAllByRole('button')).toHaveLength(0)
})

it('a lock held without a record shows its text, how to leave it, and no button', async () => {
  show(app({ state: 'held' }))
  open('/sessions/s')
  const l = await line()
  expect(l).toHaveTextContent('Held without a record')
  expect(l).toHaveTextContent('End that application, or run app disconnect --pid <pid> on the command line.')
  expect(within(l).queryAllByRole('button')).toHaveLength(0)
  expect(within(l).queryByText('Starts with each run and recording')).toBeNull()
})

it('ended shows Clean up, and the click sends close without a question', async () => {
  const user = userEvent.setup()
  const f = show(started({ state: 'ended' }))
  open('/sessions/s')
  expect(await line()).toHaveTextContent('Ended · started here 13:02')
  await user.click(await inLine('Clean up'))
  await waitFor(() => expect(posts(f)).toHaveLength(1))
  expect(posts(f)[0][0]).toBe('/api/v1/app/close')
  expect(screen.queryByRole('group', { name: /Close the application/ })).toBeNull()
})

it('Close asks its question, and Cancel sends nothing', async () => {
  const user = userEvent.setup()
  const f = show(started())
  open('/sessions/s')
  await user.click(await inLine('Close'))
  const q = await screen.findByRole('group', { name: 'Close the application? The after commands run.' })
  await user.click(within(q).getByRole('button', { name: 'Cancel' }))
  expect(posts(f)).toHaveLength(0)
  await user.click(await inLine('Close'))
  await user.click(within(await screen.findByRole('group', { name: /Close the application/ })).getByRole('button', { name: 'Close' }))
  await waitFor(() => expect(posts(f)).toHaveLength(1))
  expect(posts(f)[0][0]).toBe('/api/v1/app/close')
})

it('Disconnect asks its question', async () => {
  const user = userEvent.setup()
  const f = show(connected())
  open('/sessions/s')
  await user.click(await inLine('Disconnect'))
  const q = await screen.findByRole('group', { name: 'Disconnect? The application stays open.' })
  await user.click(within(q).getByRole('button', { name: 'Disconnect' }))
  await waitFor(() => expect(posts(f)).toHaveLength(1))
  expect(posts(f)[0][0]).toBe('/api/v1/app/disconnect')
})

it('Restart of a started application asks its question', async () => {
  const user = userEvent.setup()
  const f = show(started())
  open('/sessions/s')
  await user.click(await inLine('Restart'))
  const q = await screen.findByRole('group', { name: 'Restart the application? The tool ends it and starts it again.' })
  await user.click(within(q).getByRole('button', { name: 'Restart' }))
  await waitFor(() => expect(posts(f)).toHaveLength(1))
  expect(posts(f)[0][0]).toBe('/api/v1/app/restart')
})

it('Restart of a connected application names the pid in the question', async () => {
  const user = userEvent.setup()
  show(connected())
  open('/sessions/s')
  await user.click(await inLine('Restart'))
  const q = await screen.findByRole('group', { name: /End this application and start it with the tool\?/ })
  expect(q).toHaveTextContent(
    `The tool ends the process ${NO_PID}, by force when it does not answer. Then it starts the application of the session.`,
  )
})

it('the buttons are disabled during a run, with the reason', async () => {
  show(app(), { run: { canRun: false, reason: 'active', activeRun: { sessionId: 's', sessionName: 'p2', runId: 'r1' } } })
  open('/sessions/s')
  const start = await inLine('Start and keep running')
  expect(start).toBeDisabled()
  expect(await inLine('Connect…')).toBeDisabled()
  expect(start).toHaveAccessibleDescription('A run is in progress.')
})

it('during a run without a kept application the line names the application of the run', async () => {
  show(app(), { run: { canRun: false, reason: 'active', activeRun: { sessionId: 's', sessionName: 'p2', runId: 'r1' } } })
  open('/sessions/s')
  expect(await line()).toHaveTextContent('Started by the run')
  expect(await line()).not.toHaveTextContent('Starts with each run and recording')
})

it('during a recording without a kept application the line names the application of the recording', async () => {
  show(app(), { run: { canRun: false, reason: 'activeRecord' } })
  open('/sessions/s')
  expect(await line()).toHaveTextContent('Started by the recording')
})

it('a job of another starter keeps the text of the line without a kept application', async () => {
  show(app(), { run: { canRun: false, reason: 'machine' } })
  open('/sessions/s')
  expect(await line()).toHaveTextContent('Starts with each run and recording')
})

it('the buttons are disabled during a recording, with the reason', async () => {
  show(started(), { run: { canRun: false, reason: 'activeRecord' } })
  open('/sessions/s')
  const close = await inLine('Close')
  expect(close).toBeDisabled()
  expect(close).toHaveAccessibleDescription('A recording is in progress.')
})

it('the last error shows as a warn text', async () => {
  show(app({ lastError: 'app: the application did not start' }))
  open('/sessions/s')
  expect(await screen.findByText('the application did not start')).toBeInTheDocument()
})

it('not available shows the hint and no button', async () => {
  show(app({ available: false }))
  open('/sessions/s')
  expect(await line()).toHaveTextContent('Not available: the tool needs a JDK, not a JRE.')
  expect(within(await line()).queryAllByRole('button')).toHaveLength(0)
})

it('the line is absent when the detail has no app part', async () => {
  show(undefined)
  open('/sessions/s')
  await screen.findByRole('banner')
  await waitFor(() => expect(screen.getByRole('main')).toBeInTheDocument())
  expect(screen.queryByRole('region', { name: 'Application' })).toBeNull()
})

// Task 12 review C-1: after a request the button is gone (state working); the focus goes to the line, not to the body.
it.each([
  ['Close', started(), 'close'],
  ['Disconnect', connected(), 'disconnect'],
  ['Restart', started(), 'restart'],
])('after %s is confirmed the focus is on the line, not on the body', async (name, before, busy) => {
  const user = userEvent.setup()
  let sent = false
  mockApi({
    [SESSION]: () => json(detail({ app: sent ? app({ state: 'working', busy: busy as AppState['busy'] }) : before })),
    [`${SESSION}/builds`]: () => json({ token: false, list: [] }),
    [`POST /api/v1/app/${busy}`]: () => {
      sent = true
      return json({}, 202)
    },
  })
  open('/sessions/s')
  await user.click(await inLine(name))
  await user.click(within(await screen.findByRole('group', { name: /^(Close the application|Disconnect\?|Restart the application|End this application)/ })).getByRole('button', { name }))
  await waitFor(() => expect(within(screen.getByRole('region', { name: 'Application' })).queryAllByRole('button')).toHaveLength(0))
  await waitFor(() => expect(screen.getByRole('region', { name: 'Application' })).toHaveFocus())
})

// Final review M-10: the focus that a request asked for is not kept for a later state change.
it('a later state change does not take the focus when the request left the line as it was', async () => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
  try {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime })
    let later = false
    const state = () => (later ? app({ state: 'working', busy: 'close' }) : started())
    mockApi({
      [SESSION]: () => json(detail({ app: state() })),
      '/api/v1/app': () => json(state()),
      [`${SESSION}/builds`]: () => json({ token: false, list: [] }),
      'POST /api/v1/app/close': () => json({}, 202), // the reload still shows the buttons
    })
    open('/sessions/s')
    await user.click(await inLine('Close'))
    await user.click(within(await screen.findByRole('group', { name: /^Close the application/ })).getByRole('button', { name: 'Close' }))
    await waitFor(() => expect(screen.queryByRole('group', { name: /^Close the application/ })).toBeNull())
    await user.click(document.body) // the user goes elsewhere
    expect(document.body).toHaveFocus()
    later = true
    await act(async () => {
      await vi.advanceTimersByTimeAsync(4100)
    })
    await waitFor(() => expect(within(screen.getByRole('region', { name: 'Application' })).queryAllByRole('button')).toHaveLength(0))
    expect(screen.getByRole('region', { name: 'Application' })).not.toHaveFocus()
  } finally {
    vi.useRealTimers()
  }
})

it('after Clean up the focus is on the line', async () => {
  const user = userEvent.setup()
  let sent = false
  mockApi({
    [SESSION]: () => json(detail({ app: sent ? app({ state: 'working', busy: 'close' }) : started({ state: 'ended' }) })),
    [`${SESSION}/builds`]: () => json({ token: false, list: [] }),
    'POST /api/v1/app/close': () => {
      sent = true
      return json({}, 202)
    },
  })
  open('/sessions/s')
  await user.click(await inLine('Clean up'))
  await waitFor(() => expect(screen.getByRole('region', { name: 'Application' })).toHaveFocus())
})

// Task 12 review C-2: a connected application without a pid leaves the pid out.
it('Restart of a connected application without a pid leaves the pid out of the question', async () => {
  const user = userEvent.setup()
  show(connected({ pid: undefined }))
  open('/sessions/s')
  await user.click(await inLine('Restart'))
  const q = await screen.findByRole('group', { name: /End this application and start it with the tool\?/ })
  expect(q).toHaveTextContent('The tool ends the process, by force when it does not answer.')
  expect(q).not.toHaveTextContent('process ,')
})

// Audit WP-15: Cancel of a question puts the focus back on the button that opened it (it went to the body).
it.each([
  ['Close', started()],
  ['Disconnect', connected()],
  ['Restart', started()],
])('Cancel of the question of %s returns the focus to its button', async (name, before) => {
  const user = userEvent.setup()
  show(before)
  open('/sessions/s')
  await user.click(await inLine(name))
  await user.click(within(await screen.findByRole('group', { name: /^(Close the application|Disconnect\?|Restart the application|End this application)/ })).getByRole('button', { name: 'Cancel' }))
  await waitFor(() => expect(within(screen.getByRole('region', { name: 'Application' })).getByRole('button', { name })).toHaveFocus())
})
