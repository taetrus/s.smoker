import { Link } from 'react-router'
import { Icon } from './Icon.tsx'

export type Crumb = { label: string; to?: string }

/** The last item is the current page. Below 640 px only one link back to the parent shows. */
export function Breadcrumb({ items }: { items: Crumb[] }) {
  if (items.length === 0) return null
  const parent = items.length > 1 ? items[items.length - 2] : undefined
  return (
    <nav className="crumbs" aria-label="Breadcrumb">
      <ol>
        {items.map((item, index) => {
          const last = index === items.length - 1
          return (
            <li key={index}>
              {last || !item.to ? (
                <span aria-current={last ? 'page' : undefined}>{item.label}</span>
              ) : (
                <>
                  <Link to={item.to}>{item.label}</Link>
                  <Icon name="right" />
                </>
              )}
            </li>
          )
        })}
        {parent?.to ? (
          <li className="back">
            <Link to={parent.to}>
              <Icon name="left" />
              {parent.label}
            </Link>
          </li>
        ) : null}
      </ol>
    </nav>
  )
}
