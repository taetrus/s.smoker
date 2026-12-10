import { Link, useLoaderData, useRevalidator } from 'react-router'
import { Icon } from '../components/Icon.tsx'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { RemoveFromList } from '../components/RemoveFromList.tsx'
import { Row, RowList } from '../components/RowList.tsx'
import { isFailing, runStatus } from '../components/Status.tsx'
import { statusWords, AlertMark } from '../components/StatusMark.tsx'
import { paths } from '../lib/paths.ts'
import { plural } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { SessionSummary } from '../types.ts'

const failing = ['FAIL', 'HANG', 'ERROR']

/** The order of the cards: failed first, then no golden or no result, then the rest, a missing folder last. */
function rank(s: SessionSummary): number {
  if (s.state === 'missing') return 3
  const status = s.lastRun ? runStatus(s.lastRun) : undefined
  if (status && failing.includes(status)) return 0
  if (status === 'NO_GOLDEN' || status === 'NO_RESULT') return 1
  return 2
}

export function sortSessions(list: SessionSummary[]): SessionSummary[] {
  return [...list].sort(
    (a, b) =>
      rank(a) - rank(b) ||
      (b.lastRun?.startedAt ?? 0) - (a.lastRun?.startedAt ?? 0) ||
      a.name.localeCompare(b.name, 'en'),
  )
}

function fact(s: SessionSummary): string | null {
  const run = s.lastRun
  if (run && run.total > 0) {
    return run.failed > 0 && !run.stopped ? `${run.failed} of ${plural(run.total, 'scenario')}` : plural(run.total, 'scenario')
  }
  return s.scenarioCount > 0 ? plural(s.scenarioCount, 'scenario') : null
}

/** The facts at the right of a row: the status word, the count, then the first failed scenario with the time, the time, or a hint. */
function Facts({ s }: { s: SessionSummary }) {
  const run = s.lastRun
  const f = fact(s)
  const status = run ? runStatus(run) : 'NO_RUN'
  const later = run
    ? (() => {
        const time = formatTime(run.startedAt, Date.now())
        const at = run.failed > 0 && run.firstFailed && !run.stopped ? `${run.firstFailed} · ${time}` : time
        // A run of some scenarios names them (F-38): its status is not the status of the whole session.
        return run.only && run.only.length > 0 ? `only ${run.only.join(', ')} · ${at}` : at
      })()
    : s.noScenario
      ? 'No scenario yet'
      : 'Run it from the command line'
  return (
    <>
      <span>{statusWords[status]}</span> {f ? <span>{f}</span> : null} <span>{later}</span>
    </>
  )
}

/** The error of a damaged session, as an alert row below its row. A session with no scenario yet is not damaged. */
const hasAlert = (s: SessionSummary) => s.state === 'invalid' && !s.noScenario && !!s.error

function SessionRow({ s }: { s: SessionSummary }) {
  const status = s.lastRun ? runStatus(s.lastRun) : 'NO_RUN'
  return (
    <>
      <Row
        to={paths.session(s.id)}
        mark={status}
        name={<span role="heading" aria-level={2} className="sess__name">{s.name}</span>}
        sub={<span className="mono">{s.path}</span>}
        value={<Facts s={s} />}
        failing={isFailing(status)}
        className="sess"
      />
      {hasAlert(s) ? (
        <li className="arow arow--warn">
          <AlertMark kind="warn" />
          <span className="arow__text">{s.error}</span>
        </li>
      ) : null}
    </>
  )
}

function MissingRow({ s }: { s: SessionSummary }) {
  const revalidator = useRevalidator()
  return (
    <li className="miss">
      <h2 className="sess__name">{s.name}</h2>
      <div className="arow arow--warn">
        <AlertMark kind="warn" />
        <span className="arow__text">
          Folder not found: <span className="mono">{s.path}</span>
        </span>
        <RemoveFromList id={s.id} name={s.name} onRemoved={() => void revalidator.revalidate()} />
      </div>
    </li>
  )
}

export function HomePage() {
  const sessions = sortSessions(useLoaderData() as SessionSummary[])
  useTitle('Sessions')
  const newSession = (
    <Link className="btn btn--primary" to={paths.newSession}>
      <Icon name="plus" />
      New session
    </Link>
  )
  return (
    <div className="solo">
      <Panel level={1} label="Sessions" count={sessions.length > 0 ? sessions.length : undefined} actions={sessions.length > 0 ? newSession : undefined}>
        {sessions.length === 0 ? (
          <div className="pad">
            <PageState.Empty title="No session yet" action={newSession}>
              A session holds the scenarios, the names and the runs of one application.
            </PageState.Empty>
          </div>
        ) : (
          <RowList label="Sessions">
            {sessions.map((s) => (s.state === 'missing' ? <MissingRow key={s.id} s={s} /> : <SessionRow key={s.id} s={s} />))}
          </RowList>
        )}
      </Panel>
    </div>
  )
}
