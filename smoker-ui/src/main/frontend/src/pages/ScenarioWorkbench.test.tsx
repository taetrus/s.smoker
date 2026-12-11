import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { bodyOf, detail, json, open, summary } from '../test-utils.tsx'
import type { ScenarioDetail, ScenarioSummary, SessionDetail } from '../types.ts'
import { reloadScenarios } from './ScenarioWorkbench.tsx'

afterEach(() => vi.unstubAllGlobals())

const scenario = (extra: Partial<ScenarioSummary>): ScenarioSummary => ({ key: 'a', name: 'a', steps: 3, golden: true, ...extra })

const detailOf = (s: ScenarioSummary): ScenarioDetail => ({
  key: s.key, name: s.name, file: `C:\\work\\p2\\scenarios\\${s.key}.json`, startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1,
  ignore: { paths: [], attributes: [], valuePatterns: [], fields: [] }, steps: [{ id: 's001', action: 'CLICK #x', golden: true, beforeWait: false }],
})

/** The session, the list, and the detail of each scenario of the list. Other answers come from `extra`. */
function api(list: () => ScenarioSummary[], session: SessionDetail = detail(), extra: Record<string, () => Response> = {}) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const key = init?.method && init.method !== 'GET' ? `${init.method} ${url}` : url
    if (extra[key]) return Promise.resolve(extra[key]())
    if (url === '/api/v1/sessions/s') return Promise.resolve(json(session))
    if (url === '/api/v1/sessions/s/scenarios') return Promise.resolve(json(list()))
    const m = /^\/api\/v1\/sessions\/s\/scenarios\/([^/]+)$/.exec(url)
    const found = m ? list().find((s) => s.key === decodeURIComponent(m[1])) : undefined
    if (found) return Promise.resolve(json(detailOf(found)))
    return Promise.resolve(json({ error: `no answer for ${key}` }, 404))
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

function scenarios(list: ScenarioSummary[], session = detail(), extra: Record<string, () => Response> = {}) {
  const fetchMock = api(() => list, session, extra)
  const router = open('/sessions/s/scenarios')
  return { router, fetchMock }
}

const panel1 = () => screen.getByRole('region', { name: 'Scenarios' })
const rowsOf = () => within(screen.getByRole('navigation', { name: 'Scenarios' })).getAllByRole('link')
const listCalls = (fetchMock: ReturnType<typeof api>) => fetchMock.mock.calls.filter((c) => c[0] === '/api/v1/sessions/s/scenarios').length

// Scenarios.test.tsx: eachRowHasTheNameTheLastStatusAndTheNumberOfSteps
test('eachRowHasTheNameTheLastStatusAndTheNumberOfSteps', async () => {
  scenarios([
    scenario({ key: 'orders-create', name: 'Orders create', steps: 9, lastStatus: 'FAIL' }),
    scenario({ key: 'login', name: 'login', steps: 1, lastStatus: 'PASS' }),
    scenario({ key: 'new', name: 'new one', golden: false }),
  ])
  await screen.findByRole('heading', { level: 1, name: 'Orders create' })
  const rows = rowsOf()
  expect(rows).toHaveLength(3)
  expect(rows[0]).toHaveAttribute('href', '/sessions/s/scenarios/orders-create')
  expect(rows[0]).toHaveTextContent('Orders create')
  // The status is the name of the mark, so it does not show by colour only.
  expect(within(rows[0]).getByRole('img', { name: 'Failed' })).toBeInTheDocument()
  expect(rows[0]).toHaveTextContent('9 steps')
  expect(rows[1]).toHaveTextContent('1 step')
  expect(rows[1]).not.toHaveTextContent('1 steps')
  expect(within(rows[2]).getByRole('img', { name: 'No run' })).toBeInTheDocument()
  expect(rows[2]).toHaveTextContent('3 steps · no golden')
  expect(rows[0]).not.toHaveTextContent('no golden')
  expect(panel1().querySelector('.ph')).toHaveTextContent('3')
  // The head of panel 1 is a label: the h1 of panel 2 is the first heading (audit 2026-12-06).
  expect(within(panel1()).queryByRole('heading')).toBeNull()
  expect(screen.getAllByRole('heading')[0].tagName).toBe('H1')
})

