import { screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { json, mockApi, open, stubEventSource } from '../test-utils.tsx'

/*
 * The contract of the server (PR 4): the samples in this folder are real answers of the server, written by
 * `UiApiTest.theAnswersHaveTheShapeOfTheContractSamples`, which also fails when an answer changes its shape. Here each
 * page renders from them. A renamed or removed key then fails a test on one of the two sides.
 */
const samples = import.meta.glob<unknown>('./*.json', { eager: true, import: 'default' })
const sample = (name: string) => {
  const s = samples[`./${name}.json`]
  if (s === undefined) throw new Error(`no sample ${name}`)
  return s
}

const API = '/api/v1/sessions'
const answers = (): Record<string, () => Response> => ({
  [API]: () => json(sample('sessions')),
  [`${API}/s1`]: () => json(sample('session')),
  [`${API}/s1/runs`]: () => json(sample('runs')),
  [`${API}/s1/runs/r%201`]: () => json(sample('run')),
  [`${API}/s1/runs/r%201/scenarios/a`]: () => json(sample('runScenario')),
  [`${API}/s1/scenarios`]: () => json(sample('scenarios')),
  [`${API}/s1/scenarios/a`]: () => json(sample('scenario')),
  [`${API}/s1/scenarios/a/edit`]: () => json(sample('edit')),
})

beforeEach(() => {
  stubEventSource()
})
afterEach(() => vi.unstubAllGlobals())

it('the session list renders from the sample', async () => {
  mockApi(answers())
  open('/')
  expect(await screen.findByRole('heading', { name: 'S1' })).toBeInTheDocument()
})

it('the workplace renders from the samples', async () => {
  const fetchMock = mockApi(answers())
  open('/sessions/s1')
  expect(await screen.findByText('4 passed', { exact: false })).toBeInTheDocument()
  expect(await screen.findByRole('region', { name: 'Runs' })).toHaveTextContent('0/4')
  expect(fetchMock).toHaveBeenCalledWith(`${API}/s1/runs/r%201`, expect.anything())
})

it('the run workbench renders from the samples', async () => {
  mockApi(answers())
  open('/sessions/s1/runs/r%201')
  expect((await screen.findAllByText('a b#c%')).length).toBeGreaterThan(0)
})

it('the scenario workbench renders from the samples', async () => {
  mockApi(answers())
  open('/sessions/s1/scenarios/a')
  // The scenario files of the sample are named "Name"; the step is "step s001".
  expect(await screen.findByRole('heading', { level: 1, name: 'Name' })).toBeInTheDocument()
  expect(screen.getByText('step s001')).toBeInTheDocument()
})

it('the scenario editor renders from the samples', async () => {
  mockApi(answers())
  open('/sessions/s1/scenarios/a/edit')
  expect(await screen.findByRole('region', { name: 'Name · edit' })).toBeInTheDocument()
  expect(screen.getByText('CLICK demo.go', { exact: false })).toBeInTheDocument()
})
