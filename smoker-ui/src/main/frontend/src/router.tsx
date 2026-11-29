import type { RouteObject } from 'react-router'
import {
  getNames,
  getRun,
  getRunScenario,
  getRunStep,
  getRuns,
  getScenario,
  getScenarioStep,
  getScenarios,
  getSession,
  getSessions,
} from './api.ts'
import { PageState } from './components/PageState.tsx'
import { Page } from './components/Page.tsx'
import {
  NamesPage,
  ScenarioPage,
  ScenariosPage,
  ScenarioStepPage,
} from './pages/placeholders.tsx'
import { RunPage } from './pages/Run.tsx'
import { RUN_ROUTE, RunRoute } from './pages/RunRoute.tsx'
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
        errorElement: <RouteError />,
        children: [
          {
            element: <SessionLayout />,
            children: [
              { index: true, element: <OverviewPage />, errorElement: <RouteError bar={false} /> },
              {
                path: 'scenarios',
                loader: (a: Args) => getScenarios(p(a, 'id')),
                element: <ScenariosPage />,
                errorElement: <RouteError bar={false} />,
              },
              {
                path: 'names',
                loader: (a: Args) => getNames(p(a, 'id')),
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
            element: <ScenarioPage />,
            errorElement: <RouteError />,
          },
          {
            path: 'scenarios/:key/:stepId',
            loader: (a: Args) => getScenarioStep(p(a, 'id'), p(a, 'key'), p(a, 'stepId')),
            element: <ScenarioStepPage />,
            errorElement: <RouteError />,
          },
          {
            path: 'runs/:runId',
            id: RUN_ROUTE,
            loader: (a: Args) => getRun(p(a, 'id'), p(a, 'runId')),
            element: <RunRoute />,
            errorElement: <RouteError />,
            children: [
              { index: true, element: <RunPage /> },
              {
                path: ':key',
                loader: (a: Args) => getRunScenario(p(a, 'id'), p(a, 'runId'), p(a, 'key')),
                element: <RunScenarioPage />,
                errorElement: <RouteError />,
              },
              {
                path: ':key/:stepId',
                loader: (a: Args) => getRunStep(p(a, 'id'), p(a, 'runId'), p(a, 'key'), p(a, 'stepId')),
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
