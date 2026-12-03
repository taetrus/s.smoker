# WP-13 Web UI, Part 4: Record from the UI Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The web UI starts a recording for a session, shows and controls the recorder live on a page, saves the recording into the session with the undo of WP-12, and keeps the recording alive when the browser or `ui` ends.

**Architecture:** A new command `record --session` runs the `before` commands, starts the application with the agent in record mode and the new key `controlDir`, and runs the `after` commands. With `controlDir` the agent shows no toolbar: `RecorderControl` reads commands from `record/commands.jsonl` and appends events to `record/events.jsonl`. The `ui` server writes the commands, folds the events into a state, streams the state to the page, and copies the draft into the session at `Save`. The agent gets no socket.

**Tech Stack:** Java 8 source level, Maven on JDK 21 or later, JUnit 4, relocated Gson (`smoker.core.io.Json`), JDK `com.sun.net.httpserver`, `java.nio.channels.FileLock`. Front end as in WP-10 to WP-12: React 19, TypeScript, React Router (Data mode), Vitest, React Testing Library. No new npm package.

**Spec:** `docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md`. Base: the WP-10, WP-11 and WP-12 designs that it names. The spec wins where this plan and the spec differ.

## Global Constraints

- Java 8 source level in all Java code: no `var`, `List.of`, `String.isBlank`, `Files.readString`. JSON only through `smoker.core.io.Json`.
- No new runtime dependency in the agent jar or the CLI jar. No new npm package.
- All case conversion uses `Locale.ROOT`. All new server texts and all `[smoker]` lines are ASCII. The event and command files are UTF-8.
- The agent has no socket and does no bytecode instrumentation. The agent reads no path and no command line from a control file (spec section 2, anti-goals).
- No control thread of the agent waits for the EDT. The reader thread gives each command to the EDT with `invokeLater`; only the writer thread touches `events.jsonl`.
- No event, command, log line or page shows the text of a `JPasswordField` (F-19). `picked.values` comes from `WaitCondition.valueOf`, which gives the mask.
- A window named `smoker.*` is not recorded and is not in a snapshot. The control adds no window.
- `record` without `--session`, its toolbar, and the output and exit codes of `run`, `approve` and `lint` do not change. Their present tests pass without a change of their assertions.
- Each file of `record/` has one writer (spec section 5). A reader uses the bytes up to the last line end and opens the file only for the time of one read: no reader holds a file handle between two reads.
- The server writes into the session only at `POST .../record/save`, with the WP-12 rules: the lock `changes`, no run of the session in progress, the undo copy before the first write, atomic writes. A key selects an entry of `SessionData.keyedFiles`; it is never a part of a path, except a new name that passed the name rule.
- New Java classes: `smoker.core.io.JsonLines`; in `smoker.agent`: `PickHighlight`, `ControlEvents`, `RecorderControl`; in `smoker.cli`: `SuiteCommands`, `RecordSession`, `SessionRecord`, `UiRecord`.
- The pages use the present components and CSS tokens. No UI component library. Each UI task (Tasks 11 to 13): load the `frontend-design` skill before the first UI code, give it the WP-10 design section 8 as the fixed direction, and run `impeccable detect` on the changed files before the task is complete; the result must be `[]`.
- Documents in Simplified Technical English. When a task adds an option, a key, an API path, a file or a rule that a user sees, it updates `README.md` in the same commit. State only facts that a build, a test or a run showed; mark each other fact "not tested".
- Branch `wp-13-record-from-ui`. Commit messages start with `WP-13:` and name the requirement (R-63 to R-66). Never `git add -A`. The repository config sets the noreply author address; do not change it.
- One Maven build at a time, in the foreground only, with the prefix `caffeinate -d` on macOS. Do not type into the demo windows while the integration tests run. Each agent test that makes a `Recorder` or a `RecorderControl` closes it in `@After`.
- Focused Java run: `mvn -B -pl <module> -am test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false`. Focused UI run: `npm test -- <file>` in `smoker-ui/src/main/frontend`.
- After a change to `smoker-core` or `smoker-agent` (Tasks 1 to 5): `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`.

## Review Focus

1. Two browser tabs send commands at the same moment (or a double click on `Up`): each line of `commands.jsonl` stays whole, and each request gets the answer of its own id (Task 10, test `twoCommandsAtOnceGiveTwoWholeLinesAndTheirOwnAnswers`).
2. The application ends before `phase` `ready` (a wrong `app` command, a crash), or the CLI process is killed and writes no `record-result.json`: the state has `phase` `ended`, `result` null and the `log` lines; the page shows them and no error page (Task 8 `aKilledCliGivesEndedWithoutResult`, Task 12 `endedWithoutAResultShowsTheLog`).
3. `Record more steps` on a scenario whose key has a blank and a non-ASCII character (`orders create ü`): the draft paths, the save into the right file, and the undo slot work (Task 7 `aKeyWithABlankAndANonAsciiCharacter`, Task 10 `saveOfAKeyWithABlankAndANonAsciiCharacter`).
4. A long recording with Pick on: `events.jsonl` grows. The writer writes a `hover` only when its text changes, and a new `ui` folds 50 000 lines in less than 2 s (Task 3 `hoverIsWrittenOnlyWhenItsTextChanges`, Task 8 `aFoldOf50000LinesTakesLessThan2Seconds`).
5. A reader keeps no file handle open: on Windows, the next recording must delete the files of the recording before it. A file that is shorter than the read offset is read again from byte 0 (Task 1 `aFileThatWasReplacedIsReadFromByte0`, `noHandleStaysOpenAfterARead`; the Windows CI jobs run these tests).

## Names and shapes that more than one task uses

Record folder (`<session>/record/`) file names, as constants in `RecordSession` (the CLI) and read by `SessionRecord`: `record.lock`, `.gitignore`, `record.json`, `agent.cfg`, `draft/`, `commands.jsonl`, `events.jsonl`, `stop-request`, `app-output.log`, `cli-output.log`, `saved.json`, `record-result.json`. The logs of the commands: `before-<n>.log` and `after-<n>.log` in `record/`.

Time limits (spec decision 13): command answer 2 s; save answer 30 s; `responds` false after 6 s without `alive` or with `edt` false; stop with force 3 times `stopTimeoutMs` (default 10 000 ms) after the CLI saw `stop-request`. Agent reader poll 100 ms, `alive` each 2 s, EDT ping 1 s. CLI poll 500 ms. Server stream read each 100 ms for a recording, 500 ms for a run. Line limit 64 KB. Preview limit 200 lines, then `… <n> more lines`.

Name rule (regex): `[A-Za-z0-9_-]{1,64}`.

Server and CLI texts (exact; `<…>` is a value):

