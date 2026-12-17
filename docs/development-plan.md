# s.smoker — Audit and Development Plan v0.2

Date: 2026-11-11. Input: `requirements.md` v0.1, `architecture.md` v0.1, skeleton 0.1.0-SNAPSHOT.
Language: Simplified Technical English (ASD-STE100 rule categories). Effort values are estimates in person-days (pd).

## 1. Glossary

| Term | Meaning |
|---|---|
| application | The Swing software that s.smoker tests. |
| agent | `smoker-agent.jar`. It operates in the JVM of the application. |
| scenario | One JSON file. It contains the steps for one function of the application. |
| step | One action and the state that the application must show after the action. |
| golden snapshot | The approved state of the user interface after a step. |
| hit | A log line or an exception that agrees with a fail rule. |
| simulator | The software that replaces the hardware during a test. |

## 2. Audit result

The architecture is correct for the purpose. Keep these three decisions:

1. The agent operates in the JVM of the application and does not change bytecode.
2. The agent compares component states, not pixels.
3. The agent replays actions through the Swing API, not through the mouse of the operating system.

The audit found 18 defects or gaps. Severity A stops the use on a real application. Severity B causes incorrect results or high maintenance cost. Severity C decreases quality.

| ID | Sev. | Finding | Correction | Work package |
|---|---|---|---|---|
| F-01 | A | No test on a real Equinox application exists. No test on JRE 8, JRE 11, JRE 17 or Windows exists. The skeleton operated only on JDK 21 with Xvfb. | Do a verification test on one real application before all other work. | WP-01 |
| F-02 | A | The agent waits only for an empty event queue. The application gets answers from the simulator after an unknown delay. The agent will record the state too early. | Add the action `WAIT_FOR`. It waits until a component attribute agrees with a value, or until a timeout occurs. WP-03 is merged (2026-11-17, PR #5) and passes on Windows (2026-11-19). F-02 is fixed in the tool. It is not tested on a product with the hardware simulator: no such product is available. | WP-03 |
| F-03 | A | Each scenario starts a new JVM. An Equinox application can use 20 s to 60 s to start. 50 scenarios can use 50 minutes for startup only. | Add a suite mode. One JVM runs many scenarios. Start a new JVM only after FAIL, HANG or ERROR. | WP-05 |
| F-04 | A | No procedure starts or resets the simulator and the test data. | Add `before` and `after` commands to the suite file. Add a reset action between scenarios. | WP-05 |
| F-05 | B | A path contains position indexes, for example `JPanel[0]`. One new panel in the layout changes all paths below it. All golden snapshots then fail. | Start each path at the nearest named component. Compare all components that show state by default (decision 7) and give the option `named`. Done in WP-02. | WP-02 |
| F-06 | B | The scenario file contains one full component tree for each step. Five steps make more than 800 lines. A person cannot review the file in Git. | Put the golden snapshots in a second file, `<scenario>.golden.json`. Store the first snapshot fully. Store only the changes for each subsequent step. Done in WP-02. | WP-02 |
| F-07 | B | A table snapshot contains only the row count. A tree snapshot contains only the row count. Incorrect cell values pass. | Record the cell text of the first N rows, the list items and the visible tree labels. N is a parameter. Done in WP-02. | WP-02 |
| F-08 | B | The log reader reads the file each 150 ms. The step can end before the reader reads the last lines. The agent then assigns a hit to the incorrect step. | Read the log file to its end before the agent closes each step. | WP-04 |
| F-09 | B | Each line of a stack trace is a separate hit. The default fail rule finds the word `Error` in normal text. | Parse the Logback pattern. Use the level field for the fail rule. Join the lines of one stack trace into one hit. | WP-04 |
| F-10 | B | The agent calls `System.exit`. An OSGi framework does not stop its bundles correctly then. Lock files and a damaged workspace can remain. | Close the windows first. Stop the framework if it is present. Call `System.exit` only after a timeout. | WP-05 |
| F-11 | B | The agent arguments use `;`, `,` and `=` as separators. A path that contains one of these characters breaks the configuration. | Accept one argument: `config=<file>`. Put all parameters in that properties file. | WP-05 |
| F-12 | B | The semantic snapshot cannot see a component that paints its own content, for example a map or a tactical display. | Add an interface to the hints API. The component supplies its state as text. Add a screenshot comparison for one region as the alternative. | WP-08 |
| F-13 | B | The recorder ignores the right mouse button, the double-click, tree selection, table cell editors, spinners and drag operations. | Add these event types one at a time. Start with tree selection, the double-click and the context menu. | WP-06 |
| F-14 | B | No person operated the recorder toolbar. Only a code review examined it. | Do a usability test with two developers on Windows. | WP-06 |
| F-15 | C | The skeleton contains no unit test. The self-test is a shell script and does not run on Windows. | Add JUnit tests for the diff, the locators and the JSON format. Change the self-test into a Maven integration test. | WP-01 |
| F-16 | C | `AgentConfig` calls `toUpperCase()` without a locale. In the Turkish locale the letter `i` changes to `İ`. A value such as `evidence` can then fail to parse. | Use `Locale.ROOT` for all case changes. Run the tests with `-Duser.language=tr`. | WP-01 |
| F-17 | C | The scenario format has no version field. Two components can have the same name. The lint does not report this. | Add `schemaVersion`. Make the lint report each name that occurs more than one time in a window. Done in WP-02. | WP-02 |
| F-18 | C | Requirements R-05, R-15, R-34, R-41 and R-42 have no implementation. No requirement has an acceptance criterion or a priority. | Section 3 adds priorities and criteria. WP-07 and WP-08 implement the open requirements. | WP-07, WP-08 |
| F-19 | A | The snapshot and the recorder read the text of a `JPasswordField`. A password or API key then goes into the scenario file, the golden snapshots and the reports in plain text. Found on 2026-11-14 in the settings dialog of p.osgi.ds. | Give a password field as `***` (or empty) in the snapshot. Do not record typing in a password field. Done in WP-01. | WP-01 |
| F-20 | A | The recorder recorded a button click on `MOUSE_CLICKED`. Swing fires the action on `MOUSE_RELEASED`. If the action opens or closes a modal dialog, no `MOUSE_CLICKED` arrives, and the recorder loses the step. Found on 2026-11-14 in p.osgi.ds: the clicks on Settings and Cancel were lost (3 of 5 steps). | Record buttons and menu items on `MOUSE_RELEASED` when the model fires the action. Done in WP-01. | WP-01 |
| F-21 | B | The recorder takes the golden snapshot of a step after the UI is quiet for `quietMs`. If the next action comes before that time, the snapshot shows the state after the next step. Found on 2026-11-14 in p.osgi.ds: `SET_TEXT` is recorded when the field loses focus, which is the press on the next button. The goldens of s002 and s004 showed the state after s003 and s005. `approve` corrects the goldens, but the player stops at the first failing step, so each `approve` corrects one step. | Take the snapshot of a step before the recorder adds the next step. Let `approve` continue after a failing step, or replay all steps in approve mode. WP-02 part done (WP-06 owns the rest). | WP-02, WP-06 |
| F-22 | B | The agent reads `System.err` and the log file. Equinox writes framework errors to the console (`-consoleLog`) and to `configuration/*.log`. Found on 2026-11-14 in p.osgi.ds: on JRE 8, 14 bundles of spike.master did not resolve, and startup was PASS. When the application calls `System.exit`, the report gives only the exit code. The step and the last ERROR line are only in `app-output.log`. | Read the Equinox log, or fail on `FrameworkEvent ERROR` in the application output. Write the step and the last log hits to `run-result.json` before each action. | WP-04 |
| F-23 | A | `Locators.resolve` counts the index among components of the same class. `Locators.find` also accepts a component whose superclass has the locator class. `JPasswordField` extends `JTextField`, so the locator `JTextField` index 0 finds the password field in front of the first text field. Found on 2026-11-14 in p.osgi.ds: step s002 typed the model name into the API key field. `approve` accepted the wrong state, and the run gave PASS. | In `find`, use the same class rule as in `resolve`: the simple class name, or the superclass name only for an anonymous class. Add a test with a `JPasswordField` in front of a `JTextField`. Done in WP-01. | WP-01 |
| F-24 | C | `approve` on a run without `run-result.json` stops with a `NoSuchFileException` stack trace and exit code 1. `lint` gives a message and exit code 2 in the same case. Found on 2026-11-16 on Windows: `crash.json` exits through `System.exit` before the agent writes `run-result.json` (F-22). | Give a message and exit code 2, as `lint` does. | WP-04 |
| F-25 | B | The recorder toolbar takes the focus when it shows and at each click. A popup of the application that closes when its window loses the focus cannot be recorded. Field report of 2026-11-29; reproduced on Windows with JRE 8 (`RecorderToolbarFocusTest`). | Make the toolbar not focusable. Write the typed text at a press on the toolbar. | WP-06 |
| F-26 | B | A click on a table header is recorded without the column. The replay clicks the centre of the header and sorts another column. Found on 2026-11-29 by code analysis; reproduced on Windows with JRE 8 (`RecorderHeaderTest`). | Record a `CLICK` on the table with `column` and no `row`. | WP-06 |
| F-27 | B | A screenshot shows the windows in front of the application. `Screenshots.capture` copies the screen area with `Robot`. The picture can show private text of another program. Found on 2026-11-30 on `p2.product` (`docs/wp-10-windows-report.md`). | Paint the windows of the application into the picture. Do not copy the screen. Corrected in PR #32 (commit e197944); checked on `p2.product` (`docs/wp-10-windows-report.md`). | none (field finding) |
| F-28 | C | The recorder can lose the `KEY` step of an Enter or Tab key that ends a cell edit. An event directly before the key queues a check that runs after the key; this check records `SET_CELL` without the key. The replay then does not move the selection. Found on 2026-11-30 (`RecorderCellEditTest` failed on Windows, run 46482313823). | Keep the key until its own check ran. Corrected in PR #34 (commit f4cbacb). | none (field finding) |
| F-29 | C | The recorder can put `SET_CELL` after the step of the click that ended the cell edit, when an event of the edit (for example a key) comes directly before the fast click. Found on 2026-11-30 in the code, with F-28. | Put the end of the edit before the first step of the later input. Corrected in PR #36 (commit c31b756, merged 2026-11-30). | none (field finding) |
| F-30 | C | `junit.xml` showed the error of a scenario only when the scenario has no steps (`JUnitXmlWriter`: the scenario `error` goes to the `startup` test case in that case only). A scenario that has finished steps and then ends with an error, for example `run stopped by the user` (WP-11), showed the error in `job-result.json` and in the HTML report but not in `junit.xml`. The behavior is from before WP-11. Found on 2026-12-01 in the code. | Corrected (2026-12-01). A scenario that did not pass has a test case with an error or a failure: the step that shows it, else `scenario` (with steps) or `startup` (without steps). A hang is a failure, and the counts agree with the elements. Tests: `JUnitXmlWriterTest`, `SelfTestIT`. | none (field finding) |
| F-31 | C | On Windows, Ctrl+C on `ui` ends `ui` only. The run goes on and ends normally (the child has its own console). The design (decision 8 of the WP-11 design) says that the run ends. Found on 2026-12-01 on `p2.product`: `docs/wp-11-windows-report.md`. | Accepted by the owner (2026-12-01): the behavior stays, the design, the procedure and the README say it. No code change. | WP-11 |
| F-32 | C | The recorder never records a pick with the mouse in a combo box list: the popup closes at the release, so no `MOUSE_CLICKED` comes. It recorded a `CLICK` on the arrow, and the text of an editable combo box as `SET_TEXT` on the inner field, which the replay did not commit. Found on 2026-12-01 on `p2.product` (recorder test of the owner). | `SELECT` on the combo box at the release; `SET_TEXT` on the combo box, and the replay commits it; no step for the arrow. The text of an item comes before the index in `SELECT`. Tests: `RecorderComboAndCloseTest`. Windows check with real clicks: passed for the recording; a filter in a `KeyListener` does not replay (known limit). | none (field finding) |
| F-33 | C | The recorder did not record the close of a window, for example a dialog that the user closed with the X. The replay then had the dialog open in all later steps. Found on 2026-12-01 on `p2.product`. | Record `CLOSE_WINDOW` (the action exists) for a dialog, and for a frame while another frame shows. A close by application code gives no step. Tests: `RecorderComboAndCloseTest`. Windows check with the X of a dialog: passed. | none (field finding) |
| F-34 | B | The replay acts on a component in code, so it acts also on a window that a modal dialog blocks. No user can do that. Found on 2026-12-01 on `p2.product`: `Settings` (modal) stayed open, and the replay pressed buttons of the window behind it. | `ModalGuard`: such a step gives ERROR `blocked by the dialog "<title>"`, and ERROR stops the scenario. Tests: `ModalGuardTest`. Windows check on `p2.product`: passed. A `FAIL` step stops the scenario only with `stopOnFail` (R-58). | none (field finding) |
| F-35 | C | An ignore rule can skip a whole component (`ignore.paths`) or an attribute on every component (`ignore.attributes`), but not one attribute of one component. A field with user data (the model of `@SettingsDialog.modelField` on `p2.product`) then needs a path rule, and the tool no longer checks that the field exists, shows or is enabled. Found on 2026-12-07 in the WP-14 check (`docs/wp-14-windows-report.md`). | FIXED in the tool on 2026-12-07 (R-78, R-79): the rule `ignore.fields`, its check, the editor field and the button `Ignore this attribute` on the step page of a run. Design: `docs/superpowers/specs/2026-12-07-f-35-field-ignore-rule-design.md`. The Windows check on `p2.product` passed on 2026-12-07 (`docs/f-35-windows-report.md`). | R-78, R-79 |
| F-36 | B | On Windows, a path with a character outside the ANSI code page of the PC (`sun.jnu.encoding`) arrives wrong in a Java process that the tool starts, and in the agent option (`-javaagent`, attach call): the character becomes `?` (JDK 21) or another letter (JRE 8). A home folder below a user folder such as `C:\Users\Çağrı` then fails. From the JDK source, the agent option is wrong also for some characters that the code page carries (not tested). Found on 2026-12-09 in the Windows CI (run 48216489684, code page 1252, folder `Çağrı Ö`). Before the fix: a limit in the README ("Running application", item 8), and the tests avoided such characters. | FIXED and complete (2026-12-09): the Windows CI passes and the check on `p2.product` passed (N-1 to N-9, scripted round through Rex, `docs/f-36-windows-report.md`). Windows CI run 48282328195 failed in three test defects (fixed in the fix wave of the final review; `smoker-it` did not run); run 48286068626 (head 36a5a43) passes in both jobs, with IT 28. Design: `docs/superpowers/specs/2026-12-09-f-36-non-ascii-paths-windows-design.md`. Plan: `docs/superpowers/plans/2026-12-09-f-36-non-ascii-paths-windows.md`. The tool sends each text that it builds for a child process or for the agent in an ASCII form (`--encoded-args`, `configEncoded=`), and gives a clear text for each path that it cannot carry (the agent jar, the commands of the user). Tests: `ArgCodeTest`, `AgentConfigTest`, `AgentOptionTest`, `AgentCallTest`, `AttachTest`, `EncodedArgsChildTest`, `UiRunsTest`, `UiRecordTest`, `UiAppTest`, `CodePageTest`, `MainTest`, `SuiteCommandsTest`, `SelfTestIT#aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi`. Check procedure: `docs/f-36-windows-check.md`. | R-86, R-87 |
| F-37 | B | A selection of several items of a `JList` records one item. The recorder read the list only at `MOUSE_CLICKED` and wrote `getSelectedIndex()`, the smallest index. A Shift-click gave the first item of the range, a drag gave no step, and each Ctrl-click gave a step with the smallest index. The replay (`setSelectedIndex`) and the snapshot (`selectedIndex`) held one item, so a run did not show it. Found on 2026-12-09 by the owner in a test of the recorder. | FIXED in the tool (2026-12-09, branch `f-37-list-multi-select`): the recorder reads the selection at the release (`values`, the lead last; a click with Shift, Ctrl or Command changes the last `SELECT` of the same list); the replay selects all entries; the snapshot gives `selectedIndices` for two or more items; the check and the editor field `Items`. Part 2 (branch `f-37-part-2-table-tree-keys`): table rows (`values`) and tree nodes (`paths`) with the mouse, and the selection keys on a list, table or tree give `SELECT`; `selectedIndices` for tables and trees; the editor field `Paths`. Design: `docs/superpowers/specs/2026-12-09-f-37-list-multi-select-design.md`. Part 1 merged in PR #66, part 2 in PR #67. Windows check on the demo (2026-12-09, `docs/f-37-windows-report.md`): tables, trees and keys pass with real input; the list steps were not done (no `JList` in the demo or in `p2.product`). | — |
| F-38 | C | No way to keep a scenario or a step with a known failure in a session without running it, and no way to run one scenario only: a new recording ran with all old scenarios. The web UI had no delete, rename or duplicate of a whole scenario. Found on 2026-12-09 by the owner (part B of the report that also gave F-37). | MERGED (PR #70, commit 738dc9f; page fixes PR #71, commit 9121b53; 2026-12-10): `"skip": true` and `skipReason` at the root and in a step, the status `SKIPPED` in each report and page (never a change of the exit code); `run --session --only <key>,<key>` and `Run this scenario`; delete, rename and duplicate from the web UI with the suite file entry and one undo slot for each session. Design: `docs/superpowers/specs/2026-12-10-f-38-scenario-management-design.md`. Plan: `docs/superpowers/plans/2026-12-10-f-38-scenario-management.md`. IT: `SelfTestIT#scenarioManagementSkipsRunsOneAndUndoes`. Check procedure: `docs/f-38-windows-check.md`. Windows CI passes (runs 48505305689 and 48517511382). Scripted Windows check on the demo (2026-12-10, `docs/f-38-windows-report.md`): K-2 to K-13 pass, K-1 fails (one Vitest test in the full build on the PC; probable test race). Open: the check with the pages in a browser, K-1. | R-88 to R-92 |
| F-39 | B | The replay loses an exception that a listener throws after its modal dialog closed. The step can then pass while the log of the application without the tool shows a stack trace. | FIXED: the exception goes to the uncaught-exception handler and is a hit of the step in work. A check of the tool that fails after the dialog closed gives ERROR to the step in work, not a hit. Tests: `PlayerActionTest`. Windows check on the PC (JRE 8, 2026-12-16): passed. | none (project review, 2026-12-16) |
| F-40 | B | An unnamed locator with two open windows of one title can act in the wrong window. The recorder counts `index` inside one window, and the replay counted it over all windows with the title. | FIXED: the replay counts inside one window, the front window first. When more than one window has the component, the agent writes a line to its log. Test: `LocatorsWindowTest`. Windows check on the PC (JRE 8, 2026-12-16): passed. | none (project review, 2026-12-16) |
| F-41 | C | `WAIT` sleeps on the EDT: the application is frozen during the wait, and a `WAIT` longer than `stepTimeoutMs` gives HANG. | FIXED: the player waits, and the application goes on. A stop request ends the wait. The time limit of the CLI counts the time of each `WAIT`. Tests: `PlayerActionTest`, `MainTest`. Windows check on the PC (JRE 8, 2026-12-16): passed. | none (project review, 2026-12-16) |
| F-42 | B | `Save` of the recorder writes the scenario, golden and lint files in place. A stop of the JVM during the write leaves a file that is not complete. | FIXED: the files are replaced (`Json.writeAtomic`, `ScenarioFiles.writeGoldenAtomic`). Test: `RecorderStepsTest`. | none (project review, 2026-12-16) |
| F-43 | C | A recorded `WAIT_FOR` that is not pending any more (for example a deleted step) holds the snapshots of the steps after it until its time limit. | FIXED: the wait ends when the step is not pending or the recorder closes. Test: `RecorderStepsTest`. | none (project review, 2026-12-16) |
| F-44 | C | A step that the user deletes while its snapshot is pending still gets a golden. | FIXED: the delete takes the step out of the queue. Test: `RecorderStepsTest`. | none (project review, 2026-12-16) |
| F-45 | C | The snapshot call of the player has no time limit: an EDT that blocks in this call holds the player until the CLI stops the application. The reset step reports an exception in `dispose()` of a dialog as HANG. | FIXED: one call with a time limit, `Quiescence.onEdt(task, ms)`. A snapshot that does not end in 15 s (or `stepTimeoutMs`, the larger one) gives HANG. In the reset step, an exception of `dispose()` is a hit, and another exception of the round gives ERROR. Tests: `PlayerActionTest`, `DialogCloserTest`. | none (project review, 2026-12-16) |
| F-46 | C | A popup of a window of the tool (for example the list in the dialog `Wait for`) that has a window of its own is recorded and is in the snapshot. | FIXED: the owner of the popup decides. Test: `RecorderWindowTest`. | none (project review, 2026-12-16) |
| F-47 | C | On Windows, the log reader of the agent can make a rollover of the log file fail: the application cannot rename a file while the agent reads it. | FIXED: the reader opens the file through `FileChannel`, which permits a rename and a delete. Test: `LogTailerTest`. With the old way to open the file, the test failed in both Windows CI jobs (run 49890628745). Windows check on the PC (JRE 8, 2026-12-16): passed. | none (project review, 2026-12-16) |
| F-48 | C | The log reader detects a rollover only when the file gets smaller. When the new file is larger than the read position in the old file before the next poll (150 ms), the reader skips its start, and a hit there is lost. Found on 2026-12-16 in the Windows check of F-47: 300 fast rollovers of a file with one line, then an `ERROR` line, gave no hit. A real Logback file is usually much larger than the first lines of the next file (not tested). | FIXED (owner decision, 2026-12-16): the reader also keeps the first 64 bytes of the file. When they change, the file is new and the reader starts at 0. Tests: `LogTailerTest` (the test of a new, larger file failed on the old code). Not tested on the Windows PC. | none (project review, 2026-12-16) |
| F-49 | B | The web UI accepted the scenario name `stop-request`: its result folder looks like a stop request, and each later run of the session ended. `cli-alive` and `agent-end-<n>` had the same effect, and the check of `run` knew four names only. | FIXED: one list of all file names at the top of a run folder (`SessionRuns.isReserved`: the fixed names, the numbered files of each application start, the command logs, `.tmp` and `.shared`), used by `run --session`, `run --suite`, `run --scenarios`, rename, duplicate, the record start of the UI and `record --session`. Tests: `MainTest`, `SessionScenarioFilesTest`, `UiRecordTest`, `RecordSessionTest`. | none (project review, 2026-12-16) |
| F-50 | B | The session settings (`PUT /api/v1/sessions/{id}`) could change during a run or a recording of the session. This broke the rule that the server writes no file of the session while a run is in progress. | FIXED: 409 with the run and record rules (`SessionWrite.noRun`, `noRecording`). The rules read only the session folder, so a damaged `session.json` still gives 400. Tests: `UiApiTest`. | none (project review, 2026-12-16) |
| F-51 | C | The time limit of `run --scenarios` stopped the launcher only. A child process of the application (for example a product launcher with a JVM) went on. | FIXED: `Processes.stopTree`, as `SuiteRunner.watch` (Java 9 or later). The final result files of `run` and of a suite are written atomically. Test: `MainTest` (the atomic write has no test that failed first). | none (project review, 2026-12-16) |
| F-52 | C | `run --scenarios`, `record`, `approve` and `lint` ignored an unknown option and a word without an option. `--timeout abc` gave exit code 1, the code of a failed test. | FIXED: `<command>: unknown option --<option>`, `unexpected word: ...` and the timeout text, each with exit code 2. Behavior change: a pipeline that passes an unknown option now stops. Tests: `MainTest`. | none (project review, 2026-12-16) |
| F-53 | C | `Run this scenario` in the web UI sent the keys to the child as one text with commas. A key with a comma became two keys. | FIXED: 400 with `field` `only` for a key with a comma. Test: `UiRunsTest`. | none (project review, 2026-12-16) |
| F-54 | C | In the scenario editor, after a save that failed with a problem at a field, each key press in another field gave the focus back to the field with the problem. | FIXED: only a failed save moves the focus. Test: `ScenarioEditPanels.test.tsx`. | none (project review, 2026-12-16) |
| F-55 | C | `Cancel` or Escape in a question (`Ask`) removed the question, and the focus went to the page body. Some callers had their own copy of a fix, others none. | FIXED: `Ask` takes `opener` and gives it the focus after a cancel. Used by the undo line, the baseline, `Record more steps`, the golden question of the editor, approve and ignore. Without `opener` (the leave question of the editor), the focus goes back to the element that had it before, when it is still on the page. The application line, the scenario actions and `Remove from the list` keep their own code (more than one opener, or no `Ask`). Limit: after the 409 `needs no approve`, the page loads again and the focus is not moved. Tests: `Ask.test.tsx`, `UndoLine.test.tsx`. | none (project review, 2026-12-16) |
| F-56 | C | Some refusals showed the prefix of the server, for example `names: ` or `session: `. | FIXED: `withoutPrefix` in the baseline question, `Remove from the list` and the runs list of the workplace. Tests: `Names.test.tsx`, `Home.test.tsx`, `Workplace.test.tsx`. The new session page and the settings page still show `session: ` with the field name (not changed). | none (project review, 2026-12-16) |
| F-57 | C | `smoker-triage` cast `job-result.json` without a check. A file of another format gave a `TypeError` later. | FIXED: exit code 2 with a clear text for the run under triage. The check needs `key` and `status` of each scenario; `name` is optional, as in a scenario file without a name. The older runs of the history are read as before. Test: `startCheck.test.ts`. | none (project review, 2026-12-16) |
| F-58 | C | A scenario key that starts with `--` (a rename permits it) broke `Run this scenario` and `Record more steps`: the child read the key as an option and ended with an unclear text. Same class as F-53. | FIXED: 400 with a clear text before a child starts (`UiRuns.checkOnly`, `UiRecord.start`). The naming rule: F-61. Tests: `UiRunsTest`, `UiRecordTest`. | none (review of PR 3, 2026-12-17) |
| F-59 | C | The frontend breaks 18 recommended Biome rules in 69 places (accessibility roles and keys, hook dependencies, array index keys; PR 4). A fix can change behavior, so PR 4 turns these rules off in `smoker-ui/src/main/frontend/biome.json`; new code gets each other recommended rule. | OPEN: PR 7 (2026-12-17) turns 9 rules on. Their results are fixed, or have a `biome-ignore` with a reason for one correct pattern: `noAriaHiddenOnFocusable` 1, `noSvgWithoutTitle` 1, `useButtonType` 3 (test buttons outside a form), `noCommaOperator` 1, `noUselessFragments` 1, `useIndexOf` 1, `noComponentHookFactories` 2, `noTemplateCurlyInString` 1, `useIterableCallbackReturn` 2. 8 rules stay off, because each fix changes behavior:<br>`noAutofocus` (2): a field that opens on a click gets the focus; without `autoFocus` the focus stays on the button.<br>`noNoninteractiveElementToInteractiveRole` (4): `ul` and `li` with the roles `listbox`, `option` and `menu`; the fix changes the element.<br>`noNoninteractiveTabindex` (2): a `pre` region that scrolls is a Tab stop; the fix removes the Tab stop.<br>`noStaticElementInteractions` (3): a `div` takes Escape for its group; the fix adds a role.<br>`useFocusableInteractive` (2): the options of a list box with `aria-activedescendant` are not Tab stops; the fix adds Tab stops.<br>`useKeyWithClickEvents` (2): the same options; the list has the keys; the fix adds a key handler to each option.<br>`useSemanticElements` (9): the roles `group`, `region`, `radio` and `heading` on other elements; the fix changes the element.<br>`useExhaustiveDependencies` (11): the fix adds or removes a dependency, so the effect runs at other times. The owner chose (2026-12-17) to turn `noArrayIndexKey` on: each of the 21 results keeps its key and has a `biome-ignore` with the reason (table positions, the pieces of one text, lists of texts without an id that can repeat and do not change order, group headers and record blocks). A step id as key was tried and dropped in review: a hand-edited file can omit or repeat an id, and the recorder then keeps other rows after a delete (a visible change). New code gets the rule. 8 rules stay off. | none (PR 4, 2026-12-17) |
| F-60 | C | `SuiteRunner.deleteTree` (the delete of an old result folder of a scenario before a retry or a new start) and `SessionUndo.deleteTree` (the undo store) walked into a Windows junction inside the folder and deleted the files of its target. Java reports a junction as a directory. Found by reading the code (PR 6). A junction there needs a person or a program to make it. | FIXED: both call `FileTrees.delete`, which removes a link or a junction as an entry; its target stays. The other rules stay: a missing folder gives no error; `SessionUndo` keeps its store check. One more change in `SuiteRunner`: an error of a folder listing is thrown, where the old code then failed at the delete of the folder; the run stops in both cases, only the text differs (not tested). Windows CI and the Windows PC (2026-12-17): on the old code both tests fail at the check of the file in the target; on the fix both pass. Not tested: a junction at the root, and a junction whose target is missing (by reading the JDK, the delete throws there, as before). Tests (Windows only, a real junction from `mklink /J`): `SuiteRunnerTest` and `SessionUndoTest` `deleteTreeRemovesAJunctionAndKeepsItsTarget`. | none (owner decision, 2026-12-17) |
| F-61 | C | The naming rule `RecordSession.NAME` permitted a new name that starts with `--` (a recording, a rename, a duplicate). Such a scenario cannot run alone (F-58). | FIXED: the owner decided (2026-12-17) that a new name must not start with `--`. `NAME` refuses it, and each check gives `<area>: the name "<name>" starts with --; the command line reads it as an option` (field `name`). On the command line, `record --session --new` cannot get such a name: the parser reads it as an option and ends with exit code 2; `RecordSession.run` checks it too, for a direct call. Limit: the default name of a duplicate of an old `--x` is `--x-copy`, which the server refuses; the user changes the name. A name with one dash or with `--` inside stays valid. An old file with such a name stays; a rename gives it a valid name. Tests: `SessionScenarioFilesTest`, `RecordSessionTest`, `UiRecordTest`. | none (owner decision, 2026-12-17) |

One more risk has no technical correction: a locator without a name uses the visible text. The locator fails when the language of the user interface changes. The rule must be: each interactive component gets a name.

## 3. Changed and new requirements

Priority M = necessary for version 1.0. Priority S = necessary for version 1.1. Priority C = optional.

| ID | Pri. | Requirement | Acceptance criterion |
|---|---|---|---|
| R-23a | M | The agent shall have a `WAIT_FOR` action with locator, attribute, regular expression and timeout. | A scenario waits for a label that changes 3 s after a click. The step passes. |
| R-25a | M | The tool shall keep golden snapshots in a file apart from the scenario file. | A scenario file with 10 steps has fewer than 80 lines. |
| R-30a | M | The default comparison shall use all components that show state, paths anchored at the nearest named ancestor or the window (decision 7). A comparison of named components and window titles only shall be an option. | A new unnamed panel in the layout causes no difference, in mode `all` and in mode `named`. |
| R-23b | M | A snapshot shall contain cell text for the first N rows of a table, list items and visible tree labels. | An incorrect cell value in row 1 causes FAIL. |
| R-10a | M | The agent shall read each log file to its end before it closes a step. | 100 repeated runs assign the hit to the correct step each time. |
| R-12a | M | The fail rule shall use the log level. One stack trace shall be one hit. | One exception with 40 trace lines gives one hit. |
| R-36 | M | The tool shall run many scenarios in one JVM. It shall start a new JVM after FAIL, HANG or ERROR. | 20 scenarios that pass use one application startup. |
| R-37 | M | The suite file shall contain `before`, `after` and `reset` commands. | The `before` command starts the simulator. The `after` command stops it also after a failure. |
| R-38 | M | The agent shall stop an OSGi application through the framework before it calls `System.exit`. | No lock file remains in the workspace after 20 runs. |
| R-39 | M | The agent shall get its configuration from one properties file. | A path with `;` and spaces operates correctly on Windows. |
| R-02a | M | The CI pipeline shall run the integration test on JRE 8 and 21, on Windows (decisions 5 and 9). | Both jobs pass. |
| R-22a | S | The lint shall report missing names and names that are not unique. An option shall change lint results into failures. | A window with two components named `x` gives one lint result. |
| R-20a | S | The recorder shall record tree selection, the double-click, the context menu, table cell edits and spinner values. | A replay of each recorded type passes on the demo application. |
| R-34 | S | The agent shall set locale, time zone, look and feel and window size from the configuration. | The same scenario passes with operating system locale `tr_TR` and `en_US`. |
| R-41, R-42 | S | The report shall join the results of all matrix jobs. It shall show the step results of the last 20 runs. | One report shows two matrix columns. |
| R-05, R-15 | C | Hints API and Logback fragment (see WP-08). | See WP-08. |
| R-40a | M | The build shall prevent the release of an application that contains the agent option. | A release build with `-javaagent:smoker` in `eclipse.ini` fails. |
| R-50 | M | One session folder shall hold all data of one application under test: the suite file, the scenarios, the names and the runs. The CLI and the UI shall read and write the same files. | `run --session` and the UI use one folder. |
| R-51 | M | `run --session <folder>` shall keep each run in its own folder. `lint --session <folder>` shall read the names of the session. | Two runs leave two folders in `runs/`. `lint --session` gives the same numbers as the Names page. |
| R-52 | M | The command `ui` shall start a web server on the PC of the user. The server shall answer on the local address only. | `ui --port 0 --no-open` prints `ui: http://127.0.0.1:<port>/?token=<token>` (the token since WP-11, R-57). A request with another `Host` header gets status 403. |
| R-53 | M | The UI shall show, for each session: the scenarios and their steps, the components without a name and their proposals, the runs, and for each failed step its differences, log hits and screenshot. | An Impeccable audit of the built UI gives no P0 and no P1 finding. On the Windows PC the owner sees the data of two runs in each page. |
| R-54 | M | The UI shall start a run of a session. The run is the same run that `run --session` gives. | A start gives 201 and a run folder. A second start at once gives 409. The result has the statuses of `run --session`. |
| R-55 | M | The page of a run in progress shall show the state of each scenario and the step that runs now, without a reload, also for a run of the command line. | The stream gives a `state` with a scenario `running` and its `currentStep`, then `end`. |
| R-56 | M | The UI shall stop a run. The application closes, the `after` commands run and the reports are written. | A stop gives 202. `job-result.json` has `"stopped": true` and the `after` marker exists. |
| R-57 | M | The server shall refuse each API request that has no token of this server start. | A request without the token gives 401. |
| R-58 | M | With the key `stopOnFail`, no step of a scenario shall run after a step with the status `FAIL`. The default is off. | With the key, a `FAIL` in step 2 of 5 gives 2 steps in the result, the status `FAIL` and a warning with the number of steps that did not run. Without the key, 5 steps run. |
| R-59 | M | The UI shall approve the state of a run as the golden: one step, or all steps of one scenario that need it. Before the approve, the page shows what the golden will be. | An approve of a `NO_GOLDEN` step gives 200, and the next run gives PASS. |
| R-60 | M | The UI shall change a scenario: the name, the group and the action of a step, the order of the steps, the removal of a step, a new step on a component that a snapshot shows, the description, the time limits and the ignore rules. | A save with a changed action removes the golden of that step. A new step on a selected component runs. |
| R-61 | M | The UI shall write the lint baseline of a session. | The written file equals the file of `lint --session --write-baseline`. |
| R-62 | M | The UI shall take back its last change of a scenario (an approve or a save of the editor) and its last write of the baseline. | After an undo, the files equal the files before the change, byte for byte. |
| R-63 | M | The UI shall start a recording for a session: a new scenario, or more steps at the end of a scenario of the session. The `before` commands of the suite run before the application starts, and the `after` commands run after it ends. The UI ends the recording. | `POST .../record` gives 201. After `POST .../record/stop` the application ends, the `after` marker exists, and `record-result.json` has `stopRequested` true. |
| R-64 | M | The record page shall show the recorder live and have each function of the toolbar: Record and Pause, Pick, `Wait for…`, Rename, Delete, Group, Up, Down, the preview of the golden changes, the status line. The application shows no window of the tool. | A command gives the state of its effect in the stream: two recorded steps with their goldens, a new name, a `WAIT_FOR` step; the preview names the changed component. |
| R-65 | M | `Save` shall put the scenario, its golden file and its lint file into the session. The undo of WP-12 takes the save back. | After a save the three files exist, and the first run of the scenario gives PASS. The undo puts back the bytes of the scenario file before the save. |
| R-66 | M | A recording shall go on when the browser closes or when `ui` ends. A new `ui` shows it again and controls it. | After a restart of `ui`, `GET .../record` gives `inProgress` true and the steps, and a command passes. |
| R-67 | M | The web UI shall use one design system with a dark and a light theme, and a switch with System, Dark and Light. System is the default. | Each page uses the tokens of `DESIGN.md`. The switch changes the theme at once. The choice is a user setting in the home folder of `ui`: a reload and a restart of `ui` on another port keep it. System follows the setting of the PC. Text has a contrast of 4.5:1 or more in both themes. |
| R-68 | M | A run shall open on its first failed step. The scenarios, the steps of the selected scenario and the detail of the selected step show together at 1280 px. | From the workplace of a session whose last run failed, one click shows the difference of the failed step. One key goes to the next failed step. |
| R-69 | M | The session page shall be a workplace: the result of the last run, the things that need an action, the last runs. `Run` is in the top bar of each session page. | `Run` in the top bar starts a run, the page shows it live, and at its end the first failed step shows. |
| R-70 | M | The list of scenarios, the steps of a scenario, the detail of a step, the editor and the start of a recording shall be in one view. | The owner edits a step and saves without leaving the scenario view. |
| R-71 | S | The record page shall have one state line, the step list as the main element, one side panel and one message line. | The record page shows one state line and one message line during a recording. |
| R-72 | S | A page shall use the full width at 1280 px and have one line of state. A hint shows only where the user cannot go on without it. | No page has a column of fixed width with an empty half at 1280 px. |
| R-73 | M | At most one application of a session run or of a session recording shall operate at a time on the machine, for each starter: the UI, a command line, a pipeline job. | Two `run --session` commands that start at the same moment: one runs, the other gives exit code 3. `run --session` during a recording, of the same session and of another session, gives exit code 3 and starts no application. |
| R-74 | M | `run --session --wait <s>` shall wait while the machine is busy and shall run when it is free. After the limit it shall end with exit code 3. The UI shall show a job that waits. | A job that starts during a recording shows in the UI within 5 s. After the end of the recording the job runs. With a limit of 1 s the job gives exit code 3. |
| R-75 | M | A run and a recording shall be able to name the build under test: a default in `session.json`, the option `--build`, and a list in the UI. | A run from the UI with a build from the list starts the application of that build folder. A job without `--build` starts the default build. |
| R-76 | S | Each run shall record its origin and its build. The run list and the run details shall show them. | The run of a job shows the text of `--origin`. A run from the UI shows `UI`. |
| R-77 | M | A job shall get the result files of its run in a folder of its own, and the exit code shall tell "busy" apart from "failed". | After `run --session --copy-to <folder>`, `<folder>/junit.xml` and `<folder>/report.html` exist. Exit code 3 means that no application started. |
| R-78 | M | A scenario shall have a rule that skips named attributes of the components whose path matches a regex, and compares each other attribute of them. A component that is gone is still reported. The editor shall show and edit the rule. | `SelfTestIT`: a rule for the changed text of a component gives PASS, and the scenario without the rule gives FAIL with that `CHANGED` line. |
| R-79 | S | The step page of a run shall add this rule with one click from a `CHANGED` difference, and the user shall be able to take it back. | `POST .../runs/{runId}/scenarios/{key}/ignore` gives 200 and writes the rule; the undo puts back the bytes of the file. |
| R-80 | M | The tool shall load the agent into an application that already runs, without a restart of the application and without an agent option in its command. | The demo application starts without the agent. After `app connect`, a run in it gives its results, and the application lives. |
| R-81 | M | The tool shall start an application that stays up between jobs, and shall close it on a request of the user, with the `before` and `after` commands of the suite around its life. | After `app start`, two runs give `applicationStarts` 0 each and the application holds its own lock the whole time. After `app close` the lock is free and the `after` marker exists. |
| R-82 | M | A run and a recording shall be able to use the running application. The job shall start with the reset step. At its end the agent shall go idle, and the application shall stay: after a normal end, a stop, a FAIL and a HANG. | Two runs in sequence in one JVM give the same statuses, and a log hit shows one time in the second run. After each run the JVM has no hook of the agent (the comparison of R-85). A stopped run leaves the application up. |
| R-83 | M | While a running application lives, each command that needs the machine and is not a job for that application shall see a busy machine. | With a running application of session A: `run --session A` without `--running`, and `run --session B`, give exit code 3. With `--wait` they run after the close. |
| R-84 | S | The UI shall show the running application and its controls (`Start`, `Connect…`, `Close`, `Disconnect`). The result of a job shall record that the job ran in a running application. | A visible page of a session shows the state within 5 s of a change, also of a change from a command line. `job-result.json` has the field `application`. |
| R-85 | M | After `Disconnect`, the application shall have none of the hooks, threads, listeners and windows of the agent, and the application lock shall be free. | A unit test compares `System.out`, `System.err`, the default exception handler, the AWT listeners, the JUL handlers and the threads named `smoker-*` before the connection and after the disconnect. |
| R-86 | M | Each path that the tool gives to its own child process, to the agent option and to an attach call shall arrive whole, for each character and each Windows code page. | On Windows with code page 1252, with a home folder and a session folder `Çağrı Ö Š`: a run from the UI, a recording, and a run in a running application give the same results as with ASCII folders. |
| R-87 | S | For a path that the tool cannot carry, the tool shall give a text that names the path, the code page and the way out. It shall not give a stack trace or a path with `?` without a reason. | The cases of section 8 of the F-36 design (T-1 to T-6) give their texts. |
| R-88 | S | A scenario file with `"skip": true` at the root shall not run. Its result shall be `SKIPPED`. A skip shall not change the exit code of a run. | A session with a skipped scenario gives exit code 0 and `SKIPPED` for it in `job-result.json`; no application starts for a suite where all scenarios are skipped. |
| R-89 | S | A step with `"skip": true` shall not run and shall get no snapshot and no compare. The other steps of the scenario shall run. | A scenario with one skipped step gives `PASS` with `skippedSteps` 1, and the skipped step has the result `SKIPPED`. |
| R-90 | S | The console line, `job-result.json`, `junit.xml`, `report.html`, the merged report and the pages shall show each skip. A run with skips shall not show as a plain `Passed`. | `junit.xml` has `<skipped message="<reason>"/>`; `report.html` and the verdict of the run page both say `Passed, 2 skipped` for one skipped scenario and one skipped step of another scenario, and `1 no golden, 1 skipped` for a run with a scenario without a golden and a skipped scenario; the merged report gives the letter `S`. |
| R-91 | S | `run --session <folder> --only <key>` shall run the named scenarios of the suite and no other. The web UI shall have the same as `Run this scenario`. The run shall be a normal run of the session and shall record `only`. | `--only <key>` gives one scenario folder in the run and `only` in `job-result.json`; the other scenarios keep the status of the run before; a key that is not in the suite gives exit code 2. |
| R-92 | S | The web UI shall delete, rename and duplicate a scenario with all its files. The suite file shall change when it names the scenario file. Each change shall be taken back as one unit. | Through the API: a duplicate gives a new key whose run passes; a rename and a delete move or remove all files and change the file entry of the suite; each undo puts back the bytes of each file and of the suite file; a delete during a run gives 409. |

## 4. Development plan

### 4.1 Sequence

```mermaid
flowchart LR
  WP01["WP-01 Verification and test base"] --> WP02["WP-02 Snapshot model"]
  WP01 --> WP03["WP-03 Wait conditions"]
  WP01 --> WP04["WP-04 Log analysis"]
  WP02 --> WP05["WP-05 Suite mode and lifecycle"]
  WP03 --> WP05
  WP04 --> WP05
  WP05 --> WP06["WP-06 Recorder (code tasks)"]
  WP06 --> WP07["WP-07 CI matrix and report (code tasks)"]
  WP07 --> F(["Field phase: Milestone 1, WP-06 tasks 1 and 8, WP-07 task 4"])
  F --> M2(["Milestone 2: version 1.1, all teams"])
  M2 --> WP08["WP-08 Extensions"]
```

WP-02, WP-03 and WP-04 are independent. Three developers can do them at the same time.

Decision 8 (2026-11-24) changes the order after WP-05. The code tasks of WP-06 and WP-07 come first.
The field phase comes after them. It contains the tasks that need people or the corporate pipeline:
Milestone 1, the usability test of WP-06 (tasks 1 and 8, and its completion criterion) and WP-07 task 4.
A work package is "code complete" when its code tasks are done. It is complete only when its completion criterion passes.

Decision 10 (2026-11-29) adds a web UI in six parts, WP-10 to WP-15. WP-10 is complete and merged (PR #29, 2026-11-30).
The owner has not decided if WP-10 comes before Milestone 1. The field phase stays open as decision 8 sets it.

### 4.2 Work packages

| WP | Title | Findings | Effort (pd) | Result |
|---|---|---|---|---|
| WP-01 | Verification and test base | F-01, F-15, F-16, F-19, F-20, F-23 | 6 | Test report for one real application. Unit tests. Integration test in Maven. |
| WP-02 | Snapshot model | F-05, F-06, F-07, F-17, F-21 | 8 | Golden file apart from the scenario. Named-component comparison. Cell content. |
| WP-03 | Wait conditions | F-02 | 3 | `WAIT_FOR` action in player and recorder. |
| WP-04 | Log analysis | F-08, F-09, F-22, F-24 | 4 | Level-based fail rules. One hit for each stack trace. Correct step assignment. |
| WP-05 | Suite mode and lifecycle | F-03, F-04, F-10, F-11 | 8 | Suite file. One JVM for many scenarios. Clean OSGi stop. Properties configuration. |
| WP-06 | Recorder | F-13, F-14, F-21, F-25, F-26 | 10 | More event types. Usability corrections. Golden preview. |
| WP-07 | CI matrix and report | F-18 | 5 | Four matrix jobs. Joined report. Run history. Release guard. |
| WP-08 | Extensions | F-12, F-18 | 10 | Hints API. Logback fragment. Robot fallback. Region screenshot comparison. |
| WP-09 | Naming assistant | Risk: components without a name | 6 | Lint with proposed names. Patch lines. Automatic names at run time. |
| WP-10 | Web UI, part 1: sessions and data views | R-50 to R-53 | not estimated | Session folder, `run --session`, `lint --session`, `ui` command, UI with the 12 routes of spec section 8. No change to the agent. |
| WP-11 | Web UI, part 2: start a run, live status | R-54 to R-57 | not estimated | `Run` and `Stop run` in the UI. Live state from the result files with server-sent events. A token for each API request. A small change to the agent: it reads the stop file. Design: `docs/superpowers/specs/2026-11-30-wp-11-run-from-ui-design.md`. |
| WP-12 | Web UI, part 3: approve, editor, names | R-59 to R-62 | not estimated | Approve for a step and for a scenario. Scenario editor with a component list from the snapshots. Baseline from the UI. Undo of the last change. No change to the agent. Design: `docs/superpowers/specs/2026-12-02-wp-12-approve-editor-names-design.md`. |
| WP-13 | Web UI, part 4: record from the UI | R-63 to R-66 | not estimated | Record from the UI with control files in a record folder. The agent gets no socket. Design: `docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md`. |
| WP-16 | Web UI: redesign of look, layout and flows | R-67 to R-72 | not estimated | Before WP-14 (decision 11). Direction Developer Console: panels that stay, a dark and a light theme. Functions and the API contract of WP-10 to WP-13 stay; the run data gets three read-only fields, and the server keeps the theme in `<home>/settings.json`. Design: `docs/superpowers/specs/2026-12-05-wp-16-web-ui-redesign-design.md`. |
| WP-14 | Web UI, part 5: one shared machine for people and pipelines | R-73 to R-77 | not estimated | A machine lock for `run --session` and `record --session` (exit code 3 when busy), `--wait` with wait files, a build folder (`session.json`, token `{build}`, `--build`, build list in the UI), `--origin`, `--copy-to`. No change to the agent for WP-14 (the fix wave of the final review corrected a defect of WP-13 in `Recorder`). Design: `docs/superpowers/specs/2026-12-06-wp-14-shared-machine-design.md` (decision 13). |
| WP-15 | Web UI, part 6: the running application | R-80 to R-85 | not estimated | A running application for a run and for a recording: the tool starts it, or connects to one that the user started (`agentmain`). A running application holds the machine. Design: `docs/superpowers/specs/2026-12-08-wp-15-running-application-design.md` (decision 14). |
| WP-17 | Failure triage agent (experiment) | none (an experiment makes no R-number) | not estimated | A separate tool `smoker-triage/` that reads a failed run and proposes a class for each failed scenario, with quotes that the tool verifies. Question: is the Claude Agent SDK useful for the teams. Design: `docs/superpowers/specs/2026-12-13-wp-17-triage-agent-design.md`. Plan: `docs/superpowers/plans/2026-12-13-wp-17-triage-agent.md`. |

Total for version 1.0 (WP-01 to WP-05, WP-09): 35 pd. Total for version 1.1 (WP-06, WP-07): 15 pd. WP-08: 10 pd.

### 4.3 Tasks

**WP-01 Verification and test base (6 pd)**

1. Select the smallest Swing application that operates in Equinox.
2. Add the agent option to `eclipse.ini` below `-vmargs`.
3. Start the application in record mode on Windows with JRE 8.
4. Record one scenario with five steps. Save it.
5. Replay the scenario on Windows. (Decision 5 removes the Linux replay.)
6. Write down each failure, the lint result and the startup time.
7. Add JUnit tests for `SnapshotDiff`, `Locators`, `IgnoreRules` and `Json`.
8. Change `selftest.sh` into a Maven integration test in module `smoker-it`.
9. Replace each `toUpperCase()` and `toLowerCase()` call with the `Locale.ROOT` form.
10. Run all tests with `-Duser.language=tr -Duser.country=TR`.

Completion criterion: the five-step scenario passes on Windows with JRE 8. The test report is in the GitHub repository (decision 6). (Decision 5 removes "on Linux with JRE 17".)
Decision point: if the agent cannot attach to the application, stop. Analyze the launcher before you start WP-02.

**WP-02 Snapshot model (8 pd)**

1. Add `schemaVersion` to `Scenario`. Refuse a file with a higher version.
2. Move `expected` from `Step` to the file `<scenario>.golden.json`.
3. Change the path format. A path starts at the nearest named component.
4. Add the comparison mode `named` as the default. Keep the mode `full` as an option for each scenario.
5. Store the first golden snapshot fully. Store each subsequent snapshot as a list of changes.
6. Add cell text, list items and tree labels to `NodeSnapshot`. Add the parameter `maxRows` with the default value 20.
7. Make the lint report names that are not unique.
8. Update `approve` and the HTML report for the new format.

Completion criterion: R-25a, R-30a and R-23b pass. A golden file for 10 steps on the demo application has fewer than 150 lines.

**WP-03 Wait conditions (3 pd)**

1. Add the action type `WAIT_FOR` with the fields `locator`, `attribute`, `matches` and `timeoutMs`.
2. Make the player examine the condition each 100 ms on the EDT.
3. Report FAIL with the last value when the timeout occurs.
4. Add a `Wait for…` button to the recorder toolbar. The developer selects a component with the picker.
5. Add a delayed answer to the demo application. Add a scenario that uses `WAIT_FOR`.

Completion criterion: R-23a passes. No scenario for the pilot application uses the action `WAIT`.

State on 2026-11-19: WP-03 is complete. It was merged on 2026-11-17 (PR #5). R-23a passes on the demo (`wait.json`, SelfTestIT) on macOS and on Windows. No pilot scenario uses `WAIT`. Test report: `docs/wp-03-windows-report.md`. F-02 is not tested on a product with the hardware simulator.

**WP-04 Log analysis (4 pd)**

1. Add the parameters `logPattern` and `failLevel` to the configuration.
2. Parse time, level, logger and message from each line.
3. Add each line that does not start with a time to the event before it.
4. Read each log file to its end before `Player` calls `hitsBetween`.
5. Use the time in the log line to assign the hit when the time is available.
6. Add a test with 100 repeated runs.
7. F-22: fail on Equinox framework errors (`FrameworkEvent ERROR`, unresolved bundles) in the application output or in `configuration/*.log`. Write the current step and the last log hits to `run-result.json` before each action, so that a `System.exit` of the application leaves a result.
8. F-24: `approve` on a run without `run-result.json` gives a message and exit code 2, as `lint` does.

Completion criterion: R-10a and R-12a pass. An unresolved bundle at startup gives FAIL. After `System.exit` in a step, `run-result.json` names that step. `approve` without `run-result.json` gives exit code 2.

State on 2026-11-22: WP-04 is merged (PR #11). On the demo, `SelfTestIT` shows that R-10a and R-12a pass, that the Equinox startup gives FAIL, that the report names the step after `System.exit`, and that `approve` without `run-result.json` gives exit code 2. WP-04 is complete; F-08, F-09, F-22 and F-24 are closed. The first Windows check on the pilot applications found a problem: an interleaved Equinox `!ENTRY` line lost its entry. PR #13 corrected it. The second Windows check passed: 5 of 5 runs, and 3 of 3 `jre8` runs give 28 hits (`docs/wp-04-windows-report.md`).

**WP-05 Suite mode and lifecycle (8 pd)**

1. Define the suite file `suite.json` with the fields `app`, `agentConfig`, `before`, `after`, `reset` and `scenarios`.
2. Replace the agent arguments with `config=<properties file>`.
3. Make the player run the scenarios in sequence in one JVM.
4. After each scenario, close all dialogs. Then do the `reset` action.
5. After FAIL, HANG or ERROR, stop the JVM. Start a new JVM for the scenarios that remain.
6. To stop, send `WINDOW_CLOSING` to the main window. Wait 10 s.
7. If the JVM continues to operate, stop the OSGi system bundle through reflection. Wait 10 s.
8. If the JVM continues to operate, call `System.exit`.
9. Make the CLI run `before` and `after`. Run `after` also when a scenario fails.

Completion criterion: R-36, R-37, R-38 and R-39 pass. 20 scenarios on the pilot application use one startup.

State on 2026-11-22: WP-05 is on branch `wp-05-suite-mode` (PR #15). On the demo, `SelfTestIT` shows that 20 scenarios use one startup, that a failure in a shared JVM runs again in a new JVM, and that `before`, `reset` and `after` operate with `DemoSimulator` (R-37, also in the Windows CI). The Windows check on `p2.product` passed: 20 scenarios use one startup (R-36), 20 stops end without `System.exit` (R-38), and an `out` path with `;` and a space operates (R-39) (`docs/wp-05-windows-report.md`). WP-05 is complete; F-03, F-04, F-10 and F-11 are closed. `p2.product` does not stop Equinox when its windows close, so each stop ends at stage 2. F-04 is not tested with the hardware simulator.

**Milestone 1: version 1.0.** Field phase (decision 8): after the code tasks of WP-06 and WP-07. One team uses the tool on one application in its merge request pipeline for two weeks. Measure the false failures. The target is fewer than 2 % of the runs.

**WP-06 Recorder (10 pd)**

1. Do a usability test with two developers. Each developer records three scenarios. Write down each problem.
2. DONE: Record tree selection as `SELECT` with the path of labels.
3. DONE: Record the double-click and the right mouse button as `CLICK` with the fields `count` and `button`.
4. DONE: Record a table cell edit as `SET_CELL` with row, column and value.
5. DONE: Record a spinner value as `SET_TEXT`.
6. DONE: Show the changes of the golden snapshot for the selected step in the toolbar.
7. DONE: Add the functions to move a step and to add a step group.
8. Correct the problems from task 1.
9. A larger recording control in the application, docked to a screen edge, with keyboard shortcuts for record, pause and mark step. It answers the problem of full-screen applications (the small toolbar is not easy to find) without the web UI. Not designed, not started.

State (2026-11-25): tasks 2 to 7 are code complete; merged in PR #25 (2026-11-25). `SelfTestIT` checks R-20a on the demo (`recorder.json`).
F-13 and F-21 stay open until the field phase (tasks 1 and 8, decision 8).

State (2026-11-29): F-25 and F-26 are corrected and merged to `master`. Not tested: an application with
JIDE components, and the field application of the report. JIDE support needs a design (task 8).

Completion criterion: R-20a passes. A developer who did not see the tool before records a scenario with 10 steps in less than 10 minutes.

**WP-07 CI matrix and report (5 pd)**

1. DONE: Add the parameter `--label` to the CLI. Write the label into `run-result.json`.
2. DONE: Add the command `report --merge <dirs>`. It joins the results of all jobs into one HTML file.
3. DONE: Keep the step results of the last 20 runs in `history.json`. Show them in the report.
4. Add the two matrix jobs (Windows, JRE 8 and 21) to `.gitlab-ci.yml`. Remove the job `smoke:linux` (field phase, decisions 8 and 9).
5. DONE: Add the locale, time zone, look and feel and window size parameters (R-34).
6. DONE: Add a Maven Enforcer rule or a script that finds `-javaagent:smoker` in a release build and fails the build.
7. DONE: Add the command `lint --baseline <file>`. It writes the current lint results to a baseline file. The pipeline fails only for a result that is not in the baseline file.

State (2026-11-25): tasks 1 to 3 and 5 to 7 are code complete on branch `wp-07-ci-report`. `SelfTestIT` checks R-41, R-42, R-34 and R-40a on the demo
(`matrixReportJoinsTwoJobs`, `localeAndTimeZoneFromTheConfiguration`, `checkReleaseFindsTheAgentOption`, `lintBaselineFailsOnlyForANewResult`).
Task 4 (the GitLab jobs) and R-02a stay in the field phase (decision 8). The Windows CI passes on PR #27 (`default`, `locale-tr`, `locale-tr-jre8`). The Windows check on `p2.product` passes (`docs/wp-07-windows-report.md`).
F-18 stays open until the field phase (R-02a) and WP-08.
WP-07 is "code complete", not complete.

Completion criterion: R-02a, R-34, R-41, R-42 and R-40a pass.

**WP-10 Web UI, part 1: sessions and data views (not estimated)**

Design: `docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md`. Plan: `docs/superpowers/plans/2026-11-29-wp-10-web-ui-sessions.md`.

1. DONE: the session folder `session.json` with `suite.json` (R-50).
2. DONE: `run --session` with run folders, the run id and `keepRuns` (R-51). `job-result.json` has the optional field `dir` for each scenario.
3. DONE: `lint --session` (R-51).
4. DONE: the command `ui` with the local server, the five protection rules and the API below `/api/v1` (R-52).
5. DONE: the module `smoker-ui` (React, TypeScript, Vite) with the 12 routes of spec section 8 (R-53). The built files are in `smoker-cli.jar`.
6. DONE: `SelfTestIT` checks `run --session`, `lint --session` and the server (`sessionKeepsRunsAndTheUiShowsThem`).
7. DONE: the Impeccable audit of the built UI. It found no P0 and no P1 finding.
8. Done: the three jobs of the Windows workflow pass (PR #29, run 46351612196).
9. DONE: the check on the Windows PC with `p2.product` (2026-11-30): `docs/wp-10-windows-report.md`. Claude Code did the steps through Rex. The owner made a third run and looked at the pages.

State (2026-11-30): complete. Merged to `master` in PR #29 (commit 61160c5).
On macOS, `mvn -B verify` and `mvn -B verify -Plocale-tr` pass (Maven on JDK 27; the test counts are from the build after the third fix round, 2026-11-30, see `docs/history.md`): `smoker-core` 128, `smoker-agent` 417 (7 skipped), `smoker-cli` 428 (3 skipped),
`smoker-ui` 262, `smoker-it` 22. Not tested: Linux, a build behind Nexus, the GitLab image, other browsers than Chromium.
Windows CI on PR #29 (commit 951dc9b, run 46351612196): `default`, `locale-tr` and `locale-tr-jre8` pass, with 22 IT in each job. `docs/history.md` has the counts.
The completion criterion passed. Follow-ups, done: F-27 (PR #32), the card of a session whose `session.json` cannot be read, and two runs of the same minute on the page `Runs`.

Completion criterion: `mvn -B verify` and `mvn -B verify -Plocale-tr` pass on macOS, and the three jobs of the Windows workflow pass.
On the Windows PC with `p2.product`, the owner makes a session in the UI and runs `run --session` two times, and each page shows the data of these runs.
An Impeccable audit of the built UI gives no P0 and no P1 finding.

**Milestone 2: version 1.1.** All teams can use the tool. The Nexus repository contains the released artifacts.

**WP-11 Web UI, part 2: start a run, live status (not estimated)**

Design: `docs/superpowers/specs/2026-11-30-wp-11-run-from-ui-design.md`. Plan: `docs/superpowers/plans/2026-11-30-wp-11-run-from-ui.md`.

1. DONE: the token for each API request (R-57).
2. DONE: `run --session` with `--run-id`, the run lock, `stop-request`, `job-progress.json` and the key `stopFile` of the agent (R-54, R-56).
3. DONE: the live state of a run from its files, and the event stream (R-55).
4. DONE: start and stop from the server (`UiRuns`), `Run` on the Overview, the live page with `Stop run` (R-54, R-55, R-56).
5. DONE: `SelfTestIT` checks the chain with the demo application (`uiStartsARunShowsItLiveAndStopsIt`).
6. DONE, in part: the audit of the Overview and of the run page by the author (Playwright, measured contrast, `impeccable detect` `[]` on the changed source and on two pages): no P0 and no P1 finding. The scores are the judgment of the auditor; no scored report of the tool was saved. `docs/history.md` lists the open P2 and P3 findings and what was not done.
7. DONE: the three jobs of the Windows workflow pass (PR #37, run 46612996721, commit da019d5; the first run failed in three tests that are corrected since).
8. DONE: `docs/wp-11-windows-report.md` (2026-12-01, commit 9a3983d, scripted, then runs of the owner). V-1 to V-7 and V-9 to V-12 pass (V-12 with a JDK 25). V-8 gave F-31, accepted. The owner clicked `Run` and `Stop run` on the Windows PC (run `20261201-154056` is `Stopped`). The row of the live page changed by itself (owner).

State (2026-12-01): items 1 to 7 are done and merged to `master` (PR #37, commit e1b7c95). WP-11 is complete: the completion criterion passed on 2026-12-01 (the owner clicked `Run`, saw the progress and stopped a run). F-31 is decided.
On macOS, `mvn -B verify` and `mvn -B verify -Plocale-tr` pass (Maven on JDK 27): `smoker-core` 129, `smoker-agent` 432 (7 skipped), `smoker-cli` 596 (3 skipped), `smoker-ui` 332, `smoker-it` 23.
Known and accepted: the live page counts the steps of the scenario, and the finished run counts also the startup entry (so `wait1` shows 2 steps live and 3 steps after the end).
A scenario that did not run shows its key in the result, not its name. F-30 is corrected (PR #38).

Completion criterion: `mvn -B verify` and `mvn -B verify -Plocale-tr` pass on macOS, and the three jobs of the Windows workflow pass. An Impeccable audit of the changed pages gives no P0 and no P1 finding.
On the Windows PC with `p2.product`, the owner clicks `Run`, sees the progress on the second screen, and stops a run (`docs/wp-11-windows-check.md`).

**WP-12 Web UI, part 3: approve, editor, names (not estimated)**

Design: `docs/superpowers/specs/2026-12-02-wp-12-approve-editor-names-design.md`. Plan: `docs/superpowers/plans/2026-12-02-wp-12-approve-editor-names.md`.

1. DONE: the base of each write: the run rule of a session, the write lock for a start, the atomic write of the golden file (R-59 to R-62).
2. DONE: `Approve` as a class that the CLI and the server call; the output of `approve` did not change (R-59).
3. DONE: the undo store in the home folder of `ui` (R-62).
4. DONE: the approve request of the server and the approve state of a run (R-59).
5. DONE: the approve on the step page and the scenario page of a run (R-59).
6. DONE: the baseline and undo requests of the server (R-61, R-62).
7. DONE: `Write baseline`, the undo line and the mark `no golden` in the pages (R-61, R-62).
8. DONE: `ScenarioCheck`, the check of a changed scenario (R-60).
9. DONE: the editor requests of the server with the golden rule (R-60).
10. DONE: the editor page: the step list, move, remove, restore and save (R-60).
11. DONE: the editor page: the form of a step and the component list (R-60).
12. DONE: `SelfTestIT` (`uiApprovesEditsAndWritesTheBaseline`), the documents, the audit and the two verify builds on macOS (2026-12-02). The audit found one P1 (a check problem of a new step did not show at its field); it is corrected. On macOS, `mvn -B verify` and `mvn -B verify -Plocale-tr` pass: `smoker-core` 158, `smoker-agent` 463 (7 skipped), `smoker-cli` 714 (3 skipped), `smoker-ui` 462, `smoker-it` 24.
13. DONE: the three jobs of the Windows workflow (run 46946720040, 2026-12-02).
14. DONE: `docs/wp-12-windows-report.md` (2026-12-02, scripted through the API; the pages were not looked at on Windows).

Completion criterion: the unit tests and `SelfTestIT` pass in `mvn -B verify` and `mvn -B verify -Plocale-tr` and in the three Windows CI jobs. An Impeccable audit of the changed pages and of the editor page gives no P0 and no P1 finding.
On the Windows PC with `p2.product`, the owner changes a step of `walk` in the editor, adds a step with a component from the list, runs the session, approves in the UI, sees PASS in the next run, writes the baseline and takes one change back (`docs/wp-12-windows-check.md`, report `docs/wp-12-windows-report.md`).
WP-12 is code complete when items 1 to 13 are done. It is complete when item 14 is done too.

**WP-13 Web UI, part 4: record from the UI (not estimated)**

Design: `docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md`. Plan: `docs/superpowers/plans/2026-12-03-wp-13-record-from-ui.md`.

1. DONE: `JsonLines`, the line files of the control channel (R-63, R-66).
2. DONE: the shared pick code (`PickHighlight`, `WaitForPicker.Host`) and the recorder state that the control reads (`unsaved`, the golden mark, the end of a text input) (R-64). The toolbar tests pass without a change of their assertions.
3. DONE: `RecorderControl` and `ControlEvents`: the events and the commands (R-64).
4. DONE: the agent start with `controlDir`, the stop file in record mode, `alive` (R-63, R-64).
5. DONE: `SuiteCommands`: the `before`, `reset` and `after` commands as a class (R-63).
6. DONE: the command `record --session` (`RecordSession`) (R-63, R-66).
7. DONE: the state of a recording from the files (`SessionRecord`) (R-64, R-66).
8. DONE: the server: start, state, stream, stop, and one application at a time (`UiRecord`) (R-63, R-66).
9. DONE: the server: the commands to the recorder (R-64).
10. DONE: the server: the save of a recording into the session, with the undo store (R-65).
11. DONE: the pages: the start of a recording and the line of a recording in progress (R-63).
12. DONE: the record page: states, controls, steps, preview, save and end (R-64, R-65).
13. DONE: the record page: the `Wait for…` form (R-64).
14. DONE: the test input of the demo application (`-Ddemo.inputFile`). Since Task 15 a click goes to the window of the component, so a visible glass pane gets it first.
15. DONE: `SelfTestIT#uiRecordsAScenarioAndItsRunPasses`, the documents and `docs/wp-13-windows-check.md`. The test passed alone on its first run (9.2 s) and in `mvn -B verify` and `mvn -B verify -Plocale-tr` on macOS (2026-12-03, head 7a03f13). The audit in Chromium (1280 px and 480 px, light and dark) found no P0 and no P1; the open P2 and P3 findings are in `CLAUDE.md`.
16. DONE: the three jobs of the Windows workflow pass (run 47156820965, commit 6b66ab3, 2026-12-03, branch `hosted-check/wp-13-record-from-ui`). Two earlier runs (47145475092, 47148401154) failed in `SelfTestIT#uiRecordsAScenarioAndItsRunPasses` in 1 and 2 of 3 jobs: the demo JVM did not get the keyboard focus of the OS (`no focus demo.name`), not even after a `java.awt.Robot` click. Since 6b66ab3 the demo input `type` gives the field its focus and key events through `KeyboardFocusManager.redispatchEvent`. `mvn -B verify` on the Windows PC (JDK 25, through Rex) also passes.
17. DONE: `docs/wp-13-windows-report.md` (2026-12-05, commit deaee28): X-1 to X-20 pass. The owner recorded with real clicks and real keys on `p2.product`; the first run gave no ERROR. No new defect of the tool. The procedure `docs/wp-13-windows-check.md` is corrected (steps 9.6, 15.4, 16).

Completion criterion: the integration test passes in `mvn -B verify` and `mvn -B verify -Plocale-tr` on macOS and in the three Windows CI jobs.
The owner records one scenario of `p2.product` on the record page with real clicks on Windows, saves it, and its first run from the UI gives no ERROR (`docs/wp-13-windows-check.md`, report `docs/wp-13-windows-report.md`).
The check also records what happens with a modal dialog of the application open, with a text field at a click in the browser, and after a restart of `ui` during the recording.
WP-13 is code complete when items 1 to 16 are done. It is complete when item 17 is done too.

State (2026-12-05): items 1 to 17 are done. WP-13 is complete. It is merged to `master` (PR #46, commit 52b7aa5). The three jobs of the Windows workflow pass on the head of the pull request (run 47165855167, commit 919af1f). The check on `p2.product` passed (`docs/wp-13-windows-report.md`).

**WP-16 Web UI: redesign of look, layout and flows (not estimated)**

Design: `docs/superpowers/specs/2026-12-05-wp-16-web-ui-redesign-design.md`. Mockup: `docs/superpowers/specs/2026-12-05-wp-16-web-ui-mockup.html`.
Plan: `docs/superpowers/plans/2026-12-05-wp-16-web-ui-redesign.md`.

1. DONE: The run data: `stepList`, `approve`, `notRun`, `action`, one read for each file (R-68).
2. DONE: User settings: `settings.json`, the two requests, the theme in the page (R-67).
3. DONE: Tokens, fonts, theme switch (R-67).
4. DONE: Primitives: panel, rows, status mark, history strip, title hook (R-67, R-72).
5. DONE: Frame: top bar, navigation, session menu, load rules (R-69, R-72).
6. DONE: Run workbench: a finished run (R-68).
7. DONE: Live run: one stream in the frame, the run control, the live workbench (R-68, R-69).
8. DONE: Session workplace and the run list (R-69).
9. DONE: Scenario workbench: view mode (R-70).
10. DONE: Scenario workbench: edit mode (R-70).
11. DONE: Record page (R-71).
12. DONE: Home, New session, Settings, Names, error pages (R-67, R-72).
13. DONE: CSS clean-up and the measured contrast (R-67).
14. DONE: Documents and the check procedure.
15. DONE: Verification, browser pass, finish review, `DESIGN.md`, final review. OPEN: Windows CI, the owner check on `p2.product`.

State on 2026-12-06: tasks 1 to 15 are done. `mvn -B verify` and `-Plocale-tr` pass on macOS (head 2a41c38). Merged in PR #49 (commit 64b9340, 2026-12-06); the Windows workflow passes on the head of the pull request (run 47612517117). The check of the owner passed on 2026-12-06 (`docs/wp-16-windows-report.md`, Y-1 to Y-15), so WP-16 is complete. Open findings: N-1, N-2, N-4, N-6.

Completion criterion: `mvn -B verify` and `mvn -B verify -Plocale-tr` pass on macOS, and the three jobs of the Windows workflow pass.
The owner checks on Windows in Chrome on `p2.product` (`docs/wp-16-windows-check.md`, report `docs/wp-16-windows-report.md`):
from the workplace of a session whose last run failed, one click shows the difference of the failed step;
`Run` in the top bar starts a run, the workbench shows it live, and at its end the first failed step shows;
the owner approves a step in the run workbench and takes it back there, and edits a step and saves without leaving the scenario workbench;
the owner records a scenario and saves it, and the record page shows one state line and one message line;
the theme switch changes the theme at once, a reload and a restart of `ui` on another port keep it, and System follows the Windows setting;
the owner says that the look is not generic.

State (2026-12-05): the direction is chosen (Developer Console). The owner approved the design and the mockup. The plan is written. No task is done; no product code is changed.

**WP-14 Web UI, part 5: one shared machine (not estimated)**

Design: `docs/superpowers/specs/2026-12-06-wp-14-shared-machine-design.md`. Plan: `docs/superpowers/plans/2026-12-06-wp-14-shared-machine.md`.

1. DONE: `MachineLock`: the lock and the wait files (R-73, R-74).
2. DONE: `run --session` takes the machine lock; `--home`, `--wait`, exit code 3 (R-73, R-74).
3. DONE: `record --session` takes the machine lock (R-73).
4. DONE: the `build` field of `session.json` and the token `{build}` (R-75).
5. DONE: `--build` and `--origin`, and the result fields (R-75, R-76).
6. DONE: `--copy-to` (R-77).
7. DONE: server: the children get `--home`, `--origin ui` and `--build`; the build list (R-75, R-76).
8. DONE: server: who waits, the reason `machine`, origin and build in the data, the build fields of the session (R-74, R-76).
9. DONE: pages: the build select in the run control and in the record forms (R-75).
10. DONE: pages: origin and build of a run, the wait line, the reason `machine`, the build fields in Settings (R-74, R-76).
11. DONE: `SelfTestIT#aJobWaitsForTheMachineAndUsesItsBuild`, and the documents (README "Shared machine", architecture section 3c, this plan, `CLAUDE.md`, `PRODUCT.md`) and `docs/wp-14-windows-check.md`.
12. DONE 2026-12-06: the audit of the changed views (Impeccable, Chromium, 1280 px, 480 px, 320 px, both themes; no P0, no P1), the push (PR #56), the final review and its fix wave, and a green Windows CI (run 47693440742, head 22f5f69; run 47687607486 on head 182e87c was red, the fix wave corrected its causes).
13. DONE: the check on `p2.product` (2026-12-07, commit f308740, `docs/wp-14-windows-report.md`): Z-1 to Z-12 pass. A scripted round through the API, then a click round with real input on the desktop of the owner. No new defect of the tool.

Completion criterion (spec section 14.5): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass on macOS, and the jobs `default` and `locale-tr-jre8` of the Windows workflow pass; the integration test of item 11 passes in each of them;
an Impeccable audit of the changed views gives no P0 and no P1 finding; the check on the Windows PC passes.
WP-14 is code complete when items 1 to 12 are done. It is complete when item 13 is done too. A run from a real CI runner belongs to the field phase (decision 8).

State (2026-12-07): items 1 to 13 are done. Item 12 made WP-14 code complete. `mvn -B verify` and `-Plocale-tr` on macOS (head b0e4dc5) and the Windows CI (run 47693440742) pass. Item 13 is done (2026-12-07). WP-14 is complete: merged in PR #56 (commit 61c7e9d, 2026-12-07).

**WP-15 Web UI, part 6: the running application (not estimated)**

Design: `docs/superpowers/specs/2026-12-08-wp-15-running-application-design.md`. Plan: `docs/superpowers/plans/2026-12-08-wp-15-running-application.md`.

0. DONE: The plan documents
1. DONE: Agent: the removal of what a job installs (R-85)
2. DONE: Agent: the modes `idle`, `leave`, `stop`, the answer file and the state (R-80)
3. DONE: Agent: a play job with `stay` (R-82)
4. DONE: Agent: a recording with `stay` (R-82)
5. DONE: CLI: the attach wrapper and the call of the agent (R-80)
6. DONE: CLI: the record of the running application and the machine rule (R-83)
7. DONE: CLI: `app start`, `app close`, `app list` (R-81)
8. DONE: CLI: `app connect`, `app disconnect`, `app restart` (R-80)
9. DONE: CLI: `run --session --running` (R-82, R-84)
10. DONE: CLI: `record --session --running` (R-82)
11. DONE: Server: the application requests, the state, the reason `application` (R-84)
12. DONE: Pages: the application line and `Connect…` (R-84)
13. DONE: Pages: run, record and runs with a running application (R-84)
14. PARTLY DONE: `SelfTestIT#aRunningApplicationServesJobsAndHoldsTheMachine` (done, commit f21dc35) and the documents (done). DONE 2026-12-09: the audit (17 of 20, no P0, no P1) and the final review (Fable, "with fixes") with its fix wave (commits 70a03f9..60c90e9 and the documents). Open: a green Windows CI and the check on `p2.product` (`docs/wp-15-windows-check.md`, not yet run).

State (2026-12-09): items 0 to 14 are done. WP-15 is complete (the owner accepted the check on 2026-12-09): the audit, the final review, its fix waves and a green Windows CI (run 48221648032, head e789002) are done. The check on `p2.product` passed on 2026-12-09 in a scripted round and a click round (`docs/wp-15-windows-report.md`). Accepted by the owner: A-6, A-11 and A-13 have only the scripted round, and the state `Ended` was not seen on `p2.product`.

**F-35 One attribute of one component (R-78, R-79)**

Design: `docs/superpowers/specs/2026-12-07-f-35-field-ignore-rule-design.md`. Plan: `docs/superpowers/plans/2026-12-07-f-35-field-ignore-rule.md`.

1. DONE: the model, `IgnoreRules.ignoresAttribute` and the diff (R-78).
2. DONE: `ScenarioCheck` for `ignore.fields` (R-78).
3. DONE: the preview of the recorder (R-78).
4. DONE: server: the editor save with `fields`, the data, and the request `POST .../ignore` (R-78, R-79).
5. DONE: the editor field `Ignored attributes of a component` and the view mode (R-78).
6. DONE: the button `Ignore this attribute` on the step page of a run (R-79).
7. DONE: the check of `SelfTestIT#greetScenarioGivesNoGoldenThenPassThenFailAfterAChange`, and the documents (README, this plan, `CLAUDE.md`) and `docs/f-35-windows-check.md`.
8. DONE: the check on `p2.product` passed on 2026-12-07 (commit 81e8a80, `docs/f-35-windows-report.md`): A-1 to A-7 pass. Findings P-1 (the line problem of the editor stayed below the visible part of the panel) and P-2 (the undo line of the step page had no left padding) are fixed on 2026-12-07, merged in PR #59 (commit c91de70): the first problem of the editor scrolls its whole field box (with the problem text) into view; the ignore undo line of the step page is in its own padded section (`write write--undo`). Vitest (`ScenarioEditPanels.test.tsx`, `RunStepDetail.test.tsx`, both failed on the old code) and a check in Chromium (Playwright, 1920 x 700 and 1920 x 1080, light theme). Not checked on Windows.

State on 2026-12-07: items 1 to 8 are done; F-35 is complete, merged in PR #58. Change during the build: the ignore request does not refuse a scenario that changed after the run (design section 14). The final review fix wave adds `canIgnore` to the step data of a run; the page shows the button from it (design section 14). Test counts of the full build: see `docs/history.md`. The Windows check passed on 2026-12-07 (Chrome, real clicks).

**F-36 Paths outside ASCII on Windows (R-86, R-87)**

Design: `docs/superpowers/specs/2026-12-09-f-36-non-ascii-paths-windows-design.md`. Plan: `docs/superpowers/plans/2026-12-09-f-36-non-ascii-paths-windows.md`.

1. DONE: The plan documents.
2. DONE: The spike on the Windows CI runner (runs 48253779063 and 48255251391; design section 14).
3. DONE: Core: the codec `ArgCode` (R-86).
4. DONE: Agent: the option `configEncoded=` (R-86).
5. DONE: CLI: the agent option and the attach argument in ASCII (R-86).
6. DONE: CLI: `--encoded-args` and the commands of the server children (R-86).
7. DONE: CLI: the check of the agent jar path and the limit of the attach argument (R-87).
8. DONE: CLI: the warning for a user command and the text for `?` in an option (R-87).
9. DONE: `SelfTestIT` with folders outside ASCII (R-86).
10. DONE: Documents and the Windows procedure (`docs/f-36-windows-check.md`).
11. DONE: Windows CI, PR #70 and PR #71 (merged).
12. DONE: The check on `p2.product` and the completion (2026-12-09, `docs/f-36-windows-report.md`).

State on 2026-12-09: items 1 to 12 are done: F-36 is complete; the Windows CI passes (run 48286068626, head 36a5a43; the earlier run 48282328195 failed in three test defects, fixed in the fix wave of the final review). The check on `p2.product` passed on 2026-12-09 (item 12; N-1 to N-9, scripted round). Test counts: see `CLAUDE.md`.

Open minor points of F-36 (from the final review and the task reviews, 2026-12-09; not fixed; none stops a job that works or gives a wrong result):

- M-1: a `reset` command that only the agent runs gets no T-2 warning.
- M-2: the text `Run from a terminal` of the run page gives a plain command. It can hold a path that the code page cannot carry (a hop that the design does not name).
- M-3: `run --session` tests the agent jar path (T-1) after it takes the machine lock (and after `--wait`). The run folder is removed again.
- M-4: the T-3 hint also shows for a `?` in a path that came from a file, not from a launcher.
- M-5: the Javadoc of `ArgCode.decode` is incomplete.
- M-7: no test of the `ui` warning (T-1) at its start, of T-1 in the old `record` command, or of an unknown charset name.
- M-8: the child helper of `EncodedArgsChildTest` reads the output before its 60 s limit.
- M-9: code shape: the split of the app command and the removal of `{agent}` are in two places (`Main.appCommand`, `Main.startLines`); the import order is not tidy.
- M-10: the clean-up (`finally`) of the new IT; no IT for a recording or a running application in a folder outside ASCII.
- M-11: small document points.
- M-12: in `UiRuns` and `UiRecord`, T-1 comes after the busy refusals, so a busy text wins.
- The README list of T-3 names `--build`, `check-release` and `report --merge`; no test covers these three.
- The one-sentence scope of R-86 is not in the requirement row.
- `ArgCode.encode` writes `?` for a single surrogate (not a valid character) without an error.
- `ArgCode.encodeArgs` does not mark a list of plain arguments whose first word is `--encoded-args` (the tool never builds such a list: its first word is a command).
- T-6 refuses an attach argument of 1001 to 1023 bytes that a call accepts today (the limit has a margin).

**F-37 Several selected items of a list (2026-12-09)**

1. DONE: Design (`docs/superpowers/specs/2026-12-09-f-37-list-multi-select-design.md`).
2. DONE: `smoker-core`: `Action.values`, `NodeSnapshot.selectedIndices` (`GoldenCodec`, `SnapshotDiff`, `IgnoreRules`), the `SELECT` rule of `ScenarioCheck`.
3. DONE: `smoker-agent`: the recorder reads a list at the release; the replay of `values`; the snapshot.
4. DONE: `smoker-ui`: the field `Items` of the step form.
5. DONE: README.
6. Windows CI and the pull request.
7. The check on Windows by the owner (Shift-click, Ctrl-click and a drag on a list of the application).
8. DONE (code): Part 2 (second pull request, owner decision 2026-12-09): table rows and tree paths with the mouse, and the selection keys on a list, table or tree (design section "Part 2"; branch `f-37-part-2-table-tree-keys`). Windows CI and the check on Windows are open.

**F-38 Scenario management: skip, run one, delete, rename, duplicate (R-88 to R-92)**

Design: `docs/superpowers/specs/2026-12-10-f-38-scenario-management-design.md` (approved by the owner on 2026-12-10). Plan: `docs/superpowers/plans/2026-12-10-f-38-scenario-management.md`.

1. DONE: Core: the fields `skip` and `skipReason`, the status `SKIPPED`, the fields of `job-result.json`, the rules of the reader and of `ScenarioCheck` (R-88, R-89).
2. DONE: Agent: `Player` does not run a skipped step (R-89).
3. DONE: CLI: `SuiteRunner` leaves a skipped scenario out of the launch plan; the reset scenario cannot be skipped (R-88).
4. DONE: Reports: `junit.xml`, `report.html`, the merged report and the history (R-90).
5. DONE: CLI and server: `run --session --only` and the field `only` of a run request (R-91).
6. DONE: Server: the status of a scenario from the newest run that has it; the skip request; the editor keeps the skip (R-88, R-90, R-91).
7. DONE: Server: delete, rename and duplicate with undo (`SessionScenarioFiles`, R-92).
8. DONE: Pages: the skip marks, the verdict counts, `only` in the run list (R-90, R-91).
9. DONE: Pages: the actions of the scenario page, the skip fields of the editor, `Run this scenario` on the record page (R-88, R-91, R-92).
10. DONE: `SelfTestIT#scenarioManagementSkipsRunsOneAndUndoes`, the documents and `docs/f-38-windows-check.md`.
11. Windows CI and the pull request.
12. PARTLY DONE: the check on Windows (`docs/f-38-windows-check.md`), scripted round on 2026-12-10 (`docs/f-38-windows-report.md`): K-2 to K-13 pass, K-1 fails. Not done: the pages in a browser.

State on 2026-12-10: items 1 to 11 are done, item 12 partly; F-38 is merged. Test counts: see `docs/history.md`.

**WP-08 Extensions (10 pd)**

1. Hints API (3 pd): the interface `SmokerState` with the method `String smokerState()`. A component that paints its own content implements it. Add `Smoker.busy()` and `Smoker.idle()`.
2. Logback fragment (3 pd): a fragment bundle for `ch.qos.logback.classic` with an appender. The appender sends each event to the agent.
3. Robot fallback (2 pd): the action `ROBOT_CLICK` for dialogs of the operating system.
4. Region screenshot comparison (2 pd): an optional comparison of one component image with a tolerance value.

Do each item only when a team needs it.

**WP-09 Naming assistant (6 pd)**

Purpose: decrease the work to give names to the components of an existing application.

1. DONE: For each unnamed component, find the nearest parent that is an instance of an application class.
2. DONE: Use reflection to find the field of that parent that refers to the component.
3. DONE: Write the lint result with these columns: window, application class, field, component type, visible text, proposed name.
4. DONE: Make the proposed name from the view name and the field name. Example: field `saveButton` in `OrdersPanel` gives `orders.btn.save`.
5. DONE: Add the command `lint --emit-patch`. It writes one line of Java for each result, for example `saveButton.setName("orders.btn.save");`, with the class where the developer must add it.
6. DONE: Add the option `autoNames=true`. The agent then uses the name `@<Class>.<field>` at run time for a component without a name. The source code does not change.
7. DONE: Mark each automatic name in the report. An automatic name changes when a developer renames the field.

Completion criterion: on the pilot application, the tool proposes a name for a minimum of 80 % of the unnamed interactive components. A scenario that uses automatic names passes on Windows. Status: met on 2026-11-16. Pilot: 14 of 14 proposals (100 %, `docs/wp-09-pilot-report.md`). The demo scenario `notes.json` passes on macOS (SelfTestIT), and `docs/wp-01-pilot/pilot-autonames.json` passes on Windows with JRE 8. WP-09 is complete.
Sequence: do WP-09 immediately after WP-01. The lint result from WP-01 is its input.

Follow-up (2026-11-22), so that a team can use the naming assistant before version 1.0:

8. DONE: `Save` in the recorder writes `<scenario>.lint.json` with the lint of the record session, and of one snapshot at the save. `lint --run` reads these files too. `record` prints the summary line. A record session with no steps gives a lint.
9. DONE: `JSpinner` and `JSlider` are interactive components. They get lint entries and proposals (`spn`, `sld`).
10. DONE: a generated field name (`jButton1`, `btnNewButton_1`, `textField_1`, `tabs`) gives way to the visible text and the label. It is the last source. `jButton1` with the text `Save` gives `orders.btn.save`, and the patch line stays `jButton1.setName(...)`.
11. DONE: a component with a label (`JLabel.setLabelFor`) gets the text of the label when it has no field and no text (source `label`). A labeled text field in a local variable now gets a proposal.
12. DONE: `record` creates the scenario folder before the application starts. Before, a scenario folder that did not exist gave a stack trace: the CLI could not create `<scenario>.record.log`.
13. DONE: findings of the Windows check (`docs/wp-09-windows-report.md`, 2026-11-23). The password warning comes at the first key that changes a password field, not at the focus. The toolbar shows `paused` or `RECORDING` in its title, and a save with no steps while paused gives a hint. `README.md` describes the remote desktop workaround (`J2D_D3D=false`, `-Dsun.java2d.d3d=false`).

**WP-17 Failure triage agent (experiment, not estimated)**

Design: `docs/superpowers/specs/2026-12-13-wp-17-triage-agent-design.md`. Plan: `docs/superpowers/plans/2026-12-13-wp-17-triage-agent.md`. Tool and its README: `smoker-triage/`. Merged to `master` in PR #75 (commit 40d75e2, 2026-12-16).
An experiment: no R-number. The question is whether the agent loop is worth its cost, on the same failed runs, against one model turn with no tool.

Completion criterion (home round, Claude Sonnet 5.5). A repeat is right when it gives the expected class and has one or more verified evidence entries. A case is right when 2 of 3 repeats are right.

1. `agent` mode: 6 or more of 8 cases are right.
2. No repeat of a `REAL_BUG` case gives `GOLDEN_OUTDATED`, in each mode (`UNCLEAR` is permitted).
3. `agent` mode: 90 % or more of all evidence entries are verified. The table gives the same number for `single`.
4. The owner checks one `REAL_BUG` report and one `GOLDEN_OUTDATED` report, each in under 2 minutes.
5. The report `docs/wp-17-triage-experiment-report.md` has the table of `single` against `agent` and one sentence of conclusion: the agent loop is worth its cost when `agent` is right in 2 or more cases where `single` is wrong. If not, one call is sufficient.

The work round (internal model through the gateway, same commands) is a task of the owner at work. Until then: not tested.

State on 2026-12-13: the code (Tasks 1 to 9) and the documents (Task 10) are done. The fix wave of the final review is done: the session rule with the field `suite`, no class without a verified quote, the roots in the single prompt, the run case heading, `--max-cost`, `persistSession: false` and no auto memory, the endpoint line, one list of failed steps, the check of each path key of the hook, and neutral case ids `c01` to `c08`.
`npx vitest run` in `smoker-triage` gives 14 files, 192 tests, all pass (macOS, Node.js v26.13.1; on Windows 191 pass and 1 is skipped, 2026-12-16). `make-cases` made the 8 cases again (2 for each class). State on 2026-12-14: Home round 2026-12-14 (`claude-sonnet-5-5`, subscription login): `single` 8 of 8 cases right, `agent` 8 of 8; no `REAL_BUG` as `GOLDEN_OUTDATED`; verified evidence 94.4 % (single) and 93.3 % (agent). Report: `docs/wp-17-triage-experiment-report.md`. Criteria 1, 2, 3 and 5 pass; criterion 4 (the owner check of two reports) is open. The conclusion: `agent` is right in no case where `single` is wrong, so one call is sufficient on these 8 demo cases. The first real call needed `maxTurns: 2` for `single` (commit 060e3cb).

## 5. Risks

| Risk | Probability | Effect | Mitigation |
|---|---|---|---|
| The product launcher prevents the agent option. | Low | The tool cannot be used. | WP-01 finds this in the first week. Alternative: environment variable `JAVA_TOOL_OPTIONS`. |
| Many components have no name. | High | Locators use text and position. Scenarios fail after layout or language changes. | Use the lint result from WP-01 to estimate the work. Use automatic names (WP-09) and `lint --emit-patch` to add real names. Add a naming rule to the code review checklist. |
| Important state is in components that paint their own content. | Medium | The snapshot does not show the state. | Count these components in WP-01. Move the hints API from WP-08 to version 1.0 if the count is high. |
| The simulator gives different answers in each run. | Medium | Golden snapshots fail without a software defect. | Use `ignore` rules and `WAIT_FOR`. Use simulator scenarios that do not change. |
| The Windows runner operates as a service. All smoke tests use Windows runners (decision 5). | Medium | Screenshots fail. Replay and snapshots continue to operate. | Set `screenshots=off` for these runners, or run the runner in a user session. |

## 6. Decisions that the owner must make

1. DECIDED 2026-11-14 (replaces the decision of 2026-11-12): the pilot application for WP-01 is p.osgi.ds.
   The five-step scenario uses `com.kk.pde.ds.product` (`p2.product`). The HANG test uses `com.kk.pde.ds.spike.master.product`.
   Effects: p.osgi.ds has no simulator, no component names, no `eclipse.ini` and no log file.
   WP-01 does not test the simulator risks (F-02, F-04). WP-03 and WP-05 must test them on a product with a simulator.
5. DECIDED 2026-11-15: the smoke tests run on Windows only. The target applications load Windows DLLs and cannot start on Linux.
   s.smoker operates in the JVM of the application, so a Linux runner cannot test them.
   Effects: WP-01 task 5 and the completion criterion have no Linux replay. R-02a has four jobs, not eight. R-41 shows four columns. (Decision 9 changes this to two jobs and two columns.)
   WP-07 removes the job `smoke:linux`. s.smoker itself continues to build and test on macOS and Linux (`xvfb-run`) for its developers.
6. DECIDED 2026-11-15: test reports go into the GitHub repository (`docs/`), not into Confluence. Confluence is not available on the Atlassian site now.
   Move the reports to Confluence when the space `s.smoker` exists.
7. DECIDED 2026-11-15: the default comparison is `all`. It compares all components that show state, unnamed components included.
   Paths start at the nearest named ancestor or at the window. `named` is an option for each scenario. This changes R-30a.
2. Select the number of developers who build s.smoker (not the developers of the application). With three developers, version 1.0 needs approximately three to four calendar weeks. With one developer, it needs approximately seven weeks.
3. DECIDED 2026-11-12: the naming rule `<view>.<widget>` applies to all teams. WP-09 refines it: the proposed names are `<view>.<type>.<field>`, for example `orders.btn.save`. The lint uses a baseline file. Only new lint results fail the pipeline.
4. DECIDED 2026-11-12: lint results fail the pipeline from version 1.1.
8. DECIDED 2026-11-24: development continues before Milestone 1. The owner has no pilot team now.
   Order: the code tasks of WP-06 (2 to 7), the code tasks of WP-07 (1 to 3, 5 to 7), then the field phase.
   The field phase contains Milestone 1, WP-06 tasks 1 and 8 with the WP-06 completion criterion, and WP-07 task 4.
   Effects: field feedback (false failures, usability) arrives after the code. Rework of the recorder toolbar (WP-06 tasks 6 and 7) is possible.
   WP-06 and WP-07 are "code complete" until the field phase passes their completion criteria.
9. DECIDED 2026-11-24: the matrix has JRE 8 and JRE 21, not JRE 8, 11, 17 and 21. JRE 8 is the JRE of the products.
   JRE 21 covers the changes after Java 8 (module system, reflective access) and runs JavaSE-17 bundles (spike.master).
   Effects: R-02a has two jobs. R-41 shows two columns. If a product ships its own JRE 11 or 17, add that JRE to the matrix.
10. DECIDED 2026-11-29: the tool gets a web UI in six parts, WP-10 to WP-15 (React and TypeScript, served by the `ui` command of the CLI).
    The CLI stays the entry point for pipelines. The agent stays Java in the JVM of the application.
    Effects: Maven needs JDK 17 or later for the build of `smoker-ui`. The builds run on JDK 21 and the applications on Java 8.
    The order against the field phase (decision 8) is open: the owner decides if WP-10 starts before Milestone 1.
    WP-10 does not change the agent. WP-11 changes it in one point: the agent reads the stop file. The agent gets no socket, so decision 3 of `docs/architecture.md` stays true for WP-10 to WP-12.
    WP-13 does not give the agent a socket either: in a session recording the agent reads commands from a file and appends events to a file, in the record folder (key `controlDir`). Decision 3 has this text since WP-13.
11. DECIDED 2026-12-05: the web UI gets a new look, layout and flows in WP-16, before WP-14. WP-14 and WP-15 keep their numbers.
    Direction: Developer Console (panels that stay, divided by seams; colour for state only), with a dark and a light theme and a theme switch (System, Dark, Light).
    The owner chose the direction on the Impeccable decision page after five hands. Functions and the API contract of WP-10 to WP-13 stay.
    Effects: the WP-10 design, section 8 ("Look: Quiet") and rule 8, is replaced by `DESIGN.md` after the build. The build gets two font packages from npm (Onest, Azeret Mono, OFL-1.1) through the Nexus proxy (not tested).
12. DECIDED 2026-12-06: the Windows workflow (`.github/workflows/windows.yml`) has two jobs: `default` (JDK 21, `en`) and `locale-tr-jre8` (tests on JRE 8, `tr_TR`).
    Each JRE of decision 9 and each locale runs once; `tr_TR` on JDK 21 is not built (the job `locale-tr` is removed). Risk: a Turkish defect that shows only with the locale data of JDK 9 and later (CLDR).
    One run for each commit: a pull request runs the builds; a push to `hosted-check/**` runs them without a pull request; a push to `master` runs nothing.
    A change only to `**.md`, `docs/**`, `.impeccable/**` or `.claude/**` runs no build. The jobs cache the Maven repository and the npm packages.
    Since PR 4 (2026-12-17) a change only to `smoker-triage/**` or `.github/workflows/checks.yml` runs no Windows build either: `checks.yml` (Ubuntu) tests `smoker-triage` and the documents.
    Before: three jobs of about 11.5 min, and the same commit ran up to three times (`hosted-check`, the pull request, `master`). The time with the caches is not measured yet.
13. DECIDED 2026-12-06: WP-14 is not a central page that collects results. The team shares one Windows machine; the CI runner is on it; the scenarios of a product live in one session folder on its disk; at most one application operates at a time on the machine.
    Effects: WP-14 becomes "one shared machine for people and pipelines" (R-73 to R-77). The rule "one application at a time" moves from the server to a lock file in the home folder (`machine.lock`), so it holds for the UI and for each command line. A job that finds the machine busy waits, up to a limit, or ends with exit code 3.
    Access to the UI from another PC is open and has no work package.
14. DECIDED 2026-12-08: WP-15 gives the tool a running application, for a run and for a recording, because the
    start of the application takes long. Two ways lead to it: the tool starts it, or the tool connects to one that
    the user started (`agentmain`). A running application holds the machine. A job in it starts with the reset step
    and has no retry in a new JVM. `Restart` ends a running application of each kind and starts it again. The functions
    need a JDK (17 or later) as the Java of the tool; the applications under test are on JRE 8.
