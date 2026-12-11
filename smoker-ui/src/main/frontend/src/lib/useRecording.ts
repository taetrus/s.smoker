import { useEffect, useRef, useState } from 'react'
import { useRevalidator } from 'react-router'
import { ApiFailure, getRecord, recordCommand, recordEventsUrl, saveRecord, stopRecord } from '../api.ts'
import type { WaitAdd, WaitProblem } from '../components/RecordWaitForm.tsx'
import type { RecordState, RecStep, SaveAnswer } from '../types.ts'
import { withoutPrefix } from './text.ts'

type Command = { cmd: string; [field: string]: unknown }
type Preview = { step: string; lines?: string[]; error?: string }
export type Editing = { kind: 'rename' | 'group'; step: string; value: string }

/**
 * The text of a failed request: a 504 has its own text (spec section 10.2), each other failure the text of the server
 * without its prefix `record:` (WP-16, spec section 13).
 */
function textOf(error: unknown): string {
  if (error instanceof ApiFailure && error.status === 504) return 'The application did not answer.'
  return error instanceof Error && error.message !== '' ? withoutPrefix(error.message) : 'The request did not go through.'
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

/**
 * The state of a recording page (WP-13, moved without a logic change from `Record.tsx` in WP-16): one event stream while the
 * recording is in progress, the selection, the preview of the selected step and the requests of the buttons.
 */
export function useRecording(id: string) {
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
  /** The steps of the first clean state after the last save of this page (JSON), or null before it. */
  const cleanSteps = useRef<string | null>(null)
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
  // The session data of the top bar names the recording (`run.reason` `activeRecord`). At the end it loads again one time, so
  // `Run all` is available without a reload of the page (WP-16 browser pass D-4).
  const { revalidate } = useRevalidator()
  const reloadSession = useRef(revalidate)
  reloadSession.current = revalidate
  const sessionLoaded = useRef(false)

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
      reloadSessionOnce()
    }
  }
  /** One load of the session after the end, so the top bar drops `A recording is in progress.` */
  function reloadSessionOnce() {
    if (sessionLoaded.current) return
    sessionLoaded.current = true
    void reloadSession.current()
  }
  const reloadSessionOnceRef = useRef(reloadSessionOnce)
  reloadSessionOnceRef.current = reloadSessionOnce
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
      // The session loads again also when the load of the record state fails (final review M-4).
      void loadRef.current(true).finally(() => mounted.current && reloadSessionOnceRef.current())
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

  // `Saved.` stays until a change after the save: the state was clean after the save, then has changes again in other steps
  // (WP-16 Windows check N-2). A state with changes and the same steps is no change of the recording: the server says
  // `unsaved` while it cannot read `saved.json` (a file that Windows locks for one moment). The order of the answer and of
  // the clean state does not count.
  const unsaved = state?.unsaved ?? false
  const stepsKey = state ? JSON.stringify(state.steps) : ''
  useEffect(() => {
    if (saved === null) return
    if (!unsaved) cleanSteps.current = stepsKey
    else if (cleanSteps.current !== null && cleanSteps.current !== stepsKey) setSaved(null)
  }, [unsaved, saved, stepsKey])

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
      cleanSteps.current = null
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

  return {
    state, missing, ended, closed, offline, selected, select, preview, alert, setAlert, editing, setEditing, asking, setAsking,
    saving, saved, stopSent, waitBusy, waitProblem, setWaitProblem, ready, editButton, listRef, stepsHead,
    command, stepCommand, addWaitFor, save, stop, saveAndEnd, finishEdit, closeEdit,
  }
}
