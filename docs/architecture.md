# s.smoker — Architecture v0.1

Status: skeleton implemented and self-tested (Linux/Xvfb, JDK 21 compiling `--release 8`) · 2026-10-19

## 1. Shape

```mermaid
flowchart LR
  subgraph CI["GitLab job / dev machine"]
    CLI["smoker-cli.jar<br/>run · record · approve"]
    REP["junit.xml<br/>report.html"]
  end
  subgraph JVM["Application JVM (Equinox product)"]
    AG["smoker-agent.jar (-javaagent)<br/>system classloader"]
    SW["Swing / AWT<br/>bootstrap classloader"]
    B1["bundle: app UI"]
    B2["bundle: logback-classic"]
    LOG[("app.log")]
    AG -- "Window.getWindows()<br/>AWTEventListener<br/>invokeLater pings" --> SW
    B1 --> SW
    B2 --> LOG
    AG -- "tail" --> LOG
  end
  CLI -- "spawn with -javaagent=mode;scenario;out;log" --> JVM
  JVM -- "run-result.json + PNGs" --> CLI
  CLI --> REP
  SC[("scenarios/*.json<br/>in Git")] --> CLI
  CLI -- "approve" --> SC
  subgraph PC["PC of the user (WP-10)"]
    BR["Browser<br/>React UI"]
    UI["smoker-cli.jar ui<br/>HTTP server on 127.0.0.1<br/>API /api/v1 + static files"]
    SE[("session folders<br/>session.json, suite.json,<br/>scenarios/, runs/")]
    BR -- "GET, POST, PUT, DELETE" --> UI
    UI -- "reads and writes files" --> SE
    RF[("record/ of a session (WP-13)<br/>commands.jsonl, events.jsonl,<br/>draft/, stop-request")]
    UI -- "appends commands, reads events,<br/>copies the draft at Save" --> RF
  end
  CLI -- "run --session writes runs/&lt;id&gt;" --> SE
  AG -- "record mode with controlDir:<br/>reads commands, appends events" --> RF
```

Three decisions carry the design:

1. **In-process agent, no instrumentation.** `premain` only installs hooks; nothing is rewritten. Swing is on the
   bootstrap classpath, so `Window.getWindows()` and `Toolkit.addAWTEventListener` see every window no matter which
   OSGi bundle created it. Works on JRE 8 (`-javaagent` since Java 5) and is Equinox-transparent.
2. **Semantic oracle, semantic replay.** State = component tree (type, name, text, enabled, selection, row counts),
   not pixels. Replay = `doClick()`, `setText()`, `setSelectedIndex()` and synthesized AWT events on the EDT.
   No OS focus, no mouse, no DPI/LAF dependency → a Windows-recorded scenario replays on a Linux Xvfb runner.
   Screenshots are evidence only. The windows paint into the picture on the EDT, with a limit of 2 s; the screen is not copied (F-27).
3. **The agent is autonomous; the CLI is orchestration.** One JVM per scenario; the agent writes
   `run-result.json` and exits. The CLI aggregates into JUnit XML + HTML. No socket protocol, no shared state.
   The `ui` server (WP-10) reads and writes files. It writes `session.json`, `suite.json`, `.gitignore` and `sessions.json`, and (WP-11) `stop-request` in a run folder.
   Since WP-11 it also starts a process when the user asks for it: `run --session` for a run (`UiRuns`, WP-11) and `record --session` for a recording (`UiRecord`, WP-13). It requests a stop with the file `stop-request`.
   The agent has no socket. In a session recording (WP-13) it reads commands from a file and appends events to a file, in the record folder. A replay takes no command: it reads only the stop file.
   A running application (WP-15) takes each job as an attach call of the JVM with a configuration file; the agent still opens no socket.

4. **Each text for a child process or the agent is ASCII (F-36, R-86).** The tool gives a path to a child process, to the agent option and to an attach call only in plain ASCII (U+0020 to U+007E). Java on Windows loses a character that the ANSI code page cannot carry before the program runs; ASCII is the same in each code page. `ArgCode` (percent form of the UTF-8 bytes) encodes the rest. A plain text does not change. The tool cannot encode the agent jar path and the class path: the JVM opens them from the platform bytes (`CodePage` tests them and gives a text).

## 2. Module map

