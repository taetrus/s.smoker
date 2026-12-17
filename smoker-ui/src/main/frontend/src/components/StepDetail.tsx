import { useState, type ReactNode } from 'react'
import { useRevalidator } from 'react-router'
import { firstLine, nameOf } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import { withToken } from '../lib/token.ts'
import type { RunStep } from '../types.ts'
import { ApproveControl } from './ApproveControl.tsx'
import { Diffs } from './Diffs.tsx'
import { FactRows } from './FactRows.tsx'
import { Icon } from './Icon.tsx'
import { IgnoreControl } from './IgnoreControl.tsx'
import { TabPanel, Tabs, useTabParam, type TabItem } from './Tabs.tsx'

/**
 * Where an ignore request of a difference goes. The button shows only with this and `step.canIgnore` of the server. The
 * approve state is not the test: after the own write of an ignore the file is newer than the run, so the approve is refused.
 */
export type IgnoreTarget = { sessionId: string; runId: string; scenarioKey: string; onIgnored: () => void }

/** The name and the action of the step, then its differences. */
function Differences({ step, ignore }: { step: RunStep; ignore?: IgnoreTarget }) {
  const facts = [
    ...(nameOf(step.name, '') !== '' ? [{ label: 'Name', value: step.name as string }] : []),
    ...(step.action ? [{ label: 'Action', value: <span className="mono">{step.action}</span> }] : []),
  ]
  return (
    <>
      {facts.length > 0 ? <FactRows rows={facts} /> : null}
      {step.differences.length === 0 ? <p className="hint">This step has no differences.</p> : (
        <Diffs
          lines={step.differences}
          after={ignore && step.canIgnore ? (diff, pathId) => <IgnoreControl diff={diff} describedBy={pathId} {...ignore} /> : undefined}
        />
      )}
    </>
  )
}

function LogHits({ hits }: { hits: RunStep['logHits'] }) {
  if (hits.length === 0) return <p className="hint">This step has no log hits.</p>
  const now = Date.now()
  return (
    <ul className="hits">
      {hits.map((hit, index) => {
        const text = hit.text ?? hit.line ?? ''
        return (
          // biome-ignore lint/suspicious/noArrayIndexKey: the log hits of one step have no id and do not change order; StepBody gets a new key for each step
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

export function tabsOf(step: RunStep): TabItem[] {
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
export function defaultTab(step: RunStep): string {
  if (step.newState) return 'golden'
  if (step.differences.length > 0) return 'differences'
  if (step.error) return 'error'
  if (step.logHits.length > 0) return 'log'
  return 'differences'
}

/** The tab of the address (`?tab=`) for this step, and the function that selects another tab. */
export const useStepTab = (step: RunStep) => useTabParam(tabsOf(step), defaultTab(step))

/** The tabs of a step of a run and their bodies. The state of the bodies (an open log hit, a failed image) belongs to one step: the caller keys this by step. */
export function StepBody({ step, ignore }: { step: RunStep; ignore?: IgnoreTarget }) {
  const items = tabsOf(step)
  const [active, select] = useStepTab(step)
  return (
    <>
      <Tabs items={items} active={active} label="Details of the step" onChange={select} />
      <TabPanel id={active}>
        {active === 'golden' ? <NewGolden lines={step.newState ?? []} /> : null}
        {active === 'differences' ? <Differences step={step} ignore={ignore} /> : null}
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

/**
 * What an approve does for this step. A step that needs none says why an approve would not repair it. `undo` (the undo
 * line of the scenario) shows below it in the state `done`.
 */
export function StepApprove({ step, sessionId, runId, scenarioKey, undo }: {
  step: RunStep
  sessionId: string
  runId: string
  scenarioKey: string
  undo?: ReactNode
}) {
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
      <div className="approve write">
        <p className="hint approve__note">{note}</p>
        {undo}
      </div>
    )
  }
  return (
    <div className="approve write">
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
        undo={undo}
        primary
      />
      {note ? <p className="hint approve__note">{note}</p> : null}
    </div>
  )
}
