# F-38 Scenario management Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Skip a scenario or a step (`"skip": true`), run one scenario (`--only`, `Run this scenario`), and delete, rename and duplicate a scenario from the web UI with undo.

**Architecture:** The skip is two fields in the scenario file. The agent (`Player`) skips a step. The suite runner (`SuiteRunner`) leaves a skipped scenario out of the launch plan and writes a `SKIPPED` result for it. A new status `SKIPPED` (lowest severity) goes through every report and page. `--only` filters the names of the suite runner. A new server class `SessionScenarioFiles` moves the files of a scenario and the suite entry, with one undo slot `scenarios` for each session.

**Tech Stack:** Java 8 (source level), Gson (relocated), JUnit 4; React + TypeScript + Vitest in `smoker-ui`.

**Spec:** `docs/superpowers/specs/2026-12-10-f-38-scenario-management-design.md` (approved 2026-12-10). Read it first: sections 7 to 9 and 13 hold the rules; this plan names where they go.

## Global Constraints

- Java 8 source level: no `var`, no `List.of`, no `String.isBlank`, no `Files.readString`. All case conversion uses `Locale.ROOT`.
- No new dependency. The agent jar keeps no runtime dependency except relocated Gson.
- Every Swing access in the agent goes through the EDT.
- The server writes session files only on a user request, never while a run or a recording of the session is in progress (`SessionWrite.noRun`, `SessionWrite.noRecording`, under the lock of changes), and copies the old bytes to `<home>/undo/` first (`SessionUndo.begin`, `Pending.commit`, `Pending.rollback`).
- Each API request needs the token; each `POST`, `PUT` and `DELETE` needs the own `Origin` (existing `UiApi` guard).
- Scenario names: `RecordSession.NAME` (`[A-Za-z0-9_-]{1,64}`). A key clash ignores the case.
- Status order (worst first): `ERROR > HANG > FAIL > NO_GOLDEN > PASS > SKIPPED`. A skip never changes the exit code.
- Texts in Simplified Technical English. `README.md` and the demo scenarios change in the same commit as the file format.
- Run `mvn -B verify` and `mvn -B verify -Plocale-tr` after each change to `smoker-agent` or `smoker-core` (one build at a time). `npm run build` in `smoker-ui/src/main/frontend` for a UI change.
- Commit with the noreply address; each commit message names `F-38`; end with the Co-Authored-By and Claude-Session lines.

## Plan decision (differs from the spec text)

- `--only` takes a comma list: `--only orders,invoices`, not a repeated option. Reason: `Main.parse` gives a `Map<String, String>`, so a repeat overwrites; `RecordSession.NAME` has no comma, so a comma list is safe. Task 5 updates spec section 8.1.

## Review Focus

1. A rename or a duplicate to a name that differs from a key only in case (`orders` to `Orders`) on macOS and Windows: 409 `field` `name`, no file moved. (Task 7 test `renameToACaseVariantIsRefused`.)
2. A suite that names the scenario as `./scenarios/orders.json` or `sub/orders.json`: rename keeps the same written form with the new file name; delete removes exactly that entry. (Task 7 test `renameKeepsTheWrittenFormOfAFileEntry`.)
3. An undo after the user changed a renamed file in the editor: refused with the `SessionUndo` hash text, no file changed. (Task 7 test `undoAfterAnEditIsRefused`.)
4. A skip click while the editor of the same scenario is open: the editor save gives 409 `the file changed on the disk`, not a silent overwrite of the skip. (Task 6 test `editorSaveAfterASkipGives409`.)
5. A `skipReason` with `<`, `&` and `"`: `junit.xml` and `report.html` escape it. (Task 4 test `skipReasonIsEscaped`.)

---

### Task 1: Core model, status and file rules (about 1 hour)

**Files:**
- Modify: `smoker-core/src/main/java/smoker/core/model/Scenario.java`, `model/Step.java`, `model/RunResult.java`, `model/JobResult.java`, `io/ScenarioCheck.java`, `io/ScenarioFiles.java`
- Test: `smoker-core/src/test/java/smoker/core/io/ScenarioCheckTest.java`, `io/ScenarioFilesTest.java`, `model/JobResultTest.java`

