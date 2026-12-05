import { type ReactNode, useEffect, useId, useRef, useState } from 'react'
import { ApiFailure, approveSteps } from '../api.ts'
import { withoutPrefix } from '../lib/text.ts'
import type { ApproveResult, ApproveState } from '../types.ts'
import { Ask } from './Ask.tsx'
import { Icon } from './Icon.tsx'

/** The second text of the button (spec section 5.5): what the approve writes, and that the undo of the scenario takes it back. */
export const APPROVE_WRITES = 'Writes the golden file. You can take it back.'

const SHARED_JVM = 'This run used a shared JVM: the golden holds the state after other scenarios.'

/** The text of the 409 that says the step is approved already (the server text: `approve: step <id> needs no approve`). */
const needsNoApprove = (failure: unknown) => failure instanceof ApiFailure && failure.status === 409 && /needs no approve$/.test(failure.message)

/**
 * The approve of a step or of a scenario of a run: the button, the question in place, and the result. The state is the
 * one that the server gave. After a 200 the control shows the result itself and calls `onApproved`, so the page loads
 * its data again. After the 409 `needs no approve` nothing was written: the question closes and `onApproved(null)` loads
 * the page again, with no text of its own. Nothing is stored here: a new page load shows the state of the server, and a
 * change of the server state (for example `open` again after the undo) clears the local result.
 * A refusal shows without its server prefix (`approve: `). `undo` shows below the control in the state `done`.
 * `primary`: the button is the primary action of the view (one on the screen, spec section 5.5).
 */
export function ApproveControl({
  state,
  stepIds,
  sessionId,
  runId,
  scenarioKey,
  label,
  question,
  done,
  doneAfter,
  onApproved,
  undo,
  primary = false,
}: {
  state: ApproveState
  /** The steps that the request names. */
  stepIds: string[]
  sessionId: string
  runId: string
  scenarioKey: string
  label: string
  question: string
  /** The text for the state `done`. */
  done: string
  /** The text after an approve of this control, with the number of steps. Default: `done`. */
  doneAfter?: (count: number) => string
  onApproved: (result: ApproveResult | null) => void
  /** The undo line of the scenario, for the state `done`. */
  undo?: ReactNode
  primary?: boolean
}) {
  const [asking, setAsking] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [approved, setApproved] = useState<number | null>(null)
  // The state of the server wins after it changes: an undo of the approve gives `open` again, and the button comes back.
  const [seen, setSeen] = useState(state.state)
  if (seen !== state.state) {
    setSeen(state.state)
    if (state.state !== 'done') setApproved(null)
  }
  const sending = useRef(false)
  const button = useRef<HTMLButtonElement>(null)
  const writesId = useId()

  // After a cancel the button has the focus again.
  const moved = useRef(false)
  useEffect(() => {
    if (asking) moved.current = true
    else if (moved.current) {
      moved.current = false
      button.current?.focus()
    }
  }, [asking])

  async function send() {
    if (sending.current) return
    sending.current = true
    setBusy(true)
    setError(null)
    try {
      const result = await approveSteps(sessionId, runId, scenarioKey, stepIds)
      moved.current = false
      setApproved(result.approved.length)
      setAsking(false)
      onApproved(result)
    } catch (failure) {
      if (needsNoApprove(failure)) {
        // Nothing was written: the page loads again, and the state of the server decides what shows.
        setAsking(false)
        onApproved(null)
      } else setError(failure instanceof Error ? withoutPrefix(failure.message) : 'The approve did not go through.')
    } finally {
      sending.current = false
      setBusy(false)
    }
  }

  if (approved !== null || state.state === 'done') {
    const text = approved !== null && doneAfter ? doneAfter(approved) : done
    return (
      <>
        <p className="approved" role="status">
          <Icon name="check" />
          <span>{text}</span>
        </p>
        {undo}
      </>
    )
  }
  if (state.state === 'refused') return <p className="hint approve__note">{withoutPrefix(state.reason ?? '')}</p>
  if (state.state === 'none') return null

  if (asking) {
    return (
      <Ask
        question={question}
        confirm="Approve"
        cancel="Cancel"
        busy={busy}
        error={error}
        onConfirm={() => void send()}
        onCancel={() => setAsking(false)}
        confirmPrimary={primary}
      >
        {state.sharedJvm ? <p className="ask__extra">{SHARED_JVM}</p> : null}
      </Ask>
    )
  }
  return (
    <>
      <button
        type="button"
        className={primary ? 'btn btn--primary' : 'btn btn--plain'}
        ref={button}
        aria-describedby={writesId}
        onClick={() => {
          setError(null)
          setAsking(true)
        }}
      >
        {label}
      </button>
      <p className="writes" id={writesId}>
        {APPROVE_WRITES}
      </p>
    </>
  )
}
