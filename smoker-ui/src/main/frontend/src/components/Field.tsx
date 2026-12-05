import { type ReactNode, useEffect, useRef, useState } from 'react'
import { withoutPrefix } from '../lib/text.ts'
import { Icon } from './Icon.tsx'

type ControlProps = { id: string; 'aria-describedby'?: string; 'aria-invalid'?: true }

/** A label, a control, a hint and an error. The control gets its id and its description from here. */
export function Field({
  id,
  label,
  hint,
  error,
  children,
}: {
  id: string
  label: string
  hint?: ReactNode
  error?: string
  children: (props: ControlProps) => ReactNode
}) {
  const hintId = `${id}-hint`
  const errorId = `${id}-error`
  const described = [hint ? hintId : '', error ? errorId : ''].filter(Boolean).join(' ')
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      {children({
        id,
        'aria-describedby': described || undefined,
        'aria-invalid': error ? true : undefined,
      })}
      {hint ? (
        <p className="field__hint" id={hintId}>
          {hint}
        </p>
      ) : null}
      {error ? (
        <p className="field__error" id={errorId}>
          <Icon name="alert" />
          {error}
        </p>
      ) : null}
    </div>
  )
}

/**
 * The answer of the server to a form. It takes the focus when it appears. `error` is a new object for each answer.
 * The text shows without its server prefix (`session: `, spec section 13).
 */
export function FormError({ error }: { error: { message: string } | null }) {
  const box = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (error) box.current?.focus()
  }, [error])
  if (!error) return null
  return (
    <div className="alert alert--form" role="alert" tabIndex={-1} ref={box}>
      <Icon name="alert" />
      <span>{withoutPrefix(error.message)}</span>
    </div>
  )
}

/**
 * A form ref, and a function to call with the new errors: after the errors show, the first invalid field takes the focus.
 */
export function useFocusFirstInvalid() {
  const form = useRef<HTMLFormElement>(null)
  const [attempt, setAttempt] = useState(0)
  useEffect(() => {
    if (attempt > 0) form.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus()
  }, [attempt])
  return [form, () => setAttempt((n) => n + 1)] as const
}
