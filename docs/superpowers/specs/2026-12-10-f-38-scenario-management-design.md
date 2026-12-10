# F-38: scenario management — skip, run one, delete, rename, duplicate (design)

Status: approved by the owner (2026-12-10).
Finding: F-38 (found by the owner on 2026-12-09, part B of the report that also gave F-37).
Requirements: R-88 to R-92 (new; section 3).

## 1. Intent

While the owner tried the tool, two needs came up.

- **A known failure, until someone fixes it.** A scenario or a step fails for a known reason. The owner wants to keep it in the session but not run it, and see that it is skipped.
- **Trying out a new recording.** The owner recorded a new scenario and had to run all the old scenarios with it. The owner wants to run one scenario only.

There is also no way to delete, rename or duplicate a whole scenario from the web UI. (The editing of steps exists and is enough, from the owner on 2026-12-09.)

## 2. Owner decisions (2026-12-09 and 2026-12-10)

| # | Decision |
|---|---|
| D-1 | Skip of a scenario and of a step. The mark is in the scenario file: `"skip": true`. So a run from the command line or a pipeline skips it too. |
| D-2 | Delete, rename and duplicate of a whole scenario, from the web UI, with undo. |
| D-3 | Delete and rename also change the suite file when the suite names the scenario file. |
| D-4 | A skip is never silent: a run shows it with a count, and the reports show it. (Proposal of Claude Code, accepted on 2026-12-10.) |
| D-5 | A run of one scenario: `Run` on the scenario page and `run --session --only <name>`. It changes no file. (Proposal, accepted on 2026-12-10.) |
| D-6 | A run of one scenario goes into the run history like each other run, marked `only <name>`. |
| D-7 | Approach A: after a rename the history of the scenario starts again. Old runs stay under the old name. |

## 3. Requirements

- **R-88 Skip a scenario.** A scenario file with `"skip": true` at the root does not run. Its result is `SKIPPED`. A skip does not change the exit code of a run.
- **R-89 Skip a step.** A step with `"skip": true` does not run, and gets no snapshot and no compare. The other steps of the scenario run. The result of the step is `SKIPPED`.
- **R-90 Show a skip.** The console line, `job-result.json`, `junit.xml`, `report.html`, the merged report and the pages show each skip. A run with skips is never shown as a plain `Passed`: it says `Passed, 2 skipped`.
- **R-91 Run one scenario.** `run --session <folder> --only <name>` runs the named scenario of the suite and no other. The web UI has the same as `Run` on the scenario page. The run is a normal run of the session (history, reports, `keepRuns`) and records `only`.
- **R-92 Delete, rename, duplicate.** The web UI deletes, renames and duplicates a scenario with all its files. The suite file changes when it names the scenario file. Each change can be taken back (undo) as one unit.

## 4. Goals, non-goals, anti-goals

Goals:
- A skip that is easy to set and to take away, from the scenario page and from the editor.
- A quick loop for a new recording: record, `Run` this one, approve, `Run` this one.
- Delete, rename and duplicate that never lose a file without a way back.

Non-goals:
- The history does not follow a rename (D-7).
- No operation on several scenarios at once (bulk skip, bulk delete).
- No skip in the suite file or in `session.json`. The skip is in the scenario file only (D-1).
- No recycle-bin folder in the session. The undo store is the way back.
- No skip for a time ("skip until …") and no skip for one machine only.
- No delete, rename or duplicate from the command line. A user can move files by hand; the commands keep working.

Anti-goals (it fails even when it works):
- A skip that a pipeline does not show. A forgotten skip must stay visible in each run.
- A delete or rename that leaves a golden, lint or record-log file of the old name behind, or that loses one.
- A change of a scenario file while a run or a recording of the session is in progress.
- A run of one scenario that changes the files of the session.

## 5. Constraints (from the project)

- Java 8 source level; no new dependency; the agent jar has no new runtime dependency.
- The server writes session files only on a request of the user (`POST`, `PUT`, `DELETE`), never while a run or a recording of the session is in progress (`SessionWrite.noRun`, `noRecording`), and copies the old bytes to `<home>/undo/` first (`SessionUndo`).
- Each API request needs the start token; each `POST`, `PUT` and `DELETE` needs the own `Origin`.
- The browser names a scenario by its key of the list of the server (`SessionData.keyedFiles`), never by a path.
- An old tool reads a new file: `ScenarioFiles` ignores unknown fields. So an old tool runs a skipped scenario and a skipped step. This is accepted (section 12).
- Documents in Simplified Technical English. `README.md` and the demo scenarios change in the same commit as the file format.

