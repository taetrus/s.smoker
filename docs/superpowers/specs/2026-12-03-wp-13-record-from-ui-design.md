# WP-13 Web UI, part 4: record from the UI — design

Date: 2026-12-03. Requirements: new, R-63 to R-66 (section 2).
Source: `docs/development-plan.md` (WP-13) and the conversation with the owner of 2026-12-02 and 2026-12-03.
Base designs: `docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md` (WP-10),
`docs/superpowers/specs/2026-11-30-wp-11-run-from-ui-design.md` (WP-11) and
`docs/superpowers/specs/2026-12-02-wp-12-approve-editor-names-design.md` (WP-12). This document changes only what it names.

Facts in this document come from the code on `master` 5b85d59, read on 2026-12-02 and 2026-12-03.
Nothing in this document is built or tested. Section 18 lists what is not confirmed.
A reviewer read the document against the code on 2026-12-03; its findings are in the text.
The owner approved the document on 2026-12-03.

## 1. Intent

The owner wants the web UI as the main entry point for people (WP-10 design, section 1). Two reasons apply to the
recorder:

1. The applications under test run full screen and always on top. The small Swing toolbar of the recorder is not easy
   to find.
2. A recording belongs to a session. Today `record` knows no session: the user gives the application command line and
   the scenario path by hand, and no `before` or `after` command runs (WP-10 design, decision 17).

WP-13 puts the recorder into the browser. The user starts a recording of a session on a page, controls it on a page,
and saves it into the session. In real use a second monitor shows the browser (owner, 2026-12-01).

Today (`master` 5b85d59):

- `record` starts the application with the agent in record mode (`Main.java:429`).
- The agent shows `RecorderToolbar` in the JVM of the application (`SmokerAgent.java:91`). The toolbar has all
  controls: Record and Pause, Pick, `Wait for…`, Rename, Delete, `Group...`, Up, Down, the preview and Save.
- The `ui` server speaks to a run through files only (`stop-request`, `job-progress.json`). The agent has no socket.

## 2. Goals, non-goals, anti-goals

Goals:

- **R-63 Record from the UI.** The UI starts a recording for a session: a new scenario, or more steps at the end of a
  scenario of the session. The `before` commands of the suite run before the application starts, and the `after`
  commands run after it ends. The UI ends the recording.
- **R-64 Control on the page.** The record page shows the recorder live and has each function of the toolbar: Record
  and Pause, Pick, `Wait for…`, Rename, Delete, Group, Up, Down, the preview of the golden changes, the status line.
  The application shows no window of the tool.
- **R-65 Save into the session.** `Save` puts the scenario, its golden file and its lint file into the session. The
  undo of WP-12 takes the save back.
- **R-66 A recording does not need the server.** A recording goes on when the browser closes or when `ui` ends. A new
  `ui` shows it again and controls it.

Non-goals (not in WP-13):

- A change to the command `record` without `--session` and to its toolbar. They stay as they are.
- The Swing toolbar in a session recording. `record --session` shows no toolbar.
- A replay of the present steps before the recorder starts. The recorder starts paused, and the user brings the
  application to the correct state by hand (owner, 2026-12-03).
- A socket in the agent. The control uses files (owner, 2026-12-03; section 4).
- A connection to an application that already runs (`agentmain`, WP-15).
- A text label in the application during Pick. The application shows the red border only.
- A rescue of changes that are not saved when the application ends. They are lost, as today.
- An edit of the action of a step during the recording. The editor of WP-12 does that after the save.
- A write of the suite file by a recording (section 9.2).
- A design for one monitor. With one monitor, the user changes between the browser and the application.
- A central page (WP-14).

Anti-goals (a result that has one of these is a failure):

- The agent opens a socket, or reads a path or a command line from a control file.
- A password text shows on the page or is in a control file (F-19).
- A control thread of the agent waits for the EDT. A modal dialog or a hang of the application then blocks the control.
- A recording changes a file of the session before the user clicks `Save`.
- A recording that the page cannot end: the application stays alive with no control.
- The recorder records other steps, or other goldens, than the toolbar records for the same input.

## 3. Constraints

- Java 8 source level. All case conversion uses `Locale.ROOT`. No new dependency.
- The agent jar has no dependency except relocated Gson. The agent does no bytecode instrumentation.
- Every Swing access goes through the EDT. No thread waits on an action `Runnable` on the EDT.
- `smoker-cli` cannot use the classes of `smoker-agent`. Both have `smoker-core`.
- The agent jar and the CLI jar must be from the same build (as in WP-11).
- The protection rules 1 to 6 of the server stay (local address, `Host`, `Origin`, token).
- The write rules of WP-12 (section 5 of that design) stay. Section 9 uses them.
- A window named `smoker.*` is not recorded and is not in a snapshot. The control adds no window.
- Target applications: Swing in Equinox, Windows. The tool itself builds and tests on macOS, Linux and Windows.
- Documentation in Simplified Technical English. The pages obey the density rule and the quality rules of the WP-10
  design, section 8.

## 4. Approaches

Three forms of the control channel were compared. Each one carries the same messages: commands to the recorder and
events from it.

1. **Files in a record folder (selected by the owner, 2026-12-03).** The agent appends its events to one file and
   reads commands from a second file each 100 ms. The server reads and writes the same two files.
   The agent already uses both mechanisms: the stop file (WP-11) and the file reader `LogTailer` (WP-04). Both operate
   on `p2.product` on Windows. A new `ui` continues a recording at once: it reads the folder again. The application
   gets no network code and no port. Cost: a command acts after 0.1 to 0.2 s, the hover text of the picker is about
   0.3 s late, and the agent must write an "alive" line.
