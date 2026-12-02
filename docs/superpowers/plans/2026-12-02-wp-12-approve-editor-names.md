# WP-12 Web UI, Part 3: Approve, Scenario Editor, Baseline Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The web UI approves the state of a run as the golden, changes a scenario and adds steps to it, writes the lint baseline, and takes its last change back.

**Architecture:** The work is in the `ui` server. The code of `approve` and of the baseline write moves into classes that the CLI and the server call. The editor page holds the changed scenario and sends the whole scenario at `Save`; the server compares it with the file, applies the golden rule and writes the golden file and the scenario file with atomic writes. Before each write, the server copies the present files to an undo store in the home folder of `ui`. The agent does not change.

**Tech Stack:** Java 8 source level, Maven on JDK 21 or later, JUnit 4, relocated Gson (`smoker.core.io.Json`), JDK `com.sun.net.httpserver`, `java.security.MessageDigest` (SHA-256). Front end as in WP-10 and WP-11: React 19, TypeScript, React Router (Data mode), Vitest, React Testing Library. No new npm package.

**Spec:** `docs/superpowers/specs/2026-12-02-wp-12-approve-editor-names-design.md`. Base: the WP-10 and WP-11 designs that it names. The spec wins where this plan and the spec differ.

## Global Constraints

- Java 8 source level in all Java code: no `var`, `List.of`, `String.isBlank`, `Files.readString`. JSON only through `smoker.core.io.Json`.
- No new runtime dependency in the agent jar or the CLI jar. No new npm package.
- All case conversion uses `Locale.ROOT`. All new server texts are ASCII.
- The module `smoker-agent` does not change. `smoker-core` changes only in Tasks 1 and 8. The output, the exit codes and the files of `approve`, `lint` and `run` do not change; their present tests pass without a change.
- New Java classes go into the package `smoker.cli`: `Session*` for file logic, `Ui*` for HTTP. `ScenarioCheck` goes into `smoker.core.io`.
- Each request that writes: `POST` or `PUT`, the lock `changes` of `UiApi` from the first read to the last write, no run of the session in progress, a copy to the undo store before the first write, atomic writes (spec section 5).
- The server writes only: a scenario file that `SessionData.keyedFiles` gives, the golden file beside it, the baseline file of `session.json`, and the undo store. The key of an address selects an entry of a map; it is never a part of a path.
- Anti-goals of the spec (section 2) apply to each task: no stored "approved" mark, no half-written scenario, no lost unknown field, no write without a request.
- The UI never shows a password (F-19). It shows what the files hold.
- The pages use the present components and CSS tokens. No UI component library. Each UI task (Tasks 5, 7, 10, 11): load the `frontend-design` skill before the first UI code, give it the WP-10 design section 8 as the fixed direction, and run `impeccable detect` on the changed files before the task is complete; the result must be `[]`.
- Documents in Simplified Technical English. When a task adds an API path, a file or a rule that a user sees, it updates `README.md` in the same commit. State only facts that a build, a test or a run showed; mark each other fact "not tested".
- Branch `wp-12-approve-editor-names`. Commit messages start with `WP-12:` and name the requirement (R-59 to R-62). Never `git add -A`. The repository config sets the noreply author address; do not change it.
- One Maven build at a time, in the foreground only, with the prefix `caffeinate -d` on macOS. Do not type into the demo windows while the integration tests run.
- Focused Java run: `mvn -B -pl smoker-cli -am test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false`. Focused UI run: `npm test -- <file>` in `smoker-ui/src/main/frontend`.
- After a change to `smoker-core` (Tasks 1 and 8): `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`.

## Review Focus

1. Two clicks on `Approve` or `Save` in a short time: the button does not act while the first request is open. A second approve request that still arrives gets 409 `approve: step <id> needs no approve`, and the page then shows the state `Approved`, not an error (Task 4, Task 5, Task 10).
2. A scenario file with CRLF line ends or a byte order mark (Git `autocrlf` on Windows): the version is the hash of the bytes, a save writes the layout of the tool, and an undo puts back the first bytes exactly (Task 3, Task 9).
3. A scenario key with a blank and a non-ASCII character (`orders create ü.json`): the edit route, each new API path and the slot folder of the undo store work (Task 3, Task 9, Task 10).
4. A golden file that is damaged: the editor does not save (`canSave` false with the text of the reader), an approve gives 409 with that text and not 500, and no file changes (Task 4, Task 9).
5. A step that the form does not know (an action type of a newer version, or a locator with `x` and `y`): the editor shows the row with its text and without `Edit`; a move, a save and an undo keep each field of it (Task 9, Task 10).

## Names and shapes that more than one task uses

Server texts (exact):

| Case | Status | Text |
|---|---|---|
| a run of the session is in progress | 409 | `<area>: a run of this session is in progress` with the area `approve`, `scenario`, `names` or `undo` |
| approve, no usable result | 409 | `approve: this run has no result for the scenario` |
| approve, not the newest run | 409 | `approve: a newer run of this scenario exists (<run id>)` |
| approve, scenario file is newer | 409 | `approve: the scenario changed after this run. Run the session again.` |
| approve, step not needed | 409 | `approve: step <id> needs no approve` |
| save, version differs | 409 | `scenario: the file changed on the disk. Load the page again.` |
| baseline, no lint data | 409 | `names: no lint data. Record a scenario or run the session.` |
| undo, file changed | 409 | `undo: <file name> changed after this change` |
| undo, empty slot | 404 | `undo: no change to take back` |

Undo texts (`text` of a change): `approved s003`, `approved <n> steps`, `saved the scenario`, `wrote the baseline`.

API additions, all below `/api/v1/sessions/{id}`:

| Method and path | Answer |
|---|---|
| `POST /runs/{runId}/scenarios/{key}/approve` body `{}` or `{"steps":["s003"]}` | 200 `ApproveResult` |
| `GET /scenarios/{key}/edit` | 200 `ScenarioEdit`; 409 with the text of `ScenarioFiles.readScenario` |
| `GET /scenarios/{key}/components?before=<stepId>` | 200 `Components` |
| `PUT /scenarios/{key}` body `SaveBody` | 200 `SaveResult`; 400 `{error, fields}`; 409 |
| `POST /scenarios/{key}/undo` body `{}` | 200 the data of `GET /scenarios/{key}` |
| `POST /names/baseline` body `{}` | 200 the data of `GET /names` |
| `POST /names/baseline/undo` body `{}` | 200 the data of `GET /names` |

Shapes (TypeScript form; the server omits null fields):

