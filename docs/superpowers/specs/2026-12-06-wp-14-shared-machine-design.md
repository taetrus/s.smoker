# WP-14 Web UI, part 5: one shared machine for people and pipelines — design

Date: 2026-12-06. Requirements: new, R-73 to R-77 (section 2).
Source: `docs/development-plan.md` (WP-14) and the conversation with the owner of 2026-12-06.
Base designs: `docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md` (WP-10),
`docs/superpowers/specs/2026-11-30-wp-11-run-from-ui-design.md` (WP-11),
`docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md` (WP-13) and
`docs/superpowers/specs/2026-12-05-wp-16-web-ui-redesign-design.md` (WP-16). This document changes only what it names.

Facts in this document come from the code on `master` c63cef6, read on 2026-12-06.
Nothing in this document is built or tested. Section 19 lists what is not confirmed.
A reviewer read the document against the code on 2026-12-06; its findings are in the text.
The owner approved the document on 2026-12-06.

## 1. Intent

The plan gave WP-14 one line: "One page that collects the results of many PCs and of CI."
The owner changed the content on 2026-12-06:

- The end state is one shared Windows machine with the tool. People record and run scenarios there. A pipeline runs
  scenarios there. The team reads the results in one place.
- The end state can come in steps. An install for one person is sufficient now.
- This step must give one thing: a pipeline can run the scenarios.

So WP-14 is not a page that collects results from many PCs. All results are made on one machine, in the session
folders on its disk, so they need no transport. WP-14 makes that machine safe and useful for two kinds of users at
the same time: a person at the web UI and a pipeline job at a command line.

The owner decided (2026-12-06):

1. The CI runner is on the shared machine. The job calls `run --session` there.
2. The scenarios and the goldens of a product live in one session folder on the disk of the shared machine.
3. A job that finds the machine busy waits, up to a limit.
4. The pipeline tests a build at a fixed place. A person can choose a build in the UI.
5. The commands keep the rule "one application at a time", not the UI server (section 4, part 1, approach A).
6. A run names its build with one token `{build}` in the suite file (section 4, part 2, approach A).
7. The rule "one application at a time" covers the whole machine, not one session (section 4, part 3).
   Reason: the applications are full screen and always on top, so two of them disturb each other.

Four gaps of the code on `master` make the work:

- The rule "one application at a time" exists only in the UI server, where it covers each listed session of the PC
  (`UiRuns.runPart`, `UiRecord.recordPart`). `run --session` from a command line tests only the lock of its own run
  folder (`Main.runSession`). A job that starts while a person records or runs would start a second application.
- `suite.json` has one fixed `app` command. `run --session` has no option that names the application.
- No result file records who started a run.
- The run folder of a session is outside the checkout folder of a job. A pipeline can keep only files of its own
  folder as artifacts.

## 2. Goals, non-goals, anti-goals

Goals (new requirements):

| ID | Priority | Requirement | Criterion |
|---|---|---|---|
| R-73 | M | At most one application of a session run or of a session recording shall operate at a time on the machine, for each starter: the UI, a command line, a pipeline job. | Two `run --session` commands that start at the same moment: one runs, the other gives exit code 3. `run --session` during a recording, of the same session and of another session, gives exit code 3 and starts no application. |
| R-74 | M | `run --session --wait <s>` shall wait while the machine is busy and shall run when it is free. After the limit it shall end with exit code 3. The UI shall show a job that waits. | A job that starts during a recording shows in the UI within 5 s. After the end of the recording the job runs. With a limit of 1 s the job gives exit code 3. |
| R-75 | M | A run and a recording shall be able to name the build under test: a default in `session.json`, the option `--build`, and a list in the UI. | A run from the UI with a build from the list starts the application of that build folder. A job without `--build` starts the default build. |
| R-76 | S | Each run shall record its origin and its build. The run list and the run details shall show them. | The run of a job shows the text of `--origin`. A run from the UI shows `UI`. |
| R-77 | M | A job shall get the result files of its run in a folder of its own, and the exit code shall tell "busy" apart from "failed". | After `run --session --copy-to <folder>`, `<folder>/junit.xml` and `<folder>/report.html` exist. Exit code 3 means that no application started. |

Non-goals:

- Access to the UI from another PC. The server binds `127.0.0.1` only, as today. No login, no users.
- A page that collects results from many PCs. A transport of results between machines.
- Scenarios that follow a branch of the product. Git functions in the UI.
- A queue with an order. The UI cannot cancel a job that waits.
- A change of `report --merge` or of the matrix report.
- A rule for two Windows users or for two home folders of the tool (section 5.4).
- A change to the agent.

Anti-goals (a result that has one of these is a failure):

- A job stops the recording or the run of a person.
- A pipeline is red with exit code 1 or 2 when the cause is a busy machine.
- A request of the browser that starts a run or a recording names its build with a path.
- A job needs a running `ui` to operate.
- The server writes a file of a session without a request of the user.

## 3. Constraints

- All hard constraints of `CLAUDE.md` apply: Java 8 source level, no new runtime dependency, `Locale.ROOT`, no password text.
- The agent does not change. The agent gets no socket and reads no path from a control file.
- The server starts a child process only when the user asks for it.
- `runs/` and `record/` belong to the tool. Each file has one writer. A reader opens a file only for the time of one read.
- The Java lock of a file is mandatory on Windows: another process cannot read the locked bytes. So a file that
  holds data and a file that holds a lock are two files (from the Java documentation; not tested here).
- A session without the new fields and a suite without the token behave as today. An old run folder shows as today.
- The API stays below `/api/v1`. Each new field of an answer is optional for the page.
- The UI texts are English. The pages use the tokens of `DESIGN.md`; no new component library.

## 4. Approaches

### Part 1: who keeps "one application at a time" and the wait

**A. The commands keep it. Selected (owner, 2026-12-06).** `run --session` and `record --session` take one lock file
before they start an application. `--wait` waits for that lock. The UI server starts the same commands as today, so
its runs and recordings obey the same lock. A job works when no `ui` operates. Two jobs cannot start together. The
server only reads who holds the lock and who waits.

**B. The UI server keeps it.** The job calls a new client command that asks the server on `127.0.0.1` to start the
run, and the server keeps a queue. One owner of the queue. Cost: a pipeline fails when nobody started `ui` on the
desktop, and the job needs the start token from a file. Rejected.

**C. No new lock: the job polls the run locks of today.** Smallest change. Cost: two starters that poll at the
same moment both start. Rejected.

### Part 2: how a run names its build

**A. One token `{build}` in `suite.json`. Selected (owner, 2026-12-06).** `session.json` gets a default build folder
and an optional folder that holds builds. The command line accepts each folder. The UI offers the default and the
subfolders of the builds folder. Each run records its build.

**B. General variables** (`--set name=value`, each token declared in the session, one field for each in the UI). More
flexible. Cost: more UI and more checks, and no need for a second variable is known. Rejected.

**C. No mechanism.** A person replaces the files of the fixed folder by hand. It does not meet "a build they can
choose", and a copy during a run fails on Windows. Rejected.

### Part 3: how far the rule reaches

**A. The whole machine. Selected (owner, 2026-12-06).** One lock in the home folder of the tool. A job of product A
waits while a person records product B. It is the rule that the UI server has today, so the pages change little.
Cost: the machine does one thing at a time; a recording that nobody ends holds the jobs of all products until their
limit.

**B. One session.** Each product has its own lock, and two products operate at the same time. Cost: two full-screen
applications share one desktop, and the server and the run control must change from "this PC" to "this session".
Rejected.

**C. Mixed.** The commands lock one session, the UI keeps the PC rule. The rule has two meanings. Rejected.

## 5. Machine lock (R-73)

### 5.1 The home folder and the file

The home folder of the tool is the folder of `ui --home`: `<user home>/.smoker` by default. It holds
`sessions.json`, `settings.json` and `undo/` today.

- `run --session` and `record --session` get the option `--home <folder>` with the same default. The command makes
  the folder when it does not exist.
- The lock file is `<home>/machine.lock`. It has no content. It stays after the release.
- The server starts each child with `--home <its own home>`.

### 5.2 Who takes it

| command | takes the lock | releases the lock |
|---|---|---|
| `run --session` | after the check of the options and of the suite file, before it makes the run id and the run folder | at the end of the process: after the delete of old run folders and after the copy of section 9 |
| `record --session` | after the check of the options, before it clears or makes the record folder | at the end of the process: after the `after` commands |

