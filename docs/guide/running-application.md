# Running application

Runs and recordings in an application that stays open. Overview and quick start: [README](../../README.md).

## Running application (WP-15, R-80 to R-85)

A running application is an application that stays up between jobs. Use it when the start of the application takes long and a person works at the PC.
A pipeline uses fresh jobs (`run --session` as before). This section describes `app start`, `app connect`, `app close`, `app disconnect`, `app restart` and `app list`. A job in the running application is in "Run in the running application".

1. **The Java of the tool.** The command `app` needs a JDK as the Java of the tool, version 17 or later (module `jdk.attach`).
   On a JRE each sub-command gives exit code 2 and `app: this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)`. The application needs no change.
   A Java 21 application prints a warning at the first connection (`app connect`); `-XX:+EnableDynamicAgentLoading` in its command hides it, and a later Java version can need that option (not tested).
2. **The folder `<home>/app/`.** `app.lock` (the lock, no content; the agent in the application holds it), `app.json` (the record), `app-output.log` (the output of the application, new at each `app start`),
   `agent.cfg` and `ack.json` (the configuration and the answer file of the last call), and `before-<n>.log` and `after-<n>.log` of the commands of the suite.
3. **`app start --session <folder> --agent <jar> [--build <path>] [--home <folder>]`.**
   1. The command reads `session.json` and the suite file (the suite can have no scenario) and resolves the build as `run --session` does.
   2. It takes `machine.lock` without a wait. A running application of any session gives exit code 3 and `app: the machine is busy: an application is running (<session folder>)`.
      An ended application is cleaned up first.
   3. It runs the `before` commands of the suite. A failed command gives exit code 2, and the `after` commands run.
   4. It writes `app/agent.cfg` with `mode=idle`, `appLock`, `ack`, `agentId` and the suite keys `locale`, `timeZone` and `lookAndFeel` that the suite sets. No other suite key is in the file.
   5. It starts the application as `run --session` does (the token `{agent}`, `workDir`). The output goes to `app/app-output.log`. The input is the null device (`NUL` on Windows, `/dev/null` else).
   6. It waits at most 60 s for the answer file of the agent. The agent writes it in `premain`, so the time covers only the start of the JVM; the command does not wait for the main window.
      No answer, or a process that ends before it answers: the command stops the process tree, runs the `after` commands and stops the background processes. Exit code 2 and `app: the application did not start: <reason>`.
   7. It accepts the `pid` of the answer only when it is the process that the command made or a descendant of it. Else exit code 2 and `app: the application did not start: the agent answered for the process <n>, which is not the application that was started; the agent of the process <n> left the application`; the process tree that the command made is stopped. The process that answered got `leave` (a call to its agent), so it does not keep the lock. If it does not answer, the text says `did not answer to leave; it keeps the lock until that process ends` and the state is a lock without a record (item 5b).
      It writes `app.json` (`kind` `started`, `session`, `pid` of the JVM from the answer, `pidStarted` (the exact start time of `pid`), `launcher` with the start time, `since`, `name`, `java`, `agentId`, `agentJar` (the absolute path of the agent jar), `build`, `suite` and the `background` processes with their start times) and ends with exit code 0.
      The application and the background processes stay up.
4. **`app close [--agent <jar>] [--home <folder>]`.** The call of the agent loads an agent jar into the application. The command uses `--agent` when given, else `agentJar` of the record (the jar that `app start` loaded).
   A record without `agentJar` and no `--agent` give exit code 2 and `app: the record has no agent jar: give --agent`. An `agentJar` that is no file any more gives exit code 2 and `app: the agent jar of the record is not a file: <path>: give --agent`; no force stop runs then.
   1. It takes `machine.lock` as a control command: a job in progress holds it, so the command gives exit code 3 and `app: the machine is busy`.
   2. No record: `app: no running application`, exit code 0. An ended application: the clean-up runs (below), exit code 0.
   3. `kind` `connected` gives exit code 2 and `app: the application is connected. Use app disconnect.`
   4. The command calls the agent with `mode=stop` and the `stopTimeoutMs` of the suite (default 10000). The agent stops the application with its three stages.
      The command waits for the free `app.lock` at most `3 x stopTimeoutMs` and at most 30 s (decision of the owner, 2026-12-08).
   5. If the lock is still held, the command stops by force: the process tree of `launcher`, only when the process with that id has the start time of the record, and the process `pid`, only when its start time is exactly `pidStarted`.
      A record without `pidStarted` gets no force stop of `pid`. Another process that got the id later is not stopped. The command also refuses to stop a process of another user (when Java tells the user of both). It waits 5 s for the free lock.
      The command never stops by force the process 1 (or a lower id), its own process or an ancestor of its own process: the tree of process 1 holds all processes of the user.
   6. If the lock is still held: exit code 2 and `app: the application did not end`. The record stays and no clean-up runs.
   7. Else the clean-up runs, `app.json` is deleted, and the command gives exit code 0. A stop call that fails (no answer, the agent refuses, or an error) is printed and the command goes on to the force stop.
