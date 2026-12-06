export type IconName = 'check' | 'cross' | 'ring' | 'alert' | 'right' | 'left' | 'plus' | 'copy' | 'clock' | 'stop' | 'screen' | 'moon' | 'sun' | 'up' | 'down' | 'caret'

// One set, 16 x 16, one stroke width (set in base.css). Shapes from the mockup; `copy` is drawn the same way.
const shapes: Record<IconName, React.ReactNode> = {
  check: <path d="M3.5 8.5l3 3 6-7" />,
  cross: <path d="M4 4l8 8M12 4l-8 8" />,
  ring: <circle cx="8" cy="8" r="5" strokeDasharray="2.2 2.6" />,
  alert: (
    <>
      <path d="M8 2.5l6 10.5H2z" />
      <path d="M8 6.5v3M8 11.3v.2" />
    </>
  ),
  clock: (
    <>
      <circle cx="8" cy="8" r="5.5" />
      <path d="M8 5v3.2l2 1.3" />
    </>
  ),
  stop: <rect x="4.5" y="4.5" width="7" height="7" rx="1" />,
  screen: (
    <>
      <rect x="2" y="3" width="12" height="8" rx="1" />
      <path d="M6 13.5h4M8 11v2.5" />
    </>
  ),
  moon: <path d="M13 9.5A5.5 5.5 0 0 1 6.5 3a5.5 5.5 0 1 0 6.5 6.5z" />,
  sun: (
    <>
      <circle cx="8" cy="8" r="2.8" />
      <path d="M8 1.8v1.4M8 12.8v1.4M1.8 8h1.4M12.8 8h1.4M3.6 3.6l1 1M11.4 11.4l1 1M3.6 12.4l1-1M11.4 4.6l1-1" />
    </>
  ),
  up: <path d="M8 13V3M3.5 7.5L8 3l4.5 4.5" />,
  down: <path d="M8 3v10M3.5 8.5L8 13l4.5-4.5" />,
  caret: <path d="M4 6l4 4 4-4" />,
  right: <path d="M6 3.5L10.5 8 6 12.5" />,
  left: <path d="M10 3.5L5.5 8l4.5 4.5" />,
  plus: <path d="M8 3.5v9M3.5 8h9" />,
  copy: (
    <>
      <rect x="5.5" y="5.5" width="8" height="8" rx="1.5" />
      <path d="M10.5 5.5v-2a1 1 0 0 0-1-1h-6a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h2" />
    </>
  ),
}

/** A drawn icon. It sits beside a word, so a screen reader skips it. */
export function Icon({ name, className }: { name: IconName; className?: string }) {
  return (
    <svg className={className ? `i ${className}` : 'i'} viewBox="0 0 16 16" aria-hidden="true" focusable="false">
      {shapes[name]}
    </svg>
  )
}
