import { type KeyboardEvent, type ReactNode, type RefObject, useEffect, useRef, useState } from 'react'

/**
 * A question in place of the control that raised it (the pattern of `Stop run`). The focus goes to the cancel button, so
 * a stray Enter does not confirm. Escape cancels. `children` are extra lines below the question; `error` shows below them.
 * `confirmPrimary` false gives the confirm button the default style, when another button of the view is the primary.
 * After a cancel (the button or Escape) closes the question, the focus goes back to `opener`, the control that raised it
 * (F-55). Without `opener`, it goes back to the element that had the focus when the question showed, if that element is
 * still on the page (for example the link of a blocked page change). A confirm does not move the focus: the caller knows
 * the next state.
 */
export function Ask({
  label,
  question,
  confirm,
  cancel,
  busy,
  error,
  onConfirm,
  onCancel,
  children,
  confirmPrimary = true,
  danger = false,
  opener,
}: {
  /** The name of the group for a screen reader. Default: the question. */
  label?: string
  question: string
  confirm: string
  cancel: string
  busy?: boolean
  error?: string | null
  onConfirm: () => void
  onCancel: () => void
  children?: ReactNode
  confirmPrimary?: boolean
  /** A question that deletes (DESIGN.md): a `--fail` border and a danger confirm button. */
  danger?: boolean
  /** The control that raised the question. It gets the focus after a cancel closed the question. */
  opener?: RefObject<HTMLElement | null>
}) {
  const cancelButton = useRef<HTMLButtonElement>(null)
  useEffect(() => cancelButton.current?.focus(), [])

  // A disabled button loses the focus. After a failed request the focus goes back to the cancel button, so Escape works.
  const wasBusy = useRef(false)
  useEffect(() => {
    if (wasBusy.current && !busy && error) cancelButton.current?.focus()
    wasBusy.current = !!busy
  }, [busy, error])

  // The question is gone after the cancel, and the opener shows again: React runs this cleanup after it set the ref.
  const cancelled = useRef(false)
  // Read at the first render, before the mount effect gives the focus to the cancel button.
  const [before] = useState(() => (document.activeElement instanceof HTMLElement ? document.activeElement : null))
  useEffect(
    () => () => {
      if (!cancelled.current) return
      if (opener) opener.current?.focus()
      else if (before?.isConnected) before.focus()
    },
    [opener, before],
  )

  function cancelAsk() {
    cancelled.current = true
    onCancel()
  }

  function onKeyDown(event: KeyboardEvent) {
    if (event.key !== 'Escape' || busy) return
    event.stopPropagation()
    cancelAsk()
  }

  return (
    <div className={danger ? 'ask ask--danger' : 'ask'} role="group" aria-label={label ?? question} onKeyDown={onKeyDown}>
      <p className="ask__question">{question}</p>
      {children}
      <div className="ask__buttons">
        <button type="button" className={danger ? 'btn btn--danger' : confirmPrimary ? 'btn btn--primary' : 'btn btn--plain'} onClick={onConfirm} disabled={busy}>
          {confirm}
        </button>
        <button type="button" className="btn btn--plain" ref={cancelButton} onClick={cancelAsk} disabled={busy}>
          {cancel}
        </button>
      </div>
      {error ? (
        <p className="field__error" role="alert">
          {error}
        </p>
      ) : null}
    </div>
  )
}
