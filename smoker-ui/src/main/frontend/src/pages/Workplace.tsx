import type { ReactNode } from 'react'
import { Link, useLoaderData } from 'react-router'
import { getRun, getRuns } from '../api.ts'
import { Icon } from '../components/Icon.tsx'
import { Panel } from '../components/Panel.tsx'
import { RecordingLine } from '../components/RecordingLine.tsx'
import { Row, RowList } from '../components/RowList.tsx'
import { REASON_TEXTS } from '../components/RunControl.tsx'
import { RunCommand } from '../components/RunCommand.tsx'
import { WaitingLine } from '../components/WaitingLine.tsx'
import { isFailing, runStatus } from '../components/Status.tsx'
import { statusWords, AlertMark } from '../components/StatusMark.tsx'
import { useLiveRun } from '../lib/liveRun.tsx'
import { needsAction, newestEntry, type ActionItem } from '../lib/needsAction.ts'
import { paths } from '../lib/paths.ts'
import { failedScenario, orderScenarios, scenarioValue, verdict, type Entry } from '../lib/runView.ts'
import { nameOf, originBuild, plural, withoutPrefix } from '../lib/text.ts'
import { formatTime, formatTimes } from '../lib/time.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { RunDetail, RunSummary, SessionDetail } from '../types.ts'
import { LiveScenarioRows } from './RunLivePanels.tsx'
import { useSession } from './SessionLayout.tsx'

/**
 * The data of the workplace. `runsError`: the run list was not readable (the server refuses it for a damaged or missing session).
 * `earlier`: after a run of some scenarios (`only`, F-38), the runs before it, newest first, up to the newest full run.
 */
export type WorkplaceData = { runs: RunSummary[]; last?: RunDetail; earlier?: RunDetail[]; runsError?: unknown }

/**
 * The run list, then the newest run when there is one. A failure of the run gives no `last`; the page stays. After a run of
 * some scenarios, the earlier runs up to the newest finished full run give the other scenarios (spec 8.2). A run that
 * was not readable ends that list.
 */
export async function loadWorkplace(id: string): Promise<WorkplaceData> {
  let runs: RunSummary[]
  try {
    runs = await getRuns(id)
  } catch (runsError) {
    return { runs: [], runsError }
  }
  if (runs.length === 0) return { runs }
  let last: RunDetail
  try {
    last = await getRun(id, runs[0].id)
  } catch {
    return { runs }
  }
  const earlier: RunDetail[] = []
  if (last.summary.only) {
    for (const r of runs.slice(1)) {
      if (r.running || r.status === 'NO_RESULT') continue
      try {
        earlier.push(await getRun(id, r.id))
      } catch {
        break
      }
      if (!r.only && final(r)) break
    }
  }
  return { runs, last, earlier }
}

/** The runs that the panel `Runs` shows. */
const NEWEST = 10

const markOf = (e: Entry) => (e.notRun ? 'NOT_RUN' : e.status)

/** A run with a final count: not in progress, not stopped, with a result. */
const final = (run: RunSummary) => !run.running && !run.stopped && run.status !== 'NO_RESULT'

/** The scenarios of a run, each a link to the scenario in the run. */
function ScenarioRows({ id, run }: { id: string; run: RunDetail }) {
  if (run.scenarios.length === 0) return null
  return (
    <RowList label="Scenarios">
      {orderScenarios(run.scenarios).map((e) => (
        <Row
          key={e.key}
          to={paths.runScenario(id, run.summary.id, e.key)}
          mark={markOf(e)}
          markLabel
          name={nameOf(e.name, e.key)}
          value={scenarioValue(e)}
          quiet={(e.status === 'PASS' || e.status === 'SKIPPED') && !e.notRun}
          failing={failedScenario(e)}
        />
      ))}
    </RowList>
  )
}

/** One row of `Needs action`. A scenario row reads its entry of the newest run that ran it for the mark and the value. */
function ActionRow({ item, runs }: { item: ActionItem; runs: RunDetail[] }) {
  switch (item.kind) {
    case 'running':
      return <Row mark="RUNNING" name="A run is in progress." />
    case 'noGolden':
      return <Row to={item.to} mark="NO_GOLDEN" name="Scenarios" value={item.count === 1 ? '1 scenario has no golden' : `${item.count} scenarios have no golden`} />
    case 'names':
      return <Row to={item.to} name="Names" value={plural(item.count, 'new name')} />
    default: {
      const entry = newestEntry(runs, item.key)
      const failed = item.kind === 'failed'
      return (
        <Row
          to={item.to}
          mark={entry ? markOf(entry) : failed ? 'FAIL' : 'NO_GOLDEN'}
          markLabel
          name={item.name}
          value={failed ? (entry ? scenarioValue(entry) : '') : `Approve ${plural(item.steps, 'step')}`}
          failing={failed}
        />
      )
    }
  }
}

/** The states of the session of today, as one alert row of the panel `Last run` (spec section 8.2). */
function stateRow(session: SessionDetail): ReactNode {
  const { summary } = session
  const settings = (
    <Link className="link" to={paths.settings(summary.id)}>
      Open settings
    </Link>
  )
  if (summary.state === 'missing') {
    return (
      <div className="arow arow--fail" role="alert">
        <AlertMark kind="fail" />
        <span className="arow__text">{summary.error ?? 'The folder of this session was not found.'}</span>
        {settings}
      </div>
    )
  }
  if (summary.noScenario) {
    return (
      <div className="arow">
        <AlertMark />
        <p className="hint">
          This session has no scenario yet.{' '}
          <Link className="link" to={paths.scenarios(summary.id)}>
            Open the Scenarios page
          </Link>{' '}
          to see how to record one.
        </p>
      </div>
    )
  }
  if (summary.state === 'invalid') {
    return (
      <div className="arow arow--fail" role="alert">
        <AlertMark kind="fail" />
        <span className="arow__text">{summary.error ?? 'The session files are not valid.'}</span>
        {settings}
      </div>
    )
  }
  return null
}

