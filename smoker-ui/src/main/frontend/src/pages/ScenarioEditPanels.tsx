import { type ReactNode, useEffect, useRef, useState } from 'react'
import { AlertMark, StatusMark, statusWords } from '../components/StatusMark.tsx'
import { type ShouldRevalidateFunctionArgs, useBlocker, useLoaderData, useNavigate, useParams, useRevalidator } from 'react-router'
import { ApiFailure, getComponents, saveScenario } from '../api.ts'
import { Ask } from '../components/Ask.tsx'
import { Field } from '../components/Field.tsx'
import { Icon } from '../components/Icon.tsx'
import { Panel } from '../components/Panel.tsx'
import { StepForm } from '../components/StepForm.tsx'
import { TabPanel, Tabs } from '../components/Tabs.tsx'
import { paths } from '../lib/paths.ts'
import { reloadFor } from '../lib/reload.ts'
import {
  bodyOf,
  canEdit,
  type Draft,
  draftOf,
  insertAfter,
  isChanged,
  fieldRulesProblem,
  limitProblems,
  markOf,
  move,
  type Row,
  remove,
  replaceStep,
  restore,
} from '../lib/scenarioEdit.ts'
import { nameOf, withoutPrefix } from '../lib/text.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { Components, FieldProblem, ScenarioEdit, StepTree } from '../types.ts'
import { BackToScenarioSteps, SCENARIO_STEPS_ID } from './ScenarioPanels.tsx'
import { useSession } from './SessionLayout.tsx'
import { scrollRowIntoView } from '../lib/scroll.ts'

