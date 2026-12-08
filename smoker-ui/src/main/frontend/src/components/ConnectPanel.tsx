import { useCallback, useEffect, useRef, useState, type KeyboardEvent } from 'react'
import { connectApp, getAppProcesses } from '../api.ts'
import { useBuildToSend } from '../lib/buildChoice.ts'
import { withoutPrefix } from '../lib/text.ts'
import type { AppProcess, Builds } from '../types.ts'
import { BuildSelect } from './BuildSelect.tsx'

const messageOf = (error: unknown, fallback: string) => (error instanceof Error ? withoutPrefix(error.message) : fallback)

/**
 * `Connect…` (WP-15, spec 10.2): the Java processes of the user, one row to select, `Refresh`, and the primary `Connect`.
 * The rows are radio buttons: the list is one Tab stop and the arrow keys move the choice. A refusal shows at the panel and
 * the panel stays open. `onDone` runs after the server took the request (202) and after `Cancel`.
 */
export function ConnectPanel({ id, builds, onDone }: { id: string; builds: Builds; onDone: () => void }) {
  const build = useBuildToSend(id, builds)
  const [list, setList] = useState<AppProcess[] | null>(null)
  const [pid, setPid] = useState<number | null>(null)
  const [failure, setFailure] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const root = useRef<HTMLDivElement>(null)

  const read = useCallback(async () => {
    try {
      const next = await getAppProcesses()
      setList(next)
      setPid((old) => (old !== null && next.some((p) => p.pid === old) ? old : null))
      setFailure(null)
    } catch (error) {
      setList((old) => old ?? [])
      setFailure(messageOf(error, 'The list did not load.'))
    }
  }, [])
  useEffect(() => {
    void read()
    root.current?.focus()
  }, [read])

  async function connect() {
    if (pid === null || busy) return
    setBusy(true)
    setFailure(null)
    try {
      await connectApp(id, pid, build)
      onDone()
    } catch (error) {
      setFailure(messageOf(error, 'The connection did not start.'))
      setBusy(false)
    }
  }

  function onKeyDown(event: KeyboardEvent) {
    if (event.key !== 'Escape' || busy) return
    event.stopPropagation()
    onDone()
  }

  return (
    <div className="ask connect" role="group" aria-label="Connect to a running application" ref={root} tabIndex={-1} onKeyDown={onKeyDown}>
      <p className="ask__question">Java processes of this user</p>
      {list === null ? (
        <p className="hint connect__hint" role="status">
          Reading the list…
        </p>
      ) : list.length === 0 ? (
        <p className="hint connect__hint">No Java process of this user. Start the application first.</p>
      ) : (
        <ul className="rl connect__list" aria-label="Java processes">
          {list.map((p) => (
            <li key={p.pid} className={pid === p.pid ? 'r r--sel' : 'r'}>
              <label className="r__main connect__row">
                <input type="radio" name="connect-pid" checked={pid === p.pid} onChange={() => setPid(p.pid)} />
                <span className="r__id">{p.pid}</span>
                <span className="r__name mono">{p.name}</span>
              </label>
            </li>
          ))}
        </ul>
      )}
      <BuildSelect id={id} builds={builds} label="Build of this application" />
      <div className="ask__buttons">
        <button type="button" className="btn btn--primary" disabled={pid === null || busy} onClick={() => void connect()}>
          Connect
        </button>
        <button type="button" className="btn btn--plain" onClick={() => void read()} disabled={busy}>
          Refresh
        </button>
        <button type="button" className="btn btn--plain" onClick={onDone} disabled={busy}>
          Cancel
        </button>
      </div>
      {failure !== null ? (
        <p className="field__error" role="alert">
          {failure}
        </p>
      ) : null}
    </div>
  )
}
