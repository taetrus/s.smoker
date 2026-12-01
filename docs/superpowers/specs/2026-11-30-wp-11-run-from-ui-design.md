# WP-11 Web UI, part 2: start a run, live status, token — design

Date: 2026-11-30. Finding: ruling R19 of the WP-10 review (no login; another user of the PC can reach the port).
Requirements: new, R-54 to R-57 (section 2).
Source: `docs/development-plan.md` (WP-11) and the conversation with the owner of 2026-11-30 and 2026-12-01.
Base design: `docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md` (WP-10). This document changes only what it names.

Facts in this document come from the code on `master` c31b756, read on 2026-11-30.
Nothing in this document is built or tested. Section 14 lists what is not confirmed.

## 1. Intent

The owner controls the tool from the web UI and uses the CLI only for pipelines (WP-10 design, section 1).
WP-10 shows data. A run still starts in a terminal. WP-11 moves the start into the UI.

How the owner works (owner, 2026-11-30): the application under test covers one screen. The owner moves the browser to
a second screen and watches the whole progress of the run there.

The server starts commands in WP-11. Before that, it must refuse a request of another user of the PC (R19).

## 2. Goals, non-goals, anti-goals

Goals:

- **R-54 Start.** The UI starts a run of a session. The run is the same run that `run --session` gives.
- **R-55 Live status.** The page of a run that is in progress shows the state of each scenario and the step that runs
  now. It changes without a reload. It also shows a run that was started from the command line.
- **R-56 Stop.** The UI stops a run. The application closes in its normal way (the three-stage stop of the agent), the
  `after` commands run, and the reports are written.
- **R-57 Token.** The server refuses each API request that does not have the token of this server start.

Non-goals (not in WP-11):

- A run of one scenario, or of the failed scenarios only. `Run` starts the whole session.
- A live screenshot and live application output on the page.
- A queue of runs, and two runs at the same time.
- A forced stop of a CLI process that does not react. The user ends that process with the tools of the operating system.
- Approve, the scenario editor and name handling (WP-12). Record from the UI (WP-13).
- A login, users, and a token that stays the same after a restart of the server.

Anti-goals (a result that has one of these is a failure):

- A socket or another new channel to the agent. Decision 3 of `docs/architecture.md` ("no socket protocol") stays
  true. The agent changes in one point only: it reads the stop file (section 6.1).
- Server memory as the only source of the state of a run. The files of the run folder are the source. After a restart,
  the server must find a run that is in progress.
- A run that needs the browser, or that needs the server after its start.
- A change in the behavior of `run` when `--session` is not given.
- A command that starts without the token.
- A new runtime dependency in the CLI jar, or a new npm package for the live status.

## 3. Constraints

- Java 8 source level. All case conversion uses `Locale.ROOT`. No new dependency (the corporate build is behind Nexus).
- The server stays the JDK `HttpServer` on `127.0.0.1` with its pool of 4 threads for normal requests.
- The protection rules 1 to 5 of WP-10 stay. The token is rule 6.
- The UI shows no password (F-19). WP-11 shows no new data source except `cli-output.log` (section 6.5).
- Smoke runs happen on Windows. The tool itself builds and tests on macOS, Linux and Windows.
- Documentation in Simplified Technical English.

## 4. Approaches

The owner selected each of these on 2026-11-30.

**How the server runs the session:**

1. A child process that runs `run --session`. **Selected.** It is the command that the user and a pipeline use. A
   failure of the run cannot stop the server. Cost: a small change to `run --session` (run id, lock, stop file).
2. Inside the server JVM. Less code for the start, but a hang or a crash of the run stops the UI, and the two outputs mix.

**How the page gets the progress:**

1. The page asks the server each second. Not selected. The server would keep no connection, but the page gets no push.
2. Server-sent events. **Selected.** The direction of the WP-10 design (section 10). Cost: the server holds open
   connections and must not use its 4 request threads for them (section 7).

**The token:**

1. A new token at each server start, in the link that `ui` prints and opens. **Selected.** No secret stays on the disk.
   Cost: an old bookmark needs the new link after each restart.
2. One token in a file in the `.smoker` folder. Not selected: its protection depends on the file permissions.
3. A login with a password. Not selected: a user store for a tool that one person uses on one PC.

