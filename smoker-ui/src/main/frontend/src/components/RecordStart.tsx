import { type FormEvent, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { ApiFailure, startRecord } from '../api.ts'
import { paths } from '../lib/paths.ts'
import { withoutPrefix } from '../lib/text.ts'
import { useBuildToSend } from '../lib/buildChoice.ts'
import { useSession } from '../pages/SessionLayout.tsx'
import type { Builds, RecordPart } from '../types.ts'
import { Ask } from './Ask.tsx'
import { BuildSelect } from './BuildSelect.tsx'
import { Field } from './Field.tsx'
import { applicationReason, InApplication } from './RunControl.tsx'

const NO_BUILDS: Builds = { token: false, list: [] }
/**
 * The button that starts a recording says what the user sees next: the application starts, or the running application is
 * used. The recorder starts paused (WP-13), so the label does not say that the recording starts: `Record` of the record page does that.
 */
const startLabel = (inApp: boolean) => (inApp ? 'Use running application' : 'Start application')
const PAUSED_HINT = 'Nothing is recorded until you click Record.'
const NAME_RULE = '1 to 64 letters, digits, - and _'

const REASONS: Record<Exclude<NonNullable<RecordPart['reason']>, 'application'>, string> = {
  active: 'A recording is in progress.',
  activeRun: 'A run is in progress.',
  machine: 'This machine is in use.',
  invalid: 'The session files are not valid.',
  noAgent: 'The server does not know the agent jar. Start ui with --agent <path of smoker-agent.jar>.',
}

/** Starts the recording and goes to the record page. A second request while one is open does nothing. */
function useStart(id: string, builds: Builds, inApp: boolean, body: () => { scenario: string } | { newScenario: string }) {
  const navigate = useNavigate()
  const busy = useRef(false)
  // A recording in the running application has the build of that application: it sends none (spec 9.1).
  const chosen = useBuildToSend(id, builds)
  const build = inApp ? undefined : chosen
  const [working, setWorking] = useState(false)
  const [failure, setFailure] = useState<ApiFailure | Error | null>(null)
  async function start() {
    if (busy.current) return
    busy.current = true
    setWorking(true)
    setFailure(null)
    try {
      await startRecord(id, build === undefined ? body() : { ...body(), build })
      await navigate(paths.record(id))
    } catch (error) {
      setFailure(error instanceof Error ? error : new Error('The recording did not start.'))
    } finally {
      busy.current = false
      setWorking(false)
    }
  }
  return { start, working, failure }
}

/** The text of the reason that a recording cannot start, or nothing when it can. */
function Reason({ record }: { record: RecordPart }) {
  const app = useSession().app
  // The line of the recording in progress says it already.
  if (record.activeRecord) return null
  const text = record.reason === 'application' ? applicationReason(app) : REASONS[record.reason ?? 'invalid']
  return <p className="hint recordstart__reason">{text}</p>
}

/** `Record a scenario`: a button, then in place a field `Name`. The server checks the name; its error shows at the field. */
export function RecordNew({ id, record }: { id: string; record: RecordPart }) {
  const session = useSession()
  const builds = session.builds ?? NO_BUILDS
  const [asking, setAsking] = useState(false)
  const [name, setName] = useState('')
  const { start, working, failure } = useStart(id, builds, record.running === true, () => ({ newScenario: name.trim() }))
  const input = useRef<HTMLInputElement>(null)
  const onName = failure instanceof ApiFailure && failure.field === 'newScenario'
  // After a failed request the buttons were disabled and the focus is lost: it goes back to the field.
  useEffect(() => {
    if (onName) input.current?.focus()
  }, [failure, onName])
  if (!record.canRecord) return <Reason record={record} />
  if (!asking) {
    return (
      <div className="recordstart">
        <button type="button" className="btn btn--small" onClick={() => setAsking(true)}>
          Record a scenario
        </button>
      </div>
    )
  }
  function submit(event: FormEvent) {
    event.preventDefault()
    void start()
  }
  return (
    <form className="ask recordstart__form" onSubmit={submit} onKeyDown={(e) => e.key === 'Escape' && !working && setAsking(false)}>
      <Field id="record-name" label="Name" hint={NAME_RULE} error={onName ? withoutPrefix(failure.message) : undefined}>
        {(props) => (
          <input {...props} ref={input} type="text" value={name} autoFocus autoComplete="off" onChange={(e) => setName(e.target.value)} />
        )}
      </Field>
      {record.running ? <InApplication app={session.app} /> : <BuildSelect id={id} builds={builds} />}
      {failure && !onName ? (
        <p className="field__error" role="alert">
          {withoutPrefix(failure.message)}
        </p>
      ) : null}
      <p className="ask__extra" id="record-start-hint">
        {PAUSED_HINT}
      </p>
      <div className="ask__buttons">
        <button type="submit" className="btn btn--primary" aria-describedby="record-start-hint" disabled={working}>
          {startLabel(record.running === true)}
        </button>
        <button type="button" className="btn btn--plain" disabled={working} onClick={() => setAsking(false)}>
          Cancel
        </button>
      </div>
    </form>
  )
}

/** `Record more steps`: a button, then in place the question with what the user must do first. */
export function RecordMore({ id, scenarioKey, record }: { id: string; scenarioKey: string; record: RecordPart }) {
  const session = useSession()
  const builds = session.builds ?? NO_BUILDS
  const [asking, setAsking] = useState(false)
  const moreButton = useRef<HTMLButtonElement>(null)
  const { start, working, failure } = useStart(id, builds, record.running === true, () => ({ scenario: scenarioKey }))
  if (!record.canRecord) return <Reason record={record} />
  if (!asking) {
    return (
      <div className="recordstart">
        <button type="button" className="btn btn--small" ref={moreButton} onClick={() => setAsking(true)}>
          Record more steps
        </button>
      </div>
    )
  }
  return (
    <Ask
      question={`${record.running ? 'The recording uses the running application.' : 'The application starts.'} The new steps go to the end of this scenario. Bring the application to the state after the last step before you click Record.`}
      label="Record more steps"
      confirm={startLabel(record.running === true)}
      cancel="Cancel"
      busy={working}
      error={failure ? withoutPrefix(failure.message) : undefined}
      onConfirm={() => void start()}
      onCancel={() => setAsking(false)}
      opener={moreButton}
    >
      {record.running ? <InApplication app={session.app} /> : <BuildSelect id={id} builds={builds} />}
    </Ask>
  )
}
