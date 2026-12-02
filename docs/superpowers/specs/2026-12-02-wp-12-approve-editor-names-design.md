# WP-12 Web UI, part 3: approve, scenario editor, baseline — design

Date: 2026-12-02. Requirements: new, R-59 to R-62 (section 2).
Source: `docs/development-plan.md` (WP-12) and the conversation with the owner of 2026-12-01 and 2026-12-02.
Base designs: `docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md` (WP-10) and
`docs/superpowers/specs/2026-11-30-wp-11-run-from-ui-design.md` (WP-11). This document changes only what it names.

Facts in this document come from the code on `master` daf87c5, read on 2026-12-02.
Nothing in this document is built or tested. Section 17 lists what is not confirmed.
A reviewer read the document against the code on 2026-12-02; its findings are in the text.

## 1. Intent

The owner controls the tool from the web UI and uses the CLI only for pipelines (WP-10 design, section 1).
After WP-11, the UI starts a run, but it cannot complete the work on a result. A run ends with `No golden` or
`Failed`, and the user must go to a terminal for `approve`. To change a scenario, the user edits a JSON file.
To accept the present lint results, the user runs `lint --write-baseline`.

WP-12 moves these three tasks into the UI:

1. Approve the state of a run as the golden, for one step or for one scenario.
2. Change a scenario and add steps to it, without the JSON file.
3. Write the lint baseline.

WP-12 is the first part in which the UI writes scenario files, golden files and the baseline file. A team keeps
these files in Git. The session of `p2.product` is in a folder that Git ignores (`local/`, session note of
2026-11-30). Thus the UI cannot rely on Git to take a change back, and WP-12 adds its own undo.

## 2. Goals, non-goals, anti-goals

Goals:

- **R-59 Approve.** The UI approves the state of a run as the golden: one step, or all steps of one scenario that
  need it. Before the approve, the page shows what the golden will be.
- **R-60 Scenario editor.** The UI changes a scenario: the name, the group and the action of a step, the order of the
  steps, the removal of a step, a new step. The user selects the component of a step from the components that a
  snapshot shows. The editor also changes the description, the time limits and the ignore rules.
- **R-61 Baseline.** The UI writes the lint baseline. The result is the file that `lint --session --write-baseline`
  writes.
- **R-62 Undo.** The UI takes back its last change of a scenario (an approve or a save of the editor) and its last
  write of the baseline.

Non-goals (not in WP-12):

- A new scenario, a copy, a rename or a delete of a scenario file. A scenario starts in the recorder. Record from the
  UI is WP-13.
- A change of `name`, `compare`, `maxRows`, `autoNames` and `windowKeys` of a scenario. A change of these makes each
  golden wrong. They stay in the file.
- A change of the suite file beyond the form of WP-10.
- An approve for a full run with one click.
- An approve of a run that is not the newest run of the scenario.
- A run of one scenario. `Run` starts the whole session (WP-11). See decision 14 in section 14.
- A new step on a component that has no name (real or automatic). The user can type a name. The fallback locator
  (`windowTitle`, `className`, `text`, `index`) needs the index rule of the agent, which the server does not have.
- The accept of one lint result. The baseline holds all present results, as the CLI writes it.
- A text editor for the JSON file.
- More than one level of undo, and a redo.
- A change to the agent. A change in the behavior or the output of `approve`, `lint` and `run`.

Anti-goals (a result that has one of these is a failure):

- A second source of truth beside the files. The page knows that a step is approved because the golden file equals
  the state of the run, not because the server remembers a click.
- A half-written scenario on the disk. Nothing is written before `Save`.
- A write that the user did not ask for, and a write while a run of the session is in progress.
- A lost change of another tool: the editor must not overwrite a file that the recorder or a text editor changed
  after the page loaded it.
- A golden that passes by error. After an edit, a step that the edit made wrong must give `No golden` or `Failed` in
  the next run, never `Passed` without a comparison.
- A lost field. A field of the scenario file that the editor does not know must stay in the file.
- A real password in a new place (F-19).
- A new runtime dependency in the CLI jar, or a new npm package.

## 3. Constraints

- Java 8 source level. All case conversion uses `Locale.ROOT`. No new dependency (the corporate build is behind Nexus).
- The agent does not change. Decision 3 of `docs/architecture.md` ("no socket protocol") stays true.
- `smoker-cli` cannot use the classes of `smoker-agent`. The server has `smoker-core`: `ScenarioFiles`, `GoldenCodec`,
  `SnapshotDiff`, `Json`.
- The protection rules 1 to 6 of the server stay (local address, `Host`, `Origin`, token). Each new request that
  writes uses `POST` or `PUT` and the lock `changes` of `UiApi` (`UiApi.java:62`).
- A request body has at most 1 MB (`UiServer.MAX_BODY`).
- The UI shows no password (F-19). It shows what the files hold.
- Smoke runs happen on Windows. The tool itself builds and tests on macOS, Linux and Windows.
- Documentation in Simplified Technical English.
- The pages obey the density rule and the quality rules of the WP-10 design, section 8.

