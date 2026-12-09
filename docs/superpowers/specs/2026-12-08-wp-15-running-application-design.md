# WP-15 Web UI, part 6: the running application — design

Date: 2026-12-08. Requirements: new, R-80 to R-85 (section 2).
Source: `docs/development-plan.md` (WP-15) and the conversation with the owner of 2026-12-08.
Base designs: `docs/superpowers/specs/2026-11-30-wp-11-run-from-ui-design.md` (WP-11),
`docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md` (WP-13),
`docs/superpowers/specs/2026-12-06-wp-14-shared-machine-design.md` (WP-14) and
`docs/superpowers/specs/2026-12-05-wp-16-web-ui-redesign-design.md` (WP-16). This document changes only what it names.

Facts in this document come from the code on `master` 168d3dd, read on 2026-12-08, and from the probes of section 3.1
(macOS and the Windows PC, 2026-12-08). Nothing in this document is built. Section 20 lists what is not confirmed.
A reviewer read the document against the code on 2026-12-08; its findings are in the text.
The owner approved the document on 2026-12-08.

## 1. Intent

The plan gave WP-15 one line: "Connect with `agentmain`. It uses the control files of WP-13."

The owner gave the reason on 2026-12-08: **the start of the application can take a while.** Today each run and each
recording starts the application and ends it. The owner wants to use an application that is already up, for a run
and for a recording, and to pay the start one time.

The owner decided (2026-12-08):

1. The function is for a run and for a recording.
2. The simulators are other processes beside the application. The tool does not connect to them.
3. Both ways to a running application are in WP-15 (section 4, approach C): the tool connects to an application that
   the user started, and the tool can start an application that stays up.
4. A running application holds the machine. A pipeline job, and a job of another session, sees a busy machine until
   the user closes or disconnects the application (section 4, part 2, option 1).
5. A recording in a running application starts with the reset step, as a run does. The user records from the base
   state and does the steps to a special state as a part of the scenario.
6. The user has an option that ends the running application, by force when it does not answer, and starts it again
   (`Restart`, section 5.5). It is for both kinds.
7. The Java of the tool for these functions is a JDK, version 17 or later. The applications under test are on
   JRE 8, and that does not change for now. The tests must attach to applications on JRE 8.

Terms of this document:

| Term | Meaning |
|---|---|
| running application | The one application on the machine that jobs can use without a start. It is *started* or *connected*. |
| started application | A running application that the tool started with `Start`. The tool can close it. |
| connected application | A running application that the user started. The tool loaded the agent into it with `Connect`. The tool never ends it. |
| fresh job | A run or a recording that starts its own application and ends it, as today. |
| job in the running application | A run or a recording that uses the running application. It starts no application and ends none. |
| idle | The state of the agent between two jobs: it holds the application lock and has nothing else in the JVM. |

Three gaps of the code on `master` make the work:

- Nothing calls `SmokerAgent.agentmain` (`SmokerAgent.java:41`). The CLI has no attach code.
- Each job ends the application: the agent calls `AppStopper` (`Session.java:127`, `SmokerAgent.java:169`), and the
  CLI kills the process in its clean-up (`SuiteRunner.cleanupBody`, `Recording.end`).
- The agent removes almost nothing that it installs: the console tees, the JUL handler, the exception handler, the
  shutdown hook and the AWT listener of the recorder stay (`Observations.install` has no opposite;
  `Recorder.close()` stops only its thread). A second job in the same JVM wraps the console a second time, and the
  chain of the first job stays and collects hits that nobody reads. From the code, the result of the second job
  still has each hit one time, because each tee feeds only its own `Observations`.

## 2. Goals, non-goals, anti-goals

Goals (new requirements):

| ID | Priority | Requirement | Criterion |
|---|---|---|---|
| R-80 | M | The tool shall load the agent into an application that already runs, without a restart of the application and without an agent option in its command. | The demo application starts without the agent. After `app connect`, a run in it gives its results, and the application lives. |
| R-81 | M | The tool shall start an application that stays up between jobs, and shall close it on a request of the user, with the `before` and `after` commands of the suite around its life. | After `app start`, two runs give `applicationStarts` 0 each and the application holds its own lock the whole time. After `app close` the lock is free and the `after` marker exists. |
| R-82 | M | A run and a recording shall be able to use the running application. The job shall start with the reset step. At its end the agent shall go idle, and the application shall stay: after a normal end, a stop, a FAIL and a HANG. | Two runs in sequence in one JVM give the same statuses, and a log hit shows one time in the second run. After each run the JVM has no hook of the agent (the comparison of R-85). A stopped run leaves the application up. |
| R-83 | M | While a running application lives, each command that needs the machine and is not a job for that application shall see a busy machine. | With a running application of session A: `run --session A` without `--running`, and `run --session B`, give exit code 3. With `--wait` they run after the close. |
| R-84 | S | The UI shall show the running application and its controls (`Start`, `Connect…`, `Close`, `Disconnect`). The result of a job shall record that the job ran in a running application. | A visible page of a session shows the state within 5 s of a change, also of a change from a command line. `job-result.json` has the field `application`. |
| R-85 | M | After `Disconnect`, the application shall have none of the hooks, threads, listeners and windows of the agent, and the application lock shall be free. | A unit test compares `System.out`, `System.err`, the default exception handler, the AWT listeners, the JUL handlers and the threads named `smoker-*` before the connection and after the disconnect. |

Non-goals:

- A connection to a simulator. A scenario that acts in two applications.
- A retry in a new JVM for a job in the running application.
- A second running application. A running application for each session.
- An option that keeps the application of a fresh job at its end. The way to a started application is `Start`.
- A connection to a JVM of another Windows user or of another Windows session.
- An update of the agent in a running application (section 6.4). The removal of the agent classes from the JVM.
- The check of the log lines that the application wrote before the job, also of its start.
- `locale`, `timeZone` and `lookAndFeel` for a connected application.
- A search for the application by a pattern. The user picks the process in a list.
- These functions with a JRE, or with a JDK before 17, as the Java of the tool (section 3). A JDK from 9 to 16 has
  the attach module and is not refused, but it is not supported and not tested.
- An application on a Java after 8 as a target of the criterion (decision 7 of the owner). The integration test
  still runs in the Windows job `default`, where the demo is on JDK 21.

Anti-goals (a result that has one of these is a failure):

- The tool ends, by a stop stage or by a kill, an application that the user started, without a request of the user
  for exactly this (`Restart` with its question).
- A pipeline job uses the running application of a person, or starts a second application beside it.
- An idle agent changes the behavior of the application: a listener, a thread, a wrapped stream, a tool window.
- A job in a connected application changes the locale or the time zone of the application.
- A request of the browser names a process by something other than a process id of the list of the server.
- A fresh job changes its behavior: its start, its stop stages, its result fields.
- The agent gets a socket, or reads a path from a control file.

## 3. Constraints

- All hard constraints of `CLAUDE.md` apply: Java 8 source level, no new runtime dependency, `Locale.ROOT`, no
  password text, each Swing access on the EDT, no bytecode instrumentation.
- The agent gets no socket. The agent reads each path from its configuration file. The JVM gives the agent the
  path of that file: as the option of `-javaagent`, or as the argument of the attach call.
- No thread of the agent that takes a call waits for the EDT. `agentmain` returns at once.
- The server starts a child process only when the user asks for it.
- The attach call needs the module `jdk.attach`. So the Java of the tool must be a JDK for the functions of this
  document: version 17 or later (decision 7 of the owner; Maven needs JDK 17 for the build already). The Windows
  workflow uses JDK 21, the Mac uses JDK 27 for Maven, and the Windows PC has JDK 25. The applications are on
  JRE 8.
- The code of the tool compiles with `--release 8`, and the package `com.sun.tools.attach` is not in that API. The
  tool calls it through reflection.
- A session, a suite file and a run folder without the new fields behave as today.
- The API stays below `/api/v1`. Each new field of an answer is optional for the page.
- The UI texts are English. The pages use the tokens of `DESIGN.md`; no new component library.

