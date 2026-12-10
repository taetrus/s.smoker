/** `1 scenario`, `12 scenarios`. */
export const plural = (n: number, word: string) => `${n} ${word}${n === 1 ? '' : 's'}`

/** The first line of a text. */
export const firstLine = (text: string) => text.split(/\r?\n/, 1)[0]

/** `1 difference, 2 log hits`; a count of 0 is left out. */
export function counts(differences: number, logHits: number): string {
  return [differences > 0 ? plural(differences, 'difference') : '', logHits > 0 ? plural(logHits, 'log hit') : '']
    .filter((part) => part !== '')
    .join(', ')
}

/** A name that the file may not have: the text, or the fallback (the id or the key) when it is absent or blank. */
export const nameOf = (name: string | undefined, fallback: string) => (name !== undefined && name.trim() !== '' ? name : fallback)

/** `s001 · Click Save`; only `s001` when the step has no name. */
export const stepLabel = (step: { id: string; name?: string }) => (nameOf(step.name, '') === '' ? step.id : `${step.id} · ${step.name}`)

/** The prefixes that the server puts before a refusal or error text (`approve: ...`, `scenario: ...` of the editor, `session: ...` of a 404, `rename: ...` and the other scenario requests of F-38). The page shows the text after them (spec section 13). */
const SERVER_PREFIX = /^(app|approve|delete|duplicate|ignore|lint|names|record|rename|run|scenario|session|settings|skip|ui|undo): /

/** The text without its server prefix: `approve: a newer run exists` gives `a newer run exists`. Another text stays as it is. */
export const withoutPrefix = (text: string) => text.replace(SERVER_PREFIX, '')

/** The origin of a run for a page: `ui` reads `UI`; the text of a pipeline or a person stays as it is; none gives nothing. */
export const originText = (origin?: string) => (origin === 'ui' ? 'UI' : (origin ?? ''))

/** The name of a build folder: the last element of its path (`/` and `\` split it; a trailing separator is ignored). */
export const buildName = (path?: string) => (path === undefined ? '' : (path.split(/[\\/]/).filter((part) => part !== '').pop() ?? ''))

/**
 * The origin and the build name of a run as one line: `pipeline 4711, a1b2c3d · current`. A run in a running application (WP-15)
 * has `running application` at the end. Empty when the run has none of them.
 */
export const originBuild = (origin?: string, build?: string, application?: string, only?: string[]) =>
  [originText(origin), buildName(build), application ? 'running application' : '', only && only.length > 0 ? `only ${only.join(', ')}` : '']
    .filter((part) => part !== '')
    .join(' · ')
