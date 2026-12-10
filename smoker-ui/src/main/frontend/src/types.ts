// The JSON shapes of the API (docs: .superpowers/sdd/.../api-shapes.md). The server omits null fields.

export type Status = 'PASS' | 'FAIL' | 'HANG' | 'ERROR' | 'NO_GOLDEN' | 'SKIPPED'

export type RunSummary = {
  id: string
  label?: string
  startedAt: number
  finishedAt: number
  status: Status | 'NO_RESULT'
  total: number
  failed: number
  firstFailed?: string // scenario key
  running?: boolean // the run is in progress: the status is not final
  stopped?: boolean // the user stopped the run: the files keep ERROR, the pages show `Stopped`
  origin?: string // who started the run: `ui`, or the text of `--origin`
  build?: string // the path of the build folder of the run
  only?: string[] // the keys of a `run --only` run; absent for a full run (F-38)
  skipped?: number // the count of SKIPPED scenarios; absent for 0 (F-38)
  application?: 'started' | 'connected' // the run went in a running application (WP-15); absent for a fresh run
}

/** A job that waits for the machine (WP-14). `sessionId` is there when the session is in the list of the server. */
export type Waiting = { sessionId?: string; sessionName: string; origin?: string; build?: string; since: number; limitS: number }

export type SessionSummary = {
  id: string
  name: string
  path: string
  state: 'ok' | 'missing' | 'invalid'
  error?: string
  scenarioCount: number
  noScenario?: boolean // true only when the suite file is right and names no scenario (a new session)
  lastRun?: RunSummary
}

/** The running application of the machine (WP-15, spec 9.2). The server omits null members. `own` is in a session detail only. */
export interface AppState {
  available: boolean
  state: 'none' | 'running' | 'ended' | 'held' | 'working'
  kind?: 'started' | 'connected'
  own?: boolean
  session?: { id: string; name: string } | null
  folder?: string
  pid?: number
  name?: string
  java?: string
  since?: string
  build?: string
  busy?: 'start' | 'connect' | 'close' | 'disconnect' | 'restart' | null
  lastError?: string | null
}
/** One Java process that a connect can take. */
export interface AppProcess {
  pid: number
  name: string
}

export type Builds = { token: boolean; default?: { name: string; path: string; exists: boolean }; list: { name: string; modifiedAt: number }[] }

export type SessionDetail = {
  summary: SessionSummary
  session?: { name: string; suite: string; keepRuns: number; lintBaseline: string; buildDefault?: string; buildDir?: string } // absent when not readable
  suite?: unknown // the suite file as it is
  basic: { app: string; workDir: string; log: string[]; failLevel: string }
  runCommand: string
  scenariosDir: string
  withoutGolden: number
  names: { unnamed: number; newCount: number }
  run: {
    canRun: boolean
    reason?: 'noAgent' | 'active' | 'invalid' | 'activeRecord' | 'application' | 'machine'
    /** True when a running application of this session lives (WP-15). */
    running?: boolean
    waiting?: Waiting[]
    activeRun?: { sessionId: string; sessionName: string; runId: string }
    activeRecord?: ActiveRecord
  }
  record: RecordPart
  /** The running application of the machine, with `own` for this session (WP-15). Absent in an old server answer. */
  app?: AppState
  /** The last delete, rename or duplicate of a scenario, when it can be taken back (F-38). */
  scenarioFilesUndo?: { what: 'delete' | 'rename' | 'duplicate'; key?: string | null; at: number }
  /** Added by the route loader (a failed read gives no token): the builds of the session. */
  builds?: Builds
}

