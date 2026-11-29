import { expect, test } from 'vitest'
import { parseDiffLine } from './diffLine.ts'

test('splitsAChangedLine', () => {
  expect(parseDiffLine('CHANGED [Demo]/#demo.result .text: expected="Hello" actual="Merhaba"')).toEqual({
    path: '[Demo]/#demo.result',
    attr: 'text',
    expected: '"Hello"',
    actual: '"Merhaba"',
  })
})

test('anAttributeWithIndexes', () => {
  expect(parseDiffLine('CHANGED p .cells[0][1]: expected="tr" actual="de"')?.attr).toBe('cells[0][1]')
})

test('nullAndRowsValues', () => {
  expect(parseDiffLine('CHANGED p .enabled: expected=<null> actual=false')).toMatchObject({ expected: '<null>', actual: 'false' })
  expect(parseDiffLine('CHANGED p .items: expected=3 rows actual=2 rows')).toMatchObject({ expected: '3 rows', actual: '2 rows' })
})

test('aPathWithSpacesAndDots', () => {
  expect(parseDiffLine('CHANGED [My App]/#a .b .text: expected="x" actual="y"')).toMatchObject({ path: '[My App]/#a .b', attr: 'text' })
})

test('aValueWithLineBreaksStaysTogether', () => {
  expect(parseDiffLine('CHANGED p .text: expected="a\nb" actual="c\nd"')).toMatchObject({ expected: '"a\nb"', actual: '"c\nd"' })
})

test('otherLinesGiveNull', () => {
  expect(parseDiffLine('MISSING [Demo]/#old')).toBeNull()
  expect(parseDiffLine('UNEXPECTED [Demo]/#new')).toBeNull()
  expect(parseDiffLine('WARN something odd')).toBeNull()
  expect(parseDiffLine('WAIT_FOR #demo.status text ~ "done"')).toBeNull()
})

test('neverGuessesWhenAMarkerRepeats', () => {
  expect(parseDiffLine('CHANGED p .text: expected="a actual=b" actual="c"')).toBeNull()
  expect(parseDiffLine('CHANGED p .text: expected="a: expected=b" actual="c"')).toBeNull()
  expect(parseDiffLine('CHANGED p .text: expected="a" actual="c" actual="d"')).toBeNull()
})

test('brokenChangedLinesGiveNull', () => {
  expect(parseDiffLine('CHANGED p text: expected=1 actual=2')).toBeNull()
  expect(parseDiffLine('CHANGED p .text: actual=2 expected=1')).toBeNull()
  expect(parseDiffLine('CHANGED p .text: expected=1')).toBeNull()
  expect(parseDiffLine('CHANGED  .text: expected=1 actual=2')).toBeNull()
})
