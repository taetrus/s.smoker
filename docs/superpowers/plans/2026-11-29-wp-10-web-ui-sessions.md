# WP-10 Web UI, Part 1: Sessions and Data Views Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** One folder holds all data of one application under test, `run --session` keeps each run, and `ui` shows the sessions, scenarios, names and runs in a browser.

**Architecture:** The CLI gets the file logic for a session folder (`Session*` classes) and a local HTTP server (`Ui*` classes) on the JDK `com.sun.net.httpserver`, bound to `127.0.0.1`. A new Maven module `smoker-ui` builds a React single-page application to static files that go into `smoker-cli.jar`. The UI only reads through `/api/v1`; it starts no command. The agent does not change.

**Tech Stack:** Java 8 source level, Maven on JDK 21, JUnit 4, relocated Gson (`smoker.core.io.Json`). Front end: Node v26.13.1, Vite 8, React 19, TypeScript 7.0, React Router 8 (Data mode), Vitest 5, React Testing Library 16, jsdom 31, frontend-maven-plugin 2.0.2.

**Spec:** `docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md`. Mockup: `docs/superpowers/specs/2026-11-29-wp-10-web-ui-mockup.html`. The spec wins where this plan and the spec differ.

## Global Constraints

- Java 8 source level in all Java code: no `var`, `List.of`, `String.isBlank`, `Files.readString`. JSON only through `smoker.core.io.Json`.
- No new runtime dependency in the agent jar or the CLI jar. The built UI is static files in the jar.
- All case conversion uses `Locale.ROOT`. All new CLI texts are ASCII.
- The agent module does not change. A present command without `--session` behaves as today; its output does not change.
- New Java classes go into the package `smoker.cli`: `Session*` for file logic, `Ui*` for HTTP.
- The server binds `127.0.0.1` only and starts no process.
- The UI never shows a password: it shows what the files hold and reads no other source.
- No UI component library, no CSS framework, no state or data library. Plain CSS with variables.
- Library facts in this plan come from documentation read on 2026-11-29 and are not tested as a set. Before you write code against Vite, React Router, Vitest or frontend-maven-plugin, read its current documentation with the Context7 tools (`resolve-library-id`, then `query-docs`).
- Each UI task (Tasks 11 to 14): load the `frontend-design` skill before the first UI code and give it section 8 of the spec and the mockup as the fixed direction ("Quiet"). Before the task is complete, run `"$HOME/.claude/plugins/cache/impeccable/impeccable/4.12.0/skills/impeccable/scripts/impeccable" detect --json smoker-ui/src/main/frontend/src`; correct each finding or write the reason into the commit message.
- The nine quality rules of spec section 8 apply to each UI file (contrast, elements, keyboard, icons, 480 px, states, motion, type and space, check).
- Documents in Simplified Technical English. When a task adds a command, an option or a file format, it updates `README.md` in the same commit. State only facts that a build, a test or a run showed; mark each other fact "not tested".
- Branch `wp-10-web-ui-sessions`. Commit messages start with `WP-10:` and name the requirement (R-50 to R-53). Never `git add -A`. The repository config sets the noreply author address; do not change it.
- One Maven build at a time, in the foreground only; never start a background job that outlives your turn. `mvn` on this Mac runs on JDK 27; if frontend-maven-plugin fails there, run Maven with `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home`. zsh does not split unquoted variables: pass each Maven option as its own word.
- Focused Java run: `mvn -B -pl smoker-cli -am test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false`. Focused UI run: `npm test -- <file>` in `smoker-ui/src/main/frontend`.
- After a change to `smoker-core`: `mvn -B verify` and `mvn -B verify -Plocale-tr`.

## Review Focus

1. A scenario key with special characters (`(application start)`, a blank, `%`, `#`) in a URL: the page of that scenario opens, and no other file is read (Task 9, Task 11).
2. A run that is in operation while the UI reads: no `job-result.json`, or a `run-result.json` that is half written. The run shows as `no result` and the server gives no status 500 (Task 6).
3. A session folder on another drive, with a blank and a non-ASCII character in its path: the session list keeps it, and the shown command is correct for PowerShell and cmd (Task 5).
4. A `sessions.json` that is damaged, or a home folder that is not writable: `ui` starts with an empty list and says why; the damaged file is kept (Task 5).
5. A very long value: a difference value of 5,000 characters, a log hit or a thread dump of 2,000 lines. The step page wraps the value, shows the first line of a hit and opens the rest on demand (Task 13).

## API shapes

Tasks 6, 7 and 9 produce these shapes; tasks 11 to 14 consume them. Field names are exact. `?` means the field can be absent.

```ts
type Status = "PASS" | "FAIL" | "HANG" | "ERROR" | "NO_GOLDEN";
type RunSummary = { id: string; label?: string; startedAt: number; finishedAt: number; status: Status | "NO_RESULT";
                    total: number; failed: number; firstFailed?: string };            // firstFailed: scenario key
type SessionSummary = { id: string; name: string; path: string; state: "ok" | "missing" | "invalid"; error?: string;
                        scenarioCount: number; lastRun?: RunSummary };
type SessionDetail = { summary: SessionSummary; session: { name: string; suite: string; keepRuns: number; lintBaseline: string } | null;
                       suite: unknown | null;                                         // the suite file as it is
                       basic: { app: string; workDir: string; log: string[]; failLevel: string };
                       runCommand: string; scenariosDir: string; withoutGolden: number;
                       names: { unnamed: number; newCount: number } };
type ScenarioSummary = { key: string; name: string; description?: string; steps: number; golden: boolean; lastStatus?: Status };
type ScenarioDetail = { key: string; name: string; description?: string; file: string; startupTimeoutMs: number; quietMs: number;
                        stepTimeoutMs: number; ignore: { paths: string[]; attributes: string[]; valuePatterns: string[] };
                        steps: { id: string; name: string; group?: string; action: string }[] };
type ScenarioStep = { id: string; name: string; action: string; changes: string[];
                      history: { runId: string; startedAt: number; status: Status | "NONE" }[] };   // newest first, 20 maximum
type LintRow = LintEntry & { state: "new" | "baseline" | "none" };                    // LintEntry: the fields of smoker.core.model.LintEntry
type Names = { counts: { unnamed: number; proposed: number; fromFields: number; fromText: number; fromLabels: number; autoNames: number };
               baseline: { present: boolean; results: number; inBaseline: number; newCount: number; notFound: number };
               entries: LintRow[] };
type RunDetail = { summary: RunSummary; javaVersion?: string; os?: string; locale?: string; timeZone?: string; lookAndFeel?: string;
                   applicationStarts?: number; commandErrors: string[];
                   scenarios: { key: string; name: string; status: Status; note?: string; error?: string; warnings: string[];
                                dir?: string; steps: number;
                                firstFailedStep?: { id: string; name: string; differences: number; logHits: number } }[] };
type RunScenario = { key: string; name: string; status: Status; note?: string; error?: string; warnings: string[]; hasDetails: boolean;
                     steps: { id: string; name: string; group?: string; status: Status; durationMs: number;
                              differences: number; logHits: number }[] };
type RunStep = { id: string; name: string; group?: string; status: Status; durationMs: number; differences: string[];
                 logHits: { timestamp: number; source: string; line?: string; text?: string }[];
                 error?: string; threadDump?: string; screenshot?: string };          // screenshot: URL path of the file endpoint
type ApiError = { error: string };                                                    // with status 400, 403, 404, 405 or 500
```

