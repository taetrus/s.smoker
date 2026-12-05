import { useEffect, useState, type ReactNode } from 'react'
import { Outlet, useNavigate, useParams } from 'react-router'
import { getRunScenario, getScenario } from '../api.ts'
import { FactRows } from '../components/FactRows.tsx'
import { Icon } from '../components/Icon.tsx'
import { PageState } from '../components/PageState.tsx'
import { Panel } from '../components/Panel.tsx'
import { Row, RowList } from '../components/RowList.tsx'
import { isFailing } from '../components/Status.tsx'
import { StatusMark, statusWords, type StatusValue } from '../components/StatusMark.tsx'
import { useLiveRun, type LiveRun } from '../lib/liveRun.tsx'
import { paths } from '../lib/paths.ts'
import { nameOf, plural } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { RunLive, RunScenario, ScenarioDetail } from '../types.ts'
import { useRun, useRunId } from './RunRoute.tsx'
import { ScenarioAlerts, STEPS_ID, StepRows, stepName } from './RunWorkbench.tsx'
import { useSession } from './SessionLayout.tsx'

type LiveScenario = RunLive['scenarios'][number]

const SECOND_TRY = 'second try in a new JVM'

const two = (n: number) => String(n).padStart(2, '0')

/** `0:42`, `12:05`, `1:02:03`. Never negative. */
function clock(ms: number): string {
  const seconds = Math.max(0, Math.floor(ms / 1000))
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  return h > 0 ? `${h}:${two(m)}:${two(seconds % 60)}` : `${m}:${two(seconds % 60)}`
}

/** The step in work: `step 2 of 6: CLICK Save`. */
function stepText(s: LiveScenario): string {
  const step = s.currentStep
  if (!step) return ''
  const name = nameOf(step.name, '')
  // The server names the application start and the reset itself; they have no count. Without a known count there is no `step 1 of 0`.
  if (step.id === 'startup' || step.id === 'reset' || s.steps === 0) return name === '' ? step.id : name
  return `step ${s.doneSteps + 1} of ${s.steps}${name === '' ? '' : `: ${name}`}`
}

/** `1 of 6`; without a known count only the done steps. The stream can count more done steps than the file has now. */
const doneText = (s: LiveScenario) => (s.steps > 0 ? `${Math.min(s.doneSteps, s.steps)} of ${s.steps}` : String(s.doneSteps))

const liveStatus = (s: LiveScenario): StatusValue =>
  s.state === 'running' ? 'RUNNING' : s.state === 'waiting' ? 'WAITING' : (s.status ?? 'NO_RESULT')

/** The value of a scenario row: `Running · 1/6`, `Waiting`, `s004 failed` or the status. */
function rowValue(s: LiveScenario): string {
  if (s.state === 'running') return s.steps > 0 ? `Running · ${Math.min(s.doneSteps, s.steps)}/${s.steps}` : 'Running'
  if (s.state === 'waiting') return 'Waiting'
  return s.firstFailedStep ? `${s.firstFailedStep} failed` : statusWords[liveStatus(s)]
}

/** The text of the polite line, and whether the clock shows. */
function lineOf(live: RunLive | null, stopping: boolean): { text: string; clock: boolean } {
  if (stopping) return { text: 'Stopping… The application closes after the step in work.', clock: false }
  const all = live?.scenarios ?? []
  const done = all.filter((s) => s.state === 'done').length
  const running = all.findIndex((s) => s.state === 'running')
  if (all.length === 0 || (done === 0 && running < 0)) return { text: 'Starting…', clock: false }
  if (done === all.length) return { text: 'Finishing…', clock: false }
  const n = running >= 0 ? running + 1 : done + 1
  return { text: `Running · scenario ${n} of ${all.length}`, clock: true }
}