2. **The agent connects to the `ui` server** (loopback TCP, a token in the agent configuration). No delay, and the
   application opens no port. Cost: socket code runs in the JVM of the product. Equinox and the proxy settings of a
   product can interfere. A new `ui` has a new port and a new token, so R-66 needs a meeting file anyway. The
   behavior of the corporate endpoint protection is not known.
3. **The agent listens on a loopback port**, and the server connects. No delay, and a new `ui` connects again easily.
   Cost: the JVM of the product listens on a port in each recording. That is a larger question for a security review
   and for the release guard. The firewall behavior on the corporate PCs is not tested.

Reason for 1: a recording runs at the speed of a person, so the delay costs little. Each risk of 2 and 3 shows only
on the Windows target, after the code is written. With files, decision 3 of `docs/architecture.md` changes less than
the plan expected: the agent still has no socket. The new part is that the agent obeys commands while it records.

The role of the toolbar was the second choice (owner, 2026-12-02): the browser replaces it in a session recording.
The other forms were "the browser only starts and ends" (the toolbar stays hard to find) and "both show and stay in
step" (two controls for one state).

## 5. Record folder

One folder for each session: `<session>/record/`. It belongs to the tool and is not for Git. One recording uses it at
a time. The next recording deletes the files of the recording before it.

| File | Writer | Content |
|---|---|---|
| `record.lock` | CLI | The CLI holds a `FileLock` on it while the recording is in progress (as `run.lock`, WP-11). |
| `.gitignore` | CLI | One line, `*`. Git then ignores the folder. The `.gitignore` of the session does not change. |
| `record.json` | CLI | The facts of the recording (below). Written atomically, one time. |
| `agent.cfg` | CLI | The agent configuration file. |
| `draft/<key>.json`, `draft/<key>.golden.json`, `draft/<key>.lint.json` | CLI (copy at the start), then the agent | The scenario files of the recorder. |
| `commands.jsonl` | server | One command on each line (section 7.3). |
| `events.jsonl` | agent | One event on each line (section 7.2). |
| `stop-request` | server | Its existence asks for the end of the recording (section 6.3). |
| `app-output.log` | CLI | The output of the application, with the `[smoker]` lines (the record log). |
| `cli-output.log` | server | stdout and stderr of the child process `record --session`. |
| `saved.json` | server | `{ "saveId": "<id>", "at": <ms> }`: the last save that is in the session (section 9.1). Written atomically. |
| `record-result.json` | CLI | How the recording ended (below). Written atomically, at the end. |

`record.json`:

```json
{ "schemaVersion": 1, "id": "20261203-081500", "key": "orders-create", "newScenario": false, "startedAt": 1796285700000 }
```

`id` is the UTC time of the start, in the form of a run id. `key` is the scenario key (the file name without the
extension, as `SessionData.keyedFiles` gives it).

`record-result.json`:

```json
{ "endedAt": 1796286300000, "exit": 0, "stopRequested": true, "forced": false, "error": null }
```

`forced` is true when the CLI stopped the application with force. `error` holds the text of a start failure (a
`before` command failed, the application did not start), else it is absent.

**Each file has one writer.** A file that one process appends and another process reads has no rename and no
replace. A reader uses only the bytes up to the last line end, and reads a file again from the byte where it stopped.

**A recording is in progress** when another process holds the lock of `record.lock`. The test is the test of
`run.lock` (`SessionRuns`, WP-11 design section 6.1): it creates no file, and a lock in the same JVM also counts.

## 6. The command `record --session`

### 6.1 Call

`record --session <folder> --agent <agent jar> --scenario <key> [--new]`

The server starts this command (section 8.1). A person can start it too, and then control it on the page.
`--session` cannot go with `--app` or with a scenario path. The command shows no toolbar.

The command works in these steps. An error in steps 1 and 2 gives exit code 2, a text that starts with `record: `,
and no new file.

1. It reads `session.json` and the suite file, as `run --session` does.
2. It checks the key. Without `--new`, the key must be a scenario of the suite (`record: no scenario <key>`), and
   the scenario file must pass the check that `record` does today (`Main.validated`). With `--new`, the key must
   not be a scenario of the suite (`record: the scenario <key> exists`), the name must obey the name rule (section
   9.2), and the suite must have a folder entry (section 9.2).
3. It makes `record/` and takes the lock on `record/record.lock`. It tries for 2 s. Then:
   `record: a recording of this session is in progress`, exit code 2.
4. When `record/` has a `record.json`, the folder holds the files of an earlier recording: the command deletes each
   entry of `record/` except `record.lock`. A folder without `record.json` is new, or the server made it ready
   (section 8.1): the command deletes nothing there, so a `stop-request` or a command that came before this step
   stays. Then it writes `.gitignore` and `record.json`. Without `--new`, it copies the scenario file and its golden
   file (when it exists) to `draft/`. It does not copy the lint file.
5. It runs the `before` commands of the suite, with the rules of a run (background commands, `readyPort`). A
   failed command ends the recording: steps 8 to 10 run, and the exit code is 2.
6. It starts the application: `app` and `workDir` of the suite, with the agent option
   `-javaagent:<agent jar>=config=<record>/agent.cfg`. The output goes to `app-output.log`.
   The agent configuration has `mode=record`, `scenario=<record>/draft/<key>.json`, `controlDir=<record>`,
   `stopFile=<record>/stop-request`, and the agent keys of the suite that a run gives to each application start
   (`SuiteRunner.agentConfig`), without the keys that only a replay uses.
7. It waits for the end of the application. It has no time limit, as `record` today.
8. It runs the `after` commands of the suite, always, with the rules of a run.
9. It writes `record-result.json`.
10. It releases the lock. The exit code is 0, also when the application ended with another code.

### 6.2 What the command does not do

It writes no file of the session outside `record/`. It prints no lint summary. It deletes no old run.

### 6.3 End of a recording

