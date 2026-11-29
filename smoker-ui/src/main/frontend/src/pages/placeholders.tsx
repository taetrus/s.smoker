// One placeholder for each route. Tasks 12 to 14 replace each of them with the real page.
import { useParams } from 'react-router'
import { Page } from '../components/Page.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { sessionCrumbs, useSession } from './SessionLayout.tsx'

// The five tab pages: the layout above them has the top bar.
export const ScenariosPage = () => <Page title="Scenarios" />
export const NamesPage = () => <Page title="Names" />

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
