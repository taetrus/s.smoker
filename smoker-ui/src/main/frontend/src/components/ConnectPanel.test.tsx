import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { forgetBuildChoices } from '../lib/buildChoice.ts'
import type { AppState } from '../types.ts'
import { detail, json, mockApi, open } from '../test-utils.tsx'

const SESSION = '/api/v1/sessions/s'
const PROCESSES = '/api/v1/app/processes'
const NO_PID = 4_000_000_000_000
const none: AppState = { available: true, state: 'none', own: false }
const two = [
  { pid: NO_PID, name: 'p2.product' },
  { pid: NO_PID + 1, name: 'spike.master' },
]

function show(list: () => Response, builds: object = { token: false, list: [] }, answers: Record<string, () => Response> = {}) {
  return mockApi({
    [SESSION]: () => json(detail({ app: none })),
    [`${SESSION}/builds`]: () => json(builds),
    [PROCESSES]: list,
    [`POST ${SESSION}/app/connect`]: () => json({}, 202),
    ...answers,
  })
}
const panel = () => screen.findByRole('group', { name: 'Connect to a running application' })
async function opened(user: ReturnType<typeof userEvent.setup>) {
  open('/sessions/s')
  await user.click(await within(await screen.findByRole('region', { name: 'Application' })).findByRole('button', { name: 'Connect…' }))
  return panel()
}
const posts = (f: ReturnType<typeof mockApi>) => f.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === 'POST')

beforeEach(() => forgetBuildChoices())
afterEach(() => vi.unstubAllGlobals())

it('the list shows pid and name', async () => {
  const user = userEvent.setup()
  show(() => json(two))
  const p = await opened(user)
  expect(await within(p).findByText(String(NO_PID))).toBeInTheDocument()
  expect(within(p).getByText('spike.master')).toBeInTheDocument()
  expect(within(p).getAllByRole('radio')).toHaveLength(2)
})

it('an empty list shows the hint', async () => {
  const user = userEvent.setup()
  show(() => json([]))
  const p = await opened(user)
  expect(await within(p).findByText('No Java process of this user. Start the application first.')).toBeInTheDocument()
})

it('Refresh reads the list again', async () => {
  const user = userEvent.setup()
  const f = show(() => json(two))
  const p = await opened(user)
  await within(p).findByText('spike.master')
  const reads = () => f.mock.calls.filter((c) => c[0] === PROCESSES).length
  const before = reads()
  await user.click(within(p).getByRole('button', { name: 'Refresh' }))
  await waitFor(() => expect(reads()).toBe(before + 1))
})

it('Connect is disabled until a row is selected', async () => {
  const user = userEvent.setup()
  show(() => json(two))
  const p = await opened(user)
  const connect = within(p).getByRole('button', { name: 'Connect' })
  expect(connect).toBeDisabled()
  await user.click(await within(p).findByRole('radio', { name: /spike\.master/ }))
  expect(connect).toBeEnabled()
})

it('Connect sends the pid and the build', async () => {
  const user = userEvent.setup()
  const builds = { token: true, default: { name: 'current', path: 'x', exists: true }, list: [{ name: 'second', modifiedAt: 5 }] }
  const f = show(() => json(two), builds)
  const p = await opened(user)
  await user.selectOptions(within(p).getByLabelText('Build of this application'), 'second')
  await user.click(await within(p).findByRole('radio', { name: /p2\.product/ }))
  await user.click(within(p).getByRole('button', { name: 'Connect' }))
  await waitFor(() => expect(posts(f)).toHaveLength(1))
  expect(posts(f)[0][0]).toBe(`${SESSION}/app/connect`)
  expect(JSON.parse(String((posts(f)[0][1] as RequestInit).body))).toEqual({ pid: NO_PID, build: 'second' })
  await waitFor(() => expect(screen.queryByRole('group', { name: 'Connect to a running application' })).toBeNull())
})

it('a session without a build list shows no select', async () => {
  const user = userEvent.setup()
  show(() => json(two))
  const p = await opened(user)
  await within(p).findByText('spike.master')
  expect(within(p).queryByRole('combobox')).toBeNull()
})

it('a refusal shows its text at the panel and the panel stays open', async () => {
  const user = userEvent.setup()
  show(() => json(two), undefined, { [`POST ${SESSION}/app/connect`]: () => json({ error: 'app: the process is not in the list' }, 400) })
  const p = await opened(user)
  await user.click(await within(p).findByRole('radio', { name: /p2\.product/ }))
  await user.click(within(p).getByRole('button', { name: 'Connect' }))
  expect(await within(p).findByRole('alert')).toHaveTextContent('the process is not in the list')
  expect(await panel()).toBeInTheDocument()
})

// Task 12 review C-1: after Connect the button is gone (state working); the focus goes to the line.
it('after a successful Connect the focus is on the line of the application', async () => {
  const user = userEvent.setup()
  let sent = false
  mockApi({
    [SESSION]: () => json(detail({ app: sent ? { available: true, state: 'working', busy: 'connect', own: false } : none })),
    [`${SESSION}/builds`]: () => json({ token: false, list: [] }),
    [PROCESSES]: () => json(two),
    [`POST ${SESSION}/app/connect`]: () => {
      sent = true
      return json({}, 202)
    },
  })
  const p = await opened(user)
  await user.click(await within(p).findByRole('radio', { name: /spike\.master/ }))
  await user.click(within(p).getByRole('button', { name: 'Connect' }))
  const line = await screen.findByRole('region', { name: 'Application' })
  await waitFor(() => expect(line).toHaveTextContent('Connecting…'))
  await waitFor(() => expect(line).toHaveFocus())
})