The file `stop-request` ends a recording. The command line has no stop command of its own: Ctrl+C on the child is
the hard end (step 8 still runs, as for a run).

- **The CLI** looks for the file before each `before` command, before the application start, and each 500 ms while
  the application lives. When it exists, the CLI starts no other command of `before` and no application. If the
  application is alive 3 times `stopTimeoutMs` after the CLI saw the file, the CLI stops it with force
  (`Processes.stopTree`) and sets `forced`.
- **The agent** looks for the file each 100 ms from its start, also before the first window shows (section 7.1). When
  it exists, the agent prints `[smoker] stop request; stopping the application`, sends the event `phase` `stopping`,
  and stops the application with `AppStopper` (close of the windows, stop of the framework, exit), as at the end of a
  run.

The application can also end by itself: the user closes it. The steps 8 to 10 then run in the same way.
A change that is not saved is lost in each case. The page asks before it makes `stop-request` (section 10.3).

## 7. Agent: the recorder control

### 7.1 Start

New agent key `controlDir=<folder>`. It is valid only with `mode=record`; with `mode=play` the agent refuses the
configuration. The key `stopFile` is now valid in record mode too.

With `controlDir`, the agent shows no `RecorderToolbar`. A new class (working name `RecorderControl`) is the
`Recorder.Listener`. Without the key, record mode is as today.

Sequence:

1. Directly after the agent started (before the wait for the first main window), the control starts its two threads
   and writes `hello` and `phase` `starting`. So the page can show that the application starts, and a stop request
   acts during the start.
2. The agent waits for the first main window, at most `startupTimeoutMs` of the scenario, as today.
3. It applies the window size (R-34), makes the `Recorder`, and sends `phase` `ready`, `mode` and `steps`.
   The recorder starts paused, as today.

Threads (both are daemon threads):

- **Reader** (`smoker-control`). Each 100 ms it reads the new complete lines of `commands.jsonl` and looks for
  `stopFile`. Each 2 s it writes `alive`. It gives each command to the EDT with `invokeLater` and does not wait for
  it. The commands thus act in the order of the file. `AppStopper.stop` runs on this thread, not on the EDT.
- **Writer** (`smoker-control-out`). It takes events from a queue and appends them to `events.jsonl`. No other thread
  writes the file, so the EDT does no file access for the channel. When more than one event of a topic that replaces
  (`steps`, `mode`, `hover`, `phase`) waits in the queue, the writer writes only the last one of that topic.

A modal dialog of the application does not block a command: the dialog runs its own event loop, and that loop runs
`invokeLater` tasks (from the Swing behavior; section 18). A hang of the EDT blocks the commands, and `alive`
shows it (section 7.2).

### 7.2 Events

Each event is one JSON object on one line of `events.jsonl`, in UTF-8, with the field `t`. An event of a topic
replaces the event of that topic before it: the reader keeps the last one. Only `answer` is kept by its `id`.

| `t` | Fields | When |
|---|---|---|
| `hello` | `protocol` (1) | first line |
| `phase` | `phase`: `starting`, `ready`, `stopping` | at each change |
| `mode` | `recording` (boolean), `picking`: `off`, `pick`, `waitFor`, `waitForForm` | at each change |
| `steps` | `steps` (the full list, below), `unsaved` (boolean), `saveId` | at each change of the list, of a step or of a golden mark, and after a save |
| `status` | `n` (a counter), `text` | each status text of the recorder (`Recorder.Listener.status`) and of the control |
| `hover` | `text`, `named` (boolean); or no field when nothing is under the mouse | during Pick and during the select mode of `Wait for…` |
| `picked` | `locator` (the locator object), `text` (the locator as text), `values` (attribute name to present value) | the click of the select mode accepted a component |
| `answer` | `id`, `ok` (boolean), `error`, `field`, `data` | one for each command |
| `alive` | `at` (ms), `edt` (boolean) | each 2 s |

One entry of `steps`:

```json
{ "id": "s003", "name": "SELECT #orders.priority = High", "group": "Order", "type": "SELECT",
  "action": "SELECT #orders.priority = High", "golden": "ok" }
```

`action` is the text of the action (`Action.toString`). `golden` is the golden mark of the step:

| `golden` | Meaning | Text on the page |
|---|---|---|
| `ok` | the step has a golden | none |
| `pending` | the recorder waits for the snapshot of the step (the pending list of `Recorder`) | `snapshot pending…` |
| `beforeWait` | a `WAIT_FOR` step follows | `no snapshot: WAIT_FOR follows` |
| `none` | each other step without a golden | `no golden: run and approve` |

The toolbar shows `snapshot pending...` for each step without a golden that is not before a `WAIT_FOR` and has no
move mark (`RecorderToolbar.snapshotSuffix`), also when no snapshot will come: a step of a present scenario that has
no golden. The control gives `pending` only while the recorder waits. The toolbar does not change.

`unsaved` is true from the first change of the list or of a step after the start, or after the last save that
passed. A new golden of a step is a change too. `saveId` is the `id` of the last `save` command that passed, or
absent. Both tell the state of the draft, not of the session (section 8.2).

`hover.text` is the text of the picker label today (`RecorderToolbar.pickerText`): the locator, the class name, and
the warnings `unnamed` and `automatic name - needs a real name`.

`picked.values` has the present value of each attribute of `WaitCondition.ATTRIBUTES`, read with
`WaitCondition.valueOf`. That function gives the mask for a password field (F-19). An attribute that the component
does not have is absent.

`alive.edt` is false when the EDT did not answer a ping within 1 s (`Quiescence.edtResponds`).

No event holds a password text: the recorder records no password (F-19), and the values of `picked` have the mask.
The value of a `SET_TEXT` step of a normal field shows, as the scenario file holds it.

The control writes each command and its result to the record log too (`[smoker] control: …`, ASCII), as the toolbar
writes its actions today.

