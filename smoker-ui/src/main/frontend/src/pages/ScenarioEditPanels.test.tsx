import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, mockApi, open } from '../test-utils.tsx'
import type { Components, SaveResult, ScenarioEdit, StepTree } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const KEY = 'orders-create'
const EDIT = `/api/v1/sessions/s/scenarios/${encodeURIComponent(KEY)}/edit`

const step = (id: string, extra: Record<string, unknown> = {}): StepTree => ({
  id,
  name: `name ${id}`,
  action: { type: 'CLICK', locator: { name: `demo.${id}` } },
  ...extra,
})

function editData(steps: StepTree[], extra: Partial<ScenarioEdit> = {}, tree: Record<string, unknown> = {}): ScenarioEdit {
  return {
    version: 'v1',
    scenario: { name: 'Orders create', startupTimeoutMs: 30000, quietMs: 300, stepTimeoutMs: 5000, ignore: { paths: [], attributes: [], valuePatterns: [], fields: [] }, steps, ...tree },
    golden: steps.map((s) => s.id as string),
    canSave: true,
    ...extra,
  }
}

const componentsOf = (before: string): Components => ({
  source: 'golden',
  step: before === '' ? 's003' : 's001',
  position: 'before',
  windows: ['Demo'],
  unnamed: 0,
  components: [{ name: `demo.for-${before || 'end'}`, type: 'JButton', window: 'Demo' }],
})

const saved: SaveResult = { saved: true, goldenRemoved: [], ids: [] }

type Put = (call: number, body: Record<string, unknown>) => Response | Promise<Response>

const detailOf = (key: string, name: string) =>
  json({ key, name, file: 'f', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [], fields: [] }, steps: [] })

function editor(data: ScenarioEdit, put?: Put, key = KEY) {
  const editUrl = `/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}/edit`
  const putUrl = `PUT /api/v1/sessions/s/scenarios/${encodeURIComponent(key)}`
  let calls = 0
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [editUrl]: () => json(data),
    // The editor is a part of the workbench: panel 1 loads the list.
    '/api/v1/sessions/s/scenarios': () =>
      json([
        { key, name: 'Orders create', steps: 0, golden: true },
        { key: 'other', name: 'Other', steps: 0, golden: true },
      ]),
    [`/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}`]: () => detailOf(key, 'Orders create'),
    '/api/v1/sessions/s/scenarios/other': () => detailOf('other', 'Other'),
    [putUrl]: () => json(saved),
    ...Object.fromEntries(
      ['s001', 's002', 's003', ''].map((before) => [`/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}/components?before=${before}`, () => json(componentsOf(before))]),
    ),
  })
  if (put) {
    const base = fetchMock.getMockImplementation()!
    fetchMock.mockImplementation((url: string, init?: RequestInit) => {
      if (init?.method === 'PUT') return Promise.resolve(put(calls++, JSON.parse(String(init.body))))
      return base(url, init)
    })
  }
  const router = open(`/sessions/s/scenarios/${encodeURIComponent(key)}/edit`)
  return { fetchMock, router }
}

const putBodies = (fetchMock: ReturnType<typeof mockApi>) =>
  fetchMock.mock.calls.filter((c) => c[1]?.method === 'PUT').map((c) => JSON.parse(String(c[1]?.body)) as { dryRun: boolean; scenario: { steps: StepTree[] } })

const ready = () => screen.findByRole('heading', { level: 1, name: /· edit$/ })
const panel1 = () => screen.getByRole('region', { name: 'Scenarios' })
const panel2 = () => screen.getByRole('heading', { level: 1 }).closest('section') as HTMLElement
const panel3 = () => document.querySelector('section.p3') as HTMLElement
const steps = () => within(panel2()).getByRole('navigation', { name: 'Steps' })
const rowOf = (id: string) => within(steps()).getByRole('button', { name: new RegExp(`^${id} `) })
const button = (name: string) => within(panel2()).getByRole('button', { name })

/** Selects the row of a step: its form opens in panel 3. */
const pick = (id: string) => userEvent.click(rowOf(id))

/** Gives the step a new name through the form. */
async function rename(id: string, name: string) {
  await pick(id)
  const field = within(panel3()).getByLabelText('Step name')
  await userEvent.clear(field)
  await userEvent.type(field, name)
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Apply' }))
}

// ScenarioEdit.test.tsx: saveIsNotAvailableWithoutAChange (+ the tag `not saved`)
test('saveIsNotAvailableWithoutAChange', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  expect(button('Save')).toBeDisabled()
  expect(within(panel2()).queryByText('not saved')).not.toBeInTheDocument()
  expect(screen.queryByText('Save writes the scenario file. You can take it back.')).not.toBeInTheDocument()
  await rename('s001', 'other')
  expect(button('Save')).toBeEnabled()
  expect(screen.getByText('changed')).toBeInTheDocument()
  expect(within(panel2()).getByText('not saved')).toBeInTheDocument()
  // the second text of the button that writes (spec section 5.5)
  expect(button('Save')).toHaveAccessibleDescription('Save writes the scenario file. You can take it back.')
})

