import { type KeyboardEvent, type ReactNode, useEffect, useId, useRef, useState } from 'react'
import { useNavigate, useRevalidator } from 'react-router'
import { ApiFailure, deleteScenario, duplicateScenario, renameScenario, skipScenario, startRun, undoScenarioFiles } from '../api.ts'
import { useBuildToSend } from '../lib/buildChoice.ts'
import { paths } from '../lib/paths.ts'
import { withoutPrefix } from '../lib/text.ts'
import { useSession } from '../pages/SessionLayout.tsx'
import type { Builds, SessionDetail } from '../types.ts'
import { Ask } from './Ask.tsx'
import { noBuild } from './BuildSelect.tsx'
import { Field } from './Field.tsx'
import { MenuButton } from './MenuButton.tsx'
import { reasonText } from './RunControl.tsx'

const NO_BUILDS: Builds = { token: false, list: [] }
const messageOf = (error: unknown, fallback: string) => (error instanceof Error ? withoutPrefix(error.message) : fallback)

/** The text of the reason that a run of this session cannot start, or nothing when it can. */
function runReason(session: SessionDetail): string | undefined {
  const { run, builds, app, summary } = session
  if (!run.canRun) {
    if (run.reason === 'active') {
      const other = run.activeRun && run.activeRun.sessionId !== summary.id
      return other ? `A run of ${run.activeRun?.sessionName} is in progress.` : 'A run is in progress.'
    }
    if (run.reason === 'activeRecord') return 'A recording is in progress.'
    return reasonText(run.reason, app) ?? 'This session cannot run.'
  }
  if (noBuild(builds ?? NO_BUILDS)) return 'No build: set a build folder in Settings.'
  return undefined
}

/** The text of the reason that a file of the session cannot change: a run or a recording of this session is in progress. */
function writeReason(session: SessionDetail): string | undefined {
  const { run, summary } = session
  if (run.reason === 'active' && (run.activeRun?.sessionId ?? summary.id) === summary.id) return 'A run is in progress.'
  if (run.reason === 'activeRecord' && (run.activeRecord?.sessionId ?? summary.id) === summary.id) return 'A recording is in progress.'
  return undefined
}

/**
 * `Run this scenario` (spec 8.3): a secondary button that starts a run of this one scenario, with the build of the session `Run all`.
 * It is disabled with the reason of the server when the session cannot run. A started run opens its page.
 */
export function RunThisScenario({ scenarioKey }: { scenarioKey: string }) {
  const session = useSession()
  const id = session.summary.id
  const chosen = useBuildToSend(id, session.builds ?? NO_BUILDS)
  // A run in the running application has the build of that application: it sends none (spec 9.1).
  const build = session.run.running === true ? undefined : chosen
  const navigate = useNavigate()
  const { revalidate } = useRevalidator()
  const busy = useRef(false)
  const [failure, setFailure] = useState<string | null>(null)
  const reason = runReason(session)

  async function start() {
    if (busy.current) return
    busy.current = true
    setFailure(null)
    try {
      const started = await startRun(id, build, [scenarioKey])
      await navigate(paths.run(id, started.id))
      void revalidate()
    } catch (error) {
      setFailure(messageOf(error, 'The run did not start.'))
      void revalidate()
    } finally {
      busy.current = false
    }
  }

  return (
    <>
      <button type="button" className="btn btn--small" disabled={reason !== undefined} title={reason} onClick={() => void start()}>
        Run this scenario
      </button>
      {failure !== null ? (
        <p className="field__error scenact__full" role="alert">
          {failure}
        </p>
      ) : null}
    </>
  )
}

type Question = 'skip' | 'rename' | 'duplicate' | 'delete'

/**
 * The actions of a scenario page (spec 7.6, 8.3, 9.5): `Run this scenario`, `Skip this scenario` or `Do not skip`, and the menu
 * `More` with `Rename…`, `Duplicate…` and `Delete…`. A question opens in place; Cancel gives the focus back to its opener.
 * A write is disabled with the reason while a run or a recording of the session is in progress.
 */
