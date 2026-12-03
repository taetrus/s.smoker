const e = encodeURIComponent

const session = (id: string) => `/sessions/${e(id)}`
const run = (id: string, runId: string) => `${session(id)}/runs/${e(runId)}`

/** Every in-app link. A key, a run id and a step id can hold any character, so each part is encoded here. */
export const paths = {
  home: '/',
  newSession: '/sessions/new',
  session,
  scenarios: (id: string) => `${session(id)}/scenarios`,
  scenario: (id: string, key: string) => `${session(id)}/scenarios/${e(key)}`,
  scenarioEdit: (id: string, key: string) => `${session(id)}/scenarios/${e(key)}/edit`,
  scenarioStep: (id: string, key: string, stepId: string) => `${session(id)}/scenarios/${e(key)}/${e(stepId)}`,
  names: (id: string) => `${session(id)}/names`,
  runs: (id: string) => `${session(id)}/runs`,
  run,
  runScenario: (id: string, runId: string, key: string) => `${run(id, runId)}/${e(key)}`,
  runStep: (id: string, runId: string, key: string, stepId: string) => `${run(id, runId)}/${e(key)}/${e(stepId)}`,
  record: (id: string) => `${session(id)}/record`,
  settings: (id: string) => `${session(id)}/settings`,
}
