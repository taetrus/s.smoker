import { expect, test } from 'vitest'
import type { ScenarioEdit, StepTree } from '../types.ts'
import { bodyOf, canEdit, draftOf, insertAfter, isChanged, markOf, move, remove, replaceStep, restore } from './scenarioEdit.ts'

const step = (id: string, extra: Record<string, unknown> = {}): StepTree => ({
  id,
  name: `name ${id}`,
  action: { type: 'CLICK', locator: { name: `demo.${id}` } },
  ...extra,
})

function edit(steps: StepTree[] = [step('s001'), step('s002'), step('s003')]): ScenarioEdit {
  return {
    version: 'v1',
    scenario: { name: 'Orders', description: 'old', startupTimeoutMs: 30000, quietMs: 300, stepTimeoutMs: 5000, ignore: { paths: ['a'], attributes: [], valuePatterns: [], fields: [] }, steps },
    golden: ['s001', 's002', 's003'],
    canSave: true,
  }
}
const ids = (d: ReturnType<typeof draftOf>) => d.rows.map((r) => r.step.id)
const uidOf = (d: ReturnType<typeof draftOf>, id: string) => d.rows.find((r) => r.step.id === id)!.uid

test('moveSwapsTwoRowsAndSkipsARemovedRow', () => {
  let d = draftOf(edit())
  d = move(d, uidOf(d, 's001'), 1)
  expect(ids(d)).toEqual(['s002', 's001', 's003'])
  d = remove(d, uidOf(d, 's003'))
  d = move(d, uidOf(d, 's001'), 1) // s003 is removed: nothing to pass, so nothing moves
  expect(ids(d)).toEqual(['s002', 's001', 's003'])
  d = restore(d, uidOf(d, 's003'))
  d = remove(d, uidOf(d, 's001'))
  d = move(d, uidOf(d, 's002'), 1) // s001 is removed: s002 swaps with the next live row, s003
  expect(ids(d)).toEqual(['s003', 's001', 's002'])
  const e = draftOf(edit([step('s001'), step('s002'), step('s003')]))
  const r = remove(e, uidOf(e, 's002'))
  expect(ids(move(r, uidOf(r, 's001'), 1))).toEqual(['s003', 's002', 's001'])
})

test('aMovedRowHasTheMarkMovedAndSoHasTheRowItPassed', () => {
  let d = draftOf(edit())
  d = move(d, uidOf(d, 's001'), 1)
  expect(d.rows.map((r) => markOf(d, r))).toEqual(['moved', 'moved', null])
  d = move(d, uidOf(d, 's001'), -1)
  expect(d.rows.map((r) => markOf(d, r))).toEqual([null, null, null])
})

test('removeAndRestore', () => {
  let d = draftOf(edit())
  d = remove(d, uidOf(d, 's002'))
  expect(d.rows).toHaveLength(3)
  expect(d.rows[1].removed).toBe(true)
  expect(bodyOf(d, false).scenario.steps.map((s) => s.id)).toEqual(['s001', 's003'])
  d = restore(d, uidOf(d, 's002'))
  expect(d.rows[1].removed).toBe(false)
  expect(isChanged(d)).toBe(false)
})

test('aNewRowThatIsRemovedGoesAway', () => {
  let d = draftOf(edit())
  d = insertAfter(d, uidOf(d, 's001'), { name: 'x', action: { type: 'WAIT', value: '1' } })
  expect(d.rows).toHaveLength(4)
  expect(markOf(d, d.rows[1])).toBe('new')
  d = remove(d, d.rows[1].uid)
  expect(d.rows).toHaveLength(3)
  expect(isChanged(d)).toBe(false)
})

test('insertAfterNullGoesToTheStart', () => {
  let d = draftOf(edit())
  d = insertAfter(d, null, { action: { type: 'WAIT', value: '1' } })
  expect(d.rows[0].origin).toBeUndefined()
  expect(d.rows).toHaveLength(4)
})

test('aChangedNameGivesTheMarkChanged', () => {
  let d = draftOf(edit())
  d = replaceStep(d, uidOf(d, 's002'), { ...d.rows[1].step, name: 'other' })
  expect(d.rows.map((r) => markOf(d, r))).toEqual([null, 'changed', null])
  expect(isChanged(d)).toBe(true)
})

test('isChangedIsFalseAfterAChangeAndItsReverse', () => {
  let d = draftOf(edit())
  expect(isChanged(d)).toBe(false)
  const original = d.rows[0].step
  d = replaceStep(d, d.rows[0].uid, { ...original, name: 'other' })
  expect(isChanged(d)).toBe(true)
  d = replaceStep(d, d.rows[0].uid, { ...original })
  expect(isChanged(d)).toBe(false)
  d = move(d, d.rows[0].uid, 1)
  d = move(d, d.rows[1].uid, -1)
  expect(isChanged(d)).toBe(false)
  d = { ...d, limits: { ...d.limits, quietMs: '301' } }
  expect(isChanged(d)).toBe(true)
  d = { ...d, limits: { ...d.limits, quietMs: '300' }, description: 'new' }
  expect(isChanged(d)).toBe(true)
})