export function ScenarioActions({ scenarioKey, name, skip }: { scenarioKey: string; name: string; skip: boolean }) {
  const session = useSession()
  const id = session.summary.id
  const navigate = useNavigate()
  const { revalidate } = useRevalidator()
  const [asking, setAsking] = useState<Question | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  /** The refusal of a name (`field` `name`): it shows at the `Name` field. */
  const [nameError, setNameError] = useState<string | undefined>()
  const nameInput = useRef<HTMLInputElement>(null)
  const [text, setText] = useState('')
  const skipButton = useRef<HTMLButtonElement | null>(null)
  const moreButton = useRef<HTMLButtonElement | null>(null)
  const returnTo = useRef<HTMLButtonElement | null>(null)
  const fieldId = useId()
  const blocked = writeReason(session)

  // After a question closes without a page change, the focus goes back to its opener (an opener ref, as `Close` of the application line).
  useEffect(() => {
    if (asking === null && returnTo.current !== null) {
      returnTo.current.focus()
      returnTo.current = null
    }
  }, [asking])

  function ask(question: Question, opener: HTMLButtonElement | null, initial: string) {
    returnTo.current = opener
    setError(null)
    setNameError(undefined)
    setText(initial)
    setAsking(question)
  }

  function cancel() {
    setError(null)
    setNameError(undefined)
    setAsking(null)
  }

  /** Runs one request. After a success the question closes; the caller does the rest. */
  async function send(action: () => Promise<void>, fallback: string) {
    setBusy(true)
    setError(null)
    setNameError(undefined)
    try {
      await action()
    } catch (failure) {
      if (failure instanceof ApiFailure && failure.field === 'name') setNameError(messageOf(failure, fallback))
      else setError(messageOf(failure, fallback))
    } finally {
      setBusy(false)
    }
  }

  async function sendSkip(next: boolean, reason?: string) {
    await send(async () => {
      await skipScenario(id, scenarioKey, next, reason)
      returnTo.current = skipButton.current
      setAsking(null)
      await revalidate()
    }, 'The change did not go through.')
  }

  const confirmName = (question: 'rename' | 'duplicate') =>
    send(async () => {
      const answer = question === 'rename' ? await renameScenario(id, scenarioKey, text.trim()) : await duplicateScenario(id, scenarioKey, text.trim())
      returnTo.current = null
      await navigate(paths.scenario(id, answer.key))
      void revalidate()
    }, question === 'rename' ? 'The rename did not go through.' : 'The copy did not go through.')

  const confirmDelete = () =>
    send(async () => {
      await deleteScenario(id, scenarioKey)
      returnTo.current = null
      await navigate(paths.scenarios(id))
      void revalidate()
    }, 'The delete did not go through.')

  /** Enter in a field of a question sends it, as its confirm button does. */
  const enterSends = (action: () => void) => (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Enter' && !busy) {
      e.preventDefault()
      action()
    }
  }

  const confirmSkip = () => void sendSkip(true, text.trim() === '' ? undefined : text.trim())

  // A refused name: the `Name` field takes the focus (the busy question had disabled the buttons).
  useEffect(() => {
    if (nameError) nameInput.current?.focus()
  }, [nameError])

  const nameField = (question: 'rename' | 'duplicate'): ReactNode => (
    <Field id={fieldId} label="Name" hint="1 to 64 letters, digits, - and _" error={nameError}>
      {(p) => (
        <input
          {...p}
          ref={nameInput}
          type="text"
          value={text}
          onChange={(e) => setText(e.target.value)}
          onKeyDown={enterSends(() => void confirmName(question))}
        />
      )}
    </Field>
  )

  let question: ReactNode = null
  if (asking === 'skip') {
    question = (
      <Ask
        question={`Skip "${name}"?`}
        label="Skip this scenario"
        confirm="Skip"
        cancel="Cancel"
        confirmPrimary={false}
        busy={busy}
        error={error}
        onConfirm={confirmSkip}
        onCancel={cancel}
      >
        <Field id={fieldId} label="Reason" hint="Optional. The reports show it.">
          {(p) => <input {...p} type="text" value={text} onChange={(e) => setText(e.target.value)} onKeyDown={enterSends(confirmSkip)} />}
        </Field>
      </Ask>
    )
  } else if (asking === 'rename' || asking === 'duplicate') {
    const rename = asking === 'rename'
    question = (
      <Ask
        question={rename ? `Rename "${name}"` : `Duplicate "${name}"`}
        label={rename ? 'Rename' : 'Duplicate'}
        confirm={rename ? 'Rename' : 'Duplicate'}
        cancel="Cancel"
        confirmPrimary={false}
        busy={busy}
        error={error}
        onConfirm={() => void confirmName(asking)}
        onCancel={cancel}
      >
        {nameField(asking)}
      </Ask>
    )
  } else if (asking === 'delete') {
    question = (
      <Ask
        question={`Delete "${name}"? Its golden and lint files go too. You can take it back.`}
        label="Delete this scenario"
        confirm="Delete"
        cancel="Cancel"
        danger
        busy={busy}
        error={error}
        onConfirm={() => void confirmDelete()}
        onCancel={cancel}
      />
    )
  }

  const reason = runReason(session) ?? blocked
  return (
    <div className="scenact">
      <RunThisScenario scenarioKey={scenarioKey} />
      <button
        type="button"
        className="btn btn--small"
        ref={skipButton}
        disabled={blocked !== undefined}
        title={blocked}
        onClick={() => (skip ? void sendSkip(false) : ask('skip', skipButton.current, ''))}
      >
        {skip ? 'Do not skip' : 'Skip this scenario'}
      </button>
      <MenuButton
        label="More"
        className="btn btn--small"
        buttonRef={moreButton}
        disabled={blocked !== undefined}
        entries={[
          { key: 'rename', label: 'Rename…', onSelect: () => ask('rename', moreButton.current, scenarioKey) },
          { key: 'duplicate', label: 'Duplicate…', onSelect: () => ask('duplicate', moreButton.current, `${scenarioKey}-copy`) },
          { key: 'delete', label: 'Delete…', onSelect: () => ask('delete', moreButton.current, '') },
        ]}
      />
      {reason !== undefined ? <span className="hint scenact__full">{reason}</span> : null}
      {skip && error !== null && asking === null ? (
        <p className="field__error scenact__full" role="alert">
          {error}
        </p>
      ) : null}
      {question}
    </div>
  )
}

