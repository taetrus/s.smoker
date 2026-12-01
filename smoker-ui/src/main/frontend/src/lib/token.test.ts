import { afterEach, beforeEach, expect, test, vi } from 'vitest'

// The module keeps the token in memory, so each test loads it new.
async function load() {
  vi.resetModules()
  return import('./token.ts')
}

beforeEach(() => {
  localStorage.clear()
  history.replaceState(null, '', '/')
})
afterEach(() => {
  vi.unstubAllGlobals()
})

test('theTokenGoesFromTheAddressIntoTheStore', async () => {
  history.replaceState(null, '', '/sessions/s?token=abc&x=1')
  const t = await load()
  t.takeTokenFromAddress()
  expect(localStorage.getItem('smoker.token')).toBe('abc')
  expect(location.pathname + location.search).toBe('/sessions/s?x=1')
  expect(t.token()).toBe('abc')
})

test('anAddressWithoutATokenKeepsTheStoredOne', async () => {
  localStorage.setItem('smoker.token', 'old')
  history.replaceState(null, '', '/sessions/s?x=1')
  const t = await load()
  t.takeTokenFromAddress()
  expect(t.token()).toBe('old')
  expect(location.pathname + location.search).toBe('/sessions/s?x=1')
})

test('withTokenAddsTheParameter', async () => {
  history.replaceState(null, '', '/?token=abc')
  const t = await load()
  t.takeTokenFromAddress()
  expect(t.withToken('/a')).toBe('/a?token=abc')
  expect(t.withToken('/a?b=1')).toBe('/a?b=1&token=abc')
})

test('withTokenChangesNothingWithoutAToken', async () => {
  const t = await load()
  t.takeTokenFromAddress()
  expect(t.token()).toBeNull()
  expect(t.withToken('/a')).toBe('/a')
})

test('withoutStorageTheTokenStaysInMemory', async () => {
  const broken = {
    getItem: () => {
      throw new Error('no storage')
    },
    setItem: () => {
      throw new Error('no storage')
    },
  }
  vi.stubGlobal('localStorage', broken)
  history.replaceState(null, '', '/?token=abc')
  const t = await load()
  t.takeTokenFromAddress()
  expect(t.token()).toBe('abc')
  expect(t.withToken('/a')).toBe('/a?token=abc')
})
