import { useId, type ReactNode, type Ref } from 'react'

/**
 * A region of the workplace with a head of 36 px. The body scrolls alone.
 * `foot`: a last row below the body that does not scroll (the message line of the record page).
 * `headingRef`: the heading can then take the focus (tabindex -1), for a focus that has no other place to go.
 */
export function Panel({ id: domId, label, level = 2, count, actions, className, headingRef, foot, children }: {
  /** The id of the section, for a link to it. */
  id?: string
  label: ReactNode
  level?: 1 | 2
  count?: ReactNode
  actions?: ReactNode
  className?: string
  headingRef?: Ref<HTMLHeadingElement>
  foot?: ReactNode
  children: ReactNode
}) {
  const id = useId()
  const Heading = level === 1 ? 'h1' : 'h2'
  return (
    <section id={domId} className={className ? `panel ${className}` : 'panel'} aria-labelledby={id}>
      <div className="ph">
        <Heading id={id} className="cap" ref={headingRef} tabIndex={headingRef ? -1 : undefined}>{label}</Heading>
        {count !== undefined && count !== null ? <span className="count">{count}</span> : null}
        <span className="spacer" />
        {actions}
      </div>
      <div className="pb">{children}</div>
      {foot}
    </section>
  )
}
