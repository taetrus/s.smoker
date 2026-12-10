import type {
  Builds,
  ApproveResult,
  IgnoreResult,
  Names,
  RunDetail,
  RunScenario,
  RunStep,
  ScenarioDetail,
  ScenarioStep,
  ScenarioSummary,
  SessionDetail,
  SessionSummary,
  ApiError,
  FieldProblem,
  SaveBody,
  SaveResult,
  ScenarioEdit,
  Components,
  RunSummary,
  RecordState,
  SaveAnswer,
  Settings,
  AppState,
  AppProcess,
} from './types.ts'

import { token, withToken } from './lib/token.ts'

const base = '/api/v1'

/** A response that is not 2xx. The message is the `error` text of the server. */
export class ApiFailure extends Error {
  readonly status: number
  /** The problems of a refused save (status 400), each with its step and field. */
  readonly fields?: FieldProblem[]
  /** The name of the input that the server blames (status 400 of a start of a recording), if it says one. */
  readonly field?: string
  constructor(status: number, message: string, fields?: FieldProblem[], field?: string) {
    super(message)
    this.field = field
    this.name = 'ApiFailure'
    this.status = status
    this.fields = fields
  }
}

const e = encodeURIComponent

async function request<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  // The server refuses each request that is not a GET and has no JSON content type (a removal has no body).
  const headers: Record<string, string> = {}
  if (method !== 'GET') headers['Content-Type'] = 'application/json'
  const t = token()
  if (t !== null) headers['X-Smoker-Token'] = t
  const init: RequestInit =
    method === 'GET' ? { method, headers } : { method, headers, body: body === undefined ? undefined : JSON.stringify(body) }
  let response: Response
  try {
    response = await fetch(base + path, init)
  } catch {
    throw new ApiFailure(0, 'The server did not answer. Check that the ui command still runs.')
  }
  if (!response.ok) {
    let message = `The server answered with status ${response.status}.`
    let fields: FieldProblem[] | undefined
    let field: string | undefined
    try {
      const data = (await response.json()) as Partial<ApiError> & { fields?: unknown }
      if (typeof data.error === 'string' && data.error !== '') message = data.error
      if (Array.isArray(data.fields)) fields = data.fields as FieldProblem[]
      if (typeof (data as { field?: unknown }).field === 'string') field = (data as { field: string }).field
    } catch {
      // not JSON: keep the generic message
    }
    throw new ApiFailure(response.status, message, fields, field)
  }
  if (response.status === 204) return undefined as T
  try {
    return (await response.json()) as T
  } catch {
    throw new ApiFailure(response.status, 'The server did not send data.')
  }
}

const session = (id: string) => `/sessions/${e(id)}`

export const getSessions = () => request<SessionSummary[]>('/sessions')
export const getSession = (id: string) => request<SessionDetail>(session(id))
export const createSession = (body: object) => request<SessionSummary>('/sessions', 'POST', body)
export const changeSession = (id: string, body: object) => request<SessionDetail>(session(id), 'PUT', body)
export const removeSession = (id: string) => request<void>(session(id), 'DELETE')

export const getScenarios = (id: string) => request<ScenarioSummary[]>(`${session(id)}/scenarios`)
export const getScenario = (id: string, key: string) => request<ScenarioDetail>(`${session(id)}/scenarios/${e(key)}`)
export const getScenarioStep = (id: string, key: string, stepId: string) =>
  request<ScenarioStep>(`${session(id)}/scenarios/${e(key)}/steps/${e(stepId)}`)

export const getNames = (id: string) => request<Names>(`${session(id)}/names`)
/** The address of the `names.patch` download. A link uses it, not fetch. */
export const namesPatchUrl = (id: string) => withToken(`${base}${session(id)}/names/patch`)

/** Starts a run of the session. The answer holds the run id. A refused start (409) throws with the text of the server. */
export const startRun = (id: string, build?: string, only?: string[]) =>
  request<{ id: string }>(`${session(id)}/runs`, 'POST', { ...(build === undefined ? {} : { build }), ...(only === undefined ? {} : { only }) })
/** The builds that a run or a recording of the session can use (R-75). */
export const getBuilds = (id: string) => request<Builds>(`${session(id)}/builds`)
export const stopRun = (id: string, runId: string) => request<void>(`${session(id)}/runs/${e(runId)}/stop`, 'POST', {})
/** The address of the event stream of a run. `EventSource` cannot send a header, so it has the token in the query. */
export const runEventsUrl = (id: string, runId: string) => withToken(`${base}${session(id)}/runs/${e(runId)}/events`)

export const getRuns = (id: string) => request<RunSummary[]>(`${session(id)}/runs`)
export const getRun = (id: string, runId: string) => request<RunDetail>(`${session(id)}/runs/${e(runId)}`)
export const getRunScenario = (id: string, runId: string, key: string) =>
  request<RunScenario>(`${session(id)}/runs/${e(runId)}/scenarios/${e(key)}`)
export const getRunStep = (id: string, runId: string, key: string, stepId: string) =>
  request<RunStep>(`${session(id)}/runs/${e(runId)}/scenarios/${e(key)}/steps/${e(stepId)}`)

