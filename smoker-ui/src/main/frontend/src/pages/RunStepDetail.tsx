import { useEffect, useState } from 'react'
import { isRouteErrorResponse, useLoaderData, useParams, useRevalidator, useRouteError } from 'react-router'
import { ApiFailure, getScenario, getScenarioStep, undoScenario } from '../api.ts'
import { HistoryStrip } from '../components/HistoryStrip.tsx'
import { PageState } from '../components/PageState.tsx'
import { StepApprove, StepBody, useStepTab } from '../components/StepDetail.tsx'
import { statusWords } from '../components/StatusMark.tsx'
import { UndoLine } from '../components/UndoLine.tsx'
import { paths } from '../lib/paths.ts'
import { nameOf, plural } from '../lib/text.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { RunStep, ScenarioStep, UndoInfo } from '../types.ts'
import { useRun, useRunId } from './RunRoute.tsx'
import { DetailPanel } from './RunWorkbench.tsx'
import { useSession } from './SessionLayout.tsx'

/** `s003 · 1 difference`, `s001 · 2 log hits`, else the step id and its status. */
function headOf(step: RunStep): string {
  if (step.differences.length > 0) return `${step.id} · ${plural(step.differences.length, 'difference')}`
  if (step.logHits.length > 0) return `${step.id} · ${plural(step.logHits.length, 'log hit')}`
  return `${step.id} · ${statusWords[step.status]}`
}

/** Panel 3 for a step of a run: the tabs, the history strip of the step, and the step approve at the bottom. */
export function RunStepDetail() {
  const step = useLoaderData() as RunStep
  const { key } = useParams() as { key: string }
  const { summary } = useSession()
  const runId = useRunId()
  const run = useRun()
  const { revalidate } = useRevalidator()
  const [, select] = useStepTab(step)
  const id = summary.id
  useTitle(`${nameOf(run?.scenarios.find((e) => e.key === key)?.name, key)} · ${step.id}`)

  // The history and the undo load after the detail; a failure of these requests shows nothing.
  const [history, setHistory] = useState<ScenarioStep['history'] | null>(null)
  useEffect(() => {
    let live = true
    setHistory(null)
    getScenarioStep(id, key, step.id).then(
      (s) => live && setHistory(s.history),
      () => undefined,
    )
    return () => {
      live = false
    }
  }, [id, key, step.id])

  const done = step.approve.state === 'done'
  const [undo, setUndo] = useState<UndoInfo | null>(null)
  // Stable values only: a new load of the same step (the 4 s refresh of a busy machine, WP-14) gives a new object, and
  // a dependency on it closed an open `Take back` question (final review I-3). An approve or its undo changes `done`.
  useEffect(() => {
    setUndo(null)
    if (!done) return
    let live = true
    getScenario(id, key).then(
      (s) => live && setUndo(s.undo?.what === 'approve' ? s.undo : null),
      () => undefined,
    )
    return () => {
      live = false
    }
  }, [id, key, done, step.id])

  const historyLink = (other: string) =>
    // A step that was not in that run has no page in it: the link goes to the run.
    history?.find((h) => h.runId === other)?.status === 'NONE' ? paths.run(id, other) : paths.runStep(id, other, key, step.id)

  return (
    <DetailPanel
      label={headOf(step)}
      actions={
        step.screenshot ? (
          <button type="button" className="btn btn--small" onClick={() => select('screenshot')}>
            Screenshot
          </button>
        ) : null
      }
    >
      <StepBody key={`${key}/${step.id}`} step={step} />
      {history && history.length > 0 ? (
        <div className="hist">
          <h2 className="title">History</h2>
          <HistoryStrip items={history} to={historyLink} />
        </div>
      ) : null}
      <StepApprove
        key={`approve/${key}/${step.id}`}
        step={step}
        sessionId={id}
        runId={runId}
        scenarioKey={key}
        undo={
          undo ? (
            <UndoLine
              undo={undo}
              onUndo={async () => {
                await undoScenario(id, key)
                await revalidate()
              }}
            />
          ) : undefined
        }
      />
    </DetailPanel>
  )
}

/** The error element of a step of a run: the failure in panel 3, so panels 1 and 2 stay. */
export function RunStepError() {
  const error = useRouteError()
  const shown = isRouteErrorResponse(error) ? new Error(`${error.status} ${error.statusText}`) : error
  return (
    <DetailPanel label={shown instanceof ApiFailure && shown.status === 404 ? 'Not found' : 'Problem'}>
      <PageState.Failure error={shown} />
    </DetailPanel>
  )
}