| Module | Package | Key classes |
|---|---|---|
| smoker-core | `smoker.core.model` | `Scenario`, `Step`, `Action`, `Locator`, `Snapshot`, `NodeSnapshot`, `IgnoreRules`, `RunResult` |
| | `smoker.core.model` | `FieldRule` — one rule of `ignore.fields` (F-35): a path regex and the attributes that the comparison skips on the matching nodes; `IgnoreRules.ignoresAttribute` applies it |
| | `smoker.core.model` | `Golden` — the golden file: the first step in full, later steps as change lists |
| | `smoker.core.model` | `WindowKey` — a title rule (pattern → fixed window key); `compile` checks the rules |
| | `smoker.core.golden` | `GoldenCodec` — converts golden snapshots per step to a `Golden` and back |
| | `smoker.core.io` | `ScenarioFiles` — reads and checks the scenario and golden files (`schemaVersion` 2) |
| | `smoker.core.diff` | `SnapshotDiff` — path-keyed attribute diff with ignore rules |
| | `smoker.core.io` / `.report` | `Json` (Gson, pretty, stable), `JUnitXmlWriter`, `HtmlReportWriter` |
| | `smoker.core.io` | `ArgCode` (F-36, R-86) — the ASCII form of a text: `encode` and `decode` (strict) and `encodeArgs` (a list that has only plain words does not change; else `--encoded-args` and each word encoded) |
| | `smoker.core.io` | `JsonLines` — the line files of the record channel (WP-13): `append` writes one line; `Reader` reads only complete lines, opens the file for one read only, and reads a file that is shorter than its offset again from byte 0; it skips and counts a line over its limit (64 KB by default; the server reads `events.jsonl` with 8 MB) |
| smoker-agent | `smoker.agent` | `SmokerAgent` (premain), `AgentConfig`, `Observations`, `LogTailer`, `LogPattern`, `LogLevel`, `LogEvent`, `EventJoiner`, `FailRule`, `ConsoleTee`, `EdtWatchdog`, `Quiescence`, `Locators`, `SnapshotTaker`, `ActionExecutor`, `ModalGuard` (a modal dialog blocks the window of the step, F-34), `Places`, `Player`, `Recorder`, `CellEditTracker`, `RecorderToolbar`, `Screenshots` |
| | `smoker.agent` | `GoldenBook` — the golden snapshots of a recording, the steps that wait for one and the snapshot thread `smoker-recorder-snapshots`; it owns their locks, and `Recorder` calls it (F-21) |
| | `smoker.agent` | `SelectionGestures` — the `SELECT` steps of list, table and tree selections at the end of a click, a drag or a key move (F-37), and the picks of a combo box (F-32); EDT only |
| | `smoker.agent` | The idle state of the running application (WP-15, R-80, R-82, R-85): `AgentState` (`NONE`, `IDLE`, `JOB`; `call` runs on the attach thread or the `premain` thread, writes the answer and never waits for the EDT; it loads no AWT class in the modes `idle`, `leave` and `stop`; it holds `app.lock` while `IDLE` or `JOB`), `Ack` (the answer file: a temporary file, then a move), `StayJob` (a job with `stay` on a new daemon thread; `finish` removes all that the job installed, makes the end file, and the agent goes idle; the JVM stays; a job token keeps an old `finish` from touching the next job) |
| | `smoker.agent` | `WindowKeys` — applies the `WindowKey` rules to window titles |
| | `smoker.agent` | `AutoNames` — automatic names `@<Class>.<field>` for unnamed components, from the field of an application class that holds the component (WP-09); EDT only. `NameProposer` — proposes real names `<view>.<type>.<field>` for the lint (pure functions) |
| | `smoker.agent` | `Conditions` — stable conditions (WP-07, R-34): `applyEarly` sets locale, time zone and `swing.defaultlaf` in premain without a Swing or AWT class; `applyWindowSize` sets the size of the main window one time for each JVM; `describe` writes the actual values and the warnings to the result; without an answer of the EDT it gives no look and feel or window size warning |
| | `smoker.core.model` | `ConditionValues` — checks the values of `locale` and `windowSize`, for the agent and the CLI |
| | `smoker.agent` | `LogPattern` — converts the Logback `logPattern` into one regex (time, level, logger, thread, message).<br>`LogLevel` — the log levels in Logback order, for `failLevel`.<br>`LogEvent` — one log event: the lines of one entry, joined.<br>`EventJoiner` — joins the lines of one log source into events. A stack trace gives one hit.<br>`FailRule` — decides once for each closed event whether it is a hit (level, `failRegex`, allow rules).<br>`ConsoleTee` — wraps `System.out` and `System.err`. It passes the bytes unchanged. It keeps one line and one joiner for each writing thread, and gives each decoded line to the joiner of its thread. |
| | `smoker.core.model` | `JobResult` — `job-result.json` of one `run`: label, times, Java version, operating system and, for each scenario, key, status and steps; `RunHistory` — `history.json`: the last 20 runs, one status for each job, scenario and step; `unstable` when a step has a PASS and a failure in the stored runs |
| | `smoker.core.report` | `MatrixReportWriter` — writes the page of `report --merge`: one column for each job, one row for each scenario and step, the history letters, links to the `report.html` of the jobs |
| | `smoker.core.io` | `ConfigFile` — reads and writes the agent configuration file (`key=value`, numbered keys) |
| | `smoker.core.proc` | `Processes` — runs commands and background processes; `stopTree` stops the descendants on Java 9+ (reflection on `ProcessHandle`) |
| smoker-agent | `smoker.agent` | `Session` — runs the scenarios of one launch list in one JVM: result file per scenario, `reset` step between two scenarios, stop after FAIL/HANG/ERROR |
| | `smoker.agent` | `AppStopper` — the stop in three stages (`WINDOW_CLOSING`, OSGi system bundle, `System.exit` with the `smoker-halt` thread as safety) |
| | `smoker.agent` | `DialogCloser` — closes the dialogs that do not belong to the tool, for the reset step |
| | `smoker.agent` | `PickHighlight` — the red hover border of Pick and `Wait for…`, shared by the toolbar and the browser control (WP-13) |
| | `smoker.agent` | `RecorderControl` — the browser control of the recorder with the key `controlDir` (WP-13): the reader thread `smoker-control` reads `commands.jsonl` and the stop file each 100 ms and gives each command to the EDT with `invokeLater`; it sends `alive` each 2 s. `ControlEvents` — the writer thread `smoker-control-out` appends the events to `events.jsonl` and keeps only the last event of a topic that replaces |
| smoker-cli | `smoker.cli` | `Main` — `main`, the parse of the options (`parse`, `ParseError`), the usage text and the dispatch of the commands `run` / `run --suite` / `run --session` / `record` / `record --session` / `approve` / `lint` / `lint --session` / `report --merge` / `check-release` / `ui` |
| | `smoker.cli` | The commands of `Main` (PR 6): `RunScenariosCommand` (`run --scenarios`: the time limit `budgetMs`, `resultOf`, `printResult`, `validated`, `scenariosIn`), `RunSuiteCommand` (`run --suite` and `run --session`: the option checks, the machine lock, the run folder, `--copy-to`, `EXIT_BUSY`, `reservedName`), `RecordCommand` (`record`; `record --session` is `RecordSession`), `ApproveCommand` (`approve`), `LintCommand` (`lint`, `lint --session`), `CommandOptions` (the helpers of several commands: `req`, `unknownOption`, `checkLabel`, `checkConditions`, `agentConfig`, `isWhole`, `stripExt`, `reason`) and `AppLaunch` (the start of the application with the agent option: `appCommand`, `startLines`, `start`, `launch`) |
| | `smoker.cli` | `Report` — `report --merge`: reads the `job-result.json` files, loads and stores the history, writes the matrix page. Exit code 0 or 2 |
| | `smoker.cli` | `ReleaseCheck` — `check-release`: finds `-javaagent:...smoker...` in `.ini` files of a folder or a `.zip` file (ISO-8859-1). Exit code 1 for a hit, 2 for an unreadable path |
| | `smoker.cli` | `LintBaseline` — the baseline file of `lint --baseline` and `lint --write-baseline`: entries with a `key`, written atomically |
| | `smoker.cli` | `SuiteFile` — reads and checks the suite file (fields, commands, scenarios, golden files) |
| | `smoker.cli` | `SuitePlan` — pure logic: launch lists, verdicts, the retry rule and its notes, the count of failed starts |
| | `smoker.cli` | `SuiteResult` — `suite-result.json`: what a pipeline or `SelfTestIT` reads after a suite run |
| | `smoker.cli` | `SuiteRunner` — application starts, the watch of the result files, time limits, `cli-alive`, the one-time cleanup, `suite-result.json`; a scenario with root `skip` is not in a launch list and gets a `SKIPPED` result at the start (F-38); `only` (from `run --session --only`) keeps only the named scenarios, also a skipped one |
| | `smoker.cli` | `SuiteCommands` — the `before`, `reset` and `after` commands and the background processes of `before` (WP-13 moved them out of `SuiteRunner`); `run --suite`, `run --session` and `record --session` use the same rules and texts |
| | `smoker.cli` | `RecordSession` — `record --session` (WP-13): the record folder, its lock `record.lock`, the draft copy, `agent.cfg`, the `before` and `after` commands, the stop file, `record-result.json` |
| | `smoker.cli` | The code page (F-36, R-87): `CodePage` (the charset of `sun.jnu.encoding`; `firstNotCarried`; the texts T-1, T-2 and T-6), `UiRuns.childCommand` (the command of each child of the server: the Java, `-cp`, `smoker.cli.Main`, then `ArgCode.encodeArgs`; `UiRecord` and `UiApp` use it), `AgentCall.argument` (`config=<file>` for a plain path, else `configEncoded=<encoded file>`), `AppLaunch.appCommand` (the words of the application start; a function without a process) and `Main.main` (the first argument `--encoded-args` decodes each other argument) |
| | `smoker.cli` | `SessionRecord` — the state of a recording from the files of `record/` (WP-13); `Tail` reads only the new bytes of `events.jsonl` for a stream |
| | `smoker.cli` | Scenario management (F-38, R-88, R-92): `SessionScenarioSkip` (the request `PUT .../scenarios/{key}/skip`: changes only `skip` and `skipReason` of the root of the scenario file; the slot of the scenario in `SessionUndo`; refuses the reset scenario) and `SessionScenarioFiles` (delete, rename and duplicate of the files of one scenario and of its file entry in the suite; the undo slot `scenarios` of the session; refuses the reset scenario, the last scenario, a name clash that ignores the case, and a scenario outside the session folder and the folder of the suite) |
| | `smoker.cli` | `UiRecord` — start, stop, commands and save of a recording for the server (WP-13); it keeps only the child process that it started |
| | `smoker.cli` | The running application (WP-15, R-80 to R-83, R-84): `Attach` (the attach API of `jdk.attach` through reflection: list, system properties, `loadAgent`; texts without a class name), `AgentCall` (the call of the agent: the configuration file, the load, the wait for the answer file), `RunningApp` (`<home>/app/app.json` and the lock `app.lock`; the data file and the lock file are two files; the state `none`, `running`, `ended` or `held` (`HELD_NO_RECORD`: a held lock and no record)), `ProcessIds` (process id with start time through reflection on `ProcessHandle`; the force stop of a process tree; `refusal(pid)` is the pure test of the guard: it refuses pid 1 or lower, its own process, each ancestor and a process of another user; the destroy has a seam `Destroyer` so that no test destroys a process that it did not start), `AppCommand` (`app start`, `connect`, `close`, `disconnect`, `restart`, `list`; each holds the machine lock; the clean-up of an ended application), `UiApp` (the application part of the server: the state from the files, the process list, one child `app <sub>` at a time; it ends no process by an id) |
| | `smoker.cli` | `SessionFile` — `session.json`: fields, defaults, errors (`session: ...`), atomic write |
| | `smoker.cli` | `SessionRuns` — run ids (`yyyyMMdd-HHmmss`, then `-2`, `-3`), the list of run folders, the delete of old folders (no link is followed; a run in progress stays), the run lock `run.lock` (`lock`, `isRunning`) and `newestWithResult` (WP-11) |
| | `smoker.cli` | `MachineLock` — the machine lock `<home>/machine.lock` and the wait files `<home>/wait/wait-<token>.json` and `.lock` (WP-14, R-73, R-74): `home` (the option or `<user home>/.smoker`), `take` (a try window of 2000 ms, then the wait; throws `Busy`), `isHeld` (a shared try, for the server), `waiting` (the pairs whose wait lock is held), `sweep` (deletes the pairs whose lock is free) |
| | `smoker.cli` | `MachineLockTake` — the take of the machine lock for `run --session`, `record --session` and the `app` commands: `MachineLock.take` and the texts of a refusal with the prefix of the command; the exit code 3 for a busy machine, else 2 |
| | `smoker.cli` | `StrictUtf8` — strict UTF-8 decode: a byte that is not UTF-8 is an error (`sessions.json`, `settings.json`, the body and the path parts of an API request). `FileTrees` — the delete of a folder tree; a link or a junction is removed as an entry, its target stays (`SessionRuns.prune`, the clear of `record/`, the delete of an old result folder in `SuiteRunner`, the undo store `SessionUndo`; F-60) |
| | `smoker.cli` | `SessionBuild` — the build of a run (WP-14, R-75): the list of `build.dir` for `GET .../builds` (plain folders, valid names, newest first, at most 50), the name of a request to a folder (`forRequest`), and the choice of `--build`, `build.default` or an error (`resolve`) |
| | `smoker.cli` | `SessionList` — `<home>/sessions.json`: ids, add, remove; the command text that the UI shows |
| | `smoker.cli` | `SessionData` — the summary and the detail of a session for the pages, read from the files; `NotFound` (status 404) |
| | `smoker.cli` | `ApiReplies` — the reply classes of the API (`RunSummary`, `RunDetail`, `SessionDetail`, `ScenarioDetail`, `Names` and the others); Gson writes their fields as the JSON shapes |
| | `smoker.cli` | `RunFiles` — the read of the run folders and of their result files (`job-result.json`, `job-progress.json`, `suite-result.json`, `run-result.json`, screenshots); `Reads` (one read for each file, R-68) and the test hook `readHook` |
| | `smoker.cli` | `RunViews` — the data of the run pages: runs, run, run scenario, run step, `worst` |
| | `smoker.cli` | `ScenarioViews` — the data of the scenario and names pages: the scenario files by key, scenarios, golden changes, history of a step, names |
| | `smoker.cli` | `SessionLive` — the live state of a run (`RunLive`) from `job-progress.json`, `job-result.json`, `run-result.json` of each scenario folder and `stop-request`; `cliTail` reads the end of `cli-output.log`. `SessionRuns.Running` (`LOCKED`) tells whether a run is in progress; each function of `RunViews` takes it and reads the lock before the files, so a run that ends keeps its verdict; `running` follows the lock only (WP-11, R-55) |
| | `smoker.cli` | `SessionEdit` — create, add and change a session (the files that the UI writes); a change of `session.json` passes `SessionFile.parse`, the rules of the reader, before the write (WP-14) |
| | `smoker.cli` | `ActionText` — the readable line of an action |
| | `smoker.cli` | `UiCommand` — the `ui` command: options, start, browser, wait. `UiServer` — the JDK `HttpServer` on `127.0.0.1`: guard, API, static files. `UiGuard` — protection rules 1 and 2 (`Host`, `Origin`, JSON type). `UiApi` — method, path and body give a response; no HTTP types. `routeOf` gives the route name of a path (else 404); the route table (`routeTable`, PR 6) lists each route with its methods and handlers; a route with another method gives 405 before the body or the session is read (`UiApiRoutesTest`) |
| smoker-ui | none (no Java) | The web UI: React 19, TypeScript, Vite, React Router in Data mode, plain CSS, Vitest. Source in `smoker-ui/src/main/frontend`. The jar has the built files below `smoker/ui/static/`; the shade step of `smoker-cli` copies them into `smoker-cli.jar` |
| smoker-demo | `smoker.demo` | `DemoApp` + `scenarios/` (`greet.json`, `wait.json`, ...) + `scenarios-failing/` |
| | `smoker.demo` | `DemoSimulator` — TCP simulator for the suite checks (`PING`, `INC`, `GET`, `RESET`, `QUIT`); `sim/start-sim.*` start it; `suite/` has the suite example and its scenarios |
| | `smoker.demo` / `demo.notes` | `DemoInput` — the test input `-Ddemo.inputFile` (WP-13). `PilotFormatter` — writes the Logback pattern of the pilot application. `NotesPanel` — a panel with unnamed components for the automatic names; its package is not `smoker.*`, because the agent does not treat that prefix as application code |