/** The scenario rows of a run in progress, in the order of the suite. Each row is a link (`to`). The workplace shows them too. */
export function LiveScenarioRows({ live, selectedKey, to }: { live: RunLive; selectedKey?: string; to: (key: string) => string }) {
  return (
    <RowList label="Scenarios">
      {live.scenarios.map((s) => {
        const status = liveStatus(s)
        return (
          <Row
            key={s.key}
            to={to(s.key)}
            mark={status}
            name={nameOf(s.name, s.key)}
            sub={s.attempt === 2 ? SECOND_TRY : undefined}
            value={rowValue(s)}
            selected={s.key === selectedKey}
            quiet={status === 'PASS'}
            failing={isFailing(status)}
          />
        )
      })}
    </RowList>
  )
}

/** The steps of the scenario file for a scenario in work or waiting. The stream has no status for each step, so a done step has no mark. */
function FileSteps({ s, steps }: { s: LiveScenario; steps: ScenarioDetail['steps'] }) {
  const done = Math.min(s.doneSteps, steps.length)
  const items: ReactNode[] = []
  let group: string | undefined
  steps.forEach((step, i) => {
    if (step.group && step.group !== group) {
      items.push(
        <li key={`group-${i}`} className="grp cap">
          {step.group}
        </li>,
      )
    }
    group = step.group
    const mark: StatusValue | undefined =
      step.id === s.firstFailedStep ? 'FAIL' : i < done ? undefined : s.state === 'running' && s.currentStep?.id === step.id ? 'RUNNING' : 'WAITING'
    items.push(
      <Row
        key={step.id}
        mark={mark}
        id={step.id}
        name={stepName(step)}
        value={mark ? statusWords[mark] : undefined}
        className={mark ? undefined : 'r--done'}
        failing={mark === 'FAIL'}
      />,
    )
  })
  return <RowList label="Steps">{items}</RowList>
}

type Loaded = { key: string; done: boolean; scenario?: RunScenario; file?: ScenarioDetail; error?: unknown }

/** Panel 2: a finished scenario shows the steps of its result, else the steps of its file. */
function LiveSteps({ s, list, selectedKey, stepId }: { s: LiveScenario | undefined; list: LiveScenario[]; selectedKey: string | undefined; stepId: string | undefined }) {
  const { summary } = useSession()
  const runId = useRunId()
  const navigate = useNavigate()
  const key = s?.key
  const done = s?.state === 'done'
  const [loaded, setLoaded] = useState<Loaded | null>(null)
  useEffect(() => {
    if (key === undefined) return
    let current = true
    const request: Promise<Loaded> = done
      ? getRunScenario(summary.id, runId, key).then((scenario) => ({ key, done, scenario }))
      : getScenario(summary.id, key).then((file) => ({ key, done, file }))
    request.then(
      (value) => current && setLoaded(value),
      (error: unknown) => current && setLoaded({ key, done, error }),
    )
    return () => {
      current = false
    }
  }, [summary.id, runId, key, done])
  const data = s && loaded && loaded.key === s.key && loaded.done === done ? loaded : null

  const label = data?.scenario
    ? `${nameOf(data.scenario.name, data.scenario.key)} · ${plural(data.scenario.steps.length, 'step')}`
    : s
      ? `${nameOf(s.name, s.key)} · ${plural(s.steps, 'step')}`
      : 'Steps'
  return (
    <Panel
      id={STEPS_ID}
      label={label}
      className="p2"
      actions={
        list.length > 0 && selectedKey !== undefined ? (
          <select
            className="p1sel"
            aria-label="Scenario"
            value={selectedKey}
            onChange={(event) => navigate(paths.runScenario(summary.id, runId, event.target.value))}
          >
            {list.map((e) => (
              <option key={e.key} value={e.key}>
                {`${nameOf(e.name, e.key)} · ${statusWords[liveStatus(e)]}`}
              </option>
            ))}
          </select>
        ) : null
      }
    >
      {s?.attempt === 2 ? (
        <div className="arows">
          <div className="arow">
            <Icon name="alert" />
            <span>{SECOND_TRY}</span>
          </div>
        </div>
      ) : null}
      {data?.error !== undefined ? <PageState.Failure error={data.error} /> : null}
      {data?.scenario ? (
        <>
          <ScenarioAlerts entry={data.scenario} />
          {data.scenario.steps.length > 0 ? (
            <StepRows entry={{ key: data.scenario.key, stepList: data.scenario.steps }} stepId={stepId} />
          ) : (
            <p className="hint pad">This run has no step details for this scenario.</p>
          )}
        </>
      ) : null}
      {data?.file && s ? <FileSteps s={s} steps={data.file.steps} /> : null}
    </Panel>
  )
}

