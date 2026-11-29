/** `1 scenario`, `12 scenarios`. */
export const plural = (n: number, word: string) => `${n} ${word}${n === 1 ? '' : 's'}`
