# s.smoker — project memory for Claude Code

Swing smoke tester. A `-javaagent` records and replays short UI scenarios in the JVM of the application,
compares semantic component snapshots with golden snapshots, and reads the application log for failures.

## Read first

1. `docs/development-plan.md` — audit findings F-01..F-35, changed requirements, work packages WP-01..WP-17 (WP-17, the failure triage agent (an experiment, no R-number), is code complete on branch `wp-17-triage-agent`, not merged, no PR yet; the home round with a real model is not run, see the state of 2026-12-13 (WP-17); WP-11 is complete, see the state of 2026-12-01; WP-12 is complete, see the state of 2026-12-02; WP-13 is complete, see the state of 2026-12-03; WP-14 (one shared machine for people and pipelines) is complete: merged in PR #56 (commit 61c7e9d, 2026-12-07), the check on the Windows PC passed on 2026-12-07 (`docs/wp-14-windows-report.md`), see the state of 2026-12-06 (WP-14); WP-15 (the running application, R-80 to R-85) is complete: the check on `p2.product` (scripted round and click round) passed on 2026-12-09 (`docs/wp-15-windows-report.md`), and the owner accepted it on 2026-12-09; PR #62, see the state of 2026-12-08 (WP-15); WP-16, the redesign of the web UI, is complete: merged in PR #49, the check of the owner passed on 2026-12-06, see the state of 2026-12-06 and decision 11; F-37 (several selected items of a list) part 1 is merged (PR #66) and part 2 is merged (PR #67); the check on Windows passed on the demo, see the state of 2026-12-09 (F-37); F-38 (scenario management: skip, run one, delete, rename, duplicate; R-88 to R-92) is merged (PR #70, commit 738dc9f; page fixes PR #71, commit 9121b53); the scripted Windows check on the demo on 2026-12-10 gave K-2 to K-13 pass and K-1 fail (one Vitest test in the full build on the PC), and the click round in Chrome on the same day passed checks 1 to 9, see the state of 2026-12-10 (F-38)). **This is the backlog.**
2. `docs/wp-01-handoff.md` — WP-01 state and the commands that operated on Windows.
3. `docs/wp-01-pilot-report.md` — WP-01 test report (pilot on Windows). Reports stay in `docs/` (decision 6).
   `docs/wp-03-windows-report.md` — WP-03 test report (Windows).
   `docs/wp-04-windows-report.md` — WP-04 test report (Windows, pilot applications).
   `docs/wp-05-windows-report.md` — WP-05 test report (Windows, pilot application).
   `docs/wp-09-windows-report.md` — WP-09 follow-up test report (Windows, pilot application).
   `docs/wp-07-windows-report.md` — WP-07 test report (Windows, pilot application, code tasks).
   `docs/wp-10-windows-check.md` — WP-10 check procedure for the owner (Windows, `p2.product`).
   `docs/wp-10-windows-report.md` — WP-10 test report (Windows, pilot application).
   `docs/wp-11-windows-check.md` — WP-11 check procedure for the owner (Windows, `p2.product`).
   `docs/wp-11-windows-report.md` — WP-11 test report (Windows, pilot application).
   `docs/wp-12-windows-check.md` — WP-12 check procedure for the owner (Windows, `p2.product`).
   `docs/wp-12-windows-report.md` — WP-12 test report (Windows, pilot application).
   `docs/wp-13-windows-check.md` — WP-13 check procedure for the owner (Windows, `p2.product`).
   `docs/wp-13-windows-report.md` — WP-13 test report (Windows, pilot application).
   `docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md` — WP-10 design (session folder, `ui` command, pages).
   `docs/superpowers/specs/2026-11-30-wp-11-run-from-ui-design.md` — WP-11 design (token, run from the UI, stop, live state, pages).
   `docs/superpowers/specs/2026-12-02-wp-12-approve-editor-names-design.md` — WP-12 design (approve, scenario editor, baseline, undo, pages).
   `docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md` — WP-13 design (record folder, `record --session`, recorder control, save, record page).
   `docs/superpowers/specs/2026-12-05-wp-16-web-ui-redesign-design.md` — WP-16 design (design system, theme switch, workplace, run and scenario workbench, record page; approved by the owner on 2026-12-05; complete). Plan: `docs/superpowers/plans/2026-12-05-wp-16-web-ui-redesign.md` (15 tasks, all done). Mockup: `2026-12-05-wp-16-web-ui-mockup.html` in the same folder.
   `docs/superpowers/specs/2026-12-07-f-35-field-ignore-rule-design.md` — F-35 design (the rule `ignore.fields`, the editor field, the button `Ignore this attribute`; section 14 lists the change during the build). Plan: `docs/superpowers/plans/2026-12-07-f-35-field-ignore-rule.md`.
   `docs/f-35-windows-check.md` — F-35 check procedure for the owner (Windows, `p2.product`; done 2026-12-07).
   `docs/f-35-windows-report.md` — F-35 test report (Windows, pilot application).
   `docs/superpowers/specs/2026-12-08-wp-15-running-application-design.md` — WP-15 design (running application: `app` commands, `agentmain` connection, `--running`, server, pages). Plan: `docs/superpowers/plans/2026-12-08-wp-15-running-application.md` (15 tasks; Tasks 0 to 13 and the integration test are done).
   `docs/wp-15-windows-check.md` — WP-15 check procedure for the owner (Windows, `p2.product`; done 2026-12-09, steps 8.3 and 12.8 corrected).
   `docs/wp-15-windows-report.md` — WP-15 test report (Windows, pilot application; scripted round and click round).
   `docs/superpowers/specs/2026-12-09-f-36-non-ascii-paths-windows-design.md` — F-36 design (paths with characters outside ASCII on Windows: `ArgCode`, `--encoded-args`, `configEncoded=`, the texts T-1 to T-6; section 14 has the spike results). Plan: `docs/superpowers/plans/2026-12-09-f-36-non-ascii-paths-windows.md`.
   `docs/f-36-windows-check.md` — F-36 check procedure for the owner (Windows, `p2.product`; done 2026-12-09, scripted round).
   `docs/f-36-windows-report.md` — F-36 test report (Windows, pilot application; scripted round through Rex in Session 0).
   `docs/superpowers/specs/2026-12-09-f-37-list-multi-select-design.md` — F-37 design (several selected items of a list: `values`, `selectedIndices`, the release rule; section "Part 2" has the table, tree and keyboard part of the second pull request).
   `docs/f-37-windows-check.md` — F-37 check procedure for the owner (Windows; done 2026-12-09 on the demo for tables, trees and keys; the list steps were not done).
   `docs/f-37-windows-report.md` — F-37 test report (Windows, demo application, real input through a scheduled task).
   `docs/superpowers/specs/2026-12-10-f-38-scenario-management-design.md` — F-38 design (`skip` and `skipReason`, the status `SKIPPED`, `run --session --only`, delete, rename and duplicate with undo; section 13 has the calls of Claude Code). Plan: `docs/superpowers/plans/2026-12-10-f-38-scenario-management.md` (10 tasks, all done).
   `docs/f-38-windows-check.md` — F-38 check procedure for the owner (Windows, demo session or a copy of the `p2.product` session; done 2026-12-10 as a scripted round, steps 1, 8 and 17 corrected).
   `docs/f-38-windows-report.md` — F-38 test report (Windows, demo application; scripted round through Rex in Session 0, and a click round in Chrome in Session 1).
   `docs/superpowers/specs/2026-12-13-wp-17-triage-agent-design.md` — WP-17 design (the tool `smoker-triage/`: `triage` and `eval`, case file, evidence check, 8 demo cases, success criterion of section 7). Plan: `docs/superpowers/plans/2026-12-13-wp-17-triage-agent.md`. Tool README: `smoker-triage/README.md`. The experiment report `docs/wp-17-triage-experiment-report.md` comes with Task 11 (the home round) and does not exist yet.
   `docs/superpowers/specs/2026-12-06-wp-14-shared-machine-design.md` — WP-14 design (machine lock, wait, build, origin, `--copy-to`; approved by the owner on 2026-12-06). Plan: `docs/superpowers/plans/2026-12-06-wp-14-shared-machine.md`.
   `docs/wp-14-windows-check.md` — WP-14 check procedure for the owner (Windows, `p2.product`).
   `docs/wp-14-windows-report.md` — WP-14 test report (Windows, pilot application).
   `docs/wp-16-windows-check.md` — WP-16 check procedure for the owner (Windows, `p2.product`).
   `docs/wp-16-windows-report.md` — WP-16 test report (Windows, pilot application).
   `PRODUCT.md` and `.impeccable/surfaces/smoker-ui-src-main-frontend.md` — product record and direction contract of the web UI (Impeccable).
4. `docs/architecture.md` — design decisions and class map of the current skeleton.
5. `docs/requirements.md` — original requirements. The development plan wins where they differ.
6. `README.md` — build and CLI usage.

## Hard constraints

- Java 8 source level. No `var`, no `List.of`, no `String.isBlank`, no `Files.readString`. Compile with `--release 8`.
- The agent jar and the CLI jar have no runtime dependency except relocated Gson (`smoker.shaded.gson`).
- The agent does no bytecode instrumentation.
- Every Swing access goes through the EDT. Never wait on an action `Runnable` directly: a modal dialog blocks it. Wait for a later ping (`Quiescence.edtResponds`).
- All case conversion uses `Locale.ROOT` (Turkish locale defect F-16).
- Each text that the tool gives to a child process, to the agent option or to an attach call is plain ASCII (U+0020 to U+007E). `ArgCode` encodes the rest: `--encoded-args` for the arguments of a CLI child, `configEncoded=` for the agent (F-36; Java on Windows loses a character that the ANSI code page cannot carry). The agent jar path cannot be encoded: `CodePage` tests it.
- Windows named `smoker.*` are the tool's own UI. Exclude them from recording and snapshots.
- Never write the text of a `JPasswordField` to a scenario, a snapshot or a report (F-19). The snapshot gives `***` or `""`.
- `Locators.resolve` and `Locators.find` must use the same class rule, `Locators.classNameOf` (F-23).
- Target applications: Swing in Equinox/OSGi, SLF4J + Logback in bundles, hardware simulator behind the UI.
- Corporate build is air-gapped behind Nexus: add no dependency without a clear need.
- Maven needs JDK 17 or later for the module `smoker-ui` (the plugin `frontend-maven-plugin` 2.0.2 needs it; from its documentation, a build on JDK 17 is not tested).
  The Java code stays at source level 8. The tests can use a JRE 8 with `-Djvm`.
- The web UI is static files in `smoker-cli.jar`. It binds `127.0.0.1` only, has no login, and shows no password (F-19).
  Each API request needs the start token (rule 6, WP-11). The server starts a child process only when the user asks for it: `run --session` for a run (`UiRuns`), `record --session` for a recording (`UiRecord`, WP-13), and the `app` commands (`app start`, `connect`, `close`, `disconnect`, `restart`) for a request of the application line (`UiApp`, WP-15). One application at a time on the machine (WP-14): the exclusive lock on `<home>/machine.lock` keeps this rule for `run --session` and `record --session` from each starter (the UI, a command line, a pipeline job). The server keeps its own tests of a listed session; the lock is the rule that holds for all.
  A running application (WP-15) holds the machine through `<home>/app/app.lock`, which the agent in the application holds. Only a job with `--running` of the owning session, `app close`, `app disconnect` and `app restart` pass it.
  The home folder of `ui` has two more entries of the tool: `machine.lock` and `wait/` (WP-14), and one more since WP-15: `app/` (`app.json`, `app.lock`, `app-output.log`, `agent.cfg`, `ack.json`). The commands write `app/`; the server writes no record and deletes nothing there, and it makes the folder and the log of its child (`cli-output.log`). A job that waits writes `wait/`; the server only reads it and deletes nothing. The browser names a build of a run or of a recording by a name of the list of the server, never by a path.
  The agent changes in two points: it reads the stop file (key `stopFile`, WP-11; also in record mode since WP-13), and in a session recording it reads `commands.jsonl` and appends `events.jsonl` in the record folder (key `controlDir`, WP-13).
  The agent changes in two more points (WP-15): it takes a call through `agentmain` (the modes `idle`, `leave`, `stop`, and a job with `stay`), and it holds the application lock. With `stay` it never ends the JVM, and it removes all that a job installed. It loads no AWT class and does not wait for the EDT in the modes `idle`, `leave` and `stop`.
  The tool never ends an application that the user started, except in `app restart`. It never kills a process for the time limit of a job in the running application. The force stop of `app close` and `app restart` uses `ProcessIds` only: it refuses pid 1 or lower, its own process and each ancestor (the tree of pid 1 holds all processes of the user; two test runs on 2026-12-08 stopped it). A test record or fake uses `Long.MAX_VALUE` or the pid of a process that the test started, never pid 0 or 1 or a real pid.
  The browser names a process by a process id of the list of the server. The `app` commands need a JDK 17 or later as the Java of the tool (module `jdk.attach`); `com.sun.tools.attach` and `ProcessHandle` are called through reflection (Java 8 source level).
  The agent gets no socket. The path of each configuration file comes from the JVM (the option of `-javaagent` or the argument of the attach call). The agent reads no path and no command line from a control file. No control thread of the agent waits for the EDT.
  `runs/` and `record/` of a session are folders that belong to the tool and are not for Git. Each file of `record/` has one writer; a reader opens a file only for the time of one read.
  The server writes scenario, golden and baseline files only on a request of the user (`POST` or `PUT`, WP-12; `DELETE` of a scenario and the suite file since F-38), never while a run of the session is in progress.
  The `Save` of a recording writes the scenario, golden and lint files with the rules of WP-12 (WP-13). While a recording of the session is in progress, the server refuses each other write of the session.
  Before each write it copies the old bytes to the undo store in the home folder of `ui` (`<home>/undo/`), not into the session folder.
  The user settings (the theme, WP-16) are `<home>/settings.json`; `PUT /api/v1/settings` writes it, and the server sets `data-theme` on `<html>` of `index.html`. `settings.json` has no undo copy; the server writes it only on a request of the user (`PUT`).

## Commands

```bash
mvn -B package                         # build all modules, run the unit tests
mvn -B verify                          # also the integration test smoker-it (macOS / Windows / Linux with a display)
xvfb-run -a mvn -B verify              # Linux, no display
mvn -B verify -Plocale-tr              # all tests in tr_TR (F-16)
(cd smoker-ui/src/main/frontend && npm run build)   # UI only: type check, Vitest, Vite build (needs Node.js on the PATH; the Maven build has its own copy in smoker-ui/target/node)
java -jar smoker-cli/target/smoker-cli.jar ui --no-open --port 0 --home <folder> [--session <folder>]   # the UI server; Ctrl+C ends it
java -jar smoker-cli/target/smoker-cli.jar app start|connect|close|disconnect|restart|list --home <folder> ...   # the running application (WP-15; needs a JDK 17 or later)
java -jar smoker-cli/target/smoker-cli.jar run --session <folder> --agent <jar> --running   # a job in it; also record --session ... --running
```

Windows (PowerShell 5.1): put each `-D` argument in quotes, for example `"-Djvm=C:\Program Files\Java\jdk1.8.0_341\bin\java.exe"`.
For the CLI, write each inner quote of `--app` as `\"` and enclose the value in single quotes. `!` in Claude Code runs Git Bash, not PowerShell.

`SelfTestIT` expects run1 NO_GOLDEN, run2 PASS, run3 FAIL with `CHANGED [#demo.frame]/#demo.lang`,
run4 `empty-name` ERROR (s001 FAIL on the log hit, s002 ERROR on the exception thrown by the action) and `hang` HANG.
It also checks the WP-02 criterion on `table.json`: scenario under 80 lines, golden under 150 lines, an extra unnamed
panel gives PASS (modes `all` and `named`), a wrong cell gives FAIL.
It checks the WP-03 criterion on `wait.json`: run1 s001 PASS without a snapshot, s002 NO_GOLDEN; after `approve` PASS.
`wait-timeout`: s002 FAIL with the last value `waiting…`.
It checks the WP-04 criterion with `-Ddemo.logPanel=true` (`scenarios-log/`): `log.json` s001 FAIL with one `file:demo.log` hit
of 40 `\tat` lines, s002 no hit, s003 FAIL with one `stderr` hit; `exit.json` gives ERROR, `currentStep` s001, CLI exit code 1.
With `-Ddemo.equinoxError=true`, `greet.json` gives FAIL of `startup` with 4 `stdout` hits. `approve` without `run-result.json` gives exit code 2.
It checks the WP-05 criterion with `run --suite` (suite files written at run time from `smoker-demo/suite/`, `screenshots` off):
20 copies of a short scenario and a reset scenario give NO_GOLDEN, then PASS, `applicationStarts` 1 and `application starts: 1`.
Scenario `a` (leaves a name) before `b` (golden of an empty name) gives `b` PASS with attempts 2, the note
`failed in a shared JVM, passed in a new JVM`, `applicationStarts` 2 and the folder `b.shared`.
With `DemoSimulator` (`-Ddemo.simPort`), suite `[sim-a, bad, sim-b]`: `before` starts it, the `reset` command resets it,
`sim-a` PASS, `bad` FAIL with attempts 2 and `failed in a shared JVM and in a new JVM`, `sim-b` PASS with attempts 1,
`applicationStarts` 3, exit code 1, the `after` marker exists and the port is closed.
A `before` command with exit code 1 gives exit code 2, no `agent-1.cfg`, and the `after` marker exists.
It checks the WP-06 criterion (R-20a) with `-Ddemo.recorderPanel=true` (`scenarios-recorder/recorder.json`, 9 steps in the groups
Tree, Table and Spinner): run1 NO_GOLDEN for s001 to s009, `approve`, run2 PASS with three `<tr class='group'>` rows in `report.html`.
The golden has `demo.picked` `opened Main.java` (s002) and `menu docs` (s004), `demo.total` `total 10` (s005) and `total 0` (s008),
and `selectedIndex` 2 for `demo.tree` (s001). A copy with the value `9` in s005 gives FAIL with a `demo.total` difference.
`scenarios-failing-recorder/bad-cell.json` gives ERROR `the cell editor refused the value "abc"`.
It checks the WP-07 criterion (R-41, R-42) with `matrixReportJoinsTwoJobs`: two `run --label` jobs (`a`, `b`) of `greet.json` give PASS and each has
`job-result.json` with its label. Three `report --merge a b --history h.json --run-id 1..3` runs give one `report.html` with the columns `a` and `b`,
links to `../a/report.html#...` and `../b/report.html#...`, the header `Last 20 runs: a`, three runs in `h.json` and the letters `PPP` for step s001.
It checks R-34 with `-Ddemo.localePanel=true` (`scenarios-locale/locale.json`) in `localeAndTimeZoneFromTheConfiguration`: with `--locale en-US --timeZone UTC`
run1 PASS (result fields `en-US` and `UTC`, no warning) and run2 PASS on a JVM with `tr_TR` and `Europe/Istanbul`. Without the keys, a `tr_TR` JVM gives FAIL
(difference on `demo.localeText`). `--locale tr-TR --timeZone Europe/Istanbul` on a PC with `en-US` gives FAIL. The time zone `Mars/Phobos` gives exit code 1
with job status ERROR (`app exit code 2`) and `[smoker] fatal:` in `app-output.log`. `--windowSize big` gives exit code 2.
It checks R-40a with `checkReleaseFindsTheAgentOption`: an `eclipse.ini` with `-javaagent:<agent jar>=config=x.cfg` gives exit code 1 and
`eclipse.ini:3: -javaagent:`; the same file without the line gives exit code 0 and `1 file(s) checked, no agent option`.
It checks R-41 (lint baseline) with `lintBaselineFailsOnlyForANewResult` on `notes.json`: `lint --write-baseline` gives exit code 0; `lint --baseline`
with the same results gives exit code 0 and `0 new, 0 baseline entries not found`; with one entry removed it gives exit code 1 and `1 new`.
It checks the WP-10 criterion (R-50 to R-53) with `sessionKeepsRunsAndTheUiShowsThem` (session folder `session-demo` from `suite/short.json`).
`run --session` gives NO_GOLDEN. `approve` and a second `run --session` give PASS.
`runs/` has two folders, and each `job-result.json` has `"dir": "short"`. `lint --session` gives exit code 0.
`ui --port 0 --no-open` prints the port. `GET /api/v1/sessions` shows the session `demo` with the last status PASS.
The step `s001` has two history entries. `GET /` and `GET /sessions/x/runs` give the same page with `id="root"`.
`Host: example.org` gives 403. A `DELETE` with a wrong `Origin` gives 403. A `DELETE` with the own `Origin` gives 204 and keeps the folder.
With `keepRuns` 1, a third run leaves one folder in `runs/`: the newest.
It checks the WP-11 criterion (R-54 to R-57) with `uiStartsARunShowsItLiveAndStopsIt` (session `session-live`: `short.json`, `wait.json` with `-Ddemo.queryDelayMs=5000`, `xtail.json` after it, an `after` marker, `-Ddemo.holdLock`).
`ui --agent` prints `ui: http://127.0.0.1:<port>/?token=<32 hex>`; `GET /api/v1/sessions` without the token gives 401.
`POST .../runs` gives 201 and the folder `runs/<id>/`; a second `POST` at once gives 409 `run: a run is in progress`.
The stream gives a `state` with a scenario `running` and a `currentStep`, then `end`. The result has NO_GOLDEN for the three scenarios, `run.lock` is free and `job-progress.json` is gone.
A second run gets `POST .../stop` while `wait` has one finished step: 202; the application output has `stop request; stopping the application`;
`wait` has ERROR with `run stopped by the user` and the finished step `s001`; `junit.xml` shows the two errors of `wait` and `xtail` (F-30); `xtail` did not run and has ERROR with `not run: the run was stopped`; `job-result.json` has `"stopped": true`; the `after` marker exists; `GET .../runs` gives `stopped`;
`GET .../scenarios` still gives NO_GOLDEN (the status of the run before) for each scenario.
A third run from the command line (`run --session`) shows `running` in `GET .../runs`; its stream gives a `state` and `end`; its statuses equal those of the first run.
The demo application holds an exclusive lock on `app.lock` while its JVM lives (`-Ddemo.holdLock`). The test sees with `tryLock` that it is held while a scenario is in work (runs 1, 2 and 3) and free within 30 s after the end of each run.
The clean-up of the test (in `finally`) asks each run without a result to stop, waits, kills its own CLI process if it lives, and ends `ui`.
It checks the WP-12 criterion (R-59 to R-62) with `uiApprovesEditsAndWritesTheBaseline` (session `session-edit` with a copy of `greet.json`, no golden, each run with `POST .../runs`).
Run 1 gives NO_GOLDEN; the approve state is `open` with 5 steps; `approve` with `{}` gives 5 ids and the golden file; the state is then `done`. Run 2 gives PASS; the approve of run 1 gives 409 `a newer run of this scenario exists`.
`GET .../edit` gives a `version` of 64 hex characters. A dry run with the value `Ada` in `s001` gives `goldenRemoved` `["s001"]` and changes no byte; the save gives `saved` true and removes the golden of `s001`.
The old `version` gives 409 `the file changed on the disk`; `matches` `(` in a new `WAIT_FOR` step gives 400 with the field `matches`. The approve of run 2 gives 409 `the scenario changed after this run`.
Run 3 gives NO_GOLDEN for `s001`; after the approve, run 4 gives PASS. `components?before=s004` gives `source` `golden`, `step` `s003` and `demo.greet`; a new `CLICK` on it after `s003` gets the id `s006`.
Run 5 gives NO_GOLDEN for `s006`, and `s004` and `s005` need an approve too; after the approve of `s006` and then of `s004` and `s005`, run 6 gives PASS.
The undo of the scenario puts back the bytes of the golden file before the last approve. `POST .../names/baseline` writes the bytes of `lint --session --write-baseline`; its undo deletes the file.
It checks the WP-13 criterion (R-63 to R-66) with `uiRecordsAScenarioAndItsRunPasses` (session `session-record`, an empty `scenarios` folder entry, `before` and `after` markers, `-Ddemo.holdLock`, and the test input `-Ddemo.inputFile`).
`POST .../record` with `newScenario` `rec-greet` gives 201; a second `POST .../record` gives 409 `record: a recording is in progress`, and `POST .../runs` gives 409 `run: a recording is in progress`.
The stream gives `phase` `ready` with `recording` false and no step; the `before` marker exists. After `record`, the input `type demo.name Ada` and `click demo.greet` give `SET_TEXT` and `CLICK`, each with `golden` `ok`.
A `rename` shows in the state; the `preview` of the click names `demo.result`. `waitFor` on and `click demo.result` give `waitForForm`, and `picked.values.text` has `Ada`; `addWaitFor` with `matches` `(` gives 409 with `field` `matches`;
the right regex gives a third step `WAIT_FOR` with `golden` `ok`, and the click step gets `beforeWait`. The scenario folder is empty before `POST .../record/save`; the save gives 200 with 3 steps and the scenario, golden and lint files.
A new `ui` with the same home gives `inProgress` true and the three steps, and a `rename` passes (R-66). `POST .../record/stop` gives 202 and the stream `end`; `record.lock` is free, `app.lock` is free within 30 s, the `after` marker exists, `record-result.json` has `stopRequested` true and `forced` false.
`POST .../runs` gives PASS for `rec-greet`; the scenario file has the three steps of the save, without the `rename` after it. `POST .../record` with `scenario` gives `ready` with the three steps; one more click, a save (4 steps) and the end;
the undo of the scenario puts back the bytes of the scenario file and of the golden file of the first save.
It checks the WP-14 criterion (R-73 to R-77) with `aJobWaitsForTheMachineAndUsesItsBuild` (session `session-shared` with `{build}` in `app`, `workDir` and the agent log, a default build and a `build.dir` with the build `second`, each a copy of `smoker-demo.jar`; session `session-other` without the token; one `--home`; `-Ddemo.queryDelayMs=25000` for the run of step 4).
A recording holds the machine: `run --session` of both sessions without `--wait` gives exit code 3, `run: the machine is busy` and no run folder. A job with `--wait 60 --origin "pipeline 1" --copy-to` gives one `run.waiting` entry with that origin in both sessions (the test polls up to 30 s, not 5 s).
After the end of the recording the job gives exit code 0; `job-result.json` has the origin and the default build; the copy has `junit.xml`, `report.html` and `job-result.json` and no `run.lock`; `<home>/wait` is empty; `demo.log` is in the default build folder.
`GET .../builds` gives `token` true, the default and `second`; `POST .../runs` with the build `..` gives 400 and with `second` gives 201 (origin `ui`, the log in the folder of `second`). `run --session other --wait 1` during that run gives exit code 3 after 1 s or more.
Two jobs with `--wait 120`, one for each session, start during that run and both show as waiting; both give exit code 0, start at or after the end of the run, and their intervals do not overlap.
It checks the WP-15 criterion (R-80 to R-85) with `aRunningApplicationServesJobsAndHoldsTheMachine` (home folder `home Çağrı Ö`; the CLI and `ui` run on the JDK of Maven (`smoker.toolJava`), the demo on the Java of `-Djvm`; session `demo` with the markers, `-Ddemo.holdLock`, `-Ddemo.inputFile`, `-Ddemo.pidFile`, a reset scenario; session `other`). A demo that the test starts without the agent is connected (`app list` has its id, `app.json` `connected` with the Java version of the demo). A fresh `run --session` of each session gives exit code 3 and no run folder. `run --session --running` gives NO_GOLDEN; after `approve` PASS, `applicationStarts` 0, `"application": "connected"`, the step `reset` and no `startup`; the demo holds its lock. A log-hit scenario gives one hit in each of two runs. A wrong golden in the first scenario gives FAIL with the note `ran in a running application`, and the second scenario PASS. A recording through the server gives the phases `resetting` then `ready`, one `SET_TEXT` step, a save and `record-result.json` with `left` true; the demo lives. `app disconnect` frees `app.lock`, deletes `app.json`, leaves the demo alive with no exception, and `run --session` of `other` starts a fresh application. After `app start`, the `before` marker exists, two runs and a run from the UI pass in the started application, and `GET /api/v1/app` gives `running`, `started`. A job `--wait 60` of `other` shows as waiting and runs after `app close` (the demo lock is free, the `after` marker exists, `app.json` is gone). `app restart` of a started and of a connected application gives a new process id, the markers again and (connected) the end of the process of the test; a run passes. After the demo ended itself (`click demo.exit` through the input file), `GET /api/v1/app` gives `ended`, and `run --session` of `other` prints the clean-up line, writes the `after` marker and gives its result. The test stops only the demo processes that it holds, its CLI processes and its `ui`; the tool stops the rest (`app close`).
It checks the F-36 criterion (R-86) with `aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi` (session folder `oturum Çağrı Ö Š`, home folder `ev Çağrı Ö`): `run --session` through `ArgCode.encodeArgs` gives NO_GOLDEN, after `approve` PASS; `ui` with that home and `POST .../runs` give PASS; the output has `configEncoded=` and no `warning: app:` line; the `app` command has a relative `-Ddemo.log`, because no word of the suite command may hold the folder. The IT has no assertion on `config=` of an ASCII session (the unit tests `AgentOptionTest` and `AgentCallTest` cover it). Its failing run on the old code is the Windows CI (not run yet). Not run: the test against the old code on macOS.
It checks the F-35 criterion (R-78) in the greet test: a copy of the changed scenario with the field rules `text` and `selectedIndex` of `#demo\\.lang$`, `text` of `#demo\\.result$` and `cells` of `#demo\\.table$` gives PASS (run exit code 0); the same copy without the rules gives FAIL with `CHANGED [#demo.frame]/#demo.lang` `.text`. The request `.../ignore` is tested in `UiApiTest`, not in the IT.
It checks the F-38 criterion (R-88 to R-92) with `scenarioManagementSkipsRunsOneAndUndoes` (session `session-manage` from `suite/short.json`: `asleep` with root `skip` and `skipReason` `known failure`, `partial` with `s002` skipped (`fails until fixed`), `third`; the suite names each file).
Run 1 gives exit code 0 and `scenario 'asleep' SKIPPED (known failure)`; `approve` of `partial` writes no golden for `s002`. Run 2 gives exit code 0, `asleep` SKIPPED with `skipReason`, `partial` PASS with `skippedSteps` 1 and `s002` SKIPPED, `third` PASS, `skipped` 1, no `only`, `s002 SKIPPED (fails until fixed)` in the application output, `<skipped message="known failure"/>` and `<skipped message="fails until fixed"/>` in `junit.xml`, `Passed, 2 skipped` and `Skipped: known failure` in `report.html`.
`--only nope` gives exit code 2, `run: no scenario nope in the suite` and no run folder; `--only partial` gives one scenario folder and `"only": ["partial"]`; `GET .../scenarios` keeps `asleep` SKIPPED and `third` PASS; `GET .../runs` has `only` for that run.
Through `ui`: a duplicate of `third` as `third-copy` gives 201, `suiteChanged` true, the copied golden, `name` `third-copy` and the file entry after `third`; a run with `{"only": ["third-copy"]}` gives one folder and PASS; the undo deletes the copy and puts back the bytes of `suite.json`.
A rename of `third` to `renamed` moves the files, sets `name` and changes the file entry; `scenarioFilesUndo.what` is `rename`; the undo gives `key` `third` and the bytes of `third.json`, `third.golden.json` and `suite.json`.
A delete of `partial` removes the files and the entry; `scenarioFilesUndo` is `delete` `partial`; the undo gives `key` `partial`, the bytes back and no `scenarioFilesUndo`. `PUT .../third/skip` sets `skip` and `skipReason` `later`; the scenario undo puts back the bytes. A `DELETE` directly after a `POST .../runs` gives 409 `delete: a run of this session is in progress` and changes no byte.
Run `mvn -B verify` and `mvn -B verify -Plocale-tr`
after every change to `smoker-agent` or `smoker-core`.

## State on 2026-12-13 (WP-17)

- WP-17 (failure triage agent; an experiment, no R-number) is code complete on branch `wp-17-triage-agent`. Not merged, no PR yet. Tasks 1 to 10 of the plan are done. Task 11 (the paid home round with a real model) has not run.
  Design: `docs/superpowers/specs/2026-12-13-wp-17-triage-agent-design.md`. Plan: `docs/superpowers/plans/2026-12-13-wp-17-triage-agent.md`. Tool README: `smoker-triage/README.md`.
- Built: the folder `smoker-triage/` (TypeScript, ES modules, Node.js v26.13.1, one runtime dependency `@anthropic-ai/claude-agent-sdk` 0.3.346). It is not a module of `pom.xml`, not in the two jars and not in the Windows workflow. No Java module changed.
  `triage` (start test, case selection, change files, case file, one model call for each case, quote check, `triage.json` and `triage.md`), `eval` (scores the 8 cases, `eval-table-<mode>.md`, `eval-result-<mode>.json`), `make-cases` (`src/scripts/`), the modes `agent` and `single`.
  The agent has `Read`, `Grep` and `Glob` only, `settingSources: []`, `strictMcpConfig`, and a `PreToolUse` hook that denies a path outside the three roots. The tool writes only under `--out`.
  README sections "Failure triage (experiment, WP-17)"; `docs/architecture.md` section 3d; `docs/development-plan.md` WP-17.
- The 8 cases (`smoker-triage/cases/`, 1468 KB, 233 files, no absolute path of the machine and no `.png`): `bug-total`, `bug-exception` (REAL_BUG), `golden-label`, `golden-new-component` (GOLDEN_OUTDATED), `flaky-timeout`, `flaky-volatile` (FLAKY), `env-before`, `env-locale` (ENVIRONMENT). `make-cases` made them on macOS.
- Tests (macOS, Node.js v26.13.1): `npx tsc -p . && npx vitest run` in `smoker-triage`: 14 files, 148 tests pass. They use a fake model call. `node dist/cli.js triage` with no argument gives exit code 2 and the usage text.
  The Maven build did not run (no Java change).
- Not tested: each real model call (the option names of the SDK are checked against its type file only), `ANTHROPIC_API_KEY` at home, the gateway and the internal model, structured output through the gateway, Nexus as the package source, Windows, a product of real size, a path outside ASCII, the evaluation numbers (success criterion of the design section 7).
- Open: Task 11 (`eval --mode single` and `--mode agent`, 3 repeats, then the report `docs/wp-17-triage-experiment-report.md`), the owner check of one `REAL_BUG` report and one `GOLDEN_OUTDATED` report, the work round at the company, and a change of the system prompt after the first evaluation (it goes into the report).

## State on 2026-12-11 (action labels of the web UI)

- The owner had doubts (2026-12-11): the buttons `Start`, `Run`, `Record` and `Start recording` did not say when to use each. A look at the live `ui` (demo session, Chromium on macOS, 1280 px) found the causes: `Start recording` started the application with the recorder paused, and `Record` (a small button in the tool group of the steps) started the capture; the line `Application` said `Not running` while the application of a run or of a recording was on the screen; `Start` had no object and was below `Run`; `Run` and `Run this scenario` showed together.
- Owner decisions (2026-12-11): words and emphasis only, no change of the server or of the agent. The recorder starts paused, as before (owner, 2026-12-03).
- Built on branch `ui-action-labels`: the top bar button reads `Run all`; the line `Application` reads `Starts with each run and recording` (during a job `Started by the run` or `Started by the recording`) and its button `Start and keep running`; the two record forms have the button `Start application` (`Use running application` with a running application of the session), the name form has the line `Nothing is recorded until you click Record.`, and with a running application the question of `Record more steps` starts with `The recording uses the running application.`; on the record page the toggle `Record` or `Pause` is beside the phase text in the state line, `Record` is the primary button while the recorder is paused and nothing is unsaved, and the hint without a step follows the state.
  README sections "Recording page", "Session workplace" (the line `Application`), "Scenario workbench", and each place that names the top bar button; `DESIGN.md` (Primary); `docs/architecture.md` section 3c; the surface brief. The procedures and reports of the finished checks (`docs/*-windows-check.md`, `docs/*-windows-report.md`) and the designs keep the old labels: they describe the UI of their date.
- Tests (macOS): `npm run build` passes: Vitest 943 (61 files). New or changed tests failed on the old code first: `ApplicationLine.test.tsx` (6), `RunControl.test.tsx`, `liveRun.test.tsx` and `Workplace.test.tsx` (26), `ScenarioPanels.test.tsx` and `ScenarioWorkbench.test.tsx` (10), `Record.test.tsx` (2; the test of `Save` with unsaved changes passed on the old code). Seen in Chromium (Vite dev server before a live `ui`, demo application, light theme, 1280 px and 480 px): the workplace, the name form, the record page paused and recording, `Started by the recording`. `impeccable detect` on the 4 changed source files: `[]`.
- PR #73. Windows CI run 48746016390 (head 172ba10): `default` and `locale-tr-jre8` pass.
- Not done: the Maven build on macOS (no Java change; the local `smoker-cli.jar` still has the old pages).
- Not tested: `Started by the run`, `Use running application` and the question of `Record more steps` with a running application in a browser (Vitest only), the dark theme, a screen reader, Windows.
- Open: the record page reads `Recording <name>` and then `Recording` while the recorder records.

## State on 2026-12-10 (F-38)

- F-38 (scenario management; found by the owner on 2026-12-09, part B of the report that gave F-37; R-88 to R-92) is merged to `master` in PR #70 (commit 738dc9f, 2026-12-10). The browser check of 2026-12-10 (Chromium) found page defects; PR #71 (commit 9121b53) fixed them: the reload after a write that moves to another scenario (the line `Deleted ...` with `Take back` did not show), the open `Rename` question after a rename or a duplicate, the `Skipped` mark in the list, Enter in `Reason` of the skip question, and no `no golden` on the steps of a skipped scenario. Design: `docs/superpowers/specs/2026-12-10-f-38-scenario-management-design.md`. Plan: `docs/superpowers/plans/2026-12-10-f-38-scenario-management.md`.
- Built: `skip` and `skipReason` at the root and in a step (`Scenario`, `Step`; the reader and `ScenarioCheck` refuse a wrong type); the status `SKIPPED` (lowest; no change of the exit code); `Player` does not run a skipped step; `SuiteRunner` leaves a skipped scenario out of the launch plan and writes its `SKIPPED` result; the reset scenario cannot be skipped (`suite: the reset scenario <name> is skipped`, exit code 2; server 409);
  `job-result.json` `skipped`, `skippedSteps`, `skipReason`, `only`; `junit.xml` `<skipped message=...>` and `testsuite skipped` (all `<skipped>` elements, also NO_GOLDEN); `report.html` `Passed, <n> skipped` (or `<n> failed`, `<n> no golden` before the count); the letter `S`; `run --session --only a,b` and `only` of `POST .../runs`;
  the status of a scenario from the newest run that has it; `SessionScenarioSkip` (`PUT .../skip`); `SessionScenarioFiles` (delete, rename, duplicate, `POST .../scenario-files/undo`, `scenarioFilesUndo`; refuses the reset scenario, the last scenario, a name clash, a scenario outside the session and suite folders; a failed put-back keeps the old bytes in `<home>/undo/<session>/scenarios.kept-<ms>`); the pages (skip marks, verdict counts, `only` in the run list, `Run this scenario`, `Skip this scenario` / `Do not skip`, `More`, the undo line, the editor fields, the record page button).
  README sections "Run of some scenarios", "Scenario file" (Skip), "Statuses", "Scenario management from the UI", "Run from the UI", "Editor requests", "Undo", "Scenario editor", "Recording page"; `docs/architecture.md` class map and server writes; `docs/development-plan.md` F-38, R-88 to R-92 and the task list; `docs/f-38-windows-check.md` (K-1 to K-13).
- Tests (macOS, Maven on JDK 27, Task 10): `SelfTestIT#scenarioManagementSkipsRunsOneAndUndoes` alone passed on its first run (14.9 s). `mvn -B verify` passes: `smoker-core` 218, `smoker-agent` 620 (7 skipped), `smoker-ui` 915 (Vitest, 61 files), `smoker-cli` 1315 (8 skipped), IT 29. `mvn -B verify -Plocale-tr` passes with the same counts.
- Fix wave of the final review (2026-12-10, `.superpowers/sdd/2026-12-10-f-38-scenario-management/fix-wave-report.md`): I-1 (the live page and the summary of a run in progress know `only`), I-2 (the workplace takes each scenario of `Needs action` from the newest run that ran it; `Last run`, the Home card and `Run details` name `only`), I-3 (the Names data, `lint --session` and a baseline take each scenario from the newest run with a usable, not skipped result), I-4 (a scenario or step without a skip has no `skip` key: `Scenario.skip` and `Step.skip` are `Boolean`), I-5 and S-2 (one verdict rule for `report.html` and the run page: `<n> failed`, `<n> no golden`, `Passed`, then the skipped scenarios plus the skipped steps of the other scenarios), S-1 (the page removes the prefixes `skip`, `rename`, `duplicate`, `delete`), S-3 (`run --suite --only` gives `run: --only needs --session`), M-1 to M-5. Not corrected: M-6 to M-15 of the review (not needed before the merge).
  Tests after the fix wave (macOS, Maven on JDK 27): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 219, `smoker-agent` 621 (7 skipped), `smoker-ui` 924 (Vitest, 61 files), `smoker-cli` 1321 (8 skipped), IT 29.
- Windows CI: run 48505305689 (PR #70) and run 48517511382 (PR #71) pass.
- Windows check (2026-12-10, head 9121b53, `docs/f-38-windows-report.md`): a scripted round through Rex in Session 0 on the demo application (tool on JDK 25.0.1, application on JRE 8; requests to the API in place of clicks; no browser). K-2 to K-13 pass. K-1 fails: `RunWorkbench.test.tsx` `makes a skipped step quiet like a passed step` failed in 2 of 2 full builds on the PC (`Unable to find an accessible element with the role "navigation" and name "Steps"`; the test waits for any h1, and the loading h1 matches) and passed 2 of 2 alone; the jars came from `mvn -B package -Dskip.npm` after `tsc -b` and `vite build`. Probable cause: a test race. Corrected in the report pull request: the test waits for the step list; it passes on macOS, not run again on the PC.
  Click round (2026-12-10, 20:10 to 20:19, same head and jars, `docs/f-38-windows-report.md` section "Click round"): real clicks and keys in Chrome in Session 1 through the scheduled task `f38-exec` (approved by the owner, deleted after the round); `ui`, Chrome and the demo (JRE 8) in Session 1. Checks 1 to 9 pass: skip with `Reason` and Enter (`Skipped · known failure`, `Do not skip`), the editor step skip (`Saved. Run the session and approve the changed steps.`, `fails until fixed`), `Run` (`Passed, 2 skipped`, `beta` `3 steps · 1 skipped`), `Run this scenario` (`Run details` `ONLY gamma`, workplace `only gamma`, `Runs` panel `UI · only gamma`), duplicate, rename and delete with `Take back` (`Duplicated as "gamma-copy".`, `Renamed to "delta".`, `Deleted "beta".` at once, the hashes equal after the undo), the field refusals `the scenario gamma exists` and `the name "a b" is not valid: use 1 to 64 letters, digits, - and _`, and `Do not skip`. Differences: the head of the finished run page has no `UI · only gamma` (procedure step 10; only `Run details` names it; the live line was not seen in a 1.6 s run); Enter in an empty `Reason` skips without a reason; a skipped scenario and a scenario with no run have the same open ring in the list. Not done in this round: K-1, K-5, K-11, K-13.
  Procedure corrections: step 17 needs a folder entry in the suite (`record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.`); step 1 uses `D:\Dev` and `master`; step 8 names `3 steps` (the row counts the start or reset entry).
- Not tested: the recording page (K-13) and the run-in-progress state (K-11) in a browser on Windows, `p2.product`, a screen reader, `run --scenario` with a root skip (from the code: it runs the file), a failed put-back on a real disk.

## State on 2026-12-09 (F-37)

- F-37 (several selected items of a `JList` recorded as one item; found by the owner on 2026-12-09) part 1 is code complete on branch `f-37-list-multi-select`. Design: `docs/superpowers/specs/2026-12-09-f-37-list-multi-select-design.md`.
- Built: the recorder reads a list at `MOUSE_RELEASED` (one item `value`, more `values` with the lead last; Shift, Ctrl or Command merges into the last `SELECT` of the same list); `ActionExecutor` replays `values`; `NodeSnapshot.selectedIndices` (only for two or more items, so old goldens do not change) in `GoldenCodec`, `SnapshotDiff`, `IgnoreRules`; the `SELECT` rule of `ScenarioCheck`; the editor field `Items`. README sections "Scenario file", the snapshot of lists, "Recorder notes", "Scenario editor".
- Found: the standard Swing list moves a single selection on a drag (`BasicListUI`); a drag selects a range only in a list that does that itself.
- Tests (macOS, Maven on JDK 27): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 204, `smoker-agent` 597 (7 skipped), `smoker-ui` 884, `smoker-cli` 1259 (8 skipped), IT 28. New tests in `RecorderPlaceTest` (4; 3 failed on the old code, the fourth passed on it), `ActionExecutorPlaceTest` (4), `SnapshotTakerContentTest` (2), `SnapshotDiffTest` (2), `ScenarioCheckTest` (1), `ActionTest` (1), `StepForm.test.tsx` (1).
- Not tested: Windows, a real drag with a list of an application, the Windows CI.
- PR 1: #66, merged to `master` (squash, commit 3fc4f44, 2026-12-09). Windows CI run 48368427314 (head 1955ea7): `default` and `locale-tr-jre8` pass.
- Part 2 (owner decision 2026-12-09, second pull request): code complete on branch `f-37-part-2-table-tree-keys` (on `master` after part 1), merged in PR #67 (commit 34ebeb7, 2026-12-09). The owner (2026-12-09): the drag that selected several rows in the test was probably a table, so part 2 fixes the case of the owner.
  Built: table rows (`values`) and tree nodes (`paths`) at the release, with the selection before the press (a release that leaves the selection as it was gives no step, except a single plain click on a row, which stays a step: owner decision 2026-12-09); the check box cell (the click reads the selection when a cell edit took the release); the selection keys on a list, table or tree give `SELECT` at the key release and no `KEY` step; keys change only a step that keys made, so a click before them keeps its own step (owner decision 2026-12-09); `Action.paths`; the replay of table rows and tree paths; `selectedIndices` for tables and trees; the `SELECT` rule for `paths`; the editor field `Paths`. Design section "Built in part 2". README sections "Scenario file", the snapshot, "Recorder notes", "Scenario editor"; `docs/architecture.md` recorder table; `docs/f-37-windows-check.md` L-8 to L-11.
  Tests (macOS, Maven on JDK 27): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 206, `smoker-agent` 615 (7 skipped), `smoker-ui` 885, `smoker-cli` 1259 (8 skipped), IT 28. Windows CI run 48380539863 (head a8f0146): `default` and `locale-tr-jre8` pass. Not tested: the check on Windows (`docs/f-37-windows-check.md`), a real application.
  New tests: `RecorderPlaceTest` (13; 9 failed on the old code), `ActionExecutorPlaceTest` (4), `SnapshotTakerContentTest` (2), `ScenarioCheckTest` (1), `ActionTest` (1), `StepForm.test.tsx` (1).
- Windows check (2026-12-09, head a260ec3, `docs/f-37-windows-report.md`): the demo application with `-Ddemo.recorderPanel=true` on JRE 8, because `p2.product` has no list, table or tree. Real mouse and key input in Session 1 through the scheduled task `f37-exec` (made with the approval of the owner and deleted after the check); requests to the API of `ui` from Rex. L-1 (build in Session 1), L-6 (on a table), L-8, L-9, L-10 (table and tree) and L-11 pass; L-7 partly (the edit data only); L-2 to L-5 not done (no `JList`).
  Finding (from before F-37): in Session 0 (headless JDK 25) `StayRecordTest.tearDown` threw a `NullPointerException` after the skip in `setUp`, so the build failed there (12 errors). Corrected on 2026-12-10 (branch `fix-stay-record-teardown`: `tearDown` returns when `setUp` skipped); reproduced on macOS with `-DargLine=-Djava.awt.headless=true` (12 errors before, 6 skipped after; the whole agent module headless: 615, 402 skipped, no error). Still open: `ControlEventsTest.eventsComeInTheOrderOfSend` failed one time there (9 of 50 events in 10 s).
  Not tested: a `JList` with real input, the application where the owner found the defect, the pages in a browser.

## State on 2026-12-09 (F-36)

- F-36 (paths with characters outside ASCII on Windows; R-86, R-87) is complete: merged in PR #63 (commit ff1d636); the owner accepted the check on 2026-12-09. The check on `p2.product` passed on 2026-12-09 (head ff1d636, `docs/f-36-windows-report.md`): N-1 to N-9 pass in one scripted round through Rex in Session 0 (code page 1252, tool on JDK 25.0.1, application on JRE 8; requests to the API in place of clicks; no browser, no click in the product). Findings (no defect of the tool): console texts and logs show `?` for `ğ` and `ı` (design section 14); a product that is started by hand and stays open blocks the next run through port 8080 (close it at step 8.5). Not tested: a visible browser, code page 1254, a user name outside ASCII, a launcher that is not `java.exe`. Before the check: the Windows CI passes (run 48286068626 (head 36a5a43): `default` and `locale-tr-jre8` pass: `smoker-core` 200 (1 skipped on JRE 8), `smoker-agent` 587, `smoker-ui` 883, `smoker-cli` 1259 (23 skipped; 67 on JRE 8), IT 28 with `aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi` and the running-application IT in `home Çağrı Ö`; the earlier run 48282328195 failed in three test defects, fixed in the fix wave of the final review). Branch `f-36-non-ascii-paths`, base c857e73 for the documents. PR #63, not merged. The check on `p2.product` is done (see above).
  Design: `docs/superpowers/specs/2026-12-09-f-36-non-ascii-paths-windows-design.md` (section 12 has the owner decisions Q-1 to Q-6; section 14 has the spike). Plan: `docs/superpowers/plans/2026-12-09-f-36-non-ascii-paths-windows.md`. Procedure: `docs/f-36-windows-check.md`.
- Cause (seen in the Windows CI run 48216489684 and in the spike runs 48253779063 and 48255251391, code page 1252): the launcher of Java loses a character outside the code page (`?` on JDK 21, `Çagri` on JRE 8), and a plain agent option and attach argument lose `ğ`, `ı` and change `Š`. The spike also showed that a `-cp` folder `Çağrı Ö` does not load, and that no 8.3 short name exists on the runner.
- Built: `ArgCode` (`smoker-core`), `configEncoded=` (`AgentConfig`), `AgentCall.argument`, `Main.appCommand`, `--encoded-args` (`Main`), `UiRuns.childCommand` for `UiRuns`, `UiRecord` and `UiApp`, `CodePage` and the texts T-1 to T-6, the integration tests with `Çağrı Ö` again (`TestNames` is deleted).
  README section "Paths with characters outside ASCII". `docs/architecture.md` decision 4, section 3c and the class map. Decision 4 is also the new Hard constraint above.
- Tests (macOS, Maven on JDK 27, head c857e73): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 200, `smoker-agent` 587 (7 skipped), `smoker-ui` 883, `smoker-cli` 1256 (8 skipped), IT 28.
  New tests: `ArgCodeTest`, `AgentConfigTest`, `AgentOptionTest`, `AgentCallTest`, `AttachTest`, `EncodedArgsChildTest`, `UiRunsTest`, `UiRecordTest`, `UiAppTest`, `CodePageTest`, `MainTest`, `SuiteCommandsTest`, `SelfTestIT#aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi`.
- Windows CI run 48282328195 (head 4faaa3a): `default` and `locale-tr-jre8` failed in `smoker-cli` (`CodePageTest.theTextOfTheAgentJar`, `CodePageTest.aWordOutsideTheCodePageGivesOneWarning`, and on JRE 8 `AppCommandTest.anAgentJarThatTheCodePageCannotCarryGivesT1`). Cause: three test defects (the code page name in the text came from the PC when the test charset equalled it; a test stream in the default charset). `smoker-it` did not run. Fixed in the fix wave of the final review (`CodePage` takes the name as a parameter). Windows CI run 48286068626 (head 36a5a43) passes in both jobs, with IT 28.
- Not tested: a JRE 8 build on the Mac (the screen was locked); code page 1254; JDK 25; a JRE 8 as the Java of the tool; a launcher that is not `java.exe` (`p2.exe`); `p2.product`; the Windows UTF-8 setting.
- Limits that stay (README): an option that the user gives to `java.exe` is lost before the tool runs (three ways out); the agent jar, `smoker-cli.jar` and the JDK need a path that the code page carries; the tool warns for a word of a user command and does not change it.

## State on 2026-12-08 (WP-15)

- WP-15 (web UI, part 6: the running application; R-80 to R-85) is complete (2026-12-09). Branch `wp-15-running-application`, PR #62, not merged. The build, the integration test, the audit (2026-12-09), the final review with its fix waves and a green Windows CI (run 48221648032, head e789002) are done. The check on `p2.product` (`docs/wp-15-windows-check.md`) passed in a scripted round and a click round on 2026-12-09. The owner accepted the result on 2026-12-09, so WP-15 is complete.
- Windows check on `p2.product` (2026-12-09, head ad85c5d, `docs/wp-15-windows-report.md`): the scripted round passed. Claude Code started `ui` and the product in the owner's session (Session 1) through the scheduled task `wp14-exec`, sent the requests of the buttons to the API from Rex, and ran the jobs from Rex (Session 0).
  A-1 to A-13 show the expected result (A-1 also `mvn -B verify` on the PC: `smoker-core` 191, `smoker-agent` 576 without `RecorderToolbarFocusTest`, `smoker-ui` 883, `smoker-cli` 1228 (29 skipped), IT 27). The click round did not run: the screen of Session 1 was locked for the whole check (lock screen in each desktop screenshot, `LogonUI` and `LockApp` in Session 1).
  Click round (2026-12-09, 09:00 to 09:11, the owner unlocked the screen): real clicks through `wp14-exec` in Chrome. Seen with the exact texts: `Not running` with `Start` and `Connect…`; the `Connect…` panel and `Running · connected`; `Run` (no question) and `Run details` (`Running, connected`, `Application starts` 0); a recording with a real click (`s001 CLICK #@InputPanel.clearButton`), `Saved. 1 step, 1 golden.`, `End the recording?` with `The application stays open.`; `Disconnect? The application stays open.` and one minute of product use (no difference); `Restart` of a connected (`End this application and start it with the tool?`) and of a started application; `Close the application? The after commands run.`; `Start`. `RecorderToolbarFocusTest` alone: 7 of 7 pass.
  Accepted by the owner (2026-12-09), not a failed check: A-6, A-11 and A-13 are commands and have only the scripted round (as in WP-14); `Ended` and `Clean up` were not seen on `p2.product` (the product keeps its JVM after its windows close; the IT covers them with the demo); the application line of another session was not seen on Windows. New: after `Start` and `Restart` the window of the product opened behind Chrome.
  Findings (no defect of the tool): `applicationStarts` is in `suite-result.json`, not in `job-result.json` (procedure step 8.3); `p2.product` keeps its JVM after its windows close, so `Ended` and `Clean up` were not seen (procedure step 12.8); `app list` from Session 0 lists no process of Session 1 (README known limit "Session 0"); the window of a started product opens behind Chrome; a job in the running application took 3.06 s against 4.06 s fresh.
- Re-review of the final-review fix wave (2026-12-09), fix wave C: the tear-down of `AppCommandTest` stops a pid from the log only when it is a descendant of the test JVM, with its exact start time (N-1); the clean-up has one 5 s limit for all background processes (N-2); the text `is stopped by force` shows only when a force stop can follow (N-4); `pidStarted` needs two agreeing reads (N-5); fake pids of the tests are `Long.MAX_VALUE` values (N-6). A record without `pidStarted` gets no force stop of `pid` (README "Running application", item 8). Open: M-2 with N-3 (the state "lock held, no record" after a refused start or connect; the owner decides), I-2 (owner tests of `ProcessIds`).
  Design: `docs/superpowers/specs/2026-12-08-wp-15-running-application-design.md` (section 21 lists the changes during the build). Plan: `docs/superpowers/plans/2026-12-08-wp-15-running-application.md`. Decision 14 of `docs/development-plan.md`.
- Built: the agent takes a call through `agentmain` and `premain` (`AgentState`, `Ack`; the modes `idle`, `leave`, `stop`); a job with `stay` (`StayJob`, the reset step in place of the start, no retry in a new JVM); the removal of all that a job installed (R-85); `Attach` and `AgentCall` (attach through reflection);
  `RunningApp` and the machine rule (`app.lock`, `app.json`); `AppCommand` (`app start`, `connect`, `close`, `disconnect`, `restart`, `list`); `ProcessIds`; `run --session --running` and `record --session --running`; `UiApp` and the requests of the application line; the pages (the application line, `Connect…`, the run and record pages, `Runs`).
  README sections "Running application", "Run in the running application", "Record in the running application", the agent keys, "Shared machine" item 6, "Web UI". `docs/architecture.md` decision 3, section 3c, the class map.
- Owner decision (2026-12-08): the wait of `app close` and `app restart` for the free lock after the stop call is at most 3 x `stopTimeoutMs` and at most 30 s. Then the force stop.
- Incident (2026-12-08): a test record used pid 1, and the force stop stopped the tree of pid 1. Every process of the user on the Mac ended, two times. The owner added the guard in `ProcessIds` (pid 1 or lower, own process, ancestors) and the `NO_PID` records (`Long.MAX_VALUE`) in `AppCommandTest`. Do not weaken the guard.
  Since the final review (I-1): the force stop of `pid` needs `pidStarted` (the exact start time) in `app.json`. Open (I-2, a recommendation to the owner, no change made): `ProcessIdsTest` runs the real stop against pid 1, pid 0, pid -1, this JVM and its parent, and is safe only while the guard exists; the review advises a pure `refusal(pid)` function and a seam for the destroy call.
- Tests (macOS, Maven on JDK 27): `mvn -B verify` and `mvn -B verify -Plocale-tr` on head d88ae70 pass: `smoker-core` 191, `smoker-agent` 580 (7 skipped), `smoker-cli` 1186 (6 skipped), `smoker-ui` 877 (Vitest, 61 files), IT 27. `mvn -B verify "-Djvm=<JRE 8>"` on head 2df6fc4 passes: `smoker-core` 191 (1 skipped), `smoker-agent` 580 (7 skipped), `smoker-ui` 877, `smoker-cli` 1186 (35 skipped: the attach tests need a JDK), IT 27.
  The first JRE 8 build (after midnight) failed in 3 tests of `ApplicationLine.test.tsx`: their fixture time was fixed to 2026-12-08 and showed as `yesterday`. The fixture is now today at 13:02 (2df6fc4).
  `SelfTestIT#aRunningApplicationServesJobsAndHoldsTheMachine` alone passed 2 of 2 runs on the Maven JDK (40 s) and 2 of 2 with the demo on JRE 8 (48 to 50 s).
- Audit (Impeccable, 2026-12-09, Chromium on macOS, live `ui` at head 0e88061 with two demo sessions, the demo application started by the page, one second demo JVM for `Connect…`): score 17 of 20 (the judgment of the auditor), P0 0, P1 0, P2 3, P3 5.
  Seen: the application line none, `Closing…`, running started here, running connected (pid and name), ended with `Clean up`, running for another session (link, no button, reason `An application of the session "demo" is running.`), the reasons `A run is in progress.`, `A recording is in progress.`, `This machine is in use.`; the questions `Close`, `Disconnect`; `Connect…` with a real row (keyboard: Tab, Space, Tab, Enter connects; the focus then goes to the line) and empty; the run control `In the running application`; a run of the running application (finished and live at 480 px); `Run details` with `Application`; the record form and the recording page with the end question (dark, 1280 px); sizes 1280 px (light and dark), 480 px, 320 px (no horizontal scroll, buttons 30 px high); forced colors (emulated) with the open Connect panel.
  Measured contrast (computed styles, canvas-resolved colors): label `Application` 5.98 to 1 (light) and 6.48 to 1 (dark); state text 15.16 and 13.75 to 1; reason text 6.48 to 1 (dark); the lowest enabled text of the record page in dark is 5.90 to 1. `impeccable detect` on the 19 changed source files: `[]`; on the run page URL: one advisory `straggler` on `Run from a terminal` (from before WP-15).
  Repaired (P2, with a test): `Cancel` of the question of `Close`, `Disconnect` or `Restart` sent the focus to the page body (the key of the opener ref, `Close`, did not match `close`). `OPENER` in `ApplicationLine.tsx`; 3 Vitest tests in `ApplicationLine.test.tsx` failed on the old code and pass now; `npm run build` passes (Vitest 880, 61 files). Not seen in a browser after the repair.
  Open P2: the live run page was seen at 480 px only (a run of the short demo scenario ends in about 3 s); the phase `resetting` of a recording and a `lastError` line were not reached. Open P3: the question box has a border and a surface (the Mark Not Box rule names alerts only); a question moves the content below it by about 95 px; `This machine is in use.` shows two times (run control and line); the name of another session in `for the session "demo"` is not mono; the bar of another session is 4 px lower than the bar with buttons (layout shift when the session changes).
  Not seen: `Not available` (a JRE), `Starting…`, the reasons on a recording page of another session, 760 px to 1099 px, the Tab order beyond the check of the Connect panel, a screen reader, touch, Windows.
- Final review (Fable, range 168d3dd..2d2fc12, 2026-12-09): "With fixes", 0 Critical, 3 Important, 15 Minor. No path of the product code or of the tests stops a process that the tool did not start (from the code).
  Fix wave, code (commits 70a03f9..60c90e9): I-1 and M-4 (70a03f9: `pidStarted`; `app connect` refuses an answer of another pid; `app start` accepts the answer pid only for the launcher or a descendant; `kill` refuses a root of another user; `app close` needs a jar that is a file), M-1 and M-5 (b933150: a lock read error is not an end; a waiting fresh job leaves `machine.lock` free while an application runs), M-3 (efe42fa: `app restart` of an ended application cleans up and starts it), M-6 (50086a0: Ctrl+C on a job in the running application makes the stop file), M-7 (3066867: the clean-up waits up to 5 s for a background process), M-8 (79e4ba7: `idle` refuses another lock file; the lock is tried 3 times), M-12 (b04bc85), M-9 and the `ControlEvents` Javadoc (39db8e1), M-10 (59c0ea1: a click or a key ends the wish for the focus), M-15 and the record 400 build test (60c90e9). The code wave did not run `verify`, the IT, `-Plocale-tr` or a JRE 8 build.
  Fix wave, documents (I-3, M-11, M-13, M-14): the marks "tested" and "not tested" of the README name the IT; the README says that a new agent jar needs an end of the application too, that `app disconnect` and `app restart` run the clean-up, and that the process name can hold program arguments; the server makes `app/` and the log of its child; `docs/wp-15-windows-check.md` has the corrected line text, a Ctrl+C step, an `Ended` and `Clean up` step, `pidStarted`, and the new refusals.
  Owner decisions (2026-12-09): I-2: `ProcessIds.refusal(pid)` and a `Destroyer` seam; the tests of `ProcessIdsTest` check the refusals and use the seam, and no test destroys a pid that it did not start (0bbc920). M-2: a held `app.lock` without `app.json` is the state `HELD_NO_RECORD`: a fresh job gets busy (exit code 3), `app start` and `app connect` refuse, the line shows `Held without a record`; the way out is `app disconnect --pid <n> --agent <jar>` (a `leave` call, no stop; exit code 2 when that process does not hold the lock); `app connect` and a refused `app start` send `leave` to the process that answered (9bdf085, c079170). N-10 (decision 2026-12-09): `app disconnect` without an answer keeps the record while the lock is held (state `RUNNING`, exit code 2, text `...the application keeps the lock and the record stays. End the application, or run app disconnect again.`); a free lock deletes the record as before.
  Accepted minors (from the review, section 5): no test of a log-file tailer over two jobs, of an abort during `waitForWindow`, of the `Error` branch of `AgentState.job`, of `RuntimeException` after the start, of a stop file before the call, of `own` and the session `Ref`, of the record page with the application of another session; `remove` can run two times; a failed install writes `endFile` and no result; the join limit of 5 s; `finishRecord` pings the EDT up to 2 s; a late answer of call 1 (no nonce); an interrupt gives the no-answer text; `{}` reads as a refusal; `sun.jnu.encoding` under a POSIX locale not tested; the `$ <cmd>` line on stdout; `failed()` prints the first error; `cli-output.log` has no size cap; `connect` holds the monitor during the list; a second reload after an own action; no read at once when the document shows again; `Connect` stays enabled when a job starts; the stop sentence uses `run.running`; no HANG sentence on the step page; the phase `failed` without a result shows no reason.
- Tests after the fix wave (macOS, Maven, head bcc9fb3): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 191, `smoker-agent` 583 (7 skipped), `smoker-ui` 881 (Vitest), `smoker-cli` 1204 (6 skipped), IT 27.
  The JRE 8 build (`-Djvm`) on bcc9fb3 did not finish: the screen of the Mac locked during the night, and `ActionExecutorPlaceTest` waited on a paint of the EDT (`JComponent.paintBorder`) for about 4 hours; the controller stopped its own build. It is not a defect of WP-15 (a locked screen, see the state of WP-13). The Windows CI job `locale-tr-jre8` covers JRE 8.
- Windows CI: run 48216489684 (head 0a83f60) failed in both jobs: `RunningAppTest.aFileAndAFreeLockIsEnded` (Windows frees the lock of a killed process late; the test now waits), and two tests with `ğ` and `ı` in a path of a child process (Java on Windows passes only the letters of the code page; the tests use `Ç` and `Ö`, and the README names the limit) (ac59a7a). Run 48219326702 (head ac59a7a): the unit tests passed; the IT failed in both jobs: `startDemo` escaped the quotes for Windows before it removed them, so the demo got `\D:\...\demo.lock\` (e789002). Run 48221648032 (head e789002): `default` and `locale-tr-jre8` pass: `smoker-core` 191 (1 skipped on JRE 8), `smoker-agent` 583, `smoker-ui` 883, `smoker-cli` 1228 (21 skipped; 66 on JRE 8), IT 27.
- Tests after the last fix wave (macOS, head e789002): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 191, `smoker-agent` 583 (7 skipped), `smoker-ui` 883, `smoker-cli` 1228 (6 skipped), IT 27. The JRE 8 build on this Mac hung again in `ActionExecutorPlaceTest` on a locked screen and was stopped; the Windows job `locale-tr-jre8` covers JRE 8.
- Tested on macOS: the unit tests with fake applications, a fake attach call and a real attach call in `AttachTest` (a child JVM); Vitest; `SelfTestIT#aRunningApplicationServesJobsAndHoldsTheMachine` alone: 2 runs with the JDK of Maven and 2 runs with a JRE 8 as `-Djvm`, all passed (40 to 50 s). The application line and `Connect…`: a look in Chromium on macOS with the demo application (Task 12, 5 views). The run, record and runs pages of Task 13: Vitest only (not seen in a browser).
- Not tested: Windows; a real attach on Windows (the spike of Task 0 passed on 2026-12-08 with two jobs in each JVM, and left no code); `p2.product`; a real CI runner; a native launcher that starts the JVM as a child (the force stop of that tree is from the design); a Java 21 application (its warning, `-XX:+EnableDynamicAgentLoading`); a tool on Java 8 in a browser;
  a screen reader; the effect of Ctrl+C on `ui` or on an `app` command during a call.
- Known limits (README "Running application"): a job depends on the reset step; no log check and no `startup` step of a started application; a new agent jar does not replace the agent of a running application, also not of a connected one (end the application too); a forgotten running application blocks each job and each other session; after `Disconnect` the agent classes stay in the JVM; a HANG leaves the application as it is (use `Restart`);
  `Restart` of a connected application starts it as the suite says; the process list shows the name that the JVM gives; a terminal or a service that ends its process tree ends the application of `app start` too (seen with Rex).
- Open minor points of the task reviews (not corrected): a late answer of call 1 can be read by call 2 (no nonce; the machine lock serializes the calls); `cli-output.log` of the `app` children has no size cap; a failed install on the job thread writes the end file and no result file (the CLI gives ERROR);
  the stop sentence of a run page uses `run.running`, not `summary.application` (spec 21 says the second); no HANG sentence on a HANG step page; the phase `failed` without a result shows no reason; no record-page test with the application of another session;
  the busy text names `Connecting…`, `Closing…` and `Disconnecting…` (spec 10.1 and 10.2 note it).
- Tests that can be unstable: the IT step 6 asserts that the stream shows `resetting` before `ready` (passed 4 of 4; a very fast reset could race); IT step 8 can meet exit code 3 when the waiting job holds `machine.lock` in its try window (not seen).

## State on 2026-12-08 (audit fixes of the web UI)

- The Impeccable audit of 2026-12-08 (report `.impeccable/audit/2026-12-08T04-22-13Z__smoker-ui-src-main-frontend.md`, not in Git) found 3 P2 and 3 P3 items, no P0 or P1. Branch `ui-audit-fixes` fixes all six:
  P2-1 forced colors: `@media (forced-colors: active)` rules in `panel.css` (selected row, history strip), `controls.css` (present or checked item of `.seg`, selected tab, primary button with a 2 px border) and `states.css` (loading bar).
  P2-2: each `Ignore this attribute` button has `aria-describedby` to the path line of its difference (`Diffs` gives the id to `after`).
  P2-3: `RowList` is one Tab stop (focused, else selected, else first row); the arrow keys, Home and End move the focus; a row button stays a Tab stop.
  P3-1: `html { font-size: 100% }`. P3-2: `All runs` and `Back to the steps` are 24 px high (block padding of the inline link). P3-3: the off-scale values stay; `DESIGN.md` now names the two that it did not name (the 2 px side margin of a dot or ring mark, the 7 px block padding of the top bar below 760 px).
  `DESIGN.md` has two new Do rules (forced colors, one Tab stop of a row list). README paragraph "Keyboard and contrast themes".
- Tests (macOS): `npm run build` passes: Vitest 814 (58 files), with 5 new tests (`RowList.test.tsx` 4, `RunStepDetail.test.tsx` 1); 2 of the `RowList` tests and the `RunStepDetail` test failed on the old code. Seen in Chromium (Playwright): the Tab order of four pages (each stop with a focus ring), emulated forced colors in both themes, a browser font size of 20 px (no horizontal scroll), the two links at 24 px. The Maven build did not run (no Java change).
- Not tested: a real Windows contrast theme, a screen reader, Windows.

## State on 2026-12-07 (F-35)

- F-35 (a rule for one attribute of one component; R-78, R-79) is complete: merged to `master` in PR #58 (2026-12-07). The check on `p2.product` passed on 2026-12-07 (commit 81e8a80, `docs/f-35-windows-report.md`): A-1 to A-7 pass, with real clicks in Chrome in the session of the owner (scheduled task) and the jobs through Rex. Findings P-1 (the line problem of the editor stayed below the visible part of the panel after `Save`) and P-2 (the undo line of the step page had no left padding) are fixed on 2026-12-07, merged in PR #59 (commit c91de70): the first problem of the editor scrolls its whole field box (with the problem text) into view; the ignore undo line of the step page is in its own padded section (`write write--undo`). Vitest (`ScenarioEditPanels.test.tsx`, `RunStepDetail.test.tsx`, both failed on the old code) and a check in Chromium (Playwright, 1920 x 700 and 1920 x 1080, light theme). Not checked on Windows. Follow-up: `walk` of the real session uses the field rule in place of the path rule (run `20261207-183408`, PASS).
  Design: `docs/superpowers/specs/2026-12-07-f-35-field-ignore-rule-design.md`. Plan: `docs/superpowers/plans/2026-12-07-f-35-field-ignore-rule.md`.
- Built: `FieldRule` and `IgnoreRules.fields` with `ignoresAttribute` (`smoker-core`, used by `SnapshotDiff` and the preview of the recorder); the check of `ignore.fields` in `ScenarioCheck`; the editor save with `fields`; the request `POST /api/v1/sessions/{id}/runs/{runId}/scenarios/{key}/ignore`;
  the editor field `Ignored attributes of a component` (a rule on each line: attributes, a space, the regex) and the same lines in the view mode; the button `Ignore this attribute` on the step page of a run.
  README sections "Scenario file", "Editor requests", "Ignore one attribute from the UI", "Scenario editor". The agent does not change; the golden does not change (it holds the ignored attributes in full).
- Change during the build (design section 14): the ignore request does not refuse a scenario that changed after the run, because its own write would give 409 to a second click. Known limit: after an ignore click, `approve` of the same run gives 409 `approve: the scenario changed after this run. Run the session again.` After `Take back` of the ignore, `approve` of the same run still gives this 409, because the undo writes the scenario file again (from the code, not tested).
- Final review fix wave: the step data of a run has `canIgnore` (no run, no recording, no newer run; not the file time), and the page shows the button from it (I-1: the approve state `refused` after the own write hid the button). The undo copy of an ignore holds the scenario file only; a check problem has the prefix `ignore: `; the editor opens a rule without `attributes`; `text, enabled #x$` is a line problem.
- Tests: macOS, Maven on JDK 27. `SelfTestIT#greetScenarioGivesNoGoldenThenPassThenFailAfterAChange` alone passes (28.3 s). `mvn -B verify` and `mvn -B verify -Plocale-tr` on head af5fd50 (after the fix wave of the final review) pass: `smoker-core` 191, `smoker-agent` 521 (7 skipped), `smoker-cli` 1033 (6 skipped), `smoker-ui` 808 (Vitest, 58 files), IT 26.
- Windows CI run 47868022358 (head 81e8a80): `locale-tr-jre8` passes; `default` failed in one Vitest test, `router.test.tsx` `a tab change makes no request` (expected 4 requests, got 5). Cause: a race in the test from WP-16: it counted the requests when the first tab showed, and the history request of the step or the build list (`builds`) can start later on a slow runner. The test now waits for both requests before it counts. On macOS the old test passes too (both requests start before the tab shows), so the fix has no RED run here.
- Windows CI run 47892398053 (head ceed2c3, with the test fix): `default` and `locale-tr-jre8` pass: `smoker-core` 191 (1 skipped on JRE 8), `smoker-agent` 521, `smoker-ui` 808, `smoker-cli` 1033 (20 skipped), IT 26.
- Open minor points of the final review (not corrected): a rule in the file without `attributes` shows in the editor as a line without names and blocks each save until the user repairs it; `canIgnore` does not see a damaged scenario file (409) or a check problem of the file (400), so the button shows and the click gets the refusal at the row; a check problem at the root has `#null` in its text (from before F-35, also in the editor save).
- Not tested: a screen reader, the request in the IT (unit tests only), a rule in a file that an old tool reads, a count line (`.items:`, `.cells[0]:`) on `p2.product`, a browser other than Chrome.
- Tests that can be unstable: `liveRun.test.tsx` `strictModeKeepsOneOpenStreamAndTheUnmountClosesIt` failed once in a full `smoker-cli -am` build (2026-12-07) and passed on the next run; cause not known.

## State on 2026-12-06 (WP-14)

- WP-14 (web UI, part 5: one shared machine for people and pipelines; R-73 to R-77) is complete: items 1 to 13 of its task list are done. Merged to `master` in PR #56 (commit 61c7e9d, 2026-12-07). Item 12 is done: the audit, the final review, its fix wave and a green Windows CI (run 47693440742, head 22f5f69). WP-14 is code complete. The check on `p2.product` (item 13) passed on 2026-12-07 (commit f308740, `docs/wp-14-windows-report.md`): Z-1 to Z-12 pass, no new defect. A scripted round through the API (Rex in Session 0, screen locked), then a click round: Claude Code clicked with real input on the desktop of the owner through a scheduled task of the owner. The window of the product in front of Chrome was not seen (only its taskbar button). The jobs ran in Session 0.
  Design: `docs/superpowers/specs/2026-12-06-wp-14-shared-machine-design.md` (decision 13 of the plan). Plan: `docs/superpowers/plans/2026-12-06-wp-14-shared-machine.md`. Procedure for the owner: `docs/wp-14-windows-check.md` (Z-1 to Z-12; done 2026-12-07).
- Built: `MachineLock` (`<home>/machine.lock`, the wait files in `<home>/wait/`), `SessionBuild`; `run --session` and `record --session` take the lock (exit code 3 when busy, a window of 2000 ms); the options `--home`, `--wait`, `--build`, `--origin`, `--copy-to`; the field `build` of `session.json` and the token `{build}` in the suite file;
  `origin` and `build` in `job-result.json`, `job-progress.json` and `record.json`; the server starts its children with `--home`, `--origin ui` and `--build`; `GET .../builds`; `run.waiting` and the reason `machine` in the session detail; the build select, origin and build in the run list and details, the wait line, the two build fields in Settings.
  README section "Shared machine" and the sections that it names; `docs/architecture.md` section 3c; `docs/development-plan.md` decision 13, R-73 to R-77 and the task list. The functions of WP-14 do not change the agent. The fix wave changed `Recorder` for a defect of WP-13 (C-1 below).
- Tests (macOS, Maven on JDK 27, head 1f3b47d): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 173, `smoker-agent` 519 (7 skipped), `smoker-cli` 997 (4 skipped), `smoker-ui` 778 (Vitest, 57 files), IT 26.
  The focused IT `SelfTestIT#aJobWaitsForTheMachineAndUsesItsBuild` passed 2 of 2 runs after b8afe85 (95.3 s and 94.8 s). The audit fixes after 1f3b47d (below) changed a TSX file, a CSS file and a Vitest test only; `npm run build` (type check, Vitest, Vite build) passed after them, and the full `verify` did not run again.
  The IT polls the first `waiting` entry up to 30 s: a limit of 5 s (spec 14.3) is not proven. Step 6 uses `--wait 120`.
- Audit (Impeccable, Task 11c, 2026-12-06, Chromium on macOS, live `ui` at head 1f3b47d with the demo session, a recording and `run --wait` jobs, one run from the UI with a build): score 18 of 20 (the judgment of the auditor), no P0, no P1.
  Seen: the workplace at 1280, 480 and 320 px (light and dark; 640 px for 200 % text) with the wait line (singular and plural), the build select, `Runs` with origin and build, the reasons `A recording is in progress.`, `This machine is in use.` and `No build: set a build folder in Settings.`; the `Runs` table (1280 and 320 px); `Run details` with `Origin` and `Build` (320 px); the live run page with the wait line (1280 px dark, 480 px light); the record page with the wait line (1280 px dark); Settings with both build fields (1280 px light, 480 px dark); the `Record a scenario` form with the select (480 px dark).
  Measured contrast (computed styles): `.runmeta` and `.tbl__sub` 5.98 to 1 (light) and 6.48 to 1 (dark); the wait line 15.16 to 1 (light) and 13.75 to 1 (dark); the reason text 6.48 to 1 (dark). No horizontal scroll of the page at 320 px. `impeccable detect` on the 19 changed files and on three URLs (workplace, Settings, Runs): `[]`.
  Fixed (P2): a long origin cut the build name in the `Runs` panel without a sign (now ellipsis and the full text as `title` of the second text of a row); `No golden` broke in the middle of the word in the `Runs` table at 320 px (the status text does not wrap now). Tested: `RowList.test.tsx` (the title); the CSS is checked in a browser at 320 and 640 px.
  Open P3: the build select shows `default (defau…` at its fixed width; `{build}` in the hints of Settings and the build path in `Run details` are not mono; `Settings` in `No build: set a build folder in Settings.` is not a link; the disabled `Run` on the record page shows no reason; the record start form and the question `Record more steps` were seen with the select only at 480 px.
  Not seen: 760 px to 1099 px, the live page at 320 px, dark `Run details` and Settings at 1280 px, the select list open, the `Record more steps` question, the keyboard order of the select, a screen reader, touch, Windows. Reports in `.impeccable/audit/` (not in Git).
- Windows CI run 47693440742 (head 22f5f69): `default` and `locale-tr-jre8` pass: `smoker-core` 173 (1 skipped on JRE 8), `smoker-agent` 520, `smoker-ui` 783, `smoker-cli` 1004 (20 skipped), IT 26 with `aJobWaitsForTheMachineAndUsesItsBuild`. `SessionBuildTest` (15) and `SessionEditTest` (40) ran with no skip, so the junction test of the build list and `aBuildTextWithAQuoteIsRefusedOnWindows` passed. `SessionRunsTest` ran 29 with 1 skipped; the skipped test is probably the POSIX permission test, so `copyRunSkipsAJunction` probably passed (the log does not name the skipped test).
- Not tested: a real CI runner that operates as a Windows service (the jobs of the Windows check ran in Session 0 and passed); a real GitLab runner and the example job of the README; a build folder on a network drive; the time of last change of a folder on NTFS as the order of the build list.
- Known limits a user can meet (README "Shared machine"): a `Run` or a recording from the UI answers 201 before its child holds `machine.lock`, so a job can take the machine in that gap and the child ends with exit code 3 (a run shows `No result` with the log text; a recording was cleared before, so no recording stays, and the page shows `No recording.`; from the code, not tested);
  the pages read the session again each 4 s only while `Run` is not free, so a job that starts to wait while the page shows a free `Run` shows at the next load; the waiters have no order; a job that is killed leaves its wait files until the next `run --session` that gets the machine.
- Open minor points from the reviews (not corrected): a wait file with a free lock of a killed writer stays until a sweep (`wait-<token>.json.tmp` is never swept); the check that `--copy-to` is not in the session folder does not use `toRealPath`, and the target is not checked again after `--wait`; a default build that is also in `build.dir` shows two times (M-8);
  `hasToken` reads the whole suite (M-3); the record page does not show the build (M-4); the IT names the other session by `endsWith`; the page shows no reason for `noBuild` in the record forms; the `Folder of builds` hint text is the wording of the builder; origin and build join with ` · ` under the time (the design does not fix the join); no test for a hidden page or a busy router in the 4 s refresh; the 4 s refresh runs all loaders of the page again (about 4 requests each 4 s while busy).
- Windows CI run 47687607486 (head 182e87c) was red. Job `default`: `SuiteFileTest` gave `applyBuild` the path `/b/x`, which has no drive on Windows (a test defect). Job `locale-tr-jre8`: `RecorderControlTest.unsavedIsTrueAfterAStepAndFalseAfterSave` gave a `NullPointerException` in `Recorder.say` from `tearDown`; the aborted `tearDown` left its frame open, and `RecorderStepsTest` and `ScreenshotsTest` then failed (a cascade).
  Cause of the NPE: `Recorder.say` read the field `listener` two times (a check, then a use), and `RecorderControl.close()` sets it to null on the EDT. A new stress test (`RecorderListenerTest`) failed on the old code within about 10 ms on macOS.
- Final review (Fable, range c63cef6..182e87c): "with fixes". The fix wave (5acb92e..b0e4dc5) fixed C-1, I-1 to I-5, M-1, M-2, M-5, M-6 and M-7:
  C-1: `Recorder` reads `listener` once into a local at each use (8 places, the field is `volatile`); the `tearDown` of `RecorderControlTest` runs each step also after an error; `SuiteFileTest` uses a path in the temporary folder.
  I-1: an error of the clean-up of the wait files no longer replaces the lock or `Busy`; the lock of the wait file waits 2000 ms (`MachineLockTest.aDeleteErrorAfterTheWaitKeepsTheLock`, POSIX only, failed on the old code).
  I-2: `SessionEdit.change` checks `buildDefault` and `buildDir` with the rule of the reader and parses the changed `session.json` with `SessionFile.parse` before it writes; a wrong text gives 400 with `field` (tests in `SessionEditTest` and `UiApiTest` failed on the old code; the quote case runs on Windows only).
  I-3: the undo effect of the step page of a run depends on `step.id`, not on the loader object, so the 4 s refresh keeps an open `Take back` question (`RunStepDetail.test.tsx`, failed on the old code).
  I-4 and M-2: `--home` and `--copy-to` that are not a path give exit code 2 and `run: --<option> is not a path: <text>` (`record: --home is not a path: <text>`); a lock error gives `run: cannot take the machine lock in <home>: <reason>` and a copy error `run: copy: <reason>`, without the class name (`MainTest`, `RecordSessionTest`, failed on the old code).
  I-5: `SessionRunsTest.copyRunSkipsAJunction` (Windows only, not run yet); `docs/wp-14-windows-check.md` step 14 makes the junction in the folder of the new run (`--run-id`), window C sets `$HomeUi`, `$Job` is removed, steps 7.1 and 9.1 name the question of `End recording`. The corrected steps are not tested on Windows.
  M-1: a start sends the build only with the token and a name in the list (`buildToSend`; `RunControl.test.tsx` failed on the old code). M-5: README. M-6: these state lines. M-7: a Javadoc in `UiApi`.
- Tests after the fix wave (macOS, Maven on JDK 27, head b0e4dc5): `mvn -B verify` passes: `smoker-core` 173, `smoker-agent` 520 (7 skipped), `smoker-cli` 1004 (6 skipped), `smoker-ui` 783 (Vitest, 57 files), IT 26. `mvn -B verify -Plocale-tr` passes with the same counts. The last commit before the CI run changed only documents.

## State on 2026-12-06 (WP-16)

- WP-16 (web UI redesign; R-67 to R-72) is complete. Tasks 1 to 15 of the plan are done. Merged to `master` in PR #49 (commit 64b9340, 2026-12-06).
  The check of the owner on `p2.product` passed on 2026-12-06 (commit 64b9340, `docs/wp-16-windows-report.md`): Y-1 to Y-15 pass, on one monitor, Chrome 158, scale 100 %. Findings N-1 (the record page has no visible title), N-2 (`Save` of a recording shows no `Saved.`) and N-4 (the step name reads like the action, so the owner edited the name in place of the value) are fixed in PR #52 (commit 36363f3, merged 2026-12-06; Vitest; not seen in a browser, not checked on Windows). N-6 is decided (2026-12-06): between 760 px and 1099 px the `Scenarios` panel is the first row of the scenario and run workbench; the `Runs` panel of the workplace stays. The follow-up check of N-1, N-2, N-4 and N-6 on `p2.product` passed on 2026-12-06 (commit 207e71e, `docs/wp-16-windows-report.md`, section "Follow-up check").
  Design: `docs/superpowers/specs/2026-12-05-wp-16-web-ui-redesign-design.md`, with the list "Changes during the build" (section 23). Plan: `docs/superpowers/plans/2026-12-05-wp-16-web-ui-redesign.md`.
- Built: the run data with `stepList`, `approve`, `notRun` and `action` (one read for each file); `UiSettings` and `GET` and `PUT /api/v1/settings` (the theme in `<home>/settings.json`, `data-theme` on `<html>`); tokens, two fonts and the theme switch;
  the frame (`Shell`, top bar, session menu, run control, one run stream for each session); the session workplace; the run workbench (finished and live); the scenario workbench (view and edit mode); the record page; Home, New session, Settings, Names and the error pages; the CSS clean-up (`components.css` deleted).
  The breadcrumb, the five session tabs and the Overview are gone. README sections "Web UI", "Session workplace", "Run workbench", "Scenario workbench", "Recording page". `docs/architecture.md` section 3c. `DESIGN.md` and `.impeccable/design.json` (3dc5aa5).
- Changes against the design text (reasons in section 23 of the design): the scenario workbench and the workplace keep a spanning row between 760 px and 1099 px; the run workbench keeps panel 1 as a spanning row between 760 px and 1099 px (the scenario select is removed); Names stays a list, not a table;
  a stopped run gives no failure row in `Needs action`; the verdict order is `No result`, `Stopped`, `<n> failed`, `<n> no golden`, `Passed`; one primary button for each screen with the second text `You can take it back.`; `scenario` is a removed server prefix.
- Task 15: live browser pass (Playwright, Chromium, about 40 views and states, 1280 px and 480 px, both themes, the theme kept after a restart of `ui`): no P0 and no P1. The P2 items D-1, D-2 and D-4 and the P3 items are fixed in 1826193 and ce9c734. The design finish review (8 items) is fixed in the same wave.
  Final whole-branch review (Fable): "With fixes", 0 Critical, 3 Important, 16 Minor. I-1 (approve, then undo kept `Approved.`), I-2 (the run workbench hid panel 1 from 760 px to 1099 px) and I-3 (the state documents) are fixed. The fix wave 2a41c38 fixed also M-2 to M-6, M-8, M-10 to M-12, M-15 and M-16. The re-review found all addressed.
  The undo line shows its reason without the prefix `undo: ` (ed34c6b).
  Left by ruling: M-1 (the editor `canSave` and `reason` do not refresh on an outside load; the server 409 guards the write), M-7 (two fast theme choices can arrive in the other order; the next choice repairs it), M-9 (the semantics are not checked with a screen reader),
  M-13 (the test hook `SessionData.readHook` is in production code; safe with one Surefire fork), M-14 (two steps with the same id: the last one wins in `actionsOf`; needs a hand-edited file).
- Audit (Impeccable, 2026-12-06, Chromium, live `ui` with the demo session, 1280, 480 and 320 px, 200 % text): first 17 of 20, P2 Runs table made the page scroll at 320 px, P2 panel heads overlapped at 200 % text, P3 heading order, narrow editor order, one bundle and a tick each second.
  Fixed in 9285b7d and 171be0f: the Runs table scrolls in its own region below 760 px; heads grow and wrap; the h1 is the first heading and no level is skipped; below 760 px the editor shows the steps first; the count stays with its panel label; the elapsed time ticks in a leaf component; five pages (record, editor, Names, Settings, New session) load as route chunks (main script 139.4 to 123.0 KB gzip).
  Second audit (after 9285b7d): 18 of 20, no P0, P1 or P2. Dark mode after the fixes and the record page chunk in a browser are not checked. Reports in `.impeccable/audit/` (not in Git).
- Tests (macOS, Maven on JDK 27, head 171be0f): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 173, `smoker-agent` 518 (7 skipped), `smoker-cli` 880 (3 skipped), `smoker-ui` 724 (Vitest, 54 files), IT 25.
- Windows CI: run 47603885125 (head 419e4bc, before the audit fixes) and run 47612517117 (head fac26ff, the head of PR #49): `default`, `locale-tr` and `locale-tr-jre8` pass.
- Measured contrast (Task 13, Chromium headless, live `ui` with the demo session, 1280 px and 480 px, both themes): the lowest text value is 5.12 to 1 (dark) and 5.24 to 1 (light); the lowest non-text value is 3.24 to 1 (dark) and 3.05 to 1 (light). Hover and pressed states are not measured.
- Not tested: two monitors with the application always on top, fonts on Windows at 125 % scale, a screen reader, touch, Linux, a browser other than Chromium, the layouts between 760 px and 1099 px in a browser (the run workbench was seen at 1024 px with a stopped run; the scenario workbench partly).
- `RunWorkbench.test.tsx` (`two hundred steps render and the selected one is in view`) failed once in a full Maven build on the Windows PC (2026-12-06, head 207e71e): the heading did not show within the default 1 s of `findByRole`. The file alone passed 3 of 3 times (about 2.7 s), and the next full build passed. The test now waits up to 10 s (test limit 15 s). The cause (200 rows under the load of the full suite) is probable, not proven.
- The follow-up check of N-1, N-2, N-4 (PR #52) and N-6 (PR #53) on `p2.product` passed on 2026-12-06 (commit 207e71e, owner, real clicks). No finding of WP-16 is open.

## State on 2026-12-03 (WP-13)

- WP-13 (web UI, part 4: record from the UI; R-63 to R-66) is complete (check on `p2.product` passed on 2026-12-05). Merged to `master` in PR #46 (commit 52b7aa5, 2026-12-03). Tasks 0 to 15 of the plan, the final review and its fix wave are done.
  The three jobs of the Windows workflow pass on the head of the pull request (run 47165855167, commit 919af1f) and earlier on commit 6b66ab3 (run 47156820965). The check of the owner on `p2.product` passed on 2026-12-05 (item 17 of the plan, `docs/wp-13-windows-report.md`): X-1 to X-20 pass, so WP-13 is complete.
  The owner recorded with real clicks and real keys; Claude Code did the build, the restart and the end of `ui` and read the files through Rex. No new defect of the tool.
  Seen in the check: a stop of `p2.product` took about 10 s (stage 2, no force; 2 s in WP-05, cause not known); the replay of Ctrl+V pastes the clipboard of the run; text sent while the recorder is paused makes the goldens of later steps differ from the run.
  The procedure is corrected: `Record more steps` asks a question (`Start recording`), send a long text one time only, and the undo after two saves puts back the first save.
  Design: `docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md`. Plan: `docs/superpowers/plans/2026-12-03-wp-13-record-from-ui.md`.
- Built: `JsonLines` (`smoker-core`); `PickHighlight`, `RecorderControl`, `ControlEvents`, the agent key `controlDir`, the stop file in record mode (`smoker-agent`); `SuiteCommands`, `RecordSession` (`record --session`), `SessionRecord`, `UiRecord` (`smoker-cli`);
  the requests `POST .../record`, `GET .../record`, `GET .../record/events`, `POST .../record/commands`, `POST .../record/save`, `POST .../record/stop`, the `record` part of `GET /sessions/{id}`, the 409 of each other write during a recording;
  `Record a scenario` and `Record more steps`, the line `A recording is in progress`, the record page with the step list, the preview, the `Wait for…` form, `Save` and `End recording`; the test input of the demo application (`-Ddemo.inputFile`).
  README sections "Record folder", "Record from the UI", "Recording page", the `controlDir` row of the agent keys, the tree of "Session folder". `docs/architecture.md` decision 3, section 3c, section 6 and the diagram. `docs/development-plan.md` R-63 to R-66 and the WP-13 task list.
- Task 15 (2026-12-03): `SelfTestIT#uiRecordsAScenarioAndItsRunPasses` is written. A first try did not run: the screen of the Mac was locked (`CGSSessionScreenIsLocked` true), and no window gets the keyboard focus then, so the `type` input gives `no focus`.
  Later the same day the `type` input changed so that it needs no keyboard focus of the OS (see the final review below).
  While the test was written, a defect of Task 14 showed: `click` of the demo input posted its events to the component itself, so the glass pane of the select mode of `Wait for…` did not get them.
  Now `click` posts the events to the window of the component at the center of the component, and Swing gives them to the component under the point. A check by hand on the locked screen (JRE 8 and JRE 21, a small Swing program): a click goes to a button (its action runs) and, with a visible glass pane, to the glass pane. The demo application with `click demo.greet` logged `greet called with empty name`.
- Tests (macOS, Maven on JDK 27, 2026-12-03, head 7a03f13): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 172, `smoker-agent` 512 (7 skipped), `smoker-cli` 849 (3 skipped), `smoker-ui` 537 (Vitest, 40 files), IT 25.
  `SelfTestIT#uiRecordsAScenarioAndItsRunPasses` alone passed on its first run (9.2 s), and it passed in each full build.
- Audit (2026-12-03, head 7a03f13), done by the author with Playwright (Chromium) at 1280 px and 480 px, light and dark, on a live `ui` with a real recording of the demo application (input file, page buttons, `java.awt.Robot` for the hover of `Pick`, `kill -STOP` of the demo JVM for `responds` false, the record folder moved away for the 404).
  Pages and states: the Scenarios page (`Record a scenario`, the name error), the scenario page (`Record more steps` and its question), the line `A recording is in progress` on the Overview, the Scenarios page and the scenario page;
  the record page in the states starting, recording, paused, pick with the hover text, `waitFor`, `waitForForm`, the form with the error of `matches` `(`, `Saving…` (the save answer delayed 2.5 s in the browser), `Saved.`, the two end questions, `Stopping…`, ended (with and without `The changes after the last save are lost.`), no answer (the warn alert and the 504 text), and `No recording.`.
  No P0 and no P1 finding. The product code did not change.
  Measured contrast (computed styles of all visible text of enabled elements): the lowest value is 4.91 to 1 (light) and 4.64 to 1 (dark), on the meta text of the selected option of the step list; all other text 6.12 to 1 (light) and 7.00 to 1 (dark) or more. No horizontal scroll at 480 px.
  `impeccable detect` (JSON) on the 13 TypeScript and CSS files that WP-13 changed in `smoker-ui` (without tests): `[]`. On the URLs of the Overview, the Scenarios page, two scenario pages and the ended record page (1280 px): `[]`.
  The URL scan of the live record page timed out (its stream keeps the network busy); a scan through CDP of a headless Chromium on the live record page gave `[]`. The saved report is `.impeccable/audit/2026-12-03T10-55-06Z__smoker-ui-src-main-frontend-src.md` (not in Git); its score (17 of 20) is the judgment of the auditor.
  Open P2: the focus goes to the page body after `Cancel` of both start forms, `Add step`, `Save` (the button is disabled during `Saving…`), `Cancel` or ESC of `Rename`, `Cancel` of the end question and `End without save`.
  Open P2: before the first save of a new scenario its breadcrumb item has no link, so no arrow shows before `Recording`, and at 480 px the top bar has no back link.
  Open P2: the status line keeps old agent text (`Wait for: click a named component (ESC cancels)` after `Add step`); after a save it names the draft files in `record/draft/` (6 lines at 480 px), not the session file; in the mode `waitFor` it says the same as the hint line.
  Open P3: `Save` has the primary style also with nothing to save. The name error shows the server prefix `record:`. `Record more steps` is below the meta line, not beside `Edit` (spec 10.1). An empty status line leaves a gap of about 40 px, and at 480 px the icon of the warn alert stands alone on its line. The `Rename` field is about 220 px wide and cuts a long name.
  Not done: a screen reader, a touch test, keyboard use beyond the unit tests and the checks above, a second browser tab, a 409 refusal line, the restart of `ui` in a browser, the ended state with `forced`, `error` or log lines.
- Known limits a user can meet (accepted in the reviews, not corrected):
  - An answer of the recorder can come before the `steps` or `mode` event of an effect that the recorder sends from a later EDT task; the page reads the effect from the stream. Since 2026-12-06 the writer keeps a merged `steps` or `mode` event at the place of the first waiting one, so an effect sent before the answer is never written after it (Windows CI run 87, `RecorderControlTest.commandsActInTheOrderOfTheFile`). A write error of the agent drops one event, and the command then gives 504.
  - `stopTimeoutMs` 0 stops with force at the next poll. A missing `--agent` or `--scenario` gives a text without the prefix `record: `.
    A Ctrl+C on `record --session` can write `exit` -1 after a real end. An error that is not an I/O error leaves no `error` in `record-result.json`. Ctrl+C on the command is not tested.
  - The save: a later save after a failed lint copies the lint file of an earlier save of the draft. A new name can clash at the save with a file that came into the scenario folder after the start (on a file system that ignores the case it overwrites that file; the undo store has its bytes).
    A draft without a golden file deletes the golden file of the session (the undo puts it back). A failed write of `saved.json` after the files are written gives a general 500. The put-back after a failed write is not atomic.
  - The undo of a new scenario after the recording answers 404 after it deleted the files; the page shows the Scenarios page with `The change was taken back.` The lint file of the scenario stays.
  - A move that does not move a step marks the recording `Not saved`. The page does not show `lint` and `message` of the save answer. An old `Saved.` stays beside a later save error.
  - The `Wait for…` form sends a time limit of 0 or a very large value to the agent, which refuses it. A late 409 after the form closed can leave an old problem text.
  - A line of `commands.jsonl` over 64 KB without a line end is read again at each poll until its line end comes.
  - The demo input searches for a component for 2 s; `type` needs no keyboard focus of the OS, so the IT does not prove the OS focus path of typing.
- Final review (2026-12-03, Fable, range 5b85d59..6d17c10): verdict "with fixes". C-1 (a command after a pause gave a `SET_TEXT` step for text set while paused or in the `Wait for…` form) and I-1 (the server dropped each event line over 64 KB without a sign) are fixed in the fix wave of the same day,
  with M-5 (a command or a save waited the full time after the end of the recording; now 409 `record: no recording is in progress`), M-9 (`› undefined` in the recording line), M-14 (`Matches` follows a new attribute) and M-15 (the README says when `exit` is -1 and -999).
  I-1: the server reads event lines up to 8 MB, a longer line gives `skippedLines` in the state, an alert on the page and a line `ui: record: skipped` in the server output; the agent shortens each `picked` value and each preview line to 2000 characters and `…`.
  Tests after the fix wave (macOS, Maven on JDK 27, 2026-12-03): `mvn -B verify` and `mvn -B verify -Plocale-tr`: `smoker-core` 173, `smoker-agent` 516 (7 skipped), `smoker-cli` 853 (3 skipped), `smoker-ui` 539 (Vitest, 40 files) pass;
  IT 24 of 25 pass. `SelfTestIT#uiRecordsAScenarioAndItsRunPasses` failed in both builds: the screen of the Mac was locked (`CGSSessionScreenIsLocked` true, demo input `no focus demo.name`).
  The re-review of the fix wave found one new defect of I-1: the default `Matches` of a shortened value could never match. Corrected in fbadf6a (`picked.cut`; the default is the regex of the kept start and `[\s\S]*`; a surrogate pair is not split).
  Focus of the demo input (2026-12-03): with the screen unlocked, the record IT still failed in a full build on the Mac, on the Windows PC (through Rex) and in 1 of 3 Windows CI jobs (run 47145475092): the demo JVM did not get the keyboard focus of the OS.
  A JVM that a background process starts (Maven under Rex or under a terminal that is not in front, a hosted runner job) does not always get that focus. A `java.awt.Robot` click on the field did not help (cf0b6bb, reverted in 3521be3; CI run 47148401154 failed in 2 of 3 jobs).
  Since 6b66ab3, `type` gives the field `FOCUS_GAINED`, the key events and `FOCUS_LOST` through `KeyboardFocusManager.redispatchEvent` on the EDT. So the IT does not prove the OS focus path of typing; check X-17 covers it with real input.
  `RecorderSpinnerTest.typedTextRecordsOnTheSpinner` failed 3 times on macOS (once in WP-12, twice on 2026-12-03; reproduced in 1 of 3 runs of the module with `-Plocale-tr`). Cause: a real `FOCUS_GAINED` of the first field after the activation of the test window came after the synthetic events of the test and reset the start text of the edit.
  The test window now takes no OS focus (`setFocusableWindowState(false)`); 5 of 5 runs of the module passed after the change.
  Tests after these changes (2026-12-03), macOS, Maven on JDK 27: `mvn -B verify` on head 6b66ab3 passes (`smoker-core` 173, `smoker-agent` 518 (7 skipped), `smoker-cli` 853 (3 skipped), `smoker-ui` 540 (Vitest, 40 files), IT 25).
  `mvn -B verify -Plocale-tr` with the change of `RecorderSpinnerTest` passes with the same counts. A `-Plocale-tr` build on 6b66ab3 before that change failed in `RecorderSpinnerTest` only.
  Windows PC (JDK 25, through Rex, head 6b66ab3): `mvn -B verify` passes (`smoker-core` 173, `smoker-agent` 518, `smoker-cli` 853 (25 skipped), `smoker-ui` 540, IT 25).
  Windows CI run 47156820965 (head 6b66ab3): `default`, `locale-tr` and `locale-tr-jre8` pass, IT 25 in each.
  `docs/wp-13-windows-check.md` has the new checks X-17 to X-20. Open from the review (known limits, not corrected):
  - M-1: a failed append of the agent drops the event for good (no second try); a lost `phase` `ready` leaves `The application starts…`.
  - M-2: a child that ends before `record.json` shows its reason only to an open stream; a reload shows `No recording.`
  - M-3: `POST /record/stop` and `GET /record` need a valid `session.json`; `DELETE` of a session is not refused during a recording; after a restart of `ui` a session that is not in the list is not seen.
  - M-4: a killed CLI process leaves the application with its agent; a later recording of the session can then have two writers of `events.jsonl` (macOS, Linux) or a 500 at the clear (Windows, probable).
  - M-6: after the user closes the application, the page shows the controls and then `The application does not answer.` until the `after` commands end.
  - M-7: `PickHighlight.hover` resolves the locator at each mouse move (the control two times); same behavior, more cost.
  - M-8: dead code: `SessionRecord.Tail.answers`, `answer()` and `KEPT_ANSWERS` are used by tests only.
  - M-10: on the scenario page each 404 of the undo request counts as taken back, also for a session that is gone.
  - M-11: each `steps` event has the full list, so `events.jsonl` grows with the square of the step count; the fold test uses one step for each event.
  - M-12: the HTTP pool has 4 threads; a save holds one up to 30 s and a command up to 2 s, so a hung application makes the pages slow.
  - M-13: `The application starts…` has no end when the agent is not in the application or fails before the control starts; the stop still works.
- Tests that can be unstable (seen in the reviews, not seen to fail): `RecorderStepsTest.aNewSnapshotSetsUnsavedTrue`, the period tests of `UiStreamsTest` (wall clock), `RecorderControlTest.aliveEdtIsFalseWhileTheEdtIsBusy` (margin about 0.9 s).
- Not tested: Linux, a browser other than Chrome on Windows, the select mode of `Wait for…` on an application that is always on top,
  the effects of the focus loss on `p2.product`, a modal dialog of a real application during a command, Ctrl+C on `ui` during a recording, Linux, a browser other than Chromium, a screen reader.

## State on 2026-12-02 (WP-12)

- WP-12 (web UI, part 3: approve, scenario editor, baseline, undo; R-59 to R-62) is complete. Merged to `master` in PR #44 (commit 7e9981d, 2026-12-02).
  Windows CI run 46946720040 (commit f9f0a22, started by hand: the pull request started no run, cause not known) passes in `default`, `locale-tr` and `locale-tr-jre8`.
  The check on `p2.product` is done (2026-12-02, commit 7e9981d, `docs/wp-12-windows-report.md`, scripted through the API from a Mac with Rex): W-1, W-2 and W-5 to W-13 pass; W-3, W-4 and W-14 pass through the API.
  Nobody looked at the pages in a browser on Windows. Findings: step 6.3 of the procedure named a step with `x` and `y`, which has no `Edit` (procedure corrected); `ui` ended before step 16 without output (cause not known, no JVM stayed).
- Built: `Approve` (the CLI and the server call it; the output of `approve` did not change), `SessionApprove`, `SessionBaseline`, `SessionScenarioEdit`, `SessionUndo`, `SessionWrite`, `ScenarioCheck` (`smoker-core`), `ScenarioFiles.writeGoldenAtomic`;
  the requests `POST .../approve`, `GET .../edit`, `GET .../components`, `PUT .../scenarios/{key}`, `POST .../undo`, `POST .../names/baseline` and `.../baseline/undo`; the approve on the step and scenario pages of a run, `Write baseline`, the undo line, the mark `no golden`, the editor page with the step form and the component list.
  README sections "Approve from the UI", "Baseline and undo from the UI", "Editor requests", "Baseline in the UI", "Undo", "Approve in the UI", "Scenario editor". `docs/architecture.md` section 3c. `docs/development-plan.md` R-59 to R-62 and the WP-12 task list.
- Tests (macOS, Maven on JDK 27, 2026-12-02, after the last code change): `mvn -B verify` passes: `smoker-core` 158, `smoker-agent` 463 (7 skipped), `smoker-cli` 714 (3 skipped), `smoker-ui` 462 (Vitest, 36 files), IT 24.
  `mvn -B verify -Plocale-tr` passes with the same counts.
  `SelfTestIT#uiApprovesEditsAndWritesTheBaseline` alone: 2 runs alone (23.6 s and 22.9 s) and one run in each full build (22.9 s), all passed. The first run passed; no assertion needed a change of the product code.
  One run of the full build before the IT was written failed once in `RecorderSpinnerTest.typedTextRecordsOnTheSpinner` (`smoker-agent`, not changed in WP-12); the test passed alone and in the two full builds. The cause is not known.
- Audit (2026-12-02), done by the author with Playwright (Chromium) at 1280 px and 480 px, light and dark. Pages: the step page and the scenario page of a run (button, question, `Approved`, refused), the scenario page (undo line and question, mark `no golden`),
  the editor page (list, marks, the form of each of the 8 action types, the component list, a check error, the save question), the Names page (question, undo line and question).
  One P1, corrected: a check problem of a new step (a `WAIT_FOR` with `matches` `(`) showed only in the alert list, and the focus went to the list. The save gave the step its id before the check, and the page knows a new step only by its place.
  Now the problem has `index` (commit a7bc603, `SessionScenarioEditTest`, `UiApiTest`); in the browser the form opens and the `Matches` field has the focus and `aria-invalid`. No P0 and no other P1 finding.
  Measured contrast (computed styles of all text of enabled elements): the lowest value is 6.12 to 1 (light) and 7.00 to 1 (dark) on the static states; the meta text of the active option of the component list is 5.10 to 1 (light) and 4.90 to 1 (dark). No horizontal scroll at 480 px.
  `impeccable detect` (JSON) on the 17 TypeScript and CSS files that WP-12 changed in `smoker-ui` (without tests): `[]`. On five URLs (editor, scenario, Names, scenario of a run, step of a run, 1280 px): `[]`. The saved report is `.impeccable/audit/2026-12-02T12-50-22Z__smoker-ui-src-main-frontend-src.md` (not in Git); its score (18 of 20) is the judgment of the auditor.
  Open P2: the folds (`Time limits and ignore rules`, `More`, `Settings and file`) show the native triangle (`plain-fold`, as in WP-10 and WP-11).
  Open P3: the save question says `The goldens of s001` for one step. The `WAIT_FOR` form shows the present value and the proposed regex side by side without a label (`Kerem Kerem`). The refused text shows the server prefix `approve:`. The description is a one-line field and cuts a long text.
  Not done: keyboard use beyond the unit tests and the Task 11 check, a screen reader, a touch test, the 409 state `Load again` in a browser.
- Final review fix wave (2026-12-02): an undo slot is bound to the files of its address, and `DELETE` of a session or a new list entry deletes its store;
  a save checks the rules of the file reader before it writes (400, no write) and `locator.index`; a failed reload after a write still gives `saved`; `ignore` is merged into the object of the file and sent only when changed;
  an approve of a step that is not in the run gives 404; `Save` stays available with `canSave` false; the 409 `needs no approve` shows no `Approved`; a log-hit step with the state `done` shows the log note.
  The README and `docs/wp-12-windows-check.md` (W-6, the layout of the file, the Git author, W-14) are corrected.
  Tests after the wave (macOS, Maven on JDK 27, 2026-12-02): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 160, `smoker-agent` 463 (7 skipped), `smoker-cli` 724 (3 skipped), `smoker-ui` 468 (Vitest, 36 files), IT 24.
- Known limits (README "Editor requests" and "Scenario editor"): the root time limits are checked on each save (a limit of 0 or a limit as text blocks a save until it changes);
  a damaged golden gives `no golden` on each step of the page `Scenario`; the page does not say the limits of the component list (`compare` `named`, the first `maxRows` rows, a window that was not open);
  a step page of a run reads `run-result.json` about 4 times (the load time is a part of the Windows check, W-14); `SELECT` with `value` and `path` uses `path` for a `JTree` and `value` else (from the code, not tested).
- Open after the final review (accepted, not corrected): a `SELECT` step with only `path` on a combo box, a list or a tab pane passes the check of the editor;
  from the code, the replay then fails, on a combo box or a list with a `NullPointerException` (not tested). After an approve, a step with a log hit shows
  `An approve does not repair this step: the log has a hit.` and not `Approved…`. Smaller open points of the pages: an old run page shows the refusal text also for a passed step;
  `Saved.` stays after an undo and a reload; a pick of another component keeps the hidden `className` and `windowTitle` of the locator; no HTTP test takes back an editor save;
  the undo line of a damaged `change.json` cannot be dismissed; the password hint uses the type name `JPasswordField`.
- Not tested: the pages in a browser on Windows, Linux, a browser other than Chromium, a run that starts from the command line during a write of the server, the time of last change on NTFS after a Git checkout (spec section 17).

## State on 2026-12-01 (WP-11)

- WP-11 (web UI, part 2: `Run`, `Stop run`, live status, token; R-54 to R-57) is complete. Merged to `master` in PR #37 (commit e1b7c95, 2026-12-01).
  The first Windows CI run (46611581310, commit 256f861) failed in three tests, before the integration test: two tests of the live page looked at the stream before React closed it, and `SessionDataRunsTest` assumed the default charset. The tests are corrected; the product code did not change. The second run (46612996721, commit da019d5) passes in `default`, `locale-tr` and `locale-tr-jre8`:
  `smoker-core` 129 (1 skipped on JRE 8), `smoker-agent` 432, `smoker-cli` 596 (17 skipped), `smoker-ui` 332, IT 23.
  The completion criterion passed on 2026-12-01. The check on `p2.product` is done (2026-12-01, commit 9a3983d, `docs/wp-11-windows-report.md`, scripted): V-1 to V-7 and V-9 to V-12 pass (V-12 with a JDK 25). On Windows, Ctrl+C on `ui` ends only `ui`, the run goes on (F-31, accepted by the owner, no code change). The owner clicked `Run` and stopped a run (`20261201-154056`). The owner saw the row of the live page change.
  Procedure: `docs/wp-11-windows-check.md` (V-1 to V-12; V-12 is optional).
- Built: the token (header `X-Smoker-Token`, rule 6); `run --session --run-id`, `run.lock`, `stop-request`, `job-progress.json`, `cli-output.log`; the key `stopFile` of the agent;
  `SessionLive` and the event stream (`UiStreams`, 16 streams, a guard thread for a write over 5 s); `UiRuns` (start, stop, one run at a time); `Run` on the Overview; the live page with `Stop run`;
  the statuses `Running`, `Waiting` and `Stopped`. README sections "Run from the UI", "Live state of a run", "Live page of a run". `docs/architecture.md` section 3c.
- Tests: `mvn -B verify` and `mvn -B verify -Plocale-tr` on macOS (Maven on JDK 27, commit 256f861; after it only tests and documents changed): both pass.
  `smoker-core` 129, `smoker-agent` 432 (7 skipped), `smoker-cli` 596 (3 skipped), `smoker-ui` 332, IT 23.
  `SelfTestIT#uiStartsARunShowsItLiveAndStopsIt` alone: 3 runs of 22.4 to 23.0 s each, all passed (also after the final-review fixes, 2026-12-01).
- Audit (2026-12-01), done by the author with Playwright (Chromium) at 1280 px and 480 px, light and dark: no P0 and no P1 finding. The scores (18 of 20 in the report file of the task) are the judgment of the auditor; no scored report of the tool was saved.
  Pages: Overview (ready, run in progress, no agent jar), run page (in progress, stop question, `Stopping…`, stopped, no result with log).
  Measured contrast (computed styles of all text): the lowest value is 6.12 to 1 (light) and 7.00 to 1 (dark); the new elements measure 6.39 to 1 or more. No horizontal scroll.
  `impeccable detect` (JSON) on the 15 TypeScript and CSS files that WP-11 changed in `smoker-ui` (without tests): `[]`. `impeccable detect` on the URLs of the Overview and of one stopped run page (1280x800 and 480x900, with `?token=`): `[]`;
  the output does not show what the browser loaded. Not scanned by the detector: the live page of a run in progress, the stop question. The element rules of the audit were not run as a scored audit.
  Open P2: the folds (`Run details`) show the native triangle (`plain-fold`, as in WP-10).
  Open P3: the Overview shows two links `Open run` while a run is in progress (the card and the section). A stopped run shows the status `Error` on the scenario rows and `Stopped` in the title (the design says so).
  Not done: keyboard use of the live page beyond the unit tests, a screen reader, a touch test, a saved audit report.
- Known and accepted: the live page counts the steps of the scenario; the finished run counts also the startup entry (3 steps after 2 steps live). A scenario that did not run shows its key in the result.
- F-32 (pick in a combo box) and F-33 (close of a window), from a recorder test of the owner on `p2.product` (2026-12-01), are corrected (PR #40, merged 2026-12-01, commit 5e6ed8b).
  `mvn -B verify` and `-Plocale-tr` on macOS: `smoker-core` 136, `smoker-agent` 444 (7 skipped), `smoker-cli` 596 (3 skipped), `smoker-ui` 332, IT 23.
  Windows check on `p2.product` (2026-12-01, JRE 8, real clicks of the owner): 8 steps as expected (`SELECT` for each pick, `SET_TEXT` on the combo box, no step for the arrow, `CLOSE_WINDOW` for the X of `Settings`).
  Two replays: the picks and the close replay as recorded. Five steps FAIL, all on the model combo box: its filter uses a `KeyListener`, and the replay sets the text without keys. Known limit, not corrected.
  Not tested: a pick with the keyboard (gives no `SELECT`).
- F-34 (the replay acted behind a modal dialog) is corrected (PR #41, merged 2026-12-01, commit 5a04e58): `ModalGuard` gives ERROR. Six of the 12 tests in `ModalGuardTest` fail on the old code.
  `mvn -B verify` and `-Plocale-tr` on macOS: `smoker-core` 136, `smoker-agent` 456 (7 skipped), `smoker-cli` 596 (3 skipped), `smoker-ui` 332, IT 23.
  Windows check on `p2.product` (2026-12-01, commit 770b6ca, JRE 8, scripted): a click on the main window behind `Settings` gives ERROR `blocked by the dialog "Settings"`, and the next step does not run. The close and a new opening of `Settings` are allowed.
- R-58 (`stopOnFail`, design `docs/superpowers/specs/2026-12-01-stop-on-fail-design.md`) is merged (PR #42, 2026-12-01, commit 770b6ca). An agent key, off by default.
  `SelfTestIT` checks it in the greet test (`run-stop`): 3 steps, FAIL, the warning in the console, `report.html` and `job-result.json`, kept goldens after `approve`.
  `mvn -B verify` and `-Plocale-tr` on macOS: `smoker-core` 136, `smoker-agent` 463 (7 skipped), `smoker-cli` 597 (3 skipped), `smoker-ui` 332, IT 23.
  Windows check on `p2.product` (2026-12-01, commit 770b6ca, JRE 8, scripted): a wrong golden in s001 of four steps. Without the key four steps run; with the key one step, FAIL, and the warning with 3 steps.
  The same in a suite (2 application starts, the retry stops at s001 too) and in a session run. A stable scenario gives PASS with and without the key. `--stopOnFail yes` gives exit code 2. `chatbot.properties` did not change.
  Not tested: a run from the UI with the key, a log hit or a `WAIT_FOR` timeout on `p2.product` (unit tests only).
- F-30 (`junit.xml` did not show the error of a scenario with finished steps; from before WP-11) is corrected (PR #38).
  Tests on macOS, default locale and `-Plocale-tr`: `smoker-core` 136, the other counts as above. A real stopped run of the IT has the test case `scenario` with `run stopped by the user`.
- Not tested: Linux, Ctrl+C on `ui` during a run in a terminal on macOS and Linux, the pages in a visible browser on Windows beyond the opening page, a browser other than Chromium, a screen reader, a product with the simulator.

## State on 2026-11-30 (WP-10)

- WP-10 (web UI, part 1: sessions and data views, R-50 to R-53) is code complete. The final review and three fix rounds are done.
  Merged to `master` in PR #29 (commit 61160c5, 2026-11-30).
  WP-10 is complete. The check on `p2.product` is done (2026-11-30, commit 61160c5, JRE 8): `docs/wp-10-windows-report.md`.
  U-1 to U-5, U-8 and U-9 pass. U-6 passes with finding F-27, U-7 with a difference. U-10 (OneDrive) is out of scope: the owner does not use OneDrive (2026-11-30). The owner looked at the pages: they look right.
  Follow-ups, done: F-27 (a screenshot showed the windows in front of the application; PR #32, commit e197944, see below);
  a card of a damaged `session.json` keeps the name and the last run; runs of the same minute show seconds on `Runs` and `History` (both PR #33, merged 2026-11-30, commit 1fcf6d1).
  A card of a missing folder still shows the id: `sessions.json` has no name. The Overview of a damaged session says `Not known: the session files are damaged.` (Scenarios and Names) when the scenario list gives no file.
  The page `Scenarios` of a session with a damaged suite shows the error, not `No scenario yet`. A damaged `session.json` gave an alert there before too (from the code).
  Tests after the follow-ups, macOS, default and `-Plocale-tr`: `smoker-core` 128, `smoker-agent` 421 (7 skipped), `smoker-cli` 430 (3 skipped), `smoker-ui` 264, IT 22.
- Built: `session.json`, `run --session`, `lint --session`, the `dir` field of `job-result.json`, the `ui` command, and the module `smoker-ui` (12 routes).
  README sections: "Session folder", "Web UI", "Lint of a session".
  `docs/architecture.md` section 3c describes the server. `docs/development-plan.md` has decision 10, WP-10 to WP-15 and R-50 to R-53.
- Tests: `mvn -B verify` on macOS, with Maven on JDK 27, default locale, after the final review fix wave (2026-11-30).
  `smoker-core` 128. `smoker-agent` 417 (7 skipped). `smoker-cli` 428 (3 skipped). `smoker-ui` 262 (Vitest). IT 22.
  The same counts pass with `-Plocale-tr`.
- Audit (Impeccable, Chromium, macOS): no P0 and no P1 finding.
  Open P2: three folds show the native triangle (`plain-fold`).
  The earlier P2 about the Home card is closed by the final review fix wave: a card shows the error of each damage in the warn tint,
  and a new empty session shows `No scenario yet` (the field `noScenario` of the session summary).
  Open P3: the wording of the error page, a narrow path box on the empty Scenarios page, and a 16 px overflow of Home at 240 px width.
  The detector (`impeccable detect`) gives `[]`.
- Open: `install-node-and-npm` failed once on JDK 27 during Task 8. The later builds passed.
  Open: `mvn clean` failed once on macOS with `Failed to delete .../smoker-ui/target/node/node_modules/npm`. The second run passed.
  The cause of both failures is not known.
  After `mvn clean`, a build unpacked Node.js from `~/.m2` and downloaded nothing. Whether `npm ci` asked the registry is not known.
- F-27 (PR #32, 2026-11-30): the windows of the application paint into the screenshot, on the EDT with a limit of 2 s. The screen is not copied.
  `ScreenshotsTest` (4 tests) fails on the old code. The pictures of the demo in the IT on this Mac show the application; before, they were black.
  `mvn -B verify` and `-Plocale-tr` on macOS (Maven on JDK 27): `smoker-core` 128, `smoker-agent` 421 (7 skipped), `smoker-cli` 428 (3 skipped), `smoker-ui` 262, IT 22.
  Windows check on `p2.product` (2026-11-30, JRE 8, full-screen window of another process on top): PASS, the three pictures show the application only.
  The chat window hides the clock window in these pictures (Java gives no window order).
  Not tested: Linux, heavyweight AWT components, Session 0.
- `screencapture -x` of the whole screen of this Mac gave a black picture. The cause is not known.
- Final review fix wave (2026-11-30): a new empty session is a hint, not an alert. `sessions.json` is read at each call.
  A broken suite file deletes no old run. A path with a shell character gives no command. `prune` deletes only folders with a run id name.
  The README says that another user of the PC can change a session (no login). A start token came later with WP-11 (R-57).
  The Vite dev proxy sets `Host` and `Origin` for the target (tested with `curl`).
  Second round: a read error of `sessions.json` is retried (3 times, 50 ms), then the API gives 500 and `ui` gives exit code 2; the file stays.
  Two processes that add at the same moment can lose an entry (no lock between processes).
  Third round: only a missing file (no link in its place) is an absent list; every other read error, also a dangling link, is a read error. Bytes that are not UTF-8 are a damaged file.
- Windows CI on PR #29 (commit 951dc9b, run 46351612196, GitHub-hosted): `default`, `locale-tr` and `locale-tr-jre8` pass.
  Counts: `smoker-core` 128 (1 skipped on JRE 8), `smoker-agent` 417, `smoker-cli` 428 (15 skipped), `smoker-ui` 262, 22 IT.
  The skipped CLI tests need POSIX permissions, so a locked `sessions.json` on Windows is not tested. The junction tests of `runs/` passed.
  The first run (46350569383, commit ebfbcbe) failed in one test, `UiServerTest.aClientThatDisconnectsPrintsNoStackTrace`.
  The test aborted before the server read the request. Now it aborts after that, and the test passes.
- Not tested: on Windows file locks. Linux, a build behind Nexus, a remote desktop.
- Not tested: the GitLab image `maven:3.9-eclipse-temurin-21`, the application of a product with the simulator, and the links in browsers other than Chromium.
- Not tested: a screen reader, touch, and keyboard use beyond the audit (Tab, arrow keys, Home, End).
- Not tested: TypeScript 7 against earlier versions, and the layout of the Nexus proxy for Node.js and for `npm ci`.

## State on 2026-11-29 (field findings F-25, F-26)

- Merged to `master` on 2026-11-29, without a pull request: the recorder toolbar takes no focus (F-25), and a click on a table header records
  its column (F-26). The README sections "Recorder toolbar" and "Table header" describe them.
- The self-hosted runner `CARLOSCARMEN` is removed: the repository is public. `.github/workflows/windows.yml` uses
  GitHub-hosted runners (JDK 21 and JRE 8); a push to `hosted-check/**` runs it without a pull request.
  `pilot-check.yml` is removed: a hosted runner has no `p2.product`. Checks on `p2.product` run by hand on the Windows PC.
- Tests on GitHub-hosted Windows with JRE 8 (default and `-Plocale-tr`): 124 in `smoker-core`, 417 in `smoker-agent`, 152 in `smoker-cli`, 21 IT. `RecorderToolbarFocusTest` runs on Windows only.
- On commit 7afbfa8 the hosted `locale-tr` build (JDK 21) failed once in `RecorderCellEditTest.enterEndsTheEditAndMovesDown`
  and `RecorderStepsTest.closeEndsTheSnapshotThreadOfAPendingStep`, and passed when rerun. The first test failed again on 2026-11-30
  (JRE 8, run 46482313823). F-28 (PR #34, merged 2026-11-30, commit f4cbacb): a check that an earlier event queued recorded the end of the edit without the Enter key.
  Two new tests in `RecorderCellEditTest` reproduce the lost step; they fail on the old recorder. `mvn -B verify` and `-Plocale-tr` on macOS: `smoker-agent` 423 (7 skipped), the other counts as before.
  Windows CI on PR #34 (run 46489967667): three jobs pass, `smoker-agent` 423, `smoker-cli` 430 (15 skipped), 22 IT. Which event came before Enter on the runner is not known.
  `RecorderStepsTest`: the ping in `Quiescence.edtResponds` caught the interrupt of `close()` and did not keep it, so the snapshot thread
  waited until `stepTimeoutMs`. Now it keeps the interrupt. A new test with a busy EDT reproduces the fault. That this was the event on the runner is
  probable, not known.
  F-29: an event of the edit, or Enter, directly before a fast click put `SET_CELL` after the step of the click. Now `SET_CELL` (and the `KEY` step) comes
  before it. Two new tests in `RecorderCellEditTest` fail on the old recorder. Merged in PR #36 (commit c31b756, 2026-11-30).
  `mvn -B verify` and `-Plocale-tr` on macOS after these fixes: `smoker-core` 128, `smoker-agent` 426 (7 skipped), `smoker-cli` 430 (3 skipped), `smoker-ui` 268, IT 22.
- Not tested: the new tests on macOS and Linux, JIDE components, the field application. JIDE support is open and needs a design.

## State on 2026-11-25 (WP-07)

- WP-07 tasks 1 to 3 and 5 to 7 are code complete on branch `wp-07-ci-report` (F-18, R-34, R-40a, R-41, R-42):
  `run --label` and `job-result.json`; `report --merge` with `--history`, `--run-id` and `--ref` (last 20 runs, `unstable`);
  the keys and options `locale`, `timeZone`, `lookAndFeel` and `windowSize` with the result fields and `warnings`;
  `check-release`; `lint --baseline` and `lint --write-baseline`. The README sections "Stable conditions", "Matrix report",
  "Release guard" and "Lint baseline" describe them. `docs/architecture.md` section 3b has the class map.
- WP-07 is not complete. Task 4 (the GitLab jobs) and R-02a come in the field phase (decision 8). F-18 stays open.
- Windows CI on PR #27 (commit dcc9076): `default`, `locale-tr` and `locale-tr-jre8` pass. Merged as 5a72a44.
- Windows check on `p2.product` (2026-11-25, pilot-check run 45648197103, JRE 8): all checks pass. See `docs/wp-07-windows-report.md`.
  The four keys reach the application; with Equinox `-nl tr_TR` the locale becomes `tr-TR` and the result has a warning.
  `windowSize` changes the first main window, which is the clock frame of `p2.product`, not the chatbot window.
  `report --merge` gives relative links, `file:///D:/` links for another drive and `file://localhost/D$/` links for UNC paths.
  The PC has no JRE 21 in the usual folders.
- Not tested: the Maven/Tycho example and the pipeline examples in the README; `-Djava.locale.providers=COMPAT` on JRE 21;
  the links of the merged page in a browser.
- Tests (`mvn -B verify` on macOS, default locale): 124 in `smoker-core`, 401 in `smoker-agent`, 152 in `smoker-cli`, 21 IT (after the fix wave of the final review). The same counts pass with `-Plocale-tr`.

## State on 2026-11-25 (before WP-07)

- WP-06 tasks 2 to 7 (recorder: tree `SELECT`, double-click and right-click, `SET_CELL`, spinner `SET_TEXT`, golden preview,
  move and group) are code complete; merged in PR #25 (2026-11-25). WP-06 is not complete: the usability test
  and the corrections (tasks 1 and 8) come in the field phase (decision 8). F-13 and F-21 stay open until then.
  R-20a passes on the demo (SelfTestIT, `recorder.json`).
- Tests: 92 in `smoker-core`, 386 in `smoker-agent`, 87 in `smoker-cli`, 17 IT. They pass on macOS (default locale and
  `-Plocale-tr`). Earlier results: Linux with Xvfb and the Windows CI (PR #18) passed with the earlier counts.

## State on 2026-11-23

- `master` holds WP-01, WP-02, WP-09, WP-03, WP-04 and WP-05. All six work packages are complete; their completion criteria passed.
- WP-05 (suite mode and lifecycle) is complete; merged in PR #15 (2026-11-22). F-03, F-04, F-10 and F-11 are closed.
  `run --suite`, the reset step, the three-stage stop and the agent configuration file (`config=<file>`).
  The Windows check on `p2.product` (2026-11-22, commit 8799100): R-36 (20 scenarios, 1 start), R-38 (20 stops),
  R-39 (`out` path with `;` and a space) pass; R-37 passes in the Windows CI with `DemoSimulator`. See `docs/wp-05-windows-report.md`.
  `p2.product` does not stop Equinox when its windows close: each stop ends at stage 2. Stage 1 now ends when no main
  frame shows, so stage 2 starts at once, not after `stopTimeoutMs` (PR #16, merged 2026-11-23; checked on `p2.product` on 2026-11-24: the stop takes 2 s with a 30 s limit, see the report).
- WP-03 (`WAIT_FOR`, F-02, R-23a) was merged on 2026-11-17 (PR #5). R-23a passes on the demo (`wait.json`, SelfTestIT).
  Windows run and manual walkthrough of `Wait for…`: pass (`docs/wp-03-windows-report.md`). Follow-ups from the
  walkthrough: the toolbar writes what it shows to the record log (PR #6), the picker gives no border to a `JViewport` (PR #7).
- WP-04 (log analysis) is complete; F-08, F-09, F-22 and F-24 are closed. Merged in PR #11; PR #13 keeps the console
  lines of each thread apart. Demo checks pass (SelfTestIT). The Windows check on the pilot (2026-11-22, after PR #13):
  5 of 5 runs pass, and 3 of 3 `jre8` runs give 28 hits. See `docs/wp-04-windows-report.md`.
- WP-09 follow-up, PR #17 (merged 2026-11-23): `Save` in the recorder writes `<scenario>.lint.json`, so the
  naming assistant operates without a run; `record` prints the lint summary. `JSpinner` and `JSlider` are interactive
  (lint entries). `record` creates the scenario folder. Windows CI passes. The Windows check on `p2.product`
  (2026-11-23, commit 5daf8df): N-1 to N-6 pass; the record session gives 14 components, 14 proposals (100 %), the
  same table as on macOS. See `docs/wp-09-windows-report.md`. Through Chrome Remote Desktop the application windows
  looked empty; the record sessions with the environment variable `J2D_D3D=false` operated (now in `README.md`,
  "Remote desktop"). Follow-ups of that check, plan item 13 (PR #21, merged 2026-11-23): the password
  warning comes at the first editing key, the toolbar shows `paused` or `RECORDING`, a save with no steps while
  paused gives a hint.
- WP-09 follow-up, PR #18 (merged 2026-11-23), items 10 and 11 of the plan: a generated field name
  (`jButton1`) gives way to the text and the label; a labeled component without a field gets the label text
  (source `label`). The lint table and the report have a `label` column; the summary counts `from labels`.
  Procedure for the Windows check of PR #17 and PR #18 on `p2.product`: `docs/wp-09-windows-check.md` (needs the
  owner for the record session).
- The record log and `app-output.log` are in the console charset of the application (Cp1252 on Windows), not UTF-8.
  PR #8 (merged 2026-11-19) makes the `[smoker]` texts ASCII and documents this in `README.md`.
  Windows record session: the record log has no non-ASCII byte (PR #8 comment).
- Windows CI (PR #9, merged 2026-11-19): `.github/workflows/windows.yml`. It used a self-hosted runner until 2026-11-29 (see above).
  Follow-up: move `actions/checkout@v4` to v5 (Node.js 20 warning).
- Pilot goldens approved again on Windows on 2026-11-16 (`docs/wp-01-handoff.md` section 5).
- Decision 6 (2026-11-15): test reports go into `docs/` on GitHub, not Confluence.
- Open findings: F-02 fixed in the tool, untested on a product with the simulator. F-08, F-09, F-22, F-24 are closed (WP-04).
  F-03, F-04, F-10, F-11 are closed (WP-05); F-04 is tested with `DemoSimulator` only, not with the hardware simulator.
- SelfTestIT startup failure of 2026-11-15: root cause fixed in 7c7458c (the startup check read `Window.isShowing()`
  off the EDT and could see a frame inside its constructor). 2 of 100 demo starts failed before, 0 of 100 after.
  If a failure recurs, keep `smoker-it/target/failsafe-reports` and `smoker-it/target/it-work`.
- Do not type into the demo windows while SelfTestIT runs on a desktop: they take the focus, and a key press changes a text field.
- Test isolation: a test must not leave a window that reports "showing". `Window.getWindows()` keeps it for later test classes.
  A test that makes a `Recorder` calls `recorder.close()` in `@After`. An open recorder keeps a snapshot thread that
  pings the EDT, and these pings delay the quiet wait of later tests (JRE 8 job on Windows, PR #25).
- Next in plan order (decision 8): the field phase: Milestone 1, WP-06 tasks 1 and 8, WP-07 task 4. The code tasks of WP-06 and WP-07 are done.
- Not verified: JRE 21 at run time on a target application, a product with the hardware simulator.
  JRE 17 (Temurin 17.0.5) operates on spike.master (WP-04 Windows check).

## Decisions already made

- Smoke tests run on Windows only: the target applications load Windows DLLs (2026-11-15).
- Pilot application for WP-01 (2026-11-14): p.osgi.ds. `p2.product` for the five-step scenario, `spike.master` for HANG. No simulator: F-02 and F-04 stay untested until WP-03 and WP-05.
- Naming rule `<view>.<widget>` applies to all teams.
- Lint results fail the pipeline from version 1.1, against a baseline file (only new results fail).
- WP-09 (naming assistant) follows WP-01.
- Development continues before Milestone 1 (decision 8, 2026-11-24). A work package without its field tasks is "code complete", not complete.
- The JRE matrix is JRE 8 and JRE 21 (decision 9, 2026-11-24). No JRE 11 or JRE 17 jobs or runners.
- The Windows workflow has two jobs, `default` (JDK 21, `en`) and `locale-tr-jre8` (JRE 8, `tr_TR`), and one run for each commit: the pull request, or a push to `hosted-check/**` when no pull request exists. A push to `master` and a change only to `**.md`, `docs/**`, `.impeccable/**` or `.claude/**` run no build (decision 12, 2026-12-06). A Windows CI pass means these two jobs.
- Open: number of developers.

## Working rules

- Work one work package at a time, in the order of the plan. State the WP and the finding IDs in each commit message.
- Each work package has a completion criterion in the plan. Do not report a work package as complete before the criterion passes.
- When a change alters the scenario or golden file format, update `README.md` and the demo scenarios in the same commit.
- Write documentation in Simplified Technical English: short sentences, active voice, one term for one thing.
- Commit with the GitHub noreply address `6750412+taetrus@users.noreply.github.com`. GitHub rejects a push that contains
  the private address (GH007). The repository config (`git config --local user.email`) sets the noreply address.
