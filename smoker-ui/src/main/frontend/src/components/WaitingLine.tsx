import { Fragment, type ReactNode } from 'react'
import { Link } from 'react-router'
import { paths } from '../lib/paths.ts'
import { buildName, originText } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import type { Waiting } from '../types.ts'

/** The clock of a time of today (`13:02`); a time of another day keeps its date (`27 Nov 09:30`). */
function since(ms: number): string {
  return formatTime(ms, Date.now()).replace(/^today /, '')
}

/** One entry: the session (a link when it is in the list), the origin (`command line` when there is none), the build name. */
function Entry({ w }: { w: Waiting }): ReactNode {
  const rest = [originText(w.origin) || 'command line', buildName(w.build)].filter((part) => part !== '').join(', ')
  return (
    <>
      {w.sessionId ? (
        <Link className="link" to={paths.session(w.sessionId)}>
          {w.sessionName}
        </Link>
      ) : (
        w.sessionName
      )}
      {`, ${rest}`}
    </>
  )
}

/**
 * The line of the jobs that wait for the machine (WP-14): who waits, from where. It is an info line, not a warning: a wait is
 * normal. One entry shows its start time. Nothing shows when no job waits.
 */
export function WaitingLine({ waiting }: { waiting?: Waiting[] }) {
  if (!waiting || waiting.length === 0) return null
  const one = waiting.length === 1
  return (
    <p className="recording-line waitline">
      <span>
        {one ? '1 run waits' : `${waiting.length} runs wait`} for this machine:{' '}
        {waiting.map((w, i) => (
          // biome-ignore lint/suspicious/noArrayIndexKey: the server gives no id; the position is part of the identity, as before F-59
          <Fragment key={`${w.sessionName}-${w.since}-${i}`}>
            {i > 0 ? '; ' : null}
            <Entry w={w} />
          </Fragment>
        ))}
        {one ? ` (since ${since(waiting[0].since)}).` : '.'}
      </span>
    </p>
  )
}
