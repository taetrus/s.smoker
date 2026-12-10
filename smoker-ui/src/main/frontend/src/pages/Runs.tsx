import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Link, useLoaderData } from 'react-router'
import { RunCommand } from '../components/RunCommand.tsx'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { isFailing, runStatus } from '../components/Status.tsx'
import { StatusMark, statusWords } from '../components/StatusMark.tsx'
import { paths } from '../lib/paths.ts'
import { originBuild } from '../lib/text.ts'
import { STACKED } from '../lib/scroll.ts'
import { formatTimes } from '../lib/time.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { RunSummary } from '../types.ts'
import { useSession } from './SessionLayout.tsx'

/** A run with a final count: not in progress, not stopped, with a result. */
const final = (run: RunSummary) => !run.running && !run.stopped && run.status !== 'NO_RESULT'

/**
 * The box of the table. Below 760 px the panels stack and the window scrolls: there the box scrolls alone, so a wide table does
 * not move the page and its top bar (audit 2026-12-06). A box that scrolls is a named region and a Tab stop, so the keys can
 * scroll it. At 760 px and more the panel body scrolls, so the sticky column heads stay.
 */
function TableScroll({ children }: { children: ReactNode }) {
  const box = useRef<HTMLDivElement>(null)
  const [scrolls, setScrolls] = useState(false)
  useEffect(() => {
    const el = box.current
    if (!el || typeof ResizeObserver === 'undefined') return
    const check = () => setScrolls(window.matchMedia?.(STACKED).matches === true && el.scrollWidth > el.clientWidth)
    const observer = new ResizeObserver(check)
    observer.observe(el)
    if (el.firstElementChild) observer.observe(el.firstElementChild)
    check()
    return () => observer.disconnect()
  }, [])
  return (
    <div ref={box} className="tblscroll" {...(scrolls ? { role: 'region', 'aria-label': 'Runs table', tabIndex: 0 } : {})}>
      {children}
    </div>
  )
}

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
          <TableScroll>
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
                        {originBuild(run.origin, run.build, run.application, run.only) !== '' ? <small className="tbl__sub">{originBuild(run.origin, run.build, run.application, run.only)}</small> : null}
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
          </TableScroll>
        )}
      </Panel>
    </div>
  )
}