**Interfaces:**
- Produces: `Scenario.skip` (`boolean`, default false), `Scenario.skipReason` (`String`); `Step.skip`, `Step.skipReason` (same); `RunResult.Status.SKIPPED`; `RunResult.StepResult.skipReason` and `RunResult.skipReason` (`String`, null when none); `JobResult.only` (`List<String>`, null for a full run), `JobResult.Scenario.skippedSteps` (`Integer`, null when 0), `JobResult.Scenario.skipReason`; `JobResult.skipped()` (`int`, count of `SKIPPED` scenarios).

- [ ] **Step 1: Write the failing tests**
  - `ScenarioFilesTest.skipFieldsAreRead`: a file with root `"skip": true, "skipReason": "ticket 123"` and a step with `"skip": true` reads as `scenario.skip == true`, `"ticket 123"`, `steps.get(0).skip == true`.
  - `ScenarioCheckTest.skipMustBeABoolean`: root `"skip": "yes"` gives a problem with field `skip`; step `"skipReason": 5` gives a problem with field `skipReason`.
  - `ScenarioCheckTest.skipReasonWithoutSkipIsAllowed`: no problem.
  - `JobResultTest.skippedStepsAndOnlyAreWritten`: `JobResult.of(...)` from a `RunResult` with one `SKIPPED` step and one `PASS` step gives `skippedSteps` 1; a `RunResult` with status `SKIPPED` counts in `skipped()`; `only` survives a Gson round trip and is absent (not `null` text) for a full run.
- [ ] **Step 2: Run them; expect compile errors or FAIL** — `mvn -B -q -pl smoker-core test -Dtest='ScenarioFilesTest,ScenarioCheckTest,JobResultTest'`
- [ ] **Step 3: Implement** the fields above; add `SKIPPED` last in the enum; `ScenarioCheck` type rules for `skip` (boolean) and `skipReason` (string) at the root and in each step, with the field name, for every step (not only changed steps: a wrong type breaks the reader); `JobResult.of` fills `skippedSteps` and `skipReason`.
- [ ] **Step 4: Run the tests; expect PASS.** Then `mvn -B -q install -pl smoker-core`.
- [ ] **Step 5: Commit** `F-38: skip fields, status SKIPPED and job result fields (core)`.

### Task 2: Agent skips a step (about 1 hour)

**Files:**
- Modify: `smoker-agent/src/main/java/smoker/agent/Player.java` (`play` loop at the `runStep` call; `rank`; the final status in `writeFinal`)
- Test: `smoker-agent/src/test/java/smoker/agent/PlayerTest.java`

**Interfaces:**
- Consumes: Task 1 fields.
- Produces: a step result `SKIPPED` with `durationMs` 0, `skipReason`, no `actual`, no differences; the console line `s004 SKIPPED (<reason>)`.

- [ ] **Step 1: Write the failing tests** in `PlayerTest`:
  - `aSkippedStepDoesNotRunAndTheNextStepRuns`: steps `s001 SET_TEXT demo.name "a"`, `s002 SET_TEXT demo.name "b"` with `skip`, `s003` `CLICK` that reads the field; result: `s002` `SKIPPED`, field text `a` at `s003`, scenario `PASS`.
  - `allStepsSkippedGivesSkipped`: two steps, both skipped, no log hit: scenario status `SKIPPED`.
  - `aSkippedWaitForStillMeansNoSnapshotBefore`: `s001 CLICK`, `s002 WAIT_FOR` with `skip`: `s001.actual == null`, status `PASS` (spec 7.3: `skipsSnapshot` stays as it is).
- [ ] **Step 2: Run; expect FAIL** — `mvn -B -pl smoker-agent test -Dtest=PlayerTest`
- [ ] **Step 3: Implement.** In the loop, a step with `skip` gets a `StepResult` with status `SKIPPED` through `addStep` and no `runStep`. `rank(SKIPPED)` is -1, so `worse(PASS, SKIPPED)` is `PASS`. In `writeFinal`: when the status is `PASS` and each step result of the scenario steps (not the `startup` or `reset` entry) is `SKIPPED`, the status is `SKIPPED`. Do not change `skipsSnapshot`.
- [ ] **Step 4: Run `PlayerTest`, `PlayerWaitForTest`, `PlayerExitTest`; expect PASS.**
- [ ] **Step 5: Commit** `F-38: the agent skips a step with skip true`.

### Task 3: Suite runner skips a scenario (about 2 hours)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/SuiteRunner.java` (constructor names loop at :125, `exitCode` at :185, `report()` at :792), `SuiteFile.java` (reset rule), `Main.java` (`run --scenario` path keeps running a skipped file)
- Test: `smoker-cli/src/test/java/smoker/cli/SuiteRunnerTest.java`, `SuiteFileTest.java`

