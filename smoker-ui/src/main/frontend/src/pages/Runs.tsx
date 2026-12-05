import { Link, useLoaderData } from 'react-router'
import { RunCommand } from '../components/RunCommand.tsx'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { isFailing, runStatus } from '../components/Status.tsx'
import { StatusMark, statusWords } from '../components/StatusMark.tsx'
import { paths } from '../lib/paths.ts'
import { formatTimes } from '../lib/time.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { RunSummary } from '../types.ts'
import { useSession } from './SessionLayout.tsx'

/** A run with a final count: not in progress, not stopped, with a result. */
const final = (run: RunSummary) => !run.running && !run.stopped && run.status !== 'NO_RESULT'

/** All runs of the session (spec section 12): one table over the full width. The link of the time cell covers the row. */
export function RunsPage() {
  const runs = useLoaderData() as RunSummary[]
  const { summary, runCommand } = useSession()
  useTitle('Runs')
  const times = formatTimes(runs.map((r) => r.startedAt), Date.now())
  return (
    <div className="full">
      <Panel level={1} label="Runs" count={runs.length > 0 ? runs.length : undefined}>
        {runs.length === 0 ? (
          <div className="pad">
            <PageState.Empty title="No run yet" action={<RunCommand text={runCommand} />}>
              Start this command in a terminal on the PC of the application.
            </PageState.Empty>
          </div>
        ) : (
          <table className="tbl">
            <thead>
              <tr>
                <th scope="col">Time</th>
                <th scope="col">Label</th>
                <th scope="col">Status</th>
                <th scope="col">Failed</th>
                <th scope="col">First failed scenario</th>
              </tr>
            </thead>
            <tbody>
              {runs.map((run, i) => {
                const status = runStatus(run)
                const failing = isFailing(status)
                return (
                  <tr key={run.id} className={failing ? 'tr--fail' : undefined}>
                    <td>
                      <Link className="tbl__link mono" to={paths.run(summary.id, run.id)}>
                        {times[i]}
                      </Link>
                    </td>
                    <td>{run.label ?? ''}</td>
                    <td>
                      <span className="statusfact">
                        <StatusMark value={status} />
                        {statusWords[status]}
                      </span>
                    </td>
                    <td className="mono">{final(run) ? `${run.failed}/${run.total}` : ''}</td>
                    <td>{final(run) && run.firstFailed ? run.firstFailed : ''}</td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        )}
      </Panel>
    </div>
  )
}