```ts
type ApproveState = { state: 'open' | 'done' | 'none' | 'refused'; steps?: string[]; sharedJvm?: boolean; reason?: string }
type ApproveResult = { approved: string[]; changed: { step: string; components: number }[]; warnings: string[] }
type UndoInfo = { what: 'approve' | 'edit' | 'baseline'; text: string; at: number; can: boolean; reason?: string }

type RunScenario = { /* as today */ approve: ApproveState; steps: { /* as today */ needsApprove: boolean }[] }
type RunStep = { /* as today */ approve: ApproveState; newState?: string[]; waitTimeout?: boolean }
type ScenarioDetail = { /* as today */ undo?: UndoInfo; steps: { /* as today */ golden: boolean; beforeWait: boolean }[] }
type Names = { /* as today */ undo?: UndoInfo; canWrite: boolean }

type ScenarioTree = Record<string, unknown> & { steps: StepTree[] }      // the JSON of the file, each field
type StepTree = Record<string, unknown> & { id?: string; name?: string; group?: string; action: Record<string, unknown> }
type ScenarioEdit = { version: string; scenario: ScenarioTree; golden: string[]; canSave: boolean; reason?: string }
type SaveBody = { version: string; dryRun: boolean
                  scenario: { description?: string; startupTimeoutMs: number; quietMs: number; stepTimeoutMs: number
                              ignore: { paths: string[]; attributes: string[]; valuePatterns: string[] }; steps: StepTree[] } }
type SaveResult = { saved: boolean; goldenRemoved: string[]; ids: { index: number; id: string }[]; edit?: ScenarioEdit }
type FieldProblem = { step?: string; index?: number; field: string; message: string }   // index: the position of a step without an id

type ComponentEntry = { name: string; type: string; window: string; text?: string; notUnique?: boolean
                        items?: string[]; cells?: string[][]; rowCount?: number; itemCount?: number
                        values?: Record<string, string> }                 // the 8 WAIT_FOR attributes that the node has
type Components = { source: 'golden' | 'run' | 'none'; step?: string; position: 'before' | 'after'
                    windows: string[]; components: ComponentEntry[]; unnamed: number }
```

Modifier masks of a `KEY` action (`InputEvent.*_DOWN_MASK`): Shift 64, Ctrl 128, Meta 256, Alt 512.

The 8 `WAIT_FOR` attributes: `text`, `title`, `visible`, `enabled`, `selected`, `rowCount`, `itemCount`, `selectedIndex`.

---

### Task 1: The base of each write: run rule, write lock for a start, atomic golden (R-59 to R-62)

**Files:**
- Modify: `smoker-core/src/main/java/smoker/core/io/ScenarioFiles.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/UiRuns.java`, `UiApi.java`
- Create: `smoker-cli/src/main/java/smoker/cli/SessionWrite.java`
- Test: `smoker-core/src/test/java/smoker/core/io/ScenarioFilesTest.java`; `smoker-cli/src/test/java/smoker/cli/UiRunsTest.java`, `UiApiTest.java`, `SessionWriteTest.java` (new)

**Interfaces:**
- Produces: `public static void ScenarioFiles.writeGoldenAtomic(Path scenario, String name, LinkedHashMap<String, Snapshot> byStep) throws IOException` (the content of `writeGolden`, written with `Json.writeAtomic`).
- Produces: `boolean UiRuns.sessionRunning(Path runsFolder)` (true when `is(folder)` is true for one folder of `SessionRuns.list(runsFolder)`, or when the child that this server started for this runs folder lives and has no folder yet).
- Produces: `final class SessionWrite` with `static final class Refused extends IOException` (status 409) and `static void noRun(SessionFile s, UiRuns runs, String area) throws Refused` (text of the table above). `UiApi.handle` maps `SessionWrite.Refused` to 409.
- `POST .../runs` in `UiApi.dispatch` runs inside `synchronized (changes)`.

- [ ] **Step 1: Write the failing tests.** `ScenarioFilesTest`: `writeGoldenAtomicGivesTheBytesOfWriteGolden` (the two methods on the same map give equal bytes); `writeGoldenAtomicLeavesNoTmpFile`. `UiRunsTest`: `sessionRunningIsTrueForAnOlderRunFolderWithAHeldLock` (two run folders, the lock on the older one); `sessionRunningIsTrueBetweenTheStartOfTheChildAndItsLock` (the test `Starter` gives a process that lives and takes no lock); `sessionRunningIsFalseForASessionWithoutRuns`. `SessionWriteTest`: `noRunRefusesWithTheAreaInTheText` (`approve: a run of this session is in progress`). `UiApiTest`: `aStartWaitsForAWriteRequest` (a thread holds the lock `changes` through a test seam; `POST .../runs` does not return in 200 ms and returns after the release).
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='ScenarioFilesTest,UiRunsTest,SessionWriteTest,UiApiTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no method `writeGoldenAtomic`).
- [ ] **Step 3: Implement.** `writeGolden` stays as it is; the recorder uses it.
- [ ] **Step 4: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS with the present counts plus the new tests.
- [ ] **Step 5: Commit** `WP-12: run rule for a session, write lock for a start, atomic golden write (R-59 to R-62)`.

### Task 2: `Approve` as a class (R-59)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/Approve.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java:491-560` (`approve` and `changedComponents`)
- Test: `smoker-cli/src/test/java/smoker/cli/ApproveTest.java` (new); `MainTest.java` passes without a change

**Interfaces:**
- Produces:
  ```java
  final class Approve {
      static final class Refused extends Exception { }          // getMessage() is the stderr line of today
      static final class Result {
          List<String> approved; LinkedHashMap<String, Integer> changed;   // step id -> changed components, only above 0
          List<String> warnings; List<String> notInRun; Path golden;
      }
      /** @param only null for all steps; @param neededOnly true: only the steps of needed() */
      static Result run(Path runDir, Path scenarioFile, List<String> only, boolean neededOnly) throws IOException, Refused;
      /** The ids of the steps that need an approve (spec section 6.3), in scenario order. */
      static List<String> needed(RunResult r, Scenario sc, Map<String, Snapshot> golden);
      static boolean waitTimeout(RunResult.StepResult sr);       // a difference line that starts with "WAIT_FOR "
  }
  ```
- `Result.warnings` holds `the run used a shared JVM; the golden holds the state after other scenarios` for a shared JVM. `Main.approve` prints `approve: warning: ` before it, and `approve: step <id> is not in the run` for each id of `notInRun`, as today.
- `run` writes with `ScenarioFiles.writeGoldenAtomic`. With no step to write, it writes nothing.

