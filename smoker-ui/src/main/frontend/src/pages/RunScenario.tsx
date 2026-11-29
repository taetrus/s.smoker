import { useLoaderData } from 'react-router'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { RowLink, Rows } from '../components/Rows.tsx'
import { Status } from '../components/Status.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { counts } from '../lib/text.ts'
import { formatDuration } from '../lib/time.ts'
import type { RunScenario } from '../types.ts'
import { useRunCrumbs, useRunId } from './RunRoute.tsx'
import { useSession } from './SessionLayout.tsx'

type Step = RunScenario['steps'][number]

/** Blocks of steps in the sequence of the scenario. A new block starts when the group changes. */
function blocks(steps: Step[]): { group?: string; steps: Step[] }[] {
  const result: { group?: string; steps: Step[] }[] = []
  for (const step of steps) {
    const last = result.at(-1)
    if (last && last.group === step.group) last.steps.push(step)
    else result.push({ group: step.group, steps: [step] })
  }
  return result
}

export function RunScenarioPage() {
  const scenario = useLoaderData() as RunScenario
  const { summary } = useSession()
  const crumbs = useRunCrumbs()
  const runId = useRunId()
  const grouped = scenario.steps.some((s) => s.group)
  const total = scenario.steps.reduce((sum, s) => sum + s.durationMs, 0)
  return (
    <>
      <TopBar crumbs={[...crumbs, { label: scenario.name }]} />
      <Page
        title={
          <>
            {scenario.name}
            <Status value={scenario.status} />
          </>
        }
        documentTitle={scenario.name}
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
          blocks(scenario.steps).map((block, index) => (
            <section key={index} className="steps-block">
              {block.group || grouped ? <h2 className="group">{block.group ?? 'Without a group'}</h2> : null}
              <Rows>
                {block.steps.map((step) => (
                  <RowLink
                    key={step.id}
                    to={paths.runStep(summary.id, runId, scenario.key, step.id)}
                    status={step.status}
                    name={`${step.id} · ${step.name}`}
                    fact={step.status === 'PASS' ? undefined : counts(step.differences, step.logHits)}
                  />
                ))}
              </Rows>
            </section>
          ))
        )}
      </Page>
    </>
  )
}
