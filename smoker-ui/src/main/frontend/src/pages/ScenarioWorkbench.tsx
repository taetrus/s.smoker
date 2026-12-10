import { Link, matchPath, Navigate, Outlet, useLocation, useParams, useRouteLoaderData, type ShouldRevalidateFunctionArgs } from 'react-router'
import { AlertMark } from '../components/StatusMark.tsx'
import { CopyText } from '../components/CopyText.tsx'
import { Icon } from '../components/Icon.tsx'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { RecordNew } from '../components/RecordStart.tsx'
import { FilesUndoLine } from '../components/ScenarioActions.tsx'
import { RecordingLine } from '../components/RecordingLine.tsx'
import { Row, RowList } from '../components/RowList.tsx'
import { paths } from '../lib/paths.ts'
import { reloadFor } from '../lib/reload.ts'
import { shellSafe } from '../lib/shell.ts'
import { nameOf, plural } from '../lib/text.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { ScenarioSummary } from '../types.ts'
import { useSession } from './SessionLayout.tsx'

/** The id of the route that loads the list of the scenarios. */
export const SCENARIOS_ROUTE = 'scenarios'

export const useScenarios = () => useRouteLoaderData(SCENARIOS_ROUTE) as ScenarioSummary[]

/** Edit mode: the address `.../scenarios/<key>/edit` (a scenario with the key `edit` is not edit mode). */
const inEditor = (url: URL) => matchPath('/sessions/:id/scenarios/:key/edit', url.pathname) !== null

/**
 * The load rule of the list: the rule of `reloadFor(['id'])`, and also a move from a scenario back to the list
 * (the undo of a new scenario deletes it, and the list must not go to it again), and a move out of edit mode
 * (a save can change the number of steps and the goldens).
 */
export function reloadScenarios(args: ShouldRevalidateFunctionArgs): boolean {
  return (
    reloadFor(['id'])(args) ||
    (args.currentParams.key !== undefined && args.nextParams.key === undefined) ||
    (inEditor(args.currentUrl) && !inEditor(args.nextUrl))
  )
}

/** The folder path with the separator of the PC that made it. */
const inFolder = (dir: string, file: string) => `${dir}${dir.includes('\\') ? '\\' : '/'}${file}`

/** The location state after the undo of a new scenario. The index keeps it when it goes to the first scenario. */
const undoneOf = (state: unknown) => (state as { undone?: boolean } | null)?.undone === true

function Empty() {
  const { scenariosDir } = useSession()
  const file = inFolder(scenariosDir, '<name>.json')
  return (
    <div className="pad pempty-state">
      <PageState.Empty title="No scenario yet" action={<CopyText text={scenariosDir} label="Copy path" />}>
        This is the folder of the scenarios.{' '}
        {shellSafe(file) ? (
          <>
            To record one, run <code className="mono">record --scenario "{file}"</code> in a terminal on the PC of the application.
          </>
        ) : (
          'The path has a character that a shell can change. Write the record command by hand on the PC of the application.'
        )}
      </PageState.Empty>
    </div>
  )
}

/** The session files are damaged and the list is empty: the error of the server, not the empty state. */
const damaged = (list: ScenarioSummary[], summary: ReturnType<typeof useSession>['summary']) =>
  list.length === 0 && summary.state === 'invalid' && !summary.noScenario

/**
 * The scenario workbench (spec section 10): panel 1 the scenarios of the session, panels 2 and 3 from the child routes.
 * Without a scenario panel 1 is the only heading of level 1; else its head is a label, so the h1 of panel 2 is the first heading.
 */
export function ScenarioWorkbench() {
  const list = useScenarios()
  const { summary, record, scenarioFilesUndo } = useSession()
  const { key } = useParams()
  const undone = undoneOf(useLocation().state)
  return (
    <div className="wb swb">
      <Panel
        label="Scenarios"
        level={list.length === 0 ? 1 : 'label'}
        count={list.length}
        className="p1"
        actions={<RecordNew id={summary.id} record={record} />}
      >
        <RecordingLine active={record.activeRecord} />
        {undone ? (
          <p className="arow" role="status">
            <Icon name="check" className="arow__ok" />
            <span className="arow__text">The change was taken back.</span>
          </p>
        ) : null}
        {scenarioFilesUndo?.what === 'delete' && scenarioFilesUndo.key ? (
          <FilesUndoLine key={scenarioFilesUndo.at} what="delete" scenarioKey={scenarioFilesUndo.key} />
        ) : null}
        {damaged(list, summary) ? (
          <div className="arow arow--warn" role="alert">
            <AlertMark kind="warn" />
            <span className="arow__text">{summary.error ?? 'The session files are not valid.'}</span>
            <Link className="link" to={paths.settings(summary.id)}>
              Open settings
            </Link>
          </div>
        ) : list.length === 0 ? (
          <Empty />
        ) : (
          <RowList label="Scenarios">
            {list.map((s) => (
              <Row
                key={s.key}
                to={paths.scenario(summary.id, s.key)}
                // A scenario with skip true in its file shows the skipped mark, whatever its last result (F-38).
                mark={s.skip ? 'SKIPPED' : (s.lastStatus ?? 'NO_RUN')}
                markLabel
                name={nameOf(s.name, s.key)}
                value={`${plural(s.steps, 'step')}${s.golden || s.skip ? '' : ' · no golden'}`}
                selected={s.key === key}
                quiet={s.lastStatus === 'PASS' || s.skip === true}
              />
            ))}
          </RowList>
        )}
      </Panel>
      <Outlet />
    </div>
  )
}

/** The address of the list: the first scenario (with replace, so Back skips it), else the line of spec 10.3. */
export function ScenarioIndex() {
  const list = useScenarios()
  const { summary } = useSession()
  const state = useLocation().state
  useTitle('Scenarios')
  if (list.length > 0) return <Navigate replace to={paths.scenario(summary.id, list[0].key)} state={state} />
  if (damaged(list, summary)) return null
  return (
    <section className="panel p23" aria-label="Scenario">
      <p className="pempty">Record a scenario, or put a scenario file into the folder.</p>
    </section>
  )
}