Rules that more than one task uses:

- Worst status: `ERROR` > `HANG` > `FAIL` > `NO_GOLDEN` > `PASS` (README, "Statuses"). `failed` counts `FAIL`, `HANG` and `ERROR`.
- A session whose folder is missing: `name` is the id; in `SessionDetail`, `session` and `suite` are null, the numbers are 0 and the texts are empty.
- Each part of a URL that the server makes (the `screenshot` value) is percent-encoded.
- Readable action line, from `smoker.core.model.Action`: `CLICK #demo.greet`, `SET_TEXT #demo.name = "Kerem"`, `SELECT #demo.lang = 2`, `SET_CELL #orders.table [2, qty] = "5"`, `WAIT_FOR #demo.status text ~ "done"`, `KEY ENTER`. A locator without a name shows as the JSON of the locator. A click with `count` 2 or `button` 3 adds ` (double)` or ` (right)`; a `path` adds ` > a > b`; `row` and `column` add ` [row, column]`.

## File structure

| File | Responsibility |
|---|---|
| `smoker-core/.../model/JobResult.java` (modify) | optional field `dir` for each scenario |
| `smoker-cli/.../SessionFile.java` | read and write `session.json`; the scenario files of a session |
| `smoker-cli/.../SessionRuns.java` | run id, run folders in sequence, delete of old run folders |
| `smoker-cli/.../SessionList.java` | the session list `<home>/sessions.json`, session ids |
| `smoker-cli/.../SessionData.java` | all data of the API from the files: summaries, runs, scenarios, names, create and change |
| `smoker-cli/.../ActionText.java` | the readable action line |
| `smoker-cli/.../Lint.java`, `LintBaseline.java`, `Main.java`, `SuiteRunner.java` (modify) | lint data methods, `lint --session`, `run --session`, `ui`, `dir` |
| `smoker-cli/.../UiApi.java` | method and path to a response; no HTTP class |
| `smoker-cli/.../UiGuard.java` | the `Host`, `Origin` and content type rules |
| `smoker-cli/.../UiServer.java` | `HttpServer`, static files, headers |
| `smoker-cli/.../UiCommand.java` | the options of `ui`, the browser, the first output line |
| `smoker-ui/pom.xml`, `smoker-ui/src/main/frontend/**` | the React application and its build |
| `smoker-it/.../SelfTestIT.java` (modify) | `sessionKeepsRunsAndTheUiShowsThem` |

Front end, below `smoker-ui/src/main/frontend/src/`: `main.tsx` (router), `types.ts` (the API shapes), `api.ts`, `styles/tokens.css`, `styles/base.css`, `lib/time.ts`, `lib/diffLine.ts`, `components/` (`TopBar`, `Breadcrumb`, `SessionTabs`, `Status`, `Rows`, `Icon`, `PageState`, `Tabs`, `CopyText`), `pages/` (`Home`, `NewSession`, `SessionLayout`, `Overview`, `Settings`, `Runs`, `Run`, `RunScenario`, `RunStep`, `Scenarios`, `Scenario`, `ScenarioStep`, `Names`). Each test file is beside its source as `<name>.test.ts(x)`.

---

### Task 1: `dir` in `job-result.json`

**Files:**
- Modify: `smoker-core/src/main/java/smoker/core/model/JobResult.java`, `smoker-cli/src/main/java/smoker/cli/Main.java:164-176`, `smoker-cli/src/main/java/smoker/cli/SuiteRunner.java:441-466`, `README.md` ("Matrix report")
- Test: `smoker-core/src/test/java/smoker/core/model/JobResultTest.java`, `smoker-cli/src/test/java/smoker/cli/SuiteRunnerTest.java`

**Interfaces:**
- Produces: `JobResult.Scenario.dir` (`String`, can be null); `JobResult.of(String label, List<String> keys, List<String> dirs, List<RunResult> verdicts)`. The present `of(label, keys, verdicts)` stays and gives `dir` null.

- [ ] **Step 1: Write the failing tests.** `JobResultTest.dirIsWrittenOnlyWhenGiven`: `of("a", keys("x","y"), dirs("x.shared", null), verdicts)` gives `scenarios.get(0).dir` `"x.shared"` and `scenarios.get(1).dir` null; after `Json.toString` and a read back, the second scenario has no `dir`; `version` is 1. `JobResultTest.oldFileWithoutDirIsRead`: JSON without `dir` reads with `dir` null. In `SuiteRunnerTest`, extend one test that ends in `report()`: `job-result.json` has `dir` equal to the name for a scenario whose folder exists, and no `dir` for a scenario that did not run.
- [ ] **Step 2: Run** `mvn -B -pl smoker-core test -Dtest=JobResultTest`. Expected: FAIL (no method `of` with four parameters).
- [ ] **Step 3: Implement.** In `Main.run`, `dir` is the name when `<out>/<name>` is a folder. In `SuiteRunner.report`, `dir` is `n + ".shared"` or `n` (the choice of line 448) when that folder exists; the entry `(application start)` gets null.
- [ ] **Step 4: Run** `mvn -B verify` and `mvn -B verify -Plocale-tr`. Expected: PASS, with the present test counts plus the new tests.
- [ ] **Step 5: README.** In "Matrix report", add one line for `dir`. Commit: `WP-10: job-result.json names the result folder of each scenario (R-51)`.

