import { formatFieldRules } from '../lib/fieldRules.ts'
import type { ReactNode } from 'react'
import { isRouteErrorResponse, Link, Outlet, useLocation, useNavigate, useParams, useRevalidator, useRouteError, useRouteLoaderData } from 'react-router'
import { ApiFailure, undoScenario } from '../api.ts'
import { BackToSteps } from '../components/BackToSteps.tsx'
import { CopyText } from '../components/CopyText.tsx'
import { FactRows } from '../components/FactRows.tsx'
import { Icon } from '../components/Icon.tsx'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { RecordMore } from '../components/RecordStart.tsx'
import { Row, RowList } from '../components/RowList.tsx'
import { StatusMark } from '../components/StatusMark.tsx'
import { FilesUndoLine, ScenarioActions } from '../components/ScenarioActions.tsx'
import { UndoLine } from '../components/UndoLine.tsx'
import { paths } from '../lib/paths.ts'
import { nameOf, withoutPrefix } from '../lib/text.ts'
import { formatLimit } from '../lib/time.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { ScenarioDetail } from '../types.ts'
import { useSession } from './SessionLayout.tsx'

/** The id of panel 2, for the link `Back to the steps` of panel 3 (below 760 px panel 3 comes first). */
export const SCENARIO_STEPS_ID = 'scenario-steps'

/** The link of panel 3 to panel 2; it shows below 760 px only. */
export const BackToScenarioSteps = () => <BackToSteps target={SCENARIO_STEPS_ID} />

/** The id of the route that loads one scenario. */
export const SCENARIO_ROUTE = 'scenario'

export const useScenario = () => useRouteLoaderData(SCENARIO_ROUTE) as ScenarioDetail

type Step = ScenarioDetail['steps'][number]

/** A step with a group starts a block, also when the name repeats; the steps after it belong to it until the next group (README, "Step"). */
function StepRows({ scenario, stepId }: { scenario: ScenarioDetail; stepId: string | undefined }) {
  const { summary } = useSession()
  const items: ReactNode[] = []
  scenario.steps.forEach((s: Step, i) => {
    if (s.group) {
      items.push(
        // biome-ignore lint/suspicious/noArrayIndexKey: a group header has no id of its own, and a hand-edited file can omit or repeat a step id
        <li key={`group-${i}`} className="grp cap">
          {s.group}
        </li>,
      )
    }
    items.push(
      <Row
        key={s.id}
        to={paths.scenarioStep(summary.id, scenario.key, s.id)}
        id={s.id}
        name={nameOf(s.name, '') !== '' ? s.name : <span className="mono">{s.action}</span>}
        // The step before a WAIT_FOR has no golden of its own: it gets no mark (README, "WAIT_FOR").
        // A skipped step shows its mark and reason; it is not run, so it needs no golden. No step of a skipped scenario runs.
        mark={s.skip ? 'SKIPPED' : undefined}
        markLabel={s.skip}
        value={s.skip ? (nameOf(s.skipReason, '') !== '' ? s.skipReason : 'skipped') : !s.golden && !s.beforeWait && !scenario.skip ? 'no golden' : undefined}
        selected={s.id === stepId}
      />,
    )
  })
  return <RowList label="Steps">{items}</RowList>
}

/**
 * Panel 2 of the scenario workbench: the head with the name, `Edit` and `Record more steps`; the undo line as the first row;
 * then the steps. Panel 3 is the child route (the facts or a step).
 */