// Audit 2026-12-06: below 760 px the empty detail came before the steps. Without a step and without the add form, panel 3 is
// `p3--idle` (it comes after the steps there); a selected step or the add form makes it the first panel again.
test('panel3IsIdleUntilAStepIsSelectedOrTheAddFormOpens', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  expect(panel3()).toHaveClass('p3--idle')
  expect(within(panel3()).getByText('Select a step, or add a step.')).toBeInTheDocument()
  await userEvent.click(button('Add step'))
  expect(panel3()).not.toHaveClass('p3--idle')
  await pick('s001')
  expect(panel3()).not.toHaveClass('p3--idle')
  expect(within(panel3()).getByLabelText('Step name')).toBeInTheDocument()
})

// ScenarioEdit.test.tsx: aRemovedRowStaysWithRestore (`Remove` is now `Delete` of the selected row)
test('aRemovedRowStaysWithRestore', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  await pick('s001')
  await userEvent.click(button('Delete'))
  expect(button('Restore s001')).toBeInTheDocument()
  expect(within(steps()).queryByRole('button', { name: /^s001 / })).not.toBeInTheDocument()
  expect(button('Save')).toBeEnabled()
  // The focus goes to the button that takes the delete back.
  expect(button('Restore s001')).toHaveFocus()
  await userEvent.click(button('Restore s001'))
  expect(rowOf('s001')).toBeInTheDocument()
  expect(button('Save')).toBeDisabled()
})

// ScenarioEdit.test.tsx: moveChangesTheOrderAndTheEndsHaveNoButton (the buttons are on the selected row only)
test('moveChangesTheOrderAndTheEndsHaveNoButton', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002')]), () => json(saved))
  await ready()
  expect(within(panel2()).queryByRole('button', { name: 'Move up' })).not.toBeInTheDocument()
  await pick('s001')
  expect(button('Move up')).toBeDisabled()
  expect(button('Move down')).toBeEnabled()
  await pick('s002')
  expect(button('Move down')).toBeDisabled()
  await pick('s001')
  await userEvent.click(button('Move down'))
  expect(screen.getAllByText('moved')).toHaveLength(2)
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[0].scenario.steps.map((s) => s.id)).toEqual(['s002', 's001'])
})

// ScenarioEdit.test.tsx: saveSendsADryRunFirst
test('saveSendsADryRunFirst', async () => {
  const { fetchMock } = editor(editData([step('s001')]), () => json(saved))
  await ready()
  await rename('s001', 'other')
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  const [first, second] = putBodies(fetchMock)
  expect(first.dryRun).toBe(true)
  expect(second.dryRun).toBe(false)
  expect(first.scenario.steps[0]).toMatchObject({ id: 's001', name: 'other', action: { type: 'CLICK' } })
})

// ScenarioEdit.test.tsx: withRemovedGoldensThePageAsks (the question is in panel 2)
test('withRemovedGoldensThePageAsks', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002'), step('s005')]), (call) =>
    json(call === 0 ? { saved: false, goldenRemoved: ['s002', 's005'], ids: [] } : saved),
  )
  await ready()
  await pick('s002')
  await userEvent.click(button('Delete'))
  await userEvent.click(button('Save'))
  expect(await within(panel2()).findByText('Save? The goldens of s002 and s005 will be removed. The next run gives No golden for them.')).toBeInTheDocument()
  expect(putBodies(fetchMock)).toHaveLength(1)
  await userEvent.click(within(screen.getByRole('group', { name: 'Save the scenario' })).getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[1].dryRun).toBe(false)
})

// ScenarioEdit.test.tsx: withoutRemovedGoldensThePageSavesAtOnce
test('withoutRemovedGoldensThePageSavesAtOnce', async () => {
  const { fetchMock } = editor(editData([step('s001')]), () => json(saved))
  await ready()
  await rename('s001', 'other')
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(screen.queryByText(/will be removed/)).not.toBeInTheDocument()
})

// ScenarioEdit.test.tsx: afterASaveThePageGoesToTheScenarioPage (+ the list of panel 1 loads again)
test('afterASaveThePageGoesToTheScenarioPage', async () => {
  const { router, fetchMock } = editor(editData([step('s001')]), () => json(saved))
  await ready()
  const lists = () => fetchMock.mock.calls.filter((c) => c[0] === '/api/v1/sessions/s/scenarios').length
  const before = lists()
  await rename('s001', 'other')
  await userEvent.click(button('Save'))
  expect(await screen.findByText('Saved. Run the session and approve the changed steps.')).toBeInTheDocument()
  expect(router.state.location.pathname).toBe(`/sessions/s/scenarios/${KEY}`)
  expect(lists()).toBe(before + 1)
})

