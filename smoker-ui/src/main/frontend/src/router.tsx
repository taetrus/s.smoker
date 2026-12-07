import type { RouteObject } from 'react-router'
import type { Builds } from './types.ts'
import {
  getNames,
  getRun,
  getRunStep,
  getScenarioEdit,
  getRuns,
  getScenario,
  getScenarioStep,
  getScenarios,
  getBuilds,
  getSession,
  getSessions,
} from './api.ts'
import { PageState } from './components/PageState.tsx'
import { Panel } from './components/Panel.tsx'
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
import { loadWorkplace, WorkplacePage } from './pages/Workplace.tsx'
import { NotFoundPage, RouteError } from './pages/RouteError.tsx'
import { SESSION_ROUTE, SessionLayout, SessionRoute } from './pages/SessionLayout.tsx'
import { Shell } from './pages/Shell.tsx'
import { reloadFor } from './lib/reload.ts'

// Router decodes the params, so a loader gets the exact key and api.ts encodes it once.
type Args = { params: Record<string, string | undefined> }
/** The session and its builds. A failed read of the builds gives a list without a token: the pages show no select. */
const NO_BUILDS: Builds = { token: false, list: [] }
const loadSession = async (id: string) => {
  const [detail, builds] = await Promise.all([getSession(id), getBuilds(id).catch(() => NO_BUILDS)])
  return { ...detail, builds: Array.isArray(builds.list) ? builds : NO_BUILDS }
}
const p = (args: Args, name: string) => args.params[name] as string

const loading = (
  <div className="solo">
    <Panel level={1} label="Loading">
      <PageState.Loading />
    </Panel>
  </div>
)

/** The run is loaded for the pages below it. A failure does not throw: the scenario and the step page have their own data. */
async function loadRun(id: string, runId: string): Promise<RunData> {
  try {
    return { run: await getRun(id, runId) }
  } catch (error) {
    return { error }
  }
}

/**
 * All routes of the UI. A test makes `createMemoryRouter(routes)`.
 * Pages that a user opens seldom (new session, editor, Names, Settings, record page) load as their own chunk (`lazy`).
 * The server serves each chunk below `/assets/` like the main script: no token, same origin (CSP `default-src 'self'`).
 */
export const routes: RouteObject[] = [
  {
    path: '/',
    element: <Shell />,
    hydrateFallbackElement: loading,
    errorElement: <RouteError standalone />,
    children: [
      { index: true, loader: () => getSessions(), element: <HomePage />, errorElement: <RouteError /> },
      { path: 'sessions/new', lazy: async () => ({ Component: (await import('./pages/NewSession.tsx')).NewSessionPage }) },
      {
        path: 'sessions/:id',
        id: SESSION_ROUTE,
        element: <SessionRoute />,
        loader: (a: Args) => loadSession(p(a, 'id')),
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
                errorElement: <RouteError />,
              },
              {
                // The scenario workbench (spec section 10): panel 1 here, panel 2 from `:key`, panel 3 from its children.
                path: 'scenarios',
                id: SCENARIOS_ROUTE,
                loader: (a: Args) => getScenarios(p(a, 'id')),
                shouldRevalidate: reloadScenarios,
                element: <ScenarioWorkbench />,
                errorElement: <RouteError />,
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
                    lazy: async () => {
                      const m = await import('./pages/ScenarioEditPanels.tsx')
                      return { Component: m.ScenarioEditPanels, shouldRevalidate: m.reloadEditor }
                    },
                    errorElement: <ScenarioError />,
                  },
                ],
              },
              {
                path: 'names',
                loader: (a: Args) => getNames(p(a, 'id')),
                shouldRevalidate: reloadFor(['id']),
                lazy: async () => ({ Component: (await import('./pages/Names.tsx')).NamesPage }),
                errorElement: <RouteError />,
              },
              {
                path: 'runs',
                loader: (a: Args) => getRuns(p(a, 'id')),
                shouldRevalidate: reloadFor(['id']),
                element: <RunsPage />,
                errorElement: <RouteError />,
              },
              { path: 'settings', lazy: async () => ({ Component: (await import('./pages/Settings.tsx')).SettingsPage }), errorElement: <RouteError /> },
            ],
          },
          // The record page has no loader: the event stream gives its state (a GET can say 404 at the start of a recording).
          { path: 'record', lazy: async () => ({ Component: (await import('./pages/Record.tsx')).RecordPage }), errorElement: <RouteError /> },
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