## 6. Approaches (chosen: A)

| | A. History starts again after a rename (chosen) | B. History follows a rename |
|---|---|---|
| Rename | Moves the files, edits the suite entry when named. | The same, plus a list of renames in the session. |
| History | Old runs stay under the old name; the step history of the new name starts empty. `keepRuns` (20) soon removes the old runs. | Each reader of the history (step history, scenario status, merged report, `RunHistory`) applies the list. |
| Risk | A user can look for an old result under the new name. README says it. | A name used again later (`a` to `b`, then a new `a`) mixes two histories. |
| Size | About 2 to 3 days. | About 1 day more. |

The owner chose A (D-7). A third approach, the skip in `session.json`, was dropped: it works against D-1 (the file goes with the scenario into Git and into each pipeline).

## 7. Skip (R-88, R-89, R-90)

### 7.1 File format

A scenario root and a step can have two new fields:

| field | type | where | meaning |
|---|---|---|---|
| `skip` | boolean | root, step | `true`: do not run. `false` or absent: run. |
| `skipReason` | string | root, step | Optional. A short text that the reports and the pages show next to the skip. |

```json
{ "schemaVersion": 2, "name": "orders", "skip": true, "skipReason": "fails until ticket 123 is fixed", "steps": [ ... ] }
{ "id": "s004", "name": "print", "skip": true, "action": { "type": "CLICK", "locator": { "name": "orders.print" } } }
```

- `skipReason` is the call of Claude Code: the owner's reason ("a known failure until someone fixes it") needs a place for the reason, and a text field costs little. It is optional; `"skip": true` alone is enough (D-1).
- `ScenarioCheck` (editor save) and the reader refuse a `skip` that is not a boolean and a `skipReason` that is not a string, with the field name.
- `skipReason` without `skip: true` is allowed and has no effect (an editor can keep the reason while the skip is off).

### 7.2 Run of a skipped scenario

- The suite runner leaves a scenario with root `skip: true` out of the launch plan (`SuitePlan`). It starts no application for it. When all scenarios are skipped, the run starts no application, runs the `before` and `after` commands, and gives exit code 0.
- Its result is `SKIPPED` with the reason, and no step results. The run folder `runs/<id>/<key>/` has `run-result.json` with status `SKIPPED` (so the history and the pages read it as for each other status).
- The `resetScenario` of the suite cannot be skipped: the suite reader refuses it with `suite: the reset scenario <name> is skipped`, exit code 2. The server also refuses to set the skip on it (409 `the reset scenario cannot be skipped`, in the skip request and in the editor save), so one click cannot block each later run of the session. (Call of Claude Code: a reset that does not run gives wrong results later.)
- Where the skip applies: the root skip applies to `run --session` and `run --suite`. `run --scenario <file>` names one file, so it runs it, as `--only` does. The step skip applies in each path (the agent reads it). (Call of Claude Code.)
- `--only <name>` runs the named scenario also when it is skipped (section 8.1). The step skips of that scenario still apply.

### 7.3 Run of a skipped step

- The agent (`Player`) does not run a step with `skip: true`. It takes no snapshot and compares nothing. The step result is `SKIPPED` with the reason and duration 0.
- The steps after it run. A later step that needs the skipped step can fail; this is the risk of the user (README).
- A skipped `WAIT_FOR`: the step before it still takes no snapshot and is not compared, as when the `WAIT_FOR` runs. So a skip never gives `NO_GOLDEN`, and an approve never writes a golden for that step. The cost: while the skip is on, that step is not checked. (Call of Claude Code.)
- The `startup` entry and the log check are not changed. A scenario without a root skip where every step is skipped still starts the application: its status comes from the `startup` entry and the log check (`FAIL` or `ERROR` when one of them fails), else `SKIPPED`. (Call of Claude Code.)

### 7.4 Status and exit code

- `RunResult.Status` gets `SKIPPED`. Its severity is the lowest: below `PASS`.
- A scenario status comes from the steps that ran. A scenario with skipped steps and passed steps is `PASS`, with a count of skipped steps. A scenario where no step ran (all skipped) is `SKIPPED`.
- The exit code of a run does not change for a skip. A run with only passed and skipped results gives exit code 0.

