import { useLoaderData } from 'react-router'
import { CopyText } from '../components/CopyText.tsx'
import { Page } from '../components/Page.tsx'
import { RowLink } from '../components/Rows.tsx'
import { StepGroups } from '../components/StepGroups.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { plural } from '../lib/text.ts'
import { formatLimit } from '../lib/time.ts'
import type { ScenarioDetail } from '../types.ts'
import { sessionCrumbs, useSession } from './SessionLayout.tsx'

function Settings({ scenario }: { scenario: ScenarioDetail }) {
  const ignore: [string, string[]][] = [
    ['Ignored paths', scenario.ignore.paths],
    ['Ignored attributes', scenario.ignore.attributes],
    ['Ignored value patterns', scenario.ignore.valuePatterns],
  ]
  return (
    <details className="plain-fold scenario-settings">
      <summary>Settings and file</summary>
      <dl className="readonly">
        <div>
          <dt>Startup time limit</dt>
          <dd>{formatLimit(scenario.startupTimeoutMs)}</dd>
        </div>
        <div>
          <dt>Quiet time</dt>
          <dd>{formatLimit(scenario.quietMs)}</dd>
        </div>
        <div>
          <dt>Step time limit</dt>
          <dd>{formatLimit(scenario.stepTimeoutMs)}</dd>
        </div>
        {ignore
          .filter(([, values]) => values.length > 0)
          .map(([label, values]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd>
                <ul>
                  {values.map((value, index) => (
                    <li key={index} className="mono">
                      {value}
                    </li>
                  ))}
                </ul>
              </dd>
            </div>
          ))}
        <div>
          <dt>File</dt>
          <dd>
            <CopyText text={scenario.file} label="Copy path" />
          </dd>
        </div>
      </dl>
    </details>
  )
}

export function ScenarioPage() {
  const scenario = useLoaderData() as ScenarioDetail
  const session = useSession()
  const id = session.summary.id
  return (
    <>
      <TopBar crumbs={[...sessionCrumbs(session), { label: 'Scenarios', to: paths.scenarios(id) }, { label: scenario.name }]} />
      <Page
        title={scenario.name}
        meta={[plural(scenario.steps.length, 'step'), scenario.description].filter(Boolean).join(' · ')}
      >
        <StepGroups
          steps={scenario.steps}
          row={(step) => (
            <RowLink
              key={step.id}
              to={paths.scenarioStep(id, scenario.key, step.id)}
              name={`${step.id} · ${step.name}`}
              sub={<span className="mono">{step.action}</span>}
            />
          )}
        />
        <Settings scenario={scenario} />
      </Page>
    </>
  )
}
