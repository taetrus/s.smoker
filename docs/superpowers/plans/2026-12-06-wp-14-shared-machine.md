# WP-14 Web UI, Part 5: One Shared Machine for People and Pipelines Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A pipeline job and a person at the web UI use the session folders of one machine safely: one application at a time, a job that waits, a build that each run names, and a result that says who started it.

**Architecture:** `run --session` and `record --session` take one lock file in the home folder of the tool (`<home>/machine.lock`) before they start an application; `--wait` waits for it and shows itself with two files in `<home>/wait/`. The suite file gets the token `{build}`; `session.json` gets a default build folder and a folder of builds. The UI server starts the same commands with `--home`, `--origin ui` and `--build`, reads who waits, and lists the builds. The agent does not change.

**Tech Stack:** Java 8 source level, Maven on JDK 21 or later, JUnit 4, relocated Gson (`smoker.core.io.Json`), JDK `com.sun.net.httpserver`, `java.nio.channels.FileLock`. Front end as in WP-16: React 19, TypeScript, React Router (Data mode), Vitest, React Testing Library. No new npm package.

**Spec:** `docs/superpowers/specs/2026-12-06-wp-14-shared-machine-design.md` (approved by the owner on 2026-12-06). Base: the WP-10, WP-11, WP-13 and WP-16 designs that it names. The spec wins where this plan and the spec differ.

## Global Constraints

