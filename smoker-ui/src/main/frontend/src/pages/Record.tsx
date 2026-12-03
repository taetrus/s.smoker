import { type FormEvent, type KeyboardEvent, type ReactNode, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { ApiFailure, getRecord, recordCommand, recordEventsUrl, saveRecord, stopRecord } from '../api.ts'
import { Ask } from '../components/Ask.tsx'
import type { Crumb } from '../components/Breadcrumb.tsx'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { PageState } from '../components/PageState.tsx'
import { RecordWaitForm, type WaitAdd, type WaitProblem } from '../components/RecordWaitForm.tsx'
import { RecordStepList } from '../components/RecordStepList.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { plural } from '../lib/text.ts'
import type { RecordState, RecStep, SaveAnswer } from '../types.ts'
import { sessionCrumbs, useSession } from './SessionLayout.tsx'

type Command = { cmd: string; [field: string]: unknown }
type Preview = { step: string; lines?: string[]; error?: string }
type Editing = { kind: 'rename' | 'group'; step: string; value: string }

/** The text of a failed request: a 504 has its own text (spec section 10.2), each other failure the text of the server. */
function textOf(error: unknown): string {
  if (error instanceof ApiFailure && error.status === 504) return 'The application did not answer.'
  return error instanceof Error && error.message !== '' ? error.message : 'The request did not go through.'
}

/**
 * The selection after a new list. A new step (a new last id) gets the selection when the last step or no step was
 * selected, and `hold` is false (an open field of a step holds the selection). A selected step that went (deleted) gives
 * the selection to the step at its place.
 */
function nextSelection(before: RecStep[], after: RecStep[], selected: string | null, hold: boolean): string | null {
  const ids = after.map((s) => s.id)
  const newest = ids.at(-1)
  const lastBefore = before.at(-1)?.id ?? null
  if (!hold && newest !== undefined && (selected === null || selected === lastBefore) && !before.some((s) => s.id === newest)) return newest
  if (selected !== null && !ids.includes(selected)) {
    if (after.length === 0) return null
    const at = before.findIndex((s) => s.id === selected)
    return after[Math.min(Math.max(at, 0), after.length - 1)].id
  }
  return selected
}

/** The question of `End recording` when changes are not saved: three buttons, so not `Ask`. The focus goes to `Cancel`. */
function AskUnsaved({ busy, onSaveAndEnd, onEnd, onCancel }: { busy: boolean; onSaveAndEnd: () => void; onEnd: () => void; onCancel: () => void }) {
  const cancel = useRef<HTMLButtonElement>(null)
  useEffect(() => cancel.current?.focus(), [])
  function onKeyDown(event: KeyboardEvent) {
    if (event.key !== 'Escape' || busy) return
    event.stopPropagation()
    onCancel()
  }
  return (
    <div className="ask" role="group" aria-label="Changes are not saved." onKeyDown={onKeyDown}>
      <p className="ask__question">Changes are not saved.</p>
      <div className="ask__buttons">
        <button type="button" className="btn btn--primary" disabled={busy} onClick={onSaveAndEnd}>
          Save and end
        </button>
        <button type="button" className="btn btn--plain" disabled={busy} onClick={onEnd}>
          End without save
        </button>
        <button type="button" className="btn btn--plain" ref={cancel} disabled={busy} onClick={onCancel}>
          Cancel
        </button>
      </div>
    </div>
  )
}

/** `Rename` or `Group…`: one field in place with `OK` and `Cancel`. */
function StepField({ editing, onChange, onDone, onCancel }: { editing: Editing; onChange: (value: string) => void; onDone: () => void; onCancel: () => void }) {
  const label = editing.kind === 'rename' ? 'Name' : 'Group'
  const id = `record-${editing.kind}`
  function submit(event: FormEvent) {
    event.preventDefault()
    onDone()
  }
  return (
    <form className="recfield" onSubmit={submit} onKeyDown={(e) => e.key === 'Escape' && onCancel()}>
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        type="text"
        autoFocus
        autoComplete="off"
        aria-describedby={editing.kind === 'group' ? `${id}-hint` : undefined}
        value={editing.value}
        onChange={(e) => onChange(e.target.value)}
      />
      <button type="submit" className="btn btn--primary">
        OK
      </button>
      <button type="button" className="btn btn--plain" onClick={onCancel}>
        Cancel
      </button>
      {editing.kind === 'group' ? (
        <p className="field__hint" id={`${id}-hint`}>
          An empty text removes the group.
        </p>
      ) : null}
    </form>
  )
}

/** The page of a recording (spec sections 10.2 and 10.3): one event stream while the recording is in progress. */
export function RecordPage() {
  const session = useSession()
  const id = session.summary.id

  const [state, setState] = useState<RecordState | null>(null)
  const [missing, setMissing] = useState(false)
  const [ended, setEnded] = useState(false)
  const [closed, setClosed] = useState(false)
  const [offline, setOffline] = useState(false)
  const [failure, setFailure] = useState<unknown>(null)
  const [selected, setSelected] = useState<string | null>(null)
  const [preview, setPreview] = useState<Preview | null>(null)
  const [alert, setAlert] = useState<string | null>(null)
  const [editing, setEditing] = useState<Editing | null>(null)
  const [asking, setAsking] = useState(false)
  const [saving, setSaving] = useState(false)
  const [saved, setSaved] = useState<SaveAnswer | null>(null)
  const [stopSent, setStopSent] = useState(false)
  const [waitBusy, setWaitBusy] = useState(false)
  const [waitProblem, setWaitProblem] = useState<WaitProblem | null>(null)

  const pickingNow = state?.picking
  useEffect(() => {
    // a form that closed another way than `Cancel` leaves no old problem for the next form
    if (pickingNow !== 'waitForForm') setWaitProblem(null)
  }, [pickingNow])

  const mounted = useRef(false)
  const source = useRef<EventSource | null>(null)
  const stepsSeen = useRef<RecStep[]>([])
  const selectedRef = useRef<string | null>(null)
  const busy = useRef(new Set<string>())
  const previewSeq = useRef(0)
  const cleanSinceSave = useRef(false)
  const editButton = useRef<HTMLButtonElement | null>(null)
  const editingRef = useRef<Editing | null>(null)
  editingRef.current = editing
  // Only the newest load counts; a load that started before the last `state` is older than the stream (as on the live page of a run).
  const newestLoad = useRef(0)
  const statesSeen = useRef(0)
  // After `Up`, `Down` or `Delete`: the number of states at the click. The next state checks that the focus is still on a control.
  const focusAfter = useRef<number | null>(null)
  const listRef = useRef<HTMLDivElement>(null)
  const stepsHead = useRef<HTMLHeadingElement>(null)

  function select(next: string | null) {
    selectedRef.current = next
    setSelected(next)
  }

  /** A new state: the selection follows the rules of `nextSelection`. A state that is not in progress ends the stream. */
  function apply(next: RecordState) {
    const sel = nextSelection(stepsSeen.current, next.steps, selectedRef.current, editingRef.current !== null)
    stepsSeen.current = next.steps
    if (sel !== selectedRef.current) select(sel)
    // the step of an open field went: the field closes
    if (editingRef.current && !next.steps.some((s) => s.id === editingRef.current?.step)) setEditing(null)
    setState(next)
    setMissing(false)
    if (!next.inProgress) {
      source.current?.close()
      setEnded(true)
    }
  }
  const applyRef = useRef(apply)
  applyRef.current = apply

  // A load of the state: after an error of the stream (no answer: the sign; 404: `No recording.`; another failure: its page),
  // and one time after `end` (a failure then keeps the last state of the stream).
  // Only the newest load counts. After an error, a load that started before the last `state` changes nothing: the stream is newer.
  async function load(afterEnd: boolean) {
    const n = ++newestLoad.current
    const statesAtStart = statesSeen.current
    const old = () => !mounted.current || n !== newestLoad.current || (!afterEnd && statesSeen.current !== statesAtStart)
    try {
      const next = await getRecord(id)
      if (old()) return
      setOffline(false)
      applyRef.current(next)
    } catch (error) {
      if (old()) return
      if (error instanceof ApiFailure && error.status === 404) {
        if (!afterEnd) setMissing(true)
      } else if (error instanceof ApiFailure && error.status === 0) {
        if (!afterEnd) setOffline(true)
      } else if (!afterEnd) setFailure(error)
    }
  }
  const loadRef = useRef(load)
  loadRef.current = load

  useEffect(() => {
    mounted.current = true
    const es = new EventSource(recordEventsUrl(id))
    source.current = es
    es.addEventListener('state', (event) => {
      try {
        applyRef.current(JSON.parse((event as MessageEvent<string>).data) as RecordState)
        statesSeen.current += 1
        setClosed(false)
        setOffline(false)
      } catch {
        // a line that is not JSON: keep the last state
      }
    })
    es.addEventListener('end', () => {
      es.close()
      setEnded(true)
      void loadRef.current(true)
    })
    es.addEventListener('error', () => {
      // A permanent failure (404, 401 or 503 on the stream) ends the connection: it does not come back by itself.
      if (es.readyState === EventSource.CLOSED) setClosed(true)
      void loadRef.current(false)
    })
    return () => {
      mounted.current = false
      es.close()
    }
  }, [id])

  const ready = state !== null && state.phase === 'ready' && state.inProgress && !ended

  // The changes of the selected step: asked when the selection changes and when its entry changes in a state.
  const entry = state?.steps.find((s) => s.id === selected)
  const entryKey = entry && ready ? JSON.stringify(entry) : null
  useEffect(() => {
    if (entryKey === null || selected === null) return
    const n = ++previewSeq.current
    const step = selected
    setPreview((p) => (p?.step === step ? p : { step }))
    recordCommand(id, { cmd: 'preview', step })
      .then((answer) => {
        const lines = (answer.data as { lines?: unknown } | undefined)?.lines
        if (n === previewSeq.current) setPreview({ step, lines: Array.isArray(lines) ? lines.map(String) : [] })
      })
      .catch((error: unknown) => {
        if (n === previewSeq.current) setPreview({ step, error: textOf(error) })
      })
  }, [id, entryKey, selected])

  // `Saved.` stays until a change after the save: the state was clean after the save, then has changes again.
  const unsaved = state?.unsaved ?? false
  useEffect(() => {
    if (saved === null) return
    if (!unsaved) cleanSinceSave.current = true
    else if (cleanSinceSave.current) setSaved(null)
  }, [unsaved, saved])

  // A step button that is disabled or gone after its state (Up to the top, Delete of the last step) leaves the focus on the
  // body: it goes to the step list, or to the heading of the steps when the list is empty.
  useEffect(() => {
    if (focusAfter.current === null || statesSeen.current <= focusAfter.current) return
    focusAfter.current = null
    const active = document.activeElement as HTMLElement | null
    const lost = active === null || active === document.body || !active.isConnected || (active as HTMLButtonElement).disabled === true
    if (lost) (listRef.current ?? stepsHead.current)?.focus()
  })

  if (failure !== null) throw failure

  /** Runs one request of one button. A second click while it is open does nothing. A failure shows as the alert line. */
  async function run<T>(key: string, request: () => Promise<T>): Promise<{ ok: true; value: T } | { ok: false }> {
    if (busy.current.has(key)) return { ok: false }
    busy.current.add(key)
    setAlert(null)
    try {
      return { ok: true, value: await request() }
    } catch (error) {
      if (mounted.current) setAlert(textOf(error))
      return { ok: false }
    } finally {
      busy.current.delete(key)
    }
  }
  const command = (key: string, body: Command) => run(key, () => recordCommand(id, body))
  /** `Up`, `Down`, `Delete`: the command, and the focus check at the next state. */
  const stepCommand = (body: Command) => {
    focusAfter.current = statesSeen.current
    return command(body.cmd, body)
  }

  /** `Add step` of the `Wait for…` form. The form shows a refusal at its field; it closes when the state leaves the mode. */
  async function addWaitFor(body: WaitAdd) {
    if (busy.current.has('addWaitFor')) return
    busy.current.add('addWaitFor')
    setWaitBusy(true)
    setWaitProblem(null)
    try {
      await recordCommand(id, { cmd: 'addWaitFor', ...body })
    } catch (error) {
      if (mounted.current) setWaitProblem({ message: textOf(error), field: error instanceof ApiFailure ? error.field : undefined })
    } finally {
      busy.current.delete('addWaitFor')
      if (mounted.current) setWaitBusy(false)
    }
  }

  async function save(): Promise<boolean> {
    if (busy.current.has('save')) return false
    setSaving(true)
    const result = await run('save', () => saveRecord(id))
    if (!mounted.current) return false
    setSaving(false)
    if (result.ok) {
      cleanSinceSave.current = false
      setSaved(result.value)
    }
    return result.ok
  }

  async function stop() {
    const result = await run('stop', () => stopRecord(id))
    if (!mounted.current) return
    setAsking(false)
    if (result.ok) setStopSent(true)
  }

  async function saveAndEnd() {
    if (await save()) await stop()
  }

  async function finishEdit() {
    if (!editing) return
    const body = editing.kind === 'rename' ? { cmd: 'rename', step: editing.step, name: editing.value } : { cmd: 'group', step: editing.step, group: editing.value }
    const result = await command(editing.kind, body)
    if (result.ok && mounted.current) closeEdit()
  }

  function closeEdit() {
    setEditing(null)
    // the focus goes back to the button that opened the field
    window.setTimeout(() => editButton.current?.focus(), 0)
  }

  const name = state?.name ?? ''
  const crumbs: Crumb[] = [...sessionCrumbs(session), { label: 'Scenarios', to: paths.scenarios(id) }]
  if (state) crumbs.push({ label: name, to: state.newScenario && state.savedAt === undefined ? undefined : paths.scenario(id, state.key) })
  crumbs.push({ label: 'Recording' })

  const shell = (body: ReactNode) => (
    <>
      <TopBar crumbs={crumbs} />
      <Page title="Recording" meta={state ? name : undefined}>
        {body}
      </Page>
    </>
  )

  if (missing) {
    return shell(
      <PageState.Empty
        title="No recording."
        action={
          <Link className="btn btn--plain" to={paths.scenarios(id)}>
            Open the scenarios
          </Link>
        }
      />,
    )
  }
  if (state === null) {
    return shell(
      <>
        {closed || offline ? <StreamSign offline={offline} /> : null}
        <PageState.Loading />
      </>,
    )
  }

  if (ended || state.phase === 'ended' || !state.inProgress) {
    const result = state.result ?? null
    const log = state.log ?? null
    return shell(
      <div className="recend">
        <p className="runline" role="status" aria-live="polite">
          The recording ended.
        </p>
        {result?.forced ? <p className="tint-warn runsign">The application was stopped with force.</p> : null}
        {result?.error ? (
          <p className="alert alert--fail" role="alert">
            <Icon name="alert" />
            <span>{result.error}</span>
          </p>
        ) : null}
        {state.unsaved ? <p className="tint-warn runsign">The changes after the last save are lost.</p> : null}
        {log && log.length > 0 ? <pre className="longtext scroll">{log.join('\n')}</pre> : null}
        {state.savedAt !== undefined ? (
          <Link className="btn btn--plain" to={paths.scenario(id, state.key)}>
            Open scenario
          </Link>
        ) : null}
      </div>,
    )
  }

  const sign = closed || offline ? <StreamSign offline={offline} /> : null
  const statusLine = (
    <p className="recstatus" role="status" aria-live="polite">
      {state.status?.text ?? ''}
    </p>
  )

  if (stopSent || state.phase === 'stopping' || state.stopRequested) {
    return shell(
      <>
        <p className="runline" role="status" aria-live="polite">
          Stopping…
        </p>
        {sign}
      </>,
    )
  }

  const endButton = asking ? null : (
    <button
      type="button"
      className="btn btn--plain"
      onClick={() => {
        setAlert(null)
        setAsking(true)
      }}
    >
      End recording
    </button>
  )
  const endQuestion = !asking ? null : state.unsaved ? (
    <AskUnsaved busy={saving} onSaveAndEnd={() => void saveAndEnd()} onEnd={() => void stop()} onCancel={() => setAsking(false)} />
  ) : (
    <Ask
      question="End the recording and stop the application?"
      confirm="End recording"
      cancel="Cancel"
      onConfirm={() => void stop()}
      onCancel={() => setAsking(false)}
    />
  )
  const alertLine = alert ? (
    <p className="alert alert--fail recalert" role="alert">
      <Icon name="alert" />
      <span>{alert}</span>
    </p>
  ) : null

  if (state.phase === 'starting') {
    return shell(
      <>
        <div className="recbar">
          <p className="runline recbar__starting">The application starts…</p>
          <span className="grow" />
          {endButton}
        </div>
        {endQuestion}
        {statusLine}
        {sign}
        {alertLine}
      </>,
    )
  }

  const steps = state.steps
  const index = steps.findIndex((s) => s.id === selected)
  const step = index >= 0 ? steps[index] : null
  const picking = state.picking
  const waitOn = picking === 'waitFor' || picking === 'waitForForm'

  return shell(
    <>
      <div className="recbar">
        <div className="recbar__group">
          <span className="recstate">
            <span className={state.recording ? 'recstate__dot recstate__dot--on' : 'recstate__dot'} aria-hidden="true" />
            <span>{state.recording ? 'Recording' : 'Paused'}</span>
          </span>
          <button
            type="button"
            className="btn btn--plain"
            disabled={waitOn}
            onClick={() => void command('toggle', { cmd: state.recording ? 'pause' : 'record' })}
          >
            {state.recording ? 'Pause' : 'Record'}
          </button>
          <button type="button" className="btn btn--plain" aria-pressed={picking === 'pick'} onClick={() => void command('pick', { cmd: 'pick', on: picking !== 'pick' })}>
            Pick
          </button>
          <button type="button" className="btn btn--plain" aria-pressed={waitOn} onClick={() => void command('waitFor', { cmd: 'waitFor', on: !waitOn })}>
            Wait for…
          </button>
        </div>
        <div className="recbar__group recbar__group--end">
          {state.unsaved && saved === null ? <span className="mark">Not saved</span> : null}
          {saved ? (
            <span className="saved" role="status">
              <Icon name="check" />
              {`Saved. ${plural(saved.steps, 'step')}, ${plural(saved.snapshots, 'golden')}.`}
            </span>
          ) : null}
          <button type="button" className="btn btn--primary" disabled={saving} onClick={() => void save()}>
            {saving ? 'Saving…' : 'Save'}
          </button>
          {endButton}
        </div>
      </div>
      {endQuestion}
      {statusLine}
      {!state.responds ? (
        <p className="alert" role="alert">
          <Icon name="alert" />
          <span>The application does not answer. A command acts when it answers again.</span>
        </p>
      ) : null}
      {state.skippedLines ? (
        <p className="alert" role="alert">
          <Icon name="alert" />
          <span>{`The server skipped ${plural(state.skippedLines, 'event')} of the application: each was longer than 8 MB. The page can show an old state.`}</span>
        </p>
      ) : null}
      {sign}
      {alertLine}
      {picking === 'pick' ? <p className="rechint mono">{state.hover?.text ?? <span className="rechint__plain">Move the mouse over a component of the application.</span>}</p> : null}
      {picking === 'waitFor' ? <p className="rechint">Click a named component of the application. ESC in the application cancels.</p> : null}
      {picking === 'waitForForm' && state.picked ? (
        <RecordWaitForm
          key={JSON.stringify(state.picked.locator)}
          picked={state.picked}
          busy={waitBusy}
          problem={waitProblem}
          onAdd={(body) => void addWaitFor(body)}
          onCancel={() => {
            setWaitProblem(null)
            void command('waitFor', { cmd: 'waitFor', on: false })
          }}
        />
      ) : null}

      <div className="recmain">
        <section className="recmain__steps" aria-labelledby="record-steps">
          <h2 className="rechead" id="record-steps" ref={stepsHead} tabIndex={-1}>
            Steps · {steps.length}
          </h2>
          {steps.length === 0 ? (
            <p className="hint">No step yet. Click Record, then use the application.</p>
          ) : (
            <RecordStepList ref={listRef} steps={steps} selected={selected} onSelect={select} />
          )}
          {step ? (
            editing && editing.step === step.id ? (
              <StepField editing={editing} onChange={(value) => setEditing({ ...editing, value })} onDone={() => void finishEdit()} onCancel={closeEdit} />
            ) : (
              <div className="recstep" role="group" aria-label={`Step ${step.id}`}>
                <button
                  type="button"
                  className="btn btn--plain"
                  onClick={(e) => {
                    editButton.current = e.currentTarget
                    setEditing({ kind: 'rename', step: step.id, value: step.name })
                  }}
                >
                  Rename
                </button>
                <button
                  type="button"
                  className="btn btn--plain"
                  onClick={(e) => {
                    editButton.current = e.currentTarget
                    setEditing({ kind: 'group', step: step.id, value: step.group ?? '' })
                  }}
                >
                  Group…
                </button>
                <button type="button" className="btn btn--plain" disabled={index === 0} onClick={() => void stepCommand({ cmd: 'move', step: step.id, delta: -1 })}>
                  Up
                </button>
                <button
                  type="button"
                  className="btn btn--plain"
                  disabled={index === steps.length - 1}
                  onClick={() => void stepCommand({ cmd: 'move', step: step.id, delta: 1 })}
                >
                  Down
                </button>
                <button type="button" className="btn btn--plain" onClick={() => void stepCommand({ cmd: 'delete', step: step.id })}>
                  Delete
                </button>
              </div>
            )
          ) : null}
        </section>
        {step ? (
          <section className="recmain__changes" aria-labelledby="record-changes">
            <h2 className="rechead" id="record-changes">
              Changes of {step.id}
            </h2>
            {preview?.step === step.id && preview.error ? (
              <p className="field__error">{preview.error}</p>
            ) : preview?.step === step.id && preview.lines ? (
              preview.lines.length > 0 ? (
                <pre className="longtext scroll">{preview.lines.join('\n')}</pre>
              ) : (
                <p className="hint">No change.</p>
              )
            ) : (
              <div className="loading" role="status" aria-busy="true" aria-label="Loading changes">
                <div className="sk sk--w64" />
                <div className="sk sk--w46" />
              </div>
            )}
          </section>
        ) : null}
      </div>
    </>,
  )
}

/** The sign of an old state: no answer of the server, or a stream that the browser closed for good. */
function StreamSign({ offline }: { offline: boolean }) {
  return (
    <p className="tint-warn runsign" role="alert">
      {offline
        ? 'No connection to the server. The state on this page is old.'
        : 'The live state is not available. The state on this page is old. Reload this page to look again.'}
    </p>
  )
}
