import { screen, within } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, longAgo, mockApi, open } from '../test-utils.tsx'
import type { RunSummary } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const run = (extra: Partial<RunSummary>): RunSummary => ({
  id: 'r1', startedAt: longAgo, finishedAt: longAgo + 1000, status: 'PASS', total: 12, failed: 0, ...extra,
})

function runs(list: RunSummary[]) {
  mockApi({ '/api/v1/sessions/s': () => json(detail()), '/api/v1/sessions/s/runs': () => json(list) })
  open('/sessions/s/runs')
}

test('eachRowHasTheTimeTheStatusAndOneFact', async () => {
  runs([
    run({ id: 'r3', status: 'FAIL', failed: 1, label: 'nightly', startedAt: longAgo + 7_200_000 }),
    run({ id: 'r2', status: 'NO_GOLDEN' }),
    run({ id: 'r1', startedAt: longAgo - 86_400_000 }),
  ])
  await screen.findByRole('heading', { name: 'Runs' })
  const rows = screen.getAllByRole('link').filter((l) => l.getAttribute('href')?.startsWith('/sessions/s/runs/'))
  expect(rows).toHaveLength(3)
  expect(rows[0]).toHaveAttribute('href', '/sessions/s/runs/r3')
  expect(rows[0]).toHaveTextContent('15 Jan 2024 11:30')
  expect(within(rows[0]).getByText('Failed')).toBeInTheDocument()
  expect(rows[0]).toHaveTextContent('1 of 12 failed')
  expect(rows[0]).toHaveTextContent('nightly')
  expect(rows[1]).toHaveTextContent('No golden')
  expect(rows[1]).toHaveTextContent('12 scenarios')
  expect(rows[2]).toHaveTextContent('12 passed')
  expect(rows[2]).not.toHaveTextContent('nightly')
})

test('twoRunsOfTheSameMinuteShowSeconds', async () => {
  runs([run({ id: 'r2', startedAt: longAgo + 8_000 }), run({ id: 'r1' })])
  await screen.findByRole('heading', { name: 'Runs' })
  const rows = screen.getAllByRole('link').filter((l) => l.getAttribute('href')?.startsWith('/sessions/s/runs/'))
  expect(rows[0]).toHaveTextContent('09:30:08')
  expect(rows[1]).toHaveTextContent('09:30:00')
})

test('theTopBarMarksRunsOnTheRunsPage', async () => {
  runs([run({})])
  await screen.findByRole('heading', { name: 'Runs' })
  expect(within(screen.getByRole('navigation', { name: 'Session' })).getByRole('link', { name: 'Runs' })).toHaveAttribute('aria-current', 'page')
})

test('aRunWithoutAResultSaysSo', async () => {
  runs([run({ status: 'NO_RESULT', total: 0 })])
  const row = await screen.findByRole('link', { name: /No result/ })
  expect(row).toHaveTextContent('did not end')
})

test('noRunShowsTheCommandWithACopyButton', async () => {
  runs([])
  await screen.findByText('No run yet')
  expect(screen.getByText(/--session/)).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Copy command' })).toBeInTheDocument()
})

test('noRunAndAnEmptyCommandShowsTheTextAndNoCopyButton', async () => {
  mockApi({ '/api/v1/sessions/s': () => json(detail({ runCommand: '' })), '/api/v1/sessions/s/runs': () => json([]) })
  open('/sessions/s/runs')
  await screen.findByText('No run yet')
  expect(screen.getByText('The path of this session has a character that a shell can change. Write the command by hand.')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Copy command' })).toBeNull()
})

test('aRunInProgressShowsRunning', async () => {
  runs([run({ id: 'r2', status: 'NO_RESULT', running: true, finishedAt: 0, total: 0 }), run({ id: 'r1' })])
  await screen.findByRole('heading', { name: 'Runs' })
  const rows = screen.getAllByRole('link').filter((l) => l.getAttribute('href')?.startsWith('/sessions/s/runs/'))
  expect(within(rows[0]).getByText('Running')).toBeInTheDocument()
  expect(rows[0]).not.toHaveTextContent('did not end')
  expect(rows[0]).toHaveTextContent('in progress')
  expect(rows[0].className).not.toMatch(/row--fail/)
})

test('aStoppedRunShowsStopped', async () => {
  runs([run({ id: 'r2', status: 'ERROR', stopped: true, total: 5, failed: 2 })])
  await screen.findByRole('heading', { name: 'Runs' })
  const row = screen.getAllByRole('link').find((l) => l.getAttribute('href') === '/sessions/s/runs/r2') as HTMLElement
  expect(within(row).getByText('Stopped')).toBeInTheDocument()
  expect(within(row).queryByText('Error')).toBeNull()
  expect(row).toHaveTextContent('stopped by the user')
  expect(row.className).not.toMatch(/row--fail/)
})
