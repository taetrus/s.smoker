import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { detail, json, mockApi, summary } from '../test-utils.tsx'
import { SessionMenu } from './SessionMenu.tsx'

afterEach(() => vi.unstubAllGlobals())

function show() {
  const fetchMock = mockApi({
    '/api/v1/sessions': () => json([summary(), summary({ id: 't', name: 'spike.master' })]),
  })
  const router = createMemoryRouter(
    [{ path: '*', element: <><SessionMenu session={detail()} /><p>outside</p><main id="main" tabIndex={-1}><p>in main</p><input aria-label="Field" /></main></> }],
    { initialEntries: ['/sessions/s'] },
  )
  render(<RouterProvider router={router} />)
  return fetchMock
}

describe('SessionMenu', () => {
  it('opens with the sessions and All sessions', async () => {
    const fetchMock = show()
    const button = screen.getByRole('button', { name: 'p2.product' })
    expect(button).toHaveAttribute('aria-haspopup', 'menu')
    expect(button).toHaveAttribute('aria-expanded', 'false')
    expect(fetchMock).not.toHaveBeenCalled()
    await userEvent.click(button)
    expect(button).toHaveAttribute('aria-expanded', 'true')
    const menu = screen.getByRole('menu')
    expect(await within(menu).findByRole('menuitem', { name: 'spike.master' })).toHaveAttribute('href', '/sessions/t')
    expect(within(menu).getAllByRole('menuitem').map((m) => m.textContent)).toEqual(['p2.product', 'spike.master', 'All sessions'])
    expect(within(menu).getByRole('menuitem', { name: 'All sessions' })).toHaveAttribute('href', '/')
    expect(fetchMock.mock.calls.map((c) => c[0])).toEqual(['/api/v1/sessions'])
  })

  it('Escape closes it and gives the focus back', async () => {
    show()
    const button = screen.getByRole('button', { name: 'p2.product' })
    await userEvent.click(button)
    await screen.findByRole('menuitem', { name: 'spike.master' })
    await userEvent.keyboard('{ArrowDown}')
    expect(document.activeElement).toHaveTextContent('spike.master')
    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('menu')).toBeNull()
    expect(button).toHaveAttribute('aria-expanded', 'false')
    expect(document.activeElement).toBe(button)
  })

  it('a click outside closes it and gives the focus back', async () => {
    show()
    const button = screen.getByRole('button', { name: 'p2.product' })
    await userEvent.click(button)
    await userEvent.click(screen.getByText('outside'))
    expect(screen.queryByRole('menu')).toBeNull()
    await waitFor(() => expect(document.activeElement).toBe(button))
  })

  it('a click on the content of main gives the focus back to the button', async () => {
    show()
    const button = screen.getByRole('button', { name: 'p2.product' })
    await userEvent.click(button)
    await userEvent.click(screen.getByText('in main'))
    expect(screen.queryByRole('menu')).toBeNull()
    await waitFor(() => expect(document.activeElement).toBe(button))
  })

  it('a click on another control keeps its focus', async () => {
    show()
    await userEvent.click(screen.getByRole('button', { name: 'p2.product' }))
    await userEvent.click(screen.getByRole('textbox', { name: 'Field' }))
    expect(screen.queryByRole('menu')).toBeNull()
    await new Promise((r) => setTimeout(r, 10))
    expect(document.activeElement).toBe(screen.getByRole('textbox', { name: 'Field' }))
  })
})
