import { type KeyboardEvent, useEffect, useId, useState } from 'react'
import type { ComponentEntry, Components } from '../types.ts'

/** The most options that show at once. The user narrows the list by typing. */
const MOST = 200

const matches = (entry: ComponentEntry, query: string) => {
  const q = query.trim().toLowerCase()
  return q === '' || [entry.name, entry.type, entry.text ?? ''].some((part) => part.toLowerCase().includes(q))
}

function headerOf(components: Components): string | null {
  if (components.source === 'none') return null
  if (components.position === 'after') return `components after ${components.step}: no snapshot of the application start exists`
  return components.source === 'golden' ? `components before this step, from the golden of ${components.step}` : 'components before this step, from the last run'
}

/**
 * A text field with a list below it (the pattern combo box with a list). Typing filters the list by name, type and text.
 * The user can type a name that is not in the list. Arrow keys move, Enter selects, Escape closes the list.
 * `components` is null while the list loads or when it did not load.
 */
export function ComponentPicker({
  id,
  value,
  components,
  loading,
  onChange,
  'aria-describedby': described,
  'aria-invalid': invalid,
}: {
  id: string
  value: string
  components: Components | null
  loading?: boolean
  onChange: (name: string) => void
  'aria-describedby'?: string
  'aria-invalid'?: true
}) {
  const base = useId()
  const listId = `${base}-list`
  const noteId = `${base}-note`
  const [open, setOpen] = useState(false)
  const [active, setActive] = useState(-1)
  /** What the user typed since the list opened; null shows all. */
  const [query, setQuery] = useState<string | null>(null)

  const all = components?.components ?? []
  const shown = all.filter((entry) => query === null || matches(entry, query))
  const options = shown.slice(0, MOST)
  const expanded = open && options.length > 0
  const optionId = (index: number) => `${base}-opt-${index}`

  useEffect(() => {
    if (expanded && active >= 0) document.getElementById(optionId(active))?.scrollIntoView?.({ block: 'nearest' })
  })

  function pick(entry: ComponentEntry) {
    onChange(entry.name)
    setOpen(false)
    setQuery(null)
    setActive(-1)
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      if (!expanded) {
        setOpen(true)
        setActive(0)
      } else setActive((a) => Math.min(a + 1, options.length - 1))
    } else if (event.key === 'ArrowUp' && expanded) {
      event.preventDefault()
      setActive((a) => Math.max(a - 1, 0))
    } else if (event.key === 'Enter' && expanded && active >= 0) {
      event.preventDefault()
      pick(options[active])
    } else if (event.key === 'Escape' && open) {
      // Escape that closes a list with options is for the list; with no option it goes on (for example to a question).
      if (expanded) event.stopPropagation()
      setOpen(false)
    }
  }

  const header = components ? headerOf(components) : null
  let note: string | null = null
  if (!loading && components === null) note = 'The list of components did not load. Type the name of the component.'
  else if (components && all.length === 0) {
    note =
      components.source === 'none'
        ? 'No snapshot of this scenario exists. Type the name of the component.'
        : 'The snapshot has no component with a usable name. Type the name of the component.'
  }
  const count = components && all.length > 0 ? `${shown.length} of ${all.length}` : ''
  const hidden = components && components.unnamed > 0 ? ` · ${components.unnamed} component${components.unnamed === 1 ? ' has' : 's have'} no usable name and do not show` : ''

  return (
    <div className="picker">
      <input
        id={id}
        type="text"
        className="mono"
        role="combobox"
        autoComplete="off"
        spellCheck={false}
        aria-autocomplete="list"
        aria-expanded={expanded}
        aria-controls={expanded ? listId : undefined}
        aria-activedescendant={expanded && active >= 0 ? optionId(active) : undefined}
        aria-describedby={[described, header || note ? noteId : ''].filter(Boolean).join(' ') || undefined}
        aria-invalid={invalid}
        value={value}
        onChange={(event) => {
          onChange(event.target.value)
          setQuery(event.target.value)
          setOpen(true)
          setActive(-1)
        }}
        onClick={() => setOpen(true)}
        onBlur={() => setOpen(false)}
        onKeyDown={onKeyDown}
      />
      {header || note ? (
        <p className="field__hint" id={noteId}>
          {header ?? note}
        </p>
      ) : null}
      {header && note ? <p className="field__hint">{note}</p> : null}
      {loading ? (
        <div className="loading picker__loading" role="status" aria-busy="true" aria-label="Loading components">
          <div className="sk sk--w64" />
          <div className="sk sk--w46" />
        </div>
      ) : null}
      {expanded ? (
        <ul className="picker__list" role="listbox" id={listId} aria-label="Components">
          {options.map((entry, index) => (
            <li
              key={`${entry.window}\n${entry.name}`}
              id={optionId(index)}
              role="option"
              aria-selected={index === active}
              className="picker__option"
              onMouseDown={(event) => event.preventDefault()}
              onClick={() => pick(entry)}
            >
              <span className="mono picker__name">{entry.name}</span>
              <span className="picker__meta">{entry.type}</span>
              {entry.text !== undefined && entry.text !== '' ? <span className="mono picker__meta">{JSON.stringify(entry.text)}</span> : null}
              {entry.notUnique ? <span className="mark mark--quiet">not unique: the replay takes the first one</span> : null}
            </li>
          ))}
        </ul>
      ) : null}
      {open && count ? <p className="field__hint">{count + hidden}</p> : null}
    </div>
  )
}
