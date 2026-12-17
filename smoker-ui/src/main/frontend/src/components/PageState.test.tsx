import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { ApiFailure } from '../api.ts'
import { PageState } from './PageState.tsx'

test('Failure shows the message of an ApiFailure and a way back', () => {
  render(<PageState.Failure error={new ApiFailure(404, 'session: no session with the id x')} />)
  // the server prefix does not show (spec section 13; WP-16 browser pass D-9)
  expect(screen.getByRole('alert')).toHaveTextContent(/^no session with the id xBack to sessions$/)
  expect(screen.getByRole('link', { name: 'Back to sessions' })).toHaveAttribute('href', '/')
})

test('Failure shows the message of an Error and a text for anything else', () => {
  const { rerender } = render(<PageState.Failure error={new Error('network down')} />)
  expect(screen.getByRole('alert')).toHaveTextContent('network down')
  rerender(<PageState.Failure error={42} />)
  expect(screen.getByRole('alert')).toHaveTextContent('Something went wrong.')
})

test('Loading is busy', () => {
  render(<PageState.Loading />)
  expect(screen.getByLabelText('Loading')).toHaveAttribute('aria-busy', 'true')
})

test('Empty shows its title, text and action', () => {
  render(
    <PageState.Empty title="No session yet" action={<button type="button">New session</button>}>
      A session holds the scenarios.
    </PageState.Empty>,
  )
  expect(screen.getByText('No session yet')).toBeInTheDocument()
  expect(screen.getByText('A session holds the scenarios.')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'New session' })).toBeInTheDocument()
})
