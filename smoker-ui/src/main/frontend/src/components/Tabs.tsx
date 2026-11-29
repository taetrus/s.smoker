import { type KeyboardEvent, type ReactNode, useRef } from 'react'

export type TabItem = { id: string; label: string }

/** The tab id and the panel id for an item id, so a `TabPanel` and the tab point at each other. */
export const tabId = (id: string) => `tab-${id}`
export const panelId = (id: string) => `panel-${id}`

/** A row of tabs of one page. One tab stop; arrow keys, Home and End move the selection. */
export function Tabs({
  items,
  active,
  onChange,
  label,
}: {
  items: TabItem[]
  active: string
  onChange: (id: string) => void
  label?: string
}) {
  const buttons = useRef<(HTMLButtonElement | null)[]>([])

  function select(index: number) {
    const target = (index + items.length) % items.length
    onChange(items[target].id)
    buttons.current[target]?.focus()
  }

  function onKeyDown(event: KeyboardEvent, index: number) {
    const moves: Record<string, number> = {
      ArrowRight: index + 1,
      ArrowLeft: index - 1,
      Home: 0,
      End: items.length - 1,
    }
    if (!(event.key in moves)) return
    event.preventDefault()
    select(moves[event.key])
  }

  return (
    <div className="tabs" role="tablist" aria-label={label}>
      {items.map((item, index) => (
        <button
          key={item.id}
          ref={(node) => {
            buttons.current[index] = node
          }}
          type="button"
          role="tab"
          id={tabId(item.id)}
          aria-selected={item.id === active}
          aria-controls={item.id === active ? panelId(item.id) : undefined}
          tabIndex={item.id === active ? 0 : -1}
          onClick={() => onChange(item.id)}
          onKeyDown={(event) => onKeyDown(event, index)}
        >
          {item.label}
        </button>
      ))}
    </div>
  )
}

/** The panel of the selected tab. Render it for the active tab only: the active tab points at it with aria-controls. */
export function TabPanel({ id, children }: { id: string; children: ReactNode }) {
  return (
    <div role="tabpanel" id={panelId(id)} aria-labelledby={tabId(id)}>
      {children}
    </div>
  )
}