## 4. Approaches

The owner selected the content in the conversation: an editor that also adds steps, with the component from a
snapshot (way 1 of three), and the write of the baseline from the UI. The owner gave the technical choices to the
designer.

**The component of a new step:**

1. Select it from the components of a snapshot. **Selected by the owner.** `ScenarioFiles.readGolden` gives the full
   component tree after each step, so no new file format is necessary. Cost: a component that is in no snapshot
   cannot be selected; the user types its name.
2. Type the name. Small, but the user must know each name.
3. A text box with the JSON and a check. It covers each case, but it is the JSON file in a browser.

**How the server does the work:**

1. In the server, and the whole scenario at `Save`. **Selected by the designer.** The approve code moves from
   `Main.approve` into a class that the CLI and the server call. The same for the baseline. The editor page holds the
   changed scenario and sends it at `Save`. The server compares it with the file, applies the golden rule and writes.
   Cost: the golden rule works from two versions of a file, not from a list of clicks (section 7.4).
2. Child processes: the server starts `approve` and `lint --write-baseline` as it starts `run`. No code moves. But the
   server must read results from console text, each click starts a JVM, and the editor has no command to start.
3. One request for each edit, no `Save`. The golden rule is simple. But a half-done edit is on the disk, a run can
   start on it, and `Cancel` cannot exist.

**The undo:**

1. The server keeps the version before each write, outside the session folder. **Selected by the designer.**
2. Git only. Not possible: the session of the owner is in no repository.
3. Copies beside the files (`*.bak`). They show in `git status`, and a folder of scenarios gets files that are not
   scenarios.

## 5. Shared rules for each write

These rules apply to approve, to the save of the editor, to the baseline and to the undo.

1. **Lock.** The request holds the lock `changes` from the first read to the last write.
2. **No run in progress.** If a run of the session is in progress, the server answers 409 with
   `<area>: a run of this session is in progress`. The area is `approve`, `scenario`, `names` or `undo`.
   No rule for a session exists today: `SessionRuns.isRunning` tests one run folder, and `UiRuns.active` tests the
   newest folder of each session. The new rule: a run of the session is in progress when `UiRuns.is` is true for one
   of its run folders (the lock test, and the time between the start of the child and its lock). It also finds a run
   of the command line. `POST .../runs` takes the lock `changes` for its check and its start (today it does not,
   `UiApi.java:154`), so a start from the UI cannot come between the check and the write of another request.
   A run that starts from the command line during a write cannot be prevented. The risk is the time of one write.
3. **Target.** The server writes only these files: a scenario file that `SessionData.keyedFiles` gives for the key of
   the address, the golden file beside it (`ScenarioFiles.goldenPath`), the baseline file of `session.json`, and the
   undo store (section 9). The key of the address selects an entry of a map. It is never a part of a path.
4. **Form.** The server writes each file with `Json.writeAtomic`, so each file has the one layout of the tool and a
   stop during a write leaves the old file. `ScenarioFiles.writeGolden` is not atomic today (`Json.write`), and `run`
   refuses a suite with a damaged golden. `smoker-core` gets a method that writes the golden file with
   `Json.writeAtomic`. `Approve` (section 6.1) and the editor use it. The recorder does not change.
5. **Copy first.** Before the first write of a request, the server puts the present bytes of each file that it will
   write into the undo store (section 9). If the copy fails, the request fails and no file changes.
6. **Errors.** 400 for a wrong request, 404 for a session, run, scenario or step that does not exist, 409 for a
   refusal that the user can repair (the text says how). The body is `{ "error": "<text>" }`, as today.

## 6. Approve (R-59)

### 6.1 Code

A new class in `smoker-cli` (the name is left to the builder; this document calls it `Approve`) holds the logic of
`Main.approve` (`Main.java:493`). It takes the folder of the scenario in the run, the scenario file and the step
ids. It gives data: the approved steps, the changed steps with the number of changed components, and the warnings.
It refuses with an exception that has the text of today. `Main.approve` calls it and prints the same lines and gives
the same exit codes as today. The present tests of `approve` must pass without a change.

The server needs one more input: a filter for the steps that need an approve (section 6.3).

### 6.2 Request

`POST /api/v1/sessions/{id}/runs/{runId}/scenarios/{key}/approve`

Body: `{ "steps": ["s003"] }` for these steps, or `{}` for each step of the scenario that needs an approve.

Answer 200: `{ "approved": ["s003"], "changed": [ { "step": "s003", "components": 2 } ], "warnings": ["..."] }`.

### 6.3 Which step needs an approve

A step needs an approve when all of these are true:

- It is a step of the scenario file now. The entries `startup` and `reset` of the result are not.
- Its result has a snapshot (`actual`).
- Its result has no `WAIT_FOR` difference line. After a timeout, the snapshot is the state before the answer
  (README, "Wait for a condition"), and that state must not become the golden.
- The step has no golden in the file now, or the golden does not equal the snapshot (`SnapshotDiff.diff` with the
  ignore rules of the scenario gives one or more lines).

