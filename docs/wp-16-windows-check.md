# WP-16 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks WP-16 (the new look and layout of the web UI) on the pilot application `p2.product`.
You open the workplace, start a run, approve and edit a step, record a scenario, and change the theme.
Then you write the test report `docs/wp-16-windows-report.md`.

This check is the completion criterion of the design (`docs/superpowers/specs/2026-12-05-wp-16-web-ui-redesign-design.md`, section 17).
Do it after the three jobs of the Windows workflow pass on the pull request of WP-16.
Status of this procedure: done on 2026-12-06 (`docs/wp-16-windows-report.md`); Y-1 to Y-15 passed. The corrections of that check are in steps 1, 5, 7, 9 and 10.

## What the check proves

| Check | What | Where |
|---|---|---|
| Y-1 | The build passes on Windows with Maven on JDK 17 or later. | step 2 |
| Y-2 | `ui` starts. The page shows the top bar and the workplace, in Chrome. | step 4 |
| Y-3 | One click from the workplace shows the difference of a failed step (criterion 1). | step 6 |
| Y-4 | `Run` in the top bar starts a run. The workbench shows the run live (criterion 2). | step 7 |
| Y-5 | At the end of the run, the first failed step shows (criterion 2). | step 7 |
| Y-6 | You approve a step in the run workbench and take the approve back there (criterion 3). | step 8 |
| Y-7 | You edit a step and save it, and you do not leave the scenario workbench (criterion 3). | step 9 |
| Y-8 | You record a scenario and save it. The record page shows one state line and one message line (criterion 4). | step 10 |
| Y-9 | The theme switch changes the theme at once (criterion 5). | step 11 |
| Y-10 | A reload keeps the theme (criterion 5). | step 11 |
| Y-11 | A restart of `ui` on another port keeps the theme (criterion 5). | step 12 |
| Y-12 | `System` follows the Windows setting (criterion 5). | step 13 |
| Y-13 | At a narrow window, the page has no horizontal scroll and the menu button works. At about 1024 px, a run shows its verdict and `Run details`. | step 14 |
| Y-14 | You say whether the look is generic (criterion 6). | step 15 |
| Y-15 | At the end, no application JVM and no `record --session` process stays. | step 16 |

## Windows and variables

You use two PowerShell windows (Windows PowerShell 5.1). A variable of one window does not exist in another window.

| Window | Use | Steps |
|---|---|---|
| A | build, then `ui` (the command keeps the window busy until Ctrl+C) | 1 to 4, 12, 16 |
| B | commands while `ui` runs: look at files and processes | 5 to 16 |

Use Chrome on the second monitor. The application runs full screen and always on top on the first monitor.

## Rules

- Do the steps in the given order.
- Use your desktop session. Do not run the steps as a service.
- The check uses your session `$Repo\local\p2-product` and your session list `$Repo\local\home`. Step 3 makes a copy of the session first. The section "Clean up" puts it back.
- Do not change files in `D:\dev\p.osgi.ds`. Do not change files in `C:\smoke` other than `C:\smoke\wp16`.
- Maven runs on JDK 17 or later. The application runs on the JRE 8 of the product.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `$Session` and `C:\smoke\wp16`.
- Put each `-D` argument of a command in quotes (PowerShell 5.1).
- Edit a file of the session with a text editor, not with `Set-Content`: `Set-Content` can change the encoding of the file.

## Procedure

