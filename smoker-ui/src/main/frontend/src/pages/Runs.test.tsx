import { screen, within } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, longAgo, mockApi, open } from '../test-utils.tsx'
import type { RunSummary } from '../types.ts'

afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

const run = (extra: Partial<RunSummary>): RunSummary => ({
  id: 'r1', startedAt: longAgo, finishedAt: longAgo + 1000, status: 'PASS', total: 12, failed: 0, ...extra,
})

function runs(list: RunSummary[]) {
  mockApi({ '/api/v1/sessions/s': () => json(detail()), '/api/v1/sessions/s/runs': () => json(list) })
  open('/sessions/s/runs')
}

/** The rows of the table body, and the cells of one row by the column header. */
const bodyRows = () => within(screen.getByRole('table')).getAllByRole('row').slice(1)
const cells = (row: HTMLElement) => within(row).getAllByRole('cell')

test('eachRowHasTheTimeTheLabelTheStatusTheCountAndTheFirstFailedScenario', async () => {
  runs([
    run({ id: 'r3', status: 'FAIL', failed: 1, label: 'nightly', firstFailed: 'orders-create', startedAt: longAgo + 7_200_000 }),
    run({ id: 'r2', status: 'NO_GOLDEN' }),
    run({ id: 'r1', startedAt: longAgo - 86_400_000 }),
  ])
  await screen.findByRole('heading', { name: 'Runs' })
  const headers = within(screen.getByRole('table')).getAllByRole('columnheader').map((h) => h.textContent)
  expect(headers).toEqual(['Time', 'Label', 'Status', 'Failed', 'First failed scenario'])
  const rows = bodyRows()
  expect(rows).toHaveLength(3)
  expect(within(rows[0]).getByRole('link')).toHaveAttribute('href', '/sessions/s/runs/r3')
  expect(cells(rows[0]).map((c) => c.textContent)).toEqual(['15 Jan 2024 11:30', 'nightly', 'Failed', '1/12', 'orders-create'])
  expect(cells(rows[1]).map((c) => c.textContent)).toEqual(['15 Jan 2024 09:30', '', 'No golden', '0/12', ''])
  expect(cells(rows[2]).map((c) => c.textContent)).toEqual(['14 Jan 2024 09:30', '', 'Passed', '0/12', ''])
  expect(cells(rows[0])[0].querySelector('.mono')).not.toBeNull()
})

test('twoRunsOfTheSameMinuteShowSeconds', async () => {
  runs([run({ id: 'r2', startedAt: longAgo + 8_000 }), run({ id: 'r1' })])
  await screen.findByRole('heading', { name: 'Runs' })
  const rows = bodyRows()
  expect(rows[0]).toHaveTextContent('09:30:08')
  expect(rows[1]).toHaveTextContent('09:30:00')
})

test('theAppBarMarksRunsOnTheRunsPage', async () => {
  runs([run({})])
  await screen.findByRole('heading', { name: 'Runs' })
  expect(within(screen.getByRole('navigation', { name: 'Session' })).getByRole('link', { name: 'Runs' })).toHaveAttribute('aria-current', 'page')
})

test('aRunWithoutAResultSaysSo', async () => {
  runs([run({ status: 'NO_RESULT', total: 0 })])
  await screen.findByRole('heading', { name: 'Runs' })
  expect(cells(bodyRows()[0]).map((c) => c.textContent)).toEqual(['15 Jan 2024 09:30', '', 'No result', '', ''])
})

test('noRunShowsTheCommandWithACopyButton', async () => {
  runs([])
  await screen.findByText('No run yet')
  expect(screen.getByText('Start this command in a terminal on the PC of the application.')).toBeInTheDocument()
  expect(screen.getByText(/--session/)).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Copy command' })).toBeInTheDocument()
  expect(screen.queryByRole('table')).toBeNull()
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
  const row = bodyRows()[0]
  expect(cells(row)[2]).toHaveTextContent('Running')
  expect(cells(row)[3]).toHaveTextContent('')
  expect(row.className).not.toMatch(/fail/)
})