| Case | Where | Status or exit | Text |
|---|---|---|---|
| `--session` with `--app` or `--log` | CLI | 2 | `record: --session cannot be used with --<option>` |
| `--scenario` holds `/`, `\` or ends in `.json` | CLI | 2 | `record: with --session, --scenario is a scenario key, not a path` |
| key not in the suite | CLI 2 / server 404 | | `record: no scenario <key>` |
| `--new`, key exists (case ignored) | CLI 2 / server 400 `field` `newScenario` | | `record: the scenario <key> exists` |
| name breaks the rule | CLI 2 / server 400 `field` `newScenario` | | `record: the name "<name>" is not valid: use 1 to 64 letters, digits, - and _` |
| no folder entry | CLI 2 / server 409 | | `record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.` |
| lock held after 2 s | CLI | 2 | `record: a recording of this session is in progress` |
| no agent jar | server | 409 | `record: the server knows no agent jar; start ui with --agent` |
| a run in progress (start of a recording) | server | 409 | `record: a run is in progress` |
| a recording in progress (start of a recording) | server | 409 | `record: a recording is in progress` |
| a recording in progress (start of a run) | server | 409 | `run: a recording is in progress` |
| command, stop or save without a recording | server | 409 | `record: no recording is in progress` |
| no answer in time | server | 504 | `record: the application did not answer` |
| a run of the session at the save | server | 409 | `record: a run of this session is in progress` |
| key left the suite | server | 409 | `record: the scenario <key> is not in the suite now` |
| draft cannot be read | server | 500 | `record: the draft is damaged` |
| a write of WP-12 during a recording | server | 409 | `<area>: a recording of this session is in progress` (area `approve`, `scenario`, `names`, `undo`) |

Agent answer texts: `the application still starts`; `unknown command <cmd>`; `no step <id>`; `the name is empty`; `<field> must be <type>` (for example `delta must be -1 or 1`); `addWaitFor` errors are the texts of `WaitCondition.validate` with `field` `matches` or `timeoutMs`.

Event and command lines (spec sections 7.2 and 7.3; one JSON object for each line):

```ts
type Golden = 'ok' | 'pending' | 'beforeWait' | 'none'
type RecStep = { id: string; name: string; group?: string; type: string; action: string; golden: Golden }
type Event =
  | { t: 'hello'; protocol: 1 }
  | { t: 'phase'; phase: 'starting' | 'ready' | 'stopping' }
  | { t: 'mode'; recording: boolean; picking: 'off' | 'pick' | 'waitFor' | 'waitForForm' }
  | { t: 'steps'; steps: RecStep[]; unsaved: boolean; saveId?: string }
  | { t: 'status'; n: number; text: string }
  | { t: 'hover'; text?: string; named?: boolean }
  | { t: 'picked'; locator: object; text: string; values: Record<string, string> }
  | { t: 'answer'; id: string; ok: boolean; error?: string; field?: string; data?: unknown }
  | { t: 'alive'; at: number; edt: boolean }
type Command = { id: string; cmd: 'record' | 'pause' | 'pick' | 'waitFor' | 'addWaitFor' | 'rename' | 'group'
                 | 'move' | 'delete' | 'preview' | 'save'; [field: string]: unknown }
```

Server state (`GET .../record` and the stream `state`; the server omits null fields except where the spec shows `null`):

```ts
type RecordState = {
  id?: string; key: string; name: string; newScenario: boolean
  inProgress: boolean; phase: 'starting' | 'ready' | 'stopping' | 'ended'; responds: boolean; stopRequested: boolean
  startedAt?: number; recording: boolean; picking: 'off' | 'pick' | 'waitFor' | 'waitForForm'
  unsaved: boolean; savedAt?: number; status: { n: number; text: string } | null
  hover: { text: string; named: boolean } | null; picked: { locator: object; text: string; values: Record<string, string> } | null
  steps: RecStep[]
  result: { endedAt: number; exit: number; stopRequested: boolean; forced: boolean; error?: string } | null
  log: string[] | null }
type RecordPart = { canRecord: boolean; reason?: 'active' | 'activeRun' | 'invalid' | 'noAgent'
                    activeRecord?: { sessionId: string; sessionName: string; key: string } }
type SaveAnswer = { saved: true; key: string; steps: number; snapshots: number; lint?: number; message: string }
```

API, all below `/api/v1/sessions/{id}`:

| Method and path | Answer |
|---|---|
| `POST /record` body `{"scenario":"<key>"}` or `{"newScenario":"<name>"}` | 201 `{key}`; 400; 404; 409 |
| `GET /record` | 200 `RecordState`; 404 |
| `GET /record/events` | `text/event-stream`: `state`, `end`; 404; 503 |
| `POST /record/commands` body `{"cmd":…, …}` (not `save`) | 200 `{ok: true, data?}`; 400; 409 `{error, field?}`; 504 |
| `POST /record/save` body `{}` | 200 `SaveAnswer`; 409; 500; 504 |
| `POST /record/stop` body `{}` | 202; 409 |
| `GET /sessions/{id}` | new field `record: RecordPart`; `run.reason` `activeRecord` during a recording |

---

### Task 0: Commit the design and this plan

- [ ] **Step 1:** `git add docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md docs/superpowers/plans/2026-12-03-wp-13-record-from-ui.md`, then commit `WP-13: design and implementation plan (R-63 to R-66)`.

### Task 1: Line files for the control channel (R-63, R-66)

**Files:**
- Create: `smoker-core/src/main/java/smoker/core/io/JsonLines.java`
- Test: `smoker-core/src/test/java/smoker/core/io/JsonLinesTest.java` (new)

**Interfaces:**
- Produces:
  ```java
  public final class JsonLines {
      public static final int MAX_LINE = 64 * 1024;
      /** Appends one line (the text and "\n", UTF-8). Opens, writes, forces and closes the file. Creates it when absent. */
      public static void append(Path file, String oneLine) throws IOException;
      public static final class Reader {
          public Reader(Path file);
          /** The complete lines since the last call. A missing file gives an empty list. A file shorter than the offset
           *  is read again from byte 0. A line longer than MAX_LINE is skipped and counted in skipped(). */
          public List<String> readNew() throws IOException;
          public long offset();
          public int skipped();
      }
  }
  ```
- `append` refuses a text with `\n` or `\r` (`IllegalArgumentException`): the callers give `Json` output, which has no line end.

- [ ] **Step 1: Write the failing tests.** `appendAndReadTwoLines`; `aLineWithoutALineEndIsNotReadUntilItIsComplete` (the test writes `{"a":1` without `\n`: empty list; then `}\n`: one line `{"a":1}`); `readNewGivesOnlyTheNewLines`; `aMissingFileGivesNoLine`; `aFileThatWasReplacedIsReadFromByte0` (Review Focus 5: two lines read, the file is deleted and written again with one shorter line: that line comes); `noHandleStaysOpenAfterARead` (Review Focus 5: after `readNew`, `Files.delete` of the file passes and a second `readNew` gives an empty list; on Windows this fails if a handle stays open); `aLineOver64KbIsSkippedAndTheNextLineComes`; `utf8TextComesBack` (`ü` and `…`); `appendRefusesALineEnd`; `crlfLineEndsGiveTheLineWithoutCr`.
- [ ] **Step 2: Run** `mvn -B -pl smoker-core test -Dtest='JsonLinesTest'`. Expected: FAIL (no class `JsonLines`).
- [ ] **Step 3: Implement.** `readNew` opens a `FileChannel` in a try-with-resources block, reads from `offset` to the size at the open, keeps the bytes after the last `\n` for the next call by not moving the offset past them.
- [ ] **Step 4: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS.
- [ ] **Step 5: Commit** `WP-13: line files for the control channel of a recording (R-63, R-66)`.

### Task 2: Shared pick code, and the recorder state that the control reads (R-64)

**Files:**
- Create: `smoker-agent/src/main/java/smoker/agent/PickHighlight.java`
- Modify: `smoker-agent/src/main/java/smoker/agent/RecorderToolbar.java` (`hover`, `unhover`, `unhighlight`, `refreshPreview`), `WaitForPicker.java` (constructor, `select`), `Recorder.java`
- Test: `smoker-agent/src/test/java/smoker/agent/PickHighlightTest.java` (new), `RecorderStepsTest.java`; the present `RecorderToolbar*Test` and `Recorder*Test` classes pass without a change of their assertions

**Interfaces:**
- Produces:
  ```java
  final class PickHighlight {                       // EDT only
      /** Puts the red border on deepest (not on a JViewport) and gives the picker text (RecorderToolbar.pickerText). */
      String hover(Component deepest);              // the same component again: the text again, no change of border
      void unhover();                               // puts back the old border
  }
  // WaitForPicker
  interface Host { void showStatus(String text); void setRecEnabled(boolean enabled); void hover(Component c); void unhover();
                   /** The click selected a named component. */ void selected(Locator l, Component c); }
  WaitForPicker(Host host, Recorder recorder);
  boolean selectModeOn(); void toggle(); void cancel();
  /** Ends the select mode without the status text "cancelled" and without a start of the recorder. */ void endKeepPaused();
  // Recorder (all EDT, except unsaved() and saveId())
  void endTextInput();                              // calls flushText()
  void rename(Step s, String name);                 // trims; marks unsaved; refuses an empty name with IllegalArgumentException("the name is empty")
  boolean isPending(Step s);                        // was private
  String goldenMark(Step s);                        // "ok", "pending", "beforeWait" or "none" (spec section 7.2)
  boolean unsaved();
  ```
- `RecorderToolbar` keeps its methods `hover`, `unhover`, `pickerLabelText` and `waitForPicker`; it implements `WaitForPicker.Host` and opens its dialog in `selected`. The toolbar's `renameSelected` calls `Recorder.rename`.
- `unsaved()` becomes true at each `add`, `addWithoutGolden`, `changed`, `move`, `setGroup`, `remove`, `rename`, `addWaitFor`, and at each `store` of a new snapshot. A `save()` that wrote the scenario sets it false. It starts false.
- `goldenMark`: `ok` when `hasSnapshot`; else `pending` when `isPending`; else `beforeWait` when the next step is a `WAIT_FOR`; else `none`. The toolbar's `snapshotSuffix` does not change (spec section 7.2).

- [ ] **Step 1: Write the failing tests.** `PickHighlightTest`: `hoverSetsARedBorderAndUnhoverPutsTheOldOneBack`; `aViewportGetsTheTextAndNoBorder`; `theTextIsThePickerTextOfTheToolbar` (an unnamed label gives the text with `unnamed`; a name `@x` gives `automatic name - needs a real name`). `RecorderStepsTest`: `unsavedIsFalseAtTheStartAndTrueAfterAStep`; `aSaveSetsUnsavedFalseAndARenameSetsItTrue`; `aNewSnapshotSetsUnsavedTrue`; `goldenMarkGivesEachOfTheFourValues` (a step with a snapshot `ok`; the last step while the snapshot thread waits `pending`; a step before a `WAIT_FOR` `beforeWait`; a step of a present scenario without a golden `none`); `endTextInputGivesTheSetTextOfTheFocusedField`; `renameRefusesAnEmptyName`.
- [ ] **Step 2: Run** `mvn -B -pl smoker-agent -am test -Dtest='PickHighlightTest,RecorderStepsTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class `PickHighlight`).
- [ ] **Step 3: Implement.** Move the highlight fields of `RecorderToolbar` into `PickHighlight`. Move the dialog code of `WaitForPicker` (`showDialog`, `row`, `currentValueRegex`) into `RecorderToolbar` as the body of `selected`. `WaitForPicker.timeoutOf` and `proposalFor` stay.
- [ ] **Step 4: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS, and `git diff --stat -- 'smoker-agent/src/test/java/smoker/agent/RecorderToolbar*'` shows no changed assertion.
- [ ] **Step 5: Commit** `WP-13: shared pick code of the toolbar, and the saved state of the recorder (R-64)`.

