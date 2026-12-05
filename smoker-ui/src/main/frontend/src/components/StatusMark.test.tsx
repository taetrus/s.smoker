import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { StatusMark, type StatusValue } from './StatusMark.tsx'

const table: [StatusValue, string, string][] = [
  ['PASS', 'dot', 'Passed'],
  ['FAIL', 'cross', 'Failed'],
  ['ERROR', 'cross', 'Error'],
  ['HANG', 'cross', 'Hang'],
  ['NO_GOLDEN', 'triangle', 'No golden'],
  ['NO_RESULT', 'ring', 'No result'],
  ['NONE', 'ring', 'Not in this run'],
  ['NO_RUN', 'ring', 'No run'],
  ['NOT_RUN', 'ring', 'Not run'],
  ['WAITING', 'ring', 'Waiting'],
  ['RUNNING', 'ring', 'Running'],
  ['STOPPED', 'square', 'Stopped'],
]

test.each(table)('%s is a %s with the name %s', (value, shape, word) => {
  const { container } = render(<StatusMark value={value} label />)
  expect(container.querySelector('svg')).toHaveAttribute('data-mark', shape)
  expect(screen.getByRole('img', { name: word })).toBeInTheDocument()
})

test('without label the mark is hidden from a screen reader', () => {
  const { container } = render(<StatusMark value="FAIL" />)
  const svg = container.querySelector('svg')!
  expect(svg).toHaveAttribute('aria-hidden', 'true')
  expect(svg).not.toHaveAttribute('aria-label')
})

test('only RUNNING pulses', () => {
  for (const [value] of table) {
    const { container } = render(<StatusMark value={value} />)
    const pulses = container.querySelector('svg')!.classList.contains('pulse')
    expect(pulses).toBe(value === 'RUNNING')
  }
})