// ScenarioEdit.test.tsx: aCheckProblemShowsAtItsRow (the form of the row opens in panel 3 with the problem)
test('aCheckProblemShowsAtItsRow', async () => {
  editor(editData([step('s001'), step('s002')]), () =>
    json({ error: 'scenario: s002 name: name must be one line', fields: [{ step: 's002', field: 'name', message: 'name must be one line' }] }, 400),
  )
  await ready()
  await rename('s001', 'other')
  await userEvent.click(button('Save'))
  const message = await within(panel3()).findByText('name must be one line')
  expect(message.closest('form')).toHaveAccessibleName('Edit s002')
  expect(rowOf('s002')).toHaveAttribute('aria-current', 'true')
  // the row of the step has the error mark and says it (WP-16 browser pass D-8); the other row has no mark
  expect(rowOf('s002').querySelector('[data-mark="cross"]')).not.toBeNull()
  expect(rowOf('s002')).toHaveAccessibleName(/Error$/)
  expect(rowOf('s001').querySelector('[data-mark="cross"]')).toBeNull()
  expect(button('Save')).toBeEnabled()
})

// ScenarioEdit.test.tsx: aCheckProblemOfANewStepShowsAtItsIndex (the form of the new row opens in panel 3)
test('aCheckProblemOfANewStepShowsAtItsIndex', async () => {
  editor(editData([step('s001')]), () => json({ error: 'scenario: #1 type', fields: [{ index: 1, field: 'type', message: 'the step needs an action' }] }, 400))
  await ready()
  await pick('s001')
  await userEvent.click(button('Add step'))
  await userEvent.type(within(panel3()).getByLabelText('Step name'), 'fresh')
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Apply' }))
  await userEvent.click(button('Save'))
  const message = await within(panel3()).findByText('the step needs an action')
  expect(within(message.closest('form') as HTMLElement).getByLabelText('Step name')).toHaveValue('fresh')
  expect(rowOf('new')).toHaveAttribute('aria-current', 'true')
})

// ScenarioEdit.test.tsx: a409ForAChangedFileShowsTheTextAndLoadAgain (the text without the server prefix)
test('a409ForAChangedFileShowsTheTextAndLoadAgain', async () => {
  const { fetchMock } = editor(editData([step('s001')]), () =>
    json({ error: 'scenario: the file changed on the disk. Load the page again.' }, 409),
  )
  await ready()
  await rename('s001', 'other')
  await userEvent.click(button('Save'))
  expect(await within(panel2()).findByText('the file changed on the disk. Load the page again.')).toBeInTheDocument()
  expect(screen.queryByText(/^scenario: /)).not.toBeInTheDocument()
  expect(screen.getByText(/The changes of this page are lost then\./)).toBeInTheDocument()
  const before = fetchMock.mock.calls.filter((c) => c[0] === EDIT).length
  await userEvent.click(button('Load again'))
  await waitFor(() => expect(fetchMock.mock.calls.filter((c) => c[0] === EDIT).length).toBe(before + 1))
  await waitFor(() => expect(screen.queryByRole('button', { name: 'Load again' })).not.toBeInTheDocument())
  expect(screen.getByText('name s001')).toBeInTheDocument()
})

// ScenarioEdit.test.tsx: canSaveFalseShowsTheReasonAndSaveStaysAvailable (the texts without the server prefix)
test('canSaveFalseShowsTheReasonAndSaveStaysAvailable', async () => {
  // The run that made canSave false can end while the page is open: the dry run asks the server again.
  const { fetchMock } = editor(editData([step('s001'), step('s002')], { canSave: false, reason: 'scenario: a run of this session is in progress' }), () =>
    json({ error: 'scenario: a run of this session is in progress' }, 409),
  )
  await ready()
  expect(within(panel2()).getByText('a run of this session is in progress')).toBeInTheDocument()
  await pick('s001')
  await userEvent.click(button('Delete'))
  expect(button('Save')).toBeEnabled()
  // canSave false: Save stays available with the default style
  expect(button('Save')).not.toHaveClass('btn--primary')
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(1))
  expect(putBodies(fetchMock)[0].dryRun).toBe(true)
  expect(await within(panel2()).findAllByText('a run of this session is in progress')).toHaveLength(2)
  // The draft stays.
  expect(button('Restore s001')).toBeInTheDocument()
  expect(button('Save')).toBeEnabled()
})

// ScenarioEdit.test.tsx: aChangeClosesTheQuestionOfTheRemovedGoldens
test('aChangeClosesTheQuestionOfTheRemovedGoldens', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002'), step('s005')]), (call) =>
    json(call === 0 ? { saved: false, goldenRemoved: ['s002'], ids: [] } : saved),
  )
  await ready()
  await pick('s001')
  await userEvent.click(button('Delete'))
  await userEvent.click(button('Save'))
  expect(await screen.findByText(/will be removed/)).toBeInTheDocument()
  await userEvent.click(button('Restore s001'))
  expect(screen.queryByText(/will be removed/)).not.toBeInTheDocument()
  expect(putBodies(fetchMock)).toHaveLength(1)
})

