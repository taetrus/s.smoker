import { act, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { bodyOf, detail, json, mockApi, open, summary } from '../test-utils.tsx'

afterEach(() => vi.unstubAllGlobals())

function settings(extra: Record<string, () => Response> = {}) {
  return mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    '/api/v1/sessions': () => json([]),
    ...extra,
  })
}

test('saveIsNotAvailableWhenNothingChanged', async () => {
  settings()
  open('/sessions/s/settings')
  expect(await screen.findByRole('button', { name: 'Save' })).toBeDisabled()
  expect(screen.getByLabelText('Name')).toHaveValue('p2.product')
  expect(screen.getByLabelText('Keep runs')).toHaveValue(20)
  expect(screen.getByLabelText('Keep runs')).toHaveAccessibleDescription('0 keeps all runs. Older run folders are deleted.')
  expect(screen.getByLabelText('Log files', { exact: false })).toHaveValue('app.log')
})

test('saveSendsOnlyTheBasicFields', async () => {
  const user = userEvent.setup()
  const changed = detail({ basic: { ...detail().basic, app: 'java -jar new.jar' } })
  const fetchMock = settings({ 'PUT /api/v1/sessions/s': () => json(changed) })
  open('/sessions/s/settings')
  const app = await screen.findByLabelText('Application command')
  await user.clear(app)
  await user.type(app, 'java -jar new.jar')
  await user.click(screen.getByRole('button', { name: 'Save' }))
  expect(bodyOf(fetchMock, 'PUT', '/api/v1/sessions/s')).toEqual({ app: 'java -jar new.jar' })
  expect(await screen.findByRole('status')).toHaveTextContent('Saved')
  expect(screen.getByLabelText('Application command')).toHaveValue('java -jar new.jar')
  expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
})

test('logLinesAndKeepRunsAreSentAsTheServerKnowsThem', async () => {
  const user = userEvent.setup()
  const fetchMock = settings({ 'PUT /api/v1/sessions/s': () => json(detail()) })
  open('/sessions/s/settings')
  const log = await screen.findByLabelText('Log files', { exact: false })
  await user.type(log, '{Enter}{Enter}b.log')
  const keep = screen.getByLabelText('Keep runs')
  await user.clear(keep)
  await user.type(keep, '0')
  await user.click(screen.getByRole('button', { name: 'Save' }))
  expect(bodyOf(fetchMock, 'PUT', '/api/v1/sessions/s')).toEqual({ keepRuns: 0, log: ['app.log', 'b.log'] })
})

test('aServerErrorShowsBesideTheFormAndKeepsTheInput', async () => {
  const user = userEvent.setup()
  settings({ 'PUT /api/v1/sessions/s': () => json({ error: "session: 'workDir' must be an absolute path" }, 400) })
  open('/sessions/s/settings')
  const work = await screen.findByLabelText('Work folder')
  await user.clear(work)
  await user.type(work, 'rel')
  await user.click(screen.getByRole('button', { name: 'Save' }))
  const alert = await screen.findByRole('alert')
  // the text shows without the server prefix `session:` (spec section 13, final review M-6)
  expect(alert.textContent).toBe("'workDir' must be an absolute path")
  expect(alert).toHaveFocus()
  expect(work).toHaveValue('rel')
})

test('otherSuiteFieldsAreReadOnlyWithTheHint', async () => {
  settings()
  open('/sessions/s/settings')
  await screen.findByRole('button', { name: 'Save' })
  expect(screen.getByText(/Edit suite\.json to change/)).toBeInTheDocument()
  expect(screen.getByText('quietMs')).toBeInTheDocument()
  expect(screen.getByText('scenarios')).toBeInTheDocument()
  // a key of the suite is data: as written (camel case kept), in mono, not a label in capitals; `Folder` is a fixed label
  expect(screen.getByText('quietMs', { selector: 'dt' })).toHaveClass('kv__key', 'mono')
  expect(screen.getByText('Folder', { selector: 'dt' })).not.toHaveClass('kv__key')
  expect(screen.queryByLabelText('quietMs')).toBeNull()
})

test('removeAsksOnceAndKeepsTheFiles', async () => {
  const user = userEvent.setup()
  const fetchMock = settings({ 'DELETE /api/v1/sessions/s': () => new Response(null, { status: 204 }) })
  open('/sessions/s/settings')
  await user.click(await screen.findByRole('button', { name: 'Remove from the list' }))
  expect(screen.getByText(/No file is deleted/)).toBeInTheDocument()
  expect(fetchMock).not.toHaveBeenCalledWith('/api/v1/sessions/s', expect.objectContaining({ method: 'DELETE' }))
  await user.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByText(/No file is deleted/)).toBeNull()
  await user.click(screen.getByRole('button', { name: 'Remove from the list' }))
  await user.click(screen.getByRole('button', { name: 'Remove' }))
  expect(fetchMock).toHaveBeenCalledWith('/api/v1/sessions/s', expect.objectContaining({ method: 'DELETE' }))
  expect(await screen.findByText('No session yet')).toBeInTheDocument()
})

