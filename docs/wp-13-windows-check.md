# WP-13 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks WP-13 on the pilot application `p2.product`.
You start a recording of a new scenario on the record page, record with real clicks, use `Pick` and `Wait for…`, change the steps,
save, restart `ui` during the recording, end the recording, run the new scenario from the UI and take the save back.
Then you write the test report `docs/wp-13-windows-report.md`.

This check is part of the completion criterion of the design (`docs/superpowers/specs/2026-12-03-wp-13-record-from-ui-design.md`, section 13).
Do it after the three jobs of the Windows workflow pass on the pull request of WP-13.
The owner did this procedure on 2026-12-05 (`docs/wp-13-windows-report.md`). The corrections of that check are in steps 9.6, 15.4 and 16.

Note (WP-16, 2026-12-05): this procedure uses the names of the pages before WP-16. WP-16 changed these names:
the `Overview` is now the workplace (`Workplace` in the top bar); the breadcrumb and the tabs are gone, so use the top bar (`Workplace`, `Scenarios`, `Runs`, `Names`, `Settings`);
`Group…` is now the button `Group` with the other step buttons (`Rename`, `Delete`); its field opens in place with `OK` and `Cancel`; `Up` and `Down` are now the icon buttons `Move up` and `Move down`; the preview `Changes of <id>` is now the side panel `Preview · <id>`; `Sessions` is now `All sessions` in the session menu.
The record page keeps the same functions. Procedure for the pages of WP-16: `docs/wp-16-windows-check.md`. Not tested: this note against the built pages in a browser.

## What the check proves

| Check | What | Where |
|---|---|---|
| X-1 | The build passes on Windows with Maven on JDK 17 or later. | step 2 |
| X-2 | The suite of the session has a folder entry in `scenarios`, so a new scenario can go into the session. | step 3 |
| X-3 | `Record a scenario` with a new name opens the record page. The page shows `The application starts…`, then `Paused`. | step 5 |
| X-4 | The application shows no window of the tool (no toolbar). | step 5 |
| X-5 | Real clicks in the application give steps on the page. Each step gets its golden (the mark `snapshot pending…` goes). | step 6 |
| X-6 | A click in the browser while a text field of the application has the focus: you write what the recorder records. | step 7 |
| X-7 | `Pick` shows the text of the component under the mouse on the page. The application shows only the red border. | step 8 |
| X-8 | `Wait for…`: a click on a named component opens the form. A bad regex shows its error at `Matches`. `Add step` adds a `WAIT_FOR` step. | step 9 |
| X-9 | A modal dialog of the application is open: you write what the commands of the page do. | step 10 |
| X-10 | `Rename`, `Group…`, `Up`, `Down`, `Delete` and the preview `Changes of <id>` operate. | step 11 |
| X-11 | `Save` writes the scenario file, its golden file and its lint file into the session. | step 12 |
| X-12 | After a restart of `ui` during the recording, the new address shows the recording, and a command operates. | step 13 |
| X-13 | `End recording` stops the application. The page shows `The recording ended.` No application JVM stays. | step 14 |
| X-14 | The first run of the new scenario from the UI gives no ERROR. | step 15 |
| X-15 | `Undo` on the page of the scenario takes the save back: the scenario file and its golden file go. | step 16 |
| X-16 | At the end, no application JVM and no `record --session` process stays. | step 17 |
| X-17 | Text that you type while the recorder is paused gives no `SET_TEXT` step after `Record` (C-1). | step 7 |
| X-18 | `Wait for…` on the largest text component of the product opens the form. A long present value ends with `…`, and the default of `Matches` ends with `[\s\S]*`. The `WAIT_FOR` step of this default passes in the run (I-1). | steps 9 and 15 |
| X-19 | `record\app-output.log` has no line `control: cannot write` and no line `control: cannot read` (M-1). | steps 14 and 15 |
| X-20 | A second recording (`Record more steps`) after the save starts: the server deletes the files of the first recording in `record\`. | step 15 |

## Windows and variables

You use two PowerShell windows (Windows PowerShell 5.1). A variable of one window does not exist in another window.

| Window | Use | Steps |
|---|---|---|
| A | build, then `ui` (the command keeps the window busy until Ctrl+C) | 1 to 4, 13, 17 |
| B | commands while `ui` runs: look at files and processes | 5 to 17 |

Put the browser on the second monitor. The application runs full screen and always on top on the first monitor.

## Rules

- Do the steps in the given order.
- Use your desktop session. Do not run the steps as a service.
- The check uses your session `$Repo\local\p2-product` and your session list `$Repo\local\home`. Step 3 makes a copy of the session first. The section "Clean up" puts it back.
- Do not change files in `D:\dev\p.osgi.ds`. Do not change files in `C:\smoke` other than `C:\smoke\wp13`.
- Maven runs on JDK 17 or later. The application runs on the JRE 8 of the product.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `$Session\record` and `C:\smoke\wp13`.
- A change that is not saved is lost when the application ends.

## Procedure

1. In window A, set the variables, go to your clone, and get the branch. Change `$Repo` to the folder of your clone.
   Use `master` instead of the branch when WP-13 is merged.
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   $HomeUi = "$Repo\local\home"
   Set-Location $Repo
   git fetch origin
   git checkout wp-13-record-from-ui
   git pull
   git log --oneline -3
   ```
