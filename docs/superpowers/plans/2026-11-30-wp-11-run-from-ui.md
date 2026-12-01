# WP-11 Web UI, Part 2: Start a Run, Live Status, Token Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The web UI starts and stops a run of a session, shows its progress while it runs, and the server refuses each API request that has no token.

**Architecture:** The `ui` server starts `run --session` as a child process. `run --session` gets a run id option, a lock file that marks a run in progress, a stop file and a progress file. The agent reads the stop file, ends the scenario after the step in work and closes the application in its three stages. The server reads the files of the run folder and sends the full live state over server-sent events from one thread. A token of each server start guards each API request; the page keeps it in `localStorage` and sends it as a header.

**Tech Stack:** Java 8 source level, Maven on JDK 21 or later, JUnit 4, relocated Gson (`smoker.core.io.Json`), JDK `com.sun.net.httpserver`, `java.nio.channels.FileLock`. Front end as in WP-10: React 19, TypeScript, React Router (Data mode), Vitest, React Testing Library. The browser `EventSource`; no new npm package.

**Spec:** `docs/superpowers/specs/2026-11-30-wp-11-run-from-ui-design.md`. Base: `docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md`. The spec wins where this plan and the spec differ.

## Global Constraints

- Java 8 source level in all Java code: no `var`, `List.of`, `String.isBlank`, `Files.readString`. JSON only through `smoker.core.io.Json`.
- No new runtime dependency in the agent jar or the CLI jar. No new npm package.
- All case conversion uses `Locale.ROOT`. All new CLI texts are ASCII.
- The module `smoker-agent` changes only in Task 4 (the key `stopFile`). No socket and no other channel to the agent. `run` without `--session` behaves as today; its output and its files do not change.
- New Java classes go into the package `smoker.cli`: `Session*` for file logic, `Ui*` for HTTP.
- The files of the run folder are the source of the state of a run. The server keeps in memory only the child process that it started, its session id and its run id, and the open streams.
- The protection rules 1 to 5 of WP-10 stay. The token is rule 6: status 401, after rules 1 and 2 (status 403).
- The UI never shows a password (F-19). It adds no data source except `cli-output.log`.
- The pages use the present components and CSS tokens of WP-10. No UI component library. Each UI task (Tasks 2, 9, 10): load the `frontend-design` skill before the first UI code, and run `impeccable detect` on the changed files before the task is complete; the result must be `[]`.
- Documents in Simplified Technical English. When a task adds an option, a file or an API path, it updates `README.md` in the same commit. State only facts that a build, a test or a run showed; mark each other fact "not tested".
- Branch `wp-11-run-from-ui`. Commit messages start with `WP-11:` and name the requirement (R-54 to R-57). Never `git add -A`. The repository config sets the noreply author address; do not change it.
- One Maven build at a time, in the foreground only, with the prefix `caffeinate -d` on macOS. Do not type into the demo windows while the integration tests run.
- Focused Java run: `mvn -B -pl smoker-cli -am test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false`. Focused UI run: `npm test -- <file>` in `smoker-ui/src/main/frontend`.
- After a change to `smoker-agent` or `smoker-core` (Tasks 4 and 5): `mvn -B verify` and `mvn -B verify -Plocale-tr`.

## Review Focus

1. Two clicks on `Run` in a short time: one run starts, the second request gets status 409, and the button does not act while the first request is open (Task 7, Task 9).
2. The server starts again while a page shows a run in progress: the stream cannot connect (the token changed). The page then shows the token state, and does not try again without end (Task 10).
3. A session folder with a blank and a non-ASCII character in its path: the child command holds the path as one argument, and the run starts (Task 7).
4. A page that opens the stream of a run that ended a moment before, or of a run folder that was deleted: one `state` and `end` at once, or status 404; no stream that stays open (Task 8).
5. A browser that gives no `localStorage` (a private window with storage off): the token stays in memory for this tab, and the pages work (Task 2).

## Names and shapes that more than one task uses

File names in a run folder (constants in `SessionRuns`): `LOCK = "run.lock"`, `STOP = "stop-request"`, `PROGRESS = "job-progress.json"`, `CLI_OUTPUT = "cli-output.log"`.

Texts of a stopped run: `run stopped by the user` (the scenario in work), `run stopped by the user; the application did not end and was stopped with force` (after the limit), `not run: the run was stopped` (each scenario that did not run). Agent log line: `stop request; stopping the application`.

Token: header `X-Smoker-Token`, query parameter `token`, `localStorage` key `smoker.token`, status 401 with `{"error": "ui: token needed"}`.

API additions (all below `/api/v1`):

