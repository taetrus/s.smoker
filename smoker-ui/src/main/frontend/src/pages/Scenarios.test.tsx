import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { bodyOf, detail, json, mockApi, open, summary } from '../test-utils.tsx'
import type { ScenarioSummary } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const scenario = (extra: Partial<ScenarioSummary>): ScenarioSummary => ({ key: 'a', name: 'a', steps: 3, golden: true, ...extra })

function scenarios(list: ScenarioSummary[], session = detail()) {
  mockApi({ '/api/v1/sessions/s': () => json(session), '/api/v1/sessions/s/scenarios': () => json(list) })
  open('/sessions/s/scenarios')
}

test('eachRowHasTheNameTheLastStatusAndTheNumberOfSteps', async () => {
  scenarios([
    scenario({ key: 'orders-create', name: 'Orders create', steps: 9, lastStatus: 'FAIL' }),
    scenario({ key: 'login', name: 'login', steps: 1, lastStatus: 'PASS' }),
    scenario({ key: 'new', name: 'new one', golden: false }),
  ])
  await screen.findByRole('heading', { level: 1, name: 'Scenarios' })
  const rows = screen.getAllByRole('link').filter((l) => l.getAttribute('href')?.startsWith('/sessions/s/scenarios/'))
  expect(rows).toHaveLength(3)
  expect(rows[0]).toHaveAttribute('href', '/sessions/s/scenarios/orders-create')
  expect(rows[0]).toHaveTextContent('Orders create')
  expect(within(rows[0]).getByText('Failed')).toBeInTheDocument()
  expect(rows[0]).toHaveTextContent('9 steps')
  expect(rows[1]).toHaveTextContent('1 step')
  expect(rows[1]).not.toHaveTextContent('1 steps')
  expect(within(rows[2]).getByText('No run')).toBeInTheDocument()
})

test('aKeyWithSpecialCharactersIsEncodedInTheLink', async () => {
  scenarios([scenario({ key: 'a b#c%', name: 'odd' })])
  const link = await screen.findByRole('link', { name: /odd/ })
  expect(link).toHaveAttribute('href', '/sessions/s/scenarios/a%20b%23c%25')
})

test('noScenarioShowsTheFolderAndTheRecordHint', async () => {
  scenarios([])
  expect(await screen.findByText('No scenario yet')).toBeInTheDocument()
  expect(screen.getByText('C:\\work\\p2\\scenarios')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: /Copy path/ })).toBeInTheDocument()
  expect(screen.getByText(/record --scenario "?C:\\work\\p2\\scenarios\\<name>\.json/)).toBeInTheDocument()
})

test('theCopyButtonCopiesTheFolder', async () => {
  const writeText = vi.fn().mockResolvedValue(undefined)
  vi.stubGlobal('navigator', { clipboard: { writeText } })
  scenarios([])
  await userEvent.click(await screen.findByRole('button', { name: /Copy path/ }))
  expect(writeText).toHaveBeenCalledWith('C:\\work\\p2\\scenarios')
})

test('aFailedLoadKeepsTheTopBar', async () => {
  mockApi({ '/api/v1/sessions/s': () => json(detail()), '/api/v1/sessions/s/scenarios': () => json({ error: 'scenarios: folder unreadable' }, 500) })
  open('/sessions/s/scenarios')
  expect(await screen.findByRole('alert')).toHaveTextContent('scenarios: folder unreadable')
  expect(within(screen.getByRole('navigation', { name: 'Session' })).getByRole('link', { name: 'Scenarios' })).toHaveAttribute('aria-current', 'page')
})

test('theKeyApplicationStartIsEncodedInTheLink', async () => {
  scenarios([scenario({ key: '(application start)', name: 'start' })])
  expect(await screen.findByRole('link', { name: /start/ })).toHaveAttribute('href', '/sessions/s/scenarios/(application%20start)')
})

test('aFolderThatAShellCouldChangeHasNoRecordCommand', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail({ scenariosDir: '/work/$(x)/scenarios' })),
    '/api/v1/sessions/s/scenarios': () => json([]),
  })
  open('/sessions/s/scenarios')
  expect(await screen.findByText('No scenario yet')).toBeInTheDocument()
  expect(screen.queryByText(/record --scenario/)).toBeNull()
  expect(screen.getByText(/Write the record command by hand/)).toBeInTheDocument()
})

test('theRecordHintQuotesThePath', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail({ scenariosDir: '/work/my sessions/p2/scenarios' })),
    '/api/v1/sessions/s/scenarios': () => json([]),
  })
  open('/sessions/s/scenarios')
  await screen.findByText('No scenario yet')
  expect(document.querySelector('code')?.textContent).toBe('record --scenario "/work/my sessions/p2/scenarios/<name>.json"')
})

test.each(['a\u201cb', 'a!b'])('aFolderWithTheCharacter %j has no record command', async (name) => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail({ scenariosDir: `/work/${name}/scenarios` })),
    '/api/v1/sessions/s/scenarios': () => json([]),
  })
  open('/sessions/s/scenarios')
  await screen.findByText('No scenario yet')
  expect(screen.queryByText(/record --scenario/)).toBeNull()
})

