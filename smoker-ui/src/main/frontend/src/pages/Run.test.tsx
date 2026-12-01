import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { detail, json, mockApi, open, RUN_ID, runDetail, runScenarioRow } from '../test-utils.tsx'
import type { RunDetail } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

function run(d: RunDetail) {
  mockApi({ '/api/v1/sessions/s': () => json(detail()), [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(d) })
  open(`/sessions/s/runs/${RUN_ID}`)
}

const failed = runScenarioRow('orders-create', {
  status: 'FAIL',
  firstFailedStep: { id: 's004', name: 'greet', differences: 3, logHits: 1 },
})
const passed = ['about', 'chat', 'clock'].map((k) => runScenarioRow(k))

test('titleNamesTheFailedScenarios', async () => {
  const scenarios = [failed, ...passed, ...Array.from({ length: 8 }, (_, i) => runScenarioRow(`p${i}`))]
  run(runDetail({}, scenarios))
  expect(await screen.findByRole('heading', { level: 1, name: '1 of 12 scenarios failed' })).toBeInTheDocument()
})

test('titleSaysAllPassed', async () => {
  run(runDetail({}, Array.from({ length: 12 }, (_, i) => runScenarioRow(`p${i}`))))
  expect(await screen.findByRole('heading', { level: 1, name: 'All 12 scenarios passed' })).toBeInTheDocument()
})

test('titleForOneAndForNoScenario', async () => {
  run(runDetail({}, [runScenarioRow('a')]))
  expect(await screen.findByRole('heading', { level: 1, name: 'The scenario passed' })).toBeInTheDocument()
})

test('titleForNoScenario', async () => {
  run(runDetail({}, []))
  expect(await screen.findByRole('heading', { level: 1, name: 'No scenario ran' })).toBeInTheDocument()
})

test('titleCountsTheScenariosWithoutGolden', async () => {
  const scenarios = [runScenarioRow('a', { status: 'NO_GOLDEN' }), runScenarioRow('b', { status: 'NO_GOLDEN' }), ...Array.from({ length: 10 }, (_, i) => runScenarioRow(`p${i}`))]
  run(runDetail({}, scenarios))
  expect(await screen.findByRole('heading', { level: 1, name: '12 scenarios, 2 without golden' })).toBeInTheDocument()
  const link = screen.getAllByRole('link', { name: /^No golden/ })
  expect(link).toHaveLength(2)
})

test('aFailedScenarioIsARowWithItsFirstFailedStepAndReason', async () => {
  run(runDetail({}, [failed, ...passed]))
  const row = await screen.findByRole('link', { name: /orders-create/ })
  expect(row).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/orders-create`)
  expect(row).toHaveClass('row--fail')
  expect(row).toHaveTextContent('s004 greet · 3 differences')
})

test('reasonIsTheLogHitsOrTheFirstLineOfTheError', async () => {
  run(
    runDetail({}, [
      runScenarioRow('a', { status: 'FAIL', firstFailedStep: { id: 's001', name: 'x', differences: 0, logHits: 2 } }),
      runScenarioRow('b', { status: 'ERROR', error: 'boom\n\tat Foo.bar' }),
      runScenarioRow('h', { status: 'HANG', steps: 2 }),
    ]),
  )
  await screen.findByRole('heading', { level: 1, name: '3 of 3 scenarios failed' })
  const link = (key: string) => screen.getAllByRole('link').find((l) => l.getAttribute('href')?.endsWith(`/${key}`)) as HTMLElement
  expect(link('a')).toHaveTextContent('s001 x · 2 log hits')
  const b = link('b')
  expect(b).toHaveTextContent('boom')
  expect(b).not.toHaveTextContent('Foo.bar')
})

test('passedScenariosAreInOneClosedFold', async () => {
  run(runDetail({}, [failed, ...passed]))
  const summary = await screen.findByText('3 passed')
  const fold = summary.closest('details') as HTMLDetailsElement
  expect(fold.open).toBe(false)
  const about = within(fold).getByRole('link', { name: /about/ })
  expect(about).toHaveAttribute('href', `/sessions/s/runs/${RUN_ID}/about`)
  expect(about).not.toBeVisible()
  expect(summary.closest('summary')).toHaveTextContent('Show')
  await userEvent.click(summary)
  expect(fold.open).toBe(true)
  expect(about).toBeVisible()
  expect(fold.querySelector('summary')).toHaveTextContent('Hide')
})

test('aNoGoldenScenarioIsARowOutsideTheFold', async () => {
  run(runDetail({}, [runScenarioRow('fresh', { status: 'NO_GOLDEN' }), ...passed]))
  const row = await screen.findByRole('link', { name: /fresh/ })
  expect(row.closest('details')).toBeNull()
})

test('noResultShowsTheHint', async () => {
  run(runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 0, status: 'NO_RESULT', total: 0, failed: 0 } }, []))
  expect(await screen.findByRole('heading', { level: 1, name: 'No result' })).toBeInTheDocument()
  expect(screen.getByText('The run has no result. If it has a log, the end of it shows below.')).toBeInTheDocument()
})

test('runDetailsAreInAFold', async () => {
  run(
    runDetail(
      { javaVersion: '1.8.0_341', os: 'Windows 11', locale: 'en-US', timeZone: 'UTC', applicationStarts: 1, summary: { id: RUN_ID, label: 'nightly', startedAt: 1, finishedAt: 2, status: 'PASS', total: 1, failed: 0 }, commandErrors: ['before: exit 1'] },
      [runScenarioRow('a')],
    ),
  )
  const summary = await screen.findByText('Run details')
  const fold = summary.closest('details') as HTMLDetailsElement
  expect(fold.open).toBe(false)
  for (const text of ['1.8.0_341', 'Windows 11', 'en-US', 'UTC', 'nightly', 'before: exit 1']) expect(fold).toHaveTextContent(text)
  expect(within(fold).getByText('Application starts').nextSibling).toHaveTextContent('1')
  expect(fold).not.toHaveTextContent('Look and feel')
})

test('breadcrumbEndsWithTheTimeOfTheRun', async () => {
  run(runDetail({}, [runScenarioRow('a')]))
  await screen.findByRole('heading', { level: 1, name: 'The scenario passed' })
  const nav = screen.getByRole('navigation', { name: 'Breadcrumb' })
  expect(within(nav).getAllByRole('link', { name: 'Runs' })[0]).toHaveAttribute('href', '/sessions/s/runs')
  expect(within(nav).getByText('15 Jan 2024 09:30')).toHaveAttribute('aria-current', 'page')
  expect(screen.queryByRole('navigation', { name: 'p2.product' })).toBeNull()
})

test('aFailedLoadOfTheRunShowsTheFailureOnThePage', async () => {
  mockApi({ '/api/v1/sessions/s': () => json(detail()), [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json({ error: 'run: result.json is not readable' }, 500) })
  open(`/sessions/s/runs/${RUN_ID}`)
  expect(await screen.findByRole('alert')).toHaveTextContent('run: result.json is not readable')
})

test('twoScenariosWithTheSameNameOpenTheirOwnKey', async () => {
  run(runDetail({}, [runScenarioRow('login', { name: 'Login', status: 'FAIL' }), runScenarioRow('login#2', { name: 'Login', status: 'FAIL' })]))
  const rows = await screen.findAllByRole('link', { name: /Login/ })
  expect(rows.map((r) => r.getAttribute('href'))).toEqual([`/sessions/s/runs/${RUN_ID}/login`, `/sessions/s/runs/${RUN_ID}/login%232`])
})

test('aFirstFailedStepWithoutANameShowsTheIdAndNeverUndefined', async () => {
  run(runDetail({}, [runScenarioRow('a', { status: 'FAIL', name: undefined, firstFailedStep: { id: 's004', differences: 3, logHits: 0 } })]))
  const link = await screen.findByRole('link', { name: /s004/ })
  expect(link).toHaveTextContent('s004 · 3 differences')
  expect(link).toHaveTextContent(/^Faileda/)
  expect(document.body).not.toHaveTextContent('undefined')
})

test('runDetailsShowTheRunFolderName', async () => {
  const user = userEvent.setup()
  run(runDetail({}, [runScenarioRow('a')]))
  await user.click(await screen.findByText('Run details'))
  const row = screen.getByText('Run folder').closest('div')
  expect(row).toHaveTextContent(RUN_ID)
})

test('aRunWithoutAResultShowsTheCliOutput', async () => {
  run(
    runDetail({
      summary: { id: RUN_ID, startedAt: 1, finishedAt: 0, status: 'NO_RESULT', total: 0, failed: 0 },
      cliOutput: 'suite: broken\n\tat Suite.read',
    }, []),
  )
  const heading = await screen.findByRole('heading', { level: 1, name: 'No result' })
  const output = screen.getByText(/suite: broken/)
  expect(output.tagName).toBe('PRE')
  expect(output).toHaveClass('longtext', 'scroll')
  expect(output).toHaveAttribute('tabindex', '0')
  expect(output).toHaveAccessibleName('End of the log of the run')
  expect(heading.compareDocumentPosition(output) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

test('aRunWithoutAResultAndWithoutOutputShowsNoPre', async () => {
  run(runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 0, status: 'NO_RESULT', total: 0, failed: 0 } }, []))
  await screen.findByRole('heading', { level: 1, name: 'No result' })
  expect(document.querySelector('pre')).toBeNull()
})

test('aStoppedRunShowsStopped', async () => {
  run(
    runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 5000, status: 'ERROR', total: 3, failed: 2, stopped: true } }, [
      runScenarioRow('a'),
      runScenarioRow('b', { status: 'ERROR', error: 'run stopped by the user' }),
      runScenarioRow('c', { status: 'ERROR', error: 'not run: the run was stopped' }),
    ]),
  )
  expect(await screen.findByRole('heading', { level: 1, name: 'Stopped' })).toBeInTheDocument()
  const rowOf = (key: string) => screen.getAllByRole('link').find((l) => l.getAttribute('href')?.endsWith(`/${key}`)) as HTMLElement
  expect(rowOf('b')).toHaveTextContent('run stopped by the user')
  expect(rowOf('c')).toHaveTextContent('not run: the run was stopped')
})
