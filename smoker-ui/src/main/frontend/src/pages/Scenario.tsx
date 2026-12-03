import { Link, useLoaderData, useLocation, useNavigate, useRevalidator } from 'react-router'
import { ApiFailure, undoScenario } from '../api.ts'
import { Icon } from '../components/Icon.tsx'
import { CopyText } from '../components/CopyText.tsx'
import { RecordMore } from '../components/RecordStart.tsx'
import { RecordingLine } from '../components/RecordingLine.tsx'
import { Page } from '../components/Page.tsx'
import { RowLink } from '../components/Rows.tsx'
import { StepGroups } from '../components/StepGroups.tsx'
import { UndoLine } from '../components/UndoLine.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { plural, stepLabel } from '../lib/text.ts'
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
  const { revalidate } = useRevalidator()
  const navigate = useNavigate()
  const saved = (useLocation().state as { saved?: boolean } | null)?.saved === true
  return (
    <>
      <TopBar crumbs={[...sessionCrumbs(session), { label: 'Scenarios', to: paths.scenarios(id) }, { label: scenario.name }]}>
        <Link className="btn btn--plain" to={paths.scenarioEdit(id, scenario.key)}>
          Edit
        </Link>
      </TopBar>
      <Page
        title={scenario.name}
        meta={[plural(scenario.steps.length, 'step'), scenario.description].filter(Boolean).join(' · ')}
      >
        {saved ? (
          <p className="approved" role="status">
            <Icon name="check" />
            Saved. Run the session and approve the changed steps.
          </p>
        ) : null}
        <RecordingLine active={session.record.activeRecord} />
        <RecordMore id={id} scenarioKey={scenario.key} record={session.record} />
        {scenario.undo ? (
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
        <StepGroups
          steps={scenario.steps}
          row={(step) => (
            <RowLink
              key={step.id}
              to={paths.scenarioStep(id, scenario.key, step.id)}
              name={stepLabel(step)}
              sub={<span className="mono">{step.action}</span>}
              fact={!step.golden && !step.beforeWait ? <span className="mark mark--quiet">no golden</span> : undefined}
            />
          )}
        />
        <Settings scenario={scenario} />
      </Page>
    </>
  )
}