Gson is relocated to `smoker.shaded.gson` in both shaded jars (R-03). The agent jar has no other dependency. The web UI is static files in `smoker-cli.jar`, not a dependency.

## 3. Play-mode step lifecycle

```mermaid
sequenceDiagram
  participant P as Player (smoker-main thread)
  participant E as EDT
  participant O as Observations
  P->>E: invokeLater(ActionExecutor.execute(step.action))
  P->>E: invokeLater(ping)
  Note over P,E: ping serviced ⇒ action done OR a modal dialog's nested loop is pumping.<br/>No ping within stepTimeoutMs ⇒ HANG + thread dump (EdtWatchdog)
  P->>P: Quiescence.await(quietMs): queue empty + EDT responsive for quietMs
  P->>E: Quiescence.onEdt(SnapshotTaker.take(), limit)
  P->>P: Screenshots.capture() (evidence)
  P->>P: SnapshotDiff.diff(expected, actual, ignore)
  P->>O: drain(), then takeHits(lastEnd, now) → log/console/JUL/uncaught hits
  Note over P: PASS · FAIL (diff or hits) · ERROR (not found / exception) · NO_GOLDEN · SKIPPED (step skip, no action, no snapshot)
```

**Modal dialogs** are the classic trap: `doClick()` on a menu item that opens `JOptionPane` never returns until the
dialog closes. The player therefore never waits for the action `Runnable` itself; it waits for a *subsequent ping*,
which a modal dialog's secondary loop services. Only true silence is a hang.
The player takes an exception of the action only while it waits. A later one goes to the uncaught-exception handler and is
a hit of the step in work (F-39).

**EDT calls with a time limit.** `Quiescence.onEdt(task, ms)` is the one call for this (F-45). A timeout and an exception of
the task are two different results. A `WAIT` step does not use the EDT: the player waits (F-41).

**Wait for a condition.** A `WAIT_FOR` step uses `WaitCondition`. The player polls one attribute of one component each
100 ms, with every Swing read on the EDT, until the value matches or `timeoutMs` ends. A timeout is FAIL.

**Progress.** `Player` writes `run-result.json` with `currentStep` before startup and before each action. After `System.exit`, the exit hook adds the hits and the step name (F-22).

**Stop.** `AppStopper` ends the application after the final result (F-10, R-38): `WINDOW_CLOSING` to the main frames on the EDT (skipped on HANG), `stop()` of the OSGi system bundle by reflection (no OSGi type at compile time), then `System.exit(code)`. Stage 1 waits until no main frame shows, at most `stopTimeoutMs`; stage 2 waits `stopTimeoutMs`. The system bundle is found before stage 1, while the windows still show. The daemon thread `smoker-halt` calls `Runtime.halt` when `System.exit` does not return. The class does not depend on `Player`. When the application exits itself in stage 1 (for example `EXIT_ON_CLOSE`), the exit code is the code of the application, and the shutdown hook of `Player` does nothing because `finished` is set.

