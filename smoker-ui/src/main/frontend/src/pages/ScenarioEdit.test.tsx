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
    scenario: { name: 'Orders create', startupTimeoutMs: 30000, quietMs: 300, stepTimeoutMs: 5000, ignore: { paths: [], attributes: [], valuePatterns: [] }, steps, ...tree },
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

function editor(data: ScenarioEdit, put?: Put, key = KEY) {
  const editUrl = `/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}/edit`
  const putUrl = `PUT /api/v1/sessions/s/scenarios/${encodeURIComponent(key)}`
  let calls = 0
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [editUrl]: () => json(data),
    // The scenario page after a save is the workbench: it loads the list too.
    '/api/v1/sessions/s/scenarios': () => json([{ key, name: 'Orders create', steps: 0, golden: true }]),
    [`/api/v1/sessions/s/scenarios/${encodeURIComponent(key)}`]: () => json({ key, name: 'Orders create', file: 'f', startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [] }, steps: [] }),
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

const ready = () => screen.findByRole('heading', { level: 1, name: /Edit/ })

/** Gives the step a new name through the form. */
async function rename(id: string, name: string) {
  await userEvent.click(screen.getByRole('button', { name: `Edit ${id}` }))
  const field = screen.getByLabelText('Name')
  await userEvent.clear(field)
  await userEvent.type(field, name)
  await userEvent.click(screen.getByRole('button', { name: 'Apply' }))
}

test('saveIsNotAvailableWithoutAChange', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
  await rename('s001', 'other')
  expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled()
  expect(screen.getByText('changed')).toBeInTheDocument()
})

test('aRemovedRowStaysWithRestore', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Remove s001' }))
  expect(screen.getByRole('button', { name: 'Restore s001' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Edit s001' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled()
  await userEvent.click(screen.getByRole('button', { name: 'Restore s001' }))
  expect(screen.getByRole('button', { name: 'Edit s001' })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
})

test('moveChangesTheOrderAndTheEndsHaveNoButton', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002')]), () => json(saved))
  await ready()
  expect(screen.getByRole('button', { name: 'Up s001' })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Down s002' })).toBeDisabled()
  await userEvent.click(screen.getByRole('button', { name: 'Down s001' }))
  expect(screen.getAllByText('moved')).toHaveLength(2)
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[0].scenario.steps.map((s) => s.id)).toEqual(['s002', 's001'])
})

test('saveSendsADryRunFirst', async () => {
  const { fetchMock } = editor(editData([step('s001')]), () => json(saved))
  await ready()
  await rename('s001', 'other')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  const [first, second] = putBodies(fetchMock)
  expect(first.dryRun).toBe(true)
  expect(second.dryRun).toBe(false)
  expect(first.scenario.steps[0]).toMatchObject({ id: 's001', name: 'other', action: { type: 'CLICK' } })
})

test('withRemovedGoldensThePageAsks', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002'), step('s005')]), (call) =>
    json(call === 0 ? { saved: false, goldenRemoved: ['s002', 's005'], ids: [] } : saved),
  )
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Remove s002' }))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  expect(await screen.findByText('Save? The goldens of s002 and s005 will be removed. The next run gives No golden for them.')).toBeInTheDocument()
  expect(putBodies(fetchMock)).toHaveLength(1)
  await userEvent.click(within(screen.getByRole('group', { name: 'Save the scenario' })).getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[1].dryRun).toBe(false)
})

test('withoutRemovedGoldensThePageSavesAtOnce', async () => {
  const { fetchMock } = editor(editData([step('s001')]), () => json(saved))
  await ready()
  await rename('s001', 'other')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(screen.queryByText(/will be removed/)).not.toBeInTheDocument()
})

test('afterASaveThePageGoesToTheScenarioPage', async () => {
  const { router } = editor(editData([step('s001')]), () => json(saved))
  await ready()
  await rename('s001', 'other')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  expect(await screen.findByText('Saved. Run the session and approve the changed steps.')).toBeInTheDocument()
  expect(router.state.location.pathname).toBe(`/sessions/s/scenarios/${KEY}`)
})

test('aCheckProblemShowsAtItsRow', async () => {
  editor(editData([step('s001'), step('s002')]), () =>
    json({ error: 'scenario: s002 name: name must be one line', fields: [{ step: 's002', field: 'name', message: 'name must be one line' }] }, 400),
  )
  await ready()
  await rename('s001', 'other')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  const message = await screen.findByText('name must be one line')
  expect(message.closest('li')).toHaveTextContent('s002')
  expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled()
})

