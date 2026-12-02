import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, mockApi, open, RUN_ID, runDetail, runScenarioRow } from '../test-utils.tsx'
import type { RunScenario } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const step = (id: string, extra: Partial<RunScenario['steps'][number]> = {}): RunScenario['steps'][number] => ({
  id, name: `name ${id}`, status: 'PASS', durationMs: 10, differences: 0, logHits: 0, needsApprove: false, ...extra,
})

function scenario(s: Partial<RunScenario>) {
  const body: RunScenario = { key: 'orders-create', name: 'orders-create', status: 'FAIL', warnings: [], hasDetails: true, approve: { state: 'none' }, steps: [], ...s }
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow('orders-create', { name: 'Orders create' })])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create`]: () => json(body),
  })
  open(`/sessions/s/runs/${RUN_ID}/orders-create`)
}

test('stepsAreInGroupsAndKeepTheSequence', async () => {
  scenario({
    steps: [step('s001'), step('s002', { group: 'Form' }), step('s003', { group: 'Form' }), step('s004'), step('s005', { group: 'Table' }), step('s006', { group: 'Form' })],
  })
  await screen.findByRole('heading', { level: 1, name: /orders-create/ })
  const headings = screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent)
  expect(headings).toEqual(['Form', 'Form', 'Table', 'Form'])
  const lists = screen.getAllByRole('list').filter((l) => l.querySelector('a[href*="/s0"]'))
  expect(lists.map((l) => within(l).getAllByRole('link').length)).toEqual([1, 1, 2, 1, 1])
  expect(screen.getAllByRole('link', { name: /s00/ })[0]).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/orders-create/s001`)
})

test('onlyAStepThatDidNotPassHasATintAndItsCounts', async () => {
  scenario({ steps: [step('s001'), step('s002', { status: 'FAIL', differences: 1, logHits: 2 }), step('s003')] })
  await screen.findByRole('heading', { level: 1, name: /orders-create/ })
  const rows = screen.getAllByRole('link', { name: /s00/ })
  expect(rows.map((r) => r.classList.contains('row--fail'))).toEqual([false, true, false])
  expect(rows[1]).toHaveTextContent('1 difference, 2 log hits')
  expect(rows[0]).not.toHaveTextContent('difference')
})

test('titleHasTheNameAndTheStatusAndNoteWarningsError', async () => {
  scenario({ note: 'failed in a shared JVM and in a new JVM', warnings: ['locale changed by Equinox'], error: 'java.lang.Boom\n\tat A.b', steps: [step('s001')] })
  const title = await screen.findByRole('heading', { level: 1, name: /orders-create/ })
  expect(title).toHaveTextContent('orders-create')
  expect(within(title).getByText('Failed')).toBeInTheDocument()
  expect(screen.getByText('failed in a shared JVM and in a new JVM')).toBeInTheDocument()
  expect(screen.getByText('locale changed by Equinox')).toBeInTheDocument()
  expect(screen.getByRole('alert')).toHaveTextContent('java.lang.Boom')
})

test('withoutDetailsShowsTheVerdictAndAHint', async () => {
  scenario({ hasDetails: false, status: 'PASS' })
  const title = await screen.findByRole('heading', { level: 1, name: /orders-create/ })
  expect(within(title).getByText('Passed')).toBeInTheDocument()
  expect(screen.getByText('This run has no step details for this scenario.')).toBeInTheDocument()
})