/** Panel 3 without a selected step: the line and the facts of the selected scenario, the time, and the signs of an old state. */
function LiveFacts({ state, s }: { state: LiveRun | null; s: LiveScenario | undefined }) {
  const title = s ? nameOf(s.name, s.key) : 'Run in progress'
  useTitle(title)
  const text = lineOf(state?.live ?? null, state?.stopping ?? false)
  const startedAt = state?.live?.startedAt
  const status = s ? liveStatus(s) : undefined
  const rows =
    s && status
      ? [
          {
            label: 'State',
            value: (
              <span className="statusfact">
                <StatusMark value={status} />
                {statusWords[status]}
              </span>
            ),
          },
          { label: 'Done steps', value: doneText(s) },
          ...(s.state === 'running' && s.currentStep ? [{ label: 'Current step', value: stepText(s) }] : []),
        ]
      : []
  return (
    <Panel
      level={1}
      label={title}
      className="p3"
      actions={
        <a className="link backsteps" href={`#${STEPS_ID}`}>
          Back to the steps
        </a>
      }
    >
      {state?.stale && state.offline ? (
        <div className="arow arow--warn" role="alert">
          <Icon name="alert" />
          <span>No connection to the server. The rows and the time are old: they are from the last state the page got.</span>
        </div>
      ) : null}
      {state?.stale && !state.offline ? (
        <div className="arow arow--warn" role="alert">
          <Icon name="alert" />
          <span>The live state is not available. The rows and the time are old. Reload this page to look again.</span>
        </div>
      ) : null}
      {state?.gaveUp ? (
        <div className="arow arow--warn" role="alert">
          <Icon name="alert" />
          <span>The run did not end yet. Reload this page to look again.</span>
        </div>
      ) : null}
      <div className="livefacts" data-testid="runline">
        {/* The line and the facts are a polite live region; the clock is outside of it, so a screen reader does not announce each second. */}
        <div role="status" aria-live="polite">
          <p className="livefacts__line">{text.text}</p>
          {rows.length > 0 ? <FactRows rows={rows} /> : null}
        </div>
        {text.clock && startedAt !== undefined && state ? (
          <FactRows rows={[{ label: 'Time since the start', value: <span className="mono" data-testid="runclock">{clock(state.now - startedAt)}</span> }]} />
        ) : null}
      </div>
    </Panel>
  )
}

/**
 * The run workbench of a run in progress (spec section 9.3): the stream of the session frame gives the state. Panel 1 the
 * scenarios (the running one is selected until the user selects another one), panel 2 the steps of the selected scenario,
 * panel 3 the step of the address, else the live facts.
 */
export function RunLivePanels() {
  const state = useLiveRun()
  const run = useRun()
  const { summary } = useSession()
  const runId = useRunId()
  const { key, stepId } = useParams()
  const mine = state?.runId === runId ? state : null
  const live = mine?.live ?? null
  const list = live?.scenarios ?? []
  const selectedKey = key ?? list.find((s) => s.state === 'running')?.key ?? list[0]?.key
  const selected = list.find((s) => s.key === selectedKey)
  const startedAt = live?.startedAt ?? run?.summary.startedAt
  return (
    <div className="wb">
      <Panel label={startedAt !== undefined ? `Run · ${formatTime(startedAt, Date.now())}` : `Run · ${runId}`} count={list.length} className="p1">
        {live ? <LiveScenarioRows live={live} selectedKey={selectedKey} to={(k) => paths.runScenario(summary.id, runId, k)} /> : null}
      </Panel>
      <LiveSteps s={selected} list={list} selectedKey={selectedKey} stepId={stepId} />
      {stepId !== undefined ? <Outlet /> : <LiveFacts state={mine} s={selected} />}
    </div>
  )
}