### Task 2: `session.json`

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionFile.java`
- Test: `smoker-cli/src/test/java/smoker/cli/SessionFileTest.java`

**Interfaces:**
- Produces:
  - `static final String SessionFile.FILE = "session.json"`
  - fields `final Path folder; final String name; final Path suite; final int keepRuns; final Path lintBaseline;` (paths absolute and normalized)
  - `static SessionFile read(Path folder) throws IOException` — an error is an `IllegalArgumentException` whose text starts with `session: `
  - `static void write(Path folder, String name, String suite, int keepRuns, String lintBaseline) throws IOException` (atomic, `Json.writeAtomic`)
  - `Path runs()` — `folder/runs`
  - `List<Path> scenarioFiles()` — the scenario files that the suite names, in suite sequence. It reads the suite as a JSON tree, resolves each `scenarios` entry against the folder of the suite file, and gives the `*.json` files of a folder entry with `Main.scenariosIn`. A missing suite file, a missing entry or a suite that is not JSON gives an empty list or skips the entry; it throws no exception.

- [ ] **Step 1: Write the failing tests** (`TemporaryFolder`): `defaults` (only `schemaVersion` and `name`: suite `suite.json`, `keepRuns` 20, baseline `lint-baseline.json`); `unknownFieldIsAnError` (`session: unknown field 'x'`); `nameIsRequired` (`session: 'name' is required`); `schemaVersionMustBeOne` (`session: schemaVersion must be 1`); `keepRunsMustNotBeNegative` (`session: keepRuns must be 0 or more`); `missingFile` (`session: no session.json in <folder>`); `writeThenRead`; `scenarioFilesFollowTheSuite` (a folder entry and a file entry outside the session folder; golden and lint files are not in the list); `scenarioFilesOfABrokenSuiteAreEmpty`.
- [ ] **Step 2: Run** the focused test. Expected: FAIL (class not found).
- [ ] **Step 3: Implement `SessionFile`.**
- [ ] **Step 4: Run** the focused test. Expected: PASS.
- [ ] **Step 5: Commit** `WP-10: read and write session.json (R-50)`.

### Task 3: `run --session`

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionRuns.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java` (`run`, class Javadoc, `usage`), `README.md`
- Test: `smoker-cli/src/test/java/smoker/cli/SessionRunsTest.java`, `smoker-cli/src/test/java/smoker/cli/MainTest.java`

**Interfaces:**
- Consumes: `SessionFile.read`, `SessionFile.runs()`, `Main.runSuite(Map<String,String>)`.
- Produces:
  - `static String SessionRuns.newRunId(Path runs, long nowMs)` — UTC `yyyyMMdd-HHmmss`; `-2`, `-3` when the folder exists
  - `static List<Path> SessionRuns.list(Path runs)` — the direct subfolders in name sequence; no file, no link; a missing folder gives an empty list
  - `static List<String> SessionRuns.prune(Path runs, int keepRuns, String keepId)` — deletes the oldest folders of `list` until `keepRuns` remain, never `keepId`; `keepRuns` 0 deletes nothing; returns one text for each delete error
  - `static int Main.runSession(Map<String,String> o) throws Exception`

- [ ] **Step 1: Write the failing tests.** `SessionRunsTest`: `runIdIsUtcTime` (`newRunId(dir, 1795984863000L)` equals the UTC text of that instant, computed in the test with `SimpleDateFormat` and the UTC zone); `runIdGetsASuffixWhenTheFolderExists` (`-2`, then `-3`); `listIgnoresFilesAndLinks`; `pruneKeepsTheNewest`; `pruneNeverDeletesTheKeptRun` (`keepRuns` 1, `keepId` is the oldest name: the oldest stays, and one newer stays); `pruneZeroKeepsAll`; `pruneLeavesAFileInRuns`. `MainTest`: `sessionWithSuiteIsRefused` (`run --session x --suite y` gives 2 and `run: --session cannot be used with --suite`; the same for `--out` and `--scenarios`); `sessionWithoutFileGivesExitCode2`; `sessionWithUnknownOptionGivesExitCode2`.
- [ ] **Step 2: Run** the two focused tests. Expected: FAIL.
- [ ] **Step 3: Implement.** `Main.run` calls `runSession` when `o` has `session`, before the suite check. `runSession` permits the options `session`, `agent`, `strict`, `timeout`, `label`; it makes the run id, calls `runSuite` with `suite` and `out` filled in, then calls `prune` with the new id and prints each returned text as `run: <text>` on stderr. The exit code is that of `runSuite`.
- [ ] **Step 4: Run** the focused tests, then `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: README.** Add the section "Session folder" (the tree and the table of spec section 5; `runs/` belongs to the tool) and `run --session` to "Use" and to the usage text. Mark the full run "not tested" until Task 15. Commit `WP-10: run --session keeps each run in its own folder (R-50, R-51)`.

### Task 4: Lint data and `lint --session`

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/Lint.java`, `LintBaseline.java`, `Main.java:415-503`, `README.md` ("Lint")
- Test: `smoker-cli/src/test/java/smoker/cli/LintTest.java`, `MainTest.java`

**Interfaces:**
- Consumes: `SessionFile.scenarioFiles()`, `SessionFile.lintBaseline`, `SessionRuns.list`.
- Produces:
  - `static final class Lint.Counts { int unnamed, proposed, fromFields, fromText, fromLabels, autoNames; }` and `static Counts Lint.counts(List<LintEntry>)`
  - `static Lint.Loaded Lint.loadSession(SessionFile s) throws IOException` — first the `*.lint.json` files beside the scenario files of the session, then `Lint.load` of the last folder of `SessionRuns.list`; one entry for each `joinKey`, the first wins
  - `static final class LintBaseline.Comparison { List<LintEntry> newEntries; int results, inBaseline, newCount, notFound; }` and `static Comparison LintBaseline.compare(List<LintEntry> entries, Set<String> baselineKeys)`
  - `static LintBaseline LintBaseline.readChecked(Path file) throws IOException` — the read and the checks of `Main.java:443-449`

- [ ] **Step 1: Write the failing tests.** `LintTest`: `countsBySource`; `summaryTextIsUnchanged` (a fixed list gives the exact present string); `compareCountsNewAndNotFound`; `sessionSetIsLintFilesAndTheNewestRun` (two run folders with different entries: the entries of the older run are not in the result). `MainTest`: `lintSessionUsesTheBaselineOfTheSession` (`lint --session <folder> --write-baseline` writes `lint-baseline.json` in the session folder and gives 0; `lint --session <folder> --baseline` then gives 0 and `0 new, 0 baseline entries not found`); `lintSessionWithRunIsRefused` (exit code 2).
- [ ] **Step 2: Run** the focused tests. Expected: FAIL.
- [ ] **Step 3: Implement.** `Lint.summary` and `Main.lint` use the new methods. With `--session`, `--baseline` and `--write-baseline` without a value use `SessionFile.lintBaseline`; without `--session` the present error text stays.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test`. Expected: PASS; no present lint test changes.
- [ ] **Step 5: README** ("Lint": `lint --session`). Commit `WP-10: lint --session reads the names of a session (R-51)`.

### Task 5: Session list and the shown command

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionList.java`
- Test: `smoker-cli/src/test/java/smoker/cli/SessionListTest.java`