- The lock of `run.lock` and of `record.lock` stays as today. A command takes it after the machine lock.
  These two locks still tell the server what operates: a run (and which one) or a recording.
- The run id is made after the command has the machine lock. So the sequence of the run ids of a session is the
  sequence of the starts, also for a job that waited.
- `run --suite`, `run --scenarios` and `record` without `--session` take no lock, as today.
- The operating system releases the lock when the process ends, also after a kill.

### 5.3 A busy machine

- `run --session` without `--wait`, and `record --session`, try the lock for 2000 ms, as the run lock today
  (`Main.runSession`, `RecordSession`). The window is necessary: the server tests the lock with a shared lock for a
  moment, and a single try could meet it.
- A lock that is still held gives `run: the machine is busy` or `record: the machine is busy` on System.err and
  exit code 3. The command makes no run folder and changes no file of the record folder.
- Exit code 3 is new. It has one meaning: the machine was busy, and no application and no `before` command started.
- The texts of the server stay: `run: a run is in progress`, `run: a recording is in progress`,
  `record: a recording is in progress`, `record: a run is in progress` (section 10.4).

### 5.4 What the lock does not cover

- Two home folders. A job that gives another `--home` than `ui`, or a runner of another Windows user, has another
  lock file. The README says that the runner and `ui` operate as one Windows user with one home folder.
- An application that lives after a killed CLI process (WP-13, known limit M-4). The lock is free then, and a new run
  can start beside the old application.
- A run or a recording without `--session`.

## 6. Wait (R-74)

### 6.1 The option

`run --session <folder> --agent <jar> --wait <seconds>`

- `<seconds>` is a whole number from 0 to 86400. A wrong value gives exit code 2. `--wait 0` is the same as no `--wait`.
- `--wait` is permitted only with `--session`. `--wait` with `--run-id` gives exit code 2
  (`run: --run-id cannot be used with --wait`): the id of a job that waited must be made at its start.
- `record --session` has no `--wait`.

### 6.2 The wait

1. The command tries the machine lock for 2000 ms (5.3). When it gets the lock, it runs as without `--wait`.
2. When the lock is still held and the limit is more than 2 s, the command prints
   `run: the machine is busy; waiting at most <n> s`, makes its wait files (6.3) and tries the lock two times each second.
3. When it gets the lock, it deletes its wait files, prints `run: the machine is free after <n> s` and runs.
4. When the limit passes, it deletes its wait files, prints `run: the machine is busy` and ends with exit code 3.
   The limit counts from the start of the command. A limit below 2 s ends after the 2000 ms of step 1.

- The waiters have no order. The first one that tries after the release gets the lock. A `Run` in the UI can get the
  machine before a job that waits.
- The time limit of `--timeout` and of the scenarios does not count the wait.
- A cancel of the job by the pipeline ends the process. The wait files stay; 6.3 says who removes them.
- The stop file of a run does not exist during the wait: the run folder is not made yet.

### 6.3 Wait files

A job that waits shows itself with two files in `<home>/wait/`:

| file | writer | content |
|---|---|---|
| `wait-<token>.json` | the job, one time, through a temporary file and a move | `{ "session": "<absolute path of the session folder>", "origin": "<text>", "build": "<path>", "since": <ms>, "limitS": <n> }`; `origin` and `build` are absent when the job has none |
| `wait-<token>.lock` | the job | no content; the job holds its exclusive lock while it waits |

- `<token>` is 8 hexadecimal characters that the job makes at random.
- A reader counts a `wait-<token>.json` only when the lock of `wait-<token>.lock` is held. A pair whose lock is free
  is from a job that ended hard.
- Each `run --session` that gets the machine lock deletes the pairs whose lock is free. A delete error is ignored.
  The server deletes nothing.

## 7. Build (R-75)

### 7.1 `session.json`

A new optional field:

```json
{ "schemaVersion": 1, "name": "p2.product", "suite": "suite.json",
  "build": { "default": "D:\\apps\\p2\\current", "dir": "D:\\builds\\p2" } }
```