**Interfaces:**
- Consumes: Task 1.
- Produces: `SuiteRunner` reads each scenario file once at the start; a root-skipped scenario is not in `SuitePlan` and gets a `RunResult` with status `SKIPPED`, `skipReason`, no steps, written to `runs/<id>/<key>/run-result.json`. `SuiteRunner.exitCode` treats `SKIPPED` as `PASS`. `SuiteFile` read error `suite: the reset scenario <name> is skipped` (exit code 2).

- [ ] **Step 1: Write the failing tests**
  - `SuiteRunnerTest.aSkippedScenarioIsNotLaunched`: a fake launcher (existing test seam) and suite `[a, b(skip)]`: one launch with `[a]`; result of `b` `SKIPPED` with its reason; exit code 0; console has `scenario 'b' SKIPPED (<reason>)`.
  - `SuiteRunnerTest.allSkippedStartsNoApplicationAndRunsBeforeAndAfter`: no launch; the `before` and `after` markers exist; exit code 0.
  - `SuiteRunnerTest.exitCodeIgnoresSkipped`: `exitCode(false, [PASS, SKIPPED], false) == 0`.
  - `SuiteFileTest.aSkippedResetScenarioIsRefused`.
- [ ] **Step 2: Run; expect FAIL.**
- [ ] **Step 3: Implement** as above. The root skip applies to `run --suite` and `run --session`; `run --scenario <file>` ignores the root skip (spec 7.2).
- [ ] **Step 4: Run the two test classes and `SuitePlanTest`; expect PASS.**
- [ ] **Step 5: Commit** `F-38: the suite runner skips a scenario with skip true`.

### Task 4: Reports show skips (about 1.5 hours)

**Files:**
- Modify: `smoker-core/src/main/java/smoker/core/report/JUnitXmlWriter.java`, `HtmlReportWriter.java`, `MatrixReportWriter.java`, `model/RunHistory.java`
- Test: `JUnitXmlWriterTest.java`, `HtmlReportWriterTest.java`, `MatrixReportWriterTest.java`, `RunHistoryTest.java`

**Interfaces:**
- Consumes: Task 1.
- Produces: `junit.xml` testcase `<skipped message="<reason>"/>` (attribute absent when no reason), a skipped scenario as one testcase `scenario` with `<skipped/>`, `testsuite` attribute `skipped="<n>"`; `report.html` status text `Skipped` with the reason and the head text `Passed, <n> skipped`; history letter `S`.

- [ ] **Step 1: Write the failing tests**: `JUnitXmlWriterTest.skippedStepAndScenario` (the exact elements above, `failures` and `errors` not counting skips), `JUnitXmlWriterTest.skipReasonIsEscaped` and `HtmlReportWriterTest.skipReasonIsEscaped` (reason `a<b & "c"`), `HtmlReportWriterTest.headCountsSkips`, `RunHistoryTest.skippedIsS`, `MatrixReportWriterTest.skippedCellShowsS`.
- [ ] **Step 2: Run; expect FAIL.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run; expect PASS.** `mvn -B -q install -pl smoker-core`.
- [ ] **Step 5: Commit** `F-38: junit.xml, report.html and the matrix show skips`.

### Task 5: Run one scenario (about 2 hours)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java` (`SESSION_OPTIONS`, `runSession`), `SuiteRunner.java` (an `only(List<String>)` setter before `run`), `UiRuns.java` (`start(SessionList.Entry e, String buildName, List<String> only)`), `UiApi.java` (body field `only` next to `buildName` at :556), the progress writer of `job-progress.json`; spec section 8.1 (comma list)
- Test: `MainTest.java`, `SuiteRunnerTest.java`, `UiRunsTest.java`, `UiApiTest.java`

**Interfaces:**
- Consumes: Task 3.
- Produces: `run --session ... --only a,b`; `SuiteRunner.only(List<String> keys)` keeps the suite order and runs a root-skipped scenario that is named; `JobResult.only` and the field `only` in `job-progress.json`; `UiRuns` passes `--only` to the child; `POST .../runs` body `{"only": ["a"]}`.

