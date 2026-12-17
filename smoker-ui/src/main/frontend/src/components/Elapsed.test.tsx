import { act, render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { clock, Elapsed } from './Elapsed.tsx'

afterEach(() => {
  vi.useRealTimers()
})

test('clockGivesMinutesAndHoursAndNeverANegativeTime', () => {
  expect(clock(42_000)).toBe('0:42')
  expect(clock(725_000)).toBe('12:05')
  expect(clock(3_723_000)).toBe('1:02:03')
  expect(clock(-5000)).toBe('0:00')
})

test('theTickRendersOnlyTheLeafAndNotItsParent', () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(42_000)
  let parentRenders = 0
  // biome-ignore lint/correctness/noComponentHookFactories: the component of this test counts its renders in the counter of the test
  function Parent() {
    parentRenders += 1
    return <Elapsed since={0} stoppedAt={null} />
  }
  render(<Parent />)
  expect(screen.getByTestId('runclock')).toHaveTextContent('0:42')
  const before = parentRenders
  act(() => void vi.advanceTimersByTime(3000))
  expect(screen.getByTestId('runclock')).toHaveTextContent('0:45')
  expect(parentRenders).toBe(before)
})

test('aStoppedClockShowsTheTimeOfTheStop', () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(100_000)
  render(<Elapsed since={0} stoppedAt={42_000} />)
  expect(screen.getByTestId('runclock')).toHaveTextContent('0:42')
  act(() => void vi.advanceTimersByTime(5000))
  expect(screen.getByTestId('runclock')).toHaveTextContent('0:42')
})
