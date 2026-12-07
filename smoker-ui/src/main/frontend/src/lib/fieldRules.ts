import type { FieldRule } from '../types.ts'

/** One rule on each line: the attribute names with commas, a space, then the path regex to the end of the line. */
export function formatFieldRules(rules: FieldRule[]): string {
  return rules.map((r) => `${r.attributes.join(',')} ${r.path}`).join('\n')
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
    rules.push({ path: line.slice(space).trim(), attributes: line.slice(0, space).split(',').filter((a) => a !== '') })
  })
  return problem ? { rules, problem } : { rules }
}
