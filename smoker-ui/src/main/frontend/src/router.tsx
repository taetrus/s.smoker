import type { RouteObject } from 'react-router'
import {
  getNames,
  getRun,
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
import { reloadEditor, ScenarioEditPanels } from './pages/ScenarioEditPanels.tsx'
import { ScenarioError, ScenarioFacts, ScenarioPanels, SCENARIO_ROUTE } from './pages/ScenarioPanels.tsx'
import { ScenarioStepDetail, ScenarioStepError } from './pages/ScenarioStepDetail.tsx'
import { reloadScenarios, ScenarioIndex, ScenarioWorkbench, SCENARIOS_ROUTE } from './pages/ScenarioWorkbench.tsx'
import { RunPage } from './pages/Run.tsx'
import { RUN_ROUTE, RunRoute, type RunData } from './pages/RunRoute.tsx'
import { RunScenarioFacts } from './pages/RunScenarioFacts.tsx'
import { RunsPage } from './pages/Runs.tsx'
import { RunStepDetail, RunStepError } from './pages/RunStepDetail.tsx'
import { RunIndex } from './pages/RunWorkbench.tsx'
import { HomePage } from './pages/Home.tsx'
import { NewSessionPage } from './pages/NewSession.tsx'
import { SettingsPage } from './pages/Settings.tsx'
import { loadWorkplace, WorkplacePage } from './pages/Workplace.tsx'
import { NotFoundPage, RouteError } from './pages/RouteError.tsx'
import { SESSION_ROUTE, SessionLayout, SessionRoute } from './pages/SessionLayout.tsx'
import { Shell } from './pages/Shell.tsx'
import { reloadFor } from './lib/reload.ts'

// Router decodes the params, so a loader gets the exact key and api.ts encodes it once.
type Args = { params: Record<string, string | undefined> }
const p = (args: Args, name: string) => args.params[name] as string

const loading = (
  <Page title="Loading">
    <PageState.Loading />
  </Page>
)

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
      { index: true, loader: () => getSessions(), element: <HomePage />, errorElement: <RouteError bar={false} /> },
      { path: 'sessions/new', element: <NewSessionPage /> },
      {
        path: 'sessions/:id',
        id: SESSION_ROUTE,
        element: <SessionRoute />,
        loader: (a: Args) => getSession(p(a, 'id')),
        shouldRevalidate: reloadFor(['id']),
        errorElement: <RouteError />,
        children: [
          {
            element: <SessionLayout />,
            children: [
              {
                index: true,
                loader: (a: Args) => loadWorkplace(p(a, 'id')),
                shouldRevalidate: reloadFor(['id']),
                element: <WorkplacePage />,
                errorElement: <RouteError bar={false} />,
              },
              {
                // The scenario workbench (spec section 10): panel 1 here, panel 2 from `:key`, panel 3 from its children.
                path: 'scenarios',
                id: SCENARIOS_ROUTE,
                loader: (a: Args) => getScenarios(p(a, 'id')),
                shouldRevalidate: reloadScenarios,
                element: <ScenarioWorkbench />,
                errorElement: <RouteError bar={false} />,
                children: [
                  { index: true, element: <ScenarioIndex /> },
                  {
                    path: ':key',
                    id: SCENARIO_ROUTE,
                    loader: (a: Args) => getScenario(p(a, 'id'), p(a, 'key')),
                    shouldRevalidate: reloadFor(['id', 'key']),
                    element: <ScenarioPanels />,
                    errorElement: <ScenarioError />,
                    children: [
                      { index: true, element: <ScenarioFacts /> },
                      {
                        path: ':stepId',
                        loader: (a: Args) => getScenarioStep(p(a, 'id'), p(a, 'key'), p(a, 'stepId')),
                        shouldRevalidate: reloadFor(['id', 'key', 'stepId']),
                        element: <ScenarioStepDetail />,
                        errorElement: <ScenarioStepError />,
                      },
                    ],
                  },
                  {
                    // Edit mode (spec section 10.2): panels 2 and 3. A static `edit` ranks before `:key/:stepId`.
                    path: ':key/edit',
                    loader: (a: Args) => getScenarioEdit(p(a, 'id'), p(a, 'key')),
                    shouldRevalidate: reloadEditor,
                    element: <ScenarioEditPanels />,
                    errorElement: <ScenarioError />,
                  },
                ],
              },
              {
                path: 'names',
                loader: (a: Args) => getNames(p(a, 'id')),
                shouldRevalidate: reloadFor(['id']),
                element: <NamesPage />,
                errorElement: <RouteError bar={false} />,
              },
              {
                path: 'runs',
                loader: (a: Args) => getRuns(p(a, 'id')),
                shouldRevalidate: reloadFor(['id']),
                element: <RunsPage />,
                errorElement: <RouteError bar={false} />,
              },
              { path: 'settings', element: <SettingsPage />, errorElement: <RouteError bar={false} /> },
            ],
          },
          // The record page has no loader: the event stream gives its state (a GET can say 404 at the start of a recording).
          { path: 'record', element: <RecordPage />, errorElement: <RouteError /> },
          {
            path: 'runs/:runId',
            id: RUN_ROUTE,
            loader: (a: Args) => loadRun(p(a, 'id'), p(a, 'runId')),
            shouldRevalidate: reloadFor(['id', 'runId']),
            element: <RunRoute />,
            errorElement: <RouteError />,
            children: [
              {
                // The workbench: panels 1 and 2 from the run, panel 3 from the child route (spec section 9).
                element: <RunPage />,
                errorElement: <RouteError />,
                children: [
                  { index: true, element: <RunIndex /> },
                  { path: ':key', element: <RunScenarioFacts /> },
                  {
                    path: ':key/:stepId',
                    loader: (a: Args) => getRunStep(p(a, 'id'), p(a, 'runId'), p(a, 'key'), p(a, 'stepId')),
                    shouldRevalidate: reloadFor(['id', 'runId', 'key', 'stepId']),
                    element: <RunStepDetail />,
                    errorElement: <RunStepError />,
                  },
                ],
              },
            ],
          },
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