1. In window A, set the variables, go to your clone, and get `master` (WP-16 is merged, PR #49). Change `$Repo` to the folder of your clone.
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   $HomeUi = "$Repo\local\home"
   Set-Location $Repo
   git fetch origin
   git checkout master
   git pull
   git log --oneline -3
   ```
2. In window A, build the jars and copy them to `C:\tools`:
   ```powershell
   mvn -B package -DskipTests
   New-Item -ItemType Directory -Force C:\tools | Out-Null
   Copy-Item $Repo\smoker-agent\target\smoker-agent.jar, $Repo\smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS` (Y-1). Write the JDK version of Maven in the report.
   The agent jar and the CLI jar must come from the same build.
3. In window A, make a copy of the session and of the settings file:
   ```powershell
   Remove-Item -Recurse -Force C:\smoke\wp16 -ErrorAction SilentlyContinue
   New-Item -ItemType Directory -Force C:\smoke\wp16 | Out-Null
   Copy-Item -Recurse $Session C:\smoke\wp16\backup
   if (Test-Path $HomeUi\settings.json) { Copy-Item $HomeUi\settings.json C:\smoke\wp16\settings.json.backup }
   Get-ChildItem -Force $Session, $Session\scenarios
   ```
   Write the names of the scenarios. Write whether `$HomeUi\settings.json` exists.
4. In window A, start the UI with the agent jar. The window stays busy until you press Ctrl+C:
   ```powershell
   java -jar C:\tools\smoker-cli.jar ui --home $HomeUi --session $Session --agent C:\tools\smoker-agent.jar
   ```
   Expected (Y-2): the first line is `ui: http://127.0.0.1:8765/?token=<token>`. Chrome opens.
   If Chrome does not open, copy the complete address, with the token, into Chrome on the second monitor.
   If the port 8765 is in use, add `--port 0` and use the address that the command prints.
   Expected on the page: the top bar with `s.smoker`, the session name, a theme switch and the button `Run`. Below it, the workplace with three panels.
   Write the colour theme that you see (dark or light) and the Windows setting of the colour mode.
5. In window B, set the variables, and prepare a failed run:
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   ```
   1. In the browser, click `Run` in the top bar. Wait for the end of the run. Write the statuses.
   2. If a scenario has the status `No golden`, open it, and approve its steps (step 8 shows how). Click `Run` again. Expected: `Passed`.
   3. If a scenario already has the status `Failed`, use it, and go to step 6. Else choose one scenario that passes. Open its golden file, `$Session\scenarios\<name>.golden.json`, in a text editor.
      Change the text of one component in one step. Save the file. Write the scenario, the step and the change.
   4. Click `Run` again. Wait for the end. Expected: the scenario you changed has the status `Failed`.
6. Show the difference of a failed step (Y-3):
   1. Click `Workplace` in the top bar.
   2. Expected: the panel `Needs action` has a row for the failed scenario, for example `s003 · 1 difference`.
   3. Click that row. Count the clicks. Expected: one click opens the run workbench. Panel 3 shows the difference of the failed step: the line of the golden and the line of the run.
   4. Write the number of clicks and what panel 3 shows.
7. Start a run and watch it (Y-4, Y-5):
   1. Click `Run` in the top bar. Expected: at once the top bar shows `Running…` with a count, and `Stop run`.
   2. Click the link of the run in the top bar. Expected: the live workbench shows the scenarios and their states. A step line moves when a step ends.
   3. Wait for the end. Expected: the workbench shows the finished run. The first failed step is selected, and panel 3 shows its difference.
   4. Click `Next failure`, or press `J`. Expected: the next failed step. After the last failed step of the run the button is disabled; it does not go back to the first one (`K` goes back). Write the result.
8. Approve and take back (Y-6):
   1. In window B, get the hash of the golden file before the approve:
      ```powershell
      Get-FileHash $Session\scenarios\<name>.golden.json
      ```
      Write the hash as hash 1.
   2. In panel 2, select a step that failed. Click `Approve this step`. Expected: a question. Click the button that confirms it.
   3. Expected: the text `Approved.` and the undo line `Last change in the UI: …` with `Undo`.
   4. Click `Undo`, then confirm. Expected: the approve goes. `Approve this step` shows again in panel 3, and `Approve 1 step` in panel 2. The text `Approved.` does not show. The golden file has its old bytes.
   5. In window B, get the hash again. Expected: it equals hash 1.
9. Edit a step and save it (Y-7):
   1. Click `Scenarios` in the top bar. Click the scenario of step 5.3.
   2. Click `Edit`. Expected: the same three panels, with the tabs. The address ends with `/edit`. The buttons `Move up`, `Move down` and `Delete` show when a step is selected.
   3. Select a `SET_TEXT` step. Change the field `Value`, not the step name (the name reads like the action), and click `Apply`. Expected: the draft shows the change, and `Save` has the primary style.
   4. Click `Save`. Expected: a question that names the golden of the step that goes. Confirm.
   5. Expected: the text `Saved. Run the session and approve the changed steps.` The save ends the edit mode: the address loses `/edit`, and you stay in the scenario workbench. No other page opens.
   6. Write the address of the page before and after the save.
10. Record a scenario (Y-8):
    1. Click `Scenarios`, then `Record a scenario`. Type `wp16-check`. Click `Start recording`.
    2. Expected: the record page. First `The application starts…`, then one state line below the top bar (for example `Recording wp16-check │ ○ Paused`). A message line shows only when there is a message.
    3. Click `Record`. In the application, do two real clicks and type one text. Expected: steps in the list. Each step gets its golden.
    4. Look at the page. Write how many state lines and message lines you see. Expected: one state line, and not more than one message line. The text beside `Save` is the second text of the button, not a message.
    5. Click `Save`. Expected: `Saved` beside `Save`, the text `Saved.` in the message line, and the scenario file `$Session\scenarios\wp16-check.json`.
    6. Click `End recording`. If a question shows, confirm it. Expected: `The recording ended.` The application closes.
11. Change the theme (Y-9, Y-10):
    1. In the top bar, click `Dark`, then `Light`, then `System`. Expected: the page changes at once, without a reload. Write what you see.
    2. Click `Light`. In window B, look at the settings file:
       ```powershell
       Get-Content $HomeUi\settings.json
       ```
       Expected: the key `theme` has the value `light`.
    3. Press F5 in the browser. Expected (Y-10): the page opens in the light theme at once, without a flash of the dark theme. Write what you see.
12. Restart `ui` on another port (Y-11):
    1. In window A, press Ctrl+C.
    2. In window A, start `ui` again with `--port 0`:
       ```powershell
       java -jar C:\tools\smoker-cli.jar ui --home $HomeUi --session $Session --agent C:\tools\smoker-agent.jar --port 0
       ```
    3. Open the address that the command prints. Expected: the port is not 8765, and the page opens in the light theme.
    4. Write the port and the theme.
13. Check `System` (Y-12):
    1. In the top bar, click `System`.
    2. Change the colour mode of Windows (Settings, Personalization, Colors, `Choose your mode`) to the other value. Keep the page open.
    3. Expected: the page changes to the same mode, without a reload. Write the result.
    4. Put the Windows mode back.
14. Check a narrow window (Y-13):
    1. Make the Chrome window about 480 px wide (or use the device mode of the developer tools).
    2. Expected: no horizontal scroll bar. The navigation is the button `Menu`. A click opens `Workplace`, `Scenarios`, `Runs`, `Names` and `Settings`.
    3. Press Escape. Expected: the menu closes and the button has the focus. Write the result.
    4. Make the window about 1024 px wide (half of a 1920 px screen is 960 px). Open a finished run.
    5. Expected: three regions: the run panel at the top, the steps and the detail below it (N-6). The run panel shows the verdict, the scenarios and `Run details`. Open `Run details`. Write the result.
    6. Make the window wide again.
15. Judge the look (Y-14):
    1. Look at the workplace, a run, a scenario and the record page in both themes.
    2. Write one answer: is the look generic? Give a reason in one or two sentences. This answer is your decision. Nobody else gives it.
16. Clean up and check (Y-15):
    1. In window A, press Ctrl+C.
    2. In window B, check that no application JVM and no `record --session` process stays:
       ```powershell
       Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*smoker-agent.jar=config=*' -or $_.CommandLine -like '*record --session*' } | Select-Object ProcessId, CommandLine
       ```
       Expected: no line. Write each line that shows.
17. Write `docs/wp-16-windows-report.md`. Use the structure of `docs/wp-13-windows-report.md`. It has these parts:
    - Date, and the commit (`git rev-parse --short HEAD`).
    - The environment: Windows version, PowerShell, Maven, the JDK of the build, the JRE 8 path and version, Chrome and its version, the two monitors, the scale of the display.
    - A table with the checks Y-1 to Y-15. Give the expected result, the actual result, and "Pass" or "Fail".
    - For each failed check: the first lines of the output and the paths `$Session` and `C:\smoke\wp16`.
    - Findings, each with a step number.
    - A list "Not tested". It includes at least: Linux, a browser other than Chrome, a screen reader, a touch screen.
    Write in Simplified Technical English. Use short sentences, the active voice, and one term for one thing.
18. In `docs/history.md`, section "State on 2026-12-05 (WP-16)", write the result and a link to the report.

## Follow-up check of N-1, N-2, N-4 and N-6

Do this check at the next recording on `p2.product`. It needs a build of `master` with commit 36363f3 (N-1, N-2, N-4) and the commit of N-6 (`git log --oneline -5`). Use the windows, the variables and the start of `ui` of steps 1 to 4.
Write the results in `docs/wp-16-windows-report.md`, in a new part "Follow-up check" with the date and the commit.

1. N-1: Click `Scenarios`, then `Record a scenario`. Type `wp16-follow`. Click `Start recording`.
   Expected: the state line below the top bar starts with the visible title `Recording` in the title size and the name `wp16-follow`, then the phase. Write what you see.
2. N-2: Click `Record`. In the application, do one real click and type one text. Click `Save` one time only.
   Expected: `Saved` beside `Save` in the state line, the text `Saved.` in the message line, and the file `$Session\scenarios\wp16-follow.json`. Wait 10 s. Expected: `Saved` stays, and `Not saved` does not come back. Write what you see.
3. Click `End recording`. If a question shows, confirm it. Expected: `The recording ended.` The application closes.
4. N-4: Click the scenario `wp16-follow`, then `Edit`. Select the `SET_TEXT` step.
   Expected: the form shows `Action` and its fields first (with `Value`), then a seam, `Step name` with the hint `Shown in reports. It does not change the action.`, and `Group`. Click `Cancel`. Write what you see.
5. N-6: Make the Chrome window about 1024 px wide. Open the scenario workbench, then a finished run.
   Expected: in both, the `Scenarios` panel (in the run: the verdict, the scenarios and `Run details`) is the first row over the full width, and the steps and the detail are below it. The workplace keeps `Needs action` and `Last run` at the top and `Runs` below them. Write what you see and whether this order is right for your work.
6. Clean up: in window A, press Ctrl+C. Delete `$Session\scenarios\wp16-follow.json`, `wp16-follow.golden.json` and `wp16-follow.lint.json`, and the run folders of this check in `$Session\runs`.

## Clean up

The check changes `$Session` (`runs`, the golden file and the scenario file of step 5 and step 9, the files of `wp16-check`, `record`), `$HomeUi\settings.json`, `$HomeUi\undo`, `C:\smoke\wp16`, `C:\tools`, and the build folders of the clone.
To put the session and the settings back as they were in step 3 (`ui` must not run, and no recording may be in progress):

```powershell
Remove-Item -Recurse -Force $Session
Copy-Item -Recurse C:\smoke\wp16\backup $Session
Remove-Item -Recurse -Force $HomeUi\undo\p2-product -ErrorAction SilentlyContinue
if (Test-Path C:\smoke\wp16\settings.json.backup) { Copy-Item -Force C:\smoke\wp16\settings.json.backup $HomeUi\settings.json } else { Remove-Item -Force $HomeUi\settings.json -ErrorAction SilentlyContinue }
Remove-Item -Recurse -Force C:\smoke\wp16
```

The undo folder of the session has the id of the session in the list. If the session menu shows another id than `p2-product`, use that id.
