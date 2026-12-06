import { act, renderHook } from '@testing-library/react'
import { expect, test } from 'vitest'
import { buildToSend, useBuildChoice } from './buildChoice.ts'

test('the choice of one session does not change another session', () => {
  const a = renderHook(() => useBuildChoice('a'))
  const b = renderHook(() => useBuildChoice('b'))
  act(() => a.result.current[1]('4712'))
  expect(a.result.current[0]).toBe('4712')
  expect(b.result.current[0]).toBeUndefined()
})

test('two hooks of one session see one value', () => {
  const one = renderHook(() => useBuildChoice('c'))
  const two = renderHook(() => useBuildChoice('c'))
  act(() => one.result.current[1]('4713'))
  expect(two.result.current[0]).toBe('4713')
  act(() => two.result.current[1](undefined))
  expect(one.result.current[0]).toBeUndefined()
})

test('buildToSend gives the choice only with the token and a name in the list', () => {
  const list = [{ name: '4711', modifiedAt: 1 }]
  expect(buildToSend('4711', { token: true, list })).toBe('4711')
  expect(buildToSend(undefined, { token: true, list })).toBeUndefined()
  expect(buildToSend('4711', { token: false, list })).toBeUndefined()
  expect(buildToSend('4712', { token: true, list })).toBeUndefined()
  expect(buildToSend('4711', { token: false, list: [] })).toBeUndefined()
})