5. **`app list [--home <folder>]`.** It prints one line `<pid> <name>` for each Java process of the user that `app connect` can take. It leaves out the tool itself: the own process, each name that starts with `smoker.cli.Main` and each name that has `smoker-cli`.
5a. **`app connect --session <folder> --agent <jar> --pid <n> [--build <path>] [--home <folder>]` (`Connect…` in the UI).** It makes an application that the user started the running application of the session.
   1. It reads the session and the suite and resolves the build as `app start` does. The build starts nothing: it says which build the application is. A suite with `{build}` and no build gives exit code 2 (`app: the suite has {build}: give --build, or set build.default in session.json`).
   2. It takes `machine.lock`. The process id must be in the list of `app list` now, else exit code 2 and `app: no Java process <n> of this user`.
   3. It reads the system properties of the process. `java.awt.headless=true` gives exit code 2 and `app: the process <n> is headless`; the agent is not loaded.
   4. It writes `app/agent.cfg` (`mode=idle`, `appLock`, `ack`, `agentId`), loads the agent and waits at most 10 s for the answer. A refusal of the agent (for example `the process has no Swing event thread`), no answer or an error of the attach call gives exit code 2 and `app: <reason>`.
   5. The `pid` of the answer must be the `--pid` of the command. Else exit code 2 and `app: the agent answered for the process <a>, not for the process <n>`; no record is written. The command then sends `leave` to the agent of `--pid` and prints `app: the agent of the process <n> left the application` (or `did not answer to leave; it keeps the lock until that process ends`).
   6. It writes `app.json` with `kind` `connected`, `pid`, `pidStarted` (the exact start time of `pid`), `name` (from the list), `java` (from the answer), `build`, `agentJar` and `since`. It has no `launcher`, `suite` or `background`. When the write fails, the command sends `leave` to the agent and prints `app: cannot write the record of the application: <reason>; the agent left the application` (or `the agent did not answer to leave; it keeps the lock until that process ends`).
5b. **`app disconnect [--agent <jar>] [--home <folder>] [--pid <n>]`.** `kind` `started` gives exit code 2 and `app: the tool started the application. Use app close.` Else the command calls the agent with `mode=leave` (the keys `mode`, `ack`, `agentId` only), waits at most 10 s, and deletes `app.json`.
   The application keeps running. With no answer and a lock that is still held, the record stays (the state stays `RUNNING`), and the command gives exit code 2 and `app: the agent did not answer; the application keeps the lock and the record stays. End the application, or run app disconnect again.` With no answer and a free lock, the record is deleted, exit code 2.
   **A lock without a record.** Then a process holds `app.lock` and `app.json` is not there (a record that someone deleted, a start that did not finish, an `app start` that refused a foreign answer and could not tell its agent to leave).
   The machine is busy, as for a running application: a fresh job gives exit code 3 and `<command>: the machine is busy: an application is running (no record of its session)`; `run --running` gives `run: no running application of this session`; no clean-up runs.
   `app start` and `app connect` give exit code 3, and `app close`, `app restart` and `app disconnect` give exit code 2, with the line `app: an application holds the application lock and has no record. End that application, or leave it with: app disconnect --pid <pid> --agent <agent jar>`.
   Two ways out. End the application by hand: its lock goes, and the next command finds no application. Or run `app disconnect --agent <jar> --pid <n>` (`app list` shows the process ids): the agent in that process leaves, the application keeps running, and the lock goes. The tool stops no process.
   After the answer the command waits 2 s for the free lock. If the lock is still held (the process `<n>` is not the holder, because the agent answers `ok` also in a process that holds no lock), the exit code is 2 and the text is `app: the process <n> does not hold the application lock; the lock is still held`. The agent jar stays loaded in that process and does nothing.
   For an application that the tool started, `app disconnect --pid` runs no `after` command and stops no background process of the suite: the user ends them. An `app.lock` that cannot be opened (rights, a file system without locks) also gives this state when no record exists: repair the rights or delete `app.lock`. A refused `app start` sends `leave` only to a process that `app list` shows.
   A held lock is tested twice (250 ms apart) before a fresh job is refused, as for the end of an application.
   `--pid` with another state gives exit code 2 and `app: --pid is only for an application that has no record`; `--pid` needs `--agent`. Tested in `AppCommandTest` (a fake application); not tested: Windows, a real application.
