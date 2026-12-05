import type { RunSummary } from '../types.ts'
import { StatusMark, statusWords, type StatusValue } from './StatusMark.tsx'

export { type StatusValue }

const tints: Record<StatusValue, 'pass' | 'fail' | 'warn' | 'idle'> = {
  PASS: 'pass',
  FAIL: 'fail',
  ERROR: 'fail',
  HANG: 'warn',
  NO_GOLDEN: 'idle',
  NO_RESULT: 'idle',
  NONE: 'idle',
  NO_RUN: 'idle',
  NOT_RUN: 'idle',
  RUNNING: 'idle',
  WAITING: 'idle',
  STOPPED: 'warn',
}

/** The status of a whole run. A run in progress and a stopped run are not failures, whatever the files hold. */
export const runStatus = (run: RunSummary): StatusValue => (run.running ? 'RUNNING' : run.stopped ? 'STOPPED' : run.status)

/** True for a status that makes a row a failed row. */
export const isFailing = (value: StatusValue | undefined) =>
  value === 'FAIL' || value === 'ERROR' || value === 'HANG'

/** The mark of the status and its word. `PASS` is quiet; each other status has a tint. */
export function Status({ value }: { value: StatusValue }) {
  return (
    <span className={`status status--${tints[value]}`}>
      <StatusMark value={value} />
      {statusWords[value]}
    </span>
  )
}