**Startup** is a pseudo-step: first `Frame` showing within `startupTimeoutMs`, quiet, no log hits (R-14).

## 3a. Suite mode (WP-05)

`run --suite` is the CLI side, `Session` is the agent side. The CLI writes one configuration file for each application
start (`<out>/agent-<k>.cfg`) with the launch list (`scenario.1`, `scenario.2`, ...), the reset commands and the reset scenario.

- **Session.** The agent runs the launch list in one JVM. The first scenario has the `startup` step. A scenario that
  follows gets the `reset` step as its first step: close the dialogs (`DialogCloser`), run the `reset` commands
  (`Processes.startForeground`, with its own time limit and with stdin closed), replay the reset scenario without a snapshot, read the logs. A `reset` step that is not PASS gives
  its status to the next scenario. After FAIL, HANG or ERROR, the session stops: the scenarios that remain have no result file.
- **Stop.** After the last result, `AppStopper` stops the application in three stages. The exit code is then not
  a source of the verdict: the CLI reads the result files.
- **Verdicts and retry.** `SuitePlan` takes the results of a launch. The first scenario of a launch ran in a new JVM:
  its result is the verdict. A later scenario with FAIL, HANG or ERROR ran in a shared JVM: the CLI moves its folder to
  `<name>.shared/` and puts it first in the next launch (`SuiteRunner`). The retry gives the note on the verdict.
- **Time limits.** `SuiteRunner` polls the result files, computes the limit of the scenario in work, and stops the JVM
  with force when the limit passes.
- **Cleanup.** The `after` commands and the stop of the background processes run one time (`cleanup`), also after an
  exception and on Ctrl+C. For a hard stop of the CLI, the agent reads `aliveFile` before each scenario and each reset step.
  The key `stopFile` (WP-11) is a gentle stop: the agent looks for the file before each scenario, before each step and at each poll of a `WAIT_FOR` step.
  When it exists, the scenario ends with status ERROR and the error `run stopped by the user`, no other scenario runs, and `AppStopper` stops the application.
- **Stop and progress of a session run (R-55, R-56).** `SuiteRunner.sessionRun` gives the runner `stop-request` and `job-progress.json` of the run folder; without the call nothing changes.
  The runner looks for the stop file between commands, before a start and in the watch, waits at most `stopLimitMs`, and then uses the force. `SuitePlan.recordStopped` takes the results of a launch
  that the stop ended: no retry and no failed start. `giveUp` then gives the other names `not run: the run was stopped`. `JobResult.stopped` marks the run and the entries.
  The progress file is `JobResult.of` with the verdicts so far, a copy: `report()` changes the screenshot paths of the verdicts later.

## 3b. Stable conditions, job results and report (WP-07)

- **Conditions (R-34).** The keys `locale`, `timeZone`, `lookAndFeel` and `windowSize` are in `AgentConfig`, the suite
  file (`agentConfig`) and the CLI options. `premain` calls `Conditions.applyEarly`. It uses no Swing or AWT class:
  it sets `Locale`, `TimeZone`, `user.*` and `swing.defaultlaf` only, so the application reads them at its first use.
  The window size needs a window: `Conditions.applyWindowSize` runs on the EDT, one time for each JVM, before the first
  step. The agent does not force a value that the application replaces. `describe` writes the actual values to
  `run-result.json` and a warning for each difference (field `warnings`). The CLI checks `locale` and `windowSize` with `ConditionValues`.
- **Files.** `run` writes `<out>/job-result.json` (`JobResult`) with the `report.html`. `report --merge` reads these files
  of several jobs and writes `<out>/report.html`. With `--history <file>` it also reads and writes the history file (`RunHistory`,
  version 1, last 20 runs). A file that is not a version 1 history is moved to `<file>.damaged`.
  `lint --write-baseline <file>` writes the baseline file (`LintBaseline`); `lint --baseline <file>` reads it.
- **Release guard (R-40a).** `check-release` is a CLI command, not a Maven plugin. A product build calls it.
- Details: README sections "Stable conditions", "Matrix report", "Release guard" and "Lint baseline".

## 3c. Sessions and the UI server (WP-10 to WP-16)

- **Session folder (R-50).** One folder holds `session.json`, `suite.json`, the scenarios and `runs/<run-id>/`. `session.json` is a separate file,
  because `SuiteFile.read` rejects an unknown field. `runs/` belongs to the tool and must be a plain folder. The UI writes a `.gitignore` with `runs/` when it creates a session.
- **`run --session` (R-51, R-54).** It reads `session.json`, checks the options, the suite file and the scenario names (each name of a file at the top of a run folder is reserved: `SessionRuns.isReserved`, F-49), makes the run id (`--run-id <id>` names it; the folder can exist before),
  makes the folder and takes the exclusive lock of `runs/<id>/run.lock` (`SessionRuns.lock`; `isRunning` tests it from another process), checks again that `job-result.json` is absent, runs `run --suite` with `--out <session>/runs/<id>`, and deletes the oldest run folders until `keepRuns` remain. It releases the lock after that delete, also when the run throws; `prune` skips a run in progress.
  A folder that the call made and that holds only `run.lock` is deleted at the end.
  It deletes and counts only plain folders whose name has the form of a run id (`yyyyMMdd-HHmmss`, optional `-n`; R17), and only when `runs/<id>/job-result.json` exists.
  The folder of the run that just ended stays. `job-result.json` has the optional field `dir` for each scenario: the name of its result folder.
  `lint --session` reads the `*.lint.json` files of the scenario folders and the newest run folder that has a `job-result.json`, as the Names page does.
- **No history file.** The run folders are the history. The history of a step comes from the `job-result.json` files of the newest 20 run folders (`ScenarioViews`). An entry with `"stopped": true` gives no last status and no history value. `RunHistory` belongs to the matrix report.
- **Server (R-52).** `ui` starts the JDK `HttpServer` on `127.0.0.1` with a pool of 4 threads.
  `GET /api/v1/...` gives JSON. Another `GET` gives a file below `smoker/ui/static/` on the class path, or `index.html`, because the UI has client-side routes.
  The server starts one kind of process: the child `run --session` of `UiRuns` (WP-11). It keeps in memory: the token of this start (rule 6), that child (process, session id, run id), and the open event streams (`UiStreams`, at most 16, with two daemon threads). It keeps no other state of a run: the run folders hold it. `SessionList` reads `<home>/sessions.json` at each call (`entries`, `find`, `add`, `remove`),
  so a second `ui` process and a hand edit are seen. It reads the other files on each request too.
  The read has two steps. The bytes: each read error except `NoSuchFileException` (no permission on the file or the folder, a link into an unreadable folder, a loop, a lock) is tried again 3 times with 50 ms before each try (the limits of `Json.writeAtomic`),
  then `SessionList.ReadError` is thrown; nothing is moved or written, and the API gives 500 with `The session list cannot be read: ...` (no file path, no stack trace).
  A `NoSuchFileException` for a symbolic link (a link with a missing target) is a read error too, because a write would replace the link.
  The parse: strict UTF-8 (a byte order mark is allowed), then JSON; text that does not parse or decode is tried again in the same way; if it stays, the damaged-file rule applies (move aside, message, empty list), and a write follows only after the move.
  A file that is really absent gives an empty list at once only when the process never read a list there, else after the retries. Two processes that add at the same moment can lose one entry: there is no lock between processes.
- **User settings (WP-16, R-67).** `UiSettings` reads and writes `<home>/settings.json` (key `theme`: `system` (no key), `dark`, `light`; unknown keys stay; `Json.writeAtomic`). `UiApi` has the route `settings` (`GET`, `PUT`) and gives `theme()` to `UiServer` through `Handler.theme()`.
  `UiServer.staticFile` replaces `<html lang="en">` one time with `<html lang="en" data-theme="dark|light">` in `index.html`, so the page has the theme at the first paint. The setting is per user (home folder), not per session.
