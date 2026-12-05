import { type ReactNode } from 'react'
import { isRouteErrorResponse, useRouteError } from 'react-router'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { ApiFailure } from '../api.ts'
import { useTitle } from '../lib/useTitle.ts'

/** One panel with the problem. `standalone`: the error replaces the whole frame, so the page brings its own `main`. */
function ErrorPanel({ title, standalone, children }: { title: string; standalone?: boolean; children: ReactNode }) {
  useTitle(title)
  const page = (
    <div className="solo">
      <Panel level={1} label={title}>
        {children}
      </Panel>
    </div>
  )
  return standalone ? (
    <main id="main" className="frame">
      {page}
    </main>
  ) : (
    page
  )
}

/** The error element of a route. `standalone` is true where no frame (top bar and `main`) is above it. */
export function RouteError({ standalone = false }: { standalone?: boolean }) {
  const error = useRouteError()
  const shown = isRouteErrorResponse(error) ? new Error(`${error.status} ${error.statusText}`) : error
  if (shown instanceof ApiFailure && shown.status === 401) {
    return (
      <ErrorPanel title="This page needs the link of the server" standalone={standalone}>
        <p className="hint pad">Start the ui command again, or copy the line that starts with "ui:" from its terminal.</p>
      </ErrorPanel>
    )
  }
  return (
    <ErrorPanel title={shown instanceof ApiFailure && shown.status === 404 ? 'Not found' : 'Problem'} standalone={standalone}>
      <PageState.Failure error={shown} />
    </ErrorPanel>
  )
}

export function NotFoundPage() {
  return (
    <ErrorPanel title="Not found">
      <PageState.Failure error={new Error('This page does not exist.')} />
    </ErrorPanel>
  )
}