| Method and path | Answer |
|---|---|
| `POST /sessions/{id}/runs` body `{}` | 201 `{"id": "<run id>"}`; 409 `{"error": "..."}` |
| `POST /sessions/{id}/runs/{runId}/stop` body `{}` | 202 `{}`; 409 when the run is not in progress |
| `GET /sessions/{id}/runs/{runId}/events` | `text/event-stream`; 404 without the run folder; 503 `{"error": "ui: too many open streams"}` |

Changed shapes (TypeScript form; the server omits null fields):

```ts
type RunSummary = { /* as today */ running?: boolean; stopped?: boolean }
type RunDetail = { /* as today */ cliOutput?: string }   // only for a run without a result that is not in progress
type SessionDetail = { /* as today */ run: { canRun: boolean; reason?: 'noAgent' | 'active' | 'invalid'; activeRun?: { sessionId: string; sessionName: string; runId: string } } }
type RunLive = {
  id: string; running: boolean; stopRequested: boolean; startedAt: number
  scenarios: { key: string; name: string; state: 'waiting' | 'running' | 'done'; status?: Status; steps: number; doneSteps: number
               currentStep?: { id: string; name: string }; firstFailedStep?: string; attempt: 1 | 2 }[]
}
```

Stream events: `event: state` with `data: <RunLive as one line>`, `event: end` with `data: {}`, and the comment line `: keep`.

---

### Task 1: Token on the server (R-57)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/UiGuard.java`, `UiServer.java`, `UiCommand.java`
- Test: `smoker-cli/src/test/java/smoker/cli/UiGuardTest.java`, `UiServerTest.java`; `smoker-it/src/test/java/smoker/it/SelfTestIT.java` (the present UI test sends the token)
- Modify: `README.md` section "Web UI"

**Interfaces:**
- Produces: `static String UiGuard.newToken()` (32 lower-case hexadecimal characters from `SecureRandom`); `static boolean UiGuard.hasToken(String expected, String method, String header, String rawQuery)` (the header, or for `GET` only the query parameter `token`; comparison with `MessageDigest.isEqual`); the constructor `UiServer(UiApi handler, int port, String token)`; the field `final String token` of `UiCommand.Started`.
- The first stdout line of `ui` is `ui: http://127.0.0.1:<port>/?token=<token>`. `ui` opens this address.

- [ ] **Step 1: Write the failing tests.** `UiGuardTest`: `newTokenHas32HexCharactersAndChanges`; `theHeaderGivesAccess`; `theQueryGivesAccessToAGetOnly` (`hasToken(t, "GET", null, "a=1&token=" + t)` is true, the same with `"POST"` is false); `aWrongOrMissingTokenIsRefused` (null, empty, a token with one changed character, `token=` twice in the query). `UiServerTest`: `anApiRequestWithoutTheTokenGets401` (body `{"error":"ui: token needed"}`); `aStaticFileNeedsNoToken` (`GET /` gives 200); `aWrongHostStillGets403BeforeTheTokenRule`; `eachResponseHasNoReferrer` (`Referrer-Policy: no-referrer` on an API answer, a static file and a 403). Change the helper of the present `UiServerTest` requests so that each API request sends the header.
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='UiGuardTest,UiServerTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no method `newToken`).
- [ ] **Step 3: Implement.** In `UiServer.answer`, the token rule comes after the 403 rule and applies when the path is `/api` or starts with `/api/`. `send` sets `Referrer-Policy` on each response. `UiCommand.start` makes the token and prints the new first line.
- [ ] **Step 4:** In `SelfTestIT`, read the token from the first line and send the header in each API request of `sessionKeepsRunsAndTheUiShowsThem`. Add to that test: a request without the token gets 401.
- [ ] **Step 5: Run** the focused test, then `mvn -B verify -Dit.test='SelfTestIT#sessionKeepsRunsAndTheUiShowsThem' -Dfailsafe.failIfNoSpecifiedTests=false`. Expected: PASS.
- [ ] **Step 6: README.** In "Web UI": the first line, rule 6, and that a bookmark needs the new link after each start. Remove the sentence that a start token is planned.
- [ ] **Step 7: Commit** `WP-11: token for each API request of the ui server (R-57)`.

### Task 2: Token in the page (R-57)

**Files:**
- Create: `smoker-ui/src/main/frontend/src/lib/token.ts`, `lib/token.test.ts`
- Modify: `src/main.tsx`, `src/api.ts`, `src/api.test.ts`, `src/pages/RouteError.tsx`, `src/pages/RunStep.tsx` (screenshot address), `src/pages/Names.tsx` (patch address), `src/test-utils.tsx`, `vite.config.ts` if the dev proxy needs it

**Interfaces:**
- Produces: `takeTokenFromAddress(): void` (reads `token` from `location.search`, stores it, removes it with `history.replaceState`, keeps the other parameters); `token(): string | null`; `withToken(url: string): string` (adds `token=` with `?` or `&`; no change without a token).
- `api.ts`: each request sends `X-Smoker-Token` when a token exists. `namesPatchUrl` and the screenshot address go through `withToken`.

