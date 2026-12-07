import { expect, test } from 'vitest'
import { formatFieldRules, parseFieldRules } from './fieldRules.ts'

test('a line gives the attribute and the path', () => {
  expect(parseFieldRules('text @SettingsDialog\\.modelField$').rules).toEqual([
    { path: '@SettingsDialog\\.modelField$', attributes: ['text'] },
  ])
})

test('the regex keeps its inner spaces and the extra spaces after the names go', () => {
  expect(parseFieldRules('text,enabled  [A] b c$').rules).toEqual([{ path: '[A] b c$', attributes: ['text', 'enabled'] }])
})

test('empty lines and spaces around a line go', () => {
  const r = parseFieldRules('\n  text a$  \r\n\n   \n')
  expect(r.rules).toEqual([{ path: 'a$', attributes: ['text'] }])
  expect(r.problem).toBeUndefined()
})

test('a line without a space is a problem with its line number', () => {
  expect(parseFieldRules('text').problem).toEqual({ line: 1, text: 'Write the attributes, a space, then the path regex.' })
  expect(parseFieldRules('text a\n\nbad').problem?.line).toBe(3)
})

test('two lines with the same path stay two rules and the text round-trips', () => {
  const t = 'text a$\nenabled a$'
  const rules = parseFieldRules(t).rules
  expect(rules).toHaveLength(2)
  expect(formatFieldRules(rules)).toBe(t)
})

test('a rule without attributes or a string path does not break the format', () => {
  const rules = [{ path: 'x$' }, null, 5, { attributes: ['text'] }, { path: 'y$', attributes: ['text', 3] }] as unknown
  expect(formatFieldRules(rules)).toBe(' x$\ntext y$')
  expect(formatFieldRules(null)).toBe('')
})

test('a first token that ends with a comma is a problem', () => {
  const r = parseFieldRules('text, enabled #x$')
  expect(r.problem).toEqual({ line: 1, text: 'Write the attributes without a space after a comma.' })
  expect(r.rules).toEqual([])
})
