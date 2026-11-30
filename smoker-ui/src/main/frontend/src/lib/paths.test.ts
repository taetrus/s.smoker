import { expect, test } from 'vitest'
import { paths } from './paths.ts'

test('each part of a link goes through encodeURIComponent', () => {
  expect(paths.scenario('p 1', 'a b#c%')).toBe('/sessions/p%201/scenarios/a%20b%23c%25')
  expect(paths.runStep('s', '1', '(application start)', 's001')).toBe(
    '/sessions/s/runs/1/' + encodeURIComponent('(application start)') + '/s001',
  )
})

test('the fixed links', () => {
  expect(paths.home).toBe('/')
  expect(paths.newSession).toBe('/sessions/new')
  expect(paths.names('s')).toBe('/sessions/s/names')
})
