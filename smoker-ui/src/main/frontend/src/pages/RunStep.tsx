import { useState } from 'react'
import { useLoaderData, useParams, useSearchParams } from 'react-router'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { Status } from '../components/Status.tsx'
import { TabPanel, Tabs, type TabItem } from '../components/Tabs.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { parseDiffLine } from '../lib/diffLine.ts'
import { firstLine } from '../lib/text.ts'
import { formatTime } from '../lib/time.ts'
import { paths } from '../lib/paths.ts'
import type { RunStep } from '../types.ts'
import { useRun, useRunCrumbs } from './RunRoute.tsx'
import { useSession } from './SessionLayout.tsx'

function Differences({ lines }: { lines: string[] }) {
  if (lines.length === 0) return <p className="hint">This step has no differences.</p>
  return (
    <ul className="diffs">
      {lines.map((line, index) => {
        const diff = parseDiffLine(line)
        return diff ? (
          <li key={index} className="diff">
            <p className="mono diff__path">
              {diff.path} <span className="muted">· {diff.attr}</span>
            </p>
            <dl>
              <dt>Expected</dt>
              <dd>
                <span className="val mono">{diff.expected}</span>
              </dd>
              <dt>Actual</dt>
              <dd>
                <span className="val val--actual mono">{diff.actual}</span>
              </dd>
            </dl>
          </li>
        ) : (
          <li key={index} className="diff">
            <pre className="mono longtext">{line}</pre>
          </li>
        )
      })}
    </ul>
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
    <a className="shot" href={step.screenshot} target="_blank" rel="noreferrer">
      <img src={step.screenshot} alt={`Screenshot of step ${step.id}`} onError={() => setFailed(true)} />
    </a>
  )
}

function tabsOf(step: RunStep): TabItem[] {
  return [
    { id: 'differences', label: `Differences · ${step.differences.length}` },
    { id: 'log', label: `Log hits · ${step.logHits.length}` },
    { id: 'screenshot', label: 'Screenshot' },
    ...(step.threadDump ? [{ id: 'thread', label: 'Thread dump' }] : []),
    ...(step.error ? [{ id: 'error', label: 'Error' }] : []),
  ]
}

/** No differences: the error, else the log hits, show first. */
function defaultTab(step: RunStep): string {
  if (step.differences.length > 0) return 'differences'
  if (step.error) return 'error'
  if (step.logHits.length > 0) return 'log'
  return 'differences'
}

/** The state of the panels (an open log hit, a failed image) belongs to one step: the page keys this by step. */
function StepBody({ step }: { step: RunStep }) {
  const [params, setParams] = useSearchParams()
  const items = tabsOf(step)
  const asked = params.get('tab')
  const active = items.some((i) => i.id === asked) ? (asked as string) : defaultTab(step)
  return (
    <>
      <Tabs
        items={items}
        active={active}
        label="Details of the step"
        onChange={(id) => setParams({ tab: id }, { replace: true, defaultShouldRevalidate: false })}
      />
      <TabPanel id={active}>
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

export function RunStepPage() {
  const step = useLoaderData() as RunStep
  const { key } = useParams() as { key: string }
  const { summary } = useSession()
  const run = useRun()
  const crumbs = useRunCrumbs()
  const scenario = run.scenarios.find((s) => s.key === key)
  return (
    <>
      <TopBar
        crumbs={[
          ...crumbs,
          { label: scenario?.name ?? key, to: paths.runScenario(summary.id, run.summary.id, key) },
          { label: step.id },
        ]}
      />
      <Page
        title={
          <>
            {step.name}
            <Status value={step.status} />
          </>
        }
        documentTitle={step.name}
        meta={step.action ? <span className="mono">{step.action}</span> : undefined}
      >
        <StepBody key={`${key}/${step.id}`} step={step} />
      </Page>
    </>
  )
}
