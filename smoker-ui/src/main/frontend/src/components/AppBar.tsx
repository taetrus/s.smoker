import { Link, useLocation, useRouteLoaderData } from 'react-router'
import { paths } from '../lib/paths.ts'
import { sectionOf } from '../lib/reload.ts'
import { SESSION_ROUTE } from '../pages/SessionLayout.tsx'
import type { SessionDetail } from '../types.ts'
import { ApplicationLine } from './ApplicationLine.tsx'
import { MenuButton } from './MenuButton.tsx'
import { RunControl } from './RunControl.tsx'
import { SessionMenu } from './SessionMenu.tsx'
import { ThemeSwitch } from './ThemeSwitch.tsx'

/** The section that marks each link of the navigation. The record page belongs to `Scenarios`. */
const links = (id: string) => [
  { label: 'Workplace', to: paths.session(id), sections: [''] },
  { label: 'Scenarios', to: paths.scenarios(id), sections: ['scenarios', 'record'] },
  { label: 'Runs', to: paths.runs(id), sections: ['runs'] },
  { label: 'Names', to: paths.names(id), sections: ['names'] },
  { label: 'Settings', to: paths.settings(id), sections: ['settings'] },
]

/**
 * The top bar of every page: the wordmark, in a session the navigation, the session menu, the theme switch and the place of
 * the run control (`RunControl`). Below 760 px the navigation is the menu button `Menu`.
 */
export function AppBar() {
  const session = useRouteLoaderData(SESSION_ROUTE) as SessionDetail | undefined
  const section = sectionOf(useLocation().pathname)
  const nav = session ? links(session.summary.id).map((l) => ({ ...l, current: l.sections.includes(section) })) : []
  return (
    <header className="appbar">
      <Link className="appbar__brand" to={paths.home}>
        s.smoker
      </Link>
      {session ? (
        <>
          <nav className="seg appbar__nav" aria-label="Session">
            {nav.map((l) => (
              <Link key={l.label} to={l.to} aria-current={l.current ? 'page' : undefined}>
                {l.label}
              </Link>
            ))}
          </nav>
          <div className="appbar__menu">
            <MenuButton className="btn btn--small" label="Menu" entries={nav.map((l) => ({ key: l.label, label: l.label, to: l.to, current: l.current }))} />
          </div>
        </>
      ) : null}
      <span className="appbar__space" />
      {session ? <SessionMenu session={session} /> : null}
      <ThemeSwitch />
      {session ? (
        <div id="runcontrol">
          <RunControl session={session} />
        </div>
      ) : null}
      {session ? <ApplicationLine id={session.summary.id} session={session} /> : null}
    </header>
  )
}
