# WP-15 Web UI, Part 6: The Running Application Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A run and a recording can use an application that is already up, so the user pays the slow start one time: the tool starts an application that stays (`Start`), or loads the agent into one that the user started (`Connect…`).

**Architecture:** The agent learns one new state, *idle*: it holds an exclusive lock on `<home>/app/app.lock` and has nothing else in the JVM. Each job in the running application is one attach call of the JVM (`agentmain`) with a configuration file; at the end of the job the agent removes all that it installed and goes idle again. The CLI gets the command `app` (start, connect, close, disconnect, restart, list) and the option `--running` on `run --session` and `record --session`; the machine lock of WP-14 gets a second test, so a running application holds the machine. The server starts the `app` commands as children and the pages get one application line.

**Tech Stack:** Java 8 source level, Maven on JDK 17 or later, JUnit 4, relocated Gson (`smoker.core.io.Json`), `java.nio.channels.FileLock`, the module `jdk.attach` through reflection, `ProcessHandle` through reflection. Front end as in WP-16: React 19, TypeScript, React Router (data mode), Vitest.

**Spec:** `docs/superpowers/specs/2026-12-08-wp-15-running-application-design.md` (approved by the owner on 2026-12-08). Base: the WP-11, WP-13, WP-14 and WP-16 designs that it names. The spec wins where this plan and the spec differ. Each "spec N" below is a section of it.

## Global Constraints

- Java 8 source level in all Java code: no `var`, `List.of`, `String.isBlank`, `Files.readString`. JSON only through `smoker.core.io.Json`.
- No new runtime dependency in the agent jar or the CLI jar. No new npm package. No bytecode instrumentation.
- The package `com.sun.tools.attach` and the class `ProcessHandle` are not in the `--release 8` API: call them through reflection only. `import com.sun.tools.attach.*` does not compile.
- All case conversion uses `Locale.ROOT`. All new CLI, agent and server texts are ASCII.
- Each Swing access goes through the EDT. `agentmain` and each thread that takes a call never wait for the EDT and never load an AWT class in the modes `idle`, `leave` and `stop`.
- The agent gets no socket. It reads each path from the configuration file that the JVM names (`-javaagent` option or attach argument), never from a control file.
- A fresh job (no key `stay`, no `--running`) keeps its behavior: its start, its stop stages, its result fields. The present tests pass without a change of their assertions. The one permitted exception is a test that asserts the old leak (a listener that stays after `Recorder.close()`).
- The tool never ends an application that the user started, except in `app restart`. The tool never kills a process for a time limit of a job in the running application.
- A browser request names a process by a process id of the present list of the server, and a build by a name of the build list.
- The server starts a child process only on a request of the user. The server writes nothing in `<home>/app/` and deletes nothing there.
- A file that holds data and a file that holds a lock are two files (the Java lock is mandatory on Windows).
- The Java of the tool for these functions is a JDK 17 or later. The tool tests for the module `jdk.attach`, not for a version number. The applications under test are on JRE 8.
- The pages use the present components and the tokens of `DESIGN.md`. No UI component library. Each UI task (Tasks 12 and 13): load the `impeccable` skill before the first UI code, and give it `DESIGN.md` and `.impeccable/surfaces/smoker-ui-src-main-frontend.md`.
- Documents in Simplified Technical English. When a task adds an option, a key, a field, an API path, a file or a rule that a user sees, it updates `README.md` in the same commit. State only facts that a build, a test or a run showed; mark each other fact as "not tested".
- Branch `wp-15-running-application`. Commit messages start with `WP-15:` and name the requirement (R-80 to R-85). Never `git add -A`. The repository config sets the noreply author address; do not change it.
- One Maven build at a time, in the foreground only, with the prefix `caffeinate -d` on macOS. Do not type into the demo windows while the integration tests run.
- Focused Java run: `mvn -B -pl smoker-agent -am test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false` (or `-pl smoker-cli`). Focused UI run: `npm test -- <file>` in `smoker-ui/src/main/frontend`.
- After each task that changes `smoker-agent` or `smoker-core` (Tasks 1 to 4, 9): `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`.

## Review Focus

1. A home folder whose path has a blank and a non-ASCII character (`C:\Users\Çağrı Ö\.smoker`): the attach argument `config=<home>/app/agent.cfg` reaches the agent whole, and the agent locks `app.lock` there (Task 5 `theArgumentKeepsABlankAndANonAsciiCharacter`, Task 14 uses such a home in the integration test).
2. An old answer file, or an answer that comes late: the caller never reads the answer of an earlier call, and a call whose answer comes after the limit is a failure with the text `no answer of the agent in <n> s` (Task 5 `anOldAnswerFileIsNotRead`, `aLateAnswerIsAFailure`).
3. A damaged or half-written `app.json`, or a foreign file in `<home>/app/`: the state is `running` without a session when the lock is held and `ended` when it is free; no command and no request gives a stack trace or a 500 (Task 6 `aDamagedRecord…`, Task 11 `aDamagedRecordGivesNo500`).
4. The process id of the record now names another process (the application ended, and Windows gave its id to a new process): a force stop of `app close` and `app restart` does not stop it (Task 7 `forceDoesNotStopAProcessThatStartedAfterSince`).
5. The user closes the window of the application in the middle of a job in the running application, so the JVM ends: the job ends within 2 s with `the application ended`, not at its time limit, and the next command runs the clean-up (Task 9 `theApplicationEndsDuringTheJob`, Task 10 `theApplicationEndsDuringTheRecording`, Task 14 step 11).

## Names and shapes that more than one task uses

**Files of `<home>/app/`** (spec 5.1): `app.lock`, `app.json`, `app-output.log`, `agent.cfg`, `ack.json`, `cli-output.log`. In a run folder: `agent-<k>.cfg`, `ack-<k>.json`, `agent-end-<k>`. In the record folder: `agent.cfg`, `ack.json`, `agent-end`.

**Agent keys** (spec 6.1): `mode=idle|leave|stop|play|record`, `appLock=<file>`, `ack=<file>`, `agentId=<64 hex>`, `stay=true`, `endFile=<file>`.

**Answer file** (spec 6.2), one JSON object: `ok` (boolean), `state` (`idle` or `job`), `agentId`, `java`, `pid` (number), `error` (text, only with `ok` false).

**Limits:** answer of `premain` 60 s; answer of an attach call 10 s; machine try window 2000 ms (WP-14); poll of `endFile` and of `app.lock` 250 ms; page poll 4000 ms; process name 200 characters; process list at most 100.

**Exit codes:** 0; 2 (refused, failed, wrong option); `Main.EXIT_BUSY` = 3 (the machine is busy).

**Texts** (exact; `<…>` is a value; `record` in place of `run` where the command is `record`):

