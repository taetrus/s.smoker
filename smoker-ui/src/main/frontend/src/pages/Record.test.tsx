import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { bodyOf, detail, json, mockApi, open, recordState, recStep, stubEventSource } from '../test-utils.tsx'
import type { RecordState, SessionDetail } from '../types.ts'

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
  // the heading names the scenario, so a screen reader does not read the bare word of the phase two times
  expect(await screen.findByRole('heading', { level: 1, name: 'Recording orders create' })).toBeInTheDocument()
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
  expect(within(screen.getByTestId('stateline')).getByText('Records each action', { selector: '.stateline__phase' })).toBeInTheDocument()
  // the title says `Recording <name>`: the phase does not repeat the word for the state of the capture
  expect(within(screen.getByTestId('stateline')).getAllByText('Recording')).toHaveLength(1)
  await user.click(screen.getByRole('button', { name: 'Pause' }))
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'record' }, { cmd: 'pause' }]))
})

// The user came here with `Start application`: the recorder is paused, and `Record` is the next step.
test('in the first state Record is the one primary button, beside the state word', async () => {
  page()
  const es = await stream()
  es.state(recordState({ recording: false, unsaved: false, steps: [] }))
  const line = within(await screen.findByTestId('stateline'))
  const record = await line.findByRole('button', { name: 'Record' })
  expect(record).toHaveClass('btn--primary')
  expect(document.querySelectorAll('.btn--primary')).toHaveLength(1)
  // the toggle is with the state that it changes, not in the tool group of the steps
  expect(within(screen.getByRole('region', { name: 'Steps' })).queryByRole('button', { name: 'Record' })).toBeNull()
  expect(within(screen.getByRole('region', { name: 'Steps' })).getByRole('button', { name: 'Pick' })).toBeInTheDocument()
  expect(screen.getByText('No step yet. Nothing is recorded until you click Record.')).toBeInTheDocument()
})

test('while it records, Pause is not primary and the hint names no button that is gone', async () => {
  page()
  const es = await stream()
  es.state(recordState({ recording: true, unsaved: false, steps: [] }))
  const pause = await within(await screen.findByTestId('stateline')).findByRole('button', { name: 'Pause' })
  expect(pause).not.toHaveClass('btn--primary')
  expect(document.querySelectorAll('.btn--primary')).toHaveLength(0)
  expect(screen.getByText('No step yet. Use the application: each action becomes a step.')).toBeInTheDocument()
  expect(screen.queryByText('click Record', { exact: false })).toBeNull()
})