test('aStoppedRunShowsStoppedAndNoCount', async () => {
  runs([run({ id: 'r2', status: 'ERROR', stopped: true, total: 5, failed: 2, firstFailed: 'a' })])
  await screen.findByRole('heading', { name: 'Runs' })
  const row = bodyRows()[0]
  expect(cells(row).map((c) => c.textContent)).toEqual(['15 Jan 2024 09:30', '', 'Stopped', '', ''])
  expect(row.className).not.toMatch(/fail/)
})

test('aFailedRowHasTheFailClassAndTheMarkShape', async () => {
  runs([run({ id: 'r2', status: 'FAIL', failed: 2 })])
  await screen.findByRole('heading', { name: 'Runs' })
  const row = bodyRows()[0]
  expect(row.className).toMatch(/tr--fail/)
  expect(row.querySelector('[data-mark="cross"]')).not.toBeNull()
})

/** A narrow window (or not) and a table box of 300 px with a table of `tableWidth` px. */
function layout(narrow: boolean, tableWidth: number) {
  vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: narrow }) as MediaQueryList))
  vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
  vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockReturnValue(300)
  vi.spyOn(HTMLElement.prototype, 'scrollWidth', 'get').mockReturnValue(tableWidth)
}

// Audit 2026-12-06: at 320 px the table made the whole page scroll. Only its box scrolls; a box that scrolls is a Tab stop with a name.
test('aNarrowTableThatScrollsIsANamedRegionAndATabStop', async () => {
  layout(true, 425)
  runs([run({})])
  const box = await screen.findByRole('region', { name: 'Runs table' })
  expect(box).toHaveClass('tblscroll')
  expect(box).toHaveAttribute('tabindex', '0')
  expect(box).toContainElement(screen.getByRole('table'))
})

test('aTableThatDoesNotScrollIsNoTabStop', async () => {
  layout(true, 300)
  runs([run({})])
  await screen.findByRole('heading', { name: 'Runs' })
  expect(screen.queryByRole('region', { name: 'Runs table' })).toBeNull()
  expect(screen.getByRole('table').parentElement).not.toHaveAttribute('tabindex')
})

test('aWideWindowScrollsThePanelBodyAndTheTableBoxIsNoTabStop', async () => {
  layout(false, 425)
  runs([run({})])
  await screen.findByRole('heading', { name: 'Runs' })
  expect(screen.queryByRole('region', { name: 'Runs table' })).toBeNull()
})

test('a run shows its origin and its build name', async () => {
  runs([run({ id: 'r2', origin: 'pipeline 4711, a1b2c3d', build: '/b/current' }), run({ id: 'r1', origin: 'ui' })])
  await screen.findByRole('heading', { name: 'Runs' })
  const rows = bodyRows()
  expect(cells(rows[0])[0]).toHaveTextContent('pipeline 4711, a1b2c3d · current')
  expect(cells(rows[1])[0]).toHaveTextContent(/UI$/)
})

test('a run without both shows no text for them', async () => {
  runs([run({})])
  await screen.findByRole('heading', { name: 'Runs' })
  expect(cells(bodyRows()[0])[0].querySelector('small')).toBeNull()
})

// WP-15, R-84 (spec 10.4)
test('a row of a job in the running application has running application in its second text', async () => {
  runs([run({ id: 'r2', origin: 'pipeline 7', build: '/b/current', application: 'started' }), run({ id: 'r1', origin: 'ui' })])
  await screen.findByRole('heading', { name: 'Runs' })
  const rows = bodyRows()
  expect(rows[0].querySelector('.tbl__sub')).toHaveTextContent('pipeline 7 · current · running application')
  expect(rows[1].querySelector('.tbl__sub')).toHaveTextContent('UI')
  expect(rows[1].querySelector('.tbl__sub')).not.toHaveTextContent('running application')
})

test('anOnlyRunShowsItsNames', async () => {
  runs([run({ id: 'r2', origin: 'ui', only: ['orders', 'invoices'] }), run({ id: 'r1', only: ['orders'] })])
  await screen.findByRole('heading', { name: 'Runs' })
  const rows = bodyRows()
  expect(cells(rows[0])[0]).toHaveTextContent('UI · only orders, invoices')
  expect(cells(rows[1])[0]).toHaveTextContent('only orders')
})
