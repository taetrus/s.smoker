import { useId, type ReactNode } from 'react'
import { parseDiffLine, type DiffLine } from '../lib/diffLine.ts'

/**
 * A list of difference lines. A `CHANGED` line shows as path, attribute and two values; each other line, and a
 * `CHANGED` line that does not parse, shows as it is. The first value is a line with `-`, the second a line with `+`:
 * the sign is text, so the lines read without colour. In a run, the expected value is neutral and the actual value is
 * the wrong one and has the failure colour. With `neutral` (golden changes: a before and an after) neither value has it.
 * `after` gives the content below a `CHANGED` line that parsed (the ignore button of a run); its second argument is the id
 * of the path line, so a control there can name the difference it acts on (`aria-describedby`).
 */
export function Diffs({
  lines,
  first = 'Expected',
  second = 'Actual',
  neutral,
  after,
}: {
  lines: string[]
  first?: string
  second?: string
  neutral?: boolean
  after?: (diff: DiffLine, pathId: string) => ReactNode
}) {
  const base = useId()
  return (
    <ul className="diffs">
      {lines.map((line, index) => {
        const diff = parseDiffLine(line)
        return diff ? (
          // biome-ignore lint/suspicious/noArrayIndexKey: the lines of one result have no id and do not change order
          <li key={index} className="diff">
            <p className="mono diff__path" id={`${base}-${index}`}>
              {diff.path} <span className="muted">· {diff.attr}</span>
            </p>
            <dl>
              <dt>{first}</dt>
              <dd>
                <span className="sign mono">-</span>
                <span className="val mono">{diff.expected}</span>
              </dd>
              <dt>{second}</dt>
              <dd className={neutral ? undefined : 'dd--actual'}>
                <span className="sign mono">+</span>
                <span className={neutral ? 'val mono' : 'val val--actual mono'}>{diff.actual}</span>
              </dd>
            </dl>
            {after ? <div className="diff__after">{after(diff, `${base}-${index}`)}</div> : null}
          </li>
        ) : (
          // biome-ignore lint/suspicious/noArrayIndexKey: the lines of one result have no id and do not change order
          <li key={index} className="diff">
            <pre className="mono longtext">{line}</pre>
          </li>
        )
      })}
    </ul>
  )
}