**Interfaces:**
- Produces:
  - `static final class SessionList.Entry { String id; String path; }`
  - `SessionList(Path home)` — reads `<home>/sessions.json` (`{"version":1,"sessions":[...]}`); `String message()` gives the text for a damaged file, else null
  - `List<Entry> entries()`, `Entry find(String id)`, `Entry add(Path folder, String name) throws IOException` (the same normalized path gives the present entry), `boolean remove(String id) throws IOException`
  - `static String SessionList.idOf(String name, Collection<String> used)`
  - `static String SessionList.runCommand(Path cliJar, Path agentJar, Path folder)` — `java -jar "<cli>" run --session "<folder>" --agent "<agent>"`; a null `agentJar` gives `"<path of smoker-agent.jar>"`

- [ ] **Step 1: Write the failing tests.** `idComesFromTheName` (`p2.product` gives `p2-product`); `idUsesLocaleRoot` (`INIT` gives `init`; this fails in `-Plocale-tr` if the default locale is used); `usedIdGetsASuffix` (`-2`, `-3`); `emptyNameGivesSession` (`...` gives `session`); `addThenReadAgain` (a path with a blank and `ş`); `samePathIsNotAddedTwice`; `removeKeepsTheFiles`; `damagedFileIsKept` (text that is not JSON: `entries()` is empty, `sessions.json.damaged` exists, `message()` starts with `ui: sessions.json was not readable`); `homeThatIsAFileGivesAnIOExceptionOnAdd`; `runCommandQuotesEachPath`; `runCommandWithoutAgentHasThePlaceholder`.
- [ ] **Step 2: Run** the focused test. Expected: FAIL.
- [ ] **Step 3: Implement.** Writes are atomic (`Json.writeAtomic`); `add` and `remove` create `<home>` when it is missing.
- [ ] **Step 4: Run** the focused test with and without `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: Commit** `WP-10: the session list and the shown run command (R-52)`.

### Task 6: Run data

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionData.java`
- Test: `smoker-cli/src/test/java/smoker/cli/SessionDataRunsTest.java`

**Interfaces:**
- Consumes: `SessionFile`, `SessionRuns.list`, `JobResult` with `dir`, `RunResult`, `SuiteResult`.
- Produces (the nested result classes have public fields with the names of "API shapes"):
  - `static final class SessionData.NotFound extends RuntimeException` — the API turns it into status 404
  - `static List<RunSummary> SessionData.runs(SessionFile s)` — newest first
  - `static RunDetail SessionData.run(SessionFile s, String runId)`
  - `static RunScenario SessionData.runScenario(SessionFile s, String runId, String key)`
  - `static RunStep SessionData.runStep(SessionFile s, String runId, String key, String stepId, String urlPrefix)` — `screenshot` is `urlPrefix + "/files/" + dir + "/" + file` when the file exists
  - `static Path SessionData.screenshot(SessionFile s, String runId, String dir, String file)` — only a `.png` file directly in `runs/<runId>/<dir>/`; each other name, `..`, a separator in a part, or a path that leaves `runs/` throws `NotFound`
  - `static RunResult.Status SessionData.worst(Collection<RunResult.Status>)`

- [ ] **Step 1: Write the failing tests** with run folders written by the test (`Json.write` of `JobResult`, `RunResult`, `SuiteResult`): `runsAreNewestFirst`; `statusOfARunIsTheWorstScenarioStatus`; `runWithoutJobResultIsNoResult`; `runWithAHalfWrittenJobResultIsNoResult` (the file holds `{"scenarios":[`); `scenarioVerdictComesFromJobResult` (job result `FAIL` with a note, `run-result.json` says `PASS`: the result says `FAIL` and has the note); `scenarioWithoutDirHasNoDetails` (`hasDetails` false, no steps); `scenarioWithAHalfWrittenRunResultHasNoDetails`; `firstFailedStepHasItsCounts`; `stepHasDifferencesLogHitsAndTheScreenshotUrl`; `stepWithoutScreenshotFileHasNoUrl`; `unknownRunScenarioOrStepIsNotFound`; `screenshotUrlEncodesEachPart` (a scenario folder `a b`); `screenshotRefusesAPathThatLeavesRuns` (`dir` `..`, `file` `../x.png`, `file` `x.json`, `dir` `a/b`).
- [ ] **Step 2: Run** the focused test. Expected: FAIL.
- [ ] **Step 3: Implement.** `runScenario` and `runStep` leave out `StepResult.actual`. The step values in the files have the report prefix on `screenshot` (`<dir>/s004.png`) only in memory, not in `run-result.json`: use the bare file name of the file.
- [ ] **Step 4: Run** the focused test. Expected: PASS.
- [ ] **Step 5: Commit** `WP-10: run data of a session from the run folders (R-53)`.

