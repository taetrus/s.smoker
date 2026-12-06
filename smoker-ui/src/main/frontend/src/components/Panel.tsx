import { useId, type ReactNode, type Ref } from 'react'

/**
 * A region of the workplace with a head of 36 px. The body scrolls alone.
 * `foot`: a last row below the body that does not scroll (the message line of the record page).
 * `headingRef`: the heading can then take the focus (tabindex -1), for a focus that has no other place to go.
 * `level` `label`: the head is a label and not a heading, for a panel before the h1 of the page (a workbench). The region
 * keeps its name, so the heading order starts at the h1 (audit 2026-12-06).
 */
export function Panel({ id: domId, label, level = 2, count, actions, className, headingRef, foot, children }: {
  /** The id of the section, for a link to it. */
  id?: string
  label: ReactNode
  level?: 1 | 2 | 'label'
  count?: ReactNode
  actions?: ReactNode
  className?: string
  headingRef?: Ref<HTMLHeadingElement>
  foot?: ReactNode
  children: ReactNode
}) {
  const id = useId()
  const Heading = level === 1 ? 'h1' : level === 2 ? 'h2' : 'div'
  return (
    <section id={domId} className={className ? `panel ${className}` : 'panel'} aria-labelledby={id}>
      <div className="ph">
        {/* The label and the count are one item with no space between them, so the count stays on the line of the last word. */}
        <span className="ph__t">
          <Heading id={id} className="cap" ref={headingRef} tabIndex={headingRef ? -1 : undefined}>{label}</Heading>
          {count !== undefined && count !== null ? <span className="count">{count}</span> : null}
        </span>
        <span className="spacer" />
        {actions}
      </div>
      <div className="pb">{children}</div>
      {foot}
    </section>
  )
}