**Progress source (designer, the owner agreed with the page that results):** the files that the agent writes today.
`Player.writeProgress` writes `run-result.json` before the start and before each action. The file then holds each
finished step with its status and the id of the step in work (`currentStep`). So the progress needs no change to the
agent, and the plan line "Progress events from the agent" is not needed.

**How a stop ends the application (owner, 2026-12-01: "a gentle stop"):**

1. The agent ends the scenario after the step in work and closes the application in its three stages. **Selected by
   the designer.** Fast and gentle. Cost: a small change to the agent (it reads the stop file).
2. The CLI removes `cli-alive`; the agent then stops the application after the scenario in work. No agent change, but
   the stop can take minutes.
3. The CLI stops the application with force at once. The first text of this design. Not selected: the application
   gets no chance to close its connections.

## 5. Token (R-57)

- At its start, `ui` makes a token: 32 hexadecimal characters from `SecureRandom`. It lives in memory only.
- The first line on stdout becomes `ui: http://127.0.0.1:<port>/?token=<token>`. `ui` opens this address in the browser.
- **Rule 6.** Each request below `/api/` needs the token. The server reads it from the header `X-Smoker-Token`.
  For a `GET` request only, it also accepts the query parameter `token`. A request without the right token gets status
  401 with `{"error": "ui: token needed"}`. The comparison uses `MessageDigest.isEqual`.
  Rules 1 and 2 (status 403) come before rule 6.
- The static files of the UI need no token. They hold no data.
- Each response gets the header `Referrer-Policy: no-referrer`.
- The page: when the address has `token`, the page stores the value in `localStorage` and removes it from the address
  (`history.replaceState`). The API module sends the header with each request. The address of a screenshot, of
  the patch download of the Names page and of the event stream gets `?token=`, because the browser sets no header there.
- When a request gets 401, the page shows one state for the whole window: the title `This page needs the link of the
  server`, and the text `Start the ui command again, or copy the line that starts with "ui:" from its terminal.`

Why a header and not a cookie (designer): a browser sends a cookie of `127.0.0.1` to each port of `127.0.0.1`. A
server of another user on another port would receive it. `localStorage` belongs to one origin, and the origin includes the port.

## 6. Run from the UI (R-54, R-56)

### 6.1 Changes to `run --session`

- **`--run-id <id>`.** Permitted only with `--session`. The id must have the form of a run id (`SessionRuns.isRunId`).
  The folder `runs/<id>` can exist; a folder that has `job-result.json` gives `run: the run <id> exists` and exit code 2.
  Without the option, the command makes the id as today.
- **`runs/<id>/run.lock`.** The command creates the file and holds a `FileLock` on it until after the reports and the
  delete of old runs. It takes the lock when it creates the run folder, or at its start when `--run-id` names a folder
  that exists. A command-line run with a broken suite file leaves no folder, as today. The operating system releases the lock when the process ends, also after a hard
  stop. The command tries for 2 s to get the lock (a reader can hold it for a moment); after that it prints
  `run: the run <id> is in use` and gives exit code 2.
- **A run is in progress** when `run.lock` exists and another process holds its lock. One function gives this answer
  (in `SessionRuns`). It opens the file, tries a shared lock, and releases it at once. It creates no file.
  `OverlappingFileLockException` (the lock is in the same JVM) also means "in progress".
- **`runs/<id>/stop-request`.** Only for a session run. The CLI gives the path to the agent as the configuration key
  `stopFile`, and looks for the file itself.

  The agent (the one change to the agent in WP-11). It looks for the file before each scenario, before each step, and
  in each poll of a `WAIT_FOR` step. When the file exists:
  1. It prints `[smoker] stop request; stopping the application`.
  2. The scenario in work ends. Its finished steps keep their results. Its result is final, with the status ERROR and
     the error `run stopped by the user`. A `WAIT_FOR` step in work ends without a time-out difference.
  3. The agent runs no other scenario and stops the application with `AppStopper`, as at the end of each run: it closes
     the windows, stops the framework, and exits.

  The CLI (`SuiteRunner`). It looks for the file in the loop that watches the application (each 500 ms), before each
  application start, and between the commands of `before` and `reset`. When the file exists:
  1. It starts no application and no other `before` or `reset` command.
  2. It waits for the end of the application. If the application is still alive after the `stepTimeoutMs` of the
     scenario in work plus 3 times `stopTimeoutMs`, the CLI stops it with force (`Processes.stopTree`), as at a time
     limit. For a scenario that is not the first of an application start, the limit also holds the `timeoutS` of each
     `reset` command and the `stepTimeoutMs` of the reset scenario (`SuiteRunner.stopLimitMs`). Reason: the agent does
     not look at the stop file while a reset command runs, so the application cannot stop before these commands end. The scenario in work then gets ERROR with `run stopped by the user; the application did not end and was
     stopped with force`. An application that still starts can get this stop with force.
  3. Each scenario that did not run gets ERROR with `not run: the run was stopped`. No scenario runs again in a new JVM.
  4. The `after` commands run, and the CLI writes the reports, as after each run.
  5. `job-result.json` gets `"stopped": true` (a new optional field). The entry of the scenario in work and of each
     scenario that did not run gets `"stopped": true` too. The exit code is 1.

  The agent jar and the CLI jar must be from the same build: an older agent refuses the key `stopFile`.