### 3.1 The probes (2026-12-08)

Two probes with the jars of `master` 168d3dd and a program of 25 lines (`VirtualMachine.list`, `attach`,
`loadAgent`), not in the repository. Each job was a play job with `exitWhenDone=false`.

| Where | Tool side | Application | Result |
|---|---|---|---|
| macOS | JDK 21 | demo on JRE 8 (1.8.0_514), no agent option | Job 1 and job 2 ran in one JVM. `run-result.json` was written each time. The application stayed up. |
| macOS | JDK 21 | demo on JRE 21 (21.0.13) | The same. The application printed four `WARNING` lines; one is `Dynamic loading of agents will be disallowed by default in a future release`. |
| Windows PC | JDK 25 | demo on JRE 8 (1.8.0_341) | Job 1 and job 2 ran (each 6 NO_GOLDEN, 1 PASS). The application stayed up. |
| Windows PC | JDK 25 | `p2.product` (Equinox, `java.exe` of JDK 1.8.0_341, the command of the session without `{agent}`) | Job 1: `walk` 5 PASS in 3 s. Job 2: 5 PASS in 2 s. The application stayed up. |

The Windows probe ran through Rex in Session 0, as the user of the owner. JDK 25 is the `java` of the PC. No probe
ran with JDK 17 or JDK 21 as the Java of the tool on Windows. More facts of the Windows probe:

- `VirtualMachine.list()` gave the name `D:\Dev\s.smoker\smoker-demo\target\smoker-demo.jar` for the demo and
  `plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog` for `p2.product`.
- `p2.product` starts with `java.exe`, not with a native launcher. Its process is the JVM.
- A process that a Java process started (`ProcessBuilder`, output to a file, input from `NUL`) lived after the end
  of that Java process. It did not live after the end of the Rex command that started both: Rex ends the process
  tree of a command.
- A copy of the same bytes over `C:\tools\smoker-agent.jar` passed while the demo had the jar loaded.
- The demo on JDK 25 in Session 0 gave `HeadlessException: The application does not have desktop access`. The
  demo and `p2.product` on Java 8 showed their windows there. So an application on a Java after 8 cannot be probed
  through Rex.

Two facts from the probes are a part of the design:

- A JRE 8 application answers a good load with an error for a caller on JDK 21 (macOS) and on JDK 25 (Windows):
  `AgentLoadException: Failed to load agent library: 0`. A bad configuration gave the code `102` on both. So the answer of
  `loadAgent` does not tell if the call was good. The agent writes an answer file (section 6.2).
- The second job ran and gave the same statuses. From the code, the agent of `master` wrapped the console a second
  time in that JVM, and nothing of the first job was removed. The removal of section 7 must come before a second job.

## 4. Approaches

### Part 1: how a job gets an application that is already up

- **A. Connect to any running application.** The user starts the application. The tool attaches the agent with
  `agentmain`. Each later job is one more attach call with a new configuration file. No change to how the user
  starts the application. Cost: the tool needs a JDK; a JRE 21 application prints a warning; a later Java version
  can refuse the load without a flag.
- **B. Keep the application that the tool started.** The agent comes with `-javaagent` and stays. No attach. Cost:
  the first start must come from the tool, and the agent must read its next job from a file. That weakens the rule
  "the agent reads no path from a control file".
- **C. Both.** The tool connects to an application of the user (A), and the tool can start an application that stays
  up. A later job reaches both with the same attach call, so the rule of B stays whole.

The owner chose C. In C the two ways differ only in who owns the process: after `Start` or `Connect`, one job path
serves both.

### Part 2: a job of a pipeline arrives while the application is up

1. The job sees a busy machine (exit code 3, or it waits with `--wait`).
2. The job starts a second copy of the application.
3. The job closes a started application and starts a fresh one.

The owner chose 1. Option 2 breaks the rule of WP-14 ("one application at a time"). Option 3 takes the state of
the person without a question.

### Part 3: who tells that a running application lives (decision of the designer)

- **A. The agent holds a lock file.** The agent in the JVM of the application holds an exclusive lock on
  `<home>/app/app.lock` while the application is the running application. The operating system releases it when
  the JVM ends. A command tests it with `tryLock`.
- **B. A keeper process.** The command that starts the application stays up for the life of the application and holds
  the state. A connected application has no such process, so B needs A for it.
- **C. A process id in a file.** A command tests if the process lives. A process id can come again for another
  process, and Java 8 has no API for the test.

This design uses A. It is the idiom of the project (`run.lock`, `record.lock`, `machine.lock`, the `app.lock` of the
demo), it needs no process API, and it is one mechanism for both kinds.

## 5. The running application (R-80, R-81, R-83)

### 5.1 The folder `<home>/app/`

The home folder of the tool gets one more entry, the folder `app/`:

| File | Writer | Content |
|---|---|---|
| `app.lock` | nobody (lock only) | No content. The agent in the application holds an exclusive lock on it. It stays after the release. |
| `app.json` | the `app` commands, with the machine lock | The record of the running application (below). |
| `app-output.log` | the operating system | The output of a started application (stdout and stderr). `app start` makes it new. |
| `agent.cfg`, `ack.json` | the `app` commands | The configuration file and the answer file of the last `app` call. |

`app.json` (UTF-8, written to a temporary file and moved):

```json
{
  "schemaVersion": 1,
  "kind": "started",
  "session": "D:\\smoke\\p2",
  "pid": 4321,
  "pidStarted": "2026-12-08T13:02:06Z",
  "launcher": { "pid": 4300, "started": "2026-12-08T13:02:05Z" },
  "since": "2026-12-08T13:02:11Z",
  "name": "org.eclipse.equinox.launcher.Main -application p2.product",
  "java": "1.8.0_341",
  "agentId": "5f0c…",
  "agentJar": "D:\\tools\\smoker-agent.jar",
  "build": "D:\\builds\\default",
  "suite": "D:\\smoke\\p2\\suite.json",
  "background": [ { "pid": 5120, "started": "2026-12-08T13:02:03Z" } ]
}
```

- `kind` is `started` or `connected`. `session` is the real path of the session folder that owns the application.
- `pid` is the process id of the JVM, from the answer file of the agent (6.2). Each attach call uses it.
- `launcher` is in the file only for `started`: the process that `app start` made, with its start time. It can be
  the JVM itself (`java -jar`) or a native launcher that made the JVM (`p2.exe -vmargs {agent}`).
- `build` is the build of the application. For `started` it is the build that `app start` used. For `connected` it
  is the build that the user named at the connection (5.4). It is not in the file when the suite has no token
  `{build}`.
- `suite` and `background` are in the file only for `started`. `background` holds the processes of the
  `before` commands with `background` true, each with its start time, so that a later command stops the same
  process and not another one with the same id.
- `agentId` is the identity of the agent jar that the application loaded (section 6.4). `agentJar` is the absolute path of that jar,
  from `app start` and `app connect`. `app close`, `app disconnect` and `app restart` use it when they get no `--agent`.
- The server only reads the folder. It writes nothing there and deletes nothing.

The state of the machine comes from two facts:

| `app.json` | lock on `app.lock` | State |
|---|---|---|
| no file | free | no running application |
| no file | held | **a lock without a record** (state `HELD_NO_RECORD`; decision of the owner 2026-12-09, section 21): the machine is busy, no job can use the application |
| file | held | a running application lives |
| file | free | the application ended; a clean-up is necessary (section 5.6) |

### 5.2 The command `app`

The CLI gets the command `app` with six sub-commands. Each takes `--home <folder>` (the default of WP-14).

