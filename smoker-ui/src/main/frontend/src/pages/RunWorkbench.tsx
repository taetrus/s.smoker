import { useEffect, type ReactNode } from 'react'
import { Navigate, Outlet, useNavigate, useParams, useRevalidator } from 'react-router'
import { BackToSteps } from '../components/BackToSteps.tsx'
import { ApiFailure } from '../api.ts'
import { ApproveControl } from '../components/ApproveControl.tsx'
import { FactRows } from '../components/FactRows.tsx'
import { Icon } from '../components/Icon.tsx'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { Row, RowList } from '../components/RowList.tsx'
import { isFailing } from '../components/Status.tsx'
import { statusWords, AlertMark } from '../components/StatusMark.tsx'
import { paths } from '../lib/paths.ts'
import { entryMark, failedScenario, firstTarget, nextFailure, orderScenarios, scenarioValue, seconds, verdict, type Entry, type Target } from '../lib/runView.ts'
import { counts, firstLine, nameOf, originText, plural } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { RunDetail, RunStepEntry } from '../types.ts'
import { useRun, useRunData, useRunId } from './RunRoute.tsx'
import { useSession } from './SessionLayout.tsx'

/** The id of panel 2, for the link `Back to the steps` of panel 3 (below 760 px panel 3 comes first). */
export const STEPS_ID = 'run-steps'

/** The address of a selection. */
export function pathOf(sessionId: string, runId: string, t: Target): string {
  return t.stepId ? paths.runStep(sessionId, runId, t.key, t.stepId) : paths.runScenario(sessionId, runId, t.key)
}

/** A click on a scenario selects its first failed step, else the scenario itself. */
function scenarioTarget(e: Entry): Target {
  const failed = failedScenario(e) ? e.stepList.find((s) => isFailing(s.status)) : undefined
  return failed ? { key: e.key, stepId: failed.id } : { key: e.key }
}

/** Panel 3 of the run workbench: a head with the title of the page (h1), and below 760 px the link back to the steps. */
export function DetailPanel({ label, actions, children }: { label: ReactNode; actions?: ReactNode; children: ReactNode }) {
  const run = useRun()
  // A run in progress has panel 2 too (the live workbench).
  const steps = run !== undefined && (run.summary.running === true || (run.summary.status !== 'NO_RESULT' && run.scenarios.length > 0))
  return (
    <Panel
      level={1}
      label={label}
      className="p3"
      actions={
        <>
          {actions}
          {steps ? (
            <BackToSteps target={STEPS_ID} />
          ) : null}
        </>
      }
    >
      {children}
    </Panel>
  )
}

/** The index of a run: the first failure, else the first scenario (with replace, so Back skips it). */
export function RunIndex() {
  const run = useRun()
  const { summary } = useSession()
  const runId = useRunId()
  const target = run ? firstTarget(run) : null
  return target ? <Navigate replace to={pathOf(summary.id, runId, target)} /> : null
}

const APPLICATION_TEXT = { none: 'Started for this run', started: 'Running, started by the tool', connected: 'Running, connected' }

function Details({ run }: { run: RunDetail }) {
  const facts: [string, string | undefined][] = [
    ['Run folder', run.summary.id],
    ['Java', run.javaVersion],
    ['Operating system', run.os],
    ['Locale', run.locale],
    ['Time zone', run.timeZone],
    ['Look and feel', run.lookAndFeel],
    ['Label', run.summary.label],
    ['Origin', originText(run.summary.origin)],
    ['Build', run.summary.build],
    ['Only', run.summary.only && run.summary.only.length > 0 ? run.summary.only.join(', ') : undefined], // F-38: a run of some scenarios
    ['Application', APPLICATION_TEXT[run.summary.application ?? 'none']], // where the application of the run came from (spec 10.4)
    ['Application starts', run.applicationStarts === undefined ? undefined : String(run.applicationStarts)],
  ]
  const rows: { label: string; value: ReactNode }[] = facts
    .filter((f): f is [string, string] => f[1] !== undefined && f[1] !== '')
    .map(([label, value]) => ({ label, value }))
  if (run.commandErrors.length > 0) {
    rows.push({
      label: 'Command errors',
      value: run.commandErrors.map((e, i) => (
        // biome-ignore lint/suspicious/noArrayIndexKey: texts of one result have no id, can repeat and do not change order
        <pre key={i} className="longtext mono">
          {e}
        </pre>
      )),
    })
  }
  return (
    <details className="fold">
      <summary>
        <Icon name="right" className="chev" />
        Run details
      </summary>
      <FactRows rows={rows} />
    </details>
  )
}

