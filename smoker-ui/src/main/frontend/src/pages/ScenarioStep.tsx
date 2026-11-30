import { useLoaderData, useParams } from 'react-router'
import { Diffs } from '../components/Diffs.tsx'
import { Page } from '../components/Page.tsx'
import { RowLink, Rows } from '../components/Rows.tsx'
import { TabPanel, Tabs, useTabParam, type TabItem } from '../components/Tabs.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { nameOf } from '../lib/text.ts'
import { formatTimes } from '../lib/time.ts'
import type { ScenarioStep } from '../types.ts'
import { sessionCrumbs, useSession } from './SessionLayout.tsx'

const TABS: TabItem[] = [
  { id: 'changes', label: 'Golden changes' },
  { id: 'history', label: 'History' },
]

function Changes({ lines }: { lines: string[] }) {
  if (lines.length === 0) return <p className="hint">The golden of this step is the same as the step before.</p>
  return <Diffs lines={lines} first="Before" second="After" neutral />
}

function History({ step, id, scenario }: { step: ScenarioStep; id: string; scenario: string }) {
  if (step.history.length === 0) return <p className="hint">No run has kept this step yet.</p>
  const times = formatTimes(step.history.map((h) => h.startedAt), Date.now())
  return (
    <Rows boxed wide={step.history.some((h) => h.status === 'NONE')}>
      {step.history.map((h, i) => (
        <RowLink
          key={h.runId}
          // A step that was not in the run has no page in it: the link goes to the run.
          to={h.status === 'NONE' ? paths.run(id, h.runId) : paths.runStep(id, h.runId, scenario, step.id)}
          status={h.status}
          name={times[i]}
        />
      ))}
    </Rows>
  )
}

/** The state of the panels belongs to one step: the page keys this by scenario and step. */
function StepBody({ step, id, scenario }: { step: ScenarioStep; id: string; scenario: string }) {
  const [active, select] = useTabParam(TABS, 'changes')
  return (
    <>
      <Tabs items={TABS} active={active} label="Details of the step" onChange={select} />
      <TabPanel id={active}>
        {active === 'changes' ? <Changes lines={step.changes} /> : <History step={step} id={id} scenario={scenario} />}
      </TabPanel>
    </>
  )
}

export function ScenarioStepPage() {
  const step = useLoaderData() as ScenarioStep
  const { key } = useParams() as { key: string }
  const session = useSession()
  const id = session.summary.id
  return (
    <>
      <TopBar
        crumbs={[
          ...sessionCrumbs(session),
          { label: 'Scenarios', to: paths.scenarios(id) },
          { label: key, to: paths.scenario(id, key) },
          { label: step.id },
        ]}
      />
      <Page title={nameOf(step.name, step.id)} meta={<span className="mono">{step.action}</span>}>
        <StepBody key={`${key}/${step.id}`} step={step} id={id} scenario={key} />
      </Page>
    </>
  )
}