test('aSessionThatIsNotReadableShowsTheErrorAndOnlyRemove', async () => {
  mockApi({
    '/api/v1/sessions/s': () =>
      json(detail({ summary: summary({ state: 'invalid', error: 'session: session.json is not readable' }), session: undefined, suite: undefined })),
  })
  open('/sessions/s/settings')
  expect(await screen.findByRole('alert')).toHaveTextContent('session: session.json is not readable')
  expect(screen.getByRole('button', { name: 'Remove from the list' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
  expect(screen.queryByLabelText('Name')).toBeNull()
})

test('aMoveToAnotherSessionShowsItsValuesAndSavesToIt', async () => {
  const user = userEvent.setup()
  const b = detail({ summary: summary({ id: 'b', name: 'other.app' }), session: { name: 'other.app', suite: 'suite.json', keepRuns: 3, lintBaseline: '' }, basic: { app: 'java -jar b.jar', workDir: 'C:\\b', log: [], failLevel: '' } })
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    '/api/v1/sessions/b': () => json(b),
    'PUT /api/v1/sessions/b': () => json(b),
    'PUT /api/v1/sessions/s': () => json(detail()),
  })
  const router = open('/sessions/s/settings')
  const name = await screen.findByLabelText('Name')
  await user.type(name, ' edited')
  await act(async () => {
    await router.navigate('/sessions/b/settings')
  })
  expect(await screen.findByDisplayValue('other.app')).toBeInTheDocument()
  expect(screen.getByLabelText('Application command')).toHaveValue('java -jar b.jar')
  expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
  await user.type(screen.getByLabelText('Keep runs'), '5')
  await user.click(screen.getByRole('button', { name: 'Save' }))
  expect(bodyOf(fetchMock, 'PUT', '/api/v1/sessions/b')).toEqual({ keepRuns: 35 })
  expect(fetchMock.mock.calls.some((c) => c[1]?.method === 'PUT' && c[0] === '/api/v1/sessions/s')).toBe(false)
})

test('aRemoveConfirmDoesNotCarryOverToAnotherSession', async () => {
  const user = userEvent.setup()
  const b = detail({ summary: summary({ id: 'b', name: 'other.app' }) })
  mockApi({ '/api/v1/sessions/s': () => json(detail()), '/api/v1/sessions/b': () => json(b) })
  const router = open('/sessions/s/settings')
  await user.click(await screen.findByRole('button', { name: 'Remove from the list' }))
  await act(async () => {
    await router.navigate('/sessions/b/settings')
  })
  expect(await screen.findByRole('button', { name: 'Remove from the list' })).toBeInTheDocument()
  expect(screen.queryByText(/No file is deleted/)).toBeNull()
})

test('failedValidationMovesTheFocusToTheFirstInvalidField', async () => {
  const user = userEvent.setup()
  settings()
  open('/sessions/s/settings')
  const keep = await screen.findByLabelText('Keep runs')
  await user.clear(keep)
  await user.click(screen.getByRole('button', { name: 'Save' }))
  expect(keep).toHaveFocus()
})

test('aNewEmptySessionShowsTheFormAndNoAlert', async () => {
  settings({
    '/api/v1/sessions/s': () =>
      json(detail({ summary: summary({ state: 'invalid', scenarioCount: 0, noScenario: true, error: "suite: 'scenarios' has no scenario" }) })),
  })
  open('/sessions/s/settings')
  expect(await screen.findByLabelText('Name')).toHaveValue('p2.product')
  expect(screen.queryByRole('alert')).toBeNull()
  expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
})

const withBuild = () => detail({ session: { ...detail().session!, buildDefault: 'D:\\builds\\current', buildDir: 'D:\\builds' } })

test('the two build fields show the texts of the session', async () => {
  settings({ '/api/v1/sessions/s': () => json(withBuild()) })
  open('/sessions/s/settings')
  const def = await screen.findByLabelText('Default build folder')
  expect(def).toHaveValue('D:\\builds\\current')
  expect(screen.getByLabelText('Folder of builds')).toHaveValue('D:\\builds')
  expect(def).toHaveAccessibleDescription('A run uses the folder at the token {build} of the suite file.')
})

test('a save sends buildDefault and buildDir', async () => {
  const user = userEvent.setup()
  const fetchMock = settings({ 'PUT /api/v1/sessions/s': () => json(withBuild()) })
  open('/sessions/s/settings')
  await user.type(await screen.findByLabelText('Default build folder'), 'D:\\b\\x')
  await user.type(screen.getByLabelText('Folder of builds'), 'D:\\b')
  await user.click(screen.getByRole('button', { name: 'Save' }))
  expect(bodyOf(fetchMock, 'PUT', '/api/v1/sessions/s')).toEqual({ buildDefault: 'D:\\b\\x', buildDir: 'D:\\b' })
})

test('an empty field sends ""', async () => {
  const user = userEvent.setup()
  const fetchMock = settings({ '/api/v1/sessions/s': () => json(withBuild()), 'PUT /api/v1/sessions/s': () => json(detail()) })
  open('/sessions/s/settings')
  await user.clear(await screen.findByLabelText('Default build folder'))
  await user.click(screen.getByRole('button', { name: 'Save' }))
  expect(bodyOf(fetchMock, 'PUT', '/api/v1/sessions/s')).toEqual({ buildDefault: '' })
})
