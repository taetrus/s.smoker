import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { expect, test } from 'vitest'
import { formatTime } from '../lib/time.ts'
import { HistoryStrip } from './HistoryStrip.tsx'

const now = new Date(2026, 11, 5, 12, 0).getTime()
const at = (h: number, m: number) => new Date(2026, 11, 5, h, m).getTime()
const items = [
  { runId: 'r3', startedAt: at(11, 30), status: 'FAIL' as const },
  { runId: 'r2', startedAt: at(10, 30), status: 'PASS' as const },
  { runId: 'r1', startedAt: at(9, 30), status: 'NONE' as const },
]
const show = (list = items) =>
  render(<MemoryRouter><HistoryStrip items={list} to={(id) => `/runs/${id}`} now={now} /></MemoryRouter>)

test('theNewestRunIsTheLastCell', () => {
  show()
  const hrefs = screen.getAllByRole('link').map((a) => a.getAttribute('href'))
  expect(hrefs).toEqual(['/runs/r1', '/runs/r2', '/runs/r3'])
})

test('eachCellIsALinkWithANameOfTheRunAndTheStatus', () => {
  show()
  expect(screen.getByRole('link', { name: `Run ${formatTime(at(11, 30), now)}: Failed` })).toBeInTheDocument()
  expect(screen.getByRole('link', { name: `Run ${formatTime(at(10, 30), now)}: Passed` })).toBeInTheDocument()
  expect(screen.getByRole('link', { name: `Run ${formatTime(at(9, 30), now)}: Not in this run` })).toBeInTheDocument()
})

test('aFailedCellHasDataCellFail', () => {
  show()
  expect(screen.getByRole('link', { name: /Failed/ })).toHaveAttribute('data-cell', 'fail')
  expect(screen.getByRole('link', { name: /Passed/ })).toHaveAttribute('data-cell', 'pass')
  expect(screen.getByRole('link', { name: /Not in this run/ })).toHaveAttribute('data-cell', 'none')
})

test('noItemGivesNoStrip', () => {
  const { container } = show([])
  expect(container.querySelector('.strip')).toBeNull()
})
