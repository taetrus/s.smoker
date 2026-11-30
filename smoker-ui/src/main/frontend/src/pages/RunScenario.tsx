import { useLoaderData } from 'react-router'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { RowLink } from '../components/Rows.tsx'
import { StepGroups } from '../components/StepGroups.tsx'
import { Status } from '../components/Status.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { counts, nameOf, stepLabel } from '../lib/text.ts'
import { formatDuration } from '../lib/time.ts'
import type { RunScenario } from '../types.ts'
import { useRunCrumbs, useRunId } from './RunRoute.tsx'
import { useSession } from './SessionLayout.tsx'

export function RunScenarioPage() {
  const scenario = useLoaderData() as RunScenario
  const { summary } = useSession()
  const crumbs = useRunCrumbs()
  const runId = useRunId()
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
                fact={step.status === 'PASS' ? undefined : counts(step.differences, step.logHits)}
              />
            )}
          />
        )}
      </Page>
    </>
  )
}
