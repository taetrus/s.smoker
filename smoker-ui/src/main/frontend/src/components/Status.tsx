import type { Status as StatusName } from '../types.ts'
import { Icon, type IconName } from './Icon.tsx'

export type StatusValue = StatusName | 'NO_RESULT' | 'NONE' | 'NO_RUN'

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
}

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
