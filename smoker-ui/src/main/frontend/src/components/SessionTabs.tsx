import { NavLink } from 'react-router'
import { paths } from '../lib/paths.ts'

/** The five tabs of a session. They are links, because each tab is a page. `name` labels the navigation. */
export function SessionTabs({ id, name }: { id: string; name: string }) {
  const tabs = [
    { label: 'Overview', to: paths.session(id), end: true },
    { label: 'Scenarios', to: paths.scenarios(id) },
    { label: 'Names', to: paths.names(id) },
    { label: 'Runs', to: paths.runs(id) },
    { label: 'Settings', to: paths.settings(id) },
  ]
  return (
    <nav className="sessiontabs" aria-label={name}>
      {tabs.map((tab) => (
        <NavLink key={tab.to} to={tab.to} end={tab.end}>
          {tab.label}
        </NavLink>
      ))}
    </nav>
  )
}
