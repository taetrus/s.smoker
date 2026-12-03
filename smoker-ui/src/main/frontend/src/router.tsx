import type { RouteObject, ShouldRevalidateFunctionArgs } from 'react-router'
import {
  getNames,
  getRun,
  getRunScenario,
  getRunStep,
  getScenarioEdit,
  getRuns,
  getScenario,
  getScenarioStep,
  getScenarios,
  getSession,
  getSessions,
} from './api.ts'
import { PageState } from './components/PageState.tsx'
import { Page } from './components/Page.tsx'
import { NamesPage } from './pages/Names.tsx'
import { RecordPage } from './pages/Record.tsx'
import { ScenarioEditPage } from './pages/ScenarioEdit.tsx'
import { ScenarioPage } from './pages/Scenario.tsx'
import { ScenariosPage } from './pages/Scenarios.tsx'
import { ScenarioStepPage } from './pages/ScenarioStep.tsx'
import { RunPage } from './pages/Run.tsx'
import { RUN_ROUTE, RunRoute, type RunData } from './pages/RunRoute.tsx'
import { RunScenarioPage } from './pages/RunScenario.tsx'
import { RunsPage } from './pages/Runs.tsx'
import { RunStepPage } from './pages/RunStep.tsx'
import { HomePage } from './pages/Home.tsx'
import { NewSessionPage } from './pages/NewSession.tsx'
import { OverviewPage } from './pages/Overview.tsx'
import { SettingsPage } from './pages/Settings.tsx'
import { NotFoundPage, RouteError } from './pages/RouteError.tsx'
import { SESSION_ROUTE, SessionLayout, SessionRoute } from './pages/SessionLayout.tsx'
import { Shell } from './pages/Shell.tsx'

// Router decodes the params, so a loader gets the exact key and api.ts encodes it once.
type Args = { params: Record<string, string | undefined> }
const p = (args: Args, name: string) => args.params[name] as string

const loading = (
  <Page title="Loading">
    <PageState.Loading />
  </Page>
)

/**
 * A page loads its data again when the path changes, so a run that was started in a terminal shows when the user
 * opens the page again. A change of the query (the `?tab=` of the step page) loads nothing.
 * The same address (`revalidate()` after a save) keeps the default.
 */
function freshOnNewPath({ currentUrl, nextUrl, defaultShouldRevalidate }: ShouldRevalidateFunctionArgs) {
  if (currentUrl.pathname !== nextUrl.pathname) return true
  if (currentUrl.search !== nextUrl.search) return false
  return defaultShouldRevalidate
}

/** The run is loaded for the pages below it. A failure does not throw: the scenario and the step page have their own data. */
async function loadRun(id: string, runId: string): Promise<RunData> {
  try {
    return { run: await getRun(id, runId) }
  } catch (error) {
    return { error }
  }
}

/** All routes of the UI. A test makes `createMemoryRouter(routes)`. */
export const routes: RouteObject[] = [
  {
    path: '/',
    element: <Shell />,
    hydrateFallbackElement: loading,
    errorElement: <RouteError />,
    children: [
      { index: true, loader: () => getSessions(), element: <HomePage /> },
      { path: 'sessions/new', element: <NewSessionPage /> },
      {
        path: 'sessions/:id',
        id: SESSION_ROUTE,
        element: <SessionRoute />,
        loader: (a: Args) => getSession(p(a, 'id')),
        shouldRevalidate: freshOnNewPath,
        errorElement: <RouteError />,
        children: [
          {
            element: <SessionLayout />,
            children: [
              { index: true, element: <OverviewPage />, errorElement: <RouteError bar={false} /> },
              {
                path: 'scenarios',
                loader: (a: Args) => getScenarios(p(a, 'id')),
                shouldRevalidate: freshOnNewPath,
                element: <ScenariosPage />,
                errorElement: <RouteError bar={false} />,
              },
              {
                path: 'names',
                loader: (a: Args) => getNames(p(a, 'id')),
                shouldRevalidate: freshOnNewPath,
                element: <NamesPage />,
                errorElement: <RouteError bar={false} />,
              },
              {
                path: 'runs',
                loader: (a: Args) => getRuns(p(a, 'id')),
                element: <RunsPage />,
                errorElement: <RouteError bar={false} />,
              },
              { path: 'settings', element: <SettingsPage />, errorElement: <RouteError bar={false} /> },
            ],
          },
          {
            path: 'scenarios/:key',
            loader: (a: Args) => getScenario(p(a, 'id'), p(a, 'key')),
            shouldRevalidate: freshOnNewPath,
            element: <ScenarioPage />,
            errorElement: <RouteError />,
          },
          {
            path: 'scenarios/:key/edit',
            loader: (a: Args) => getScenarioEdit(p(a, 'id'), p(a, 'key')),
            shouldRevalidate: freshOnNewPath,
            element: <ScenarioEditPage />,
            errorElement: <RouteError />,
          },
          // The record page has no loader: the event stream gives its state (a GET can say 404 at the start of a recording).
          { path: 'record', element: <RecordPage />, errorElement: <RouteError /> },
          {
            path: 'scenarios/:key/:stepId',
            loader: (a: Args) => getScenarioStep(p(a, 'id'), p(a, 'key'), p(a, 'stepId')),
            shouldRevalidate: freshOnNewPath,
            element: <ScenarioStepPage />,
            errorElement: <RouteError />,
          },
          {
            path: 'runs/:runId',
            id: RUN_ROUTE,
            loader: (a: Args) => loadRun(p(a, 'id'), p(a, 'runId')),
            shouldRevalidate: freshOnNewPath,
            element: <RunRoute />,
            errorElement: <RouteError />,
            children: [
              { index: true, element: <RunPage />, errorElement: <RouteError /> },
              {
                path: ':key',
                loader: (a: Args) => getRunScenario(p(a, 'id'), p(a, 'runId'), p(a, 'key')),
                element: <RunScenarioPage />,
                errorElement: <RouteError />,
              },
              {
                path: ':key/:stepId',
                loader: (a: Args) => getRunStep(p(a, 'id'), p(a, 'runId'), p(a, 'key'), p(a, 'stepId')),
                shouldRevalidate: freshOnNewPath,
                element: <RunStepPage />,
                errorElement: <RouteError />,
              },
            ],
          },
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