test('with changes that are not saved, Save is the primary button and Record is not', async () => {
  page()
  const es = await stream()
  es.state(recordState({ recording: false, unsaved: true, steps: [recStep('s001')] }))
  expect(await screen.findByRole('button', { name: 'Save' })).toHaveClass('btn--primary')
  expect(screen.getByRole('button', { name: 'Record' })).not.toHaveClass('btn--primary')
  expect(document.querySelectorAll('.btn--primary')).toHaveLength(1)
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

  await user.click(screen.getByRole('button', { name: 'Group' }))
  const group = screen.getByRole('textbox', { name: 'Group' })
  expect(group).toHaveFocus()
  await user.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByRole('textbox', { name: 'Group' })).toBeNull()
  expect(commands(fetchMock)).toHaveLength(1)
  await user.click(screen.getByRole('button', { name: 'Group' }))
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
  expect(screen.getByRole('button', { name: 'Move down' })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Move up' })).toBeEnabled()
  await user.click(screen.getByRole('button', { name: 'Move up' }))
  await waitFor(() => expect(commands(fetchMock)).toEqual([{ cmd: 'move', step: 's002', delta: -1 }]))
  await user.click(screen.getAllByRole('option')[0])
  expect(screen.getByRole('button', { name: 'Move up' })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Move down' })).toBeEnabled()
  await user.click(screen.getByRole('button', { name: 'Move down' }))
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
  expect(await screen.findByRole('heading', { name: 'Preview · s001' })).toBeInTheDocument()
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
  expect(screen.getByRole('heading', { name: 'Preview · s001' })).toBeInTheDocument()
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
  // one primary on the screen: the question has it, Save in the state line is plain while the question is open
  expect(document.querySelectorAll('.btn--primary')).toHaveLength(1)
  expect(within(ask).getByRole('button', { name: 'Save and end' })).toHaveClass('btn--primary')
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
  // the server prefix `record:` does not show (spec section 13)
  expect(await screen.findByText('a run of this session is in progress')).toBeInTheDocument()
  expect(screen.queryByText(/record:/)).toBeNull()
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
  // F-38: the one button of an ended recording with a saved scenario is `Run this scenario`
  expect(within(screen.getByRole('main')).getAllByRole('button').map((b) => b.textContent)).toEqual(['Run this scenario'])
})

test('endedRecordingOffersRunThisScenario', async () => {
  const state = ended({ savedAt: 5 })
  const fetchMock = page({ 'POST /api/v1/sessions/s/runs': () => json({ id: '20260101-000000' }, 201) }, { state })
  const es = await stream()
  es.state(state)
  es.end()
  await userEvent.click(await screen.findByRole('button', { name: 'Run this scenario' }))
  await waitFor(() => expect(bodyOf(fetchMock, 'POST', '/api/v1/sessions/s/runs')).toEqual({ only: ['orders-create'] }))
})

// The session is read again when the recording ends: the button is enabled at once, with no reload of the page.
test('theRunButtonIsEnabledAtOnceWhenTheEndReloadsTheSession', async () => {
  const state = ended({ savedAt: 5 })
  let finished = false
  page(
    { '/api/v1/sessions/s': () => json(finished ? detail() : detail({ run: { canRun: false, reason: 'activeRecord', activeRecord: { sessionId: 's', sessionName: 'p2' } } })) },
    { state: recordState() },
  )
  const es = await stream()
  es.state(recordState())
  finished = true
  es.state(state)
  es.end()
  // The button can show before the reloaded session enables it: wait for the enabled state, not for the first render.
  await waitFor(() => expect(screen.getByRole('button', { name: 'Run this scenario' })).toBeEnabled())
})

test('endedWithoutASaveOffersNoRun', async () => {
  const state = ended()
  page({}, { state })
  const es = await stream()
  es.state(state)
  es.end()
  await screen.findByText('The recording ended.')
  expect(screen.queryByRole('button', { name: 'Run this scenario' })).toBeNull()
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

test('afterEndAFailedLoadOfTheStateStillLoadsTheSessionAgain', async () => {
  // final review M-4: the top bar drops `A recording is in progress.` also when the load of the record state fails
  const fetchMock = page({}, { state: json({ error: 'record: record.json is not readable' }, 500) })
  const es = await stream()
  es.state(recordState())
  await screen.findByRole('button', { name: 'Record' })
  const before = calls(fetchMock, 'GET', '/api/v1/sessions/s')
  es.end()
  await waitFor(() => expect(calls(fetchMock, 'GET', REC)).toBe(1))
  await waitFor(() => expect(calls(fetchMock, 'GET', '/api/v1/sessions/s')).toBe(before + 1))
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
  // a command error is the newest message of the message line (spec section 11)
  await waitFor(() => expect(screen.getByTestId('message')).toHaveTextContent('no step s001'))
})

test('a504ShowsTheApplicationDidNotAnswer', async () => {
  const user = userEvent.setup()
  page({ [CMD]: () => json({ error: 'record: the application did not answer' }, 504) })
  const es = await stream()
  es.state(recordState())
  await user.click(await screen.findByRole('button', { name: 'Record' }))
  await waitFor(() => expect(screen.getByTestId('message')).toHaveTextContent(/^The application did not answer\.$/))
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
  await user.click(await screen.findByRole('button', { name: 'Move up' }))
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
  // one primary on the screen: the form has it, Save in the state line is plain also with changes
  es.state(recordState({ unsaved: true, picking: 'waitForForm', recording: true, picked: { locator: { name: 'orders.state' }, text: '#orders.state', values: { text: 'Open' } } }))
  expect(screen.getByRole('button', { name: 'Save' })).not.toHaveClass('btn--primary')
  expect(document.querySelectorAll('.btn--primary')).toHaveLength(1)
  expect(screen.getByRole('button', { name: 'Add step' })).toHaveClass('btn--primary')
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

// ---- WP-16 Task 11: the record page (R-71, spec section 11) ----

const stateLine = () => screen.getByTestId('stateline')
const messageLine = () => screen.getByTestId('message')

test('shows one state line and one message line', async () => {
  page()
  const es = await stream()
  es.state(recordState({ recording: true, unsaved: true, steps: [recStep('s001')] }))
  await screen.findByRole('listbox')
  expect(screen.getAllByTestId('stateline')).toHaveLength(1)
  const line = within(stateLine())
  expect(line.getByText('Records each action', { selector: '.stateline__phase' })).toBeInTheDocument()
  expect(line.getByText('orders create')).toHaveClass('mono')
  expect(line.getByText('Not saved')).toBeInTheDocument()
  expect(line.getAllByRole('button').map((b) => b.textContent)).toEqual(['Pause', 'Save', 'End recording'])
  // the message line: the last row of the steps panel, one polite live region, empty without a message
  expect(screen.getAllByTestId('message')).toHaveLength(1)
  expect(messageLine()).toHaveAttribute('role', 'status')
  expect(messageLine()).toHaveAttribute('aria-live', 'polite')
  expect(messageLine()).toBeEmptyDOMElement()
  const steps = screen.getByRole('region', { name: 'Steps' })
  expect(steps).toContainElement(messageLine())
  expect(steps.lastElementChild).toBe(messageLine())
})

test('after a save the message line says Saved. 3 steps, 3 goldens. and names no file', async () => {
  const user = userEvent.setup()
  const answers = [
    () => json({ saved: true, key: 'orders-create', steps: 3, snapshots: 3, lint: 0, message: 'saved record/draft/orders-create.json and record/draft/orders-create.golden.json' }),
    () => json({ saved: true, key: 'orders-create', steps: 1, snapshots: 1, lint: 0, message: 'saved record/draft/orders-create.json' }),
  ]
  page({ [SAVE]: () => (answers.shift() as () => Response)() })
  const es = await stream()
  es.state(recordState({ unsaved: true, status: { n: 3, text: 'saved to record/draft/orders-create.json' } }))
  await user.click(await screen.findByRole('button', { name: 'Save' }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^Saved\. 3 steps, 3 goldens\.$/))
  // the save text of the recorder names the draft files; it can come on the stream after the answer, and it does not show
  es.state(recordState({ unsaved: true, status: { n: 4, text: 'saved /w/s/record/draft/orders-create.json (3 steps, 3 snapshots); 0 component(s) without a real name in /w/s/record/draft/orders-create.lint.json' } }))
  await act(async () => {})
  expect(messageLine()).toHaveTextContent(/^Saved\. 3 steps, 3 goldens\.$/)
  expect(screen.queryByText(/draft|\.json/)).toBeNull()
  // one step and one golden: the singular
  es.state(recordState({ unsaved: true, status: { n: 3, text: 'saved to record/draft/orders-create.json' } }))
  await user.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^Saved\. 1 step, 1 golden\.$/))
})

test('a new message replaces the old one', async () => {
  const user = userEvent.setup()
  const fetchMock: ReturnType<typeof mockApi> = page({
    [SAVE]: () => json({ saved: true, key: 'orders-create', steps: 1, snapshots: 1, message: 'saved' }),
    [CMD]: () => {
      const body = JSON.parse(String(fetchMock.mock.calls.at(-1)?.[1]?.body)) as { cmd: string }
      return body.cmd === 'delete' ? json({ error: 'no step s001' }, 409) : json({ ok: true, data: { lines: [] } })
    },
  })
  const es = await stream()
  es.state(recordState({ unsaved: true, steps: [recStep('s001')], status: { n: 1, text: 'password field: typing is not recorded' } }))
  await waitFor(() => expect(messageLine()).toHaveTextContent('password field: typing is not recorded'))
  await user.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^Saved\. 1 step, 1 golden\.$/))
  expect(screen.queryByText('password field: typing is not recorded')).toBeNull()
  es.state(recordState({ unsaved: true, steps: [recStep('s001')], status: { n: 2, text: 'spinner with a custom editor: the value is not recorded' } }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^spinner with a custom editor: the value is not recorded$/))
  await user.click(screen.getByRole('button', { name: 'Delete' }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^no step s001$/))
  // the same agent text again (no new count) does not come back
  es.state(recordState({ unsaved: true, steps: [recStep('s001')], status: { n: 2, text: 'spinner with a custom editor: the value is not recorded' } }))
  expect(messageLine()).toHaveTextContent(/^no step s001$/)
})

// WP-13 audit P2: the text of the agent for a mode (`Wait for: …`) stayed after the mode ended
test('an agent text of a mode goes when the mode ends', async () => {
  page()
  const es = await stream()
  es.state(recordState({ picking: 'waitFor', status: { n: 5, text: 'not named: #demo.panel (give it a name with setName)' } }))
  await waitFor(() => expect(messageLine()).toHaveTextContent('not named: #demo.panel (give it a name with setName)'))
  es.state(recordState({ picking: 'off', status: { n: 5, text: 'not named: #demo.panel (give it a name with setName)' } }))
  await waitFor(() => expect(messageLine()).toBeEmptyDOMElement())
  // a text that came outside a mode stays when a mode starts
  es.state(recordState({ picking: 'off', status: { n: 6, text: 'password field: typing is not recorded' } }))
  await waitFor(() => expect(messageLine()).toHaveTextContent('password field: typing is not recorded'))
  es.state(recordState({ picking: 'pick', status: { n: 6, text: 'password field: typing is not recorded' } }))
  expect(messageLine()).toHaveTextContent('password field: typing is not recorded')
})

test('Save is primary only with something to save', async () => {
  page()
  const es = await stream()
  es.state(recordState({ unsaved: false }))
  const save = await screen.findByRole('button', { name: 'Save' })
  expect(save).not.toHaveClass('btn--primary')
  expect(save).toBeEnabled()
  expect(screen.queryByText('Writes the scenario file and the golden file. You can take it back.')).not.toBeInTheDocument()
  es.state(recordState({ unsaved: true }))
  expect(screen.getByRole('button', { name: 'Save' })).toHaveClass('btn--primary')
  // the second text of the button that writes (spec section 5.5)
  expect(screen.getByRole('button', { name: 'Save' })).toHaveAccessibleDescription('Writes the scenario file and the golden file. You can take it back.')
})

test('the name is text before the first save of a new scenario and a link after it', async () => {
  page()
  const es = await stream()
  es.state(recordState({ newScenario: true, key: 'rec-greet', name: 'rec-greet' }))
  const name = await within(await screen.findByTestId('stateline')).findByText('rec-greet')
  expect(name.closest('a')).toBeNull()
  expect(within(stateLine()).queryByRole('link')).toBeNull()
  es.state(recordState({ newScenario: true, key: 'rec-greet', name: 'rec-greet', savedAt: 5 }))
  expect(within(stateLine()).getByRole('link', { name: 'rec-greet' })).toHaveAttribute('href', '/sessions/s/scenarios/rec-greet')
  // more steps for a scenario that exists: a link from the start
  es.state(recordState({ newScenario: false }))
  expect(within(stateLine()).getByRole('link', { name: 'orders create' })).toHaveAttribute('href', '/sessions/s/scenarios/orders-create')
})

test('a server prefix does not show', async () => {
  const user = userEvent.setup()
  const fetchMock: ReturnType<typeof mockApi> = page({
    [SAVE]: () => json({ error: 'record: the draft has no step' }, 409),
    [CMD]: () => {
      const body = JSON.parse(String(fetchMock.mock.calls.at(-1)?.[1]?.body)) as { cmd: string }
      if (body.cmd === 'addWaitFor') return json({ error: 'record: matches: not a regular expression', field: 'matches' }, 409)
      return body.cmd === 'record' ? json({ error: 'record: no recording is in progress' }, 409) : json({ ok: true, data: { lines: [] } })
    },
  })
  const es = await stream()
  es.state(recordState())
  await user.click(await screen.findByRole('button', { name: 'Record' }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^no recording is in progress$/))
  await user.click(screen.getByRole('button', { name: 'Save' }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^the draft has no step$/))
  es.state(recordState({ picking: 'waitForForm', picked: { locator: {}, text: '#a', values: { text: 'Open' } } }))
  await user.click(await screen.findByRole('button', { name: 'Add step' }))
  expect(await screen.findByText('matches: not a regular expression')).toBeInTheDocument()
  expect(screen.queryByText(/record:/)).toBeNull()
})

const picked = { locator: { name: 'orders.state' }, text: '#orders.state', values: { text: 'Open' } }
let saveGate = deferred()

test.each([
  {
    name: 'Cancel of Wait for',
    start: recordState({ picking: 'waitForForm', picked }),
    act: async (user: ReturnType<typeof userEvent.setup>, es: Awaited<ReturnType<typeof stream>>) => {
      await user.click(await screen.findByRole('button', { name: 'Cancel' }))
      es.state(recordState())
    },
    target: () => screen.getByRole('button', { name: 'Wait for…' }),
  },
  {
    name: 'Add step',
    start: recordState({ picking: 'waitForForm', picked }),
    act: async (user: ReturnType<typeof userEvent.setup>, es: Awaited<ReturnType<typeof stream>>) => {
      await user.click(await screen.findByRole('button', { name: 'Add step' }))
      es.state(recordState({ steps: [recStep('s001', { type: 'WAIT_FOR' })] }))
    },
    target: () => screen.getByRole('button', { name: 'Wait for…' }),
  },
  {
    name: 'Save',
    start: recordState({ unsaved: true, steps: [recStep('s001')] }),
    act: async (user: ReturnType<typeof userEvent.setup>) => {
      await user.click(await screen.findByRole('button', { name: 'Save' }))
      // a browser takes the focus from a button that becomes disabled (`Saving…`); jsdom does not, so the test does it
      expect(screen.getByRole('button', { name: 'Saving…' })).toBeDisabled()
      ;(document.activeElement as HTMLElement).blur()
      expect(document.body).toHaveFocus()
      await act(async () => saveGate.resolve(json({ saved: true, key: 'orders-create', steps: 1, snapshots: 1, message: 'saved' })))
      await waitFor(() => expect(messageLine()).toHaveTextContent(/^Saved\./))
    },
    target: () => screen.getByRole('button', { name: 'Save' }),
  },
  {
    name: 'Rename',
    start: recordState({ steps: [recStep('s001')] }),
    act: async (user: ReturnType<typeof userEvent.setup>) => {
      await user.click(await screen.findByRole('button', { name: 'Rename' }))
      await user.keyboard('{Escape}')
      expect(screen.queryByRole('textbox', { name: 'Name' })).toBeNull()
    },
    target: () => screen.getByRole('button', { name: 'Rename' }),
  },
  {
    name: 'Cancel of the end question',
    start: recordState({ steps: [recStep('s001')] }),
    act: async (user: ReturnType<typeof userEvent.setup>) => {
      await user.click(await screen.findByRole('button', { name: 'End recording' }))
      await user.click(within(screen.getByRole('group', { name: 'End the recording and stop the application?' })).getByRole('button', { name: 'Cancel' }))
    },
    target: () => screen.getByRole('button', { name: 'End recording' }),
  },
  {
    name: 'End without save',
    start: recordState({ unsaved: true, steps: [recStep('s001'), recStep('s002')] }),
    act: async (user: ReturnType<typeof userEvent.setup>) => {
      await user.click(await screen.findByRole('button', { name: 'End recording' }))
      await user.click(screen.getByRole('button', { name: 'End without save' }))
      expect(await screen.findByText('Stopping…')).toBeInTheDocument()
    },
    // End recording is gone: the selected step row (the list box with the selected option s002 active) has the focus
    target: () => {
      const list = screen.getByRole('listbox', { name: 'Steps' })
      expect(list.getAttribute('aria-activedescendant')).toBe(screen.getAllByRole('option')[1].id)
      return list
    },
  },
])('$name gives the focus back', async ({ start, act, target }) => {
  const user = userEvent.setup()
  saveGate = deferred()
  page({ [SAVE]: () => saveGate.promise })
  const es = await stream()
  es.state(start)
  await act(user, es)
  await waitFor(() => expect(target()).toHaveFocus())
})

test('the side panel shows Pick with the hover text and Wait for with the picked values', async () => {
  page()
  const es = await stream()
  es.state(recordState({ steps: [recStep('s001')] }))
  expect(await screen.findByRole('heading', { name: 'Preview · s001' })).toBeInTheDocument()
  es.state(recordState({ steps: [recStep('s001')], picking: 'pick', hover: { text: '#orders.new JButton', named: true } }))
  const pick = screen.getByRole('region', { name: 'Pick' })
  expect(within(pick).getByText('#orders.new JButton')).toBeInTheDocument()
  expect(screen.queryByRole('heading', { name: /^Preview/ })).toBeNull()
  es.state(recordState({ steps: [recStep('s001')], picking: 'waitForForm', picked: { ...picked, values: { text: 'Open', enabled: 'true' } } }))
  const wait = screen.getByRole('region', { name: 'Wait for…' })
  expect(within(wait).getByText('#orders.state')).toBeInTheDocument()
  expect(within(wait).getByRole('textbox', { name: 'Matches' })).toHaveValue('Open')
  expect(within(wait).getAllByRole('option').map((o) => o.textContent)).toEqual(['text', 'enabled'])
})

// spec section 16: `Stopping…` stays a polite live region (Record.tsx:414 of WP-13); the phase text of the state line is one
test('the phase text of the state line is a polite live region', async () => {
  const user = userEvent.setup()
  page()
  const es = await stream()
  es.state(recordState())
  const phase = within(await screen.findByTestId('stateline')).getByText('Paused')
  expect(phase).toHaveAttribute('aria-live', 'polite')
  await user.click(screen.getByRole('button', { name: 'End recording' }))
  await user.click(within(screen.getByRole('group', { name: 'End the recording and stop the application?' })).getByRole('button', { name: 'End recording' }))
  expect(await screen.findByText('Stopping…')).toBe(phase)
})

// a failed save of `Save and end` keeps the question; the focus does not go to the step list behind it
test('a failed Save and end keeps the focus in the question', async () => {
  const user = userEvent.setup()
  page({ [SAVE]: () => json({ error: 'record: a run of this session is in progress' }, 409) })
  const es = await stream()
  es.state(recordState({ unsaved: true, steps: [recStep('s001')] }))
  await user.click(await screen.findByRole('button', { name: 'End recording' }))
  const ask = screen.getByRole('group', { name: 'Changes are not saved.' })
  await user.click(within(ask).getByRole('button', { name: 'Save and end' }))
  await waitFor(() => expect(messageLine()).toHaveTextContent('a run of this session is in progress'))
  ;(document.activeElement as HTMLElement).blur()
  es.state(recordState({ unsaved: true, steps: [recStep('s001')], status: { n: 9, text: 'x' } }))
  await act(async () => {})
  expect(screen.getByRole('listbox', { name: 'Steps' })).not.toHaveFocus()
  expect(screen.getByRole('group', { name: 'Changes are not saved.' })).toBeInTheDocument()
})

// a focus-back entry that was not needed (the focus never left Save) does not pull the focus to Save at a later loss
test('a focus-back entry does not stay pending', async () => {
  const user = userEvent.setup()
  page({ [SAVE]: () => json({ saved: true, key: 'orders-create', steps: 1, snapshots: 1, message: 'saved' }) })
  const es = await stream()
  es.state(recordState({ unsaved: true, steps: [recStep('s001')] }))
  await user.click(await screen.findByRole('button', { name: 'Save' }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^Saved\./))
  expect(screen.getByRole('button', { name: 'Save' })).toHaveFocus()
  // a later loss of the focus that has nothing to do with Save
  ;(document.activeElement as HTMLElement).blur()
  es.state(recordState({ unsaved: true, steps: [recStep('s001'), recStep('s002')] }))
  await act(async () => {})
  expect(document.body).toHaveFocus()
})

// WP-16 browser pass D-4: after the end of a recording the top bar kept `A recording is in progress.` and a disabled `Run`
test('after the end the top bar loads the session again and Run is available', async () => {
  const recording = { canRun: false, reason: 'activeRecord' as const, activeRecord: { sessionId: 's', sessionName: 'p2.product' } }
  const sessionNow = { run: recording as SessionDetail['run'] }
  const current = { state: recordState() as RecordState | Response }
  mockApi({
    '/api/v1/sessions/s': () => json(detail({ run: sessionNow.run })),
    [REC]: () => (current.state instanceof Response ? current.state : json(current.state)),
    [CMD]: () => json({ ok: true, data: { lines: [] } }),
  })
  open('/sessions/s/record')
  const es = await stream()
  es.state(recordState())
  expect(await screen.findByRole('button', { name: 'Run all' })).toBeDisabled()
  // the server ends the recording: the session data then names no recording
  sessionNow.run = { canRun: true }
  current.state = ended()
  es.state(ended())
  es.end()
  expect(await screen.findByText('The recording ended.')).toBeInTheDocument()
  await waitFor(() => expect(screen.getByRole('button', { name: 'Run all' })).toBeEnabled())
  expect(screen.queryByText('A recording is in progress.')).toBeNull()
})

// WP-16 finish review item 6 (browser pass D-6): the preview has the difference rows of the run workbench, both lines neutral
test('thePreviewShowsTheDifferencesWithoutTheFailColour', async () => {
  page({
    [CMD]: () => json({ ok: true, data: { lines: ['CHANGED [#demo.frame]/#demo.name .text: expected= actual=Ada', 'a line of another form'] } }),
  })
  const es = await stream()
  es.state(recordState())
  // no step: one hint line, not an empty panel
  expect(await screen.findByText('The changes of a step show here.')).toBeInTheDocument()
  es.state(recordState({ steps: [recStep('s001')] }))
  const side = await screen.findByRole('region', { name: 'Preview · s001' })
  expect(await within(side).findByText('Ada')).toHaveClass('val')
  expect(within(side).getByText('Ada')).not.toHaveClass('val--actual')
  expect(within(side).getByText('Before')).toBeInTheDocument()
  expect(within(side).getByText('After')).toBeInTheDocument()
  expect(side.querySelector('.dd--actual')).toBeNull()
  expect(within(side).getByText('a line of another form').tagName).toBe('PRE')
})

// WP-16 browser pass D-5: the page does not say the same thing two times
test('a text that the page shows already does not show a second time', async () => {
  const user = userEvent.setup()
  mockApi({
    '/api/v1/sessions/s': () => json(detail({ run: { canRun: false, reason: 'activeRecord', activeRecord: { sessionId: 's', sessionName: 'p2.product' } } })),
    [REC]: () => json(recordState()),
    [CMD]: () => json({ ok: true, data: { lines: [] } }),
    [SAVE]: () => json({ saved: true, key: 'orders-create', steps: 1, snapshots: 1, lint: 0, message: 'saved' }),
  })
  open('/sessions/s/record')
  const es = await stream()
  // the top bar: the disabled Run, and no link to the page that shows
  expect(await screen.findByRole('button', { name: 'Run all' })).toBeDisabled()
  es.state(recordState({ recording: true, status: { n: 1, text: 'recording' } }))
  await screen.findByText('Records each action', { selector: '.stateline__phase' })
  expect(screen.queryByText('A recording is in progress.')).toBeNull()
  // the phase of the agent is the phase of the state line
  expect(messageLine()).toBeEmptyDOMElement()
  es.state(recordState({ recording: false, status: { n: 2, text: 'paused' } }))
  await act(async () => {})
  expect(messageLine()).toBeEmptyDOMElement()
  // the select mode of Wait for…: the hint is in the side panel only
  es.state(recordState({ picking: 'waitFor', status: { n: 3, text: 'Wait for: click a named component (ESC cancels)' } }))
  expect(await screen.findByText('Click a named component of the application. ESC in the application cancels.')).toBeInTheDocument()
  expect(messageLine()).toBeEmptyDOMElement()
  // after a save the message line has the counts, and the state line beside Save says `Saved` (WP-16 Windows check N-2)
  es.state(recordState({ unsaved: true, steps: [recStep('s001')] }))
  await user.click(screen.getByRole('button', { name: 'Save' }))
  es.state(recordState({ unsaved: false, savedAt: 5, steps: [recStep('s001')] }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^Saved\. 1 step, 1 golden\.$/))
  expect(within(stateLine()).getByText('Saved')).toHaveClass('tag')
})

// ---- WP-16 Windows check N-2: `Save` wrote the files, but the page showed no `Saved.` ----

// The server order of a first save: the merged steps event of the agent comes before the answer, but the state says `unsaved`
// until the server wrote `saved.json`; the answer can come before or after the clean state.
test('N-2: the save answer then a steps event with unsaved false shows Saved. and Saved beside the button', async () => {
  const user = userEvent.setup()
  const answer = deferred()
  page({ [SAVE]: () => answer.promise })
  const es = await stream()
  const two = [recStep('s001'), recStep('s002', { type: 'SET_TEXT', action: 'SET_TEXT #f = "wp16"', name: 'SET_TEXT #f = "wp16"' })]
  es.state(recordState({ newScenario: true, recording: true, unsaved: true, steps: two }))
  await user.click(await screen.findByRole('button', { name: 'Save' }))
  // the steps event of the save is written, `saved.json` not yet: the server still says unsaved
  es.state(recordState({ newScenario: true, recording: true, unsaved: true, steps: two, status: { n: 7, text: 'saved C:\\s\\record\\draft\\wp16-check.json (2 steps, 2 snapshots)' } }))
  await act(async () => answer.resolve(json({ saved: true, key: 'wp16-check', steps: 2, snapshots: 2, lint: 0, message: 'saved' })))
  es.state(recordState({ newScenario: true, recording: true, unsaved: false, savedAt: 5, steps: two }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^Saved\. 2 steps, 2 goldens\.$/))
  // the state line beside Save says it too, so the confirmation is where the user clicked
  expect(within(stateLine()).getByText('Saved')).toBeInTheDocument()
  expect(within(stateLine()).queryByText('Not saved')).toBeNull()
})

test('N-2: the clean state before the answer shows Saved. too', async () => {
  const user = userEvent.setup()
  const answer = deferred()
  page({ [SAVE]: () => answer.promise })
  const es = await stream()
  es.state(recordState({ newScenario: true, unsaved: true, steps: [recStep('s001')] }))
  await user.click(await screen.findByRole('button', { name: 'Save' }))
  es.state(recordState({ newScenario: true, unsaved: false, savedAt: 5, steps: [recStep('s001')] }))
  await act(async () => answer.resolve(json({ saved: true, key: 'wp16-check', steps: 1, snapshots: 1, lint: 0, message: 'saved' })))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^Saved\. 1 step, 1 golden\.$/))
  expect(within(stateLine()).getByText('Saved')).toBeInTheDocument()
  expect(within(stateLine()).queryByText('Not saved')).toBeNull()
})