| Case | Where | Exit or status | Text |
|---|---|---|---|
| no module `jdk.attach` | CLI | 2 | `app: this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)` |
| machine lock held | CLI | 3 | `app: the machine is busy` |
| a running application of another owner | CLI | 3 | `<command>: the machine is busy: an application is running (<session folder>)` |
| `--running`, no running application of the session | CLI | 2 | `run: no running application of this session` |
| `--running` with `--build` | CLI | 2 | `run: --build cannot be used with --running` |
| `--running` without `--session` | CLI | 2 | `run: --running needs --session` |
| process id not in the list | CLI | 2 | `app: no Java process <n> of this user` |
| headless application | CLI | 2 | `app: the process <n> is headless` |
| `app close` on a connected application | CLI | 2 | `app: the application is connected. Use app disconnect.` |
| `app disconnect` on a started application | CLI | 2 | `app: the tool started the application. Use app close.` |
| no answer of the agent | CLI | 2 | `app: no answer of the agent in <n> s` |
| `app disconnect`, no answer, lock held (record stays) | CLI | 2 | `app: the agent did not answer; the application keeps the lock and the record stays. End the application, or run app disconnect again.` |
| `app disconnect`, no answer, lock free (record deleted) | CLI | 2 | `app: the agent did not answer; the application keeps the lock until it ends` |
| a lock is held and there is no record (busy text of each fresh job) | CLI | 3 | `<command>: the machine is busy: an application is running (no record of its session)` |
| `app start` or `app connect`, a lock without a record (second line) | CLI | 3 | `app: an application holds the application lock and has no record. End that application, or leave it with: app disconnect --pid <pid> --agent <agent jar>` |
| `app close`, `app restart`, `app disconnect` without `--pid`, a lock without a record | CLI | 2 | the same line |
| `app disconnect --pid`, the lock is still held 2 s after the answer | CLI | 2 | `app: the process <n> does not hold the application lock; the lock is still held` |
| `app disconnect --pid` with a record | CLI | 2 | `app: --pid is only for an application that has no record` |
| `app connect`, the record cannot be written | CLI | 2 | `app: cannot write the record of the application: <reason>; the agent left the application` or `...; the agent did not answer to leave; it keeps the lock until that process ends` |
| server, a request `app` while a lock is held without a record | server | 409 | `app: an application holds the application lock and has no record` |
| server, `run` or `record` while a lock is held without a record | server | 409 | `run: an application holds the application lock and has no record` (`record:`) |
| `app close` or `app restart`, the lock is still held after the force | CLI | 2 | `app: the application did not end` |
| `app connect`, the answer names another pid than `--pid` | CLI | 2 | `app: the agent answered for the process <a>, not for the process <n>` |
| `app start`, the answer names a process that is not the launcher or its descendant | CLI | 2 | `app: the application did not start: the agent answered for the process <n>, which is not the application that was started; the agent of the process <n> left the application` (or `...did not answer to leave; it keeps the lock until that process ends`) |
| `idle` for a second lock file | agent | ack `ok` false | `the application lock is held for another lock file: <path>` |
| the `agentJar` of the record is no file | CLI | 2 | `app: the agent jar of the record is not a file: <path>: give --agent` |
| clean-up | CLI | — | `<command>: clean-up of the ended application of <session folder>` |
| job line | CLI | — | `in the running application (<kind>, pid <n>)` |
| a job is in progress | agent | answer | `a job is in progress` |
| not connected | agent | answer | `the agent is not connected` |
| other agent version | agent | answer | `the application has another version of the agent. End the application and start it again.` |
| not a Swing application | agent | answer | `the process has no Swing event thread` |
| a job that would end the JVM | agent | answer | `a job without stay cannot come through an attach call` |
| no main window | agent | ERROR | `no main window shows` |
| early key, application already up | agent | warning | `<key>: not applied, the application was already up` |
| the application ended | CLI | ERROR | `the application ended` |
| scenario not run, application ended | CLI | ERROR | `not run: the application ended` |
| scenario not run after a HANG | CLI | ERROR | `not run: the application did not answer` |
| note of a failed scenario | CLI | note | `ran in a running application` |
| recording, agent silent after the stop | CLI | `error` | `the agent did not answer; the application was left` |
| a second `app` request | server | 409 | `app: a request is in progress` |
| run refused, foreign application | server | 409 | `run: an application of another session is running` |
| process id not in the list of the server | server | 400 | `app: no Java process <n> in the list` |

**Page texts** are in spec 10.1 to 10.4. Use them character for character.

---

### Task 0: The plan documents

This plan file is committed already (with the design, on the branch `wp-15-running-application`).

**Files:**
- Modify: `docs/development-plan.md` (the row WP-15, decision 14, R-80 to R-85, a task list of WP-15 with the 14 titles below; spec 16)
- Modify: `CLAUDE.md` ("Read first": WP-15 is designed, the two new document paths)

- [ ] **Step 1:** Make the document changes. Copy the texts of spec 2 (requirement rows) and spec 16 (decision 14).
- [ ] **Step 2:** `git add` the two files; `git commit -m "WP-15: plan documents (R-80 to R-85)"`.

---

### Task 1: Agent: the removal of what a job installs (R-85)

**Files:**
- Modify: `smoker-agent/src/main/java/smoker/agent/Observations.java`
- Modify: `smoker-agent/src/main/java/smoker/agent/ConsoleTee.java`
- Modify: `smoker-agent/src/main/java/smoker/agent/Recorder.java:129`
- Modify: `smoker-agent/src/main/java/smoker/agent/Session.java:51`, `:124`
- Modify: `smoker-agent/src/main/java/smoker/agent/SmokerAgent.java` (`recordWithControl`: the watchdog and the tailers stop in record mode)
- Modify: `smoker-agent/src/main/java/smoker/agent/AutoNames.java`, `Locators.java`
- Create: `smoker-agent/src/test/java/smoker/agent/JvmPicture.java` (test helper)
- Test: `smoker-agent/src/test/java/smoker/agent/RemovalTest.java`, `ObservationsTest.java`, `RecorderListenerTest.java`

**Interfaces:**
- Produces: `void Observations.uninstall()`: the opposite of `install`. `void ConsoleTee.passThrough()`: the tee keeps the bytes and observes nothing. `void Recorder.close()`: also removes the AWT listener and sets `recording` false. `static void SmokerAgent.clearStatics()`: `OBS` null, the window keys of `Locators` back to the value at class load, `AutoNames.enable(false)`, `AutoNames.clearCache()` (empties `FIELDS`).
- Produces (test): `JvmPicture JvmPicture.take()` with `equals` and a `diff(JvmPicture)` text. It holds: the identity of `System.out` and `System.err`, the default uncaught-exception handler, the value of `sun.awt.exception.handler`, the AWT listeners of the toolkit (`Toolkit.getAWTEventListeners()`), the handlers of the JUL root logger, the key event dispatchers are not readable (leave them out), and the sorted names of the live threads that start with `smoker-`.

- [ ] **Step 1: Write the failing tests** in `RemovalTest`:
  - `installThenUninstallLeavesTheJvmAsItWas`: `before = JvmPicture.take()`; `obs.install(cfg)` with one log file; `obs.uninstall()`; wait 1 s for the tailer thread; `assertEquals(before.diff(JvmPicture.take()), "")`.
  - `aTeeThatTheApplicationReplacedIsNotPutBack`: install; `System.setOut(other)`; uninstall; `assertSame(other, System.out)`; a line printed to the old tee stream is not a hit (`obs.take…` gives no hit).
  - `anUncaughtHandlerThatTheApplicationReplacedStays`: install; set another default handler; uninstall; `assertSame(other, Thread.getDefaultUncaughtExceptionHandler())`.
  - `theOldValueOfTheAwtPropertyComesBack`: set `sun.awt.exception.handler` to `x.Y`; install; uninstall; the value is `x.Y`. With no old value, the property is absent after the uninstall.
  - `recorderCloseRemovesTheListener` (in `RecorderListenerTest`): `before`; `new Recorder(...)`, `start()`; `close()`; the picture is equal; an AWT event after `close()` adds no step.
  - `aFreshPlayJobWithoutExitLeavesNoHook`: `before`; `new Session(cfg with exitWhenDone=false, …).run()` with a scenario of one step on a test frame; after the run the picture is equal except what the test frame adds.
