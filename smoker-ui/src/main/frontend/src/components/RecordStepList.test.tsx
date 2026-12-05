import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { expect, test, vi } from 'vitest'
import { recStep } from '../test-utils.tsx'
import type { RecStep } from '../types.ts'
import { RecordStepList } from './RecordStepList.tsx'

function Harness({ steps, first = null, onSelect }: { steps: RecStep[]; first?: string | null; onSelect?: (id: string) => void }) {
  const [selected, setSelected] = useState<string | null>(first)
  return (
    <RecordStepList
      steps={steps}
      selected={selected}
      onSelect={(id) => {
        setSelected(id)
        onSelect?.(id)
      }}
    />
  )
}

test('eachGoldenMarkHasItsText', () => {
  render(
    <Harness
      steps={[
        recStep('s001', { golden: 'ok' }),
        recStep('s002', { golden: 'pending' }),
        recStep('s003', { golden: 'beforeWait' }),
        recStep('s004', { golden: 'none' }),
      ]}
    />,
  )
  const options = screen.getAllByRole('option')
  expect(options).toHaveLength(4)
  expect(options[0]).not.toHaveTextContent(/snapshot|golden/)
  expect(options[1]).toHaveTextContent('snapshot pending…')
  expect(options[2]).toHaveTextContent('no snapshot: WAIT_FOR follows')
  expect(options[3]).toHaveTextContent('no golden: run and approve')
  expect(options[0]).toHaveTextContent('s001')
  expect(options[0]).toHaveTextContent('CLICK #s001')
})

test('aGroupShowsAsAHeader', () => {
  render(<Harness steps={[recStep('s001'), recStep('s002', { group: 'Order' }), recStep('s003')]} />)
  const group = screen.getByRole('group', { name: 'Order' })
  expect(within(group).getAllByRole('option').map((o) => o.id.endsWith('s002') || o.id.endsWith('s003'))).toEqual([true, true])
  expect(within(group).getByText('Order')).toHaveClass('grp')
  // the step before the first group is in no named group
  expect(screen.getAllByRole('option')).toHaveLength(3)
})

test('arrowKeysMoveTheSelection', async () => {
  const user = userEvent.setup()
  const onSelect = vi.fn()
  render(<Harness steps={[recStep('s001'), recStep('s002', { group: 'Order' }), recStep('s003')]} first="s001" onSelect={onSelect} />)
  const list = screen.getByRole('listbox', { name: 'Steps' })
  // one tab stop: the options are not in the tab order
  expect(list).toHaveAttribute('tabindex', '0')
  for (const option of screen.getAllByRole('option')) expect(option).not.toHaveAttribute('tabindex')
  await user.tab()
  expect(list).toHaveFocus()
  expect(list.getAttribute('aria-activedescendant')).toBe(screen.getAllByRole('option')[0].id)
  await user.keyboard('{ArrowDown}')
  expect(onSelect).toHaveBeenLastCalledWith('s002')
  expect(screen.getAllByRole('option')[1]).toHaveAttribute('aria-selected', 'true')
  await user.keyboard('{End}')
  expect(onSelect).toHaveBeenLastCalledWith('s003')
  await user.keyboard('{ArrowDown}')
  expect(onSelect).toHaveBeenCalledTimes(2)
  await user.keyboard('{Home}')
  expect(onSelect).toHaveBeenLastCalledWith('s001')
  await user.keyboard('{ArrowUp}')
  expect(onSelect).toHaveBeenCalledTimes(3)
  await user.keyboard('{Home}')
  await user.click(screen.getAllByRole('option')[2])
  expect(onSelect).toHaveBeenLastCalledWith('s003')
})

// WP-16 finish review item 5: the action of an unnamed step is data, so it is in mono; a name stays in the text font
test('anUnnamedStepShowsItsActionInMono', () => {
  render(<Harness steps={[recStep('s001'), recStep('s002', { name: 'greet' })]} />)
  const [unnamed, named] = screen.getAllByRole('option')
  expect(within(unnamed).getByText('CLICK #s001')).toHaveClass('mono')
  expect(within(named).getByText('greet')).not.toHaveClass('mono')
  expect(within(named).getByText('CLICK #s002')).toHaveClass('mono')
})