/** The server omits `key` while the recording of another process has no `record.json` yet. */
export type ActiveRecord = { sessionId: string; sessionName: string; key?: string }
/** Whether a recording can start in this session. The server omits `reason` and `activeRecord` when they do not apply. */
export type RecordPart = { canRecord: boolean; reason?: 'active' | 'activeRun' | 'invalid' | 'noAgent' | 'application' | 'machine'; activeRecord?: ActiveRecord; running?: boolean }
export type RecStep = { id: string; name: string; group?: string; type: string; action: string; golden: 'ok' | 'pending' | 'beforeWait' | 'none' }
/** The state of a recording. The server omits null members: read an absent one as null. */
export type RecordState = {
  id?: string
  key: string
  name: string
  newScenario: boolean
  inProgress: boolean
  phase: 'starting' | 'resetting' | 'ready' | 'stopping' | 'ended' | 'failed'
  responds: boolean
  stopRequested: boolean
  startedAt?: number
  recording: boolean
  picking: 'off' | 'pick' | 'waitFor' | 'waitForForm'
  unsaved: boolean
  savedAt?: number
  status?: { n: number; text: string } | null
  hover?: { text: string; named: boolean } | null
  /** `cut`: the attributes whose value the agent shortened to 2000 characters and `…` (absent for none). */
  picked?: { locator: object; text: string; values: Record<string, string>; cut?: string[] } | null
  steps: RecStep[]
  result?: { endedAt: number; exit: number; stopRequested: boolean; forced: boolean; error?: string } | null
  log?: string[] | null
  /** The count of event lines over 8 MB that the server skipped (I-1); absent for none. */
  skippedLines?: number
}
export type SaveAnswer = { saved: true; key: string; steps: number; snapshots: number; lint?: number; message: string }

export type ScenarioSummary = {
  key: string
  name: string
  description?: string
  steps: number
  golden: boolean
  lastStatus?: Status
  skip?: boolean // the scenario file has `skip: true` (F-38)
  skipReason?: string
}

export type ScenarioDetail = {
  key: string
  name: string
  description?: string
  file: string
  startupTimeoutMs: number
  quietMs: number
  stepTimeoutMs: number
  ignore: IgnoreLists
  undo?: UndoInfo
  skip?: boolean // F-38
  skipReason?: string
  steps: { id: string; name?: string; group?: string; action: string; golden: boolean; beforeWait: boolean; skip?: boolean; skipReason?: string }[]
}

export type ScenarioStep = {
  id: string
  name?: string
  action: string
  changes: string[]
  history: { runId: string; startedAt: number; status: Status | 'NONE' }[] // newest first, 20 maximum
}

// The fields of smoker.core.model.LintEntry.
export type LintEntry = {
  window?: string
  runtimeClass?: string
  declaringClass?: string
  field?: string
  type?: string
  text?: string
  label?: string
  autoName?: string
  proposedName?: string
  source?: string
}

export type LintRow = LintEntry & { state: 'new' | 'baseline' | 'none' }

export type Names = {
  counts: {
    unnamed: number
    proposed: number
    fromFields: number
    fromText: number
    fromLabels: number
    autoNames: number
  }
  baseline: { present: boolean; results: number; inBaseline: number; newCount: number; notFound: number }
  entries: LintRow[]
  undo?: UndoInfo
  canWrite: boolean
}

export type RunDetail = {
  summary: RunSummary
  javaVersion?: string
  os?: string
  locale?: string
  timeZone?: string
  lookAndFeel?: string
  applicationStarts?: number
  commandErrors: string[]
  cliOutput?: string // only for a run without a result that is not in progress
  scenarios: {
    key: string
    name?: string
    status: Status
    note?: string
    error?: string
    warnings: string[]
    dir?: string
    steps: number
    firstFailedStep?: { id: string; name?: string; differences: number; logHits: number }
    stepList: RunStepEntry[]
    approve: ApproveState
    notRun?: boolean // the run was stopped before this scenario ran
    skippedSteps?: number // F-38; absent for 0
    skipReason?: string // the reason of a SKIPPED scenario (F-38)
  }[]
}

export type RunStepEntry = {
  id: string
  name?: string
  group?: string
  action?: string // absent when the present scenario file has no step with this id
  status: Status
  durationMs: number
  differences: number
  logHits: number
  // The server also gives `needsApprove` (README); no view reads it.
}

