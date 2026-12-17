import { expect, test } from 'vitest'
import type { FieldProblem, ScenarioEdit, StepTree } from '../types.ts'
import { type Draft, draftOf, insertAfter, problemsOf, remove } from './scenarioEdit.ts'

const step = (id: string): StepTree => ({ id, name: `name ${id}`, action: { type: 'CLICK', locator: { name: `demo.${id}` } } })

function draft(): Draft {
  const edit: ScenarioEdit = {
    version: 'v1',
    scenario: { name: 'Orders', steps: [step('s001'), step('s002'), step('s003')] },
    golden: [],
    canSave: true,
  }
  return draftOf(edit)
}
const uidOf = (d: Draft, id: string) => d.rows.find((r) => r.step.id === id)!.uid

test('noProblemGivesEmptyPlaces', () => {
  const out = problemsOf(draft(), [])
  expect(out.byRow.size).toBe(0)
  expect(out.other).toEqual([])
  expect(out.limits).toEqual({})
  expect(out.fields).toBeUndefined()
})

test('aProblemWithAStepIdGoesToTheRowOfThatStep', () => {
  const d = draft()
  const a: FieldProblem = { step: 's002', field: 'action.type', message: 'unknown' }
  const b: FieldProblem = { step: 's002', field: 'name', message: 'empty' }
  const out = problemsOf(d, [a, b])
  expect([...out.byRow.entries()]).toEqual([[uidOf(d, 's002'), [a, b]]])
  expect(out.other).toEqual([])
})

test('aProblemWithAnIndexCountsOnlyTheRowsThatAreNotRemoved', () => {
  let d = remove(draft(), 0) // s001 stays as a removed row: index 0 of the request is s002
  d = insertAfter(d, null, { name: 'new', action: { type: 'CLICK' } }) // the new step without id is index 0
  const p: FieldProblem = { index: 0, field: 'action.locator', message: 'missing' }
  const q: FieldProblem = { index: 1, field: 'name', message: 'empty' }
  const out = problemsOf(d, [p, q])
  const newUid = d.rows.find((r) => r.origin === undefined)!.uid
  expect(out.byRow.get(newUid)).toEqual([p])
  expect(out.byRow.get(uidOf(d, 's002'))).toEqual([q])
  expect(out.byRow.has(uidOf(d, 's001'))).toBe(false)
})

test('aStepIdThatNoRowHasDoesNotUseTheIndex', () => {
  const p: FieldProblem = { step: 's999', index: 0, field: 'name', message: 'unknown step' }
  const out = problemsOf(draft(), [p])
  expect(out.byRow.size).toBe(0)
  expect(out.other).toEqual([p])
})

test('anIndexOutsideTheListGoesToTheListOfThePage', () => {
  const p: FieldProblem = { index: 7, field: 'steps', message: 'too far' }
  expect(problemsOf(draft(), [p]).other).toEqual([p])
})

test('onlyTheFirstProblemOfTheFieldRulesGivesTheText', () => {
  const out = problemsOf(draft(), [
    { field: 'ignore.fields[0].path', message: 'not a regex' },
    { field: 'ignore.fields[1]', message: 'no attributes' },
  ])
  expect(out.fields).toBe('ignore.fields[0].path: not a regex')
  expect(out.other).toEqual([])
})

test('aProblemOfALimitGoesToItsFieldAndTheLastWins', () => {
  const out = problemsOf(draft(), [
    { field: 'quietMs', message: 'first' },
    { field: 'quietMs', message: 'second' },
    { field: 'stepTimeoutMs', message: 'too small' },
    { field: 'startupTimeoutMs', message: 'not a number' },
  ])
  expect(out.limits).toEqual({ quietMs: 'second', stepTimeoutMs: 'too small', startupTimeoutMs: 'not a number' })
  expect(out.other).toEqual([])
})

test('anOtherProblemGoesToTheListOfThePageInItsOrder', () => {
  const a: FieldProblem = { field: 'description', message: 'too long' }
  const b: FieldProblem = { field: 'ignore.paths', message: 'bad' }
  const out = problemsOf(draft(), [a, b])
  expect(out.other).toEqual([a, b])
  expect(out.limits).toEqual({})
  expect(out.fields).toBeUndefined()
})