- [ ] **Step 1: Write the failing tests**
  - `MainTest.onlyWithANameNotInTheSuiteGivesExitCode2`: stderr `run: no scenario x in the suite`; no run folder; the machine lock was not taken (no `machine.lock` file in a fresh home).
  - `SuiteRunnerTest.onlyRunsTheNamedScenariosInSuiteOrder`: suite `[a, b, c]`, `only [c, a]`: launches `a` then `c`; `job-result.json` `only` `["c","a"]` as given.
  - `SuiteRunnerTest.onlyRunsASkippedScenario`.
  - `UiApiTest.runOnlyWithAnUnknownKeyGives400`: `field` `only`; `UiApiTest.runOnlyMustBeAnArrayOfTexts`: `{"only":"a"}` gives 400.
  - `UiRunsTest.onlyIsPassedToTheChild`: the child command has `--only a`.
- [ ] **Step 2: Run; expect FAIL.**
- [ ] **Step 3: Implement.** The name check comes before the machine lock (with the other option checks). Works with `--running`.
- [ ] **Step 4: Run; expect PASS.**
- [ ] **Step 5: Commit** `F-38: run --session --only and the field only of a run request`.

### Task 6: Session data and the skip request (about 2.5 hours)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionData.java` (`lastStatuses` at :863, scenario detail at :877, step history at :961), `SessionApprove.java` (`hasUsable` at :290), `SessionScenarioEdit.java` (keep and check `skip`, `skipReason`; reset rule), `UiApi.java` (route)
- Create: `smoker-cli/src/main/java/smoker/cli/SessionScenarioSkip.java`
- Test: `SessionDataTest.java`, `SessionApproveTest.java`, `SessionScenarioEditTest.java`, create `SessionScenarioSkipTest.java`, `UiApiTest.java`

**Interfaces:**
- Consumes: Tasks 1, 3, 5.
- Produces:
  - `SessionData.scenarios`: the status of a scenario is that of the newest run with a usable result for it; `SKIPPED` counts (spec 8.2). The summary and the detail get `skip` (boolean) and `skipReason`; each step of the detail gets `skip` and `skipReason`; a step history entry of a skipped step has status `SKIPPED`.
  - `SessionApprove.hasUsable` ignores a `SKIPPED` scenario result.
  - `SessionScenarioSkip.set(SessionFile s, String key, boolean skip, String reason)`: reads the scenario file under the lock of changes, changes only `skip` and `skipReason` of the root tree (`skip` false removes the field `skip` and keeps `skipReason`; a given `reason` replaces `skipReason`), checks with `ScenarioCheck` and the reset rule (409 `the reset scenario cannot be skipped`), `noRun`, `noRecording`, `SessionUndo.begin(... scenarioSlot(key), "skip", ..., [scenario file])`, writes atomically. Route `PUT /api/v1/sessions/{id}/scenarios/{key}/skip`, body `{"skip": <boolean>, "reason": <text, optional>}`, answer 200 with the new scenario detail.
  - `SessionScenarioEdit`: the save keeps `skip` and `skipReason` (root and steps) and refuses `skip: true` on the reset scenario.

- [ ] **Step 1: Write the failing tests**
  - `SessionDataTest.aSkippedResultIsTheStatusOfTheScenario` and `aRunWithoutTheScenarioKeepsItsOlderStatus` (an `only` run of another key).
  - `SessionApproveTest.aNewerSkippedRunDoesNotBlockTheApprove` and `approveKeepsTheGoldenOfASkippedStep`.
  - `SessionScenarioSkipTest.skipSetsTheFieldsAndKeepsTheRest` (compare the parsed tree without the two fields), `doNotSkipRemovesSkip`, `theResetScenarioIsRefused`, `refusedDuringARun`, `undoPutsTheOldBytesBack`.
  - `SessionScenarioEditTest.editorSaveAfterASkipGives409` (open `GET edit`, then `skip`, then save with the old version: 409).
  - `SessionScenarioEditTest.saveKeepsStepSkip`.
- [ ] **Step 2: Run; expect FAIL.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run; expect PASS.**
- [ ] **Step 5: Commit** `F-38: scenario status with skips, the skip request, the editor keeps skip`.

### Task 7: Delete, rename, duplicate with undo (about 4 hours)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionScenarioFiles.java`
- Modify: `SessionUndo.java` (slot `scenarios`: `static final String FILES_SLOT = "scenarios"`; a slot name that no `scenarioSlot(key)` can give: check that `scenarioSlot` escapes so that `scenarios` cannot clash, else name it `~scenarios`), `UiApi.java` (routes), `SessionData.java` (session detail: the undo state of the slot)
- Test: create `SessionScenarioFilesTest.java`; `UiApiTest.java`