### 7.3 Commands

Each command is one JSON object on one line of `commands.jsonl`, in UTF-8: `id` (32 hex characters, made by the
server), `cmd`, and the fields of the command. The agent reads the file from byte 0: the CLI made the folder new.

| `cmd` | Fields | Effect (the method of today) |
|---|---|---|
| `record` | none | starts or continues the recording (`Recorder.start`) |
| `pause` | none | `Recorder.pause` |
| `pick` | `on` | Pick on or off: the red border and the `hover` events |
| `waitFor` | `on` | select mode of `Wait for…` on, or cancel (also of the form state) |
| `addWaitFor` | `locator`, `attribute`, `matches`, `timeoutMs` (optional) | adds the `WAIT_FOR` step (`WaitCondition.validate`, `Recorder.addWaitFor`) |
| `rename` | `step`, `name` | sets the name; an empty name is refused |
| `group` | `step`, `group` | `Recorder.setGroup`; an empty text removes the group |
| `move` | `step`, `delta` (-1 or 1) | `Recorder.move` |
| `delete` | `step` | `Recorder.remove` |
| `preview` | `step` | `data.lines`: the lines of the preview pane (`RecorderToolbar.previewLines`), at most 200 lines, then `… <n> more lines` |
| `save` | none | `Recorder.save`; `data` has `steps`, `snapshots`, `lint` (a number, or absent when the lint failed) and `message` (the status text of the save) |

Rules:

- Each command gets exactly one `answer`, written after the EDT ran it. `ok` false has `error` (a text for the
  user) and, for `addWaitFor`, `field` (`matches` or `timeoutMs`) when one field is wrong.
- A command that the control does not know, a wrong field type, or a step id that is not in the list gives `ok`
  false. A line that is not a JSON object with an `id`, or that is longer than 64 KB, gives a line in the record log
  and no answer.
- A command before `phase` `ready` gets `ok` false with `the application still starts`.
- Each command except `preview` first ends the open text input (`flushText`), as each press on the toolbar does
  today (`Recorder.eventDispatched`). Without this, `pause` or `save` loses typed text when the field did not lose
  the focus (a test without a browser).
- `save` runs on the EDT, as the `Save` button does today. The windows do not react while it writes.
- `Wait for…`: the select mode is the select mode of today (glass panes, ESC in the application cancels, a
  component without a name is refused with the status text of today). After the click, the control sends `picked`
  and the mode `waitForForm`, and opens no dialog. The recorder stays paused from the start of the select mode to
  `addWaitFor` with `ok` true or to `waitFor` with `on` false; then it gets the state that it had before. Today the
  modal dialog of the toolbar blocks the application in this time; now the application reacts, and its input is not
  recorded.
- The control takes no path from a command. `Recorder.save` writes to the scenario path of the configuration.

### 7.4 Changes to present classes

- `Recorder`: a method that the control can call to end the open text input; the `unsaved` state. Its recording
  rules do not change.
- `RecorderToolbar` and `WaitForPicker`: the hover highlight, the picker text, the preview lines and the select mode
  move to a place that the toolbar and the control share. `WaitForPicker` depends on the toolbar today
  (`showStatus`, `setRecEnabled`, `hover`, `unhover`); it gets a small interface. The behavior of the toolbar does
  not change.
- `AgentConfig`: the key `controlDir`.
- `SmokerAgent.record`: the sequence of section 7.1.

## 8. Server

New classes (working names): `UiRecord` (start and stop of the child, as `UiRuns`) and `SessionRecord` (reads and
writes the record folder). All addresses are below `/api/v1/sessions/{id}`.

### 8.1 Start

`POST /record` with `{ "scenario": "<key>" }` or `{ "newScenario": "<name>" }`.

1. The server holds the lock `changes` for the checks and the start.
2. Status 400 with `error` and `field` `newScenario`: the name breaks the name rule, or a scenario with this key
   exists (the test ignores the case, as the suite does).
3. Status 404: `scenario` names no scenario of the suite.
4. Status 409 with `error`: the session or its suite is not valid; the server knows no agent jar; an application is
   in use (section 8.6); the suite has no folder entry (only for `newScenario`, section 9.2).
5. The server starts the child process as WP-11 does (its own `java`, its own class path, `smoker.cli.Main`) with
   `record --session <folder> --agent <agent jar> --scenario <key>` and `--new` for a new scenario. stdout and
   stderr go to `record/cli-output.log`. Before the start, the server makes `record/` when it does not exist and
   deletes each entry of it except `record.lock`. No recording is in progress then: step 4 tested it, and the
   server holds the lock `changes`. So the state shows no file of an earlier recording, and the child deletes
   nothing (section 6.1, step 4). The child gets no input.
6. Status 201 with `{ "key": "<key>" }`.

The server keeps the process and the session id in memory. A thread waits for the end of the child. The recording
does not need the server.

### 8.2 State

`GET /record` gives the state. Status 404 when the session has no `record/record.json` and no child of this server.
While the child lives and `record.json` does not exist yet, the state has the key that the server keeps, no `id`,
and `phase` `starting`.

```json
{ "id": "20261203-081500", "key": "orders-create", "name": "orders create", "newScenario": false,
  "inProgress": true, "phase": "ready", "responds": true, "stopRequested": false, "startedAt": 1796285700000,
  "recording": true, "picking": "off", "unsaved": true, "savedAt": 1796285990000,
  "status": { "n": 7, "text": "recording" },
  "hover": null, "picked": null,
  "steps": [ { "id": "s001", "name": "new order", "group": null, "type": "CLICK", "action": "CLICK #orders.new", "golden": "ok" } ],
  "result": null, "log": null }
```

