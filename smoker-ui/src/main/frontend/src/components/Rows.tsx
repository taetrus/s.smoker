import { type ReactNode, useState } from 'react'
import { Link } from 'react-router'
import { Icon } from './Icon.tsx'
import { isFailing, Status, type StatusValue } from './Status.tsx'

/** A list of rows. `wide` makes the status column wider, for a long status word. Its children are `RowLink` or `Fold`, and each makes one `li`. */
export function Rows({ boxed, wide, children }: { boxed?: boolean; wide?: boolean; children: ReactNode }) {
  const classes = ['rows', boxed ? 'rows--boxed' : '', wide ? 'rows--wide' : ''].filter(Boolean).join(' ')
  return <ul className={classes}>{children}</ul>
}

/** A row: a status, a name with an optional second line, one fact, and an arrow. */
export function RowLink({
  to,
  status,
  name,
  sub,
  fact,
}: {
  to: string
  status?: StatusValue
  name: ReactNode
  sub?: ReactNode
  fact?: ReactNode
}) {
  return (
    <li>
      <Link className={isFailing(status) ? 'row row--fail' : status ? 'row' : 'row row--plain'} to={to}>
        {status ? <Status value={status} /> : null}
        <span className="name">
          <b>{name}</b>
          {sub ? <small>{sub}</small> : null}
        </span>
        <span className="fact">{fact}</span>
        <Icon name="right" />
      </Link>
    </li>
  )
}

/** A row that is not a link (a scenario that is not done yet). It has the same columns as `RowLink`, so the facts line up. */
export function RowStatic({
  status,
  name,
  sub,
  fact,
}: {
  status: StatusValue
  name: ReactNode
  sub?: ReactNode
  fact?: ReactNode
}) {
  return (
    <li>
      <div className="row row--static">
        <Status value={status} />
        <span className="name">
          <b>{name}</b>
          {sub ? <small>{sub}</small> : null}
        </span>
        <span className="fact">{fact}</span>
      </div>
    </li>
  )
}

/** One line that opens to a list of rows. Closed at the start. */
export function Fold({
  status,
  label,
  fact,
  openFact,
  children,
}: {
  status: StatusValue
  label: ReactNode
  fact: ReactNode
  /** The fact while the fold is open (`Hide` for a `Show` fold). Default: the same as `fact`. */
  openFact?: ReactNode
  children: ReactNode
}) {
  const [open, setOpen] = useState(false)
  return (
    <li>
      <details className="fold" onToggle={(event) => setOpen(event.currentTarget.open)}>
        <summary className="row">
          <Status value={status} />
          <span className="name">{label}</span>
          <span className="fact">{open && openFact !== undefined ? openFact : fact}</span>
          <Icon name="right" className="chev" />
        </summary>
        <ul className="fold__list">{children}</ul>
      </details>
    </li>
  )
}