test('aCheckProblemOfANewStepShowsAtItsIndex', async () => {
  editor(editData([step('s001')]), () => json({ error: 'scenario: #1 type', fields: [{ index: 1, field: 'type', message: 'the step needs an action' }] }, 400))
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Add step here' }))
  await userEvent.type(screen.getByLabelText('Name'), 'fresh')
  await userEvent.click(screen.getByRole('button', { name: 'Apply' }))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  const message = await screen.findByText('the step needs an action')
  expect(message.closest('li')).toHaveTextContent('fresh')
})

test('a409ForAChangedFileShowsTheTextAndLoadAgain', async () => {
  const { fetchMock } = editor(editData([step('s001')]), () =>
    json({ error: 'scenario: the file changed on the disk. Load the page again.' }, 409),
  )
  await ready()
  await rename('s001', 'other')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  expect(await screen.findByText('scenario: the file changed on the disk. Load the page again.')).toBeInTheDocument()
  expect(screen.getByText(/The changes of this page are lost then\./)).toBeInTheDocument()
  const before = fetchMock.mock.calls.filter((c) => c[0] === EDIT).length
  await userEvent.click(screen.getByRole('button', { name: 'Load again' }))
  await waitFor(() => expect(fetchMock.mock.calls.filter((c) => c[0] === EDIT).length).toBe(before + 1))
  await waitFor(() => expect(screen.queryByRole('button', { name: 'Load again' })).not.toBeInTheDocument())
  expect(screen.getByText('name s001')).toBeInTheDocument()
})

test('canSaveFalseShowsTheReasonAndSaveStaysAvailable', async () => {
  // The run that made canSave false can end while the page is open: the dry run asks the server again.
  const { fetchMock } = editor(editData([step('s001'), step('s002')], { canSave: false, reason: 'scenario: a run of this session is in progress' }), () =>
    json({ error: 'scenario: a run of this session is in progress' }, 409),
  )
  await ready()
  expect(screen.getByText('scenario: a run of this session is in progress')).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Remove s001' }))
  expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled()
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(1))
  expect(putBodies(fetchMock)[0].dryRun).toBe(true)
  expect(await screen.findAllByText('scenario: a run of this session is in progress')).toHaveLength(2)
  // The draft stays.
  expect(screen.getByRole('button', { name: 'Restore s001' })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled()
})

test('aChangeClosesTheQuestionOfTheRemovedGoldens', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002'), step('s005')]), (call) =>
    json(call === 0 ? { saved: false, goldenRemoved: ['s002'], ids: [] } : saved),
  )
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Remove s001' }))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  expect(await screen.findByText(/will be removed/)).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Restore s001' }))
  expect(screen.queryByText(/will be removed/)).not.toBeInTheDocument()
  expect(putBodies(fetchMock)).toHaveLength(1)
})

test('cancelWithoutChangesLeavesAtOnce', async () => {
  const { router } = editor(editData([step('s001')]))
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  await waitFor(() => expect(router.state.location.pathname).toBe(`/sessions/s/scenarios/${KEY}`))
})

test('cancelWithChangesAsks', async () => {
  const { router } = editor(editData([step('s001')]))
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Remove s001' }))
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(await screen.findByText('Drop the changes of this page?')).toBeInTheDocument()
  expect(router.state.location.pathname).toMatch(/\/edit$/)
  await userEvent.click(screen.getByRole('button', { name: 'Keep editing' }))
  expect(screen.queryByText('Drop the changes of this page?')).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Drop changes' }))
  await waitFor(() => expect(router.state.location.pathname).toBe(`/sessions/s/scenarios/${KEY}`))
})

test('aLinkWithChangesAsks', async () => {
  const { router } = editor(editData([step('s001')]))
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Remove s001' }))
  await userEvent.click(screen.getByRole('link', { name: 's.smoker' }))
  expect(await screen.findByText('Drop the changes of this page?')).toBeInTheDocument()
  expect(router.state.location.pathname).toMatch(/\/edit$/)
})

