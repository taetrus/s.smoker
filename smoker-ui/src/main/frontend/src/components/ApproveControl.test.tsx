import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { render } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { json, mockApi } from '../test-utils.tsx'
import type { ReactNode } from 'react'
import type { ApproveState } from '../types.ts'
import { ApproveControl } from './ApproveControl.tsx'

afterEach(() => vi.unstubAllGlobals())

const url = '/api/v1/sessions/s/runs/r1/scenarios/orders/approve'
const result = { approved: ['s003'], changed: [{ step: 's003', components: 2 }], warnings: [] }

function setup(state: ApproveState, answer: () => Response | Promise<Response> = () => json(result), undo?: ReactNode) {
  const fetchMock = mockApi({ [`POST ${url}`]: answer })
  const onApproved = vi.fn()
  render(
    <ApproveControl
      state={state}
      stepIds={['s003']}
      sessionId="s"
      runId="r1"
      scenarioKey="orders"
      label="Approve this step"
      question="Make this state the golden of s003?"
      done="Approved. Run the session again to see the new status."
      onApproved={onApproved}
      undo={undo}
    />,
  )
  return { fetchMock, onApproved }
}

const posts = (m: ReturnType<typeof mockApi>) => m.mock.calls.filter((c) => c[1]?.method === 'POST')

test('theButtonShowsForTheStateOpen', () => {
  setup({ state: 'open', steps: ['s003'] })
  expect(screen.getByRole('button', { name: 'Approve this step' })).toBeEnabled()
  // the second text says what the approve writes and that it can be taken back (spec section 5.5)
  expect(screen.getByRole('button', { name: 'Approve this step' })).toHaveAccessibleDescription('Writes the golden file. You can take it back.')
  expect(screen.getByRole('button', { name: 'Approve this step' })).not.toHaveClass('btn--primary')
})

test('primaryGivesTheButtonThePrimaryStyle', () => {
  render(
    <ApproveControl
      state={{ state: 'open', steps: ['s003'] }}
      stepIds={['s003']}
      sessionId="s"
      runId="r1"
      scenarioKey="orders"
      label="Approve this step"
      question="Make this state the golden of s003?"
      done="Approved."
      onApproved={() => {}}
      primary
    />,
  )
  expect(screen.getByRole('button', { name: 'Approve this step' })).toHaveClass('btn--primary')
})

test('theConfirmOfTheQuestionHasThePrimaryStyleOnlyWithPrimary', async () => {
  setup({ state: 'open', steps: ['s003'] })
  await userEvent.click(screen.getByRole('button', { name: 'Approve this step' }))
  expect(screen.getByRole('button', { name: 'Approve' })).not.toHaveClass('btn--primary')
})

test('theSecondTextGoesWithTheButton', () => {
  setup({ state: 'done', steps: [] })
  expect(screen.queryByText('Writes the golden file. You can take it back.')).not.toBeInTheDocument()
})