// ScenarioEdit.test.tsx: cancelWithoutChangesLeavesAtOnce
test('cancelWithoutChangesLeavesAtOnce', async () => {
  const { router } = editor(editData([step('s001')]))
  await ready()
  await userEvent.click(button('Cancel'))
  await waitFor(() => expect(router.state.location.pathname).toBe(`/sessions/s/scenarios/${KEY}`))
})

// ScenarioEdit.test.tsx: cancelWithChangesAsks (the question is in panel 2)
test('cancelWithChangesAsks', async () => {
  const { router } = editor(editData([step('s001')]))
  await ready()
  await pick('s001')
  await userEvent.click(button('Delete'))
  await userEvent.click(button('Cancel'))
  expect(await within(panel2()).findByText('Drop the changes of this page?')).toBeInTheDocument()
  expect(router.state.location.pathname).toMatch(/\/edit$/)
  await userEvent.click(screen.getByRole('button', { name: 'Keep editing' }))
  expect(screen.queryByText('Drop the changes of this page?')).not.toBeInTheDocument()
  await userEvent.click(button('Cancel'))
  await userEvent.click(await screen.findByRole('button', { name: 'Drop changes' }))
  await waitFor(() => expect(router.state.location.pathname).toBe(`/sessions/s/scenarios/${KEY}`))
})

// ScenarioEdit.test.tsx: aLinkWithChangesAsks
test('aLinkWithChangesAsks', async () => {
  const { router } = editor(editData([step('s001')]))
  await ready()
  await pick('s001')
  await userEvent.click(button('Delete'))
  await userEvent.click(screen.getByRole('link', { name: 's.smoker' }))
  expect(await screen.findByText('Drop the changes of this page?')).toBeInTheDocument()
  expect(router.state.location.pathname).toMatch(/\/edit$/)
})

test('aClickOnAnotherScenarioWithADraftAsksTheLeaveQuestion', async () => {
  const { router } = editor(editData([step('s001')]))
  await ready()
  await pick('s001')
  await userEvent.click(button('Delete'))
  await userEvent.click(within(panel1()).getByRole('link', { name: /Other/ }))
  expect(await within(panel2()).findByText('Drop the changes of this page?')).toBeInTheDocument()
  expect(router.state.location.pathname).toMatch(/\/edit$/)
  await userEvent.click(screen.getByRole('button', { name: 'Drop changes' }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/scenarios/other'))
  expect(await screen.findByRole('heading', { level: 1, name: 'Other' })).toBeInTheDocument()
})

// ScenarioEdit.test.tsx: theButtonDoesNotActWhileTheRequestIsOpen
test('theButtonDoesNotActWhileTheRequestIsOpen', async () => {
  let release: (r: Response) => void = () => {}
  const open = new Promise<Response>((resolve) => (release = resolve))
  const { fetchMock } = editor(editData([step('s001')]), () => open as unknown as Response)
  await ready()
  await rename('s001', 'other')
  const save = button('Save')
  await userEvent.click(save)
  await userEvent.click(save)
  await userEvent.click(save)
  expect(putBodies(fetchMock)).toHaveLength(1)
  expect(save).toBeDisabled()
  release(json(saved))
})

// ScenarioEdit.test.tsx: aRowThatTheFormDoesNotKnowHasNoEditAndCanMove (panel 3 has no form for it)
test('aRowThatTheFormDoesNotKnowHasNoEditAndCanMove', async () => {
  const odd = step('s002', { action: { type: 'LEVITATE', locator: { x: 1, y: 2 } }, future: 1 })
  const { fetchMock } = editor(editData([step('s001'), odd]), () => json(saved))
  await ready()
  await pick('s001')
  expect(within(panel3()).getByRole('form', { name: 'Edit s001' })).toBeInTheDocument()
  expect(within(steps()).getByText('name s002')).toBeInTheDocument()
  expect(within(steps()).getByText('no form for this step')).toBeInTheDocument()
  await pick('s002')
  expect(within(panel3()).queryByRole('form')).not.toBeInTheDocument()
  expect(within(panel3()).getByText('No form for this step. Move it or delete it in the list.')).toBeInTheDocument()
  await userEvent.click(button('Move up'))
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[0].scenario.steps[0]).toEqual(odd)
})

// ScenarioEdit.test.tsx: theFoldHasTheTimeLimitsAndTheIgnoreRules (the fold is now the tab `Scenario settings`)
test('theSettingsTabHasTheTimeLimitsAndTheIgnoreRules', async () => {
  const { fetchMock } = editor(
    editData([step('s001')], {}, { ignore: { paths: ['a.b', 'c'], attributes: ['x'], valuePatterns: ['\\d+'], fields: [] } }),
    () => json(saved),
  )
  await ready()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  expect(screen.getByLabelText('Startup time limit (ms)')).toHaveValue('30000')
  expect(screen.getByLabelText('Quiet time (ms)')).toHaveValue('300')
  expect(screen.getByLabelText('Step time limit (ms)')).toHaveValue('5000')
  const paths = screen.getByLabelText('Ignored paths')
  expect(paths).toHaveValue('a.b\nc')
  expect(screen.getByLabelText('Ignored attributes')).toHaveValue('x')
  expect(screen.getByLabelText('Ignored value patterns')).toHaveValue('\\d+')
  await userEvent.type(paths, '\nd')
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock).length).toBeGreaterThan(0))
  expect((putBodies(fetchMock)[0].scenario as unknown as { ignore: { paths: string[] } }).ignore.paths).toEqual(['a.b', 'c', 'd'])
})

