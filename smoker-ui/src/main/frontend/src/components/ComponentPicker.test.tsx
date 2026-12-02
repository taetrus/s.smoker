import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { expect, test, vi } from 'vitest'
import type { ComponentEntry, Components } from '../types.ts'
import { ComponentPicker } from './ComponentPicker.tsx'

function list(entries: ComponentEntry[], extra: Partial<Components> = {}): Components {
  return { source: 'golden', step: 's004', position: 'before', windows: ['Demo'], unnamed: 0, components: entries, ...extra }
}
const entry = (name: string, type = 'JLabel', extra: Partial<ComponentEntry> = {}): ComponentEntry => ({ name, type, window: 'Demo', ...extra })

function Harness({ components, initial = '', spy }: { components: Components | null; initial?: string; spy?: (name: string) => void }) {
  const [value, setValue] = useState(initial)
  return (
    <>
      <ComponentPicker
        id="c"
        value={value}
        components={components}
        onChange={(name) => {
          spy?.(name)
          setValue(name)
        }}
      />
      <output data-testid="value">{value}</output>
    </>
  )
}

const three = list([entry('demo.name', 'JTextField', { text: 'ACME' }), entry('demo.greet', 'JButton', { text: 'Greet' }), entry('demo.table', 'JTable')])

test('typingFiltersByNameTypeAndText', async () => {
  render(<Harness components={three} />)
  const box = screen.getByRole('combobox')
  await userEvent.type(box, 'butt')
  expect(screen.getAllByRole('option')).toHaveLength(1)
  expect(screen.getByRole('option', { name: /demo\.greet/ })).toBeInTheDocument()
  await userEvent.clear(box)
  await userEvent.type(box, 'acme')
  expect(screen.getAllByRole('option').map((o) => o.textContent)).toEqual([expect.stringContaining('demo.name')])
  await userEvent.clear(box)
  await userEvent.type(box, 'DEMO.TA')
  expect(screen.getByRole('option', { name: /demo\.table/ })).toBeInTheDocument()
  expect(screen.getAllByRole('option')).toHaveLength(1)
})

test('arrowDownAndEnterSelect', async () => {
  const spy = vi.fn()
  render(<Harness components={three} spy={spy} />)
  const box = screen.getByRole('combobox')
  expect(box).toHaveAttribute('aria-expanded', 'false')
  await userEvent.tab()
  expect(box).toHaveFocus()
  await userEvent.keyboard('{ArrowDown}')
  expect(box).toHaveAttribute('aria-expanded', 'true')
  const listbox = screen.getByRole('listbox')
  expect(box).toHaveAttribute('aria-controls', listbox.id)
  await userEvent.keyboard('{ArrowDown}')
  const active = screen.getAllByRole('option')[1]
  expect(box).toHaveAttribute('aria-activedescendant', active.id)
  expect(active).toHaveAttribute('aria-selected', 'true')
  await userEvent.keyboard('{Enter}')
  expect(spy).toHaveBeenLastCalledWith('demo.greet')
  expect(screen.getByTestId('value')).toHaveTextContent('demo.greet')
  expect(box).toHaveAttribute('aria-expanded', 'false')
})

test('escapeClosesTheList', async () => {
  render(<Harness components={three} />)
  await userEvent.tab()
  await userEvent.keyboard('{ArrowDown}')
  expect(screen.getByRole('listbox')).toBeInTheDocument()
  await userEvent.keyboard('{Escape}')
  expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
  expect(screen.getByRole('combobox')).toHaveFocus()
})

test('aClickOnAnOptionSelectsIt', async () => {
  render(<Harness components={three} />)
  await userEvent.click(screen.getByRole('combobox'))
  await userEvent.click(screen.getByRole('option', { name: /demo\.table/ }))
  expect(screen.getByTestId('value')).toHaveTextContent('demo.table')
})

