import { useEffect, useRef, useState } from 'react'
import { useRevalidator } from 'react-router'
import { ApiFailure, getRun, runEventsUrl, stopRun } from '../api.ts'
import { Page } from '../components/Page.tsx'
import { RowLink, Rows, RowStatic } from '../components/Rows.tsx'
import type { StatusValue } from '../components/Status.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { nameOf, plural } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import type { RunLive } from '../types.ts'
import { useRunCrumbs, useRunId } from './RunRoute.tsx'
import { useSession } from './SessionLayout.tsx'

type LiveScenario = RunLive['scenarios'][number]

/** After `end`, the page loads the run again each second until the run is not in progress; it gives up after this many loads. */
const LOADS_AFTER_END = 10

const two = (n: number) => String(n).padStart(2, '0')

/** `0:42`, `12:05`, `1:02:03`. Never negative. */
function clock(ms: number): string {
  const seconds = Math.max(0, Math.floor(ms / 1000))
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  return h > 0 ? `${h}:${two(m)}:${two(seconds % 60)}` : `${m}:${two(seconds % 60)}`
}

const STEP_TEXTS: Record<string, string> = { startup: 'application start', reset: 'reset' }

function stepText(s: LiveScenario): string {
  const step = s.currentStep
  if (!step) return plural(s.steps, 'step')
  const special = STEP_TEXTS[step.id]
  if (special) return special
  const name = nameOf(step.name, '')
  return `step ${s.doneSteps + 1} of ${s.steps}${name === '' ? '' : `: ${name}`}`
}

const statusOf = (s: LiveScenario): StatusValue =>
  s.state === 'running' ? 'RUNNING' : s.state === 'waiting' ? 'WAITING' : (s.status ?? 'NO_RESULT')

function factOf(s: LiveScenario): string {
  if (s.state === 'running') return stepText(s)
  if (s.state === 'done' && s.firstFailedStep) return `${plural(s.steps, 'step')} · ${s.firstFailedStep} failed`
  return plural(s.steps, 'step')
}

/** The text of the polite line, and whether the clock goes behind it. */
function lineOf(live: RunLive | null, stopping: boolean): { text: string; clock: boolean } {
  if (stopping) return { text: 'Stopping… The application closes after the step in work.', clock: false }
  const all = live?.scenarios ?? []
  const done = all.filter((s) => s.state === 'done').length
  const running = all.findIndex((s) => s.state === 'running')
  if (all.length === 0 || (done === 0 && running < 0)) return { text: 'Starting…', clock: false }
  if (done === all.length) return { text: 'Finishing…', clock: false }
  const n = running >= 0 ? running + 1 : done + 1
  return { text: `Running · scenario ${n} of ${all.length}`, clock: true }
}

/** `Stop run`, and after a click the question in its place. */
function StopControl({ sessionId, runId, onSent, onFocusLine }: { sessionId: string; runId: string; onSent: () => void; onFocusLine: () => void }) {
  const [asking, setAsking] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const open = useRef<HTMLButtonElement>(null)
  const first = useRef<HTMLButtonElement>(null)

  // The question has the focus on its first button. After Continue, `Stop run` has it again.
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

  async function stop() {
    setBusy(true)
    try {
      await stopRun(sessionId, runId)
      moved.current = false
      onSent()
      onFocusLine()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'The stop did not go through.')
      setBusy(false)
      setAsking(false)
    }
  }

  return (
    <div className="stopcontrol">
      {asking ? (
        <div className="stopcontrol__ask" role="group" aria-label="Stop this run?">
          <span>Stop this run?</span>
          <button type="button" className="btn btn--danger" ref={first} onClick={() => void stop()} disabled={busy}>
            Stop
          </button>
          <button type="button" className="btn btn--plain" onClick={() => setAsking(false)} disabled={busy}>
            Continue
          </button>
        </div>
      ) : (
        <button
          type="button"
          className="btn btn--plain"
          ref={open}
          onClick={() => {
            setError(null)
            setAsking(true)
          }}
        >
          Stop run
        </button>
      )}
      {error ? (
        <p className="field__error" role="alert">
          {error}
        </p>
      ) : null}
    </div>
  )
}

