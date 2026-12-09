import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import {
  ApiFailure,
  getRunStep,
  getScenario,
  getSession,
  namesPatchUrl,
  removeSession,
  createSession,
  startRun,
  getBuilds,
  stopRun,
  runEventsUrl,
  recordEventsUrl,
  startRecord,
  getScenarioEdit,
  saveScenario,
  getApp,
  getAppProcesses,
  startApp,
  connectApp,
  closeApp,
  disconnectApp,
  restartApp,
} from './api.ts'

const fetchMock = vi.fn()

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
})
afterEach(() => {
  vi.unstubAllGlobals()
})

function ok(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

test('encodesEachPathPart', async () => {
  fetchMock.mockImplementation(() => Promise.resolve(ok({})))
  await getScenario('p 1', '(application start)')
  await getScenario('s', 'a b#c%')
  await getRunStep('s', '20261130-101500', 'a b#c%', 's001')
  expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/sessions/p%201/scenarios/(application%20start)')
  expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/sessions/s/scenarios/a%20b%23c%25')
  expect(fetchMock.mock.calls[2][0]).toBe(
    '/api/v1/sessions/s/runs/20261130-101500/scenarios/a%20b%23c%25/steps/s001',
  )
})

test('the key of an application start has the encodeURIComponent form', async () => {
  fetchMock.mockImplementation(() => Promise.resolve(ok({})))
  await getScenario('s', '(application start)')
  expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/sessions/s/scenarios/' + encodeURIComponent('(application start)'))
})

test('failureHasStatusAndMessage', async () => {
  fetchMock.mockResolvedValue(ok({ error: 'session: no session with the id x' }, 404))
  const error = await getSession('x').catch((e: unknown) => e)
  expect(error).toBeInstanceOf(ApiFailure)
  expect((error as ApiFailure).status).toBe(404)
  expect((error as ApiFailure).message).toBe('session: no session with the id x')
})

test('a failure without a JSON body still has a message', async () => {
  fetchMock.mockResolvedValue(new Response('boom', { status: 500 }))
  const error = (await getSession('x').catch((e: unknown) => e)) as ApiFailure
  expect(error.status).toBe(500)
  expect(error.message).toBe('The server answered with status 500.')
})

test('a change sends JSON and a removal gives no body', async () => {
  fetchMock.mockResolvedValueOnce(ok({ id: 'a' }, 201)).mockResolvedValueOnce(new Response(null, { status: 204 }))
  await createSession({ name: 'a' })
  await removeSession('a')
  const [url, init] = fetchMock.mock.calls[0]
  expect(url).toBe('/api/v1/sessions')
  expect(init.method).toBe('POST')
  expect(init.headers['Content-Type']).toBe('application/json')
  expect(init.body).toBe('{"name":"a"}')
  expect(fetchMock.mock.calls[1][1].method).toBe('DELETE')
})

test('everyChangeSendsTheJsonContentTypeAlsoARemovalWithoutABody', async () => {
  // The server refuses each request that is not a GET and has another content type (spec 7.1, rule 2).
  fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }))
  await removeSession('a')
  const init = fetchMock.mock.calls[0][1]
  expect(init.headers['Content-Type']).toBe('application/json')
  expect(init.body).toBeUndefined()
})

test('the names patch address is encoded', () => {
  expect(namesPatchUrl('a b')).toBe('/api/v1/sessions/a%20b/names/patch')
})

test('a 2xx answer that is not JSON gives an ApiFailure', async () => {
  fetchMock.mockImplementation(() => Promise.resolve(new Response('<html>', { status: 200 })))
  const error = (await getSession('x').catch((e: unknown) => e)) as ApiFailure
  expect(error).toBeInstanceOf(ApiFailure)
  expect(error.message).toBe('The server did not send data.')
})

test('aNetworkFailureGivesAnApiFailureWithAPlainMessage', async () => {
  fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
  const failure = await getSession('s').catch((e: unknown) => e)
  expect(failure).toBeInstanceOf(ApiFailure)
  expect((failure as ApiFailure).status).toBe(0)
  expect((failure as ApiFailure).message).toBe('The server did not answer. Check that the ui command still runs.')
})

test('eachRequestSendsTheToken', async () => {
  vi.resetModules()
  localStorage.setItem('smoker.token', 'abc')
  const fresh = await import('./api.ts')
  fetchMock.mockImplementation(() => Promise.resolve(ok({})))
  await fresh.getSession('s')
  await fresh.createSession({ name: 'x' })
  const headers = (i: number) => new Headers(fetchMock.mock.calls[i][1].headers)
  expect(headers(0).get('X-Smoker-Token')).toBe('abc')
  expect(headers(1).get('X-Smoker-Token')).toBe('abc')
  expect(headers(1).get('Content-Type')).toBe('application/json')
  localStorage.clear()
})

test('aRequestWithoutATokenSendsNoHeader', async () => {
  vi.resetModules()
  localStorage.clear()
  const fresh = await import('./api.ts')
  fetchMock.mockImplementation(() => Promise.resolve(ok({})))
  await fresh.getSession('s')
  expect(new Headers(fetchMock.mock.calls[0][1].headers).has('X-Smoker-Token')).toBe(false)
})

test('theNamesPatchAddressHasTheToken', async () => {
  vi.resetModules()
  localStorage.setItem('smoker.token', 'abc')
  const fresh = await import('./api.ts')
  expect(fresh.namesPatchUrl('s')).toBe('/api/v1/sessions/s/names/patch?token=abc')
  localStorage.clear()
})