const FIELDS_HINT = 'One rule on each line: the attributes, a space, the path regex. Example: text @SettingsDialog\\.modelField$'
const ignoreOf = (body: { scenario: unknown }) => (body.scenario as { ignore?: { fields: unknown } }).ignore

test('theFieldRulesAreAFourthTextAreaWithAHint', async () => {
  const { fetchMock } = editor(
    editData([step('s001')], {}, { ignore: { paths: [], attributes: [], valuePatterns: [], fields: [{ path: 'a b$', attributes: ['text', 'enabled'] }] } }),
    () => json(saved),
  )
  await ready()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  const area = screen.getByLabelText('Ignored attributes of a component')
  expect(area).toHaveValue('text,enabled a b$')
  expect(screen.getByText(FIELDS_HINT)).toBeInTheDocument()
  await userEvent.type(area, '\nvalue c$')
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock).length).toBeGreaterThan(0))
  expect(ignoreOf(putBodies(fetchMock)[0])?.fields).toEqual([
    { path: 'a b$', attributes: ['text', 'enabled'] },
    { path: 'c$', attributes: ['value'] },
  ])
})

test('unchangedFieldRulesSendNoIgnore', async () => {
  const withRule = editData([step('s001')], {}, { ignore: { paths: [], attributes: [], valuePatterns: [], fields: [{ path: 'a$', attributes: ['text'] }] } })
  const { fetchMock } = editor(withRule, () => json(saved))
  await ready()
  await rename('s001', 'other')
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock).length).toBeGreaterThan(0))
  expect(ignoreOf(putBodies(fetchMock)[0])).toBeUndefined()
})

test('anEmptiedFieldRulesTextSendsAnEmptyList', async () => {
  const withRule = editData([step('s001')], {}, { ignore: { paths: [], attributes: [], valuePatterns: [], fields: [{ path: 'a$', attributes: ['text'] }] } })
  const { fetchMock } = editor(withRule, () => json(saved))
  await ready()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  await userEvent.clear(screen.getByLabelText('Ignored attributes of a component'))
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock).length).toBeGreaterThan(0))
  expect(ignoreOf(putBodies(fetchMock)[0])?.fields).toEqual([])
})

test('aFieldRuleLineWithoutASpaceShowsAProblemAtTheFieldAndSendsNothing', async () => {
  const { fetchMock } = editor(editData([step('s001')]), () => json(saved))
  await ready()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  await userEvent.type(screen.getByLabelText('Ignored attributes of a component'), 'ok a$\ntext')
  await userEvent.click(button('Save'))
  expect(await screen.findByText('Line 2: Write the attributes, a space, then the path regex.')).toBeInTheDocument()
  expect(screen.getByLabelText('Ignored attributes of a component')).toHaveAttribute('aria-invalid', 'true')
  expect(putBodies(fetchMock)).toHaveLength(0)
})

// P-1 (F-35 Windows check): the focus showed the field, but its problem text below stayed outside the visible part of the panel.
test('theProblemOfAFieldRuleScrollsTheWholeFieldWithItsTextIntoView', async () => {
  const scrolled: Element[] = []
  const scroll = vi.fn(function (this: Element) {
    scrolled.push(this)
  })
  Element.prototype.scrollIntoView = scroll
  try {
    editor(editData([step('s001')]), () => json(saved))
    await ready()
    await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
    await userEvent.type(screen.getByLabelText('Ignored attributes of a component'), 'ok a$\ntext')
    await userEvent.click(button('Save'))
    const text = await screen.findByText('Line 2: Write the attributes, a space, then the path regex.')
    await waitFor(() => expect(scrolled.some((e) => e.contains(text) && e.contains(screen.getByLabelText('Ignored attributes of a component')))).toBe(true))
  } finally {
    delete (Element.prototype as Partial<Element>).scrollIntoView
  }
})

test('aServerProblemOfAFieldRuleShowsAtTheField', async () => {
  editor(editData([step('s001')]), () =>
    json({ error: 'scenario: ignore.fields[0].path', fields: [{ field: 'ignore.fields[0].path', message: 'the regular expression is not valid' }] }, 400),
  )
  await ready()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  await userEvent.type(screen.getByLabelText('Ignored attributes of a component'), 'text (')
  await userEvent.click(button('Save'))
  expect(await screen.findByText('ignore.fields[0].path: the regular expression is not valid')).toBeInTheDocument()
  expect(screen.getByLabelText('Ignored attributes of a component')).toHaveAttribute('aria-invalid', 'true')
})