export function ScenarioPanels() {
  const scenario = useScenario()
  const { summary, record, scenarioFilesUndo } = useSession()
  const { stepId } = useParams()
  const id = summary.id
  const { revalidate } = useRevalidator()
  const navigate = useNavigate()
  const saved = (useLocation().state as { saved?: boolean } | null)?.saved === true
  // Two undo stores can hold a change of this scenario: only the newest shows, so one line offers one take back.
  const filesUndo = scenarioFilesUndo && scenarioFilesUndo.what !== 'delete' && scenarioFilesUndo.key === scenario.key ? scenarioFilesUndo : undefined
  const showFilesUndo = filesUndo !== undefined && (scenario.undo === undefined || filesUndo.at >= scenario.undo.at)
  const showUndo = scenario.undo !== undefined && !showFilesUndo
  return (
    <>
      <Panel
        id={SCENARIO_STEPS_ID}
        level={1}
        label={nameOf(scenario.name, scenario.key)}
        count={scenario.steps.length}
        className="p2"
        actions={
          <>
            <Link className="btn btn--small" to={paths.scenarioEdit(id, scenario.key)}>
              Edit
            </Link>
            {/* The reason that a recording cannot start shows one time, in the head of panel 1. */}
            {record.canRecord ? <RecordMore id={id} scenarioKey={scenario.key} record={record} /> : null}
          </>
        }
      >
        {showFilesUndo ? <FilesUndoLine key={filesUndo.at} what={filesUndo.what} scenarioKey={scenario.key} /> : null}
        {showUndo && scenario.undo ? (
          <UndoLine
            key={scenario.undo.at}
            undo={scenario.undo}
            onUndo={async () => {
              try {
                await undoScenario(id, scenario.key)
              } catch (failure) {
                // The undo of a new scenario deletes its files: the scenario is gone and the server answers 404.
                if (failure instanceof ApiFailure && failure.status === 404) {
                  await navigate(paths.scenarios(id), { state: { undone: true } })
                  return
                }
                throw failure
              }
              await revalidate()
            }}
          />
        ) : null}
        {/* The key: a rename or a duplicate goes to another scenario, and its question and fields start new there. */}
        <ScenarioActions key={scenario.key} scenarioKey={scenario.key} name={nameOf(scenario.name, scenario.key)} skip={scenario.skip === true} />
        {scenario.skip ? (
          <p className="arow">
            <StatusMark value="SKIPPED" />
            <span className="arow__text">{nameOf(scenario.skipReason, '') !== '' ? `Skipped · ${scenario.skipReason}` : 'Skipped'}</span>
          </p>
        ) : null}
        {saved ? (
          <p className="arow" role="status">
            <Icon name="check" className="arow__ok" />
            <span className="arow__text">Saved. Run the session and approve the changed steps.</span>
          </p>
        ) : null}
        <StepRows scenario={scenario} stepId={stepId} />
      </Panel>
      <Outlet />
    </>
  )
}

/** Panel 3 when no step is selected: the file, the description, the time limits and the ignore rules. */
export function ScenarioFacts() {
  const scenario = useScenario()
  useTitle(nameOf(scenario.name, scenario.key))
  const ignore: [string, string[]][] = [
    ['Ignored paths', scenario.ignore.paths],
    ['Ignored attributes', scenario.ignore.attributes],
    ['Ignored value patterns', scenario.ignore.valuePatterns],
    ['Ignored attributes of a component', formatFieldRules(scenario.ignore.fields).split('\n').filter((l) => l !== '')],
  ]
  const rows: { label: string; value: ReactNode }[] = [
    { label: 'File', value: <CopyText text={scenario.file} label="Copy path" /> },
    ...(nameOf(scenario.description, '') !== '' ? [{ label: 'Description', value: scenario.description }] : []),
    { label: 'Startup time limit', value: formatLimit(scenario.startupTimeoutMs) },
    { label: 'Quiet time', value: formatLimit(scenario.quietMs) },
    { label: 'Step time limit', value: formatLimit(scenario.stepTimeoutMs) },
    ...ignore
      .filter(([, values]) => values.length > 0)
      .map(([label, values]) => ({
        label,
        value: (
          <ul className="plainlist">
            {values.map((value, index) => (
              // biome-ignore lint/suspicious/noArrayIndexKey: the values of one field have no id and can repeat
              <li key={index} className="mono">
                {value}
              </li>
            ))}
          </ul>
        ),
      })),
  ]
  return (
    // No step is selected: below 760 px this panel comes after the steps (`p3--idle`, audit 2026-12-06).
    <Panel label="Settings and file" className="p3 p3--idle" actions={<BackToScenarioSteps />}>
      <FactRows rows={rows} />
    </Panel>
  )
}

/** The error element of one scenario: the failure over panels 2 and 3, so panel 1 stays. */
export function ScenarioError() {
  const error = useRouteError()
  const shown = isRouteErrorResponse(error) ? new Error(`${error.status} ${error.statusText}`) : error
  const label = shown instanceof ApiFailure && shown.status === 404 ? 'Not found' : 'Problem'
  useTitle(label)
  // A refusal text of the server shows without its prefix (`scenario: no scenario a`, spec section 13).
  const text = shown instanceof Error ? new Error(withoutPrefix(shown.message)) : shown
  return (
    <Panel level={1} label={label} className="p23">
      <div className="pad">
        <PageState.Failure error={text} />
      </div>
    </Panel>
  )
}
