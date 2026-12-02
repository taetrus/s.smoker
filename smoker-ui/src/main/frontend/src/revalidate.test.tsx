import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { paths } from './lib/paths.ts'
import { detail, json, longAgo, mockApi, open, RUN_ID, runDetail, runScenarioRow, summary } from './test-utils.tsx'

afterEach(() => vi.unstubAllGlobals())

const count = (fetchMock: ReturnType<typeof mockApi>, url: string) => fetchMock.mock.calls.filter((c) => c[0] === url).length

test('opening the overview from another tab page loads the session again', async () => {
  let answers = 0
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => {
      answers += 1
      return json(detail({ summary: summary(answers === 1 ? {} : { lastRun: { id: RUN_ID, startedAt: longAgo, finishedAt: longAgo, status: 'FAIL', total: 12, failed: 1 } }) }))
    },
    '/api/v1/sessions/s/names': () => json({ counts: { unnamed: 0, proposed: 0, fromFields: 0, fromText: 0, fromLabels: 0, autoNames: 0 }, baseline: { present: false, results: 0, inBaseline: 0, newCount: 0, notFound: 0 }, entries: [] }),
  })
  const router = open(paths.names('s'))
  await screen.findByRole('heading', { name: 'Names' })
  expect(count(fetchMock, '/api/v1/sessions/s')).toBe(1)
  await act(async () => {
    await router.navigate(paths.session('s'))
  })
  expect(await screen.findByText('1 of 12 scenarios failed')).toBeInTheDocument()
  expect(count(fetchMock, '/api/v1/sessions/s')).toBe(2)
})

test('opening the run from the step loads the run again', async () => {
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow('k')])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/k/steps/s001`]: () =>
      json({ id: 's001', name: 'first', status: 'PASS', durationMs: 1, differences: [], logHits: [], approve: { state: 'none' } }),
  })
  const router = open(paths.runStep('s', RUN_ID, 'k', 's001'))
  await screen.findByRole('heading', { level: 1, name: /first/ })
  expect(count(fetchMock, `/api/v1/sessions/s/runs/${RUN_ID}`)).toBe(1)
  await act(async () => {
    await router.navigate(paths.run('s', RUN_ID))
  })
  await screen.findByRole('heading', { level: 1, name: 'The scenario passed' })
  expect(count(fetchMock, `/api/v1/sessions/s/runs/${RUN_ID}`)).toBe(2)
})

test('a tab change makes no request', async () => {
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow('k')])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/k/steps/s001`]: () =>
      json({ id: 's001', name: 'first', status: 'FAIL', durationMs: 1, differences: ['MISSING x'], logHits: [], approve: { state: 'none' } }),
  })
  open(paths.runStep('s', RUN_ID, 'k', 's001'))
  await screen.findByRole('tab', { name: /Differences/ })
  const calls = fetchMock.mock.calls.length
  await userEvent.click(screen.getByRole('tab', { name: 'Screenshot' }))
  await userEvent.click(screen.getByRole('tab', { name: /Log hits/ }))
  expect(screen.getByRole('tab', { name: /Log hits/ })).toHaveAttribute('aria-selected', 'true')
  expect(fetchMock.mock.calls.length).toBe(calls)
})

test('a revalidation keeps what the user typed in the settings', async () => {
  const fetchMock = mockApi({ '/api/v1/sessions/s': () => json(detail()), '/api/v1/sessions': () => json([]) })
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