The rule reads the files, not the status. A step without a golden does not always have the status `NO_GOLDEN`: a log
hit changes it to `FAIL` (`Player.java:644-646`). Such a step needs an approve, and the log hit stays.

A step whose golden equals its snapshot does not need an approve: a `Passed` step, and a step that failed only on a
log hit. So `{}` writes fewer steps than `approve` without `--steps` in the CLI, which writes each step that has a
snapshot. This keeps the change of the golden file small.

A step id in `steps` that does not need an approve gives 409 with `approve: step <id> needs no approve`. The page
does not offer such a step.

### 6.4 When the server refuses

In this sequence. Each gives 409 and writes nothing.

1. A run of the session is in progress.
2. The run has no usable result for the scenario: no `job-result.json`, no `dir`, a scenario that did not run, a
   scenario that a stop request ended, or a run folder without `run-result.json`. Text: `approve: this run has no
   result for the scenario`. A stopped entry does not count, as for the last status on the page `Scenarios`
   (`SessionData.java:638-649`). "Usable result" has this meaning in the whole document.
3. The run is not the newest run that has a usable result for this scenario. Text: `approve: a newer run of this
   scenario exists (<run id>)`.
4. The scenario file changed after this run of the scenario started: its time of last change is later than
   `startedAt` of the `run-result.json`. Text: `approve: the scenario changed after this run. Run the session again.`
   `run-result.json` holds no action, so the server cannot compare the steps. The file time is the check.
5. The run used another `compare` mode than the scenario has (the rule and the text of the CLI).

A shared JVM does not refuse. The answer has the warning of the CLI (`the run used a shared JVM; the golden holds the
state after other scenarios`), and the question on the page shows it before the user confirms. The server uses the
folder that `dir` of `job-result.json` names, so for a scenario that passed in a new JVM it reads that result.

### 6.5 What the pages get

- `GET .../runs/{runId}/scenarios/{key}` gets `approve`:
  `{ "state": "open", "steps": ["s003", "s004"], "sharedJvm": true }`, or `"state": "done"` when no step needs an
  approve and one or more steps had differences or `NO_GOLDEN` in this run, or `"state": "none"` when no step ever
  needed one, or `"state": "refused"` with `reason` (a text of section 6.4).
  Each step of the list gets `needsApprove` (true or false).
- `GET .../runs/{runId}/scenarios/{key}/steps/{stepId}` gets `approve` with the same states for this step, and
  `newState`: the lines that the golden of this step will get. For a step that has no golden in the file, these are the
  differences between the snapshot of this step and the snapshot of the nearest earlier step of this run that has
  one, with the ignore rules of the scenario. This is the rule of the tab `Golden changes` (`SessionData.changes`,
  `SessionData.java:730`), on the snapshots of the run. The first step gives the text `first golden: <n> components
  in <m> windows`. For a step that has a golden, `newState` is absent: the tab `Differences` shows the change.
- The state `done` comes from the files: the golden of the step equals the snapshot of the run. An approve in the
  terminal thus gives the same page.
- The full `actual` snapshot stays out of the API, as in WP-10.

### 6.6 What approve does not change

The run folder is a record. Its statuses, its report and `junit.xml` do not change. The last status of the scenario on
the page `Scenarios` stays `Failed` or `No golden` until the next run.

## 7. Scenario editor (R-60)

### 7.1 Data for the page

`GET /api/v1/sessions/{id}/scenarios/{key}/edit` gives:

- `version`: the SHA-256 of the bytes of the scenario file, as hex.
- `scenario`: the JSON tree of the file as it is, with each field, also a field that the tool does not know.
- `golden`: the ids of the steps that have a golden now.
- `canSave`: true, or false with `reason` (a run is in progress; the file or the golden file is not readable).

A scenario file that `ScenarioFiles.readScenario` refuses gives 409 with its text. The editor does not open on a file
that `run` refuses.

### 7.2 Components to select

`GET /api/v1/sessions/{id}/scenarios/{key}/components?before=<stepId>` gives the components that show before the step
`stepId` acts. `?before=` without a value means: after the last step. The page asks when the user opens the form of
a step, not at the load of the page.

Source, in this sequence:

1. The golden of the nearest step before `stepId` that has one.
2. With no such golden: the snapshot (`actual`) of the nearest step before `stepId` in the newest run that has a
   usable result for the scenario.
3. With no such snapshot: the same two sources for `stepId` itself and then for the nearest step after it. The
   answer then has `"position": "after"`. This is the case of the first step: the entry `startup` of a result has
   no snapshot (`Player.java:328-359`), so no file holds the state of the application start. The page says
   `components after s001: no snapshot of the application start exists`.
4. With no such snapshot: an empty list.

The steps are the steps of the file on the disk. A step that the page added and did not save has no id. For it, the
page asks with the id of the nearest saved step after it, or with no value.

Answer: `{ "source": "golden", "step": "s004", "position": "before", "windows": [ ... ], "components": [ ... ] }`.

