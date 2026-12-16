import { useRef, useState } from 'react'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { Ask } from './Ask.tsx'

function setup(extra: Partial<Parameters<typeof Ask>[0]> = {}) {
  const onConfirm = vi.fn()
  const onCancel = vi.fn()
  render(
    <Ask question="Take it?" confirm="Take" cancel="Leave" onConfirm={onConfirm} onCancel={onCancel} {...extra}>
      <span>Extra line</span>
    </Ask>,
  )
  return { onConfirm, onCancel }
}

test('theGroupIsNamedByTheQuestionAndHasTwoButtons', () => {
  setup()
  const group = screen.getByRole('group', { name: 'Take it?' })
  expect(group).toHaveTextContent('Take it?')
  expect(group).toHaveTextContent('Extra line')
  expect(screen.getByRole('button', { name: 'Take' })).toBeEnabled()
  expect(screen.getByRole('button', { name: 'Leave' })).toBeEnabled()
  expect(screen.getByRole('button', { name: 'Take' })).toHaveClass('btn--primary')
})

test('confirmPrimaryFalseGivesTheConfirmTheDefaultStyle', () => {
  setup({ confirmPrimary: false })
  expect(screen.getByRole('button', { name: 'Take' })).not.toHaveClass('btn--primary')
  expect(screen.getByRole('button', { name: 'Take' })).toHaveClass('btn--plain')
})

test('theFocusIsOnTheCancelButtonAndEscapeCancels', async () => {
  const { onCancel } = setup()
  expect(screen.getByRole('button', { name: 'Leave' })).toHaveFocus()
  await userEvent.keyboard('{Escape}')
  expect(onCancel).toHaveBeenCalledTimes(1)
})

test('theButtonsCallBack', async () => {
  const { onConfirm, onCancel } = setup()
  await userEvent.click(screen.getByRole('button', { name: 'Take' }))
  await userEvent.click(screen.getByRole('button', { name: 'Leave' }))
  expect(onConfirm).toHaveBeenCalledTimes(1)
  expect(onCancel).toHaveBeenCalledTimes(1)
})

test('busyDisablesBothButtonsAndAnErrorShowsBelow', () => {
  setup({ busy: true, error: 'It did not work.' })
  expect(screen.getByRole('button', { name: 'Take' })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Leave' })).toBeDisabled()
  expect(screen.getByRole('alert')).toHaveTextContent('It did not work.')
})

test('afterAFailedRequestTheFocusGoesBackToTheCancelButton', async () => {
  const props = { question: 'Take it?', confirm: 'Take', cancel: 'Leave', onConfirm: vi.fn(), onCancel: vi.fn() }
  const { rerender } = render(<Ask {...props} />)
  await userEvent.click(screen.getByRole('button', { name: 'Take' }))
  rerender(<Ask {...props} busy />)
  rerender(<Ask {...props} busy={false} error="It did not work." />)
  expect(screen.getByRole('button', { name: 'Leave' })).toHaveFocus()
})

// F-55: a cancel removed the question and the focus went to the body: a keyboard user had to start again at the top.
function Opener({ confirmCloses = true }: { confirmCloses?: boolean }) {
  const [open, setOpen] = useState(false)
  const opener = useRef<HTMLButtonElement>(null)
  return open ? (
    <Ask question="Take it?" confirm="Take" cancel="Leave" opener={opener} onConfirm={() => setOpen(!confirmCloses)} onCancel={() => setOpen(false)} />
  ) : (
    <button type="button" ref={opener} onClick={() => setOpen(true)}>
      Open
    </button>
  )
}

test('aCancelGivesTheFocusBackToTheOpener', async () => {
  render(<Opener />)
  await userEvent.click(screen.getByRole('button', { name: 'Open' }))
  await userEvent.click(screen.getByRole('button', { name: 'Leave' }))
  expect(screen.getByRole('button', { name: 'Open' })).toHaveFocus()
})

test('escapeGivesTheFocusBackToTheOpener', async () => {
  render(<Opener />)
  await userEvent.click(screen.getByRole('button', { name: 'Open' }))
  await userEvent.keyboard('{Escape}')
  expect(screen.getByRole('button', { name: 'Open' })).toHaveFocus()
})

test('aConfirmDoesNotMoveTheFocusToTheOpener', async () => {
  render(<Opener />)
  await userEvent.click(screen.getByRole('button', { name: 'Open' }))
  await userEvent.click(screen.getByRole('button', { name: 'Take' }))
  expect(screen.getByRole('button', { name: 'Open' })).not.toHaveFocus()
})

test('withoutAnOpenerTheFocusGoesBackToTheElementThatHadIt', async () => {
  function Leave() {
    const [open, setOpen] = useState(false)
    return (
      <>
        <button type="button" onClick={() => setOpen(true)}>
          Go away
        </button>
        {open ? <Ask question="Drop it?" confirm="Drop" cancel="Keep" onConfirm={() => undefined} onCancel={() => setOpen(false)} /> : null}
      </>
    )
  }
  render(<Leave />)
  await userEvent.click(screen.getByRole('button', { name: 'Go away' }))
  expect(screen.getByRole('button', { name: 'Keep' })).toHaveFocus()
  await userEvent.keyboard('{Escape}')
  expect(screen.getByRole('button', { name: 'Go away' })).toHaveFocus()
})