- `inProgress`: the child of this server is alive, or the recording is in progress (section 5).
- `phase`: `starting` while no `phase` event exists; then the last `phase` event; `ended` when `inProgress` is false.
- `responds`: false when `phase` is `ready` and the last `alive` is older than 6 s or has `edt` false. Else true.
- `recording`, `picking`, `status`, `hover`, `picked`, `steps`: the last event of each topic. `picked` is
  null when `picking` is not `waitForForm`.
- `unsaved`: true when the `unsaved` of the last `steps` event is true, or when its `saveId` is not the `saveId` of
  `saved.json` (also when one of the two is absent and the other is not). The second case is a draft that the agent
  saved and that is not in the session: the save request failed after the answer of the agent, or the answer came
  after the time limit. So `unsaved` false always means that the session has the present state of the recorder.
- `savedAt`: `at` of `saved.json`, or absent.
- `name`: the name of the draft scenario, or the key while no draft exists.
- `result`: the content of `record-result.json` when `phase` is `ended` and the file exists.
- `log`: when `phase` is `ended` and no `phase` `ready` event exists: the last 40 lines of `cli-output.log` (8 KB
  maximum), as the run page shows them for a run without a result (WP-11 design, section 6.5).

The server reads only the files. So it shows a recording of another process (the command line, or a recording that a
server before it started) in the same way (R-66).

### 8.3 Event stream

`GET /record/events` gives `text/event-stream` with the rules of WP-11 (design section 7): `state` has the full
state and goes out at the start and at each change; `end` comes after the last `state` when `inProgress` is false;
the keep line, the stream list, the write guard and the limit of 16 streams are those of `UiStreams`.

One difference: the server reads the files of a recording that has a stream each 100 ms (a run: each 500 ms), and it
reads only the new bytes of `events.jsonl`.

### 8.4 Commands

`POST /record/commands` with `{ "cmd": "<name>", … }`.

1. Status 409 `record: no recording is in progress` when `inProgress` is false.
2. Status 400 when `cmd` is not in the table of section 7.3, when `cmd` is `save` (section 9.1 has its own request),
   or when a field has the wrong type. The server checks the types; the agent checks the meaning.
3. The server makes the `id`, appends the line to `commands.jsonl`, and waits at most 2 s for the `answer` with this
   id.
4. Status 200 with `{ "ok": true, "data": … }`. Status 409 with `error` (and `field`) when the agent refused.
   Status 504 with `record: the application did not answer` when no answer came. The command stays in the file: the
   application runs it when it reacts again. The page then shows the state of the stream.

The request does not hold the lock `changes`.

### 8.5 Stop

`POST /record/stop` with `{}`. When `inProgress` is true, the server makes `stop-request` and gives status 202. Else
status 409. The page shows the recording as in progress until the application ended and the `after` commands ran.

When `ui` ends, the recording goes on (as a run, WP-11 design section 6.3; F-31 on Windows). On macOS and Linux a
Ctrl+C in the terminal can reach the child too (not tested).

### 8.6 One application at a time

The server starts no recording and no run while an application of a run or of a recording is in use on this PC, as
far as it can know:

- a run is in progress (WP-11 design, section 6.4), or
- the record child of this server is alive, or
- a recording of a listed session is in progress (section 5).

`POST /record` and `POST /runs` then give status 409 with `record: a run is in progress`,
`record: a recording is in progress`, `run: a run is in progress` (as today) or `run: a recording is in progress`.
A run or a recording that starts from the command line at the same time is not prevented.

### 8.7 Other API changes

- `GET /sessions/{id}` gets `record`: `{ "canRecord": true }`, or `canRecord` false with `reason`, and
  `activeRecord` (`sessionId`, `sessionName`, `key`) when a recording is in progress on this PC. `run.canRun` is
  false with a `reason` while a recording is in progress.
- **Writes during a recording.** The run rule of WP-12 (design section 5, rule 2; `SessionWrite.noRun`) gets a
  second part: while a recording of the session is in progress, an approve, a save of the editor, a write of the
  baseline and an undo give status 409 with `<area>: a recording of this session is in progress`. The states that
  the pages read for these buttons (`reason`) say the same. The save of the recording (section 9.1) is the one
  exception.

## 9. Save into the session (R-65)

### 9.1 Request

`POST /record/save` with `{}`.

1. Status 409 `record: no recording is in progress` when `inProgress` is false.
2. The server sends the command `save` (section 7.3) and waits at most 30 s for its answer. It does not hold the
   lock `changes` in this time. No answer: status 504, and no file of the session changes; the agent can still
   write the draft later, the state then has `unsaved` true (section 8.2), and the next save request copies it.
   `ok` false: status 409 with the `error` of the agent.
3. The server takes the lock `changes`. A run of the session in progress (it can come from the command line) gives
   status 409 `record: a run of this session is in progress`.
4. It finds the target: for a scenario of the suite, the file that `SessionData.keyedFiles` gives for the key (a key
   that is not there now gives status 409 `record: the scenario <key> is not in the suite now`); for a new scenario,
   the path of section 9.2.
5. It reads `draft/<key>.json` and `draft/<key>.golden.json` with the readers of the tool
   (`ScenarioFiles.readScenario`, `readGolden`). A file that it cannot read gives status 500
   `record: the draft is damaged` and no write.
6. **Copy first** (WP-12 rule 5): it puts the present bytes of the target scenario file and of its golden file into
   the undo store, in the slot of the scenario (`SessionUndo.scenarioSlot`, the two files of
   `SessionUndo.scenarioFiles`). A file that does not exist is stored as "not there", so the undo of a new scenario
   deletes the two files.
7. It writes the scenario file, the golden file and the lint file atomically, with the layout of the tool (WP-12
   rule 4). A draft without a lint file (the lint failed) leaves the lint file of the session as it is.
   Then it writes `saved.json` with the `id` of the `save` command of step 2.
