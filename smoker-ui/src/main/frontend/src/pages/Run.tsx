import { Fold, RowLink, Rows } from '../components/Rows.tsx'
import { Page } from '../components/Page.tsx'
import { isFailing, runStatus } from '../components/Status.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import { firstLine, nameOf, plural } from '../lib/text.ts'
import { formatDuration, formatTime } from '../lib/time.ts'
import type { RunDetail } from '../types.ts'
import { useRunCrumbs, useRunData } from './RunRoute.tsx'
import { RunLivePage } from './RunLive.tsx'
import { useSession } from './SessionLayout.tsx'

type Scenario = RunDetail['scenarios'][number]

function titleOf(run: RunDetail): string {
  const all = run.scenarios
  const failed = all.filter((s) => isFailing(s.status)).length
  const noGolden = all.filter((s) => s.status === 'NO_GOLDEN').length
  if (runStatus(run.summary) === 'NO_RESULT') return 'No result'
  if (run.summary.stopped) return 'Stopped'
  if (all.length === 0) return 'No scenario ran'
  if (failed > 0) return `${failed} of ${plural(all.length, 'scenario')} failed`
  if (noGolden > 0) return `${plural(all.length, 'scenario')}, ${noGolden} without golden`
  return all.length === 1 ? 'The scenario passed' : `All ${all.length} scenarios passed`
}

/** The first failed step and one reason: `s004 greet · 3 differences`, `2 log hits`, or the first line of the error. */
function whyOf(s: Scenario): string | undefined {
  const step = s.firstFailedStep
  const reason = step
    ? step.differences > 0
      ? plural(step.differences, 'difference')
      : step.logHits > 0
        ? plural(step.logHits, 'log hit')
        : undefined
    : undefined
  const error = s.error ? firstLine(s.error) : undefined
  const why = reason ?? error
  const where = step ? (nameOf(step.name, '') === '' ? step.id : `${step.id} ${step.name}`) : undefined
  return [where, why].filter(Boolean).join(' · ') || undefined
}

function Details({ run }: { run: RunDetail }) {
  const facts: [string, string | undefined][] = [
    ['Run folder', run.summary.id],
    ['Java', run.javaVersion],
    ['Operating system', run.os],
    ['Locale', run.locale],
    ['Time zone', run.timeZone],
    ['Look and feel', run.lookAndFeel],
    ['Label', run.summary.label],
    ['Application starts', run.applicationStarts === undefined ? undefined : String(run.applicationStarts)],
  ]
  const shown = facts.filter((f): f is [string, string] => f[1] !== undefined && f[1] !== '')
  if (shown.length === 0 && run.commandErrors.length === 0) return null
  return (
    <details className="plain-fold run-details">
      <summary>Run details</summary>
      <dl className="readonly">
        {shown.map(([label, value]) => (
          <div key={label}>
            <dt>{label}</dt>
            <dd>{value}</dd>
          </div>
        ))}
        {run.commandErrors.length > 0 ? (
          <div>
            <dt>Command errors</dt>
            <dd>
              {run.commandErrors.map((e, i) => (
                <pre key={i} className="longtext mono">
                  {e}
                </pre>
              ))}
            </dd>
          </div>
        ) : null}
      </dl>
    </details>
  )
}

/** The page of a run: the live page while the run is in progress, else the result. */
export function RunPage() {
  const data = useRunData()
  if ('error' in data) throw data.error
  return data.run.summary.running ? <RunLivePage /> : <FinishedRunPage />
}

function FinishedRunPage() {
  const data = useRunData()
  if ('error' in data) throw data.error
  const run = data.run
  const { summary: session } = useSession()
  const crumbs = useRunCrumbs()
  const { summary } = run
  const link = (s: Scenario) => paths.runScenario(session.id, summary.id, s.key)
  const failed = run.scenarios.filter((s) => isFailing(s.status))
  const noGolden = run.scenarios.filter((s) => s.status === 'NO_GOLDEN')
  const passed = run.scenarios.filter((s) => s.status === 'PASS')
  const title = titleOf(run)
  const now = Date.now()
  const meta = [formatTime(summary.startedAt, now), summary.finishedAt > 0 ? formatDuration(summary.finishedAt - summary.startedAt) : undefined]
    .filter(Boolean)
    .join(' · ')
  return (
    <>
      <TopBar crumbs={crumbs} />
      <Page title={title} meta={meta}>
        {runStatus(summary) === 'NO_RESULT' ? (
          <p className="hint">The run has no result. If it has a log, the end of it shows below.</p>
        ) : null}
        {run.cliOutput ? <pre className="longtext mono scroll" role="region" aria-label="End of the log of the run" tabIndex={0}>
            {run.cliOutput}
          </pre> : null}
        {failed.length + noGolden.length + passed.length > 0 ? (
          <Rows boxed>
            {failed.map((s) => (
              <RowLink key={s.key} to={link(s)} status={s.status} name={nameOf(s.name, s.key)} sub={whyOf(s)} />
            ))}
            {noGolden.map((s) => (
              <RowLink key={s.key} to={link(s)} status={s.status} name={nameOf(s.name, s.key)} fact={plural(s.steps, 'step')} />
            ))}
            {passed.length > 0 ? (
              <Fold status="PASS" label={`${passed.length} passed`} fact="Show" openFact="Hide">
                {passed.map((s) => (
                  <RowLink key={s.key} to={link(s)} name={nameOf(s.name, s.key)} fact={plural(s.steps, 'step')} />
                ))}
              </Fold>
            ) : null}
          </Rows>
        ) : null}
        <Details run={run} />
      </Page>
    </>
  )
}

