import { ACTION_TYPES } from './actionFields.ts'
import { formatFieldRules, parseFieldRules } from './fieldRules.ts'
import type { FieldProblem, IgnoreLists, SaveBody, ScenarioEdit, StepTree } from '../types.ts'

/** A step of the page. `origin` is the index in the loaded file; a new step has none. A removed loaded step stays until the save. */
export type Row = { uid: number; step: StepTree; origin?: number; removed: boolean }

/** Limits and ignore lists as the user typed them: the limits as text, the ignore lists with one entry on each line. */
export type Draft = {
  loaded: ScenarioEdit
  rows: Row[]
  description: string
  skip: boolean
  skipReason: string
  limits: { startupTimeoutMs: string; quietMs: string; stepTimeoutMs: string }
  ignore: { paths: string; attributes: string; valuePatterns: string; fields: string }
}

/** The values of `smoker.core.model.Scenario` when the file has no such field. */
const DEFAULT_LIMITS = { startupTimeoutMs: 60_000, quietMs: 400, stepTimeoutMs: 15_000 }

const lines = (list: unknown) => (Array.isArray(list) ? list.filter((x): x is string => typeof x === 'string').join('\n') : '')
const splitLines = (text: string) => text.split(/\r?\n/).map((l) => l.trim()).filter((l) => l !== '')
const limitOf = (tree: ScenarioEdit['scenario'], name: keyof Draft['limits']) =>
  String(typeof tree[name] === 'number' ? tree[name] : DEFAULT_LIMITS[name])

export function draftOf(edit: ScenarioEdit): Draft {
  const tree = edit.scenario
  const ignore = (tree.ignore ?? {}) as Partial<IgnoreLists>
  return {
    loaded: edit,
    rows: tree.steps.map((step, index) => ({ uid: index, step, origin: index, removed: false })),
    description: typeof tree.description === 'string' ? tree.description : '',
    skip: tree.skip === true,
    skipReason: typeof tree.skipReason === 'string' ? tree.skipReason : '',
    limits: {
      startupTimeoutMs: limitOf(tree, 'startupTimeoutMs'),
      quietMs: limitOf(tree, 'quietMs'),
      stepTimeoutMs: limitOf(tree, 'stepTimeoutMs'),
    },
    ignore: { paths: lines(ignore.paths), attributes: lines(ignore.attributes), valuePatterns: lines(ignore.valuePatterns),
      fields: formatFieldRules(Array.isArray(ignore.fields) ? ignore.fields : []),
    },
  }
}

/** Swaps the row with the next row in the direction that is not removed. */
export function move(d: Draft, uid: number, by: -1 | 1): Draft {
  const at = d.rows.findIndex((r) => r.uid === uid)
  if (at < 0) return d
  let to = at + by
  while (to >= 0 && to < d.rows.length && d.rows[to].removed) to += by
  if (to < 0 || to >= d.rows.length) return d
  const rows = d.rows.slice()
  ;[rows[at], rows[to]] = [rows[to], rows[at]]
  return { ...d, rows }
}

/** A new row goes away. A loaded row stays with `removed`, so the page can restore it. */
export function remove(d: Draft, uid: number): Draft {
  const row = d.rows.find((r) => r.uid === uid)
  if (!row) return d
  if (row.origin === undefined) return { ...d, rows: d.rows.filter((r) => r.uid !== uid) }
  return { ...d, rows: d.rows.map((r) => (r.uid === uid ? { ...r, removed: true } : r)) }
}

export function restore(d: Draft, uid: number): Draft {
  return { ...d, rows: d.rows.map((r) => (r.uid === uid ? { ...r, removed: false } : r)) }
}

/** A new step after the row with this uid; `null` puts it at the start. */
export function insertAfter(d: Draft, uid: number | null, step: StepTree): Draft {
  const uidNew = d.rows.reduce((max, r) => Math.max(max, r.uid), -1) + 1
  const at = uid === null ? 0 : d.rows.findIndex((r) => r.uid === uid) + 1
  const rows = d.rows.slice()
  rows.splice(at, 0, { uid: uidNew, step, removed: false })
  return { ...d, rows }
}

export function replaceStep(d: Draft, uid: number, step: StepTree): Draft {
  return { ...d, rows: d.rows.map((r) => (r.uid === uid ? { ...r, step } : r)) }
}

function deepEqual(a: unknown, b: unknown): boolean {
  if (a === b) return true
  if (typeof a !== 'object' || typeof b !== 'object' || a === null || b === null) return false
  if (Array.isArray(a) !== Array.isArray(b)) return false
  const ka = Object.keys(a)
  const kb = Object.keys(b)
  if (ka.length !== kb.length) return false
  return ka.every((k) => k in b && deepEqual((a as Record<string, unknown>)[k], (b as Record<string, unknown>)[k]))
}

/**
 * `new`: not in the file. `changed`: another content. `moved`: the position among the kept loaded rows differs from the
 * position in the file; the row that was passed has it too.
 */
export function markOf(d: Draft, row: Row): 'new' | 'changed' | 'moved' | null {
  if (row.origin === undefined) return 'new'
  if (!deepEqual(row.step, d.loaded.scenario.steps[row.origin])) return 'changed'
  const kept = d.rows.filter((r) => r.origin !== undefined && !r.removed)
  const byOrigin = kept.map((r) => r.origin as number).sort((a, b) => a - b)
  return byOrigin.indexOf(row.origin) !== kept.indexOf(row) ? 'moved' : null
}