function ScenariosPanel({ run, selected }: { run: RunDetail; selected: string | undefined }) {
  const { summary } = useSession()
  const v = verdict(run)
  return (
    <Panel level="label" label={`Run · ${formatTime(run.summary.startedAt, Date.now())}`} count={run.scenarios.length > 0 ? run.scenarios.length : undefined} className="p1">
      <p className="verdict">
        <b className={`verdict--${v.tone}`}>{v.text}</b>
        {v.second ? <span>{v.second}</span> : null}
      </p>
      {run.scenarios.length > 0 ? (
        <RowList label="Scenarios">
          {orderScenarios(run.scenarios).map((e) => (
            <Row
              key={e.key}
              to={pathOf(summary.id, run.summary.id, scenarioTarget(e))}
              mark={entryMark(e)}
              name={nameOf(e.name, e.key)}
              sub={failedScenario(e) && !e.firstFailedStep && e.error ? firstLine(e.error) : undefined}
              value={scenarioValue(e)}
              selected={e.key === selected}
              quiet={(e.status === 'PASS' || e.status === 'SKIPPED') && !e.notRun}
              failing={failedScenario(e)}
            />
          ))}
        </RowList>
      ) : null}
      <Details run={run} />
    </Panel>
  )
}

const stepValue = (s: RunStepEntry) => (s.status === 'PASS' ? seconds(s.durationMs) : counts(s.differences, s.logHits) || statusWords[s.status])

/** The name of a step, else its action in mono; a step that the present file does not have shows its id only. */
export const stepName = (s: { name?: string; action?: string }) => (nameOf(s.name, '') !== '' ? s.name : s.action ? <span className="mono">{s.action}</span> : '')

/** The note, the warnings and the error of a scenario of a run: one alert row each, above its steps. */
export function ScenarioAlerts({ entry }: { entry: { note?: string; warnings: string[]; error?: string; notRun?: boolean } }) {
  if (!entry.note && entry.warnings.length === 0 && !entry.error) return null
  return (
    <div className="arows">
      {entry.note ? (
        <div className="arow">
          <AlertMark />
          <span>{entry.note}</span>
        </div>
      ) : null}
      {entry.warnings.map((w, i) => (
        // biome-ignore lint/suspicious/noArrayIndexKey: texts of one result have no id, can repeat and do not change order
        <div key={i} className="arow arow--warn">
          <AlertMark kind="warn" />
          <span>{w}</span>
        </div>
      ))}
      {entry.error ? (
        <div className={entry.notRun ? 'arow' : 'arow arow--fail'} role="alert">
          <AlertMark kind={entry.notRun ? undefined : 'fail'} />
          <pre className="mono longtext">{entry.error}</pre>
        </div>
      ) : null}
    </div>
  )
}

/** The steps of a scenario of a run (`stepList`, or the steps of `GET .../runs/{runId}/scenarios/{key}`): links to the step detail. */
export function StepRows({ entry, stepId }: { entry: { key: string; stepList: RunStepEntry[] }; stepId: string | undefined }) {
  const { summary } = useSession()
  const runId = useRunId()
  const items: ReactNode[] = []
  let group: string | undefined
  entry.stepList.forEach((s, i) => {
    if (s.group && s.group !== group) {
      items.push(
        // biome-ignore lint/suspicious/noArrayIndexKey: a group header has no id of its own, and a hand-edited file can omit or repeat a step id
        <li key={`group-${i}`} className="grp cap">
          {s.group}
        </li>,
      )
    }
    group = s.group
    items.push(
      <Row
        key={s.id}
        to={paths.runStep(summary.id, runId, entry.key, s.id)}
        mark={s.status}
        id={s.id}
        name={stepName(s)}
        value={stepValue(s)}
        selected={s.id === stepId}
        quiet={s.status === 'PASS' || s.status === 'SKIPPED'}
        failing={isFailing(s.status)}
      />,
    )
  })
  return <RowList label="Steps">{items}</RowList>
}

