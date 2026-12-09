import { expect, test } from 'vitest'
import { ACTION_TYPES, fieldsOf, keysOf, maskOf, regexFor, WAIT_ATTRIBUTES } from './actionFields.ts'

test('maskOfCtrlAndShiftIs192AndKeysOfGivesThemBack', () => {
  expect(maskOf({ shift: true, ctrl: true, meta: false, alt: false })).toBe(192)
  expect(maskOf({ shift: false, ctrl: false, meta: true, alt: true })).toBe(768)
  expect(maskOf({ shift: false, ctrl: false, meta: false, alt: false })).toBe(0)
  expect(keysOf(192)).toEqual({ shift: true, ctrl: true, meta: false, alt: false })
  expect(keysOf(0)).toEqual({ shift: false, ctrl: false, meta: false, alt: false })
  expect(keysOf(1000)).toEqual({ shift: true, ctrl: true, meta: true, alt: true })
})

test('regexForEscapesEachRegexCharacter', () => {
  expect(regexFor('a.b (1)')).toBe('a\\.b \\(1\\)')
  expect(regexFor('^$|?*+[]{}\\')).toBe('\\^\\$\\|\\?\\*\\+\\[\\]\\{\\}\\\\')
  expect(regexFor('plain 7')).toBe('plain 7')
})

test('fieldsOfEachType', () => {
  expect(ACTION_TYPES).toEqual(['CLICK', 'SET_TEXT', 'SELECT', 'KEY', 'WAIT', 'CLOSE_WINDOW', 'WAIT_FOR', 'SET_CELL'])
  expect(fieldsOf('CLICK')).toEqual({ must: ['locator'], more: ['count', 'button', 'row', 'column', 'path'] })
  expect(fieldsOf('SET_TEXT')).toEqual({ must: ['locator', 'value'], more: [] })
  expect(fieldsOf('SELECT')).toEqual({ must: ['locator', 'value', 'values', 'path', 'paths'], more: [] })
  expect(fieldsOf('KEY')).toEqual({ must: ['value'], more: ['modifiers', 'locator'] })
  expect(fieldsOf('WAIT')).toEqual({ must: ['value'], more: [] })
  expect(fieldsOf('CLOSE_WINDOW')).toEqual({ must: ['locator'], more: [] })
  expect(fieldsOf('WAIT_FOR')).toEqual({ must: ['locator', 'attribute', 'matches'], more: ['timeoutMs'] })
  expect(fieldsOf('SET_CELL')).toEqual({ must: ['locator', 'row', 'column', 'value'], more: [] })
  expect(fieldsOf('LEVITATE')).toEqual({ must: [], more: [] })
})

test('theWaitAttributesAreTheEightOfTheReadme', () => {
  expect(WAIT_ATTRIBUTES).toEqual(['text', 'title', 'visible', 'enabled', 'selected', 'rowCount', 'itemCount', 'selectedIndex'])
})
