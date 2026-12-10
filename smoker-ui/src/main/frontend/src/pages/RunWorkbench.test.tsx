import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { detail, json, open, RUN_ID, runDetail, runScenarioRow } from '../test-utils.tsx'
import type { RunDetail, RunStepEntry } from '../types.ts'

afterEach(() => {
  vi.unstubAllGlobals()
  delete (Element.prototype as { scrollIntoView?: unknown }).scrollIntoView
})

const base = `/sessions/s/runs/${RUN_ID}`

const step = (id: string, extra: Partial<RunStepEntry> = {}): RunStepEntry => ({
  id, name: `name ${id}`, action: `CLICK #${id}`, status: 'PASS', durationMs: 700, differences: 0, logHits: 0, ...extra,
})

/** The API of a run: the session, the run, and a failed step for each step address. Other answers come from `extra`. */
function api(run: RunDetail, extra: Record<string, () => Response> = {}) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const key = init?.method && init.method !== 'GET' ? `${init.method} ${url}` : url
    if (extra[key]) return Promise.resolve(extra[key]())
    if (url === '/api/v1/sessions/s') return Promise.resolve(json(detail()))
    if (url === `/api/v1/sessions/s/runs/${RUN_ID}`) return Promise.resolve(json(run))
    const m = /\/runs\/[^/]+\/scenarios\/[^/]+\/steps\/([^/]+)$/.exec(url)
    if (m) {
      const id = decodeURIComponent(m[1])
      return Promise.resolve(json({ id, status: 'FAIL', durationMs: 1, differences: ['MISSING [x]/#y'], logHits: [], approve: { state: 'none' }, canIgnore: false }))
    }
    return Promise.resolve(json({ error: `no answer for ${key}` }, 404))
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

function workbench(run: RunDetail, path = base, extra: Record<string, () => Response> = {}) {
  const fetchMock = api(run, extra)
  const router = open(path)
  return { router, fetchMock }
}

const greet = runScenarioRow('greet', {
  status: 'FAIL',
  steps: 5,
  firstFailedStep: { id: 's003', differences: 1, logHits: 0 },
  stepList: [step('s001'), step('s002'), step('s003', { status: 'FAIL', differences: 1 }), step('s004'), step('s005')],
})
const log = runScenarioRow('log', {
  status: 'FAIL',
  steps: 3,
  firstFailedStep: { id: 's002', differences: 0, logHits: 1 },
  stepList: [step('s001'), step('s002', { status: 'FAIL', logHits: 1 }), step('s003')],
})
const locale = runScenarioRow('locale', { status: 'NO_GOLDEN', steps: 2, stepList: [step('s001', { status: 'NO_GOLDEN' }), step('s002', { status: 'NO_GOLDEN' })] })
const passed = ['table', 'wait', 'recorder'].map((k) => runScenarioRow(k, { steps: 2, stepList: [step('s001'), step('s002')] }))
const failedRun = runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 14_201, status: 'FAIL', total: 6, failed: 2 } }, [...passed, locale, greet, log])

const path = (router: ReturnType<typeof open>) => decodeURIComponent(router.state.location.pathname)
const scenarios = () => screen.getByRole('navigation', { name: 'Scenarios' })
const steps = () => screen.getByRole('navigation', { name: 'Steps' })

it('opens a failed run on its first failed step', async () => {
  const { router } = workbench(failedRun)
  expect(await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe(`${base}/greet/s003`)
  expect(router.state.historyAction).toBe('REPLACE')
  expect(screen.getByRole('region', { name: /^Run · / })).toBeInTheDocument()
  expect(screen.getByRole('region', { name: 'greet · 5 steps' })).toBeInTheDocument()
  // The heads of panels 1 and 2 are labels: the h1 of panel 3 is the first heading (audit 2026-12-06).
  expect(screen.getAllByRole('heading')[0].tagName).toBe('H1')
  expect(within(scenarios()).getByRole('link', { name: /greet/ })).toHaveAttribute('aria-current', 'true')
  expect(within(steps()).getByRole('link', { name: /s003/ })).toHaveAttribute('aria-current', 'true')
  const verdict = screen.getByText('2 failed')
  expect(verdict).toHaveClass('verdict--fail')
  expect(verdict.parentElement).toHaveTextContent('1 no golden · 3 passed · 14.2 s')
})

it('orders the scenarios failed, no golden, passed with their values', async () => {
  workbench(failedRun)
  await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })
  const rows = within(scenarios()).getAllByRole('link')
  expect(rows.map((r) => r.querySelector('.r__name')?.textContent)).toEqual(['greet', 'log', 'locale', 'table', 'wait', 'recorder'])
  expect(rows.map((r) => r.querySelector('.r__value')?.textContent)).toEqual(['s003 · 1 difference', 's002 · 1 log hit', 'no golden', '2 steps', '2 steps', '2 steps'])
  expect(rows[0].closest('li')).toHaveClass('r--fail')
  expect(rows[3].closest('li')).toHaveClass('r--quiet')
  expect(rows[0]).toHaveTextContent(/^Failed|greet/)
  expect(rows[0].querySelector('[data-mark="cross"]')).not.toBeNull()
})

