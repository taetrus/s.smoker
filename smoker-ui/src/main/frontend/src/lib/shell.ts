/**
 * True when the text can stand inside double quotes without a change by a shell. The same rule as
 * `SessionList.shellSafe` in smoker-cli: no double quote, backtick, percent sign or control character; a dollar sign only
 * before a backslash or at the end (a UNC share such as `\\\\server\\D$\\x`); no backslash at the end.
 */
export function shellSafe(text: string): boolean {
  if (text.endsWith('\\')) return false
  for (let i = 0; i < text.length; i++) {
    const c = text.charCodeAt(i)
    if (c === 0x22 || c === 0x60 || c === 0x25 || c < 0x20 || c === 0x7f) return false
    if (c === 0x24 && i + 1 < text.length && text[i + 1] !== '\\') return false
  }
  return true
}

export const NO_COMMAND = 'The path of this session has a character that a shell can change. Write the command by hand.'