### Task 3: Recorder control: events and commands (R-64)

**Files:**
- Create: `smoker-agent/src/main/java/smoker/agent/ControlEvents.java`, `RecorderControl.java`
- Test: `smoker-agent/src/test/java/smoker/agent/ControlEventsTest.java`, `RecorderControlTest.java` (new)

**Interfaces:**
- Consumes: `JsonLines` (Task 1); `PickHighlight`, `WaitForPicker.Host`, `Recorder.endTextInput`, `rename`, `goldenMark`, `unsaved` (Task 2); `RecorderToolbar.previewLines`, `RecorderToolbar.literalRegex` (static, present); `WaitCondition.ATTRIBUTES`, `validate`, `valueOf`; `Quiescence.edtResponds`.
- Produces:
  ```java
  final class ControlEvents implements Closeable {          // thread "smoker-control-out", daemon
      ControlEvents(Path eventsFile);
      void send(JsonObject event);                           // any thread; never blocks on the file
      void close();                                          // writes what waits, then ends the thread
  }
  final class RecorderControl implements Recorder.Listener, WaitForPicker.Host, Closeable {
      RecorderControl(Path controlDir, ControlEvents out);   // starts no thread
      /** Starts the reader thread "smoker-control" (commands, the stop file, alive). Before the recorder exists. */
      void startReader(Path stopFile, Runnable onStop);
      /** The recorder exists: sends phase ready, mode and steps. Commands from now on act. */
      void ready(Recorder recorder);
      void stopping();                                       // sends phase stopping
      void close();
  }
  ```
- Topics that replace (`steps`, `mode`, `hover`, `phase`): `ControlEvents` keeps only the last waiting event of each such topic. A `hover` with the same `text` and `named` as the last written `hover` is not written (Review Focus 4).
- `steps` goes out after each command that changes the list, and at each `stepAdded` and `stepUpdated` (from any thread: the control reads the list on the EDT with `invokeLater`, never with a wait). `saveId` is the `id` of the last `save` that passed.
- `status` goes out for each `Recorder.Listener.status` and each status text of the control and of `WaitForPicker`, with `n` counting up from 1.
- Each command and its result goes to the record log: `[smoker] control: <cmd> <id> ok` or `[smoker] control: <cmd> <id> refused: <error>` (ASCII; a non-ASCII character of a name is written as `?`).
- Commands, in the EDT task of each line, in this sequence: a command before `ready` gives `the application still starts`; each command except `preview` calls `recorder.endTextInput()` first; then the effect of spec section 7.3. `pick` on adds an `AWTEventListener` for mouse motion that calls `PickHighlight.hover` and sends `hover`; off removes it and calls `unhover`. `waitFor` on calls `WaitForPicker.toggle` (it pauses the recorder); `selected` sends `picked` and `mode` `waitForForm` and keeps the recorder paused; `addWaitFor` with `ok` true and `waitFor` off put back the state from before the select mode. `preview` gives `data.lines` (at most 200, then `… <n> more lines`). `save` calls `Recorder.save()` and gives `data` `steps`, `snapshots`, `lint` (absent when the lint failed), `message`.
- `picked.values`: each attribute of `WaitCondition.ATTRIBUTES` whose `valueOf` is not null.

