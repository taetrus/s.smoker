import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { bodyOf, detail, json, mockApi, open, recordState, recStep, stubEventSource } from '../test-utils.tsx'
import type { RecordState } from '../types.ts'

const REC = '/api/v1/sessions/s/record'
const CMD = `POST ${REC}/commands`
const SAVE = `POST ${REC}/save`
const STOP = `POST ${REC}/stop`
let streams: ReturnType<typeof stubEventSource>

beforeEach(() => {
  streams = stubEventSource()
})
afterEach(() => {
  vi.unstubAllGlobals()
  localStorage.clear()
})

type Answers = Record<string, () => Response | Promise<Response>>

/** The page with a mocked API. A command gets `{ok: true}` and a preview gets two lines, unless the test gives other answers. */
function page(extra: Answers = {}, current: { state: RecordState | Response } = { state: recordState() }) {
  const fetchMock: ReturnType<typeof mockApi> = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [REC]: () => (current.state instanceof Response ? current.state : json(current.state)),
    [CMD]: () => {
      const body = JSON.parse(String(fetchMock.mock.calls.at(-1)?.[1]?.body)) as { cmd: string; step?: string }
      return json(body.cmd === 'preview' ? { ok: true, data: { lines: [`changes of ${body.step}`, 'orders.priority .selectedItem Low → High'] } } : { ok: true })
    },
    [STOP]: () => json({}, 202),
    ...extra,
  })
  open('/sessions/s/record')
  return fetchMock
}

async function stream() {
  await waitFor(() => expect(streams).toHaveLength(1))
  return streams[0]
}

/** The bodies of the commands that the page sent, without the previews. */
function commands(fetchMock: ReturnType<typeof mockApi>, withPreview = false) {
  return fetchMock.mock.calls
    .filter((c) => c[1]?.method === 'POST' && c[0] === `${REC}/commands`)
    .map((c) => JSON.parse(String(c[1]?.body)) as Record<string, unknown>)
    .filter((b) => withPreview || b.cmd !== 'preview')
}

const calls = (fetchMock: ReturnType<typeof mockApi>, method: string, url: string) =>
  fetchMock.mock.calls.filter((c) => (method === 'GET' ? !c[1]?.method || c[1].method === 'GET' : c[1]?.method === method) && c[0] === url).length

function deferred() {
  let resolve: (r: Response) => void = () => {}
  const promise = new Promise<Response>((r) => {
    resolve = r
  })
  return { promise, resolve }
}

test('startingShowsTheTextAndOnlyEndRecording', async () => {
  page()
  const es = await stream()
  expect(es.url).toContain('/api/v1/sessions/s/record/events')
  es.state(recordState({ phase: 'starting', id: undefined, status: { n: 1, text: 'record mode: starting the application' } }))
  expect(await screen.findByText('The application starts…')).toBeInTheDocument()
  expect(screen.getByText('record mode: starting the application')).toBeInTheDocument()
  expect(within(screen.getByRole('main')).getAllByRole('button').map((b) => b.textContent)).toEqual(['End recording'])
})

test('readyShowsTheControls', async () => {
  page()
  const es = await stream()
  es.state(recordState())
  expect(await screen.findByRole('heading', { level: 1, name: 'Recording' })).toBeInTheDocument()
  for (const name of ['Record', 'Pick', 'Wait for…', 'Save', 'End recording']) expect(screen.getByRole('button', { name })).toBeEnabled()
  expect(screen.getByText('Paused')).toBeInTheDocument()
  expect(within(screen.getByRole('navigation', { name: 'Session' })).getByRole('link', { name: 'Scenarios' })).toHaveAttribute('aria-current', 'page')
  expect(screen.getByText('No step yet.', { exact: false })).toBeInTheDocument()
})

test('theToggleShowsRecordOrPause', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  es.state(recordState({ recording: false }))
  await user.click(await screen.findByRole('button', { name: 'Record' }))
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'record' }]))
  es.state(recordState({ recording: true }))
  expect(screen.getByText('Recording', { selector: '.recstate span' })).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Pause' }))
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'record' }, { cmd: 'pause' }]))
})