- **Run data with one read for each file (WP-16, R-68).** `RunViews.run`, `runScenario` and `runStep` have an overload with a `RunFiles.Reads`. `Reads` holds the first value (also null and the error of the reader) of each `job-result.json`, `run-result.json` and scenario file of one request.
  `SessionApprove.state`, `stepState` and `newState` read through the same object, so the list of a run with N scenarios reads each file one time. `RunDetail.Scenario` has `stepList`, `approve` and `notRun`; `notRun` is true when `error` equals `SuiteRunner.NOT_RUN`.
  The readers call the test hook `RunFiles.readHook`; `SessionDataRunsTest` counts the reads at the readers, so a call that bypasses `Reads` shows.
- **Client frame and routes (WP-16, R-69, R-72).** `Shell` renders the top bar (`AppBar`: wordmark, navigation, `SessionMenu`, `ThemeSwitch`, `RunControl`) and `main`. The breadcrumb, `TopBar` and `SessionTabs` do not exist any more.
  `router.tsx` has these routes: `sessions/new`, `sessions/:id` (the workplace, in the layout `SessionLayout`), below it `scenarios` (with `:key`, `:key/:stepId`, `:key/edit`), `names`, `runs`, `settings`, `record`, `runs/:runId` (with `:key`, `:key/:stepId`), and `*`.
  `Shell` holds the `LiveRunProvider` (`lib/liveRun.tsx`), which opens one `EventSource` for each session; a page reads it with `useLiveRun`. A page loads its data again by the rules of `lib/reload.ts`: the session or run changes, a move from another section of the top bar, a save, an approve or an undo. A change of `?tab=` loads nothing.
  The theme is not in the browser: `ThemeSwitch` sends `PUT /api/v1/settings` and the server keeps the value. The token stays in `localStorage` (key `smoker.token`, WP-11).
- **Start and stop (WP-11, R-54, R-56).** `UiRuns` implements `SessionRuns.Running`. `start` is synchronized: it checks the one-run rule, makes `runs/<id>/` and starts the child through a `Starter`
  (`UiRuns.PROCESS`: `ProcessBuilder`, no shell, stdout and stderr appended to `cli-output.log`, stdin closed). A daemon thread waits for the end of the child and clears it. `active()` and `is(folder)` do not take the lock of `start`.
  `is` is true for the folder of the live child before the child has `run.lock`, and for each folder whose lock another process holds. `active()` also tests the newest folder with a run id name in `runs/` of each listed session (a folder such as `old` is skipped); a read error of the session list goes out as an error, a single damaged or missing session is skipped. The name of the session is read at each question.
  `stop` takes the `runs` folder (no right `session.json` needed) and makes `stop-request` for a run that `is`; a run that ended meanwhile gives `Refused`. Tests use a `Starter` with a fake `Process`. `UiApi` has the two POST routes and maps `UiRuns.Refused` to 409 and `UiRuns.StartFailed` to 500. `SessionData.detail` gets the `run` part.
- **Event stream (WP-11, R-55).** `GET .../runs/{runId}/events` gives a `UiApi.Response` with a `UiStreams.Source` (`SessionLive.state` and `UiRuns.is`). `UiServer` sends the headers (chunked), adds the response body to `UiStreams` and returns
  without a close of the exchange. The JDK server permits the later writes of another thread (tested on JDK 8, 21 and 27). A refused stream gets 503.
  One daemon thread serves all streams: it makes a round each 100 ms and serves each stream whose period passed (a run 500 ms, a recording 100 ms, WP-13), and a new stream at once. It waits without a time limit when no stream is open. It asks `running()` before `state()`, so the last `state` before `end` is the final one.
  Each stream reads its own state. An exception of one source or a write error ends that stream only.
  A write to a client that does not read blocks (seen on JDK 8 and 21). A second daemon thread, the guard, interrupts a write after 5 s: the interrupt closes the channel of that client. The guard interrupts only inside a write or a close of a stream, never a file read.
  `UiServer.stop` closes the streams first.
- **Writes of the server (WP-12, R-59 to R-62).** The server writes files of a session only on a request of the user: `POST`, `PUT` or (F-38) `DELETE`.
  It writes only these files: a scenario file that `ScenarioViews.keyedFiles` gives for the key of the address, the golden file beside it,
  the baseline file of `session.json`, and the undo store. Since F-38 also the lint and record log files of that scenario, a scenario file of a new name in the same folder, and the suite file. The key selects an entry of a map; it is never a part of a path.
  Each write request holds the lock `changes` of `UiApi` from its first read to its last write. `POST .../runs` takes the same lock for its check and its start.
  - `SessionWrite.noRun` refuses with 409 `<area>: a run of this session is in progress` (`UiRuns.sessionRunning`: a held `run.lock` in a run folder of the session, or the live child of this server for the session). A run that starts from the command line during a write is not prevented.
  - `Approve` (from `Main.approve`; the command is `ApproveCommand`) writes the golden file from a run. The CLI and the server call it; the output of `approve` did not change. The server path writes only the steps that need an approve.
  - `SessionApprove` gives the approve state of the pages (`open`, `done`, `none`, `refused`) and the server approve with the refusals in sequence: a run in progress, no usable result, a newer run, a scenario file newer than `startedAt`, another `compare` mode.
  - `SessionScenarioEdit` gives the editor data (the version is the SHA-256 of the file bytes), the component list from a golden or a run snapshot, and the save: a new tree from the tree of the file (unknown fields stay), new ids, `ScenarioCheck`, the golden rule, a dry run. It writes the golden file first, then the scenario file.
  - `ScenarioCheck` (`smoker-core`, `smoker.core.io`) checks a new tree: the whole scenario, and the action table for new and changed steps only. When it finds no problem, it applies the rules of the file reader (`ScenarioFiles.scenarioOf`, the code of `readScenario`), so a save never writes a file that `run` refuses.
  - `SessionBaseline` writes `LintBaseline.write` from `Lint.loadSessionStrict` (a read error writes nothing). The bytes equal the file of `lint --session --write-baseline`.
  - `SessionUndo` is the undo store: `<home>/undo/<session id>/<slot>/` with `change.json` and the bytes of each file before the change. A slot is one scenario or `baseline` and holds the last change only.
    `begin` copies the bytes before the first write, `commit` replaces the old slot, `rollback` puts back the files after a failed write. An undo refuses when a file does not have the SHA-256 after the change. `info` and `undo` get the files of the address (`scenarioFiles`, `baselineFiles`); a slot that names another file counts as empty. `forget` deletes the store of a session id (`DELETE` of a session, a new list entry). The store is not in the session folder, so Git does not see it. The CLI does not read it.
  - `SessionIgnore` (F-35, R-79, route `POST .../runs/{runId}/scenarios/{key}/ignore`) adds one attribute of one component to `ignore.fields` of the scenario file, from a difference of a run. It writes only the scenario file, never the golden file.
    The refusals in their sequence: a wrong `attribute` or `path` (400 with `field`); a run in progress, a recording in progress (409); no scenario file for the key (404); `SessionApprove.staleReason` with `checkFileTime` false (an unknown run id gives 404 `no run <id>`; 409: no result for the scenario in the run, a newer run of the scenario); a damaged file (409); a rule that exists (200, `added` false, no write); a `ScenarioCheck` problem (400, prefix `ignore: `).
    `checkFileTime` false lets a second click on the same run write after the first one. The undo slot is the slot of the scenario, with the change `ignore` and the scenario file only.
    `RunViews.runStep` gives `canIgnore` with the same rules (no run, no recording, `staleReason` without the file time); the page shows the button from it, not from the approve state.
  - `SessionScenarioSkip` (F-38, R-88, route `PUT .../scenarios/{key}/skip`) sets or removes the root `skip` and sets `skipReason` in the tree of the file. Each other field stays. It checks `ScenarioCheck` and the reset rule, and uses the undo slot of the scenario.
  - `SessionScenarioFiles` (F-38, R-92; routes `DELETE .../scenarios/{key}`, `POST .../rename`, `POST .../duplicate`, `POST .../scenario-files/undo`) moves, copies or deletes the scenario file, its golden, lint and record log files, and changes the file entry of the suite (a folder entry does not change). The suite is written with `Json.writeAtomic`.
    Each operation replaces the slot `SessionUndo.FILES_SLOT` (`scenarios`) of the session. The slot holds each file of the old and the new key, also an absent one, so a file of the new key that comes later makes the undo refuse. `Pending.putBack` puts back each file after a failure; a file that it cannot put back keeps its old bytes in `<slot>.kept-<ms>/` with `kept.json` (only `forget` deletes it). Delete and rename also drop the scenario slot of the old key.
    The slot can name only files in the session folder, the folder of the suite and the folder of each scenario (`slotFiles`), so delete and rename refuse a scenario file outside the session folder and the folder of the suite.
  - Each file is written with `Json.writeAtomic` (`ScenarioFiles.writeGoldenAtomic` for the golden file). The recorder keeps its own write.
  The agent did not change in WP-12. Tests: the unit tests of each class, and `SelfTestIT#uiApprovesEditsAndWritesTheBaseline` with the demo application.