**Interfaces:**
- Consumes: `SessionData.keyedFiles`, `RecordSession.NAME`, `ScenarioFiles.goldenPath`, `ScenarioFiles.lintPath`, the record log name of `Main` (`<name>.record.log`), `SessionUndo`.
- Produces (all refusals as spec 9.1):
  - `SessionScenarioFiles.delete(SessionFile s, String key) -> Result`
  - `SessionScenarioFiles.rename(SessionFile s, String key, String name) -> Result`
  - `SessionScenarioFiles.duplicate(SessionFile s, String key, String name) -> Result`
  - `SessionScenarioFiles.undo(SessionFile s) -> String` (the key that exists again, or null after the undo of a duplicate)
  - `Result { String key; List<String> files; boolean suiteChanged; }`
  - Routes: `DELETE .../scenarios/{key}` (200), `POST .../scenarios/{key}/rename` (200), `POST .../scenarios/{key}/duplicate` (201), `POST /api/v1/sessions/{id}/scenario-files/undo` (200 `{"key": ...}`); the session detail gets `scenarioFilesUndo`: `{"what": "delete|rename|duplicate", "key": "<key>", "at": <ms>}` or absent.

- [ ] **Step 1: Write the failing tests** in `SessionScenarioFilesTest` (temp session with a folder entry and a file entry):
  - `deleteRemovesAllFilesAndTheSuiteEntry`: scenario, golden, lint and record log gone; file entry gone; `suiteChanged` true; a folder scenario gives `suiteChanged` false.
  - `renameMovesAllFilesAndSetsTheName`: the `name` field becomes the new key when it was the old key; another text stays.
  - `renameKeepsTheWrittenFormOfAFileEntry`: entry `./scenarios/a.json` becomes `./scenarios/b.json`.
  - `renameToACaseVariantIsRefused` and `renameToAnExistingKeyIsRefused`: 409 `field` `name`, no file changed.
  - `aWrongNameGives400`: `a b`.
  - `duplicateCopiesTheGoldenAndAddsTheEntryAfterTheSource`.
  - `theResetScenarioCannotBeDeletedOrRenamed`; `duplicateOfTheResetScenarioIsAllowed`.
  - `theLastEntryCannotBeDeleted`.
  - `refusedDuringARunAndDuringARecording`.
  - `undoOfEachOperationPutsBackTheBytes`: for delete, rename and duplicate, the bytes of each file and of `suite.json` equal those before.
  - `undoAfterAnEditIsRefused`.
  - `deleteAndRenameDropTheUndoSlotOfTheOldKey`.
  - `aFailureInTheMiddlePutsTheFilesBack` (a seam that fails the second move).
  - `UiApiTest`: the four routes with the token and `Origin` rules (one test each for 200/201 and one refusal).
- [ ] **Step 2: Run; expect FAIL.**
- [ ] **Step 3: Implement.** The suite edit changes only the `scenarios` array and writes with the writer of `SessionEdit` (Gson, two spaces). All work under the lock of changes.
- [ ] **Step 4: Run; expect PASS.**
- [ ] **Step 5: Commit** `F-38: delete, rename and duplicate a scenario with undo`.

### Task 8: Pages — statuses, verdict, run list (about 2 hours)

**Files:**
- Modify: `smoker-ui/src/main/frontend/src/types.ts` (status `SKIPPED`, `only`, `skip`, `skipReason`, `skippedSteps`), `components/StatusMark.tsx` (neutral mark `Skipped`), `lib/runView.ts` (verdict text), `pages/Workplace.tsx`, `pages/RunWorkbench.tsx`, `pages/Runs.tsx`, `pages/ScenarioPanels.tsx` (step list mark), `pages/ScenarioStepDetail.tsx` (history mark)
- Test: the `*.test.tsx` of each changed page, `lib/runView.test.ts`

**Interfaces:**
- Consumes: the JSON of Tasks 1, 5, 6.
- Produces: verdict texts `Passed, 2 skipped` and `1 failed, 2 skipped` (the skip count last, the old order kept); run list text `only orders` / `only orders, invoices` after the origin; `Skipped` not in `Needs action`.

- [ ] **Step 1: Write the failing tests**: `runView.test.ts` `verdictCountsSkips`; `Workplace.test.tsx` `aSkippedScenarioIsNotInNeedsAction`; `Runs.test.tsx` `anOnlyRunShowsItsNames`; `ScenarioPanels.test.tsx` `aSkippedStepHasTheMark`.
- [ ] **Step 2: Run** `npx vitest run <files>`; expect FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: `npm run build`; expect PASS.**
- [ ] **Step 5: Commit** `F-38: pages show skips and only runs`.

