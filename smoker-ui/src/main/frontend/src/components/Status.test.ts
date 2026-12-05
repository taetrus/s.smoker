import { expect, test } from 'vitest'
import { isFailing, runStatus } from './Status.tsx'

test('runStatus gives RUNNING, STOPPED or the status', () => {
  const base = { id: 'r', startedAt: 1, finishedAt: 0, total: 1, failed: 0 }
  expect(runStatus({ ...base, status: 'NO_RESULT', running: true })).toBe('RUNNING')
  expect(runStatus({ ...base, status: 'PASS', running: true })).toBe('RUNNING')
  expect(runStatus({ ...base, status: 'ERROR', stopped: true })).toBe('STOPPED')
  expect(runStatus({ ...base, status: 'FAIL' })).toBe('FAIL')
})

test('only FAIL, ERROR and HANG are failing', () => {
  for (const value of ['FAIL', 'ERROR', 'HANG'] as const) expect(isFailing(value)).toBe(true)
  for (const value of ['NOT_RUN', 'STOPPED', 'RUNNING', 'PASS', 'NO_GOLDEN', undefined] as const) expect(isFailing(value)).toBe(false)
})
