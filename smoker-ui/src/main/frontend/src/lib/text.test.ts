import { expect, test } from 'vitest'
import { buildName, originText, withoutPrefix } from './text.ts'

test.each([
  ['approve: a newer run of this scenario exists', 'a newer run of this scenario exists'],
  ['record: a recording is in progress', 'a recording is in progress'],
  ['run: a run is in progress', 'a run is in progress'],
  ['rename: the scenario gamma exists', 'the scenario gamma exists'],
  ['duplicate: the file gamma.json exists', 'the file gamma.json exists'],
  ['delete: the last scenario of the suite cannot be deleted', 'the last scenario of the suite cannot be deleted'],
  ['skip: the reset scenario cannot be skipped', 'the reset scenario cannot be skipped'],
  ['ui: settings.json was not readable', 'settings.json was not readable'],
  ['session: no session.json and no suite.json in /w/x', 'no session.json and no suite.json in /w/x'],
  ['names: no lint data. Record a scenario or run the session.', 'no lint data. Record a scenario or run the session.'],
  ['undo: no change to take back', 'no change to take back'],
  ['settings: the theme must be system, dark or light', 'the theme must be system, dark or light'],
  ['lint: cannot read the baseline x', 'cannot read the baseline x'],
  ['approve: step s001: no golden', 'step s001: no golden'],
  ['scenario: the file changed on the disk. Load the page again.', 'the file changed on the disk. Load the page again.'],
  ['scenario: no scenario x', 'no scenario x'],
])('withoutPrefix removes a server prefix: %s', (text, shown) => {
  expect(withoutPrefix(text)).toBe(shown)
})

test.each(['Scenario: x', 'no step s001 in scenario a', 'Approve: x', 'approve:x', ''])('withoutPrefix keeps another text: %s', (text) => {
  expect(withoutPrefix(text)).toBe(text)
})

test.each([
  ['ui', 'UI'],
  ['pipeline 1', 'pipeline 1'],
  [undefined, ''],
])('originText of %s is %s', (origin, text) => {
  expect(originText(origin)).toBe(text)
})

test.each([
  ['D:\\builds\\p2\\4712', '4712'],
  ['/b/current', 'current'],
  ['/b/current/', 'current'],
  [undefined, ''],
])('buildName of %s is %s', (path, name) => {
  expect(buildName(path)).toBe(name)
})