| field | meaning |
|---|---|
| `build.default` | the build folder of a run that names no build |
| `build.dir` | a folder; each plain subfolder is one build that the UI offers |

- Each is optional. `build` must have one of them. An unknown field in `build` is an error (`session: ...`, exit code 2).
- A relative path is relative to the session folder.
- The reader does not test that the folders exist. A job can make the default folder after the session exists.
- The Settings page writes `session.json` for `name` and `keepRuns` (`SessionEdit.change`). It changes the tree that
  it read, so the field stays. The page gets two fields, `Default build folder` and `Folder of builds` (section 11.5).

### 7.2 The token `{build}`

`suite.json` can have the token `{build}` in `app`, in `workDir`, in the `command` of each `before`, `reset` and
`after` entry, and in each `agentConfig.log` value. Example:

```json
{ "app": "\"{build}\\p2.exe\" -vmargs {agent}", "workDir": "{build}", "scenarios": ["scenarios"] }
```

- The tool replaces each `{build}` with the absolute, normalized path of the build folder, as plain text. It adds no
  quote. For a path with a space, the suite file has the quotes, as in the example.
- The token in another field (`scenarios`, `resetScenario`) is not replaced and is an error of the suite file.
- A command that starts nothing reads the suite file without a build: `lint --session`, `approve`, and the data
  views, the editor and the save of the server. For them the token stays as text and is no error.
- The Settings page refuses a `workDir` that is not absolute (`SessionEdit.change`). It shall accept a `workDir` that
  starts with `{build}`.

### 7.3 Which build a run uses

`run --session ... [--build <folder>]`, `record --session ... [--build <folder>]` and `run --suite ... [--build <folder>]`.

| the suite has `{build}` | `--build` | `build.default` | result |
|---|---|---|---|
| yes | given | any | the folder of `--build` |
| yes | not given | set | the folder of `build.default` |
| yes | not given | not set, or `run --suite` | exit code 2: `run: the suite has {build}: give --build, or set build.default in session.json` |
| no | given | any | exit code 2: `run: --build needs the token {build} in the suite file` |
| no | not given | any | as today; the run records no build |

- `--build` takes a path: absolute, or relative to the current directory.
- The build must be a folder at the time of the check, else exit code 2 (`run: the build is not a folder: <path>`).
  The check comes before the machine lock. `run --session --wait` checks it again when it has the lock.
- `record` uses the prefix `record: ` in these texts.

## 8. Origin and the result fields (R-76)

### 8.1 `--origin`

`run --session ... --origin <text>`. The text has 1 to 200 characters and no control character. A wrong text gives
exit code 2. The option is permitted only with `--session`. The tool gives the text no meaning.

- A job gives its own text, for example `pipeline 4711, a1b2c3d`.
- The server starts its child with `--origin ui`.
- A person at a command line gives none.

### 8.2 Fields

| file | new fields |
|---|---|
| `runs/<id>/job-result.json` | `origin` (absent without `--origin`), `build` (the absolute path; absent when the suite has no token) |
| `runs/<id>/job-progress.json` | the same two fields |
| `record/record.json` | `build` |
| `<home>/wait/wait-<token>.json` | `session`, `origin`, `build` (6.3) |

- `run --session` writes the first `job-progress.json` before the first `before` command. It has the two fields and
  no scenario. So the server knows the origin and the build of a run from its start.
  From the code, `SessionLive.state` reads such a file without an error (not tested).
- `job-result.json` of `run --suite --build` has `build` too.
- `report.html`, `junit.xml` and the matrix report do not change.

## 9. Result copy for a job (R-77)

`run --session ... --copy-to <folder>`

- The option is permitted only with `--session`. The path is absolute, or relative to the current directory.
- `<folder>` must not exist, or must be an empty folder, at the check of the options. Else exit code 2
  (`run: --copy-to is not an empty folder: <path>`).
- After the tool wrote the reports and deleted the old run folders, it copies each file and folder of `runs/<id>/`
  to `<folder>`, except `run.lock` and `stop-request`. It holds the machine lock during the copy.
- The copy runs for each run that made its run folder, also when the run has no result.
- A copy error prints `run: copy: <message>`. The exit code is then 2, also when the run gave 0 or 1.
- Exit code 3 makes no run folder and no copy.