test('theStatusLineIsAPoliteLiveRegion', async () => {
  page()
  const es = await stream()
  es.state(recordState({ status: { n: 4, text: 'password field: typing is not recorded' } }))
  const line = await screen.findByText('password field: typing is not recorded')
  expect(line).toHaveAttribute('role', 'status')
  expect(line).toHaveAttribute('aria-live', 'polite')
})

test('notRespondingShowsTheAlert', async () => {
  page()
  const es = await stream()
  es.state(recordState({ responds: false }))
  expect(await screen.findByRole('alert')).toHaveTextContent('The application does not answer. A command acts when it answers again.')
  expect(screen.getByRole('button', { name: 'Record' })).toBeInTheDocument()
  es.state(recordState())
  expect(screen.queryByRole('alert')).toBeNull()
})

// I-1: the server skipped an event line over its limit
test('skippedEventLinesShowTheAlert', async () => {
  page()
  const es = await stream()
  es.state(recordState({ skippedLines: 2 }))
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'The server skipped 2 events of the application: each was longer than 8 MB. The page can show an old state.',
  )
})

test('pickShowsTheHoverTextOrTheHint', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  es.state(recordState())
  const pick = await screen.findByRole('button', { name: 'Pick' })
  expect(pick).toHaveAttribute('aria-pressed', 'false')
  await user.click(pick)
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'pick', on: true }]))
  es.state(recordState({ picking: 'pick' }))
  expect(pick).toHaveAttribute('aria-pressed', 'true')
  expect(screen.getByText('Move the mouse over a component of the application.')).toBeInTheDocument()
  es.state(recordState({ picking: 'pick', hover: { text: '#orders.new  JButton', named: true } }))
  expect(screen.getByText('#orders.new JButton', { normalizer: (t) => t.replace(/\s+/g, ' ') })).toBeInTheDocument()
  expect(screen.queryByText('Move the mouse over a component of the application.')).toBeNull()
  await user.click(pick)
  await waitFor(() => expect(commands(fetchMock).at(-1)).toEqual({ cmd: 'pick', on: false }))
  es.state(recordState({ picking: 'waitFor' }))
  expect(screen.getByRole('button', { name: 'Wait for…' })).toHaveAttribute('aria-pressed', 'true')
  expect(screen.getByText('Click a named component of the application. ESC in the application cancels.')).toBeInTheDocument()
})

test('renameAndGroupOpenAFieldInPlace', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  es.state(recordState({ steps: [recStep('s001', { name: 'new' })] }))
  await user.click(await screen.findByRole('button', { name: 'Rename' }))
  const name = screen.getByRole('textbox', { name: 'Name' })
  expect(name).toHaveValue('new')
  expect(name).toHaveFocus()
  await user.clear(name)
  await user.type(name, 'new order')
  await user.click(screen.getByRole('button', { name: 'OK' }))
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'rename', step: 's001', name: 'new order' }]))
  await waitFor(() => expect(screen.queryByRole('textbox', { name: 'Name' })).toBeNull())

  await user.click(screen.getByRole('button', { name: 'Group…' }))
  const group = screen.getByRole('textbox', { name: 'Group' })
  expect(group).toHaveFocus()
  await user.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByRole('textbox', { name: 'Group' })).toBeNull()
  expect(commands(fetchMock)).toHaveLength(1)
  await user.click(screen.getByRole('button', { name: 'Group…' }))
  await user.type(screen.getByRole('textbox', { name: 'Group' }), 'Order{Enter}')
  await waitFor(() => expect(commands(fetchMock).at(-1)).toEqual({ cmd: 'group', step: 's001', group: 'Order' }))
})

