import { useEffect, useRef, useState } from 'react'
import type { RecordState, SaveAnswer } from '../types.ts'
import { plural } from './text.ts'

type Message = { kind: 'saved' | 'error' | 'agent'; text: string; mode?: RecordState['picking'] }

/**
 * The save text of the recorder (`saved <draft file> (<n> steps, <m> snapshots); …`, `Recorder.save`). It names the draft files
 * and can come on the stream after the save answer, so the message line does not show it: `Saved. …` of the answer says the counts.
 */
const SAVE_TEXT = /^saved /

/**
 * Texts of the agent that the page shows already (WP-16 browser pass D-5): `recording` and `paused` are the phase of the state
 * line, and the select mode of `Wait for…` has its hint in the side panel.
 */
const SHOWN_ELSEWHERE = /^(recording|paused|Wait for: click a named component.*)$/

/**
 * The message line (spec section 11): the newest of the save answer, the error of a request and the text of the agent.
 * A new message replaces the old one. `Saved.` goes at the first change after the save, an error when the next request starts
 * (the rules of WP-13). A text of the agent that came in a mode (`Wait for: …`) goes when the mode ends (WP-13 audit).
 * The save text of the agent does not show (`SAVE_TEXT`), nor a text that the page shows already (`SHOWN_ELSEWHERE`).
 */
export function useRecordMessage(state: RecordState | null, saved: SaveAnswer | null, alert: string | null): Message | null {
  const [message, setMessage] = useState<Message | null>(null)
  const statusN = state?.status?.n
  const statusText = state?.status?.text ?? ''
  const picking = state?.picking ?? 'off'
  const lastN = useRef<number | undefined>(undefined)
  useEffect(() => {
    if (statusN === undefined || statusN === lastN.current) return
    lastN.current = statusN
    if (statusText !== '' && !SAVE_TEXT.test(statusText) && !SHOWN_ELSEWHERE.test(statusText)) setMessage({ kind: 'agent', text: statusText, mode: picking })
  }, [statusN, statusText, picking])
  useEffect(() => {
    setMessage((m) => (m?.kind === 'agent' && m.mode !== 'off' && m.mode !== picking ? null : m))
  }, [picking])
  useEffect(() => {
    if (saved) setMessage({ kind: 'saved', text: `Saved. ${plural(saved.steps, 'step')}, ${plural(saved.snapshots, 'golden')}.` })
    else setMessage((m) => (m?.kind === 'saved' ? null : m))
  }, [saved])
  useEffect(() => {
    if (alert) setMessage({ kind: 'error', text: alert })
    else setMessage((m) => (m?.kind === 'error' ? null : m))
  }, [alert])
  return message
}