// A state with `unsaved` and the same steps after the save is no change of the recording: the server could not read
// `saved.json` for one moment (Windows), so it compared the save id with nothing. Only a change of the steps clears `Saved.`
test('N-2: a state with unsaved and the same steps after the save keeps Saved.', async () => {
  const user = userEvent.setup()
  page({ [SAVE]: () => json({ saved: true, key: 'wp16-check', steps: 1, snapshots: 1, lint: 0, message: 'saved' }) })
  const es = await stream()
  es.state(recordState({ unsaved: true, steps: [recStep('s001')] }))
  await user.click(await screen.findByRole('button', { name: 'Save' }))
  es.state(recordState({ unsaved: false, savedAt: 5, steps: [recStep('s001')] }))
  await waitFor(() => expect(messageLine()).toHaveTextContent(/^Saved\. 1 step, 1 golden\.$/))
  es.state(recordState({ unsaved: true, steps: [recStep('s001')] }))
  await act(async () => {})
  expect(messageLine()).toHaveTextContent(/^Saved\. 1 step, 1 golden\.$/)
  expect(within(stateLine()).queryByText('Not saved')).toBeNull()
  expect(screen.getByRole('button', { name: 'Save' })).not.toHaveClass('btn--primary')
  // a real change after the save: a new step
  es.state(recordState({ unsaved: true, steps: [recStep('s001'), recStep('s002')] }))
  await waitFor(() => expect(within(stateLine()).getByText('Not saved')).toBeInTheDocument())
  expect(messageLine()).toBeEmptyDOMElement()
})