test('upIsNotAvailableForTheFirstStepAndDownForTheLast', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  es.state(recordState({ steps: [recStep('s001'), recStep('s002')] }))
  await screen.findByRole('listbox')
  // no step was selected: the new last step gets the selection
  expect(screen.getAllByRole('option')[1]).toHaveAttribute('aria-selected', 'true')
  expect(screen.getByRole('button', { name: 'Down' })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Up' })).toBeEnabled()
  await user.click(screen.getByRole('button', { name: 'Up' }))
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'move', step: 's002', delta: -1 }]))
  await user.click(screen.getAllByRole('option')[0])
  expect(screen.getByRole('button', { name: 'Up' })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Down' })).toBeEnabled()
  await user.click(screen.getByRole('button', { name: 'Down' }))
  await waitFor(() => expect(commands(fetchMock).at(-1)).toEqual({ cmd: 'move', step: 's001', delta: 1 }))
})

test('deleteSendsTheCommand', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  es.state(recordState({ steps: [recStep('s001'), recStep('s002')] }))
  await user.click(await screen.findByRole('button', { name: 'Delete' }))
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'delete', step: 's002' }]))
  // the page waits for the stream: the step stays until the state says otherwise
  expect(screen.getAllByRole('option')).toHaveLength(2)
  es.state(recordState({ steps: [recStep('s001')] }))
  expect(screen.getAllByRole('option')).toHaveLength(1)
  expect(screen.getAllByRole('option')[0]).toHaveAttribute('aria-selected', 'true')
})

test('aNewStepGetsTheSelectionWhenTheLastWasSelected', async () => {
  const user = userEvent.setup()
  page()
  const es = await stream()
  es.state(recordState({ steps: [recStep('s001')] }))
  await screen.findByRole('listbox')
  const selected = () => screen.getAllByRole('option').findIndex((o) => o.getAttribute('aria-selected') === 'true')
  expect(selected()).toBe(0)
  es.state(recordState({ steps: [recStep('s001'), recStep('s002')] }))
  expect(selected()).toBe(1)
  await user.click(screen.getAllByRole('option')[0])
  es.state(recordState({ steps: [recStep('s001'), recStep('s002'), recStep('s003')] }))
  expect(selected()).toBe(0)
})

test('theChangesPaneAsksPreviewWhenTheSelectedStepChanges', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  const previews = () => commands(fetchMock, true).filter((b) => b.cmd === 'preview')
  es.state(recordState({ steps: [recStep('s001', { golden: 'pending' })] }))
  expect(await screen.findByRole('heading', { name: 'Changes of s001' })).toBeInTheDocument()
  expect(await screen.findByText(/^changes of s001/)).toBeInTheDocument()
  expect(previews()).toEqual([{ cmd: 'preview', step: 's001' }])
  // the same entry: no new request
  es.state(recordState({ steps: [recStep('s001', { golden: 'pending' })], status: { n: 2, text: 'x' } }))
  await act(async () => {})
  expect(previews()).toHaveLength(1)
  // the golden of the step came: a new request
  es.state(recordState({ steps: [recStep('s001', { golden: 'ok' })] }))
  await waitFor(() => expect(previews()).toHaveLength(2))
  // a new step: it gets the selection and its preview
  es.state(recordState({ steps: [recStep('s001'), recStep('s002')] }))
  await waitFor(() => expect(previews().at(-1)).toEqual({ cmd: 'preview', step: 's002' }))
  await user.click(screen.getAllByRole('option')[0])
  await waitFor(() => expect(previews().at(-1)).toEqual({ cmd: 'preview', step: 's001' }))
  expect(screen.getByRole('heading', { name: 'Changes of s001' })).toBeInTheDocument()
})