- [ ] **Step 2: Run them.** `mvn -B -pl smoker-agent -am test -Dtest=RemovalTest+RecorderListenerTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (`uninstall` does not exist; then the pictures differ).
- [ ] **Step 3: Implement.** `Observations.install` keeps what it replaced: the old handler, the handler object that it set, the old property value, the two old streams, the two tees, the JUL handler. `uninstall()`: stop the tailers; remove the JUL handler; put a stream back only when `System.out == tee` (else `tee.passThrough()`), the same for `System.err`; put the old handler back only when the present one is ours; put the property back or clear it. `Session.run` keeps the hook thread and removes it in `finally` (catch `IllegalStateException`), and calls `obs.uninstall()` in place of `obs.stop()` when `!cfg.exitWhenDone`. A session that ends the JVM changes nothing.
- [ ] **Step 4: Run the focused tests, then the module.** Expected: PASS; `smoker-agent` has no new failure. A test that asserted a listener after `close()` gets the new assertion.
- [ ] **Step 5:** `caffeinate -d mvn -B verify` and `-Plocale-tr`. Expected: pass, IT 26.
- [ ] **Step 6: Commit.** `WP-15: the agent removes what a job installed (R-85)`.

---

### Task 2: Agent: the modes `idle`, `leave`, `stop`, the answer file and the state (R-80)

**Files:**
- Modify: `smoker-agent/src/main/java/smoker/agent/AgentConfig.java`
- Create: `smoker-agent/src/main/java/smoker/agent/AgentState.java`
- Create: `smoker-agent/src/main/java/smoker/agent/Ack.java`
- Modify: `smoker-agent/src/main/java/smoker/agent/SmokerAgent.java` (`premain`, `agentmain`)
- Test: `smoker-agent/src/test/java/smoker/agent/AgentConfigTest.java`, `AgentStateTest.java`, `AckTest.java`

**Interfaces:**
- Produces in `AgentConfig`: `enum Mode { PLAY, RECORD, IDLE, LEAVE, STOP }`; fields `Path appLock`, `Path ack`, `String agentId`, `boolean stay`, `Path endFile`. Rules: `scenario.1` is necessary only for `PLAY` and `RECORD`; `appLock` is necessary for `IDLE`; `stay` needs `PLAY` or `RECORD`, and with `RECORD` it needs `controlDir`; `endFile` needs `stay`; `agentId` must match `[0-9a-f]{64}`.
- Produces `Ack`: `static void write(Path file, boolean ok, String state, String agentId, String error)`: writes `<file>.tmp`, then moves it over `<file>` (`ATOMIC_MOVE`, else `REPLACE_EXISTING`). It adds `java` (`java.version`) and `pid` (the number before `@` in `ManagementFactory.getRuntimeMXBean().getName()`). A null file does nothing. It throws no exception; a write error goes to System.err with the prefix `[smoker] `.
- Produces `AgentState` (all static, one lock object): `enum State { NONE, IDLE, JOB }`; `static State state()`; `static void call(AgentConfig cfg, boolean fromPremain)`: the table of spec 6.3, it writes the answer and returns at once; `static boolean beginJob(Runnable abort)` and `static void endJob()` (Tasks 3 and 4 use them: `beginJob` moves `IDLE` to `JOB` and keeps the abort action; `endJob` moves `JOB` to `IDLE`); `static boolean hasSwingThread()`; `static void resetForTest()`.
- Consumes: `SmokerAgent.clearStatics()` (Task 1), `AppStopper`.

- [ ] **Step 1: Write the failing tests.**
  `AgentConfigTest`: `idleNeedsNoScenario`, `idleNeedsAppLock` (message `missing key 'appLock'`), `stayNeedsPlayOrRecord`, `stayWithRecordNeedsControlDir`, `endFileNeedsStay`, `aWrongAgentIdIsRefused`, `leaveAndStopNeedOnlyModeAckAndAgentId`.
  `AckTest`: `theAnswerHasThePidAndTheJavaVersion` (`pid` equals the pid of this JVM), `theTemporaryFileIsGone`, `aNullFileDoesNothing`.
  `AgentStateTest` (each test ends with `resetForTest()`; a Swing frame is not necessary, the test starts one `invokeLater` so that an `AWT-EventQueue` thread exists):
  - `idleFromNoneTakesTheLock`: after `call`, a `tryLock` of another channel on `appLock` gives `OverlappingFileLockException` or null; the answer has `ok` true, `state` `idle`.
  - `idleTwoTimesAnswersIdle`.
  - `idleWithoutASwingThreadIsRefused`: uses the seam `AgentState.swingThreadTest` (a `Callable<Boolean>` that the test sets to false); answer `ok` false, `the process has no Swing event thread`; the lock is free.
  - `hasSwingThreadIsTrueAfterAnInvokeLater`: the real method gives true. The method uses only `Thread.getAllStackTraces()` and names no AWT class (a rule for the reviewer; no test).
  - `aJobCallFromNoneIsRefused`: `the agent is not connected`.
  - `aSecondCallDuringAJobIsRefused`: `beginJob`; `call(play with stay)`; answer `a job is in progress`.
  - `aPlayCallWithoutStayIsRefusedInAgentmain`.
  - `anotherAgentIdIsRefusedForIdleAndForAJob`, and `leaveAndStopPassWithAnotherAgentId`.
  - `leaveReleasesTheLock`, and `leaveDuringAJobRunsTheAbortAndReleasesTheLock` (the abort `Runnable` of `beginJob` ran one time).
  - `stopAnswersThenStops`: a fake `AppStopper.Exit` (seam `AgentState.exit`) sees `exit(0)`; the answer file exists before the exit call.
  - `premainIdleAppliesTheEarlyConditions`: `call(cfg with locale=tr-TR, …, fromPremain=true)` sets the default locale (put the old one back in `finally`).
- [ ] **Step 2: Run them.** Expected: FAIL (the classes do not exist).
- [ ] **Step 3: Implement.** `SmokerAgent.agentmain(args, inst)`: `AgentState.call(parseConfig(args), false)`. `SmokerAgent.premain`: for `IDLE`, `AgentState.call(cfg, true)` and return; for `PLAY` and `RECORD` as today. The first `agentId` that `call` or `premain` sees is kept in a static field. `hasSwingThread()`: a thread name that starts with `AWT-EventQueue` in `Thread.getAllStackTraces().keySet()`. The lock: `FileChannel.open(appLock, CREATE, WRITE)` and `tryLock()`; keep channel and lock in static fields; `leave` releases and closes both. `stop`: write the answer, then a daemon thread `smoker-stop` calls `new AppStopper(cfg.stopTimeoutMs, exit).stop(0, !Quiescence.edtResponds(1000))`.
- [ ] **Step 4: Run the focused tests, then the module.** Expected: PASS.
- [ ] **Step 5:** `caffeinate -d mvn -B verify` and `-Plocale-tr`.
- [ ] **Step 6: Commit.** `WP-15: the agent takes a call: idle, leave, stop, the answer file (R-80)`. README: the rows of the new modes and keys in "Agent configuration file".

---

### Task 3: Agent: a play job with `stay` (R-82)

**Files:**
- Modify: `smoker-agent/src/main/java/smoker/agent/AgentState.java` (the job branch of `call`)
- Create: `smoker-agent/src/main/java/smoker/agent/StayJob.java`
- Modify: `smoker-agent/src/main/java/smoker/agent/Session.java`, `Player.java`, `Conditions.java`
- Test: `smoker-agent/src/test/java/smoker/agent/StayPlayTest.java`, `ConditionsTest.java`

**Interfaces:**
- Consumes: `AgentState.beginJob`, `endJob`; `Observations.uninstall`; `SmokerAgent.clearStatics`; `Ack.write`.
- Produces `StayJob`: `static void startPlay(final AgentConfig cfg)`: makes the `Observations` and the watchdog, calls `AgentState.beginJob(abort)`, starts the daemon thread `smoker-main`, which runs the session and then `finish(cfg)`. `static void finish(AgentConfig cfg)`: the removal of spec 7.4 in one place, then it makes `cfg.endFile` (an empty file), then `AgentState.endJob()`. Task 4 adds `startRecord`.
- Produces in `Session`: with `cfg.stay`, the first scenario uses `Player.First.RESET` after `Player.waitForMainWindow`; no `AppStopper`; `sharedJvm` is true for each scenario; an old `aliveFile` and the abort flag end the loop before the next scenario.
- Produces in `Player`: `static boolean waitForMainWindow(long timeoutMs, BooleanSupplier stop)`; `void abort()` (the step loop and `WAIT_FOR` end as for the stop file, with the error `run stopped: the agent left`).
- Produces in `Conditions`: `static void applyWindowSizeForJob(AgentConfig cfg)` (sets the size when it differs, each job); `static List<String> stayWarnings(AgentConfig cfg)`: one text `<key>: not applied, the application was already up` for each of `locale`, `timeZone`, `lookAndFeel` that is set.

- [ ] **Step 1: Write the failing tests** in `StayPlayTest` (a test frame named `demo.frame` with a text field and a button; `AgentState` in the state `IDLE` through a real `idle` call; a fake `AppStopper.Exit` that counts):
  - `theJobRunsAndTheAgentGoesIdle`: `call(play, stay, endFile, ack)`; wait for `endFile` 20 s; the answer has `state` `job`; `run-result.json` has the first step id `reset` and no step `startup`; `AgentState.state()` is `IDLE`; the exit counter is 0; `JvmPicture` is equal to the picture before the call.
  - `twoJobsGiveOneHitEach`: the scenario makes the frame print `ERROR boom` in a step; two jobs; each result has exactly one hit in that step.
  - `theStopFileEndsTheJobNotTheJvm`: a scenario with a `WAIT_FOR` that never matches; make the stop file; `endFile` comes within 5 s; exit counter 0; the result has `run stopped by the user`.
  - `anOldAliveFileEndsTheJobNotTheJvm`: `aliveFile` with a time 11 s back, two scenarios; the second did not run; exit counter 0.
  - `aFatalErrorOfTheJobGoesToTheResult`: a scenario file that is not JSON; the result of the scenario has ERROR; `endFile` exists; exit counter 0.
  - `noMainWindowGivesError`: hide the frame; `startupTimeoutMs` 500 in the scenario; ERROR `no main window shows`.
  - `leaveDuringAJobEndsItAndFreesTheLock`: a `WAIT_FOR` that never matches; `call(leave)`; the lock is free within 2 s; `endFile` exists.
  - `theEarlyKeysGiveWarningsAndDoNotApply`: `locale=tr-TR` with `stay`; `Locale.getDefault()` did not change; `result.warnings` has `locale: not applied, the application was already up`.
  - `windowSizeAppliesAtASecondJob`: job 1 with `windowSize=800x600`; the test sets the frame to 500x400; job 2 sets 800x600 again.
  - `theRemovalGoesOnWhenTheEdtIsBusy`: block the EDT with a latch after the last step; `endFile` comes within 5 s; after the latch opens, the picture is equal.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Keep the fresh path of `Session` byte for byte where `!cfg.stay`. `finish` runs each removal step in its own `try`; the steps that need the EDT run through `Quiescence.edtResponds`-style ping with a limit of 2000 ms, and when the ping fails they are posted with `invokeLater`.
- [ ] **Step 4: Run the focused tests, then the module.** Expected: PASS.
- [ ] **Step 5:** `caffeinate -d mvn -B verify` and `-Plocale-tr`.
- [ ] **Step 6: Commit.** `WP-15: a play job in a running application ends idle (R-82)`.

---

### Task 4: Agent: a recording with `stay` (R-82)

**Files:**
- Modify: `smoker-agent/src/main/java/smoker/agent/StayJob.java`, `SmokerAgent.java` (`recordWithControl`), `RecorderControl.java`, `Player.java`
- Test: `smoker-agent/src/test/java/smoker/agent/StayRecordTest.java`, `RecorderControlStartTest.java`

**Interfaces:**
- Consumes: `StayJob.finish`, `AgentState.beginJob`, `Player.waitForMainWindow`.
- Produces: `StayJob.startRecord(AgentConfig cfg)`. `RecorderControl.phase(String phase, String error)` (the event `{"t":"phase","phase":<phase>,"error":<text or absent>}`). `static String Player.runResetOnly(AgentConfig cfg, Scenario resetScenario, Observations obs, EdtWatchdog watchdog)`: runs the reset step without a result file; returns null, or the error text of a failed command or of a reset scenario step with ERROR or HANG. A log hit does not make it fail.
- Event sequence with `stay`: `hello`, `phase resetting`, then `phase ready`, or `phase failed` with `error` (`no main window shows` or `reset: <text>`). On the stop file: `phase stopping`, then the removal, then `endFile`. No `AppStopper`.

- [ ] **Step 1: Write the failing tests** in `StayRecordTest` (a temporary `controlDir`, the frame of Task 3, `AgentState` idle):
  - `theRecordingStartsWithTheResetStep`: an open dialog before the call; the events are `hello`, `phase resetting`, `phase ready` in this order; the dialog is closed at `ready`.
  - `aFailedResetCommandGivesPhaseFailed`: `resetCommand.1` with exit code 1 (`FakeCommand`-style: `java -cp … Exit1`); the last phase is `failed` with `error` that starts with `reset: `; no `ready`; `endFile` exists; the state is `IDLE`.
  - `noMainWindowGivesPhaseFailed`: `error` `no main window shows`.
  - `theStopFileEndsTheRecordingNotTheJvm`: after `ready`, a `record` command and one click give one step; make the stop file; the events end with `phase stopping`; `endFile` exists; exit counter 0; `JvmPicture` is equal to the picture before the call; a click after that adds no event.
  - `aLogHitInTheResetStepDoesNotFail`: the reset scenario makes the frame print `ERROR boom`; the phase is `ready`.
  - In `RecorderControlStartTest`: `aFreshRecordingWithNoMainWindowStillGoesToReady` (the present behavior, pinned).
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** In `recordWithControl`, the stop callback takes the branch `cfg.stay`: `control.stopping()`, then `StayJob.finish(cfg)`; the fresh branch stays as it is. The EDT watchdog and the tailers of a recording with `stay` stop in `finish`.
- [ ] **Step 4: Run the focused tests, then the module.** Expected: PASS.
- [ ] **Step 5:** `caffeinate -d mvn -B verify` and `-Plocale-tr`.
- [ ] **Step 6: Commit.** `WP-15: a recording in a running application starts with the reset step and ends idle (R-82)`. README "Record folder": the phases `resetting` and `failed`.

---

### Task 5: CLI: the attach wrapper and the call of the agent (R-80)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/Attach.java`
- Create: `smoker-cli/src/main/java/smoker/cli/AgentCall.java`
- Test: `smoker-cli/src/test/java/smoker/cli/AttachTest.java`, `AgentCallTest.java`