| Command | Function | Exit codes |
|---|---|---|
| `app start --session <folder> --agent <jar> [--build <path>]` | Starts the application of the session and leaves it up (5.3). | 0, 2 (it did not start), 3 (busy) |
| `app connect --session <folder> --agent <jar> --pid <n> [--build <path>]` | Loads the agent into the process and makes it the running application (5.4). | 0, 2 (refused), 3 (busy) |
| `app close [--agent <jar>]` | Ends a started application and runs the clean-up (5.5). | 0, 2, 3 (a job is in progress) |
| `app disconnect [--agent <jar>]` | Makes the agent leave a connected application (5.5). | 0, 2, 3 |
| `app restart [--agent <jar>]` | Ends the running application of each kind, by force when necessary, and starts the application of its session (5.5). | 0, 2, 3 |
| `app list` | Prints the Java processes that `app connect` can take: one line `<pid> <name>` for each. | 0, 2 |

- Each sub-command except `app list` takes the machine lock for its whole work, with the try window of 2000 ms and
  no wait. A busy machine gives `app: the machine is busy` and exit code 3.
- On a Java without the module `jdk.attach`, each sub-command gives exit code 2 and
  `app: this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)`.
- `run --session` and `record --session` get the option `--running` (section 8).

### 5.3 `app start`

1. Check the options, the session and the suite file (with the build, as `run --session`). Take the machine lock.
   A running application gives exit code 3 by the rule of 5.7.
2. Run the `before` commands (`SuiteCommands`). A failed command gives exit code 2; the `after` commands run.
3. Write `app/agent.cfg`: `mode=idle`, `appLock`, `ack`, `agentId`, and the keys of the suite that apply before the
   `main` of the application: `locale`, `timeZone`, `lookAndFeel`.
4. Start the application as `Main.start` does (the `{agent}` rule, `workDir`), with the output to
   `app/app-output.log` and the input from the null device.
5. Wait for the answer file, 60 s at most. The agent writes it in `premain`, so the limit covers only the start of
   the JVM. No answer, or a process that ended: stop the process tree, run `after`, exit code 2.
6. Write `app.json`, with `pid` from the answer file and `launcher` from the process that the command made.
   Release the lock. The command ends; the application and the background processes stay.

`app start` does not wait for the main window. A job that comes before the window waits for it (section 8.2).

### 5.4 `app connect`

1. Check the options, the session and the suite file. The build follows the rule of `run --session`
   (`SessionBuild.resolve`): `--build`, else `build.default`; a suite with the token `{build}` and no build is an
   error. The build here does not start anything. It says which build the application is, so that the jobs read
   the log files and run the reset commands of that build. Take the machine lock. A running application gives
   exit code 3.
2. The process id must be in the list of `app list` at this moment. Else exit code 2,
   `app: no Java process <n> of this user`.
3. Attach. Read the system properties of the application: `java.version`, `java.awt.headless`.
   A headless application gives exit code 2.
4. Write `app/agent.cfg` (`mode=idle`, `appLock`, `ack`, `agentId`) and call `loadAgent` with the agent jar.
5. Wait for the answer file, 10 s at most. The text of a refusal of the agent, or no answer, gives exit code 2 with
   the reason. An exception of the attach call (another user, attach switched off, a load that the JVM refuses)
   gives exit code 2 with the text of the exception.
6. Write `app.json` with `kind` `connected` and the build. Release the lock.

The agent refuses a process that is not a Swing application: `the process has no Swing event thread`. The test is
a thread whose name starts with `AWT-EventQueue` in `Thread.getAllStackTraces()`. It runs on the attach thread,
loads no AWT class and does not touch the EDT. A Swing application that shows no window passes this test; its
first job then fails with `no main window shows` (7.2).

`app list` uses `VirtualMachine.list()`. It leaves out its own process and each process of the tool: a name that
starts with `smoker.cli.Main` (the children of the server) or that has `smoker-cli` (a start with `-jar`). The name is the display name of the JVM (main class or jar, and arguments), cut to 200 characters.

### 5.5 `app close` and `app disconnect`

`app close` (a started application):

1. Take the machine lock. A job in progress holds it, so the command gives exit code 3.
2. `kind` `connected` gives exit code 2: `app: the application is connected. Use app disconnect.`
3. If `app.lock` is held: call the agent with `mode=stop`. The agent stops the application with the three stages
   of `AppStopper`. Wait until the lock is free, `3 x stopTimeoutMs` and 30 s at most (decision of the owner, 2026-12-08). Then stop by force: the
   process tree of `launcher`, when the process with that id has the start time of the record, and the process
   `pid`, when its start time is exactly `pidStarted` (a field of `app.json`; a record without it gets no force stop of `pid`).
   The force never stops a process of another user (when Java tells both users), never stops the process 1 (or a lower id),
   the process of the tool or an ancestor of it: the tree of process 1 holds all processes of the user (two test runs on 2026-12-08 did so).
4. If `app.lock` is still held after the force: exit code 2 and `app: the application did not end`. The record
   stays, and no clean-up runs. A record without a held lock would tell each command that the machine is free.
5. Else run the clean-up of 5.6.

`app disconnect` (a connected application):

1. Take the machine lock. `kind` `started` gives exit code 2: `app: the tool started the application. Use app close.`
2. If `app.lock` is held: call the agent with `mode=leave`. The agent removes all (section 7) and releases the lock.
   Wait for the answer file, 10 s at most.
3. Delete `app.json`. (With `--pid <n>` the command is for a lock without a record, see below, and 3 does not apply.) With no answer and a lock that is still held, the record stays
   (state `RUNNING`; owner decision N-10, 2026-12-09): the command prints `app: the agent did not answer; the application keeps the lock and the record stays. End the application, or run app disconnect again.` and gives exit code 2.
   With no answer and a free lock (the application ended), the record is deleted and the command gives exit code 2 with `app: the agent did not answer; the application keeps the lock until it ends`.

`app disconnect --pid <n> --agent <jar>` (a lock without a record; section 21): the command is for the state in which a process
holds `app.lock` and there is no `app.json`. With another state it gives exit code 2 and `app: --pid is only for an application that has
no record`. The process `<n>` must be in the list of `app connect`. The command calls its agent with `mode=leave`, then waits 2 s for the free lock. When the lock goes, the exit code is 0 and the text
`app: disconnected`. When the lock is still held (the agent answers `ok` also in a process that holds no lock), the exit code is 2 and
`app: the process <n> does not hold the application lock; the lock is still held`. It stops no process and runs no `after` command. Without `--pid`, `app disconnect`, `app close` and `app restart` give exit code 2
and the text of 5.7 in this state.

`app restart` (each kind; decision 6 of the owner):

1. Take the machine lock. A job in progress holds it, so the command gives exit code 3. The user stops the job
   first; a job in an application that does not answer ends by its time limits (8.2).
2. If `app.lock` is held: call the agent with `mode=stop`, and wait as `app close` does. `AppStopper` leaves out
   its first stage when the EDT does not answer. Then stop by force, as `app close` does. The force stops the process tree
   of `pid` only when its start time is exactly `pidStarted`.
3. If `app.lock` is still held: exit code 2 and `app: the application did not end`, as `app close`. Else run the
   clean-up of 5.6 for the kind of the record.
4. Do the steps 2 to 6 of `app start`, with the session and the build of the old record. The new record has `kind`
   `started`, also when the old one was `connected`: the tool started this process, with the `app` command of the
   suite.

A connected application that the user started in another way than the `app` command of the suite (a bat script,
an IDE) comes back as the suite starts it. The `before` commands run. The README says so.

### 5.6 Clean-up of an ended application

The clean-up runs when `app.json` exists and `app.lock` is free, and at the end of `app close`:

- `started`: run the `after` commands of the suite of `app.json` with its build; stop each background process of
  the list whose start time matches; delete `app.json`.
- `connected`: delete `app.json`.

Who runs it: `app close`, and each command that takes the machine lock (`run --session`, `record --session`,
`app start`, `app connect`), before its own work. The command prints
`<command>: clean-up of the ended application of <session folder>`. An error of a clean-up step is printed and does
not stop the command; `app.json` is deleted in each case.

### 5.7 The machine rule

`MachineLock.take` gets a second test. After it has `machine.lock`:

- `app.lock` is held, and the command is not a job for the running application and not `app close` or
  `app disconnect` or `app restart`: release `machine.lock`. The machine is busy. Without `--wait`: exit code 3 and
  `<command>: the machine is busy: an application is running (<session folder>)`. With `--wait`: the wait of WP-14
  continues, with its wait files.
- `app.lock` is free and `app.json` exists: run the clean-up of 5.6, then go on.

- `app.lock` is held and `app.json` does not exist (a lock without a record, decision of the owner 2026-12-09): the machine is busy as with a running
  application. A fresh job gives exit code 3 and `<command>: the machine is busy: an application is running (no record of its session)`. `app start`
  and `app connect` add the line `app: an application holds the application lock and has no record. End that application, or leave it with: app disconnect --pid <pid> --agent <agent jar>`.
  `app close`, `app restart` and `app disconnect` without `--pid` give exit code 2 and that line. No clean-up runs (there is no record).

A job for the running application (`--running`) takes `machine.lock` as each job, so two jobs never act in the
application at the same time. Then it needs: `app.json` exists, `app.lock` is held, and `session` is its own session
folder. Else exit code 2: `run: no running application of this session`.

What the rule does not cover: all of WP-14 section 5.4, and an application that the user started and did not
connect. The tool does not know it.

## 6. The calls of the agent (R-80)

### 6.1 Modes and keys

`AgentConfig` gets three modes and five keys:

| Key | Meaning |
|---|---|
| `mode=idle` | Take the application lock and wait. In `premain` (a started application) and in `agentmain` (a connection). |
| `mode=leave` | Remove all, release the application lock. |
| `mode=stop` | Stop the application with `AppStopper` (exit code 0). |
| `appLock=<file>` | With `mode=idle`: the file of the application lock. |
| `ack=<file>` | The answer file of this call (6.2). |
| `agentId=<text>` | The identity of the agent jar of the caller (6.4). |
| `stay=true` | With `mode=play` or `mode=record`: a job in the running application (section 7). |
| `endFile=<file>` | With `stay=true`: the agent makes this file when it is idle again. |

`scenario.1` is necessary only for `play` and `record`. A fresh job has none of these keys and behaves as today.

### 6.2 The answer file

For each call with the key `ack`, the agent writes one JSON object to `<ack>.tmp` and moves it to `<ack>`:

```json
{ "ok": true, "state": "idle", "agentId": "5f0c…", "java": "1.8.0_341", "pid": 4321 }
{ "ok": false, "error": "a job is in progress" }
```

`pid` is the process id of the JVM (from the name of the runtime MX bean; it operates on Java 8).

The caller deletes the old answer file before the call and reads the new one with a time limit. The caller does not
use the result of `loadAgent`: a JRE 8 application gives an exception with the code `0` for a good call
(section 3.1). An exception with another text than `Failed to load agent library: 0`, and no answer file, is a
failure with the text of the exception.

### 6.3 What `agentmain` does

`agentmain` runs on the attach thread of the JVM. It does only this, and it never touches the EDT:

1. Parse the configuration. A bad configuration writes no answer and throws, as today.
2. For the modes `idle`, `play` and `record`: compare `agentId` (6.4). A difference gives the answer `ok` false.
   `leave` and `stop` pass with each `agentId`: a new version of the tool must be able to free the machine.
3. Look at the state of the agent in the JVM (`none`, `idle`, `job`):

| Mode of the call | State `none` | State `idle` | State `job` |
|---|---|---|---|
| `idle` | no Swing event thread (5.4): answer `ok` false. Else take the lock; answer `idle` | answer `idle` | answer `ok` false, `a job is in progress` |
| `play`, `record` with `stay` | answer `ok` false, `the agent is not connected` | start the job thread; answer `job` | answer `ok` false, `a job is in progress` |
| `leave` | answer `idle` (nothing to do) | release the lock; answer | set the abort flag of the job, remove what needs no EDT, release the lock; answer |
| `stop` | answer `ok` false | answer, then `AppStopper` on a new thread | set the abort flag of the job; then the same as `idle` |

`leave` always releases the lock, also when a job hangs. A lock that cannot be released would block the machine
until the application ends.

A `play` or `record` call without `stay` in `agentmain` is refused (`ok` false): a job that ends the JVM does not
come through an attach call.

### 6.4 The identity of the agent

A JVM loads the agent classes one time. A later `loadAgent` with a newer jar calls the old classes. So:

- The caller makes `agentId` from the bytes of its agent jar (a hash) and puts it in each configuration file.
- The agent keeps the first `agentId` that it gets (in `premain` or in the first `agentmain`).
- An `idle`, `play` or `record` call with another `agentId` gets `ok` false and
  `the application has another version of the agent. End the application and start it again.`
- The configuration of `leave` has only the keys `mode`, `ack` and `agentId`. That of `stop` has also
  `stopTimeoutMs` of the suite, a key that each version of the agent knows. So an agent of an older version can
  read both.

On Windows the application holds the agent jar open. A copy of new jars over the old ones fails while a running
application lives. The README says: close or disconnect, and for a connected application also end it, before an
update of the tool.

## 7. A job in the running application, agent side (R-82, R-85)

### 7.1 `stay`

With `stay=true` the agent never ends the JVM and never closes a window of the application as a stop stage:

- No `AppStopper` at the end of a play job, after the stop file, and after the stop file of a recording.
- No `System.exit` on a fatal error of the job thread. The error goes to the result, as an ERROR of the scenario
  in work, and to System.err.
- An `aliveFile` that is older than 10 s ends the job, not the application.
- `exitWhenDone` is ignored.

### 7.2 Start of a job

A play job, for its first scenario, and a recording, before `phase` `ready`:

1. Wait for a main window (`Player.mainWindowShown`), up to `startupTimeoutMs` of the scenario. None: ERROR
   `no main window shows`.
2. Apply `windowSize` when the key is set and the size of the window differs.
3. Run the reset step: close the open dialogs (`DialogCloser`), run the `resetCommand.N` commands, replay
   `resetScenario`, wait for quiet. This is the step `reset` of a later scenario of a suite today
   (`Player.First.RESET`). The result has the step `reset`, not `startup`.

The log tailers start at the end of each file, and the console tees start with the job. A line from before the job
is not a hit.

A recording has two more rules for these steps:

- The agent sends `phase` `resetting` before step 1 and `phase` `ready` after step 3. The page shows
  `The application resets…` for `resetting`.
- A failure of step 1 or of step 3 (no main window, a reset command that fails or passes its time limit, a step of
  the reset scenario with ERROR or HANG) ends the job: the agent sends `phase` `failed` with the field `error`
  (`no main window shows`, or `reset: <text>`), goes idle and makes `endFile`. The recorder never starts. A log hit
  in the reset step does not fail a recording: a recording has no fail rule, as today.
- A fresh recording does not change: with no main window at the time limit it still goes to `ready`.

### 7.3 Conditions

| Key | Started application | Connected application |
|---|---|---|
| `locale`, `timeZone`, `lookAndFeel` | Applied in `premain` of `app start`. A job does not apply them again. | Not applied. The result gets a warning for each key that is set: `<key>: not applied, the application was already up`. |
| `windowSize` | Applied at each job that sets it. The window keeps the size after the job. | The same. |

The result fields `locale` and `timeZone` show the values of the JVM, as today.

### 7.4 End of a job: the agent goes idle

At the end of a job (normal end, stop file, error, old `aliveFile`, abort by `leave`) the agent removes all that
the job installed, then makes `endFile`. After that, the JVM has from the agent: its loaded classes, the lock on
`app.lock`, and no thread.

| Installed by a job | Removal |
|---|---|
| `ConsoleTee` on `System.out` and `System.err` | Put the stream back that was there before, when the tee is still the stream. When the application put another stream in its place: switch the tee to pass-through. |
| JUL root handler | Remove it. |
| Default uncaught-exception handler | Put the handler back that was there before, when ours is still the handler. |
| System property `sun.awt.exception.handler` | Put the old value back, or clear it. |
| Shutdown hook `smoker-exit` | Remove it. |
| Log tailers, EDT watchdog | Stop them, in play mode and in record mode. |
| `Recorder` | `close()` removes its AWT listener, sets `recording` false and ends its thread. |
| `RecorderControl`, `ControlEvents`, `WaitForPicker`, `PickHighlight` | Close them as today (reader thread, pick listener, glass panes, key dispatcher, hover border). |
| `SmokerAgent.OBS`, `Locators.windowKeys`, `AutoNames.enabled`, `AutoNames.FIELDS` | Clear them. |