- [ ] **Step 1: Write the failing tests.** `token.test.ts`: `theTokenGoesFromTheAddressIntoTheStore` (address `/sessions/s?token=abc&x=1` gives `localStorage['smoker.token'] === 'abc'` and the address `/sessions/s?x=1`); `anAddressWithoutATokenKeepsTheStoredOne`; `withTokenAddsTheParameter` (`/a` gives `/a?token=abc`, `/a?b=1` gives `/a?b=1&token=abc`); `withoutStorageTheTokenStaysInMemory` (stub `localStorage` so that `setItem` and `getItem` throw; `token()` still gives `abc`). `api.test.ts`: `eachRequestSendsTheToken` (GET and POST). A route test: `aRequestWithStatus401ShowsTheTokenState` (title `This page needs the link of the server`, text `Start the ui command again, or copy the line that starts with "ui:" from its terminal.`, and no `Back to sessions` link).
- [ ] **Step 2: Run** `npm test -- token api RouteError`. Expected: FAIL.
- [ ] **Step 3: Implement.** `main.tsx` calls `takeTokenFromAddress()` before it makes the router. `RouteError` shows the token state for `ApiFailure` with status 401.
- [ ] **Step 4: Run** `npm run build` in `smoker-ui/src/main/frontend`. Expected: type check, all Vitest tests and the Vite build pass.
- [ ] **Step 5:** Start `java -jar smoker-cli/target/smoker-cli.jar ui --no-open --port 0 --home <temp folder>` after `mvn -B -pl smoker-cli -am package -DskipTests`, open the printed link with the Playwright tools, and check: the address has no `token` after the load, and the Home page shows. Open the address without the token in a new browser context: the token state shows. Stop the server.
- [ ] **Step 6: Commit** `WP-11: the page keeps the token and sends it (R-57)`.

### Task 3: Run id, run lock and the rules for old runs (R-54)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionRuns.java`, `Main.java` (`runSession`, the usage text), `Lint.java` (`loadSession`), `SessionData.java` if the Names page has its own read of the newest run
- Test: `SessionRunsTest.java`, `MainTest.java`, `LintTest.java`, `SessionDataTest.java`
- Modify: `README.md` sections "Session folder" and "Lint of a session"

**Interfaces:**
- Produces in `SessionRuns`: the four file name constants; `static Closeable lock(Path runFolder, long waitMs) throws IOException` (creates `run.lock`, tries the exclusive lock each 50 ms until `waitMs`, then throws `SessionRuns.InUse`, a subclass of `IOException`; `close()` releases the lock and closes the channel, and keeps the file); `static boolean isRunning(Path runFolder)` (false without the file; opens it for reading, tries a shared lock, releases it at once; true when the lock is refused or `OverlappingFileLockException` comes; creates no file); `static Path newestWithResult(Path runs)` (the newest run folder that has `job-result.json`, or null).
- `run --session` accepts `--run-id <id>`.

