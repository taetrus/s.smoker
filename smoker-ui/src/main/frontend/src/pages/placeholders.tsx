// One placeholder for each route. Tasks 12 to 14 replace each of them with the real page.
import { useParams } from 'react-router'
import { Page } from '../components/Page.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { sessionCrumbs, useSession } from './SessionLayout.tsx'

export function HomePage() {
  return (
    <>
      <TopBar crumbs={[]} />
      <Page title="Sessions" />
    </>
  )
}

export function NewSessionPage() {
  return (
    <>
      <TopBar crumbs={[{ label: 'Sessions', to: paths.home }, { label: 'New session' }]} />
      <Page title="New session" />
    </>
  )
}

// The five tab pages: the layout above them has the top bar.
export const OverviewPage = () => <Page title="Overview" />
export const ScenariosPage = () => <Page title="Scenarios" />
export const NamesPage = () => <Page title="Names" />
export const RunsPage = () => <Page title="Runs" />
export const SettingsPage = () => <Page title="Settings" />

// The detail pages: the breadcrumb and no session tabs.
function Detail({ title, trail }: { title: string; trail: { label: string; to?: string }[] }) {
  const session = useSession()
  return (
    <>
      <TopBar crumbs={[...sessionCrumbs(session), ...trail]} />
      <Page title={title} />
    </>
  )
}

export function ScenarioPage() {
  const { id, key } = useParams() as { id: string; key: string }
  return <Detail title={key} trail={[{ label: 'Scenarios', to: paths.scenarios(id) }, { label: key }]} />
}

export function ScenarioStepPage() {
  const { id, key, stepId } = useParams() as { id: string; key: string; stepId: string }
  return (
    <Detail
      title={`Step ${stepId}`}
      trail={[
        { label: 'Scenarios', to: paths.scenarios(id) },
        { label: key, to: paths.scenario(id, key) },
        { label: stepId },
      ]}
    />
  )
}

export function RunPage() {
  const { id, runId } = useParams() as { id: string; runId: string }
  return <Detail title={`Run ${runId}`} trail={[{ label: 'Runs', to: paths.runs(id) }, { label: runId }]} />
}

export function RunScenarioPage() {
  const { id, runId, key } = useParams() as { id: string; runId: string; key: string }
  return (
    <Detail
      title={key}
      trail={[
        { label: 'Runs', to: paths.runs(id) },
        { label: runId, to: paths.run(id, runId) },
        { label: key },
      ]}
    />
  )
}

export function RunStepPage() {
  const { id, runId, key, stepId } = useParams() as { id: string; runId: string; key: string; stepId: string }
  return (
    <Detail
      title={`Step ${stepId}`}
      trail={[
        { label: 'Runs', to: paths.runs(id) },
        { label: runId, to: paths.run(id, runId) },
        { label: key, to: paths.runScenario(id, runId, key) },
        { label: stepId },
      ]}
    />
  )
}