test('aDamagedSuiteShowsTheErrorAndNoRecordHint', async () => {
  const error = 'suite: C:\\work\\p2\\suite.json is not valid JSON: EOF'
  scenarios([], detail({ summary: summary({ state: 'invalid', scenarioCount: 0, error }) }))
  expect(await screen.findByRole('alert')).toHaveTextContent(error)
  expect(screen.getByRole('link', { name: 'Open settings' })).toHaveAttribute('href', '/sessions/s/settings')
  expect(screen.queryByText('No scenario yet')).toBeNull()
  expect(screen.queryByText(/record --scenario/)).toBeNull()
})

test('aNewEmptySessionStillShowsTheRecordHint', async () => {
  scenarios([], detail({ summary: summary({ state: 'invalid', scenarioCount: 0, noScenario: true, error: "suite: 'scenarios' has no scenario" }) }))
  expect(await screen.findByText('No scenario yet')).toBeInTheDocument()
  expect(screen.queryByRole('alert')).toBeNull()
})

test('recordAScenarioShowsTheNameFieldWithTheRuleAsHint', async () => {
  scenarios([scenario({})])
  await userEvent.click(await screen.findByRole('button', { name: 'Record a scenario' }))
  const field = screen.getByLabelText('Name')
  expect(field).toHaveAccessibleDescription('1 to 64 letters, digits, - and _')
  expect(screen.getByRole('button', { name: 'Start recording' })).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByLabelText('Name')).toBeNull()
  expect(screen.getByRole('button', { name: 'Record a scenario' })).toBeInTheDocument()
})

test('startRecordingSendsTheNameAndGoesToTheRecordPage', async () => {
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    '/api/v1/sessions/s/scenarios': () => json([scenario({})]),
    'POST /api/v1/sessions/s/record': () => json({ key: 'orders-new' }, 201),
  })
  const router = open('/sessions/s/scenarios')
  await userEvent.click(await screen.findByRole('button', { name: 'Record a scenario' }))
  await userEvent.type(screen.getByLabelText('Name'), 'orders-new')
  await userEvent.click(screen.getByRole('button', { name: 'Start recording' }))
  await vi.waitFor(() => expect(router.state.location.pathname).toBe('/sessions/s/record'))
  expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions/s/record')).toEqual({ newScenario: 'orders-new' })
})

test('aNameErrorShowsAtTheField', async () => {
  const error = 'record: the scenario orders exists'
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    '/api/v1/sessions/s/scenarios': () => json([scenario({})]),
    'POST /api/v1/sessions/s/record': () => json({ error, field: 'newScenario' }, 400),
  })
  open('/sessions/s/scenarios')
  await userEvent.click(await screen.findByRole('button', { name: 'Record a scenario' }))
  await userEvent.type(screen.getByLabelText('Name'), 'orders')
  await userEvent.click(screen.getByRole('button', { name: 'Start recording' }))
  const field = await screen.findByLabelText('Name')
  await vi.waitFor(() => expect(field).toHaveAttribute('aria-invalid', 'true'))
  await vi.waitFor(() => expect(field).toHaveFocus())
  expect(field).toHaveAccessibleDescription(expect.stringContaining(error))
})

test.each([
  
  ['activeRun', 'A run is in progress.'],
  ['invalid', 'The session files are not valid.'],
  ['noAgent', 'The server does not know the agent jar.'],
] as const)('theButtonIsNotAvailableWithTheReason %s', async (reason, text) => {
  scenarios([scenario({})], detail({ record: { canRecord: false, reason } }))
  await screen.findByRole('heading', { level: 1, name: 'Scenarios' })
  expect(screen.queryByRole('button', { name: 'Record a scenario' })).toBeNull()
  expect(screen.getByText(new RegExp(text.replace('.', '\\.')))).toBeInTheDocument()
})

test('aBadRequestWithAnotherFieldShowsAsAnAlert', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    '/api/v1/sessions/s/scenarios': () => json([scenario({})]),
    'POST /api/v1/sessions/s/record': () => json({ error: 'record: something else', field: 'x' }, 400),
  })
  open('/sessions/s/scenarios')
  await userEvent.click(await screen.findByRole('button', { name: 'Record a scenario' }))
  await userEvent.type(screen.getByLabelText('Name'), 'a')
  await userEvent.click(screen.getByRole('button', { name: 'Start recording' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('record: something else')
  expect(screen.getByLabelText('Name')).not.toHaveAttribute('aria-invalid')
})

test('aRecordingInProgressShowsTheLine', async () => {
  scenarios([scenario({})], detail({ record: { canRecord: false, reason: 'active', activeRecord: { sessionId: 's', sessionName: 'p2.product', key: 'orders' } } }))
  expect(await screen.findByText('A recording is in progress: p2.product › orders')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Open recording' })).toHaveAttribute('href', '/sessions/s/record')
  expect(screen.getAllByText(/A recording is in progress/)).toHaveLength(1)
})

test('theUndoNoticeShowsAfterTheUndoOfANewScenario', async () => {
  mockApi({ '/api/v1/sessions/s': () => json(detail()), '/api/v1/sessions/s/scenarios': () => json([scenario({})]) })
  const router = open('/sessions/s/scenarios')
  await screen.findByRole('heading', { level: 1, name: 'Scenarios' })
  expect(screen.queryByText('The change was taken back.')).toBeNull()
  await router.navigate('/sessions/s/scenarios', { state: { undone: true } })
  expect(await screen.findByText('The change was taken back.')).toHaveAttribute('role', 'status')
})