function StepsPanel({ run, entry, stepId }: { run: RunDetail; entry: Entry | undefined; stepId: string | undefined }) {
  const { summary } = useSession()
  const navigate = useNavigate()
  const { revalidate } = useRevalidator()
  const at: Target | null = entry ? { key: entry.key, stepId } : firstTarget(run)
  const next = at ? nextFailure(run, at, 1) : null
  const needed = entry?.approve.steps ?? []
  return (
    <Panel
      id={STEPS_ID}
      level="label"
      label={entry ? `${nameOf(entry.name, entry.key)} · ${plural(entry.steps, 'step')}` : (at?.key ?? '')}
      className="p2"
      actions={
        <button
          type="button"
          className="btn btn--small"
          aria-keyshortcuts="J"
          disabled={next === null}
          onClick={() => next && navigate(pathOf(summary.id, run.summary.id, next))}
        >
          Next failure
          {/* biome-ignore lint/a11y/noAriaHiddenOnFocusable: a kbd is not focusable; the key is in aria-keyshortcuts, so the name stays `Next failure` */}
          <kbd aria-hidden="true">J</kbd>
        </button>
      }
    >
      {entry ? (
        <>
          <ScenarioAlerts entry={entry} />
          {entry.stepList.length > 0 ? (
            <StepRows entry={entry} stepId={stepId} />
          ) : (
            <p className="hint pad">This run has no step details for this scenario.</p>
          )}
          {entry.approve.state !== 'none' ? (
            <div className="approve write">
              <ApproveControl
                key={entry.key}
                state={entry.approve}
                stepIds={needed}
                sessionId={summary.id}
                runId={run.summary.id}
                scenarioKey={entry.key}
                label={`Approve ${plural(needed.length, 'step')}`}
                question={`Make this state the golden of ${needed.length === 1 ? 'step' : `${needed.length} steps:`} ${needed.join(', ')}?`}
                done="Approved. Run the session again to see the new status."
                doneAfter={(n) => `Approved ${plural(n, 'step')}.`}
                onApproved={() => void revalidate()}
                primary={stepId === undefined}
              />
            </div>
          ) : null}
        </>
      ) : null}
    </Panel>
  )
}

/** A key without a modifier, outside a field and a menu. */
function plainKey(event: KeyboardEvent): boolean {
  if (event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return false
  const target = event.target
  return !(target instanceof Element && target.closest('input, textarea, select, [contenteditable], [role=menu]'))
}

/** J and K go to the next and the previous failure. */
function useFailureKeys(run: RunDetail | undefined, at: Target | null) {
  const navigate = useNavigate()
  const { summary } = useSession()
  useEffect(() => {
    if (!run || !at) return
    function onKey(event: KeyboardEvent) {
      const key = event.key.toLowerCase() // Caps Lock gives `J` without Shift
      const dir = key === 'j' ? 1 : key === 'k' ? -1 : 0
      if (dir === 0 || !plainKey(event) || !run || !at) return
      const target = nextFailure(run, at, dir)
      if (!target) return
      event.preventDefault()
      navigate(pathOf(summary.id, run.summary.id, target))
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [run, at?.key, at?.stepId, navigate, summary.id]) // `at` is new at each render; its parts decide
}

/** A run without a result, or with no scenario: panels 2 and 3 are one panel. */
function NoSteps({ run }: { run: RunDetail }) {
  const noResult = run.summary.status === 'NO_RESULT'
  const label = noResult ? 'No result' : 'No scenario ran'
  useTitle(label)
  return (
    <Panel level={1} label={label} className="p23">
      {noResult ? <p className="hint pad">The run has no result. If it has a log, the end of it shows below.</p> : null}
      {run.cliOutput ? (
        <pre className="longtext mono cli" role="region" aria-label="End of the log of the run" tabIndex={0}>
          {run.cliOutput}
        </pre>
      ) : null}
    </Panel>
  )
}

/**
 * The run workbench of a finished run (spec section 9.1): panel 1 the verdict and the scenarios, panel 2 the steps of the
 * scenario of the address, panel 3 the child route (a step or the scenario facts).
 */
export function RunWorkbench() {
  const data = useRunData()
  const { key, stepId } = useParams()
  const runId = useRunId()
  const run = 'run' in data ? data.run : undefined
  const entry = run && key !== undefined ? run.scenarios.find((e) => e.key === key) : undefined
  const at: Target | null = run ? (key !== undefined ? { key, stepId } : firstTarget(run)) : null
  useFailureKeys(run, at)
  // Without the token the page shows the token state of the route (WP-11); another failure keeps panel 3.
  if ('error' in data && data.error instanceof ApiFailure && data.error.status === 401) throw data.error
  if (!run) {
    return (
      <div className="wb">
        <Panel level="label" label={`Run · ${runId}`} className="p1">
          <PageState.Failure error={'error' in data ? data.error : undefined} />
        </Panel>
        <Outlet />
      </div>
    )
  }
  if (run.summary.status === 'NO_RESULT' || run.scenarios.length === 0) {
    return (
      <div className="wb wb--merged">
        <ScenariosPanel run={run} selected={undefined} />
        <NoSteps run={run} />
      </div>
    )
  }
  return (
    <div className="wb">
      <ScenariosPanel run={run} selected={key ?? at?.key} />
      <StepsPanel run={run} entry={entry ?? (key === undefined && at ? run.scenarios.find((e) => e.key === at.key) : undefined)} stepId={stepId} />
      <Outlet />
    </div>
  )
}
