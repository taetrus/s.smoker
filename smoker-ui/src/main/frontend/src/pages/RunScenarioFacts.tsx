import { useParams } from 'react-router'
import { FactRows } from '../components/FactRows.tsx'
import { PageState } from '../components/PageState.tsx'
import { StatusMark, statusWords } from '../components/StatusMark.tsx'
import { nameOf } from '../lib/text.ts'
import { useTitle } from '../lib/useTitle.ts'
import { useRunData } from './RunRoute.tsx'
import { DetailPanel } from './RunWorkbench.tsx'

/** Panel 3 when a scenario is selected and no step: its status, note and error. */
export function RunScenarioFacts() {
  const { key } = useParams() as { key: string }
  const data = useRunData()
  const run = 'run' in data ? data.run : undefined
  const entry = run?.scenarios.find((e) => e.key === key)
  useTitle(entry ? nameOf(entry.name, entry.key) : run ? 'Not found' : key)
  // The run did not load: panel 1 shows the failure; panel 3 names the key.
  if (!run) {
    return (
      <DetailPanel label={key}>
        <PageState.Failure error={'error' in data ? data.error : undefined} />
      </DetailPanel>
    )
  }
  if (!entry) {
    // The text of the server for a scenario that is not in the run.
    return (
      <DetailPanel label="Not found">
        <PageState.Failure error={new Error(`no scenario ${key}`)} />
      </DetailPanel>
    )
  }
  const mark = entry.notRun ? 'NOT_RUN' : entry.status
  const rows = [
    {
      label: 'Status',
      value: (
        <span className="statusfact">
          <StatusMark value={mark} />
          {statusWords[mark]}
        </span>
      ),
    },
    ...(entry.note ? [{ label: 'Note', value: entry.note }] : []),
    ...(entry.error ? [{ label: 'Error', value: <pre className="mono longtext">{entry.error}</pre> }] : []),
  ]
  return (
    <DetailPanel label={nameOf(entry.name, entry.key)}>
      <FactRows rows={rows} />
      {entry.status === 'HANG' && run.summary.application ? <p className="hint pad">The application stays as it is. Restart ends it and starts it again.</p> : null}
    </DetailPanel>
  )
}
