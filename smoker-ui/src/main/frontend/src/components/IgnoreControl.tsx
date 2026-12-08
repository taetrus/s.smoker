import { useEffect, useRef, useState } from 'react'
import { ignoreAttribute } from '../api.ts'
import type { DiffLine } from '../lib/diffLine.ts'
import { withoutPrefix } from '../lib/text.ts'
import { Ask } from './Ask.tsx'
import { Icon } from './Icon.tsx'

/** The second text of the question (spec section 9.1): what the click writes, and that the undo of the scenario takes it back. */
const IGNORE_WRITES = 'Writes the ignore rule to the scenario file. You can take it back.'

/**
 * `Ignore this attribute` of one `CHANGED` difference (F-35, R-79): the button, the question in place, and the result.
 * The rule covers this attribute of this component in all steps of the scenario. The run status does not change.
 * `onIgnored` runs after a 200 (also with `added` false), so the page can load the undo line of the scenario.
 * A refusal shows without its server prefix (`ignore: `).
 */
export function IgnoreControl({ diff, describedBy, sessionId, runId, scenarioKey, onIgnored }: {
  diff: DiffLine
  /** The id of the path line: a step with many differences has many buttons with one name, and this tells them apart. */
  describedBy?: string
  sessionId: string
  runId: string
  scenarioKey: string
  onIgnored: () => void
}) {
  const [asking, setAsking] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [done, setDone] = useState(false)
  const sending = useRef(false)
  const button = useRef<HTMLButtonElement>(null)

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
      // The attribute goes as the difference line has it (`items[3]`); the server maps it.
      await ignoreAttribute(sessionId, runId, scenarioKey, diff.path, diff.attr)
      moved.current = false
      setDone(true)
      setAsking(false)
      onIgnored()
    } catch (failure) {
      setError(failure instanceof Error ? withoutPrefix(failure.message) : 'The ignore did not go through.')
    } finally {
      sending.current = false
      setBusy(false)
    }
  }

  if (done) {
    return (
      <p className="approved" role="status">
        <Icon name="check" />
        <span>Ignored. The next run does not compare it. You can take it back.</span>
      </p>
    )
  }
  if (asking) {
    const component = diff.path.slice(diff.path.lastIndexOf('/') + 1)
    return (
      <Ask
        question={`Ignore ${diff.attr} of ${component} in all steps of this scenario?`}
        confirm="Ignore"
        cancel="Cancel"
        busy={busy}
        error={error}
        onConfirm={() => void send()}
        onCancel={() => setAsking(false)}
        confirmPrimary={false}
      >
        {/* In the question only: a step with many differences shows the text one time. */}
        <p className="writes">{IGNORE_WRITES}</p>
      </Ask>
    )
  }
  return (
    <button
      type="button"
      className="btn btn--plain"
      ref={button}
      aria-describedby={describedBy}
      onClick={() => {
        setError(null)
        setAsking(true)
      }}
    >
      Ignore this attribute
    </button>
  )
}