test('saveShowsSavingAndThenSavedWithTheCounts', async () => {
  const user = userEvent.setup()
  const answer = deferred()
  const fetchMock = page({ [SAVE]: () => answer.promise })
  const es = await stream()
  es.state(recordState({ unsaved: true, steps: [recStep('s001')] }))
  await user.click(await screen.findByRole('button', { name: 'Save' }))
  expect(screen.getByRole('button', { name: 'Saving…' })).toBeDisabled()
  expect(bodyOf(fetchMock, 'POST', `${REC}/save`)).toEqual({})
  await act(async () => answer.resolve(json({ saved: true, key: 'orders-create', steps: 3, snapshots: 2, lint: 0, message: 'saved' })))
  expect(await screen.findByText('Saved. 3 steps, 2 goldens.')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled()
})

test('notSavedShowsWhileUnsaved', async () => {
  page()
  const es = await stream()
  es.state(recordState({ unsaved: true }))
  expect(await screen.findByText('Not saved')).toBeInTheDocument()
  es.state(recordState({ unsaved: false }))
  expect(screen.queryByText('Not saved')).toBeNull()
})

test('endWithoutChangesAsksTheShortQuestion', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  es.state(recordState())
  await user.click(await screen.findByRole('button', { name: 'End recording' }))
  const ask = screen.getByRole('group', { name: 'End the recording and stop the application?' })
  expect(within(ask).getAllByRole('button').map((b) => b.textContent)).toEqual(['End recording', 'Cancel'])
  await user.click(within(ask).getByRole('button', { name: 'Cancel' }))
  expect(calls(fetchMock, 'POST', `${REC}/stop`)).toBe(0)
  await user.click(screen.getByRole('button', { name: 'End recording' }))
  await user.click(within(screen.getByRole('group', { name: 'End the recording and stop the application?' })).getByRole('button', { name: 'End recording' }))
  await waitFor(() => expect(calls(fetchMock, 'POST', `${REC}/stop`)).toBe(1))
  expect(await screen.findByText('Stopping…')).toBeInTheDocument()
  expect(within(screen.getByRole('main')).queryAllByRole('button')).toHaveLength(0)
})

test('endWithChangesAsksWithSaveAndEnd', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  es.state(recordState({ unsaved: true }))
  await user.click(await screen.findByRole('button', { name: 'End recording' }))
  const ask = screen.getByRole('group', { name: 'Changes are not saved.' })
  expect(within(ask).getAllByRole('button').map((b) => b.textContent)).toEqual(['Save and end', 'End without save', 'Cancel'])
  await user.click(within(ask).getByRole('button', { name: 'End without save' }))
  await waitFor(() => expect(calls(fetchMock, 'POST', `${REC}/stop`)).toBe(1))
  expect(calls(fetchMock, 'POST', `${REC}/save`)).toBe(0)
})

test('saveAndEndEndsOnlyAfterASaveThatPassed', async () => {
  const user = userEvent.setup()
  const answers = [
    () => json({ error: 'record: a run of this session is in progress' }, 409),
    () => json({ saved: true, key: 'orders-create', steps: 1, snapshots: 1, message: 'saved' }),
  ]
  const fetchMock = page({ [SAVE]: () => (answers.shift() as () => Response)() })
  const es = await stream()
  es.state(recordState({ unsaved: true }))
  await user.click(await screen.findByRole('button', { name: 'End recording' }))
  await user.click(screen.getByRole('button', { name: 'Save and end' }))
  expect(await screen.findByText('record: a run of this session is in progress')).toBeInTheDocument()
  expect(calls(fetchMock, 'POST', `${REC}/save`)).toBe(1)
  expect(calls(fetchMock, 'POST', `${REC}/stop`)).toBe(0)
  await user.click(screen.getByRole('button', { name: 'Save and end' }))
  await waitFor(() => expect(calls(fetchMock, 'POST', `${REC}/stop`)).toBe(1))
  expect(calls(fetchMock, 'POST', `${REC}/save`)).toBe(2)
})

test('stoppingShowsNoControl', async () => {
  page()
  const es = await stream()
  es.state(recordState({ phase: 'stopping' }))
  expect(await screen.findByText('Stopping…')).toBeInTheDocument()
  expect(within(screen.getByRole('main')).queryAllByRole('button')).toHaveLength(0)
  es.state(recordState({ stopRequested: true }))
  expect(screen.getByText('Stopping…')).toBeInTheDocument()
  expect(within(screen.getByRole('main')).queryAllByRole('button')).toHaveLength(0)
})

const ended = (extra: Partial<RecordState> = {}) =>
  recordState({ inProgress: false, phase: 'ended', result: { endedAt: 1, exit: 0, stopRequested: true, forced: false }, ...extra })

