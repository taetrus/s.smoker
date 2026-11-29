import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, longAgo, mockApi, open, summary } from '../test-utils.tsx'
import type { SessionDetail } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

function overview(d: SessionDetail) {
  mockApi({ '/api/v1/sessions/s': () => json(d) })
  open('/sessions/s')
}

const failedRun = { id: '20240115-093000', startedAt: longAgo, finishedAt: longAgo + 1000, status: 'FAIL' as const, total: 12, failed: 1, firstFailed: 'orders-create' }

test('threeBlocksWithOneFactAndOneLinkEach', async () => {
  overview(detail({ summary: summary({ lastRun: failedRun }) }))
  await screen.findByRole('heading', { name: 'Overview' })
  const blocks = Array.from(document.querySelectorAll<HTMLElement>('section.block'))
  expect(blocks.map((b) => within(b).getByRole('heading').textContent)).toEqual(['Last run', 'Scenarios', 'Names'])
  for (const b of blocks) expect(within(b).getAllByRole('link')).toHaveLength(1)
  expect(blocks[0]).toHaveTextContent('1 of 12 scenarios failed')
  expect(blocks[0]).toHaveTextContent('15 Jan 2024 09:30')
  expect(within(blocks[0]).getByRole('link')).toHaveAttribute('href', '/sessions/s/runs/20240115-093000')
  expect(blocks[1]).toHaveTextContent('12 scenarios, 3 without a golden')
  expect(within(blocks[1]).getByRole('link')).toHaveAttribute('href', '/sessions/s/scenarios')
  expect(blocks[2]).toHaveTextContent('5 without a name, 2 new since the baseline')
  expect(within(blocks[2]).getByRole('link')).toHaveAttribute('href', '/sessions/s/names')
})

test('sayPlainWhenNothingIsOpen', async () => {
  overview(detail({ withoutGolden: 0, names: { unnamed: 0, newCount: 0 } }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('No run yet')).toBeInTheDocument()
  expect(screen.getByText('12 scenarios. Each has a golden.')).toBeInTheDocument()
  expect(screen.getByText('No component without a name found.')).toBeInTheDocument()
  expect(screen.queryByText(/Each component has a name/)).toBeNull()
})

test('aSessionWithoutScenarioSaysSo', async () => {
  overview(detail({ summary: summary({ scenarioCount: 0 }), withoutGolden: 0 }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByText('No scenario yet')).toBeInTheDocument()
})

test('runCommandHasACopyButton', async () => {
  const user = userEvent.setup()
  const writeText = vi.fn().mockResolvedValue(undefined)
  const d = detail()
  overview(d)
  await screen.findByRole('heading', { name: 'Overview' })
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
  expect(document.querySelector('code')?.textContent).toBe(d.runCommand)
  await user.click(screen.getByRole('button', { name: 'Copy command' }))
  expect(writeText).toHaveBeenCalledWith(d.runCommand)
})

test('aSessionWhoseFolderIsMissingShowsTheProblemAndALinkToSettings', async () => {
  overview(detail({ summary: summary({ state: 'missing', scenarioCount: 0, error: 'session: folder not found' }), session: undefined, suite: undefined }))
  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByRole('alert')).toHaveTextContent('session: folder not found')
  expect(screen.getByRole('link', { name: 'Open settings' })).toBeInTheDocument()
})