// Scenarios.test.tsx: aKeyWithSpecialCharactersIsEncodedInTheLink
test('aKeyWithSpecialCharactersIsEncodedInTheLink', async () => {
  scenarios([scenario({ key: 'a b#c%', name: 'odd' })])
  const link = await screen.findByRole('link', { name: /odd/ })
  expect(link).toHaveAttribute('href', '/sessions/s/scenarios/a%20b%23c%25')
})

// Review focus 1: a key with a blank and a non-ASCII character is selected, and its address is encoded one time.
test('aKeyWithABlankAndANonAsciiCharacterIsSelected', async () => {
  const { router } = scenarios([scenario({ key: 'orders create ü', name: 'orders create ü' })])
  await screen.findByRole('heading', { level: 1, name: 'orders create ü' })
  expect(router.state.location.pathname).toBe(`/sessions/s/scenarios/${encodeURIComponent('orders create ü')}`)
  expect(rowsOf()[0]).toHaveAttribute('aria-current', 'true')
})

// New: the list goes to the first scenario with replace, so Back skips the list.
test('theListGoesToTheFirstScenario', async () => {
  const { router } = scenarios([scenario({ key: 'login', name: 'login' }), scenario({ key: 'orders', name: 'orders' })])
  await screen.findByRole('heading', { level: 1, name: 'login' })
  expect(router.state.location.pathname).toBe('/sessions/s/scenarios/login')
  expect(router.state.historyAction).toBe('REPLACE')
  expect(rowsOf()[0]).toHaveAttribute('aria-current', 'true')
  expect(rowsOf()[1]).not.toHaveAttribute('aria-current')
})

// New: one request for the list; a click on another scenario loads only that scenario.
test('aClickOnAnotherScenarioLoadsOnlyThatScenario', async () => {
  const user = userEvent.setup()
  const { router, fetchMock } = scenarios([scenario({ key: 'login', name: 'login' }), scenario({ key: 'orders', name: 'orders' })])
  await screen.findByRole('heading', { level: 1, name: 'login' })
  await user.click(rowsOf()[1])
  await screen.findByRole('heading', { level: 1, name: 'orders' })
  expect(router.state.location.pathname).toBe('/sessions/s/scenarios/orders')
  expect(listCalls(fetchMock)).toBe(1)
  expect(fetchMock.mock.calls.filter((c) => c[0] === '/api/v1/sessions/s/scenarios/orders')).toHaveLength(1)
  expect(fetchMock.mock.calls.filter((c) => c[0] === '/api/v1/sessions/s/scenarios/login')).toHaveLength(1)
  expect(rowsOf()[1]).toHaveAttribute('aria-current', 'true')
})

// Scenarios.test.tsx: noScenarioShowsTheFolderAndTheRecordHint
test('noScenarioShowsTheFolderAndTheRecordHint', async () => {
  scenarios([])
  expect(await screen.findByText('No scenario yet')).toBeInTheDocument()
  expect(screen.getByText('C:\\work\\p2\\scenarios')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: /Copy path/ })).toBeInTheDocument()
  expect(screen.getByText(/record --scenario "?C:\\work\\p2\\scenarios\\<name>\.json/)).toBeInTheDocument()
})

// New (spec 10.3): panel 1 has the empty state, Record a scenario and the path; panels 2 and 3 have one line.
test('noScenarioShowsTheEmptyStateAndTheFolderPath', async () => {
  const { router } = scenarios([])
  await screen.findByText('No scenario yet')
  expect(router.state.location.pathname).toBe('/sessions/s/scenarios')
  const p1 = panel1()
  expect(within(p1).getByRole('heading', { level: 1, name: 'Scenarios' })).toBeInTheDocument()
  expect(within(p1).getByRole('button', { name: 'Record a scenario' })).toBeInTheDocument()
  expect(within(p1).getByText('C:\\work\\p2\\scenarios')).toBeInTheDocument()
  expect(within(p1).getByRole('button', { name: /Copy path/ })).toBeInTheDocument()
  const rest = screen.getByText('Record a scenario, or put a scenario file into the folder.')
  expect(p1).not.toContainElement(rest)
  await waitFor(() => expect(document.title).toBe('Scenarios - s.smoker'))
})

