import { useLoaderData, useRevalidator } from 'react-router'
import { ApproveControl } from '../components/ApproveControl.tsx'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { RowLink } from '../components/Rows.tsx'
import { StepGroups } from '../components/StepGroups.tsx'
import { Status } from '../components/Status.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { counts, nameOf, plural, stepLabel } from '../lib/text.ts'
import { formatDuration } from '../lib/time.ts'
import type { RunScenario } from '../types.ts'
import { useRunCrumbs, useRunId } from './RunRoute.tsx'
import { useSession } from './SessionLayout.tsx'

function RowFact({ step }: { step: RunScenario['steps'][number] }) {
  const text = step.status === 'PASS' ? '' : counts(step.differences, step.logHits)
  return (
    <>
      {text}
      {step.needsApprove ? <span className="mark mark--quiet">needs approve</span> : null}
    </>
  )
}

export function RunScenarioPage() {
  const scenario = useLoaderData() as RunScenario
  const { summary } = useSession()
  const crumbs = useRunCrumbs()
  const runId = useRunId()
  const { revalidate } = useRevalidator()
  const needed = scenario.approve.steps ?? []
  const total = scenario.steps.reduce((sum, s) => sum + s.durationMs, 0)
  return (
    <>
      <TopBar crumbs={[...crumbs, { label: nameOf(scenario.name, scenario.key) }]} />
      <Page
        title={
          <>
            {nameOf(scenario.name, scenario.key)}
            <Status value={scenario.status} />
          </>
        }
        documentTitle={nameOf(scenario.name, scenario.key)}
        meta={
          scenario.note || scenario.steps.length > 0 ? (
            <>
              {scenario.steps.length > 0 ? formatDuration(total) : null}
              {scenario.steps.length > 0 && scenario.note ? ' · ' : null}
              {scenario.note ? <span>{scenario.note}</span> : null}
            </>
          ) : undefined
        }
      >
        {scenario.warnings.length > 0 ? (
          <ul className="notes">
            {scenario.warnings.map((w, i) => (
              <li key={i} className="tint-warn">
                <Icon name="alert" />
                <span>{w}</span>
              </li>
            ))}
          </ul>
        ) : null}
        {scenario.error ? (
          <div className="alert alert--fail" role="alert">
            <Icon name="alert" />
            <pre className="longtext mono">{scenario.error}</pre>
          </div>
        ) : null}
        <div className="approve">
          <ApproveControl
            key={scenario.key}
            state={scenario.approve}
            stepIds={needed}
            sessionId={summary.id}
            runId={runId}
            scenarioKey={scenario.key}
            label={`Approve ${plural(needed.length, 'step')}`}
            question={`Make this state the golden of ${needed.length === 1 ? 'step' : `${needed.length} steps:`} ${needed.join(', ')}?`}
            done="Approved. Run the session again to see the new status."
            doneAfter={(n) => `Approved ${plural(n, 'step')}.`}
            onApproved={() => void revalidate()}
          />
        </div>
        {!scenario.hasDetails ? (
          <p className="hint">This run has no step details for this scenario.</p>
        ) : (
          <StepGroups
            steps={scenario.steps}
            row={(step) => (
              <RowLink
                key={step.id}
                to={paths.runStep(summary.id, runId, scenario.key, step.id)}
                status={step.status}
                name={stepLabel(step)}
                fact={<RowFact step={step} />}
              />
            )}
          />
        )}
      </Page>
    </>
  )
}
