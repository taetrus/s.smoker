import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { bodyOf, detail, json, open } from '../test-utils.tsx'
import type { ScenarioDetail, SessionDetail } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const st = (id: string, extra: Partial<ScenarioDetail['steps'][number]> = {}) => ({ id, name: `name ${id}`, action: `CLICK #demo.${id}`, golden: true, beforeWait: false, ...extra })

const body = (key: string, extra: Partial<ScenarioDetail> = {}): ScenarioDetail => ({
  key, name: 'Orders create', file: 'C:\\work\\p2\\scenarios\\orders-create.json', startupTimeoutMs: 30000, quietMs: 300,
  stepTimeoutMs: 5000, ignore: { paths: [], attributes: [], valuePatterns: [], fields: [] }, steps: [], ...extra,
})

/** The session, a list with the scenario, and its detail. Other answers come from `extra`. */
function api(detailOf: () => ScenarioDetail | Response, session: SessionDetail = detail(), extra: Record<string, () => Response> = {}) {
  const first = detailOf()
  const key = first instanceof Response ? 'a' : first.key
  const answers: Record<string, () => Response> = {
    '/api/v1/sessions/s': () => json(session),
    '/api/v1/sessions/s/scenarios': () => json([{ key, name: key, steps: 1, golden: true }]),
    [`/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}`]: () => {
      const d = detailOf()
      return d instanceof Response ? d : json(d)
    },
    ...extra,
  }
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const k = init?.method && init.method !== 'GET' ? `${init.method} ${url}` : url
    return Promise.resolve(answers[k] ? answers[k]() : json({ error: `no answer for ${k}` }, 500))
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

function scenario(extra: Partial<ScenarioDetail> = {}, key = 'orders-create', session = detail()) {
  const fetchMock = api(() => body(key, extra), session)
  const router = open(`/sessions/s/scenarios/${encodeURIComponent(key)}`)
  return { router, fetchMock }
}

const panel2 = () => screen.getByRole('heading', { level: 1 }).closest('section') as HTMLElement
const panel1 = () => screen.getByRole('region', { name: 'Scenarios' })
const steps = () => screen.getByRole('navigation', { name: 'Steps' })
const groups = () => Array.from(steps().querySelectorAll('li.grp')).map((g) => g.textContent)

// Scenario.test.tsx: stepsAreInGroupsAndTheActionLineIsMonospace (a row has the name, else the action in mono)
test('stepsAreInGroupsAndTheActionLineIsMonospace', async () => {
  scenario({ steps: [st('s001'), st('s002', { group: 'Form' }), st('s003', { group: 'Form' }), st('s004', { name: undefined })] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(groups()).toEqual(['Form', 'Form'])
  const row = within(steps()).getByRole('link', { name: /s002/ })
  expect(row).toHaveAttribute('href', '/sessions/s/scenarios/orders-create/s002')
  expect(row).toHaveTextContent('name s002')
  expect(within(steps()).getByText('CLICK #demo.s004')).toHaveClass('mono')
})

// Scenario.test.tsx: aStepWithAGroupStartsItAndTheStepsAfterItBelongToItUntilTheNextGroup
test('aStepWithAGroupStartsItAndTheStepsAfterItBelongToItUntilTheNextGroup', async () => {
  // The recorder.json of the demo: s001 Tree, s005 Table, s009 Spinner; the other steps have no group.
  const ids = ['s001', 's002', 's003', 's004', 's005', 's006', 's007', 's008', 's009']
  const group: Record<string, string> = { s001: 'Tree', s005: 'Table', s009: 'Spinner' }
  scenario({ steps: ids.map((id) => st(id, group[id] ? { group: group[id] } : {})) })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  // The items of the list in order: a group row, then its steps.
  const items = Array.from(steps().querySelectorAll('li')).map((li) => (li.classList.contains('grp') ? `#${li.textContent}` : li.textContent?.slice(0, 4)))
  expect(items).toEqual(['#Tree', 's001', 's002', 's003', 's004', '#Table', 's005', 's006', 's007', 's008', '#Spinner', 's009'])
})

// Scenario.test.tsx: stepsBeforeTheFirstGroupHaveNoHeadingAndARepeatedGroupNameStartsANewBlock
test('stepsBeforeTheFirstGroupHaveNoHeadingAndARepeatedGroupNameStartsANewBlock', async () => {
  scenario({ steps: [st('s001'), st('s002'), st('s003', { group: 'Form' }), st('s004', { group: 'Form' }), st('s005')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const items = Array.from(steps().querySelectorAll('li')).map((li) => (li.classList.contains('grp') ? `#${li.textContent}` : li.textContent?.slice(0, 4)))
  expect(items).toEqual(['s001', 's002', '#Form', 's003', '#Form', 's004', 's005'])
})

// Scenario.test.tsx: noGroupGivesNoHeading
test('noGroupGivesNoHeading', async () => {
  scenario({ steps: [st('s001'), st('s002')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(groups()).toEqual([])
})

const facts = () => screen.getByRole('heading', { level: 2, name: 'Settings and file' }).closest('section') as HTMLElement

// Scenario.test.tsx: theFoldHasTheTimesWithUnitsAndTheFile (the facts are panel 3 when no step is selected)
test('theFactsHaveTheTimesWithUnitsAndTheFile', async () => {
  scenario({ steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const p3 = facts()
  expect(within(p3).getByText('Startup time limit').nextSibling).toHaveTextContent('30 s')
  expect(within(p3).getByText('Quiet time').nextSibling).toHaveTextContent('300 ms')
  expect(within(p3).getByText('Step time limit').nextSibling).toHaveTextContent('5 s')
  expect(within(p3).getByText('C:\\work\\p2\\scenarios\\orders-create.json')).toBeInTheDocument()
  expect(within(p3).getByRole('button', { name: /Copy path/ })).toBeInTheDocument()
  // no step is selected: below 760 px the facts come after the steps (audit 2026-12-06)
  expect(p3).toHaveClass('p3--idle')
  expect(screen.queryByText('Settings and file', { selector: 'summary' })).toBeNull()
  await waitFor(() => expect(document.title).toBe('Orders create - s.smoker'))
})

// Scenario.test.tsx: anEmptyIgnoreListDoesNotShowAndAFilledOneDoes
test('anEmptyIgnoreListDoesNotShowAndAFilledOneDoes', async () => {
  scenario({ ignore: { paths: ['[Main]/#clock'], attributes: [], valuePatterns: ['\\d+:\\d+'], fields: [] }, steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.getByText('Ignored paths')).toBeInTheDocument()
  expect(screen.getByText('[Main]/#clock')).toHaveClass('mono')
  expect(screen.getByText('Ignored value patterns')).toBeInTheDocument()
  expect(screen.queryByText('Ignored attributes')).toBeNull()
})

test('theFieldRulesShowOneLineEachAndNoRowWhenEmpty', async () => {
  scenario({
    ignore: { paths: [], attributes: [], valuePatterns: [], fields: [{ path: 'a b$', attributes: ['text', 'enabled'] }, { path: 'c$', attributes: ['value'] }] },
    steps: [st('s001')],
  })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.getByText('Ignored attributes of a component')).toBeInTheDocument()
  expect(screen.getByText('text,enabled a b$')).toHaveClass('mono')
  expect(screen.getByText('value c$')).toBeInTheDocument()
})

test('noRowForEmptyFieldRules', async () => {
  scenario({ steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.queryByText('Ignored attributes of a component')).toBeNull()
})

// Scenario.test.tsx: descriptionAndStepCountAreFacts
test('descriptionAndStepCountAreFacts', async () => {
  scenario({ description: 'Creates one order', steps: [st('s001'), st('s002')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(within(facts()).getByText('Description').nextSibling).toHaveTextContent('Creates one order')
  // The count of steps is in the head of panel 2.
  expect(screen.getByRole('heading', { level: 1, name: 'Orders create' }).parentElement).toHaveTextContent('2')
})

// Scenario.test.tsx: theAppBarMarksScenarios
test('theAppBarMarksScenarios', async () => {
  scenario({ steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const nav = screen.getByRole('navigation', { name: 'Session' })
  expect(within(nav).getByRole('link', { name: 'Scenarios' })).toHaveAttribute('aria-current', 'page')
  expect(within(nav).getByRole('link', { name: 'Scenarios' })).toHaveAttribute('href', '/sessions/s/scenarios')
})

// Scenario.test.tsx: aKeyWithSpecialCharactersReachesTheApiOnce
test('aKeyWithSpecialCharactersReachesTheApiOnce', async () => {
  scenario({ steps: [st('s001')] }, 'a b#c%')
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(within(steps()).getByRole('link', { name: /s001/ })).toHaveAttribute('href', '/sessions/s/scenarios/a%20b%23c%25/s001')
  expect(screen.getByRole('link', { name: 'Edit' })).toHaveAttribute('href', '/sessions/s/scenarios/a%20b%23c%25/edit')
})

// Scenario.test.tsx: theKeyApplicationStartWorksOnTheScenarioPage
test('theKeyApplicationStartWorksOnTheScenarioPage', async () => {
  scenario({ steps: [st('startup')] }, '(application start)')
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(within(steps()).getByRole('link', { name: /startup/ })).toHaveAttribute('href', '/sessions/s/scenarios/(application%20start)/startup')
})

// Scenario.test.tsx: aStepWithoutANameShowsItsIdAndNeverUndefined
test('aStepWithoutANameShowsItsIdAndNeverUndefined', async () => {
  scenario({ steps: [st('s001', { name: undefined }), st('s002')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const row = within(steps()).getByRole('link', { name: /s001/ })
  expect(row).toHaveTextContent('s001')
  expect(document.body).not.toHaveTextContent('undefined')
})

// Scenario.test.tsx: aStepWithoutAGoldenHasTheMarkNoGolden
test('aStepWithoutAGoldenHasTheMarkNoGolden', async () => {
  scenario({ steps: [st('s001'), st('s002', { golden: false })] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(within(within(steps()).getByRole('link', { name: /s002/ })).getByText('no golden')).toBeInTheDocument()
  expect(within(within(steps()).getByRole('link', { name: /s001/ })).queryByText('no golden')).toBeNull()
})

// Scenario.test.tsx: theStepBeforeAWaitForHasNoMark
test('theStepBeforeAWaitForHasNoMark', async () => {
  scenario({ steps: [st('s001', { golden: false, beforeWait: true }), st('s002')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(within(steps()).queryByText('no golden')).toBeNull()
})

// Scenario.test.tsx: theScenarioPageShowsTheUndoLine
test('theScenarioPageShowsTheUndoLine', async () => {
  const at = new Date()
  at.setHours(7, 12, 0, 0)
  scenario({ steps: [st('s001')], undo: { what: 'approve', text: 'approved s003', at: at.getTime(), can: true } })
  expect(await screen.findByText('Last change in the UI: approved s003 · today 07:12')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Undo' })).toBeInTheDocument()
})

// New: the undo line is the first row of panel 2, and its question is the one of today (Scenario.tsx:93-111).
test('theUndoLineIsTheFirstRowAndItsQuestionIsTheOneOfToday', async () => {
  scenario({ steps: [st('s001')], undo: { what: 'edit', text: 'saved the scenario', at: Date.now(), can: true } })
  const line = await screen.findByText(/Last change in the UI: saved the scenario/)
  const first = (panel2().querySelector('.pb') as HTMLElement).firstElementChild
  expect(first).toContainElement(line)
  expect(first).not.toContainElement(steps())
  await userEvent.click(screen.getByRole('button', { name: 'Undo' }))
  expect(screen.getByText('Take back "saved the scenario"?')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Take back' })).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByText('Take back "saved the scenario"?')).toBeNull()
  expect(screen.getByRole('button', { name: 'Undo' })).toBeInTheDocument()
})

// Scenario.test.tsx: undoSendsTheRequestAndLoadsThePageAgain
test('undoSendsTheRequestAndLoadsThePageAgain', async () => {
  const key = 'orders-create'
  let undone = false
  const make = () => body(key, {
    steps: [{ id: 's001', action: 'CLICK #x', golden: true, beforeWait: false }],
    ...(undone ? {} : { undo: { what: 'approve', text: 'approved s001', at: Date.now(), can: true } }),
  })
  const fetchMock = api(make, detail(), {
    [`POST /api/v1/sessions/s/scenarios/${key}/undo`]: () => {
      undone = true
      return json(make())
    },
  })
  open(`/sessions/s/scenarios/${key}`)
  await userEvent.click(await screen.findByRole('button', { name: 'Undo' }))
  await userEvent.click(screen.getByRole('button', { name: 'Take back' }))
  await vi.waitFor(() => expect(screen.queryByText(/Last change in the UI/)).toBeNull())
  expect(fetchMock.mock.calls.some((c) => c[1]?.method === 'POST')).toBe(true)
})

// Scenario.test.tsx: theEditLinkLeadsToTheEditorAndTheSaveTextShowsAfterASave
test('theEditLinkLeadsToTheEditorAndTheSaveTextShowsAfterASave', async () => {
  const { router } = scenario({ steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(within(panel2()).getByRole('link', { name: 'Edit' })).toHaveAttribute('href', '/sessions/s/scenarios/orders-create/edit')
  expect(screen.queryByText(/^Saved\./)).not.toBeInTheDocument()
  await router.navigate('/sessions/s/scenarios/orders-create', { state: { saved: true } })
  expect((await screen.findByText('Saved. Run the session and approve the changed steps.')).closest('[role="status"]')).not.toBeNull()
})

// Scenario.test.tsx: recordMoreStepsAsksInPlace (in panel 2)
test('recordMoreStepsAsksInPlace', async () => {
  scenario({ steps: [st('s001')] })
  await userEvent.click(await within(await screen.findByRole('region', { name: 'Orders create' })).findByRole('button', { name: 'Record more steps' }))
  const ask = within(panel2()).getByRole('group', { name: 'Record more steps' })
  expect(ask).toHaveTextContent(
    'The application starts. The new steps go to the end of this scenario. Bring the application to the state after the last step before you click Record.',
  )
  expect(within(ask).getByRole('button', { name: 'Start recording' })).toBeInTheDocument()
  await userEvent.click(within(ask).getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByRole('group', { name: 'Record more steps' })).toBeNull()
})

// Scenario.test.tsx: startRecordingSendsTheKey
test('startRecordingSendsTheKey', async () => {
  const key = 'orders create ü'
  const fetchMock = api(() => body(key, { name: 'o', steps: [st('s001')] }), detail(), { 'POST /api/v1/sessions/s/record': () => json({ key }, 201) })
  const router = open(`/sessions/s/scenarios/${encodeURIComponent(key)}`)
  await userEvent.click(await screen.findByRole('button', { name: 'Record more steps' }))
  await userEvent.click(screen.getByRole('button', { name: 'Start recording' }))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/record'))
  expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions/s/record')).toEqual({ scenario: key })
})

// Scenario.test.tsx: theRecordButtonGivesTheReasonWhenARunIsInProgress
test('theRecordButtonGivesTheReasonWhenARunIsInProgress', async () => {
  scenario({ key: 'a', name: 'a', steps: [] }, 'a', detail({ record: { canRecord: false, reason: 'activeRun' } }))
  await screen.findByRole('heading', { level: 1, name: 'a' })
  expect(screen.queryByRole('button', { name: 'Record more steps' })).toBeNull()
  // The reason belongs to the session: it shows one time, in panel 1 (spec section 13).
  expect(screen.getAllByText('A run is in progress.')).toHaveLength(1)
  expect(within(panel1()).getByText('A run is in progress.')).toBeInTheDocument()
})

// New (spec section 16, RecordStart.tsx:43-47 and UndoLine.tsx:38): no write control during a run or a recording; each panel gives the reason.
test.each([
  ['a run', { canRecord: false, reason: 'activeRun' as const }, 'A run is in progress.', 'The undo is not possible while a run is in progress.'],
  [
    'a recording',
    { canRecord: false, reason: 'active' as const, activeRecord: { sessionId: 's', sessionName: 'p2.product', key: 'other' } },
    'A recording is in progress: p2.product › other',
    'The undo is not possible while a recording is in progress.',
  ],
])('noWriteControlIsAvailableDuringARunOrARecording (%s)', async (_, record, reason, undoReason) => {
  scenario({ steps: [st('s001')], undo: { what: 'approve', text: 'approved s001', at: Date.now(), can: false, reason: undoReason } }, 'orders-create', detail({ record }))
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  expect(screen.queryByRole('button', { name: 'Record a scenario' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Record more steps' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Undo' })).toBeNull()
  expect(within(panel1()).getByText(reason)).toBeInTheDocument()
  expect(within(panel2()).getByText(undoReason)).toBeInTheDocument()
  // The reason of the session shows one time, in panel 1; panel 2 adds none.
  expect(screen.getAllByText(reason)).toHaveLength(1)
})

// Scenario.test.tsx: anUndoOfARecordedNewScenarioGoesToTheScenariosPage
test('anUndoOfARecordedNewScenarioGoesToTheScenariosPage', async () => {
  const key = 'fresh'
  let gone = false
  const fetchMock = api(
    () => (gone ? json({ error: 'scenario: no scenario fresh' }, 404) : body(key, { name: 'fresh', steps: [st('s001')], undo: { what: 'record', text: 'recorded the scenario', at: Date.now(), can: true } })),
    detail(),
    {
      '/api/v1/sessions/s/scenarios': () => json(gone ? [] : [{ key, name: 'fresh', steps: 1, golden: true }]),
      [`POST /api/v1/sessions/s/scenarios/${key}/undo`]: () => {
        gone = true
        return json({ error: 'scenario: no scenario fresh' }, 404)
      },
    },
  )
  const router = open(`/sessions/s/scenarios/${key}`)
  await userEvent.click(await screen.findByRole('button', { name: 'Undo' }))
  await userEvent.click(screen.getByRole('button', { name: 'Take back' }))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/scenarios'))
  expect((await screen.findByText('The change was taken back.')).closest('[role="status"]')).not.toBeNull()
  expect(await screen.findByText('No scenario yet')).toBeInTheDocument()
  expect(fetchMock.mock.calls.filter((c) => c[0] === '/api/v1/sessions/s/scenarios')).toHaveLength(2)
})

// A scenario that is not there: panels 2 and 3 show the failure, panel 1 stays.
test('aMissingScenarioKeepsPanelOne', async () => {
  api(() => json({ error: 'scenario: no scenario a' }, 404))
  open('/sessions/s/scenarios/a')
  // Review M7: the text without the server prefix.
  expect(await screen.findByRole('alert')).toHaveTextContent('no scenario a')
  expect(screen.getByRole('alert')).not.toHaveTextContent('scenario: no scenario a')
  expect(screen.getByRole('heading', { level: 1, name: 'Not found' })).toBeInTheDocument()
  expect(panel1()).toBeInTheDocument()
})

// Below 760 px panel 3 comes first: its head has the link back to panel 2 (spec section 7, as in the run workbench).
test('theFactsHaveTheLinkBackToTheSteps', async () => {
  scenario({ steps: [st('s001')] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const link = within(facts()).getByRole('link', { name: 'Back to the steps' })
  expect(link).toHaveAttribute('href', `#${panel2().id}`)
  expect(panel2().id).toBe('scenario-steps')
  expect(panel2()).toContainElement(steps())
})

const BUILDS_ANSWER = { token: true, default: { name: 'cur', path: 'p', exists: true }, list: [{ name: '4712', modifiedAt: 2000 }] }

// R-75: the two record forms have the build select, and the start sends the choice.
test('the form shows the build select and the start sends the chosen build', async () => {
  const fetchMock = api(() => body('orders-create', { steps: [st('s001')] }), detail(), {
    '/api/v1/sessions/s/builds': () => json(BUILDS_ANSWER),
    'POST /api/v1/sessions/s/record': () => json({ key: 'orders-create' }, 201),
  })
  open('/sessions/s/scenarios/orders-create')
  await userEvent.click(await screen.findByRole('button', { name: 'Record more steps' }))
  const ask = screen.getByRole('group', { name: 'Record more steps' })
  await userEvent.selectOptions(within(ask).getByLabelText('Build'), '4712')
  await userEvent.click(within(ask).getByRole('button', { name: 'Start recording' }))
  await vi.waitFor(() => expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions/s/record')).toEqual({ scenario: 'orders-create', build: '4712' }))
})

test('the new scenario form shows the build select', async () => {
  api(() => body('orders-create', { steps: [st('s001')] }), detail(), { '/api/v1/sessions/s/builds': () => json(BUILDS_ANSWER) })
  open('/sessions/s/scenarios')
  await userEvent.click(await screen.findByRole('button', { name: 'Record a scenario' }))
  expect(await within((await screen.findByLabelText('Name')).closest('form') as HTMLElement).findByLabelText('Build')).toBeInTheDocument()
})

// WP-15, R-84 (spec 10.3): the record forms with a running application.
const OWN_APP = { available: true, state: 'running' as const, kind: 'started' as const, own: true, session: { id: 's', name: 'p2.product' }, build: 'second' }
const OWN = detail({ record: { canRecord: true, running: true }, app: OWN_APP })
const FOREIGN = detail({
  record: { canRecord: false, reason: 'application' },
  app: { available: true, state: 'running', kind: 'started', own: false, session: { id: 'w', name: 'walk' } },
})

test.each([
  ['Record a scenario', '/sessions/s/scenarios', 'Name'],
  ['Record more steps', '/sessions/s/scenarios/orders-create', undefined],
])('an own running application hides the build select in the form of %s and the start sends no build', async (button, path, field) => {
  const fetchMock = api(() => body('orders-create', { steps: [st('s001')] }), OWN, {
    '/api/v1/sessions/s/builds': () => json({ token: true, list: [{ name: '4712', modifiedAt: 2000 }] }),
    'POST /api/v1/sessions/s/record': () => json({ key: 'orders-create' }, 201),
  })
  open(path)
  await userEvent.click(await screen.findByRole('button', { name: button }))
  const form = field ? ((await screen.findByLabelText(field)).closest('form') as HTMLElement) : screen.getByRole('group', { name: button })
  expect(within(form).queryByLabelText('Build')).toBeNull()
  expect(within(form).getByText('In the running application')).toBeInTheDocument()
  expect(within(form).getByText('second')).toBeInTheDocument()
  if (field) await userEvent.type(screen.getByLabelText(field), 'fresh')
  await userEvent.click(within(form).getByRole('button', { name: 'Start recording' }))
  await vi.waitFor(() => expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions/s/record')).toEqual(field ? { newScenario: 'fresh' } : { scenario: 'orders-create' }))
})

test.each([
  ['Record a scenario', '/sessions/s/scenarios'],
  ['Record more steps', '/sessions/s/scenarios/orders-create'],
])('a foreign running application replaces %s with the reason', async (button, path) => {
  api(() => body('orders-create', { steps: [st('s001')] }), FOREIGN)
  open(path)
  expect((await screen.findAllByText('An application of the session "walk" is running.')).length).toBeGreaterThan(0)
  expect(screen.queryByRole('button', { name: button })).toBeNull()
})

test('aSkippedStepHasTheMark', async () => {
  scenario({ skip: true, skipReason: 'flaky', steps: [st('s001'), st('s002', { skip: true, skipReason: 'not ready' })] })
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const row = within(steps()).getByRole('link', { name: /s002/ })
  expect(within(row).getByRole('img', { name: 'Skipped' })).toBeInTheDocument()
  expect(row).toHaveTextContent('not ready')
  expect(within(steps()).getByRole('link', { name: /s001/ }).querySelector('svg')).toBeNull()
  expect(panel2()).toHaveTextContent('Skipped · flaky')
})