// ScenarioEdit.test.tsx: aClearedLimitShowsAnErrorAndSendsNothing
test('aClearedLimitShowsAnErrorAndSendsNothing', async () => {
  const { fetchMock } = editor(editData([step('s001')]), () => json(saved))
  await ready()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  await userEvent.clear(screen.getByLabelText('Quiet time (ms)'))
  await userEvent.click(button('Save'))
  expect(await screen.findByText('Enter a whole number above 0.')).toBeInTheDocument()
  expect(putBodies(fetchMock)).toHaveLength(0)
})

// F-54: after a failed save, each key press in another field gave the focus back to the field with the problem.
test('anEditOfAnotherFieldKeepsTheFocusAfterAFailedSave', async () => {
  editor(editData([step('s001')]), () => json(saved))
  await ready()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  await userEvent.clear(screen.getByLabelText('Quiet time (ms)'))
  await userEvent.click(button('Save'))
  await waitFor(() => expect(screen.getByLabelText('Quiet time (ms)')).toHaveFocus())
  const description = screen.getByLabelText('Description')
  await userEvent.click(description)
  await userEvent.type(description, 'abc')
  expect(description).toHaveFocus()
  expect(description).toHaveValue('abc')
})

test('theScenarioSettingsAreATab', async () => {
  editor(editData([step('s001')], {}, { description: 'Orders of a customer' }), () =>
    json({ error: 'scenario: quietMs', fields: [{ field: 'quietMs', message: 'quietMs must be above 0' }] }, 400),
  )
  await ready()
  const tabs = within(panel3()).getAllByRole('tab')
  expect(tabs.map((t) => t.textContent)).toEqual(['Step', 'Scenario settings'])
  expect(within(panel3()).getByRole('tab', { name: 'Step' })).toHaveAttribute('aria-selected', 'true')
  expect(screen.queryByLabelText('Description')).not.toBeInTheDocument()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  expect(within(panel3()).getByRole('tabpanel')).toContainElement(screen.getByLabelText('Description'))
  expect(screen.getByLabelText('Description')).toHaveValue('Orders of a customer')
  // A limit problem of the server opens the tab, also from the tab `Step`, and its field gets the focus.
  await rename('s001', 'other')
  expect(within(panel3()).getByRole('tab', { name: 'Step' })).toHaveAttribute('aria-selected', 'true')
  await userEvent.click(button('Save'))
  await waitFor(() => expect(within(panel3()).getByRole('tab', { name: 'Scenario settings' })).toHaveAttribute('aria-selected', 'true'))
  expect(screen.getByLabelText('Quiet time (ms)')).toHaveAccessibleDescription('quietMs must be above 0')
  await waitFor(() => expect(screen.getByLabelText('Quiet time (ms)')).toHaveFocus())
})

// ScenarioEdit.test.tsx: theGroupOfAStepShowsAsAHeader (a group is a label row, as in view mode)
test('theGroupOfAStepShowsAsALabelRow', async () => {
  editor(editData([step('s001'), step('s002', { group: 'Form' }), step('s003')]))
  await ready()
  const items = Array.from(steps().querySelectorAll('li')).map((li) => (li.classList.contains('grp') ? `#${li.textContent}` : li.textContent?.slice(0, 4)))
  expect(items).toEqual(['s001', '#Form', 's002', 's003'])
})

// ScenarioEdit.test.tsx: aStepWithABlankAndANonAsciiKeyHasItsEditPath
test('aStepWithABlankAndANonAsciiKeyHasItsEditPath', async () => {
  const key = 'orders create ü.json'
  editor(editData([step('s001')]), () => json(saved), key)
  expect(await ready()).toBeInTheDocument()
  expect(within(panel1()).getByRole('link', { name: /Orders create/ })).toHaveAttribute('aria-current', 'true')
})

const componentCalls = (fetchMock: ReturnType<typeof mockApi>) =>
  fetchMock.mock.calls.map((c) => String(c[0])).filter((u) => u.includes('/components?')).map((u) => u.split('?before=')[1])

// ScenarioEdit.test.tsx: onlyOneFormIsOpenAtATime
test('onlyOneFormIsOpenAtATime', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  await pick('s001')
  expect(screen.getAllByRole('form')).toHaveLength(1)
  await pick('s002')
  expect(screen.getAllByRole('form')).toHaveLength(1)
  expect(screen.getByRole('form', { name: 'Edit s002' })).toBeInTheDocument()
  await userEvent.click(button('Add step'))
  expect(screen.getAllByRole('form')).toHaveLength(1)
  expect(screen.getByRole('form', { name: 'New step' })).toBeInTheDocument()
})

// ScenarioEdit.test.tsx: theFormAsksForTheComponentsBeforeItsStep (`Add step` adds after the selected row, else at the end)
test('theFormAsksForTheComponentsBeforeItsStep', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002')]))
  await ready()
  await pick('s002')
  await screen.findByText('components before this step, from the golden of s001')
  expect(componentCalls(fetchMock)).toEqual(['s002'])
  // after s001: the nearest loaded row after the place is s002
  await pick('s001')
  await waitFor(() => expect(componentCalls(fetchMock)).toEqual(['s002', 's001']))
  await userEvent.click(button('Add step'))
  await waitFor(() => expect(componentCalls(fetchMock)).toEqual(['s002', 's001', 's002']))
  // no row selected: after the last row, no value
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Close' }))
  await userEvent.click(button('Add step'))
  await waitFor(() => expect(componentCalls(fetchMock)).toEqual(['s002', 's001', 's002', '']))
})

