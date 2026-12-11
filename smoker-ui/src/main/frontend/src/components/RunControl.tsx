import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react'
import { Link, useLocation, useNavigate, useRevalidator } from 'react-router'
import { startRun } from '../api.ts'
import { doneOf, GAVE_UP_TEXT, staleText, useLiveRun, type LiveRun } from '../lib/liveRun.tsx'
import { paths } from '../lib/paths.ts'
import { sectionOf } from '../lib/reload.ts'
import { withoutPrefix } from '../lib/text.ts'
import { useBuildToSend } from '../lib/buildChoice.ts'
import type { AppState, Builds, SessionDetail } from '../types.ts'
import { BuildSelect, noBuild } from './BuildSelect.tsx'
import { Icon } from './Icon.tsx'
import { StatusMark } from './StatusMark.tsx'

/** The texts of today for a session that cannot run: a tooltip of the disabled button and a row of the workplace (spec 8.2). */
export const REASON_TEXTS: Partial<Record<NonNullable<SessionDetail['run']['reason']>, string>> = {
  noAgent: 'The server does not know the agent jar. Start ui with --agent <path of smoker-agent.jar>.',
  invalid: 'The session files are not valid.',
  machine: 'This machine is in use.',
}

/** The reason `application` with the name of the session that owns the application (spec 10.3). A session that is not in the list has no name. */
export const applicationReason = (app?: AppState) =>
  app?.state === 'held'
    ? 'An application holds the application lock and has no record.'
    : app?.session?.name ? `An application of the session "${app.session.name}" is running.` : 'An application of another session is running.'

/** The text of a reason that a run or a recording cannot start. */
export const reasonText = (reason: SessionDetail['run']['reason'], app?: AppState) => (reason === 'application' ? applicationReason(app) : reason ? REASON_TEXTS[reason] : undefined)

const NO_BUILDS: Builds = { token: false, list: [] }
const messageOf = (error: unknown, fallback: string) => (error instanceof Error ? withoutPrefix(error.message) : fallback)

/** The second text beside a disabled `Run all`: the run or the recording of today, with a link to it. */
function reasonLink(id: string, run: SessionDetail['run'], app?: AppState): ReactNode {
  if (run.reason === 'active' && run.activeRun && run.activeRun.sessionId !== id) {
    const { sessionId, sessionName, runId } = run.activeRun
    return (
      <Link className="link runctl__why" to={paths.run(sessionId, runId)}>
        {`A run of ${sessionName} is in progress.`}
      </Link>
    )
  }
  if (run.reason === 'activeRecord') {
    return run.activeRecord ? (
      <Link className="link runctl__why" to={paths.record(run.activeRecord.sessionId)}>
        A recording is in progress.
      </Link>
    ) : (
      <span className="runctl__why">A recording is in progress.</span>
    )
  }
  if (run.reason === 'machine') return <span className="runctl__why">{REASON_TEXTS.machine}</span>
  if (run.reason === 'application') return <span className="runctl__why">{applicationReason(app)}</span>
  return null
}

/** `In the running application` in place of the build select, with the build name when the application has one (spec 10.3). */
export function InApplication({ app }: { app?: AppState }) {
  return (
    <span className="runctl__app">
      In the running application
      {app?.build ? (
        <>
          {' '}
          <span className="mono">{app.build}</span>
        </>
      ) : null}
    </span>
  )
}

/** `Run all` (a run of each scenario of the session; `Run this scenario` is the run of one), or the disabled button and its reason. A second click while the request is open does nothing. */
function StartControl({ id, run, builds, app }: { id: string; run: SessionDetail['run']; builds: Builds; app?: AppState }) {
  const chosen = useBuildToSend(id, builds)
  // A run in the running application has the build of that application: it sends none (spec 9.1).
  const inApp = run.running === true
  const build = inApp ? undefined : chosen
  const navigate = useNavigate()
  const { revalidate } = useRevalidator()
  const { pathname } = useLocation()
  const busy = useRef(false)
  const [failure, setFailure] = useState<string | null>(null)
  // A refusal belongs to the page where it came; another page does not show it.
  useEffect(() => setFailure(null), [pathname])

  async function start() {
    if (busy.current) return
    busy.current = true
    setFailure(null)
    try {
      const started = await startRun(id, build)
      await navigate(paths.run(id, started.id))
      // The session data then names the new run, and the frame opens its stream.
      void revalidate()
    } catch (error) {
      setFailure(messageOf(error, 'The run did not start.'))
      // A refusal can name a run that started from a terminal: the session data then shows it in the top bar.
      void revalidate()
    } finally {
      busy.current = false
    }
  }

  if (run.canRun && noBuild(builds)) {
    return (
      <div className="runctl">
        <button type="button" className="btn" disabled>
          Run all
        </button>
        <span className="runctl__why">No build: set a build folder in Settings.</span>
      </div>
    )
  }
  if (!run.canRun) {
    const onOwnRecordPage = run.reason === 'activeRecord' && sectionOf(pathname) === 'record' && (run.activeRecord?.sessionId ?? id) === id
    return (
      <div className="runctl">
        <button type="button" className="btn" disabled title={reasonText(run.reason, app)}>
          Run all
        </button>
        {/* the record page of this session is the reason itself: no second text (WP-16 browser pass D-5) */}
        {onOwnRecordPage ? null : reasonLink(id, run, app)}
      </div>
    )
  }
  return (
    <div className="runctl">
      {inApp ? <InApplication app={app} /> : <BuildSelect id={id} builds={builds} />}
      <button type="button" className={sectionOf(pathname) === '' ? 'btn btn--primary' : 'btn'} onClick={() => void start()}>
        Run all
      </button>
      {failure !== null ? (
        <p className="runctl__pop runctl__error" role="alert">
          {failure}
        </p>
      ) : null}
    </div>
  )
}