test('theButtonDoesNotActWhileTheRequestIsOpen', async () => {
  let release: (r: Response) => void = () => {}
  const open = new Promise<Response>((resolve) => (release = resolve))
  const { fetchMock } = editor(editData([step('s001')]), () => open as unknown as Response)
  await ready()
  await rename('s001', 'other')
  const button = screen.getByRole('button', { name: 'Save' })
  await userEvent.click(button)
  await userEvent.click(button)
  await userEvent.click(button)
  expect(putBodies(fetchMock)).toHaveLength(1)
  expect(button).toBeDisabled()
  release(json(saved))
})

test('aRowThatTheFormDoesNotKnowHasNoEditAndCanMove', async () => {
  const odd = step('s002', { action: { type: 'LEVITATE', locator: { x: 1, y: 2 } }, future: 1 })
  const { fetchMock } = editor(editData([step('s001'), odd]), () => json(saved))
  await ready()
  expect(screen.getByRole('button', { name: 'Edit s001' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Edit s002' })).not.toBeInTheDocument()
  expect(screen.getByText('name s002')).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Up s002' }))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[0].scenario.steps[0]).toEqual(odd)
})

test('theFoldHasTheTimeLimitsAndTheIgnoreRules', async () => {
  const { fetchMock } = editor(
    editData([step('s001')], {}, { ignore: { paths: ['a.b', 'c'], attributes: ['x'], valuePatterns: ['\\d+'] } }),
    () => json(saved),
  )
  await ready()
  await userEvent.click(screen.getByText('Time limits and ignore rules'))
  expect(screen.getByLabelText('Startup time limit (ms)')).toHaveValue('30000')
  expect(screen.getByLabelText('Quiet time (ms)')).toHaveValue('300')
  expect(screen.getByLabelText('Step time limit (ms)')).toHaveValue('5000')
  const paths = screen.getByLabelText('Ignored paths')
  expect(paths).toHaveValue('a.b\nc')
  expect(screen.getByLabelText('Ignored attributes')).toHaveValue('x')
  expect(screen.getByLabelText('Ignored value patterns')).toHaveValue('\\d+')
  await userEvent.type(paths, '\nd')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock).length).toBeGreaterThan(0))
  expect((putBodies(fetchMock)[0].scenario as unknown as { ignore: { paths: string[] } }).ignore.paths).toEqual(['a.b', 'c', 'd'])
})

test('aClearedLimitShowsAnErrorAndSendsNothing', async () => {
  const { fetchMock } = editor(editData([step('s001')]), () => json(saved))
  await ready()
  await userEvent.click(screen.getByText('Time limits and ignore rules'))
  await userEvent.clear(screen.getByLabelText('Quiet time (ms)'))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  expect(await screen.findByText('Enter a whole number above 0.')).toBeInTheDocument()
  expect(putBodies(fetchMock)).toHaveLength(0)
})

test('theGroupOfAStepShowsAsAHeader', async () => {
  editor(editData([step('s001'), step('s002', { group: 'Form' }), step('s003')]))
  await ready()
  expect(screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent)).toEqual(['Form'])
  expect(screen.getByRole('heading', { level: 2, name: 'Form' }).closest('section')).toHaveTextContent('s003')
})

test('aStepWithABlankAndANonAsciiKeyHasItsEditPath', async () => {
  const key = 'orders create ü.json'
  editor(editData([step('s001')]), () => json(saved), key)
  expect(await ready()).toBeInTheDocument()
})


const componentCalls = (fetchMock: ReturnType<typeof mockApi>) =>
  fetchMock.mock.calls.map((c) => String(c[0])).filter((u) => u.includes('/components?')).map((u) => u.split('?before=')[1])

test('onlyOneFormIsOpenAtATime', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Edit s001' }))
  expect(screen.getAllByRole('form')).toHaveLength(1)
  await userEvent.click(screen.getByRole('button', { name: 'Edit s002' }))
  expect(screen.getAllByRole('form')).toHaveLength(1)
  expect(screen.getByRole('form', { name: 'Edit s002' })).toBeInTheDocument()
  await userEvent.click(screen.getAllByRole('button', { name: 'Add step here' })[0])
  expect(screen.getAllByRole('form')).toHaveLength(1)
  expect(screen.getByRole('form', { name: 'New step' })).toBeInTheDocument()
})