- [ ] **Step 1: Write the failing tests** in `ApproveTest`, with result and golden files that the test writes. `needed`: `aStepWithoutAGoldenIsNeeded`; `aStepWithoutAGoldenAndALogHitIsNeeded` (status `FAIL`, one log hit, no golden); `aStepWithAnotherGoldenIsNeeded`; `aStepWhoseGoldenIsEqualIsNotNeeded` (status `FAIL` on a log hit); `aPassedStepIsNotNeeded`; `aWaitForTimeoutIsNeverNeeded` (with a golden and without one); `aDifferenceOnlyInAnIgnoredValueIsNotNeeded`; `startupAndARemovedStepAreNotNeeded`; `aStepWithoutASnapshotIsNotNeeded`. `run`: `neededOnlyWritesOnlyTheNeededSteps` (3 steps, 1 needed: `approved` has 1 id and the goldens of the 2 others keep their bytes in the file); `onlyAndNeededOnlyTogether` (an id of `only` that is not needed is not in `approved`); `noStepToWriteLeavesTheFileUntouched` (the time of last change does not change); `theCompareModeRefusal` (the text of today); `aMissingResultRefuses` (`approve: no run-result.json in <dir>`).
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='ApproveTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class `Approve`).
- [ ] **Step 3: Implement.** Move the body of `Main.approve` into `Approve.run`. `Main.approve` calls `run(runDir, scFile, only, false)`, prints the lines of today in the sequence of today, and gives exit code 2 for `Refused`.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test -Dtest='ApproveTest,MainTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: PASS, and `git diff --stat smoker-cli/src/test/java/smoker/cli/MainTest.java` is empty.
- [ ] **Step 5: Commit** `WP-12: approve as a class that the CLI and the server call (R-59)`.

### Task 3: Undo store (R-62)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionUndo.java`
- Test: `smoker-cli/src/test/java/smoker/cli/SessionUndoTest.java` (new)

**Interfaces:**
- Produces:
  ```java
  final class SessionUndo {
      static final String BASELINE = "baseline";
      SessionUndo(Path home);                                   // the store is <home>/undo
      static String scenarioSlot(String key);                   // "scenario-" + the key, each byte outside [A-Za-z0-9._-] as %XX of its UTF-8 form
      static final class Info { String what; String text; long at; boolean can; String reason; }
      /** Copies the present bytes of each file. Changes no slot. */
      Pending begin(String sessionId, String slot, String what, String text, List<Path> files) throws IOException;
      final class Pending {
          void commit() throws IOException;                     // SHA-256 of each file now, change.json, replaces the slot
          void rollback();                                      // puts back the bytes of begin, deletes a file that was not present; best effort, no exception
      }
      Info info(String sessionId, String slot);                 // null for an empty slot; can=false with the reason when a hash differs
      /** @throws SessionWrite.Refused when a file changed; @throws SessionData.NotFound for an empty slot */
      void undo(String sessionId, String slot) throws IOException;
  }
  ```
- Folder: `<home>/undo/<session id>/<slot>/` with `change.json` (`what`, `text`, `at`, and `files`: `path`, `present`, `after`) and the files `0`, `1` (spec section 9.1). `begin` writes into `<slot>.new`; `commit` replaces `<slot>`.

- [ ] **Step 1: Write the failing tests.** `undoPutsBackTheBytes` (two files; after `commit` and a change of the two files by the test in the name of the request, `undo` gives the first bytes); `undoDeletesAFileThatWasNotPresent`; `aFileThatChangedAfterTheChangeRefuses` (text `undo: greet.json changed after this change`; no file changes); `infoSaysCanFalseForAChangedFile`; `anUndoEmptiesTheSlot` (`info` is null; a second `undo` throws `NotFound` with `undo: no change to take back`); `aNewChangeReplacesTheSlot`; `rollbackPutsBackAfterAPartWrite` (the test changes one of two files, then `rollback`: the two files have the first bytes and the old slot stays); `beginFailsWhenTheStoreCannotBeWritten` (the store path is a file: `IOException`, and the session files are as before); `crlfAndAByteOrderMarkComeBackExactly` (Review Focus 2); `theSlotOfAKeyWithABlankAndANonAsciiCharacter` (`scenarioSlot("orders create ü")` is `scenario-orders%20create%20%C3%BC`, and a change in that slot can be taken back; Review Focus 3); `twoSessionsDoNotShareASlot`.
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='SessionUndoTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class).
- [ ] **Step 3: Implement.** Hash with `MessageDigest.getInstance("SHA-256")`, hex in lower case with `Locale.ROOT`. Each folder delete is limited to the store.
- [ ] **Step 4: Run** the focused test in the default locale and with `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: Commit** `WP-12: undo store in the home folder of ui (R-62)`.

### Task 4: Approve on the server (R-59)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionApprove.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionData.java` (`RunScenario`, `RunStep`, `runScenario`, `runStep`), `UiApi.java` (route `approve`, the constructor gets a `SessionUndo`), `UiCommand.java` (makes `new SessionUndo(home)`)
- Test: `SessionApproveTest.java` (new), `SessionDataRunsTest.java`, `UiApiTest.java`
- Modify: `README.md` section "Web UI" (the API table)

**Interfaces:**
- Consumes: `Approve.run`, `Approve.needed`, `Approve.waitTimeout` (Task 2); `SessionUndo.begin`, `Pending.commit`, `Pending.rollback`, `SessionUndo.scenarioSlot` (Task 3); `SessionWrite.noRun`, `SessionWrite.Refused` (Task 1).
- Produces:
  ```java
  final class SessionApprove {
      static final class State { String state; List<String> steps; Boolean sharedJvm; String reason; }
      static State state(SessionFile s, String runId, String key, UiRuns runs);                 // the scenario of a run
      static State stepState(SessionFile s, String runId, String key, String stepId, UiRuns runs);
      /** The lines of the new golden of a step that has no golden in the file, or null. */
      static List<String> newState(SessionFile s, String runId, String key, String stepId);
      /** @param steps null for each step that needs an approve */
      static Approve.Result approve(SessionFile s, String sessionId, String runId, String key, List<String> steps,
                                    SessionUndo undo, UiRuns runs) throws IOException;      // SessionWrite.Refused for 409
  }
  ```
- `state`: `refused` with the reason for a case of spec section 6.4 (in its sequence; a run in progress is the first); else `open` with the ids of `Approve.needed`; else `done` when a step of the run has no `PASS` status and no `WAIT_FOR` timeout and no step is needed; else `none`. `stepState` gives the same for one step.
- "Usable result" (spec section 6.4): the same test that `SessionData.lastStatuses` uses for a scenario entry; make that test one method that the two callers share.
- `newState` for the first step with a snapshot: one line `first golden: <n> components in <m> windows` (a window is a node whose path has one part).
- `SessionData.RunScenario` gets `SessionApprove.State approve` and `needsApprove` for each step. `SessionData.RunStep` gets `approve`, `newState` and `waitTimeout`.
- A reader error of the scenario or the golden file (`IllegalArgumentException` of `ScenarioFiles`) gives `refused` with its text in `state`, and 409 with its text in `approve`.