**Interfaces:**
- Produces `Attach`:
  ```java
  interface Attacher {
      List<Vm> list() throws IOException;                       // each JVM of this user
      Properties properties(long pid) throws IOException;       // system properties of the JVM
      void load(long pid, Path agentJar, String argument) throws IOException;
  }
  static final class Vm { long pid; String name; }
  static boolean available();          // Class.forName("com.sun.tools.attach.VirtualMachine") passes
  static Attacher jdk();               // the reflection implementation
  static final class NoAnswerCode extends IOException {}  // load: the JVM gave "Failed to load agent library: 0"
  ```
  `jdk().load` throws `NoAnswerCode` for an `AgentLoadException` whose message is exactly `Failed to load agent library: 0` (spec 3.1), and an `IOException` with the message of the cause for each other exception. It always detaches.
- Produces `AgentCall`:
  ```java
  static String agentId(Path agentJar) throws IOException;      // SHA-256 of the bytes, 64 lower-case hex
  static final class Answer { boolean ok; String state; String agentId; String java; long pid; String error; }
  static final class Failed extends IOException {}              // the message is for the user, without a class name
  static Answer call(Attach.Attacher a, long pid, Path agentJar, Path cfgFile, Map<String, String> cfg, Path ackFile, long limitMs) throws IOException;
  static Answer await(Path ackFile, long limitMs) throws IOException;  // for premain: no attach
  ```
  `call`: put `ack` and `agentId` in `cfg`; write `cfgFile` with `ConfigFile.write`; delete `ackFile`; `a.load(pid, agentJar, "config=" + cfgFile.toAbsolutePath())`; a `NoAnswerCode` is not an error; then `await`. An answer with `ok` false gives `Failed` with its `error`. No answer in the limit gives `Failed("no answer of the agent in <n> s")`, or the text of the load exception when the load failed.

- [ ] **Step 1: Write the failing tests.**
  `AttachTest`: `availableOnTheJdkOfTheBuild` (true); `theListHasThisJvm` (`jdk().list()` has the pid of the test JVM); `thePropertiesOfThisJvmCannotBeRead`: attach to the own JVM is refused by default, so assert only that the `IOException` has a message and no class name.
  `AgentCallTest` (a fake `Attacher` whose `load` runs a `Runnable` of the test):
  - `aGoodAnswerIsReturned`: the fake writes `{"ok":true,"state":"idle","agentId":…,"java":"1.8.0_341","pid":4321}`; the fields match.
  - `theCodeZeroWithAGoodAnswerIsASuccess`: the fake writes the answer and throws `NoAnswerCode`.
  - `anotherLoadErrorWithoutAnAnswerIsAFailure`: the fake throws `IOException("no such process")`; `Failed` has that text.
  - `aRefusalHasTheTextOfTheAgent`: `{"ok":false,"error":"a job is in progress"}`.
  - `anOldAnswerFileIsNotRead`: an `ack.json` with `ok` true exists; the fake writes nothing; `Failed` with `no answer of the agent in 1 s`.
  - `aLateAnswerIsAFailure`: the fake writes the answer on a thread after 1500 ms; limit 500 ms; `Failed`.
  - `aHalfWrittenAnswerIsReadAgain`: the fake writes `{"ok":tr` then the whole file after 200 ms; the call passes.
  - `theArgumentKeepsABlankAndANonAsciiCharacter`: `cfgFile` in a folder `Çağrı Ö`; the fake records the argument; it equals `config=` and the absolute path, character for character; `cfg` has `ack` and `agentId`.
  - `agentIdIs64HexAndChangesWithTheBytes`.