/**
 * The line of the last delete, rename or duplicate of a scenario, with `Take back` (spec 9.4). `at` makes a new operation a new line.
 * A take back goes to the key that exists again.
 */
export function FilesUndoLine({ what, scenarioKey }: { what: 'delete' | 'rename' | 'duplicate'; scenarioKey: string }) {
  const id = useSession().summary.id
  const { revalidate } = useRevalidator()
  const navigate = useNavigate()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const text = what === 'delete' ? `Deleted "${scenarioKey}".` : what === 'rename' ? `Renamed to "${scenarioKey}".` : `Duplicated as "${scenarioKey}".`

  async function takeBack() {
    setBusy(true)
    setError(null)
    try {
      const answer = await undoScenarioFiles(id)
      // The key that exists again shows next; after a duplicate none is left to show, and the list does.
      await navigate(answer.key ? paths.scenario(id, answer.key) : paths.scenarios(id))
      void revalidate()
    } catch (failure) {
      setError(messageOf(failure, 'The undo did not go through.'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="undo">
      <p className="undo__line">
        <span role="status">{text}</span>
        <button type="button" className="btn btn--plain" disabled={busy} onClick={() => void takeBack()}>
          Take back
        </button>
      </p>
      {error !== null ? (
        <p className="field__error" role="alert">
          {error}
        </p>
      ) : null}
    </div>
  )
}
