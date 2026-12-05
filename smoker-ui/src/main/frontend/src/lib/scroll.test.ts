import { afterEach, expect, test, vi } from 'vitest'
import { scrollRowIntoView } from './scroll.ts'

afterEach(() => {
  vi.unstubAllGlobals()
})

const media = (matches: boolean) => vi.fn(() => ({ matches }) as MediaQueryList)

test('a wide window scrolls the row into the view of its panel', () => {
  vi.stubGlobal('matchMedia', media(false))
  const row = document.createElement('li')
  row.scrollIntoView = vi.fn()
  scrollRowIntoView(row)
  expect(row.scrollIntoView).toHaveBeenCalledWith({ block: 'nearest' })
})

// WP-16 browser pass D-11: at 480 px the page opened scrolled down to the selected row, away from the top bar
test('a narrow window does not scroll the page to the row', () => {
  vi.stubGlobal('matchMedia', media(true))
  const row = document.createElement('li')
  row.scrollIntoView = vi.fn()
  scrollRowIntoView(row)
  expect(row.scrollIntoView).not.toHaveBeenCalled()
})
