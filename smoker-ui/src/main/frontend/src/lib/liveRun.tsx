import { createContext, useCallback, useContext, useEffect, useRef, useState, type Dispatch, type ReactNode, type SetStateAction } from 'react'
import { useMatches, useRevalidator, useRouteLoaderData } from 'react-router'
import { ApiFailure, getRun, runEventsUrl, stopRun } from '../api.ts'
import { RUN_ROUTE, type RunData } from '../pages/RunRoute.tsx'
import { SESSION_ROUTE } from '../pages/SessionLayout.tsx'
import type { RunLive, SessionDetail } from '../types.ts'

/**
 * The live state of the run of this session (spec section 8.4). `live` is the last `state` event (null before the first one).
 * `stale`: the state is old (no answer from the server, a failed load of the run, or the stream is closed for good before `end`);
 * `offline` is true for no answer. `staleText` gives the sign of today for each case.
 * `gaveUp`: after `end` the run stayed in progress for 10 loads. `stoppedAt`: the time when the state became old (the clock
 * stops there), else null. The context has no clock tick: only the leaf `Elapsed` renders each second.
 */
export type LiveRun = {
  runId: string
  live: RunLive | null
  ended: boolean
  stale: boolean
  offline: boolean
  gaveUp: boolean
  stopping: boolean
  stoppedAt: number | null
  sendStop: () => Promise<void>
}

/** After `end`, the frame loads the session and the run again each second until the run is not in progress; it gives up after this many loads. */
const LOADS_AFTER_END = 10

const LiveRunContext = createContext<LiveRun | null>(null)

/** The sign after `end` when the run stayed in progress for 10 loads (`gaveUp`). */
export const GAVE_UP_TEXT = 'The run did not end yet. Reload this page to look again.'

/** The sign of an old state (the texts of the WP-11 live page), or null while the state is new. */
export function staleText(run: LiveRun): string | null {
  if (!run.stale) return null
  return run.offline
    ? 'No connection to the server. The rows and the time are old: they are from the last state the page got.'
    : 'The live state is not available. The rows and the time are old. Reload this page to look again.'
}

/** The state of the stream, with the session and the run it belongs to. */
type Published = { key: string; run: LiveRun }

/** The finished scenarios and all scenarios of the state. */
export const doneOf = (live: RunLive) => ({ done: live.scenarios.filter((s) => s.state === 'done').length, total: live.scenarios.length })

/** The live run of this session; null when no run of this session is in progress. */
export function useLiveRun(): LiveRun | null {
  return useContext(LiveRunContext)
}

/**
 * The owner of the one run stream of the session frame. It streams the run that the session data names (`run.activeRun` of
 * this session). A run in progress on the address that the session data does not name yet (the session data loads again only
 * at a change of the section) streams too. The stream closes at `end`, and when the user leaves the session.
 */
export function LiveRunProvider({ children }: { children: ReactNode }) {
  const session = useRouteLoaderData(SESSION_ROUTE) as SessionDetail | undefined
  const runData = useRouteLoaderData(RUN_ROUTE) as RunData | undefined
  const addressRun = useMatches().find((m) => m.id === RUN_ROUTE)?.params.runId
  const sessionId = session?.summary.id
  const active = session?.run.activeRun
  const runId =
    active && active.sessionId === sessionId
      ? active.runId
      : runData && 'run' in runData && runData.run.summary.running
        ? addressRun
        : undefined
  const key = sessionId !== undefined && runId !== undefined ? `${sessionId}\n${runId}` : null
  const [published, setPublished] = useState<Published | null>(null)
  const value = published !== null && published.key === key ? published.run : null
  return (
    <LiveRunContext.Provider value={value}>
      {key !== null ? <RunStream key={key} streamKey={key} sessionId={sessionId as string} runId={runId as string} publish={setPublished} /> : null}
      {children}
    </LiveRunContext.Provider>
  )
}