2. In window A, build the jars and copy them to `C:\tools`:
   ```powershell
   mvn -B package -DskipTests
   New-Item -ItemType Directory -Force C:\tools | Out-Null
   Copy-Item $Repo\smoker-agent\target\smoker-agent.jar, $Repo\smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS` (X-1). Write the JDK version of Maven in the report.
   The agent jar and the CLI jar must be from the same build: an older agent refuses the key `controlDir`.
3. In window A, make a copy of the session and look at the suite file (X-2):
   ```powershell
   Remove-Item -Recurse -Force C:\smoke\wp13 -ErrorAction SilentlyContinue
   New-Item -ItemType Directory -Force C:\smoke\wp13 | Out-Null
   Copy-Item -Recurse $Session C:\smoke\wp13\backup
   Get-Content $Session\suite.json
   Get-ChildItem -Force $Session, $Session\scenarios
   ```
   Expected: `scenarios` in `suite.json` has a folder entry, for example `"scenarios": ["scenarios"]`.
   When it names only files, the start of step 5 gives `record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.`
   Then change the entry to the folder `scenarios` in `$Session\suite.json` and write that in the report.
   Write whether `$Session\record` exists. Write the `before` and `after` commands of the suite, if any.
4. In window A, start the UI with the agent jar. The window stays busy until you press Ctrl+C:
   ```powershell
   java -jar C:\tools\smoker-cli.jar ui --home $HomeUi --session $Session --agent C:\tools\smoker-agent.jar
   ```
   Expected: the first line is `ui: http://127.0.0.1:8765/?token=<token>`. The browser opens.
   If the browser does not open, copy the complete address, with the token, into a browser on the second monitor.
   If the port 8765 is in use, add `--port 0` and use the address that the command prints.