- [ ] **Step 1: Write the failing tests.** `SessionApproveTest`, on session folders that the test writes: `eachRefusalInItsSequence` (five cases; for each, the text of the table and no changed file); `aStoppedRunAsTheNewestFolderDoesNotCount` (the run before it can be approved); `theNewestRunWithAResultOfAnotherScenarioDoesNotCount`; `aScenarioWithAttempt2UsesTheFolderOfDir`; `aSharedJvmGivesTheWarningAndSharedJvmTrue`; `theStatesOpenDoneNoneAndRefused`; `afterAnApproveTheStateIsDone`; `anApproveInTheTerminalGivesDoneToo` (the test calls `Approve.run` directly); `newStateOfTheFirstStepAndOfALaterStep` (`first golden: 3 components in 1 windows`; then the `CHANGED` lines against the snapshot of the step before); `newStateIsNullForAStepWithAGolden`; `anApproveOfAStepThatNeedsNoneGives409AndWritesNothing` (`approve: step s002 needs no approve`; Review Focus 1); `aDamagedGoldenGives409WithTheTextOfTheReader` (Review Focus 4); `anApproveCanBeTakenBack` (`undo.info` has the text `approved s003`; with `steps` null and 4 steps the text is `approved 4 steps`; `undo` puts back the golden bytes); `aFailedWriteLeavesTheGoldenAndTheOldSlot` (the golden path is a folder). `UiApiTest`: `postApproveGives200WithTheResult`; `postApproveDuringARunGives409`; `getIsNotAllowedOnApprove` (405).
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='SessionApproveTest,SessionDataRunsTest,UiApiTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class `SessionApprove`).
- [ ] **Step 3: Implement.** `approve` runs inside `synchronized (changes)` in `UiApi`. Sequence: `SessionWrite.noRun`, the refusals, the 409 for a step that is not needed, `undo.begin` for the golden file, `Approve.run(dir, file, steps, true)`, `commit`; on an exception after `begin`: `rollback` and throw.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test` in the default locale and with `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: README** (the path and its answers), then **commit** `WP-12: approve request of the server, and the approve state of a run (R-59)`.

### Task 5: Approve in the pages (R-59)

**Files:**
- Create: `smoker-ui/src/main/frontend/src/components/Ask.tsx`, `Ask.test.tsx`, `components/ApproveControl.tsx`, `ApproveControl.test.tsx`
- Modify: `src/api.ts`, `src/types.ts`, `src/pages/RunStep.tsx`, `RunStep.test.tsx`, `src/pages/RunScenario.tsx`, `RunScenario.test.tsx`, `src/styles/components.css`
- Modify: `README.md` section "Web UI" (a new part "Approve in the UI")

**Interfaces:**
- Consumes: the shapes `ApproveState`, `ApproveResult`, `RunScenario`, `RunStep` (above).
- Produces: `approveSteps(id: string, runId: string, key: string, steps?: string[]): Promise<ApproveResult>` in `api.ts`.
- Produces: `<Ask label question confirm cancel busy error onConfirm onCancel>{extra lines}</Ask>`: a `role="group"` with `aria-label` = the question, two buttons, the focus on the cancel button when it shows, Escape cancels. `RunLive` moves to `Ask` only if its tests pass without a change.
- Produces: `<ApproveControl state stepIds label question done onApproved />`: the button, the question in place, the texts of spec section 10.

- [ ] **Step 1: Write the failing tests.** `ApproveControl.test.tsx`: `theButtonShowsForTheStateOpen`; `aClickAsksInPlaceAndApproveSendsTheRequest` (`Make this state the golden of s003?`, buttons `Approve` and `Cancel`); `aSharedJvmShowsItsWarningInTheQuestion` (`This run used a shared JVM: the golden holds the state after other scenarios.`); `theStateDoneShowsApprovedAndNoButton` (`Approved. Run the session again to see the new status.`); `theStateRefusedShowsTheReasonAndNoButton`; `theButtonDoesNotActWhileTheRequestIsOpen` (two clicks give one request; Review Focus 1); `a409NeedsNoApproveLoadsThePageAgainAndShowsApproved`; `anotherErrorShowsItsTextBelowTheQuestion`. `RunStep.test.tsx`: `aStepWithoutAGoldenHasTheTabNewGoldenFirst` (`New golden · 2`, two neutral values as on `Golden changes`), also with the status `FAIL`; `aLogHitWithAnEqualGoldenSaysThatAnApproveDoesNotRepair` (`An approve does not repair this step: the log has a hit.`); `aWaitTimeoutSaysSo` (`An approve does not repair this step: the wait condition did not become true.`); `aNeededStepWithALogHitSaysThatTheHitStays` (`The log hit stays after an approve.`). `RunScenario.test.tsx`: `theButtonHasTheNumberOfSteps` (`Approve 3 steps`; for one step `Approve 1 step`); `theQuestionListsTheStepIds`; `aRowThatNeedsAnApproveHasAMark`; `afterTheApproveThePageSaysApproved3Steps`.
- [ ] **Step 2: Run** `npm test -- ApproveControl Ask RunStep RunScenario`. Expected: FAIL.
- [ ] **Step 3: Implement.** After a 200, the page loads its data again (`useRevalidator`); the state then comes from the server. The mark of a row and the button obey the quality rules (a mark and a word, contrast, focus ring).
- [ ] **Step 4: Run** `npm run build` in `smoker-ui/src/main/frontend`, then `impeccable detect` on the changed files. Expected: the build passes; `[]`.
- [ ] **Step 5:** With the Playwright tools on a session of the demo (`ui --home <temp folder> --agent <agent jar>`; a run that gives `No golden`): approve one step, see `Approved`, approve the scenario, run again, see `Passed`. Look at 1280 px and 480 px, light and dark.
- [ ] **Step 6: README**, then **commit** `WP-12: approve on the step page and the scenario page of a run (R-59)`.

### Task 6: Baseline and undo requests (R-61, R-62)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionBaseline.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/LintBaseline.java`, `Main.java:650-660`, `SessionData.java` (`Names`, `ScenarioDetail`, `names`, `scenario`), `UiApi.java` (routes `baseline`, `baselineUndo`, `scenarioUndo`)
- Test: `SessionBaselineTest.java` (new), `LintTest.java`, `SessionDataTest.java`, `UiApiTest.java`; `MainTest.java` passes without a change
- Modify: `README.md` sections "Web UI" (the API table) and "Lint baseline"

**Interfaces:**
- Consumes: `SessionUndo` (Task 3), `SessionWrite` (Task 1), `Lint.loadSession(SessionFile)` (present).
- Produces: `static void LintBaseline.write(Path file, List<LintEntry> entries) throws IOException` (creates the parent folder, `Json.writeAtomic`); `Main.lint` calls it.
- Produces: `static void SessionBaseline.write(SessionFile s, String sessionId, SessionUndo undo, UiRuns runs) throws IOException` (spec section 8, steps 1 to 5).
- `SessionData.names` and `SessionData.scenario` get one more parameter each: the `SessionUndo.Info` of their slot (null for none). `Names` gets `undo` and `canWrite` (false when `Lint.loadSession` gives `files == 0`). `ScenarioDetail` gets `undo`, and each step gets `golden` (the golden file has the id) and `beforeWait` (the next step is a `WAIT_FOR`).
- The two undo requests: `SessionWrite.noRun(s, runs, "undo")`, then `undo.undo(sessionId, slot)`, then the data of the page.