### Task 7: Session, scenario and name data; create and change

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/ActionText.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionData.java`
- Test: `smoker-cli/src/test/java/smoker/cli/ActionTextTest.java`, `SessionDataTest.java`

**Interfaces:**
- Consumes: Tasks 2, 4, 5, 6; `ScenarioFiles.readScenario`, `readGolden`, `goldenPath`; `SnapshotDiff.diff`; `SuiteFile.read`; `RunHistory.runOf` and `add`.
- Produces:
  - `static String ActionText.of(Action a)` — the rule of "API shapes"
  - `static SessionSummary SessionData.summary(SessionList.Entry e)` — state `missing` when the folder or `session.json` is missing; `invalid` with the text of `SuiteFile.read` or of `SessionFile.read`
  - `static SessionDetail SessionData.detail(SessionList.Entry e, Path cliJar, Path agentJar)`
  - `static List<ScenarioSummary> SessionData.scenarios(SessionFile s)`, `static ScenarioDetail SessionData.scenario(SessionFile s, String key)`, `static ScenarioStep SessionData.scenarioStep(SessionFile s, String key, String stepId)`
  - `static Names SessionData.names(SessionFile s)`, `static String SessionData.namesPatch(SessionFile s)` (`Lint.patch`)
  - `static SessionList.Entry SessionData.create(SessionList list, JsonObject body) throws IOException`, `static void SessionData.change(SessionList.Entry e, JsonObject body) throws IOException` — a wrong value is an `IllegalArgumentException` with a `session: ` text, which the API turns into status 400

Request bodies: create `{"mode":"create","path","name","app","workDir","log":[..],"failLevel"}`; add `{"mode":"add","path","name"?}`; change `{"name","keepRuns","app","workDir","log":[..],"failLevel"}`.

- [ ] **Step 1: Write the failing tests.** `ActionTextTest`: one test for each example line of "API shapes", and `locatorWithoutNameShowsAsJson`. `SessionDataTest`: `missingFolderIsMissing`; `newSessionIsInvalidWithTheSuiteText`; `summaryHasTheLastRun`; `scenarioKeyIsTheFileNameWithoutExtension`; `scenarioListHasGoldenAndLastStatus`; `goldenChangesCompareWithTheNearestEarlierSnapshot` (step 2 has no golden: step 3 compares with step 1); `firstStepSaysFirstGolden` (the exact text `first golden: no earlier step to compare`); `stepHistoryComesFromTheKeptRuns` (three run folders: three entries, newest first; a run without that step gives `NONE`); `stepHistoryHasTwentyEntriesAtMost`; `namesMarkNewAgainstTheBaseline`; `namesWithoutBaselineFile` (`present` false, each state `none`); `createWritesTheSessionFiles` (`session.json`, `suite.json` with `app`, `workDir`, `agentConfig.log`, `agentConfig.failLevel` and `"scenarios":["scenarios"]`, the folder `scenarios`, `.gitignore` with the line `runs/`); `createRefusesAFolderThatIsNotEmpty` (`session: the folder is not empty: <path>`); `createNeedsAnAbsolutePath` (`session: 'path' must be an absolute path`); `createNeedsAnApp` (`session: 'app' is required`); `appWithALineBreakIsRefused`; `addTakesAFolderWithSessionJson`; `addOfAFolderWithOnlySuiteJsonNeedsAName`; `addOfAnEmptyFolderIsRefused` (`session: no session.json and no suite.json in <path>`); `changeKeepsTheOtherSuiteFields` (`before` and `resetScenario` stay as they are).
- [ ] **Step 2: Run** the focused tests. Expected: FAIL.
- [ ] **Step 3: Implement.** `create` and `change` write each file atomically and overwrite no file that `create` did not make. `change` edits the JSON tree of the suite file.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: Commit** `WP-10: session, scenario and name data; create and change a session (R-50, R-53)`.

### Task 8: Module `smoker-ui` and its build

**Files:**
- Create: `smoker-ui/pom.xml`, `smoker-ui/src/main/frontend/` (`package.json`, `package-lock.json`, `vite.config.ts`, `tsconfig*.json`, `index.html`, `src/main.tsx`, `src/vitest-setup.ts`, `src/smoke.test.tsx`)
- Modify: `pom.xml` (module `smoker-ui` before `smoker-cli`; the plugin version), `smoker-cli/pom.xml` (dependency `smoker-ui`), `.gitignore` (`node_modules/`; `.superpowers/` is there already), `.gitlab-ci.yml` (build image and the two properties), `README.md` ("Build")

**Interfaces:**
- Produces: the jar `smoker-ui` with the built files below `smoker/ui/static/`, with `smoker/ui/static/index.html` that has `<div id="root">`. Maven properties `smoker.node.downloadRoot` (default `https://nodejs.org/dist/`) and `smoker.npm.registry` (default `https://registry.npmjs.org/`).

- [ ] **Step 1: Make the application.** In `smoker-ui/src/main/`, run `npm create vite@latest frontend -- --template react-ts`. Remove the example content and assets. Add `react-router`, and the dev packages `vitest`, `jsdom`, `@testing-library/react`, `@testing-library/dom`, `@testing-library/jest-dom`, `@testing-library/user-event`. `vite.config.ts`: `base: '/'`, `build.outDir: '../../../target/classes/smoker/ui/static'`, `build.emptyOutDir: true`, `server.proxy: { '/api': 'http://127.0.0.1:8765' }`, `test: { environment: 'jsdom', setupFiles: ['./src/vitest-setup.ts'] }`. Scripts: `"test": "vitest run"`, `"build": "tsc -b && vitest run && vite build"`. Make `package-lock.json` against the public registry.
- [ ] **Step 2: Write the test** `src/smoke.test.tsx`: the root component renders a heading with the text `s.smoker`.
- [ ] **Step 3: Write `smoker-ui/pom.xml`** (packaging `jar`): frontend-maven-plugin 2.0.2 with `installDirectory` `target`, `workingDirectory` `src/main/frontend`, and three executions in `generate-resources`: `install-node-and-npm` (`nodeVersion` `v26.13.1`, `nodeDownloadRoot` `${smoker.node.downloadRoot}`), `npm` with `ci` and `npmRegistryURL` `${smoker.npm.registry}`, `npm` with `run build`.
- [ ] **Step 4: Run** `mvn -B -pl smoker-ui package`, then `unzip -l smoker-ui/target/smoker-ui-*.jar | grep "smoker/ui/static/index.html"`. Expected: BUILD SUCCESS, one test passed in the npm output, and the file is in the jar. If the plugin fails on JDK 27, use JDK 21 (Global Constraints) and write the fact into the README.
- [ ] **Step 5: Run** `mvn -B package`, then `unzip -l smoker-cli/target/smoker-cli.jar | grep -c "smoker/ui/static/"`. Expected: a number above 0. `unzip -l smoker-agent/target/smoker-agent.jar | grep -c "smoker/ui"` gives 0.
- [ ] **Step 6: Build files and README.** `.gitlab-ci.yml`: image `maven:3.9-eclipse-temurin-21` and the two properties in the `mvn` line, with a comment that the image name is not tested. README "Build": Maven needs JDK 17 or later (in place of "JDK 8-21"), the build downloads Node, the two properties for Nexus (not tested behind Nexus), the tests on a JRE 8 with `-Djvm`. Commit `WP-10: module smoker-ui builds the web UI into the CLI jar (R-52)`.

