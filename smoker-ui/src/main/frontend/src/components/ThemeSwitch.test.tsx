import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it } from 'vitest'
import { json, mockApi } from '../test-utils.tsx'
import { ThemeSwitch } from './ThemeSwitch.tsx'

afterEach(() => document.documentElement.removeAttribute('data-theme'))

describe('ThemeSwitch', () => {
  it('shows the three options and the present one as checked', () => {
    document.documentElement.dataset.theme = 'dark'
    render(<ThemeSwitch />)
    expect(screen.getByRole('radiogroup', { name: 'Theme' })).toBeTruthy()
    expect(screen.getAllByRole('radio')).toHaveLength(3)
    expect(screen.getByRole('radio', { name: 'Dark' }).getAttribute('aria-checked')).toBe('true')
    expect(screen.getByRole('radio', { name: 'System' }).getAttribute('aria-checked')).toBe('false')
  })

  it('a click changes the theme at once', async () => {
    mockApi({ 'PUT /api/v1/settings': () => new Promise<Response>(() => {}) })
    render(<ThemeSwitch />)
    await userEvent.click(screen.getByRole('radio', { name: 'Light' }))
    expect(document.documentElement.dataset.theme).toBe('light')
    expect(screen.getByRole('radio', { name: 'Light' }).getAttribute('aria-checked')).toBe('true')
  })

  it('the arrow keys move the choice', async () => {
    mockApi({ 'PUT /api/v1/settings': () => json({ theme: 'dark' }) })
    render(<ThemeSwitch />)
    screen.getByRole('radio', { name: 'System' }).focus()
    fireEvent.keyDown(screen.getByRole('radio', { name: 'System' }), { key: 'ArrowRight' })
    await waitFor(() => expect(document.documentElement.dataset.theme).toBe('dark'))
    fireEvent.keyDown(screen.getByRole('radio', { name: 'Dark' }), { key: 'ArrowRight' })
    await waitFor(() => expect(document.documentElement.dataset.theme).toBe('light'))
    fireEvent.keyDown(screen.getByRole('radio', { name: 'Light' }), { key: 'ArrowRight' })
    await waitFor(() => expect(document.documentElement.hasAttribute('data-theme')).toBe(false))
    expect(document.activeElement).toBe(screen.getByRole('radio', { name: 'System' }))
  })

  it('a failed save keeps the theme and says so', async () => {
    mockApi({ 'PUT /api/v1/settings': () => json({ error: 'settings: write' }, 500) })
    render(<ThemeSwitch />)
    await userEvent.click(screen.getByRole('radio', { name: 'Light' }))
    expect((await screen.findByRole('alert')).textContent).toBe('The theme was not saved.')
    expect(document.documentElement.dataset.theme).toBe('light')
  })

  it('an old failed save does not show an alert after a later save', async () => {
    let failFirst: () => void = () => {}
    let calls = 0
    mockApi({
      'PUT /api/v1/settings': () =>
        ++calls === 1 ? new Promise<Response>((resolve) => (failFirst = () => resolve(json({ error: 'x' }, 500)))) : json({ theme: 'dark' }),
    })
    render(<ThemeSwitch />)
    await userEvent.click(screen.getByRole('radio', { name: 'Light' }))
    await userEvent.click(screen.getByRole('radio', { name: 'Dark' }))
    await waitFor(() => expect(calls).toBe(2))
    failFirst()
    await new Promise((r) => setTimeout(r, 20))
    expect(screen.queryByRole('alert')).toBeNull()
    expect(document.documentElement.dataset.theme).toBe('dark')
  })
})