- A removal step that needs the EDT uses a ping with a time limit. When the EDT does not answer, the agent does the
  steps that need no EDT, makes `endFile`, and posts the others to the EDT for a later moment.
- The removal is in one place, and a fresh job with `exitWhenDone=false` uses it too. A fresh job that ends the JVM
  needs none.
- The toolbar recorder (`record` without `controlDir`) is not a job in the running application. `stay` with
  `mode=record` needs `controlDir`.
- Not removed, because it is the work of the job: closed dialogs, the size of the window, each effect of a replayed
  action. After a HANG, an action that waits in the EDT queue can still run later. The result of a HANG says so.

### 7.5 A started application in `premain`

`mode=idle` in `premain`: apply the conditions of 7.3 (`Conditions.applyEarly`), take the lock, write the answer.
Nothing else is installed. A bad configuration ends the JVM with exit code 2, as today.

## 8. A job in the running application, CLI side (R-82, R-83)

### 8.1 The option `--running`

`run --session <folder> --running` and `record --session <folder> --running`:

- `--running` with `--build` is an error (exit code 2). The build of the running application is in `app.json`,
  and the job uses it for the token `{build}` (the log files, the reset commands).
- `--wait` is permitted for a run: the job waits while another job holds the machine.
- The command takes the machine lock, then tests the three conditions of 5.7.
- It starts no application, runs no `before`, `after` or `reset` command of the CLI side, and kills no process.
  The agent runs the `resetCommand.N` commands (7.2).

### 8.2 A run

- One attach call for a launch list. The configuration file is `agent-<k>.cfg` in the run folder, with `stay=true`,
  `ack`, `endFile`, `agentId`, `stopFile`, `aliveFile` and the keys of a session run. It has no `locale`,
  `timeZone` or `lookAndFeel` for a started application.
- The end of a launch: `endFile` exists; or `app.lock` is free (the application ended: the scenario in work gets
  ERROR `the application ended`, and the others `not run: the application ended`).
- **No retry.** A scenario that fails keeps its status and gets the note `ran in a running application`. The
  scenarios after it run in one more attach call, which starts with the reset step. Exceptions: after a HANG the
  others get `not run: the application did not answer`; after the end of the application, see above.
- The time limit of a scenario is the limit of today without the start part. When it passes, the CLI makes the stop
  file and waits `stopLimitMs`. Then the scenario gets HANG, the others `not run: the application did not answer`,
  and the command ends. It kills nothing. The user can then use `Restart` (5.5).
- `Stop run` makes the stop file, as today. The agent ends the job after the step in work and goes idle. The result
  is as today (`run stopped by the user`, `"stopped": true`).
- `applicationStarts` is 0. `job-result.json` and `job-progress.json` get `"application": "started"` or
  `"connected"`. A fresh job has no such field. `build` is the build of `app.json`.
- The console line `application starts: 0` and one line `in the running application (<kind>, pid <n>)`.
- `report.html` and `junit.xml` change only by the notes.

### 8.3 A recording

- The record folder, the draft, the commands and the events are those of WP-13. `agent.cfg` gets `stay=true`,
  `ack`, `endFile`, `agentId`, and the reset keys of the suite (`resetCommand.N`, `resetTimeoutS.N`,
  `resetScenario`), which a fresh recording does not have.
- `phase` `failed` (7.2): the CLI writes `record-result.json` with `left` true and `error` with the text of the
  event. The stream gives `end`, and the page shows the ended state with that error, as each `error` of
  `record-result.json` today.
- `POST .../record/stop` makes the stop file. The agent closes the recorder, writes `stopping`, goes idle and makes
  `endFile`. The CLI then writes `record-result.json` with `"left": true` and without `exit`.
- When the agent makes no `endFile` within `3 x stopTimeoutMs` after the stop file, the CLI writes `forced` true and
  `error` `the agent did not answer; the application was left`. It kills nothing.
- `app.lock` free during the recording: `error` `the application ended`.
- `record.json` gets `"application"` as a run.

## 9. Server (R-84)

### 9.1 Requests

Each request needs the token. Each `POST` obeys the `Origin` rule.

| Request | Function |
|---|---|
| `GET /api/v1/app` | The state of the running application for the machine (9.2). |
| `GET /api/v1/app/processes` | The list of `app list`: `[{ "pid": 4321, "name": "…" }]`. The server calls the list itself; it starts no child. |
| `POST /api/v1/sessions/{id}/app/start` | Body `{ "build": "<name of the build list>" }` (optional, the rule of WP-14). Starts the child `app start`. 202. |
| `POST /api/v1/sessions/{id}/app/connect` | Body `{ "pid": 4321, "build": "<name of the build list>" }` (`build` optional, the rule of WP-14). The process id must be in the present list of the server; else 400. Starts the child `app connect`. 202. |
| `POST /api/v1/app/close`, `POST /api/v1/app/disconnect`, `POST /api/v1/app/restart` | Start the child. 202. |

- The server keeps one child of the kind `app` at a time. A second request gives 409 `app: a request is in progress`.
- The child writes to `<home>/app/cli-output.log` (append). When a child ends with an exit code that is not 0, the
  state has `lastError`: the last line of its output that starts with `app:`.
- `POST .../runs` and `POST .../record` add `--running` when the state is `own` for that session at the moment of
  the request. A `build` in the body is then refused with 400.

### 9.2 The state

`GET /api/v1/app`, and the same object as the part `app` of `GET /api/v1/sessions/{id}`:

```json
{
  "available": true,
  "state": "running",
  "kind": "started",
  "own": true,
  "session": { "id": "p2", "name": "p2 product" },
  "pid": 4321, "name": "…", "java": "1.8.0_341", "since": "…", "build": "default",
  "busy": null,
  "lastError": null
}
```

- `available` false: the Java of the server has no module `jdk.attach`. The controls do not show; a hint does.
- `state`: `none`, `running`, `ended` (the record exists and the lock is free), `held` (the lock is held and there is no record;
  no other member except `available` and `own`) or `working` (a child `app` is in progress; `busy` is `start`, `connect`, `close`,
  `disconnect` or `restart`). In the state `held` the run part and the record part of a session have the reason `application`, and a request
  `app` gives 409 `app: an application holds the application lock and has no record`.
- `own` is in the object of a session detail only: the application belongs to this session.
- `session` is null when the session folder of `app.json` is not in the list of the server. The object then has
  `folder`.

### 9.3 The run part and the record part

`RunPart` and the record part get one more reason, directly before `machine` (`RunPart`: after `activeRecord`; the
record part: after `activeRun`):

- `application`: a running application lives and it is not of this session. `canRun` false. Text of a refused
  request: `run: an application of another session is running`.
- A running application of this session: no reason from it. `canRun` true, and the part has `running` true.
- The reason `machine` stays for a held `machine.lock`.

The refresh of WP-14 (the pages read the session again each 4 s while `Run` is not free) does not see each change
of the application: a close from a terminal, the end of the application of another session. So each page of a
session reads `GET /api/v1/app` each 4 s while the document is visible. This request reads one file and tests one
lock. When its answer differs from the last one, the page runs its loaders again. A hidden document makes no
request.

## 10. Pages (R-84)

The look follows `DESIGN.md`. The places below 1100 px and below 760 px are left to the builder (section 19).

### 10.1 The application line

The pages of a session get one line `Application`. The run control is in the top bar (`AppBar.tsx`), and the
build select is a part of it and of the record start forms; the place of the line is left to the builder
(section 19), but it shows on each page of the session that has the run control. One of these shows:

```
Application   ○ Not running                                    [Start] [Connect…]
Application   ◐ Starting…
Application   ◐ Restarting…
Application   ● Running · started here 13:02 · build default           [Restart] [Close]
Application   ● Running · connected 13:05 · pid 4321 · p2.product  [Restart] [Disconnect]
Application   ● Running for the session "walk"                  (no control)
Application   ○ Ended · started here 13:02                          [Clean up]
Application   ▲ Held without a record · End that application, or run app disconnect --pid <pid> on the command line.   (no control)
```

- `Start` uses the build choice of the session (`lib/buildChoice.ts`), as `Run` does.
- `Close` and `Disconnect` ask a question first: `Close the application? The after commands run.` and
  `Disconnect? The application stays open.` `Clean up` runs `app close` without a question.
- `Restart` asks a question first. Started: `Restart the application? The tool ends it and starts it again.`
  Connected: `End this application and start it with the tool? The tool ends the process <pid>, by force when it
  does not answer. Then it starts the application of the session.`
- During a job the buttons are disabled with the text `A run is in progress.` or `A recording is in progress.`
- While a request of the tool is in progress (the state `working`), the line shows the busy text for `busy`: `Starting…`,
  `Connecting…`, `Closing…`, `Disconnecting…` or `Restarting…`, and no button.
- After a request goes through and its button is gone, the focus goes to the line itself (`tabIndex` -1), not to the body.
- In the question of `Restart` for a connected application the pid is left out when the state has none.
- `lastError` shows below the line as a warn text until the next request.
- With `available` false the line shows `Not available: the tool needs a JDK, not a JRE.` and no button.
- The line of another session has a link to that session and no control.

### 10.2 `Connect…`

`Connect…` opens a panel with the list of the processes (process id and name, mono), a `Refresh` button and the
primary button `Connect`. When the session has a build list (the token `{build}`), the panel has the build select
with the label `Build of this application`. One row can be selected. The rows are radio buttons, not a `RowList`: the choice is single, the list is one Tab stop, and the arrow keys move and select. An empty list shows
`No Java process of this user. Start the application first.` A refused connection shows its text at the panel.

### 10.3 Run and record with a running application

- Own running application: the build select does not show. In its place: `In the running application`, with the
  build name when the record has one. `Run`,
  `Record a scenario` and `Record more steps` stay as they are.
- Running application of another session: `Run` and the record buttons are disabled, with the reason
  `An application of the session "<name>" is running.`
- The question of `Stop run` and of `End recording` gets the sentence `The application stays open.`
- The live page and the record page show `In the running application` beside the origin.
- The record page shows `The application resets…` for the phase `resetting`.

### 10.4 Runs

- The run list shows `running application` in the second text of a row, with the origin and the build.
- `Run details` gets the row `Application`: `Started for this run` (no field), `Running, started by the tool`,
  `Running, connected`.
- A failed scenario shows its note `ran in a running application`, as the notes of a suite today.
- A scenario with HANG of a job in the running application shows one more sentence:
  `The application stays as it is. Restart ends it and starts it again.`

## 11. Use (README)

A new README section "Running application" says, in this order:

1. When to use it: the start of the application takes long, and a person works at the PC. A pipeline uses fresh
   jobs.
2. The Java of the tool must be a JDK, version 17 or later. The application needs no change. A Java 21 application prints a
   warning at the first connection; `-XX:+EnableDynamicAgentLoading` in its command hides it, and a later Java
   version can need it.
3. `Start` and `Close`; `Connect…` and `Disconnect`; `Restart`, and what it does to a connected application; the
   commands `app …` and the option `--running`.
4. What a job in a running application is: the reset step in place of the start, no retry in a new JVM, the log
   from the start of the job, the conditions of 7.3. So a session that uses a running application needs a reset
   scenario that brings the application to its base state.
5. The machine: a running application holds it. Close or disconnect before a pipeline needs the machine.
6. Security: `Connect…` loads code into a process of the user. The server binds `127.0.0.1` and needs the token;
   another user of the PC who has the token can do the same (as each write of a session, WP-10).
7. Known limits (section 18).

## 12. Hard constraints and `CLAUDE.md`

The paragraph on the web UI in `CLAUDE.md` changes in these points:

- The server starts a child process for a run, for a recording, and for a request of the application line
  (`app start`, `app connect`, `app close`, `app disconnect`, `app restart`).
- The home folder has one more entry of the tool: `app/`. The commands write it; the server only reads it.
- "One application at a time": a running application holds the machine through `<home>/app/app.lock`, which the
  agent in the application holds. Only a job with `--running` of the owning session passes.
- The agent changes in two more points: it takes a call through `agentmain` (the modes `idle`, `leave`, `stop`, and
  a job with `stay`), and it holds the application lock. With `stay` it never ends the JVM, and it removes all that
  a job installed.
- "The agent gets no socket" and "the agent reads no path from a control file" stay. The path of each configuration
  file comes from the JVM: the option of `-javaagent` or the argument of the attach call.
- The browser names a process by a process id of the list of the server.

`docs/architecture.md` decision 3 gets one sentence: "A running application (WP-15) takes each job as an attach call
of the JVM with a configuration file; the agent still opens no socket."

## 13. Order of the work

**Task 0, the spike on Windows, is done** (2026-12-08, section 3.1): the attach from the JDK of the PC to the demo on
JRE 8 and to `p2.product` passed, with two jobs in each JVM. The spike was a throwaway probe; it left no code.
It did not use JDK 21 as the Java of the tool; the Windows workflow does that in the integration test (14.3).

The order: the agent removal (7.4) with its unit tests; the agent calls (6); the commands (5) and the machine rule; the
job path of the CLI (8); the server (9); the pages (10); the integration test; the documents; the audit; the
Windows check. The plan document gives the tasks. A split into two pull requests (agent and commands first, then
server and pages) is permitted.

## 14. Tests and the completion criterion

### 14.1 Unit tests (JUnit)

`smoker-agent`:

- The removal (R-85): a test takes a picture of `System.out`, `System.err`, the default uncaught-exception handler,
  `sun.awt.exception.handler`, the AWT listeners of the toolkit, the handlers of the JUL root logger, and the
  threads named `smoker-*`. It runs a play job with `stay`, and a controlled recording with `stay`, and compares
  after `endFile`. The same after `leave`.
- A tee that the application replaced switches to pass-through and is not put back.
- Two play jobs in one JVM: a log line that is a hit shows one time in each result. From the code this test
  probably passes on `master` too (section 1); the comparison above is the test that fails on the old code.
- `Recorder.close()` removes the AWT listener and sets `recording` false.
- Each cell of the table of 6.3, with the answer file. `leave` during a job that hangs releases the lock.
- `agentId`: a second `idle`, `play` or `record` call with another id is refused; `leave` and `stop` pass.
- A JVM without a thread `AWT-EventQueue` refuses `idle`, and the test loads no AWT class.
- `stay`: the stop file, an old `aliveFile` and a fatal error of the job end the job and not the JVM (a fake
  `AppStopper.Exit` counts zero calls).
- 7.2: the reset step is the first step, also for a recording; `no main window shows`; the phases `resetting` and
  `failed` (a reset command with exit code 1, a reset scenario step with ERROR).
- 7.3: the warning of each early key for a connected application; `windowSize` at a second job.
- A fresh job (no new key) gives the results of today: the present tests stay green without a change.

`smoker-cli`:

- The attach wrapper with a fake: the exception with the code `0` and a good answer file is a success; another
  exception and no answer file is a failure; no module `jdk.attach` gives the text of 5.2.
- `MachineLock.take` with a held `app.lock`: busy for a fresh job and for another session, with and without
  `--wait`; free for `--running` of the owning session; the clean-up of 5.6 for a free lock with a record.
- `app start`, `app connect`, `app close`, `app disconnect`, `app restart` (each kind) with a fake application: the steps and the exit codes of
  5.3 to 5.5, the refusals, the content of `app.json` (`pid` from the answer, `launcher`, `build` for both kinds).
