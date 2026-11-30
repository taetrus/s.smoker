# WP-10 Windows test

Date: 2026-11-30. Commit: `61160c5` (`master`, PR #29). Procedure: `docs/wp-10-windows-check.md`.

U-1 to U-5, U-8 and U-9 passed. U-6 passed with one finding: the screenshot showed another window. U-7 passed with one difference.
U-10 was not tested. Claude Code did the steps from a Mac through Rex, in the desktop session of the owner. The owner made a third run and looked at the pages. The owner said that the pages look right.

## Environment

- OS: Windows 11 Pro 10.0.26300. Shell: PowerShell 5.1.26100.10068. Session 1 (console).
- Build: Maven 3.9.6, JDK 25.0.1 (Eclipse Adoptium). The CLI ran on the same JDK.
- JRE 8: `C:\Program Files\Java\jdk1.8.0_341\bin\java.exe`.
- Browser: Chrome 158.0.8127.88. Application: `p2.product` of `p.osgi.ds`. No hardware simulator.

## Results

| Check | Expected result | Actual result | Result |
|---|---|---|---|
| U-1 | Build passes, the jar has the UI | `BUILD SUCCESS` with `-DskipTests`. The server gave the UI. | Pass |
| U-2 | `ui` prints the address, the browser opens | `ui: http://127.0.0.1:8765/`. Chrome opened with the title `Sessions - s.smoker`. | Pass |
| U-3 | `Create` makes the session folder | `session.json`, `suite.json`, `scenarios`, `.gitignore` with `runs/`. Id `p2-product`. Hint, no alert. Card: `No scenario yet`. | Pass |
| U-4 | `record` saves the scenario | `walk.json` (2 steps), `walk.golden.json`, `walk.lint.json`. The password field has the text `""`. | Pass |
| U-5 | Two runs give two folders | `20261130-170707` and `20261130-170715`. `walk` PASS and PASS. Exit codes 0 and 0. | Pass |
| U-6 | Each page shows the data of the runs | See "Pages". The screenshot showed another window. | Pass with a finding |
| U-7 | The states of the design | See "States". | Pass with a difference |
| U-8 | `lint --session` and the page `Names` agree | Both: 14 without a name, 14 with a proposal. The 14 proposed names are the same. Exit code 0. | Pass |
| U-9 | Ctrl+C ends `ui`; the second `ui` gives exit code 2 | The prompt was back within 3 s, three times. `ui: port 8765 is in use; give --port`, exit code 2. | Pass |
| U-10 | Runs in a OneDrive folder show | OneDrive did not run and had no signed-in account. | Not tested |

## Pages (step 8)

No browser console error occurred during these page checks.

| Page | What showed |
|---|---|
| Home | Card `p2.product`, `Passed`, `1 scenario`, `today 20:07`. Correct. |
| Overview | Last run, `1 scenario. Each has a golden.`, `14 without a name`. `Copy command` copied absolute paths in double quotes. Correct. |
| Scenarios, `walk` | Row `walk`, `2 steps`. Steps `s001` (Settings) and `s002` (Cancel), fold `Settings and file`. Correct. |
| Scenario step | Tabs `Golden changes` and `History`. `History` has two runs. Correct. |
| Names | 14 rows. `Download names.patch` gave the file `names.patch`. Correct. |
| Runs | Two rows. Both show `today 20:07 · 1 passed`: the minute does not tell them apart. |
| Run, `walk`, `s001` | Tabs `Differences · 0`, `Log hits · 0`, `Screenshot`. See the finding. |
| Settings | Name, application command, work folder and `Keep runs` 20. Correct. |
| 480 px, dark mode | Runs and Overview: dark colors, no horizontal scroll. Correct. |
| Keyboard | Tab reached each link of Runs with a 2 px outline. Arrow Left, Arrow Right, Home and End moved in the tabs. Correct. |

## Finding F-27: the screenshot shows what covers the application

The `Screenshot` tab of `s001` (900x600) showed a part of a terminal window, not the application.
The owner looked at the pictures of both runs: each one shows a part of the Rex window.
The owner made a third run (`20261130-173214`, PASS, 3 s) from a smaller Rex window. The three pictures show the chat window and the `Settings` dialog.
The Rex window covers their lower right part. The text of the API key field was empty. So the capture operates, and only the windows in front are the problem.
A run with no window in front was not tested.
`Screenshots.capture` (`smoker-agent`) copies the screen area of the application windows with `Robot.createScreenCapture`.
A window in front of the application is in the picture. The agent did not change in WP-10.
A picture can contain private text of another window. The README did not say this.

### Check of the correction

Date: 2026-11-30. Agent jar built from branch `f-27-screenshot`, commit `fae7e19`. JRE 8. `cli` jar of commit `61160c5`.
A blue full-screen window of another process was on top during the run (`20261130-180339`). Result: PASS, exit code 0.
The three pictures (900x600) show the chat window and the complete `Settings` dialog. A sample of each 4th pixel found no blue pixel.
The title bars show the text only. The chat window hides the clock window.

## States (step 9)

| State | What showed |
|---|---|
| Add a folder that does not exist | Alert `session: no session.json and no suite.json in C:\smoke\wp10\gone`. |
| Folder renamed | Card `p2-product`, `Folder not found: C:\smoke\wp10\session`, `Remove from the list`. The procedure expects `p2.product`. |
| `"oops": 1` in `session.json` | Overview: alert `session: unknown field 'oops'`. Card: the same text and `No run`, title `p2-product`. The warn tint was not compared. |
| Server stopped | Page `Problem`: `The server did not answer. Check that the ui command still runs.` |
| Server started again | Home showed the card with `Passed`. |

## Deviations from the procedure

- The page checks used a second, headless Chrome with a temporary profile, controlled over its debug port.
  480 px and dark mode were emulated. The dark mode of Windows did not change.
- A script made the four clicks of the record session with the mouse. It held the two windows on top.
- The folder rename and the damage of `session.json` were PowerShell commands, not an editor.

## Not tested

U-10, Linux, other browsers than Chrome, a remote desktop, a build behind Nexus, a locked `sessions.json`, and a visible browser in dark mode.
`mvn -B verify` did not run on this PC. The junction tests passed in the Windows CI of PR #29.

Files: `C:\smoke\wp10` (session, `build.log`, `names.patch`).
