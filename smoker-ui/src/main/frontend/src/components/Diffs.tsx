import { parseDiffLine } from '../lib/diffLine.ts'

/**
 * A list of difference lines. A `CHANGED` line shows as path, attribute and two values; each other line, and a
 * `CHANGED` line that does not parse, shows as it is. The first value is a line with `-`, the second a line with `+`:
 * the sign is text, so the lines read without colour. In a run, the expected value is neutral and the actual value is
 * the wrong one and has the failure colour. With `neutral` (golden changes: a before and an after) neither value has it.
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
                <span className="sign mono">-</span>
                <span className="val mono">{diff.expected}</span>
              </dd>
              <dt>{second}</dt>
              <dd className={neutral ? undefined : 'dd--actual'}>
                <span className="sign mono">+</span>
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