test('breadcrumbHasTheRunTimeAndTheScenarioName', async () => {
  scenario({ steps: [step('s001')] })
  await screen.findByRole('heading', { level: 1, name: /orders-create/ })
  const nav = screen.getByRole('navigation', { name: 'Breadcrumb' })
  expect(within(nav).getAllByRole('link', { name: '15 Jan 2024 09:30' })[0]).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}`)
  expect(within(nav).getByText('orders-create')).toHaveAttribute('aria-current', 'page')
})

test('aScenarioWithoutGroupsShowsNoHeading', async () => {
  scenario({ steps: [step('s001'), step('s002')] })
  await screen.findByRole('heading', { level: 1, name: /orders-create/ })
  expect(screen.queryAllByRole('heading', { level: 2 })).toHaveLength(0)
})

test.each(['a b#c%', '(application start)'])('the key %s reaches the page and the API once encoded', async (key) => {
  const e = encodeURIComponent(key)
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow(key)])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/${e}`]: () => json({ key, name: key, status: 'PASS', warnings: [], hasDetails: true, approve: { state: 'none' }, steps: [step('s001')] }),
  })
  open(`/sessions/s/runs/${RUN_ID}/${e}`)
  expect(await screen.findByRole('heading', { level: 1, name: new RegExp(key.replace(/[()]/g, '\\$&')) })).toBeInTheDocument()
  expect(fetchMock.mock.calls.map((c) => c[0])).toContain(`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/${e}`)
  expect(screen.getByRole('link', { name: /s001/ })).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/${e}/s001`)
})

test('aFailedLoadOfTheRunDoesNotHideTheScenario', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json({ error: 'run: result.json is not readable' }, 500),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create`]: () => json({ key: 'orders-create', name: 'Orders', status: 'FAIL', warnings: [], hasDetails: true, approve: { state: 'none' }, steps: [step('s001')] }),
  })
  open(`/sessions/s/runs/${RUN_ID}/orders-create`)
  await screen.findByRole('heading', { level: 1, name: /Orders/ })
  expect(screen.getByRole('link', { name: /s001/ })).toBeInTheDocument()
  const nav = screen.getByRole('navigation', { name: 'Breadcrumb' })
  expect(within(nav).getAllByRole('link', { name: RUN_ID })[0]).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}`)
  expect(within(nav).getByText('Orders')).toHaveAttribute('aria-current', 'page')
})

test('aStepWithoutANameShowsItsIdAndNeverUndefined', async () => {
  scenario({ steps: [step('s001', { name: undefined }), step('s002')] })
  await screen.findByRole('heading', { level: 1, name: /orders-create/ })
  expect(screen.getByRole('link', { name: /s001/ })).not.toHaveTextContent('·')
  expect(document.body).not.toHaveTextContent('undefined')
})

test('aScenarioWithoutANameShowsItsKey', async () => {
  scenario({ name: undefined, steps: [step('s001')] })
  expect(await screen.findByRole('heading', { level: 1, name: /orders-create/ })).toBeInTheDocument()
  expect(document.body).not.toHaveTextContent('undefined')
})

const needed = (n: number) => ({
  approve: { state: 'open' as const, steps: ['s001', 's002', 's003'].slice(0, n) },
  steps: [step('s001', { needsApprove: n > 0 }), step('s002', { needsApprove: n > 1 }), step('s003', { needsApprove: n > 2 }), step('s004')],
})

test('theButtonHasTheNumberOfSteps', async () => {
  scenario(needed(3))
  expect(await screen.findByRole('button', { name: 'Approve 3 steps' })).toBeInTheDocument()
})

test('theButtonForOneStepSaysStep', async () => {
  scenario(needed(1))
  expect(await screen.findByRole('button', { name: 'Approve 1 step' })).toBeInTheDocument()
})

test('theQuestionListsTheStepIds', async () => {
  scenario({ ...needed(3), approve: { state: 'open', steps: ['s001', 's002', 's003'], sharedJvm: true } })
  await userEvent.click(await screen.findByRole('button', { name: 'Approve 3 steps' }))
  const group = screen.getByRole('group', { name: 'Make this state the golden of 3 steps: s001, s002, s003?' })
  expect(group).toHaveTextContent('This run used a shared JVM')
})

test('aRowThatNeedsAnApproveHasAMark', async () => {
  scenario(needed(2))
  await screen.findByRole('heading', { level: 1, name: /orders-create/ })
  const rows = screen.getAllByRole('link', { name: /s00/ })
  expect(rows.map((r) => r.textContent?.includes('needs approve'))).toEqual([true, true, false, false])
})

test('afterTheApproveThePageSaysApproved3Steps', async () => {
  const body = { key: 'orders-create', name: 'orders-create', status: 'FAIL', warnings: [], hasDetails: true, ...needed(3) }
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow('orders-create')])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create`]: () => json(body),
    [`POST /api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/approve`]: () => json({ approved: ['s001', 's002', 's003'], changed: [], warnings: [] }),
  })
  open(`/sessions/s/runs/${RUN_ID}/orders-create`)
  await userEvent.click(await screen.findByRole('button', { name: 'Approve 3 steps' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  expect(await screen.findByText('Approved 3 steps.')).toBeInTheDocument()
  expect(fetchMock.mock.calls.filter((c) => c[0] === `/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create`).length).toBeGreaterThan(1)
})

test('a409NeedsNoApproveShowsNoApprovedTextAndLoadsThePageAgain', async () => {
  const body = { key: 'orders-create', name: 'orders-create', status: 'FAIL', warnings: [], hasDetails: true, ...needed(3) }
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow('orders-create')])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create`]: () => json(body),
    [`POST /api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create/approve`]: () => json({ error: 'approve: step s001 needs no approve' }, 409),
  })
  open(`/sessions/s/runs/${RUN_ID}/orders-create`)
  await userEvent.click(await screen.findByRole('button', { name: 'Approve 3 steps' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  await waitFor(() =>
    expect(fetchMock.mock.calls.filter((c) => c[0] === `/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders-create`).length).toBeGreaterThan(1),
  )
  expect(screen.queryByText(/Approved/)).toBeNull()
  expect(screen.queryByRole('group')).toBeNull()
})