// Scenarios.test.tsx: theCopyButtonCopiesTheFolder
test('theCopyButtonCopiesTheFolder', async () => {
  const writeText = vi.fn().mockResolvedValue(undefined)
  vi.stubGlobal('navigator', { clipboard: { writeText } })
  scenarios([])
  await userEvent.click(await screen.findByRole('button', { name: /Copy path/ }))
  expect(writeText).toHaveBeenCalledWith('C:\\work\\p2\\scenarios')
})

// Scenarios.test.tsx: aFailedLoadKeepsTheAppBar
test('aFailedLoadKeepsTheAppBar', async () => {
  scenarios([], detail(), { '/api/v1/sessions/s/scenarios': () => json({ error: 'scenarios: folder unreadable' }, 500) })
  expect(await screen.findByRole('alert')).toHaveTextContent('scenarios: folder unreadable')
  expect(within(screen.getByRole('navigation', { name: 'Session' })).getByRole('link', { name: 'Scenarios' })).toHaveAttribute('aria-current', 'page')
})

// Scenarios.test.tsx: theKeyApplicationStartIsEncodedInTheLink
test('theKeyApplicationStartIsEncodedInTheLink', async () => {
  scenarios([scenario({ key: '(application start)', name: 'start' })])
  expect(await screen.findByRole('link', { name: /start/ })).toHaveAttribute('href', '/sessions/s/scenarios/(application%20start)')
})

// Scenarios.test.tsx: aFolderThatAShellCouldChangeHasNoRecordCommand
test('aFolderThatAShellCouldChangeHasNoRecordCommand', async () => {
  scenarios([], detail({ scenariosDir: '/work/$(x)/scenarios' }))
  expect(await screen.findByText('No scenario yet')).toBeInTheDocument()
  expect(screen.queryByText(/record --scenario/)).toBeNull()
  expect(screen.getByText(/Write the record command by hand/)).toBeInTheDocument()
})

// Scenarios.test.tsx: theRecordHintQuotesThePath
test('theRecordHintQuotesThePath', async () => {
  scenarios([], detail({ scenariosDir: '/work/my sessions/p2/scenarios' }))
  await screen.findByText('No scenario yet')
  expect(document.querySelector('code')?.textContent).toBe('record --scenario "/work/my sessions/p2/scenarios/<name>.json"')
})

// Scenarios.test.tsx: aFolderWithTheCharacter %j has no record command
test.each(['a\u201cb', 'a!b'])('aFolderWithTheCharacter %j has no record command', async (name) => {
  scenarios([], detail({ scenariosDir: `/work/${name}/scenarios` }))
  await screen.findByText('No scenario yet')
  expect(screen.queryByText(/record --scenario/)).toBeNull()
})

// Scenarios.test.tsx: aDamagedSuiteShowsTheErrorAndNoRecordHint
test('aDamagedSuiteShowsTheErrorAndNoRecordHint', async () => {
  const error = 'suite: C:\\work\\p2\\suite.json is not valid JSON: EOF'
  scenarios([], detail({ summary: summary({ state: 'invalid', scenarioCount: 0, error }) }))
  expect(await screen.findByRole('alert')).toHaveTextContent(error)
  expect(screen.getByRole('link', { name: 'Open settings' })).toHaveAttribute('href', '/sessions/s/settings')
  expect(screen.queryByText('No scenario yet')).toBeNull()
  expect(screen.queryByText(/record --scenario/)).toBeNull()
  expect(screen.queryByText('Record a scenario, or put a scenario file into the folder.')).toBeNull()
})

// Scenarios.test.tsx: aNewEmptySessionStillShowsTheRecordHint
test('aNewEmptySessionStillShowsTheRecordHint', async () => {
  scenarios([], detail({ summary: summary({ state: 'invalid', scenarioCount: 0, noScenario: true, error: "suite: 'scenarios' has no scenario" }) }))
  expect(await screen.findByText('No scenario yet')).toBeInTheDocument()
  expect(screen.queryByRole('alert')).toBeNull()
})

