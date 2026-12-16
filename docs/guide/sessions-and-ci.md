# Session folders, the shared machine and pipelines

One folder for each application, one application at a time, and the reports of a pipeline. Overview and quick start: [README](../../README.md).

## Session folder

A session folder holds all data of one application under test (WP-10, R-50). `run --session <folder>` keeps each run in its own folder (R-51).

```
<session>/
  session.json         name of the session and the settings of the UI
  suite.json           the suite file (see "Suite file")
  scenarios/           scenario files with their golden and lint files (the suite file decides)
  lint-baseline.json   optional
  runs/<run-id>/       the result folder of one run
  record/              the files of the last recording (WP-13, see "Record folder"); it has its own .gitignore
```

`session.json`:

```json
{ "schemaVersion": 1, "name": "p2.product", "suite": "suite.json", "keepRuns": 20, "lintBaseline": "lint-baseline.json" }
```

| field | meaning | default |
|---|---|---|
| `schemaVersion` | must be 1 | required |
| `name` | the name of the session | required |
| `suite` | path of the suite file, relative to the session folder | `suite.json` |
| `keepRuns` | number of run folders to keep; 0 keeps all | 20 |
| `lintBaseline` | path of the baseline file, relative to the session folder | `lint-baseline.json` |

An unknown field is an error. An error text starts with `session: `, and the exit code is 2.