it('opens a passed run on its first scenario', async () => {
  const { router } = workbench(runDetail({}, passed))
  expect(await screen.findByRole('heading', { level: 1, name: 'table' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe(`${base}/table`)
  expect(router.state.historyAction).toBe('REPLACE')
  expect(document.querySelector('.verdict b')).toHaveTextContent(/^Passed$/)
  expect(document.querySelector('.verdict b')).toHaveClass('verdict--plain')
  expect(screen.getByRole('button', { name: 'Next failure' })).toBeDisabled()
})

it('a click on a scenario selects its first failed step', async () => {
  const { router } = workbench(failedRun)
  await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })
  const row = within(scenarios()).getByRole('link', { name: /log/ })
  expect(row).toHaveAttribute('href', `${base}/log/s002`)
  await userEvent.click(row)
  expect(await screen.findByRole('heading', { level: 1, name: 's002 · 1 difference' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe(`${base}/log/s002`)
  expect(within(scenarios()).getByRole('link', { name: /table/ })).toHaveAttribute('href', `${base}/table`)
})

it('a click on a step selects it', async () => {
  const { router } = workbench(failedRun)
  await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })
  await userEvent.click(within(steps()).getByRole('link', { name: /s004/ }))
  expect(await screen.findByRole('heading', { level: 1, name: 's004 · 1 difference' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe(`${base}/greet/s004`)
})

it('Next failure and the key J go to the next failed step over scenarios; K goes back', async () => {
  const { router } = workbench(failedRun)
  await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })
  const next = screen.getByRole('button', { name: 'Next failure' })
  expect(next).toHaveAttribute('aria-keyshortcuts', 'J')
  await userEvent.click(next)
  await waitFor(() => expect(router.state.location.pathname).toBe(`${base}/log/s002`))
  expect(router.state.historyAction).toBe('PUSH')
  await userEvent.keyboard('k')
  await waitFor(() => expect(router.state.location.pathname).toBe(`${base}/greet/s003`))
  await userEvent.keyboard('j')
  await waitFor(() => expect(router.state.location.pathname).toBe(`${base}/log/s002`))
  expect(await screen.findByRole('region', { name: 'log · 3 steps' })).toBeInTheDocument()
})

it('the key J does nothing in a field and with Ctrl', async () => {
  const { router } = workbench(failedRun)
  await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })
  await userEvent.keyboard('{Control>}j{/Control}')
  await userEvent.keyboard('{Meta>}j{/Meta}')
  await userEvent.keyboard('{Shift>}J{/Shift}')
  expect(router.state.location.pathname).toBe(`${base}/greet/s003`)
  const field = document.createElement('input')
  document.body.append(field)
  field.focus()
  await userEvent.keyboard('j')
  field.remove()
  expect(router.state.location.pathname).toBe(`${base}/greet/s003`)
})

it('Next failure is disabled after the last failure', async () => {
  workbench(failedRun, `${base}/log/s002`)
  await screen.findByRole('heading', { level: 1, name: 's002 · 1 difference' })
  expect(screen.getByRole('button', { name: 'Next failure' })).toBeDisabled()
})

it('a step without an action shows its id only', async () => {
  const changed = runScenarioRow('greet', { status: 'FAIL', stepList: [step('s001', { name: undefined, action: undefined }), step('s002', { name: undefined }), step('s003')] })
  workbench(runDetail({}, [changed]), `${base}/greet`)
  await screen.findByRole('region', { name: /^greet · / })
  const rows = within(steps()).getAllByRole('link')
  expect(rows[0].querySelector('.r__id')).toHaveTextContent('s001')
  expect(rows[0].querySelector('.r__name')).toHaveTextContent(/^$/)
  expect(rows[1].querySelector('.r__name')).toHaveTextContent('CLICK #s002')
  expect(rows[1].querySelector('.r__name .mono')).not.toBeNull()
  expect(rows[2].querySelector('.r__name')).toHaveTextContent('name s003')
  expect(document.body).not.toHaveTextContent('undefined')
})

it('a key with a blank and a non-ASCII character is selected', async () => {
  const key = 'orders create ü'
  const e = encodeURIComponent(key)
  const orders = runScenarioRow(key, { status: 'FAIL', stepList: [step('s001', { status: 'FAIL' }), step('s 2', { status: 'FAIL' })] })
  const { router, fetchMock } = workbench(runDetail({}, [orders, runScenarioRow('other', { status: 'FAIL', stepList: [step('s001', { status: 'FAIL' })] })]))
  expect(await screen.findByRole('heading', { level: 1, name: 's001 · 1 difference' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe(`${base}/${e}/s001`)
  expect(within(scenarios()).getByRole('link', { name: /orders create ü/ })).toHaveAttribute('aria-current', 'true')
  expect(within(steps()).getByRole('link', { name: /s 2/ })).toHaveAttribute('href', `${base}/${e}/s%202`)
  await userEvent.keyboard('j')
  await waitFor(() => expect(router.state.location.pathname).toBe(`${base}/${e}/s%202`))
  expect(within(steps()).getByRole('link', { name: /s 2/ })).toHaveAttribute('aria-current', 'true')
  expect(fetchMock.mock.calls.map((c) => c[0])).toContain(`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/${e}/steps/s%202`)
  expect(path(router)).toBe(`${base}/${key}/s 2`)
})

it('two hundred steps render and the selected one is in view', async () => {
  const spy = vi.fn()
  Element.prototype.scrollIntoView = spy
  const many = Array.from({ length: 200 }, (_, i) => step(`s${String(i + 1).padStart(3, '0')}`, i === 149 ? { status: 'FAIL' } : {}))
  workbench(runDetail({}, [runScenarioRow('big', { status: 'FAIL', steps: 200, stepList: many })]))
  // 200 rows under the load of the full suite took more than the default 1 s on the Windows PC (2026-12-06)
  await screen.findByRole('heading', { level: 1, name: 's150 · 1 difference' }, { timeout: 10_000 })
  expect(within(steps()).getAllByRole('link')).toHaveLength(200)
  const selected = within(steps()).getByRole('link', { name: /s150/ })
  expect(selected).toHaveAttribute('aria-current', 'true')
  // the scroll is a passive effect: under load it can come after the commit that the query saw
  await waitFor(() => expect(spy.mock.contexts).toContain(selected.closest('li')), { timeout: 10_000 })
}, 15_000)

it('a scenario that did not run shows Not run and is not counted as failed', async () => {
  const run = runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 5001, status: 'ERROR', total: 3, failed: 2, stopped: true } }, [
    runScenarioRow('a', { stepList: [step('s001')] }),
    runScenarioRow('b', { status: 'ERROR', error: 'run stopped by the user', stepList: [step('s001')] }),
    runScenarioRow('c', { status: 'ERROR', error: 'not run: the run was stopped', notRun: true }),
  ])
  const { router } = workbench(run)
  expect(await screen.findByRole('heading', { level: 1, name: 'b' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe(`${base}/b`)
  expect(screen.getByText('Stopped')).toHaveClass('verdict--plain')
  expect(screen.getByText('Stopped').parentElement).toHaveTextContent('1 failed · 1 passed · 1 not run · 5.0 s')
  const c = within(scenarios()).getByRole('link', { name: /^c/ })
  expect(c).toHaveTextContent('Not run')
  expect(c.querySelector('[data-mark="ring"]')).not.toBeNull()
  expect(c.closest('li')).not.toHaveClass('r--fail')
  expect(within(scenarios()).getByRole('link', { name: /^b/ })).toHaveTextContent('run stopped by the user')
  expect(screen.getByRole('button', { name: 'Next failure' })).toBeDisabled()
})

it('a run without a result shows the alert and the CLI output', async () => {
  workbench(runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 0, status: 'NO_RESULT', total: 0, failed: 0 }, cliOutput: 'suite: broken\n\tat Suite.read' }, []))
  expect(await screen.findByText('The run has no result. If it has a log, the end of it shows below.')).toBeInTheDocument()
  expect(screen.getAllByText('No result').length).toBeGreaterThan(0)
  // no scenario: the head of panel 1 has no count `0` (WP-16 browser pass D-9)
  expect(document.querySelector('.p1 .ph .count')).toBeNull()
  const output = screen.getByText(/suite: broken/)
  expect(output.tagName).toBe('PRE')
  expect(output).toHaveAttribute('tabindex', '0')
  expect(output).toHaveAccessibleName('End of the log of the run')
  expect(screen.queryByRole('navigation', { name: 'Steps' })).toBeNull()
})

it('a run without a result and without output shows no pre', async () => {
  workbench(runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 0, status: 'NO_RESULT', total: 0, failed: 0 } }, []))
  await screen.findByText('The run has no result. If it has a log, the end of it shows below.')
  expect(document.querySelector('pre')).toBeNull()
})