5. Start a recording (X-3, X-4):
   1. In window B, set the variables:
      ```powershell
      $Repo = 'D:\dev\s.smoker'
      $Session = "$Repo\local\p2-product"
      ```
   2. In the browser, open `Sessions`, then `p2.product`, then `Scenarios`. Click `Record a scenario`.
      Expected: a field `Name` with the name rule as its hint, `Start recording` and `Cancel`.
   3. Type `wp13 check` (with a space) and click `Start recording`. Expected: an error at the field `Name`: `record: the name "wp13 check" is not valid: use 1 to 64 letters, digits, - and _`.
   4. Change the name to `wp13-check` and click `Start recording`.
      Expected: the record page `p2.product › Scenarios › wp13-check › Recording`. First `The application starts…` with `End recording`, then the bar with `Paused`, `Record`, `Pick`, `Wait for…`, `Save` and `End recording`, and no step.
      Write how long the application takes to start.
   5. Look at the application. Expected: no toolbar of the tool and no other window of the tool (X-4).
   6. In window B, look at the record folder:
      ```powershell
      Get-ChildItem -Force $Session\record
      Get-Content $Session\record\agent.cfg
      ```
      Expected: `record.lock`, `.gitignore`, `record.json`, `agent.cfg`, `events.jsonl`, `app-output.log`, `cli-output.log`, and `before-1.log` for each `before` command.
      `agent.cfg` has `mode=record`, `controlDir=...` and `stopFile=...`.
6. Record with real clicks (X-5):
   1. Click `Record` on the page. Expected: the state `Recording` and the toggle `Pause`.
   2. In the application, do the clicks of the scenario `walk`: click `Settings`, then `Cancel` in the dialog `Settings`.
      Expected: after each click, a step shows on the page within about 1 s. A new step shows `snapshot pending…` for a short time, then no mark.
   3. Write the steps that show (id, name, action) and the time that a step takes to show.
7. A text field and a click in the browser (X-6):
   1. In the application, click in a text field of the main window (for example the input field of the chat) and type `wp13`. Do not press Enter. Do not leave the field.
   2. Click `Pause` on the page.
      Expected from the design: the click in the browser takes the focus from the application, so a `SET_TEXT` step with `wp13` shows at once.
      Write what shows, and whether an open popup of the application closed.
   3. Click `Record` on the page. Click in the same text field, type `more`, then click another part of the main window.
      Expected from the design: a second `SET_TEXT` step. Write what shows.
   4. Write in the report whether the application checks the field when it loses the focus (a message, a color, a changed text).
   5. Click `Pause` on the page. In the application, click in the same text field and type `paused`. Do not press Enter.
   6. Click `Record` on the page, then `Pause` (X-17). Expected: no `SET_TEXT` step with `paused`. Write the steps that show.
8. Pick (X-7):
   1. Click `Pick` on the page. Expected: the line `Move the mouse over a component of the application.`
   2. Move the mouse over three components of the application.
      Expected: the application shows a red border around the component under the mouse, and no text. The page shows the locator and the class name, and `unnamed` or `automatic name - needs a real name` for a component without a real name.
      Write the texts of the page and how late the text follows the mouse (about).
   3. Click `Pick` again. Expected: the red border goes.
9. `Wait for…` (X-8):
   1. Click `Wait for…` on the page. Expected: the line `Click a named component of the application. ESC in the application cancels.`
   2. In the application, click a component without a name. Expected: the status line of the page tells that the component has no name, and the select mode stays. Write the text.
   3. Click a named component that shows a text (a label or a text field). Expected: the form `Wait for <component>` on the page with `Attribute`, `Present value`, `Matches` and `Time limit (ms)`.
      `Matches` has a regular expression of the present value. Write the component and the present value.
   4. Change `Matches` to `(` and click `Add step`. Expected: an error at the field `Matches`, and the field has the focus.
   5. Click `Cancel`, then click `Wait for…` again, click the same component, keep the default of `Matches` and click `Add step`.
      Expected: a new `WAIT_FOR` step. The step before it has the mark `no snapshot: WAIT_FOR follows`. The state goes back to what it was before step 9.1.
   6. Fill the largest text component of the product with more than 2000 characters, with recorded steps (the recorder records), so that the run makes the same text again. Or use a component that shows the same long text after each start.
      Send or enter the text one time only, and only while the page shows `Recording`: a second send gives the golden a text that the run does not make.
      If the component already shows text that the run cannot make (for example a message that you sent while the recorder was paused), do steps 9.6 and 9.7 in the second recording of step 15.4: it starts a new application.
      Click `Wait for…` and click this component (X-18).
      Expected: the form opens. `Present value` shows the first 2000 characters and `…`. `Matches` is the literal regex of these characters, then `[\s\S]*` (any further text).
      Write the component, about how long its text is, and what the form shows.
   7. Keep the default of `Matches` and click `Add step`. Expected: a new `WAIT_FOR` step. In step 15 this step must pass (X-18). When the text of the run differs from the text of the recording, write it in the report.