test('aTypedNameThatIsNotInTheListIsAccepted', async () => {
  const spy = vi.fn()
  render(<Harness components={three} spy={spy} />)
  await userEvent.type(screen.getByRole('combobox'), 'other.new')
  expect(screen.queryAllByRole('option')).toHaveLength(0)
  await userEvent.keyboard('{Enter}')
  await userEvent.tab()
  expect(spy).toHaveBeenLastCalledWith('other.new')
  expect(screen.getByRole('combobox')).toHaveValue('other.new')
})

test('theLineBelowTheListHasTheCounts', async () => {
  const many = list(
    [entry('orders.cust'), entry('orders.custNo'), entry('orders.customer'), ...Array.from({ length: 38 }, (_, i) => entry(`x.item${i}`))],
    { unnamed: 12 },
  )
  render(<Harness components={many} />)
  await userEvent.type(screen.getByRole('combobox'), 'cust')
  expect(screen.getByText('3 of 41 · 12 components have no usable name and do not show')).toBeInTheDocument()
})

test('theLineBelowTheListLeavesOutAZeroCount', async () => {
  render(<Harness components={three} />)
  await userEvent.click(screen.getByRole('combobox'))
  expect(screen.getByText('3 of 3')).toBeInTheDocument()
})

test('aNameThatIsNotUniqueHasItsMark', async () => {
  render(<Harness components={list([entry('demo.dup', 'JButton', { notUnique: true }), entry('demo.one')])} />)
  await userEvent.click(screen.getByRole('combobox'))
  const marked = screen.getByRole('option', { name: /demo\.dup/ })
  expect(marked).toHaveTextContent('not unique: the replay takes the first one')
  expect(screen.getByRole('option', { name: /demo\.one/ })).not.toHaveTextContent('not unique')
})

test('anEmptyListSaysWhy', () => {
  render(<Harness components={list([], { source: 'none' })} />)
  expect(screen.getByText('No snapshot of this scenario exists. Type the name of the component.')).toBeInTheDocument()
})

test('positionAfterShowsTheNote', () => {
  render(<Harness components={list([entry('a.b')], { step: 's001', position: 'after' })} />)
  expect(screen.getByText('components after s001: no snapshot of the application start exists')).toBeInTheDocument()
})

test('theHeaderNamesTheSource', () => {
  const { unmount } = render(<Harness components={three} />)
  expect(screen.getByText('components before this step, from the golden of s004')).toBeInTheDocument()
  unmount()
  render(<Harness components={list([entry('a.b')], { source: 'run', step: 's002' })} />)
  expect(screen.getByText('components before this step, from the last run')).toBeInTheDocument()
})

test('whileLoadingGreyLinesShowAndTheFieldWorks', async () => {
  render(<ComponentPicker id="c" value="" components={null} loading onChange={() => {}} />)
  expect(screen.getByRole('status', { name: 'Loading components' })).toBeInTheDocument()
  expect(screen.getByRole('combobox')).toBeEnabled()
})

test('aListThatDidNotLoadSaysSo', () => {
  render(<ComponentPicker id="c" value="" components={null} onChange={() => {}} />)
  expect(screen.getByText('The list of components did not load. Type the name of the component.')).toBeInTheDocument()
})

test('escapeIsNotSwallowedWhenTheListShowsNoOption', async () => {
  const outer = vi.fn()
  render(
    <div onKeyDown={(e) => e.key === 'Escape' && outer()}>
      <Harness components={three} />
    </div>,
  )
  const box = screen.getByRole('combobox')
  await userEvent.type(box, 'zzz')
  await userEvent.keyboard('{Escape}')
  expect(outer).toHaveBeenCalledTimes(1)
  await userEvent.click(box)
  await userEvent.clear(box)
  await userEvent.click(box)
  expect(screen.getByRole('listbox')).toBeInTheDocument()
  await userEvent.keyboard('{Escape}')
  expect(outer).toHaveBeenCalledTimes(1)
})
