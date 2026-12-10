import type { ShouldRevalidateFunctionArgs } from 'react-router'
import { describe, expect, it } from 'vitest'
import { reloadFor, sectionOf } from './reload.ts'

/**
 * The arguments of one navigation. A path gives its parameters as the route of the session and of the run see them.
 * The default is `false`, as the router gives it for a plain move whose own parameters do not change.
 */
function move(from: string, to: string, defaultShouldRevalidate = false): ShouldRevalidateFunctionArgs {
  const url = (s: string) => new URL(s, 'http://127.0.0.1')
  const params = (s: string) => {
    const parts = url(s).pathname.split('/')
    return { id: parts[2], ...(parts[3] === 'runs' && parts[4] ? { runId: parts[4] } : {}) }
  }
  return {
    currentUrl: url(from), nextUrl: url(to), currentParams: params(from), nextParams: params(to), defaultShouldRevalidate,
  } as unknown as ShouldRevalidateFunctionArgs
}

const session = reloadFor(['id'])
const run = reloadFor(['id', 'runId'])

describe('sectionOf', () => {
  it('gives the section of the top bar', () => {
    expect(sectionOf('/')).toBe('')
    expect(sectionOf('/sessions/s')).toBe('')
    expect(sectionOf('/sessions/s/runs/r/a/s001')).toBe('runs')
    expect(sectionOf('/sessions/s/scenarios/k/edit')).toBe('scenarios')
    expect(sectionOf('/sessions/s/record')).toBe('record')
  })
})

describe('reloadFor', () => {
  it('loads again when the session changes', () => {
    expect(session(move('/sessions/s/runs', '/sessions/t/runs'))).toBe(true)
  })

  it('loads again when the section of the top bar changes', () => {
    expect(session(move('/sessions/s', '/sessions/s/runs'))).toBe(true)
    expect(session(move('/sessions/s/names', '/sessions/s'))).toBe(true)
  })

  it('does not load again for another step of the same run', () => {
    const m = move('/sessions/s/runs/r/a/s001', '/sessions/s/runs/r/a/s002')
    expect(session(m)).toBe(false)
    expect(run(m)).toBe(false)
    expect(run(move('/sessions/s/runs/r/a/s001', '/sessions/s/runs/r'))).toBe(false)
  })

  it('does not load again when only the query changes', () => {
    // The router gives the default true for a change of the query.
    const m = move('/sessions/s/runs/r/a/s001', '/sessions/s/runs/r/a/s001?tab=log', true)
    expect(session(m)).toBe(false)
    expect(run(m)).toBe(false)
  })

  it('follows the default for the same address', () => {
    expect(session(move('/sessions/s/settings', '/sessions/s/settings', true))).toBe(true)
    expect(run(move('/sessions/s/runs/r/a', '/sessions/s/runs/r/a', false))).toBe(false)
  })

  it('loads the run again when the run changes', () => {
    const m = move('/sessions/s/runs/r/a/s001', '/sessions/s/runs/q/a/s001')
    expect(run(m)).toBe(true)
    expect(session(m)).toBe(false)
  })

  it('loads again for a move that starts while a reload of a write is due', () => {
    // A delete goes to the list, and the list goes to its first scenario during revalidate(): the router gives the default true.
    expect(session(move('/sessions/s/scenarios', '/sessions/s/scenarios/other', true))).toBe(true)
    // A move with another query keeps the rule of the query: the default true can come from the query alone.
    expect(session(move('/sessions/s/scenarios/a?tab=x', '/sessions/s/scenarios/b', true))).toBe(false)
  })
})