8. Status 200 with `{ "saved": true, "key": "<key>", "steps": 3, "snapshots": 2, "lint": 4, "message": "<text>" }`.

The lint file is not in the undo store: a slot of a scenario knows only the scenario file and the golden file, and
a slot with another file counts as empty (`SessionUndo.java:187`). The lint file holds what the recorder saw, not a
decision of the user. After the undo of a new scenario, its lint file stays alone: a folder entry does not list a
lint file (`ScenarioFiles.isLintFile`), and `lint --session` reads only the lint files of the scenarios of the suite.

A failure in the steps 3 to 7 leaves `unsaved` true in the state (section 8.2), so the end question of the page
warns (section 10.3).

The page can save more than one time. Each save replaces the undo slot, so the undo takes back the last save only
(one level, as in WP-12). The undo request and its page parts are those of WP-12; they are refused while the
recording is in progress (section 8.7), so the user takes a save back after the end.

The first save of a recording of a scenario of the suite replaces what the editor or an approve did before the
recording started: the draft is a copy from the start of the recording, and no other write is possible during the
recording.

### 9.2 A new scenario

- **Name rule.** 1 to 64 characters of `A` to `Z`, `a` to `z`, `0` to `9`, `-` and `_`. The name is the key and the
  file name `<name>.json`. The scenario gets this name in its field `name` (the agent makes it from the file name,
  as today).
- **Place.** The file goes into the folder of the first folder entry of `scenarios` of the suite (the function of
  `SessionData.java:590` gives it). A session that the UI made has the entry `scenarios`.
- **No folder entry.** When the suite names only files, the start gives status 409:
  `record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.`
  Reason: the server then needs a write of the suite file, and the undo of a new scenario would leave a suite that
  names a file that does not exist.
- The run sequence of a folder entry is the name sequence, so the name decides when the new scenario runs.

## 10. Pages

One new route: `/sessions/:id/record`. The look uses the present components and tokens. A question shows in place,
as the question of `Stop run` (WP-11).

### 10.1 Start of a recording

**Scenarios page** (`/sessions/:id/scenarios`): a button `Record a scenario`. A click shows in place a field `Name`
with the name rule as its hint, `Start recording` and `Cancel`. An error of the name shows at the field.

**Scenario page** (`/sessions/:id/scenarios/:key`): a button `Record more steps` beside `Edit`. A click shows in
place: `The application starts. The new steps go to the end of this scenario. Bring the application to the state
after the last step before you click Record.` with `Start recording` and `Cancel`.

Both buttons are not available with the `reason` of `record` (section 8.7), shown as the reason of `Run` shows.
After status 201 the page goes to the record page.

**While a recording is in progress**, the Overview, the Scenarios page and the scenario page of each session show a
line `A recording is in progress: <session name> › <key>` with the link `Open recording`. `Run` is not available,
with the reason.

### 10.2 Record page

```
p2.product › Scenarios › orders create › Recording
● Recording     [ Pause ] [ Pick ] [ Wait for… ]              Not saved   [ Save ] [ End recording ]
password field: typing is not recorded

 Steps · 3                                       Changes of s003
  Order
   s001 new order        CLICK #orders.new         orders.priority  .selectedItem  Low → High
   s002 name             SET_TEXT #orders.name     …
 ▸ s003 priority         SELECT #orders.priority
   [ Rename ] [ Group… ] [ Up ] [ Down ] [ Delete ]
```

| Part | Behavior |
|---|---|
| State | `Paused` or `Recording`, from `recording`. The toggle shows `Record` or `Pause`. |
| Status line | `status.text`, in a polite live region. |
| Step list | The steps with id, name, action text and the golden mark as text (`snapshot pending…`, `no snapshot: WAIT_FOR follows`, `no golden: run and approve`). A group shows as a header line, as in the editor. The list is one tab stop with arrow keys, as the list of the editor. When the last step was selected, or no step, a new step gets the selection. |
| Step buttons | `Rename` and `Group…` open a field in place with `OK` and `Cancel`. `Up`, `Down` and `Delete` act at once. `Up` and `Down` are not available at the border of the list. |
| Changes | The preview of the selected step. The page asks for it (`preview`) when the selection changes and when the entry of the selected step changes in a `state`. |
| `Pick` | A toggle. While it is on, a line shows `hover.text`, or `Move the mouse over a component of the application.` |
| `Wait for…` | A toggle. In the mode `waitFor` a line says `Click a named component of the application. ESC in the application cancels.` In the mode `waitForForm` the form of the editor for a `WAIT_FOR` step shows in place (attribute, `Matches`, time limit), with the component as text. The default of `Matches` is the literal regex of the present value of the selected attribute (`picked.values`). `Add step` sends `addWaitFor`; an error with `field` shows at that field. `Cancel` sends `waitFor` off. |
| `Save` | Sends the save request. During the request the button shows `Saving…`. After it: `Saved.` with the numbers of steps and goldens, or the error. `Not saved` shows while `unsaved` is true. |
| `End recording` | Section 10.3. |

A refusal of a command (status 409) shows as an alert line with the text of the agent. Status 504 shows
`The application did not answer.`

### 10.3 States of the record page

| State | What shows |
|---|---|
| `phase` `starting` | `The application starts…`, the status line, `End recording`. No other control. |
| `phase` `ready`, `responds` true | The page of section 10.2. |
| `phase` `ready`, `responds` false | The page, and an alert: `The application does not answer. A command acts when it answers again.` |
| question of `End recording` with `unsaved` false | `End the recording and stop the application?` with `End recording` and `Cancel`. |
| question with `unsaved` true | `Changes are not saved.` with `Save and end`, `End without save` and `Cancel`. `Save and end` ends only after a save that passed. |
| `phase` `stopping`, or `stopRequested` | `Stopping…` No control. |
| `phase` `ended` | `The recording ended.`, with `The application was stopped with force.` when `forced`, with the `error` of the result, and with the `log` lines when they exist. When `savedAt` exists: the link `Open scenario`. When `unsaved` was true at the end: `The changes after the last save are lost.` |
| no recording (404) | `No recording.` with a link to the Scenarios page. |