- `app list` leaves out a name that starts with `smoker.cli.Main` and a name with `smoker-cli`.
- The run with `--running`: no start, no kill, no retry, the scenarios after a failure run, the HANG rule, the end
  of the application, the fields of 8.2.
- The recording with `--running`: the reset keys in `agent.cfg`, `left`, `forced`, `failed`, `the application ended`.
- Server: each request of 9.1 with the token and the `Origin` rule; a process id that is not in the list gives 400;
  the state of 9.2 for each row of the table of 5.1; the reason `application`; `--running` in the child command.

### 14.2 Vitest

The application line in each state of 10.1; the questions of `Close`, `Disconnect` and `Restart` (both kinds); `Connect…` with a list, an empty list and a
refusal, and with the build select; the run control and the record forms with an own and with a foreign running
application; the row `Application` of `Run details`; the phase `resetting` on the record page; the read of
`GET /api/v1/app` each 4 s, no request for a hidden document, and the loaders run again only after a change.

### 14.3 Integration test

`SelfTestIT#aRunningApplicationServesJobsAndHoldsTheMachine`, with the demo application (`-Ddemo.holdLock`,
`before` and `after` markers, a reset scenario, one `--home`). The CLI of this test runs on the JDK of Maven; the
application runs on the JRE of `-Djvm`. So the Windows job `locale-tr-jre8` attaches from JDK 21 to JRE 8.

1. **Connected.** The test starts the demo without the agent. `app list` has its process id. `app connect` gives
   exit code 0, and `app.json` has `connected`.
2. `run --session A` without `--running`, and `run --session B`, give exit code 3 and make no run folder.
3. `run --session A --running` gives NO_GOLDEN; after `approve`, a second run gives PASS with `applicationStarts` 0,
   `"application": "connected"`, the step `reset` and no step `startup`. The demo holds its lock the whole time.
4. A scenario with a log hit runs two times: each result has one hit.
5. A run with a wrong golden in its first scenario: that scenario has FAIL and the note; the second scenario has
   PASS; `applicationStarts` 0.
6. A recording through the server (`POST .../record` and the commands of WP-13): the stream gives `resetting`, then
   `ready`; one step; `Save`; `POST .../record/stop` gives `end`; `record-result.json` has `left` true. The demo
   lives.
7. `app disconnect` gives exit code 0; `app.lock` is free; `app.json` is gone; the demo lives; its output has no
   exception. `run --session B` then starts a fresh application and gives its result.
8. **Started.** `app start --session A` gives exit code 0; the `before` marker exists; `app.json` has `started`.
   Two runs with `--running` pass. A run from the UI (`POST .../runs`) gets `--running` and passes.
   `GET /api/v1/app` gives `running`, `started`. A job `run --session B --wait 60` shows as waiting.
9. `app close` gives exit code 0; the demo lock is free within 30 s; the `after` marker exists; `app.json` is gone.
   The job of step 8 then runs and gives exit code 0.
10. **Restart.** `app start`; `app restart` gives exit code 0; the process id of `app.json` is new; the `after` and
    the `before` markers were written again; a run with `--running` passes. `app close`. Then the test starts the
    demo without the agent and connects; `app restart` gives exit code 0; the process of the test is gone;
    `app.json` has `started`; a run with `--running` passes. `app close`.
11. **Ended.** `app start`, then the test kills the demo. `GET /api/v1/app` gives `ended`. `run --session B` prints
    the clean-up line, the `after` marker exists, and the run gives its result.

### 14.4 Check on the Windows PC

`docs/wp-15-windows-check.md` (checks with their own letter and numbers) on `p2.product`: the owner starts
`p2.product` by hand, connects in the UI, runs a scenario two times, records a scenario, disconnects, and sees that
the application lives and looks as before. Then `Start`, a run, `Restart`, a run, a command line as the pipeline job
with `--wait` that waits, `Close`, and the job runs. Then the owner starts `p2.product` by hand again, connects,
and uses `Restart`: the process of the owner ends and the tool starts the product. Measure the time of a run in the running application against a fresh run.
Report: `docs/wp-15-windows-report.md`.

### 14.5 Completion criterion

WP-15 is complete when:

1. `mvn -B verify` and `mvn -B verify -Plocale-tr` pass on macOS, and the two jobs of the Windows workflow pass.
2. The integration test of 14.3 passes in each of them. In the job `locale-tr-jre8` and in one macOS build with
   `-Djvm` of a JRE 8, the tool on JDK 21 attaches to the demo on JRE 8.
3. An Impeccable audit of the changed views gives no P0 and no P1 finding.
4. The check of 14.4 passes on the Windows PC, with `p2.product` on Java 8.

## 15. Documents

- `README.md`: a new section "Running application" (section 11); "Agent configuration file" (the modes and keys of
  6.1); "Session folder" (the option `--running`, the exit codes); "Run from the UI", "Record from the UI", "Record
  folder" (`left`, the phase `resetting`, the field `application`); "Web UI" (the home folder: `app/`; the
  requests); "Shared machine" (the machine rule of 5.7); "Session workplace" (the application line).
- `docs/architecture.md`: decision 3 (section 12), section 3c (the commands, the server), the class map of the
  agent (the idle state).
- `docs/development-plan.md`: section 16.
- `CLAUDE.md`: section 12, the commands, the `SelfTestIT` paragraph, a state entry for WP-15.
- `PRODUCT.md`: the capabilities get the running application.
- `DESIGN.md`: only if the application line needs a rule that the document does not have.
- `docs/wp-15-windows-check.md` and, after the check, `docs/wp-15-windows-report.md`.

## 16. Changes to the development plan

- Decision 14 (2026-12-08): WP-15 gives the tool a running application, for a run and for a recording, because the
  start of the application takes long. Two ways lead to it: the tool starts it, or the tool connects to one that
  the user started (`agentmain`). A running application holds the machine. A job in it starts with the reset step
  and has no retry in a new JVM. `Restart` ends a running application of each kind and starts it again. The functions
  need a JDK (17 or later) as the Java of the tool; the applications under test are on JRE 8.
- The row WP-15 becomes "Web UI, part 6: the running application", R-80 to R-85, with the link to this document.
- The rows R-80 to R-85 of section 2.
- A task list for WP-15 (the plan document gives the tasks).

## 17. Decisions of the designer (the owner did not decide these)

1. One running application for the machine, not one for each session. It follows from decision 4 of the owner.
2. The agent holds `<home>/app/app.lock` (section 4, part 3).
3. `Start` is a separate action. A fresh run has no option that keeps its application.
4. The commands `app start`, `app connect`, `app close`, `app disconnect`, `app list`, and the option `--running`.
   A job without `--running` never uses the running application, also for the owning session.
5. The UI adds `--running` by itself when the session owns the running application. The user has no choice between
   a fresh run and a run in the running application; `Close` gives a fresh run.
6. The answer file in place of the result of `loadAgent` (the probe).
7. `agentId` from the bytes of the agent jar, and the refusal of another version.
8. After a failed scenario the others still run, in one more attach call. No retry of the failed one.
9. The tool never kills for a time limit in a running application. Only `Close` and `Restart` end one, and for a
   connected application only `Restart`, after its question (decision 6 of the owner).
10. `leave` releases the lock also during a job that hangs.
11. `app start` does not wait for the main window; the first job does.
12. The log of the start of a started application is not checked. `app-output.log` in the home folder keeps it.
13. `windowSize` applies at each job and is not put back.
14. Each command that gets the machine runs the clean-up of an ended started application, also a job of another
    session. Reason: a forgotten record must not block the pipelines.
15. No path for a JDK 8 with `tools.jar` as the Java of the tool (it follows from decision 7 of the owner). The
    tool tests for the module `jdk.attach`, not for the version number.
16. `Clean up` has no question; `Close` and `Disconnect` have one.
17. The integration test runs the CLI on the JDK of Maven, also in the JRE 8 job.
18. `app connect` takes the build as `app start` does, and the `Connect…` panel has the build select (a finding of
    the reviewer: without it, a job in a connected application reads the log of the default build). The tool does
    not test that the named build is the build of the process.