/** One stream of one run. It renders nothing; it gives its state to the provider. The rules are those of the WP-11 live page. */
function RunStream({ streamKey, sessionId, runId, publish }: {
  streamKey: string
  sessionId: string
  runId: string
  publish: Dispatch<SetStateAction<Published | null>>
}) {
  const { revalidate } = useRevalidator()
  const reload = useRef(revalidate)
  reload.current = revalidate

  const [live, setLive] = useState<RunLive | null>(null)
  const [ended, setEnded] = useState(false)
  const [closed, setClosed] = useState(false)
  const [gaveUp, setGaveUp] = useState(false)
  const [offline, setOffline] = useState(false)
  const [failure, setFailure] = useState<unknown>(null)
  const [loadFailed, setLoadFailed] = useState(false)
  const [stopSent, setStopSent] = useState(false)
  const [stoppedAt, setStoppedAt] = useState<number | null>(null)
  const mounted = useRef(false)
  const newestLoad = useRef(0)
  const statesSeen = useRef(0)

  // The run is loaded one time. In progress: the stream stays. Not in progress: the routes load again and show the result.
  // No answer, or another failure of the load: the state stays and says so. Status 401 (the token state) shows its page.
  // The stream lives in the frame of each session page, so a failure of this load must not replace the page.
  // Only the newest load counts, and a load that started before the last `state` cannot say `no connection`: the stream was alive after it.
  async function check() {
    const load = ++newestLoad.current
    const statesAtStart = statesSeen.current
    try {
      const run = await getRun(sessionId, runId)
      if (!mounted.current || load !== newestLoad.current) return
      setOffline(false)
      setLoadFailed(false)
      if (!run.summary.running) void reload.current()
    } catch (error) {
      if (!mounted.current || load !== newestLoad.current) return
      if (error instanceof ApiFailure && error.status === 0) {
        if (statesSeen.current === statesAtStart) setOffline(true)
      } else if (error instanceof ApiFailure && error.status === 401) setFailure(error)
      else if (statesSeen.current === statesAtStart) setLoadFailed(true)
    }
  }
  const checkRef = useRef(check)
  checkRef.current = check

  // One stream. The browser connects again by itself after an error; each error loads the run once.
  useEffect(() => {
    mounted.current = true
    const source = new EventSource(runEventsUrl(sessionId, runId))
    source.addEventListener('state', (event) => {
      try {
        setLive(JSON.parse((event as MessageEvent<string>).data) as RunLive)
        statesSeen.current += 1
        setClosed(false)
        setOffline(false)
        setLoadFailed(false)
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
    return () => {
      mounted.current = false
      source.close()
    }
  }, [sessionId, runId])

  // After `end`: load the session and the run until the session data names no run in progress, one load after the other,
  // 1 s apart. The provider then ends this component. After the limit it gives up.
  useEffect(() => {
    if (!ended) return
    let cancelled = false
    let timer: number | undefined
    void (async () => {
      for (let loads = 0; loads < LOADS_AFTER_END; loads++) {
        await reload.current()
        if (cancelled) return
        await new Promise<void>((resolve) => {
          timer = window.setTimeout(resolve, 1000)
        })
        if (cancelled) return
      }
      setGaveUp(true)
    })()
    return () => {
      cancelled = true
      window.clearTimeout(timer)
    }
  }, [ended])

  // The time counts from the start of the run. It stops while the state is old.
  const stale = offline || ((closed || loadFailed) && !ended)
  useEffect(() => {
    setStoppedAt(stale ? Date.now() : null)
  }, [stale])

  const sendStop = useCallback(async () => {
    await stopRun(sessionId, runId)
    if (mounted.current) setStopSent(true)
  }, [sessionId, runId])

  const stopping = stopSent || (live?.stopRequested ?? false)
  useEffect(() => {
    publish({ key: streamKey, run: { runId, live, ended, stale, offline, gaveUp, stopping, stoppedAt, sendStop } })
  }, [publish, streamKey, runId, live, ended, stale, offline, gaveUp, stopping, stoppedAt, sendStop])
  useEffect(() => () => publish((p) => (p?.key === streamKey ? null : p)), [publish, streamKey])

  if (failure !== null) throw failure
  return null
}