### 7.5 Reports and output

- Console: `[smoker] scenario 'orders' SKIPPED (fails until ticket 123 is fixed)` and, for a step, `s004 SKIPPED`.
- `job-result.json`: the scenario status `SKIPPED`; a count `skippedSteps` for a scenario with skipped steps; a run total `skipped` (scenarios).
- `junit.xml`: a skipped step is a `testcase` with `<skipped message="<reason>"/>`; a skipped scenario is one `testcase` named `scenario` with `<skipped/>`; the `testsuite` gets `skipped="<n>"`. GitLab shows them as skipped.
- `report.html`: a row with the status `Skipped` and the reason; the head says `Passed, 2 skipped` when there are skips. The head and the verdict of the run page have one rule: `<n> failed`, else `<n> no golden`, else `Passed`, then the skipped scenarios plus the skipped steps of the other scenarios (final review I-5, S-2).
- Merged report (`report --merge`) and `RunHistory`: the letter `S` for a skipped step.
- `approve`: a skipped step has no actual snapshot, so `approve` keeps its golden as it is and does not count it. An approve of a run where every step was skipped changes nothing.

### 7.6 Pages

- The scenario workbench (view mode) shows `Skipped` and the reason under the title of a skipped scenario, and a mark `skipped` on each skipped step in the step list.
- The workplace (`Scenarios` panel) and the run workbench show `Skipped` as a status, in a neutral tint (not a failure color). A skip is not an item of `Needs action`.
- The verdict of a run: `Passed, 2 skipped`; `1 failed, 2 skipped`. The order of the verdicts stays (section 23 of the WP-16 design); the skip count is added at the end.
- Set and take away a skip:
  - On the scenario page (view mode): a button `Skip this scenario`, with an optional reason field in its question; when the scenario is skipped, the button is `Do not skip`. The button sends a new small request, `PUT /api/v1/sessions/{id}/scenarios/{key}/skip` with `{"skip": true, "reason": "<text>"}` (reason optional). The server reads the file under the lock of changes, changes only the root fields `skip` and `skipReason`, keeps all other bytes of meaning, checks the rules (`ScenarioCheck`, the reset rule), copies the old bytes to the undo slot of the scenario, and writes. It gives 409 during a run or a recording. No `version` is needed, because the request changes only these two fields. (Call of Claude Code.)
  - In the editor: a check box `Skip this scenario` and a field `Reason` in `Settings and file`; a check box `Skip this step` and a field `Reason` in the step form.
- The step history of a step shows a skip mark for a run where the step was skipped.

## 8. Run one scenario (R-91)

### 8.1 Command line

`run --session <folder> --agent <jar> --only <name>[,<name> ...] [the other options]`

- `<name>` is the key of the scenario (the file name without `.json`, as in the list of the server). The option is one option with a comma list (`--only orders,invoices`), because the option parser keeps one value for each option; the scenarios run in the order of the suite.
- A name that is not in the suite gives exit code 2 and `run: no scenario <name> in the suite`, before the machine lock.
- `--only` runs a skipped scenario (the user asked for it by name). Step skips still apply.
- The `before`, `reset` and `after` commands and the `resetScenario` run as in a full run.
- With `--running` (WP-15) it works the same in the running application.
- `--only` is for `run --session` only. `run --suite` and `run --scenario` do not get it.

### 8.2 Results and history

- `job-result.json` and `job-progress.json` get the field `only` (the list of names). A full run has no field `only`.
- The run is a normal run: it is in `Runs`, counts for `keepRuns`, and its step results go into the step history (D-6).
- The status of a scenario in the session (the scenario list, the workplace) is the status of the last run that has a result for that scenario, not of the last run of the session. A `SKIPPED` result counts here, so a skipped scenario shows `Skipped` (D-4). A `SKIPPED` result does not count for the approve check (`SessionApprove.stale`, `a newer run of this scenario exists`): it has no snapshot, so a full run that skipped the scenario does not block the approve of an earlier run. (Call of Claude Code.) (Today it is the last run; with `--only` the other scenarios are not in that run. Builder: `SessionData.scenarios` and the workplace read the newest run that has the scenario.)
- The run list and `Run details` show `only orders` (or `only orders, invoices`) next to the origin.

### 8.3 Web UI

