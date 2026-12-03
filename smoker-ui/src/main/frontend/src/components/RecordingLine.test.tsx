import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { expect, test } from 'vitest'
import { RecordingLine } from './RecordingLine.tsx'

test('theLineNamesTheSessionAndTheKeyAndLinksToTheRecording', () => {
  render(
    <MemoryRouter>
      <RecordingLine active={{ sessionId: 'a b', sessionName: 'p2.product', key: 'orders create' }} />
    </MemoryRouter>,
  )
  expect(screen.getByText('A recording is in progress: p2.product › orders create')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Open recording' })).toHaveAttribute('href', '/sessions/a%20b/record')
})

test('noRecordingShowsNothing', () => {
  const { container } = render(
    <MemoryRouter>
      <RecordingLine active={undefined} />
    </MemoryRouter>,
  )
  expect(container).toBeEmptyDOMElement()
})

// M-9: a recording of another process has no key before its record.json exists
test('aRecordingWithoutAKeyNamesTheSessionOnly', () => {
  render(
    <MemoryRouter>
      <RecordingLine active={{ sessionId: 's1', sessionName: 'p2.product' }} />
    </MemoryRouter>,
  )
  expect(screen.getByText('A recording is in progress: p2.product')).toBeInTheDocument()
  expect(screen.queryByText(/undefined/)).toBeNull()
})