- [ ] **Step 2: Run them.** `mvn -B -pl smoker-cli -am test -Dtest=AttachTest+AgentCallTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL.
- [ ] **Step 3: Implement.** Reflection: `VirtualMachine.list()`, `VirtualMachineDescriptor.id()` and `displayName()`, `VirtualMachine.attach(String)`, `getSystemProperties()`, `loadAgent(String, String)`, `detach()`. Unwrap `InvocationTargetException`. `list()` cuts the name to 200 characters and gives at most 100 entries.
- [ ] **Step 4: Run the focused tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `WP-15: the attach wrapper and the call of the agent (R-80)`.

---

### Task 6: CLI: the record of the running application and the machine rule (R-83)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/RunningApp.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/MachineLock.java:71`
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java:263` (`runSession`), `RecordSession.java:166`
- Test: `smoker-cli/src/test/java/smoker/cli/RunningAppTest.java`, `MachineLockTest.java`, `MainTest.java`

**Interfaces:**
- Produces `RunningApp`:
  ```java
  static final String DIR = "app", LOCK = "app.lock", FILE = "app.json";
  static final class Proc { long pid; String started; }            // ISO-8601 instant
  static final class Record {
      int schemaVersion; String kind;                               // "started" | "connected"
      String session; long pid; Proc launcher; String since; String name; String java; String agentId;
      String build; String suite; List<Proc> background;
  }
  enum State { NONE, RUNNING, ENDED }
  static Path dir(Path home);
  static State state(Path home);                 // the table of spec 5.1; a damaged file counts as a file
  static Record read(Path home);                 // null when absent or damaged
  static void write(Path home, Record r) throws IOException;      // temporary file, then move
  static void delete(Path home);
  static boolean alive(Path home);               // SessionRuns.isLocked(dir(home), LOCK)-style test
  static boolean owns(Record r, Path sessionFolder);              // real paths, equal
  interface CleanUp { void run(Record r, PrintStream log); }      // Task 7 gives the real one
  ```
- Produces in `MachineLock`:
  ```java
  enum Use { FRESH, RUNNING, CONTROL }           // CONTROL: app close, app disconnect, app restart
  static Closeable take(Path home, long waitS, Waiter info, PrintStream log, Use use, Path sessionFolder, RunningApp.CleanUp cleanUp, String command) throws IOException;
  static final class AppBusy extends Busy { String session; }     // the message of the texts table
  static final class NoRunningApp extends IOException {}
  ```
  Rule (spec 5.7), after the lock of today: state `RUNNING` and `use == FRESH`: release; with wait time left, go on in the wait of WP-14 (the wait files stay), else `AppBusy`. State `RUNNING` and `use == RUNNING`: `owns` must be true, else release and `NoRunningApp`. State `NONE` or `ENDED` and `use == RUNNING`: release and `NoRunningApp` (after the clean-up for `ENDED`). State `ENDED` and each use: print `<command>: clean-up of the ended application of <session>` to `log`, call `cleanUp.run`, then `RunningApp.delete`; an exception of the clean-up is printed and does not stop the command. The old `take(home, waitS, info, log)` stays and calls the new one with `FRESH` and a clean-up that only deletes the record.

- [ ] **Step 1: Write the failing tests.**
  `RunningAppTest`: `noFileIsNone`; `aFileAndAHeldLockIsRunning` (the test holds the lock with `LockChild`); `aFileAndAFreeLockIsEnded`; `aDamagedRecordAndAHeldLockIsRunningWithoutARecord` (`read` null, `state` `RUNNING`); `aDamagedRecordAndAFreeLockIsEnded`; `aForeignFileInTheFolderChangesNothing`; `writeThenReadGivesTheSameRecord`; `ownsComparesRealPaths` (a path with `..` and, on a file system that ignores the case, another case).
  `MachineLockTest`:
  - `aFreshJobIsBusyWhileAnApplicationRuns`: `AppBusy`; the machine lock is free after the call; the message is `the machine is busy: an application is running (<session>)`.
  - `aFreshJobWithWaitRunsAfterTheLockIsFree`: `LockChild` holds `app.lock` for 3 s; `take(…, 30, …, FRESH, …)` returns after 3 s or more; one wait file showed in between; the clean-up ran.
  - `aRunningJobOfTheOwnerPasses`, `aRunningJobOfAnotherSessionGetsNoRunningApp`, `aRunningJobWithNoApplicationGetsNoRunningApp`.
  - `anEndedApplicationIsCleanedUpFirst`: the clean-up ran one time with the record; the log has the clean-up line; `app.json` is gone; the lock is returned.
  - `anErrorOfTheCleanUpDoesNotStopTheCommand`: the clean-up throws; the lock is returned; `app.json` is gone.
  - `controlPassesWhileAnApplicationRuns`.
  - `aHomeWithABlankAndANonAsciiCharacter`: the record and the lock test work in `Çağrı Ö`.
  `MainTest`: `aFreshSessionRunGivesExit3WhileAnApplicationRuns` (no run folder; System.err has the text with the session folder); `recordSessionGivesExit3WhileAnApplicationRuns`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** `runSession` and `RecordSession.run` call the new `take` with `FRESH` (Tasks 9 and 10 pass `RUNNING`) and the clean-up `AppCommand.CLEAN_UP` (Task 7; until then a clean-up that only deletes the record).
- [ ] **Step 4: Run the focused tests, then `-pl smoker-cli -am test`.** Expected: PASS.
- [ ] **Step 5: Commit.** `WP-15: a running application holds the machine (R-83)`. README "Shared machine": the rule and the exit code 3.

---

### Task 7: CLI: `app start`, `app close`, `app list` (R-81)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/AppCommand.java`
- Create: `smoker-cli/src/main/java/smoker/cli/ProcessIds.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java:68` (dispatch `app`), `:796` (`start` gets an overload with the input from the null device), `usage`
- Modify: `smoker-cli/src/main/java/smoker/cli/SuiteCommands.java` (the background processes are readable)
- Test: `smoker-cli/src/test/java/smoker/cli/AppCommandTest.java`, `ProcessIdsTest.java`

**Interfaces:**
- Consumes: `Attach.Attacher`, `AgentCall`, `RunningApp`, `MachineLock.take(… Use …)`, `SessionBuild.resolve`, `SuiteFile.read`, `SuiteCommands`.
- Produces `ProcessIds` (reflection on `ProcessHandle`):
  ```java
  static long pid(Process p);
  static String started(long pid);                         // ISO instant, or null when no such process
  static boolean stopTree(long pid, String notAfter);      // stops the tree only when started(pid) <= notAfter; true when it stopped
  static boolean stopTreeIfSame(long pid, String started); // stops the tree only when started(pid) equals started
  static boolean selfOrAncestor(long pid);                 // true for this JVM and its ancestors; both stops refuse them and pid <= 1
  ```
- Produces `AppCommand`:
  ```java
  static int run(String sub, Map<String, String> o, Attach.Attacher attacher, PrintStream out, PrintStream err) throws Exception;
  static final RunningApp.CleanUp CLEAN_UP;                // spec 5.6: after commands, stop background, both best effort
  static List<Attach.Vm> connectable(Attach.Attacher a) throws IOException;  // the list without the tool
  ```
  `Main.main`: `app <sub> …` calls `run(sub, parse(args), Attach.available() ? Attach.jdk() : null, System.out, System.err)`. A null attacher gives exit code 2 and the `jdk.attach` text for each sub-command.
- Produces in `SuiteCommands`: `List<Process> background()`.
- `connectable` leaves out the own pid, each name that starts with `smoker.cli.Main`, and each name that has `smoker-cli`.

- [ ] **Step 1: Write the failing tests** in `AppCommandTest`. The fake application is a small test class `FakeApp` (in the test sources, `main`): it reads `config=<file>` from its first argument, locks `appLock`, writes the answer with `Ack`-compatible JSON, and sleeps; with the argument `--no-answer` it only sleeps; with `--exit` it ends at once. The suite file of the test has `"app": "<java> -cp <test classes> smoker.cli.FakeApp {agent}"`, a `before` and an `after` command that each make a marker file, and one `background` command.
  - `startLeavesTheApplicationUp`: exit code 0; `app.json` has `kind` `started`, `pid` equal to the pid of the answer, `launcher.pid` equal to the pid of the started process, `build`, `suite`, one `background` entry; the `before` marker exists; the `after` marker does not; `RunningApp.state` is `RUNNING` after the command returned; `app/agent.cfg` has `mode=idle`, `appLock`, `ack`, `agentId` and, of the suite keys, only `locale`, `timeZone` and `lookAndFeel` (those that the suite sets).
  - `startWithoutAnAnswerGives2AndCleansUp`: `--no-answer` and the seam `AppCommand.premainLimitMs = 1000`; exit code 2; the process is gone; the `after` marker exists; no `app.json`.
  - `startWithAFailedBeforeGives2`: the `after` marker exists; no process started.
  - `startWhileAnApplicationRunsGives3`.
  - `startOnAJreGives2`: attacher null; the `jdk.attach` text; nothing started.
  - `closeEndsTheApplicationAndRunsAfter`: the fake attacher's `load` for `mode=stop` makes `FakeApp` end (the fake kills the process and writes the answer); exit code 0; the `after` marker exists; the background process is gone; `app.json` is gone.
  - `closeUsesForceWhenTheAgentDoesNotStop`: `load` writes the answer and does nothing; seam `AppCommand.stopWaitMs = 1000`; the process is gone after the command; exit code 0.
  - `forceDoesNotStopAProcessThatStartedAfterSince`: a `LockChild` holds `app.lock`; `app.json` has `since` one hour back and names, as `pid` and as `launcher.pid`, a process that the test started now (`launcher.started` one hour back); `load` for `mode=stop` writes the answer and does nothing; `stopWaitMs` 500. After `app close`: that process lives; exit code 2 with `app: the application did not end`; `app.json` stays; the `after` marker does not exist.
  - `theStopCallHasTheStopTimeoutOfTheSuite`: the configuration of the `mode=stop` call has `mode`, `ack`, `agentId` and `stopTimeoutMs`, and no other key.
  - `closeOfAnEndedApplicationOnlyCleansUp`.
  - `closeOfAConnectedApplicationGives2`: the text `app: the application is connected. Use app disconnect.`
  - `closeDuringAJobGives3`: the test holds `machine.lock`.
  - `listLeavesOutTheTool`: a fake list with `smoker.cli.Main run …`, `C:\tools\smoker-cli.jar ui`, the own pid and `p2.product`; the output is one line `<pid> p2.product`.
  `ProcessIdsTest`: `startedOfThisJvmIsBeforeNow`; `stopTreeIfSameDoesNotStopForAnotherStartTime`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement** the steps of spec 5.3, 5.5 (`app close`) and 5.6. The application output goes to `app/app-output.log` (new at each start), the input from the null device (`NUL` on Windows, `/dev/null` else). `CLEAN_UP` reads the suite of the record with the build of the record; it runs `after` and stops each background process with `ProcessIds.stopTreeIfSame`.
