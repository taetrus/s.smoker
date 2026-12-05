import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { paths } from '../lib/paths.ts'
import { ThemeSwitch } from './ThemeSwitch.tsx'
import { Breadcrumb, type Crumb } from './Breadcrumb.tsx'

/** The brand, the breadcrumb, and (as children) the actions on the right. */
export function TopBar({ crumbs, children }: { crumbs?: Crumb[]; children?: ReactNode }) {
  return (
    <header className="topbar">
      <Link className="brand" to={paths.home}>
        s.smoker
      </Link>
      {crumbs ? <Breadcrumb items={crumbs} /> : null}
      <span className="grow" />
      {children}
      <ThemeSwitch />
    </header>
  )
}
