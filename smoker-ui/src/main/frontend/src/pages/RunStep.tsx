import { useState } from 'react'
import { useLoaderData, useParams, useRevalidator } from 'react-router'
import { ApproveControl } from '../components/ApproveControl.tsx'
import { Diffs } from '../components/Diffs.tsx'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { Status } from '../components/Status.tsx'
import { TabPanel, Tabs, useTabParam, type TabItem } from '../components/Tabs.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { firstLine, nameOf } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import { paths } from '../lib/paths.ts'
import { withToken } from '../lib/token.ts'
import type { RunStep } from '../types.ts'
import { useRun, useRunCrumbs, useRunId } from './RunRoute.tsx'
import { useSession } from './SessionLayout.tsx'

function Differences({ lines }: { lines: string[] }) {
  if (lines.length === 0) return <p className="hint">This step has no differences.</p>
  return <Diffs lines={lines} />
}

function LogHits({ hits }: { hits: RunStep['logHits'] }) {
  if (hits.length === 0) return <p className="hint">This step has no log hits.</p>
  const now = Date.now()
  return (
    <ul className="hits">
      {hits.map((hit, index) => {
        const text = hit.text ?? hit.line ?? ''
        return (
          <li key={index}>
            <details className="hit">
              <summary>
                <Icon name="right" className="chev" />
                <span className="mono hit__source">{hit.source}</span>
                <span className="muted hit__time">{formatTime(hit.timestamp, now)}</span>
                <span className="mono hit__line">{firstLine(text)}</span>
              </summary>
              <pre className="mono longtext">{text}</pre>
            </details>
          </li>
        )
      })}
    </ul>
  )
}

function Screenshot({ step }: { step: RunStep }) {
  const [failed, setFailed] = useState(false)
  if (!step.screenshot) return <p className="hint">This step has no screenshot.</p>
  if (failed) return <p className="hint">The screenshot could not be loaded.</p>
  return (
    <a className="shot" href={withToken(step.screenshot)} target="_blank" rel="noreferrer">
      <img src={withToken(step.screenshot)} alt={`Screenshot of step ${step.id}`} onError={() => setFailed(true)} />
    </a>
  )
}

function NewGolden({ lines }: { lines: string[] }) {
  if (lines.length === 0) return <p className="hint">The new golden of this step is the same as the step before.</p>
  return <Diffs lines={lines} first="Before" second="After" neutral />
}

function tabsOf(step: RunStep): TabItem[] {
  return [
    ...(step.newState ? [{ id: 'golden', label: `New golden · ${step.newState.length}` }] : []),
    { id: 'differences', label: `Differences · ${step.differences.length}` },
    { id: 'log', label: `Log hits · ${step.logHits.length}` },
    { id: 'screenshot', label: 'Screenshot' },
    ...(step.threadDump ? [{ id: 'thread', label: 'Thread dump' }] : []),
    ...(step.error ? [{ id: 'error', label: 'Error' }] : []),
  ]
}

/** No differences: the error, else the log hits, show first. */
function defaultTab(step: RunStep): string {
  if (step.newState) return 'golden'
  if (step.differences.length > 0) return 'differences'
  if (step.error) return 'error'
  if (step.logHits.length > 0) return 'log'
  return 'differences'
}

/** The state of the panels (an open log hit, a failed image) belongs to one step: the page keys this by step. */
function StepBody({ step }: { step: RunStep }) {
  const items = tabsOf(step)
  const [active, select] = useTabParam(items, defaultTab(step))
  return (
    <>
      <Tabs
        items={items}
        active={active}
        label="Details of the step"
        onChange={select}
      />
      <TabPanel id={active}>
        {active === 'golden' ? <NewGolden lines={step.newState ?? []} /> : null}
        {active === 'differences' ? <Differences lines={step.differences} /> : null}
        {active === 'log' ? <LogHits hits={step.logHits} /> : null}
        {active === 'screenshot' ? <Screenshot step={step} /> : null}
        {active === 'thread' ? (
          <pre className="mono longtext scroll" tabIndex={0} role="region" aria-label="Thread dump">
            {step.threadDump}
          </pre>
        ) : null}
        {active === 'error' ? <pre className="mono longtext">{step.error}</pre> : null}
      </TabPanel>
    </>
  )
}

/** What an approve does for this step. A step that needs none says why an approve would not repair it. */
function StepApprove({ step, sessionId, runId, scenarioKey }: { step: RunStep; sessionId: string; runId: string; scenarioKey: string }) {
  const { revalidate } = useRevalidator()
  const none = step.approve.state === 'none'
  const done = step.approve.state === 'done'
  // A log hit with a golden that equals this state (`none` or `done`): the note, not `Approved.` (design section 10).
  const note =
    none && step.waitTimeout
      ? 'An approve does not repair this step: the wait condition did not become true.'
      : (none || done) && step.logHits.length > 0
        ? 'An approve does not repair this step: the log has a hit.'
        : step.approve.state === 'open' && step.logHits.length > 0
          ? 'The log hit stays after an approve.'
          : null
  if (none && note === null) return null
  if (done && note !== null) {
    return (
      <div className="approve">
        <p className="hint approve__note">{note}</p>
      </div>
    )
  }
  return (
    <div className="approve">
      <ApproveControl
        state={step.approve}
        stepIds={[step.id]}
        sessionId={sessionId}
        runId={runId}
        scenarioKey={scenarioKey}
        label="Approve this step"
        question={`Make this state the golden of ${step.id}?`}
        done="Approved. Run the session again to see the new status."
        onApproved={() => void revalidate()}
      />
      {note ? <p className="hint approve__note">{note}</p> : null}
    </div>
  )
}

export function RunStepPage() {
  const step = useLoaderData() as RunStep
  const { key } = useParams() as { key: string }
  const { summary } = useSession()
  const runId = useRunId()
  const run = useRun()
  const crumbs = useRunCrumbs()
  const scenario = run?.scenarios.find((s) => s.key === key)
  return (
    <>
      <TopBar
        crumbs={[
          ...crumbs,
          { label: nameOf(scenario?.name, key), to: paths.runScenario(summary.id, runId, key) },
          { label: step.id },
        ]}
      />
      <Page
        title={
          <>
            {nameOf(step.name, step.id)}
            <Status value={step.status} />
          </>
        }
        documentTitle={nameOf(step.name, step.id)}
        meta={step.action ? <span className="mono">{step.action}</span> : undefined}
      >
        <StepApprove key={`approve/${key}/${step.id}`} step={step} sessionId={summary.id} runId={runId} scenarioKey={key} />
        <StepBody key={`${key}/${step.id}`} step={step} />
      </Page>
    </>
  )
}