test('startRunPostsAndGivesTheRunId', async () => {
  fetchMock.mockResolvedValue(new Response(JSON.stringify({ id: '20240115-093000' }), { status: 201, headers: { 'Content-Type': 'application/json' } }))
  expect(await startRun('a b')).toEqual({ id: '20240115-093000' })
  expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/sessions/a%20b/runs')
  expect(fetchMock.mock.calls[0][1].method).toBe('POST')
  expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({})
})

test('stopRunPostsAndAnswerIsIgnored', async () => {
  fetchMock.mockResolvedValue(new Response('{}', { status: 202, headers: { 'Content-Type': 'application/json' } }))
  await stopRun('s', 'r 1')
  expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/sessions/s/runs/r%201/stop')
  expect(fetchMock.mock.calls[0][1].method).toBe('POST')
})

test('theEventsAddressHasTheToken', async () => {
  vi.resetModules()
  localStorage.setItem('smoker.token', 'abc')
  const fresh = await import('./api.ts')
  expect(fresh.runEventsUrl('s', 'r1')).toBe('/api/v1/sessions/s/runs/r1/events?token=abc')
  localStorage.clear()
  expect(runEventsUrl('s', 'r1')).toBe('/api/v1/sessions/s/runs/r1/events')
})

test('theEditAndSaveAddressesHaveTheEncodedKey', async () => {
  fetchMock.mockImplementation(() => Promise.resolve(ok({})))
  await getScenarioEdit('s', 'orders create ü.json')
  await saveScenario('s', 'orders create ü.json', { version: 'v', dryRun: true, scenario: { startupTimeoutMs: 1, quietMs: 1, stepTimeoutMs: 1, ignore: { paths: [], attributes: [], valuePatterns: [], fields: [] }, steps: [] } })
  expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/sessions/s/scenarios/orders%20create%20%C3%BC.json/edit')
  expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/sessions/s/scenarios/orders%20create%20%C3%BC.json')
  expect(fetchMock.mock.calls[1][1].method).toBe('PUT')
  expect(JSON.parse(fetchMock.mock.calls[1][1].body).dryRun).toBe(true)
})

test('aRefusedSaveHasTheFieldProblems', async () => {
  const fields = [{ step: 's002', field: 'name', message: 'name must be one line' }]
  fetchMock.mockResolvedValue(ok({ error: 'scenario: s002 name: name must be one line', fields }, 400))
  const error = (await saveScenario('s', 'k', {} as never).catch((e: unknown) => e)) as ApiFailure
  expect(error.status).toBe(400)
  expect(error.fields).toEqual(fields)
})

test('recordEventsUrlHasTheToken', async () => {
  vi.resetModules()
  localStorage.setItem('smoker.token', 'abc')
  const fresh = await import('./api.ts')
  expect(fresh.recordEventsUrl('s')).toBe('/api/v1/sessions/s/record/events?token=abc')
  localStorage.clear()
  expect(recordEventsUrl('s')).toBe('/api/v1/sessions/s/record/events')
})

test('startRecordPostsTheBodyAndReadsTheKey', async () => {
  fetchMock.mockImplementation(() => Promise.resolve(ok({ key: 'new-one' })))
  expect(await startRecord('s', { newScenario: 'new-one' })).toEqual({ key: 'new-one' })
  expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/sessions/s/record')
  expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ newScenario: 'new-one' })
})

test('getBuildsReadsTheListOfTheSession', async () => {
  fetchMock.mockImplementation(() => Promise.resolve(ok({ token: true, list: [] })))
  expect(await getBuilds('a b')).toEqual({ token: true, list: [] })
  expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/sessions/a%20b/builds')
})

test('startRunSendsTheBuildOnlyWhenGiven', async () => {
  fetchMock.mockImplementation(() => Promise.resolve(ok({ id: 'r' }, 201)))
  await startRun('s', '4712')
  await startRun('s')
  expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ build: '4712' })
  expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({})
})

test('startRecordSendsTheBuild', async () => {
  fetchMock.mockImplementation(() => Promise.resolve(ok({ key: 'k' })))
  await startRecord('s', { newScenario: 'k', build: '4712' })
  expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ newScenario: 'k', build: '4712' })
})

test('the seven application functions use the method, the path and the body of the server', async () => {
  fetchMock.mockImplementation(() => Promise.resolve(ok({})))
  await getApp()
  await getAppProcesses()
  await startApp('p 1')
  await startApp('p 1', 'second')
  await connectApp('p 1', 4321)
  await connectApp('p 1', 4321, 'second')
  await closeApp()
  await disconnectApp()
  await restartApp()
  const calls = fetchMock.mock.calls.map((c) => [c[0], c[1].method, c[1].body])
  expect(calls).toEqual([
    ['/api/v1/app', 'GET', undefined],
    ['/api/v1/app/processes', 'GET', undefined],
    ['/api/v1/sessions/p%201/app/start', 'POST', '{}'],
    ['/api/v1/sessions/p%201/app/start', 'POST', '{"build":"second"}'],
    ['/api/v1/sessions/p%201/app/connect', 'POST', '{"pid":4321}'],
    ['/api/v1/sessions/p%201/app/connect', 'POST', '{"pid":4321,"build":"second"}'],
    ['/api/v1/app/close', 'POST', '{}'],
    ['/api/v1/app/disconnect', 'POST', '{}'],
    ['/api/v1/app/restart', 'POST', '{}'],
  ])
})