### Task 9: API

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/UiApi.java`
- Test: `smoker-cli/src/test/java/smoker/cli/UiApiTest.java`

**Interfaces:**
- Consumes: all `SessionData` methods, `SessionList`.
- Produces:
  - `static final class UiApi.Response { int status; String contentType; byte[] body; String fileName; }` (`fileName` not null gives a download)
  - `UiApi(SessionList list, Path cliJar, Path agentJar)`
  - `Response handle(String method, String rawPath, byte[] body)` — `rawPath` is the path of the request as it came, still percent-encoded, without the query. The method splits it at `/` and then decodes each part as UTF-8.

Routes: the table of spec section 7.2. JSON is `application/json; charset=utf-8`. `NotFound` gives 404, `IllegalArgumentException` gives 400, an unknown path gives 404, a wrong method gives 405, each other exception gives 500 with `{"error":"<class>: <message>"}`. Each error body is `ApiError`.

- [ ] **Step 1: Write the failing tests** on temporary folders: one test for each row of the table (status 200 and one field of the shape); `keyWithSpecialCharactersIsDecoded` (the scenario key `(application start)` as `%28application%20start%29` and a key `a b#c%` in its encoded form give the correct scenario); `encodedSlashInAKeyDoesNotSplitThePath` (`a%2Fb` is one part and gives 404, not another route); `unknownSessionIs404`; `wrongMethodIs405`; `badBodyIs400` (not JSON; and JSON that is not an object); `namesPatchIsADownload` (`fileName` `names.patch`); `screenshotIsAPng` (content type `image/png`); `screenshotOutsideRunsIs404`; `deleteRemovesFromTheListOnly` (the folder still exists).
- [ ] **Step 2: Run** the focused test. Expected: FAIL.
- [ ] **Step 3: Implement `UiApi`.**
- [ ] **Step 4: Run** the focused test. Expected: PASS.
- [ ] **Step 5: Commit** `WP-10: the API of the web UI (R-52, R-53)`.

