import { useRef, useState, type KeyboardEvent } from 'react'
import { currentTheme, saveTheme } from '../lib/theme.ts'
import type { Theme } from '../types.ts'
import { Icon, type IconName } from './Icon.tsx'

const options: { theme: Theme; label: string; icon: IconName }[] = [
  { theme: 'system', label: 'System', icon: 'screen' },
  { theme: 'dark', label: 'Dark', icon: 'moon' },
  { theme: 'light', label: 'Light', icon: 'sun' },
]

/** The three-way theme choice. A change shows at once and is stored on the server. */
export function ThemeSwitch() {
  const [theme, setTheme] = useState<Theme>(currentTheme)
  const [failed, setFailed] = useState(false)
  const latest = useRef(0)
  const buttons = useRef<(HTMLButtonElement | null)[]>([])

  function choose(next: Theme) {
    setTheme(next)
    setFailed(false)
    const mine = ++latest.current
    saveTheme(next).then(
      () => {
        if (mine === latest.current) setFailed(false)
      },
      () => {
        if (mine === latest.current) setFailed(true)
      },
    )
  }

  function onKeyDown(event: KeyboardEvent, index: number) {
    const step = event.key === 'ArrowRight' || event.key === 'ArrowDown' ? 1 : event.key === 'ArrowLeft' || event.key === 'ArrowUp' ? -1 : 0
    if (step === 0) return
    event.preventDefault()
    const target = (index + step + options.length) % options.length
    buttons.current[target]?.focus()
    choose(options[target].theme)
  }

  return (
    <div className="theme-switch">
      <div role="radiogroup" aria-label="Theme" className="seg seg--icons">
        {options.map((o, i) => (
          <button
            key={o.theme}
            ref={(el) => {
              buttons.current[i] = el
            }}
            type="button"
            role="radio"
            aria-checked={theme === o.theme}
            aria-label={o.label}
            title={o.label}
            tabIndex={theme === o.theme ? 0 : -1}
            onClick={() => choose(o.theme)}
            onKeyDown={(e) => onKeyDown(e, i)}
          >
            <Icon name={o.icon} />
          </button>
        ))}
      </div>
      {failed ? <p role="alert" className="theme-error">The theme was not saved.</p> : null}
    </div>
  )
}