type LimitName = keyof Draft['limits']
const LIMITS: { name: LimitName; label: string }[] = [
  { name: 'startupTimeoutMs', label: 'Startup time limit (ms)' },
  { name: 'quietMs', label: 'Quiet time (ms)' },
  { name: 'stepTimeoutMs', label: 'Step time limit (ms)' },
]
const IGNORE: { name: Exclude<keyof Draft['ignore'], 'fields'>; label: string }[] = [
  { name: 'paths', label: 'Ignored paths' },
  { name: 'attributes', label: 'Ignored attributes' },
  { name: 'valuePatterns', label: 'Ignored value patterns' },
]
const TABS = [
  { id: 'step', label: 'Step' },
  { id: 'settings', label: 'Scenario settings' },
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

/** True while the editor asked for a load of the same address (`Load again`). */
let reloadAsked = false

/**
 * The load rule of the edit route: the rule of `reloadFor(['id', 'key'])`, but a load of the same address only when the editor
 * asked for it. Another revalidation (the run control, the end of a run stream) would remount the editor and drop the draft.
 */
export function reloadEditor(args: ShouldRevalidateFunctionArgs): boolean {
  const same = args.currentUrl.pathname === args.nextUrl.pathname && args.currentUrl.search === args.nextUrl.search
  if (!same) return reloadFor(['id', 'key'])(args)
  const asked = reloadAsked
  reloadAsked = false
  return asked
}

/** The selected row (its form in panel 3), or a new step after a row (null: at the start). */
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

/** One row of the editable list. The selected row has the buttons that move and delete it; a deleted row has `Restore`. */
function EditRow({ id, name, sub, value, problem, skipped, selected, removed, opener, onSelect, actions }: {
  id: string
  name: string
  sub: string
  value: string
  /** The check of the server refused this step: the error mark (WP-16 browser pass D-8). */
  problem?: boolean
  /** The step has `skip: true`: the neutral mark of the scenario page (F-38). */
  skipped?: boolean
  selected: boolean
  removed: boolean
  opener: string
  onSelect: () => void
  actions: ReactNode
}) {
  const item = useRef<HTMLLIElement>(null)
  useEffect(() => {
    if (selected) scrollRowIntoView(item.current)
  }, [selected])
  const content = (
    <>
      {skipped ? <StatusMark value="SKIPPED" /> : null}
      <span className="r__id">{id}</span>
      <span className="r__name">
        {name}
        <small className="mono">{sub}</small>
      </span>
      {problem ? <StatusMark value="ERROR" /> : null}
      {value ? <span className="r__value">{value}</span> : null}
    </>
  )
  const classes = ['r', selected && 'r--sel', removed && 'r--removed', problem && 'r--fail'].filter(Boolean).join(' ')
  return (
    <li ref={item} className={classes}>
      {removed ? (
        <div className="r__main">{content}</div>
      ) : (
        <button
          type="button"
          className="r__main"
          data-form={opener}
          // The spans of the row have no blank between them: the name of the button is the id, the name and the marks.
          aria-label={[`${id} ${name}`, skipped ? statusWords.SKIPPED : '', value, problem ? statusWords.ERROR : ''].filter(Boolean).join(', ')}
          aria-current={selected ? 'true' : undefined}
          onClick={onSelect}
        >
          {content}
        </button>
      )}
      {actions ? <span className="r__actions">{actions}</span> : null}
    </li>
  )
}

function Editor({ edit }: { edit: ScenarioEdit }) {
  const session = useSession()
  const sessionId = session.summary.id
  const { key = '' } = useParams()
  const navigate = useNavigate()
  const { revalidate } = useRevalidator()
  const loadAgain = () => {
    reloadAsked = true
    void revalidate()
  }
  const name = nameOf(typeof edit.scenario.name === 'string' ? edit.scenario.name : undefined, key)
  useTitle(`Edit ${name}`)

  const [draft, setDraft] = useState(() => draftOf(edit))
  const [form, setForm] = useState<FormState>(null)
  const [busy, setBusy] = useState(false)
  const [removedGoldens, setRemovedGoldens] = useState<string[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [conflict, setConflict] = useState(false)
  const [problems, setProblems] = useState<Problems>(noProblems)
  const [limitErrors, setLimitErrors] = useState<Partial<Record<LimitName, string>>>({})
  const [fieldsError, setFieldsError] = useState<string | undefined>()
  // Counts the saves that failed with a problem at a field: only such a save moves the focus (F-54).
  const [focusAsk, setFocusAsk] = useState(0)
  const [tab, setTab] = useState('step')
  const [list, setList] = useState<{ components: Components | null; loading: boolean }>({ components: null, loading: false })
  const sending = useRef(false)
  const leaving = useRef(false)
  const saveButton = useRef<HTMLButtonElement>(null)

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

  // After a failed save, the first problem gets the focus. An edit does not move the focus (F-54). The focus scrolls only
  // the control into view; the field box also holds the problem text below the control, so the box scrolls too (P-1 of
  // the F-35 Windows check: the last field of the tab).
  useEffect(() => {
    if (focusAsk === 0) return
    const first = document.querySelector<HTMLElement>('[data-problem]')
    first?.focus()
    first?.closest('.field')?.scrollIntoView?.({ block: 'nearest' })
  }, [focusAsk])

  // The list of components loads when a form opens, not when the page loads. A row without a form loads none.
  const draftRef = useRef(draft)
  draftRef.current = draft
  const keyOf = (f: NonNullable<FormState>) => (f.kind === 'edit' ? `edit:${f.uid}` : `add:${f.after}`)
  const selectedRow = form?.kind === 'edit' ? draft.rows.find((r) => r.uid === form.uid) : undefined
  const hasForm = form !== null && (form.kind === 'add' || (selectedRow !== undefined && canEdit(selectedRow.step)))
  const formKey = form === null ? '' : keyOf(form)
  const listKey = hasForm ? formKey : ''
  // When a form closes, the focus goes back to the control that opened it: the row, `Add step`, or `Restore` after a delete.
  const opener = useRef('')
  useEffect(() => {
    if (form !== null) return
    if (opener.current !== '') document.querySelector<HTMLElement>(`[data-form="${opener.current}"]`)?.focus()
    opener.current = ''
  }, [form])
  const open = (next: NonNullable<FormState>, from: string) => {
    opener.current = from
    setTab('step')
    setForm(next)
  }
  useEffect(() => {
    if (listKey === '' || form === null) return
    let current = true
    setList({ components: null, loading: true })
    getComponents(sessionId, key, beforeOf(draftRef.current, form)).then(
      (components) => current && setList({ components, loading: false }),
      () => current && setList({ components: null, loading: false }),
    )
    return () => {
      current = false
    }
    // `form` is read for its kind and its row; `listKey` says when that changes.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [listKey, sessionId, key])

  const change = (next: Draft) => {
    setDraft(next)
    // The question of the removed goldens was for the draft before this change.
    setRemovedGoldens(null)
    setProblems(noProblems())
    setFieldsError(undefined)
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
      let fieldsMessage: string | undefined
      for (const problem of failure.fields) {
        const row =
          problem.step !== undefined
            ? sent.find((r) => r.step.id === problem.step)
            : problem.index !== undefined
              ? sent[problem.index]
              : undefined
        if (row) next.byRow.set(row.uid, [...(next.byRow.get(row.uid) ?? []), problem])
        else if (problem.field.startsWith('ignore.fields')) fieldsMessage ??= `${problem.field}: ${problem.message}`
        else if (LIMITS.some((l) => l.name === problem.field)) limits[problem.field as LimitName] = problem.message
        else next.other.push(problem)
      }
      setFieldsError(fieldsMessage)
      if (Object.keys(limits).length > 0 || fieldsMessage) {
        setLimitErrors(limits)
        setTab('settings')
      }
      setProblems(next)
      setFocusAsk((n) => n + 1)
      // The form of the first row with a problem opens in panel 3, so the problem shows at its field.
      const first = [...next.byRow.keys()][0]
      const firstRow = draft.rows.find((r) => r.uid === first)
      if (firstRow && canEdit(firstRow.step)) {
        setForm({ kind: 'edit', uid: firstRow.uid })
        if (Object.keys(limits).length === 0 && !fieldsMessage) setTab('step')
      }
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
    const fieldsBad = fieldRulesProblem(draft)
    setFieldsError(fieldsBad)
    if (Object.keys(bad).length > 0 || fieldsBad) {
      setTab('settings')
      setFocusAsk((n) => n + 1)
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
  const deleteRow = (uid: number) => {
    change(remove(draft, uid))
    // A new step goes away; a step of the file stays as a deleted row, and its `Restore` gets the focus.
    opener.current = draft.rows.find((r) => r.uid === uid)?.origin !== undefined ? `restore:${uid}` : 'add'
    setForm(null)
  }
  // `Add step` adds after the selected row; with no row selected, after the last row (null: the list is empty).
  const addAfter = form?.kind === 'edit' ? form.uid : form?.kind === 'add' ? form.after : (draft.rows.at(-1)?.uid ?? null)

  // A move to an end disables the button that has the focus: the focus goes to the other move button.
  const moveFocus = useRef('')
  useEffect(() => {
    if (moveFocus.current === '') return
    document.querySelector<HTMLElement>(`[data-move="${moveFocus.current}"]`)?.focus()
    moveFocus.current = ''
  })
  const moveRow = (uid: number, by: -1 | 1) => {
    const at = live.findIndex((r) => r.uid === uid) + by
    if (at === 0) moveFocus.current = 'down'
    if (at === live.length - 1) moveFocus.current = 'up'
    change(move(draft, uid, by))
  }

  const renderRow = (row: Row) => {
    const label = row.step.id ?? 'new step'
    const mark = markOf(draft, row)
    const first = live[0]?.uid === row.uid
    const last = live.at(-1)?.uid === row.uid
    const rowProblems = problems.byRow.get(row.uid) ?? []
    const selected = form?.kind === 'edit' && form.uid === row.uid
    // The problems show at the row while its form does not show (no form, or the tab `Scenario settings`).
    const formOpen = selected && canEdit(row.step) && tab === 'step'
    const marks = [row.removed ? 'removed' : mark, !row.removed && !canEdit(row.step) ? 'no form for this step' : null].filter(Boolean).join(' · ')
    return [
      <EditRow
        key={row.uid}
        id={row.step.id ?? 'new'}
        name={nameOf(row.step.name, label)}
        sub={actionLine(row.step)}
        value={marks}
        problem={rowProblems.length > 0}
        skipped={row.step.skip === true}
        selected={selected}
        removed={row.removed}
        opener={`edit:${row.uid}`}
        onSelect={() => open({ kind: 'edit', uid: row.uid }, `edit:${row.uid}`)}
        actions={
          row.removed ? (
            <button type="button" className="btn btn--small" aria-label={`Restore ${label}`} data-form={`restore:${row.uid}`} onClick={() => change(restore(draft, row.uid))}>
              Restore
            </button>
          ) : selected ? (
            <>
              <button type="button" className="btn btn--small btn--icon" aria-label="Move up" title="Move up" data-move="up" disabled={first} onClick={() => moveRow(row.uid, -1)}>
                <Icon name="up" />
              </button>
              <button type="button" className="btn btn--small btn--icon" aria-label="Move down" title="Move down" data-move="down" disabled={last} onClick={() => moveRow(row.uid, 1)}>
                <Icon name="down" />
              </button>
              <button type="button" className="btn btn--small btn--icon" aria-label="Delete" title="Delete" onClick={() => deleteRow(row.uid)}>
                <Icon name="cross" />
              </button>
            </>
          ) : null
        }
      />,
      ...(!formOpen
        ? rowProblems.map((problem, index) => (
            <li key={`${row.uid}-problem-${index}`} className="ed__problem field__error" data-problem tabIndex={-1}>
              <Icon name="alert" />
              <span className="mono">{problem.field}</span>
              <span>{problem.message}</span>
            </li>
          ))
        : []),
    ]
  }

  // A step with a group starts a label row, as in view mode (README, "Step").
  const items: ReactNode[] = []
  draft.rows.forEach((row) => {
    if (row.step.group) {
      items.push(
        <li key={`group-${row.uid}`} className="grp cap">
          {row.step.group}
        </li>,
      )
    }
    items.push(...renderRow(row))
  })

  const goldenText = removedGoldens
    ? `Save? The goldens of ${removedGoldens.length > 1 ? `${removedGoldens.slice(0, -1).join(', ')} and ${removedGoldens.at(-1)}` : removedGoldens[0]} will be removed. The next run gives No golden for them.`
    : ''

  const closeForm = () => setForm(null)
  let detail: ReactNode
  let head = 'Detail'
  if (form?.kind === 'add') {
    const afterRow = form.after === null ? undefined : draft.rows.find((r) => r.uid === form.after)
    head = afterRow ? `New step after ${afterRow.step.id ?? 'new step'}` : 'New step'
    detail = <StepForm key={formKey} step={null} components={list.components} loading={list.loading} problems={[]} onDone={applyStep} onCancel={closeForm} />
  } else if (selectedRow) {
    head = selectedRow.step.id ?? 'New step'
    detail = canEdit(selectedRow.step) ? (
      <StepForm
        key={formKey}
        step={selectedRow.step}
        components={list.components}
        loading={list.loading}
        problems={problems.byRow.get(selectedRow.uid) ?? []}
        onDone={applyStep}
        onCancel={closeForm}
      />
    ) : (
      <p className="hint">No form for this step. Move it or delete it in the list.</p>
    )
  } else {
    detail = <p className="hint">Select a step, or add a step.</p>
  }

  return (
    <>
      <Panel
        id={SCENARIO_STEPS_ID}
        level={1}
        label={`${name} · edit`}
        count={live.length}
        className="p2 ed"
        actions={
          <>
            {changed ? <span className="tag tag--warn">not saved</span> : null}
            <button type="button" className="btn btn--small" onClick={() => navigate(paths.scenario(sessionId, key))}>
              Cancel
            </button>
            <button
              type="button"
              className={edit.canSave ? 'btn btn--small btn--primary' : 'btn btn--small'}
              disabled={!changed || busy || removedGoldens !== null}
              aria-describedby={changed ? 'edit-writes' : undefined}
              ref={saveButton}
              onClick={save}
            >
              Save
            </button>
          </>
        }
      >
        {changed ? (
          <p className="writes ed__writes" id="edit-writes">
            Save writes the scenario file. You can take it back.
          </p>
        ) : null}
        {!edit.canSave && edit.reason ? (
          <p className="arow arow--warn" role="alert">
            <AlertMark kind="warn" />
            <span className="arow__text">{withoutPrefix(edit.reason)}</span>
          </p>
        ) : null}
        {error ? (
          <div className="arow arow--fail" role="alert">
            <AlertMark kind="fail" />
            <div className="arow__text">
              <p>{withoutPrefix(error)}</p>
              {conflict ? (
                <>
                  <p>Load the file again. The changes of this page are lost then.</p>
                  <button type="button" className="btn btn--small" onClick={loadAgain}>
                    Load again
                  </button>
                </>
              ) : null}
            </div>
          </div>
        ) : null}
        {problems.other.length > 0 ? (
          <div className="arow arow--fail" role="alert">
            <AlertMark kind="fail" />
            <ul className="arow__text plainlist" data-problem tabIndex={-1}>
              {problems.other.map((p, i) => (
                <li key={i}>
                  <span className="mono">{p.field}</span> <span>{p.message}</span>
                </li>
              ))}
            </ul>
          </div>
        ) : null}
        {blocker.state === 'blocked' ? (
          <div className="ed__ask">
            <Ask
              question="Drop the changes of this page?"
              confirm="Drop changes"
              cancel="Keep editing"
              onConfirm={() => blocker.proceed()}
              onCancel={() => blocker.reset()}
            />
          </div>
        ) : null}
        {removedGoldens ? (
          <div className="ed__ask">
            <Ask
              question={goldenText}
              label="Save the scenario"
              confirm="Save"
              cancel="Cancel"
              busy={busy}
              onConfirm={() => void guarded(write)}
              onCancel={() => setRemovedGoldens(null)}
              opener={saveButton}
            />
          </div>
        ) : null}
        <nav aria-label="Steps">
          <ul className="rl">{items}</ul>
        </nav>
        <div className="ed__add">
          <button type="button" className="btn btn--small" data-form="add" aria-pressed={form?.kind === 'add'} onClick={() => open({ kind: 'add', after: addAfter }, 'add')}>
            <Icon name="plus" />
            Add step
          </button>
        </div>
      </Panel>
      {/* Without a step and without the add form, panel 3 comes after the steps below 760 px (`p3--idle`, audit 2026-12-06). */}
      <Panel label={head} className={form?.kind === 'add' || selectedRow ? 'p3 ed' : 'p3 p3--idle ed'} actions={<BackToScenarioSteps />}>
        <Tabs items={TABS} active={tab} onChange={setTab} label="Step and scenario settings" />
        <TabPanel id={tab}>
          {tab === 'step' ? (
            detail
          ) : (
            <div className="edset">
              <Field id="edit-description" label="Description">
                {(p) => <input {...p} type="text" value={draft.description} onChange={(e) => change({ ...draft, description: e.target.value })} />}
              </Field>
              <div className="checks">
                <label>
                  <input type="checkbox" checked={draft.skip} onChange={(e) => change({ ...draft, skip: e.target.checked })} />
                  Skip this scenario
                </label>
              </div>
              <Field id="edit-skipReason" label="Reason">
                {(p) => <input {...p} type="text" value={draft.skipReason} onChange={(e) => change({ ...draft, skipReason: e.target.value })} />}
              </Field>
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
              <Field
                id="edit-ignore-fields"
                label="Ignored attributes of a component"
                hint={'One rule on each line: the attributes, a space, the path regex. Example: text @SettingsDialog\\.modelField$'}
                error={fieldsError}
              >
                {(p) => (
                  <textarea
                    {...p}
                    className="mono"
                    rows={3}
                    value={draft.ignore.fields}
                    data-problem={fieldsError ? true : undefined}
                    onChange={(e) => change({ ...draft, ignore: { ...draft.ignore, fields: e.target.value } })}
                  />
                )}
              </Field>
            </div>
          )}
        </TabPanel>
      </Panel>
    </>
  )
}

/** Panels 2 and 3 of the scenario workbench in edit mode (spec section 10.2). Panel 1 stays. */
export function ScenarioEditPanels() {
  const edit = useLoaderData() as ScenarioEdit
  // Each load gives a new object. A new load remounts the editor, so a load after a conflict drops the old draft.
  const seen = useRef({ edit, count: 0 })
  if (seen.current.edit !== edit) seen.current = { edit, count: seen.current.count + 1 }
  return <Editor key={seen.current.count} edit={edit} />
}
