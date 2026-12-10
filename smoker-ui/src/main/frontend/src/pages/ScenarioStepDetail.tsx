import { isRouteErrorResponse, useLoaderData, useRouteError } from 'react-router'
import { ApiFailure } from '../api.ts'
import { Diffs } from '../components/Diffs.tsx'
import { FactRows } from '../components/FactRows.tsx'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { Row, RowList } from '../components/RowList.tsx'
import { isFailing } from '../components/Status.tsx'
import { statusWords } from '../components/StatusMark.tsx'
import { paths } from '../lib/paths.ts'
import { nameOf, stepLabel } from '../lib/text.ts'
import { formatTimes } from '../lib/time.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { ScenarioStep } from '../types.ts'
import { BackToScenarioSteps, useScenario } from './ScenarioPanels.tsx'
import { useSession } from './SessionLayout.tsx'

function History({ step, id, scenario }: { step: ScenarioStep; id: string; scenario: string }) {
  if (step.history.length === 0) return <p className="hint sbody">No run has kept this step yet.</p>
  const times = formatTimes(step.history.map((h) => h.startedAt), Date.now())
  return (
    <RowList label="History">
      {step.history.map((h, i) => (
        <Row
          key={h.runId}
          // A step that was not in the run has no page in it: the link goes to the run.
          to={h.status === 'NONE' ? paths.run(id, h.runId) : paths.runStep(id, h.runId, scenario, step.id)}
          mark={h.status}
          name={times[i]}
          value={statusWords[h.status]}
          quiet={h.status === 'PASS' || h.status === 'SKIPPED'}
          failing={isFailing(h.status)}
        />
      ))}
    </RowList>
  )
}

/** Panel 3 for a step of the scenario: the action, the golden changes of the step, and its history in the runs. */
export function ScenarioStepDetail() {
  const step = useLoaderData() as ScenarioStep
  const scenario = useScenario()
  const { summary } = useSession()
  useTitle(`${nameOf(scenario.name, scenario.key)} · ${step.id}`)
  const facts = [
    ...(nameOf(step.name, '') !== '' ? [{ label: 'Name', value: step.name as string }] : []),
    { label: 'Action', value: <span className="mono">{step.action}</span> },
  ]
  return (
    <Panel label={stepLabel(step)} className="p3" actions={<BackToScenarioSteps />}>
      <FactRows rows={facts} />
      <h3 className="title sect">{`Changes of ${step.id}`}</h3>
      <div className="sbody">
        {step.changes.length === 0 ? (
          <p className="hint">The golden of this step is the same as the step before.</p>
        ) : (
          <Diffs lines={step.changes} first="Before" second="After" neutral />
        )}
      </div>
      <h3 className="title sect">History</h3>
      <History step={step} id={summary.id} scenario={scenario.key} />
    </Panel>
  )
}

/** The error element of a step: the failure in panel 3, so panels 1 and 2 stay. */
export function ScenarioStepError() {
  const error = useRouteError()
  const shown = isRouteErrorResponse(error) ? new Error(`${error.status} ${error.statusText}`) : error
  const label = shown instanceof ApiFailure && shown.status === 404 ? 'Not found' : 'Problem'
  useTitle(label)
  return (
    <Panel label={label} className="p3" actions={<BackToScenarioSteps />}>
      <div className="pad">
        <PageState.Failure error={shown} />
      </div>
    </Panel>
  )
}