- **`runs/<id>/job-progress.json`.** Only for a session run. After each application start ends and the CLI has its
  results, and after the CLI gives up, the CLI writes the verdicts that it has. The file has the form of
  `job-result.json` (`JobResult.of` with the verdicts so far) and is written atomically. The CLI deletes it after it
  wrote `job-result.json`. Reason: when the application ends without a final `run-result.json` (a crash, a kill at the
  time limit), the CLI holds the verdict (HANG or ERROR) in memory until the end of the run (`Main.resultOf`).
- **Old runs.** `run --session` deletes old runs only when `runs/<id>/job-result.json` exists. Today the rule is "when
  the folder exists"; the server now creates the folder before the run. `SessionRuns.prune` does not delete a folder of
  a run that is in progress. A folder without a result counts for `keepRuns`, as today.
- **The newest run for the names.** `lint --session` and the Names page read the newest run folder that has
  `job-result.json`. Today they read the newest folder; that folder can now be a run in progress.
- **A stopped run and the last status.** The last status of a scenario (Scenarios page) and the history of a step
  ignore an entry that has `stopped`. The scenario keeps the status of the run before.

### 6.2 Start

`POST /api/v1/sessions/{id}/runs` with the body `{}`.

1. The server refuses with status 409 and an `error` text when: the session or its suite is not valid; the server
   knows no agent jar; a run is in progress (section 6.4).
2. The server makes the run id (`SessionRuns.newRunId`) and creates `runs/<id>/`.
3. The server starts the child process: the `java` of its own JVM (`java.home`), its own class path
   (`java.class.path`), the class `smoker.cli.Main`, and the arguments
   `run --session <folder> --agent <agent jar> --run-id <id>`. stdout and stderr of the child go to
   `runs/<id>/cli-output.log`. The child gets no input.
4. The answer is status 201 with `{"id": "<run id>"}`.

The server keeps the process, the session id and the run id in memory, for the rule of section 6.4 and for its own
stop. A thread waits for the end of the child. The run does not need the server: when the server ends hard, the
child finishes the run.

### 6.3 Stop

`POST /api/v1/sessions/{id}/runs/{runId}/stop` with the body `{}`. When the run is in progress, the server creates
`stop-request` and gives status 202. If not, status 409. This also stops a run that was started from the command line.
The stop is gentle: the agent closes the application after the step in work (section 6.1). The page shows the run as
in progress until the application ended, the `after` commands ran and the reports are written.

On Windows, Ctrl+C on `ui` ends `ui` only: the child has its own console, and the run goes on and ends normally with its
reports (tested on `p2.product`, F-31; accepted by the owner on 2026-12-01). On macOS and Linux (not tested), the terminal
sends the signal to the child too. The run then ends as `run` ends after Ctrl+C today: the application stops and the `after` commands run (`README.md`, suite sequence, item 6). From the
code, the CLI then writes no report, so the run shows `No result` with the CLI output (section 6.5). The server adds
no stop of its own. When only the server process ends, the run goes on. To get the reports, click `Stop run` first.

### 6.4 One run at a time

The server starts no run while a run is in progress on this PC, as far as it can know:

- the child that this server started is alive, or
- the newest run folder of a listed session is in progress (section 6.1).

Reason: two applications would share one screen. A run that starts from the command line during a UI run is not prevented.

### 6.5 A run that gives no result

When a run is not in progress and has no usable `job-result.json` (for example a broken suite file gives exit code 2),
the run page shows the status `No result` as today, and below it the last 40 lines of `cli-output.log` (8 KB maximum)
when the file exists. The log holds what the CLI prints today: commands, statuses and difference lines. A difference of
a password field holds `***` (F-19).