- [ ] **Step 1: Write the failing tests.** `SessionRunsTest`: `aHeldLockMeansRunning` (in the same JVM); `aRunOfAnotherProcessIsRunning` (start a small `java` child from the test class path that takes the lock and waits for a line on stdin; `isRunning` is true; after the child ends, false); `aFolderWithoutTheLockFileIsNotRunningAndGetsNoFile`; `aSecondLockThrowsInUseAfterTheWait`; `pruneKeepsARunInProgress`; `newestWithResultSkipsAFolderWithoutAResult`. `MainTest`: `runIdMustHaveTheFormOfARunId` (`run: --run-id is not a run id: <text>`, exit code 2); `runIdOfAFolderWithAResultIsRefused` (`run: the run <id> exists`, exit code 2); `runIdIsNotPermittedWithoutSession`; `aBrokenSuiteWithoutRunIdLeavesNoFolder`; `aBrokenSuiteWithAPresentRunFolderDeletesNoOldRun` (`keepRuns` 1, one old run, the folder `runs/<id>` exists: exit code 2 and the old run stays). `LintTest`: `theNamesComeFromTheNewestRunThatHasAResult`. `SessionDataTest`: `theNamesPageReadsTheNewestRunThatHasAResult` (the newest folder has only `run.lock`; the entries of the run before still show).
- [ ] **Step 2: Run** the three test classes. Expected: FAIL.
- [ ] **Step 3: Implement.** `runSession` takes the lock (wait 2000 ms) when it creates the run folder, or at its start when `--run-id` names a folder that exists; `InUse` gives `run: the run <id> is in use` and exit code 2. It releases the lock after the delete of old runs. It deletes old runs only when `runs/<id>/job-result.json` exists. `prune` skips a folder for which `isRunning` is true. `Lint.loadSession` uses `newestWithResult`.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-11: run id and run lock of a session run; old runs go only after a result (R-54)`.

### Task 4: Stop request in the agent (R-56)

**Files:**
- Modify: `smoker-agent/src/main/java/smoker/agent/AgentConfig.java`, `Session.java`, `Player.java` (and `WaitCondition.java` if the poll needs it)
- Test: `smoker-agent/src/test/java/smoker/agent/AgentConfigTest.java`, `SessionTest.java`, `PlayerTest.java`, `PlayerWaitForTest.java`
- Modify: `README.md` (the list of the agent configuration keys)

**Interfaces:**
- Produces: the configuration key `stopFile=<path>` (optional; `public Path stopFile` in `AgentConfig`). Without the key, the agent behaves as today.

- [ ] **Step 1: Write the failing tests.** `AgentConfigTest`: `stopFileIsAnOptionalPath`. `PlayerTest`: `aStopFileBeforeAStepEndsTheScenario` (scenario with 3 steps; the test creates the file in the action of step 1: the result is final with status ERROR, the error `run stopped by the user`, exactly 1 step result with its own status, and `finishedAt` not 0); `withoutTheKeyAFileOfThatNameChangesNothing`. `PlayerWaitForTest`: `aStopFileEndsAWaitForInWork` (a `WAIT_FOR` with `timeoutMs` 20000 that cannot match; the file appears after 300 ms; the scenario ends in less than 3 s, with the stop error and no `did not match` difference). `SessionTest`: `aStopFileBeforeTheNextScenarioRunsNoOtherScenario` (two scenarios; the second has no result folder); `afterAStopTheSessionStopsTheApplication` (the test `AppStopper.Exit` is called; the log has `stop request; stopping the application`).
- [ ] **Step 2: Run** `mvn -B -pl smoker-agent -am test -Dtest='AgentConfigTest,PlayerTest,PlayerWaitForTest,SessionTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (`unknown key stopFile`).
- [ ] **Step 3: Implement.** The check is a plain `Files.exists`. The places: before each scenario (`Session`), before each step (`Player.play`), and in each poll of a `WAIT_FOR`. The application stops through the present end of `Session.run` (`AppStopper`); add no second stop path. Each test that makes a `Recorder` or shows a window follows the test isolation rules of `CLAUDE.md`.
- [ ] **Step 4: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS, with the present counts plus the new tests.
- [ ] **Step 5: README**, then **commit** `WP-11: the agent reads the stop file and stops the application in its three stages (R-56)`.

### Task 5: Stop request and progress file in the CLI (R-55, R-56)

**Files:**
- Modify: `smoker-core/src/main/java/smoker/core/model/JobResult.java`; `smoker-cli/src/main/java/smoker/cli/SuiteRunner.java`, `SuitePlan.java`, `Main.java`, `SessionData.java` (`lastStatuses`, the step history, the run summary)
- Test: `smoker-core/.../JobResultTest.java`; `SuiteRunnerTest.java`, `SuitePlanTest.java`, `SessionDataTest.java`, `SessionDataRunsTest.java`
- Modify: `README.md` section "Session folder"

**Interfaces:**
- Consumes: the constants of Task 3; the agent key `stopFile` of Task 4.
- Produces: `public Boolean stopped` in `JobResult` and in `JobResult.Scenario` (null when not stopped); `void SuiteRunner.sessionRun(Path stopFile, Path progressFile)` (called by `runSession` before `run()`; without the call, the runner behaves as today and gives the agent no `stopFile`); the field `Boolean stopped` of the run summary of `SessionData`.

