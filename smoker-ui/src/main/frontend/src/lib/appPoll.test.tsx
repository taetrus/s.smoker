import { act, render } from '@testing-library/react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { json } from '../test-utils.tsx'
import { useAppPoll } from './appPoll.ts'

let loads = 0
let reads: Array<() => Response | Promise<Response>> = []
let fetchMock: ReturnType<typeof vi.fn>
const appReads = () => fetchMock.mock.calls.filter((c) => c[0] === '/api/v1/app').length

function Probe() {
  useAppPoll()
  return <p>probe</p>
}

function setHidden(hidden: boolean) {
  Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => (hidden ? 'hidden' : 'visible') })
}

async function mount() {
  const router = createMemoryRouter([{ path: '/', loader: () => {
    loads++
    return null
  }, element: <Probe /> }])
  render(<RouterProvider router={router} />)
  await act(async () => {
    await vi.advanceTimersByTimeAsync(0)
  })
}
const tick = (ms = 4000) =>
  act(async () => {
    await vi.advanceTimersByTimeAsync(ms)
  })

beforeEach(() => {
  loads = 0
  reads = []
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval', 'setTimeout', 'clearTimeout'] })
  fetchMock = vi.fn((url: string) => {
    if (url !== '/api/v1/app') return Promise.resolve(json({}, 500))
    const next = reads.length > 1 ? reads.shift()! : reads[0]
    return Promise.resolve(next())
  })
  vi.stubGlobal('fetch', fetchMock)
  setHidden(false)
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  setHidden(false)
})

it('a changed answer revalidates one time', async () => {
  reads = [() => json({ available: true, state: 'none' }), () => json({ available: true, state: 'running' })]
  await mount()
  expect(loads).toBe(1)
  await tick()
  expect(loads).toBe(2)
  await tick()
  expect(loads).toBe(2)
})

it('the same answer does not revalidate', async () => {
  reads = [() => json({ available: true, state: 'none' })]
  await mount()
  await tick(12000)
  expect(appReads()).toBeGreaterThan(2)
  expect(loads).toBe(1)
})

it('a failed read is ignored and keeps the last answer', async () => {
  // none, a failure, then the same text as before: the failure must not count as a change and must not reset the last answer.
  reads = [() => json({ available: true, state: 'none' }), () => json({ error: 'x' }, 500), () => json({ available: true, state: 'none' })]
  await mount()
  await tick(8000)
  expect(appReads()).toBeGreaterThanOrEqual(3)
  expect(loads).toBe(1)
})

it('a failed read between two different answers still revalidates one time', async () => {
  reads = [() => json({ available: true, state: 'none' }), () => json({ error: 'x' }, 500), () => json({ available: true, state: 'running' })]
  await mount()
  await tick(8000)
  expect(loads).toBe(2)
})

it('an unmount stops the timer', async () => {
  reads = [() => json({ available: true, state: 'none' })]
  const router = createMemoryRouter([{ path: '/', element: <Probe /> }])
  const { unmount } = render(<RouterProvider router={router} />)
  await act(async () => {
    await vi.advanceTimersByTimeAsync(0)
  })
  const before = appReads()
  unmount()
  await tick(12000)
  expect(appReads()).toBe(before)
})

it('a hidden document makes no request', async () => {
  setHidden(true)
  reads = [() => json({ available: true, state: 'none' })]
  await mount()
  await tick(12000)
  expect(appReads()).toBe(0)
})

it('no second read starts while one runs', async () => {
  reads = [() => new Promise<Response>(() => {}) as unknown as Response]
  await mount()
  await tick(12000)
  expect(appReads()).toBe(1)
})