The web UI writes files of a session only when the user asks for it (WP-12): a scenario file (`Save` of the editor), its golden file (`Approve`, `Save`) and the baseline file (`Write baseline`).
The `Save` of a recording (WP-13) writes the scenario file, its golden file and its lint file.
`Skip this scenario` writes the scenario file; `Delete…`, `Rename…` and `Duplicate…` write the files of one scenario and the suite file (F-38, see ["Scenario management from the UI"](web-ui.md#scenario-management-from-the-ui-f-38-r-88-r-91-r-92)).
It writes nothing while a run of the session is in progress. While a recording of the session is in progress, it writes only the `Save` of that recording. Before each write, it copies the old bytes to the undo store in the home folder of `ui` (`<home>/undo/`), not into the session folder (section ["Undo"](web-ui.md#undo)).

`run --session <folder> --agent <agent jar> [--run-id <id>] [--strict] [--timeout <s>] [--label <text>] [--home <folder>] [--wait <s>] [--build <folder>] [--origin <text>] [--copy-to <folder>] [--running] [--only <key>,<key>]` works in six steps (`--running`: see ["Run in the running application"](running-application.md#run-in-the-running-application-wp-15-r-82-r-84); `--only`: see ["Run of some scenarios"](#run-of-some-scenarios-f-38-r-91)):

1. It reads `session.json`.
2. It takes the machine lock (WP-14, R-73), after it checked the options, the suite file and the build (see ["Build folder"](#build-folder-wp-14-r-75)), and before it makes the run id.
   The lock is the exclusive lock on `<home>/machine.lock`. The home folder is `--home`, else `<user home>/.smoker`, the default of `ui --home`.
   The command makes the home folder when it does not exist. When it cannot make the folder or take the lock for another reason than a busy machine, the exit code is 2 (`run: cannot take the machine lock in <path>: <reason>`, without the name of the Java exception).
   A `--home` or `--copy-to` text that is not a path (on Windows for example `C:\out dir"`) gives exit code 2 (`run: --home is not a path: <text>`, `run: --copy-to is not a path: <text>`), not a stack trace.
   The lock keeps one application at a time on the machine. The tool holds it to the end of the process, and the operating system frees it at the end of the process, also after a kill.
   The command tries the lock for 2000 ms. When another process still holds it, the command prints `run: the machine is busy` and the exit code is 3.
   It makes no run folder and starts no application and no `before` command. A folder `runs/<id>` that exists before the call (`--run-id`) stays as it is.
   The suite file is read again after the lock, so a change during a wait counts.
3. It makes the run id. (The check of the form of `--run-id` comes before the lock: a wrong id gives exit code 2 also when the machine is busy.) The default id is the UTC time as `yyyyMMdd-HHmmss`. When `runs/<id>` exists, it adds `-2`, `-3` and so on.
   With `--run-id <id>`, it uses that id. The id must have the form of a run id, else the exit code is 2 (`run: --run-id is not a run id: <text>`).
   When `runs/<id>` has a `job-result.json`, the exit code is 2 (`run: the run <id> exists`). A folder without it is used again.
   The folder `runs/<id>` can exist before the call. When `runs/<id>` is not a plain folder, the exit code is 2 (`run: runs/<id> is not a folder`).
   `run --run-id` without `--session` gives exit code 2.
   A scenario of the suite (or the reset scenario) whose name is the name of a file at the top of a run folder, in any case,
   gives exit code 2 (`run: the scenario name <name> is reserved`) before the tool makes a folder (F-49). `run --suite` and
   `run --scenarios` refuse these names too. The names are `run.lock`, `stop-request`, `job-progress.json`, `cli-output.log`,
   `job-result.json`, `cli-alive`, `junit.xml`, `report.html`, `suite-result.json`, `agent-end-<n>`, `agent-<n>.cfg`,
   `ack-<n>.json`, `app-output-<n>.log`, `before-<n>.log`, `after-<n>.log`, `reset-<k>-<n>.log`, each name that ends with
   `.tmp` (an atomic write) and each name that ends with `.shared` (a first attempt in a shared JVM). Rename, duplicate and a new recording (from the UI and with `record --session`) refuse these names
   with `<area>: the name "<name>" is reserved: a run folder uses it`.
   The tool checks the options and the suite file before it makes a folder, so a wrong option or suite file leaves no new folder.
4. It makes the folder `runs/<id>` when it does not exist, and takes an exclusive lock on `runs/<id>/run.lock`.
   It waits at most 2000 ms for the lock. When another run holds it, the exit code is 2 (`run: the run <id> is in use`).
   The file `run.lock` marks a run in progress: another process tests the lock to see this. The file stays after the run.
   The exception: when the call made the folder and the folder has no other file at the end (the run did not start), the tool deletes the lock file and the folder.
   It first tries this while it holds the lock. If that delete fails (on Windows it can fail while the file is open; not tested), it tries again after the release.
5. It runs `run --suite <suite> --out <session>/runs/<id>`. Output, verdicts and exit code are those of `run --suite`.
   Two points are different: a stop request can end the run, and the tool writes a progress file (see below).
6. It deletes the oldest run folders in `runs/` until `keepRuns` of them remain. The folder of the run that just ended stays and counts as one of them.
   This step runs only when `runs/<id>/job-result.json` exists. A suite file that the tool cannot read gives exit code 2 and deletes nothing.
   A run in progress (a held `run.lock`) is not deleted. The tool releases the lock after this step, also when the run fails with an exception.
   A run folder is a plain subfolder whose name is the UTC time `yyyyMMdd-HHmmss`, with an optional `-2`, `-3` and so on.
   The tool does not delete and does not count a folder with another name, a file or a link. The run list of the UI shows all plain subfolders.
   They count in name sequence. The tool does not follow a symbolic link, and it is meant to skip a Windows junction (not tested). A delete error prints a `run:` warning and does not change the exit code.
   The tool releases the machine lock last.

`--wait <s>` makes the command wait for the machine (WP-14, R-74). `<s>` is a whole number from 0 to 86400, else the exit code is 2
(`run: --wait must be a whole number of seconds from 0 to 86400`). `--wait 0` is the same as no `--wait`.
`--wait` and `--home` need `--session` (`run: --wait needs --session`). `--wait` with `--run-id` gives exit code 2 (`run: --run-id cannot be used with --wait`): the run id of a job that waited comes after the lock.
The four steps:

1. The command tries the machine lock for 2000 ms. When it gets the lock, it runs as without `--wait`.
2. When the lock is still held and `<s>` is more than 2, the command prints `run: the machine is busy; waiting at most <s> s`. It writes its wait files in `<home>/wait/` and tries the lock two times each second.
3. When it gets the lock, it deletes its wait files, prints `run: the machine is free after <n> s` and runs.
4. When the limit passes, it deletes its wait files, prints `run: the machine is busy` and the exit code is 3. The limit counts from the start of the command. A limit of 2 s or less ends after the 2000 ms of step 1.

The waiters have no order: the first one that tries after the release gets the lock. The limits `--timeout` and `stepTimeoutMs` do not count the wait.
A cancel of the job ends the process, and its wait files stay until the next `run --session` that gets the lock deletes them (a pair whose lock is free).

Exit codes of `run --session`:

| code | meaning |
|---|---|
| 0 | each scenario is PASS (or the rules of `--strict`) |
| 1 | a scenario failed, or the run was stopped |
| 2 | a wrong argument, a wrong file, a failed command of the suite, a failed copy (`--copy-to`) |
| 3 | the machine was busy: no application and no command started |

Tested (macOS, unit tests of `MainTest`): the exit codes 2 and 3 above, no run folder after exit code 3, the run id made after the wait, a suite that breaks during the wait, and a free lock after a run.
The runner and `ui` must operate as one user with one home folder: another `--home` is another lock (not tested).
The pages show a job that waits (see ["Shared machine on the pages"](web-ui.md#shared-machine-on-the-pages)). The server starts its children with `--home` of `ui`, so a run and a recording from the UI take the machine lock in the home folder of `ui` (tested in `UiRunsTest` and `UiRecordTest` with a fake child; not tested with a real child on another PC).

To approve a scenario of a session run, give `approve` the scenario folder in the run folder and the scenario file of the session:

```
java -jar smoker-cli.jar approve --run "<session>/runs/20261130-002545/short" --scenario "<session>/scenarios/short.json"
```

Tested (macOS, 2026-11-30): with a session of the demo application (`smoker-demo/suite/short.json`), `run --session` gave `NO_GOLDEN`, and the command above
gave `approved 2 step(s)` and wrote `scenarios/short.golden.json`.

Progress file (WP-11, R-55). While a session run is in progress, `runs/<id>/job-progress.json` holds the verdicts so far.
The file has the form of `job-result.json`. The tool writes it through a temporary file and a move, after each application start ends, and when it gives up.
It holds the verdict of an application that the tool stopped at a time limit (HANG). A scenario that waits for its retry has no entry.
The tool deletes the file after it wrote `job-result.json`. It also replaces an old file of a hard-ended run with the same id, before the first command, by a first file (WP-14, R-76): it has the fields `origin` and `build` (when the run has them) and no scenario. The server reads the origin and the build of a run from that file (reading such a file in `SessionLive`: from the code, not tested). A file that cannot be written gives a `suite:` warning and does not change the run.

### Run of some scenarios (F-38, R-91)

`run --session <folder> --agent <agent jar> --only <key>[,<key>...]` runs only the named scenarios of the suite. Use it to try a new recording without the other scenarios.

1. `<key>` is the file name of the scenario without `.json`, as in the scenario list of the UI. Give one option with a comma list: `--only "orders,invoices"`. In PowerShell, keep the quotes: without them PowerShell gives two words, and the CLI refuses the second (`unexpected word`; from the PowerShell rules, not tested). The scenarios run in the order of the suite, not in the order of the list.
2. The command checks each key before it takes the machine lock. A key that is not in the suite gives exit code 2 and `run: no scenario <key> in the suite`. An empty key (for example `--only orders,`) gives exit code 2 and `run: --only needs scenario names, separated by commas`. Then no run folder is made.
   The web UI cannot run alone a scenario whose key has a comma: the start gives 400 with `field` `only` and
   `run: the scenario key <key> has a comma; rename the scenario to run it alone` (F-53). A key that starts with `--` gives
   `run: the scenario key <key> starts with --; rename the scenario to run it alone` (F-58): the child reads it as an option.
3. A named scenario with `"skip": true` runs: you asked for it by name. The skipped steps of that scenario stay skipped.
4. The `before`, `reset` and `after` commands and the reset scenario run as in a full run. With `--running` the run uses the running application (tested in `SuiteRunnerTest.onlyAfterRunningKeepsBothEffects` with a fake agent; not tested with a real application).
5. A scenario that is not named has no result folder and no entry in `job-result.json`. `job-result.json` has the field `only` (the keys as you gave them). A full run has no field `only`.
6. The run is a normal run of the session: it is in `runs/`, it counts for `keepRuns`, and its step results go into the history of each step.
   The last status of a scenario in the UI is its status in the newest run that has a result for it. So after a run with `--only orders`, the other scenarios keep the status of the run before.
   The same rule gives the scenario rows of `Needs action` on the workplace (the failures and open approves of the other scenarios stay), the Names data, `lint --session` and a baseline (`lint --session --write-baseline`, `Write baseline`): each scenario of the suite comes from the newest run that has a usable result for it that is not `SKIPPED` (`Workplace.test.tsx`, `LintTest.afterARunOfOneScenarioTheOtherScenarioKeepsItsNamesOfAnEarlierRun`).
   The head of `Last run` on the workplace, the Home card, the live page and `Run details` (row `Only`) name the scenarios: `only orders`.
   While the run is in progress, the live page and the workplace show only the named scenarios (`SessionLiveTest.anOnlyRunShowsOnlyItsScenarios`).
7. `--only` is for `run --session` only. `run --suite` with `--only` gives exit code 2 and `run: --only needs --session` (`SuiteRunnerTest.onlyWithSuiteNamesTheSessionOption`).

Tested: `MainTest.onlyWithANameNotInTheSuiteGivesExitCode2`, `SuiteRunnerTest` (`onlyRunsTheNamedScenariosInSuiteOrder`, `onlyRunsASkippedScenario`), and `SelfTestIT#scenarioManagementSkipsRunsOneAndUndoes` (macOS, demo application): `--only nope` gives exit code 2 and no run folder; `--only partial` gives one scenario folder, `"only": ["partial"]`, and the scenario list keeps the status `SKIPPED` of another scenario from the run before. Not tested: Windows.

### Stop of a session run

The file `runs/<id>/stop-request` stops a session run (WP-11, R-56). Its content has no meaning. The tool does not delete it.
The tool looks for it before each `before` and `reset` command, before each application start, and two times each second while an application runs.
The agent looks for it too (the key `stopFile`). The agent jar and the CLI jar must be from the same build: an older agent refuses the key.
When the file exists:

1. The tool starts no application and no other `before` or `reset` command. A command in work runs to its end.
2. The agent ends the scenario after the step in work and stops the application (see ["Stop of the application"](running.md#stop-of-the-application)). The tool waits for the end.
3. The tool waits at most `stepTimeoutMs` of the scenario in work plus 3 times `stopTimeoutMs`, from the time that it saw the file.
   When that scenario is not the first of its launch, the limits of the `reset` commands and `stepTimeoutMs` of the reset scenario come on top.
   The time limit of the scenario (see ["Suite file"](running.md#suite-file)) applies too. At the first of these limits, the tool stops the application with force.
   The limits also apply while the application starts.
4. No scenario runs again in a new JVM. The `after` commands run, and the tool writes the reports.

| scenario | result |
|---|---|
| the scenario in work | ERROR `run stopped by the user`; its finished steps stay |
| the scenario in work, and the application did not end | ERROR `run stopped by the user; the application did not end and was stopped with force` |
| a scenario without a result | ERROR `not run: the run was stopped` |
| a scenario that finished, also after the request | its result; it can be PASS |
| a scenario that waits for its retry, or whose retry did not start | its result of the shared JVM, with the note `failed in a shared JVM; not run again: the run was stopped` |
| a retry in work | as the scenario in work, with the note `failed in a shared JVM; the run was stopped during the retry` |

`job-result.json` then has `"stopped": true`. The entries of the first three rows and of a retry in work have `"stopped": true` too.
A run that was not stopped has no such field. A request that comes when no scenario is left changes nothing.
The exit code of a stopped run is 1, or 2 when a command failed.
The last status of a scenario and the history of a step in the UI do not count an entry with `"stopped": true`.
`junit.xml` shows the error of a stopped scenario: in the step that has it, else in the test case `scenario` (with steps) or `startup` (without steps). This is so for each error of a scenario (F-30).

Tested (macOS): `SuiteRunnerTest`, `SuitePlanTest` and `MainTest` with a child process in place of the application (all rows, the limits, the exit codes, the progress file);
`SessionDataTest` and `SessionDataRunsTest`; and by hand `run --session` with the demo application and the agent: a stop in a `WAIT_FOR` step and a stop during the application start
(exit code 1, the application ended after less than 1 s), and a stop of an application without the agent (force after 40 s).
The stop through the server and the CLI also passes on GitHub-hosted Windows (2026-12-01, JDK 21 and JRE 8, `SelfTestIT` with the demo). Not tested: a stop of a product application.

`--session` with `--suite`, `--out` or `--scenarios` gives exit code 2. An option that is not in the list above gives exit code 2.

`runs/` must be a plain folder, not a link. When `runs/` is a symbolic link, the tool deletes nothing in it (tested; a junction is not tested).
`runs/` belongs to the tool. The tool deletes old run folders in it (names as in step 5). A folder with another name stays.
`runs/` is not for Git. The web UI writes a `.gitignore` with the line `runs/` when it creates a session (tested in the unit tests).
For a session that you made by hand, add the line `runs/` to `.gitignore` yourself.

Tested: the run id, the list and the deletion of run folders with a symbolic link (`SessionRunsTest`, macOS), and the option checks (`MainTest`).
Tested (macOS): a full `run --session` with the demo application in `SelfTestIT` (`sessionKeepsRunsAndTheUiShowsThem`): two runs leave two folders, and with `keepRuns` 1 a third run leaves one folder.
Tested (macOS, `SessionRunsTest`, `MainTest`): folders with foreign names stay and do not count; a broken suite file deletes no old run.
Tested (macOS, `SessionRunsTest`, `MainTest`): the lock of a run is seen as running by the same JVM and by a child process; a second lock gives `in use`;
a check in the same JVM does not release the lock (a test with a child process; it fails on code that opens the file in the same JVM); `prune` skips a run in progress;
`--run-id` checks.
Tested (macOS, `MainTest`): the lock is held while `prune` runs (a child process sees it) and is free after the call; an interrupted run (`InterruptedException`) releases the lock,
keeps old runs and keeps a folder that has more than the lock file; a run without `job-result.json` deletes no old run; the reset scenario name is reserved too.
The lock tests also pass on GitHub-hosted Windows (2026-12-01). Not tested: a lock on a network drive.
Not tested: a junction (the tests exist and run on Windows only), a delete on Windows, and `run --session` with a product application.

## Shared machine (WP-14, R-73 to R-77)

One Windows machine can serve people and a pipeline together. People record and run scenarios in the web UI. A pipeline job runs `run --session` on the same machine.
The reference parts are in other sections: "Session folder" (options, exit codes, `--wait`), "Build folder", "Origin", "Result copy for a job", "Web UI" (the requests) and ["Shared machine on the pages"](web-ui.md#shared-machine-on-the-pages).
This section gives the use and the limits.

1. **Layout.** Use one folder for the tool (the two jars). Use one session folder for each product. Each session has one default build folder (`build.default`)
   and, if people choose between builds, one folder of builds (`build.dir`: each subfolder is one build). The suite file names the build with the token `{build}`.
   Example: `D:\smoker\` with the jars, `D:\smoker\sessions\p2\` with `session.json` and `suite.json`, `D:\apps\p2\current\` and `D:\builds\p2\4711\`. Not tested on Windows.
2. **The runner.** The job must run in the desktop of a user who is logged on, not as a Windows service: a Swing application needs a desktop.
   `ui` and the job must run as the same Windows user, so that both use the same home folder (`<user home>\.smoker`, or one `--home` for both). A different home folder is a different machine lock.
   What a Swing application does in a service (Session 0) is not tested. The home folder holds `machine.lock` (the lock, no content), `wait\` (the files of the jobs that wait, written by the jobs; the server only reads them), `sessions.json`, `settings.json` and `undo\`.
3. **The job.** Example for GitLab and PowerShell (not tested; a GitLab runner on the machine and `artifacts:reports:junit` with the copied file are not tested):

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

   A job on a PC with a code page that cannot carry a character of the path can start with `--encoded-args` (see ["Paths with characters outside ASCII"](running.md#paths-with-characters-outside-ascii-f-36-r-86-r-87)). The agent jar path must be carried by the code page.
   `--wait 900` makes the job wait up to 900 s for the machine. `--origin` shows in the run list of the UI. `--copy-to` puts the result files in the folder of the job, so that the pipeline can keep them. `--copy-to` needs a folder that does not exist yet or is empty.
   Add `--build <folder>` to test a build other than `build.default`.
4. **The exit codes.** 0: each scenario passed. 1: a scenario failed, or a person stopped the run. 2: a wrong argument or file, a failed command of the suite, or a failed copy. 3: the machine was busy and the job did not start.
   Exit code 3 is "busy", not "failed": no application and no `before` command started, no run folder was made, and the golden files did not change. Let the pipeline treat it as a retry, not as a failed test.
5. **`keepRuns`.** The runs of jobs and the runs of people share one list in the session. Set `keepRuns` to the number of runs that the team needs: a run of a job can delete an older run of a person.
6. **A running application (WP-15, R-83).** A running application holds the machine. The agent in it holds an exclusive lock on `<home>/app/app.lock`, and `<home>/app/app.json` is its record.
   A fresh `run --session` or `record --session` takes `machine.lock` as before, then tests the application. If an application runs, the command gives up the lock.
   With `--wait` it keeps waiting (its wait files stay in `<home>/wait/`); else it gives exit code 3 and `run: the machine is busy: an application is running (<session folder>)` (`record:` for a recording), and it makes no run folder.
   A held lock with no `app.json` shows `(no record of its session)` (see ["Running application"](running-application.md#running-application-wp-15-r-80-to-r-85), item 5b). A damaged `app.json` with a held lock shows `(unknown session)` in the busy text. If `app.json` is there and the lock is free, the application ended: the command prints `<command>: clean-up of the ended application of <session folder>` (`of unknown session` for a damaged `app.json`), runs the clean-up, deletes `app.json` and goes on.
   The clean-up is described in "Running application". An error of a clean-up step is printed and does not stop the command. Tested with fake records and a lock held by a child process in `RunningAppTest`, `MachineLockTest`, `MainTest`, `RecordSessionTest` and `AppCommandTest`; tested also in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product`.
7. **The limits.**
   - One application at a time for all products on the machine, not for one session. A job for product B waits while a person records product A.
   - The waiters have no order: the first one that tries after the release gets the machine. A `Run all` in the UI can get it before a job that waits.
   - A recording that nobody ends holds the machine, and each job waits until its limit. The UI has no cancel for a waiting job.
   - A person can stop the run of a job in the UI, as each run. The job then ends with exit code 1.
   - The step history of a scenario mixes the builds. The run list shows the build of each run.
   - A job that is killed leaves its wait files until the next `run --session` that gets the machine deletes them. An application that lives after a killed command line process (WP-13, M-4) is not covered by the lock.
   - `Run all` and `Record` in the UI answer 201 before the child process holds `machine.lock`. A job on the command line can take the machine in that gap. The child of the UI then ends with exit code 3.
     From the code: a run leaves its run folder with `cli-output.log` and no result, so it shows as `No result` with the text of the log (`run: the machine is busy`). A recording has cleared `record/` before it started the child, so the child that ends with exit code 3 leaves no recording, and the page shows `No recording.`
     This case is accepted. It is not tested (not in the IT, not in a browser).
   - The pages read the session again each 4 s only while `Run all` is not free for the reason `active`, `activeRecord` or `machine`. A job that starts to wait while the page shows a free `Run all` shows at the next load of the page. A hidden page does not read.
   - A start of the UI is refused with 409 `run: the machine is in use` when the lock is held and no listed session explains it (a run of a session that is not in the list, or the gap above).
   - Not tested: Windows, a build folder on a network drive, the time of last change of a folder on NTFS as the order of the build list, a real CI runner.

Tested (macOS): `SelfTestIT#aJobWaitsForTheMachineAndUsesItsBuild` with the demo application: a recording holds the machine, two jobs without `--wait` give exit code 3 and no run folder, a job with `--wait` and `--origin` and `--copy-to` shows as `waiting` in two sessions, runs after the recording, and copies its result; the build list; a `Run` from the UI with a second build writes its log in that build folder; a `--wait 1` job gives exit code 3 after 1 s; two waiting jobs run one after the other and their times do not overlap.
The IT checks the first appearance of the `waiting` entry with a limit of 30 s, not 5 s.

### Build folder (WP-14, R-75)

`session.json` can have the field `build`, an object with `default` (the build folder of a run that names no build) and `dir` (a folder; each plain subfolder is one build). Each key is optional, but `build` needs one of them. An unknown key is an error. A relative path is relative to the session folder. The reader does not test that the folders exist.

The suite file can have the token `{build}` in `app`, in `workDir`, in the `command` of each `before`, `reset` and `after` entry, and in each `agentConfig.log` value.
The tool replaces each `{build}` with the absolute, normalized path of the build folder, as plain text. It adds no quote: for a path with a space, write the quotes in the suite file (`"\"{build}\\p2.exe\" -vmargs {agent}"`).
The token in `scenarios` or in `resetScenario` is an error of the suite file (`suite: {build} is not permitted in '<field>'`).
A command that starts nothing reads the suite file without a build (`lint --session`, `approve`): for them the token stays as text.

`run --suite`, `run --session` and `record --session` take `--build <folder>` (absolute, or relative to the current directory). The tool chooses the folder like this:

| the suite has `{build}` | `--build` | `build.default` | result |
|---|---|---|---|
| yes | given | any | the folder of `--build` |
| yes | not given | set | the folder of `build.default` |
| yes | not given | not set, or `run --suite` | exit code 2: `run: the suite has {build}: give --build, or set build.default in session.json` |
| no | given | any | exit code 2: `run: --build needs the token {build} in the suite file` |
| no | not given | any | as before; the run records no build |

The build must be a folder when the tool checks it, else exit code 2 (`run: the build is not a folder: <path>`). An empty `--build` or a text that is not a path gives the same text. The check comes before the machine lock. `run --session --wait` checks it again when it has the lock.
`record` uses the prefix `record: ` in these texts. `run --scenarios` (one application, no suite file) takes no `--build`.

### Origin (WP-14, R-76)

`run --session ... --origin <text>` names the starter of the run, for example `pipeline 4711, a1b2c3d`. The text has 1 to 200 characters and no control character, else exit code 2 (`run: --origin must have 1 to 200 characters and no control character`). `--origin` needs `--session`. The tool gives the text no meaning.
`job-result.json` and `job-progress.json` have the field `origin` (absent without `--origin`) and the field `build` (the absolute path; absent when the suite has no token). `run --suite --build` writes `build` too. `record.json` has `build`. The wait file of `--wait` has both. The IT checks the origin in the `waiting` entry of the server; the build showed in a browser on macOS.
`report.html`, `junit.xml` and the matrix report do not change.
Tested (macOS, unit tests in `MainTest`, `SuiteRunnerTest`, `RecordSessionTest`): the default build, the option, the errors above, a build folder removed during the wait, and the fields in the files. Not tested: Windows, a build path with a space or a `$`.

### Result copy for a job (WP-14, R-77)

`run --session ... --copy-to <folder>` copies the result files of the run to `<folder>`, so that a pipeline job can keep them as artifacts.

- `--copy-to` needs `--session` (`run: --copy-to needs --session`). The path is absolute, or relative to the current directory.
- `<folder>` must not exist, or must be an empty folder, else exit code 2 (`run: --copy-to is not an empty folder: <path>`).
  `<folder>` must not be in the session folder, else exit code 2 (`run: --copy-to must not be in the session folder`).
  Both checks come with the other option checks, before the machine lock: a busy machine and a wrong `--copy-to` give exit code 2.
- After the tool wrote the reports and deleted the old run folders, it copies each file and folder of `runs/<id>/` to `<folder>`, except `run.lock` and `stop-request`.
  It holds the machine lock during the copy. The copy runs when the run folder has an entry other than `run.lock`, also when the run has no result.
  It copies no symbolic link (skipped). It is meant to skip a Windows junction too: the unit test `SessionRunsTest.copyRunSkipsAJunction` checks it on Windows only. It did not run yet (it runs in the Windows CI).
- A copy error prints `run: copy: <reason>` (the file and the reason, without the name of the Java exception). The exit code is then 2, also when the run gave 0 or 1.
- Exit code 3 (the machine was busy) makes no run folder and no copy.

Tested (macOS, unit tests in `MainTest` and `SessionRunsTest`): the checks, the copy after a run with exit code 0 and 1, the skip of the two control files, symbolic links, a copy error (read-only target), a busy machine.
Not tested: Windows (the junction test did not run yet), a copy during a stopped run, the copy of a very large run folder.

## Matrix report

`run` has the option `--label <text>`. The label names the job, for example `jre8` or `jre21`. It has 1 to 40
characters: letters, digits, `.`, `_` and `-`. A wrong label gives exit code 2 before the application starts.
`--label` is permitted with `--suite` too. `--label` without a value gives exit code 2.

```
java -jar smoker-cli.jar run --agent smoker-agent.jar --app "java -jar myapp.jar" --scenarios scenarios/ --out out/ --label jre8
```

- The CLI writes the label to the agent configuration file (key `label`). The agent writes it to the field `label`
  of `run-result.json`. A result that the CLI makes itself has the label too. Without `--label` the field is absent.
- `run` writes `<out>/job-result.json` when it writes `report.html`. The file has the label, the times, the Java
  version, the operating system and, for each scenario, the key, the name, the status and the steps.
  The `key` of a scenario is its file name without the extension (in suite mode: the name in the suite).
  The optional field `dir` of a scenario names its result folder in `<out>`, for example `orders` or `orders.shared`
  (suite mode, second attempt). It is absent when the folder does not exist, for example for `(application start)`.
  The optional fields `origin` and `build` (WP-14, see ["Origin"](#origin-wp-14-r-76)) name the starter and the build folder of the job; they are absent when the job has none.
  The matrix report reads this file.

`report --merge` joins the `job-result.json` files of several jobs into one page:

```
java -jar smoker-cli.jar report --merge out-jre8 out-jre21 --out merged
```

- `--merge` takes one or more job folders: the `--out` folders of the jobs. `--out` is the folder of the page.
  The command writes `<out>/report.html`. `--out` must not be a job folder.
- The column name of a job is its label. A job without a label gets the name of its folder.
- The page has the Java version, the operating system, the locale and the number of passed scenarios of each job.
  Below, it has one row for each scenario and one row for each step. The scenarios have the order of the first job.
  Scenarios and steps that only later jobs have come after them. A cell is `-` when the job did not run it.
- A status cell links to the scenario or the step in the `report.html` of the job. The link is relative to `--out`.
  When no relative path exists (another drive on Windows), the link is a `file:` URI.
  The page therefore works when the job folders stay beside the page.
- A note, an error or a warning of a scenario shows below its row, with the column name before it.
- The header of the page shows the time of the merge (UTC), and the run id and the ref when given.
- Exit code 0: the page is written. The jobs give the verdict of the pipeline, not the merge.
  Exit code 2: a wrong argument, two jobs with one column name, a folder without a readable `job-result.json`,
  or a page that cannot be written. The error text names the folder. An argument that is not a path also gives
  exit code 2. Write each job folder, not `out-*`: Windows cmd and PowerShell do not expand `*` (not tested).
- A `job-result.json` that has no `scenarios` list, or a scenario without `key`, gives exit code 2 and the text
  `report: <folder>/job-result.json is not a job result`.

### History

`report --merge` has three more options:

```
java -jar smoker-cli.jar report --merge out-jre8 out-jre21 --out merged --history history.json --run-id $CI_PIPELINE_ID --ref $CI_COMMIT_REF_NAME
```

- `--history <file>`: the command reads the file, adds the current run and writes the file back. The page then
  shows the last 20 runs. Without this option the command reads and writes no history file.
- `--run-id` and `--ref` are free texts. The command stores them in the history and shows them in the header of the page.
  `--history`, `--run-id` or `--ref` without a value gives exit code 2.
  A run with a `--run-id` that the file already has replaces that run (a pipeline job that runs again).
  A run without `--run-id` is always added.
- The file keeps the last 20 runs. The page has the column `Last 20 runs: <job>` for each job, with one letter
  for each stored run, the oldest first and the current run last:
  `P` PASS, `F` FAIL, `H` HANG, `E` ERROR, `N` NO_GOLDEN, `-` not run.
  The title of a letter has the time, the id and the ref of the run.
- A step gets the text `unstable` when the stored runs of one job have a PASS and also a FAIL, HANG or ERROR.
- A history file that does not exist starts a new history (the page says `history: new file`).
  A file that is not a version 1 history file is moved to `<file>.damaged`. An existing `.damaged` file is replaced.
  A new history starts, and the command prints `history: the file was damaged, a new history starts` on `System.err`.
  The command prints the text `history: new file` on `System.err` too. The exit code stays 0.
- The file format:

```json
{
  "version": 1,
  "runs": [
    { "time": 1764050090000, "id": "4711", "ref": "master",
      "jobs": { "jre8": { "orders": { "status": "PASS", "steps": { "s001": "PASS", "s002": "PASS" } } } } }
  ]
}
```

Example with two pipeline jobs and a merge job (in `.gitlab-ci.yml` style):

```
test-jre8:   run ... --out out-jre8  --label jre8      # artifact: out-jre8
test-jre21:  run ... --out out-jre21 --label jre21     # artifact: out-jre21
report:      report --merge out-jre8 out-jre21 --out merged --history history.json --run-id $CI_PIPELINE_ID --ref $CI_COMMIT_REF_NAME
```

The merge job needs the artifacts of both jobs. It must keep `history.json` between pipelines (a cache or an artifact of the last run).
The merge job must run also when a test job failed (GitLab: `when: always`), else a failed job gives no page.
This example is not tested.

## Release guard

A product that ships must not start with the agent of the smoke tester. `check-release` finds the `-javaagent`
option in the `.ini` files of a product:

```
java -jar smoker-cli.jar check-release target/products [<path> ...]
```

- A path is a folder, an `.ini` file or a `.zip` file. The command reads each `.ini` file below a folder and each
  `.ini` entry of each `.zip` file below a folder. It does not read an archive in an archive.
- A hit is a line that starts with `-javaagent:` (leading blanks are allowed) and has the text `smoker` after it, in
  any case. The command prints `<file>:<line number>: <line>` for each hit (`<zip>!<entry>:<line number>: <line>` for an archive).
- Exit code 1: there is a hit. Exit code 0: no hit; the command prints `check-release: <n> file(s) checked, no agent option`.
  Exit code 2: a path does not exist, a file cannot be read, or a path has no `.ini` file. A guard that checked
  nothing for a path must not pass. Exit code 2 wins over exit code 1. An argument that is not a path (Windows: `*`,
  `?`, `"`) and a `.zip` file with an entry name that the JRE cannot read (JRE 8: a name that is not UTF-8) also
  give exit code 2: `check-release: cannot read <path>: <message>`.
- The command reads the `.ini` files as ISO-8859-1.

Example for a Maven or Tycho build, after the product is assembled (`exec-maven-plugin`, phase `verify`):

```xml
<plugin>
  <groupId>org.codehaus.mojo</groupId>
  <artifactId>exec-maven-plugin</artifactId>
  <executions>
    <execution>
      <phase>verify</phase>
      <goals><goal>exec</goal></goals>
      <configuration>
        <executable>java</executable>
        <arguments>
          <argument>-jar</argument><argument>tools/smoker-cli.jar</argument>
          <argument>check-release</argument><argument>${project.build.directory}/products</argument>
        </arguments>
      </configuration>
    </execution>
  </executions>
</plugin>
```

Example for a pipeline job (in `.gitlab-ci.yml` style):

```
release-guard:
  script: java -jar smoker-cli.jar check-release target/products
```

The Maven example and the pipeline example are not tested.