test('aClickAsksInPlaceAndApproveSendsTheRequest', async () => {
  const { fetchMock, onApproved } = setup({ state: 'open', steps: ['s003'] })
  await userEvent.click(screen.getByRole('button', { name: 'Approve this step' }))
  expect(screen.getByRole('group', { name: 'Make this state the golden of s003?' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Approve this step' })).toBeNull()
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  expect(posts(fetchMock)).toHaveLength(1)
  expect(JSON.parse(String(posts(fetchMock)[0][1]?.body))).toEqual({ steps: ['s003'] })
  expect(await screen.findByText('Approved. Run the session again to see the new status.')).toBeInTheDocument()
  expect(onApproved).toHaveBeenCalledTimes(1)
  expect(screen.queryByRole('button')).toBeNull()
})

test('cancelBringsTheButtonBackWithTheFocus', async () => {
  setup({ state: 'open', steps: ['s003'] })
  await userEvent.click(screen.getByRole('button', { name: 'Approve this step' }))
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.getByRole('button', { name: 'Approve this step' })).toHaveFocus()
})

test('aSharedJvmShowsItsWarningInTheQuestion', async () => {
  setup({ state: 'open', steps: ['s003'], sharedJvm: true })
  await userEvent.click(screen.getByRole('button', { name: 'Approve this step' }))
  expect(screen.getByRole('group')).toHaveTextContent('This run used a shared JVM: the golden holds the state after other scenarios.')
})

test('theStateDoneShowsApprovedAndNoButton', () => {
  setup({ state: 'done' })
  expect(screen.getByText('Approved. Run the session again to see the new status.')).toBeInTheDocument()
  expect(screen.queryByRole('button')).toBeNull()
})

test('theStateRefusedShowsTheReasonWithoutTheServerPrefixAndNoButton', () => {
  setup({ state: 'refused', reason: 'approve: a newer run of this scenario exists (r2)' })
  expect(screen.getByText('a newer run of this scenario exists (r2)')).toBeInTheDocument()
  expect(screen.queryByText(/approve:/)).toBeNull()
  expect(screen.queryByRole('button')).toBeNull()
})

test('theUndoShowsBelowTheControlForTheStateDoneOnly', () => {
  setup({ state: 'done' }, undefined, <p>the undo line</p>)
  const done = screen.getByText('Approved. Run the session again to see the new status.')
  const undo = screen.getByText('the undo line')
  expect(done.compareDocumentPosition(undo) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

test('theUndoDoesNotShowForTheStateOpen', () => {
  setup({ state: 'open', steps: ['s003'] }, undefined, <p>the undo line</p>)
  expect(screen.queryByText('the undo line')).toBeNull()
})

test('theStateNoneShowsNothing', () => {
  setup({ state: 'none' })
  expect(screen.queryByRole('button')).toBeNull()
  expect(screen.queryByRole('status')).toBeNull()
})

test('theButtonDoesNotActWhileTheRequestIsOpen', async () => {
  let release: (r: Response) => void = () => {}
  const { fetchMock } = setup({ state: 'open', steps: ['s003'] }, () => new Promise<Response>((r) => (release = r)))
  await userEvent.click(screen.getByRole('button', { name: 'Approve this step' }))
  const approve = screen.getByRole('button', { name: 'Approve' })
  await userEvent.dblClick(approve)
  expect(posts(fetchMock)).toHaveLength(1)
  expect(approve).toBeDisabled()
  release(json(result))
  expect(await screen.findByText(/^Approved\./)).toBeInTheDocument()
})

test('a409NeedsNoApproveClosesTheQuestionAndLoadsThePageAgainWithoutApproved', async () => {
  // Nothing was written: the state of the server after the new load decides what shows.
  const { onApproved } = setup({ state: 'open', steps: ['s003'] }, () => json({ error: 'approve: step s003 needs no approve' }, 409))
  await userEvent.click(screen.getByRole('button', { name: 'Approve this step' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  await waitFor(() => expect(onApproved).toHaveBeenCalledTimes(1))
  expect(onApproved).toHaveBeenCalledWith(null)
  expect(screen.queryByRole('group')).toBeNull()
  expect(screen.queryByText(/Approved/)).toBeNull()
})

test('anotherErrorShowsItsTextBelowTheQuestion', async () => {
  const { onApproved } = setup({ state: 'open', steps: ['s003'] }, () => json({ error: 'approve: a run of this session is in progress' }, 409))
  await userEvent.click(screen.getByRole('button', { name: 'Approve this step' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent('a run of this session is in progress')
  expect(alert).not.toHaveTextContent('approve:')
  expect(screen.getByRole('group')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Approve' })).toBeEnabled()
  expect(onApproved).not.toHaveBeenCalled()
})

test('afterAnApproveAndItsUndoTheServerStateOpenBringsTheButtonBack', async () => {
  // I-1 of the final review: the local `Approved` must not win over the state of the server after the undo.
  mockApi({ [`POST ${url}`]: () => json(result) })
  const props = {
    stepIds: ['s003'], sessionId: 's', runId: 'r1', scenarioKey: 'orders', label: 'Approve this step',
    question: 'Make this state the golden of s003?', done: 'Approved. Run the session again to see the new status.', onApproved: () => {},
  }
  const { rerender } = render(<ApproveControl {...props} state={{ state: 'open', steps: ['s003'] }} />)
  await userEvent.click(screen.getByRole('button', { name: 'Approve this step' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  expect(await screen.findByText(/^Approved/)).toBeInTheDocument()
  // the load after the approve gives `done`; the load after the undo gives `open` again
  rerender(<ApproveControl {...props} state={{ state: 'done' }} />)
  expect(screen.getByText(/^Approved/)).toBeInTheDocument()
  rerender(<ApproveControl {...props} state={{ state: 'open', steps: ['s003'] }} />)
  expect(screen.queryByText(/^Approved/)).toBeNull()
  expect(screen.getByRole('button', { name: 'Approve this step' })).toBeInTheDocument()
})