it('a run with a result and no scenario says so', async () => {
  workbench(runDetail({}, []))
  expect(await screen.findByRole('heading', { level: 1, name: 'No scenario ran' })).toBeInTheDocument()
})

const approveRun = (approve: RunDetail['scenarios'][number]['approve']) =>
  runDetail({}, [runScenarioRow('orders', { status: 'NO_GOLDEN', steps: 4, approve, stepList: [step('s001', { status: 'NO_GOLDEN' }), step('s002', { status: 'NO_GOLDEN' }), step('s003', { status: 'NO_GOLDEN' }), step('s004')] })])

it('the scenario approve is below the steps, one time', async () => {
  workbench(approveRun({ state: 'open', steps: ['s001', 's002', 's003'] }), `${base}/orders`)
  const button = await screen.findByRole('button', { name: 'Approve 3 steps' })
  expect(screen.getAllByRole('button', { name: /^Approve/ })).toHaveLength(1)
  expect(steps().compareDocumentPosition(button) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  // no step is selected: the scenario approve is the primary action, with the text of what it writes
  expect(button).toHaveClass('btn--primary')
  expect(button).toHaveAccessibleDescription('Writes the golden file. You can take it back.')
})

it('with a selected step the step approve is the primary action and the scenario approve is plain', async () => {
  workbench(approveRun({ state: 'open', steps: ['s001', 's002', 's003'] }), `${base}/orders/s001`, {
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders/steps/s001`]: () =>
      json({ id: 's001', status: 'NO_GOLDEN', durationMs: 1, differences: [], logHits: [], approve: { state: 'open', steps: ['s001'] }, canIgnore: false }),
  })
  const step = await screen.findByRole('button', { name: 'Approve this step' })
  expect(step).toHaveClass('btn--primary')
  expect(step).toHaveAccessibleDescription('Writes the golden file. You can take it back.')
  const scenario = screen.getByRole('button', { name: 'Approve 3 steps' })
  expect(scenario).not.toHaveClass('btn--primary')
  expect(document.querySelectorAll('.btn--primary')).toHaveLength(1)
  // the question of the scenario approve: its confirm is plain, the step approve stays the one primary
  await userEvent.click(scenario)
  expect(screen.getByRole('button', { name: 'Approve' })).not.toHaveClass('btn--primary')
  expect(document.querySelectorAll('.btn--primary')).toHaveLength(1)
  expect(screen.getByRole('button', { name: 'Approve this step' })).toHaveClass('btn--primary')
})

it('the button for one step says step', async () => {
  workbench(approveRun({ state: 'open', steps: ['s001'] }), `${base}/orders`)
  expect(await screen.findByRole('button', { name: 'Approve 1 step' })).toBeInTheDocument()
})

it('the question lists the step ids and the shared JVM warning', async () => {
  workbench(approveRun({ state: 'open', steps: ['s001', 's002', 's003'], sharedJvm: true }), `${base}/orders`)
  await userEvent.click(await screen.findByRole('button', { name: 'Approve 3 steps' }))
  expect(screen.getByRole('group', { name: 'Make this state the golden of 3 steps: s001, s002, s003?' })).toHaveTextContent('This run used a shared JVM')
})

it('after the approve the workbench says Approved 3 steps and loads the run again', async () => {
  const { fetchMock } = workbench(approveRun({ state: 'open', steps: ['s001', 's002', 's003'] }), `${base}/orders`, {
    [`POST /api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders/approve`]: () => json({ approved: ['s001', 's002', 's003'], changed: [], warnings: [] }),
  })
  await userEvent.click(await screen.findByRole('button', { name: 'Approve 3 steps' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  expect(await screen.findByText('Approved 3 steps.')).toBeInTheDocument()
  await waitFor(() => expect(fetchMock.mock.calls.filter((c) => c[0] === `/api/v1/sessions/s/runs/${RUN_ID}`).length).toBeGreaterThan(1))
})

it('a 409 needs no approve shows no approved text and loads the run again', async () => {
  const { fetchMock } = workbench(approveRun({ state: 'open', steps: ['s001', 's002', 's003'] }), `${base}/orders`, {
    [`POST /api/v1/sessions/s/runs/${RUN_ID}/scenarios/orders/approve`]: () => json({ error: 'approve: step s001 needs no approve' }, 409),
  })
  await userEvent.click(await screen.findByRole('button', { name: 'Approve 3 steps' }))
  await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
  await waitFor(() => expect(fetchMock.mock.calls.filter((c) => c[0] === `/api/v1/sessions/s/runs/${RUN_ID}`).length).toBeGreaterThan(1))
  expect(screen.queryByText(/Approved/)).toBeNull()
  expect(screen.queryByRole('group', { name: /^Make this state/ })).toBeNull()
})

it('steps are in groups with a label row and keep the sequence', async () => {
  const grouped = runScenarioRow('orders', { status: 'FAIL', stepList: [step('s001'), step('s002', { group: 'Form' }), step('s003', { group: 'Form' }), step('s004'), step('s005', { group: 'Table' }), step('s006', { group: 'Form' })] })
  workbench(runDetail({}, [grouped]), `${base}/orders`)
  await screen.findByRole('region', { name: /^orders · \d+ step/ })
  const items = [...steps().querySelectorAll('li')].map((li) => (li.classList.contains('grp') ? `[${li.textContent}]` : li.querySelector('.r__id')?.textContent))
  expect(items).toEqual(['s001', '[Form]', 's002', 's003', 's004', '[Table]', 's005', '[Form]', 's006'])
})

it('only a step that did not pass has the fail tint and its counts; a passed step has its duration', async () => {
  const s = runScenarioRow('orders', { status: 'FAIL', stepList: [step('s001'), step('s002', { status: 'FAIL', differences: 1, logHits: 2 }), step('s003', { status: 'ERROR' })] })
  workbench(runDetail({}, [s]), `${base}/orders`)
  await screen.findByRole('region', { name: /^orders · \d+ step/ })
  const rows = within(steps()).getAllByRole('link')
  expect(rows.map((r) => r.closest('li')?.classList.contains('r--fail'))).toEqual([false, true, true])
  expect(rows.map((r) => r.querySelector('.r__value')?.textContent)).toEqual(['0.7 s', '1 difference, 2 log hits', 'Error'])
})

it('the note, the warnings and the error of the scenario are alert rows above the steps', async () => {
  const s = runScenarioRow('orders', { status: 'FAIL', note: 'failed in a shared JVM and in a new JVM', warnings: ['locale changed by Equinox'], error: 'java.lang.Boom\n\tat A.b', stepList: [step('s001')] })
  workbench(runDetail({}, [s]), `${base}/orders`)
  await screen.findByRole('region', { name: /^orders · \d+ step/ })
  const panel2 = steps().closest('section') as HTMLElement
  const note = within(panel2).getByText('failed in a shared JVM and in a new JVM')
  expect(within(panel2).getByText('locale changed by Equinox')).toBeInTheDocument()
  const error = within(panel2).getAllByRole('alert').find((a) => a.textContent?.includes('java.lang.Boom'))
  expect(error).toBeDefined()
  expect(note.compareDocumentPosition(steps()) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

it('a scenario without step details shows the hint', async () => {
  workbench(runDetail({}, [runScenarioRow('orders', { stepList: [] })]), `${base}/orders`)
  expect(await screen.findByText('This run has no step details for this scenario.')).toBeInTheDocument()
})

it('a scenario without a name shows its key', async () => {
  workbench(runDetail({}, [runScenarioRow('orders-create', { name: undefined, stepList: [step('s001')] })]), `${base}/orders-create`)
  expect(await screen.findByRole('region', { name: 'orders-create · 3 steps' })).toBeInTheDocument()
  expect(document.body).not.toHaveTextContent('undefined')
})

it('two scenarios with the same name open their own key', async () => {
  workbench(runDetail({}, [runScenarioRow('login', { name: 'Login', status: 'FAIL' }), runScenarioRow('login#2', { name: 'Login', status: 'FAIL' })]))
  await screen.findByRole('heading', { level: 1, name: 'Login' })
  const rows = within(scenarios()).getAllByRole('link', { name: /Login/ })
  expect(rows.map((r) => r.getAttribute('href'))).toEqual([`${base}/login`, `${base}/login%232`])
})

it('run details are in a fold with the run folder name', async () => {
  workbench(runDetail({ javaVersion: '1.8.0_341', os: 'Windows 11', locale: 'en-US', timeZone: 'UTC', applicationStarts: 1, summary: { id: RUN_ID, label: 'nightly', startedAt: 1, finishedAt: 2, status: 'PASS', total: 1, failed: 0 }, commandErrors: ['before: exit 1'] }, [runScenarioRow('a')]))
  const summary = await screen.findByText('Run details')
  const fold = summary.closest('details') as HTMLDetailsElement
  expect(fold.open).toBe(false)
  for (const text of ['1.8.0_341', 'Windows 11', 'en-US', 'UTC', 'nightly', 'before: exit 1', RUN_ID]) expect(fold).toHaveTextContent(text)
  expect(within(fold).getByText('Application starts').nextSibling).toHaveTextContent('1')
  expect(fold).not.toHaveTextContent('Look and feel')
  await userEvent.click(summary)
  expect(fold.open).toBe(true)
})

it('the top bar marks Runs', async () => {
  workbench(runDetail({}, [runScenarioRow('a')]))
  await screen.findByRole('heading', { level: 1, name: 'a' })
  const nav = screen.getByRole('navigation', { name: 'Session' })
  expect(within(nav).getByRole('link', { name: 'Runs' })).toHaveAttribute('aria-current', 'page')
})

it('a failed load of the run shows the failure and keeps the step', async () => {
  workbench(runDetail(), `${base}/orders/s004`, { [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json({ error: 'run: result.json is not readable' }, 500) })
  expect(await screen.findByRole('alert')).toHaveTextContent(/^result.json is not readable/)
  expect(await screen.findByRole('heading', { level: 1, name: 's004 · 1 difference' })).toBeInTheDocument()
})

it('a failed load of the run on its own address shows the failure', async () => {
  workbench(runDetail(), base, { [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json({ error: 'run: result.json is not readable' }, 500) })
  expect(await screen.findByRole('alert')).toHaveTextContent(/^result.json is not readable/)
})

it('a scenario that is not in the run shows the 404 text in panel 3 and keeps panels 1 and 2', async () => {
  workbench(failedRun, `${base}/gone`)
  expect(await screen.findByRole('heading', { level: 1, name: 'Not found' })).toBeInTheDocument()
  expect(screen.getByRole('alert')).toHaveTextContent('no scenario gone')
  expect(scenarios()).toBeInTheDocument()
})

it('panel 1 stays at each width and there is no scenario select (final review I-2)', async () => {
  workbench(failedRun)
  await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })
  expect(screen.queryByRole('combobox', { name: 'Scenario' })).toBeNull()
  expect(scenarios().closest('section')).toHaveClass('p1')
  expect(screen.getByText('Run details')).toBeInTheDocument()
})

it('panel 3 has a link back to the steps that moves the focus and adds no history entry (final review M-10)', async () => {
  const { router } = workbench(failedRun)
  await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })
  const back = screen.getByRole('link', { name: 'Back to the steps' })
  expect(back.getAttribute('href')).toMatch(/#run-steps$/)
  expect(document.getElementById('run-steps')).toBe(steps().closest('section'))
  const before = router.state.location
  await userEvent.click(back)
  expect(window.location.hash).toBe('')
  expect(router.state.location).toBe(before)
  const label = steps().closest('section')?.getAttribute('aria-labelledby') ?? ''
  expect(document.getElementById(label)).toHaveTextContent('greet · 5 steps')
  expect(document.getElementById(label)).toHaveFocus()
})

it('the title of the browser tab names the run', async () => {
  workbench(failedRun)
  await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })
  await act(async () => {})
  expect(document.title).toMatch(/^greet · s003 - s\.smoker$/)
})

it('the key J with Caps Lock goes to the next failure', async () => {
  const { router } = workbench(failedRun)
  await screen.findByRole('heading', { level: 1, name: 's003 · 1 difference' })
  await userEvent.keyboard('J')
  await waitFor(() => expect(router.state.location.pathname).toBe(`${base}/log/s002`))
})

it('a failed load of the run on a scenario address names the key in panel 3', async () => {
  workbench(runDetail(), `${base}/orders`, { [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json({ error: 'run: result.json is not readable' }, 500) })
  expect(await screen.findByRole('heading', { level: 1, name: 'orders' })).toBeInTheDocument()
  const alerts = screen.getAllByRole('alert')
  expect(alerts.every((a) => a.textContent?.startsWith('result.json is not readable'))).toBe(true)
})

it('the rows Origin and Build show the full path', async () => {
  workbench(runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 2, status: 'PASS', total: 1, failed: 0, origin: 'pipeline 4711, a1b2c3d', build: 'D:\\builds\\p2\\4712' } }, [runScenarioRow('a')]))
  const fold = (await screen.findByText('Run details')).closest('details') as HTMLDetailsElement
  expect(within(fold).getByText('Origin').nextSibling).toHaveTextContent('pipeline 4711, a1b2c3d')
  expect(within(fold).getByText('Build').nextSibling).toHaveTextContent('D:\\builds\\p2\\4712')
})

it('Run details has the row Only for a run of some scenarios (F-38)', async () => {
  workbench(runDetail({ summary: { id: RUN_ID, startedAt: 1, finishedAt: 2, status: 'PASS', total: 2, failed: 0, only: ['a', 'b'] } }, [runScenarioRow('a'), runScenarioRow('b')]))
  const fold = (await screen.findByText('Run details')).closest('details') as HTMLDetailsElement
  expect(within(fold).getByText('Only').nextSibling).toHaveTextContent('a, b')
})

// WP-15, R-84 (spec 10.4)
const summaryWith = (application?: 'started' | 'connected') => ({ id: RUN_ID, startedAt: 1, finishedAt: 2, status: 'PASS' as const, total: 1, failed: 0, ...(application ? { application } : {}) })

it.each([
  [undefined, 'Started for this run'],
  ['started' as const, 'Running, started by the tool'],
  ['connected' as const, 'Running, connected'],
])('Run details has the row Application (%s)', async (application, text) => {
  workbench(runDetail({ summary: summaryWith(application) }, [runScenarioRow('a')]))
  const fold = (await screen.findByText('Run details')).closest('details') as HTMLDetailsElement
  expect(within(fold).getByText('Application').nextSibling).toHaveTextContent(text)
})

const hang = (application?: 'started' | 'connected') =>
  runDetail({ summary: { ...summaryWith(application), status: 'HANG', failed: 1 } }, [runScenarioRow('stuck', { status: 'HANG', steps: 1, stepList: [step('s001', { status: 'HANG' })] })])
const SENTENCE = 'The application stays as it is. Restart ends it and starts it again.'

it('a HANG scenario of such a run shows the Restart sentence', async () => {
  workbench(hang('connected'), `${base}/stuck`)
  expect(await screen.findByText(SENTENCE)).toBeInTheDocument()
})

it('a fresh run shows no such sentence', async () => {
  workbench(hang(), `${base}/stuck`)
  await screen.findByRole('heading', { level: 1, name: 'stuck' })
  expect(screen.queryByText(SENTENCE)).toBeNull()
})

it('a scenario of such a run that did not hang shows no such sentence', async () => {
  workbench(runDetail({ summary: summaryWith('started') }, [runScenarioRow('a')]), `${base}/a`)
  await screen.findByRole('heading', { level: 1, name: 'a' })
  expect(screen.queryByText(SENTENCE)).toBeNull()
})

// F-38 Task 8 review: a skipped step is quiet like a passed step
it('makes a skipped step quiet like a passed step', async () => {
  const run = runDetail({}, [runScenarioRow('a', { status: 'PASS', steps: 2, stepList: [step('s001'), step('s002', { status: 'SKIPPED' })] })])
  workbench(run, `${base}/a`)
  const list = await screen.findByRole('navigation', { name: 'Steps' })
  const rows = within(list).getAllByRole('listitem')
  expect(rows[0]).toHaveClass('r--quiet')
  expect(rows[1]).toHaveClass('r--quiet')
})