- [ ] **Step 1: Write the failing tests.** `ControlEventsTest`: `eventsComeInTheOrderOfSend`; `onlyTheLastWaitingEventOfAReplacingTopicIsWritten` (the writer is held by a test seam; 3 `steps` and 2 `status`: one `steps` and two `status`); `hoverIsWrittenOnlyWhenItsTextChanges` (Review Focus 4); `closeWritesWhatWaits`. `RecorderControlTest` (a temporary folder as `controlDir`, a `JFrame` of the test with named components; a helper appends a command and waits at most 5 s for its `answer`): `aCommandBeforeReadyIsRefused`; `recordAndPauseChangeTheMode`; `eachCommandGetsOneAnswer`; `anUnknownCommandIsRefused`; `aWrongFieldTypeIsRefused` (`delta` `"x"`); `aStepIdThatIsNotInTheListIsRefused` (`no step s099`); `aLineWithoutAnIdGetsNoAnswerAndALogLine`; `aLineWithoutALineEndActsWhenItIsComplete`; `commandsActInTheOrderOfTheFile` (`rename` `a` then `rename` `b`: the name is `b`); `renameGroupMoveDeleteChangeTheSteps`; `aRecordedClickGivesAStepsEventAndThenItsGoldenOk`; `unsavedIsTrueAfterAStepAndFalseAfterSave` (and `saveId` is the id of the save); `pauseKeepsTheTypedText` (text typed into a focused field, then `pause`: a `SET_TEXT` step exists); `previewGivesTheLinesOfTheToolbar` (equal to `RecorderToolbar.previewLines` for the same step); `aPreviewOver200LinesEndsWithTheMoreLine`; `pickSendsHoverAndOffRemovesTheBorder`; `waitForSelectSendsPickedAndModeWaitForForm`; `pickedValuesOfAPasswordFieldHaveTheMask` (and no line of `events.jsonl` holds the text of the field: F-19); `addWaitForWithAWrongRegexGivesFieldMatches`; `addWaitForAddsTheStepAndThePreviousStepIsBeforeWait`; `cancelOfWaitForPutsBackTheRecordingState`; `aCommandActsWhileAModalDialogShows` (a modal `JDialog` of the test is open; `rename` gets its answer); `noWindowNamedSmokerToolbarExists`.
- [ ] **Step 2: Run** `mvn -B -pl smoker-agent -am test -Dtest='ControlEventsTest,RecorderControlTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class).
- [ ] **Step 3: Implement.** Commands are parsed on the reader thread with `Json`; a line that is not an object with a string `id` is logged and dropped. `Answer` and `picked` are not topics that replace.
- [ ] **Step 4: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS.
- [ ] **Step 5: Commit** `WP-13: recorder control through the files of the record folder (R-64)`.

### Task 4: Agent start with `controlDir`, the stop file in record mode, `alive` (R-63, R-64)

**Files:**
- Modify: `smoker-agent/src/main/java/smoker/agent/AgentConfig.java` (key `controlDir`, the Javadoc key list), `SmokerAgent.java` (`record`), `RecorderControl.java` (reader: stop file and `alive`)
- Test: `smoker-agent/src/test/java/smoker/agent/AgentConfigTest.java`, `RecorderControlTest.java`, `RecorderControlStartTest.java` (new)
- Modify: `README.md` (the agent key `controlDir`; `stopFile` acts in record mode too)

**Interfaces:**
- Consumes: `RecorderControl`, `ControlEvents` (Task 3); `AppStopper(long stopTimeoutMs, AppStopper.Exit exit)`, `AppStopper.stop(int code, boolean edtBlocked)`.
- Produces: `public Path controlDir` in `AgentConfig`; `fromArgs` refuses `controlDir` with `mode=play`: `controlDir needs mode=record`.
- Produces: `static void SmokerAgent.recordWithControl(AgentConfig cfg, Scenario sc, Map<String, Snapshot> golden, AppStopper.Exit exit) throws Exception` (package-private, the seam for the tests). `record` calls it when `cfg.controlDir != null`, else it is as today.
- Sequence (spec section 7.1): make `ControlEvents` and `RecorderControl`; `startReader(cfg.stopFile, onStop)`; send `hello` and `phase` `starting`; wait for the first main window (as today); `Conditions.applyWindowSize`; make the `Recorder`; `ready(recorder)`.
- `onStop` (on the reader thread): log `stop request; stopping the application`, `stopping()`, then `new AppStopper(cfg.stopTimeoutMs, exit).stop(0, !Quiescence.edtResponds(1000))`. The reader looks for the stop file each 100 ms from its start.
- `alive` each 2 s with `edt` from `Quiescence.edtResponds(1000)` (on the reader thread; a hang of the EDT delays the commands, not the `alive` line).

- [ ] **Step 1: Write the failing tests.** `AgentConfigTest`: `controlDirIsReadInRecordMode`; `controlDirWithModePlayIsRefused`; `stopFileIsAcceptedInRecordMode`. `RecorderControlStartTest`: `helloAndStartingComeBeforeTheFirstWindow` (no window shows: the two events are in the file within 1 s); `aStopFileBeforeTheFirstWindowStopsThroughAppStopper` (a test `Exit` records the code 0; `phase` `stopping` is in the file); `aStopFileAfterReadyStops`; `aliveComesEach2Seconds` (two `alive` lines within 5 s); `aliveEdtIsFalseWhileTheEdtIsBusy` (a test task holds the EDT 3 s); `withControlDirNoToolbarShows`; `withoutControlDirTheToolbarShows` (the present path).
- [ ] **Step 2: Run** `mvn -B -pl smoker-agent -am test -Dtest='AgentConfigTest,RecorderControlStartTest,RecorderControlTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-13: the agent key controlDir, and the stop file in record mode (R-63, R-64)`.

### Task 5: `SuiteCommands`: the `before` and `after` commands as a class (R-63)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SuiteCommands.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/SuiteRunner.java` (`runBefore`, `runCommands`, `runOne`, `fail`, the background part of `cleanupBody`)
- Test: `smoker-cli/src/test/java/smoker/cli/SuiteCommandsTest.java` (new); the present `SuiteRunner*Test` classes pass without a change

**Interfaces:**
- Produces:
  ```java
  final class SuiteCommands {
      SuiteCommands(SuiteFile suite, Path logDir, Object lock);   // lock: the lock of the caller that guards its stop
      /** Runs the before commands; a stop request before a command ends the loop with true. */
      boolean before(BooleanSupplier stopRequested, BooleanSupplier stopping) throws Exception;
      /** Runs each after command, also after a failure of one. */
      void after();
      /** Waits up to 5 s for the background processes, then stops each that lives. */
      void stopBackground(SuiteRunner.Stopper stopper);
      List<String> errors();
  }
  ```
- The texts, the log file names (`before-<n>.log`, `after-<n>.log`) and the sequence of today do not change.

- [ ] **Step 1: Write the failing tests.** `beforeRunsInSequenceAndStopsAtTheFirstFailure`; `aStopRequestBeforeTheSecondCommandEndsWithTrue`; `aBackgroundCommandWithReadyPortWaitsForThePort`; `afterRunsEachCommandAlsoAfterAFailure`; `stopBackgroundStopsALivingProcess`. Use the commands that the present `SuiteRunnerTest` uses for the platform.
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='SuiteCommandsTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class).
- [ ] **Step 3: Implement.** `SuiteRunner` delegates; it keeps `commandErrors` by adding `errors()`.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test` in the default locale and with `-Plocale-tr`. Expected: PASS, and `git diff --stat -- 'smoker-cli/src/test/java/smoker/cli/SuiteRunner*'` is empty.
- [ ] **Step 5: Commit** `WP-13: before and after commands as a class (R-63)`.

### Task 6: The command `record --session` (R-63, R-66)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/RecordSession.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java` (`record` calls `RecordSession.run` when `o` has `session`; the usage text), `SessionRuns.java` (lock and lock test with a file name)
- Test: `smoker-cli/src/test/java/smoker/cli/RecordSessionTest.java` (new), `SessionRunsTest.java`; `MainTest.java` passes without a change
- Modify: `README.md` (the command `record --session`; a new section "Record folder" with the table of spec section 5)

**Interfaces:**
- Consumes: `SuiteCommands` (Task 5); `SessionFile.read`, `SuiteFile.read`, `SessionData.keyedFiles`, `Main.validated`, `Main.start`, `Processes.stopTree`, `ConfigFile.write`, `Json.writeAtomic`.
- Produces in `SessionRuns`: `static Closeable lock(Path folder, String fileName, long waitMs) throws IOException` and `static boolean isLocked(Path folder, String fileName)`; the present `lock(Path, long)` and `isRunning(Path)` call them with `LOCK`.
- Produces:
  ```java
  final class RecordSession {
      static final String FOLDER = "record"; // and the file name constants of the list above
      static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");
      static int run(Map<String, String> o) throws Exception;            // exit code
      static Path folder(SessionFile s);                                  // <session>/record
      /** Deletes each entry of the folder except record.lock. */
      static void clear(Path recordFolder) throws IOException;
      /** The folder for a new scenario, or null (the first folder entry of the suite). */
      static Path newScenarioFolder(SessionFile s);
      static boolean inProgress(Path recordFolder);                       // SessionRuns.isLocked(folder, "record.lock")
      /** Test seam: the stop of a process tree; Processes.stopTree by default. */
      static SuiteRunner.Stopper stopper;
  }
  ```