- [ ] **Step 1: Write the failing tests.** `SessionBaselineTest`: `theFileEqualsTheFileOfTheCommandLine` (the test also calls `Main.main` with `lint --session <folder> --write-baseline <other file>`; the two files have equal bytes); `aFirstBaselineCanBeTakenBackAndTheFileGoes`; `aSecondWriteCanBeTakenBackToTheFirst`; `noLintDataGives409AndNoFile`; `aRunInProgressGives409` (`names: a run of this session is in progress`); `aReadErrorWritesNothing` (a lint file that is not JSON: an `IOException`, and the baseline keeps its bytes). `SessionDataTest`: `namesHasCanWriteFalseWithoutLintData`; `aScenarioStepSaysIfItHasAGolden`; `theStepBeforeAWaitForSaysBeforeWait`; `theScenarioHasTheUndoOfItsSlot`. `UiApiTest`: `postBaselineGivesTheNamesData`; `postScenarioUndoGivesTheScenarioData`; `anUndoOfAnEmptySlotGives404`; `anUndoDuringARunGives409`.
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='SessionBaselineTest,LintTest,SessionDataTest,UiApiTest,MainTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class `SessionBaseline`).
- [ ] **Step 3: Implement.** Each of the three requests runs inside `synchronized (changes)`.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test` in the default locale and with `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-12: baseline and undo requests of the server (R-61, R-62)`.

### Task 7: `Write baseline`, the undo line and the golden mark in the pages (R-61, R-62)

**Files:**
- Create: `smoker-ui/src/main/frontend/src/components/UndoLine.tsx`, `UndoLine.test.tsx`
- Modify: `src/api.ts`, `src/types.ts`, `src/pages/Names.tsx`, `Names.test.tsx`, `src/pages/Scenario.tsx`, `Scenario.test.tsx`, `src/components/StepGroups.tsx` if the mark goes there, `src/styles/components.css`
- Modify: `README.md` section "Web UI" (parts "Baseline in the UI" and "Undo")

**Interfaces:**
- Consumes: `Ask` (Task 5); the shapes `UndoInfo`, `Names`, `ScenarioDetail`.
- Produces in `api.ts`: `writeBaseline(id): Promise<Names>`, `undoBaseline(id): Promise<Names>`, `undoScenario(id, key): Promise<ScenarioDetail>`.
- Produces: `<UndoLine undo onUndo />`: `Last change in the UI: <text> · <time>` and the button `Undo`; the question `Take back "<text>"?`; with `can` false, the reason and no button.

- [ ] **Step 1: Write the failing tests.** `Names.test.tsx`: `theQuestionOfWriteBaselineHasTheCounts` (`Write the baseline? 4 new results join it. 2 entries that were not found leave it.`); `withoutABaselineFileTheQuestionHasTheNumberOfResults` (`Write the baseline? It gets 14 results.`); `withoutLintDataTheButtonIsNotAvailableAndThePageSaysWhy` (`No lint data yet. Record a scenario or run the session.`); `afterTheWriteThePageShowsTheNewCountsAndTheUndoLine`; `a409ShowsTheTextOfTheServer`. `UndoLine.test.tsx`: `theLineShowsTheTextAndTheTime` (`today 07:12` with the present time helper); `undoAsksAndSendsTheRequest`; `aChangeThatCannotBeTakenBackShowsTheReason`. `Scenario.test.tsx`: `aStepWithoutAGoldenHasTheMarkNoGolden`; `theStepBeforeAWaitForHasNoMark`; `theScenarioPageShowsTheUndoLine`.
- [ ] **Step 2: Run** `npm test -- Names UndoLine Scenario`. Expected: FAIL.
- [ ] **Step 3: Implement.** Singular and plural of the counts through the present text helper (`lib/text.ts`).
- [ ] **Step 4: Run** `npm run build`, then `impeccable detect` on the changed files. Expected: the build passes; `[]`.
- [ ] **Step 5: README**, then **commit** `WP-12: Write baseline, the undo line and the golden mark of a step (R-61, R-62)`.

### Task 8: Scenario check (R-60)

**Files:**
- Create: `smoker-core/src/main/java/smoker/core/io/ScenarioCheck.java`
- Test: `smoker-core/src/test/java/smoker/core/io/ScenarioCheckTest.java` (new)

**Interfaces:**
- Produces:
  ```java
  public final class ScenarioCheck {
      public static final class Problem { public String step; public Integer index; public String field; public String message; }
      /** @param old the tree of the file on the disk; @param next the new tree. An empty list means: no problem. */
      public static List<Problem> check(JsonObject old, JsonObject next);
  }
  ```
- `field` names: for the scenario `startupTimeoutMs`, `quietMs`, `stepTimeoutMs`, `ignore.paths[<i>]`, `ignore.valuePatterns[<i>]`, `steps` (ids); for a step `id`, `name`, `group`, `type`, `locator`, and each action field of the table in spec section 7.6 (`value`, `matches`, `attribute`, `timeoutMs`, `row`, `column`, `path`, `count`, `button`).
- A step is "changed" when no step of `old` has its id, or when its `action` tree differs. Only such a step gets the table check. `step` is the id; a step without an id has `index` (its position in `next`).
- The key names of `KEY`: the public static `int` fields of `java.awt.event.KeyEvent` whose name starts with `VK_`, read with reflection one time.

- [ ] **Step 1: Write the failing tests.** For each row of the table in spec section 7.6: one test with a good action (no problem) and each missing or wrong field (one problem with that `field`), for example `setTextNeedsALocatorAndAValue`, `clickAcceptsCount1Or2AndButton1Or3`, `keyNeedsAKeyNameOfKeyEvent` (`ENTER` and `F5` pass; `RETURN` gives `value`), `waitNeedsAWholeNumberOf0OrMore`, `closeWindowNeedsWindowTitle` (a locator with only `name` gives `locator`), `waitForNeedsAKnownAttributeAndAValidRegex` (`(` gives `matches`), `setCellNeedsRowColumnAndValue`, `selectNeedsValueOrPath`. Then: `aLocatorNeedsANameOrAClassName`; `anUnknownActionTypeInAChangedStepIsAProblem` (`type`); `anOldStepWithAWrongActionThatDidNotChangeIsAccepted`; `twoStepsWithTheSameIdAreAProblem`; `aTimeLimitOf0IsAProblem`; `aWrongRegexInTheIgnoreRulesNamesItsEntry` (`ignore.paths[1]`); `aLineBreakInANameIsAProblem`; `aRowBelow0AndAnEmptyPathAreProblems`; `aFieldThatTheTableDoesNotNameIsAccepted`; `theCheckDoesNotDependOnTheLocale` (run with `Locale.setDefault(new Locale("tr", "TR"))` in the test, restore in `finally`).
- [ ] **Step 2: Run** `mvn -B -pl smoker-core test -Dtest='ScenarioCheckTest'`. Expected: FAIL (no class).
- [ ] **Step 3: Implement.** The class reads trees; it does not use `Json.fromTree` on the scenario, so a field that the model does not know cannot be lost or refused.
- [ ] **Step 4: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS.
- [ ] **Step 5: Commit** `WP-12: check of a changed scenario (R-60)`.

### Task 9: Editor on the server (R-60)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionScenarioEdit.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/UiApi.java` (routes `scenarioEdit`, `components`, `PUT` on `scenario`; `handle` gets the raw query), `UiServer.java` (gives the raw query to `handle`)
- Test: `SessionScenarioEditTest.java` (new), `UiApiTest.java`
- Modify: `README.md` sections "Web UI" (the API table) and "Scenario file" (the editor writes it; the golden rule)

**Interfaces:**
- Consumes: `ScenarioCheck.check` (Task 8); `ScenarioFiles.writeGoldenAtomic`, `SessionWrite` (Task 1); `SessionUndo` (Task 3); the usable result test (Task 4).
- Produces:
  ```java
  final class SessionScenarioEdit {
      static final class EditData { String version; JsonObject scenario; List<String> golden; boolean canSave; String reason; }
      static final class Invalid extends IllegalArgumentException { List<ScenarioCheck.Problem> fields; }   // 400 with "fields"
      static final class Saved { boolean saved; List<String> goldenRemoved; List<NewId> ids; EditData edit; }
      static final class NewId { int index; String id; }
      static EditData load(SessionFile s, String key, UiRuns runs) throws IOException;      // SessionWrite.Refused when readScenario refuses the file
      static Components components(SessionFile s, String key, String before, UiRuns runs) throws IOException;
      static Saved save(SessionFile s, String sessionId, String key, JsonObject body, SessionUndo undo, UiRuns runs) throws IOException;
      /** The ids of the steps of next that keep their golden (spec section 7.4). Pure. */
      static Set<String> keeps(JsonArray oldSteps, JsonArray nextSteps, Set<String> hasGolden);
      /** Gives an id to each step of next without one (spec section 7.5). Pure. */
      static List<NewId> giveIds(JsonArray oldSteps, JsonArray nextSteps);
  }
  ```
  `Components` has the fields of the shape above.
- `version`: the SHA-256 of the file bytes, lower-case hex.
- `save` follows spec section 7.3, steps 1 to 10. A body `scenario` with a key outside `description`, `startupTimeoutMs`, `quietMs`, `stepTimeoutMs`, `ignore`, `steps` gives 400 `scenario: the field <name> cannot change here`. An absent `description` removes the field.
- `canSave` false with `reason`: a run in progress, or the text of the golden reader for a damaged golden file. `save` then refuses with 409 and that text.
- `components` follows spec section 7.2: the four sources; `values` of a component are the attributes of the node as texts.

- [ ] **Step 1: Write the failing tests.** `keeps`, one test for each row of the table in spec section 7.4: `aChangedNameKeepsEachGolden`; `aChangedActionLosesItsGolden`; `aNewStepKeepsTheOthers`; `aRemovalKeepsTheLaterGoldens`; `twoStepsThatChangePlacesLoseTheirGoldens`; `aMoveOver3StepsLoses4Goldens`; `aNewWaitForRemovesTheGoldenOfTheStepBeforeIt`; `aRemovalThatPutsAStepBeforeAWaitForRemovesItsGolden`; `aChangeOfTheIgnoreRulesKeepsEachGolden`. `giveIds`: `aNewStepGetsOneMoreThanTheHighestNumber` (old `s001` to `s009`, one removed in `next`: the new id is `s010`); `idsOfAnotherFormDoNotCount`; `twoNewStepsGetTwoIds`. `save`: `anOldVersionGives409AndWritesNothing`; `aRunInProgressGives409`; `anUnknownFieldStays` (top level, step, action and locator; Review Focus 5); `aStepWithAnUnknownActionTypeThatDidNotChangeCanMove` (Review Focus 5); `aFieldThatCannotChangeGives400` (`compare`); `aCheckProblemGives400WithTheField`; `theDryRunWritesNothingAndGivesTheRemovedGoldens`; `aSaveWithoutAChangeWritesNothing` (`saved` false, the time of last change stays); `theGoldenFileLosesTheRemovedGoldensAndKeepsTheOrderOfTheScenario`; `theGoldenIsWrittenBeforeTheScenario` (the scenario path is made read-only so that its write fails: the two files have their first bytes after the rollback); `aSaveCanBeTakenBack` (text `saved the scenario`; the two files come back byte for byte, also a file with CRLF; Review Focus 2); `aDamagedGoldenGivesCanSaveFalseAndA409OnSave` (Review Focus 4); `aKeyWithABlankAndANonAsciiCharacter` (Review Focus 3). `components`: `theGoldenOfTheNearestStepBefore`; `withoutAGoldenTheSnapshotOfTheNewestUsableRun`; `forTheFirstStepTheStateAfterItWithPositionAfter`; `withoutAGoldenAndARunTheListIsEmptyWithSourceNone`; `anAutomaticNameIsInTheList`; `anAutomaticNameThatIsNotUniqueStaysOutAndCounts`; `aRealNameThatIsNotUniqueShowsOneTimeWithTheMark`; `aNameWithASlash`; `aWindowWithANameIsAWindowEntryAndNoComponent`; `aPasswordFieldHasTheTextOfTheSnapshot` (`***`); `beforeWithoutAValueMeansAfterTheLastStep`. `UiApiTest`: `getEditGivesTheTreeAndTheVersion`; `getComponentsReadsTheQuery`; `putScenarioGives400WithFields`; `aFileThatReadScenarioRefusesGives409OnEdit`.
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='SessionScenarioEditTest,UiApiTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class).
- [ ] **Step 3: Implement.** `save` builds the new tree from the tree of the file (`Json.readTree`), so each other field stays. The undo copy holds the scenario file and the golden file; on an exception after `begin`: `rollback`. If `Recorder` has the golden rule as code that can move to `smoker-core` without a change of its tests, do not move it in this work package: `keeps` is the rule of the server.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test` in the default locale and with `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-12: editor requests of the server with the golden rule (R-60)`.

### Task 10: Editor page: the step list and the save (R-60)

**Files:**
- Create: `smoker-ui/src/main/frontend/src/lib/scenarioEdit.ts`, `scenarioEdit.test.ts`, `src/pages/ScenarioEdit.tsx`, `ScenarioEdit.test.tsx`
- Modify: `src/api.ts` (`ApiFailure` gets `fields`), `api.test.ts`, `src/types.ts`, `src/router.tsx` (the route `scenarios/:key/edit` before `scenarios/:key/:stepId`), `router.test.tsx`, `src/pages/Scenario.tsx` (the link `Edit`, the text after a save), `src/styles/components.css`

**Interfaces:**
- Consumes: `Ask` (Task 5); the shapes `ScenarioEdit`, `SaveBody`, `SaveResult`, `FieldProblem`, `StepTree`.
- Produces in `api.ts`: `getScenarioEdit(id, key): Promise<ScenarioEdit>`; `saveScenario(id, key, body: SaveBody): Promise<SaveResult>`; `ApiFailure.fields?: FieldProblem[]`.
- Produces in `lib/scenarioEdit.ts` (pure functions on a draft):
  ```ts
  type Row = { uid: number; step: StepTree; origin?: number; removed: boolean }       // origin: the index in the loaded file
  type Draft = { loaded: ScenarioEdit; rows: Row[]; description: string; limits: {...}; ignore: {...} }
  draftOf(edit: ScenarioEdit): Draft
  move(d: Draft, uid: number, by: -1 | 1): Draft          // skips removed rows
  remove(d: Draft, uid: number): Draft                    // a new row goes away; a loaded row stays with removed = true
  restore(d: Draft, uid: number): Draft
  insertAfter(d: Draft, uid: number | null, step: StepTree): Draft
  replaceStep(d: Draft, uid: number, step: StepTree): Draft
  markOf(d: Draft, row: Row): 'new' | 'changed' | 'moved' | null
  isChanged(d: Draft): boolean
  bodyOf(d: Draft, dryRun: boolean): SaveBody
  canEdit(step: StepTree): boolean                        // a known action type and a locator without x and y
  ```
- `Task 11` gives the form of a step. In this task `Edit` and `+ Add step here` call `props.onForm`-style seams that the page fills with a plain placeholder form of name and group only, so that the page is testable; Task 11 replaces the placeholder.

- [ ] **Step 1: Write the failing tests.** `scenarioEdit.test.ts`: `moveSwapsTwoRowsAndSkipsARemovedRow`; `aMovedRowHasTheMarkMovedAndSoHasTheRowItPassed`; `removeAndRestore`; `aNewRowThatIsRemovedGoesAway`; `aChangedNameGivesTheMarkChanged`; `isChangedIsFalseAfterAChangeAndItsReverse`; `bodyOfKeepsEachFieldOfAStepAndLeavesOutRemovedRows`; `bodyOfGivesNoIdToANewStep`; `canEditIsFalseForAnUnknownTypeAndForXAndY` (Review Focus 5). `ScenarioEdit.test.tsx`: `saveIsNotAvailableWithoutAChange`; `aRemovedRowStaysWithRestore`; `saveSendsADryRunFirst` (the first request has `dryRun: true`); `withRemovedGoldensThePageAsks` (`Save? The goldens of s002 and s005 will be removed. The next run gives No golden for them.`; `Save` then sends `dryRun: false`); `withoutRemovedGoldensThePageSavesAtOnce`; `afterASaveThePageGoesToTheScenarioPage` (and shows `Saved. Run the session and approve the changed steps.`); `aCheckProblemShowsAtItsRow`; `a409ForAChangedFileShowsTheTextAndLoadAgain` (`The changes of this page are lost then.`); `canSaveFalseShowsTheReasonAndNoSave`; `cancelWithChangesAsks` (`Drop the changes of this page?`); `aLinkWithChangesAsks` (the router blocker); `theButtonDoesNotActWhileTheRequestIsOpen` (Review Focus 1); `aRowThatTheFormDoesNotKnowHasNoEditAndCanMove` (Review Focus 5); `theFoldHasTheTimeLimitsAndTheIgnoreRules` (one pattern on each line); `theGroupOfAStepShowsAsAHeader`. `router.test.tsx`: `theEditRouteWinsOverTheStepRoute`; `theEditRouteOfAKeyWithABlankAndANonAsciiCharacter` (Review Focus 3).
- [ ] **Step 2: Run** `npm test -- scenarioEdit ScenarioEdit router api`. Expected: FAIL.
- [ ] **Step 3: Implement.** A `beforeunload` listener while `isChanged` is true. The group rule: a step with `group` starts a group; a move keeps the `group` field on its step. State this in the README text of Task 12.
- [ ] **Step 4: Run** `npm run build`, then `impeccable detect` on the changed files. Expected: the build passes; `[]`.
- [ ] **Step 5: Commit** `WP-12: editor page with move, remove, restore and save (R-60)`.

### Task 11: Editor page: the form of a step and the component list (R-60)

**Files:**
- Create: `smoker-ui/src/main/frontend/src/lib/actionFields.ts`, `actionFields.test.ts`, `src/components/StepForm.tsx`, `StepForm.test.tsx`, `src/components/ComponentPicker.tsx`, `ComponentPicker.test.tsx`
- Modify: `src/api.ts`, `src/types.ts`, `src/pages/ScenarioEdit.tsx`, `ScenarioEdit.test.tsx`, `src/styles/components.css`
- Modify: `README.md` section "Web UI" (a new part "Scenario editor")

**Interfaces:**
- Consumes: the page and `lib/scenarioEdit.ts` (Task 10); the shapes `Components`, `ComponentEntry`.
- Produces in `api.ts`: `getComponents(id, key, before: string | null): Promise<Components>`.
- Produces in `lib/actionFields.ts`: `ACTION_TYPES` (the 8 types); `fieldsOf(type): { must: FieldName[]; more: FieldName[] }` (the table of spec section 7.6); `maskOf({shift, ctrl, meta, alt}): number` and `keysOf(mask)`; `regexFor(value: string): string` (a regex that matches the value exactly, each regex character escaped); `WAIT_ATTRIBUTES`.
- Produces: `<StepForm step components loading problems onDone onCancel />` and `<ComponentPicker value components onChange />` (roles `combobox` and `listbox`; the user can type a name that is not in the list).
- The page asks `getComponents` when a form opens: `before` is the id of the row for `Edit`; for `+ Add step here`, the id of the nearest loaded row after the place, or null.

- [ ] **Step 1: Write the failing tests.** `actionFields.test.ts`: `maskOfCtrlAndShiftIs192AndKeysOfGivesThemBack`; `regexForEscapesEachRegexCharacter` (`a.b (1)` gives `a\.b \(1\)`); `fieldsOfEachType` (one assertion for each of the 8 types). `ComponentPicker.test.tsx`: `typingFiltersByNameTypeAndText`; `arrowDownAndEnterSelect`; `aTypedNameThatIsNotInTheListIsAccepted`; `theLineBelowTheListHasTheCounts` (`3 of 41 · 12 components have no usable name and do not show`); `aNameThatIsNotUniqueHasItsMark` (`not unique: the replay takes the first one`); `anEmptyListSaysWhy` (`No snapshot of this scenario exists. Type the name of the component.`); `positionAfterShowsTheNote` (`components after s001: no snapshot of the application start exists`); `theHeaderNamesTheSource` (`components before this step, from the golden of s004`; for the source `run`: `from the last run`). `StepForm.test.tsx`: `theFieldsChangeWithTheActionType` (for each of the 8 types, the `must` fields show and the `more` fields are in the fold `More`); `closeWindowSelectsFromTheWindows`; `keyHasFourCheckBoxesAndWritesTheMask`; `clickHasSingleOrDoubleAndLeftOrRight` (the file gets `count: 2`, `button: 3`, and no field for single and left); `pathIsOneLabelOnEachLine`; `aSelectedTableShowsItsCellsWithRowAndColumnNumbers` (and the text `Type the header text of the column, or its number.`); `aSelectedTreeShowsItsRowsAndTheRootText` (`The path starts with the root label, also when the tree hides the root.`); `waitForShowsThePresentValueAndProposesARegex`; `aPasswordFieldShowsTheWarningAndAPlainValueField` (`Do not put a real password in a scenario file.`); `aLocatorWithoutANameShowsItsFieldsAsText`; `aProblemShowsAtItsFieldAndTheFirstOneGetsTheFocus`; `onlyOneFormIsOpenAtATime` (in `ScenarioEdit.test.tsx`); `anActionFieldThatTheFormDoesNotShowStaysInTheStep`.
- [ ] **Step 2: Run** `npm test -- actionFields ComponentPicker StepForm ScenarioEdit`. Expected: FAIL.
- [ ] **Step 3: Implement.** A change of the action type keeps the name, the group and the locator, and drops the fields that the new type does not have. The component list loads when the form opens and shows grey lines while it loads.
- [ ] **Step 4: Run** `npm run build`, then `impeccable detect` on the changed files. Expected: the build passes; `[]`.
- [ ] **Step 5:** With the Playwright tools on a session of the demo with `greet.json` and its golden: change the value of `s001`, add a `CLICK` on `demo.greet` after `s003` with the keyboard only (Tab, the arrow keys, Enter), save, see the question about the golden of `s001`, run, approve, run again, see `Passed`. Look at 1280 px and 480 px, light and dark.
- [ ] **Step 6: README**, then **commit** `WP-12: form of a step with the component list (R-60)`.

### Task 12: `SelfTestIT`, documents, audit and completion

**Files:**
- Modify: `smoker-it/src/test/java/smoker/it/SelfTestIT.java`
- Modify: `docs/architecture.md` (section 3c), `docs/development-plan.md` (spec section 15), `CLAUDE.md` (the hard constraint about the web UI, the `SelfTestIT` text, a state section, the document list), `README.md` (a last check of "Web UI", "Scenario file", "Lint baseline", "Session folder")
- Create: `docs/wp-12-windows-check.md`

- [ ] **Step 1: Write the test** `uiApprovesEditsAndWritesTheBaseline` in `SelfTestIT`. The session `session-edit` has a copy of `smoker-demo/scenarios/greet.json` (5 steps) and no golden. The test uses the helpers `startUi` and `http` and starts each run with `POST .../runs`, then waits for the end as `uiStartsARunShowsItLiveAndStopsIt` does. Assertions, in this sequence:
  1. Run 1 gives `NO_GOLDEN`. `GET .../runs/<run1>/scenarios/greet` has `approve.state` `open` with 5 steps. `POST .../approve` with `{}` gives 200 with 5 ids in `approved`. `greet.golden.json` exists. The same `GET` gives `done`.
  2. Run 2 gives PASS. `POST .../runs/<run1>/scenarios/greet/approve` gives 409 with `a newer run of this scenario exists`.
  3. `GET .../scenarios/greet/edit` gives a `version` of 64 hex characters. A `PUT` with the value `Avalon` in `s001` and `dryRun` true gives `goldenRemoved` `["s001"]` and changes no file. The same `PUT` with `dryRun` false gives `saved` true; the golden file has no step `s001`.
  4. A `PUT` with the first `version` gives 409 with `the file changed on the disk`. A `PUT` with `matches` `(` in a new `WAIT_FOR` step gives 400 and a `fields` entry with `field` `matches`.
  5. `POST .../runs/<run2>/scenarios/greet/approve` gives 409 with `the scenario changed after this run`.
  6. Run 3 gives `NO_GOLDEN` for `s001`. `POST .../approve` with `{}` on run 3 gives 200. Run 4 gives PASS.
  7. `GET .../scenarios/greet/components?before=s004` gives `source` `golden`, `step` `s003` and a component with the name `demo.greet`. A `PUT` with a new step (`CLICK` on `demo.greet`, no id) after `s003` gives an `ids` entry with the id `s006`.
  8. Run 5 gives `NO_GOLDEN` for `s006`. After `POST .../approve` with `{"steps":["s006"]}` and each other step that `approve.steps` names, run 6 gives PASS.
  9. `POST .../scenarios/greet/undo` gives 200; `greet.golden.json` has the bytes that it had before the last approve.
  10. `POST .../names/baseline` gives 200. The file equals, byte for byte, the file that `lint --session <folder> --write-baseline <other file>` writes. `POST .../names/baseline/undo` gives 200 and the file does not exist.
  The clean-up (in `finally`) follows `uiStartsARunShowsItLiveAndStopsIt`.
- [ ] **Step 2: Run** `caffeinate -d mvn -B verify -Dit.test='SelfTestIT#uiApprovesEditsAndWritesTheBaseline' -Dfailsafe.failIfNoSpecifiedTests=false`. Expected: PASS. If an assertion shows a defect of an earlier task, fix it there with its own unit test.
- [ ] **Step 3: Documents.** `docs/architecture.md` 3c: the server writes files of a session on request; the classes `Approve`, `SessionApprove`, `SessionBaseline`, `SessionScenarioEdit`, `SessionUndo`, `SessionWrite`, `ScenarioCheck`; the undo store. `docs/development-plan.md`: R-59 to R-62 with their acceptance tests, the WP-12 row, the task list. `CLAUDE.md`: the constraint line (the server writes scenario, golden and baseline files only on a request of the user; the undo store is in the home folder of `ui`), the `SelfTestIT` paragraph, the state with the test counts, the two new documents in "Read first". `README.md`: the group rule of the editor (Task 10), the place of the undo copies, the limits of the component list. `docs/wp-12-windows-check.md`: the procedure for the owner on `p2.product` (start `ui` with `--home D:\dev\s.smoker\local\home`; change a step of `walk` in the editor; add a step with a component from the list; run; approve in the UI; see PASS in the next run; write the baseline; take one change back; an approve after a Git checkout of the scenario file), with a table of checks W-1 to W-n.
- [ ] **Step 4: Audit.** Run an Impeccable audit in Chromium at 1280 px and 480 px, light and dark, of: the step page and the scenario page of a run (button, question, `Approved`, refused), the scenario page (undo line, `no golden` mark), the editor page (list, form of each action type, the component list, an error, the save question), the Names page (question, undo line). Fix each P0 and P1 finding. Write the open P2 and P3 findings into `CLAUDE.md`.
- [ ] **Step 5: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS. Write the counts into `CLAUDE.md`.
- [ ] **Step 6: Commit** `WP-12: integration test, documents and the Windows check procedure (R-59 to R-62)`.

---

WP-12 is code complete when Tasks 1 to 12 are done, both verifies pass on macOS, and the three jobs of the Windows workflow pass. WP-12 is complete when the owner also did `docs/wp-12-windows-check.md` on `p2.product` and the report `docs/wp-12-windows-report.md` exists (spec section 12).