/** Writes the golden of the steps of a scenario of a run. No `steps`: each step that needs an approve. A refusal (409) throws with the text of the server. */
export const approveSteps = (id: string, runId: string, key: string, steps?: string[]) =>
  request<ApproveResult>(`${session(id)}/runs/${e(runId)}/scenarios/${e(key)}/approve`, 'POST', steps ? { steps } : {})

/** Adds an ignore rule of one attribute of one component (a node path of a difference) to the scenario. A refusal (400, 404, 409) throws with the text of the server. */
export const ignoreAttribute = (id: string, runId: string, key: string, path: string, attribute: string) =>
  request<IgnoreResult>(`${session(id)}/runs/${e(runId)}/scenarios/${e(key)}/ignore`, 'POST', { path, attribute })

/** Writes the baseline file of the session from the lint data. A refusal (409) throws with the text of the server. */
export const writeBaseline = (id: string) => request<Names>(`${session(id)}/names/baseline`, 'POST', {})
/** Takes back the last write of the baseline. */
export const undoBaseline = (id: string) => request<Names>(`${session(id)}/names/baseline/undo`, 'POST', {})
/** Takes back the last change of a scenario (an approve or a save). */
export const undoScenario = (id: string, key: string) => request<ScenarioDetail>(`${session(id)}/scenarios/${e(key)}/undo`, 'POST', {})

/** Sets or clears the root `skip` of a scenario (F-38). The reason is sent only for a skip. A refusal (409) throws with the text of the server. */
export const skipScenario = (id: string, key: string, skip: boolean, reason?: string) =>
  request<ScenarioDetail>(`${session(id)}/scenarios/${e(key)}/skip`, 'PUT', skip && reason ? { skip, reason } : { skip })
/** Deletes a scenario with its golden and lint files (F-38). The undo of the session takes it back. */
export const deleteScenario = (id: string, key: string) => request<unknown>(`${session(id)}/scenarios/${e(key)}`, 'DELETE')
/** Renames a scenario; the answer holds the new key. A 400 or 409 for the name has `field` `name`. */
export const renameScenario = (id: string, key: string, name: string) =>
  request<{ key: string }>(`${session(id)}/scenarios/${e(key)}/rename`, 'POST', { name })
/** Copies a scenario with its golden and lint files; the answer holds the key of the copy. */
export const duplicateScenario = (id: string, key: string, name: string) =>
  request<{ key: string }>(`${session(id)}/scenarios/${e(key)}/duplicate`, 'POST', { name })
/** Takes back the last delete, rename or duplicate. The answer names the key that exists again (or `null`). */
export const undoScenarioFiles = (id: string) => request<{ key: string | null }>(`${session(id)}/scenario-files/undo`, 'POST', {})

/** The scenario as a tree (each field of the file), with the version for a save and the ids that have a golden. */
export const getScenarioEdit = (id: string, key: string) => request<ScenarioEdit>(`${session(id)}/scenarios/${e(key)}/edit`)
/** Saves the scenario. With `dryRun` nothing is written; the answer lists the goldens that a save removes. A 400 has `fields`. */
export const saveScenario = (id: string, key: string, body: SaveBody) =>
  request<SaveResult>(`${session(id)}/scenarios/${e(key)}`, 'PUT', body)
/** The components that show before the step `before` acts. `null` means: after the last step. */
export const getComponents = (id: string, key: string, before: string | null) =>
  request<Components>(`${session(id)}/scenarios/${e(key)}/components?before=${e(before ?? '')}`)

/** Starts a recording: of more steps for the scenario `scenario`, or of a new scenario `newScenario`. A 400 for the name has the text of the server. */
export const startRecord = (id: string, body: ({ scenario: string } | { newScenario: string }) & { build?: string }) =>
  request<{ key: string }>(`${session(id)}/record`, 'POST', body)
export const getRecord = (id: string) => request<RecordState>(`${session(id)}/record`)
/** The address of the event stream of the recording. `EventSource` cannot send a header, so it has the token in the query. */
export const recordEventsUrl = (id: string) => withToken(`${base}${session(id)}/record/events`)
export const recordCommand = (id: string, body: { cmd: string; [k: string]: unknown }) =>
  request<{ ok: true; data?: unknown }>(`${session(id)}/record/commands`, 'POST', body)
export const saveRecord = (id: string) => request<SaveAnswer>(`${session(id)}/record/save`, 'POST', {})
export const stopRecord = (id: string) => request<void>(`${session(id)}/record/stop`, 'POST', {})

export const putSettings = (body: Settings) => request<Settings>('/settings', 'PUT', body)

// The running application (WP-15, R-84). Each change is a request that starts a child of the server and answers 202.
export const getApp = () => request<AppState>('/app')
export const getAppProcesses = () => request<AppProcess[]>('/app/processes')
export const startApp = (id: string, build?: string) => request<object>(`${session(id)}/app/start`, 'POST', build === undefined ? {} : { build })
export const connectApp = (id: string, pid: number, build?: string) =>
  request<object>(`${session(id)}/app/connect`, 'POST', build === undefined ? { pid } : { pid, build })
export const closeApp = () => request<object>('/app/close', 'POST', {})
export const disconnectApp = () => request<object>('/app/disconnect', 'POST', {})
export const restartApp = () => request<object>('/app/restart', 'POST', {})