- [ ] **Step 4: Run the focused tests, then `-pl smoker-cli -am test`.** Expected: PASS.
- [ ] **Step 5: Commit.** `WP-15: app start, app close, app list (R-81)`. README: the new section "Running application", parts on `Start` and `Close`.

---

### Task 8: CLI: `app connect`, `app disconnect`, `app restart` (R-80)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/AppCommand.java`
- Test: `smoker-cli/src/test/java/smoker/cli/AppCommandTest.java`

**Interfaces:**
- Consumes: all of Task 7.
- Produces: the sub-commands `connect`, `disconnect`, `restart` in `AppCommand.run`. `restart` uses the same private methods as `close` (stop, force, clean-up) and `start` (steps 2 to 6).

- [ ] **Step 1: Write the failing tests** (the fake attacher knows a `FakeApp` that the test started without an agent option; its `load` hands the configuration file to that process through a file that `FakeApp --attachable` polls):
  - `connectMakesTheRecord`: exit code 0; `kind` `connected`; `pid`; `name` from the list; `java` from the answer; `build` from `--build`; no `launcher`, no `suite`, no `background`.
  - `connectWithATokenAndNoBuildGives2`: the text of `SessionBuild.resolve` with the prefix `app`.
  - `connectToAPidThatIsNotInTheListGives2`: `app: no Java process 99999 of this user`; no attach call.
  - `connectToAHeadlessProcessGives2`: the fake properties have `java.awt.headless=true`; no `load` call.
  - `connectRefusedByTheAgentGives2WithItsText`: the answer `the process has no Swing event thread`.
  - `connectWhileAnApplicationRunsGives3`.
  - `disconnectFreesTheLockAndKeepsTheProcess`: exit code 0; `app.json` is gone; the process lives.
  - `disconnectOfAStartedApplicationGives2`.
  - `disconnectWithoutAnAnswerDeletesTheRecordAndGives2`: the text `app: the agent did not answer; the application keeps the lock until it ends`.
  - `restartOfAStartedApplication`: exit code 0; the pid of `app.json` is new; the old process is gone; the `after` marker and the `before` marker each were written two times (count the lines of a marker that appends).
  - `restartOfAConnectedApplicationEndsItAndStartsTheSuiteCommand`: the process of the test is gone; `kind` is `started`; `launcher` is set; `build` is the build of the old record.
  - `restartDoesNotStopAProcessThatStartedAfterSince`: as the test of Task 7, for `connected`; the newer process lives; the new application starts.
  - `restartDuringAJobGives3`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement** spec 5.4 and 5.5.
- [ ] **Step 4: Run the focused tests, then `-pl smoker-cli -am test`.** Expected: PASS.
- [ ] **Step 5: Commit.** `WP-15: app connect, app disconnect, app restart (R-80)`. README "Running application": `Connect…`, `Disconnect`, `Restart`, the security paragraph.

---

### Task 9: CLI: `run --session --running` (R-82, R-84)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java` (`runSession`, `runSuite`, `suiteOptionError`)
- Modify: `smoker-cli/src/main/java/smoker/cli/SuiteRunner.java`, `SuitePlan.java`
- Modify: `smoker-core/src/main/java/smoker/core/model/JobResult.java`, and the progress model that `SuiteRunner.writeProgress` writes
- Modify: `smoker-cli/src/main/java/smoker/cli/Report.java` (the note shows as each note; no other change)
- Test: `smoker-cli/src/test/java/smoker/cli/SuiteRunnerTest.java`, `SuitePlanTest.java`, `MainTest.java`

**Interfaces:**
- Consumes: `MachineLock.take(… Use.RUNNING …)`, `RunningApp.read`, `RunningApp.alive`, `AgentCall.call`, `Attach.Attacher`.
- Produces in `SuiteRunner`: `void running(RunningApp.Record record, Path home, Attach.Attacher attacher)` (before `run()`). In this mode: no `before`, `after` or reset command of the CLI side; no `Main.start`; no `stopTree`; `launch` writes `agent-<k>.cfg` (the keys of `agentConfig(launched)` and `stay=true`, `endFile=<out>/agent-end-<k>`; without `locale`, `timeZone`, `lookAndFeel` when the kind is `started`) and calls `AgentCall.call` with `ack-<k>.json`; `watch` ends when `agent-end-<k>` exists, when `RunningApp.alive(home)` is false, or when the limit passes.
- Produces in `SuitePlan`: `void running()`; then `launchList()` gives each scenario without a verdict (no retry first), `record` gives each launched scenario its verdict, the first non-OK scenario gets the note `ran in a running application` and no retry, and `applicationStarts()` is 0.
- Produces in `JobResult` and in the progress file: `public String application` (`started`, `connected`, or null).
- Rules of spec 8.2: the limit of a scenario has no start part; at the limit the runner makes the stop file, waits `stopLimitMs`, gives the scenario HANG and each other one `not run: the application did not answer`; after a scenario with HANG the others get that text too; the end of the application gives the scenario in work ERROR `the application ended` and the others `not run: the application ended`.

- [ ] **Step 1: Write the failing tests.**
  `SuitePlanTest`: `inRunningModeAFailedScenarioGetsNoRetry` (three scenarios, the second fails: launch 1 is `[a, b, c]`, launch 2 is `[c]`; `b` has the note and attempts 1; `applicationStarts()` 0).
  `SuiteRunnerTest` (a fake attacher whose `load` starts a thread that plays the agent: it reads the configuration file, writes the results that the test prepared, the answer and the end file):
  - `aRunInTheRunningApplicationStartsNoProcess`: the results are PASS; exit code 0; no `app-output-1.log`; `job-result.json` has `"application": "started"`, `applicationStarts` 0, and `build` of the record; the console has `in the running application (started, pid <n>)`.
  - `theConfigurationHasStayAndNoEarlyKeyForAStartedApplication`, and `theEarlyKeysStayForAConnectedApplication`.
  - `theScenariosAfterAFailureRunInOneMoreCall`: two `load` calls; the second configuration has only the third scenario.
  - `afterAHangTheOthersDoNotRun`: `not run: the application did not answer`; one `load` call.
  - `theApplicationEndsDuringTheJob`: the fake releases `app.lock` (the test holds it through `LockChild` and kills the child) and writes no end file; the run ends within 2 s; the scenario in work has ERROR `the application ended`; the others `not run: the application ended`; exit code 1.
  - `atTheLimitTheRunnerStopsAndKillsNothing`: `--timeout 1`; the fake never ends; the stop file exists; the scenario has HANG; the process of the fake application lives.
  - `aRefusalOfTheAgentIsAnErrorOfTheRun`: the answer `a job is in progress`; the scenarios have `not run: a job is in progress`; exit code 2.
  - `theStopFileGivesTheStoppedResult`: as the stopped run of today (`run stopped by the user`, `"stopped": true`).
  `MainTest`: `runningWithBuildGives2`; `runningWithoutSessionGives2`; `runningWithoutAnApplicationGives2` (`run: no running application of this session`, no run folder); `runningOnAJreGives2` (seam: attacher null).
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Keep the fresh path of `SuiteRunner.run` and `SuitePlan` unchanged where the mode is not set.
- [ ] **Step 4: Run the focused tests, then `-pl smoker-cli -am test`.** Expected: PASS.
- [ ] **Step 5:** `caffeinate -d mvn -B verify` and `-Plocale-tr` (`smoker-core` changed).
- [ ] **Step 6: Commit.** `WP-15: run --session --running (R-82, R-84)`. README "Session folder": the option, the field `application`, the note.

