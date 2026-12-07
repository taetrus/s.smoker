import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { paths } from '../lib/paths.ts'
import { detail, json, mockApi, open, RUN_ID, runDetail, runScenarioRow, stubEventSource } from '../test-utils.tsx'

afterEach(() => vi.unstubAllGlobals())

const LINKS = ['Workplace', 'Scenarios', 'Runs', 'Names', 'Settings']

function session() {
  return mockApi({
    '/api/v1/sessions': () => json([]),
    '/api/v1/sessions/s': () => json(detail()),
    '/api/v1/sessions/s/runs': () => json([]),
    '/api/v1/sessions/s/names': () => json({ counts: { unnamed: 0, proposed: 0, fromFields: 0, fromText: 0, fromLabels: 0, autoNames: 0 }, baseline: { present: false, results: 0, inBaseline: 0, newCount: 0, notFound: 0 }, entries: [] }),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: () => json(runDetail({}, [runScenarioRow('a')])),
    [`/api/v1/sessions/s/runs/${RUN_ID}/scenarios/a/steps/s001`]: () =>
      json({ id: 's001', name: 'first', status: 'PASS', durationMs: 1, differences: [], logHits: [], approve: { state: 'none' }, canIgnore: false }),
  })
}

const nav = () => screen.getByRole('navigation', { name: 'Session' })
const current = () => within(nav()).getAllByRole('link').filter((l) => l.getAttribute('aria-current') === 'page').map((l) => l.textContent)

describe('AppBar', () => {
  it('shows the wordmark and the theme switch outside a session', async () => {
    mockApi({ '/api/v1/sessions': () => json([]) })
    open(paths.home)
    const bar = await screen.findByRole('banner')
    expect(within(bar).getByRole('link', { name: 's.smoker' })).toHaveAttribute('href', '/')
    expect(screen.getAllByRole('radiogroup', { name: 'Theme' })).toHaveLength(1)
    expect(screen.queryByRole('navigation', { name: 'Session' })).toBeNull()
    expect(within(bar).queryByRole('button', { name: /p2.product/ })).toBeNull()
  })

  it('shows the five links in a session and marks the present one', async () => {
    session()
    open(paths.runs('s'))
    await screen.findByRole('heading', { name: 'Runs' })
    const links = within(nav()).getAllByRole('link')
    expect(links.map((l) => l.textContent)).toEqual(LINKS)
    expect(links.map((l) => l.getAttribute('href'))).toEqual(['/sessions/s', '/sessions/s/scenarios', '/sessions/s/runs', '/sessions/s/names', '/sessions/s/settings'])
    expect(current()).toEqual(['Runs'])
    expect(within(screen.getByRole('banner')).getByRole('button', { name: 'p2.product' })).toHaveAttribute('aria-haspopup', 'menu')
    expect(screen.getAllByRole('radiogroup', { name: 'Theme' })).toHaveLength(1)
    expect(document.getElementById('runcontrol')).not.toBeNull()
  })

  it('marks Scenarios on the record page and Runs on a step of a run', async () => {
    stubEventSource()
    session()
    const router = open(paths.record('s'))
    await screen.findByRole('heading', { level: 1, name: 'Recording' })
    expect(current()).toEqual(['Scenarios'])
    await router.navigate(paths.runStep('s', RUN_ID, 'a', 's001'))
    await screen.findByRole('heading', { level: 1, name: 's001 · Passed' })
    expect(current()).toEqual(['Runs'])
  })

  it('has a skip link to the main region', async () => {
    mockApi({ '/api/v1/sessions': () => json([]) })
    open(paths.home)
    const skip = await screen.findByRole('link', { name: 'Skip to the content' })
    expect(skip).toHaveAttribute('href', '#main')
    expect(screen.getByRole('main')).toHaveAttribute('id', 'main')
  })

  it('the menu button gives the same links', async () => {
    session()
    open(paths.names('s'))
    const button = await screen.findByRole('button', { name: 'Menu' })
    expect(button).toHaveAttribute('aria-expanded', 'false')
    await userEvent.click(button)
    const menu = screen.getByRole('menu', { name: 'Menu' })
    expect(within(menu).getAllByRole('menuitem').map((l) => l.textContent)).toEqual(LINKS)
    expect(within(menu).getByRole('menuitem', { name: 'Names' })).toHaveAttribute('aria-current', 'page')
  })
})