- **Record from the UI (WP-13, R-63 to R-66).** Design: `docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md`.
  - The channel is files in `<session>/record/`, one folder for each session, with its own `.gitignore` (`*`). Each file has one writer: `record.lock`, `record.json`, `agent.cfg`, `record-result.json` and the logs (the CLI);
    `draft/` (the CLI copies the scenario at the start, then the agent saves into it); `events.jsonl` (the agent); `commands.jsonl`, `stop-request`, `saved.json` and `cli-output.log` (the server).
    A reader uses only the bytes up to the last line end and opens a file only for the time of one read (`JsonLines`). A recording is in progress while a process holds the lock of `record.lock`.
  - `RecordSession` (`record --session`) clears the folder of an earlier recording, copies the scenario and its golden file to `draft/`, runs `before` (`SuiteCommands`), starts the application with
    `-javaagent:<agent jar>=config=<record>/agent.cfg` (`mode=record`, `controlDir`, `stopFile`), waits for its end without a time limit, runs `after` and writes `record-result.json`. It writes no file of the session outside `record/`.
    It looks for `stop-request` before each `before` command, before the start and each 500 ms; 3 times `stopTimeoutMs` after it saw the file, it stops the application with force.
  - The agent: with `controlDir` it shows no toolbar. `RecorderControl` is the `Recorder.Listener` (section 6). The events are full topics (`hello`, `phase`, `mode`, `steps`, `status`, `hover`, `picked`, `answer`, `alive`);
    a reader keeps the last event of each topic and each `answer` by its `id`. No control thread waits for the EDT, so a modal dialog of the application does not block a command, and a hang of the EDT shows as `alive` with `edt` false.
  - `UiRecord` starts the child (`ProcessBuilder`, no shell, output to `record/cli-output.log`) under the lock `changes`, after the rule "one application at a time": no run in progress, no live record child, no listed session with a held `record.lock`.
    A command gets a new `id`, a line in `commands.jsonl`, and waits at most 2 s for its `answer` (a save: 30 s). The server does not stop the child when it ends: the recording goes on, and a new `ui` reads the folder again (R-66).
  - `SessionRecord` folds the events to the state of the page (`GET .../record`, the stream with a period of 100 ms). `unsaved` is false only when the session has the present state of the recorder: the `saveId` of the last `steps` event equals the `saveId` of `saved.json`.
  - The save (R-65) is the one write of the server during a recording: it sends `save`, then under the lock `changes` it reads the draft with the readers of the tool, copies the old scenario and golden file to the undo store (slot of the scenario), writes the scenario, golden and lint files atomically and writes `saved.json`.
    A new scenario goes into the first folder entry of the suite; the server does not write the suite file. While a recording of the session is in progress, every other write of WP-12 gives 409 `<area>: a recording of this session is in progress`.
  - Tests: the unit tests of each class, and `SelfTestIT#uiRecordsAScenarioAndItsRunPasses` with the demo application and its test input (`-Ddemo.inputFile`).
- **Shared machine (WP-14, R-73 to R-77).** Design: `docs/superpowers/specs/2026-12-06-wp-14-shared-machine-design.md`.
  - The rule "one application at a time" is a lock of the machine, not of the server: the exclusive lock on `<home>/machine.lock` (`MachineLock.take`). `run --session` takes it after the check of the options, the suite file and the build, and before it makes the run id; `record --session` takes it after the check of the options and before it clears `record/`.
    Both release it at the end of the process; the operating system frees it after a kill. `run.lock` and `record.lock` stay: they tell the server what operates. `run --suite`, `run --scenarios` and `record` without `--session` take no lock.
    A command tries the lock for 2000 ms (the server tests the lock with a shared lock for a moment). A lock that stays held gives exit code 3 (`RunSuiteCommand.EXIT_BUSY`), no run folder and no change of `record/`.
  - `--wait <s>` (only `run --session`, not with `--run-id`): after the window the command writes two files in `<home>/wait/`, `wait-<token>.json` (session, origin, build, `since`, `limitS`; one atomic write) and `wait-<token>.lock` (held while it waits), and tries the lock two times each second.
    `MachineLock.waiting` counts a json file only when its lock is held; a command that gets the machine deletes the pairs whose lock is free (`sweep`). The server deletes nothing. Two files, because a mandatory lock on Windows can block a read of a locked file (not tested).
  - The server: `UiRuns` and `UiRecord` take the home folder of `ui` (`UiRuns.home()`) and start the child with `--home <home>`; the run child also gets `--origin ui`, and both get `--build <path>` when the request names a build of the list. The browser sends only the name; `SessionBuild.forRequest` makes the path or throws `UiRecord.Invalid` (400, field `build`).
    `runPart` and `recordPart` get the reason `machine` (a held machine lock that no listed run or recording explains) after `active` and `activeRecord`/`activeRun`, and the session detail gets `run.waiting` from `MachineLock.waiting`. A `POST` answers 201 before the child holds the lock; if a command line job wins, the child ends with exit code 3 (README "Shared machine").
  - The suite: `SuiteFile` replaces the token `{build}` in `app`, `workDir`, the `command` of `before`, `reset` and `after`, and `agentConfig.log` (`applyBuild`); a reader without a build (`lint --session`, `approve`, the server data views) keeps the token as text. `SessionFile` has `build.default` and `build.dir`.
  - Results: `job-result.json` and `job-progress.json` have `origin` and `build`; `record.json` has `build`. `run --session` writes a first `job-progress.json` before the first `before` command, so the server knows both from the start. `--copy-to` (`SessionRuns.copyRun`) copies `runs/<id>/` after the prune, without `run.lock` and `stop-request`, under the machine lock.
  - The pages read `run.waiting` through the session detail; while `Run all` is not free for a reason that can end by itself, `SessionLayout` reads the detail again each 4 s.
  - Not covered: two home folders are two locks; an application that lives after a killed CLI process (WP-13, M-4); a run or a recording without `--session`.
  - Tests: the unit tests of each class, Vitest, and `SelfTestIT#aJobWaitsForTheMachineAndUsesItsBuild` with the demo application.