test('endedShowsTheResultTheForceTextAndOpenScenario', async () => {
  const state = ended({ savedAt: 5, result: { endedAt: 1, exit: 1, stopRequested: true, forced: true, error: 'record: the after command failed' } })
  page({}, { state })
  const es = await stream()
  es.state(state)
  es.end()
  const end = await screen.findByText('The recording ended.')
  expect(end).toHaveAttribute('role', 'status')
  expect(end).toHaveAttribute('aria-live', 'polite')
  expect(screen.getByText('The application was stopped with force.')).toBeInTheDocument()
  expect(screen.getByText('record: the after command failed')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Open scenario' })).toHaveAttribute('href', '/sessions/s/scenarios/orders-create')
  expect(screen.queryByText('The changes after the last save are lost.')).toBeNull()
  expect(within(screen.getByRole('main')).queryAllByRole('button')).toHaveLength(0)
})

test('endedWithUnsavedSaysTheChangesAreLost', async () => {
  const state = ended({ unsaved: true })
  page({}, { state })
  const es = await stream()
  es.state(state)
  es.end()
  expect(await screen.findByText('The changes after the last save are lost.')).toBeInTheDocument()
  expect(screen.queryByText('The application was stopped with force.')).toBeNull()
  expect(screen.queryByRole('link', { name: 'Open scenario' })).toBeNull()
})

test('endedWithoutAResultShowsTheLog', async () => {
  const state = ended({ result: undefined, log: ['Error: Could not find or load main class demo.Main', '[smoker] record: the application ended'] })
  page({}, { state })
  const es = await stream()
  es.state(state)
  es.end()
  expect(await screen.findByText('The recording ended.')).toBeInTheDocument()
  expect(screen.getByText(/Could not find or load main class demo\.Main/)).toBeInTheDocument()
  expect(screen.getByText(/the application ended/)).toBeInTheDocument()
})

test('noRecordingShowsTheLinkToScenarios', async () => {
  page({}, { state: json({ error: 'record: no recording' }, 404) })
  const es = await stream()
  es.error(true)
  expect(await screen.findByText('No recording.')).toBeInTheDocument()
  const box = screen.getByText('No recording.').closest('.empty') as HTMLElement
  expect(within(box).getByRole('link', { name: 'Open the scenarios' })).toHaveAttribute('href', '/sessions/s/scenarios')
})

test('a409ShowsTheTextOfTheAgent', async () => {
  const user = userEvent.setup()
  const fetchMock: ReturnType<typeof mockApi> = page({
    [CMD]: () => {
      const body = JSON.parse(String(fetchMock.mock.calls.at(-1)?.[1]?.body)) as { cmd: string }
      return body.cmd === 'delete' ? json({ error: 'no step s001' }, 409) : json({ ok: true, data: { lines: [] } })
    },
  })
  const es = await stream()
  es.state(recordState({ steps: [recStep('s001')] }))
  await user.click(await screen.findByRole('button', { name: 'Delete' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('no step s001')
})

test('a504ShowsTheApplicationDidNotAnswer', async () => {
  const user = userEvent.setup()
  page({ [CMD]: () => json({ error: 'record: the application did not answer' }, 504) })
  const es = await stream()
  es.state(recordState())
  await user.click(await screen.findByRole('button', { name: 'Record' }))
  expect(await screen.findByRole('alert')).toHaveTextContent(/^The application did not answer\.$/)
})

test('aButtonDoesNotActWhileItsRequestIsOpen', async () => {
  const user = userEvent.setup()
  const answer = deferred()
  const fetchMock = page({ [CMD]: () => answer.promise })
  const es = await stream()
  es.state(recordState())
  const record = await screen.findByRole('button', { name: 'Record' })
  await user.click(record)
  await user.click(record)
  expect(commands(fetchMock)).toEqual([{ cmd: 'record' }])
  await act(async () => answer.resolve(json({ ok: true })))
  await user.click(record)
  await waitFor(() => expect(commands(fetchMock)).toHaveLength(2))
})

test('afterEndThePageLoadsTheStateOneTime', async () => {
  const fetchMock = page({}, { state: ended() })
  const es = await stream()
  es.state(recordState())
  expect(calls(fetchMock, 'GET', REC)).toBe(0)
  es.end()
  expect(es.closed).toBe(true)
  expect(await screen.findByText('The recording ended.')).toBeInTheDocument()
  await act(async () => {})
  expect(calls(fetchMock, 'GET', REC)).toBe(1)
  expect(streams).toHaveLength(1)
})

const noAnswer = () => Promise.reject(new TypeError('Failed to fetch'))

test('aDropShowsTheSignAndAStateClearsIt', async () => {
  page({ [REC]: noAnswer })
  const es = await stream()
  es.state(recordState())
  await screen.findByRole('button', { name: 'Record' })
  es.error(false)
  expect(await screen.findByText(/^No connection to the server\./)).toBeInTheDocument()
  es.state(recordState())
  expect(screen.queryByText(/^No connection to the server\./)).toBeNull()
})

test('aLoadThatStartedBeforeANewerStateChangesNothing', async () => {
  let answer = deferred()
  page({ [REC]: () => answer.promise })
  const es = await stream()
  es.state(recordState({ steps: [recStep('s001')] }))
  await screen.findByRole('listbox')
  es.error(false)
  es.state(recordState({ steps: [recStep('s001'), recStep('s002')], unsaved: true }))
  await act(async () => answer.resolve(json(recordState({ steps: [recStep('s001')] }))))
  expect(screen.getAllByRole('option')).toHaveLength(2)
  expect(screen.getAllByRole('option')[1]).toHaveAttribute('aria-selected', 'true')
  expect(screen.getByText('Not saved')).toBeInTheDocument()
  // a load without an answer that started before a newer state shows no sign
  answer = deferred()
  es.error(false)
  es.state(recordState({ steps: [recStep('s001'), recStep('s002')], unsaved: true }))
  await act(async () => answer.resolve(Promise.reject(new TypeError('Failed to fetch')) as never))
  await act(async () => {})
  expect(screen.queryByText(/^No connection to the server\./)).toBeNull()
})

test('theSignShowsInTheStartingAndTheStoppingView', async () => {
  page({ [REC]: noAnswer })
  const es = await stream()
  es.state(recordState({ phase: 'starting' }))
  await screen.findByText('The application starts…')
  es.error(false)
  expect(await screen.findByText(/^No connection to the server\./)).toBeInTheDocument()
  es.state(recordState({ phase: 'stopping' }))
  es.error(false)
  expect(await screen.findByText(/^No connection to the server\./)).toBeInTheDocument()
  expect(screen.getByText('Stopping…')).toBeInTheDocument()
})

test('theToggleIsNotAvailableDuringWaitFor', async () => {
  page()
  const es = await stream()
  es.state(recordState({ picking: 'waitFor' }))
  expect(await screen.findByRole('button', { name: 'Record' })).toBeDisabled()
  es.state(recordState({ picking: 'waitForForm', recording: true, picked: { locator: {}, text: '#orders.state', values: {} } }))
  expect(screen.getByRole('button', { name: 'Pause' })).toBeDisabled()
  es.state(recordState())
  expect(screen.getByRole('button', { name: 'Record' })).toBeEnabled()
})

test('aNewStepDoesNotMoveTheSelectionWhileAFieldIsOpen', async () => {
  const user = userEvent.setup()
  page()
  const es = await stream()
  es.state(recordState({ steps: [recStep('s001')] }))
  await user.click(await screen.findByRole('button', { name: 'Rename' }))
  es.state(recordState({ steps: [recStep('s001'), recStep('s002')] }))
  expect(screen.getAllByRole('option')[0]).toHaveAttribute('aria-selected', 'true')
  expect(screen.getByRole('textbox', { name: 'Name' })).toBeInTheDocument()
})

test('theFocusStaysOnThePageAfterUpToTheTopAndTheDeleteOfTheLastStep', async () => {
  const user = userEvent.setup()
  page()
  const es = await stream()
  es.state(recordState({ steps: [recStep('s001'), recStep('s002')] }))
  await user.click(await screen.findByRole('button', { name: 'Up' }))
  es.state(recordState({ steps: [recStep('s002'), recStep('s001')] }))
  await waitFor(() => expect(screen.getByRole('listbox', { name: 'Steps' })).toHaveFocus())
  // only one step: Delete removes the list, the focus goes to the heading of the steps
  es.state(recordState({ steps: [recStep('s002')] }))
  await user.click(screen.getByRole('button', { name: 'Delete' }))
  es.state(recordState({ steps: [] }))
  await waitFor(() => expect(screen.getByRole('heading', { name: /^Steps/ })).toHaveFocus())
})

test('waitForModeShowsTheHintLine', async () => {
  page()
  const es = await stream()
  es.state(recordState({ picking: 'waitFor' }))
  expect(await screen.findByText('Click a named component of the application. ESC in the application cancels.')).toBeInTheDocument()
})

test('waitForFormShowsTheForm', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  es.state(recordState({ picking: 'waitForForm', recording: true, picked: { locator: { name: 'orders.state' }, text: '#orders.state', values: { text: 'Open' } } }))
  expect(await screen.findByRole('textbox', { name: 'Matches' })).toHaveValue('Open')
  await user.click(screen.getByRole('button', { name: 'Add step' }))
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'addWaitFor', locator: { name: 'orders.state' }, attribute: 'text', matches: 'Open' }]))
  // the form stays until the state says the mode went
  expect(screen.getByRole('textbox', { name: 'Matches' })).toBeInTheDocument()
  es.state(recordState({ recording: true }))
  expect(screen.queryByRole('textbox', { name: 'Matches' })).toBeNull()
})

