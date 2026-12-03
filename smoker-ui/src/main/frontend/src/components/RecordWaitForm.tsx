import { type FormEvent, type KeyboardEvent, useEffect, useRef, useState } from 'react'
import { WAIT_ATTRIBUTES, defaultMatches } from '../lib/actionFields.ts'
import type { RecordState } from '../types.ts'
import { Field } from './Field.tsx'
import { Icon } from './Icon.tsx'

export type WaitProblem = { message: string; field?: string }
export type WaitAdd = { locator: object; attribute: string; matches: string; timeoutMs?: number }

/** The attributes of the component: `text` first, then the others in the order of the state. A state with none gives the editor list. */
function attributesOf(values: Record<string, string>): string[] {
  const names = Object.keys(values)
  if (names.length === 0) return WAIT_ATTRIBUTES
  return names.includes('text') ? ['text', ...names.filter((n) => n !== 'text')] : names
}

/**
 * The form of `Wait for…` (spec section 10.3): the component, the attribute, `Matches` and the time limit.
 * The page closes the form when the state leaves the mode `waitForForm`, not when the request passes.
 * The text of a password field is what the state gives (F-19); the form never asks for more.
 */
export function RecordWaitForm({
  picked,
  busy,
  problem,
  onAdd,
  onCancel,
}: {
  picked: NonNullable<RecordState['picked']>
  busy: boolean
  problem: WaitProblem | null
  onAdd: (body: WaitAdd) => void
  onCancel: () => void
}) {
  const attributes = attributesOf(picked.values ?? {})
  const [attribute, setAttribute] = useState(attributes[0])
  const present = picked.values?.[attribute]
  const [typed, setTyped] = useState<string | null>(null)
  const [limit, setLimit] = useState('')
  const [limitError, setLimitError] = useState<string | undefined>()
  const form = useRef<HTMLFormElement>(null)
  const matches = typed ?? defaultMatches(present ?? '', picked.cut?.includes(attribute) ?? false)

  // the form opens with the focus on the first field
  useEffect(() => {
    form.current?.querySelector<HTMLElement>('#rw-attribute')?.focus()
  }, [])

  // the first field that is not valid takes the focus after each new problem or refused input
  useEffect(() => {
    if (problem?.field === 'matches' || problem?.field === 'timeoutMs') form.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus()
  }, [problem])
  useEffect(() => {
    if (limitError) form.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus()
  }, [limitError])

  const errorOf = (field: string) => (problem?.field === field ? problem.message : undefined)

  function submit(event: FormEvent) {
    event.preventDefault()
    if (busy) return
    const trimmed = limit.trim()
    if (trimmed !== '' && !/^\d+$/.test(trimmed)) {
      setLimitError('The time limit must be a whole number.')
      form.current?.querySelector<HTMLElement>('#rw-timeout')?.focus()
      return
    }
    setLimitError(undefined)
    const body: WaitAdd = { locator: picked.locator, attribute, matches }
    if (trimmed !== '') body.timeoutMs = Number(trimmed)
    onAdd(body)
  }

  const onKeyDown = (e: KeyboardEvent) => {
    if (e.key === 'Escape') onCancel()
  }

  return (
    <form ref={form} className="ask recwait" aria-label="Wait for" onSubmit={submit} onKeyDown={onKeyDown} noValidate>
      <p className="ask__question">
        Wait for <code className="mono">{picked.text}</code>
      </p>
      <div className="recwait__fields">
        <Field id="rw-attribute" label="Attribute">
          {(p) => (
            <select
              {...p}
              value={attribute}
              onChange={(e) => {
                setAttribute(e.target.value)
                setTyped(null) // as the toolbar dialog: the regex of the new value, also after typing (M-14)
              }}
            >
              {attributes.map((a) => (
                <option key={a} value={a}>
                  {a}
                </option>
              ))}
            </select>
          )}
        </Field>
        <p className="recwait__present">
          <span>Present value</span> <code>{present ?? ''}</code>
        </p>
        <Field id="rw-matches" label="Matches" hint="A regular expression. The default matches the present value." error={errorOf('matches')}>
          {(p) => <input {...p} type="text" className="mono" value={matches} onChange={(e) => setTyped(e.target.value)} />}
        </Field>
        <Field id="rw-timeout" label="Time limit (ms)" hint="Empty: the time limit of the agent." error={limitError ?? errorOf('timeoutMs')}>
          {(p) => <input {...p} type="text" inputMode="numeric" className="narrow" value={limit} onChange={(e) => setLimit(e.target.value)} />}
        </Field>
      </div>
      {problem && problem.field !== 'matches' && problem.field !== 'timeoutMs' ? (
        <p className="alert" role="alert">
          <Icon name="alert" />
          <span>{problem.message}</span>
        </p>
      ) : null}
      <div className="ask__buttons">
        <button type="submit" className="btn btn--primary" disabled={busy}>
          Add step
        </button>
        <button type="button" className="btn btn--plain" onClick={onCancel}>
          Cancel
        </button>
      </div>
    </form>
  )
}