10. A modal dialog of the application (X-9):
    1. Click `Pause` on the page. In the application, click `Settings`. The modal dialog `Settings` opens. Do not close it.
    2. On the page, select a step and click `Rename`. Type `renamed during dialog` and click `OK`.
       Expected from the design: the new name shows. The page does not show `The application did not answer.`
    3. Click `Pick`, move the mouse over the dialog, then click `Pick` again. Write what the application and the page show.
    4. Click `Wait for…` and click a named component of the dialog. Write what shows. Click `Cancel` in the form, or press ESC in the application.
    5. Click `Cancel` in the dialog `Settings`. Write each other effect that you saw (for example a message of the application, a step that you did not expect).
11. Change the steps (X-10):
    1. Select the second step. Click `Group…`, type `Settings`, click `OK`. Expected: a group header `Settings` above the step.
    2. Click `Up` and `Down`. Expected: the step moves. `Up` is not available for the first step, `Down` not for the last.
    3. Select the step of `Cancel` and look at `Changes of <id>`. Expected: the golden changes of the step, for example the dialog `Settings` that goes. Write the first lines.
    4. Select the last `SET_TEXT` step of step 7.3 and click `Delete`. Expected: the step goes.
    5. Write the final list of the steps (id, name, group, action, mark).
12. Save (X-11):
    1. Click `Save`. Expected: `Saving…`, then `Saved. <n> steps, <n> goldens.`, and the mark `Not saved` goes. Write the text.
    2. In window B:
       ```powershell
       Get-ChildItem $Session\scenarios\wp13-check*
       Get-Content $Session\scenarios\wp13-check.json
       ```
       Expected: `wp13-check.json`, `wp13-check.golden.json` and `wp13-check.lint.json`. The scenario file has the steps of step 11.5.
13. Restart `ui` during the recording (X-12):
    1. On the page, rename one step to `after restart`. Expected: the mark `Not saved`.
    2. In window A, press Ctrl+C. Expected: `ui` ends. The application stays open (on Windows, Ctrl+C ends only `ui`, F-31). Write what happens to the application.
       If the application ended, write it in the report, and go to step 15.
    3. In window A, start `ui` again with the command of step 4. Expected: a new first line with a new token. Open the new address.
    4. Open `p2.product`. Expected: the line `A recording is in progress: p2.product › wp13-check` with `Open recording`, on the Overview, on `Scenarios` and on the page of a scenario. `Run` is not available.
    5. Click `Open recording`. Expected: the record page with the steps and the name `after restart`, and `Not saved`.
    6. Rename the step back to its old name. Expected: the new name shows (a command operates after the restart).
    7. Write the old address and the new address (without the token).
14. End the recording (X-13):
    1. Click `End recording`. Expected: `Changes are not saved.` with `Save and end`, `End without save` and `Cancel` (step 13 changed a name after the save).
    2. Click `End without save`. Expected: `Stopping…`, then `The recording ended.`, `The changes after the last save are lost.` and the link `Open scenario`.
       The application closes. Write how long the stop takes. Write whether `The application was stopped with force.` shows.
    3. In window B:
       ```powershell
       Get-Content $Session\record\record-result.json
       Get-ChildItem $Session\record
       ```
       Expected: `"stopRequested": true` and `"forced": false`. `after-1.log` for each `after` command.
    4. In window B, search the record log (X-19):
       ```powershell
       Select-String -Path $Session\record\app-output.log -Pattern 'control: cannot write','control: cannot read'
       ```
       Expected: no line. Write each line that shows.
