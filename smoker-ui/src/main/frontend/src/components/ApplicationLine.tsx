import { Fragment, useEffect, useId, useRef, useState, type ReactNode } from 'react'
import { Link, useRevalidator } from 'react-router'
import { closeApp, disconnectApp, restartApp, startApp } from '../api.ts'
import { useBuildToSend } from '../lib/buildChoice.ts'
import { paths } from '../lib/paths.ts'
import { withoutPrefix } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import type { AppState, Builds, SessionDetail } from '../types.ts'
import { Ask } from './Ask.tsx'
import { AlertMark, StatusMark, type StatusValue } from './StatusMark.tsx'
import { ConnectPanel } from './ConnectPanel.tsx'
import { REASON_TEXTS } from './RunControl.tsx'

const NO_BUILDS: Builds = { token: false, list: [] }
const messageOf = (error: unknown, fallback: string) => (error instanceof Error ? withoutPrefix(error.message) : fallback)

type Question = 'close' | 'disconnect' | 'restart'

/** The button that opens each question (the key of its ref). */
const OPENER: Record<Question, string> = { close: 'Close', disconnect: 'Disconnect', restart: 'Restart' }

const BUSY_TEXT: Record<NonNullable<AppState['busy']>, string> = {
  start: 'Starting…',
  connect: 'Connecting…',
  close: 'Closing…',
  disconnect: 'Disconnecting…',
  restart: 'Restarting…',
}

/** The clock of a time of today (`13:02`); a time of another day keeps its date. A time that is not a date gives nothing. */
function clock(since?: string): string {
  const ms = since ? Date.parse(since) : NaN
  return Number.isNaN(ms) ? '' : formatTime(ms, Date.now()).replace(/^today /, '')
}

/** Why the buttons are off: the job that holds the machine (a run, a recording, or a job of a pipeline). */
function jobReason(run: SessionDetail['run']): string | undefined {
  if (run.reason === 'active') return 'A run is in progress.'
  if (run.reason === 'activeRecord') return 'A recording is in progress.'
  if (run.reason === 'machine') return REASON_TEXTS.machine
  return undefined
}

const mono = (text: string | number) => <span className="mono">{text}</span>

/**
 * The words of the line without a kept application. A run or a recording then starts and stops its own application, so the
 * line names that application during the job, and never says that no application runs.
 */
function withoutApp(run: SessionDetail['run']): { mark: StatusValue; parts: ReactNode[] } {
  if (run.reason === 'active') return { mark: 'PASS', parts: ['Started by the run'] }
  if (run.reason === 'activeRecord') return { mark: 'PASS', parts: ['Started by the recording'] }
  return { mark: 'NONE', parts: ['Starts with each run and recording'] }
}

/** The words of the line for the state, as parts that the line joins with ` · `. */
function words(app: AppState, id: string, run: SessionDetail['run']): { mark: StatusValue; parts: ReactNode[] } {
  if (app.state === 'working') return { mark: 'RUNNING', parts: [app.busy ? BUSY_TEXT[app.busy] : 'Working…'] }
  if (app.state === 'none') return withoutApp(run)
  if (app.state === 'held') {
    // a process holds the lock and the record is gone (review M-2): no button, the user ends it or leaves it on the command line
    return { mark: 'NO_GOLDEN', parts: ['Held without a record', 'End that application, or run app disconnect --pid <pid> on the command line.'] }
  }
  const time = clock(app.since)
  const how = app.kind === 'connected' ? 'connected' : 'started here'
  const when = time ? `${how} ${time}` : how
  if (app.state === 'ended') return { mark: 'NONE', parts: ['Ended', when] }
  if (app.own === false || (app.own === undefined && app.session && app.session.id !== id)) {
    const who = app.session ? (
      <>
        {'for the session "'}
        <Link className="link" to={paths.session(app.session.id)}>
          {app.session.name}
        </Link>
        {'"'}
      </>
    ) : app.folder ? (
      <>
        {'for the session at '}
        {mono(app.folder)}
      </>
    ) : (
      'for another session'
    )
    return { mark: 'PASS', parts: [<>Running {who}</>] }
  }
  const parts: ReactNode[] = ['Running', when]
  if (app.kind === 'connected') {
    if (app.pid !== undefined) parts.push(<>pid {mono(app.pid)}</>)
    if (app.name) parts.push(mono(app.name))
  } else if (app.build) {
    parts.push(<>build {mono(app.build)}</>)
  }
  return { mark: 'PASS', parts }
}

