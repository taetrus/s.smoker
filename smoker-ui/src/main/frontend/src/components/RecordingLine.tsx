import { Link } from 'react-router'
import { paths } from '../lib/paths.ts'
import type { ActiveRecord } from '../types.ts'
import { StatusMark } from './StatusMark.tsx'

/** The line of a recording in progress on this PC, with the link to its page. Nothing shows when there is none. */
export function RecordingLine({ active }: { active: ActiveRecord | undefined }) {
  if (!active) return null
  return (
    <p className="recording-line">
      <StatusMark value="RUNNING" />
      <span>{`A recording is in progress: ${active.sessionName}${active.key ? ` › ${active.key}` : ''}`}</span>
      <Link className="link" to={paths.record(active.sessionId)}>
        Open recording
      </Link>
    </p>
  )
}