- [ ] **Step 1: Write the failing tests.** `SuiteRunnerTest` (with the present `FakeCommand` pattern): `theAgentConfigurationOfASessionRunHasTheStopFile` (and has no such key without `sessionRun`); `aStopRequestWaitsForTheApplicationToEnd` (the fake application writes a final result with ERROR and `run stopped by the user` and exits when the stop file exists: the stopper is not called; that scenario keeps its steps; the next scenario has ERROR and `not run: the run was stopped`; `job-result.json` has `"stopped": true` at the top and in both entries, and not in the entry of a scenario that finished before; the exit code is 1; the `after` command ran; `applicationStarts` did not go up); `anApplicationThatDoesNotEndAfterAStopGetsTheForce` (a fake that ignores the file, with `stopTimeoutMs` 100 and `stepTimeoutMs` 200: the stopper is called after the limit and not before 500 ms; the error is `run stopped by the user; the application did not end and was stopped with force`); `aStopRequestBeforeAStartStartsNoApplication`; `aStopRequestBetweenBeforeCommandsRunsNoMoreBeforeCommand`; `aStopRequestGivesNoRetryInANewJvm`; `theProgressFileHoldsTheVerdictsAfterEachStart` (read `job-progress.json` in `betweenLaunches`: it has the form of `job-result.json` and the entries of the first start); `theProgressFileHoldsTheVerdictOfAKilledApplication` (HANG after the time limit); `theProgressFileIsGoneAtTheEnd`; `progressWritesDoNotChangeTheResult` (the screenshot paths in `job-result.json` are the same with and without `sessionRun`); `withoutSessionRunNoNewFileIsWritten`. `SessionDataTest`: `theLastStatusIgnoresAStoppedEntry`; `theStepHistoryIgnoresAStoppedEntry`; `aStoppedRunHasStoppedInItsSummary`.
- [ ] **Step 2: Run** the focused tests. Expected: FAIL.
- [ ] **Step 3: Implement.** The runner looks for the stop file in the watch loop (each 500 ms), before each application start, and between the commands of `before` and `reset`. After it saw the file, it waits `stepTimeoutMs` of the scenario in work plus 3 times `stopTimeoutMs` before it uses the stopper. The progress file is written atomically after each `plan.record` and after a give-up, from a copy of the verdicts, and deleted after `job-result.json` is written.
- [ ] **Step 4: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS, with the present counts plus the new tests.
- [ ] **Step 5: README**, then **commit** `WP-11: stop request and progress file of a session run (R-55, R-56)`.

### Task 6: Live state and the data of a run in progress (R-55)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionLive.java`; test `SessionLiveTest.java`
- Modify: `SessionData.java` (`runs`, `run`, `runScenario`, `runStep`, the last run of a session summary); tests `SessionDataRunsTest.java`

**Interfaces:**
- Consumes: `SessionRuns.isRunning`, the constants, `JobResult.stopped`.
- Produces: `interface SessionRuns.Running { boolean is(Path runFolder); }` with the constant `SessionRuns.LOCKED` (calls `isRunning`); `static SessionLive.Live SessionLive.state(SessionFile s, String runId, SessionRuns.Running running)` (throws `SessionData.NotFound` without the run folder; the fields of `RunLive`); each `SessionData` function that gives a run summary or a run detail gets a `SessionRuns.Running` parameter and sets `running`.

- [ ] **Step 1: Write the failing tests.** `SessionLiveTest`, each with a run folder made by the test: `aScenarioWithoutAFolderIsWaiting`; `aResultFileThatIsNotFinalIsRunning` (`currentStep` s002 gives `currentStep.id` `s002` with the name of the step from the scenario file, and `doneSteps` 1); `theStepIdsStartupAndResetHaveTheirTexts` (`application start`, `reset`); `aFinalResultFileIsDone` (status and `firstFailedStep`); `anEntryOfTheProgressFileWinsOverTheFolder` (the folder file is not final, the progress entry has HANG: `done` with HANG); `aSharedFolderGivesAttemptTwo` (with `<name>.shared` and no new folder: `waiting`, `attempt` 2); `aResultFileThatCannotBeReadIsRunning` (the file holds half of a JSON text); `stopRequestedComesFromTheFile`; `theSequenceIsTheSequenceOfTheSuite`; `startedAtComesFromTheRunId`. `SessionDataRunsTest`: `aRunInProgressHasRunningInItsSummary`; `aDoneScenarioOfARunInProgressOpensFromTheProgressFile`; `aDoneScenarioOfARunInProgressOpensFromItsResultFile`; `aScenarioInWorkGives404` (`the scenario is still in work`); `aRunWithoutAResultGivesTheLastLinesOfTheCliOutput` (50 lines in `cli-output.log` give the last 40; a file of 20 KB gives 8 KB maximum; no field while the run is in progress or when the file is missing).
- [ ] **Step 2: Run** the two test classes. Expected: FAIL.
- [ ] **Step 3: Implement.** The state of a scenario follows the four rules of spec section 7.1 in their sequence. `steps` comes from the scenario file, as on the Scenarios page.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test`. Expected: PASS. `UiApi` passes `SessionRuns.LOCKED` for now.
- [ ] **Step 5: Commit** `WP-11: live state of a run from its files (R-55)`.

### Task 7: Start and stop on the server (R-54, R-56)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/UiRuns.java`; test `UiRunsTest.java`
- Modify: `UiApi.java` (routes, the `run` part of the session detail), `UiCommand.java`, `SessionData.java` (the `run` field of the detail); tests `UiApiTest.java`
- Modify: `README.md` section "Web UI"