/**
 * The line `Application` of a session (WP-15, spec 10.1): the state of the running application of the machine, and the secondary
 * buttons for it. It shows below the top bar on each page of a session. The buttons are off during a job. `Close`, `Disconnect`
 * and `Restart` ask first. The line of another session has a link and no button.
 */
export function ApplicationLine({ id, session }: { id: string; session: SessionDetail }) {
  const app = session.app
  const builds = session.builds ?? NO_BUILDS
  const build = useBuildToSend(id, builds)
  const { revalidate } = useRevalidator()
  const [asking, setAsking] = useState<Question | null>(null)
  const [connecting, setConnecting] = useState(false)
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<string | null>(null)
  const reasonId = useId()
  const buttons = useRef<Record<string, HTMLButtonElement | null>>({})
  const focusBack = useRef<string | null>(null)
  const lineRef = useRef<HTMLElement>(null)
  const pendingFocus = useRef(false)

  // After a question or the panel closes without a request, the button that opened it has the focus again.
  useEffect(() => {
    if (asking === null && !connecting && focusBack.current) {
      buttons.current[focusBack.current]?.focus()
      focusBack.current = null
    }
  }, [asking, connecting])
  // A request went through: when the new state removes the button that had the focus, the line takes it (review C-1).
  useEffect(() => {
    const line = lineRef.current
    if (!pendingFocus.current || !line) return
    if (!line.contains(document.activeElement)) {
      line.focus()
      pendingFocus.current = false
    }
  })
  // The user acts after the request (a click or a key): the wish for the focus ends, so a later change takes nothing (review M-10).
  useEffect(() => {
    const drop = () => {
      pendingFocus.current = false
    }
    document.addEventListener('pointerdown', drop, true)
    document.addEventListener('keydown', drop, true)
    return () => {
      document.removeEventListener('pointerdown', drop, true)
      document.removeEventListener('keydown', drop, true)
    }
  }, [])
  // A new state of the application ends a question and a panel that does not fit it.
  const gone = app?.state !== 'running' && app?.state !== 'ended'
  useEffect(() => {
    if (gone) setAsking(null)
    if (app?.state !== 'none') setConnecting(false)
  }, [gone, app?.state])

  if (!app) return null
  const reason = jobReason(session.run)
  const off = reason !== undefined || busy

  /** After a request the button that had the focus can be gone (state `working`): the focus goes to the line, not to the body. */
  function keepFocus() {
    pendingFocus.current = true
  }

  /** One request. The line shows the answer of the server (state `working`) when the session data has loaded again. */
  async function send(call: () => Promise<unknown>, fallback: string) {
    if (busy) return
    setBusy(true)
    setFailure(null)
    try {
      await call()
      setAsking(null)
      keepFocus()
      await revalidate()
    } catch (error) {
      setFailure(messageOf(error, fallback))
    } finally {
      setBusy(false)
    }
  }

  const ask = (q: Question) => {
    focusBack.current = OPENER[q]
    setFailure(null)
    setAsking(q)
  }
  const cancel = () => {
    setAsking(null)
    setFailure(null)
  }
  const button = (name: string, onClick: () => void, key = name) => (
    <button
      key={key}
      type="button"
      className="btn btn--small"
      ref={(el) => {
        buttons.current[key] = el
      }}
      disabled={off}
      aria-describedby={reason !== undefined ? reasonId : undefined}
      onClick={onClick}
    >
      {name}
    </button>
  )

  const { mark, parts } = app.available ? words(app, id, session.run) : { mark: 'NONE' as StatusValue, parts: ['Not available: the tool needs a JDK, not a JRE.'] }
  const mine = app.available && (app.state === 'none' || (app.state === 'running' && app.own !== false))
  let controls: ReactNode = null
  if (app.available && app.state === 'none') {
    controls = (
      <>
        {button('Start and keep running', () => void send(() => startApp(id, build), 'The application did not start.'))}
        {button('Connect…', () => {
          focusBack.current = 'Connect…'
          setConnecting(!connecting)
        }, 'Connect…')}
      </>
    )
  } else if (app.available && app.state === 'ended') {
    controls = button('Clean up', () => void send(() => closeApp(), 'The clean-up did not start.'))
  } else if (app.available && mine) {
    controls = (
      <>
        {button('Restart', () => ask('restart'))}
        {app.kind === 'connected' ? button('Disconnect', () => ask('disconnect')) : button('Close', () => ask('close'))}
      </>
    )
  }

  let question: ReactNode = null
  if (asking === 'close')
    question = <Ask question="Close the application? The after commands run." confirm="Close" cancel="Cancel" confirmPrimary={false} busy={busy} error={failure} onConfirm={() => void send(closeApp, 'The close did not start.')} onCancel={cancel} />
  else if (asking === 'disconnect')
    question = <Ask question="Disconnect? The application stays open." confirm="Disconnect" cancel="Cancel" confirmPrimary={false} busy={busy} error={failure} onConfirm={() => void send(disconnectApp, 'The disconnect did not start.')} onCancel={cancel} />
  else if (asking === 'restart')
    question =
      app.kind === 'connected' ? (
        <Ask question="End this application and start it with the tool?" confirm="Restart" cancel="Cancel" confirmPrimary={false} busy={busy} error={failure} onConfirm={() => void send(restartApp, 'The restart did not start.')} onCancel={cancel}>
          <p className="ask__extra">{`The tool ends the process${app.pid !== undefined ? ` ${app.pid}` : ''}, by force when it does not answer. Then it starts the application of the session.`}</p>
        </Ask>
      ) : (
        <Ask question="Restart the application? The tool ends it and starts it again." confirm="Restart" cancel="Cancel" confirmPrimary={false} busy={busy} error={failure} onConfirm={() => void send(restartApp, 'The restart did not start.')} onCancel={cancel} />
      )

  return (
    <section className="appline" aria-label="Application" ref={lineRef} tabIndex={-1} onBlur={(e) => { if (e.relatedTarget) pendingFocus.current = false }}>
      <div className="appline__row">
        <span className="appline__label">Application</span>
        <span className="appline__state">
          <StatusMark value={mark} />
          <span>
            {parts.map((part, i) => (
              // biome-ignore lint/suspicious/noArrayIndexKey: the fixed parts of one line; the position is the identity
              <Fragment key={i}>
                {i > 0 ? ' · ' : null}
                {part}
              </Fragment>
            ))}
          </span>
        </span>
        {question === null ? <span className="appline__buttons">{controls}</span> : null}
        {reason !== undefined && question === null ? (
          <span className="appline__why" id={reasonId}>
            {reason}
          </span>
        ) : null}
      </div>
      {question}
      {connecting && question === null ? (
        <ConnectPanel
          id={id}
          builds={builds}
          onDone={() => {
            setConnecting(false)
            void revalidate()
            keepFocus()
          }}
        />
      ) : null}
      {failure !== null && question === null && !connecting ? (
        <p className="field__error" role="alert">
          {failure}
        </p>
      ) : null}
      {app.lastError ? (
        <p className="appline__warn">
          <AlertMark kind="warn" />
          <span>{withoutPrefix(app.lastError)}</span>
        </p>
      ) : null}
    </section>
  )
}
