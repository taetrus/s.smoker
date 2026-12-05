import { expect, test } from 'vitest'
import { withoutPrefix } from './text.ts'

test.each([
  ['approve: a newer run of this scenario exists', 'a newer run of this scenario exists'],
  ['record: a recording is in progress', 'a recording is in progress'],
  ['run: a run is in progress', 'a run is in progress'],
  ['ui: settings.json was not readable', 'settings.json was not readable'],
  ['approve: step s001: no golden', 'step s001: no golden'],
  ['scenario: the file changed on the disk. Load the page again.', 'the file changed on the disk. Load the page again.'],
  ['scenario: no scenario x', 'no scenario x'],
])('withoutPrefix removes a server prefix: %s', (text, shown) => {
  expect(withoutPrefix(text)).toBe(shown)
})

test.each(['Scenario: x', 'no step s001 in scenario a', 'Approve: x', 'approve:x', ''])('withoutPrefix keeps another text: %s', (text) => {
  expect(withoutPrefix(text)).toBe(text)
})
