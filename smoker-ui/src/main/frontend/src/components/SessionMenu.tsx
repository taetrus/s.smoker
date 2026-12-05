import { useState } from 'react'
import { getSessions } from '../api.ts'
import { paths } from '../lib/paths.ts'
import type { SessionDetail, SessionSummary } from '../types.ts'
import { Icon } from './Icon.tsx'
import { MenuButton } from './MenuButton.tsx'

/** The session name in the top bar. It opens the list of all sessions (loaded at each open) and `All sessions` (Home). */
export function SessionMenu({ session }: { session: SessionDetail }) {
  const { id, name } = session.summary
  const [sessions, setSessions] = useState<SessionSummary[] | null>(null)

  function load() {
    getSessions().then(setSessions, () => setSessions(null))
  }

  const list = sessions ?? [session.summary]
  const entries = [
    ...list.map((s) => ({ key: `s:${s.id}`, label: s.name, to: paths.session(s.id), current: s.id === id, className: 'mono' })),
    { key: 'all', label: 'All sessions', to: paths.home },
  ]
  return (
    <MenuButton
      className="btn btn--small sessmenu"
      label={
        <>
          <span className="sessmenu__name mono">{name}</span>
          <Icon name="caret" />
        </>
      }
      entries={entries}
      onOpen={load}
    />
  )
}