// Scenarios.test.tsx: recordAScenarioShowsTheNameFieldWithTheRuleAsHint (the form opens in panel 1)
test('recordAScenarioShowsTheNameFieldWithTheRuleAsHint', async () => {
  scenarios([scenario({})])
  await screen.findByRole('heading', { level: 1, name: 'a' })
  await userEvent.click(within(panel1()).getByRole('button', { name: 'Record a scenario' }))
  const field = within(panel1()).getByLabelText('Name')
  expect(field).toHaveAccessibleDescription('1 to 64 letters, digits, - and _')
  // the button starts the application with the recorder paused: it says so, and the capture stays with `Record`
  const start = within(panel1()).getByRole('button', { name: 'Start application' })
  expect(start).toHaveAccessibleDescription('Nothing is recorded until you click Record.')
  expect(within(panel1()).getByText('Nothing is recorded until you click Record.')).toBeVisible()
  expect(within(panel1()).queryByRole('button', { name: 'Start recording' })).toBeNull()
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByLabelText('Name')).toBeNull()
  expect(screen.getByRole('button', { name: 'Record a scenario' })).toBeInTheDocument()
})

// Scenarios.test.tsx: startRecordingSendsTheNameAndGoesToTheRecordPage
test('startRecordingSendsTheNameAndGoesToTheRecordPage', async () => {
  const { router, fetchMock } = scenarios([scenario({})], detail(), { 'POST /api/v1/sessions/s/record': () => json({ key: 'orders-new' }, 201) })
  await userEvent.click(await screen.findByRole('button', { name: 'Record a scenario' }))
  await userEvent.type(screen.getByLabelText('Name'), 'orders-new')
  await userEvent.click(screen.getByRole('button', { name: 'Start application' }))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/record'))
  expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions/s/record')).toEqual({ newScenario: 'orders-new' })
})

// Scenarios.test.tsx: aNameErrorShowsAtTheField; P-4: the text shows without the server prefix `record:`.
test('aNameErrorShowsAtTheFieldWithoutTheServerPrefix', async () => {
  scenarios([scenario({})], detail(), {
    'POST /api/v1/sessions/s/record': () => json({ error: 'record: the scenario orders exists', field: 'newScenario' }, 400),
  })
  await userEvent.click(await screen.findByRole('button', { name: 'Record a scenario' }))
  await userEvent.type(screen.getByLabelText('Name'), 'orders')
  await userEvent.click(screen.getByRole('button', { name: 'Start application' }))
  const field = await screen.findByLabelText('Name')
  await vi.waitFor(() => expect(field).toHaveAttribute('aria-invalid', 'true'))
  await vi.waitFor(() => expect(field).toHaveFocus())
  expect(field).toHaveAccessibleDescription(expect.stringContaining('the scenario orders exists'))
  expect(field).not.toHaveAccessibleDescription(expect.stringContaining('record:'))
})

// Scenarios.test.tsx: theButtonIsNotAvailableWithTheReason %s
test.each([
  ['activeRun', 'A run is in progress.'],
  ['invalid', 'The session files are not valid.'],
  ['noAgent', 'The server does not know the agent jar.'],
] as const)('theButtonIsNotAvailableWithTheReason %s', async (reason, text) => {
  scenarios([scenario({})], detail({ record: { canRecord: false, reason } }))
  await screen.findByRole('heading', { level: 1, name: 'a' })
  expect(screen.queryByRole('button', { name: 'Record a scenario' })).toBeNull()
  expect(within(panel1()).getByText(new RegExp(text.replace('.', '\\.')))).toBeInTheDocument()
})

// Scenarios.test.tsx: aBadRequestWithAnotherFieldShowsAsAnAlert; P-4: without the server prefix.
test('aBadRequestWithAnotherFieldShowsAsAnAlert', async () => {
  scenarios([scenario({})], detail(), { 'POST /api/v1/sessions/s/record': () => json({ error: 'record: something else', field: 'x' }, 400) })
  await userEvent.click(await screen.findByRole('button', { name: 'Record a scenario' }))
  await userEvent.type(screen.getByLabelText('Name'), 'a')
  await userEvent.click(screen.getByRole('button', { name: 'Start application' }))
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent('something else')
  expect(alert).not.toHaveTextContent('record:')
  expect(screen.getByLabelText('Name')).not.toHaveAttribute('aria-invalid')
})