- A component entry: `name`, `type`, `window`, `text`, and when the snapshot has them `items`, `cells`, `rowCount`,
  `itemCount`. Only a component with a name is in the list. The name is the field `name` of the node
  (`NodeSnapshot.name`); it also holds an automatic name (`@ChatFrame.modelCombo`). The path is not parsed: a name
  can hold `/`, and a second component with the same name has the path `#<name>[1]`.
- A name that more than one component of one window has: an automatic name stays out of the list, because the agent
  does not use it (`Locators.java:63-69`). A real name shows one time with the mark `not unique: the replay takes
  the first one`.
- A window entry: the window part of the path (the key or the title, the form that the recorder writes to
  `windowTitle`, `Recorder.java:786-790`). A window node also has `name`; the server knows a window node from its
  path, which has one part. `CLOSE_WINDOW` uses the window entries.
- `unnamed`: the number of component nodes that are not in the list, so the page can say
  `12 components have no usable name and do not show`.

Limits that the page states: with `compare: named` the snapshot holds only named components. A table holds the first
`maxRows` rows. A window that was not open after that step does not show.

### 7.3 Save

`PUT /api/v1/sessions/{id}/scenarios/{key}`

Body: `{ "version": "<hex>", "scenario": { "description": ..., "startupTimeoutMs": ..., "quietMs": ...,
"stepTimeoutMs": ..., "ignore": { ... }, "steps": [ ... ] }, "dryRun": false }`.

The server does this, under the lock:

1. Refuse when a run of the session is in progress (409).
2. Read the bytes of the file. If their SHA-256 is not `version`: 409 with `scenario: the file changed on the disk.
   Load the page again.`
3. Build the new tree: the tree of the file, with `description`, the three time limits, `ignore` and `steps` from the
   body. Each other field of the file stays. A body with another top-level field gives 400.
4. Give an id to each step without one (section 7.5).
5. Check the new tree (section 7.6). An error gives 400 with
   `{ "error": "<first text>", "fields": [ { "step": "s003", "field": "value", "message": "..." } ] }`.
6. Apply the golden rule (section 7.4): the list of the steps that lose their golden.
7. With `dryRun` true: answer 200 with `{ "saved": false, "goldenRemoved": [...], "ids": {...} }` and write nothing.
8. Copy the scenario file and the golden file to the undo store.
9. Write the golden file when its content changes: the set of its steps or their order. Then write the scenario file.
   Each write is atomic (section 5, rule 4). The golden comes first: a stop between the two writes then leaves a
   step with `No golden`, not a golden of an old action.
10. Answer 200 with `{ "saved": true, "goldenRemoved": [...] }` and the data of section 7.1 for the new file.

A save with no change of the tree writes nothing and answers `saved: false`.

The page uses `dryRun` before the real save. If `goldenRemoved` is not empty, the page asks in place:
`Save? The goldens of s002 and s005 will be removed. The next run gives No golden for them.` So the golden rule is
in the server only, and the page does not copy it.

### 7.4 Golden rule

The rule compares the file on the disk (old) with the new tree. It gives the same result as the rule of the recorder
toolbar for the same change (README, "Recorder toolbar": a move removes the goldens of the two steps that changed
places; a removal keeps the goldens of the later steps). There is one exception, condition 4 below: `Recorder.remove`
keeps the golden of a step that the removal puts directly before a `WAIT_FOR` (`Recorder.java:351-360`). The editor
removes it. A run does not read that golden (`Player.java:505-509`), so the two results give the same run.

Let *common* be the ids that are in the old and in the new version. A step of the new version keeps its golden only
when all of these are true:

1. Its id is in *common*, and the step has a golden now.
2. Its `action` is equal in the two versions (the JSON trees are equal).
3. The set of the *common* ids before it is equal in the two versions.
4. The step directly after it in the new version is not a `WAIT_FOR` step. (The player takes no snapshot for the step
   before a `WAIT_FOR`. The recorder removes that golden too.)

Effects:

| Change | Steps that lose their golden |
|---|---|
| name or group of a step | none |
| description, time limits | none |
| action of a step | this step |
| a new step | none; the new step has none |
| removal of a step | none; the golden of the removed step leaves the file. Exception: a step that is now directly before a `WAIT_FOR` loses its golden |
| two steps change places | the two steps |
| a step moves over 3 steps | the 4 steps |
| a new `WAIT_FOR` after step x | step x |
| ignore rules | none |

A golden that stays can be wrong after an edit, for example the golden of the step after a removed step. This is not
a risk of a wrong `Passed`: the comparison is exact, so the next run gives `Failed` with the differences, and the user
approves. The page says this after each save: `Run the session and approve the changed steps.`

A change of the ignore rules removes no golden. A golden holds the full state; the rules apply at the comparison.

### 7.5 Step ids

A new step gets the id `s` and a number of three or more digits. The number is one more than the highest number of
the ids of the old and the new version that have this form. An id never changes. The ids can be out of order after a
move, as in the recorder. The answer of the save and of the dry run has `ids`: the position of each new step and its
id.

### 7.6 Check