5c. **`app restart [--agent <jar>] [--home <folder>]` (`Restart` in the UI).** It works for each kind. It takes `machine.lock` as a control command (exit code 3 during a job).
   It reads the session and the build of the record first: a session that cannot start the application does not end it. Then it stops the application as `app close` does (stop call, wait, force stop; the force stop takes the process `pid` only when its start time is exactly `pidStarted`).
   The lock still held gives exit code 2 and `app: the application did not end`. Else the clean-up runs and the command does the steps 3 to 7 of `app start` with the session and the build of the record.
   The new record has `kind` `started`, also for a connected application: **the process of a connected application ends and the suite starts the application** (the `before` commands run). If the user started the application in another way (a script, an IDE), it comes back as the suite starts it. An ended application is cleaned up first, and then the command starts it again (a note `app: restart: the application had ended` shows). No record gives exit code 2 and `app: no running application to restart`.
   `app disconnect` and `app restart` use `agentJar` of the record when they get no `--agent`.
   Security: `Connect…` loads code into a process of the user. The server binds `127.0.0.1` and needs the token. Another user of the PC who has the token can do the same, as with each write of a session.
   The process name can hold program arguments. A password in an argument of the program shows in `app list`, in the `Connect…` panel and in `app.json`. The rule of F-19 covers `JPasswordField` only.
6. **The clean-up of an ended application.** It runs when `app.json` is there and the lock is free: in `app close`, `app disconnect` and `app restart`, and in each command that takes the machine lock (`run --session`, `record --session`, `app start`, `app connect`).
   For `kind` `started` it runs the `after` commands of the suite of the record with the build of the record. Then it waits at most 5 s (one limit for all) for each background process of the record to end by itself, and it stops each one that lives and whose start time matches.
   For `kind` `connected` it only deletes `app.json`. Each step is best effort: an error is printed and does not stop the command.