**Interfaces:**
- Consumes: Tasks 3 to 6.
- Produces: `final class UiRuns implements SessionRuns.Running`; `interface UiRuns.Starter { Process start(List<String> command, Path output) throws IOException; }`; `UiRuns(SessionList list, Path agentJar, Starter starter)`; `String start(SessionList.Entry e) throws IOException` (the run id; throws `UiRuns.Refused` with the text for status 409); `void stop(SessionFile s, String runId) throws IOException` (creates `stop-request`; `Refused` when the run is not in progress); `UiRuns.Active active()` (`sessionId`, `sessionName`, `runId`, or null); `boolean is(Path runFolder)` (the folder of the live child of this server, or `SessionRuns.isRunning`).
- The child command: `<java.home>/bin/java` (`java.exe` on Windows), `-cp`, the value of `java.class.path`, `smoker.cli.Main`, `run`, `--session`, the folder, `--agent`, the agent jar, `--run-id`, the id. Output: `runs/<id>/cli-output.log` for stdout and stderr. No input.
- Texts of status 409: `run: a run is in progress`; `run: the server knows no agent jar; start ui with --agent`; for a session that is not valid, the `error` text of its summary; `run: the run is not in progress` (stop).

- [ ] **Step 1: Write the failing tests.** `UiRunsTest` with a test `Starter` that records the command and gives a `Process` that the test ends: `theChildCommandIsRunSessionWithTheRunId` (the exact list; the run folder exists before the start; the output path); `aSessionPathWithABlankAndANonAsciiCharacterIsOneArgument`; `aSecondStartWhileTheChildLivesIsRefused`; `twoStartsAtTheSameMomentGiveOneChild` (two threads); `aRunOfAnotherProcessRefusesTheStart` (hold the lock of the newest run folder of another listed session); `withoutAnAgentJarTheStartIsRefused`; `anInvalidSessionIsRefusedWithItsError`; `afterTheChildEndsAStartIsPossible`; `stopCreatesTheStopFile`; `stopOfARunThatEndedIsRefused`; `activeNamesTheSessionAndTheRun`; `theLiveChildIsRunningBeforeItHasTheLock`. `UiApiTest`: `postRunsGives201WithTheId`; `aRefusedStartGives409WithTheText`; `postStopGives202`; `theSessionDetailHasTheRunPart` (`canRun` true; `reason` `noAgent`, `active` with `activeRun`, `invalid`).
- [ ] **Step 2: Run** the two test classes. Expected: FAIL.
- [ ] **Step 3: Implement.** `start` is synchronized. A daemon thread waits for the end of the child. `UiCommand` gives `UiApi` a `UiRuns` with a `Starter` that uses `ProcessBuilder`; `UiApi` passes the `UiRuns` as the `SessionRuns.Running` of each `SessionData` call. The server adds no stop when it ends (spec section 6.3).
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-11: the ui server starts and stops a run (R-54, R-56)`.

### Task 8: Event stream (R-55)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/UiStreams.java`; test `UiStreamsTest.java`
- Modify: `UiApi.java` (the route `events`, a `Response` that names a stream), `UiServer.java` (a stream response: the headers, no close of the exchange, `stop()` closes the streams); tests `UiServerTest.java`
- Modify: `README.md` section "Web UI"

**Interfaces:**
- Consumes: `SessionLive.state`, `UiRuns`.
- Produces: `interface UiStreams.Source { String state() throws IOException; boolean running(); }`; `UiStreams(long tickMs, long keepMs)` (the server uses 500 and 15000); `boolean add(OutputStream out, Source source)` (false at 16 open streams); `int open()`; `void close()`. One daemon thread writes to all streams. `UiApi.Response` gets the field `UiStreams.Source stream` (null for each present answer).