### Task 9: Pages — scenario actions, editor fields, record page (about 3 hours)

**Files:**
- Modify: `src/api.ts` (`startRun(id, build?, only?)`, `skipScenario(id, key, skip, reason?)`, `deleteScenario(id, key)`, `renameScenario(id, key, name)`, `duplicateScenario(id, key, name)`, `undoScenarioFiles(id)`), `pages/ScenarioPanels.tsx` (buttons `Run this scenario`, `Skip this scenario` / `Do not skip`, menu `More` with `Rename…`, `Duplicate…`, `Delete…`), `pages/ScenarioWorkbench.tsx` (undo line after delete on the list), `pages/ScenarioEditPanels.tsx` (check box `Skip this scenario` and `Reason` in `Settings and file`), `components/StepForm.tsx` (check box `Skip this step` and `Reason`), `pages/Record.tsx` (`Run this scenario` in the state `ended` with a saved scenario)
- Test: the `*.test.tsx` of each changed file

**Interfaces:**
- Consumes: Tasks 5, 6, 7.
- Produces: the texts of spec 7.6, 8.3 and 9.5 exactly: `Run this scenario`, `Skip this scenario`, `Do not skip`, `Rename…`, `Duplicate…`, `Delete…`, the question `Delete "<name>"? Its golden and lint files go too. You can take it back.`, the undo line `Deleted "<name>".` with `Take back`, the default duplicate name `<name>-copy`. One primary button for each screen (`DESIGN.md`): `Run this scenario` is secondary. Disabled buttons show the reason of the server, as the session `Run` does.

- [ ] **Step 1: Write the failing tests**: `ScenarioPanels.test.tsx` `runThisScenarioSendsOnly`, `skipAsksForAReasonAndSendsIt`, `doNotSkipShowsWhenSkipped`, `deleteAsksAndGoesToTheListWithAnUndoLine`, `renameGoesToTheNewKey`, `duplicateProposesACopyName`, `actionsAreDisabledDuringARun`; `StepForm.test.tsx` `skipThisStepSetsSkip`; `ScenarioEditPanels.test.tsx` `skipThisScenarioSetsTheRootFields`; `Record.test.tsx` `endedRecordingOffersRunThisScenario`.
- [ ] **Step 2: Run; expect FAIL.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: `npm run build`; expect PASS.**
- [ ] **Step 5: Commit** `F-38: scenario page actions, skip fields and the record page button`.

### Task 10: Integration test, documents, Windows check (about 3 hours)

**Files:**
- Modify: `smoker-it/src/test/java/smoker/it/SelfTestIT.java` (new test `scenarioManagementSkipsRunsOneAndUndoes`, spec section 11, steps 1 to 4), `README.md`, `docs/architecture.md`, `docs/development-plan.md` (F-38, R-88 to R-92, task list), `CLAUDE.md` (read-first entry, IT description, state of F-38), demo scenarios only if the IT needs a new one
- Create: `docs/f-38-windows-check.md`

- [ ] **Step 1: Write the IT** as spec section 11. Compare bytes for each undo.
- [ ] **Step 2: Run it alone** — `mvn -B verify -pl smoker-it -am -Dit.test=SelfTestIT#scenarioManagementSkipsRunsOneAndUndoes`; expect PASS (the product is complete after Task 9; a FAIL is a defect to fix in the owning task's code).
- [ ] **Step 3: Write the documents** (spec section 15); mark each untested fact "not tested".
- [ ] **Step 4: Run** `mvn -B verify` and then `mvn -B verify -Plocale-tr`; expect both to pass; write the counts into `CLAUDE.md`.
- [ ] **Step 5: Commit** `F-38: integration test and documents`; push; open the pull request (list the documents); watch the Windows CI.

## Self-review notes

- Spec coverage: 7.1 Task 1; 7.2 Task 3 (reset rule also Task 6); 7.3 Task 2; 7.4 Tasks 1 to 3; 7.5 Task 4 (approve: Task 6, `hasUsable` and `approveKeepsTheGoldenOfASkippedStep`); 7.6 Tasks 8, 9; 8 Task 5 (status rule Task 6, pages Tasks 8, 9); 9 Task 7 (pages Task 9); 11 Task 10; 12 and 15 Task 10.
- Total: about 22 hours of work.
