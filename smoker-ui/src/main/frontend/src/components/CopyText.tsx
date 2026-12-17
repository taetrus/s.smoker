import { type ReactNode, useEffect, useRef, useState } from 'react'
import { Icon } from './Icon.tsx'

/** The arguments of a command line. A quoted part with spaces stays in one argument. */
const argument = /(?:"[^"]*"|\S)+/g

type Result = 'copied' | 'manual' | null

/** A break chance after each `/` and `\\` of a path, so a long path wraps at a folder and not inside a name (WP-16 browser pass D-10). */
function withPathBreaks(text: string): ReactNode[] {
  // biome-ignore lint/suspicious/noArrayIndexKey: the pieces of one text; the position is the identity
  return text.split(/(?<=[/\\])/).flatMap((piece, i) => (i === 0 ? [piece] : [<wbr key={i} />, piece]))
}

/** One span for each argument, so a line breaks between arguments and not inside `--agent`. The text stays exact. */
function parts(text: string) {
  const nodes: ReactNode[] = []
  let end = 0
  for (const match of text.matchAll(argument)) {
    if (match.index > end) nodes.push(text.slice(end, match.index))
    nodes.push(
      <span className="arg" key={match.index}>
        {withPathBreaks(match[0])}
      </span>,
    )
    end = match.index + match[0].length
  }
  if (end < text.length) nodes.push(text.slice(end))
  return nodes
}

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
        {parts(text)}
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