Exit codes of `run --session` after WP-14:

| code | meaning |
|---|---|
| 0 | each scenario PASS (or the rules of `--strict`, as today) |
| 1 | a scenario failed, or the run was stopped |
| 2 | a wrong argument, a wrong file, a failed command of the suite, a failed copy |
| 3 | the machine was busy; no application and no command started |

## 10. Server

### 10.1 Runs and recordings from the UI

- `POST /api/v1/sessions/{id}/runs` gets an optional body field `build`: the name of one subfolder of `build.dir`.
  Absent, `null` or `""` means the default build. The server starts
  `run --session <folder> --agent <jar> --run-id <id> --home <home> --origin ui [--build <path>]`. It gives `--build`
  only for a name of the list; for the default the child reads `session.json` itself.
- `POST /api/v1/sessions/{id}/record` gets the same field and gives `--home` and `--build` to `record --session` in
  the same way.
- The server accepts a build name only when 10.2 lists it. Each other value gives 400 with `field` `build` and
  `run: the build <name> is not in the list` (or `record: ...`).
- The suite has `{build}`, the session has no `build.default` and the request has no build: 400 with `field` `build`
  and `run: choose a build`.
- The request names a build and the suite has no `{build}`: 400 with `field` `build`.
- A run child that ends with exit code 3 (another starter took the machine between the test of the server and the
  lock of the child) leaves a run folder with `cli-output.log`. The run shows as `No result` with the text of the
  log, as each child that fails today.
- A record child that ends with exit code 3 in the same way: the server cleared `record/` before it started the
  child (`UiRecord`), so the draft of the recording before is gone and the page shows `No recording.` (WP-13, known
  limit M-2). This is accepted; the README says it.

### 10.2 `GET /api/v1/sessions/{id}/builds`

```json
{ "token": true,
  "default": { "name": "current", "path": "D:\\apps\\p2\\current", "exists": true },
  "list": [ { "name": "4712", "modifiedAt": 1796563200000 }, { "name": "4711", "modifiedAt": 1796476800000 } ] }
```

- `token`: the suite file has `{build}`. When it is false, the page shows no build list.
- `default` is absent when `session.json` has no `build.default`.
- `list`: the plain subfolders of `build.dir`, the newest first (time of last change), at most 50. A name must match
  `[A-Za-z0-9._-]{1,100}` and must not be `.` or `..`; a folder with another name is not listed. The server follows
  no link. Without `build.dir`, or when the folder cannot be read, the list is empty.
- The server reads the folder at each request.

### 10.3 Session data

- The `run` part of the session detail (`GET /api/v1/sessions/{id}`), which holds `activeRun` and `activeRecord` of
  the PC today, gets `waiting`: a list of `{ "sessionId", "sessionName", "origin", "build", "since", "limitS" }` from
  the wait files of 6.3, the oldest first, at most 20. `sessionId` is absent for a session folder that is not in the
  list of the server; `sessionName` is then the name of the folder. The field is absent when nothing waits.
- The run summary and the run detail get `origin` and `build`, from `job-result.json`, else from `job-progress.json`.
- The `record` part of the session gets `build`, from `record.json`.
- `PUT /api/v1/sessions/{id}` gets the optional fields `buildDefault` and `buildDir` (strings). An empty string
  removes the field. A value with a line break gives 400. When both are removed, the server removes `build`.

### 10.4 Busy test and writes

- The test "can a run or a recording start" is as today: a run or a recording of a listed session is in progress, or
  a child of the server lives. In addition, a held machine lock without these gives the reason `machine` and the
  text `run: the machine is in use` (or `record: ...`). This is the case for a session that is not in the list of the
  server, and for the short time between the machine lock and the run lock.
- The writes of the server keep the rule of today: the server refuses a write of a session while a run or a
  recording of that session is in progress. A write of session B is permitted while session A runs. The server takes
  no lock for a write, so the short gap between its test and its write stays (WP-12, "not tested").
- `POST .../runs/{runId}/stop` stays as it is. It stops each run of the session, also the run of a job. The job then
  gets exit code 1 and `run stopped by the user` in `junit.xml`.

## 11. Pages