- Java 8 source level in all Java code: no `var`, `List.of`, `String.isBlank`, `Files.readString`. JSON only through `smoker.core.io.Json`.
- No new runtime dependency in the agent jar or the CLI jar. No new npm package. No change in `smoker-agent`.
- All case conversion uses `Locale.ROOT`. All new CLI and server texts are ASCII.
- The server starts a child process only on a request of the user. The server deletes no wait file and writes no file of a session without a request of the user.
- A run request or a record request of the browser names a build by a name of the list of the server, never by a path (spec section 2, anti-goals).
- A job needs no running `ui`. A job never stops a run or a recording of another starter.
- Exit code 3 has one meaning: the machine was busy, and no application and no `before` command started.
- A session without `build` and a suite without `{build}` behave as today. `run --suite`, `run --scenarios` and `record` without `--session` take no lock. Their present tests pass without a change of their assertions.
- A file that holds data and a file that holds a lock are two files (the Java lock is mandatory on Windows). A reader opens a file only for the time of one read.
- Replace the token with `String.replace`, never with `replaceAll`: a Windows path has `\` and can have `$`.
- New Java classes, all in `smoker.cli`: `MachineLock`, `SessionBuild`. New front-end files: `components/BuildSelect.tsx`, `components/WaitingLine.tsx`, `lib/buildChoice.ts`.
- The pages use the present components and the tokens of `DESIGN.md`. No UI component library. Each UI task (Tasks 9 and 10): load the `impeccable` skill before the first UI code, give it `DESIGN.md` and `.impeccable/surfaces/smoker-ui-src-main-frontend.md` as the fixed direction, and run `impeccable detect` on the changed files before the task is complete; the result must be `[]`.
- Documents in Simplified Technical English. When a task adds an option, a field, an API path, a file or a rule that a user sees, it updates `README.md` in the same commit. State only facts that a build, a test or a run showed; mark each other fact "not tested".
- Branch `wp-14-shared-machine`. Commit messages start with `WP-14:` and name the requirement (R-73 to R-77). Never `git add -A`. The repository config sets the noreply author address; do not change it.
- One Maven build at a time, in the foreground only, with the prefix `caffeinate -d` on macOS. Do not type into the demo windows while the integration tests run.
- Focused Java run: `mvn -B -pl smoker-cli -am test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false`. Focused UI run: `npm test -- <file>` in `smoker-ui/src/main/frontend`.
- After a change to `smoker-core` (Task 5): `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`.

## Review Focus

1. A home folder whose path has a blank and a non-ASCII character (`C:\Users\Çağrı Ö\.smoker`): the lock, the wait files and the `--home` argument of the child work (Task 1 `aHomeWithABlankAndANonAsciiCharacter`, Task 7 `theChildGetsTheHomeAsOneArgument`).
2. A build folder whose path has `\`, `$` and a blank (`D:\builds\p2 (x64)\$new`): the token becomes that text, character for character (Task 4 `aBuildPathWithABackslashADollarAndABlankIsPlainText`).
3. `--copy-to` names a folder inside the session folder (`<session>/runs/x`, `<session>/scenarios/out`): the command refuses it, so the copy cannot copy into itself and the next run cannot delete it (Task 6 `copyToInsideTheSessionGives2`).
4. A foreign or half-written file in `<home>/wait/` (`wait-zz.json` with `{`, a folder, `notes.txt`): the session detail skips it and gives no 500 (Task 8 `aDamagedWaitFileIsSkipped`).
5. A person breaks `suite.json` or removes the default build folder while a job waits: after the wait the job gives exit code 2 with the text of the file, makes no run folder and frees the machine (Task 2 `aSuiteThatBreaksDuringTheWaitGives2AndFreesTheMachine`).

## Names and shapes that more than one task uses

Home folder: `MachineLock.home(option)`: the option when given, else `<user.home>/.smoker`; absolute and normalized. Files: `<home>/machine.lock`; `<home>/wait/wait-<token>.json` and `<home>/wait/wait-<token>.lock`, `<token>` = 8 lower-case hexadecimal characters.

Limits: try window 2000 ms; wait poll 500 ms; `--wait` 0 to 86400; `--origin` 1 to 200 characters; `waiting` at most 20; build list at most 50; build name `[A-Za-z0-9._-]{1,100}`, not `.` and not `..`.

`Main.EXIT_BUSY = 3`.

CLI and server texts (exact; `<…>` is a value; `record` in place of `run` where the command is `record`):

| Case | Where | Status or exit | Text |
|---|---|---|---|
| machine lock still held | CLI | 3 | `run: the machine is busy` |
| the wait starts | CLI | — | `run: the machine is busy; waiting at most <n> s` |
| the wait ends with the lock | CLI | — | `run: the machine is free after <n> s` |
| home folder cannot be made | CLI | 2 | `run: cannot make the home folder <path>: <error>` |
| wrong `--wait` | CLI | 2 | `run: --wait must be a whole number of seconds from 0 to 86400` |
| `--wait` with `--run-id` | CLI | 2 | `run: --run-id cannot be used with --wait` |
| `--wait`, `--home`, `--origin`, `--copy-to` without `--session` | CLI | 2 | `run: --<option> needs --session` |
| suite has the token, no build | CLI | 2 | `run: the suite has {build}: give --build, or set build.default in session.json` |
| `--build`, suite without the token | CLI | 2 | `run: --build needs the token {build} in the suite file` |
| build is not a folder | CLI | 2 | `run: the build is not a folder: <path>` |
| token in `scenarios` or `resetScenario` | CLI | 2 | `suite: {build} is not permitted in '<field>'` |
| wrong `--origin` | CLI | 2 | `run: --origin must have 1 to 200 characters and no control character` |
| `--copy-to` exists and is not an empty folder | CLI | 2 | `run: --copy-to is not an empty folder: <path>` |
| `--copy-to` inside the session folder | CLI | 2 | `run: --copy-to must not be in the session folder` |
| copy error | CLI | 2 or more | `run: copy: <message>` |
| build name not in the list | server | 400, `field` `build` | `run: the build <name> is not in the list` |
| token, no default, no build in the request | server | 400, `field` `build` | `run: choose a build` |
| build in the request, suite without the token | server | 400, `field` `build` | `run: the suite file has no {build}` |
| machine lock held, no run and no recording of a listed session | server | 409 | `run: the machine is in use` |

JSON shapes:

```
session.json            "build": { "default": "<path>", "dir": "<path>" }        each optional, one required
wait-<token>.json       { "session": "<abs path>", "origin": "<text>", "build": "<abs path>", "since": <ms>, "limitS": <n> }
job-result.json,
job-progress.json       + "origin": "<text>", "build": "<abs path>"               each absent when the run has none
record/record.json      + "build": "<abs path>"
GET .../builds          { "token": true, "default": { "name", "path", "exists" }, "list": [ { "name", "modifiedAt" } ] }
session detail          run.waiting: [ { "sessionId"?, "sessionName", "origin"?, "build"?, "since", "limitS" } ]
                        run.reason and record.reason: + "machine"
                        session.buildDefault, session.buildDir                    the texts of session.json, absent when not set
run summary             + "origin", "build"
GET .../record          + "build"
POST .../runs, .../record   body + "build": "<name>"                              absent, null or "" = the default
PUT /sessions/{id}      body + "buildDefault", "buildDir"                         "" removes the field
```

---

### Task 0: Commit this plan

- [ ] **Step 1:** `git add docs/superpowers/plans/2026-12-06-wp-14-shared-machine.md` and commit with `WP-14: implementation plan (R-73 to R-77)`. The design is in commit 4f45439 of this branch.

### Task 1: `MachineLock`: the lock and the wait files (R-73, R-74)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/MachineLock.java`
- Modify: `smoker-cli/src/test/java/smoker/cli/LockChild.java` (new mode), `smoker-cli/src/main/java/smoker/cli/UiCommand.java:90` (use `MachineLock.home`), `smoker-cli/pom.xml` (Surefire `user.home`)
- Test: `smoker-cli/src/test/java/smoker/cli/MachineLockTest.java`

**Interfaces:**
- Consumes: `SessionRuns.lock(Path folder, String fileName, long waitMs)`, `SessionRuns.isLocked(Path folder, String fileName)`, `SessionRuns.InUse`, `Json.writeAtomic`, `Json.read`.
- Produces:

```java
final class MachineLock {
    static final String FILE = "machine.lock";
    static final String WAIT = "wait";
    static final long WINDOW_MS = 2000;
    static final long POLL_MS = 500;
    static final int MAX_WAITING = 20;

    /** The lock is still held after the window, or after the wait. */
    static final class Busy extends IOException {}

    /** The content of wait-<token>.json. A null field is not in the file. */
    static final class Waiter { String session; String origin; String build; long since; long limitS; }

    static Path home(String option);
    /** Makes the home folder. waitS 0 = the window only. info and log can be null when waitS is 0. */
    static Closeable take(Path home, long waitS, Waiter info, PrintStream log) throws IOException;
    static boolean isHeld(Path home);
    /** The pairs whose lock is held, the oldest first, at most MAX_WAITING. Throws no exception. */
    static List<Waiter> waiting(Path home);
    /** Deletes the pairs whose lock is free. Ignores each error. */
    static void sweep(Path home);
}
```

- [ ] **Step 1: Test seam.** In `smoker-cli/pom.xml`, give Surefire the system property `user.home` = `${project.build.directory}/test-home` (`systemPropertyVariables combine.children="append"`), so that no unit test touches the real home folder. `LockChild` gets the mode `holdFile <folder> <fileName>`: it takes `SessionRuns.lock(folder, fileName, 2000)`, prints `locked`, waits for a line on stdin and ends.
- [ ] **Step 2: Write the failing tests** in `MachineLockTest` (each test uses a temporary folder as the home):
  - `theDefaultHomeIsBelowUserHome`: `home(null)` equals `Paths.get(System.getProperty("user.home"), ".smoker")` made absolute; `home("x")` is absolute and normalized.
  - `takeMakesTheHomeAndHoldsTheLock`: the folder did not exist; after `take(home, 0, null, null)` `isHeld(home)` is true; after `close()` it is false; `machine.lock` stays.
  - `aSecondTakeInTheSameJvmIsBusyAfterTheWindow`: `Busy`, and the call took 2000 ms or more and less than 4000 ms.
  - `aLockOfAChildProcessIsBusyAndAKilledChildFreesIt`: `LockChild holdFile <home> machine.lock`; `take` gives `Busy`; `destroyForcibly` and `waitFor`; `take` passes.
  - `aLockTestDuringTheWindowDoesNotMakeBusy`: a thread calls `isHeld(home)` in a loop for 1 s while `take(home, 0, …)` runs on a free lock: `take` passes.
  - `theWaitWritesItsFilesAndTakesTheLockAfterTheRelease`: the lock is held; a thread calls `take(home, 30, info, log)` with `origin` `pipeline 1`; within 4 s `waiting(home)` has one entry with `origin` `pipeline 1`, `limitS` 30 and the `session` of `info`; the holder closes; `take` returns within 2 s; `home/wait` has no file; the log has `run: the machine is busy; waiting at most 30 s` and a line that matches `run: the machine is free after \d+ s`.
  - `theLimitGivesBusyAfterTheLimitAndNotBefore`: `take(home, 3, info, log)` on a held lock gives `Busy` after 3000 ms or more and less than 5000 ms; `home/wait` has no file.
  - `aLimitBelowTheWindowWritesNoWaitFile`: `take(home, 1, info, log)` gives `Busy` after 2000 ms or more; the log is empty.
  - `aPairWithAFreeLockIsNotCountedAndIsSwept`: write `wait-0000aaaa.json` and `wait-0000aaaa.lock` by hand, no lock; `waiting(home)` is empty; a `take` on a free lock deletes both.
  - `waitingIsSortedBySinceAndHasAtMost20`: 22 pairs whose `.lock` files this JVM locks with `SessionRuns.lock`: 20 entries, `since` ascending.
  - `aHomeWithABlankAndANonAsciiCharacter`: the home `Çağrı Ö/.smoker`: `take`, `isHeld`, a wait pair and `waiting` work.
- [ ] **Step 3: Run** `mvn -B -pl smoker-cli -am test -Dtest=MachineLockTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: compile error, `MachineLock` does not exist.
- [ ] **Step 4: Implement `MachineLock`.** `take`: `Files.createDirectories(home)`; `SessionRuns.lock(home, FILE, WINDOW_MS)`; on `InUse` with `waitS * 1000 <= WINDOW_MS` throw `Busy`; else print the wait line, write the pair (the `.lock` first, locked with `SessionRuns.lock(waitFolder, name, 0)`; then the `.json` with `Json.writeAtomic`), try `SessionRuns.lock(home, FILE, 0)` each `POLL_MS` until `start + waitS` seconds, delete the pair in each case, and print the free line or throw `Busy`. The limit counts from the call of `take`. Call `sweep(home)` after each lock that `take` gets. `waiting` skips a file that is not a regular file, that `Json` cannot read, or whose name does not match `wait-[0-9a-f]{8}\.json`. In `UiCommand`, replace the default home expression with `MachineLock.home(o.get("home"))`.
- [ ] **Step 5: Run** the command of Step 3, then `-Dtest='UiCommand*,SessionRunsTest'`. Expected: PASS.
- [ ] **Step 6: Commit** `WP-14: machine lock and wait files (R-73, R-74)`.

### Task 2: `run --session` takes the machine lock; `--home`, `--wait`, exit code 3 (R-73, R-74)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java` (`runSession`, lines 138-246; `run`, lines 266-274; the usage text, lines 726-727), `smoker-it/src/test/java/smoker/it/SelfTestIT.java:1113,1934` (add `--home`), `README.md` ("Session folder")
- Test: `smoker-cli/src/test/java/smoker/cli/MainTest.java`

**Interfaces:**
- Consumes: `MachineLock.home`, `MachineLock.take`, `MachineLock.Busy`, `MachineLock.Waiter` (Task 1).
- Produces: `static final int Main.EXIT_BUSY = 3`; the options `home` and `wait` in `SESSION_OPTIONS`; the sequence of `runSession`: option checks, session file, suite check, machine lock, run id and run folder, run lock, run, delete of old runs, release of the run lock, release of the machine lock.

- [ ] **Step 1: Write the failing tests** in `MainTest` (use the helpers of the present session tests; the home is a temporary folder given with `home`):
  - `waitWithAWrongValueGives2`: `-1`, `86401`, `1.5`, `x` each give 2 and the text of the table.
  - `waitWithRunIdGives2`, `waitAndHomeWithoutSessionGive2` (texts of the table).
  - `aHomeThatCannotBeMadeGives2`: `home` is a path below a regular file; exit 2, the text starts with `run: cannot make the home folder`.
  - `aBusyMachineGives3AndMakesNoRunFolder`: this JVM holds `MachineLock.take(home, 0, null, null)`; `Main.run(options("session", s, "agent", "a.jar", "home", home))` gives 3, System.err has `run: the machine is busy`, and `runs/` has no subfolder.
  - `aBusyMachineKeepsTheFolderOfRunId`: as above with `run-id` and a run folder that exists (the server made it): 3, and the folder stays as it was.
  - `theRunIdIsMadeAfterTheLock`: the lock is held; a thread runs `Main.run` with `wait` 30; after 2500 ms the holder releases; the run id of the new folder names a second that is not before the second of the release.
  - `aSuiteThatBreaksDuringTheWaitGives2AndFreesTheMachine`: as above, and the test writes `{` to `suite.json` before the release: exit 2 with a `suite:` text, no run folder, `MachineLock.isHeld(home)` false.
  - `theMachineLockIsFreeAfterARun`: after a run that gives 0, 1 or 2 (three present fixtures), `MachineLock.isHeld(home)` is false.
- [ ] **Step 2: Run** `-Dtest=MainTest`. Expected: the new tests FAIL.
- [ ] **Step 3: Implement.** In `runSession`: check `wait` and its pair with `run-id`; remove `home` and `wait` from `suiteOptions`; after the suite check and before the run id, call `MachineLock.take(home, waitS, info, System.err)` with `info.session` = the absolute session folder, `info.since` = now, `info.limitS` = `waitS`; `Busy` gives the busy text and `EXIT_BUSY`; another `IOException` of `createDirectories` gives the home text and 2. Move the present code from "the run id" to the end into the `try` of the machine lock; release the machine lock last. Read the suite again after the lock (the present read inside `runSuite` does this). In `run`, refuse `wait` and `home` without `session`. Add `[--home <folder>] [--wait <s>]` to the usage text.
- [ ] **Step 4: Run** `-Dtest='MainTest,SessionRunsTest,SuiteRunnerTest'`. Expected: PASS, the present tests without a change of their assertions.
- [ ] **Step 5: `SelfTestIT`.** Give the two direct `run --session` calls (lines 1113 and 1934) `--home <a folder below the work folder of the test>`. A `ui` of the same test uses the same folder.
- [ ] **Step 6: README.** In "Session folder": the option list of `run --session`, a step "machine lock" before the run id, the table of the exit codes (spec section 9) with code 3, and `--wait` with its four steps (spec 6.2). Mark as "not tested" what no test showed.
- [ ] **Step 7: Run** `caffeinate -d mvn -B verify`. Expected: PASS.
- [ ] **Step 8: Commit** `WP-14: run --session takes the machine lock; --home, --wait, exit code 3 (R-73, R-74)`.

### Task 3: `record --session` takes the machine lock (R-73)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/RecordSession.java` (`OPTIONS`, line 58; `run`, lines 114-174), `smoker-cli/src/main/java/smoker/cli/Main.java` (usage text of `record`), `README.md` ("Record folder")
- Test: `smoker-cli/src/test/java/smoker/cli/RecordSessionTest.java`

**Interfaces:**
- Consumes: `MachineLock.home`, `MachineLock.take`, `MachineLock.Busy`, `Main.EXIT_BUSY`.
- Produces: the option `home` of `record --session`; the machine lock is held from before step 3 of `run` (the record folder) until `Recording.run()` returns.

- [ ] **Step 1: Write the failing tests:**
  - `aBusyMachineGives3AndChangesNoFileOfTheRecordFolder`: the record folder holds `record.json` and `draft/x.json` of an earlier recording; this JVM holds the machine lock; exit 3, System.err has `record: the machine is busy`, and the two files have the same bytes.
  - `theMachineLockIsHeldDuringTheRecordingAndFreeAfterIt`: with the fake application of the present tests, `MachineLock.isHeld(home)` is true while the application lives and false after the command returns, also when a `before` command fails (exit 2).
  - `aHeldRecordLockStillGivesTheTextOfToday`: only `record.lock` is held: exit 2 and `record: a recording of this session is in progress`; the machine lock is free after it.
- [ ] **Step 2: Run** `-Dtest=RecordSessionTest`. Expected: the new tests FAIL.
- [ ] **Step 3: Implement.** Add `home` to `OPTIONS`. After step 2 of `run` (the key) and before step 3, take the lock with `MachineLock.take(home, 0, null, null)`; release it in a `finally` around step 3 and `Recording.run()`.
- [ ] **Step 4: Run** `-Dtest='RecordSessionTest,UiRecordTest,SessionRecordTest'`. Expected: PASS.
- [ ] **Step 5: README** ("Record folder": the option `--home`, exit code 3). **Commit** `WP-14: record --session takes the machine lock (R-73)`.

### Task 4: The `build` field of `session.json` and the token `{build}` (R-75)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionFile.java`, `smoker-cli/src/main/java/smoker/cli/SuiteFile.java`
- Create: `smoker-cli/src/main/java/smoker/cli/SessionBuild.java`
- Test: `SessionFileTest.java`, `SuiteFileTest.java`, new `SessionBuildTest.java` (all in `smoker-cli/src/test/java/smoker/cli/`)

**Interfaces:**
- Produces:

```java
// SessionFile: null when the field is absent; a relative path is resolved against the session folder
final Path buildDefault;
final Path buildDir;

// SuiteFile
static final String BUILD_TOKEN = "{build}";
boolean buildToken;              // app, workDir, a command of before, reset or after, or a log value has the token
void applyBuild(Path build);     // replaces each token with build.toString(); resolves workDir again; no effect without the token

// SessionBuild
/** The build folder of a run, or null when the suite has no token and option is null.
 *  @param prefix "run" or "record"   @param session null for run --suite   @param option the text of --build, or null
 *  @throws IllegalArgumentException with a text of the table (spec 7.3) */
static Path resolve(String prefix, SuiteFile suite, SessionFile session, String option);
```

- [ ] **Step 1: Write the failing tests.**
  - `SessionFileTest`: `buildWithBothFields` (absolute paths stay; a relative `default` is below the session folder); `buildWithOneField` (the other is null); `noBuild` (both null); errors with exit text prefix `session: `: `build` is not an object, `build` is `{}`, an unknown field `build.x`, `build.default` is a number, `build.dir` is `""`. `aBuildFolderThatDoesNotExistIsNoError`. `changeOfTheNameKeepsBuild`: `SessionEdit.change` with `name` leaves `build` in the file.
  - `SuiteFileTest`: `theTokenInEachPermittedField` (`app`, `workDir`, a `before`, a `reset` and an `after` command, `agentConfig.log` as a string and as an array: `buildToken` true; after `applyBuild(Paths.get("/b/x"))` each value has `/b/x` and `workDir` equals `/b/x`); `noTokenGivesFalseAndApplyChangesNothing`; `theTokenInScenariosOrResetScenarioIsAnError` (text of the table, the field name in it); `aBuildPathWithABackslashADollarAndABlankIsPlainText` (the path text `D:\builds\p2 (x64)\$new` as a `Path` of the platform: `app` is `"<that text>\p2.exe" -vmargs {agent}` character for character); `aReaderWithoutABuildKeepsTheToken` (`read` gives `app` with `{build}` and no error).
  - `SessionBuildTest`: one test for each row of spec 7.3, with `run`, `record` and `session` null (`run --suite`): the returned folder or the exact text; `aRelativeOptionIsResolvedAgainstTheCurrentDirectory`; `aBuildThatIsAFileGivesNotAFolder`.
- [ ] **Step 2: Run** `-Dtest='SessionFileTest,SuiteFileTest,SessionBuildTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.** `SessionFile`: add `build` to `FIELDS`, read the object, add the two fields to the constructor; `write` does not change. `SuiteFile`: keep the text of `workDir` and the base folder for `applyBuild`; set `buildToken` in `read`; refuse the token in an entry of `scenarios` and in `resetScenario` before the file checks. `SessionBuild.resolve`: the table of spec 7.3; the result is `toAbsolutePath().normalize()`; the folder test is `Files.isDirectory`.
- [ ] **Step 4: Run** the command of Step 2 and `-Dtest='SessionEditTest,SessionDataTest,LintTest'`. Expected: PASS.
- [ ] **Step 5: Commit** `WP-14: build field of session.json and the token {build} (R-75)`.

### Task 5: `--build` and `--origin` in the commands, and the result fields (R-75, R-76)

**Files:**
- Modify: `smoker-core/src/main/java/smoker/core/model/JobResult.java`, `smoker-cli/src/main/java/smoker/cli/Main.java` (`SUITE_OPTIONS`, `SESSION_OPTIONS`, `runSuite`, `runSession`, `run`, usage), `smoker-cli/src/main/java/smoker/cli/SuiteRunner.java` (lines 104-126, 300-340, 546), `smoker-cli/src/main/java/smoker/cli/RecordSession.java` (`OPTIONS`, `run`, the writer of `record.json`), `README.md` ("Session folder", "Suite file", "Record folder", "Matrix report": the two fields)
- Test: `MainTest.java`, `SuiteRunnerTest.java`, `RecordSessionTest.java`

**Interfaces:**
- Consumes: `SessionBuild.resolve`, `SuiteFile.applyBuild`, `SuiteFile.buildToken` (Task 4).
- Produces: `public String origin;` and `public String build;` in `JobResult` (null = absent in the file); `void SuiteRunner.describe(String origin, String build)` (call before `run`); `static String Main.checkOrigin(String text)` (the error text or null); the options `build` (`run --suite`, `run --session`, `record --session`) and `origin` (`run --session`); the field `build` of `record.json`.

- [ ] **Step 1: Write the failing tests.**
  - `MainTest`: `originWithAWrongTextGives2` (empty, 201 characters, a text with `\n`); `originWithoutSessionGives2`; `aSessionRunUsesTheDefaultBuild` (the fake application writes a marker file into its working folder; `workDir` is `{build}`; the marker is in the default build folder; `job-result.json` has `build` = that absolute path); `buildOptionWinsOverTheDefault`; `noBuildForATokenGives2BeforeTheLock` (exit 2 while this JVM holds the machine lock: the build check comes first); `buildWithoutATokenGives2`; `aBuildFolderRemovedDuringTheWaitGives2` (text `run: the build is not a folder: …`, no run folder); `runSuiteWithBuild` (`run --suite --build`: `job-result.json` has `build`; without `--build` exit 2); `originIsInTheResult` (`origin` `pipeline 4711, a1b2c3d` is in `job-result.json`; a run without `--origin` has no field).
  - `SuiteRunnerTest`: `theFirstProgressFileHasOriginAndBuildAndNoScenario` (a `before` command that waits for a file: while it waits, `job-progress.json` exists, has both fields and an empty `scenarios`); `eachLaterProgressFileKeepsBoth`; `aRunWithoutDescribeWritesNoField`.
  - `RecordSessionTest`: `recordJsonHasTheBuild`; `theRecordingStartsTheApplicationOfTheBuild` (marker file as above); `recordWithoutABuildForATokenGives2` (text with the prefix `record: `).
- [ ] **Step 2: Run** `-Dtest='MainTest,SuiteRunnerTest,RecordSessionTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.** `runSuite`: after `SuiteFile.read`, `Path build = SessionBuild.resolve("run", suite, null, o.get("build"))`, then `suite.applyBuild(build)` and `runner.describe(o.get("origin"), build == null ? null : build.toString())`. `runSession`: in the suite check before the lock, resolve with the session file; put the resolved path into `suiteOptions` as `build` when it is not null, so that `runSuite` checks the folder again after the lock; pass `origin` through. `SuiteRunner`: `jobResult(...)` sets the two fields; for a session run, write the first progress file (no scenario) at the place where the runner deletes an old progress file today, before the first `before` command. `RecordSession`: resolve with the prefix `record` in step 1, apply to the suite, write `build` to `record.json`.
- [ ] **Step 4: Run** the command of Step 2 and `-Dtest='SessionLiveTest,SessionDataRunsTest,ReportTest'`. Expected: PASS.
- [ ] **Step 5: README** (the option rows, the token rules of spec 7.2 and the table of spec 7.3, the two result fields).
- [ ] **Step 6: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS.
- [ ] **Step 7: Commit** `WP-14: --build and --origin; origin and build in the result files (R-75, R-76)`.

### Task 6: `--copy-to` (R-77)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionRuns.java` (new method), `smoker-cli/src/main/java/smoker/cli/Main.java` (`SESSION_OPTIONS`, `runSession`, `run`, usage), `README.md` ("Session folder")
- Test: `SessionRunsTest.java`, `MainTest.java`

**Interfaces:**
- Produces: `static void SessionRuns.copyRun(Path runFolder, Path target) throws IOException` (copies each entry except `run.lock` and `stop-request`, with subfolders; follows no link; makes `target`); the option `copy-to` of `run --session`.

- [ ] **Step 1: Write the failing tests.**
  - `SessionRunsTest`: `copyRunCopiesFilesAndFoldersWithoutTheTwoControlFiles` (a run folder with `job-result.json`, `junit.xml`, `report.html`, `a/run-result.json`, `a/screenshots/s001.png`, `run.lock`, `stop-request`); `copyRunDoesNotFollowALink` (POSIX only, `Assume`).
  - `MainTest`: `copyToThatIsAFileOrANonEmptyFolderGives2` (before the lock: it gives 2 while the machine lock is held); `copyToInsideTheSessionGives2` (`<session>/runs/x` and `<session>/scenarios/out`); `copyToWithoutSessionGives2`; `aRunCopiesItsFolder` (`<folder>/junit.xml`, `report.html` and `job-result.json` exist, `run.lock` does not; the exit code is the code of the run, 0 and 1 in two fixtures); `aBusyMachineMakesNoCopy` (exit 3, the folder does not exist); `aCopyErrorGives2` (the target is made read-only after the option check, POSIX only: System.err has `run: copy: `, exit 2 for a run that gave 0 and for a run that gave 1); `theCopyRunsWhileTheMachineLockIsHeld` (a test seam is not needed: assert that `MachineLock.isHeld(home)` is false only after `Main.run` returns and that the copied `job-result.json` equals the file of the run folder).
- [ ] **Step 2: Run** `-Dtest='SessionRunsTest,MainTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Check the option with the other option checks (the path is made absolute and normalized against the current directory; "inside the session folder" compares with `startsWith` on the normalized absolute paths). After the delete of the old runs, while the run lock and the machine lock are held, copy when the run folder has an entry other than `run.lock`. An `IOException` prints the copy text and sets the exit code to `Math.max(code, 2)`.
- [ ] **Step 4: Run** the command of Step 2. Expected: PASS.
- [ ] **Step 5: README** (the option, the rules of spec section 9). **Commit** `WP-14: --copy-to gives a job its result files (R-77)`.

### Task 7: Server: the children get `--home`, `--origin ui` and `--build`; the build list (R-75, R-76)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionBuild.java`, `UiRuns.java` (constructor line 111, `start` lines 144-205), `UiRecord.java` (`start`, lines 150-207), `UiApi.java` (routes lines 218-244 and 277-282, `routeOf` lines 330-350, `startRecord`), `UiCommand.java:124-127`, `README.md` ("Run from the UI", "Record from the UI", the request list of "Web UI")
- Test: `SessionBuildTest.java`, `UiRunsTest.java`, `UiRecordTest.java`, `UiApiTest.java`

**Interfaces:**
- Consumes: `SessionFile.buildDefault`, `SessionFile.buildDir`, `SuiteFile.buildToken`, `UiRecord.Invalid(String text, String field)` (the present 400 with `field`).
- Produces:

```java
// SessionBuild
static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]{1,100}");
/** The answer of GET .../builds as a JsonObject (the field name "default" is a Java keyword). Throws no exception. */
static JsonObject list(SessionFile s);
/** The folder of a name that list(s) gives, or null. */
static Path named(SessionFile s, String name);
/** True when the suite file of the session has the token; false for a suite that cannot be read. */
static boolean hasToken(SessionFile s);

// UiRuns
UiRuns(SessionList list, Path agentJar, Starter starter, Path home);   // the constructor with 3 parameters is removed
Path home();
synchronized String start(SessionList.Entry e, String buildName) throws IOException;   // buildName null or "" = the default

// UiRecord
String start(SessionList.Entry e, String scenarioKey, String newName, String buildName) throws IOException;  // the present parameters, then buildName
```

- [ ] **Step 1: Write the failing tests.**
  - `SessionBuildTest`: `listGivesTheDefaultAndTheSubfoldersNewestFirst` (three folders with set times of last change); `listHasAtMost50`; `aNameThatBreaksTheRuleAFileAndALinkAreNotListed` (`4711 rc1`, `.`, a regular file, a symbolic link to a folder (POSIX only)); `noDirOrADirThatCannotBeReadGivesAnEmptyList`; `aDefaultThatDoesNotExistHasExistsFalse`; `noTokenGivesTokenFalse`; `namedGivesOnlyAListedName` (`..`, `a/b`, an absolute path, a name of a folder that is not there: null).
  - `UiRunsTest`: change the present command assertion (line 202) to the new command: `… "--session", folder, "--agent", agent, "--run-id", id, "--home", home, "--origin", "ui"`; `theChildGetsTheHomeAsOneArgument` (a home with a blank and `ö`); `aListedBuildGivesBuildWithItsPath`; `aBuildThatIsNotInTheListGives400WithTheFieldBuild` (`..`, `C:\x`, `nope`); `tokenWithoutDefaultAndWithoutBuildGivesChooseABuild`; `aBuildForASuiteWithoutTheTokenGives400`; `theDefaultGivesNoBuildArgument`.
  - `UiRecordTest`: the same five cases for `start`, with the prefix `record: `; the command has `--home` and no `--origin`.
  - `UiApiTest`: `getBuilds` (200 and the shape of spec 10.2); `postRunsReadsBuild` (`{}`, `{"build": null}`, `{"build": ""}`, `{"build": "4712"}`, `{"build": 7}` gives 400); `postRecordReadsBuild`; `buildsOfAMissingSessionGives404`; `POST` to `…/builds` gives 405.
- [ ] **Step 2: Run** `-Dtest='SessionBuildTest,UiRunsTest,UiRecordTest,UiApiTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.** `SessionBuild.list`: `Files.newDirectoryStream(buildDir)`, plain folders only (`Files.isDirectory(p, NOFOLLOW_LINKS)`), the name rule, the time of last change, sort descending, 50. `UiRuns.start` and `UiRecord.start`: read the session file, check the build (the three 400 cases of the table) before the busy tests give a 409, then add the arguments. `UiApi`: the route `builds` (`GET /api/v1/sessions/{id}/builds`), the body field `build` of the two `POST` requests (a value that is not a string or null gives 400 with `field` `build`). `UiCommand`: give the home to `UiRuns`.
- [ ] **Step 4: Run** the command of Step 2 and `-Dtest='UiServerTest,UiStreamsTest,UiRecordSaveTest'`. Expected: PASS.
- [ ] **Step 5: README** (the body field, the `builds` request, the arguments of the child). **Commit** `WP-14: the server gives its children --home, --origin and --build; the build list (R-75, R-76)`.

### Task 8: Server: who waits, the reason `machine`, origin and build in the data, the build fields of the session (R-74, R-76)

**Files:**
- Modify: `UiRuns.java` (`RunPart` lines 60-67, `runPart` lines 271-286, `refusalText`), `UiRecord.java` (`recordPart` lines 566-583, `start`), `SessionData.java` (`RunSummary` lines 57-72, the readers of the run summary, `SessionInfo`, `detail` lines 653-680, `RecordPart`), `SessionRecord.java` (the state: `build` from `record.json`), `SessionEdit.java` (`change`, lines 118-146), `README.md` ("Web UI": the session detail, the run data, `PUT /sessions/{id}`)
- Test: `UiRunsTest.java`, `UiRecordTest.java`, `SessionDataRunsTest.java`, `SessionDataTest.java`, `SessionRecordTest.java`, `SessionEditTest.java`, `UiApiTest.java`

**Interfaces:**
- Consumes: `MachineLock.waiting`, `MachineLock.isHeld`, `MachineLock.Waiter`, `UiRuns.home()`, `JobResult.origin`, `JobResult.build`.
- Produces: `UiRuns.RunPart.waiting` (`List<UiRuns.Waiting>`, null when empty) with `static final class Waiting { String sessionId; String sessionName; String origin; String build; long since; long limitS; }`; the reason `machine` in `RunPart.reason` and `RecordPart.reason`; `RunSummary.origin`, `RunSummary.build`; `SessionInfo.buildDefault`, `SessionInfo.buildDir` (the texts of the file); `build` in the state of `GET .../record`; the body fields `buildDefault` and `buildDir` of `SessionEdit.change`.

- [ ] **Step 1: Write the failing tests.**
  - `UiRunsTest`: `aWaitingJobOfAListedSessionHasItsIdAndName`; `aWaitingJobOfAnUnlistedFolderHasTheFolderNameAndNoId`; `nothingWaitsGivesNoField` (the JSON of the run part has no `waiting`); `aDamagedWaitFileIsSkipped` (`wait-zz.json` with `{`, a folder `wait-0000bbbb.json`, `notes.txt`: the detail gives 200 and the one right entry); `aHeldMachineLockWithoutARunGivesTheReasonMachine` (`canRun` false; `start` gives `Refused` with `run: the machine is in use`); `aRunInProgressStillGivesTheReasonActive` (the machine lock and a run lock are held: `active`, the present text).
  - `UiRecordTest`: `aHeldMachineLockGivesTheReasonMachine` (`record: the machine is in use`).
  - `SessionDataRunsTest`: `originAndBuildComeFromTheResult`; `originAndBuildOfARunInProgressComeFromTheProgressFile`; `anOldRunHasNoField`.
  - `SessionRecordTest`: `theStateHasTheBuildOfRecordJson`.
  - `SessionEditTest`: `buildFieldsAreWritten`; `anEmptyTextRemovesAField`; `bothEmptyRemoveBuild`; `aLineBreakGives400`; `aWorkDirThatStartsWithTheTokenIsAccepted` (`{build}` and `{build}\bin`); `aRelativeWorkDirIsStillRefused`; `theDetailHasTheTwoTexts`.
  - `UiApiTest`: `theSessionDetailHasWaiting` (one request through the server, the JSON shape of this plan).
- [ ] **Step 2: Run** `-Dtest='UiRunsTest,UiRecordTest,SessionData*Test,SessionRecordTest,SessionEditTest,UiApiTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.** `runPart`: read `MachineLock.waiting(home)` for each call and map `Waiter.session` to a listed entry with `SessionRuns.key`; the reason `machine` comes after `active` and `activeRecord` and before `invalid`. `recordPart`: the same place. The run summary reads `origin` and `build` from the file that it reads today for the summary (the result, else the progress file). `SessionEdit.change`: change the tree of `session.json` that it read; `""` removes; refuse a line break with the present `noBreak`.
- [ ] **Step 4: Run** the command of Step 2, then `caffeinate -d mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: README. Commit** `WP-14: the server shows who waits, the reason machine, origin and build (R-74, R-76)`.

### Task 9: Pages: the build select in the run control and in the record forms (R-75)

**Files:**
- Create: `smoker-ui/src/main/frontend/src/components/BuildSelect.tsx`, `BuildSelect.test.tsx`, `lib/buildChoice.ts`, `lib/buildChoice.test.ts`
- Modify: `types.ts`, `api.ts`, `api.test.ts`, `components/RunControl.tsx`, `RunControl.test.tsx`, `components/RecordStart.tsx`, the loader of the session (`pages/SessionLayout.tsx` or `lib/shell.ts`, where `getSession` is called), the CSS file of the top bar in `styles/`, `README.md` ("Web UI")
- All paths below `smoker-ui/src/main/frontend/src/`.

**Interfaces:**
- Consumes: `GET .../builds`, the body field `build` (Task 7).
- Produces:

```ts
// types.ts
export type Builds = { token: boolean; default?: { name: string; path: string; exists: boolean }; list: { name: string; modifiedAt: number }[] }
// api.ts
export const getBuilds: (id: string) => Promise<Builds>
export const startRun: (id: string, build?: string) => Promise<{ id: string }>            // body {} or { build }
export const startRecord: (id: string, body: ({ scenario: string } | { newScenario: string }) & { build?: string }) => …
// lib/buildChoice.ts: one choice for each session id, in memory, shared by the run control and the record forms
export function useBuildChoice(id: string): [string | undefined, (name: string | undefined) => void]   // undefined = the default
// components/BuildSelect.tsx
export function BuildSelect(props: { id: string; builds: Builds }): ReactNode   // nothing when token is false or no option exists
export const noBuild: (builds: Builds) => boolean                                // token, no default, empty list
```

- [ ] **Step 1: Load the `impeccable` skill** with `DESIGN.md` and `.impeccable/surfaces/smoker-ui-src-main-frontend.md` as the fixed direction.
- [ ] **Step 2: Write the failing tests** (Vitest):
  - `buildChoice.test.ts`: the choice of session `a` does not change session `b`; two hooks of one session see one value.
  - `BuildSelect.test.tsx`: `the default is the first option and is selected` (`current (default)`); `without a default the newest build is selected` (and `useBuildChoice` gives its name); `a default that does not exist shows (default, not found)`; `token false renders nothing`; `the label is Build`.
  - `RunControl.test.tsx`: `Run sends the chosen build` (`startRun` called with `'s1', '4712'`); `Run with the default sends no build`; `no build disables Run with the reason` (`No build: set a build folder in Settings.`); `a 400 with the field build shows its text beside Run`.
  - `RecordStart` tests (in the present test file of the two forms): `the form shows the build select` and `the start sends the chosen build`.
  - `api.test.ts`: the paths and bodies of `getBuilds`, `startRun` with and without a build, `startRecord` with a build.
- [ ] **Step 3: Run** `npm test -- BuildSelect RunControl buildChoice api RecordStart`. Expected: FAIL.
- [ ] **Step 4: Implement.** The loader that reads the session detail reads `getBuilds` too; a failed read gives `{ token: false, list: [] }`. The select sits before `Run` in the run control and above the start button in the two record forms. The choice is not kept after a reload. Use a native `<select>` with a visible label, as the present fields (`components/Field.tsx`).
- [ ] **Step 5: Run** `npm run build` in `smoker-ui/src/main/frontend` (type check, Vitest, Vite build). Expected: PASS. Run `impeccable detect` on the changed files. Expected: `[]`.
- [ ] **Step 6: README** ("Web UI": the select). **Commit** `WP-14: build select in the run control and in the record forms (R-75)`.

### Task 10: Pages: origin and build of a run, the wait line, the reason `machine`, the build fields in Settings (R-74, R-76)

**Files:**
- Create: `components/WaitingLine.tsx`, `WaitingLine.test.tsx`
- Modify: `types.ts`, `lib/text.ts`, `lib/text.test.ts`, `pages/Workplace.tsx`, `pages/Runs.tsx`, the run details (`pages/RunScenarioFacts.tsx` or the component that shows `Run details`), `pages/RunLivePanels.tsx`, `pages/Record.tsx`, `pages/Settings.tsx`, `components/RunControl.tsx` (`REASON_TEXTS`), `components/RecordStart.tsx` (`REASONS`), the session loader (the refresh), their test files, `styles/views.css`, `README.md`
- All paths below `smoker-ui/src/main/frontend/src/`.

**Interfaces:**
- Consumes: the fields of Task 8.
- Produces:

```ts
// types.ts
export type Waiting = { sessionId?: string; sessionName: string; origin?: string; build?: string; since: number; limitS: number }
// SessionDetail['run'] + waiting?: Waiting[]; reason + 'machine'.  RecordPart reason + 'machine'.
// RunSummary + origin?: string; build?: string.  SessionDetail['session'] + buildDefault?: string; buildDir?: string
// lib/text.ts
export const originText: (origin?: string) => string    // 'ui' -> 'UI'; undefined -> ''; each other text as it is
export const buildName: (path?: string) => string       // the last element of the path, split at / and \; undefined -> ''
// components/WaitingLine.tsx
export function WaitingLine(props: { waiting?: Waiting[] }): ReactNode   // nothing when the list is empty or absent
```

Exact texts: `1 run waits for this machine: p2.product, pipeline 4711, a1b2c3d (since 13:02).` For two or more: `2 runs wait for this machine: p2.product, pipeline 4711, a1b2c3d; spike.master, pipeline 88, 99f0e1a.` An entry without an origin has `command line` in the place of the origin. A session name is a link to the workplace of that session when `sessionId` is there. Reason texts: `This machine is in use.` (run control and record forms). Settings fields: `Default build folder`, `Folder of builds`, hint `A run uses the folder at the token {build} of the suite file.`

- [ ] **Step 1: Write the failing tests** (Vitest):
  - `text.test.ts`: `originText` (`ui`, `pipeline 1`, undefined); `buildName` (`D:\builds\p2\4712`, `/b/current`, `/b/current/`, undefined).
  - `WaitingLine.test.tsx`: `one entry` (the exact text, the time from `since` with the present time format of `lib/time.ts`); `two entries`; `an entry without an origin shows command line`; `a listed session is a link, an unlisted one is text`; `no entry renders nothing`.
  - `Workplace.test.tsx` and `Runs.test.tsx`: `a run shows its origin and its build name` (`pipeline 4711, a1b2c3d` and `current`; `UI` for `ui`); `a run without both shows no text for them`; `the wait line shows on the workplace`.
  - The run details test: `the rows Origin and Build` (the full path).
  - `RunLivePanels.test.tsx`: `a live run shows origin and build`, `the wait line shows`.
  - `Record.test.tsx`: `the wait line shows on the record page`.
  - `RunControl.test.tsx` and the record form test: `the reason machine`.
  - `Settings.test.tsx`: `the two build fields show the texts of the session`; `a save sends buildDefault and buildDir`; `an empty field sends ""`.
  - The session loader test: `the detail is read again each 4 s while run.canRun is false for active, activeRecord or machine, and not when Run is free` (fake timers).
- [ ] **Step 2: Run** `npm test`. Expected: the new tests FAIL.
- [ ] **Step 3: Implement.** The refresh: revalidate the session detail each 4 s while the reason is `active`, `activeRecord` or `machine` (a job can wait only while the machine is busy); stop when the page is hidden (`document.visibilityState`). Place the origin and the build in the `Runs` panel and the `Runs` table with the present row and cell classes; below 760 px the two texts wrap below the run id (the table keeps its own scroll region, WP-16 audit). The wait line uses the present info line style, not the warn tint.
- [ ] **Step 4: Run** `npm run build`. Expected: PASS. `impeccable detect` on the changed files. Expected: `[]`.
- [ ] **Step 5: Look at the pages** in a browser (Playwright, Chromium) on a live `ui` with the demo session, 1280 px and 480 px, both themes: the build select, a run list with origin and build, the wait line during a recording with a second command line that runs `run --session --wait 60`. Note what was seen and what was not seen.
- [ ] **Step 6: README. Commit** `WP-14: origin, build and the wait line on the pages; build fields in Settings (R-74, R-76)`.

### Task 11: `SelfTestIT`, documents, audit, Windows procedure, completion

**Files:**
- Modify: `smoker-it/src/test/java/smoker/it/SelfTestIT.java`, `README.md` (new section "Shared machine"), `docs/architecture.md` (section 3c), `docs/development-plan.md`, `CLAUDE.md`, `PRODUCT.md`
- Create: `docs/wp-14-windows-check.md`

- [ ] **Step 1: Write `SelfTestIT#aJobWaitsForTheMachineAndUsesItsBuild`** with the six steps of spec section 14.3 and its fixtures (`session-shared` with `{build}` in `app` and `workDir`, a default build folder and a `build.dir` with one more build, each a copy of `smoker-demo.jar`; `session-other` without the token; one `--home` for `ui` and each command). Use the helpers of `uiRecordsAScenarioAndItsRunPasses` for the recording and of `uiStartsARunShowsItLiveAndStopsIt` for the clean-up in `finally` (stop each recording and each run without a result, end each CLI process, end `ui`). Assert for step 6 that the interval `startedAt` to `finishedAt` of one result does not overlap the interval of the other.
- [ ] **Step 2: Run** `caffeinate -d mvn -B verify -Dit.test=SelfTestIT#aJobWaitsForTheMachineAndUsesItsBuild` (with the Failsafe flags that the other focused IT runs of this project use), 3 times. Expected: PASS each time. Then `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS. Record the counts of each module.
- [ ] **Step 3: README "Shared machine"** with the six parts of spec section 12, the example job marked "not tested", and the limits. Check each statement of the earlier tasks in the README against the code as it is now.
- [ ] **Step 4: Documents.** `docs/architecture.md` section 3c (machine lock, wait files, the class map with `MachineLock` and `SessionBuild`). `docs/development-plan.md`: decision 13, the row WP-14, the rows R-73 to R-77, the task list of WP-14 with DONE marks (spec section 16). `CLAUDE.md`: the three changes of spec section 13, the line of the IT in "Commands", a state entry for WP-14 ("code complete" until the Windows check passes). `PRODUCT.md`: close the open decision, add the capability.
- [ ] **Step 5: `docs/wp-14-windows-check.md`** (checks Z-1 and following, spec section 14.4): the set-up with two copies of `p2.product`, the `session.json` and `suite.json` changes, the second command line as the job, and for each check the action and the expected result. Full STE (`asd-ste100` skill).
- [ ] **Step 6: Audit.** Impeccable audit of the changed views on a live `ui` (Chromium, 1280 px, 480 px and 320 px, both themes). Expected: no P0 and no P1. Fix each P0 and P1; list the open P2 and P3 in `CLAUDE.md`.
- [ ] **Step 7: Windows CI.** Push the branch and open the pull request to `master` (the description lists the documents that changed). Expected: the jobs `default` and `locale-tr-jre8` pass.
- [ ] **Step 8: Final whole-branch review** (Fable, `model: "fable"`), then the fix wave. Then the owner does the check of Step 5 on the Windows PC; write `docs/wp-14-windows-report.md`. WP-14 is complete when the four points of spec section 14.5 pass.
- [ ] **Step 9: Commit** each step with `WP-14: …` and the requirement ids.
