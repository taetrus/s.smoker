import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { bodyOf, detail, json, mockApi, open, summary } from '../test-utils.tsx'

afterEach(() => vi.unstubAllGlobals())

test('eachFieldHasALabel', async () => {
  mockApi({})
  open('/sessions/new')
  await screen.findByRole('heading', { name: 'New session' })
  for (const name of ['Name', 'Folder', 'Application command', 'Work folder', 'Log files', 'Fail level']) {
    expect(screen.getByLabelText(name)).toBeInTheDocument()
  }
  expect(screen.getByRole('tab', { name: 'Create' })).toHaveAttribute('aria-selected', 'true')
  expect(screen.getByRole('tab', { name: 'Add a present folder' })).toBeInTheDocument()
  expect(screen.getByLabelText('Folder')).toHaveAccessibleDescription(/typed or pasted|type or paste/i)
})

test('createSendsTheFormAndOpensTheSession', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi({
    'POST /api/v1/sessions': () => json(summary({ id: 'demo' }), 201),
    '/api/v1/sessions/demo': () => json(detail({ summary: summary({ id: 'demo', name: 'Demo' }) })),
  })
  open('/sessions/new')
  await user.type(await screen.findByLabelText('Name'), 'Demo')
  await user.type(screen.getByLabelText('Folder'), 'C:\\smoke\\demo')
  await user.type(screen.getByLabelText('Application command'), 'java -jar demo.jar')
  await user.type(screen.getByLabelText('Log files', { exact: false }), 'a.log{Enter}{Enter}b.log')
  await user.selectOptions(screen.getByLabelText('Fail level'), 'WARN')
  await user.click(screen.getByRole('button', { name: 'Create session' }))
  expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions')).toEqual({
    mode: 'create', path: 'C:\\smoke\\demo', name: 'Demo', app: 'java -jar demo.jar', workDir: '',
    log: ['a.log', 'b.log'], failLevel: 'WARN',
  })
  expect(await screen.findByRole('heading', { name: 'Needs action' })).toBeInTheDocument()
})

test('emptyRequiredFieldsShowAnErrorAndSendNothing', async () => {
  const user = userEvent.setup()
  const fetchMock = mockApi({})
  open('/sessions/new')
  await user.click(await screen.findByRole('button', { name: 'Create session' }))
  const name = screen.getByLabelText('Name')
  expect(name).toBeInvalid()
  expect(name).toHaveAccessibleDescription('Enter a name.')
  expect(fetchMock).not.toHaveBeenCalled()
})

test('serverErrorShowsBesideTheForm', async () => {
  const user = userEvent.setup()
  mockApi({ 'POST /api/v1/sessions': () => json({ error: "session: 'path' must be an absolute path" }, 400) })
  open('/sessions/new')
  await user.type(await screen.findByLabelText('Name'), 'Demo')
  await user.type(screen.getByLabelText('Folder'), 'rel')
  await user.type(screen.getByLabelText('Application command'), 'x')
  await user.click(screen.getByRole('button', { name: 'Create session' }))
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent("session: 'path' must be an absolute path")
  expect(alert).toHaveFocus()
  expect(screen.getByLabelText('Folder')).toHaveValue('rel')
})

test('addNeedsANameOnlyWhenTheServerAsksForIt', async () => {
  const user = userEvent.setup()
  let calls = 0
  const fetchMock = mockApi({
    'POST /api/v1/sessions': () =>
      ++calls === 1 ? json({ error: "session: 'name' is required" }, 400) : json(summary({ id: 'old' }), 201),
    '/api/v1/sessions/old': () => json(detail({ summary: summary({ id: 'old' }) })),
  })
  open('/sessions/new')
  await user.click(await screen.findByRole('tab', { name: 'Add a present folder' }))
  const panel = screen.getByRole('tabpanel')
  expect(within(panel).queryByLabelText('Name')).toBeNull()
  await user.type(within(panel).getByLabelText('Folder'), 'C:\\old')
  await user.click(within(panel).getByRole('button', { name: 'Add session' }))
  expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions')).toEqual({ mode: 'add', path: 'C:\\old' })
  const name = await within(panel).findByLabelText('Name')
  expect(name).toHaveFocus()
  expect(screen.queryByRole('alert')).toBeNull()
  await user.type(name, 'Old app')
  await user.click(within(panel).getByRole('button', { name: 'Add session' }))
  expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions')).toEqual({ mode: 'add', path: 'C:\\old', name: 'Old app' })
  expect(await screen.findByRole('heading', { name: 'Needs action' })).toBeInTheDocument()
})

test('aNameErrorWithOtherTextDoesNotAskForAName', async () => {
  const user = userEvent.setup()
  mockApi({ 'POST /api/v1/sessions': () => json({ error: "session: 'name' is required (see the log)" }, 400) })
  open('/sessions/new')
  await user.click(await screen.findByRole('tab', { name: 'Add a present folder' }))
  await user.type(screen.getByLabelText('Folder'), 'C:\\old')
  await user.click(screen.getByRole('button', { name: 'Add session' }))
  expect(await screen.findByRole('alert')).toHaveTextContent("(see the log)")
  expect(screen.queryByLabelText('Name')).toBeNull()
})

test('switchingTheTabsKeepsTheInput', async () => {
  const user = userEvent.setup()
  mockApi({})
  open('/sessions/new')
  await user.type(await screen.findByLabelText('Name'), 'Demo')
  await user.type(screen.getByLabelText('Folder'), 'C:\\smoke')
  await user.type(screen.getByLabelText('Log files'), 'a.log')
  await user.selectOptions(screen.getByLabelText('Fail level'), 'WARN')
  await user.click(screen.getByRole('tab', { name: 'Add a present folder' }))
  expect(screen.getByLabelText('Folder')).toHaveValue('C:\\smoke')
  await user.type(screen.getByLabelText('Folder'), '\\more')
  await user.click(screen.getByRole('tab', { name: 'Create' }))
  expect(screen.getByLabelText('Folder')).toHaveValue('C:\\smoke\\more')
  expect(screen.getByLabelText('Name')).toHaveValue('Demo')
  expect(screen.getByLabelText('Log files')).toHaveValue('a.log')
  expect(screen.getByLabelText('Fail level')).toHaveValue('WARN')
})

test('theNameOfTheAddFormSurvivesATabSwitch', async () => {
  const user = userEvent.setup()
  mockApi({ 'POST /api/v1/sessions': () => json({ error: "session: 'name' is required" }, 400) })
  open('/sessions/new')
  await user.click(await screen.findByRole('tab', { name: 'Add a present folder' }))
  await user.type(screen.getByLabelText('Folder'), 'C:\\old')
  await user.click(screen.getByRole('button', { name: 'Add session' }))
  await user.type(await screen.findByLabelText('Name'), 'Old app')
  await user.click(screen.getByRole('tab', { name: 'Create' }))
  await user.click(screen.getByRole('tab', { name: 'Add a present folder' }))
  expect(screen.getByLabelText('Name')).toHaveValue('Old app')
})

test('failedValidationMovesTheFocusToTheFirstInvalidField', async () => {
  const user = userEvent.setup()
  mockApi({})
  open('/sessions/new')
  await user.type(await screen.findByLabelText('Name'), 'Demo')
  await user.click(screen.getByRole('button', { name: 'Create session' }))
  expect(screen.getByLabelText('Folder')).toHaveFocus()
})