## 7. Live status (R-55)

`GET /api/v1/sessions/{id}/runs/{runId}/events` gives `text/event-stream`. A run folder that does not exist gives 404.

- **Events.** `state` has the full live state as JSON (section 7.1). The server sends it at the start of the stream
  and then each time it changes. `end` comes after the last `state` when the run is not in progress; then the server
  closes the stream. A run whose child of this server is alive is in progress, also before the child has the lock. A comment line (`: keep`) goes out when 15 s passed without an event.
  The server always sends the full state, not a difference. So a page that connects again needs no history.
- **Threads.** The request thread sends the headers, gives the connection to the stream list and returns. One daemon
  thread serves all streams: each 500 ms it reads the files of each run that has a stream, and writes to each stream
  whose state changed. A write error removes the stream. A second daemon thread (the write guard) ends a write that blocks
  for more than 5 s, so one client that does not read cannot stop the other streams. The limit is 16 open streams; the next one gets status 503.
- **The page** opens one `EventSource` only while it shows a run that is in progress. `EventSource` connects again by
  itself after an error. After each error, the page loads the run one time: status 401 (the server started again and
  has a new token) gives the token state and closes the stream; a run that is not in progress gives the normal page.
  After `end`, the page closes the stream and loads the run page again (the normal page of WP-10).
- The server reads the files only. So the stream shows a run of another process (the command line, or a UI run after a
  restart of the server) in the same way.

### 7.1 Live state

```json
{ "id": "20261130-201500", "running": true, "stopRequested": false, "startedAt": 1796069700000,
  "scenarios": [
    { "key": "login", "name": "login", "state": "done", "status": "PASS", "steps": 3, "doneSteps": 3, "attempt": 1 },
    { "key": "orders-create", "name": "orders create", "state": "done", "status": "FAIL", "steps": 9, "doneSteps": 9,
      "firstFailedStep": "s004", "attempt": 1 },
    { "key": "orders-edit", "name": "orders edit", "state": "running", "steps": 6, "doneSteps": 1,
      "currentStep": { "id": "s002", "name": "CLICK Save" }, "attempt": 1 },
    { "key": "orders-delete", "name": "orders delete", "state": "waiting", "steps": 4, "doneSteps": 0, "attempt": 1 } ] }
```

- The scenarios and their sequence come from the suite, as on the Scenarios page. `steps` comes from the scenario file.
- The result folder of a scenario is `runs/<id>/<name>`, with the name rule of `SuiteRunner`. The builder uses the same
  function for both.
- The state of a scenario, first rule that applies:
  1. `job-progress.json` has an entry for it: `done`, with the status of the entry.
  2. Its folder has `run-result.json` with `finishedAt` not 0: `done`, with the status of the file.
  3. Its folder has `run-result.json` with `finishedAt` 0: `running`.
  4. Else: `waiting`.

  A `run-result.json` that exists and cannot be read at this moment counts as `running`: the agent writes the file
  atomically, so the next read gives it. An application that ended without a
  final file shows `running` until the CLI writes `job-progress.json` (some seconds).
- `currentStep` comes from `currentStep` of the file. The ids `startup` and `reset` show as `application start` and `reset`.
- `attempt` 2: the folder `<name>.shared` exists (the scenario failed in a shared JVM and runs again in a new JVM).
  While the new result is not final, the state is `running` or `waiting`, not `done`.
- `startedAt` is the time in the run id. `stopRequested` is true when `stop-request` exists.

### 7.2 Other API changes

- A run summary (`GET .../runs`, the last run of a session) gets the optional fields `running` and `stopped`.
  Where a page shows the status of a run, a stopped run shows `Stopped`, not `Error`. The files keep ERROR.
- `GET /sessions/{id}` gets `run`: `{ "canRun": true }`, or `canRun` false with `reason`, and `activeRun`
  (`sessionId`, `sessionName`, `runId`) when a run is in progress.
- The scenario and the step of a run (`GET .../runs/{runId}/{key}` and `.../{key}/{stepId}`) also work while the run is
  in progress, for a scenario that is `done`. Without `job-result.json`, they read the entry of `job-progress.json`;
  without an entry, they read the final `run-result.json` of the scenario folder. A scenario that is not `done` gives
  404 with `the scenario is still in work`.

## 8. Pages

No new route. The look uses the present components and tokens of WP-10 (`Page`, `Rows`, `Status`).
`Status` gets three values: `Running`, `Waiting` and `Stopped`.