The page opens one `EventSource` while `inProgress` is true, with the error rules of the live page of WP-11 (design
section 7). After `end` it loads the state one time.

A second browser tab shows the same state and can send commands too. No rule prevents that.

### 10.4 What the user must know (README)

- A click in the browser takes the focus from the application. A text field then gives its `SET_TEXT` at once (the
  recorder ends a text input at each focus loss, `Recorder.onFocus`), and typing after the return gives a second
  `SET_TEXT`. An open popup of the application closes.
- The application shows only the red border during Pick and `Wait for…`. The texts are on the page.
- A change that is not saved is lost when the application ends.
- For one monitor, or for a recording without a session, the command `record` and its toolbar stay.

## 11. API summary

| Request | Answer |
|---|---|
| `POST /record` | 201 `{key}`; 400, 404, 409 |
| `GET /record` | 200 state; 404 |
| `GET /record/events` | stream `state`, `end`; 404; 503 |
| `POST /record/commands` | 200 `{ok, data}`; 400; 409; 504 |
| `POST /record/save` | 200 `{saved, key, steps, snapshots, lint, message}`; 409; 500; 504 |
| `POST /record/stop` | 202; 409 |
| `GET /sessions/{id}` | new parts `record`, and `run.reason` during a recording |

Each request needs the token (rule 6). Each `POST` obeys the `Origin` rule.

## 12. Decision 3 and the hard constraints

Decision 3 of `docs/architecture.md` gets this text for the agent side: "The agent has no socket. In a session
recording (WP-13) it reads commands from a file and appends events to a file, in the record folder. A replay takes
no command: it reads only the stop file."

`CLAUDE.md`, hard constraints: the line that says "The agent changes in one point: it reads the stop file" becomes
two points: the stop file (also in record mode), and the control files of a session recording (key `controlDir`).
"The agent gets no socket" stays. A new line: the server writes scenario, golden and lint files for a save of a
recording, with the rules of WP-12.

WP-15 can use the control as it is: it needs only the key `controlDir`, and nothing in it depends on `premain`.
WP-13 does not build or test that.

## 13. Tests and the completion criterion

**Unit tests, `smoker-agent`** (JUnit 4, a temporary folder as `controlDir`): each command and its answer; each
refusal of section 7.3; a line without a line end is not read until it is complete; the order of commands; the
events of a recorded step and of its golden; `unsaved`; the writer keeps only the last event of a replacing topic;
`picked.values` of a `JPasswordField` has the mask and no event has its text (F-19); a command acts while a modal
dialog of the test shows; `alive.edt` is false while the EDT is busy; the stop file stops through `AppStopper` (with
a test `Exit`); with `controlDir`, no window named `smoker.toolbar` exists; `controlDir` with `mode=play` is refused.
The toolbar tests pass without a change of their assertions. Each test closes its recorder and its control threads
(test isolation rule of `CLAUDE.md`).

**Unit tests, `smoker-cli`**: the fold of `events.jsonl` to the state (each topic, a half line, a restart from byte
0); `inProgress` with the lock; the wait for an answer and its time limit; each request of section 11 with each
status; the name rule; the folder-entry rule; the save with the undo store (a new scenario and a present one; the
undo puts back or deletes the scenario file and the golden file; `unsaved` stays true when the copy into the session
fails or when the answer of the agent comes after the time limit); the refusals of section 8.6 and 8.7; the option errors of
`record --session`; the steps of section 6.1 with a stub application.

**Unit tests, `smoker-ui`** (Vitest): the record page in each state of section 10.3; the step buttons; the
`Wait for…` form with a field error; the two start forms; the lines of a recording in progress.

**Integration test** `SelfTestIT#uiRecordsAScenarioAndItsRunPasses`. The demo application gets a test input: a file
whose lines name a component and an input, which the demo sends through the system event queue, so the recorder sees
it as it sees a user (section 17). The session `session-record` has the demo with this input, `before` and `after`
markers and `-Ddemo.holdLock`.

1. `POST /record` with a new name gives 201. A second `POST /record` gives 409 `record: a recording is in progress`,
   and `POST /runs` gives 409 `run: a recording is in progress`.
2. The stream gives a `state` with `phase` `ready`, `recording` false and no step.
3. The command `record`, then a text input and a click: the state has two steps (`SET_TEXT`, `CLICK`), and each
   gets `golden` `ok`.
4. `rename` changes the name in the state. `preview` of the click step gives a line with the component that the
   click changed.
5. `waitFor` on, then a click on a named label: `picking` is `waitForForm` and `picked.values.text` has its text.
   `addWaitFor` with `matches` `(` gives 409 with `field` `matches`. With a right regex, the state has a third step
   `WAIT_FOR`, and the step before it has `golden` `beforeWait`.
6. No file exists in the scenario folder of the session. `POST /record/save` gives 200; the scenario file, the golden
   file and the lint file exist; `GET .../scenarios` lists the scenario.
7. The test ends `ui` and starts a new `ui` with the same home. `GET /record` gives `inProgress` true and the three
   steps. A `rename` command passes (R-66).
8. `POST /record/stop` gives 202. The stream gives `end`. `record.lock` is free, `app.lock` is free within 30 s, the
   `after` marker exists, and `record-result.json` has `stopRequested` true and `forced` false.
9. `POST /runs`: the run gives PASS for the recorded scenario. The scenario file has the three steps of item 6; the
   `rename` of item 7 is not in it, because no save came after it.
