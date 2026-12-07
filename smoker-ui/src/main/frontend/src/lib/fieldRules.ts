import type { FieldRule } from '../types.ts'

/**
 * One rule on each line: the attribute names with commas, a space, then the path regex to the end of the line. Only an
 * object with a text `path` gives a line; an entry of a hand-edited file without `attributes` gives a line without names.
 */
export function formatFieldRules(rules: unknown): string {
  if (!Array.isArray(rules)) return ''
  return rules
    .filter((r): r is FieldRule => typeof r === 'object' && r !== null && typeof (r as FieldRule).path === 'string')
    .map((r) => {
      const names = Array.isArray(r.attributes) ? r.attributes.filter((a): a is string => typeof a === 'string') : []
      return `${names.join(',')} ${r.path}`
    })
    .join('\n')
}

/** The rules of the lines that are valid. The first bad line gives `problem` (the line number counts from 1). */
export function parseFieldRules(text: string): { rules: FieldRule[]; problem?: { line: number; text: string } } {
  const rules: FieldRule[] = []
  let problem: { line: number; text: string } | undefined
  text.split(/\r?\n/).forEach((raw, index) => {
    const line = raw.trim()
    if (line === '') return
    const space = line.search(/\s/)
    if (space < 0) {
      problem ??= { line: index + 1, text: 'Write the attributes, a space, then the path regex.' }
      return
    }
    const names = line.slice(0, space)
    // `text, enabled #x$` would give the attribute `text` and the regex `enabled #x$`.
    if (names.endsWith(',')) {
      problem ??= { line: index + 1, text: 'Write the attributes without a space after a comma.' }
      return
    }
    rules.push({ path: line.slice(space).trim(), attributes: names.split(',').filter((a) => a !== '') })
  })
  return problem ? { rules, problem } : { rules }
}