/** The last change of the UI that the user can take back (the server omits it for an empty slot). */
export type UndoInfo = { what: 'approve' | 'ignore' | 'edit' | 'baseline' | 'record'; text: string; at: number; can: boolean; reason?: string }

/** What an approve can do for a scenario or a step of a run (the server decides). */
export type ApproveState = { state: 'open' | 'done' | 'none' | 'refused'; steps?: string[]; sharedJvm?: boolean; reason?: string }
/** The answer of the ignore request: the rule is new (`added`), its path regex and its attribute. */
export type IgnoreResult = { added: boolean; path: string; attribute: string }
export type ApproveResult = { approved: string[]; changed: { step: string; components: number }[]; warnings: string[] }

export type RunScenario = {
  key: string
  name?: string
  status: Status
  note?: string
  error?: string
  warnings: string[]
  hasDetails: boolean
  notRun?: boolean
  approve: ApproveState
  steps: RunStepEntry[]
}

export type RunStep = {
  id: string
  name?: string
  group?: string
  action?: string // absent when the present scenario file has no step with this id
  status: Status
  durationMs: number
  differences: string[]
  logHits: { timestamp: number; source: string; line?: string; text?: string }[]
  error?: string
  threadDump?: string
  screenshot?: string // URL path of the file endpoint
  approve: ApproveState
  canIgnore: boolean // the ignore request can write for this run (F-35): no run or recording in progress, no newer run
  newState?: string[] // the lines of the golden that an approve would write, for a step with no golden
  waitTimeout?: boolean
}

export type ApiError = { error: string }

/** The live state of a run in progress: the data of the `state` event. */
export type RunLive = {
  id: string
  running: boolean
  stopRequested: boolean
  startedAt: number
  scenarios: {
    key: string
    name: string
    state: 'waiting' | 'running' | 'done'
    status?: Status
    steps: number
    doneSteps: number
    currentStep?: { id: string; name: string }
    firstFailedStep?: string
    attempt: 1 | 2
  }[]
}

// The editor (WP-12). The server omits null fields; a tree holds each field of the file, also the unknown ones.
export type StepTree = Record<string, unknown> & {
  id?: string
  name?: string
  group?: string
  action: Record<string, unknown>
}
export type ScenarioTree = Record<string, unknown> & { steps: StepTree[] }
export type ScenarioEdit = { version: string; scenario: ScenarioTree; golden: string[]; canSave: boolean; reason?: string }
export type FieldRule = { path: string; attributes: string[] }
export type IgnoreLists = { paths: string[]; attributes: string[]; valuePatterns: string[]; fields: FieldRule[] }
export type SaveBody = {
  version: string
  dryRun: boolean
  scenario: {
    description?: string
    skip?: boolean
    skipReason?: string
    startupTimeoutMs?: number
    quietMs?: number
    stepTimeoutMs?: number
    ignore?: IgnoreLists
    steps: StepTree[]
  }
}
export type SaveResult = { saved: boolean; goldenRemoved: string[]; ids: { index: number; id: string }[]; edit?: ScenarioEdit }
/** `index` is the position of a step without an id in the tree of the request. */
export type FieldProblem = { step?: string; index?: number; field: string; message: string }

/** One component with a name, from a snapshot. `values` holds the `WAIT_FOR` attributes that the node has, as texts. */
export type ComponentEntry = {
  name: string
  type: string
  window: string
  text?: string
  notUnique?: boolean
  items?: string[]
  cells?: string[][]
  rowCount?: number
  itemCount?: number
  values?: Record<string, string>
}
/** The components to select before a step. `unnamed` counts the nodes that are not in the list. */
export type Components = {
  source: 'golden' | 'run' | 'none'
  step?: string
  position: 'before' | 'after'
  windows: string[]
  components: ComponentEntry[]
  unnamed: number
}

/** The theme of the user, kept on the server in `<home>/settings.json` (WP-16, R-67). */
export type Theme = 'system' | 'dark' | 'light'
export type Settings = { theme: Theme }
