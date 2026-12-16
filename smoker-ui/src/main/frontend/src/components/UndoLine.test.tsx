import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import type { UndoInfo } from '../types.ts'
import { UndoLine } from './UndoLine.tsx'

const at = () => {
  const d = new Date()
  d.setHours(7, 12, 0, 0)
  return d.getTime()
}
const info = (extra: Partial<UndoInfo> = {}): UndoInfo => ({ what: 'approve', text: 'approved s003', at: at(), can: true, ...extra })

test('theLineShowsTheTextAndTheTime', () => {
  render(<UndoLine undo={info()} onUndo={vi.fn()} />)
  expect(screen.getByText('Last change in the UI: approved s003 · today 07:12')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Undo' })).toBeEnabled()
})

test('undoAsksAndSendsTheRequest', async () => {
  const onUndo = vi.fn().mockResolvedValue(undefined)
  render(<UndoLine undo={info()} onUndo={onUndo} />)
  await userEvent.click(screen.getByRole('button', { name: 'Undo' }))
  expect(screen.getByRole('group', { name: 'Take back "approved s003"?' })).toBeInTheDocument()
  expect(onUndo).not.toHaveBeenCalled()
  await userEvent.click(screen.getByRole('button', { name: 'Take back' }))
  expect(onUndo).toHaveBeenCalledTimes(1)
})

test('cancelClosesTheQuestionAndAnErrorStaysInIt', async () => {
  const onUndo = vi.fn().mockRejectedValue(new Error('undo: orders.json changed after this change'))
  render(<UndoLine undo={info()} onUndo={onUndo} />)
  await userEvent.click(screen.getByRole('button', { name: 'Undo' }))
  await userEvent.click(screen.getByRole('button', { name: 'Take back' }))
  // the text shows without the server prefix `undo:` (spec section 13, final review M-6)
  expect((await screen.findByRole('alert')).textContent).toBe('orders.json changed after this change')
  expect(screen.getByRole('button', { name: 'Cancel' })).toHaveFocus()
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.getByRole('button', { name: 'Undo' })).toBeInTheDocument()
})

test('aChangeThatCannotBeTakenBackShowsTheReason', () => {
  render(<UndoLine undo={info({ can: false, reason: 'undo: orders.json changed after this change' })} onUndo={vi.fn()} />)
  expect(screen.getByText('orders.json changed after this change')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Undo' })).toBeNull()
})

// F-55: a cancel gives the focus back to `Undo`.
test('cancelGivesTheFocusBackToUndo', async () => {
  render(<UndoLine undo={info()} onUndo={vi.fn()} />)
  await userEvent.click(screen.getByRole('button', { name: 'Undo' }))
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.getByRole('button', { name: 'Undo' })).toHaveFocus()
})