A new class in `smoker-core` checks a scenario tree. No such check exists today: the player finds a wrong action
when it runs the step (`ActionExecutor`, `WaitCondition.java:57`).

For the whole scenario:

- The new tree passes the rules of `ScenarioFiles.readScenario`.
- Each step has an id. No two steps have the same id.
- Each time limit is a whole number above 0.
- Each entry of `ignore.paths` and `ignore.valuePatterns` is a valid Java regex.

For each step that is new or whose `action` changed:

| Action | Must have | Can have |
|---|---|---|
| `CLICK` | `locator` | `count` (1 or 2), `button` (1 or 3), `row`, `column`, `path` |
| `SET_TEXT` | `locator`, `value` | — |
| `SELECT` | `locator`, and `value` or `path` | — |
| `KEY` | `value`: a key name that `KeyEvent` has as `VK_<name>` | `modifiers`, `locator` |
| `WAIT` | `value`: a whole number, 0 or more | — |
| `CLOSE_WINDOW` | `locator` with `windowTitle` (the replay reads only this field, `ActionExecutor.java:281-296`) | — |
| `WAIT_FOR` | `locator`, `attribute` (one of the 8 of the README), `matches` (a valid Java regex) | `timeoutMs` above 0 |
| `SET_CELL` | `locator`, `row`, `column`, `value` | — |

- A `locator` of another action has a `name` that is not empty, or `className`.
- `row` is 0 or more. A `path` has one or more labels.
- A text has no line break where the README format has one line: the name and the group of a step, a name in a
  locator.

A step that the user did not change is not checked with the table. The editor must not refuse a file that `run`
accepts. A field of an action that the table does not name stays as it is.

### 7.7 Password (F-19)

When the selected component of a `SET_TEXT` or a `SET_CELL` step has the type `JPasswordField`, the form shows
`Do not put a real password in a scenario file.` The value field is a normal text field: the file holds the text as
it is, and a hidden field would say that the value is safe. The list of components shows `***` for such a component,
because the snapshot holds `***`.

## 8. Baseline (R-61)

The write of `lint --write-baseline` (`Main.java:650`) moves into a method that the CLI and the server call. The
output and the exit codes of `lint` do not change.

`POST /api/v1/sessions/{id}/names/baseline` with the body `{}`:

1. Refuse when a run of the session is in progress (409, section 5). A run writes `job-result.json` and then deletes
   old run folders while it still holds its lock (`SuiteRunner.java:623`, `Main.java:226-231`), so the newest run
   with a result can be a run in progress.
2. Load the entries with `Lint.loadSession` (`Lint.java:53`), as `lint --session` does. The server does not use
   `SessionData.lintEntries` here: that method turns a read error into an empty list.
3. With no lint file and no run result (the CLI rule `loaded.files == 0`, exit code 2): 409 with
   `names: no lint data. Record a scenario or run the session.` A read error gives 500 and writes nothing.
4. Copy the present baseline file to the undo store, or note that there was none.
5. Write `LintBaseline.of(entries)` to the path `lintBaseline` of `session.json`.
6. Answer 200 with the data of `GET .../names`.

`GET .../names` gets no new count. The numbers of the question come from the present fields of `baseline`
(`newCount`, `notFound`).

## 9. Undo (R-62)

### 9.1 Store

The store is in the home folder of `ui` (`--home`, default `~/.smoker`), beside `sessions.json`:

```
<home>/undo/<session id>/<slot>/
  change.json      what, when, a text for the page, and for each file: path, present before (yes or no), SHA-256 after the change
  0, 1             the bytes of each file before the change
```

A slot is one scenario (a name made from its key, safe for a file name) or `baseline`. A slot holds one change: the
last one. A new change of the same slot replaces it. The store is not in the session folder, so it does not show in
Git and needs no line in `.gitignore`. The CLI does not read or write it.

`what` is `approve`, `edit` or `baseline`. The text is, for example, `approved s003`, `approved 4 steps`,
`saved the scenario` or `wrote the baseline`.

The store holds copies of scenario, golden and baseline files. A golden holds `***` for a password. A scenario holds
what the user wrote. The README says where the copies are.

### 9.2 Requests

- `GET .../scenarios/{key}` and `GET .../names` get `undo`: absent when the slot is empty, else
  `{ "what": "approve", "text": "approved s003", "at": <ms>, "can": true }`, or `can` false with `reason`.
- `POST /api/v1/sessions/{id}/scenarios/{key}/undo` and `POST /api/v1/sessions/{id}/names/baseline/undo`, body `{}`.

The server refuses an undo with 409:

- when a run of the session is in progress;
- when a file of the change does not have the SHA-256 that `change.json` holds. Text: `undo: <file name> changed
  after this change`. So an undo never removes the work of the recorder, of a text editor or of Git.

An undo puts back the bytes of each file. A file that was not present before the change is deleted. Then the slot is
deleted: there is no redo.

An approve after a save uses the same slot. So after `Save` and then `Approve`, only the approve can be taken back.

## 10. Pages

