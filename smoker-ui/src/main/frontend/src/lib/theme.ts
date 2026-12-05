import { putSettings } from '../api.ts'
import type { Theme } from '../types.ts'

/** The theme of the page: the attribute `data-theme` of the root element. No attribute, or another value: `system`. */
export function currentTheme(): Theme {
  const value = document.documentElement.dataset.theme
  return value === 'dark' || value === 'light' ? value : 'system'
}

/** Sets the attribute, or removes it for `system` (the CSS then follows the PC). */
export function applyTheme(theme: Theme): void {
  if (theme === 'system') document.documentElement.removeAttribute('data-theme')
  else document.documentElement.dataset.theme = theme
}

/** Changes the page at once, then stores the choice on the server. A failure is thrown; the page keeps the theme. */
export async function saveTheme(theme: Theme): Promise<void> {
  applyTheme(theme)
  await putSettings({ theme })
}
