import type { Status } from '../types.ts'

export type StatusValue = Status | 'NO_RESULT' | 'NONE' | 'NO_RUN' | 'NOT_RUN' | 'RUNNING' | 'WAITING' | 'STOPPED'

/** The word of each status. A mark never stands for a status without it. */
export const statusWords: Record<StatusValue, string> = {
  PASS: 'Passed',
  FAIL: 'Failed',
  ERROR: 'Error',
  HANG: 'Hang',
  NO_GOLDEN: 'No golden',
  SKIPPED: 'Skipped',
  NO_RESULT: 'No result',
  NONE: 'Not in this run',
  NO_RUN: 'No run',
  NOT_RUN: 'Not run',
  RUNNING: 'Running',
  WAITING: 'Waiting',
  STOPPED: 'Stopped',
}

type Shape = 'dot' | 'cross' | 'triangle' | 'ring' | 'square'

const marks: Record<StatusValue, { shape: Shape; color: 'pass' | 'fail' | 'warn' | 'idle' | 'accent'; pulse?: boolean }> = {
  PASS: { shape: 'dot', color: 'pass' },
  FAIL: { shape: 'cross', color: 'fail' },
  ERROR: { shape: 'cross', color: 'fail' },
  HANG: { shape: 'cross', color: 'fail' },
  NO_GOLDEN: { shape: 'triangle', color: 'warn' },
  SKIPPED: { shape: 'ring', color: 'idle' }, // neutral, no sixth shape: the word tells it from `Not run`
  NO_RESULT: { shape: 'ring', color: 'idle' },
  NONE: { shape: 'ring', color: 'idle' },
  NO_RUN: { shape: 'ring', color: 'idle' },
  NOT_RUN: { shape: 'ring', color: 'idle' },
  WAITING: { shape: 'ring', color: 'idle' },
  RUNNING: { shape: 'ring', color: 'accent', pulse: true },
  STOPPED: { shape: 'square', color: 'idle' },
}

const drawings: Record<Shape, { size: number; body: React.ReactNode }> = {
  dot: { size: 8, body: <circle cx="4" cy="4" r="4" fill="currentColor" /> },
  cross: {
    size: 12,
    body: (
      <>
        <rect width="12" height="12" fill="currentColor" />
        <path d="M3.5 3.5l5 5M8.5 3.5l-5 5" stroke="var(--bg)" strokeWidth="1.5" strokeLinecap="round" />
      </>
    ),
  },
  triangle: { size: 12, body: <path d="M6 .5l6 11H0z" fill="currentColor" /> },
  ring: { size: 8, body: <circle cx="4" cy="4" r="3.25" fill="none" stroke="currentColor" strokeWidth="1.5" /> },
  square: { size: 12, body: <rect x=".75" y=".75" width="10.5" height="10.5" fill="none" stroke="currentColor" strokeWidth="1.5" /> },
}

/** The shape and colour of a status. With `label` it is an image named by the status text; else the text is beside it. */
export function StatusMark({ value, label }: { value: StatusValue; label?: boolean }) {
  const mark = marks[value]
  const { size, body } = drawings[mark.shape]
  return (
    // biome-ignore lint/a11y/noSvgWithoutTitle: with `label` the mark is an image named by aria-label, else it is aria-hidden beside its text
    <svg
      className={`m m--${mark.color}${mark.pulse ? ' pulse' : ''}`}
      data-mark={mark.shape}
      width={size}
      height={size}
      viewBox={`0 0 ${size} ${size}`}
      focusable="false"
      {...(label ? { role: 'img', 'aria-label': statusWords[value] } : { 'aria-hidden': true })}
    >
      {body}
    </svg>
  )
}

/**
 * The mark of an alert row: a shape of the status set, not a fifth shape (spec section 5.4). An error has the square with a
 * cross in the fail colour, a caution the solid triangle in the warn colour, a note the ring. The text of the row says it.
 */
export function AlertMark({ kind }: { kind?: 'fail' | 'warn' }) {
  return <StatusMark value={kind === 'fail' ? 'ERROR' : kind === 'warn' ? 'NO_GOLDEN' : 'NOT_RUN'} />
}
