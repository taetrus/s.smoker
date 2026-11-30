import { expect, test } from 'vitest'
import { formatDuration, formatLimit, formatTime, formatTimes } from './time.ts'

// Local dates, so the tests do not depend on the time zone of the PC.
const at = (y: number, m: number, d: number, h: number, min: number) => new Date(y, m - 1, d, h, min).getTime()
const now = at(2026, 11, 30, 21, 0)

test('today and yesterday', () => {
  expect(formatTime(at(2026, 11, 30, 20, 41), now)).toBe('today 20:41')
  expect(formatTime(at(2026, 11, 29, 17, 2), now)).toBe('yesterday 17:02')
  expect(formatTime(at(2026, 11, 30, 0, 5), now)).toBe('today 00:05')
})

test('an older date has the day and the English month', () => {
  expect(formatTime(at(2026, 11, 27, 9, 30), now)).toBe('27 Nov 09:30')
  expect(formatTime(at(2026, 1, 3, 23, 59), now)).toBe('3 Jan 23:59')
})

test('another year adds the year', () => {
  expect(formatTime(at(2025, 11, 27, 9, 30), now)).toBe('27 Nov 2025 09:30')
})

test('yesterday is a calendar day, not 24 hours', () => {
  expect(formatTime(at(2026, 11, 29, 23, 59), at(2026, 11, 30, 0, 1))).toBe('yesterday 23:59')
})

test('times of the same minute get seconds, the others do not', () => {
  const minute = at(2026, 11, 30, 20, 7)
  expect(formatTimes([minute + 15_000, minute + 7_000, at(2026, 11, 30, 20, 6)], now)).toEqual([
    'today 20:07:15',
    'today 20:07:07',
    'today 20:06',
  ])
  expect(formatTimes([], now)).toEqual([])
})

test('a duration under 60 s has whole seconds', () => {
  expect(formatDuration(41_000)).toBe('41 s')
  expect(formatDuration(499)).toBe('<1 s')
  expect(formatDuration(0)).toBe('<1 s')
  expect(formatDuration(1_400)).toBe('1 s')
})

test('a duration under 60 min has whole minutes', () => {
  expect(formatDuration(180_000)).toBe('3 min')
  expect(formatDuration(59_600)).toBe('1 min')
})

test('a long duration has hours and minutes', () => {
  expect(formatDuration(65 * 60_000)).toBe('1 h 5 min')
  expect(formatDuration(2 * 3_600_000)).toBe('2 h')
})

test.each([[300, '300 ms'], [1000, '1 s'], [30000, '30 s'], [1500, '1.5 s'], [90000, '90 s'], [0, '0 ms']])('formatLimit %d is %s', (ms, text) => {
  expect(formatLimit(ms)).toBe(text)
})