One new route: `/sessions/:id/scenarios/:key/edit`. The look uses the present components and tokens. A question
shows in place, as the question of `Stop run` (WP-11). The route has the form of the step route
`scenarios/:key/:stepId` (`router.tsx:116`), so a step with the id `edit` loses its page. The tool gives ids of the
form `sNNN`; this limit is accepted.

**Step of a run** (`/sessions/:id/runs/:runId/:key/:stepId`):

```
p2.product › Runs › 20261202-071500 › orders create › s003
s003 priority · Failed                              [ Approve this step ]

 Differences · 1    Log hits · 0    Screenshot
  orders.priority   .selectedItem    expected High    actual Low
```

| State | What shows |
|---|---|
| the step needs an approve | `Approve this step` |
| after a click | `Make this state the golden of s003?` with `Approve` and `Cancel`; with a shared JVM also `This run used a shared JVM: the golden holds the state after other scenarios.` |
| the golden equals this state | `Approved. Run the session again to see the new status.` and no button |
| refused | the reason, no button |
| a log hit, and the golden equals this state | `An approve does not repair this step: the log has a hit.` and no button |
| a `WAIT_FOR` timeout | `An approve does not repair this step: the wait condition did not become true.` and no button |
| the step needs an approve and has a log hit | the button, and `The log hit stays after an approve.` |

A step that has no golden gets the tab `New golden · n` as its first tab, also when a log hit gave it the status
`Failed`. It shows the lines of `newState` with the form of the tab `Golden changes` (two neutral values).

**Scenario of a run** (`/sessions/:id/runs/:runId/:key`): the button `Approve 3 steps` with the number of the steps
that need an approve. The question lists the step ids. Each step row that needs an approve has a quiet mark. After
the approve: `Approved 3 steps.` The same refused and shared JVM texts.

**Run page:** no change. No approve for a full run.

**Scenario page** (`/sessions/:id/scenarios/:key`): the link `Edit`. A step without a golden shows the quiet mark
`no golden`, but not a step directly before a `WAIT_FOR`. With an undo entry, one line shows:
`Last change in the UI: approved s003 · today 07:12` and `Undo`. `Undo` asks in place: `Take back "approved s003"?`

**Editor page** (`/sessions/:id/scenarios/:key/edit`):

```
p2.product › Scenarios › orders create › Edit           [ Cancel ]  [ Save ]

 Description  [ Create an order and check the list            ]
 > Time limits and ignore rules

 Tree
  s001  select Main.java    SELECT demo.tree Root/src/Main.java    [Edit] [Up] [Down] [Remove]
  s002  open Main.java      CLICK demo.tree ×2                     [Edit] [Up] [Down] [Remove]
        [ + Add step here ]
 Table
  s005  quantity 7          SET_CELL demo.items 0 / Qty = 7        [Edit] [Up] [Down] [Remove]
```

- The page holds the scenario in memory. `Save` is not available until something changed. A row that changed has a
  quiet mark (`changed`, `new`, `moved`). A removed row stays as a line with `Restore` until the save.
- `Edit` and `+ Add step here` open one form in place. Only one form is open at a time.
- `Cancel`, a link and the close of the tab ask before they drop changes.
- A 409 for a changed file shows the text and `Load again`. The changes of the page are lost then; the text says so.
- After a save, the page goes to the scenario page. It shows `Saved. Run the session and approve the changed steps.`

The form of a step:

```
 Name        [ customer                 ]     Group  [            ]
 Action      [ SET_TEXT            v ]
 Component   [ orders.cust           ]    components before this step, from the golden of s004
               orders.customer    JTextField   ""
               orders.custNo      JTextField   "1007"
               3 of 41 · 12 components have no name and do not show
 Value       [ ACME ]
```

- The action list has the 8 action types. The fields below it are the fields of the table in section 7.6 for that
  type. `Can have` fields are in a fold `More`.
- The component field is a text field with a list below it. Typing filters the list by name, type and text. The user
  can also type a name that is not in the list. Arrow keys and Enter select; the pattern is a combo box with a list
  (roles `combobox` and `listbox`).
- For a selected table, list or tree, the form shows the rows of the snapshot as help (the first `maxRows` rows):
  the cells of a table with the row number and the column number, the items of a list, the rows of a tree.
  A snapshot holds no column header (`NodeSnapshot` has `cells` only). The user types the header text, or the column
  number from the help; the replay accepts the two.
  The rows of a tree do not show a hidden root, and a `path` starts with the root label also then. The form says
  `The path starts with the root label, also when the tree hides the root.`
- `path` is one label on each line. `modifiers` are four check boxes (Ctrl, Shift, Alt, Meta); the file gets the
  mask. `button` is `left` or `right`. `count` is `single` or `double`.
- `WAIT_FOR`: the attribute list has the 8 attributes. When the component is from the list, the form shows the
  present value of the attribute and proposes a regex that matches it, as the recorder does.
- A step with a locator without a name shows its locator fields (`windowTitle`, `className`, `text`, `index`) as
  text fields. The user can change them or select a named component.
- An error of the check shows at its field. The first field with an error gets the focus.

