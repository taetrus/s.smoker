import type { ReactNode } from 'react'
import { AlertMark } from './StatusMark.tsx'
import { paths } from '../lib/paths.ts'
import { withoutPrefix } from '../lib/text.ts'

function messageOf(error: unknown): string {
  if (error instanceof Error && error.message !== '') return withoutPrefix(error.message)
  return 'Something went wrong.'
}

/** Grey lines in the form of rows. No spinner. */
function Loading() {
  return (
    <div className="loading" role="status" aria-busy="true" aria-label="Loading">
      <div className="sk sk--w46" />
      <div className="sk sk--w72" />
      <div className="sk sk--w64" />
      <div className="sk sk--w72" />
    </div>
  )
}

/** The problem and the action. A plain link, so it works also when the router itself failed. */
function Failure({ error }: { error: unknown }) {
  return (
    <div className="arow arow--fail" role="alert">
      <AlertMark kind="fail" />
      <span className="arow__text">{messageOf(error)}</span>
      <a className="btn btn--plain" href={paths.home}>
        Back to sessions
      </a>
    </div>
  )
}

/** No data: a title, a text and one action. */
function Empty({ title, action, children }: { title: string; action?: ReactNode; children?: ReactNode }) {
  return (
    <div className="empty">
      <p className="empty__title">{title}</p>
      {children ? <p className="empty__text">{children}</p> : null}
      {action}
    </div>
  )
}

export const PageState = { Loading, Failure, Empty }
