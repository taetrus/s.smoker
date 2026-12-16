import { type FormEvent, type KeyboardEvent, type ReactNode, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { Ask } from '../components/Ask.tsx'
import { Diffs } from '../components/Diffs.tsx'
import { Icon } from '../components/Icon.tsx'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { RecordWaitForm } from '../components/RecordWaitForm.tsx'
import { RecordStepList } from '../components/RecordStepList.tsx'
import { RunThisScenario } from '../components/ScenarioActions.tsx'
import { StatusMark, type StatusValue, AlertMark } from '../components/StatusMark.tsx'
import { paths } from '../lib/paths.ts'
import { plural } from '../lib/text.ts'
import { type Editing, useRecording } from '../lib/useRecording.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { RecordState, SaveAnswer } from '../types.ts'
import { WaitingLine } from '../components/WaitingLine.tsx'
import { useSession } from './SessionLayout.tsx'

/** The question of `End recording` when changes are not saved: three buttons, so not `Ask`. The focus goes to `Cancel`. */
function AskUnsaved({ busy, inApp, onSaveAndEnd, onEnd, onCancel }: { busy: boolean; inApp: boolean; onSaveAndEnd: () => void; onEnd: () => void; onCancel: () => void }) {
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
      {inApp ? <p className="ask__extra">The application stays open.</p> : null}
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

/** `Rename` or `Group`: one field in place with `OK` and `Cancel`, a row of the steps panel over its full width. */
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
      <button type="submit" className="btn btn--small btn--primary">
        OK
      </button>
      <button type="button" className="btn btn--small btn--plain" onClick={onCancel}>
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

/** The sign of an old state: no answer of the server, or a stream that the browser closed for good. */
function StreamSign({ offline }: { offline: boolean }) {
  return (
    <p className="arow arow--warn" role="alert">
      <AlertMark kind="warn" />
      <span className="arow__text">
        {offline
          ? 'No connection to the server. The state on this page is old.'
          : 'The live state is not available. The state on this page is old. Reload this page to look again.'}
      </span>
    </p>
  )
}

/** An alert row above the steps: a mark and a seam (spec section 5.5). */
function AlertRow({ kind, role, children }: { kind: 'warn' | 'fail'; role?: 'alert'; children: ReactNode }) {
  return (
    <p className={`arow arow--${kind}`} role={role}>
      <AlertMark kind={kind} />
      <span className="arow__text">{children}</span>
    </p>
  )
}

type Message = { kind: 'saved' | 'error' | 'agent'; text: string; mode?: RecordState['picking'] }

/**
 * The save text of the recorder (`saved <draft file> (<n> steps, <m> snapshots); …`, `Recorder.save`). It names the draft files
 * and can come on the stream after the save answer, so the message line does not show it: `Saved. …` of the answer says the counts.
 */
const SAVE_TEXT = /^saved /

/**
 * Texts of the agent that the page shows already (WP-16 browser pass D-5): `recording` and `paused` are the phase of the state
 * line, and the select mode of `Wait for…` has its hint in the side panel.
 */
const SHOWN_ELSEWHERE = /^(recording|paused|Wait for: click a named component.*)$/

/**
 * The message line (spec section 11): the newest of the save answer, the error of a request and the text of the agent.
 * A new message replaces the old one. `Saved.` goes at the first change after the save, an error when the next request starts
 * (the rules of WP-13). A text of the agent that came in a mode (`Wait for: …`) goes when the mode ends (WP-13 audit).
 * The save text of the agent does not show (`SAVE_TEXT`), nor a text that the page shows already (`SHOWN_ELSEWHERE`).
 */
function useMessage(state: RecordState | null, saved: SaveAnswer | null, alert: string | null): Message | null {
  const [message, setMessage] = useState<Message | null>(null)
  const statusN = state?.status?.n
  const statusText = state?.status?.text ?? ''
  const picking = state?.picking ?? 'off'
  const lastN = useRef<number | undefined>(undefined)
  useEffect(() => {
    if (statusN === undefined || statusN === lastN.current) return
    lastN.current = statusN
    if (statusText !== '' && !SAVE_TEXT.test(statusText) && !SHOWN_ELSEWHERE.test(statusText)) setMessage({ kind: 'agent', text: statusText, mode: picking })
  }, [statusN, statusText, picking])
  useEffect(() => {
    setMessage((m) => (m?.kind === 'agent' && m.mode !== 'off' && m.mode !== picking ? null : m))
  }, [picking])
  useEffect(() => {
    if (saved) setMessage({ kind: 'saved', text: `Saved. ${plural(saved.steps, 'step')}, ${plural(saved.snapshots, 'golden')}.` })
    else setMessage((m) => (m?.kind === 'saved' ? null : m))
  }, [saved])
  useEffect(() => {
    if (alert) setMessage({ kind: 'error', text: alert })
    else setMessage((m) => (m?.kind === 'error' ? null : m))
  }, [alert])
  return message
}

const focusLost = () => {
  const active = document.activeElement
  return active === null || active === document.body || !active.isConnected
}

type View = 'missing' | 'loading' | 'ended' | 'stopping' | 'starting' | 'ready'
const PHASES: Record<'ended' | 'stopping' | 'starting', { text: string; mark: StatusValue }> = {
  starting: { text: 'The application starts…', mark: 'WAITING' },
  stopping: { text: 'Stopping…', mark: 'WAITING' },
  ended: { text: 'Ended', mark: 'STOPPED' },
}

/**
 * The page of a recording (spec section 11): the state line, the panel `Steps` with the message line as its last row, and the
 * side panel (`Preview`, `Pick` or `Wait for…`). The state, the stream and the requests are those of WP-13 (`useRecording`).
 */
export function RecordPage() {
  const session = useSession()
  const id = session.summary.id
  const {
    state, missing, ended, closed, offline, selected, select, preview, alert, setAlert, editing, setEditing, asking, setAsking,
    saving, saved, stopSent, waitBusy, waitProblem, setWaitProblem, editButton, listRef, stepsHead,
    command, stepCommand, addWaitFor, save, stop, saveAndEnd, finishEdit, closeEdit,
  } = useRecording(id)
  useTitle('Recording')
  const message = useMessage(state, saved, alert)

  const saveButton = useRef<HTMLButtonElement>(null)
  const endButton = useRef<HTMLButtonElement>(null)
  const waitForButton = useRef<HTMLButtonElement>(null)

  // The focus after a control or a form went (spec section 11): back to the control that opened it, or to the selected step
  // row (the list box) or the heading of the steps when that control is gone. It waits while the control is not available
  // (`Saving…`) and while the end question is open (`afterAsk`). It gives up when the user put the focus on another element, and
  // when the focus never left the opener and the target is available again (so a later loss does not pull the focus to it).
  const focusBack = useRef<{ target: () => HTMLElement | null; from: Element | null; afterAsk: boolean } | null>(null)
  function giveFocusBack(target: () => HTMLElement | null, afterAsk = false) {
    focusBack.current = { target, from: document.activeElement, afterAsk }
  }
  useEffect(() => {
    const back = focusBack.current
    if (back === null || (back.afterAsk && asking)) return
    if (!focusLost()) {
      const target = back.target()
      if (document.activeElement !== back.from || (target !== null && (target as HTMLButtonElement).disabled !== true)) focusBack.current = null
      return
    }
    const element = back.target() ?? listRef.current ?? stepsHead.current
    if (element === null || (element as HTMLButtonElement).disabled === true) return
    focusBack.current = null
    element.focus()
  })

  // The form of `Wait for…` closes when the state leaves the mode (after `Add step`, `Cancel`, or ESC in the application).
  const picking = state?.picking ?? 'off'
  const pickingBefore = useRef(picking)
  useEffect(() => {
    const was = pickingBefore.current
    pickingBefore.current = picking
    if (was === 'waitForForm' && picking !== 'waitForForm' && focusLost()) waitForButton.current?.focus()
  }, [picking])

  const view: View = missing
    ? 'missing'
    : state === null
      ? 'loading'
      : ended || state.phase === 'ended' || state.phase === 'failed' || !state.inProgress
        ? 'ended'
        : stopSent || state.phase === 'stopping' || state.stopRequested
          ? 'stopping'
          : state.phase === 'starting' || state.phase === 'resetting'
            ? 'starting'
            : 'ready'

  const sign = closed || offline ? <StreamSign offline={offline} /> : null
  const heading = (
    <h1 className="stateline__title">
      <span className="stateline__label">Recording</span>
    </h1>
  )

  if (view === 'missing' || view === 'loading' || state === null) {
    return (
      <div className="rec">
        <div className="stateline" data-testid="stateline">
          {heading}
        </div>
        <div className="rec__state">
          {view === 'missing' ? (
            <PageState.Empty
              title="No recording."
              action={
                <Link className="btn btn--plain" to={paths.scenarios(id)}>
                  Open the scenarios
                </Link>
              }
            />
          ) : (
            <>
              {sign}
              <PageState.Loading />
            </>
          )}
        </div>
      </div>
    )
  }

  const steps = state.steps
  const index = steps.findIndex((s) => s.id === selected)
  const step = index >= 0 ? steps[index] : null
  const waitOn = picking === 'waitFor' || picking === 'waitForForm'
  const live = view === 'ready' || view === 'starting'
  // changes that are not in the session: a save of this page counts until a change after it (`useRecording`, N-2)
  const unsaved = state.unsaved && saved === null

  async function endWith(request: () => Promise<void>) {
    giveFocusBack(() => endButton.current, true)
    await request()
  }
  function cancelEnd() {
    giveFocusBack(() => endButton.current)
    setAsking(false)
  }

  // the state line: the title of the page (`Recording` and the scenario name, the way up to the scenario after the first save),
  // the phase, saved or not, Save, End (WP-16 Windows check N-1: the title is visible)
  const phase =
    view === 'ready'
      ? { text: state.recording ? 'Records each action' : 'Paused', mark: (state.recording ? 'RUNNING' : 'WAITING') as StatusValue }
      : view === 'starting' && state.phase === 'resetting'
        ? { text: 'The application resets…', mark: 'WAITING' as StatusValue }
        : PHASES[view]
  // `Record` or `Pause` is with the state that it changes, apart from the tools of the steps. The recorder starts paused, so
  // `Record` is the next step of the user: it is the primary button while no question, field, form or unsaved change has that place.
  const toggle =
    view === 'ready' ? (
      <button
        type="button"
        className={!state.recording && !unsaved && !asking && !editing && !waitOn ? 'btn btn--primary' : 'btn'}
        disabled={waitOn}
        onClick={() => void command('toggle', { cmd: state.recording ? 'pause' : 'record' })}
      >
        {state.recording ? 'Pause' : 'Record'}
      </button>
    ) : null
  // A recording in the running application (spec 10.3): the application of this session lives, and the recording goes in it.
  const inApp = session.record.running === true
  const linked = !state.newScenario || state.savedAt !== undefined
  const stateLine = (
    <div className="stateline" data-testid="stateline">
      <h1 className="stateline__title">
        <span className="stateline__label">Recording</span>{' '}
        {linked ? (
          <Link className="link mono stateline__name" to={paths.scenario(id, state.key)}>
            {state.name}
          </Link>
        ) : (
          <span className="mono stateline__name">{state.name}</span>
        )}
      </h1>
      <span className="stateline__state">
        <StatusMark value={phase.mark} />
        <span className="stateline__phase" aria-live="polite">
          {phase.text}
        </span>
        {toggle}
        {inApp ? <span className="stateline__app">In the running application</span> : null}
      </span>
      {view === 'ready' ? (
        unsaved ? (
          <span className="tag tag--warn">Not saved</span>
        ) : saved !== null || state.savedAt !== undefined || !state.newScenario ? (
          // beside Save, so a save shows where the user clicked; the message line has the counts (N-2)
          <span className="tag">Saved</span>
        ) : null
      ) : null}
      <span className="spacer" />
      {view === 'ready' && unsaved ? (
        <span className="writes" id="record-writes">
          Writes the scenario file and the golden file. You can take it back.
        </span>
      ) : null}
      {/* one primary on the screen (spec section 5.5): an open question, field or `Wait for…` form has it, else Save with changes */}
      {view === 'ready' ? (
        <button
          type="button"
          ref={saveButton}
          className={unsaved && !asking && !editing && picking !== 'waitForForm' ? 'btn btn--primary' : 'btn'}
          aria-describedby={unsaved ? 'record-writes' : undefined}
          disabled={saving}
          onClick={() => {
            giveFocusBack(() => saveButton.current)
            void save()
          }}
        >
          {saving ? 'Saving…' : 'Save'}
        </button>
      ) : null}
      {live && !asking ? (
        <button
          type="button"
          ref={endButton}
          className="btn stateline__end"
          onClick={() => {
            setAlert(null)
            setAsking(true)
          }}
        >
          End recording
        </button>
      ) : null}
    </div>
  )

  const endQuestion =
    !live || !asking ? null : (
      <div className="rec__ask">
        {unsaved ? (
          <AskUnsaved busy={saving} inApp={inApp} onSaveAndEnd={() => void endWith(saveAndEnd)} onEnd={() => void endWith(stop)} onCancel={cancelEnd} />
        ) : (
          <Ask
            question={inApp ? 'End the recording?' : 'End the recording and stop the application?'}
            confirm="End recording"
            cancel="Cancel"
            onConfirm={() => void endWith(stop)}
            onCancel={cancelEnd}
          >
            {inApp ? <p className="ask__extra">The application stays open.</p> : null}
          </Ask>
        )}
      </div>
    )

  const modeActions =
    view === 'ready' ? (
      <>
        <button type="button" className="btn btn--small btn--plain" aria-pressed={picking === 'pick'} onClick={() => void command('pick', { cmd: 'pick', on: picking !== 'pick' })}>
          Pick
        </button>
        <button
          type="button"
          ref={waitForButton}
          className="btn btn--small btn--plain"
          aria-pressed={waitOn}
          onClick={() => void command('waitFor', { cmd: 'waitFor', on: !waitOn })}
        >
          Wait for…
        </button>
      </>
    ) : null
  const stepActions =
    view === 'ready' && step ? (
      // one group, so a narrow window wraps the step buttons together (WP-16 browser pass D-7)
      <span className="rec__tools">
        <span className="rec__gap" aria-hidden="true" />
        <button
          type="button"
          className="btn btn--small btn--plain"
          aria-pressed={editing?.kind === 'rename'}
          onClick={(e) => {
            editButton.current = e.currentTarget
            setEditing({ kind: 'rename', step: step.id, value: step.name })
          }}
        >
          Rename
        </button>
        <button
          type="button"
          className="btn btn--small btn--plain"
          aria-pressed={editing?.kind === 'group'}
          onClick={(e) => {
            editButton.current = e.currentTarget
            setEditing({ kind: 'group', step: step.id, value: step.group ?? '' })
          }}
        >
          Group
        </button>
        <button
          type="button"
          className="btn btn--small btn--plain btn--icon"
          aria-label="Move up"
          disabled={index === 0}
          onClick={() => void stepCommand({ cmd: 'move', step: step.id, delta: -1 })}
        >
          <Icon name="up" />
        </button>
        <button
          type="button"
          className="btn btn--small btn--plain btn--icon"
          aria-label="Move down"
          disabled={index === steps.length - 1}
          onClick={() => void stepCommand({ cmd: 'move', step: step.id, delta: 1 })}
        >
          <Icon name="down" />
        </button>
        <button type="button" className="btn btn--small btn--plain" onClick={() => void stepCommand({ cmd: 'delete', step: step.id })}>
          Delete
        </button>
      </span>
    ) : null

  const result = state.result ?? null
  const alerts =
    view === 'ended' ? (
      <>
        {result?.forced ? <AlertRow kind="warn">The application was stopped with force.</AlertRow> : null}
        {result?.error ? (
          <AlertRow kind="fail" role="alert">
            {result.error}
          </AlertRow>
        ) : null}
        {unsaved ? <AlertRow kind="warn">The changes after the last save are lost.</AlertRow> : null}
      </>
    ) : (
      <>
        {view === 'ready' && !state.responds ? (
          <AlertRow kind="warn" role="alert">
            The application does not answer. A command acts when it answers again.
          </AlertRow>
        ) : null}
        {view === 'ready' && state.skippedLines ? (
          <AlertRow kind="warn" role="alert">
            {`The server skipped ${plural(state.skippedLines, 'event')} of the application: each was longer than 8 MB. The page can show an old state.`}
          </AlertRow>
        ) : null}
        {sign}
      </>
    )

  // the message line: the last row of the steps panel; it keeps its height when it is empty
  const messageLine =
    view === 'ended' ? (
      <p className="msg" data-testid="message" role="status" aria-live="polite">
        The recording ended.
      </p>
    ) : (
      <p className={message ? `msg msg--${message.kind}` : 'msg'} data-testid="message" role="status" aria-live="polite">
        {message?.kind === 'saved' ? <Icon name="check" /> : message?.kind === 'error' ? <Icon name="alert" /> : null}
        {message?.text}
      </p>
    )

  const stepsPanel = (
    <Panel
      label="Steps"
      count={view === 'starting' ? undefined : steps.length}
      headingRef={stepsHead}
      className="recsteps"
      actions={
        modeActions || stepActions ? (
          <>
            {modeActions}
            {stepActions}
          </>
        ) : undefined
      }
      foot={messageLine}
    >
      {alerts}
      {view === 'ready' && step && editing && editing.step === step.id ? (
        <StepField editing={editing} onChange={(value) => setEditing({ ...editing, value })} onDone={() => void finishEdit()} onCancel={closeEdit} />
      ) : null}
      {view === 'starting' ? null : steps.length === 0 ? (
        view === 'ready' ? (
          <p className="hint pempty">
            {state.recording ? 'No step yet. Use the application: each action becomes a step.' : 'No step yet. Nothing is recorded until you click Record.'}
          </p>
        ) : null
      ) : (
        <RecordStepList ref={listRef} steps={steps} selected={selected} onSelect={select} />
      )}
    </Panel>
  )

  // the side panel: one of three contents with its name in the head; the result of an ended recording
  let sideLabel = 'Preview'
  let side: ReactNode = null
  if (view === 'ended') {
    sideLabel = 'Result'
    const log = state.log ?? null
    side = (
      <>
        {log && log.length > 0 ? <pre className="longtext recside__text">{log.join('\n')}</pre> : null}
        {state.savedAt !== undefined ? (
          <p className="recside__text">
            <Link className="btn btn--plain" to={paths.scenario(id, state.key)}>
              Open scenario
            </Link>
            {/* F-38 (spec 8.3): the try-out loop is Save, End recording, Run this scenario. A secondary button. */}
            <RunThisScenario scenarioKey={state.key} />
          </p>
        ) : null}
      </>
    )
  } else if (view === 'ready' && picking === 'pick') {
    sideLabel = 'Pick'
    side = <p className="mono recside__text">{state.hover?.text ?? <span className="recside__plain">Move the mouse over a component of the application.</span>}</p>
  } else if (view === 'ready' && waitOn) {
    sideLabel = 'Wait for…'
    side =
      picking === 'waitForForm' && state.picked ? (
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
      ) : picking === 'waitFor' ? (
        <p className="hint recside__text">Click a named component of the application. ESC in the application cancels.</p>
      ) : null
  } else if (view === 'ready' && step) {
    sideLabel = `Preview · ${step.id}`
    side =
      preview?.step === step.id && preview.error ? (
        <p className="field__error recside__text">{preview.error}</p>
      ) : preview?.step === step.id && preview.lines ? (
        preview.lines.length > 0 ? (
          // the differences of the run workbench, both lines neutral: a recording has no failure (spec section 11)
          <div className="recside__text">
            <Diffs lines={preview.lines} first="Before" second="After" neutral />
          </div>
        ) : (
          <p className="hint recside__text">No change.</p>
        )
      ) : (
        <div className="loading recside__text" role="status" aria-busy="true" aria-label="Loading changes">
          <div className="sk sk--w64" />
          <div className="sk sk--w46" />
        </div>
      )
  }

  if (view === 'ready' && side === null && sideLabel === 'Preview') {
    side = <p className="hint recside__text">The changes of a step show here.</p>
  }

  return (
    <div className="rec">
      {stateLine}
      <WaitingLine waiting={session.run.waiting} />
      {endQuestion}
      <div className="rec__body">
        {stepsPanel}
        <Panel label={sideLabel} className="recside">
          {side}
        </Panel>
      </div>
    </div>
  )
}