- **Paths outside ASCII (F-36, R-86, R-87).**
  - The server gives each child its arguments through `UiRuns.childCommand`: with a character outside U+0020 to U+007E in one argument, the child gets `--encoded-args` first and each argument in the ASCII form. `Main.main` decodes them before it reads the command. The rule is the same on each OS, so a macOS test runs the code of Windows.
  - `AppLaunch.start` and `AgentCall.call` give the agent `AgentCall.argument(file)`. The agent (`AgentConfig.fromArgs`) takes `config=<file>` or `configEncoded=<text>`; a wrong text ends with `[smoker] fatal: configEncoded: not in the encoded form: <text>`.
  - The CLI tests the agent jar path against the code page before it starts a process (`CodePage.agentJarProblem`; exit code 2, the server 409), warns for a word of a user command that the code page cannot carry (`CodePage`, `SuiteCommands`, `AppLaunch.appCommand`), and refuses an attach argument over 1000 bytes in the code page.
  - Not covered: the options that the user gives to `java.exe` (the launcher loses the character first; three ways out in the README), the agent jar path and the class path (the code page must carry them), a native program that a user command starts.
  - Tests: `ArgCodeTest`, `AgentConfigTest`, `AgentOptionTest`, `AgentCallTest`, `AttachTest`, `EncodedArgsChildTest`, `UiRunsTest`, `UiRecordTest`, `UiAppTest`, `CodePageTest`, `MainTest`, `SuiteCommandsTest` and `SelfTestIT#aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi`. Windows CI run 48282328195 failed in three test defects (fixed in the fix wave of the final review); run 48286068626 (head 36a5a43) passes in both jobs, with IT 28.
- **The running application (WP-15, R-80 to R-85).**
  - The folder `<home>/app/` holds `app.lock` (the agent in the application holds an exclusive lock; no content), `app.json` (the record: `kind` `started` or `connected`, `session`, `pid`, `pidStarted`, `launcher`, `since`, `agentJar`, `build`, `suite`, `background`), `app-output.log`, `agent.cfg` and `ack.json`. The commands write it; the server writes no record and deletes nothing there (it makes the folder and the log of its child).
    The state comes from two facts: `app.json` and the lock. A file with a held lock is a running application. A file with a free lock is an ended application: the next command that takes the machine lock runs the clean-up (`after` commands, background processes, delete `app.json`).
    No file and a held lock is `HELD_NO_RECORD` (decision of the owner, 2026-12-09): the machine is busy for a fresh job, no clean-up runs, and `app start` and `app connect` refuse. The way out is to end the application, or `app disconnect --pid <n> --agent <jar>` (the agent leaves; the command waits 2 s for the free lock). The server state is `held`.
  - The machine rule: after `machine.lock`, `MachineLock.take` tests `app.lock`. A held lock gives exit code 3 (`the machine is busy: an application is running`), or the wait of WP-14 with `--wait`. Only a job with `--running` of the owning session and the commands `app close`, `app disconnect` and `app restart` pass.
  - The agent takes a call through `agentmain` (the attach path, `app connect`) or through `premain` (`app start`). The call is a configuration file that the JVM names (the option of `-javaagent` or the argument of `loadAgent`), and the answer is a file. The modes are `idle`, `leave`, `stop`, and a job with `stay`. The agent opens no socket and reads no path from a control file.
  - A job (`run --session --running`, `record --session --running`) starts no process. It makes one attach call for each launch list. The agent runs the reset step in place of the start, with no retry in a new JVM, and goes idle at the end. `job-result.json` and `record.json` have the field `application`.
  - The tool never ends an application that the user started, except in `app restart` (a request of the user). The force stop of `app close` and `app restart` uses `ProcessIds` only. The wait for the free lock after the stop call is at most 3 x `stopTimeoutMs` and at most 30 s (decision of the owner, 2026-12-08).
  - The server (`UiApp`): `GET /api/v1/app`, `GET /api/v1/app/processes`, and the requests `app/start`, `app/connect`, `app/close`, `app/disconnect`, `app/restart`. Each request that changes the state starts one child `app <sub>`. The browser names a process by an id of the list of the server.
  - Tests: `AgentStateTest`, `AckTest`, `StayPlayTest`, `StayRecordTest`, `AppCommandTest`, `AttachTest`, `ProcessIdsTest`, `RunningAppTest`, `UiAppTest`, the Vitest tests of the pages, and `SelfTestIT#aRunningApplicationServesJobsAndHoldsTheMachine` on macOS. Not tested: Windows, a real Swing product (the Windows check is `docs/wp-15-windows-check.md`, not yet run).
- **Protection.**
  1. `Host` is `127.0.0.1:<port>` or `localhost:<port>`.
  2. A request that is not `GET` has `Content-Type: application/json`. Its `Origin` is `http://127.0.0.1:<port>` or `http://localhost:<port>`.
  3. Only `.png` files below `runs/` of a listed session come out as files.
  4. `POST /sessions` writes into an empty or a missing folder. It can also add a folder that has `session.json` or `suite.json`. It overwrites no file.
  5. Each response has `X-Content-Type-Options: nosniff`. API responses have `Cache-Control: no-store`.
  6. A request below `/api/` has the token of this start (WP-11, R-57): the header `X-Smoker-Token`, or for a `GET` the query parameter `token`. Else the answer is 401 `ui: token needed`.
     The check comes after rules 1 and 2 (status 403) and before the route. The token is 32 hexadecimal characters from `SecureRandom`; the comparison is `MessageDigest.isEqual`. Static files need no token. Each response has `Referrer-Policy: no-referrer`.

  There is no login. The server answers on the local address only. Another user of the same PC can reach the port,
  but each API request needs the start token (WP-11, R-57; header `X-Smoker-Token`; 401 without it).
  A client that has the token can change the `app` command of a session and start it (WP-11), so the token is as strong as a login of the PC user for this. Another user of the PC without the token gets 401 (from the code; no test shows this chain). Details and tests: README section "Web UI".
- **New empty session.** `SuiteFile.read` throws `SuiteFile.NoScenario` (a subclass of `IllegalArgumentException`, same text) when the suite file is right and names no scenario.
  `SessionData.summary` then keeps the state `invalid` and sets `noScenario` to true. The UI shows a hint for this case and an alert for each other `invalid` state.
- **Shown command (R16).** `SessionList.runCommand` gives an empty text when a path has a character that a shell can change inside double quotes (`SessionList.shellSafe`).
  The UI keeps the same rule in `lib/shell.ts` for the record hint of the Scenarios page.
- **UI (R-53).** One API module (`api.ts`) is the only place that calls the server. A later central page can then use another data source.
  Each route has a loader. The files of the session folder are the only source of data.
  The UI shows no password. The snapshot files hold `***` (F-19), and the Names page hides the text of a password entry.
- **Build.** The module `smoker-ui` runs `frontend-maven-plugin` 2.0.2 (Node.js v26.13.1, `npm ci`, `npm run build`). It needs JDK 17 or later for Maven. README section "Build".

## 3d. Failure triage tool (WP-17, experiment)

`smoker-triage/` is a TypeScript tool outside the Maven build and outside the two jars. It reads a finished run folder, the session folder and the product source, and writes only under its `--out` folder (seen in the home round of 2026-12-14; report `docs/wp-17-triage-experiment-report.md`).
A run folder is in a session when its parent is `runs` and the folder above it has `session.json`; the suite file is the field `suite` of `session.json`.
It calls a model through the Claude Agent SDK. The wrapper makes a case file from the JSON files of the run with no model, then limits the agent to `Read`, `Grep` and `Glob` in three roots with a `PreToolUse` hook.
The SDK keeps no session on the disk (`persistSession: false`) and loads no auto memory (`CLAUDE_CODE_DISABLE_AUTO_MEMORY=1`). Before the first call the tool writes the model endpoint. `--max-cost` limits the cost of each call.
It checks each quote of the answer against the files. An answer without a verified quote gets no class and no action. It changes no Java module and no file of a session. Details: `smoker-triage/README.md` and the design `docs/superpowers/specs/2026-12-13-wp-17-triage-agent-design.md`.

## 4. Observing logs inside OSGi (R-10, R-15)