All changes use the components and tokens of WP-16 (`DESIGN.md`). No new route.

### 11.1 Build list

The run control of the top bar shows a select `Build` before `Run` when `GET .../builds` gives `token` true.

```
Build [ current (default) ▾ ]   [ Run ]
        current (default)
        4712
        4711
```

- The first option is the default build, when the session has one: its folder name and `(default)`.
  Without a default, the newest build is selected.
- The choice stays while the page of the session is open. A reload selects the default again.
- A default folder that does not exist shows `current (default, not found)`; `Run` then gives the error text of the child.
- The two start forms of a recording (`Record a scenario`, `Record more steps`) show the same select.
- `token` true with no default and an empty list: the select is not shown, `Run` is disabled, and the reason is
  `No build: set a build folder in Settings.`

### 11.2 Origin and build of a run

- The `Runs` panel of the workplace and the `Runs` table show the origin and the folder name of the build for each run.
  Origin `ui` shows as `UI`. A run without an origin shows no origin text.
- The run details of the run workbench get the rows `Origin` and `Build` (the full path).
- The live run workbench shows both from the start of the run.

```
20261206-131502   Passed     pipeline 4711, a1b2c3d   current
20261206-124410   2 failed   UI                       4712
20261206-101233   Passed                              current
```

### 11.3 A job that waits

One line on the workplace, on the live run workbench and on the record page of each session, while `waiting` has an
entry. The session name is a link to that session when the server lists it.

```
1 run waits for this machine: p2.product, pipeline 4711, a1b2c3d (since 13:02).
2 runs wait for this machine: p2.product, pipeline 4711, a1b2c3d; spike.master, pipeline 88, 99f0e1a.
```

- An entry without an origin shows `command line` in the place of the origin.
- The line shows within 5 s after the job starts to wait, and goes within 5 s after the wait ends.
- The line is information. It has no button.

### 11.4 A run of a job in progress

A person who opens the session during the run of a job sees the run live, as each run from a command line (WP-11).
`Run` and `Record` of each session are refused with the texts of today. `Stop run` works.
The new reason `machine` shows the text `This machine is in use.` beside the disabled `Run`.

### 11.5 Settings

The Settings page of a session gets the fields `Default build folder` and `Folder of builds`, with the hint
`A run uses the folder at the token {build} of the suite file.` The save rules of the page stay.

## 12. Use on a shared machine (README)

The README gets a section "Shared machine" with these parts. Each part that is not tested says so.

1. Layout: one folder for the tool, one session folder for each product, one default build folder, one optional
   folder of builds.
2. The runner: it must operate in the desktop of a user who is logged on, not as a Windows service. A Swing
   application needs a desktop. `ui` operates in the same desktop, as the same Windows user, with the same home folder.
3. The job. Example for GitLab with PowerShell (not tested):

```yaml
smoke:
  tags: [smoke-pc]
  script:
    - java -jar D:\smoker\smoker-cli.jar run --session D:\smoker\sessions\p2 --agent D:\smoker\smoker-agent.jar --wait 900 --origin "pipeline $env:CI_PIPELINE_ID, $env:CI_COMMIT_SHORT_SHA" --copy-to smoke-result
  artifacts:
    when: always
    paths: [smoke-result/]
    reports:
      junit: smoke-result/junit.xml
```

4. The exit codes (section 9), and that exit code 3 is "busy", not "failed".
5. `keepRuns`: the runs of jobs and of people share the list. Set the value to the number of runs that the team needs.
6. The limits: one application at a time for all products; no order of the waiters; a recording that nobody ends
   holds each job until its limit; a person can stop the run of a job; the step history mixes the builds; a start
   from the UI that loses the machine to a job at the same moment (10.1).

## 13. Hard constraints and `CLAUDE.md`

The paragraph on the web UI in `CLAUDE.md` changes in these points:

- "One application at a time" is a rule of the machine lock (`<home>/machine.lock`), for `run --session` and
  `record --session` from each starter.
- The home folder has two more entries of the tool: `machine.lock` and `wait/`. A job writes `wait/`; the server
  only reads it.
- The browser names a build of a run or of a recording by a name of the list of the server, never by a path.

## 14. Tests and the completion criterion

### 14.1 Unit tests (JUnit)

