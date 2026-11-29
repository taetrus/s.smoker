import { useRef, useState } from 'react'
import { removeSession } from '../api.ts'
import { Icon } from './Icon.tsx'

/** `Remove from the list` with an inline confirm. The server removes the entry, not the files. */
export function RemoveFromList({ id, name, onRemoved }: { id: string; name: string; onRemoved: () => void }) {
  const [asking, setAsking] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const open = useRef<HTMLButtonElement>(null)
  const cancel = useRef<HTMLButtonElement>(null)

  function ask() {
    setAsking(true)
    setError(null)
    // The cancel button exists after this render.
    window.setTimeout(() => cancel.current?.focus(), 0)
  }

  function leave() {
    setAsking(false)
    window.setTimeout(() => open.current?.focus(), 0)
  }

  async function remove() {
    setBusy(true)
    try {
      await removeSession(id)
      onRemoved()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Something went wrong.')
      setBusy(false)
    }
  }

  if (!asking) {
    return (
      <div>
        <button type="button" className="btn btn--plain" ref={open} onClick={ask}>
          Remove from the list
        </button>
        {error ? <p className="field__error">{error}</p> : null}
      </div>
    )
  }
  return (
    <div className="confirm" role="group" aria-label={`Remove ${name} from the list`}>
      <p>
        Remove {name} from the list? No file is deleted.
      </p>
      <div className="confirm__buttons">
        <button type="button" className="btn btn--danger" onClick={remove} disabled={busy}>
          Remove
        </button>
        <button type="button" className="btn btn--plain" ref={cancel} onClick={leave} disabled={busy}>
          Cancel
        </button>
      </div>
      {error ? (
        <p className="field__error" role="alert">
          <Icon name="alert" />
          {error}
        </p>
      ) : null}
    </div>
  )
}
