export type DiffLine = { path: string; attr: string; expected: string; actual: string }

const START = 'CHANGED '
const EXPECTED = ': expected='
const ACTUAL = ' actual='

const count = (text: string, part: string) => text.split(part).length - 1

/**
 * Splits `CHANGED <path> .<attr>: expected=<v> actual=<v>`. Gives null for each other line and for a line
 * that has a marker more than once: the split would be a guess. A value can hold line breaks.
 */
export function parseDiffLine(line: string): DiffLine | null {
  if (!line.startsWith(START)) return null
  const rest = line.slice(START.length)
  if (count(rest, EXPECTED) !== 1 || count(rest, ACTUAL) !== 1) return null
  const e = rest.indexOf(EXPECTED)
  const a = rest.indexOf(ACTUAL)
  if (a < e + EXPECTED.length) return null
  const head = rest.slice(0, e)
  const dot = head.lastIndexOf(' .')
  if (dot <= 0) return null
  const path = head.slice(0, dot)
  const attr = head.slice(dot + 2)
  if (path.trim() === '' || attr === '') return null
  return { path, attr, expected: rest.slice(e + EXPECTED.length, a), actual: rest.slice(a + ACTUAL.length) }
}
