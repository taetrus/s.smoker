import { NO_COMMAND } from '../lib/shell.ts'
import { CopyText } from './CopyText.tsx'

/** The run command with a copy button. The server gives an empty text when a path has a character that a shell can change. */
export function RunCommand({ text }: { text: string }) {
  if (text === '') return <p className="muted">{NO_COMMAND}</p>
  return <CopyText text={text} label="Copy command" />
}