- Options: `session`, `agent`, `scenario`, `new`. Any other option: `record: --<option> is not permitted with --session`.
- Steps of spec section 6.1. `record.json` and `record-result.json` with `Json.writeAtomic`. The agent configuration: `mode=record`, `scenario.1=<record>/draft/<key>.json`, `controlDir`, `stopFile`, the `log.<n>` keys as `SuiteRunner.agentConfig` makes them, and each key of `suite.agentConfig` except the replay keys `out`, `aliveFile`, `exitWhenDone`, `stopOnFail`, `failLevel`, `failRegex`, `allowRegex`, `logPattern`, `screenshots`, `label`, `resetScenario`, `resetCommand.<n>`, `resetTimeoutS.<n>`.
- The stop watch: the CLI looks for `stop-request` before each `before` command (through `SuiteCommands.before`), before the application start, and each 500 ms while the application lives. After it saw the file: force at 3 times `stopTimeoutMs` (the key of the suite, default 10 000).
- Ctrl+C: a shutdown hook stops the application tree, runs `after`, writes `record-result.json` with `exit` -1, and releases the lock.

- [ ] **Step 1: Write the failing tests.** Use a stub application: a `java -cp <test classes> <StubApp>` that writes a marker, then waits until a file exists or a time passes, then ends with a code (a nested class `StubApp` of `RecordSessionTest`, started with the `java` of the test JVM and the test class path). `SessionRunsTest`: `lockWithAFileNameAndIsLocked`. `RecordSessionTest`: `optionErrorsGiveExitCode2AndNoFile` (one assertion for each row of the CLI texts above); `aKeyThatIsNotInTheSuiteGives2`; `newWithAnExistingKeyInOtherCaseGives2` (`Greet` against `greet`); `aNameThatBreaksTheRuleGives2`; `newWithoutAFolderEntryGives2`; `aDamagedScenarioGives2` (the text of `Main.validated`); `aHeldLockGives2AfterTwoSeconds`; `aFolderWithRecordJsonIsClearedExceptTheLock`; `aFolderWithoutRecordJsonKeepsAStopRequest` (a `stop-request` that was there before: no `before` command and no application start; the `after` commands run; exit code 0; `record-result.json` has `stopRequested` true); `theDraftHasTheScenarioAndTheGoldenAndNoLint`; `theAgentConfigurationHasTheKeysOfARecording` (`controlDir`, `stopFile`, `windowSize` of the suite; no `stopOnFail`, no `out`); `aFailedBeforeCommandGivesExitCode2AndRunsAfter` (`error` in the result); `theApplicationExitCodeDoesNotChangeExitCode0`; `aStopRequestWhileTheApplicationLivesEndsItWithForceAfterTheLimit` (a stub that does not end; `stopTimeoutMs` 200 in the suite: `forced` true within 3 s); `gitignoreHasTheLineStar`; `noFileOfTheSessionChangesOutsideRecord` (a hash of each file of the session folder outside `record/` before and after).
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='RecordSessionTest,SessionRunsTest,MainTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class `RecordSession`).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test` in the default locale and with `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-13: the command record --session with the record folder (R-63, R-66)`.

### Task 7: State of a recording from the files (R-64, R-66)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionRecord.java`
- Test: `smoker-cli/src/test/java/smoker/cli/SessionRecordTest.java` (new)

**Interfaces:**
- Consumes: `JsonLines.Reader` (Task 1); `RecordSession.folder`, `inProgress` and the file names (Task 6); `SessionLive.cliTail(Path, Charset)` and `SessionLive.logCharset` for the `log` lines (read `cli-output.log` of `record/`, not of a run folder: give the folder as the argument).
- Produces:
  ```java
  final class SessionRecord {
      static final class State { /* the fields of RecordState, Java types; JsonElement for locator and data */ }
      /** Keeps a reader of events.jsonl and the last event of each topic. One for each stream. */
      static final class Tail {
          Tail(Path recordFolder);
          /** Reads the new lines; childKey: the key of a live child of this server, or null; childAlive: that child lives. */
          State state(String childKey, boolean childAlive, long nowMs) throws IOException;
          /** The answer with this id among the lines read until now, or null. */
          JsonObject answer(String id);
      }
      /** A full read from byte 0. Null when no record.json exists and childKey is null (404). */
      static State read(SessionFile s, String childKey, boolean childAlive, long nowMs) throws IOException;
      static void writeSaved(Path recordFolder, String saveId, long atMs) throws IOException;   // Json.writeAtomic
  }
  ```
- The rules of spec section 8.2 for each field. `responds`: false only when `phase` is `ready` and (`nowMs - alive.at > 6000` or `alive.edt` false). `unsaved`: the rule with `saved.json`. `name`: the `name` field of `draft/<key>.json` when it can be read, else the key. `log`: `phase` `ended` and no `ready` event in the file.
- A line that is not a JSON object with a string `t` is skipped. `answer` lines are kept by `id` (at most the last 200).

- [ ] **Step 1: Write the failing tests.** On record folders that the test writes: `noRecordJsonAndNoChildGivesNull`; `aChildWithoutRecordJsonGivesStartingWithTheKey`; `eachTopicTakesItsLastEvent`; `aHalfLineIsReadWhenItIsComplete`; `aRestartReadsFromByte0` (a new `Tail` on the same folder gives the same state); `inProgressFollowsTheLock` (the test holds `record.lock` with `SessionRuns.lock`); `phaseIsEndedWhenNotInProgress`; `respondsIsFalseAfter6SecondsWithoutAlive`; `respondsIsFalseWithEdtFalse`; `unsavedIsTrueWhenTheSaveIdOfSavedJsonDiffers` (both absent: false; the event has a `saveId` and `saved.json` is absent: true); `pickedIsNullOutsideWaitForForm`; `resultComesFromRecordResultJson`; `endedWithoutReadyGivesTheLogLines` (the last 40 lines of `cli-output.log`); `aKilledCliGivesEndedWithoutResult` (Review Focus 2: no lock, no `record-result.json`: `phase` `ended`, `result` null, `log` set); `aFoldOf50000LinesTakesLessThan2Seconds` (Review Focus 4: 49 000 `hover` lines and 1 000 `steps` lines); `answerFindsTheLineById`; `aKeyWithABlankAndANonAsciiCharacter` (Review Focus 3: `draft/orders create ü.json` gives its `name`).
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='SessionRecordTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the focused test in the default locale and with `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: Commit** `WP-13: the state of a recording from the files of the record folder (R-64, R-66)`.

### Task 8: Server: start, state, stream, stop, and one application at a time (R-63, R-66)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/UiRecord.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/UiApi.java` (routes `record`, `recordEvents`, `recordStop`; the session detail), `UiRuns.java` (the refusal `run: a recording is in progress`; `runPart`), `UiStreams.java` (a period for each source), `UiServer.java` (stream tick 100 ms), `UiCommand.java` (makes `UiRecord`), `SessionWrite.java` (`noRecording`), `SessionApprove.java`, `SessionScenarioEdit.java`, `SessionBaseline.java`, the two undo routes of `UiApi`
- Test: `UiRecordTest.java` (new), `UiApiTest.java`, `UiRunsTest.java`, `UiStreamsTest.java`, `SessionWriteTest.java`, `SessionApproveTest.java`, `SessionScenarioEditTest.java`, `SessionBaselineTest.java`
- Modify: `README.md` section "Web UI" (the API table; a new part "Record from the UI": start, state, stop, one application at a time)

