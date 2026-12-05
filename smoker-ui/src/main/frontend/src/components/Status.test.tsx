import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { Status, isFailing, runStatus } from './Status.tsx'

const words: [Parameters<typeof Status>[0]['value'], string][] = [
  ['PASS', 'Passed'],
  ['FAIL', 'Failed'],
  ['ERROR', 'Error'],
  ['HANG', 'Hang'],
  ['NO_GOLDEN', 'No golden'],
  ['NO_RESULT', 'No result'],
  ['NONE', 'Not in this run'],
  ['NO_RUN', 'No run'],
  ['NOT_RUN', 'Not run'],
  ['RUNNING', 'Running'],
  ['WAITING', 'Waiting'],
  ['STOPPED', 'Stopped'],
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

test('RUNNING and WAITING use the idle tint, STOPPED the warn tint', () => {
  for (const value of ['RUNNING', 'WAITING'] as const) {
    const { container } = render(<Status value={value} />)
    expect(container.firstElementChild).toHaveClass('status--idle')
  }
  const { container } = render(<Status value="STOPPED" />)
  expect(container.firstElementChild).toHaveClass('status--warn')
})

test('runStatus gives RUNNING, STOPPED or the status', () => {
  const base = { id: 'r', startedAt: 1, finishedAt: 0, total: 1, failed: 0 }
  expect(runStatus({ ...base, status: 'NO_RESULT', running: true })).toBe('RUNNING')
  expect(runStatus({ ...base, status: 'PASS', running: true })).toBe('RUNNING')
  expect(runStatus({ ...base, status: 'ERROR', stopped: true })).toBe('STOPPED')
  expect(runStatus({ ...base, status: 'FAIL' })).toBe('FAIL')
})

test('NO_RESULT, NONE and NO_RUN use the idle tint', () => {
  for (const value of ['NO_RESULT', 'NONE', 'NO_RUN'] as const) {
    const { container } = render(<Status value={value} />)
    expect(container.firstElementChild).toHaveClass('status--idle')
  }
})

test('NOT_RUN uses the idle tint', () => {
  const { container } = render(<Status value="NOT_RUN" />)
  expect(container.firstElementChild).toHaveClass('status--idle')
})

test('only FAIL, ERROR and HANG are failing', () => {
  for (const value of ['FAIL', 'ERROR', 'HANG'] as const) expect(isFailing(value)).toBe(true)
  for (const value of ['NOT_RUN', 'STOPPED', 'RUNNING', 'PASS', 'NO_GOLDEN', undefined] as const) expect(isFailing(value)).toBe(false)
})
