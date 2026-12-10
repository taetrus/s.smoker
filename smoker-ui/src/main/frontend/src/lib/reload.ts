import type { ShouldRevalidateFunctionArgs } from 'react-router'

/** The section of the top bar: the fourth part of the path (`''`, `scenarios`, `runs`, `names`, `settings`, `record`). */
export function sectionOf(pathname: string): string {
  return pathname.split('/')[3] ?? ''
}

/**
 * The load rule of a route. Its loader runs again when one of its own parameters changes, or when the user comes from another
 * section of the top bar (so a run that a terminal started shows). A change of the query (`?tab=`) loads nothing.
 * The same address (`revalidate()` after a save, an approve, an undo) keeps the default. Another move inside the section
 * (another scenario or step) loads only the routes of the new selection, except while a reload that a write asked for is due:
 * a move that starts during `revalidate()` (a delete goes to the list, and the list goes to its first scenario) takes the place
 * of that reload, and the router then gives the default `true`. Without the query check that default comes only from such a reload.
 */
export function reloadFor(own: string[]) {
  return ({ currentUrl, nextUrl, currentParams, nextParams, defaultShouldRevalidate }: ShouldRevalidateFunctionArgs): boolean => {
    if (own.some((name) => currentParams[name] !== nextParams[name])) return true
    if (sectionOf(currentUrl.pathname) !== sectionOf(nextUrl.pathname)) return true
    if (currentUrl.pathname !== nextUrl.pathname) return defaultShouldRevalidate && currentUrl.search === nextUrl.search
    if (currentUrl.search !== nextUrl.search) return false
    return defaultShouldRevalidate
  }
}