---

### Task 10: CLI: `record --session --running` (R-82)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/RecordSession.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java` (`record`: the option reaches `RecordSession.run`)
- Test: `smoker-cli/src/test/java/smoker/cli/RecordSessionTest.java`

**Interfaces:**
- Consumes: as Task 9.
- Produces: with `--running`, `Recording` runs no `before` and no `after`, starts no process, and writes `agent.cfg` with the keys of today and `stay=true`, `endFile=<record>/agent-end`, `resetCommand.N`, `resetTimeoutS.N`, `resetScenario`; it calls `AgentCall.call` with `<record>/ack.json`. The end: `agent-end` exists; or `app.lock` is free (`error` `the application ended`); or, after the stop file, `3 x stopTimeoutMs` pass (`forced` true, `error` `the agent did not answer; the application was left`). `record-result.json` gets `"left": true` and has no `exit`. A last event `phase` `failed` in `events.jsonl` gives `error` with its text. `record.json` gets `"application"`.

- [ ] **Step 1: Write the failing tests** (the fake attacher of Task 9, here it writes events and the end file):
  - `aRecordingInTheRunningApplicationStartsNoProcess`: no `app-output.log` in the record folder; no `before` marker; `agent.cfg` has `stay`, `endFile`, `controlDir`, `stopFile` and the three reset keys; `record.json` has `"application": "connected"`.
  - `theStopFileGivesLeftTrue`: `record-result.json` has `left` true, `stopRequested` true, `forced` false, no `exit`; exit code 0; `record.lock` is free.
  - `aSilentAgentAfterTheStopGivesForcedAndKillsNothing`: `stopTimeoutMs` 300 in the suite; `forced` true; the error text; the process of the fake application lives.
  - `theApplicationEndsDuringTheRecording`: the end comes within 2 s; `error` `the application ended`.
  - `phaseFailedGivesItsError`: the fake writes `{"t":"phase","phase":"failed","error":"reset: exit code 1"}` and the end file; `error` is `reset: exit code 1`; `left` true.
  - `runningWithBuildGives2`, `runningWithoutAnApplicationGives2`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** The fresh path of `Recording` stays unchanged.
- [ ] **Step 4: Run the focused tests, then `-pl smoker-cli -am test`.** Expected: PASS.
- [ ] **Step 5: Commit.** `WP-15: record --session --running (R-82)`. README "Record folder": `left`, `application`.

---

### Task 11: Server: the application requests, the state, the reason `application` (R-84)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/UiApp.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/UiApi.java`, `UiCommand.java`, `UiRuns.java:322`, `UiRecord.java:581`, `SessionData.java`
- Test: `smoker-cli/src/test/java/smoker/cli/UiAppTest.java`, `UiApiTest.java`, `UiRunsTest.java`, `UiRecordTest.java`, `SessionDataRunsTest.java`

**Interfaces:**
- Consumes: `RunningApp`, `AppCommand.connectable`, `Attach`, `UiRuns.Starter`, `SessionBuild.list`.
- Produces `UiApp`:
  ```java
  UiApp(Path home, Path agentJar, UiRuns.Starter starter, Attach.Attacher attacher, SessionList sessions);
  static final class AppState {
      boolean available; String state;            // none | running | ended | working
      String kind; Boolean own; Ref session; String folder;
      Long pid; String name; String java; String since; String build;
      String busy; String lastError;
  }
  static final class Ref { String id; String name; }
  AppState state(Path sessionFolderOrNull);       // own is set only with a folder
  List<Attach.Vm> processes() throws IOException;
  void start(Path sessionFolder, Path buildOrNull) throws UiRuns.Refused;      // 409 with the text
  void connect(Path sessionFolder, long pid, Path buildOrNull) throws UiRuns.Refused;  // a pid that is not in the list: the 400 type that UiApi maps today
  void close() throws UiRuns.Refused;  void disconnect() throws UiRuns.Refused;  void restart() throws UiRuns.Refused;
  boolean runningFor(Path sessionFolder);         // state running and owns
  boolean runningForAnother(Path sessionFolder);
  ```
  One child at a time (`app: a request is in progress`). The child command is `<java> -cp <class path> smoker.cli.Main app <sub> --home <home> [--session …] [--agent …] [--pid …] [--build …]`, with the output appended to `<home>/app/cli-output.log`. After a child with an exit code that is not 0, `lastError` is the last line of the output of that child that starts with `app:`; the next request clears it.
- Produces routes (spec 9.1): `GET /api/v1/app`, `GET /api/v1/app/processes`, `POST /api/v1/sessions/{id}/app/start`, `POST /api/v1/sessions/{id}/app/connect`, `POST /api/v1/app/close`, `POST /api/v1/app/disconnect`, `POST /api/v1/app/restart`. Each `POST` gives 202 with an empty object.
- Produces in the session detail: `SessionDetail.app` (the `AppState` with `own`); `RunPart.running` and `RecordPart.running` (Boolean, true for an own running application); the reason `application` directly before `machine` in both parts.
- Produces in `UiRuns.start` and `UiRecord.start`: `--running` in the child command when `app.runningFor(folder)`; a `build` in the body is then 400 `run: --build cannot be used with the running application`.

- [ ] **Step 1: Write the failing tests.**
  `UiAppTest` (a fake `Starter` that records the command and returns a process of `FakeCommand`):
  - `theStateFollowsTheFolder`: none; running and started; running and connected; ended; each with the fields of the record.
  - `aDamagedRecordGivesNo500`: state `running`, `session` null, `folder` null, no exception; with a free lock `ended`.
  - `theSessionIsARefWhenItIsInTheList`, and `theFolderShowsWhenItIsNot`.
  - `aSecondRequestIs409`; `workingShowsTheVerb`; `aFailedChildGivesLastError` (the child prints `app: no answer of the agent in 60 s` and ends with 2).
  - `theChildCommandOfEachRequest`: the exact word lists.
  - `connectWithAPidThatIsNotInTheListIs400`: the text `app: no Java process 99999 in the list`; no child.
  - `notAvailableWithoutTheAttachModule`: attacher null; `available` false; each `POST` gives 409 with the `jdk.attach` text.
  `UiApiTest`: each route without the token gives 401; each `POST` with a wrong `Origin` gives 403; `startWithABuildThatIsNotInTheListIs400`; `GET /api/v1/sessions/{id}` has the part `app`.
  `UiRunsTest`, `UiRecordTest`: `theReasonIsApplicationForAForeignRunningApplication` (the refused text `run: an application of another session is running`); `anOwnRunningApplicationAddsRunning` (the child command has `--running` and no `--build`); `aBuildWithAnOwnRunningApplicationIs400`.
  `SessionDataRunsTest`: a run with `"application": "connected"` in `job-result.json` shows `application` in the run summary and the run detail.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** `UiCommand` makes one `UiApp` and gives it to `UiApi`, `UiRuns` and `UiRecord`. The state read opens `app.json` only for the time of one read.
- [ ] **Step 4: Run the focused tests, then `-pl smoker-cli -am test`.** Expected: PASS.
- [ ] **Step 5: Commit.** `WP-15: server: the application requests and the state (R-84)`. README "Web UI": the requests and the home folder entry `app/`.

---

### Task 12: Pages: the application line and `Connect…` (R-84)

**Files:**
- Modify: `smoker-ui/src/main/frontend/src/types.ts`, `api.ts`
- Create: `smoker-ui/src/main/frontend/src/components/ApplicationLine.tsx`, `ConnectPanel.tsx`
- Create: `smoker-ui/src/main/frontend/src/lib/appPoll.ts`
- Modify: `smoker-ui/src/main/frontend/src/pages/SessionLayout.tsx`, and the frame component that holds the run control (`components/AppBar.tsx` or `pages/Shell.tsx`)
- Create or modify: one CSS file of `src/styles/` for the line
- Test: `ApplicationLine.test.tsx`, `ConnectPanel.test.tsx`, `lib/appPoll.test.tsx`, `api.test.ts`

