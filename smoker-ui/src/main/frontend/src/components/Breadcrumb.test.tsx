import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { expect, test } from 'vitest'
import { Breadcrumb } from './Breadcrumb.tsx'

const items = [{ label: 'Sessions', to: '/' }, { label: 'p2.product', to: '/sessions/p2' }, { label: 'Runs' }]

test('a nav with the label Breadcrumb', () => {
  render(
    <MemoryRouter>
      <Breadcrumb items={items} />
    </MemoryRouter>,
  )
  expect(screen.getByRole('navigation', { name: 'Breadcrumb' })).toBeInTheDocument()
})

test('the last item is the current page and no link', () => {
  render(
    <MemoryRouter>
      <Breadcrumb items={items} />
    </MemoryRouter>,
  )
  const current = screen.getByText('Runs')
  expect(current).toHaveAttribute('aria-current', 'page')
  expect(screen.queryByRole('link', { name: 'Runs' })).toBeNull()
})

test('the other items are links, and one extra link goes back to the parent', () => {
  render(
    <MemoryRouter>
      <Breadcrumb items={items} />
    </MemoryRouter>,
  )
  expect(screen.getAllByRole('link', { name: 'Sessions' })).toHaveLength(1)
  const parents = screen.getAllByRole('link', { name: 'p2.product' })
  expect(parents).toHaveLength(2)
  for (const p of parents) expect(p).toHaveAttribute('href', '/sessions/p2')
})