// ScenarioEdit.test.tsx: theListLoadsWhileTheFormIsOpenAndThePickedNameGoesToTheSave
test('theListLoadsWhileTheFormIsOpenAndThePickedNameGoesToTheSave', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002')]), () => json(saved))
  await ready()
  await pick('s001')
  const box = await within(panel3()).findByLabelText('Component')
  await userEvent.click(box)
  await userEvent.click(await screen.findByRole('option', { name: /demo\.for-s001/ }))
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Apply' }))
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[0].scenario.steps[0].action).toEqual({ type: 'CLICK', locator: { name: 'demo.for-s001' } })
})

// ScenarioEdit.test.tsx: aListThatDidNotLoadStillLetsTheUserType
test('aListThatDidNotLoadStillLetsTheUserType', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002')]))
  const base = fetchMock.getMockImplementation()!
  fetchMock.mockImplementation((url: string, init?: RequestInit) =>
    String(url).includes('/components?') ? Promise.resolve(json({ error: 'no snapshot' }, 500)) : base(url, init),
  )
  await ready()
  await pick('s001')
  expect(await screen.findByText('The list of components did not load. Type the name of the component.')).toBeInTheDocument()
  expect(screen.getByLabelText('Component')).toBeEnabled()
})

// ScenarioEdit.test.tsx: aSaveProblemOpensTheFormAtItsField
test('aSaveProblemOpensTheFormAtItsField', async () => {
  editor(editData([step('s001'), { ...step('s002'), action: { type: 'SET_TEXT', locator: { name: 'demo.x' } } }]), () =>
    json({ error: 'scenario: s002 value', fields: [{ step: 's002', field: 'value', message: 'SET_TEXT needs "value"' }] }, 400),
  )
  await ready()
  await pick('s001')
  await userEvent.type(within(panel3()).getByLabelText('Step name'), 'x')
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Apply' }))
  await userEvent.click(button('Save'))
  const form = await within(panel3()).findByRole('form', { name: 'Edit s002' })
  expect(within(form).getByLabelText('Value')).toHaveAccessibleDescription('SET_TEXT needs "value"')
  await waitFor(() => expect(within(form).getByLabelText('Value')).toHaveFocus())
})

// The P1 of the WP-12 audit: the problem of a new step has only its index.
test('aFieldProblemOfANewStepOpensTheFormInPanelThreeWithTheFocusOnTheField', async () => {
  editor(editData([step('s001')]), () =>
    json({ error: 'scenario: #1 matches', fields: [{ index: 1, field: 'matches', message: 'the regular expression is not valid' }] }, 400),
  )
  await ready()
  await userEvent.click(button('Add step'))
  await userEvent.selectOptions(within(panel3()).getByLabelText('Action'), 'WAIT_FOR')
  await userEvent.type(within(panel3()).getByLabelText('Matches'), '(')
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Apply' }))
  await userEvent.click(button('Save'))
  const form = await within(panel3()).findByRole('form')
  const matches = within(form).getByLabelText('Matches')
  expect(matches).toHaveAttribute('aria-invalid', 'true')
  expect(matches).toHaveAccessibleDescription(/the regular expression is not valid/)
  await waitFor(() => expect(matches).toHaveFocus())
  expect(rowOf('new')).toHaveAttribute('aria-current', 'true')
})

// ScenarioEdit.test.tsx: aStepThatTheFormEditsKeepsItsUnknownFieldsInTheSave
test('aStepThatTheFormEditsKeepsItsUnknownFieldsInTheSave', async () => {
  const odd = step('s001', { future: { a: 1 }, action: { type: 'CLICK', locator: { name: 'demo.x' }, delayMs: 40 } })
  const { fetchMock } = editor(editData([odd]), () => json(saved))
  await ready()
  await pick('s001')
  await userEvent.selectOptions(within(panel3()).getByLabelText('Click'), 'double')
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Apply' }))
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[0].scenario.steps[0]).toEqual({
    ...odd,
    action: { type: 'CLICK', locator: { name: 'demo.x' }, delayMs: 40, count: 2 },
  })
})

// ScenarioEdit.test.tsx: theFocusGoesToTheFormAndBackToTheButtonThatOpenedIt
test('theFocusGoesToTheFormAndBackToTheButtonThatOpenedIt', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  button('Add step').focus()
  await userEvent.keyboard('{Enter}')
  expect(within(panel3()).getByLabelText('Action')).toHaveFocus()
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Close' }))
  expect(button('Add step')).toHaveFocus()
  await pick('s002')
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Apply' }))
  expect(rowOf('s002')).toHaveFocus()
})

