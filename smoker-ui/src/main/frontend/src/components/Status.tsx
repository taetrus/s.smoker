import type { RunSummary } from '../types.ts'
import type { StatusValue } from './StatusMark.tsx'

export { type StatusValue }

/** The status of a whole run. A run in progress and a stopped run are not failures, whatever the files hold. */
export const runStatus = (run: RunSummary): StatusValue => (run.running ? 'RUNNING' : run.stopped ? 'STOPPED' : run.status)

/** True for a status that makes a row a failed row. */
export const isFailing = (value: StatusValue | undefined) =>
  value === 'FAIL' || value === 'ERROR' || value === 'HANG'