test('bodyOfKeepsEachFieldOfAStepAndLeavesOutRemovedRows', () => {
  const odd = step('s002', { future: { a: [1, 2] }, action: { type: 'LEVITATE', locator: { x: 3, y: 4 }, extra: true } })
  let d = draftOf(edit([step('s001', { group: 'G' }), odd, step('s003')]))
  d = remove(d, uidOf(d, 's003'))
  d = move(d, uidOf(d, 's001'), 1)
  const body = bodyOf(d, true)
  expect(body.dryRun).toBe(true)
  expect(body.version).toBe('v1')
  expect(body.scenario.steps).toEqual([odd, step('s001', { group: 'G' })])
  expect(body.scenario.description).toBe('old')
  expect(body.scenario.startupTimeoutMs).toBe(30000)
  expect(body.scenario.quietMs).toBe(300)
  expect(body.scenario.stepTimeoutMs).toBe(5000)
  // The user did not change the ignore lists: the body has no ignore, so the file keeps its ignore object as it is.
  expect('ignore' in body.scenario).toBe(false)
})

test('anEmptiedIgnoreOfAFileThatHadItIsSent', () => {
  const d = draftOf(edit())
  const body = bodyOf({ ...d, ignore: { ...d.ignore, paths: '' } }, false)
  expect(body.scenario.ignore).toEqual({ paths: [], attributes: [], valuePatterns: [], fields: [] })
})

test('anUntouchedIgnoreWithAnUnknownFieldIsNotSent', () => {
  const e = edit()
  e.scenario.ignore = { paths: ['a'], attributes: [], valuePatterns: [], fields: [], future: 'k' }
  let d = draftOf(e)
  d = move(d, uidOf(d, 's001'), 1)
  expect('ignore' in bodyOf(d, false).scenario).toBe(false)
})

test('bodyOfLeavesOutAnEmptyDescriptionAndBlankIgnoreLines', () => {
  const e = edit()
  delete e.scenario.description
  const d = draftOf(e)
  const body = bodyOf({ ...d, ignore: { ...d.ignore, paths: 'a\n\n b \n' } }, false)
  expect('description' in body.scenario).toBe(false)
  expect(body.scenario.ignore?.paths).toEqual(['a', 'b'])
})

test('aFileWithoutLimitsAndIgnoreGetsNoneOfThemFromAMove', () => {
  const e = edit()
  delete e.scenario.startupTimeoutMs
  delete e.scenario.quietMs
  delete e.scenario.stepTimeoutMs
  delete e.scenario.ignore
  let d = draftOf(e)
  d = move(d, uidOf(d, 's001'), 1)
  const keys = Object.keys(bodyOf(d, false).scenario)
  for (const k of ['startupTimeoutMs', 'quietMs', 'stepTimeoutMs', 'ignore']) expect(keys).not.toContain(k)
  d = { ...d, limits: { ...d.limits, quietMs: '500' } }
  expect(bodyOf(d, false).scenario.quietMs).toBe(500)
  expect('startupTimeoutMs' in bodyOf(d, false).scenario).toBe(false)
})

test('aLimitWithTrailingBlanksIsNoChange', () => {
  const d = draftOf(edit())
  expect(isChanged({ ...d, limits: { ...d.limits, quietMs: '300 ' } })).toBe(false)
})

test('bodyOfGivesNoIdToANewStep', () => {
  let d = draftOf(edit())
  d = insertAfter(d, null, { id: 's099', name: 'x', action: { type: 'WAIT', value: '1' } })
  expect('id' in bodyOf(d, false).scenario.steps[0]).toBe(false)
})

test('canEditIsFalseForAnUnknownTypeAndForXAndY', () => {
  expect(canEdit(step('s001'))).toBe(true)
  expect(canEdit({ action: { type: 'WAIT', value: '5' } })).toBe(true)
  expect(canEdit({ action: { type: 'LEVITATE' } })).toBe(false)
  expect(canEdit({ action: { type: 'CLICK', locator: { x: 1, y: 2 } } })).toBe(false)
  expect(canEdit({ action: { type: 'CLICK', locator: { name: 'a', y: 2 } } })).toBe(false)
})

test('a field rule without attributes in the file does not stop the editor', () => {
  const e = edit()
  e.scenario.ignore = { paths: [], attributes: [], valuePatterns: [], fields: [{ path: 'x$' }, null] as unknown as [] }
  expect(draftOf(e).ignore.fields).toBe(' x$')
})