/** `Stop run`, and after a click the question of today below it. */
function StopControl({ live, inApp, onSent }: { live: LiveRun; inApp: boolean; onSent: () => void }) {
  const [asking, setAsking] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const root = useRef<HTMLDivElement>(null)
  const open = useRef<HTMLButtonElement>(null)
  const first = useRef<HTMLButtonElement>(null)

  // The question has the focus on its first button. After Continue (or Escape), `Stop run` has it again.
  const moved = useRef(false)
  useEffect(() => {
    if (asking) {
      moved.current = true
      first.current?.focus()
    } else if (moved.current) {
      moved.current = false
      open.current?.focus()
    }
  }, [asking])

  // A click outside closes the question and keeps the focus where the click put it.
  useEffect(() => {
    if (!asking) return
    function outside(event: PointerEvent) {
      if (root.current?.contains(event.target as Node)) return
      moved.current = false
      setAsking(false)
    }
    document.addEventListener('pointerdown', outside)
    return () => document.removeEventListener('pointerdown', outside)
  }, [asking])

  async function stop() {
    setBusy(true)
    try {
      await live.sendStop()
      moved.current = false
      onSent()
    } catch (failure) {
      setError(messageOf(failure, 'The stop did not go through.'))
      setBusy(false)
      setAsking(false)
    }
  }

  function onKeyDown(event: KeyboardEvent) {
    if (event.key === 'Escape' && asking && !busy) {
      event.preventDefault()
      setAsking(false)
    }
  }

  return (
    <div className="runctl__stop" ref={root} onKeyDown={onKeyDown}>
      <button
        type="button"
        className="btn btn--small"
        ref={open}
        aria-expanded={asking}
        onClick={() => {
          setError(null)
          setAsking(!asking)
        }}
      >
        Stop run
      </button>
      {asking ? (
        <div className="runctl__pop runctl__ask" role="group" aria-label="Stop this run?">
          <span>Stop this run?</span>
          {inApp ? <span className="runctl__why">The application stays open.</span> : null}
          <button type="button" className="btn btn--small btn--danger" ref={first} onClick={() => void stop()} disabled={busy}>
            Stop
          </button>
          <button type="button" className="btn btn--small" onClick={() => setAsking(false)} disabled={busy}>
            Continue
          </button>
        </div>
      ) : null}
      {error !== null ? (
        <p className="runctl__pop runctl__error" role="alert">
          {error}
        </p>
      ) : null}
    </div>
  )
}

/** `Running… <done>/<total>` with the pulse mark, a link to the run, and `Stop run` until the stop is sent or the run ended. */
function LiveControl({ id, runId, live, inApp }: { id: string; runId: string; live: LiveRun | null; inApp: boolean }) {
  const link = useRef<HTMLAnchorElement>(null)
  const count = live?.live ? doneOf(live.live) : null
  // An old state (the stream dropped), or a run that did not end after the loads of the end: a warn mark, and the sign of
  // today as the tooltip and the description of the link.
  const sign = live ? (staleText(live) ?? (live.gaveUp ? GAVE_UP_TEXT : null)) : null
  const signId = useId()
  return (
    <div className="runctl">
      <Link
        ref={link}
        className={sign !== null ? 'runctl__live runctl__live--stale' : 'runctl__live'}
        to={paths.run(id, runId)}
        title={sign ?? undefined}
        aria-describedby={sign !== null ? signId : undefined}
      >
        {sign !== null ? <Icon name="alert" /> : <StatusMark value="RUNNING" />}
        <span className="runctl__word">Running…</span>
        {count ? (
          <>
            {' '}
            <span className="runctl__count">{`${count.done}/${count.total}`}</span>
          </>
        ) : null}
      </Link>
      {sign !== null ? (
        <span id={signId} hidden>
          {sign}
        </span>
      ) : null}
      {live && !live.stopping && !live.ended ? <StopControl live={live} inApp={inApp} onSent={() => link.current?.focus()} /> : null}
    </div>
  )
}

/** The run control of the top bar (spec section 8.3): the last element of the bar in a session. */
export function RunControl({ session }: { session: SessionDetail }) {
  const live = useLiveRun()
  const id = session.summary.id
  const run = session.run
  // Before the first state of the stream, the session data names the run already.
  const own = live ? live.runId : run.activeRun?.sessionId === id ? run.activeRun.runId : null
  return own !== null ? <LiveControl id={id} runId={own} live={live} inApp={run.running === true} /> : <StartControl id={id} run={run} builds={session.builds ?? NO_BUILDS} app={session.app} />
}
