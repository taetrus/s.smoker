import { type ReactNode, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { startRun } from '../api.ts'
import { RecordingLine } from '../components/RecordingLine.tsx'
import { RunCommand } from '../components/RunCommand.tsx'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { Status, runStatus } from '../components/Status.tsx'
import { paths } from '../lib/paths.ts'
import { plural } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import type { SessionDetail } from '../types.ts'
import { useSession } from './SessionLayout.tsx'

function Block({ id, title, children, link }: { id: string; title: string; children: ReactNode; link?: ReactNode }) {
  return (
    <section className="block" aria-labelledby={id}>
      <h2 id={id}>{title}</h2>
      {children}
      {link}
    </section>
  )
}

const to = (href: string, label: string) => (
  <Link className="link" to={href}>
    {label}
  </Link>
)

/** The button `Run`, or the reason that there is none. A second click while the request is open does nothing. */
function RunStart({ id, run }: { id: string; run: SessionDetail['run'] }) {
  const navigate = useNavigate()
  const busy = useRef(false)
  const [failure, setFailure] = useState<string | null>(null)

  async function start() {
    if (busy.current) return
    busy.current = true
    setFailure(null)
    try {
      const started = await startRun(id)
      await navigate(paths.run(id, started.id))
    } catch (error) {
      setFailure(error instanceof Error ? error.message : 'The run did not start.')
    } finally {
      busy.current = false
    }
  }

  if (run.canRun) {
    return (
      <div className="runstart">
        <button type="button" className="btn btn--primary" onClick={() => void start()}>
          Run
        </button>
        {failure !== null ? (
          <p className="field__error" role="alert">
            {failure}
          </p>
        ) : null}
      </div>
    )
  }
  if (run.reason === 'active' && run.activeRun) {
    const { sessionId, sessionName, runId } = run.activeRun
    return (
      <p className="runstart">
        {sessionId === id ? 'A run is in progress.' : `A run of ${sessionName} is in progress.`}{' '}
        {to(paths.run(sessionId, runId), 'Open run')}
      </p>
    )
  }
  if (run.reason === 'activeRecord') {
    return <p className="hint">A recording is in progress.</p>
  }
  if (run.reason === 'noAgent') {
    return <p className="hint">The server does not know the agent jar. Start ui with --agent &lt;path of smoker-agent.jar&gt;.</p>
  }
  return null
}

export function OverviewPage() {
  const { summary, runCommand, withoutGolden, names, run: runState, record } = useSession()
  const run = summary.lastRun
  const count = summary.scenarioCount
  // The server counts 0 when it cannot read the scenario list of a damaged session.
  const unknown = summary.state === 'invalid' && !summary.noScenario && count === 0

  if (summary.state === 'missing') {
    return (
      <Page title="Overview" meta={<span className="mono">{summary.path}</span>}>
        <div className="alert" role="alert">
          <Icon name="alert" />
          <span>{summary.error ?? 'The folder of this session was not found.'}</span>
          <Link className="btn btn--plain" to={paths.settings(summary.id)}>
            Open settings
          </Link>
        </div>
      </Page>
    )
  }

  return (
    <Page title="Overview" meta={<span className="mono">{summary.path}</span>}>
      {summary.noScenario ? (
        <p className="hint">
          This session has no scenario yet. {to(paths.scenarios(summary.id), 'Open the Scenarios page')} to see how to record one.
        </p>
      ) : summary.state === 'invalid' ? (
        <div className="alert" role="alert">
          <Icon name="alert" />
          <span>{summary.error ?? 'The session files are not valid.'}</span>
          <Link className="btn btn--plain" to={paths.settings(summary.id)}>
            Open settings
          </Link>
        </div>
      ) : null}
      <RecordingLine active={record.activeRecord} />
      <div className="blocks">
        <Block id="block-run" title="Last run" link={run ? to(paths.run(summary.id, run.id), 'Open run') : undefined}>
          {run ? (
            <>
              <div className="line">
                <Status value={runStatus(run)} />
                {run.total > 0 ? (
                  <span>{run.failed > 0 && !run.stopped ? `${run.failed} of ${plural(run.total, 'scenario')} failed` : plural(run.total, 'scenario')}</span>
                ) : null}
              </div>
              <p className="muted">{formatTime(run.startedAt, Date.now())}</p>
            </>
          ) : (
            <p>No run yet</p>
          )}
        </Block>
        <Block id="block-scenarios" title="Scenarios" link={to(paths.scenarios(summary.id), 'Open scenarios')}>
          {unknown ? (
            <p>Not known: the session files are damaged.</p>
          ) : count === 0 ? (
            <p>No scenario yet</p>
          ) : (
            <p>
              {withoutGolden > 0
                ? `${plural(count, 'scenario')}, ${withoutGolden} without a golden`
                : `${plural(count, 'scenario')}. Each has a golden.`}
            </p>
          )}
        </Block>
        <Block id="block-names" title="Names" link={to(paths.names(summary.id), 'Open names')}>
          <p>
            {unknown
              ? 'Not known: the session files are damaged.'
              : names.unnamed > 0
              ? `${names.unnamed} without a name${names.newCount > 0 ? `, ${names.newCount} new since the baseline` : ''}`
              : 'No component without a name found.'}
          </p>
        </Block>
      </div>
      <section className="runcommand" aria-labelledby="run-command">
        <h2 id="run-command">Run this session</h2>
        <RunStart id={summary.id} run={runState} />
        <p className="muted">
          {runState.canRun ? 'or in a terminal:' : 'Start this command in a terminal on the PC of the application.'}
        </p>
        <RunCommand text={runCommand} />
      </section>
    </Page>
  )
}
