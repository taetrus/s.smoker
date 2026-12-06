/** The width below which the panels stack and the window scrolls (`views.css`, `frame.css`). */
export const STACKED = '(max-width: 759px)'

/**
 * Scrolls a selected row into the view of its panel. Below 760 px the panels stack and the window scrolls: there a scroll to
 * the row would move the page away from its top bar and its first panel, so the page stays at its top (WP-16 browser pass D-11).
 */
export function scrollRowIntoView(row: Element | null | undefined) {
  if (!row || window.matchMedia?.(STACKED).matches) return
  row.scrollIntoView?.({ block: 'nearest' })
}