**Interfaces:**
- Consumes: `RecordSession` (Task 6); `SessionRecord` (Task 7); `UiRuns.Starter`, `UiRuns.Refused`, `UiRuns.StartFailed`, `UiRuns.active()`; `SessionList`.
- Produces:
  ```java
  final class UiRecord {
      UiRecord(SessionList list, Path agentJar, UiRuns.Starter starter, UiRuns runs);
      static final class Active { String sessionId; String sessionName; String key; }
      /** Spec section 8.1. Returns the key. */
      synchronized String start(SessionList.Entry e, String scenarioKey, String newName) throws IOException;
      Active active() throws IOException;                         // the live child, else a listed session with a held record.lock
      boolean childAlive(Path sessionFolder);
      String childKey(Path sessionFolder);                        // null without a live child for this folder
      boolean inProgress(Path sessionFolder);                     // childAlive or RecordSession.inProgress
      void stop(SessionFile s) throws IOException;                // makes stop-request; UiRuns.Refused when not in progress
      SessionData.RecordPart recordPart(SessionData.SessionSummary summary) throws IOException;
  }
  ```
- `SessionData.RecordPart` is new: `boolean canRecord; String reason; UiRecord.Active activeRecord` (the shape `RecordPart` above). `SessionData.SessionDetail` gets the field `record`.
- `UiRuns` gets a setter `void recordCheck(UiRecord r)`; `runPart` gives `reason` `activeRecord` (and the refusal text `run: a recording is in progress`) when `r.active()` is not null. `UiRecord.recordPart` gives `active` (a recording), `activeRun` (a run), `invalid`, `noAgent`, in this sequence.
- `SessionWrite.noRecording(SessionFile s, UiRecord rec, String area)` throws `Refused` with `<area>: a recording of this session is in progress`. Each WP-12 write calls it directly after `noRun`. The states that the pages read (`ApproveState.reason`, `ScenarioEdit.reason`, `Names.canWrite`, `UndoInfo.reason`) give the same text while a recording of the session is in progress.
- `UiStreams.Source` gets `default long periodMs() { return 500; }`; a stream is served when its period passed. The record source gives 100 and keeps one `SessionRecord.Tail`. The limit of 16 open streams counts both kinds.
- The child: `<java> -cp <class path> smoker.cli.Main record --session <folder> --agent <agent jar> --scenario <key> [--new]`, output to `record/cli-output.log`. Before the start: `Files.createDirectories(record)` and `RecordSession.clear(record)`.

- [ ] **Step 1: Write the failing tests.** `UiRecordTest` (the test `Starter` gives a process of the test that lives until the test ends it): `startMakesTheFolderClearsItAndStartsTheCommand` (the command line of the child; `cli-output.log` is the output); `aNewNameThatBreaksTheRuleGives400WithFieldNewScenario`; `aNewNameThatExistsInOtherCaseGives400`; `anUnknownScenarioGives404`; `noFolderEntryGives409WithTheText`; `noAgentGives409`; `aRunInProgressGives409RecordARunIsInProgress`; `aSecondStartGives409RecordARecordingIsInProgress`; `aRecordingOfAnotherListedSessionCounts` (the test holds `record.lock` of the other session); `stopMakesTheStopRequestAndGives202`; `stopWithoutARecordingGives409`. `UiRunsTest`: `aRunDuringARecordingGives409RunARecordingIsInProgress`. `UiStreamsTest`: `aSourceWithPeriod100IsServedMoreOftenThanOneWith500`; `theLimitOf16CountsBothKinds`. `UiApiTest`: `postRecordGives201WithTheKey`; `getRecordGivesTheState`; `getRecordWithoutARecordingGives404`; `theRecordStreamGivesStateAndEnd`; `theSessionDetailHasTheRecordPart` (each `reason`); `aRecordingSetsCanRunFalseWithActiveRecord`; `aNewUiShowsARecordingOfAnotherProcess` (R-66: a record folder with a held lock and events, no child: `inProgress` true and the steps). `SessionWriteTest`: `noRecordingRefusesWithTheArea`. `SessionApproveTest`, `SessionScenarioEditTest`, `SessionBaselineTest`, `UiApiTest`: `anApproveDuringARecordingGives409`; `aSaveOfTheEditorDuringARecordingGives409`; `aBaselineDuringARecordingGives409`; `anUndoDuringARecordingGives409`; `theStatesSayARecordingIsInProgress`.
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='UiRecordTest,UiRunsTest,UiStreamsTest,UiApiTest,SessionWriteTest,SessionApproveTest,SessionScenarioEditTest,SessionBaselineTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class `UiRecord`).
- [ ] **Step 3: Implement.** `POST /record` runs inside `synchronized (changes)`; so do the checks of `POST /runs` that now ask `UiRecord.active()`. `GET /record` and the stream do not hold it.
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test` in the default locale and with `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-13: start, state, stream and stop of a recording in the server (R-63, R-66)`.

### Task 9: Server: commands to the recorder (R-64)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/UiRecord.java`, `UiApi.java` (route `recordCommands`)
- Test: `UiRecordTest.java`, `UiApiTest.java`
- Modify: `README.md` section "Web UI" (the command request and its answers)

**Interfaces:**
- Consumes: `JsonLines.append`, `SessionRecord.Tail.answer` (Tasks 1, 7).
- Produces:
  ```java
  // UiRecord
  static final class Answer { boolean ok; String error; String field; JsonElement data; }
  /** Checks the types (spec section 8.4 step 2), appends the line with a new id, waits up to timeoutMs for the answer.
   *  Throws UiRuns.Refused (409) without a recording, IllegalArgumentException (400) for a wrong type,
   *  UiRecord.NoAnswer (504) when no answer came. */
  Answer command(SessionFile s, JsonObject body, long timeoutMs) throws IOException;
  static final class NoAnswer extends IOException { }
  ```
- The id: 32 lower-case hex characters from `SecureRandom`. The appends of all request threads go through one lock in `UiRecord`, so two lines never mix (Review Focus 1). The wait starts a `Tail` at the size of `events.jsonl` before the append, and reads each 50 ms.
- Type checks: `pick`, `waitFor`: `on` boolean; `addWaitFor`: `locator` object, `attribute` string, `matches` string, `timeoutMs` absent or a whole number; `rename`: `step` string, `name` string; `group`: `step`, `group` strings; `move`: `step` string, `delta` -1 or 1; `delete`, `preview`: `step` string. `save` and an unknown `cmd` give 400.
- `UiApi`: 200 `{ok: true, data}`; 409 `{error, field}` when `ok` false; 504 `record: the application did not answer`. The request does not hold `changes`.

- [ ] **Step 1: Write the failing tests.** A test thread acts as the agent: it reads `commands.jsonl` with a `JsonLines.Reader` and appends answers. `aCommandGetsItsAnswer`; `aRefusalGives409WithErrorAndField`; `noAnswerIn2SecondsGives504AndTheLineStays`; `saveIsRefusedWith400`; `eachWrongTypeGives400` (one assertion for each row of the type checks); `withoutARecordingGives409`; `twoCommandsAtOnceGiveTwoWholeLinesAndTheirOwnAnswers` (Review Focus 1: 2 threads with 50 commands each; each line parses, and each request gets the `data` of its own id); `anAnswerThatCameBeforeTheWaitStartedIsFound` (the test agent answers at once).
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='UiRecordTest,UiApiTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test` in the default locale and with `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-13: commands to the recorder through the server (R-64)`.

### Task 10: Server: save of a recording into the session (R-65)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/UiRecord.java` (`save`), `UiApi.java` (route `recordSave`)
- Test: `UiRecordSaveTest.java` (new), `UiApiTest.java`
- Modify: `README.md` sections "Web UI" (the save request) and "Undo" (a save of a recording can be taken back; the lint file is not in the undo)

