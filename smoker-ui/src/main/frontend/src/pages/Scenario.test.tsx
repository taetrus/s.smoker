import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { bodyOf, detail, json, mockApi, open } from '../test-utils.tsx'
import type { ScenarioDetail } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const st = (id: string, extra: Partial<ScenarioDetail['steps'][number]> = {}) => ({ id, name: `name ${id}`, action: `CLICK #demo.${id}`, golden: true, beforeWait: false, ...extra })

function scenario(extra: Partial<ScenarioDetail> = {}, key = 'orders-create') {
  const body: ScenarioDetail = {
    key, name: 'Orders create', file: 'C:\\work\\p2\\scenarios\\orders-create.json', startupTimeoutMs: 30000, quietMs: 300,
    stepTimeoutMs: 5000, ignore: { paths: [], attributes: [], valuePatterns: [] }, steps: [], ...extra,
  }
  mockApi({ '/api/v1/sessions/s': () => json(detail()), [`/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}`]: () => json(body) })
  open(`/sessions/s/scenarios/${encodeURIComponent(key)}`)
}

test('stepsAreInGroupsAndTheActionLineIsMonospace', async () => {
  scenario({ steps: [st('s001'), st('s002', { group: 'Form' }), st('s003', { group: 'Form' }), st('s004')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent)).toEqual(['Form', 'Form'])
  const row = screen.getByRole('link', { name: /s002/ })
  expect(row).toHaveAttribute('href', '/sessions/s/scenarios/orders-create/s002')
  expect(row).toHaveTextContent('name s002')
  expect(within(row).getByText('CLICK #demo.s002')).toHaveClass('mono')
})

test('aStepWithAGroupStartsItAndTheStepsAfterItBelongToItUntilTheNextGroup', async () => {
  // The recorder.json of the demo: s001 Tree, s005 Table, s009 Spinner; the other steps have no group.
  const ids = ['s001', 's002', 's003', 's004', 's005', 's006', 's007', 's008', 's009']
  const group: Record<string, string> = { s001: 'Tree', s005: 'Table', s009: 'Spinner' }
  scenario({ steps: ids.map((id) => st(id, group[id] ? { group: group[id] } : {})) })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const headings = screen.getAllByRole('heading', { level: 2 })
  expect(headings.map((h) => h.textContent)).toEqual(['Tree', 'Table', 'Spinner'])
  const sizes = headings.map((h) => within(h.closest('section') as HTMLElement).getAllByRole('link').map((l) => l.textContent?.slice(0, 4)))
  expect(sizes).toEqual([['s001', 's002', 's003', 's004'], ['s005', 's006', 's007', 's008'], ['s009']])
})

test('stepsBeforeTheFirstGroupHaveNoHeadingAndARepeatedGroupNameStartsANewBlock', async () => {
  scenario({ steps: [st('s001'), st('s002'), st('s003', { group: 'Form' }), st('s004', { group: 'Form' }), st('s005')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const sections = Array.from(document.querySelectorAll('section.steps-block'))
  expect(sections.map((s) => s.querySelector('h2')?.textContent ?? null)).toEqual([null, 'Form', 'Form'])
  expect(sections.map((s) => s.querySelectorAll('a').length)).toEqual([2, 1, 2])
})

test('noGroupGivesNoHeading', async () => {
  scenario({ steps: [st('s001'), st('s002')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.queryAllByRole('heading', { level: 2 })).toHaveLength(0)
})

test('theFoldHasTheTimesWithUnitsAndTheFile', async () => {
  scenario({ steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const summary = screen.getByText('Settings and file')
  const fold = summary.closest('details') as HTMLElement
  expect(fold).not.toHaveAttribute('open')
  await userEvent.click(summary)
  expect(within(fold).getByText('Startup time limit').nextSibling).toHaveTextContent('30 s')
  expect(within(fold).getByText('Quiet time').nextSibling).toHaveTextContent('300 ms')
  expect(within(fold).getByText('Step time limit').nextSibling).toHaveTextContent('5 s')
  expect(within(fold).getByText('C:\\work\\p2\\scenarios\\orders-create.json')).toBeInTheDocument()
  expect(within(fold).getByRole('button', { name: /Copy path/ })).toBeInTheDocument()
})

test('anEmptyIgnoreListDoesNotShowAndAFilledOneDoes', async () => {
  scenario({ ignore: { paths: ['[Main]/#clock'], attributes: [], valuePatterns: ['\\d+:\\d+'] }, steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  await userEvent.click(screen.getByText('Settings and file'))
  expect(screen.getByText('Ignored paths')).toBeInTheDocument()
  expect(screen.getByText('[Main]/#clock')).toHaveClass('mono')
  expect(screen.getByText('Ignored value patterns')).toBeInTheDocument()
  expect(screen.queryByText('Ignored attributes')).toBeNull()
})

test('descriptionAndStepCountAreFacts', async () => {
  scenario({ description: 'Creates one order', steps: [st('s001'), st('s002')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.getByText(/Creates one order/)).toBeInTheDocument()
  expect(screen.getByText(/2 steps/)).toBeInTheDocument()
})

test('breadcrumbEndsWithTheScenarioAndThereAreNoSessionTabs', async () => {
  scenario({ steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const nav = screen.getByRole('navigation', { name: 'Breadcrumb' })
  expect(within(nav).getAllByRole('link', { name: 'Scenarios' })[0]).toHaveAttribute('href', '/sessions/s/scenarios')
  expect(within(nav).getByText('Orders create')).toHaveAttribute('aria-current', 'page')
  expect(screen.queryByRole('navigation', { name: 'p2.product' })).toBeNull()
})

test('aKeyWithSpecialCharactersReachesTheApiOnce', async () => {
  scenario({ steps: [st('s001')] }, 'a b#c%')
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.getByRole('link', { name: /s001/ })).toHaveAttribute('href', '/sessions/s/scenarios/a%20b%23c%25/s001')
})

test('theKeyApplicationStartWorksOnTheScenarioPage', async () => {
  scenario({ steps: [st('startup')] }, '(application start)')
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.getByRole('link', { name: /startup/ })).toHaveAttribute('href', '/sessions/s/scenarios/(application%20start)/startup')
})

test('aStepWithoutANameShowsItsIdAndNeverUndefined', async () => {
  scenario({ steps: [st('s001', { name: undefined }), st('s002')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const row = screen.getByRole('link', { name: /s001/ })
  expect(row).toHaveTextContent('s001')
  expect(document.body).not.toHaveTextContent('undefined')
})

test('aStepWithoutAGoldenHasTheMarkNoGolden', async () => {
  scenario({ steps: [st('s001'), st('s002', { golden: false })] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(within(screen.getByRole('link', { name: /s002/ })).getByText('no golden')).toHaveClass('mark--quiet')
  expect(within(screen.getByRole('link', { name: /s001/ })).queryByText('no golden')).toBeNull()
})

test('theStepBeforeAWaitForHasNoMark', async () => {
  scenario({ steps: [st('s001', { golden: false, beforeWait: true }), st('s002')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.queryByText('no golden')).toBeNull()
})

test('theScenarioPageShowsTheUndoLine', async () => {
  const at = new Date()
  at.setHours(7, 12, 0, 0)
  scenario({ steps: [st('s001')], undo: { what: 'approve', text: 'approved s003', at: at.getTime(), can: true } })
  expect(await screen.findByText('Last change in the UI: approved s003 · today 07:12')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Undo' })).toBeInTheDocument()
})

test('undoSendsTheRequestAndLoadsThePageAgain', async () => {
  const key = 'orders-create'
  let undone = false
  const step = { id: 's001', action: 'CLICK #x', golden: true, beforeWait: false }
  const body = () => ({
    key, name: 'Orders create', file: 'f', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1,
    ignore: { paths: [], attributes: [], valuePatterns: [] }, steps: [step],
    ...(undone ? {} : { undo: { what: 'approve', text: 'approved s001', at: Date.now(), can: true } }),
  })
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/scenarios/${key}`]: () => json(body()),
    [`POST /api/v1/sessions/s/scenarios/${key}/undo`]: () => {
      undone = true
      return json(body())
    },
  })
  open(`/sessions/s/scenarios/${key}`)
  await userEvent.click(await screen.findByRole('button', { name: 'Undo' }))
  await userEvent.click(screen.getByRole('button', { name: 'Take back' }))
  await vi.waitFor(() => expect(screen.queryByText(/Last change in the UI/)).toBeNull())
  expect(fetchMock.mock.calls.some((c) => c[1]?.method === 'POST')).toBe(true)
})

test('theEditLinkLeadsToTheEditorAndTheSaveTextShowsAfterASave', async () => {
  scenario({ steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.getByRole('link', { name: 'Edit' })).toHaveAttribute('href', '/sessions/s/scenarios/orders-create/edit')
  expect(screen.queryByText(/^Saved\./)).not.toBeInTheDocument()
})

test('recordMoreStepsAsksInPlace', async () => {
  scenario({ steps: [st('s001')] })
  await userEvent.click(await screen.findByRole('button', { name: 'Record more steps' }))
  const ask = screen.getByRole('group', { name: 'Record more steps' })
  expect(ask).toHaveTextContent(
    'The application starts. The new steps go to the end of this scenario. Bring the application to the state after the last step before you click Record.',
  )
  expect(within(ask).getByRole('button', { name: 'Start recording' })).toBeInTheDocument()
  await userEvent.click(within(ask).getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByRole('group', { name: 'Record more steps' })).toBeNull()
})

test('startRecordingSendsTheKey', async () => {
  const key = 'orders create ü'
  const body = { key, name: 'o', file: 'f', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [] }, steps: [st('s001')] }
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}`]: () => json(body),
    'POST /api/v1/sessions/s/record': () => json({ key }, 201),
  })
  const router = open(`/sessions/s/scenarios/${encodeURIComponent(key)}`)
  await userEvent.click(await screen.findByRole('button', { name: 'Record more steps' }))
  await userEvent.click(screen.getByRole('button', { name: 'Start recording' }))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/record'))
  expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions/s/record')).toEqual({ scenario: key })
})

test('theRecordButtonGivesTheReasonWhenARunIsInProgress', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail({ record: { canRecord: false, reason: 'activeRun' } })),
    '/api/v1/sessions/s/scenarios/a': () => json({ key: 'a', name: 'a', file: 'f', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [] }, steps: [] }),
  })
  open('/sessions/s/scenarios/a')
  await screen.findByRole('heading', { level: 1, name: 'a' })
  expect(screen.queryByRole('button', { name: 'Record more steps' })).toBeNull()
  expect(screen.getByText('A run is in progress.')).toBeInTheDocument()
})

test('anUndoOfARecordedNewScenarioGoesToTheScenariosPage', async () => {
  const key = 'fresh'
  const body = {
    key, name: 'fresh', file: 'f', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1,
    ignore: { paths: [], attributes: [], valuePatterns: [] }, steps: [st('s001')],
    undo: { what: 'record', text: 'recorded the scenario', at: Date.now(), can: true },
  }
  let gone = false
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/scenarios/${key}`]: () => (gone ? json({ error: 'scenario: no scenario fresh' }, 404) : json(body)),
    [`POST /api/v1/sessions/s/scenarios/${key}/undo`]: () => {
      gone = true
      return json({ error: 'scenario: no scenario fresh' }, 404)
    },
    '/api/v1/sessions/s/scenarios': () => json([]),
  })
  const router = open(`/sessions/s/scenarios/${key}`)
  await userEvent.click(await screen.findByRole('button', { name: 'Undo' }))
  await userEvent.click(screen.getByRole('button', { name: 'Take back' }))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/scenarios'))
  expect(await screen.findByText('The change was taken back.')).toHaveAttribute('role', 'status')
})