10. `POST /record` for this scenario: the state has its steps at `ready`. One more click, a save, the end. The undo
    of the scenario puts back the bytes of the scenario file from item 6.

The clean-up of the test (in `finally`) makes `stop-request`, waits, kills its own processes that live, and ends
`ui`, as the WP-11 test does.

**Completion criterion.** WP-13 is complete when: the integration test passes in `mvn -B verify` and
`mvn -B verify -Plocale-tr` on macOS and in the three Windows CI jobs; and the owner recorded one scenario of
`p2.product` on the record page with real clicks on Windows (procedure `docs/wp-13-windows-check.md`, report
`docs/wp-13-windows-report.md`), saved it, and its first run from the UI gave no ERROR. The check also records what
happens with a modal dialog of the application open, with a text field at a click in the browser, and after a
restart of `ui` during the recording.

## 14. Documents

- `README.md`: the command `record --session`; the agent key `controlDir`; new sections "Record from the UI",
  "Record folder" and "Recording page" (with section 10.4); the tree of "Session folder"; the request list of
  "Web UI".
- `docs/architecture.md`: decision 3 (section 12), section 3c (the classes and the record folder), section 6 (the
  control beside the toolbar), the diagram.
- `docs/development-plan.md`: section 15 of this document.
- `CLAUDE.md`: the hard constraints (section 12), the description of the new integration test, a state section.
- `docs/wp-13-windows-check.md` (procedure for the owner) and, after the check, `docs/wp-13-windows-report.md`.

## 15. Changes to the development plan

- New requirements R-63 to R-66 (section 2).
- The row of WP-13: the result "Record from the UI with control files in a record folder. The agent gets no socket.
  Design: this document." Decision 10 gets the same correction: WP-13 does not give the agent a socket.
- The task list of WP-13, from the plan that follows this design.
- WP-15: "It uses the control files of WP-13."

## 16. Decisions of the designer (the owner did not decide these)

1. One record folder for each session, in the session folder (`record/`), with its own `.gitignore`. Not in the home
   folder of `ui`: a `ui` with another home must find the recording too.
2. Events are full topics, not differences, in one append-only file. A reader that starts again needs no history
   rule, and no file is replaced while another process reads it.
3. The end of a recording is the file `stop-request`, not a command. It acts before the control reads commands, and
   the CLI reads it too.
4. `Save` goes through a draft: the agent writes only in `record/`, and the server copies into the session with the
   rules and the undo of WP-12.
5. A new scenario needs a folder entry in the suite; the server does not write the suite file for a recording. This
   replaces the earlier idea "the new scenario goes to the end of `scenarios`" (told to the owner on 2026-12-03).
6. The name rule of a new scenario (letters, digits, `-`, `_`; 64 characters).
7. `record --session` always uses the control files. It has no toolbar form.
8. One application at a time: no recording during a run, no run during a recording, one recording on the PC.
9. While a recording of a session is in progress, the server refuses the other writes of that session.
10. The application shows only the red border. No label near the mouse.
11. The recorder stays paused between the click of `Wait for…` and the add or the cancel.
12. The `preview` answer has at most 200 lines.
13. The time limits: 2 s for a command, 30 s for a save, 6 s without `alive` for `responds` false, 3 times
    `stopTimeoutMs` before the stop with force.
14. A command that got no answer in time stays in the file and can act later.
15. The requirement numbers R-63 to R-66.
16. The page design of section 10: one route, the texts, the questions.
17. The lint file is part of a save, not of its undo.
18. The golden mark `pending` tells the real state of the recorder, not the text of the toolbar.
19. `unsaved` of the state is about the session, not about the draft: the server keeps `saved.json`.
20. The server makes the record folder ready before it starts the child. The command clears the folder only when it
    finds the files of an earlier recording.

## 17. Left to the builder

- The names of the new classes and their split. The form of the shared code of the toolbar and the control.
- The form of the test input of the demo application (the property name, the line format), and its place in
  `smoker-demo`. The input must go through the system event queue.
- The names of the log files of the `before` and `after` commands in the record folder, and how much of
  `SuiteRunner` the command `record --session` reuses.
- Which agent keys of the suite the agent gets in record mode (section 6.1, step 6).
- How the stream thread reads a recording each 100 ms and a run each 500 ms.
- The reuse of the list and of the `WAIT_FOR` form of the editor page.
- If the Settings page of a session needs a rule during a recording. Today it has none during a run.
- The order of the tasks. A possible order: the control in the agent; `record --session`; the server; the save; the
  pages; the integration test; the documents and the Windows procedure.

## 18. Not confirmed

- Append by one process and read by another process at the same time on Windows, for `events.jsonl` and
  `commands.jsonl`. `LogTailer` reads a log file that Logback appends on `p2.product` (WP-04 check). The other
  direction (the agent reads a file that the server appends) uses the same Java file calls and is not tested.
- The delay that a virus scanner adds to a 100 ms read.
- That `invokeLater` tasks run while a modal dialog of the application shows. This is the documented Swing
  behavior; a unit test of section 13 checks it.
- The effects of the focus loss on `p2.product`: the early `SET_TEXT`, popups that close, a check of a field at
  focus loss.
- The select mode of `Wait for…` (glass panes) on an application that is always on top, started from a browser on a
  second monitor. The glass panes are tested with the toolbar only.
- That the goldens of a recording pass the first replay on the demo. The WP-06 test approves its goldens after a
  first run and does not use the goldens of a recording. If item 9 of the integration test fails on such a
  difference, the builder stops and reports it: it is a finding about the recorder, not a reason to change the test.
- The cost of a file look each 100 ms in the JVM of the application. Not measured.
- A recording on macOS and Linux beyond the integration test. Ctrl+C on `ui` there.
- The pages in a browser other than Chromium, a screen reader, a touch screen.