**Overview.** The section `Run this session` gets the button `Run` above the command. The command stays, with the line
`or in a terminal:`. After a click, the page goes to the page of the new run.

| State | What shows |
|---|---|
| can run | `Run` |
| a run of this session is in progress | `A run is in progress.` and the link `Open run`; no button |
| a run of another session is in progress | `A run of <name> is in progress.` and the link `Open run`; no button |
| no agent jar | `The server does not know the agent jar. Start ui with --agent <path of smoker-agent.jar>.`; no button |
| the session is not valid, or has no scenario | the alert or the hint of WP-10; no button |
| the start failed (409) | the `error` text of the server below the button |

**Run page while the run is in progress** (the owner agreed with this picture on 2026-11-30):

```
p2.product  ›  Runs  ›  20261130-201500                    [ Stop run ]

Running · scenario 3 of 20 · 0:42

  ✓ login              3 steps                    Passed
  ✗ orders create      9 steps · s004 failed      Failed   ›
  ● orders edit        step 2 of 6: CLICK Save    Running
  ○ orders delete      4 steps                    Waiting
```

- The line below the title: `Starting…` before the first scenario is in work; `Running · scenario <n> of <total> ·
  <time>`; `Stopping… The application closes after the step in work.` after a stop request; `Finishing…` when each scenario is done and the run is still in progress.
  This line is a polite live region. The rows are not.
- A row of a `done` scenario is a link to its page. The other rows are not links.
- A scenario with `attempt` 2 shows `again in a new JVM` in its row.
- `Stop run` asks in place: `Stop this run?` with the buttons `Stop` and `Continue`. After `Stop`, the button does not show.
- After `end`, the page is the run page of WP-10. A stopped run shows the status `Stopped`. Its scenario in work and
  the scenarios that did not run show the texts of section 6.1.

**Runs page and Home.** A run that is in progress shows the status `Running`. A stopped run shows `Stopped`. These pages do not open a stream; they
show the state of their last load.

**Token state.** Section 5.

## 9. Tests and the completion criterion

Unit tests (`smoker-cli`, JUnit 4):

- Token: no token, a wrong token, the header, the query parameter with `GET`, the query parameter with `POST` (refused),
  a static file without a token.
- `run --session`: `--run-id` (form, a present folder, a folder with a result), the lock (held, free, the same JVM),
  the delete of old runs (a run in progress, a run folder without a result, a broken suite file), the newest run for
  the names.
- Agent (`smoker-agent`): the key `stopFile`; a stop request before a scenario, before a step and during a `WAIT_FOR`;
  the final result with the finished steps; `AppStopper` runs; without the key, no change.
- `SuiteRunner`: a stop request while the application runs (it ends by itself; it does not end and gets the force),
  before a start, and between `before` commands; the texts,
  `stopped`, the `after` commands, no retry; `job-progress.json` after each application start, also after a kill at the
  time limit, and its delete at the end.
- Last status and step history: an entry with `stopped` is ignored.
- Live state from folders: waiting, running, done (from the folder, from `job-progress.json`), `.shared`, a file that
  cannot be read.
- Stream: the first `state`, a change, no change, `end`, a client that goes away, the limit of 16.
- Start: the command line of the child (through a seam, so a unit test starts no JVM), each 409 case.

UI tests (Vitest): the token goes from the address into the store and into each request; the 401 state; each state of
the `Run` section; the live page with a test `EventSource` (rows change, `end` loads the page again); the stop question;
`Running` on Runs and Home; a `done` scenario of a run in progress opens.

Integration test (`SelfTestIT`, session `session-demo`): `ui` prints the link with the token. A request without the
token gets 401. `POST .../runs` gives 201. The stream gives a `state` with a scenario `running` and a `currentStep`,
and then `end`. The result is the result that `run --session` gives. A second `POST` while the run is in progress gives 409.
A second run gets a stop while a scenario is in work: the application output has `stop request; stopping the
application`, the scenario in work keeps its finished steps, `job-result.json` has `"stopped": true`, the `after` marker
exists, no application JVM stays, and the Scenarios data still give the status of the run before for a scenario that did not run. A run from the command line shows `running` in the stream of the server.

