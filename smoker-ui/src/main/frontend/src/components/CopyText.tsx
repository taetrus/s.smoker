import { useEffect, useRef, useState } from 'react'
import { Icon } from './Icon.tsx'

type Result = 'copied' | 'manual' | null

/** A text to copy and a button. If the browser refuses, the text is selected and the user presses Ctrl+C. */
export function CopyText({ text, label }: { text: string; label: string }) {
  const [result, setResult] = useState<Result>(null)
  const code = useRef<HTMLElement>(null)
  const timer = useRef<number | undefined>(undefined)

  useEffect(() => () => window.clearTimeout(timer.current), [])

  function show(next: Result) {
    setResult(next)
    window.clearTimeout(timer.current)
    timer.current = window.setTimeout(() => setResult(null), 2000)
  }

  function selectText() {
    const selection = window.getSelection()
    if (!selection || !code.current) return
    const range = document.createRange()
    range.selectNodeContents(code.current)
    selection.removeAllRanges()
    selection.addRange(range)
  }

  async function copy() {
    try {
      await navigator.clipboard.writeText(text)
      show('copied')
    } catch {
      selectText()
      show('manual')
    }
  }

  return (
    <div className="copytext">
      <code className="mono copytext__text" ref={code}>
        {text}
      </code>
      <button type="button" className="btn btn--plain" onClick={copy}>
        <Icon name="copy" />
        {label}
      </button>
      <span className="copytext__result" role="status" aria-live="polite">
        {result === 'copied' ? 'Copied' : result === 'manual' ? 'Press Ctrl+C' : ''}
      </span>
    </div>
  )
}
