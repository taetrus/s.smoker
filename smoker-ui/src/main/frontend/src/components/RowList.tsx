import { useEffect, useLayoutEffect, useRef, type FocusEvent, type KeyboardEvent, type ReactNode } from 'react'
import { Link } from 'react-router'
import { StatusMark, type StatusValue } from './StatusMark.tsx'
import { scrollRowIntoView } from '../lib/scroll.ts'

const rowLinks = (list: HTMLUListElement) => [...list.querySelectorAll<HTMLAnchorElement>(':scope > li > a.r__main')]

/** Makes `stop` the one row link of the list in the Tab order. */
function setStop(links: HTMLAnchorElement[], stop: HTMLAnchorElement | undefined) {
  for (const link of links) link.tabIndex = link === stop ? 0 : -1
}

/**
 * A list of rows. The list is one Tab stop (the row with the focus, else the selected row, else the first row); the
 * arrow keys, Home and End move the focus inside it. A list of 200 steps so gives one stop, not 200 (audit 2026-12-08).
 * A button of a row (`actions`) stays in the Tab order.
 */
export function RowList({ label, children }: { label: string; children: ReactNode }) {
  const list = useRef<HTMLUListElement>(null)
  // After each render: the rows or the selection can have changed. No dependency list on purpose.
  useLayoutEffect(() => {
    if (!list.current) return
    const links = rowLinks(list.current)
    const focused = links.find((l) => l === document.activeElement)
    setStop(links, focused ?? links.find((l) => l.getAttribute('aria-current') === 'true') ?? links[0])
  })

  function onFocus(event: FocusEvent<HTMLUListElement>) {
    const links = rowLinks(event.currentTarget)
    const row = links.find((l) => l === (event.target as Element))
    if (row) setStop(links, row)
  }

  function onKeyDown(event: KeyboardEvent<HTMLUListElement>) {
    const links = rowLinks(event.currentTarget)
    const at = links.findIndex((l) => l === (event.target as Element))
    if (at < 0) return
    const next =
      event.key === 'ArrowDown' ? Math.min(at + 1, links.length - 1)
      : event.key === 'ArrowUp' ? Math.max(at - 1, 0)
      : event.key === 'Home' ? 0
      : event.key === 'End' ? links.length - 1
      : -1
    if (next < 0) return
    event.preventDefault()
    links[next].focus()
  }

  return (
    <nav aria-label={label}>
      <ul className="rl" ref={list} onFocus={onFocus} onKeyDown={onKeyDown}>
        {children}
      </ul>
    </nav>
  )
}

/**
 * One row. With `to` the content is a link; `selected` is the only source of `aria-current`. `className` adds to the classes of the row.
 * `markLabel`: the mark is an image named by the status text, for a row whose text does not say the status.
 */
export function Row({ to, mark, markLabel, id, name, sub, value, selected, quiet, failing, actions, className }: {
  to?: string
  mark?: StatusValue
  markLabel?: boolean
  id?: string
  name: ReactNode
  sub?: ReactNode
  value?: ReactNode
  selected?: boolean
  quiet?: boolean
  failing?: boolean
  actions?: ReactNode
  className?: string
}) {
  const item = useRef<HTMLLIElement>(null)
  useEffect(() => {
    if (selected) scrollRowIntoView(item.current)
  }, [selected])
  const content = (
    <>
      {mark ? <StatusMark value={mark} label={markLabel} /> : null}
      {id ? <span className="r__id">{id}</span> : null}
      <span className="r__name">
        {name}
        {sub ? <small title={typeof sub === 'string' ? sub : undefined}>{sub}</small> : null}
      </span>
      {value ? <span className="r__value">{value}</span> : null}
    </>
  )
  const props = { className: 'r__main', ...(selected ? { 'aria-current': 'true' as const } : {}) }
  const classes = ['r', selected && 'r--sel', quiet && 'r--quiet', failing && 'r--fail', className].filter(Boolean).join(' ')
  return (
    <li ref={item} className={classes}>
      {to ? <Link to={to} {...props}>{content}</Link> : <div {...props}>{content}</div>}
      {actions ? <span className="r__actions">{actions}</span> : null}
    </li>
  )
}