Completion criterion: these tests and the present agent tests pass in `mvn -B verify` and `mvn -B verify -Plocale-tr` and in the three Windows CI
jobs. An Impeccable audit of the changed pages gives no P0 and no P1 finding. On the Windows PC with `p2.product`, the
owner clicks `Run`, sees the progress on the second screen, and stops a run (procedure `docs/wp-11-windows-check.md`,
report `docs/wp-11-windows-report.md`).

## 10. Documents

- `README.md`: "Web UI" (the token, the first line, `Run`, `Stop run`, the live page, rule 6, the new API paths),
  "Agent configuration" (the key `stopFile`), "Session folder" (`run.lock`, `stop-request`, `job-progress.json`, `cli-output.log`, `--run-id`, `stopped`, the delete
  rule, Ctrl+C on `ui`), "Lint of a session" (the newest run that has a result).
- `docs/architecture.md` section 3c: the server starts a process and holds streams; what it keeps in memory.
- `docs/development-plan.md`: section 11 of this document.
- `CLAUDE.md`: the hard constraint about the web UI (it starts a process from WP-11; it has a token; the agent reads
  the stop file), the state section.

## 11. Changes to the development plan

- New requirements R-54 to R-57 (section 2).
- WP-11 row: requirements R-54 to R-57; content `Run and Stop from the UI. Live status from the result files with
  server-sent events. A token for each API request. A small change to the agent: it reads the stop file.`
- The table of the WP-10 design that says "small: progress events" for the agent in WP-11 is replaced by this document.

## 12. Decisions of the designer (the owner did not decide these)

1. The token is in a header and in `localStorage`, not in a cookie (section 5). The owner selected "a new token at each
   start"; the option text named a cookie.
2. The token guards each API request, reads included.
3. The first line of `ui` changes: it has the token. Scripts that read the port from it still can.
4. The progress comes from the present result files. The agent changes only for the stop (decision 16).
5. A lock file shows a run in progress. No heartbeat file and no state file.
6. A stop is a file (`stop-request`). It works for a run of each process.
7. A stopped run is a finished run with reports: ERROR in the files for the scenario in work and for the scenarios
   after it. The pages show the run as `Stopped`, and these scenarios keep their last status of the run before.
8. On Windows, Ctrl+C on `ui` ends `ui` only, and the run goes on (changed on 2026-12-01, F-31). On macOS and Linux (not
   tested), it ends the run as Ctrl+C on `run` does today: no report, the run shows `No result`. The server adds no
   stop of its own. An end of the server process alone does not stop the run.
9. The stream always sends the full state. One thread serves all streams. The limit is 16.
10. `Stop run` asks in place before it stops.
11. No stream on Home, Runs and Overview. No banner in the top bar.
12. The output of the child CLI goes to `cli-output.log`, and shows only for a run without a result.
13. No forced stop from the UI.
14. The CLI writes `job-progress.json` in a session run, so the page knows the verdict of an application that ended
    without a result file.
15. Old runs are deleted only after a run that has a result. The names come from the newest run that has a result.
16. The gentle stop starts after the step in work, not after the scenario in work. The owner asked for a gentle stop;
    the designer selected this variant. The CLI uses force only when the application does not end in its limit.

## 13. Left to the builder

- Class names, the JSON field names that this document does not give, and the HTTP details of the stream.
- Where in `Main` and `SuiteRunner` the lock and the stop check go.
- The form of the seam for the child start.
- The look of `Running` and `Waiting` inside the present tokens, and the exact texts that this document does not give.
- The Vite dev proxy for the event stream and the token.

## 14. Not confirmed

- The JDK `HttpServer` lets another thread write to an exchange after the handler returned. From the documentation of
  `HttpExchange`, not tested. If not, the stream needs its own threads.
- A shared `tryLock` of a reader against the exclusive lock of the CLI on Windows and on macOS. Not tested.
- Ctrl+C in the terminal of `ui` also reaches the child CLI (macOS, Linux; on Windows it does not, F-31), and the child then writes no
  report. From the code (`SuiteRunner.run` and its shutdown hook), not tested.
- `java.class.path` as the class path of the child when `ui` runs from `java -jar`. Not tested.
- `EventSource` with a token in the address through the Vite dev proxy. Not tested.
- `p2.product` does not stop Equinox when its windows close: a stop there goes to stage 2 of `AppStopper`
  (`docs/wp-05-windows-report.md`). A gentle stop on a product with the hardware simulator is not tested.
- How fast `currentStep` shows for a very short step: the stream reads each 500 ms, so a step under 500 ms can be missed.
