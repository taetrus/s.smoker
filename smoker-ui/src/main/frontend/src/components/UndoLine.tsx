import { useRef, useState } from 'react'
import type { UndoInfo } from '../types.ts'
import { withoutPrefix } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import { Ask } from './Ask.tsx'

/**
 * The last change of the UI, as one line, and `Undo`. `Undo` asks in place. When the change cannot be taken back,
 * the line shows the reason and no button. `onUndo` sends the request; the page loads its data again after it. A refusal
 * shows without its server prefix (`undo: `, spec section 13).
 */
export function UndoLine({ undo, onUndo }: { undo: UndoInfo; onUndo: () => Promise<unknown> }) {
  const [asking, setAsking] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const undoButton = useRef<HTMLButtonElement>(null)

  async function send() {
    setBusy(true)
    setError(null)
    try {
      await onUndo()
      setAsking(false)
    } catch (failure) {
      setError(failure instanceof Error ? withoutPrefix(failure.message) : 'The undo did not go through.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="undo">
      <p className="undo__line">
        <span>{`Last change in the UI: ${undo.text} · ${formatTime(undo.at, Date.now())}`}</span>
        {undo.can && !asking ? (
          <button type="button" className="btn btn--plain" ref={undoButton} onClick={() => setAsking(true)}>
            Undo
          </button>
        ) : null}
      </p>
      {!undo.can && undo.reason ? <p className="hint undo__reason">{withoutPrefix(undo.reason)}</p> : null}
      {undo.can && asking ? (
        <Ask
          question={`Take back "${undo.text}"?`}
          confirm="Take back"
          cancel="Cancel"
          busy={busy}
          error={error}
          onConfirm={() => void send()}
          onCancel={() => setAsking(false)}
          opener={undoButton}
        />
      ) : null}
    </div>
  )
}