**Names page:** the button `Write baseline`. The question: `Write the baseline? 4 new results join it. 2 entries
that were not found leave it.` With no baseline file: `Write the baseline? It gets 14 results.` With an undo entry,
the line `Last change in the UI: wrote the baseline · today 07:12` and `Undo`. With no lint data, the button is not
available and the page says why.

## 11. API summary

| Method and path (below `/api/v1/sessions/{id}`) | Content |
|---|---|
| `POST /runs/{runId}/scenarios/{key}/approve` | approve steps (section 6) |
| `GET /scenarios/{key}/edit` | the scenario tree, its version, the golden ids (section 7.1) |
| `GET /scenarios/{key}/components?before={stepId}` | the components to select (section 7.2) |
| `PUT /scenarios/{key}` | save, or dry run (section 7.3) |
| `POST /scenarios/{key}/undo` | take back the last change of the scenario (section 9) |
| `POST /names/baseline` | write the baseline (section 8) |
| `POST /names/baseline/undo` | take back the last write of the baseline (section 9) |

Changed answers: `GET /runs/{runId}/scenarios/{key}` and its step (`approve`, `needsApprove`, `newState`),
`GET /scenarios/{key}` (`golden` for each step, `undo`), `GET /names` (`undo`).

## 12. Tests and the completion criterion

Unit tests (`smoker-cli` and `smoker-core`, JUnit 4):

- `Approve`: the present tests of `approve` pass without a change. The filter: `NO_GOLDEN`, differences, a log hit
  with a golden that is equal, a log hit with no golden (status `FAIL`), a `WAIT_FOR` timeout with and without a
  golden, a `Passed` step, a step that is approved already.
- Approve in the server: each refusal of section 6.4 in its sequence, a stopped run as the newest run folder, a
  shared JVM, a scenario with attempt 2, the
  states `open`, `done`, `none` and `refused`, `newState` for the first step and for a later step.
- Golden rule: each row of the table in section 7.4, and the same changes made with the recorder model give the same
  set of goldens (the recorder tests name the expected sets). The exception of section 7.4 is not in this comparison.
- Save: the version check, a run in progress, an unknown field of the file stays (top level, step, action), a body
  with a field that the editor must not change, the dry run writes nothing, a save without a change writes nothing,
  the sequence of the two writes, ids of new steps.
- Check: each row of the table in section 7.6 with a good and a bad action, a bad regex, ids that are not unique, an
  old step with a wrong action that did not change (accepted).
- Components: the sources in their sequence, the first step (`position` `after`), an automatic name, a name that is
  not unique (automatic and real), a name with `/`, a window with a name, `compare: named`, no golden and no run.
- Baseline: the file equals the file of `lint --session --write-baseline` byte for byte; no lint data; a first
  baseline; a read error writes nothing; a run in progress.
- The run rule: a write request during a run of the UI, during a run of the command line, and during the start of
  a child before its lock; `POST .../runs` waits for a write request.
- Undo: approve, save and baseline; a file that changed after the change; a file that was not present before; one
  slot for one scenario; a store that cannot be written (the request fails, no file changes).
- All of these also in `-Plocale-tr`.

UI tests (Vitest): each state of the approve button on the two pages; the tab `New golden`; the editor (change, add,
move, remove, restore, the marks, the form for each action type, the filter of the component list with the keyboard,
the error at its field, the dry run question, the 409 state, the question before the page drops changes); the
`Write baseline` question; the undo line.

Integration test (`SelfTestIT`, a new test with a session of the demo; the builder selects the scenario):

1. A run from the UI gives `NO_GOLDEN`. `POST .../approve` with `{}` gives 200 and the golden file. The step data
   give the state `done`. The next run gives PASS.
2. `PUT` with a changed value of one step gives `goldenRemoved` with that step. The next run gives `NO_GOLDEN` for it.
   An approve of that step and of each step that failed, then a run: PASS.
3. `GET .../components` gives a named component of the demo. A `PUT` with a new step on it gives a new id. A run gives
   `NO_GOLDEN` for the new step. After the approve, a run gives PASS.
4. A `PUT` with an old `version` gives 409. A `PUT` with a wrong regex gives 400 with the field.
5. An approve for the run before the newest run gives 409.
6. `POST .../names/baseline` writes the file; it equals the file that `lint --session --write-baseline <other file>`
   writes. The undo deletes it.
7. An undo of the last scenario change puts back the two files byte for byte.

Completion criterion: these tests and the present tests pass in `mvn -B verify` and `mvn -B verify -Plocale-tr` and in
the three Windows CI jobs. An Impeccable audit of the changed pages and of the editor page gives no P0 and no P1
finding. On the Windows PC with `p2.product`, the owner changes a step of `walk` in the editor, adds a step with a
component from the list, runs the session, approves in the UI, sees PASS in the next run, writes the baseline and
takes one change back (procedure `docs/wp-12-windows-check.md`, report `docs/wp-12-windows-report.md`).

## 13. Documents

