# Integration test

`SelfTestIT` in `smoker-it` starts the CLI, the agent and the demo application as processes.
Run it with `mvn -B verify`. It needs a display.

## Demo application and test input

The integration test runs `run`, `approve`, `run`, `run` on `smoker-demo/scenarios` and `run` on
`smoker-demo/scenarios-failing`. It expects NO_GOLDEN, PASS, FAIL with `CHANGED …#demo.lang`, ERROR for `empty-name` and HANG.
`empty-name` gives FAIL for s001 (a log hit) and ERROR for s002 (the action throws an exception).
It also adds a step, removes a step and approves one step, and checks the golden file after each change.
It copies the scenarios to `smoker-it/target/it-work` and does not change the files in the repository.
The CLI and the demo application use the JVM and the locale of the test.
The demo application has two system properties for the log analysis (WP-04).
`-Ddemo.logPanel=true` shows a "Log" panel with the buttons `demo.logTrace`, `demo.logInfoError`, `demo.printTrace` and `demo.exit`.
The panel is off by default, so the goldens of the other scenarios do not change.
`-Ddemo.equinoxError=true` prints an Equinox start error to `System.out` before the UI is built.
`smoker-demo/scenarios-log/` holds `log.json` and `exit.json`. Both need `-Ddemo.logPanel=true`.
`-Ddemo.recorderPanel=true` shows a panel on the east side with a tree (`demo.tree`), an editable table (`demo.items`),
two popup menus and a spinner (`demo.count`) for the recorder scenarios (WP-06). The panel is off by default.
`smoker-demo/scenarios-recorder/recorder.json` (9 steps in three groups) and `smoker-demo/scenarios-failing-recorder/bad-cell.json`
need this option. The integration test checks R-20a with them: NO_GOLDEN, then PASS, a changed value gives FAIL,
and a value that the cell editor refuses gives ERROR.
`-Ddemo.localePanel=true` shows a label `demo.localeText` on the west side (WP-07, R-34). It shows a fixed instant and
the number 1234567 in the default locale and time zone. For `en-US` and `UTC` the text is `1 January 1970 14:00  1,234,567`.
The panel is off by default. `smoker-demo/scenarios-locale/locale.json` and its golden need this option and the run options
`--locale en-US --timeZone UTC`. The integration test checks that the run passes on a PC with the locale `tr_TR` and
the time zone `Europe/Istanbul`, and that the same run without the two options fails.
`-Ddemo.holdLock=<file>` (WP-11) makes the JVM open the file and hold an exclusive lock on it until the JVM ends. Nothing releases the lock before that.
Another process sees with `tryLock` that the application lives. `-Ddemo.queryDelayMs=<ms>` sets the delay of the answer to `Query` (default 3000).
`-Ddemo.inputFile=<file>` (WP-13) starts a reader thread. It reads the file every 100 ms and acts only on complete lines (UTF-8, tab-separated).
`click<TAB><name>` posts mouse pressed, released and clicked events to the window of the showing component with this name, at the center of the component.
Swing gives them to the component under that point, as for a real click: a visible glass pane (the select mode of `Wait for…`) gets them first.
`type<TAB><name><TAB><text>` gives the component, on the EDT, focus gained, then key pressed, typed and released for each character, then focus lost.
These events go through `KeyboardFocusManager.redispatchEvent`: they reach the component and the recorder without the keyboard focus of the OS.
A JVM that a background process started (Maven under Rex, a hosted runner job) does not always get that focus, not even after a real click (Windows CI, 2026-12-03).
So the integration test does not prove the OS focus path of typing; check X-17 of `docs/wp-13-windows-check.md` covers it with real input.
A click goes to the system event queue, so the recorder sees it as user input. Each line done prints `[demo] input: <line> done`; an unknown name prints `[demo] input: <line> no component <name>`.
The text cannot contain a tab. A malformed line prints `[demo] input: <line> unknown line`. A name that is not found is searched for 2 s before the message. `done` means the events are posted, not handled: a test waits for the visible effect.
The integration test checks these results:
a JUL error with a 40-line stack trace gives one hit in s001 (`log.json`);
`Error count 0 of 3` and `Exception handler ready` give no hit;
`printStackTrace` gives one `stderr` hit;
`System.exit(7)` in a step gives ERROR with `during step s001` and exit code 1 of the CLI (`exit.json`);
the Equinox error gives FAIL of the step `startup` with 4 `stdout` hits and no run of s001;
`approve` without `run-result.json` gives exit code 2.
Without a display the integration test fails, and `LocatorsWindowTest` is skipped.

## What SelfTestIT checks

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