// Scenarios.test.tsx: aRecordingInProgressShowsTheLine; P-15: the line is the first row of panel 1, above the rows.
test('aRecordingInProgressShowsTheLine', async () => {
  scenarios([scenario({})], detail({ record: { canRecord: false, reason: 'active', activeRecord: { sessionId: 's', sessionName: 'p2.product', key: 'orders' } } }))
  const line = await screen.findByText('A recording is in progress: p2.product › orders')
  expect(screen.getByRole('link', { name: 'Open recording' })).toHaveAttribute('href', '/sessions/s/record')
  expect(screen.getAllByText(/A recording is in progress/)).toHaveLength(1)
  const body = panel1().querySelector('.pb') as HTMLElement
  expect(body.firstElementChild).toContainElement(line)
  expect(line.compareDocumentPosition(screen.getByRole('navigation', { name: 'Scenarios' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

// Scenarios.test.tsx: theUndoNoticeShowsAfterTheUndoOfANewScenario
test('theUndoNoticeShowsAfterTheUndoOfANewScenario', async () => {
  const { router } = scenarios([scenario({})])
  await screen.findByRole('heading', { level: 1, name: 'a' })
  expect(screen.queryByText('The change was taken back.')).toBeNull()
  await router.navigate('/sessions/s/scenarios', { state: { undone: true } })
  expect((await screen.findByText('The change was taken back.')).closest('[role="status"]')).not.toBeNull()
  // The list goes to the first scenario again, and the notice stays.
  await waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/scenarios/a'))
  expect(screen.getByText('The change was taken back.')).toBeInTheDocument()
})

// The list loads again when the address comes back to the list from a scenario (the undo of a new scenario deletes it).
test('aMoveFromAScenarioToTheListLoadsTheListAgain', async () => {
  let list = [scenario({ key: 'fresh', name: 'fresh' }), scenario({ key: 'b', name: 'b' })]
  const fetchMock = api(() => list)
  const router = open('/sessions/s/scenarios/fresh')
  await screen.findByRole('heading', { level: 1, name: 'fresh' })
  list = [scenario({ key: 'b', name: 'b' })]
  await router.navigate('/sessions/s/scenarios', { state: { undone: true } })
  await screen.findByRole('heading', { level: 1, name: 'b' })
  expect(router.state.location.pathname).toBe('/sessions/s/scenarios/b')
  expect(listCalls(fetchMock)).toBe(2)
  expect(rowsOf()).toHaveLength(1)
})

// Review M5: a scenario with the key `edit` is not edit mode; a move out of edit mode loads the list.
test('aScenarioWithTheKeyEditIsNotEditMode', () => {
  const args = (from: string, to: string, fromKey: string, toKey: string, toStep?: string) =>
    ({
      currentUrl: new URL(`http://x${from}`),
      nextUrl: new URL(`http://x${to}`),
      currentParams: { id: 's', key: fromKey },
      nextParams: { id: 's', key: toKey, ...(toStep ? { stepId: toStep } : {}) },
      // The default of the router for a plain move whose own parameters do not change.
      defaultShouldRevalidate: false,
    }) as unknown as Parameters<typeof reloadScenarios>[0]
  expect(reloadScenarios(args('/sessions/s/scenarios/edit', '/sessions/s/scenarios/edit/s001', 'edit', 'edit', 's001'))).toBe(false)
  expect(reloadScenarios(args('/sessions/s/scenarios/k/edit', '/sessions/s/scenarios/k', 'k', 'k'))).toBe(true)
  expect(reloadScenarios(args('/sessions/s/scenarios/edit/edit', '/sessions/s/scenarios/edit', 'edit', 'edit'))).toBe(true)
})

test('the record reason machine shows its text', async () => {
  scenarios([scenario({})], detail({ record: { canRecord: false, reason: 'machine' } }))
  await screen.findByRole('heading', { level: 1, name: 'a' })
  expect(screen.queryByRole('button', { name: 'Record a scenario' })).toBeNull()
  expect(within(panel1()).getByText('This machine is in use.')).toBeInTheDocument()
})

// F-38 Task 8 review: a skipped scenario is quiet in the list and has no `no golden`
test('aSkippedScenarioIsQuietAndHasNoNoGoldenText', async () => {
  scenarios([scenario({ key: 'a', name: 'a', skip: true, golden: false, steps: 3 }), scenario({ key: 'b', name: 'b', golden: false, steps: 2 })])
  await screen.findByRole('heading', { level: 1, name: 'a' })
  const rows = rowsOf()
  expect(rows[0].closest('li')).toHaveClass('r--quiet')
  expect(rows[0]).not.toHaveTextContent('no golden')
  expect(rows[0]).toHaveTextContent('3 steps')
  expect(rows[1]).toHaveTextContent('no golden')
})