/** The page of a run that is in progress: one event stream, the rows, the line, `Stop run`. */
export function RunLivePage() {
  const { summary: session } = useSession()
  const runId = useRunId()
  const crumbs = useRunCrumbs()
  const { revalidate } = useRevalidator()
  const reload = useRef(revalidate)
  reload.current = revalidate

  const [live, setLive] = useState<RunLive | null>(null)
  const [ended, setEnded] = useState(false)
  const [closed, setClosed] = useState(false)
  const [gaveUp, setGaveUp] = useState(false)
  const [offline, setOffline] = useState(false)
  const [failure, setFailure] = useState<unknown>(null)
  const [stopSent, setStopSent] = useState(false)
  const [now, setNow] = useState(() => Date.now())
  const line = useRef<HTMLParagraphElement>(null)

  // The run is loaded one time. In progress: the page stays. Not in progress: the route loads the run and shows the normal page.
  // No answer: the page keeps its state and says so. Each other failure (status 401: the token state) shows its page.
  async function check() {
    try {
      const run = await getRun(session.id, runId)
      setOffline(false)
      if (!run.summary.running) void reload.current()
    } catch (error) {
      if (error instanceof ApiFailure && error.status === 0) setOffline(true)
      else setFailure(error)
    }
  }
  const checkRef = useRef(check)
  checkRef.current = check

  // One stream while this page shows. The browser connects again by itself after an error; each error loads the run once.
  useEffect(() => {
    const source = new EventSource(runEventsUrl(session.id, runId))
    source.addEventListener('state', (event) => {
      try {
        setLive(JSON.parse((event as MessageEvent<string>).data) as RunLive)
        setClosed(false)
      } catch {
        // a line that is not JSON: keep the last state
      }
    })
    source.addEventListener('end', () => {
      source.close()
      setEnded(true)
    })
    source.addEventListener('error', () => {
      // A permanent failure (status 401 or 503 on the stream) ends the connection: it does not come back by itself.
      if (source.readyState === EventSource.CLOSED) setClosed(true)
      void checkRef.current()
    })
    return () => source.close()
  }, [session.id, runId])

  // After `end`: load the run until it is not in progress. The page then shows the normal run page and this component ends.
  useEffect(() => {
    if (!ended) return
    let loads = 0
    void reload.current()
    const timer = window.setInterval(() => {
      loads += 1
      if (loads >= LOADS_AFTER_END) {
        window.clearInterval(timer)
        setGaveUp(true)
        return
      }
      void reload.current()
    }, 1000)
    return () => window.clearInterval(timer)
  }, [ended])

  // The time counts here, from the start of the run.
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [])

  if (failure !== null) throw failure

  const stopping = stopSent || (live?.stopRequested ?? false)
  const text = lineOf(live, stopping)
  const startedAt = live?.startedAt
  const scenarios = live?.scenarios ?? []

  return (
    <>
      <TopBar crumbs={crumbs}>
        {stopping ? null : (
          <StopControl
            sessionId={session.id}
            runId={runId}
            onSent={() => setStopSent(true)}
            onFocusLine={() => line.current?.focus()}
          />
        )}
      </TopBar>
      <Page title="Run in progress" meta={startedAt === undefined ? undefined : formatTime(startedAt, now)}>
        <p className="runline" data-testid="runline" ref={line} tabIndex={-1}>
          <span role="status" aria-live="polite">
            {text.text}
          </span>
          {text.clock && startedAt !== undefined ? <span className="runline__clock"> · {clock(now - startedAt)}</span> : null}
        </p>
        {offline ? (
          <p className="tint-warn">No connection to the server. The page shows the last state it got.</p>
        ) : null}
        {closed && !ended ? (
          <p className="tint-warn">The live state is not available. Reload this page to look again.</p>
        ) : null}
        {gaveUp ? <p className="tint-warn">The run did not end yet. Reload this page to look again.</p> : null}
        {scenarios.length > 0 ? (
          <Rows boxed>
            {scenarios.map((s) => {
              const name = nameOf(s.name, s.key)
              const sub = s.attempt === 2 ? 'again in a new JVM' : undefined
              return s.state === 'done' ? (
                <RowLink key={s.key} to={paths.runScenario(session.id, runId, s.key)} status={statusOf(s)} name={name} sub={sub} fact={factOf(s)} />
              ) : (
                <RowStatic key={s.key} status={statusOf(s)} name={name} sub={sub} fact={factOf(s)} />
              )
            })}
          </Rows>
        ) : null}
      </Page>
    </>
  )
}
