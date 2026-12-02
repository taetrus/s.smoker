import { useEffect, useRef, useState } from 'react'
import { useBlocker, useLoaderData, useNavigate, useParams, useRevalidator } from 'react-router'
import { ApiFailure, getComponents, saveScenario } from '../api.ts'
import { Ask } from '../components/Ask.tsx'
import { Field } from '../components/Field.tsx'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
import { StepForm } from '../components/StepForm.tsx'
import { StepGroups } from '../components/StepGroups.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'
import {
  bodyOf,
  canEdit,
  type Draft,
  draftOf,
  insertAfter,
  isChanged,
  limitProblems,
  markOf,
  move,
  type Row,
  remove,
  replaceStep,
  restore,
} from '../lib/scenarioEdit.ts'
import { nameOf, plural } from '../lib/text.ts'
import type { Components, FieldProblem, ScenarioEdit, StepTree } from '../types.ts'
import { sessionCrumbs, useSession } from './SessionLayout.tsx'

type LimitName = keyof Draft['limits']
const LIMITS: { name: LimitName; label: string }[] = [
  { name: 'startupTimeoutMs', label: 'Startup time limit (ms)' },
  { name: 'quietMs', label: 'Quiet time (ms)' },
  { name: 'stepTimeoutMs', label: 'Step time limit (ms)' },
]
const IGNORE: { name: keyof Draft['ignore']; label: string }[] = [
  { name: 'paths', label: 'Ignored paths' },
  { name: 'attributes', label: 'Ignored attributes' },
  { name: 'valuePatterns', label: 'Ignored value patterns' },
]

/** One readable line for a step: the action type, the component, and the values that the action has. */
function actionLine(step: StepTree): string {
  const a = step.action
  const locator = (a.locator ?? {}) as Record<string, unknown>
  const target = [locator.name, locator.windowTitle, locator.className].find((v) => typeof v === 'string' && v !== '')
  const values = ['path', 'row', 'column', 'attribute', 'matches', 'value', 'text', 'timeoutMs']
    .filter((k) => typeof a[k] === 'string' || typeof a[k] === 'number')
    .map((k) => String(a[k]))
  return [typeof a.type === 'string' ? a.type : '?', target, ...values].filter(Boolean).join(' ')
}

/** Where the problems of a refused save show: at the row of a step, or in the list of the page. */
type Problems = { byRow: Map<number, FieldProblem[]>; other: FieldProblem[] }
const noProblems = (): Problems => ({ byRow: new Map(), other: [] })

type FormState = { kind: 'edit'; uid: number } | { kind: 'add'; after: number | null } | null

/**
 * The id of the step that the component list is for: the step itself for `Edit`, else the nearest row after the place
 * that the file on the disk has. No such row: null, which means after the last step.
 */
function beforeOf(draft: Draft, form: NonNullable<FormState>): string | null {
  const at = form.kind === 'edit' ? draft.rows.findIndex((r) => r.uid === form.uid) : form.after === null ? -1 : draft.rows.findIndex((r) => r.uid === form.after)
  const own = form.kind === 'edit' ? draft.rows[at] : undefined
  if (own?.origin !== undefined && own.step.id) return own.step.id
  for (const row of draft.rows.slice(at + 1)) if (row.origin !== undefined && row.step.id) return row.step.id
  return null
}