**Interfaces:**
- Consumes: `UiRecord.command` (Task 9); `SessionRecord.writeSaved` (Task 7); `RecordSession.newScenarioFolder` (Task 6); `SessionUndo.begin`, `Pending.commit`, `Pending.rollback`, `SessionUndo.scenarioSlot`, `SessionUndo.scenarioFiles`; `SessionWrite.noRun`; `ScenarioFiles.readScenario`, `readGolden`, `writeGoldenAtomic`, `lintPath`; `Json.writeAtomic`.
- Produces: `SaveAnswer save(SessionFile s, String sessionId, SessionUndo undo, Object changes) throws IOException` with the steps of spec section 9.1: the command `save` with a time limit of 30 s outside `changes`; then inside `synchronized (changes)`: `noRun` (text `record: a run of this session is in progress`), the target, the read of the draft, `undo.begin` with the text `recorded the scenario`, the writes (golden, scenario, lint when the draft has one), `commit`, `writeSaved` with the id of the `save` command. On an exception after `begin`: `rollback`, and `saved.json` does not change.
- The scenario file is written from the draft bytes through `Json.readTree` and `Json.writeAtomic`, so its layout is the layout of the tool. The golden file through `writeGoldenAtomic` with the snapshots of `readGolden`.
- For a new scenario the target is `<newScenarioFolder>/<key>.json`; the folder is made when it does not exist.

- [ ] **Step 1: Write the failing tests.** A test agent answers `save` by writing the draft files of the test. `aSaveOfANewScenarioWritesTheThreeFiles`; `theScenarioListHasTheNewScenarioAfterTheSave` (`SessionData.scenarios`); `aSaveOfAPresentScenarioReplacesItsFiles`; `theUndoOfANewScenarioDeletesTheScenarioAndTheGoldenAndKeepsTheLint`; `theUndoOfAPresentScenarioPutsBackTheBytes`; `aSecondSaveReplacesTheUndoSlot`; `aDraftWithoutALintLeavesTheLintOfTheSession`; `aRunInProgressGives409AndWritesNothing`; `aKeyThatLeftTheSuiteGives409`; `aDamagedDraftGives500AndWritesNothing`; `noAnswerGives504AndUnsavedStaysTrue` (the state after it); `aFailedWriteRollsBackAndUnsavedStaysTrue` (the golden path is a folder); `aLateAnswerOfTheAgentLeavesUnsavedTrue` (the answer comes after the limit; the state has `unsaved` true; the next save copies the draft); `saveOfAKeyWithABlankAndANonAsciiCharacter` (Review Focus 3); `savedJsonHasTheIdOfTheSaveCommand`. `UiApiTest`: `postRecordSaveGives200WithTheCounts`.
- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest='UiRecordSaveTest,UiApiTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `mvn -B -pl smoker-cli -am test` in the default locale and with `-Plocale-tr`. Expected: PASS.
- [ ] **Step 5: README**, then **commit** `WP-13: save of a recording into the session with the undo of WP-12 (R-65)`.

### Task 11: Pages: the start of a recording and the line of a recording in progress (R-63)

**Files:**
- Modify: `smoker-ui/src/main/frontend/src/types.ts`, `api.ts`, `api.test.ts`, `pages/Scenarios.tsx`, `Scenarios.test.tsx`, `pages/Scenario.tsx`, `Scenario.test.tsx`, `pages/Overview.tsx`, `Overview.test.tsx`, `src/styles/components.css`
- Create: `src/components/RecordingLine.tsx`, `RecordingLine.test.tsx`

**Interfaces:**
- Consumes: the shapes `RecordState`, `RecordPart`, `SaveAnswer` (above); `Ask` (WP-12).
- Produces in `api.ts`: `startRecord(id, body: { scenario: string } | { newScenario: string }): Promise<{ key: string }>`; `getRecord(id): Promise<RecordState>`; `recordEventsUrl(id): string` (with the token, as `runEventsUrl`); `recordCommand(id, body: { cmd: string; [k: string]: unknown }): Promise<{ ok: true; data?: unknown }>`; `saveRecord(id): Promise<SaveAnswer>`; `stopRecord(id): Promise<void>`.
- Produces: `<RecordingLine active={RecordPart['activeRecord']} />`: `A recording is in progress: <session name> › <key>` and the link `Open recording` to `/sessions/<sessionId>/record`.
- `SessionDetail` gets `record: RecordPart`; `run.reason` gets `activeRecord`, shown as `A recording is in progress.`

- [ ] **Step 1: Write the failing tests.** `Scenarios.test.tsx`: `recordAScenarioShowsTheNameFieldWithTheRuleAsHint` (hint `1 to 64 letters, digits, - and _`); `startRecordingSendsTheNameAndGoesToTheRecordPage`; `aNameErrorShowsAtTheField` (400 with `field` `newScenario`); `theButtonIsNotAvailableWithTheReason` (each `reason`). `Scenario.test.tsx`: `recordMoreStepsAsksInPlace` (the text of spec section 10.1); `startRecordingSendsTheKey`. `RecordingLine.test.tsx`: `theLineNamesTheSessionAndTheKeyAndLinksToTheRecording`. `Overview.test.tsx`: `aRecordingInProgressShowsTheLineAndRunIsNotAvailable`. `api.test.ts`: `recordEventsUrlHasTheToken`.
- [ ] **Step 2: Run** `npm test -- Scenarios Scenario RecordingLine Overview api`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm run build` in `smoker-ui/src/main/frontend`, then `impeccable detect` on the changed files. Expected: the build passes; `[]`.
- [ ] **Step 5: Commit** `WP-13: start of a recording on the scenario pages (R-63)`.

### Task 12: Record page: states, controls, steps, preview, save and end (R-64, R-65)

**Files:**
- Create: `smoker-ui/src/main/frontend/src/pages/Record.tsx`, `Record.test.tsx`, `src/components/RecordStepList.tsx`, `RecordStepList.test.tsx`
- Modify: `src/router.tsx` (route `record` below `sessions/:id`, beside `scenarios/:key/edit`), `router.test.tsx`, `src/styles/components.css`
- Modify: `README.md` section "Web UI" (a new part "Recording page" with spec section 10.4)

**Interfaces:**
- Consumes: the `api.ts` functions of Task 11; `Ask`; the error rules of the `EventSource` of `RunLive.tsx`.
- Produces: `<RecordStepList steps selected onSelect />`: one tab stop, arrow keys, Home, End; a group as a header line (the CSS classes of the editor list); the golden mark as text: `snapshot pending…`, `no snapshot: WAIT_FOR follows`, `no golden: run and approve`; no text for `ok`.
- The page holds the selection by step id. A new step gets the selection when the last step or no step was selected. The page asks `preview` when the selection changes and when the entry of the selected step changes in a `state` (compare the JSON of the entry).
- Each button does not act while its request is open. A 409 shows the `error` as an alert line; a 504 shows `The application did not answer.`
- The texts of spec sections 10.2 and 10.3, exactly.

- [ ] **Step 1: Write the failing tests.** `RecordStepList.test.tsx`: `eachGoldenMarkHasItsText`; `aGroupShowsAsAHeader`; `arrowKeysMoveTheSelection`. `Record.test.tsx` (a fake `EventSource` as in `RunLive.test.tsx`): `startingShowsTheTextAndOnlyEndRecording`; `readyShowsTheControls`; `theToggleShowsRecordOrPause`; `theStatusLineIsAPoliteLiveRegion`; `notRespondingShowsTheAlert`; `pickShowsTheHoverTextOrTheHint`; `renameAndGroupOpenAFieldInPlace`; `upIsNotAvailableForTheFirstStepAndDownForTheLast`; `deleteSendsTheCommand`; `aNewStepGetsTheSelectionWhenTheLastWasSelected`; `theChangesPaneAsksPreviewWhenTheSelectedStepChanges`; `saveShowsSavingAndThenSavedWithTheCounts`; `notSavedShowsWhileUnsaved`; `endWithoutChangesAsksTheShortQuestion`; `endWithChangesAsksWithSaveAndEnd`; `saveAndEndEndsOnlyAfterASaveThatPassed` (a 409 on save: no stop request); `stoppingShowsNoControl`; `endedShowsTheResultTheForceTextAndOpenScenario`; `endedWithUnsavedSaysTheChangesAreLost`; `endedWithoutAResultShowsTheLog` (Review Focus 2); `noRecordingShowsTheLinkToScenarios` (404); `a409ShowsTheTextOfTheAgent`; `a504ShowsTheApplicationDidNotAnswer`; `aButtonDoesNotActWhileItsRequestIsOpen`; `afterEndThePageLoadsTheStateOneTime`. `router.test.tsx`: `theRecordRouteOpensTheRecordPage`.
- [ ] **Step 2: Run** `npm test -- Record RecordStepList router`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm run build`, then `impeccable detect` on the changed files. Expected: the build passes; `[]`.
- [ ] **Step 5: README**, then **commit** `WP-13: record page with the controls of the recorder (R-64, R-65)`.

