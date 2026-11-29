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