test('aRefusedAddWaitForShowsAtTheField', async () => {
  const user = userEvent.setup()
  page({ [CMD]: () => json({ error: 'matches: not a regular expression', field: 'matches' }, 409) })
  const es = await stream()
  es.state(recordState({ picking: 'waitForForm', picked: { locator: {}, text: '#a', values: { text: 'Open' } } }))
  await user.click(await screen.findByRole('button', { name: 'Add step' }))
  const matches = await screen.findByRole('textbox', { name: 'Matches' })
  await waitFor(() => expect(matches).toHaveAttribute('aria-invalid', 'true'))
  expect(matches).toHaveFocus()
  expect(screen.getByText('matches: not a regular expression')).toBeInTheDocument()
})

test('cancelSendsWaitForOff', async () => {
  const user = userEvent.setup()
  const fetchMock = page()
  const es = await stream()
  es.state(recordState({ picking: 'waitForForm', picked: { locator: {}, text: '#a', values: { text: 'Open' } } }))
  await user.click(await screen.findByRole('button', { name: 'Cancel' }))
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'waitFor', on: false }]))
})

test('aRefusalDoesNotStayAfterTheFormClosedAnotherWay', async () => {
  const user = userEvent.setup()
  page({ [CMD]: () => json({ error: 'matches: not a regular expression', field: 'matches' }, 409) })
  const es = await stream()
  const picked = { locator: {}, text: '#a', values: { text: 'Open' } }
  es.state(recordState({ picking: 'waitForForm', picked }))
  await user.click(await screen.findByRole('button', { name: 'Add step' }))
  expect(await screen.findByText('matches: not a regular expression')).toBeInTheDocument()
  es.state(recordState())
  expect(screen.queryByRole('textbox', { name: 'Matches' })).toBeNull()
  es.state(recordState({ picking: 'waitForForm', picked }))
  const matches = await screen.findByRole('textbox', { name: 'Matches' })
  expect(matches).not.toHaveAttribute('aria-invalid')
  expect(screen.queryByText('matches: not a regular expression')).toBeNull()
  expect(screen.getByRole('combobox', { name: 'Attribute' })).toHaveFocus()
})
