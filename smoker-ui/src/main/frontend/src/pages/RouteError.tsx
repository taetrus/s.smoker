import { isRouteErrorResponse, useRouteError } from 'react-router'
import { Page } from '../components/Page.tsx'
import { PageState } from '../components/PageState.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { ApiFailure } from '../api.ts'

/** The error element of a route. `bar` is false where a layout above already shows the top bar. */
export function RouteError({ bar = true }: { bar?: boolean }) {
  const error = useRouteError()
  const shown = isRouteErrorResponse(error) ? new Error(`${error.status} ${error.statusText}`) : error
  if (shown instanceof ApiFailure && shown.status === 401) {
    return (
      <>
        {bar ? <TopBar crumbs={[]} /> : null}
        <Page title="This page needs the link of the server">
          <p className="hint">Start the ui command again, or copy the line that starts with "ui:" from its terminal.</p>
        </Page>
      </>
    )
  }
  return (
    <>
      {bar ? <TopBar crumbs={[]} /> : null}
      <Page title={shown instanceof ApiFailure && shown.status === 404 ? 'Not found' : 'Problem'}>
        <PageState.Failure error={shown} />
      </Page>
    </>
  )
}

export function NotFoundPage() {
  return (
    <>
      <TopBar crumbs={[]} />
      <Page title="Not found">
        <PageState.Failure error={new Error('This page does not exist.')} />
      </Page>
    </>
  )
}
