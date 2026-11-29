import { parseDiffLine } from '../lib/diffLine.ts'

/**
 * A list of difference lines. A `CHANGED` line shows as path, attribute and two values; each other line, and a
 * `CHANGED` line that does not parse, shows as it is. In a run, the actual value is the wrong one and has the failure
 * color. With `neutral` (golden changes: a before and an after) neither value has it.
 */
export function Diffs({
  lines,
  first = 'Expected',
  second = 'Actual',
  neutral,
}: {
  lines: string[]
  first?: string
  second?: string
  neutral?: boolean
}) {
  return (
    <ul className="diffs">
      {lines.map((line, index) => {
        const diff = parseDiffLine(line)
        return diff ? (
          <li key={index} className="diff">
            <p className="mono diff__path">
              {diff.path} <span className="muted">· {diff.attr}</span>
            </p>
            <dl>
              <dt>{first}</dt>
              <dd>
                <span className="val mono">{diff.expected}</span>
              </dd>
              <dt>{second}</dt>
              <dd>
                <span className={neutral ? 'val mono' : 'val val--actual mono'}>{diff.actual}</span>
              </dd>
            </dl>
          </li>
        ) : (
          <li key={index} className="diff">
            <pre className="mono longtext">{line}</pre>
          </li>
        )
      })}
    </ul>
  )
}