- [ ] **Step 1: Write the failing tests.** `UiStreamsTest` with `ByteArrayOutputStream` sinks and a tick of 20 ms: `theFirstStateComesAtOnce` (`event: state\ndata: {...}\n\n`, the data on one line); `aChangedStateIsSentAndAnEqualStateIsNot`; `endComesAfterTheLastStateAndClosesTheStream` (`event: end\ndata: {}\n\n`; `open()` is 0); `aFinishedRunGivesStateAndEndAtOnce`; `aWriteErrorRemovesTheStream` (an `OutputStream` that throws); `aSourceThatThrowsDoesNotStopTheOtherStreams`; `theSeventeenthStreamIsRefused`; `aKeepLineComesWithoutAnEvent` (`keepMs` 60: `: keep\n\n`). `UiServerTest` with a real connection: `theEventsPathGivesAnEventStream` (`Content-Type: text/event-stream`, `Cache-Control: no-store`, the first `state` arrives while the connection is open; the token comes in the query); `theEventsOfAMissingRunGive404`; `aNormalRequestIsAnsweredWhileFiveStreamsAreOpen` (the pool has 4 threads); `stopClosesTheOpenStreams`.
- [ ] **Step 2: Run** the two test classes. Expected: FAIL.
- [ ] **Step 3: Implement.** The request thread sends status 200 with a response length of 0 (chunked), gives the response body to `UiStreams.add` and returns without `close()`; a refused `add` gives status 503. If the JDK server does not permit a write after the handler returned, stop and report: spec section 14 names this risk.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-11: live state of a run as server-sent events (R-55)`.

### Task 9: `Run` on the Overview, and the new statuses (R-54)

**Files:**
- Modify: `smoker-ui/src/main/frontend/src/types.ts`, `api.ts`, `components/Status.tsx`, `pages/Overview.tsx`, `pages/Home.tsx`, `pages/Runs.tsx`, `test-utils.tsx`, the CSS file that holds the status tints
- Test: `components/Status.test.tsx`, `pages/Overview.test.tsx`, `pages/Home.test.tsx`, `pages/Runs.test.tsx`, `api.test.ts`

**Interfaces:**
- Consumes: the shapes at the top of this plan.
- Produces: `startRun(id: string): Promise<{ id: string }>`; `stopRun(id: string, runId: string): Promise<void>`; `runEventsUrl(id: string, runId: string): string` (with the token); the `Status` values `RUNNING` (`Running`), `WAITING` (`Waiting`), `STOPPED` (`Stopped`); `runStatus(run: RunSummary): StatusValue` (`RUNNING` when `running`, `STOPPED` when `stopped`, else the status).

- [ ] **Step 1: Write the failing tests.** `Overview.test.tsx`: `theRunButtonStartsARunAndOpensItsPage` (POST to `/api/v1/sessions/s/runs`, then the address `/sessions/s/runs/<id>`); `theButtonDoesNotActWhileTheRequestIsOpen` (two clicks give one POST); `aRefusedStartShowsTheTextOfTheServer`; `aRunOfThisSessionShowsTheLinkAndNoButton` (`A run is in progress.`, link `Open run`); `aRunOfAnotherSessionNamesIt` (`A run of p1 is in progress.`); `withoutAnAgentJarTheHintShows` (`The server does not know the agent jar. Start ui with --agent <path of smoker-agent.jar>.`); `anInvalidSessionHasNoButton`; `theCommandStaysBelowWithItsLine` (`or in a terminal:`). `Status.test.tsx`: the three words. `Runs.test.tsx` and `Home.test.tsx`: `aRunInProgressShowsRunning`, `aStoppedRunShowsStopped`.
- [ ] **Step 2: Run** `npm test -- Overview Status Runs Home`. Expected: FAIL.
- [ ] **Step 3: Implement** with the present components. `Running` uses the idle tint with its own icon; `Stopped` uses the warn tint; no new color token unless the contrast check fails.
- [ ] **Step 4: Run** `npm run build` and `impeccable detect`. Expected: PASS and `[]`.
- [ ] **Step 5: Commit** `WP-11: Run on the Overview; statuses Running, Waiting and Stopped (R-54)`.

### Task 10: Live run page (R-55, R-56)

**Files:**
- Create: `smoker-ui/src/main/frontend/src/pages/RunLive.tsx`, `pages/RunLive.test.tsx`
- Modify: `pages/Run.tsx` (shows `RunLive` when `run.summary.running`; shows `cliOutput`; `Stopped`), `pages/Run.test.tsx`, `types.ts`, `test-utils.tsx` (a test `EventSource`), the CSS of the run page

**Interfaces:**
- Consumes: `runEventsUrl`, `stopRun`, `getRun`, `RunLive`, the `Status` values of Task 9.
- Produces: `RunLivePage` (no props; it reads the session and the run id as `Run.tsx` does).

- [ ] **Step 1: Write the failing tests.** `RunLive.test.tsx` with a test `EventSource` (a class in `test-utils.tsx` that records its address and lets the test send `state`, `end` and `error`): `theRowsFollowTheState` (a `done` row with `Passed` is a link to `/sessions/s/runs/<id>/login`; a `running` row shows `step 2 of 6: CLICK Save` and `Running` and is no link; a `waiting` row shows `4 steps` and `Waiting`; a failed row shows `s004 failed`); `theLineShowsStartingRunningStoppingAndFinishing` (`Starting…`; `Running · scenario 3 of 20 · 0:42` with a fixed clock; `Stopping… The application closes after the step in work.` when `stopRequested`; `Finishing…` when each scenario is `done`); `theLineIsAPoliteLiveRegion`; `attemptTwoShowsAgainInANewJvm`; `stopAsksInPlace` (`Stop run` gives `Stop this run?` with `Stop` and `Continue`; `Continue` brings `Stop run` back; `Stop` sends the POST and the button does not show after it); `endClosesTheStreamAndLoadsTheRunAgain` (the page then shows the normal run page); `afterAnErrorThePageLoadsTheRunOnce` (status 401 gives the token state and closes the stream; a run that is not in progress gives the normal page; a run in progress keeps the stream); `theStreamAddressHasTheToken`; `leavingThePageClosesTheStream`. `Run.test.tsx`: `aRunWithoutAResultShowsTheCliOutput` (in a `pre`, below `No result`); `aStoppedRunShowsStopped` (and the texts `run stopped by the user` and `not run: the run was stopped` in their rows).
- [ ] **Step 2: Run** `npm test -- RunLive Run`. Expected: FAIL.
- [ ] **Step 3: Implement.** One `EventSource` for the page. The time in the line counts on the client from `startedAt`. The page keeps the last state when the stream has an error.
- [ ] **Step 4: Run** `npm run build` and `impeccable detect`. Expected: PASS and `[]`.
- [ ] **Step 5:** Start the demo session by hand (`mvn -B package -DskipTests`, then `ui` with a session made from `smoker-demo/suite/short.json` as in `SelfTestIT`), click `Run` with the Playwright tools, and check with screenshots at 1280 px and 480 px: the live rows, the line, the stop question, and the page after the end. Fix what the pictures show.
- [ ] **Step 6: Commit** `WP-11: live page of a run with Stop run (R-55, R-56)`.

### Task 11: `SelfTestIT`, documents, audit and completion

**Files:**
- Modify: `smoker-it/src/test/java/smoker/it/SelfTestIT.java`
- Modify: `docs/architecture.md` (section 3c), `docs/development-plan.md` (spec section 11), `CLAUDE.md` (the hard constraint about the web UI, the `SelfTestIT` text, a state section), `README.md` (a last check of "Web UI" and "Session folder")
- Create: `docs/wp-11-windows-check.md`

- [ ] **Step 1: Write the test** `uiStartsARunShowsItLiveAndStopsIt` in `SelfTestIT`. The session `session-live` has the suite of `sessionKeepsRunsAndTheUiShowsThem` with `wait.json` (3 s for each run of it) so that a scenario is in work long enough, and an `after` command that writes a marker. Assertions, in this sequence:
  1. `ui --port 0 --no-open --session <folder> --agent <agent jar>` prints `ui: http://127.0.0.1:<port>/?token=<32 hex>`.
  2. `GET /api/v1/sessions` without the token gives 401.
  3. `POST /api/v1/sessions/<id>/runs` gives 201 with an id; `runs/<id>/` exists.
  4. A second `POST` at once gives 409 with `run: a run is in progress`.
  5. The stream `.../runs/<id>/events?token=...` gives a `state` whose scenario has `"state":"running"` and a `currentStep`, and later `end`.
  6. `job-result.json` of the run has the statuses that `run --session` gives for this session (NO_GOLDEN), `run.lock` is free, and `job-progress.json` does not exist.
  7. A second run: after the first `state` with a scenario `running`, `POST .../stop` gives 202. After `end`: the application output has `stop request; stopping the application`, the scenario in work has its finished steps and the error `run stopped by the user`, `job-result.json` has `"stopped":true`, the `after` marker exists, no application JVM of the test stays, and `GET .../runs` gives `stopped` for the run.
  8. `run --session` from the test as a process: while it runs, `GET /api/v1/sessions/<id>/runs` gives `running` for its run, and the stream of that run gives a `state` and `end`.
