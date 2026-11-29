import { type ReactNode, useEffect } from 'react'

/** The main area of a page: the h1 title (text or text with a status), a line of meta text, the content. */
export function Page({
  title,
  documentTitle,
  meta,
  children,
}: {
  title: ReactNode
  /** The browser tab title. Default: `title` when it is a string. */
  documentTitle?: string
  meta?: ReactNode
  children?: ReactNode
}) {
  const tabTitle = documentTitle ?? (typeof title === 'string' ? title : undefined)
  useEffect(() => {
    document.title = tabTitle ? `${tabTitle} - s.smoker` : 's.smoker'
  }, [tabTitle])
  return (
    <main className="page">
      <h1 className="title">{title}</h1>
      {meta ? <p className="meta">{meta}</p> : null}
      {children}
    </main>
  )
}
