/** The 8 action types of the replay. A step of another type has no form (it may come from a newer version). */
export const ACTION_TYPES = ['CLICK', 'SET_TEXT', 'SELECT', 'KEY', 'WAIT', 'CLOSE_WINDOW', 'WAIT_FOR', 'SET_CELL']

/** The 8 attributes of a `WAIT_FOR` step (README, "Wait for a condition"). */
export const WAIT_ATTRIBUTES = ['text', 'title', 'visible', 'enabled', 'selected', 'rowCount', 'itemCount', 'selectedIndex']

export type FieldName = 'locator' | 'value' | 'values' | 'path' | 'paths' | 'count' | 'button' | 'row' | 'column' | 'modifiers' | 'attribute' | 'matches' | 'timeoutMs'

/**
 * The fields of an action: the table of the design (section 7.6), the same as the check of the server. `must` fields
 * show; `more` fields are in the fold. SELECT needs `value`, `values` (several items of a list or rows of a table, F-37),
 * `path` or `paths` (several nodes of a tree), so it shows the four.
 */
const TABLE: Record<string, { must: FieldName[]; more: FieldName[] }> = {
  CLICK: { must: ['locator'], more: ['count', 'button', 'row', 'column', 'path'] },
  SET_TEXT: { must: ['locator', 'value'], more: [] },
  SELECT: { must: ['locator', 'value', 'values', 'path', 'paths'], more: [] },
  KEY: { must: ['value'], more: ['modifiers', 'locator'] },
  WAIT: { must: ['value'], more: [] },
  CLOSE_WINDOW: { must: ['locator'], more: [] },
  WAIT_FOR: { must: ['locator', 'attribute', 'matches'], more: ['timeoutMs'] },
  SET_CELL: { must: ['locator', 'row', 'column', 'value'], more: [] },
}

export function fieldsOf(type: string): { must: FieldName[]; more: FieldName[] } {
  return TABLE[type] ?? { must: [], more: [] }
}

/** Each field that some type of the table names. A field that no type names stays in a step, whatever the type. */
const KNOWN: FieldName[] = ['locator', 'value', 'values', 'path', 'paths', 'count', 'button', 'row', 'column', 'modifiers', 'attribute', 'matches', 'timeoutMs']

/**
 * The action with the new type. It drops the fields that the table knows and the new type does not have. The locator
 * stays, and so does each field that the table does not name.
 */
export function withType(action: Record<string, unknown>, type: string): Record<string, unknown> {
  const wanted = fieldsOf(type)
  const next: Record<string, unknown> = { ...action, type }
  for (const field of KNOWN) {
    if (field !== 'locator' && !wanted.must.includes(field) && !wanted.more.includes(field)) delete next[field]
  }
  return next
}

/** The masks of `InputEvent.*_DOWN_MASK`. */
const MASKS = { shift: 64, ctrl: 128, meta: 256, alt: 512 }
export type Modifiers = { shift: boolean; ctrl: boolean; meta: boolean; alt: boolean }

export const maskOf = (m: Modifiers): number => (m.shift ? MASKS.shift : 0) + (m.ctrl ? MASKS.ctrl : 0) + (m.meta ? MASKS.meta : 0) + (m.alt ? MASKS.alt : 0)

export const keysOf = (mask: number): Modifiers => ({
  shift: (mask & MASKS.shift) !== 0,
  ctrl: (mask & MASKS.ctrl) !== 0,
  meta: (mask & MASKS.meta) !== 0,
  alt: (mask & MASKS.alt) !== 0,
})

/** A regular expression that matches the value exactly: each regex character has a backslash. */
export const regexFor = (value: string): string => value.replace(/[\\^$.|?*+()[\]{}]/g, '\\$&')

/**
 * The default of `Matches`: the literal regex of the value. For a value that the agent shortened (it ends with `…`),
 * the literal regex of the kept start and then any text, so that the full match of the replay passes on the real value.
 */
export function defaultMatches(value: string, cut: boolean): string {
  if (!cut) return regexFor(value)
  return `${regexFor(value.endsWith('\u2026') ? value.slice(0, -1) : value)}[\\s\\S]*`
}