- [ ] **Step 2: Run** `caffeinate -d mvn -B verify -Dit.test='SelfTestIT#uiStartsARunShowsItLiveAndStopsIt' -Dfailsafe.failIfNoSpecifiedTests=false`. Expected: PASS. If an assertion shows a defect of an earlier task, fix it there with its own unit test.
- [ ] **Step 3: Documents.** `docs/architecture.md` 3c: the server starts a process, holds streams, what it keeps in memory, rule 6. `docs/development-plan.md`: R-54 to R-57, the WP-11 row. `CLAUDE.md`: the constraint line (the agent reads the stop file from WP-11), the `SelfTestIT` paragraph, the state with the test counts. `docs/wp-11-windows-check.md`: the procedure for the owner on `p2.product` (start `ui` with `--home D:\dev\s.smoker\local\home`, click `Run`, watch on the second screen, `Stop run`, a run from the command line that shows live, Ctrl+C on `ui` during a run), with a table of checks V-1 to V-n.
- [ ] **Step 4: Audit.** Run an Impeccable audit of the Overview and of the run page in the three states (in progress, stopped, no result) in Chromium. Fix each P0 and P1 finding. Write the open P2 and P3 findings into `CLAUDE.md`.
- [ ] **Step 5: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS. Write the counts into `CLAUDE.md`.
- [ ] **Step 6: Commit** `WP-11: integration test, documents and the Windows check procedure (R-54 to R-57)`.

---

WP-11 is code complete when Tasks 1 to 11 are done, both verifies pass on macOS, and the three jobs of the Windows workflow pass. WP-11 is complete when the owner also did `docs/wp-11-windows-check.md` on `p2.product` and the report `docs/wp-11-windows-report.md` exists (spec section 9).
