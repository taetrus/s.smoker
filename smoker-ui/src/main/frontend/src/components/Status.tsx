import type { RunSummary, Status as StatusName } from '../types.ts'
import { Icon, type IconName } from './Icon.tsx'

export type StatusValue = StatusName | 'NO_RESULT' | 'NONE' | 'NO_RUN' | 'RUNNING' | 'WAITING' | 'STOPPED'

type Look = { word: string; icon: IconName; tint: 'pass' | 'fail' | 'warn' | 'idle' }

const looks: Record<StatusValue, Look> = {
  PASS: { word: 'Passed', icon: 'check', tint: 'pass' },
  FAIL: { word: 'Failed', icon: 'cross', tint: 'fail' },
  ERROR: { word: 'Error', icon: 'alert', tint: 'fail' },
  HANG: { word: 'Hang', icon: 'alert', tint: 'warn' },
  NO_GOLDEN: { word: 'No golden', icon: 'ring', tint: 'idle' },
  NO_RESULT: { word: 'No result', icon: 'ring', tint: 'idle' },
  NONE: { word: 'Not in this run', icon: 'ring', tint: 'idle' },
  NO_RUN: { word: 'No run', icon: 'ring', tint: 'idle' },
  RUNNING: { word: 'Running', icon: 'clock', tint: 'idle' },
  WAITING: { word: 'Waiting', icon: 'ring', tint: 'idle' },
  STOPPED: { word: 'Stopped', icon: 'stop', tint: 'warn' },
}

/** The status of a whole run. A run in progress and a stopped run are not failures, whatever the files hold. */
export const runStatus = (run: RunSummary): StatusValue => (run.running ? 'RUNNING' : run.stopped ? 'STOPPED' : run.status)

/** True for a status that makes a row a failed row. */
export const isFailing = (value: StatusValue | undefined) =>
  value === 'FAIL' || value === 'ERROR' || value === 'HANG'

/** A drawn mark and a word. `PASS` is quiet; each other status has a tint. */
export function Status({ value }: { value: StatusValue }) {
  const look = looks[value]
  return (
    <span className={`status status--${look.tint}`}>
      <Icon name={look.icon} />
      {look.word}
    </span>
  )
}
