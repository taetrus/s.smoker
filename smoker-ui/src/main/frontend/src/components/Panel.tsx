import { useId, type ReactNode } from 'react'

/** A region of the workplace with a head of 36 px. The body scrolls alone. */
export function Panel({ id: domId, label, level = 2, count, actions, className, children }: {
  /** The id of the section, for a link to it. */
  id?: string
  label: ReactNode
  level?: 1 | 2
  count?: ReactNode
  actions?: ReactNode
  className?: string
  children: ReactNode
}) {
  const id = useId()
  const Heading = level === 1 ? 'h1' : 'h2'
  return (
    <section id={domId} className={className ? `panel ${className}` : 'panel'} aria-labelledby={id}>
      <div className="ph">
        <Heading id={id} className="cap">{label}</Heading>
        {count !== undefined && count !== null ? <span className="count">{count}</span> : null}
        <span className="spacer" />
        {actions}
      </div>
      <div className="pb">{children}</div>
    </section>
  )
}