15. The first run of the new scenario (X-14):
    1. Click `Overview`, then `Run`. Wait for the result.
    2. Expected: the status of `wp13-check` is not `Error`. The `WAIT_FOR` step of step 9.7 passes (X-18). Write the status of each step. `No golden` is possible for the steps of step 7.2 and for a step before a `WAIT_FOR` step.
    3. When the status is `Error`, open the scenario of the run, write the error and the first lines of `app-output.log`, and keep `$Session\runs`.
    4. A second recording (X-20). Click `Scenarios`, then `wp13-check`, then `Record more steps`. The page asks a question; click `Start recording`.
       Expected: the record page with the steps of the save and the bar with `Record` and the small label `Paused` beside it. No error 500.
    5. In window B:
       ```powershell
       Get-Content $Session\record\record.json
       Get-ChildItem $Session\record
       ```
       Expected: a new `id` in `record.json`, and no `record-result.json` and no `saved.json` of the first recording.
    6. Click `End recording`. Do not save. Expected: `The recording ended.` The application closes.
    7. Do step 14.4 again (X-19).
16. Take the save back (X-15):
    1. Click `Scenarios`, then `wp13-check`. Expected: the line `Last change in the UI: recorded the scenario · today <time>` with `Undo`.
    2. Click `Undo`, then `Take back`. Expected: the page `Scenarios` with `The change was taken back.`, and no scenario `wp13-check`.
    3. In window B:
       ```powershell
       Get-ChildItem $Session\scenarios\wp13-check*
       ```
       Expected: only `wp13-check.lint.json` stays (the undo does not take the lint file back; the design says so).
       When you saved the scenario two times (for example in step 12 and in the second recording of step 15.4), the undo takes back only the last save:
       the scenario file and the golden file get the bytes of the save before it, and `Scenarios` still lists `wp13-check`.
17. Clean up and check (X-16):
    1. In window A, press Ctrl+C.
    2. In window B, check that no application JVM and no `record --session` process stays:
       ```powershell
       Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*smoker-agent.jar=config=*' -or $_.CommandLine -like '*record --session*' } | Select-Object ProcessId, CommandLine
       ```
       Expected: no line. Write each line that shows.
18. Write `docs/wp-13-windows-report.md`. Use the structure of `docs/wp-12-windows-report.md`. It has these parts:
    - Date, and the commit (`git rev-parse --short HEAD`).
    - The environment: Windows version, PowerShell, Maven, the JDK of the build, the JRE 8 path and version, the browser and its version, the two monitors.
    - A table with the checks X-1 to X-20. Give the expected result, the actual result, and "Pass" or "Fail". For X-6 and X-9, write what happened.
    - For each failed check: the first lines of the output, and the paths `$Session\record` and `C:\smoke\wp13`.
    - "Not tested": Linux, a browser other than yours, a remote desktop (if you did not use one), one monitor, and a product with the hardware simulator.
    Write in Simplified Technical English. Use short sentences, the active voice, and one term for one thing.
19. In `docs/history.md`, section "State on 2026-12-03 (WP-13)", write the result and a link to the report.

## Clean up

The check changes `$Session` (`record`, `runs`, the lint file of `wp13-check`, maybe `suite.json`), `$Repo\local\home\undo`, `C:\smoke\wp13`, `C:\tools`, and the build folders of the clone.
To put the session back as it was in step 3 (`ui` must not run, and no recording may be in progress):

```powershell
Remove-Item -Recurse -Force $Session
Copy-Item -Recurse C:\smoke\wp13\backup $Session
Remove-Item -Recurse -Force $Repo\local\home\undo\p2-product
Remove-Item -Recurse -Force C:\smoke\wp13
```

The undo folder of the session has the id of the session in the list. If the address of the Overview shows another id than `p2-product`, use that id.
