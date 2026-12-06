import { afterEach, describe, expect, it } from 'vitest'
import { json, mockApi } from '../test-utils.tsx'
import { applyTheme, currentTheme, saveTheme } from './theme.ts'

afterEach(() => document.documentElement.removeAttribute('data-theme'))

describe('theme', () => {
  it('reads system when the page has no attribute', () => {
    expect(currentTheme()).toBe('system')
  })

  it('reads the attribute of the page', () => {
    document.documentElement.dataset.theme = 'dark'
    expect(currentTheme()).toBe('dark')
    document.documentElement.dataset.theme = 'blue'
    expect(currentTheme()).toBe('system')
  })

  it('sets and removes the attribute', () => {
    applyTheme('light')
    expect(document.documentElement.getAttribute('data-theme')).toBe('light')
    applyTheme('system')
    expect(document.documentElement.hasAttribute('data-theme')).toBe(false)
  })

  it('saves the theme with a PUT', async () => {
    const fetchMock = mockApi({ 'PUT /api/v1/settings': () => json({ theme: 'dark' }) })
    await saveTheme('dark')
    expect(document.documentElement.dataset.theme).toBe('dark')
    expect(JSON.parse(String(fetchMock.mock.calls[0][1]?.body))).toEqual({ theme: 'dark' })
  })

  it('keeps the theme of the page when the save fails', async () => {
    mockApi({ 'PUT /api/v1/settings': () => json({ error: 'settings: write' }, 500) })
    await expect(saveTheme('dark')).rejects.toThrow()
    expect(document.documentElement.dataset.theme).toBe('dark')
  })
})
