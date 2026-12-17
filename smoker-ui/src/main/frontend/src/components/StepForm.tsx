import { type FormEvent, type ReactNode, useEffect, useId, useRef, useState } from 'react'
import { ACTION_TYPES, type FieldName, fieldsOf, keysOf, maskOf, type Modifiers, regexFor, WAIT_ATTRIBUTES, withType } from '../lib/actionFields.ts'
import type { ComponentEntry, Components, FieldProblem, StepTree } from '../types.ts'
import { ComponentPicker } from './ComponentPicker.tsx'
import { Field } from './Field.tsx'
import { Icon } from './Icon.tsx'

type Action = Record<string, unknown>

const LABELS: Record<FieldName, string> = {
  locator: 'Component',
  value: 'Value',
  values: 'Items',
  path: 'Path',
  paths: 'Paths',
  count: 'Click',
  button: 'Mouse button',
  row: 'Row',
  column: 'Column',
  modifiers: 'Modifiers',
  attribute: 'Attribute',
  matches: 'Matches',
  timeoutMs: 'Time limit (ms)',
}
const MODIFIER_LABELS: [keyof Modifiers, string][] = [
  ['ctrl', 'Ctrl'],
  ['shift', 'Shift'],
  ['alt', 'Alt'],
  ['meta', 'Meta'],
]
const LOCATOR_TEXTS: [string, string][] = [
  ['windowTitle', 'Window title'],
  ['className', 'Class name'],
  ['text', 'Text'],
]

/** Shift 64, Ctrl 128, Meta 256, Alt 512. */
const MODIFIER_BITS = 960

const text = (v: unknown) => (typeof v === 'string' ? v : typeof v === 'number' ? String(v) : '')
/** The texts of a list field, one on each line. */
const linesOf = (v: unknown) => (Array.isArray(v) ? v.filter((l) => typeof l === 'string').join('\n') : '')
/** A whole number as a number; any other text stays text, so the check of the server can say what is wrong. */
const numberOf = (v: string): number | string => (/^[0-9]+$/.test(v) ? Number(v) : v)

