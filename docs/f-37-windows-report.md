# F-37 Windows test report

Check of F-37 (several selected items of a list, a table or a tree, with the mouse and with keys) on the Windows PC.
Procedure: `docs/f-37-windows-check.md`. Date: 2026-12-09, 22:39 to 23:07 (local time).

## How the check ran

- Claude Code ran the check from the Mac. The owner was not at the PC during the click round.
- Rex (Session 0) did the file work, the requests to the API of `ui` (the requests that the buttons send, with the token and the own `Origin`), and the clean-up.
- A scheduled task `f37-exec` (logon type interactive, user `Karat`) ran the commands that need the desktop of the owner (Session 1): the build, the start of `ui`, real mouse and key input (`SetCursorPos`, `mouse_event`, `keybd_event`, `SendKeys`) and the desktop screenshots. Claude Code made the task with the approval of the owner, and deleted it at the end.
- Claude Code chose each click from the last screenshot (1920 x 1080).
- No browser was used. The pages were not seen.

## Environment

- Commit: a260ec3 (branch `f-37-part-2-table-tree-keys`, the head of PR #67). It holds part 1 (#66) and part 2. PR #67 was merged as 34ebeb7 during the check, with the same code.
- PC: `CarlosCarmen`, Windows, one monitor 1920 x 1080.
- Tool and build: JDK 25.0.1 (`E:\Program Files\Eclipse Adoptium\jdk-25.0.1.8-hotspot`), Maven 3.9.6.
- Application: `smoker-demo` with `-Ddemo.recorderPanel=true` on JRE 8 (`C:\Program Files\Java\jre1.8.0_341`). It has a tree (`demo.tree`) and two tables (`demo.table`, `demo.items`), and no `JList`.
- Why the demo: `p2.product` has no list, table or tree in its windows. Its goldens hold only `JButton`, `JLabel`, `JTextField`, `JTextArea`, `JComboBox`, `JTextPane` and `JPasswordField`. The owner chose the demo (2026-12-09).
- Session: `C:\smoke\f37\session`, home `C:\smoke\f37\home`.

## Results

| Check | Result | Seen |
|---|---|---|
| L-1 | PASS | `mvn -B package` in Session 1: `BUILD SUCCESS` in 8 min. `smoker-core` 206, `smoker-agent` 615 (0 skipped), `smoker-ui` 885, `smoker-cli` 1259 (31 skipped). See the finding about Session 0 below. |
| L-2 to L-5 | not done | The demo has no `JList`. The list rules have the unit tests and the Windows CI only (runs 48368427314 and 48380539863, both jobs pass). |
| L-6 | PASS (on a table) | In the saved scenario, step s009 changed from four rows to `["0", "1", "2"]`. The run gave `FAIL` with `CHANGED [#demo.frame]/#demo.table .selectedIndices: expected=[0, 1, 2, 3] actual=[0, 1, 2]`. Step s010 shows the same difference, because the table keeps its selection. After the original file was copied back (same bytes), the next run gave `PASS`. |
| L-7 | partly | `GET .../scenarios/table-tree-keys/edit` gives `values` for s009 and `paths` for s010. The fields `Items` and `Paths` in a browser and a `Save` with no change were not done. |
| L-8 | PASS | A real drag from row `Ada` to row `Cem` of `demo.table` gave one step `SELECT #demo.table = ["0", "1", "2"]`. A Ctrl-click on `Dan` changed the same step to `["0", "1", "2", "3"]`. The screenshot shows the four rows selected and the focus border on `Dan`. |
| L-9 | PASS | A click on `src`, then a Ctrl-click on `docs`, gave one step `SELECT #demo.tree [Root/src, Root/docs]`. |
| L-10 | PASS (on a table and a tree) | A click on `Ada` gave `SELECT "0"`. Down two times gave one more step, `"2"`. Ctrl+A changed that step to `["0", "1", "2", "3"]`. A new click on `Ada` gave `"0"`, Down gave `"1"`, and Shift+Down changed that step to `["1", "2"]`. A click on `Root` of the tree and Down gave `[Root]`, then `[Root/src]`. No key gave a `KEY` step. |
| L-11 | PASS | The save wrote 16 steps, 16 snapshots and 3 lint entries. The first run (`20261209-200307`) gave `PASS` at once, because the recording wrote the goldens; no approve was necessary. The third run (`20261209-200428`) gave `PASS` too. |

The saved file has `values` for the table steps, `paths` for the tree step of two nodes, and `path` for one node. All 16 steps had the golden mark `ok` before the save.

## Findings

1. **The build in Session 0 fails (from before F-37).** In Session 0 (Rex, no display) JDK 25 is headless. 396 tests of `smoker-agent` skip with `needs a display`.
   - `StayRecordTest.setUp` skips with `assumeFalse`, and then `tearDown` throws a `NullPointerException` at line 123. Each skip becomes an error (12 errors). This is a test defect from WP-15. Corrected on 2026-12-10: `tearDown` returns when `setUp` skipped. On macOS with a headless JVM the class gave 12 errors before the change and 6 skipped after it. Not tested again in Session 0 on the PC.
   - `ControlEventsTest.eventsComeInTheOrderOfSend` failed one time in that build: 9 of 50 events in 10 s. The cause is not known. It passed in the Session 1 build.
   - The build in Session 1 passes (L-1).
2. **The procedure needs an application with a list, table or tree.** `p2.product` has none. The demo table needs rows first: type a name and click `Greet` four times.
3. **Scripted input only (no defect of the tool).** Each run of the task opened a terminal window, which took the keyboard focus. Keys sent to the demo without a click first went to that window. An arrow key sent without the extended-key flag acts as a keypad key: with NumLock on, Windows sends a false Shift release before it, so Shift+Down arrived as Down. With the flag, Shift+Down passed. A real keyboard sends arrow keys as extended keys.
4. A first recording was ended without a save after a fault of the input script (`Move` is a built-in PowerShell alias, so the mouse did not move, and the typed text went into the name field). The tool behaved as designed: Ctrl+A in a text field gave `KEY` steps.

## Not tested

- A `JList` with real input (L-2 to L-5) and the application where the owner found the defect.
- The pages in a browser (the record page, the editor fields `Items` and `Paths`).
- A drag on a table that scrolls, a tree with a node that loads late, a second monitor.

## Clean-up

- `ui` (java 9884 and its shell 20576, both started by the check) is stopped. The demo ended with each run and with the end of each recording.
- The task `f37-exec` is deleted. One empty terminal window of the task runs stays on the desktop.
- The clone `D:\Dev\s.smoker` is on `master` again (34ebeb7).
- The files of the check stay in `C:\smoke\f37` (session, runs, logs, screenshots).
- The PC was put to sleep at 23:07 on request of the owner.
