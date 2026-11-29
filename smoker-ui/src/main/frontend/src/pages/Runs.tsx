import { useLoaderData } from 'react-router'
import { CopyText } from '../components/CopyText.tsx'
import { Page } from '../components/Page.tsx'
import { PageState } from '../components/PageState.tsx'
import { RowLink, Rows } from '../components/Rows.tsx'
import { paths } from '../lib/paths.ts'
import { plural } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import type { RunSummary } from '../types.ts'
import { useSession } from './SessionLayout.tsx'

function factOf(run: RunSummary): string {
  if (run.status === 'NO_RESULT') return 'did not end'
  if (run.failed > 0) return `${run.failed} of ${run.total} failed`
  if (run.total === 0) return 'no scenario'
  if (run.status === 'NO_GOLDEN') return plural(run.total, 'scenario')
  return `${run.total} passed`
}

export function RunsPage() {
  const runs = useLoaderData() as RunSummary[]
  const { summary, runCommand } = useSession()
  const now = Date.now()
  return (
    <Page title="Runs">
      {runs.length === 0 ? (
        <PageState.Empty title="No run yet" action={<CopyText text={runCommand} label="Copy command" />}>
          Start this command in a terminal on the PC of the application.
        </PageState.Empty>
      ) : (
        <Rows boxed>
          {runs.map((run) => (
            <RowLink
              key={run.id}
              to={paths.run(summary.id, run.id)}
              status={run.status}
              name={formatTime(run.startedAt, now)}
              sub={run.label}
              fact={factOf(run)}
            />
          ))}
        </Rows>
      )}
    </Page>
  )
}
