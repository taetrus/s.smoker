import { Link, useLoaderData, useRevalidator } from 'react-router'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { PageState } from '../components/PageState.tsx'
import { RemoveFromList } from '../components/RemoveFromList.tsx'
import { Status, runStatus } from '../components/Status.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { plural } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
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

/** The one line below the fact: the error, the first failed scenario with the time, the time, or a hint. */
function Why({ s }: { s: SessionSummary }) {
  if (s.state === 'invalid' && !s.noScenario && s.error) return <p className="why tint-warn">{s.error}</p>
  const run = s.lastRun
  if (run) {
    const time = formatTime(run.startedAt, Date.now())
    return <p className="why">{run.failed > 0 && run.firstFailed && !run.stopped ? `${run.firstFailed} · ${time}` : time}</p>
  }
  return <p className="why">{s.noScenario ? 'No scenario yet' : 'Run it from the command line'}</p>
}

function Card({ s }: { s: SessionSummary }) {
  const status = s.lastRun ? runStatus(s.lastRun) : 'NO_RUN'
  const f = fact(s)
  return (
    <li>
      <Link className={failing.includes(status) ? 'card card--fail' : 'card'} to={paths.session(s.id)}>
        <h2>{s.name}</h2>
        <div className="line">
          <Status value={status} />
          {f ? <span>{f}</span> : null}
        </div>
        <Why s={s} />
      </Link>
    </li>
  )
}

function MissingCard({ s }: { s: SessionSummary }) {
  const revalidator = useRevalidator()
  return (
    <li>
      <div className="card card--missing">
        <h2>{s.name}</h2>
        <p className="why tint-warn">
          <Icon name="alert" />
          <span>
            Folder not found: <span className="mono">{s.path}</span>
          </span>
        </p>
        <RemoveFromList id={s.id} name={s.name} onRemoved={() => void revalidator.revalidate()} />
      </div>
    </li>
  )
}

export function HomePage() {
  const sessions = sortSessions(useLoaderData() as SessionSummary[])
  const newSession = (
    <Link className="btn btn--primary" to={paths.newSession}>
      <Icon name="plus" />
      New session
    </Link>
  )
  return (
    <>
      <TopBar crumbs={[]}>{sessions.length > 0 ? newSession : null}</TopBar>
      <Page title="Sessions">
        {sessions.length === 0 ? (
          <PageState.Empty title="No session yet" action={newSession}>
            A session holds the scenarios, the names and the runs of one application.
          </PageState.Empty>
        ) : (
          <ul className="cards">
            {sessions.map((s) => (s.state === 'missing' ? <MissingCard key={s.id} s={s} /> : <Card key={s.id} s={s} />))}
          </ul>
        )}
      </Page>
    </>
  )
}