19. `pid` is the JVM, from the answer file; `launcher` is the process that the tool made. `app close` stops both by
    force when the stop stages do not end the application (a finding of the reviewer: `p2.exe -vmargs {agent}`).
20. The test for a Swing application at the connection is a thread named `AWT-EventQueue`, not a look at the
    windows (a finding of the reviewer: a look at the windows needs the EDT).
21. `leave` and `stop` pass with each `agentId`.
22. A failed reset step ends a recording in the running application before it starts (`phase` `failed`).
23. Each visible page of a session reads `GET /api/v1/app` each 4 s, and runs its loaders only after a change.
24. `Restart` is disabled during a job. A job in an application that does not answer ends by its time limits first.
25. `Restart` of a connected application gives a started application, with the `app` command and the `before`
    commands of the suite.

## 18. Known limits (for the README)

- A job in the running application depends on the reset step. State that the reset scenario does not undo goes into
  the next job.
- The start of a started application has no log check and no `startup` step.
- A new agent jar does not replace the agent of a running application (6.4).
- A running application that the user forgets blocks each pipeline job and each other session.
- After `Disconnect` the agent classes stay in the JVM. They do nothing.
- A HANG leaves the application as it is until the user uses `Restart`.
- `Restart` of a connected application starts it as the suite says, not as the user started it.
- The process list shows the name that the JVM gives. Two copies of one product differ only in the process id.
- The application of `app start` is a child of a command that ends. A terminal or a service that ends its whole
  process tree ends the application too (seen with Rex, section 3.1).

## 19. Left to the builder

- The classes of the commands, and how `SuiteRunner` and `RecordSession` share the job path of today with the path
  of `--running`.
- The reflection wrapper for `VirtualMachine`, and the hash of `agentId`.
- The place where the agent keeps its state (`none`, `idle`, `job`) and the one removal routine.
- The time limits that this document does not give, and the exact texts beyond the texts of this document.
- The file name of the answer file and of the end file in a run folder and in the record folder.
- How the server learns the end of a child `app` and the last error line.
- The place of the application line and of the `Connect…` panel at each width, and the mark of each state.
- If `app list` shows more than the process id and the name.
- The order of the tasks.

## 20. Not confirmed

- The attach on Windows with JDK 17 or JDK 21 as the Java of the tool (the probe used JDK 25). The Windows workflow
  covers JDK 21 in the integration test.
- The attach on Windows to an application on a Java after 8 (not a target, decision 7).
- The names of `VirtualMachine.list()` for a product that a native launcher starts, and for a JVM with
  `-XX:-UsePerfData` (it is probably not in the list).
- An attach between two Windows sessions (a service in Session 0 and the desktop of a user). It is a non-goal, and
  what the error looks like is not known.
- That the application lives after the end of `ui`, and after the close of the terminal of `ui`. The probe showed
  only that it lives after the end of the Java process that started it.
- A Java version after 21 that refuses a dynamic load without `-XX:+EnableDynamicAgentLoading`. JDK 21 only warns
  (the probe).
- If Windows refuses a copy of a new agent jar over a loaded one. In the probe a copy of the same bytes passed.
- `AppStopper` from an attach call (`mode=stop`) on an Equinox product.
- The removal of 7.4 in an Equinox product with Logback in bundles: only the demo and the unit tests cover it
  before the Windows check.
- The start time of a process (`ProcessHandle.Info.startInstant`) on Windows as the test for "the same process".
- A product with a native launcher (`p2.exe -vmargs {agent}`): if the launcher is the process of the JVM or its
  parent. The session of the PC starts `p2.product` with `java.exe`.
- That a Swing application always has a thread named `AWT-EventQueue` while it shows a window, on JRE 8 and on
  JRE 21 (from the knowledge of the JDK; the unit test covers the JRE of the build only).

## 21. Changes during the build

- Task 12 and 13: the busy texts, the radio rows of the Connect panel (instead of `RowList`), the focus on the line after a request, and the missing pid are in section 10.1 and 10.2.
- Task 13: the reason `application` has the name of the session from `app.session.name`. A session that is not in the list has no name, and the text is `An application of another session is running.`
- Task 13: the question of `End recording` in a running application reads `End the recording?` with the sentence `The application stays open.`; a fresh recording keeps `End the recording and stop the application?`. The question `Changes are not saved.` gets the same sentence.
- Task 13: the page knows a run or a recording in the running application from `run.running` and `record.running` of the session (the application of this session lives), and a run page from `summary.application`. The record state has no `application` member.
- Task 13: the record phase `failed` shows the ended state; the error text comes from `result.error` when the result exists.
- Final review I-1: `app.json` has the field `pidStarted`, the exact start time of `pid` (read by `app start` and `app connect`). The force stop of `pid` uses it; the rule "start time not after `since`" is gone (a long-lived process of any user passes it). A record without the field gets no force stop of `pid`.
  `app start` accepts the `pid` of the answer only when it is the launcher or a descendant of it. `app connect` refuses an answer that names another pid than `--pid`: exit code 2, `app: the agent answered for the process <a>, not for the process <n>`. `kill` refuses a root process of another user when Java tells both users.
- Final review M-4: a record whose `agentJar` is no file gives exit code 2 (`app: the agent jar of the record is not a file: <path>: give --agent`) and no force stop.
- Final review M-3: `app restart` of an ended application keeps the record that the lock rule cleans up, prints `app: restart: the application had ended`, and starts the application (the clean-up already ran). Step 3 of `app restart` is done by the lock rule in this case.
- Final review M-1 and M-5: a lock file of `app.lock` that cannot be opened counts as held, and the clean-up of an ended application looks a second time after 250 ms. A fresh job that waits does not take `machine.lock` while an application runs.
- Final re-review: a record without `pidStarted` gets no force stop of `pid`; the user ends the process, or runs `app disconnect` and `app connect` for a connected record (README, item 8 of "Running application"). The text `the application is stopped by force` shows only when the record has a `launcher` or a `pidStarted`. `pidStarted` is written only when two reads of the start time agree. The clean-up waits with one common limit of 5 s for all background processes. The agent answers `idle` with a refusal for a second lock file (`the application lock is held for another lock file: <path>`) and tries the lock three times.
- Fix wave D, M-2 (decision of the owner, 2026-12-09): a held `app.lock` without `app.json` is the state `HELD_NO_RECORD` and counts as busy for a fresh job (exit code 3, `no record of its session`). `--running` gives `run: no running application of this session`. The clean-up never runs for it. `app start` and `app connect` refuse (through the machine rule) with the added line of 5.7. `app disconnect --pid <n> --agent <jar>` is the way out that kills nothing; the user can also end the application. The server state is `held` and the pages show no button.
  The causes that make the state: a record that is deleted by hand, a start that did not finish. `app connect` sends `leave` to the agent when the record cannot be written, or when the agent answers for another pid (text `the agent left the application`, or `the agent did not answer to leave; it keeps the lock until that process ends`).
- Fix wave D, N-3: `app start` refuses an answer of a process that is not the launcher or its descendant, and sends `leave` to that process; the second part of the text says the result (`...which is not the application that was started; the agent of the process <n> left the application`).
- Fix wave D, I-2: `ProcessIds.refusal(pid)` is the pure test of the guard (pid 1 and lower, this JVM and its ancestors, another user). The destroy has a seam. `ProcessIds.stopTree(long, String)` is removed.
- Fix wave E (2026-12-09): N-7 (the wait for the free lock after `app disconnect --pid`, above), N-8 (a lock without a record is tested twice, 250 ms apart, as for `ENDED`), N-9 (a refused `app start` sends `leave` only to a process of the list).
- Fix wave F, N-10 (decision of the owner, 2026-12-09): `app disconnect` without an answer of the agent keeps `app.json` while the lock is held. The state stays `RUNNING`; exit code 2 and the text of 5.5 step 3. A released lock without an answer is `ENDED` and the record is deleted as before.