- `README.md`: "Web UI" (approve, the editor, the baseline, the undo and its store, the new API paths, the rule
  "no write while a run is in progress"), "Scenario file" (the editor writes it; the golden rule of the editor),
  "Lint baseline" (the button), "Session folder" (the UI writes scenario, golden and baseline files).
- `docs/architecture.md` section 3c: the server writes files of a session on request; the classes for approve, the
  check and the undo.
- `docs/development-plan.md`: section 15 of this document.
- `CLAUDE.md`: the hard constraint about the web UI (the server writes scenario, golden and baseline files only on a
  request of the user; the undo store in the home folder), the state section, the `SelfTestIT` text.

## 14. Decisions of the designer (the owner did not decide these)

1. The work is in the server, and the editor sends the whole scenario at `Save` (section 4).
2. The undo exists, has one level for each scenario and for the baseline, and its store is in the home folder of
   `ui`. Reason: the session of the owner is in no Git repository.
3. Approve works for the newest run of a scenario only, and not after a change of the scenario file.
4. Approve in the UI writes only the steps that need it. The CLI writes each step that has a snapshot.
5. No approve for a full run.
6. The page knows an approved step from the files (the golden equals the state of the run). The server stores no
   mark.
7. The editor uses the golden rule of the recorder. A golden that stays can be wrong; the next run shows it as
   `Failed`. No `check again` mark.
8. The golden rule is in the server only. The page asks with a dry run before the save.
9. The editor changes the description, the time limits and the ignore rules, and not `name`, `compare`, `maxRows`,
   `autoNames` and `windowKeys`.
10. No new scenario from the UI.
11. Only a component with a name can be selected. A typed name is allowed.
12. The check applies to new and changed steps only.
13. The baseline is written as a whole.
14. No run of one scenario. After an edit, the user runs the whole session to get a result. For a session with many
    scenarios this loop is slow. A run of one scenario changes `run --session` and the live page, and is a candidate
    for a later work package. The owner did not ask for it.
15. A password field in the form gives a warning, and the value shows as text.
16. A save removes the golden of a step directly before a `WAIT_FOR`, also after a removal. The recorder keeps it
    in that case (section 7.4).
17. A step needs an approve by the files: it has a snapshot, no `WAIT_FOR` timeout, and no golden or another golden.
    The status does not decide (section 6.3).
18. A result that a stop request ended is not a usable result for an approve and for the component list.
19. For the first step, the component list shows the state after the nearest step that has a snapshot, with a note.
    The agent takes no snapshot at the application start, and it does not change.
20. Each write request refuses during a run of the session, the baseline too. A start from the UI takes the write
    lock.
21. The server writes the golden file with an atomic write. The recorder keeps its present write.

## 15. Changes to the development plan

- New requirements R-59 to R-62 (section 2), with these acceptance tests:
  R-59: an approve of a `NO_GOLDEN` step gives 200, and the next run gives PASS.
  R-60: a save with a changed action removes the golden of that step; a new step on a selected component runs.
  R-61: the written file equals the file of `lint --session --write-baseline`.
  R-62: after an undo, the files equal the files before the change, byte for byte.
- WP-12 row: requirements R-59 to R-62; content `Approve for a step and for a scenario. Scenario editor with a
  component list from the snapshots. Baseline from the UI. Undo of the last change. No change to the agent.`; the
  link to this document.
- A task list for WP-12, in the build sequence: approve, baseline, undo, editor.

## 16. Left to the builder

- Class names, the JSON field names that this document does not give, the exact texts that this document does not
  give.
- The name of a slot folder for a scenario key that has a character a file name cannot have.
- The form of the marks `changed`, `new`, `moved` and of the help rows of a table, a list and a tree, inside the
  present tokens.
- How the page keeps the order of the steps and the groups while the user moves a step that starts a group. The file
  rule stays: a step with `group` starts a group. The builder states the selected behavior in the README.
- Where the common code of the golden rule and of the recorder can be shared. The recorder is in `smoker-agent`; if
  the rule moves, it moves to `smoker-core`, and the recorder tests must pass without a change.

## 17. Not confirmed

- The time of last change of a file is exact enough against `startedAt` on NTFS, and a Git checkout sets a new time.
  Not tested. The agent reads the scenario file directly before it sets `startedAt` (`Session.java:92-93`,
  `Player.java:93`), so the direction of the comparison is correct. A checkout after a run refuses an approve; the
  user runs again.
- The reset scenario of a suite (`resetScenario`) is not in `SessionFile.scenarioFiles` (`SessionFile.java:117-137`).
  The editor cannot open it, unless its file is in a folder that `scenarios` names. Its golden is never read.
  Not tested.
- A scenario of 1 MB or more cannot be saved: the server answers 413 (`UiServer.java:48`). No such scenario is known.
- A run that starts from the command line during a write of the server. Not prevented, not tested.
- The session folder of `p2.product` on the Windows PC was not looked at on 2026-12-02 (the PC did not answer).
- The file and line references that the reviewer gave (in `smoker-agent`, `SuiteRunner`, `Lint`, `router.tsx`) were
  not read again by the designer.