- Machine lock: one holder; a second try in the same JVM and from a child process fails after the window; the
  release frees it; a killed child frees it; a lock test of a reader during the window does not give exit code 3.
- `run --session` and `record --session`: exit code 3 and no run folder (no change of the record folder) for a held
  machine lock; the run id is made after the lock; `--home`; `--wait` with a wrong value, with `--run-id`, without
  `--session`.
- Wait: the wait files exist during the wait and are gone after it; a pair with a free lock is not counted and is
  deleted by the next run; the limit gives exit code 3 after the limit and not before.
- `SessionFile`: `build` with each field, with none, with an unknown field, with relative paths.
- `SuiteFile`: the token in each permitted field; in a field that is not permitted; a path with a space; a reader
  without a build.
- The table of 7.3, row by row, for `run --session`, `run --suite` and `record --session`.
- `--origin` and `--copy-to`: the checks, the fields in the result and the progress file, the copy without the lock
  files, a copy error gives exit code 2.
- Server: the `builds` answer (order, limit, names that are not listed, links); `POST runs` and `POST record` with a
  name of the list, a name that is not in the list, a path, `..`; the `waiting` part with a listed and an unlisted
  session; `origin` and `build` in the run data; the reason `machine`; `PUT` of the session with `buildDefault`,
  `buildDir` and a `workDir` that starts with `{build}`.

### 14.2 Vitest

The build select (default, no default, not found, no build), the body of `POST runs` and `POST record`, the origin and
build in the `Runs` panel, the `Runs` table and the run details, the wait line with one and with two entries and
without an origin, the reason `machine`, the two fields of the Settings page.

### 14.3 Integration test

`SelfTestIT#aJobWaitsForTheMachineAndUsesItsBuild` with the demo application. The session `session-shared` has a
suite with `{build}` in `app` and `workDir`, a default build folder and a `build.dir` with one more build. Each build
folder is a copy of the demo jar, so the log of the application is in the folder of the build that ran.
A second session `session-other` has a short suite without the token. `ui` and each command use one `--home`.

1. `ui` starts. `POST .../record` of `session-shared` starts a recording. `run --session session-shared` and
   `run --session session-other`, both without `--wait`, give exit code 3, `run: the machine is busy` and no run folder.
2. `run --session session-shared --wait 60 --origin "pipeline 1" --copy-to <folder>` starts. Within 5 s the `run`
   part of each of the two sessions has one `waiting` entry with the origin `pipeline 1`.
3. `POST .../record/stop`. The job runs and ends. Its `job-result.json` has the origin `pipeline 1` and the default
   build. `<folder>` has `junit.xml`, `report.html` and `job-result.json`, and no `run.lock`. `<home>/wait/` is empty.
4. `GET .../builds` gives the default and the second build. `POST .../runs` with the second build gives a run with
   the origin `ui` and that build; the log of the application is in the folder of the second build.
   `POST .../runs` with the build `..` gives 400.
5. While that run is in progress, `run --session session-other --wait 1` gives exit code 3 after 1 s or more.
6. Two `run --session --wait 60` commands, one for each session, start at the same moment while a run is in
   progress. Both run after it. The times of the two results do not overlap.

### 14.4 Check on the Windows PC

`docs/wp-14-windows-check.md` (checks Z-1 and following) on `p2.product`, with a second command line in the place of
the job. The owner records in the UI; the command line starts `run --session --wait`; the wait line shows; after
`End recording` the job runs. Two copies of `p2.product` are the default build and one build of the list. The owner
chooses the second build and runs it. The run list shows the origin and the build of each run. The folder of
`--copy-to` has `junit.xml`. Report: `docs/wp-14-windows-report.md`.

### 14.5 Completion criterion

WP-14 is complete when:

1. `mvn -B verify` and `mvn -B verify -Plocale-tr` pass on macOS, and the two jobs of the Windows workflow pass.
2. The integration test of 14.3 passes in each of them.
3. An Impeccable audit of the changed views gives no P0 and no P1 finding.
4. The check of 14.4 passes on the Windows PC.

A run from a real CI runner is not a part of the criterion. It belongs to the field phase, with WP-07 task 4
(decision 8).

## 15. Documents