### Task 13: Record page: the `Wait for…` form (R-64)

**Files:**
- Create: `smoker-ui/src/main/frontend/src/components/RecordWaitForm.tsx`, `RecordWaitForm.test.tsx`
- Modify: `src/pages/Record.tsx`, `Record.test.tsx`

**Interfaces:**
- Consumes: `WAIT_ATTRIBUTES` and `regexFor` of `lib/actionFields.ts` (WP-12); the `Field` component.
- Produces: `<RecordWaitForm picked busy problem onAdd onCancel />`: the component as text (`picked.text`), the attribute select (only the attributes in `picked.values`, `text` first when present), `Matches` (default `regexFor(picked.values[attribute])`; a change of the attribute changes the default only while the user did not type), the time limit (empty: the default of the agent). `Add step` calls `onAdd({ locator, attribute, matches, timeoutMs? })`.
- The page shows the line `Click a named component of the application. ESC in the application cancels.` in the mode `waitFor`, and the form in the mode `waitForForm`. A 409 with `field` puts the error at that field with `aria-invalid` and the focus.

- [ ] **Step 1: Write the failing tests.** `RecordWaitForm.test.tsx`: `matchesHasTheLiteralRegexOfThePresentValue` (`a.b (1)` gives `a\.b \(1\)`); `anotherAttributeChangesTheDefaultUntilTheUserTypes`; `onlyTheAttributesOfTheComponentShow`; `addStepSendsTheFourFields`; `anEmptyTimeLimitIsNotSent`; `aProblemWithFieldMatchesShowsThereAndTakesTheFocus`. `Record.test.tsx`: `waitForModeShowsTheHintLine`; `waitForFormShowsTheForm`; `cancelSendsWaitForOff`.
- [ ] **Step 2: Run** `npm test -- RecordWaitForm Record`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm run build`, then `impeccable detect` on the changed files. Expected: the build passes; `[]`.
- [ ] **Step 5: Commit** `WP-13: Wait for form on the record page (R-64)`.

### Task 14: Test input of the demo application

**Files:**
- Modify: `smoker-demo/src/main/java/smoker/demo/DemoApp.java`
- Create: `smoker-demo/src/main/java/smoker/demo/DemoInput.java`

**Interfaces:**
- Produces: system property `demo.inputFile=<path>`. `DemoInput` reads the file each 100 ms with its own offset reader: the demo module has no dependency, and it gets none. It acts only on complete lines. Line format, tab-separated, UTF-8:
  - `click<TAB><component name>`: `MOUSE_PRESSED`, `MOUSE_RELEASED`, `MOUSE_CLICKED` at the center, button 1, posted to `Toolkit.getDefaultToolkit().getSystemEventQueue()`.
  - `type<TAB><component name><TAB><text>`: `requestFocusInWindow` on the EDT, a wait until the component is the focus owner (at most 2 s), then for each character `KEY_PRESSED`, `KEY_TYPED`, `KEY_RELEASED` posted to the system event queue.
  - Each line done writes `[demo] input: <line number> done` to stdout; a component that is not found writes `[demo] input: <line number> no component <name>`.
- The component search covers all showing windows by `getName()`.

- [ ] **Step 1:** Implement, then check it by hand in one run: start the demo with `-Ddemo.inputFile=<file>`, append `type	demo.name	Ada` and `click	demo.greet`; `demo.result` shows the greeting for `Ada`. If the posted events do not reach the components (no focus, no text), stop and report: the integration test depends on it.
- [ ] **Step 2: Commit** `WP-13: test input file of the demo application`.

### Task 15: `SelfTestIT`, documents, audit, Windows procedure and completion

**Files:**
- Modify: `smoker-it/src/test/java/smoker/it/SelfTestIT.java`
- Modify: `docs/architecture.md` (decision 3 with the text of spec section 12; section 3c: `UiRecord`, `SessionRecord`, `RecordSession`, `SuiteCommands`, the record folder; section 6: the control beside the toolbar; the diagram), `docs/development-plan.md` (spec section 15: R-63 to R-66, the WP-13 row, decision 10, the WP-13 task list from this plan, WP-15), `CLAUDE.md` (the hard constraints of spec section 12, the `SelfTestIT` paragraph, a state section, the documents in "Read first"), `README.md` (a last check of "Record from the UI", "Record folder", "Recording page", "Session folder" tree, "Web UI" request list, `record --session`, `controlDir`)
- Create: `docs/wp-13-windows-check.md`

- [ ] **Step 1: Write the test** `uiRecordsAScenarioAndItsRunPasses`. The session `session-record`: the demo with `-Ddemo.inputFile=<file>` and `-Ddemo.holdLock=<app.lock>`, a `scenarios` folder entry, `before` and `after` commands that write markers. The test uses `startUi`, `http` and the stream reader of `uiStartsARunShowsItLiveAndStopsIt`, and the 10 items of spec section 13 in that sequence. The input of item 3: `type	demo.name	Ada`, then `click	demo.greet`. Item 5: `waitFor` on, then `click	demo.result`; `picked.values.text` holds `Ada`. Item 7 ends `ui` with `destroy` and starts a new one with the same home. Item 10 uses `{"scenario": "<name>"}`. The clean-up (in `finally`) makes `stop-request`, waits up to 30 s, kills its own processes that live, and ends `ui`.
- [ ] **Step 2: Run** `caffeinate -d mvn -B verify -Dit.test='SelfTestIT#uiRecordsAScenarioAndItsRunPasses' -Dfailsafe.failIfNoSpecifiedTests=false`. Expected: PASS. If an assertion shows a defect of an earlier task, fix it there with its own unit test. If item 9 fails on a golden difference, stop and report it as a finding about the recorder (spec section 18); do not change the test.
- [ ] **Step 3: Documents.** As listed under **Files**. `docs/wp-13-windows-check.md`: the procedure for the owner on `p2.product` (start `ui` with `--home D:\dev\s.smoker\local\home --agent <jar>`; `Record a scenario` with a new name; real clicks with the browser on the second monitor; `Pick`; `Wait for…`; rename, group, move, delete; `Save`; a restart of `ui` during the recording and the new URL; `End recording`; the first run from the UI gives no ERROR; the undo of the save; what happens with a modal dialog of the application open, and with a text field at a click in the browser), with a table of checks X-1 to X-n.
- [ ] **Step 4: Audit.** Run an Impeccable audit in Chromium at 1280 px and 480 px, light and dark, of: the Scenarios page and the scenario page (start forms, the line of a recording in progress), the record page in each state of spec section 10.3, the `Wait for…` form with an error, the two end questions. Fix each P0 and P1 finding. Write the open P2 and P3 findings into `CLAUDE.md`.
- [ ] **Step 5: Run** `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`. Expected: PASS. Write the counts into `CLAUDE.md`.
- [ ] **Step 6: Commit** `WP-13: integration test, documents and the Windows check procedure (R-63 to R-66)`.

---

WP-13 is code complete when Tasks 0 to 15 are done, both verifies pass on macOS, and the three jobs of the Windows workflow pass. WP-13 is complete when the owner also did `docs/wp-13-windows-check.md` on `p2.product` and the report `docs/wp-13-windows-report.md` exists (spec section 13, completion criterion).