function Editor({ edit }: { edit: ScenarioEdit }) {
  const session = useSession()
  const sessionId = session.summary.id
  const { key = '' } = useParams()
  const navigate = useNavigate()
  const { revalidate } = useRevalidator()
  const name = nameOf(typeof edit.scenario.name === 'string' ? edit.scenario.name : undefined, key)

  const [draft, setDraft] = useState(() => draftOf(edit))
  const [form, setForm] = useState<FormState>(null)
  const [busy, setBusy] = useState(false)
  const [removedGoldens, setRemovedGoldens] = useState<string[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [conflict, setConflict] = useState(false)
  const [problems, setProblems] = useState<Problems>(noProblems)
  const [limitErrors, setLimitErrors] = useState<Partial<Record<LimitName, string>>>({})
  const [foldOpen, setFoldOpen] = useState(false)
  const [list, setList] = useState<{ components: Components | null; loading: boolean }>({ components: null, loading: false })
  const sending = useRef(false)
  const leaving = useRef(false)

  const changed = isChanged(draft)
  const changedRef = useRef(changed)
  changedRef.current = changed
  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) => !leaving.current && changedRef.current && currentLocation.pathname !== nextLocation.pathname,
  )

  // The close of the tab asks too.
  useEffect(() => {
    if (!changed) return
    const ask = (event: BeforeUnloadEvent) => {
      event.preventDefault()
    }
    window.addEventListener('beforeunload', ask)
    return () => window.removeEventListener('beforeunload', ask)
  }, [changed])

  // The first problem gets the focus.
  useEffect(() => {
    document.querySelector<HTMLElement>('[data-problem]')?.focus()
  }, [problems, limitErrors])

  // The list of components loads when a form opens, not when the page loads.
  const draftRef = useRef(draft)
  draftRef.current = draft
  const keyOf = (f: NonNullable<FormState>) => (f.kind === 'edit' ? `edit:${f.uid}` : `add:${f.after}`)
  const formKey = form === null ? '' : keyOf(form)
  // When a form closes, the focus goes back to the button that opened it (the button is gone while the form shows).
  const opener = useRef('')
  useEffect(() => {
    if (form !== null) return
    if (opener.current !== '') document.querySelector<HTMLElement>(`[data-form="${opener.current}"]`)?.focus()
    opener.current = ''
  }, [form])
  const open = (next: NonNullable<FormState>) => {
    opener.current = keyOf(next)
    setForm(next)
  }
  useEffect(() => {
    if (form === null) return
    let current = true
    setList({ components: null, loading: true })
    getComponents(sessionId, key, beforeOf(draftRef.current, form)).then(
      (components) => current && setList({ components, loading: false }),
      () => current && setList({ components: null, loading: false }),
    )
    return () => {
      current = false
    }
    // `form` is read for its kind and its row; `formKey` says when that changes.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [formKey, sessionId, key])

  const change = (next: Draft) => {
    setDraft(next)
    // The question of the removed goldens was for the draft before this change.
    setRemovedGoldens(null)
    setProblems(noProblems())
    setError(null)
    setConflict(false)
  }

  function fail(failure: unknown) {
    setRemovedGoldens(null)
    if (failure instanceof ApiFailure && failure.status === 400 && failure.fields?.length) {
      // The index counts the steps of the request: the rows that are not removed.
      const sent = draft.rows.filter((r) => !r.removed)
      const next = noProblems()
      const limits: Partial<Record<LimitName, string>> = {}
      for (const problem of failure.fields) {
        const row =
          problem.step !== undefined
            ? sent.find((r) => r.step.id === problem.step)
            : problem.index !== undefined
              ? sent[problem.index]
              : undefined
        if (row) next.byRow.set(row.uid, [...(next.byRow.get(row.uid) ?? []), problem])
        else if (LIMITS.some((l) => l.name === problem.field)) limits[problem.field as LimitName] = problem.message
        else next.other.push(problem)
      }
      if (Object.keys(limits).length > 0) {
        setLimitErrors(limits)
        setFoldOpen(true)
      }
      setProblems(next)
      // The form of the first row with a problem opens, so the problem shows at its field.
      const first = [...next.byRow.keys()][0]
      const firstRow = draft.rows.find((r) => r.uid === first)
      if (firstRow && canEdit(firstRow.step)) setForm({ kind: 'edit', uid: firstRow.uid })
      return
    }
    const message = failure instanceof Error ? failure.message : 'The save did not go through.'
    setError(message)
    setConflict(failure instanceof ApiFailure && failure.status === 409 && /changed on the disk/.test(message))
  }

  /** One request at a time: a second click does nothing while the first request is open. */
  async function guarded(work: () => Promise<void>) {
    if (sending.current) return
    sending.current = true
    setBusy(true)
    setError(null)
    setConflict(false)
    setProblems(noProblems())
    try {
      await work()
    } catch (failure) {
      fail(failure)
    } finally {
      sending.current = false
      setBusy(false)
    }
  }

  async function write() {
    await saveScenario(sessionId, key, bodyOf(draft, false))
    leaving.current = true
    navigate(paths.scenario(sessionId, key), { state: { saved: true } })
  }

  function save() {
    const bad = limitProblems(draft)
    setLimitErrors(bad)
    if (Object.keys(bad).length > 0) {
      setFoldOpen(true)
      return
    }
    void guarded(async () => {
      const dry = await saveScenario(sessionId, key, bodyOf(draft, true))
      if (dry.goldenRemoved.length > 0) setRemovedGoldens(dry.goldenRemoved)
      else await write()
    })
  }

  const live = draft.rows.filter((r) => !r.removed)
  const applyStep = (step: StepTree) => {
    if (form?.kind === 'edit') change(replaceStep(draft, form.uid, step))
    else if (form?.kind === 'add') change(insertAfter(draft, form.after, step))
    setForm(null)
  }

  const addButton = (after: number | null, label: string) =>
    form?.kind === 'add' && form.after === after ? (
      <StepForm key={formKey} step={null} components={list.components} loading={list.loading} problems={[]} onDone={applyStep} onCancel={() => setForm(null)} />
    ) : (
      <button type="button" className="btn btn--plain erow__add" data-form={`add:${after}`} onClick={() => open({ kind: 'add', after })}>
        <Icon name="plus" />
        {label}
      </button>
    )

  const renderRow = (row: Row) => {
    const label = row.step.id ?? 'new step'
    const mark = markOf(draft, row)
    const first = live[0]?.uid === row.uid
    const last = live.at(-1)?.uid === row.uid
    const rowProblems = problems.byRow.get(row.uid) ?? []
    const formOpen = form?.kind === 'edit' && form.uid === row.uid
    return (
      <li key={row.uid} className={row.removed ? 'erow erow--removed' : 'erow'}>
        <div className="erow__line">
          <span className="erow__id mono">{row.step.id ?? 'new'}</span>
          <span className="erow__text">
            <b>{nameOf(row.step.name, label)}</b>
            <small className="mono">{actionLine(row.step)}</small>
          </span>
          <span className="erow__marks">
            {row.removed ? <span className="mark mark--quiet">removed</span> : mark ? <span className="mark mark--quiet">{mark}</span> : null}
            {!row.removed && !canEdit(row.step) ? <span className="mark mark--quiet">no form for this step</span> : null}
          </span>
          <span className="erow__buttons">
            {row.removed ? (
              <button type="button" className="btn btn--plain" aria-label={`Restore ${label}`} onClick={() => change(restore(draft, row.uid))}>
                Restore
              </button>
            ) : (
              <>
                {canEdit(row.step) ? (
                  <button type="button" className="btn btn--plain" aria-label={`Edit ${label}`} data-form={`edit:${row.uid}`} onClick={() => open({ kind: 'edit', uid: row.uid })}>
                    Edit
                  </button>
                ) : null}
                <button type="button" className="btn btn--plain" aria-label={`Up ${label}`} disabled={first} onClick={() => change(move(draft, row.uid, -1))}>
                  Up
                </button>
                <button type="button" className="btn btn--plain" aria-label={`Down ${label}`} disabled={last} onClick={() => change(move(draft, row.uid, 1))}>
                  Down
                </button>
                <button type="button" className="btn btn--plain" aria-label={`Remove ${label}`} onClick={() => change(remove(draft, row.uid))}>
                  Remove
                </button>
              </>
            )}
          </span>
        </div>
        {!formOpen && rowProblems.map((problem, index) => (
          <p key={index} className="field__error erow__problem" data-problem tabIndex={-1}>
            <Icon name="alert" />
            <span className="mono">{problem.field}</span>
            <span>{problem.message}</span>
          </p>
        ))}
        {formOpen ? (
          <StepForm key={formKey} step={row.step} components={list.components} loading={list.loading} problems={rowProblems} onDone={applyStep} onCancel={() => setForm(null)} />
        ) : null}
        {!row.removed ? addButton(row.uid, 'Add step here') : null}
      </li>
    )
  }

  const goldenText = removedGoldens
    ? `Save? The goldens of ${removedGoldens.length > 1 ? `${removedGoldens.slice(0, -1).join(', ')} and ${removedGoldens.at(-1)}` : removedGoldens[0]} will be removed. The next run gives No golden for them.`
    : ''

  return (
    <>
      <TopBar
        crumbs={[
          ...sessionCrumbs(session),
          { label: 'Scenarios', to: paths.scenarios(sessionId) },
          { label: name, to: paths.scenario(sessionId, key) },
          { label: 'Edit' },
        ]}
      >
        <button type="button" className="btn btn--plain" onClick={() => navigate(paths.scenario(sessionId, key))}>
          Cancel
        </button>
        <button type="button" className="btn btn--primary" disabled={!changed || busy || removedGoldens !== null} onClick={save}>
          Save
        </button>
      </TopBar>
      <Page title={`Edit ${name}`} meta={plural(live.length, 'step')}>
        {!edit.canSave && edit.reason ? (
          <p className="alert alert--form" role="alert">
            <Icon name="alert" />
            {edit.reason}
          </p>
        ) : null}
        {error ? (
          <div className="alert alert--fail" role="alert">
            <p>{error}</p>
            {conflict ? (
              <>
                <p>Load the file again. The changes of this page are lost then.</p>
                <button type="button" className="btn btn--plain" onClick={() => void revalidate()}>
                  Load again
                </button>
              </>
            ) : null}
          </div>
        ) : null}
        {problems.other.length > 0 ? (
          <ul className="alert alert--fail" role="alert" data-problem tabIndex={-1}>
            {problems.other.map((p, i) => (
              <li key={i}>
                <span className="mono">{p.field}</span> <span>{p.message}</span>
              </li>
            ))}
          </ul>
        ) : null}
        {blocker.state === 'blocked' ? (
          <Ask
            question="Drop the changes of this page?"
            confirm="Drop changes"
            cancel="Keep editing"
            onConfirm={() => blocker.proceed()}
            onCancel={() => blocker.reset()}
          />
        ) : null}
        {removedGoldens ? (
          <Ask
            question={goldenText}
            label="Save the scenario"
            confirm="Save"
            cancel="Cancel"
            busy={busy}
            onConfirm={() => void guarded(write)}
            onCancel={() => setRemovedGoldens(null)}
          />
        ) : null}

        <div className="form editform">
          <Field id="edit-description" label="Description">
            {(p) => <input {...p} type="text" value={draft.description} onChange={(e) => change({ ...draft, description: e.target.value })} />}
          </Field>
          <details className="plain-fold" open={foldOpen} onToggle={(e) => setFoldOpen(e.currentTarget.open)}>
            <summary>Time limits and ignore rules</summary>
            <div className="editform__fold">
              {LIMITS.map(({ name: limit, label }) => (
                <Field key={limit} id={`edit-${limit}`} label={label} error={limitErrors[limit]}>
                  {(p) => (
                    <input
                      {...p}
                      className="narrow"
                      type="text"
                      inputMode="numeric"
                      value={draft.limits[limit]}
                      data-problem={limitErrors[limit] ? true : undefined}
                      onChange={(e) => {
                        setLimitErrors({})
                        change({ ...draft, limits: { ...draft.limits, [limit]: e.target.value } })
                      }}
                    />
                  )}
                </Field>
              ))}
              {IGNORE.map(({ name: list, label }) => (
                <Field key={list} id={`edit-ignore-${list}`} label={label} hint="One entry on each line.">
                  {(p) => (
                    <textarea
                      {...p}
                      className="mono"
                      rows={3}
                      value={draft.ignore[list]}
                      onChange={(e) => change({ ...draft, ignore: { ...draft.ignore, [list]: e.target.value } })}
                    />
                  )}
                </Field>
              ))}
            </div>
          </details>
        </div>

        <div className="erow__start">{addButton(null, draft.rows.length === 0 ? 'Add first step' : 'Add step at the start')}</div>
        <StepGroups steps={draft.rows.map((r) => ({ id: String(r.uid), group: r.step.group, row: r }))} row={(s) => renderRow(s.row)} />
      </Page>
    </>
  )
}

export function ScenarioEditPage() {
  const edit = useLoaderData() as ScenarioEdit
  // Each load gives a new object. A new load remounts the editor, so a load after a conflict drops the old draft.
  const seen = useRef({ edit, count: 0 })
  if (seen.current.edit !== edit) seen.current = { edit, count: seen.current.count + 1 }
  return <Editor key={seen.current.count} edit={edit} />
}