**Interfaces:**
- Consumes: the routes and the `AppState` of Task 11; `lib/buildChoice.ts` (`useBuildToSend`); `components/Ask.tsx`; `components/RowList.tsx`; `components/BuildSelect.tsx`.
- Produces in `types.ts`: `interface AppState { available: boolean; state: 'none' | 'running' | 'ended' | 'working'; kind?: 'started' | 'connected'; own?: boolean; session?: { id: string; name: string } | null; folder?: string; pid?: number; name?: string; java?: string; since?: string; build?: string; busy?: 'start' | 'connect' | 'close' | 'disconnect' | 'restart' | null; lastError?: string | null }`; `SessionDetail.app?: AppState`; `interface AppProcess { pid: number; name: string }`.
- Produces in `api.ts`: `getApp()`, `getAppProcesses()`, `startApp(id, build?)`, `connectApp(id, pid, build?)`, `closeApp()`, `disconnectApp()`, `restartApp()`.
- Produces `useAppPoll()` in `lib/appPoll.ts`: reads `getApp()` each 4000 ms while `document.visibilityState` is not `hidden`; when the JSON text of the answer differs from the last one, it calls `revalidate()` one time; a read does not start while the last one runs; a failed read is ignored. `SessionRoute` calls it.
- Produces `<ApplicationLine id session />` and `<ConnectPanel id builds onDone />`.

- [ ] **Step 1: Write the failing tests** (texts from spec 10.1 and 10.2, character for character):
  `ApplicationLine.test.tsx`: `not running shows Start and Connect`; `Start sends the build of the build choice`; `starting shows no button` (`working`, `start`); `restarting shows Restarting…`; `a started application shows Restart and Close`; `a connected application shows the pid, the name, Restart and Disconnect`; `the application of another session shows a link and no button`; `ended shows Clean up, and the click sends close without a question`; `Close asks its question, and Cancel sends nothing`; `Disconnect asks its question`; `Restart of a started application asks its question`; `Restart of a connected application names the pid in the question`; `the buttons are disabled during a run, with the reason`; `the last error shows as a warn text`; `not available shows the hint and no button`; `the line is absent when the detail has no app part`.
  `ConnectPanel.test.tsx`: `the list shows pid and name`; `an empty list shows the hint`; `Refresh reads the list again`; `Connect is disabled until a row is selected`; `Connect sends the pid and the build`; `a session without a build list shows no select`; `a refusal shows its text at the panel and the panel stays open`.
  `appPoll.test.tsx`: `a changed answer revalidates one time`; `the same answer does not revalidate`; `a hidden document makes no request`; `no second read starts while one runs`.
  `api.test.ts`: the method, the path and the body of the seven functions.
- [ ] **Step 2: Run them.** `npm test -- ApplicationLine ConnectPanel appPoll api`. Expected: FAIL.
- [ ] **Step 3: Implement.** Load the `impeccable` skill first. The line shows on each page of a session that has the run control. Secondary buttons only: the screen keeps its one primary button, except in the open `ConnectPanel`, whose primary button is `Connect`.
- [ ] **Step 4: Run** `npm run build` (type check, Vitest, Vite build). Expected: PASS.
- [ ] **Step 5: Look at it.** Start `ui` with the demo session; see the line at 1280, 760 and 480 px in both themes; no horizontal scroll at 320 px.
- [ ] **Step 6: Commit.** `WP-15: pages: the application line and Connect (R-84)`. README "Session workplace".

---

### Task 13: Pages: run, record and runs with a running application (R-84)

**Files:**
- Modify: `smoker-ui/src/main/frontend/src/components/RunControl.tsx`, `RecordStart.tsx`, `BuildSelect.tsx` (only if the replacement text needs it)
- Modify: `smoker-ui/src/main/frontend/src/pages/Record.tsx`, `Runs.tsx`, `RunWorkbench.tsx` or `RunScenarioFacts.tsx` (the row `Application` and the HANG sentence), `RunLivePanels.tsx`
- Modify: `smoker-ui/src/main/frontend/src/types.ts` (`RunPart.running`, the reason `application`, `RunSummary.application`, `RunDetail.application`, the phases `resetting` and `failed`)
- Test: `RunControl.test.tsx`, `Record.test.tsx`, `Runs.test.tsx`, `RunWorkbench.test.tsx`, `RunLivePanels.test.tsx`

**Interfaces:**
- Consumes: Task 11 data, Task 12 types.

- [ ] **Step 1: Write the failing tests** (texts from spec 10.3 and 10.4):
  `RunControl.test.tsx`: `an own running application hides the build select and shows In the running application`, with the build name when the detail has one; `a start then sends no build`; `a foreign running application disables Run with the reason An application of the session "walk" is running.`; `the stop question has The application stays open.` only for a run with `application`.
  `RecordStart` tests in their present file: the same three cases for `Record a scenario` and `Record more steps`.
  `Record.test.tsx`: `the phase resetting shows The application resets…`; `the end question has The application stays open.`; `a failed phase shows the ended state with its error`.
  `Runs.test.tsx`: `a row of a job in the running application has running application in its second text`.
  `RunWorkbench.test.tsx`: `Run details has the row Application` with each of the three values; `a HANG scenario of such a run shows the Restart sentence`; `a fresh run shows no such sentence`.
  `RunLivePanels.test.tsx`: `the live page shows In the running application beside the origin`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Load the `impeccable` skill first.
- [ ] **Step 4: Run** `npm run build`. Expected: PASS.
- [ ] **Step 5: Commit.** `WP-15: pages: run, record and runs with a running application (R-84)`. README "Run from the UI", "Record from the UI", "Run workbench".

---

### Task 14: `SelfTestIT`, documents, audit, Windows procedure, completion

**Files:**
- Modify: `smoker-it/src/test/java/smoker/it/SelfTestIT.java` (one new test; the CLI of this test runs on the JDK of Maven, the demo on the Java of `-Djvm`)
- Modify: `smoker-demo` only if the test needs a reset scenario file or a marker command that does not exist
- Modify: `README.md`, `docs/architecture.md` (decision 3, section 3c, the class map), `docs/development-plan.md` (the task list: DONE), `CLAUDE.md` (spec 12, the commands, the `SelfTestIT` paragraph, a state entry), `PRODUCT.md`
- Create: `docs/wp-15-windows-check.md`

**Interfaces:**
- Consumes: all tasks.

- [ ] **Step 1: Write `SelfTestIT#aRunningApplicationServesJobsAndHoldsTheMachine`** with the steps 1 to 11 of spec 14.3. The home folder of this test is `it-work/home Çağrı Ö` (Review Focus 1). The two Java paths: `toolJava` = `java.home` of the Maven JVM; `appJava` = the value of `-Djvm`, else the same. Assert in step 1 that `app.json` has the Java version of `appJava`.
- [ ] **Step 2: Run it alone.** `caffeinate -d mvn -B verify -Dit.test=SelfTestIT#aRunningApplicationServesJobsAndHoldsTheMachine -Dfailsafe.failIfNoSpecifiedTests=false`. Then with a JRE 8: add `"-Djvm=/Library/Java/JavaVirtualMachines/temurin-8.jdk/Contents/Home/bin/java"`. Expected: PASS two times each. A failure here is a defect of Tasks 1 to 11: repair it there, with a unit test that fails first.
- [ ] **Step 3: Full builds.** `caffeinate -d mvn -B verify`, `caffeinate -d mvn -B verify -Plocale-tr`, and one `caffeinate -d mvn -B verify "-Djvm=<JRE 8>"`. Expected: all pass, IT 27. Write the counts of each module.
- [ ] **Step 4: Documents.** The list of spec 15. Search the project for each changed name (`rg -n "exitWhenDone|stopFile|machine.lock|record-result|one application at a time" README.md docs CLAUDE.md`) and correct each place that the change makes wrong. README "Running application" has the seven parts of spec 11 and the limits of spec 18. Mark each fact that no test showed as "not tested".
- [ ] **Step 5: Audit.** Run the Impeccable audit on the changed views (the application line in each state, `Connect…`, the run control, the record page, `Run details`) at 1280, 480 and 320 px in both themes. Repair each P0 and P1 finding, with a test where a test can show it. Write the open P2 and P3 findings into the state entry of `CLAUDE.md`.
- [ ] **Step 6: Windows CI.** Push to `hosted-check/wp-15-running-application`. Expected: `default` and `locale-tr-jre8` pass, and the new test ran in both. Repair what fails, at its root.
- [ ] **Step 7: Write `docs/wp-15-windows-check.md`** for the owner (spec 14.4), with numbered checks, the expected result of each, and a clean-up part. It names that Rex ends the process tree of a command, so `ui` must stay in an open window for the whole check.
- [ ] **Step 8: Commit and open the pull request.** `WP-15: integration test, documents, Windows check procedure (R-80 to R-85)`. The description lists the updated documents. WP-15 is "code complete" until the owner passes the Windows check (spec 14.5); do not write "complete" before that.
