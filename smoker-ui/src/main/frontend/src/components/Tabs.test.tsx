import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { expect, test, vi } from 'vitest'
import { Tabs } from './Tabs.tsx'

const items = [
  { id: 'diff', label: 'Differences · 1' },
  { id: 'log', label: 'Log hits · 2' },
  { id: 'shot', label: 'Screenshot' },
]

function Harness({ onChange }: { onChange?: (id: string) => void }) {
  const [active, setActive] = useState('diff')
  return (
    <Tabs
      label="Details of the step"
      items={items}
      active={active}
      onChange={(id) => {
        setActive(id)
        onChange?.(id)
      }}
    />
  )
}

test('tab roles with one tab stop', () => {
  render(<Harness />)
  expect(screen.getByRole('tablist', { name: 'Details of the step' })).toBeInTheDocument()
  const tabs = screen.getAllByRole('tab')
  expect(tabs).toHaveLength(3)
  expect(tabs[0]).toHaveAttribute('aria-selected', 'true')
  expect(tabs[0]).toHaveAttribute('tabindex', '0')
  expect(tabs[1]).toHaveAttribute('tabindex', '-1')
})

test('arrow keys, Home and End move the selection and the focus', async () => {
  const user = userEvent.setup()
  const onChange = vi.fn()
  render(<Harness onChange={onChange} />)
  screen.getByRole('tab', { name: /Differences/ }).focus()
  await user.keyboard('{ArrowRight}')
  expect(screen.getByRole('tab', { name: /Log hits/ })).toHaveFocus()
  expect(screen.getByRole('tab', { name: /Log hits/ })).toHaveAttribute('aria-selected', 'true')
  await user.keyboard('{End}')
  expect(screen.getByRole('tab', { name: 'Screenshot' })).toHaveFocus()
  await user.keyboard('{ArrowRight}')
  expect(screen.getByRole('tab', { name: /Differences/ })).toHaveFocus()
  await user.keyboard('{ArrowLeft}')
  expect(screen.getByRole('tab', { name: 'Screenshot' })).toHaveFocus()
  await user.keyboard('{Home}')
  expect(screen.getByRole('tab', { name: /Differences/ })).toHaveFocus()
  expect(onChange).toHaveBeenLastCalledWith('diff')
})

test('a click selects a tab', async () => {
  const user = userEvent.setup()
  render(<Harness />)
  await user.click(screen.getByRole('tab', { name: 'Screenshot' }))
  expect(screen.getByRole('tab', { name: 'Screenshot' })).toHaveAttribute('aria-selected', 'true')
})

test('only the selected tab points at its panel', () => {
  render(<Harness />)
  const [first, second] = screen.getAllByRole('tab')
  expect(first).toHaveAttribute('aria-controls', 'panel-diff')
  expect(second).not.toHaveAttribute('aria-controls')
})