7. **A job in the running application, and the machine.** `run --session --running` and `record --session --running` start no application. The job starts with the reset step, has no retry in a new JVM, reads the log from the start of the job, and leaves the application as it is (see ["Run in the running application"](#run-in-the-running-application-wp-15-r-82-r-84) and ["Record in the running application"](#record-in-the-running-application-wp-15-r-82)).
   So a session that uses a running application needs a reset scenario that brings the application to its base state. State that the reset does not undo goes into the next job.
   A running application holds the machine (see ["Shared machine"](sessions-and-ci.md#shared-machine-wp-14-r-73-to-r-77), item 6). A fresh job of each session waits or gives exit code 3. Close or disconnect before a pipeline needs the machine.
7a. **Windows check.** WP-15 is complete. A scripted round and a click round on `p2.product` (Windows 11, JDK 25 as the Java of the tool, JRE 8 for the product, Chrome) passed on 2026-12-09: connect, runs, a recording with a real click, disconnect, start, restart, close, a job that waits, and Ctrl+C on `ui` (`docs/wp-15-windows-report.md`). Where an item below says "Not tested: Windows", the report has the facts of those rounds.
8. **Known limits.**
   - The start of a started application has no log check and no `startup` step.
   - **Session 0.** `app list` and `app connect` from Session 0 (a Windows service, for example a CI runner that operates as a service) do not see a Java process of the desktop session of the user: `app list` prints no line (seen on Windows 11 on 2026-12-09, same user). So a runner that operates as a service cannot connect to an application on the desktop. It can still use `app start`, and a fresh job (`run --session`) works from Session 0.
   - A new agent jar does not replace the agent of a running application, also not of a connected one: the agent keeps the identity of the first jar (`agentId`), and a new connection with a new jar gets `the application has another version of the agent`. End the application too (close it, or disconnect and end it yourself), then start or connect again.
   - A record without `pidStarted` (a record of a build before the final review of WP-15) gets no force stop of `pid`. If the application hangs and the process of `launcher` is gone, `app close` and `app restart` give exit code 2 and `app: the application did not end`. End the process yourself: the next command cleans up. Or run `app disconnect` and `app connect` (a connected record only): they write a new record with the field.
   - **Folder names on Windows.** The tool sends each path to a child process and to the agent in an ASCII form (F-36). Limits that stay: the agent jar and the class path need a code page that carries their characters. See ["Paths with characters outside ASCII"](running.md#paths-with-characters-outside-ascii-f-36-r-86-r-87).
   - A lock without a record blocks each fresh job like a running application. How to leave it: item 5b. Tested with fake applications and a child process that holds the lock; not tested: a real application, Windows.
   - An `app.lock` that cannot be opened counts as held, not as the end of the application, so a read error never starts a clean-up.
   - The agent refuses `idle` when the lock file of the call is not the lock file that it holds (`the application lock is held for another lock file: <path>`), for example a connection from a second home. It tries to take the lock three times, 100 ms apart.
   - A running application that the user forgets blocks each pipeline job and each other session.
   - After `Disconnect` the agent classes stay in the JVM. They do nothing.
   - A HANG leaves the application as it is. Use `Restart`.
   - `Restart` of a connected application starts it as the suite says, not as the user started it.
   - The process list shows the name that the JVM gives. Two copies of one product differ only in the process id.
   - The application of `app start` is a child of a command that ends. A terminal or a service that ends its whole process tree ends the application too (seen with Rex: a command of Rex ends its process tree, so use `ui` and `app start` in an open window).
9. **Not tested.** Tested on macOS with a fake application (also one that takes the agent through a fake attach call) in `AppCommandTest` and `ProcessIdsTest`, and in the IT with the demo application (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: `p2.product`, Windows,
   a native launcher that starts the JVM as a child (the force stop of the tree is from the design, not run), a Java 21 application (it prints a warning at the first connection), a tool on Java 8 (the `app` commands are refused there).
   On a Java 8 test JVM (`-Djvm=<JRE 8>`) the tests that need `ProcessHandle` are skipped.

### Run in the running application (WP-15, R-82, R-84)

`run --session <folder> --agent <agent jar> --running` runs the suite in the running application of the session (see ["Running application"](#running-application-wp-15-r-80-to-r-85)). It takes the same options as `run --session`, except `--build`.

1. The command takes `machine.lock` as a job in the running application. `app.json` must exist, `app.lock` must be held, and `session` of the record must be the session folder.
   Else the exit code is 2 and the text is `run: no running application of this session`. `--running` with `--build` gives exit code 2 and `run: --build cannot be used with --running`.
   `--running` without `--session` gives exit code 2 and `run: --running needs --session`. On a JRE as the Java of the tool the exit code is 2 and the text is the one of `app` (module `jdk.attach`).
2. The build of the job (the token `{build}`) is `build` of `app.json`. A suite with `{build}` and a record without a build gives exit code 2 (`run: the suite has {build}, but the running application has no build: start it with app start --build, or connect it with app connect --build`).
3. The command starts no application, runs no `before`, `after` or reset command, and stops no process. The agent runs the reset commands and the reset scenario (the `reset` step) before each launch list.
4. One attach call carries one launch list. The configuration file is `agent-<k>.cfg` in the run folder. It has the keys of a fresh job, `stay=true`, `endFile` (`agent-end-<k>`) and `ack` (`ack-<k>.json`, at most 10 s for the answer).
   For an application that the tool started it has no `locale`, `timeZone` or `lookAndFeel`. For a connected application it has them, and the agent warns that it did not apply them.
5. The job ends when `agent-end-<k>` exists. When `app.lock` is free before that, the application ended: the scenario in work gets ERROR `the application ended` and each other scenario `not run: the application ended`.
   A job that ends with no result file gives the scenario in work ERROR `the job ended without a result for the scenario`.
6. There is no retry. A scenario that is not good keeps its status and gets the note `ran in a running application`. The scenarios after it run in one more attach call.
7. At the time limit of the scenario (the limit of a fresh job without the start part), the command makes `stop-request` and waits for the stop limit. Then the scenario gets HANG and each other scenario `not run: the application did not answer`.
8. Ctrl+C (or a kill of the command) makes `stop-request`: the agent ends the job and the application stays. Not tested: Ctrl+C.
   If the application ends during that wait, the result is the one of an ended application (item 5). After a scenario with HANG the others get that text too. A scenario that a user stop ended gets no note. The command never stops the application, not at a limit and not at the end. Use `app restart`.
8. A refusal of the agent (for example `a job is in progress`) gives each scenario `not run: <text>` and exit code 2. `Stop run` (`stop-request`) works as in a fresh job.
9. `job-result.json` and `job-progress.json` have `"application": "started"` or `"connected"`. A fresh job has no such field. `applicationStarts` is 0. The console has `application starts: 0` and `in the running application (<kind>, pid <n>)`.
10. Tested on macOS with a fake agent in `SuiteRunnerTest` and `SuitePlanTest` (the fake plays the job in a thread; the application is a process that holds `app.lock`). Tested also in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product`, a native launcher, a Java 21 application.

### Record in the running application (WP-15, R-82)

`record --session <folder> --agent <agent jar> --scenario <key> --running [--new] [--home <folder>]` records in the running application of the session (see ["Running application"](#running-application-wp-15-r-80-to-r-85)).
It does not take `--build` (exit code 2, `record: --build cannot be used with --running`). `--running` without `--session` gives exit code 2 and `record: --running needs --session`.
Without a running application of the session the exit code is 2 and the text is `record: no running application of this session`. The build for the token `{build}` is `build` of `app.json` (as for `run --running`).

- The command takes `machine.lock`. It runs no `before` and no `after` command and starts and stops no process.
- One attach call gives the job to the agent. `agent.cfg` has the keys of a fresh recording and `stay=true`, `endFile=<record>/agent-end`, `ack=<record>/ack.json` (at most 10 s for the answer), `agentId`, `resetCommand.N`, `resetTimeoutS.N` and `resetScenario`.
  For an application that the tool started it has no `locale`, `timeZone` or `lookAndFeel`. The phases are `resetting`, then `ready` (see above).
- The recording ends when `agent-end` exists, or when `app.lock` is free (`error` `the application ended`), or when the agent makes no `agent-end` in 3 times `stopTimeoutMs` after `stop-request` (`forced` true and `error` `the agent did not answer; the application was left`).
  The command never stops a process. A last `phase` event `failed` gives its text as `error`. A refusal of the agent (for example `a job is in progress`) gives exit code 2 and the same text as `error`.
- `record.json` and `record-result.json` have `"application": "started"` or `"connected"`. `record-result.json` has `"left": true` and no `exit`. A fresh recording has none of these fields.
- Ctrl+C on the command makes `stop-request`, so the agent ends the recording. The application stays.
- Tested on macOS with a fake agent in `RecordSessionTest` (the application is a process that holds `app.lock`). Tested also in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product`, a native launcher, a Java 21 application, Ctrl+C.

In a running application (agent keys `stay=true`, `mode=record`, `controlDir`; WP-15, R-82) the events are `hello`, `phase` `resetting`, then `phase` `ready`, or `phase` `failed` with the field `error`.
The agent first waits for a main window (the `startupTimeoutMs` of the scenario), then runs the reset step: it closes the open dialogs, runs the `resetCommand.N` commands and replays the `resetScenario`.
A log hit in the reset step does not fail the recording. A missing main window gives `error` `no main window shows`. A failed reset command or a reset step with ERROR or HANG gives `error` `reset: <text>`.
After `failed` the agent goes idle, makes `endFile` and starts no recorder. The stop file gives `phase` `stopping`; the agent then closes the recorder and the control, goes idle and makes `endFile`. It ends no application. A fresh recording (no `stay`) does not change: it sends `starting`, and with no main window at the time limit it still goes to `ready`.
Tested (macOS, `StayRecordTest` with a test frame): the order `resetting`, `ready`; the closed dialog; `failed` for a failing reset command and for no main window; no `failed` for a log hit; the stop file ends the recording, goes idle, makes `endFile`, leaves the JVM as it was and records no later click; `leave` ends a recording. Tested also in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product`, a native launcher, a Java 21 application.

Tested (macOS, `RecordSessionTest`, `SessionRunsTest`, a child JVM in place of the application): the rows of the table above, the lock, the clear of an earlier recording,
the kept `stop-request` (no `before` command, no application start, the `after` commands run), the draft copy without the lint file, the keys of `agent.cfg`,
the exit code 0 for another exit code of the application, the stop with force within 3 s with `stopTimeoutMs` 200, the `.gitignore` line, and that no file of the session outside `record/` changes.
Not tested: Ctrl+C on the command, the command with the real agent and an application, Windows.
