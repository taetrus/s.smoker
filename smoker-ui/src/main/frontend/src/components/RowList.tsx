import { useEffect, useRef, type ReactNode } from 'react'
import { Link } from 'react-router'
import { StatusMark, type StatusValue } from './StatusMark.tsx'
import { scrollRowIntoView } from '../lib/scroll.ts'

export function RowList({ label, children }: { label: string; children: ReactNode }) {
  return (
    <nav aria-label={label}>
      <ul className="rl">{children}</ul>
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
