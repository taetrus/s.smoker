import type { ReactNode } from 'react'

export type Crumb = { label: string; to?: string }

/**
 * The actions of a page that is not rebuilt yet (WP-16 transition). The top bar of the frame (`AppBar`) has the wordmark,
 * the navigation and the theme switch, so this bar shows only its children. `crumbs` has no effect.
 */
export function TopBar({ children }: { crumbs?: Crumb[]; children?: ReactNode }) {
  return children ? <div className="pagebar">{children}</div> : null
}
