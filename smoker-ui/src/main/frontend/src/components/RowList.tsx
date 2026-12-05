import { useEffect, useRef, type ReactNode } from 'react'
import { Link } from 'react-router'
import { StatusMark, type StatusValue } from './StatusMark.tsx'

export function RowList({ label, children }: { label: string; children: ReactNode }) {
  return (
    <nav aria-label={label}>
      <ul className="rl">{children}</ul>
    </nav>
  )
}

/** One row. With `to` the content is a link; `selected` is the only source of `aria-current`. `className` adds to the classes of the row. */
export function Row({ to, mark, id, name, sub, value, selected, quiet, failing, actions, className }: {
  to?: string
  mark?: StatusValue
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
    if (selected) item.current?.scrollIntoView?.({ block: 'nearest' })
  }, [selected])
  const content = (
    <>
      {mark ? <StatusMark value={mark} /> : null}
      {id ? <span className="r__id">{id}</span> : null}
      <span className="r__name">
        {name}
        {sub ? <small>{sub}</small> : null}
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