// WP-16 Windows check N-1: the title of the record page is visible, in the one state line
test('N-1: the state line shows the visible title Recording and the name in mono, then the phase', async () => {
  page()
  const es = await stream()
  es.state(recordState({ recording: false, unsaved: true, steps: [recStep('s001')] }))
  const h1 = await screen.findByRole('heading', { level: 1, name: 'Recording orders create' })
  expect(screen.getAllByTestId('stateline')).toHaveLength(1)
  expect(stateLine()).toContainElement(h1)
  const label = within(h1).getByText('Recording')
  expect(label).toHaveClass('stateline__label')
  expect(label).not.toHaveClass('vh')
  expect(within(h1).getByText('orders create')).toHaveClass('mono')
  // the phase stays the status, after the title and outside the heading
  const phase = within(stateLine()).getByText('Paused', { selector: '.stateline__phase' })
  expect(h1).not.toContainElement(phase)
  expect(h1.compareDocumentPosition(phase) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(document.title).toBe('Recording - s.smoker')
})

test('the wait line shows on the record page', async () => {
  const waiting = [{ sessionName: 'spike.master', origin: 'pipeline 88', since: Date.now(), limitS: 60 }]
  page({ '/api/v1/sessions/s': () => json(detail({ run: { canRun: false, reason: 'machine', waiting } })) })
  const es = await stream()
  es.state(recordState())
  expect(await screen.findByText(/1 run waits for this machine/)).toHaveTextContent('spike.master, pipeline 88')
})

// WP-15, R-84 (spec 10.3): the record page with a running application.
const inApp = () => json(detail({ record: { canRecord: false, reason: 'active', running: true }, app: { available: true, state: 'running', kind: 'started', own: true, session: { id: 's', name: 'p2.product' } } }))

test('the phase resetting shows The application resets…', async () => {
  page({ '/api/v1/sessions/s': inApp })
  const es = await stream()
  es.state(recordState({ phase: 'resetting' }))
  expect(await screen.findByText('The application resets…')).toBeInTheDocument()
  expect(screen.queryByText('The application starts…')).toBeNull()
})

test('the end question has The application stays open.', async () => {
  const user = userEvent.setup()
  page({ '/api/v1/sessions/s': inApp })
  const es = await stream()
  es.state(recordState())
  await user.click(await screen.findByRole('button', { name: 'End recording' }))
  const ask = screen.getByRole('group', { name: 'End the recording?' })
  expect(ask).toHaveTextContent('The application stays open.')
  expect(ask).not.toHaveTextContent('stop the application')
})

test('the unsaved end question has The application stays open.', async () => {
  const user = userEvent.setup()
  page({ '/api/v1/sessions/s': inApp })
  const es = await stream()
  es.state(recordState({ unsaved: true, steps: [recStep('s001')] }))
  await user.click(await screen.findByRole('button', { name: 'End recording' }))
  expect(screen.getByRole('group', { name: 'Changes are not saved.' })).toHaveTextContent('The application stays open.')
})

test('a fresh recording has the old end question and no sentence about the application', async () => {
  const user = userEvent.setup()
  page()
  const es = await stream()
  es.state(recordState())
  await user.click(await screen.findByRole('button', { name: 'End recording' }))
  expect(screen.getByRole('group', { name: 'End the recording and stop the application?' })).not.toHaveTextContent('The application stays open.')
})

test('the state line shows In the running application', async () => {
  page({ '/api/v1/sessions/s': inApp })
  const es = await stream()
  es.state(recordState())
  expect(await within(screen.getByTestId('stateline')).findByText('In the running application')).toBeInTheDocument()
})

test('a failed phase shows the ended state with its error', async () => {
  const state = recordState({ phase: 'failed', result: { endedAt: 1, exit: 2, stopRequested: false, forced: false, error: 'record: the application ended' } })
  page({}, { state })
  const es = await stream()
  es.state(state)
  expect(await screen.findByText('The recording ended.')).toBeInTheDocument()
  expect(screen.getByText('record: the application ended')).toBeInTheDocument()
  expect(within(screen.getByRole('main')).queryAllByRole('button')).toHaveLength(0)
})