export function isChanged(d: Draft): boolean {
  const base = draftOf(d.loaded)
  const live = d.rows.filter((r) => !r.removed)
  return (
    d.description !== base.description ||
    d.skip !== base.skip ||
    d.skipReason !== base.skipReason ||
    !deepEqual(trimmed(d.limits), base.limits) ||
    !deepEqual(splitAll(d.ignore), splitAll(base.ignore)) ||
    live.length !== base.rows.length ||
    live.some((r, i) => r.origin !== i || !deepEqual(r.step, base.rows[i].step))
  )
}

const trimmed = (limits: Draft['limits']): Draft['limits'] => ({
  startupTimeoutMs: limits.startupTimeoutMs.trim(),
  quietMs: limits.quietMs.trim(),
  stepTimeoutMs: limits.stepTimeoutMs.trim(),
})

const splitAll = (ignore: Draft['ignore']): IgnoreLists => ({
  paths: splitLines(ignore.paths),
  attributes: splitLines(ignore.attributes),
  valuePatterns: splitLines(ignore.valuePatterns),
  fields: parseFieldRules(ignore.fields).rules,
})

/** The first line of the rules text that has no attributes or no path, as a text for the field; `undefined` when all lines are good. */
export function fieldRulesProblem(d: Draft): string | undefined {
  const problem = parseFieldRules(d.ignore.fields).problem
  return problem ? `Line ${problem.line}: ${problem.text}` : undefined
}

/** The limits that are not a whole number above 0 (the check of the server says the same). */
export function limitProblems(d: Draft): Partial<Record<keyof Draft['limits'], string>> {
  const out: Partial<Record<keyof Draft['limits'], string>> = {}
  for (const name of Object.keys(d.limits) as (keyof Draft['limits'])[]) {
    if (!/^[0-9]+$/.test(d.limits[name].trim()) || Number(d.limits[name]) <= 0) out[name] = 'Enter a whole number above 0.'
  }
  return out
}

/** Where the problems of a refused save show: at the row of a step, or in the list of the page. */
export type Problems = { byRow: Map<number, FieldProblem[]>; other: FieldProblem[] }
export const noProblems = (): Problems => ({ byRow: new Map(), other: [] })

/**
 * The problems of a refused save (400 with `fields`), each at its place: at the row of its step (by the step id, else by
 * the index), the first problem of the field rules as one text (`fields`), at the field of a limit, or in the list of the page.
 */
export function problemsOf(d: Draft, list: FieldProblem[]): Problems & { limits: Partial<Record<keyof Draft['limits'], string>>; fields?: string } {
  // The index counts the steps of the request: the rows that are not removed.
  const sent = d.rows.filter((r) => !r.removed)
  const next = noProblems()
  const limits: Partial<Record<keyof Draft['limits'], string>> = {}
  let fieldsMessage: string | undefined
  for (const problem of list) {
    const row =
      problem.step !== undefined
        ? sent.find((r) => r.step.id === problem.step)
        : problem.index !== undefined
          ? sent[problem.index]
          : undefined
    if (row) next.byRow.set(row.uid, [...(next.byRow.get(row.uid) ?? []), problem])
    else if (problem.field.startsWith('ignore.fields')) fieldsMessage ??= `${problem.field}: ${problem.message}`
    else if (Object.keys(DEFAULT_LIMITS).includes(problem.field)) limits[problem.field as keyof Draft['limits']] = problem.message
    else next.other.push(problem)
  }
  return { ...next, limits, fields: fieldsMessage }
}

/**
 * The request body. Each step goes back as it was loaded (each field, also an unknown one). A new step has no id.
 * The server keeps a field that is absent from the body. So a limit that the file did not have and the user did not
 * change is left out (the form shows its default), and so is `ignore` when the user did not change one of its lists.
 * The server puts the four lists into the `ignore` object of the file, so a field of `ignore` that the page does not know stays.
 */
export function bodyOf(d: Draft, dryRun: boolean): SaveBody {
  const steps = d.rows
    .filter((r) => !r.removed)
    .map((r) => {
      if (r.origin !== undefined) return r.step
      const { id: _id, ...rest } = r.step
      void _id
      return rest as StepTree
    })
  const tree = d.loaded.scenario
  const base = draftOf(d.loaded)
  const scenario: SaveBody['scenario'] = { steps }
  for (const name of Object.keys(d.limits) as (keyof Draft['limits'])[]) {
    if (typeof tree[name] === 'number' || d.limits[name].trim() !== base.limits[name]) scenario[name] = Number(d.limits[name])
  }
  const ignore = splitAll(d.ignore)
  if (!deepEqual(ignore, splitAll(base.ignore))) scenario.ignore = ignore
  if (d.description.trim() !== '') scenario.description = d.description
  // The server keeps a root field that is absent: a skip that the file has, or that the user changed, goes as `true` or `false`.
  if (typeof tree.skip === 'boolean' || d.skip !== base.skip) scenario.skip = d.skip
  if (d.skipReason.trim() !== '' || typeof tree.skipReason === 'string') scenario.skipReason = d.skipReason.trim()
  return { version: d.loaded.version, dryRun, scenario }
}

/** True when the form knows the step: a known action type and a locator without `x` and `y`. */
export function canEdit(step: StepTree): boolean {
  const action = step.action
  if (typeof action?.type !== 'string' || !ACTION_TYPES.includes(action.type)) return false
  const locator = action.locator
  if (locator && typeof locator === 'object' && ('x' in locator || 'y' in locator)) return false
  return true
}
