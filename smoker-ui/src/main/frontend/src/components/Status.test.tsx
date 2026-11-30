import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { Status } from './Status.tsx'

const words: [Parameters<typeof Status>[0]['value'], string][] = [
  ['PASS', 'Passed'],
  ['FAIL', 'Failed'],
  ['ERROR', 'Error'],
  ['HANG', 'Hang'],
  ['NO_GOLDEN', 'No golden'],
  ['NO_RESULT', 'No result'],
  ['NONE', 'Not in this run'],
  ['NO_RUN', 'No run'],
]

test.each(words)('%s shows the word %s', (value, word) => {
  render(<Status value={value} />)
  expect(screen.getByText(word)).toBeInTheDocument()
})

test('the icon is hidden from a screen reader', () => {
  const { container } = render(<Status value="FAIL" />)
  expect(container.querySelector('svg')).toHaveAttribute('aria-hidden', 'true')
})

test('PASS has no tint class, each other status has one', () => {
  const { container: pass } = render(<Status value="PASS" />)
  expect(pass.firstElementChild).toHaveClass('status--pass')
  expect(pass.firstElementChild?.className).not.toMatch(/status--(fail|warn|idle)/)
  for (const [value] of words.filter(([v]) => v !== 'PASS')) {
    const { container } = render(<Status value={value} />)
    expect(container.firstElementChild?.className).toMatch(/status--(fail|warn|idle)/)
  }
})

test('NO_RESULT, NONE and NO_RUN use the idle tint', () => {
  for (const value of ['NO_RESULT', 'NONE', 'NO_RUN'] as const) {
    const { container } = render(<Status value={value} />)
    expect(container.firstElementChild).toHaveClass('status--idle')
  }
})