| Source | Mechanism | Reaches Logback-in-a-bundle? |
|---|---|---|
| Log files | `LogTailer`: tail from the current end (a new file from 0), rotation-aware (the size shrinks, or the first 64 bytes change, F-48), `drain()` reads to the end before each step closes; `EventJoiner` and `FailRule` make the hits | **Yes** — primary mechanism |
| Uncaught exceptions | `Thread.setDefaultUncaughtExceptionHandler` + `sun.awt.exception.handler` (Java 8 EDT) | n/a |
| stdout, stderr | `ConsoleTee` on `System.out` and `System.err` | catches `printStackTrace()` and Equinox console errors (F-22) |
| java.util.logging | root `Handler`: level ≥ `failLevel` or a thrown exception | only JUL users |
| Phase 2: in-JVM Logback events | fragment bundle `Fragment-Host: ch.qos.logback.classic` with an `AppenderBase` that pushes `(level, logger, message)` into a `java.util.function.Consumer<String>` stored in `System.getProperties()` (bootstrap-visible type, no class sharing needed); configured in `logback.xml` | Yes, with the fragment deployed in the test product |

Tailing is enough for a smoke tester and keeps the agent free of any classloader coupling; phase 2 adds
sub-second attribution and MDC fields if needed.

## 5. Locators and snapshots

- `Locators.resolve(Component)` → `#name` when `setName()` was called (auto names like `null.contentPane`,
  `OptionPane.button`, `frame0` are rejected) else `[window] Class('text')[index]` + window-relative x/y.
- Menu items are reached through `JMenu.getMenuComponents()` even while the popup is closed; popup items
  (combo lists, context menus) resolve their window through `JPopupMenu.getInvoker()`.
- `Locators.find` counts the index of an unnamed locator inside one window, as `resolve` does (F-40). `candidates` gives one
  component for each window with the title, the front window first.
- `Locators.isSmokerUi` finds the windows of the tool, with their popups and tool tips (F-46).
- `SnapshotTaker` walks only visible components and skips LAF internals (`javax.swing.plaf.*`, combo arrow buttons,
  scroll-bar buttons, table-header internals) so Metal-on-Linux and Windows-LAF goldens agree.
- Paths: `[Title]/#orders.table`, `[#orders.frame]/#orders.panel/JButton[0]` (WP-02 design, section 4.2); `IgnoreRules.paths` are regexes on this string.
- Locator lint: every visible interactive component without a name is listed in `RunResult.unnamedComponents`.
- Lint with proposals (WP-09): `SnapshotTaker` collects a `LintEntry` per component without a real name. The player
  writes them into `RunResult.lint`. The recorder writes them into `<scenario>.lint.json` (`LintFile`) at each save,
  with one more snapshot at the save. `lint --run` reads both files.

## 6. Recorder (R-20, R-26)

`Recorder` is an `AWTEventListener` (mouse, key, focus). Mapping:

| User does | Recorded |
|---|---|
| clicks button / menu / menu item | `CLICK #name` |
| types in a text component, leaves it (or presses ENTER) | `SET_TEXT #name = "…"` (diffed on focus loss, or at a press on the toolbar, which takes no focus) |
| picks a combo item, tab | `SELECT #name = value/index` (read back after Swing processed the click). A combo item: at the release, because the popup closes and no `MOUSE_CLICKED` comes (F-32). The arrow gives no step |
| selects list items, table rows or tree nodes (click, Shift-click, Ctrl-click, drag) | `SELECT #name` at the release, when the selection differs from the one before the press or a single plain click is on a row: one item `value` (tree: `path`), more `values` (tree: `paths`) with the lead last; with Shift, Ctrl or Command it changes the last `SELECT` of the same component (F-37) |
| moves the selection of a list, table or tree with a key (arrows, Home, End, Page Up/Down, Space, Ctrl+A, a letter) | `SELECT #name` at the release of the key, not a `KEY` step; keys that follow each other change the step of the earlier keys, and a click before them keeps its own step (F-37) |
| types in an editable combo box, leaves it | `SET_TEXT` on the combo box, not on its inner field. The replay commits the text (F-32) |
| closes a dialog, or a frame while another frame shows | `CLOSE_WINDOW` (F-33). A close by application code gives no step: `Recorder.sentByTheQueue` reads the call stack |
| double-click, or right-click, with a place (tree node, table cell, list row) | `CLICK #name` with `count` 2 or `button` 3 and `path`, or `row` and `column` |
| clicks a table header | `CLICK #table` with `column` and no `row` |
| ends a table cell edit with a new value | `SET_CELL #name` with `row`, `column` and `value` (`CellEditTracker`); no golden at record time; Enter or Tab that moves the selection adds `KEY` |
| changes a `JSpinner` value | `SET_TEXT #name = "…"` |
| ENTER / ESC / TAB / DELETE / F-keys / Ctrl+… | `KEY value` (VK name, modifiers) |

The recorder takes the golden snapshot of a step at the first input of the next step (F-21), before that input changes the UI.
If no input comes, a background thread takes it when the UI is quiet.
A recorded `SET_CELL` gets no golden: the input that ends the edit acts first. It shows `no golden: run and approve`.
Save writes the scenario and the golden file `<scenario>.golden.json` (the recording run defines v1 of the golden). `RecorderToolbar` (named `smoker.toolbar`, always-on-top, not focusable) offers
Record/Pause, Pick (hover → red border + locator + "unnamed" warning), Rename, Delete, Save, `Group...`, `Up` and `Down`.
A preview pane shows the changes of the golden of the selected step. `Places` finds the place of a click (tree path, table cell,
list row) for the recorder and for replay. `CellEditTracker` watches the cell edits of a `JTable` and gives `SET_CELL`. Everything named
`smoker.*` is excluded from recording and snapshots.

The recorder has two controls (WP-13). Without the key `controlDir`, `RecorderToolbar` controls it, as above. With `controlDir` (a session recording, section 3c), `RecorderControl` controls it from the browser and the
application shows no window of the tool. Both use the same `Recorder`, `PickHighlight` and the select mode of `WaitForPicker` (through the interface `WaitForPicker.Host`), so the same input gives the same steps and goldens.
Differences of the control: each command except `preview` first ends the open text input while the recorder records (as each press on the toolbar does); text set while the recorder is paused or while the form of `Wait for…` is open gives no step (C-1); after the select click of `Wait for…` it sends `picked` and opens no dialog,
and the recorder stays paused until `addWaitFor` or the cancel; the golden mark `pending` shows only while the recorder waits for the snapshot.

## 7. Run matrix and environment facts

| Dimension | Note |
|---|---|
| JRE 8 vs 9+ | `--release 8`; no `sun.*` except the legacy EDT handler property; `Process.waitFor(timeout)` is Java 8 |
| Windows runner | the documented setup is an interactive session. Screenshots use no `Robot` (F-27). Session 0 is not tested |
| Linux runner | `xvfb-run -a`; Metal LAF; no window manager → OS focus is absent, `KEY` actions target the front window's last focus owner or root pane (default button / ESC bindings still fire) |
| macOS | works; `com.apple.laf.*` internals excluded from snapshots |
| HiDPI | irrelevant to the oracle; screenshots differ, by design not compared |

## 8. Roadmap

| Phase | Item | Req |
|---|---|---|
| 1 | Robot fallback for native `FileDialog`/OS prompts (`type: "ROBOT_CLICK"` with screen-relative coords) | R-31 |
| 1 | `approve --diff` interactive promotion in the HTML report (checkbox per difference → patch file) | R-33 |
| 1 | Matrix labels (`--label jre8-win`) merged into one report; run history JSON for flakiness (done in WP-07, code complete) | R-41, R-42 |
| 2 | Logback fragment bridge | R-15 |
| 2 | Hints API jar: `Smoker.markDynamic(component)`, `Smoker.busy()/idle()` for long async work | R-05 |
| 2 | Screenshot oracle with tolerance (opt-in per step) | R-24 |
| 3 | Recorder: inline rename, snapshot preview tree (grouping and the golden preview are done in WP-06) | R-26 |
