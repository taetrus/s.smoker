import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { RecordWaitForm } from './RecordWaitForm.tsx'

const locator = { name: 'orders.state' }
const picked = (values: Record<string, string>) => ({ locator, text: '#orders.state  JLabel', values })

function setup(values: Record<string, string>, extra: Partial<Parameters<typeof RecordWaitForm>[0]> = {}) {
  const onAdd = vi.fn()
  const onCancel = vi.fn()
  render(<RecordWaitForm picked={picked(values)} busy={false} problem={null} onAdd={onAdd} onCancel={onCancel} {...extra} />)
  return { onAdd, onCancel }
}

test('matchesHasTheLiteralRegexOfThePresentValue', () => {
  setup({ text: 'a.b (1)' })
  expect(screen.getByRole('textbox', { name: 'Matches' })).toHaveValue('a\\.b \\(1\\)')
  expect(screen.getByText('Present value')).toBeInTheDocument()
  expect(screen.getByText('a.b (1)')).toBeInTheDocument()
  expect(screen.getByText('#orders.state JLabel', { normalizer: (t) => t.replace(/\s+/g, ' ') })).toBeInTheDocument()
})

// M-14: as the toolbar dialog, a new attribute sets Matches to the regex of its value, also after the user typed
test('anotherAttributeSetsMatchesAgainAlsoAfterTyping', async () => {
  const user = userEvent.setup()
  setup({ text: 'Open', enabled: 'true', rowCount: '3' })
  const matches = screen.getByRole('textbox', { name: 'Matches' })
  await user.selectOptions(screen.getByRole('combobox', { name: 'Attribute' }), 'enabled')
  expect(matches).toHaveValue('true')
  await user.type(matches, 'x')
  expect(matches).toHaveValue('truex')
  await user.selectOptions(screen.getByRole('combobox', { name: 'Attribute' }), 'rowCount')
  expect(matches).toHaveValue('3')
})

test('onlyTheAttributesOfTheComponentShow', () => {
  setup({ enabled: 'true', text: 'Open', rowCount: '3' })
  const options = screen.getAllByRole('option').map((o) => o.textContent)
  expect(options).toEqual(['text', 'enabled', 'rowCount'])
  expect(screen.getByRole('combobox', { name: 'Attribute' })).toHaveValue('text')
})

test('addStepSendsTheFourFields', async () => {
  const user = userEvent.setup()
  const { onAdd } = setup({ text: 'Open' })
  await user.clear(screen.getByRole('textbox', { name: 'Matches' }))
  await user.type(screen.getByRole('textbox', { name: 'Matches' }), 'Op.*')
  await user.type(screen.getByRole('textbox', { name: 'Time limit (ms)' }), '4000')
  await user.click(screen.getByRole('button', { name: 'Add step' }))
  expect(onAdd).toHaveBeenCalledWith({ locator, attribute: 'text', matches: 'Op.*', timeoutMs: 4000 })
})

test('anEmptyTimeLimitIsNotSent', async () => {
  const user = userEvent.setup()
  const { onAdd } = setup({ text: 'Open' })
  await user.click(screen.getByRole('button', { name: 'Add step' }))
  expect(onAdd).toHaveBeenCalledTimes(1)
  expect(onAdd.mock.calls[0][0]).toEqual({ locator, attribute: 'text', matches: 'Open' })
  expect('timeoutMs' in onAdd.mock.calls[0][0]).toBe(false)
})

test('aTimeLimitThatIsNoNumberSendsNothing', async () => {
  const user = userEvent.setup()
  const { onAdd } = setup({ text: 'Open' })
  await user.type(screen.getByRole('textbox', { name: 'Time limit (ms)' }), '4s')
  await user.click(screen.getByRole('button', { name: 'Add step' }))
  expect(onAdd).not.toHaveBeenCalled()
  expect(screen.getByRole('textbox', { name: 'Time limit (ms)' })).toHaveAttribute('aria-invalid', 'true')
  expect(screen.getByRole('textbox', { name: 'Time limit (ms)' })).toHaveFocus()
})

test('aProblemWithFieldMatchesShowsThereAndTakesTheFocus', () => {
  const { rerender } = render(<RecordWaitForm picked={picked({ text: 'Open' })} busy={false} problem={null} onAdd={() => {}} onCancel={() => {}} />)
  rerender(<RecordWaitForm picked={picked({ text: 'Open' })} busy={false} problem={{ message: 'matches: bad regex', field: 'matches' }} onAdd={() => {}} onCancel={() => {}} />)
  const matches = screen.getByRole('textbox', { name: 'Matches' })
  expect(matches).toHaveAttribute('aria-invalid', 'true')
  expect(matches).toHaveFocus()
  expect(screen.getByText('matches: bad regex')).toBeInTheDocument()
})

test('aProblemWithoutFieldShowsAsAlert', () => {
  setup({ text: 'Open' }, { problem: { message: 'The application did not answer.' } })
  expect(screen.getByRole('alert')).toHaveTextContent('The application did not answer.')
})

test('busyDisablesAddStepAndCancelSends', async () => {
  const user = userEvent.setup()
  const { onCancel } = setup({ text: 'Open' }, { busy: true })
  expect(screen.getByRole('button', { name: 'Add step' })).toBeDisabled()
  await user.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(onCancel).toHaveBeenCalled()
})

test('theFormOpensWithTheFocusOnTheAttribute', () => {
  setup({ text: 'Open' })
  expect(screen.getByRole('combobox', { name: 'Attribute' })).toHaveFocus()
})

test('aSecondBadTimeLimitTakesTheFocusAgain', async () => {
  const user = userEvent.setup()
  setup({ text: 'Open' })
  const limit = screen.getByRole('textbox', { name: 'Time limit (ms)' })
  await user.type(limit, '4s')
  await user.click(screen.getByRole('button', { name: 'Add step' }))
  expect(limit).toHaveFocus()
  await user.click(screen.getByRole('textbox', { name: 'Matches' }))
  await user.click(screen.getByRole('button', { name: 'Add step' }))
  expect(limit).toHaveFocus()
})

// I-1 follow-up: a value that the agent shortened gives a default that matches the full value (prefix, then any text)
test('aShortenedValueGivesThePrefixThenAnyText', async () => {
  const user = userEvent.setup()
  render(
    <RecordWaitForm
      picked={{ locator, text: '#log.area', values: { text: 'a.b (1)\u2026', enabled: 'true' }, cut: ['text'] }}
      busy={false}
      problem={null}
      onAdd={vi.fn()}
      onCancel={vi.fn()}
    />,
  )
  const matches = screen.getByRole('textbox', { name: 'Matches' })
  expect(matches).toHaveValue('a\\.b \\(1\\)[\\s\\S]*')
  expect(new RegExp(`^(?:${(matches as HTMLInputElement).value})$`).test('a.b (1) and\nmore lines')).toBe(true)
  await user.selectOptions(screen.getByRole('combobox', { name: 'Attribute' }), 'enabled')
  expect(matches).toHaveValue('true')
})