test('panelThreeHasTheLinkBackToTheSteps', async () => {
  editor(editData([step('s001')]))
  await ready()
  expect(panel2()).toHaveAttribute('id', 'scenario-steps')
  expect(within(panel3()).getByRole('link', { name: 'Back to the steps' })).toHaveAttribute('href', '#scenario-steps')
})

// Review M6: a revalidation from outside (the run control, the end of a run stream) keeps the draft; `Load again` still loads.
test('aRevalidationFromOutsideKeepsTheDraft', async () => {
  const { router, fetchMock } = editor(editData([step('s001'), step('s002')]))
  await ready()
  const edits = () => fetchMock.mock.calls.filter((c) => c[0] === EDIT).length
  const before = edits()
  await pick('s001')
  await userEvent.click(button('Delete'))
  await router.revalidate()
  await waitFor(() => expect(router.state.revalidation).toBe('idle'))
  expect(edits()).toBe(before)
  expect(button('Restore s001')).toBeInTheDocument()
  expect(within(panel2()).getByText('not saved')).toBeInTheDocument()
})

// Review M1: a row problem shows at its row while the tab `Scenario settings` is open.
test('aRowProblemShowsAtItsRowWhileTheSettingsTabIsOpen', async () => {
  editor(editData([step('s001'), step('s002')]), () =>
    json({
      error: 'scenario: s002 name',
      fields: [
        { field: 'quietMs', message: 'quietMs must be above 0' },
        { step: 's002', field: 'name', message: 'name must be one line' },
      ],
    }, 400),
  )
  await ready()
  await rename('s001', 'other')
  await userEvent.click(button('Save'))
  await waitFor(() => expect(within(panel3()).getByRole('tab', { name: 'Scenario settings' })).toHaveAttribute('aria-selected', 'true'))
  expect(within(steps()).getByText('name must be one line')).toBeInTheDocument()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Step' }))
  expect(within(panel3()).getByText('name must be one line')).toBeInTheDocument()
  expect(within(steps()).queryByText('name must be one line')).not.toBeInTheDocument()
})

// Review M2: the head of panel 3 says where the new step goes.
test('theHeadOfANewStepSaysWhereItGoes', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  await pick('s001')
  await userEvent.click(button('Add step'))
  expect(within(panel3()).getByRole('heading', { name: 'New step after s001' })).toBeInTheDocument()
  await userEvent.click(within(panel3()).getByRole('button', { name: 'Close' }))
  await userEvent.click(button('Add step'))
  expect(within(panel3()).getByRole('heading', { name: 'New step after s002' })).toBeInTheDocument()
})

// Review M3: a move to an end disables the button that has the focus: the focus goes to the other move button.
test('aMoveToAnEndKeepsTheFocusOnAMoveButton', async () => {
  editor(editData([step('s001'), step('s002'), step('s003')]))
  await ready()
  await pick('s002')
  await userEvent.click(button('Move up'))
  expect(button('Move up')).toBeDisabled()
  expect(button('Move down')).toHaveFocus()
  await userEvent.click(button('Move down'))
  await userEvent.click(button('Move down'))
  expect(button('Move down')).toBeDisabled()
  expect(button('Move up')).toHaveFocus()
})

// F-38: the check box `Skip this scenario` and the field `Reason` in the settings
test('skipThisScenarioSetsTheRootFields', async () => {
  const { fetchMock } = editor(editData([step('s001')]))
  await ready()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  await userEvent.click(screen.getByLabelText('Skip this scenario'))
  await userEvent.type(screen.getByLabelText('Reason'), 'flaky')
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock).length).toBeGreaterThan(0))
  expect(putBodies(fetchMock).at(-1)).toMatchObject({ scenario: { skip: true, skipReason: 'flaky' } })
})

test('aSkippedScenarioOpensCheckedAndUncheckingSendsSkipFalse', async () => {
  const { fetchMock } = editor(editData([step('s001')], {}, { skip: true, skipReason: 'flaky' }))
  await ready()
  await userEvent.click(within(panel3()).getByRole('tab', { name: 'Scenario settings' }))
  expect(screen.getByLabelText('Skip this scenario')).toBeChecked()
  expect(screen.getByLabelText('Reason')).toHaveValue('flaky')
  await userEvent.click(screen.getByLabelText('Skip this scenario'))
  await userEvent.click(button('Save'))
  await waitFor(() => expect(putBodies(fetchMock).length).toBeGreaterThan(0))
  expect(putBodies(fetchMock).at(-1)).toMatchObject({ scenario: { skip: false, skipReason: 'flaky' } })
})

test('aSkippedStepHasTheSkippedMarkInTheEditorList', async () => {
  editor(editData([step('s001'), step('s002', { skip: true, skipReason: 'not ready' })]))
  await ready()
  const row = rowOf('s002')
  expect(row.querySelector('[data-mark="ring"]')).not.toBeNull()
  expect(row).toHaveAccessibleName(/Skipped/)
  expect(rowOf('s001').querySelector('[data-mark]')).toBeNull()
})