- `POST /api/v1/sessions/{id}/runs` takes the body field `only`: an array of keys. A key that is not in the list of the server gives 400 with `field` `only`.
- The scenario page has `Run this scenario` (a secondary button; the session `Run` stays the primary). The same refusals as `Run` (a run or a recording in progress, a busy machine, no agent jar) and the same reasons.
- The record page shows `Run this scenario` after the recording ended (the state `ended`, with a saved scenario), so the try-out loop is: `Save`, `End recording`, `Run this scenario`. During a recording a run is refused, as today. (Call of Claude Code, from the owner's case: an end-and-run button or a run in the application of the recording would touch the rules of `machine.lock` and `UiRecord`.)

## 9. Delete, rename, duplicate (R-92)

### 9.1 Requests

All below `/api/v1/sessions/{id}/scenarios/{key}`, with the token and the own `Origin`:

| Method and path | Body | Answer |
|---|---|---|
| `DELETE` | none | 200 `{"deleted": "<key>", "files": [...], "suiteChanged": true}` |
| `POST .../rename` | `{"name": "<new name>"}` | 200 `{"key": "<new key>", "files": [...], "suiteChanged": false}` |
| `POST .../duplicate` | `{"name": "<new name>"}` | 201 `{"key": "<new key>", "files": [...], "suiteChanged": false}` |

Refusals (409 `{"error": "..."}` unless named): a run of the session is in progress; a recording of the session is in progress; the key is not in the list (404); the new name is not valid (400, `field` `name`, the rules of `newScenario` of a recording); a scenario with the new key exists, also when only the case differs (409, `field` `name`); the scenario is the `resetScenario` of the suite (409 `the reset scenario cannot be deleted or renamed`; duplicate is allowed); a delete that leaves the suite with no entry (409 `the suite needs one scenario`).

### 9.2 Files

- The files of a scenario are: the scenario file, `<name>.golden.json`, `<name>.lint.json` and `<name>.record.log`, each when it exists, in the folder of the scenario file.
- Delete removes them. Rename moves them to the new name in the same folder. Duplicate copies them to the new name in the same folder, with the `name` field inside the scenario file set to the new name; the golden file is copied, so the copy passes at once.
- The `name` field inside the file: rename sets it to the new name when it was equal to the old key; another text stays. (Call of Claude Code: a hand-written display name stays.)
- A failure in the middle puts back each file that the operation changed (as `UiRecord.save` does), and the answer is 500 with the reason.

### 9.3 Suite file

- When a scenario comes from a folder entry of the suite (the default `"scenarios"`), the suite does not change.
- When the suite names the scenario file (a file entry):
  - delete removes that entry;
  - rename replaces the entry with the new file, in the same written form (relative path, same folder);
  - duplicate adds an entry with the new file directly after the source entry.
- The server changes only the `scenarios` array. It writes the suite with the same writer as `SessionEdit` (Gson, two spaces); the other fields keep their values. (Builder: the formatting of the suite can change at the first write; README says it.)
- A scenario that the suite names by file and that is also in a folder entry is counted once (the first key wins, as today); the server changes the file entry.

### 9.4 Undo

- One undo slot for each session for these operations: `scenarios` (in `<home>/undo/<session>/scenarios/`). It holds the old bytes of each file that the last delete, rename or duplicate changed, also `suite.json` when it changed, and marks each file that was absent. A new operation replaces the slot.
- Undo puts back each file, deletes each file that was absent before, and refuses when a file changed after the operation (the hash rule of `SessionUndo`). The answer of an undo names the key that exists again.
- The page shows the undo line after the operation: on the Scenarios list after a delete (`Deleted "orders". Take back`), on the page of the new key after a rename or a duplicate.
- A delete or rename also deletes the undo slot of the old key (its address is gone; `DELETE` of a session does the same today). The undo of a delete does not restore that old slot.
- A delete of a scenario keeps its run folders. The runs of a deleted scenario stay in `Runs` until `keepRuns` removes them.

### 9.5 Pages

- The scenario page (view mode) gets a menu `More` with `Rename…`, `Duplicate…` and `Delete…`.
- `Rename…` and `Duplicate…` ask for the name in a small form (default for a duplicate: `<name>-copy`). `Delete…` asks: `Delete "orders"? Its golden and lint files go too. You can take it back.`
- After a delete the page goes to the Scenarios list; after a rename or a duplicate, to the page of the new key.
- The buttons are disabled with the reason while a run or a recording of the session is in progress.

## 10. What changes where (for the builder)

| Part | Change |
|---|---|
| `smoker-core` | `Scenario.skip`, `Scenario.skipReason`, `Step.skip`, `Step.skipReason`; `RunResult.Status.SKIPPED`; the reader and `ScenarioCheck` rules; `JobResult` fields `only`, `skipped`, `skippedSteps`; `JUnitXmlWriter`, `HtmlReportWriter`, `MatrixReportWriter`, `RunHistory` for `SKIPPED`. |
| `smoker-agent` | `Player`: no run, no snapshot, result `SKIPPED` for a skipped step; the `WAIT_FOR` follower rule (7.3). |
| `smoker-cli` (also) | the skip request (`PUT .../skip`); `SessionApprove.stale` ignores `SKIPPED` results; `run --suite` uses the root skip (7.2). |
| `smoker-cli` | `SuiteRunner` and `SuitePlan`: skipped scenarios out of the plan, their `SKIPPED` results; the reset-scenario rule; `Main`: `--only`; `SessionData`: the status of a scenario from the newest run that has it; `UiRuns`: `only` in the body; new `SessionScenarioFiles` (delete, rename, duplicate, suite edit) with `SessionUndo`; `UiApi` routes. |
| `smoker-ui` | scenario page buttons (`Run this scenario`, `Skip this scenario`, `More`), editor check boxes and reason fields, skip marks and the verdict text, the run list `only`, the undo lines, the record page button. |
| demo / IT | a demo session scenario with a skipped step for the IT (section 11). |

## 11. Tests

- Unit tests for each part of section 10, each with a test that fails on the old code where the behavior is new.
- `SelfTestIT`, a new test `scenarioManagementSkipsRunsOneAndUndoes` (session from the demo, three scenarios):
  1. A scenario with `"skip": true` and one with a skipped step: run gives exit code 0; `job-result.json` has `SKIPPED` for the first and `skippedSteps` 1 for the second; `junit.xml` has `<skipped`; `report.html` has `skipped`.
  2. `run --session --only <second>` runs only it: one scenario folder in the run, `only` in `job-result.json`; the scenario list keeps the status of the first scenario from the run before.
  3. Through the API: duplicate gives a new key whose run passes; rename moves all files and changes a file entry of the suite; delete removes the files and the entry; each undo puts the bytes back (compare the bytes of each file and of `suite.json`).
  4. A delete during a run gives 409.
- Vitest for the pages and the forms.
- A Windows check procedure `docs/f-38-windows-check.md` for the owner (the demo or `p2.product`), written with the build.

## 12. Known limits (README)

- An old tool (before F-38) runs a skipped scenario and a skipped step: it ignores the field.
- After a rename, the history of the scenario starts again; old runs stay under the old name until `keepRuns` removes them.
- A later step can fail when it needs a skipped step.
- The first write of the suite by the server can change its formatting.
- The undo keeps only the last delete, rename or duplicate of a session.

## 13. Calls of Claude Code after the builder check (2026-12-10)

The builder check found seven open points. Claude Code settled each one; the owner can change them:

1. `Run this scenario` on the record page shows after the end of the recording (8.3).
2. A skipped `WAIT_FOR`: the step before it takes no snapshot (7.3).
3. A `SKIPPED` result counts for the status of the scenario, not for the approve check (8.2).
4. The root skip applies to `run --session` and `run --suite`; `run --scenario` runs the named file (7.2).
5. All steps skipped, no root skip: the status comes from `startup` and the log, else `SKIPPED` (7.3).
6. The server refuses a skip on the `resetScenario` at write time too (7.2).
7. The skip button uses a new small request `PUT .../skip`, not the editor save (7.6).

## 14. Left to the builder

- The exact texts of the buttons and questions beyond those in this document, within `DESIGN.md` (one primary button for each screen).
- Where the skip reason shows in narrow layouts.
- The order of the commits and the tasks of the plan.

## 15. Documents to change with the build

`README.md` (scenario file fields, statuses, `run --session --only`, the new requests, the pages, the known limits), `docs/architecture.md` (class map), `docs/development-plan.md` (F-38, R-88 to R-92, the task list), `CLAUDE.md` (read-first entry and state), the demo scenarios when the format changes, `docs/f-38-windows-check.md`.
