import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { Icon } from './Icon.tsx'
import { isFailing, Status, type StatusValue } from './Status.tsx'

/** A list of rows. Its children are `RowLink` or `Fold`, and each makes one `li`. */
export function Rows({ boxed, children }: { boxed?: boolean; children: ReactNode }) {
  return <ul className={boxed ? 'rows rows--boxed' : 'rows'}>{children}</ul>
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
        {fact ? <span className="fact">{fact}</span> : <span />}
        <Icon name="right" />
      </Link>
    </li>
  )
}

/** One line that opens to a list of rows. Closed at the start. */
export function Fold({
  status,
  label,
  fact,
  children,
}: {
  status: StatusValue
  label: ReactNode
  fact: ReactNode
  children: ReactNode
}) {
  return (
    <li>
      <details className="fold">
        <summary className="row">
          <Status value={status} />
          <span className="name">{label}</span>
          <span className="fact">{fact}</span>
          <Icon name="right" className="chev" />
        </summary>
        <ul className="fold__list">{children}</ul>
      </details>
    </li>
  )
}
