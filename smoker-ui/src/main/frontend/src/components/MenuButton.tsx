import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode, type Ref } from 'react'
import { Link } from 'react-router'

/** An entry is a link (`to`) or an action (`onSelect`, F-38: the menu `More` of a scenario). */
export type MenuEntry = { key: string; label: ReactNode; to?: string; onSelect?: () => void; current?: boolean; className?: string }

/**
 * A button that opens a list of links (role `menu`). The first entry gets the focus; the arrow keys, Home and End move it.
 * Escape and a click outside close the list and give the focus back to the button; Tab closes it and moves on.
 * An action entry closes the list and calls `onSelect`; the focus is then the business of the caller (`buttonRef`).
 */
export function MenuButton({ label, className, entries, onOpen, disabled, buttonRef }: {
  label: ReactNode
  className?: string
  entries: MenuEntry[]
  onOpen?: () => void
  disabled?: boolean
  buttonRef?: Ref<HTMLButtonElement>
}) {
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)
  const button = useRef<HTMLButtonElement>(null)
  const list = useRef<HTMLUListElement>(null)
  const id = useId()
  const items = () => Array.from(list.current?.querySelectorAll<HTMLElement>('[role="menuitem"]') ?? [])

  useEffect(() => {
    if (!open) return
    items()[0]?.focus()
    function outside(event: PointerEvent) {
      if (root.current?.contains(event.target as Node)) return
      setOpen(false)
      // A click on another control keeps its focus. A click on the page (the body, or `main`, which takes the focus for the
      // skip link) gives the focus back to the button.
      window.setTimeout(() => {
        const active = document.activeElement
        if (!active || active === document.body || active.id === 'main') button.current?.focus()
      })
    }
    document.addEventListener('pointerdown', outside)
    return () => document.removeEventListener('pointerdown', outside)
  }, [open])

  function toggle() {
    if (!open) onOpen?.()
    setOpen(!open)
  }

  function close() {
    setOpen(false)
    button.current?.focus()
  }

  function onKeyDown(event: KeyboardEvent) {
    if (!open) {
      if (event.key === 'ArrowDown' && event.target === button.current) {
        event.preventDefault()
        toggle()
      }
      return
    }
    if (event.key === 'Escape') {
      event.preventDefault()
      close()
      return
    }
    if (event.key === 'Tab') {
      setOpen(false)
      return
    }
    const all = items()
    const at = all.indexOf(document.activeElement as HTMLElement)
    const next =
      event.key === 'ArrowDown' ? (at + 1) % all.length
      : event.key === 'ArrowUp' ? (at - 1 + all.length) % all.length
      : event.key === 'Home' ? 0
      : event.key === 'End' ? all.length - 1
      : -1
    if (next < 0 || all.length === 0) return
    event.preventDefault()
    all[next].focus()
  }

  return (
    <div className="menubutton" ref={root} onKeyDown={onKeyDown}>
      <button
        ref={(node) => {
          button.current = node
          if (typeof buttonRef === 'function') buttonRef(node)
          else if (buttonRef) (buttonRef as { current: HTMLButtonElement | null }).current = node
        }}
        id={id}
        disabled={disabled}
        type="button"
        className={className}
        aria-haspopup="menu"
        aria-expanded={open}
        onClick={toggle}
      >
        {label}
      </button>
      {open ? (
        <ul className="menu" role="menu" aria-labelledby={id} ref={list}>
          {entries.map((entry) => (
            <li key={entry.key} role="none">
              {entry.onSelect ? (
                <button
                  type="button"
                  role="menuitem"
                  tabIndex={-1}
                  className={entry.className}
                  onClick={() => {
                    setOpen(false)
                    entry.onSelect?.()
                  }}
                >
                  {entry.label}
                </button>
              ) : (
                <Link
                  role="menuitem"
                  to={entry.to ?? ''}
                  tabIndex={-1}
                  className={entry.className}
                  aria-current={entry.current ? 'page' : undefined}
                  onClick={() => setOpen(false)}
                >
                  {entry.label}
                </Link>
              )}
            </li>
          ))}
        </ul>
      ) : null}
    </div>
  )
}