### Task 10: Server and the `ui` command

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/UiGuard.java`, `UiServer.java`, `UiCommand.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java` (`main`, class Javadoc, `usage`), `README.md`
- Test: `smoker-cli/src/test/java/smoker/cli/UiGuardTest.java`, `UiServerTest.java`, `MainTest.java`

**Interfaces:**
- Consumes: `UiApi.handle`, `SessionList`, the classpath resources `smoker/ui/static/**` of Task 8.
- Produces:
  - `static boolean UiGuard.permits(String method, String host, String origin, String contentType, int port)`
  - `UiServer(UiApi api, int port)`, `int start() throws IOException` (returns the bound port; `java.net.BindException` for a port in use), `void stop()`
  - `static int UiCommand.run(Map<String,String> o) throws Exception` — options `port` (default 8765), `no-open`, `home` (default `<user.home>/.smoker`), `session`, `agent`

- [ ] **Step 1: Write the failing tests.** `UiGuardTest`: `hostMustBeLoopbackWithThePort` (`127.0.0.1:8765` and `localhost:8765` pass; `example.org`, `127.0.0.1:9999`, null and `127.0.0.1.example.org:8765` fail); `getNeedsNoOrigin`; `postNeedsJsonAndTheOwnOrigin` (`http://127.0.0.1:8765` and `http://localhost:8765` pass with `application/json` and with `application/json; charset=utf-8`; a missing origin, another origin and `text/plain` fail). `UiServerTest` (server on port 0, requests through a `java.net.Socket`, because `HttpURLConnection` does not send a changed `Host`): `apiHasTheSecurityHeaders` (`X-Content-Type-Options: nosniff`, `Cache-Control: no-store`); `rootGivesIndexHtml`; `unknownPathGivesIndexHtmlWithStatus200` (`/sessions/x/runs`); `assetIsServedWithItsType` (the test reads the first `/assets/` script address from `index.html` and gets it: status 200 and a JavaScript content type); `wrongHostIs403`; `postWithoutOriginIs403`; `staticPathCannotLeaveTheFolder` (`/..%2f..%2fMETA-INF/MANIFEST.MF` gives `index.html` or 404, never the manifest); `headIsAnswered`. `MainTest`: `uiWithUnknownOptionGivesExitCode2`; `uiWithAPortThatIsNotANumberGivesExitCode2`; `uiWithASessionFolderWithoutSessionJsonGivesExitCode2` (the `session: ` text on stderr); `uiWithAHomeThatCannotBeWrittenGivesExitCode2` (`--home` is a file, with `--session`: `ui: cannot write` on stderr).
- [ ] **Step 2: Run** the focused tests. Expected: FAIL.
- [ ] **Step 3: Implement.** `UiServer`: `HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0)`, a fixed pool of 4 threads, one context `/`. It calls `UiGuard`, then `UiApi` for `/api/v1/`, else the static file. `index.html` gets `Cache-Control: no-cache`, so a new build shows after a reload. `UiCommand`: it adds `--session` to the list with the name from `SessionFile.read` (an error gives the text and 2), finds the CLI jar from the code source of `Main` and the agent jar (`--agent`, else `smoker-agent.jar` beside the CLI jar when it exists), prints `SessionList.message()` on stderr when not null, prints `ui: http://127.0.0.1:<port>/` as the first line on stdout, opens the browser with `java.awt.Desktop` when `--no-open` is absent and the desktop permits it, and then waits. A port in use gives `ui: port <n> is in use; give --port` and 2.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: Check by hand.** `java -jar smoker-cli/target/smoker-cli.jar ui --no-open --port 8765` and `curl -s http://127.0.0.1:8765/api/v1/sessions`. Expected: the `ui:` line and a JSON list. Stop the command.
- [ ] **Step 6: README** (section "Web UI": the command, the option table of spec section 7, the session list, the five protection rules; `ui` in the usage text). Commit `WP-10: the ui command serves the API and the web UI on 127.0.0.1 (R-52)`.

### Task 11: UI foundation

**Files:**
- Create, below `smoker-ui/src/main/frontend/src/`: `types.ts`, `api.ts`, `styles/tokens.css`, `styles/base.css`, `lib/time.ts`, `components/` (`Icon.tsx`, `Status.tsx`, `Rows.tsx`, `Breadcrumb.tsx`, `TopBar.tsx`, `SessionTabs.tsx`, `Tabs.tsx`, `PageState.tsx`, `CopyText.tsx`), `pages/SessionLayout.tsx`, and the test files
- Modify: `main.tsx` (the router with all routes of spec section 8; a page that is not built yet shows its title)

**Interfaces:**
- Consumes: the API of Task 9.
- Produces:
  - `types.ts`: the types of "API shapes", exact
  - `api.ts`: `getSessions()`, `getSession(id)`, `createSession(body)`, `changeSession(id, body)`, `removeSession(id)`, `getScenarios(id)`, `getScenario(id, key)`, `getScenarioStep(id, key, stepId)`, `getNames(id)`, `namesPatchUrl(id)`, `getRuns(id)`, `getRun(id, runId)`, `getRunScenario(id, runId, key)`, `getRunStep(id, runId, key, stepId)`. Each path part goes through `encodeURIComponent`. A response that is not 2xx throws `ApiFailure` with `status` and `message` (the `error` text)
  - `lib/time.ts`: `formatTime(ms: number, now: number): string` (`today 20:41`, `yesterday 17:02`, `27 Nov 09:30`) and `formatDuration(ms: number): string` (`41 s`, `3 min`)
  - `<Status value={Status | "NO_RESULT" | "NONE" | "NO_RUN"} />` — words `Passed`, `Failed`, `Error`, `Hang`, `No golden`, `No result` (`NO_RESULT`), `Not run` (`NONE`), `No run` (`NO_RUN`, a session without a run); `PASS` has no tint
  - `<RowLink to status? name sub? fact? />`, `<Fold status label fact>` (a `details` element), `<Rows boxed?>`
  - `<Breadcrumb items={{label, to?}[]} />` — the last item is the current page; below 640 px it shows one link back to the parent
  - `<PageState.Loading />`, `<PageState.Failure error />`, `<PageState.Empty title action?>{text}</PageState.Empty>`
  - `<CopyText text label />`, `<Tabs items active onChange />`, `<Icon name />` with `check`, `cross`, `ring`, `alert`, `right`, `left`, `plus`, `copy`

- [ ] **Step 1: Copy the tokens.** `styles/tokens.css` gets the `:root` blocks of the mockup with their values unchanged, and the scale of quality rule 8.
- [ ] **Step 2: Write the failing tests.** `api.test.ts`: `encodesEachPathPart` (key `(application start)` and key `a b#c%`: the fetch URL has the `encodeURIComponent` form); `failureHasStatusAndMessage`. `time.test.ts`: the three date forms and the two duration forms with a fixed `now`. `Status.test.tsx`: each status shows its word; the icon has `aria-hidden`; `PASS` has no tint class. `Rows.test.tsx`: a `RowLink` is a link with the name; `Fold` is closed at the start and shows its label. `Breadcrumb.test.tsx`: a `nav` with the label `Breadcrumb`; the last item has `aria-current="page"` and is no link. `PageState.test.tsx`: `Failure` shows the message of an `ApiFailure`; `Loading` has `aria-busy`.
- [ ] **Step 3: Run** `npm test`. Expected: FAIL.
- [ ] **Step 4: Implement** with the `frontend-design` skill (Global Constraints). The component CSS comes from the mockup classes: `.topbar`, `.crumbs`, `.sessiontabs`, `.status`, `.row`, `.fold`, `.tabs`, `.btn`, `.sk`, the focus ring, the selection color, the 640 px rules and the reduced-motion rule.
- [ ] **Step 5: Run** `npm test`, then the Impeccable detector (Global Constraints). Expected: PASS; no finding, or each finding has a reason.
- [ ] **Step 6: Commit** `WP-10: foundation of the web UI: tokens, API module, shared components (R-53)`.

### Task 12: Pages Home, New session, Overview, Settings

**Files:**
- Create: `pages/Home.tsx`, `NewSession.tsx`, `Overview.tsx`, `Settings.tsx` and their tests
- Modify: `main.tsx` (loaders of these routes)

**Interfaces:**
- Consumes: Task 11; `getSessions`, `getSession`, `createSession`, `changeSession`, `removeSession`.

- [ ] **Step 1: Write the failing tests** with example API data. `Home.test.tsx`: `failedSessionsComeFirst`; `failedCardHasTheFirstFailedScenarioAndTheTime`; `noLineAboveTheCards`; `missingFolderShowsThePathAndRemove`; `invalidSessionWithoutScenarioShowsAHint` (not the failure color); `noSessionShowsTheEmptyState` (`No session yet` and a `New session` link). `NewSession.test.tsx`: `createSendsTheFormAndOpensTheSession`; `serverErrorShowsBesideTheForm` (the `error` text of status 400); `eachFieldHasALabel`; `addNeedsANameOnlyWhenTheServerAsksForIt`. `Overview.test.tsx`: three blocks with one fact and one link each; `runCommandHasACopyButton`. `Settings.test.tsx`: `saveSendsOnlyTheBasicFields`; `otherSuiteFieldsAreReadOnlyWithTheHint` (the text names `suite.json`); `removeAsksOnceAndKeepsTheFiles` (the confirm text says that no file is deleted).
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.** A form field border has a contrast of 3:1 or more. The folder field is a text field with the hint that the path is typed or pasted. No modal dialog: the confirm of `Remove from the list` is inline.
- [ ] **Step 4: Run** `npm test` and the detector. Expected: PASS.
- [ ] **Step 5: Commit** `WP-10: pages Home, New session, Overview and Settings (R-52, R-53)`.

### Task 13: Run pages

**Files:**
- Create: `lib/diffLine.ts`, `pages/Runs.tsx`, `Run.tsx`, `RunScenario.tsx`, `RunStep.tsx` and their tests
- Modify: `main.tsx`

**Interfaces:**
- Consumes: Task 11; `getRuns`, `getRun`, `getRunScenario`, `getRunStep`.
- Produces: `parseDiffLine(line: string): { path: string; attr: string; expected: string; actual: string } | null`

- [ ] **Step 1: Write the failing tests.** `diffLine.test.ts`: `'CHANGED [Demo]/#demo.result .text: expected="Hello" actual="Merhaba"'` gives path `[Demo]/#demo.result`, attr `text`, expected `"Hello"`, actual `"Merhaba"`; `'CHANGED p .cells[0][1]: expected="tr" actual="de"'` gives attr `cells[0][1]`; `'CHANGED p .enabled: expected=<null> actual=false'` parses; `'CHANGED p .items: expected=3 rows actual=2 rows'` parses; `'MISSING [Demo]/#old'`, `'UNEXPECTED [Demo]/#new'` and a `WARN` line give null; a line where ` actual=` occurs two times gives null. `Run.test.tsx`: title `1 of 12 scenarios failed`; title `All 12 scenarios passed` with no failure; title `12 scenarios, 2 without golden` with `NO_GOLDEN` and no failure; a failed scenario is a row with its first failed step and its counts; passed scenarios are in one closed fold; a `NO_GOLDEN` scenario is a row, not in the fold; `NO_RESULT` shows `No result` and the hint that the run did not end; `runDetailsAreInAFold`. `RunScenario.test.tsx`: steps in groups; only a step that did not pass has a tint; `withoutDetailsShowsTheVerdictAndAHint`. `RunStep.test.tsx`: the tab labels have the counts; `Thread dump` and `Error` show only when present; the expected value has no failure class and the actual value has it; a line that does not parse shows as it is; `longValueWraps` (a value of 5,000 characters has the wrap class and the page has no horizontal scroll container); `logHitShowsItsFirstLineAndOpens` (a hit of 2,000 lines shows one line until the user opens it); `noScreenshotSaysSo`.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.** The session tabs show on `Runs` only; the three pages below have the breadcrumb. The step tabs keep the selected tab in the URL query (`?tab=log`), so a link opens the same tab.
- [ ] **Step 4: Run** `npm test` and the detector. Expected: PASS.
- [ ] **Step 5: Commit** `WP-10: run pages: runs, one run, one scenario, one step (R-53)`.

### Task 14: Scenario pages and Names

**Files:**
- Create: `pages/Scenarios.tsx`, `Scenario.tsx`, `ScenarioStep.tsx`, `Names.tsx` and their tests
- Modify: `main.tsx`

**Interfaces:**
- Consumes: Task 11; `getSession` (for `scenariosDir`), `getScenarios`, `getScenario`, `getScenarioStep`, `getNames`, `namesPatchUrl`; `parseDiffLine` of Task 13.

- [ ] **Step 1: Write the failing tests.** `Scenarios.test.tsx`: rows with name, last status and number of steps; `noScenarioShowsTheFolderAndTheRecordHint` (the path with a copy button and the text `record --scenario`). `Scenario.test.tsx`: steps in groups with the action line in the monospace class; ignore rules, time limits and the file path are in a fold. `ScenarioStep.test.tsx`: the tabs `Golden changes` and `History`; a golden change shows the two values without the failure class; the first step shows `first golden: no earlier step to compare`; each history row links to its run. `Names.test.tsx`: the three facts; a row has window, component, proposed name and the `new` mark; `componentIsFieldElseTextElseLabel`; a row opens to all fields; `withoutBaselineThereIsNoNewMark`; `downloadLinksToThePatch` (`href` is `namesPatchUrl(id)`); `noEntryShowsTheEmptyState`.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test`, the detector, then `mvn -B package`. Expected: PASS, BUILD SUCCESS.
- [ ] **Step 5: Look at each page.** Make a session folder from `smoker-demo/suite` (Task 15 shows how), run `run --session` two times, start `ui`, and take screenshots of each route of spec section 8 at 1280 px and 480 px with `impeccable shot <url> --viewport 1280x800,480x800`. Compare with the mockup. Correct what differs from the mockup or breaks a quality rule.
- [ ] **Step 6: Commit** `WP-10: scenario pages and the Names page (R-53)`.

### Task 15: `SelfTestIT`

**Files:**
- Modify: `smoker-it/src/test/java/smoker/it/SelfTestIT.java`, `CLAUDE.md` (the `SelfTestIT` paragraph)

**Interfaces:**
- Consumes: the CLI jar with `run --session`, `lint --session`, `ui`; the helpers `cli`, `suiteBase`, `suiteApp`, `writeSuite`, `read`.
- Produces: the test `sessionKeepsRunsAndTheUiShowsThem`; the helper `private static Process startUi(Path home, Path session, int[] port)` that starts `ui --port 0 --no-open --home <home> --session <session>`, reads the first output line and puts the port into `port[0]`.

- [ ] **Step 1: Write the test.** Session folder `work/session-demo`: `scenarios/short.json` from `smoker-demo/suite/short.json`, `suite.json` from `suiteBase` with `screenshots` off and `"scenarios":["scenarios"]`, `session.json` with the name `demo`. Then the five steps of spec section 11, with these assertions: run 1 exit code 0 and NO_GOLDEN; `approve --run runs/<id>/short --scenario scenarios/short.json` exit code 0; run 2 exit code 0 and PASS; `runs/` has two folders; each `job-result.json` has `"dir": "short"`; `lint --session` exit code 0; `GET /api/v1/sessions` has `"name": "demo"` and the last status `PASS`; `GET /api/v1/sessions/demo/scenarios/short/steps/s001` has two history entries; `GET /` and `GET /sessions/x/runs` give the same body, which contains `id="root"`; a socket request with `Host: example.org` gives status 403; the process is destroyed in `finally`; with `keepRuns` 1 a third run leaves one folder, whose name is the newest id.
- [ ] **Step 2: Run** `mvn -B verify -Dit.test=SelfTestIT#sessionKeepsRunsAndTheUiShowsThem -Dfailsafe.failIfNoSpecifiedTests=false`. Expected: PASS. Do not type into the demo windows while it runs.
- [ ] **Step 3: Run** `mvn -B verify`, then `mvn -B verify -Plocale-tr`. Expected: PASS in the two runs. Write down the test counts of each module.
- [ ] **Step 4: Update `CLAUDE.md`** (the `SelfTestIT` paragraph gets the WP-10 check). Commit `WP-10: SelfTestIT checks run --session and the ui command (R-50 to R-53)`.

### Task 16: Documents, audit and completion

**Files:**
- Modify: `README.md`, `docs/architecture.md`, `docs/development-plan.md`, `docs/requirements.md`, `CLAUDE.md`
- Create: `docs/wp-10-windows-check.md`

- [ ] **Step 1: Search the documents.** `grep -rn "JDK 8\|smoker-out\|job-result\|run --suite\|lint --run\|No socket protocol" README.md CLAUDE.md docs/*.md`. Correct each place that the work package made wrong.
- [ ] **Step 2: Write the documents** of spec sections 12 and 13: `docs/architecture.md` (diagram, module map with `smoker-ui` and the `Session*` and `Ui*` classes, a section for the UI server; decision 3 stays true for WP-10); `docs/development-plan.md` (decision 10, WP-10 to WP-15, the new WP-06 item, the open order against the field phase); R-50 to R-53 in the plan section that adds requirements; `CLAUDE.md` (commands, a state section with the test counts of Task 15 and the "not tested" list of spec section 15).
- [ ] **Step 3: Write `docs/wp-10-windows-check.md`:** the procedure for the owner on the Windows PC with `p2.product` (completion criterion 2), in the form of `docs/wp-09-windows-check.md`: make a session in the UI, record one scenario into its folder, run `run --session` two times, and look at each route of spec section 8. It names the report file `docs/wp-10-windows-report.md`.
- [ ] **Step 4: Audit.** Run `/impeccable audit` on the built UI at 1280 px and 480 px, in the light and the dark set. Expected: no P0 and no P1 finding (completion criterion 3). Correct each P0 and P1 finding and run the audit again.
- [ ] **Step 5: Run** `mvn -B verify` and `mvn -B verify -Plocale-tr` one more time. Expected: PASS.
- [ ] **Step 6: Commit** `WP-10: documents for sessions and the web UI (R-50 to R-53)`. Do not push and do not open a pull request without the owner.

## Completion

WP-10 is code complete when Tasks 1 to 16 are done and criteria 1 and 3 of spec section 11 pass: `mvn -B verify` and `mvn -B verify -Plocale-tr` on macOS, the three jobs of the Windows workflow (a push to `hosted-check/**`, which the owner approves), and the audit with no P0 and no P1 finding. WP-10 is complete when the owner also does the check of `docs/wp-10-windows-check.md` on the Windows PC and the report is in `docs/`. Do not report WP-10 as complete before that.