/** The rows of a table, a list or a tree of the snapshot, as help for the fields below. */
function Help({ entry, type }: { entry: ComponentEntry; type: string }) {
  if (entry.cells && entry.cells.length > 0 && (type === 'CLICK' || type === 'SET_CELL')) {
    const width = Math.max(...entry.cells.map((r) => r.length))
    return (
      <div className="helpbox">
        <table aria-label={`Cells of ${entry.name}`}>
          <thead>
            <tr>
              <th />
              {Array.from({ length: width }, (_, c) => (
                // biome-ignore lint/suspicious/noArrayIndexKey: the columns of the table; the position is the identity
                <th key={c} scope="col">{`column ${c}`}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {entry.cells.map((cells, r) => (
              // biome-ignore lint/suspicious/noArrayIndexKey: the rows of the table; the position is the identity
              <tr key={r}>
                <th scope="row">{`row ${r}`}</th>
                {cells.map((cell, c) => (
                  // biome-ignore lint/suspicious/noArrayIndexKey: the cells of a row; the position is the identity
                  <td key={c}>{cell}</td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
        <p className="field__hint">Type the header text of the column, or its number.</p>
      </div>
    )
  }
  if (entry.items && entry.items.length > 0 && (type === 'CLICK' || type === 'SELECT' || type === 'SET_CELL')) {
    const tree = /Tree/.test(entry.type)
    return (
      <div className="helpbox">
        <ul aria-label={`${tree ? 'Rows' : 'Items'} of ${entry.name}`}>
          {entry.items.map((item, i) => (
            // biome-ignore lint/suspicious/noArrayIndexKey: the items of one value have no id and can repeat
            <li key={i}>{item}</li>
          ))}
        </ul>
        {tree ? <p className="field__hint">The path starts with the root label, also when the tree hides the root.</p> : null}
      </div>
    )
  }
  return null
}

/**
 * The form of one step: action type and the fields of that type (the table of the design, section 7.6), then name and group.
 * The action comes first and the name is `Step name` with a hint: the name of a recorded step is the text of its action, so it
 * looked like the action (WP-16 Windows check N-4). A field that the form does not show stays in the step, also after a change
 * of the type.
 */
export function StepForm({
  step,
  components,
  loading,
  problems,
  onDone,
  onCancel,
}: {
  step: StepTree | null
  components: Components | null
  loading: boolean
  problems: FieldProblem[]
  onDone: (step: StepTree) => void
  onCancel: () => void
}) {
  const id = useId()
  const form = useRef<HTMLFormElement>(null)
  const [name, setName] = useState(step?.name ?? '')
  const [group, setGroup] = useState(step?.group ?? '')
  const [skip, setSkip] = useState(step?.skip === true)
  const [skipReason, setSkipReason] = useState(typeof step?.skipReason === 'string' ? step.skipReason : '')
  const [action, setAction] = useState<Action>(() => (step ? step.action : { type: 'CLICK' }))
  /** The path as typed: a trailing line break must stay while the user types the next label. */
  const [pathText, setPathText] = useState(() => linesOf(step?.action?.path))
  /** The items of a list selection as typed (F-37), one on each line, as the path. */
  const [valuesText, setValuesText] = useState(() => linesOf(step?.action?.values))
  /** The paths of a tree selection as typed (F-37): one label on each line, an empty line between two paths. */
  const [pathsText, setPathsText] = useState(() => (Array.isArray(step?.action?.paths) ? step.action.paths.map(linesOf).join('\n\n') : ''))
  const [foldUser, setFoldUser] = useState(false)
  /** A locator without a name shows its other fields as text. The form decides this when it opens. */
  const [bareLocator] = useState(() => {
    const l = step?.action?.locator
    return !!l && typeof l === 'object' && typeof (l as Action).name !== 'string' && Object.keys(l).length > 0
  })

  const type = text(action.type)
  const { must, more } = fieldsOf(type)
  const locator = (action.locator && typeof action.locator === 'object' ? action.locator : {}) as Action
  const entries = components?.components ?? []
  const picked = entries.find((c) => c.name === text(locator.name))

  const shownFields = new Set<string>(['name', 'group', 'skip', 'skipReason', 'type', ...must, ...more, ...(bareLocator ? ['locator.index'] : [])])
  const errorOf = (field: string) => problems.find((p) => p.field === field)?.message
  const leftover = problems.filter((p) => !shownFields.has(p.field))
  const foldOpen = foldUser || problems.some((p) => more.includes(p.field as FieldName))

  // A form that opens takes the focus (the button that opened it is gone): the action type, or the first problem.
  useEffect(() => {
    if (problems.length === 0) form.current?.querySelector<HTMLElement>('select, input')?.focus()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  useEffect(() => {
    if (problems.length > 0) form.current?.querySelector<HTMLElement>('[aria-invalid="true"], [data-form-problem]')?.focus()
  }, [problems])

  const setField = (field: string, value: unknown) =>
    setAction((a) => {
      const next = { ...a }
      if (value === undefined) delete next[field]
      else next[field] = value
      return next
    })
  const setLocator = (patch: Action) =>
    setAction((a) => {
      const merged: Action = { ...((a.locator && typeof a.locator === 'object' ? a.locator : {}) as Action) }
      for (const [k, v] of Object.entries(patch)) {
        if (v === undefined || v === '') delete merged[k]
        else merged[k] = v
      }
      const next = { ...a }
      if (Object.keys(merged).length === 0) delete next.locator
      else next.locator = merged
      return next
    })

  function changeType(next: string) {
    const changed = withType(action, next)
    if ((next === 'SET_TEXT' || next === 'SET_CELL') && changed.value === undefined) changed.value = ''
    if (next === 'WAIT' && changed.value === undefined) changed.value = '500'
    if (next === 'WAIT_FOR' && changed.attribute === undefined) changed.attribute = 'text'
    if (changed.path === undefined) setPathText('')
    if (changed.values === undefined) setValuesText('')
    if (changed.paths === undefined) setPathsText('')
    setAction(changed)
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    const next: StepTree = { ...(step ?? {}), action }
    if (name.trim() !== '') next.name = name
    else delete next.name
    if (group.trim() !== '') next.group = group
    else delete next.group
    // F-38: `skip` is written for a skipped step only; the reason stays in the file while the skip is off.
    if (skip) next.skip = true
    else delete next.skip
    if (skipReason.trim() !== '') next.skipReason = skipReason
    else delete next.skipReason
    onDone(next)
  }

  const fid = (field: string) => `${id}-${field}`
  const password = (type === 'SET_TEXT' || type === 'SET_CELL') && picked !== undefined && /JPasswordField/.test(picked.type)

  function render(field: FieldName): ReactNode {
    switch (field) {
      case 'locator':
        if (type === 'CLOSE_WINDOW') {
          const listId = fid('windows')
          return (
            <Field id={fid('locator')} label="Window" error={errorOf('locator')} hint="The title of the window, as the recorder writes it.">
              {(p) => (
                <>
                  <input {...p} type="text" list={listId} value={text(locator.windowTitle)} onChange={(e) => setLocator({ windowTitle: e.target.value })} />
                  <datalist id={listId}>
                    {(components?.windows ?? []).map((w) => (
                      <option key={w} value={w} />
                    ))}
                  </datalist>
                </>
              )}
            </Field>
          )
        }
        return (
          <div className="stepform__group" key="locator">
            <Field id={fid('locator')} label="Component" error={errorOf('locator')}>
              {(p) => (
                <ComponentPicker
                  id={p.id}
                  aria-describedby={p['aria-describedby']}
                  aria-invalid={p['aria-invalid']}
                  value={text(locator.name)}
                  components={components}
                  loading={loading}
                  onChange={(n) => setLocator({ name: n })}
                />
              )}
            </Field>
            {bareLocator ? (
              <div className="stepform__locator">
                {LOCATOR_TEXTS.map(([key, label]) => (
                  <Field key={key} id={fid(`loc-${key}`)} label={label}>
                    {(p) => <input {...p} type="text" value={text(locator[key])} onChange={(e) => setLocator({ [key]: e.target.value })} />}
                  </Field>
                ))}
                <Field id={fid('loc-index')} label="Index" error={errorOf('locator.index')}>
                  {(p) => (
                    <input {...p} type="text" inputMode="numeric" className="narrow" value={text(locator.index)} onChange={(e) => setLocator({ index: e.target.value === '' ? undefined : numberOf(e.target.value) })} />
                  )}
                </Field>
              </div>
            ) : null}
            {picked ? <Help entry={picked} type={type} /> : null}
          </div>
        )
      case 'value': {
        const label = type === 'KEY' ? 'Key' : type === 'WAIT' ? 'Wait (ms)' : LABELS.value
        const hint =
          type === 'KEY' ? (
            'A key name of KeyEvent, for example ENTER.'
          ) : type === 'WAIT' ? (
            'A whole number of milliseconds.'
          ) : type === 'SELECT' ? (
            'One item or row to select. For several items or rows, use Items. For a tree, use Path or Paths.'
          ) : password ? (
            'Do not put a real password in a scenario file.'
          ) : undefined
        return (
          <Field id={fid('value')} label={label} error={errorOf('value')} hint={hint}>
            {(p) => <input {...p} type="text" className={type === 'WAIT' ? 'narrow' : undefined} value={text(action.value)} onChange={(e) => setField('value', e.target.value)} />}
          </Field>
        )
      }
      case 'values':
        return (
          <Field id={fid('values')} label={LABELS.values} error={errorOf('values')} hint="Two or more items of a list or rows of a table, one on each line. The last one is the item that was clicked last.">
            {(p) => (
              <textarea
                {...p}
                className="mono"
                rows={3}
                value={valuesText}
                onChange={(e) => {
                  setValuesText(e.target.value)
                  const items = e.target.value.split(/\r?\n/).filter((l) => l.trim() !== '')
                  setField('values', items.length > 0 ? items : undefined)
                }}
              />
            )}
          </Field>
        )
      case 'paths':
        return (
          <Field id={fid('paths')} label={LABELS.paths} error={errorOf('paths')} hint="Two or more nodes of a tree. One label on each line, and an empty line between two paths. The last path is the node that was clicked last.">
            {(p) => (
              <textarea
                {...p}
                className="mono"
                rows={5}
                value={pathsText}
                onChange={(e) => {
                  setPathsText(e.target.value)
                  const paths = e.target.value
                    .split(/\r?\n\s*\r?\n/)
                    .map((block) => block.split(/\r?\n/).filter((l) => l.trim() !== ''))
                    .filter((labels) => labels.length > 0)
                  setField('paths', paths.length > 0 ? paths : undefined)
                }}
              />
            )}
          </Field>
        )
      case 'path':
        return (
          <Field id={fid('path')} label="Path" error={errorOf('path')} hint="One label on each line.">
            {(p) => (
              <textarea
                {...p}
                className="mono"
                rows={3}
                value={pathText}
                onChange={(e) => {
                  setPathText(e.target.value)
                  const labels = e.target.value.split(/\r?\n/).filter((l) => l.trim() !== '')
                  setField('path', labels.length > 0 ? labels : undefined)
                }}
              />
            )}
          </Field>
        )
      case 'count':
        return (
          <Field id={fid('count')} label="Click" error={errorOf('count')}>
            {(p) => (
              <select {...p} value={action.count === 2 ? 'double' : 'single'} onChange={(e) => setField('count', e.target.value === 'double' ? 2 : undefined)}>
                <option value="single">Single click</option>
                <option value="double">Double click</option>
              </select>
            )}
          </Field>
        )
      case 'button':
        return (
          <Field id={fid('button')} label="Mouse button" error={errorOf('button')}>
            {(p) => (
              <select {...p} value={action.button === 3 ? 'right' : 'left'} onChange={(e) => setField('button', e.target.value === 'right' ? 3 : undefined)}>
                <option value="left">Left</option>
                <option value="right">Right</option>
              </select>
            )}
          </Field>
        )
      case 'row':
        return (
          <Field id={fid('row')} label="Row" error={errorOf('row')}>
            {(p) => (
              <input {...p} type="text" inputMode="numeric" className="narrow" value={text(action.row)} onChange={(e) => setField('row', e.target.value === '' ? undefined : numberOf(e.target.value))} />
            )}
          </Field>
        )
      case 'column':
        return (
          <Field id={fid('column')} label="Column" error={errorOf('column')}>
            {(p) => <input {...p} type="text" value={text(action.column)} onChange={(e) => setField('column', e.target.value === '' ? undefined : e.target.value)} />}
          </Field>
        )
      case 'modifiers': {
        const keys = keysOf(typeof action.modifiers === 'number' ? action.modifiers : 0)
        return (
          <fieldset className="checks" key="modifiers">
            <legend>Modifiers</legend>
            {MODIFIER_LABELS.map(([key, label]) => (
              <label key={key}>
                <input
                  type="checkbox"
                  checked={keys[key]}
                  onChange={(e) => {
                    // The other bits of the mask (not Shift, Ctrl, Meta, Alt) stay as the file has them.
                    const current = typeof action.modifiers === 'number' ? action.modifiers : 0
                    const mask = (current & ~MODIFIER_BITS) | maskOf({ ...keys, [key]: e.target.checked })
                    setField('modifiers', mask === 0 ? undefined : mask)
                  }}
                />
                {label}
              </label>
            ))}
            {errorOf('modifiers') ? (
              <p className="field__error">
                <Icon name="alert" />
                {errorOf('modifiers')}
              </p>
            ) : null}
          </fieldset>
        )
      }
      case 'attribute': {
        const attribute = text(action.attribute)
        const present = picked?.values?.[attribute]
        return (
          <div className="stepform__group" key="attribute">
            <Field id={fid('attribute')} label="Attribute" error={errorOf('attribute')}>
              {(p) => (
                <select {...p} value={attribute} onChange={(e) => setField('attribute', e.target.value)}>
                  {attribute !== '' && !WAIT_ATTRIBUTES.includes(attribute) ? <option value={attribute}>{attribute}</option> : null}
                  {WAIT_ATTRIBUTES.map((a) => (
                    <option key={a} value={a}>
                      {a}
                    </option>
                  ))}
                </select>
              )}
            </Field>
            {present !== undefined ? (
              <p className="stepform__present">
                <span>Present value</span> <code>{present}</code>
                {/* the regex shows only when it is not the same text as the value (WP-16 browser pass D-8) */}
                {regexFor(present) !== present ? (
                  <>
                    {' '}
                    <span>Regex</span> <span className="mono">{regexFor(present)}</span>
                  </>
                ) : null}
                <button type="button" className="btn btn--plain" onClick={() => setField('matches', regexFor(present))}>
                  Use this regex
                </button>
              </p>
            ) : null}
          </div>
        )
      }
      case 'matches':
        return (
          <Field id={fid('matches')} label="Matches" error={errorOf('matches')} hint="A regular expression.">
            {(p) => <input {...p} type="text" className="mono" value={text(action.matches)} onChange={(e) => setField('matches', e.target.value)} />}
          </Field>
        )
      case 'timeoutMs':
        return (
          <Field id={fid('timeoutMs')} label="Time limit (ms)" error={errorOf('timeoutMs')}>
            {(p) => (
              <input {...p} type="text" inputMode="numeric" className="narrow" value={text(action.timeoutMs)} onChange={(e) => setField('timeoutMs', e.target.value === '' ? undefined : numberOf(e.target.value))} />
            )}
          </Field>
        )
    }
  }

  const types = ACTION_TYPES.includes(type) || type === '' ? ACTION_TYPES : [type, ...ACTION_TYPES]
  return (
    <form ref={form} className="stepform" onSubmit={submit} aria-label={step?.id ? `Edit ${step.id}` : step ? 'Edit step' : 'New step'}>
      <Field id={fid('type')} label="Action" error={errorOf('type')}>
        {(p) => (
          <select {...p} value={type} onChange={(e) => changeType(e.target.value)}>
            {types.map((t) => (
              <option key={t} value={t}>
                {t}
              </option>
            ))}
          </select>
        )}
      </Field>
      {must.map((field) => (
        <div key={field} className="stepform__field">
          {render(field)}
        </div>
      ))}
      {more.length > 0 ? (
        <details className="plain-fold" open={foldOpen} onToggle={(e) => setFoldUser(e.currentTarget.open)}>
          <summary>
            <Icon name="right" className="chev" />
            More
          </summary>
          <div className="stepform__more">
            {more.map((field) => (
              <div key={field} className="stepform__field">
                {render(field)}
              </div>
            ))}
          </div>
        </details>
      ) : null}
      <div className="stepform__pair stepform__names">
        <Field id={fid('name')} label="Step name" error={errorOf('name')} hint="Shown in reports. It does not change the action.">
          {(p) => <input {...p} type="text" value={name} onChange={(e) => setName(e.target.value)} />}
        </Field>
        <Field id={fid('group')} label="Group" error={errorOf('group')}>
          {(p) => <input {...p} type="text" value={group} onChange={(e) => setGroup(e.target.value)} />}
        </Field>
      </div>
      <div className="stepform__pair stepform__skip">
        <div className="checks">
          <label>
            <input type="checkbox" checked={skip} onChange={(e) => setSkip(e.target.checked)} />
            Skip this step
          </label>
        </div>
        <Field id={fid('skipReason')} label="Reason" error={errorOf('skipReason')}>
          {(p) => <input {...p} type="text" value={skipReason} onChange={(e) => setSkipReason(e.target.value)} />}
        </Field>
      </div>
      {leftover.length > 0 ? (
        <ul className="alert alert--fail stepform__leftover" role="alert" data-form-problem tabIndex={-1}>
          {leftover.map((p, i) => (
            // biome-ignore lint/suspicious/noArrayIndexKey: the problems of the last save have no id and can repeat; a save replaces the whole list
            <li key={i}>
              <Icon name="alert" /> <span className="mono">{p.field}</span> <span>{p.message}</span>
            </li>
          ))}
        </ul>
      ) : null}
      <div className="stepform__buttons">
        {/* `Save` of the editor is the one primary button of the screen (spec section 5.5). */}
        <button type="submit" className="btn">
          Apply
        </button>
        <button type="button" className="btn btn--plain" onClick={onCancel}>
          Close
        </button>
      </div>
    </form>
  )
}