/** The session workplace (spec section 8): what needs action, the last run, the newest runs. It replaces the Overview. */
export function WorkplacePage() {
  const { runs, last, earlier = [], runsError } = useLoaderData() as WorkplaceData
  const session = useSession()
  const { summary, run, record, runCommand } = session
  const id = summary.id
  useTitle(summary.name)
  const live = useLiveRun()
  const running = live !== null || last?.summary.running === true
  const items = needsAction(session, last, running, earlier)
  const shown = last ? [last, ...earlier] : []
  // A run of some scenarios names them in the head of `Last run` (F-38).
  const only = last?.summary.only && last.summary.only.length > 0 ? `only ${last.summary.only.join(', ')}` : null
  const hasRun = last !== undefined || runs.length > 0 || running
  const state = stateRow(session)
  // The server gives `invalid` for each session that is not ok, also a missing folder and a new empty session. Panel 2
  // explains these states, so panel 1 shows the reason `invalid` only when panel 2 has no state row.
  const reason = !run.canRun && (run.reason === 'noAgent' || (run.reason === 'invalid' && state === null)) ? REASON_TEXTS[run.reason] : undefined
  // The empty text of panel 1. Without a run it asks for a run, so panel 2 does not say `No run yet` again.
  // When the run list was not readable, it is not known whether the session has a run. A session without a scenario cannot
  // run: panel 2 says to record one, so panel 1 does not ask for a run (WP-16 browser pass D-9).
  const empty =
    items.length === 0 && reason === undefined && summary.state !== 'missing' && (hasRun || runsError === undefined)
      ? hasRun
        ? 'Nothing to do.'
        : summary.noScenario
          ? null
          : 'No run yet. Start a run.'
      : null
  const startedAt = live?.live?.startedAt ?? last?.summary.startedAt
  const times = formatTimes(runs.slice(0, NEWEST).map((r) => r.startedAt), Date.now())
  const v = last && !running ? verdict(last) : null

  return (
    <div className="work">
      <Panel level="label" label="Needs action" count={items.length > 0 ? items.length : undefined} className="todo">
        <RecordingLine active={record.activeRecord} />
        <WaitingLine waiting={run.waiting} />
        {reason !== undefined ? (
          <div className="arow arow--warn">
            <AlertMark kind="warn" />
            <span className="arow__text">{reason}</span>
          </div>
        ) : null}
        {items.length > 0 ? (
          <RowList label="Needs action">
            {items.map((item) => (
              <ActionRow key={'key' in item ? `${item.kind} ${item.key}` : item.kind} item={item} runs={shown} />
            ))}
          </RowList>
        ) : null}
        {empty !== null ? <p className="pempty">{empty}</p> : null}
      </Panel>

      <Panel level={1} label={startedAt !== undefined ? `Last run · ${formatTime(startedAt, Date.now())}` : 'Last run'} className="last">
        {state}
        {only !== null ? <p className="runmeta">{only}</p> : null}
        {running ? (
          live?.live ? (
            <LiveScenarioRows live={live.live} to={(k) => paths.runScenario(id, live.runId, k)} />
          ) : last ? (
            // Before the first state of the stream: the scenarios of the run as the server gives them, without a verdict.
            <ScenarioRows id={id} run={last} />
          ) : null
        ) : last && v ? (
          <>
            <p className="verdict">
              <b className={`verdict--${v.tone}`}>{v.text}</b>
              {v.second ? <span>{v.second}</span> : null}
            </p>
            <ScenarioRows id={id} run={last} />
          </>
        ) : !hasRun && state === null && empty === null && runsError === undefined ? (
          <p className="pempty">No run yet</p>
        ) : null}
      </Panel>

      <Panel
        label="Runs"
        className="runs"
        actions={
          <Link className="link" to={paths.runs(id)}>
            All runs
          </Link>
        }
      >
        {runsError !== undefined && summary.state === 'ok' ? (
          <div className="arow arow--fail" role="alert">
            <AlertMark kind="fail" />
            <span className="arow__text">{runsError instanceof Error ? withoutPrefix(runsError.message) : 'The runs were not readable.'}</span>
          </div>
        ) : null}
        {runs.length > 0 ? (
          <RowList label="Runs">
            {runs.slice(0, NEWEST).map((r, i) => {
              // The mark is named by the status where the value is a count; else the value is the status text.
              const status = runStatus(r)
              return (
                <Row
                  key={r.id}
                  to={paths.run(id, r.id)}
                  mark={status}
                  markLabel={final(r)}
                  name={<span className="mono">{times[i]}</span>}
                  sub={originBuild(r.origin, r.build, r.application, r.only)}
                  value={final(r) ? `${r.failed}/${r.total}` : statusWords[status]}
                  quiet={status === 'PASS'}
                  failing={isFailing(status)}
                />
              )
            })}
          </RowList>
        ) : null}
        <details className="fold">
          <summary>
            <Icon name="right" className="chev" />
            Run from a terminal
          </summary>
          <div className="fold__body">
            <RunCommand text={runCommand} />
          </div>
        </details>
      </Panel>
    </div>
  )
}
