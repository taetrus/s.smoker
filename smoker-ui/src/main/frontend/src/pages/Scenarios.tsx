import { Link, useLoaderData, useLocation } from 'react-router'
import { CopyText } from '../components/CopyText.tsx'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { RecordNew } from '../components/RecordStart.tsx'
import { RecordingLine } from '../components/RecordingLine.tsx'
import { PageState } from '../components/PageState.tsx'
import { RowLink, Rows } from '../components/Rows.tsx'
import { paths } from '../lib/paths.ts'
import { shellSafe } from '../lib/shell.ts'
import { plural } from '../lib/text.ts'
import type { ScenarioSummary } from '../types.ts'
import { useSession } from './SessionLayout.tsx'

/** The folder path with the separator of the PC that made it. */
const inFolder = (dir: string, file: string) => `${dir}${dir.includes('\\') ? '\\' : '/'}${file}`

export function ScenariosPage() {
  const scenarios = useLoaderData() as ScenarioSummary[]
  const { summary, scenariosDir, record } = useSession()
  const undone = (useLocation().state as { undone?: boolean } | null)?.undone === true
  return (
    <Page title="Scenarios">
      {undone ? (
        <p className="approved" role="status">
          <Icon name="check" />
          The change was taken back.
        </p>
      ) : null}
      <RecordingLine active={record.activeRecord} />
      <RecordNew id={summary.id} record={record} />
      {scenarios.length === 0 && summary.state === 'invalid' && !summary.noScenario ? (
        <div className="alert" role="alert">
          <Icon name="alert" />
          <span>{summary.error ?? 'The session files are not valid.'}</span>
          <Link className="btn btn--plain" to={paths.settings(summary.id)}>
            Open settings
          </Link>
        </div>
      ) : scenarios.length === 0 ? (
        <PageState.Empty title="No scenario yet" action={<CopyText text={scenariosDir} label="Copy path" />}>
          This is the folder of the scenarios.{' '}
          {shellSafe(inFolder(scenariosDir, '<name>.json')) ? (
            <>
              To record one, run <code className="mono">record --scenario "{inFolder(scenariosDir, '<name>.json')}"</code> in a terminal
              on the PC of the application.
            </>
          ) : (
            'The path has a character that a shell can change. Write the record command by hand on the PC of the application.'
          )}
        </PageState.Empty>
      ) : (
        <Rows boxed>
          {scenarios.map((s) => (
            <RowLink
              key={s.key}
              to={paths.scenario(summary.id, s.key)}
              status={s.lastStatus ?? 'NO_RUN'}
              name={s.name}
              sub={s.description}
              fact={plural(s.steps, 'step')}
            />
          ))}
        </Rows>
      )}
    </Page>
  )
}