test('theFormAsksForTheComponentsBeforeItsStep', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002')]))
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Edit s002' }))
  await screen.findByText('components before this step, from the golden of s001')
  expect(componentCalls(fetchMock)).toEqual(['s002'])
  // after s001: the nearest loaded row after the place is s002
  await userEvent.click(screen.getAllByRole('button', { name: 'Add step here' })[0])
  await waitFor(() => expect(componentCalls(fetchMock)).toEqual(['s002', 's002']))
  // after the last row: no value
  await userEvent.click(screen.getAllByRole('button', { name: 'Add step here' }).at(-1)!)
  await waitFor(() => expect(componentCalls(fetchMock)).toEqual(['s002', 's002', '']))
  // at the start: the first row
  await userEvent.click(screen.getByRole('button', { name: 'Add step at the start' }))
  await waitFor(() => expect(componentCalls(fetchMock)).toEqual(['s002', 's002', '', 's001']))
})

test('theListLoadsWhileTheFormIsOpenAndThePickedNameGoesToTheSave', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002')]), () => json(saved))
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Edit s001' }))
  const box = await screen.findByLabelText('Component')
  await userEvent.click(box)
  await userEvent.click(await screen.findByRole('option', { name: /demo\.for-s001/ }))
  await userEvent.click(screen.getByRole('button', { name: 'Apply' }))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[0].scenario.steps[0].action).toEqual({ type: 'CLICK', locator: { name: 'demo.for-s001' } })
})

test('aListThatDidNotLoadStillLetsTheUserType', async () => {
  const { fetchMock } = editor(editData([step('s001'), step('s002')]))
  const base = fetchMock.getMockImplementation()!
  fetchMock.mockImplementation((url: string, init?: RequestInit) =>
    String(url).includes('/components?') ? Promise.resolve(json({ error: 'no snapshot' }, 500)) : base(url, init),
  )
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Edit s001' }))
  expect(await screen.findByText('The list of components did not load. Type the name of the component.')).toBeInTheDocument()
  expect(screen.getByLabelText('Component')).toBeEnabled()
})

test('aSaveProblemOpensTheFormAtItsField', async () => {
  editor(editData([step('s001'), { ...step('s002'), action: { type: 'SET_TEXT', locator: { name: 'demo.x' } } }]), () =>
    json({ error: 'scenario: s002 value', fields: [{ step: 's002', field: 'value', message: 'SET_TEXT needs "value"' }] }, 400),
  )
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Edit s001' }))
  await userEvent.type(screen.getByLabelText('Name'), 'x')
  await userEvent.click(screen.getByRole('button', { name: 'Apply' }))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  const form = await screen.findByRole('form', { name: 'Edit s002' })
  expect(within(form).getByLabelText('Value')).toHaveAccessibleDescription('SET_TEXT needs "value"')
  await waitFor(() => expect(within(form).getByLabelText('Value')).toHaveFocus())
})

test('aStepThatTheFormEditsKeepsItsUnknownFieldsInTheSave', async () => {
  const odd = step('s001', { future: { a: 1 }, action: { type: 'CLICK', locator: { name: 'demo.x' }, delayMs: 40 } })
  const { fetchMock } = editor(editData([odd]), () => json(saved))
  await ready()
  await userEvent.click(screen.getByRole('button', { name: 'Edit s001' }))
  await userEvent.selectOptions(screen.getByLabelText('Click'), 'double')
  await userEvent.click(screen.getByRole('button', { name: 'Apply' }))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(putBodies(fetchMock)).toHaveLength(2))
  expect(putBodies(fetchMock)[0].scenario.steps[0]).toEqual({
    ...odd,
    action: { type: 'CLICK', locator: { name: 'demo.x' }, delayMs: 40, count: 2 },
  })
})

test('theFocusGoesToTheFormAndBackToTheButtonThatOpenedIt', async () => {
  editor(editData([step('s001'), step('s002')]))
  await ready()
  const add = screen.getAllByRole('button', { name: 'Add step here' })[0]
  add.focus()
  await userEvent.keyboard('{Enter}')
  expect(screen.getByLabelText('Name')).toHaveFocus()
  await userEvent.click(screen.getByRole('button', { name: 'Close' }))
  expect(screen.getAllByRole('button', { name: 'Add step here' })[0]).toHaveFocus()
  await userEvent.click(screen.getByRole('button', { name: 'Edit s002' }))
  await userEvent.click(screen.getByRole('button', { name: 'Apply' }))
  expect(screen.getByRole('button', { name: 'Edit s002' })).toHaveFocus()
})