- `README.md`: "Session folder" (the `build` field, the options of `run --session`, the exit codes), "Suite file"
  (the token), "Record from the UI" and "Run from the UI" (the `build` field, the origin, `--home`), "Web UI" (the
  home folder: `machine.lock`, `wait/`), a new section "Shared machine" (section 12), the `ui` requests.
- `docs/architecture.md` section 3c: the machine lock and the wait files.
- `docs/development-plan.md`: section 16.
- `CLAUDE.md`: section 13, and a state entry for WP-14.
- `PRODUCT.md`: the open decision "the central page of WP-14" is closed; the capabilities get the shared machine.
- `docs/wp-14-windows-check.md` and, after the check, `docs/wp-14-windows-report.md`.

## 16. Changes to the development plan

- Decision 13 (2026-12-06): WP-14 is not a central page that collects results. The team shares one Windows machine;
  the CI runner is on it; the scenarios of a product live in one session folder on its disk; at most one application
  operates at a time on the machine. Access to the UI from another PC is open and has no work package.
- The row WP-14 becomes "Web UI, part 5: one shared machine for people and pipelines", R-73 to R-77, with the link to
  this document.
- The rows R-73 to R-77 of section 2.
- A task list for WP-14 (the plan document gives the tasks).

## 17. Decisions of the designer (the owner did not decide these)

1. The lock file is `<home>/machine.lock`, with the option `--home` on the two commands. The run lock and the record
   lock stay as the marks of what operates.
2. Exit code 3 for a busy machine, for `run --session` and `record --session`.
3. A try window of 2000 ms for a command without `--wait` (a finding of the reviewer: a single try could meet the
   lock test of the server).
4. The run id is made after the lock, and `--wait` refuses `--run-id`.
5. A job that waits shows itself with two files in `<home>/wait/`; the server deletes none.
6. No order of the waiters, and no cancel of a waiter from the UI.
7. `--build` takes a path on the command line; a run request of the browser sends only a name of the list of the server.
8. The Settings page gets the two build fields, and it accepts a `workDir` that starts with `{build}`.
9. `--build` without the token in the suite is an error, not a warning.
10. `--origin` is free text; the server uses `ui`; a run without it shows no origin.
11. `--copy-to` copies the run folder for the job. The alternative (the job gives `--run-id` and copies the folder
    itself) is rejected: the id of a job that waited would be older than the runs that started during its wait, and
    the "last run" of the session would be wrong.
12. The choice of the build in the UI is not kept after a reload.
13. The writes of the server stay under the rule of one session and take no lock. A machine rule for writes would
    refuse an approve of product B during a run of product A.
14. A person can stop the run of a job from the UI, as each run. The result text stays `run stopped by the user`.
15. A start of a recording from the UI that loses the machine to a job leaves an empty record folder (accepted).
16. The completion criterion uses a command line as the job. A real CI runner is in the field phase.

## 18. Left to the builder

- The class that holds the machine lock and the wait files, and how `SessionRuns.lock` is used again.
- The stream (System.out or System.err) of the wait messages, and their exact text beyond the texts of this document.
- How `SuiteFile` gets the build, and how a reader without a build keeps the token.
- How the pages learn of a change of `waiting` within 5 s: the present stream of the session, or a read each few
  seconds while the page is open.
- Where the build select and the two new run fields go below 1100 px and below 760 px.
- The form of the `builds` request in `api.ts` and `types.ts`, and whether the page reads it with the session detail.
- The order of the tasks. A split into two pull requests (commands first, then server and pages) is permitted.

## 19. Not confirmed

- A CI runner that operates as a Windows service has no desktop of a user (Session 0). What a Swing application does
  there is not tested. This design gives the tool no test for it; the README only tells where the runner must operate.
- A GitLab runner on the shared machine, the example job of section 12, and `artifacts:reports:junit` with the copied
  `junit.xml`.
- The mandatory file lock on Windows for a second process that reads a locked file (the reason for two wait files).
- `SessionLive` with a progress file that has no scenario (read in the code, not run).
- The home folder of a runner: that a job and `ui` get the same `<user home>` when they operate as one Windows user.
- The time of last change of a build folder on NTFS as the order of the build list.
- A `build.dir` on a network drive.
