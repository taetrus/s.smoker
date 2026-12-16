# WP-12 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks WP-12 on the pilot application `p2.product`.
You change a step of `walk` in the editor, add a step with a component from the list, run the session, approve in the UI,
see PASS in the next run, write the baseline and take changes back. Then you write the test report `docs/wp-12-windows-report.md`.

This check is part of the completion criterion of the design (`docs/superpowers/specs/2026-12-02-wp-12-approve-editor-names-design.md`, section 12).
Do it after the three jobs of the Windows workflow pass on the pull request of WP-12.
Claude Code ran this procedure on 2026-12-02 through the API, without a browser: `docs/wp-12-windows-report.md`. The browser steps are not tested on Windows.

## What the check proves

| Check | What | Where |
|---|---|---|
| W-1 | The build passes on Windows with Maven on JDK 17 or later. | step 2 |
| W-2 | `ui` with `--home $Repo\local\home` lists the session `p2.product`. A run from the UI gives a result for `walk`. | steps 4, 5 |
| W-3 | The editor shows the steps of `walk`. A changed step gets the mark `changed`. | step 6 |
| W-4 | The component list of a new step shows components of `p2.product` from a golden. A step with a component from the list gets the mark `new`. | step 7 |
| W-5 | `Save` asks about the goldens that go, writes `walk.json` with a new id, keeps each other field, and the page `Scenario` shows `Saved.` and the undo line. | step 8 |
| W-6 | The next run runs the new step. The steps that the question of step 8 named give `No golden` (or `Failed`). A step with only a new name keeps its golden. | step 9 |
| W-7 | `Approve <n> steps` on the scenario page of the run writes the golden. The page says `Approved <n> steps.` | step 10 |
| W-8 | The next run gives PASS for `walk`. | step 11 |
| W-9 | `Write baseline` writes `lint-baseline.json`. It has the same bytes as the file of `lint --session --write-baseline`. | step 12 |
| W-10 | `Undo` on the page `Names` takes the baseline back. | step 13 |
| W-11 | `Undo` on the page `Scenario` takes the last approve back: `walk.golden.json` has the bytes from before the approve. | step 14 |
| W-12 | After a Git checkout of `walk.json`, the approve of the run before it is refused with `approve: the scenario changed after this run. Run the session again.` | step 15 |
| W-13 | At the end, no application JVM stays. | step 16 |
| W-14 | The page of a step of a run shows in an acceptable time. You write the time. | step 10 |

## Windows and variables

You use two PowerShell windows (Windows PowerShell 5.1). A variable of one window does not exist in another window.

| Window | Use | Steps |
|---|---|---|
| A | build, then `ui` (the command keeps the window busy until Ctrl+C) | 1 to 4, 16 |
| B | commands while `ui` runs: look at files, `lint`, Git | 3, 5 to 16 |

The browser steps need no PowerShell window. Use two screens when you can: the browser on the second screen.

## Rules

- Do the steps in the given order.
- Use your desktop session. Do not run the steps as a service.
- The application windows take the focus. Do not type or use the mouse in them during a run.
- The check uses your session `$Repo\local\p2-product` and your session list `$Repo\local\home`. Step 3 makes a copy of the session first. The section "Clean up" puts it back.
- Do not change files in `D:\dev\p.osgi.ds`. Do not change files in `C:\smoke` other than `C:\smoke\wp12`.
- Maven runs on JDK 17 or later. The application runs on the JRE 8 of the product.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `C:\smoke\wp12`.

## Procedure

1. In window A, set the variables, go to your clone, and get the branch. Change `$Repo` to the folder of your clone.
   Use `master` instead of the branch when WP-12 is merged.
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   $HomeUi = "$Repo\local\home"
   Set-Location $Repo
   git fetch origin
   git checkout wp-12-approve-editor-names
   git pull
   git log --oneline -3
   ```
2. In window A, build the jars and copy them to `C:\tools`:
   ```powershell
   mvn -B package -DskipTests
   New-Item -ItemType Directory -Force C:\tools | Out-Null
   Copy-Item $Repo\smoker-agent\target\smoker-agent.jar, $Repo\smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS` (W-1). Write the JDK version of Maven in the report.
3. In window A, make a copy of the session and look at the scenario:
   ```powershell
   Remove-Item -Recurse -Force C:\smoke\wp12 -ErrorAction SilentlyContinue
   New-Item -ItemType Directory -Force C:\smoke\wp12 | Out-Null
   Copy-Item -Recurse $Session C:\smoke\wp12\backup
   Get-ChildItem -Force $Session, $Session\scenarios
   Get-Content $Session\scenarios\walk.json
   ```
   Expected: `session.json`, `suite.json`, and `walk.json` and `walk.golden.json` in `scenarios`. Write the ids and the actions of the steps of `walk` in the report.
   Write whether `lint-baseline.json` exists in `$Session`.
4. In window A, start the UI with the agent jar. The window stays busy until you press Ctrl+C:
   ```powershell
   java -jar C:\tools\smoker-cli.jar ui --home $HomeUi --session $Session --agent C:\tools\smoker-agent.jar
   ```
   Expected: the first line is `ui: http://127.0.0.1:8765/?token=<token>`. The browser opens.
   If the browser does not open, copy the complete address, with the token, into a browser.
   If the port 8765 is in use, add `--port 0` and use the address that the command prints.
   `--session` adds the folder to the list only when the list does not have it.
5. In window B, set the variables. In the browser, open `Sessions`, then `p2.product`. Click `Run` and wait for the result (W-2):
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   ```
   Expected: the page of the run shows the result. Write the status of `walk`.
   If the status is not `Passed`, open the scenario `walk` of this run, click `Approve <n> steps`, then `Approve`, and click `Run` again. Write what you did.
6. Change a step in the editor (W-3):
   1. Click `Scenarios`, then `walk`, then `Edit`. Expected: the editor page with the steps of `walk`, and `Save` not available.
   2. Click `Edit` on the first step (`WAIT_FOR`). Change `timeoutMs` (in the fold `More` when it is there) to a value 5000 higher. Click `Apply`.
      Expected: the row has the mark `changed`. `Save` is available.
   3. Look at the steps that click `Settings` and `Cancel`. Their locators have `x` and `y`, so they have no `Edit`; they can only move.
      Expected: no `Edit` on these rows, and the arrows to move them (finding of the check of 2026-12-02).
7. Add a step with a component from the list (W-4):
   1. Click `Add step here` below the last step.
   2. In the form, keep the action `CLICK`. Click in the field `Component`.
      Expected: a list with the line `components before this step, from the golden of <id>`, and a line with the counts below it. Write the line and the counts.
   3. Type some letters of a component of the main window whose click changes nothing, for example a text field or a label. Select it with `ArrowDown` and `Enter`.
      Write the name. Click `Apply`. Expected: a new row with the mark `new`.
8. Save (W-5):
   1. Click `Save`. Expected: the question `Save? The goldens of <ids> will be removed. The next run gives No golden for them.` Write the ids.
   2. Click `Save` in the question. Expected: the page `Scenario` with `Saved. Run the session and approve the changed steps.`,
      the line `Last change in the UI: saved the scenario · today <time>` with `Undo`, and the mark `no golden` on the steps without a golden.
   3. In window B, compare the file with the copy:
      ```powershell
      Get-Content $Session\scenarios\walk.json
      Compare-Object (Get-Content C:\smoke\wp12\backup\scenarios\walk.json) (Get-Content $Session\scenarios\walk.json)
      ```
      Expected: the new step has a new id (one more than the highest id) and your component. The save writes the file in the layout of the tool, so lines can differ in their line breaks and indents too.
      Apart from the layout, the differences are only the three changes. Each other field stays.
9. In the browser, click `Overview`, then `Run`. Wait for the result (W-6).
   Expected: `walk` is `No golden` or `Failed`. The new step ran: its status is `No golden`, not `Error`.
   The steps that the question of step 8 named are `No golden` (or `Failed`). The step with only a new name keeps its golden: it can be `Passed`. Write the status of each step.
10. Approve in the UI (W-7):
    1. In window B, keep the hash of the golden file before the approve:
       ```powershell
       $before = (Get-FileHash $Session\scenarios\walk.golden.json).Hash
       $before
       ```
    2. In the browser, click the scenario `walk` of the run. Expected: the button `Approve <n> steps`, and the mark `needs approve` on these step rows.
    3. Click the button. Expected: the question lists the step ids. Click `Approve`. Expected: `Approved <n> steps.`
    4. Click a step that you approved. Expected: `Approved. Run the session again to see the new status.` and no button.
       Write how long the page takes to show, in seconds (about). The page reads `run-result.json` about 4 times (W-14).
11. Click `Overview`, then `Run`. Wait for the result (W-8). Expected: `walk` is `Passed`.
12. Write the baseline (W-9):
    1. Click `Names`, then `Write baseline`. Expected: the question `Write the baseline? It gets <n> results.` (no baseline file),
       or `Write the baseline? <n> new results join it. <m> entries that were not found leave it.` Write the text. Click `Write`.
       Expected: the line `Last change in the UI: wrote the baseline · today <time>` with `Undo`.
    2. In window B, write the file of the command line and compare the two files:
       ```powershell
       java -jar C:\tools\smoker-cli.jar lint --session $Session --write-baseline C:\smoke\wp12\cli-baseline.json
       (Get-FileHash $Session\lint-baseline.json).Hash
       (Get-FileHash C:\smoke\wp12\cli-baseline.json).Hash
       ```
       Expected: exit code 0 (`$LASTEXITCODE`) and the same hash two times.
13. Take the baseline back (W-10):
    1. On the page `Names`, click `Undo`. Expected: the question `Take back "wrote the baseline"?`. Click `Take back`.
    2. In window B:
       ```powershell
       Test-Path $Session\lint-baseline.json
       ```
       Expected: `False` when step 3 had no `lint-baseline.json`. When it had one, compare the hash with the copy:
       `(Get-FileHash C:\smoke\wp12\backup\lint-baseline.json).Hash` and `(Get-FileHash $Session\lint-baseline.json).Hash` are the same.
14. Take the approve back (W-11):
    1. Click `Scenarios`, then `walk`. Expected: the line `Last change in the UI: approved <n> steps · today <time>` with `Undo`.
       The approve replaced the entry of the save: only the last change can be taken back.
    2. Click `Undo`, then `Take back`.
    3. In window B:
       ```powershell
       (Get-FileHash $Session\scenarios\walk.golden.json).Hash -eq $before
       ```
       Expected: `True`. The page shows the mark `no golden` again on the steps of step 8.
15. An approve after a Git checkout (W-12). The session folder is not in Git, so this step makes a Git repository in it for a short time:
    1. In the browser, click `Overview`, then `Run`. Wait for the result. Expected: `walk` is `No golden` or `Failed` (the undo of step 14 removed the approve).
    2. In window B, put `walk.json` into Git, change it, and take the change back with a checkout:
       ```powershell
       Set-Location $Session
       git init -q
       git config core.autocrlf false
       git add scenarios/walk.json
       git -c user.name=check -c user.email=check@example.invalid commit -q -m "walk before the checkout"
       Add-Content scenarios\walk.json ' '
       git checkout -- scenarios/walk.json
       git status --short
       Get-Item scenarios\walk.json | Select-Object LastWriteTime
       ```
       Expected: `git status` prints no line for `scenarios/walk.json`. The time of last change is after the end of the run.
    3. In the browser, reload the scenario `walk` of the run of step 15.1.
       Expected: the text `approve: the scenario changed after this run. Run the session again.` and no `Approve` button. Write what shows.
    4. In window B, remove the Git repository:
       ```powershell
       Remove-Item -Recurse -Force $Session\.git
       Set-Location $Repo
       ```
16. Clean up and check (W-13):
    1. In window A, press Ctrl+C.
    2. In window B, check that no application JVM stays:
       ```powershell
       Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*-javaagent:*smoker-agent.jar=config=*' } | Select-Object ProcessId, CommandLine
       ```
       Expected: no line. Write each line that shows.
    3. In window B, look at the undo store:
       ```powershell
       Get-ChildItem -Recurse $Repo\local\home\undo
       ```
       Write the folders. The store holds copies of the scenario, golden and baseline files.
17. Write `docs/wp-12-windows-report.md`. Use the structure of `docs/wp-11-windows-report.md`. It has these parts:
    - Date, and the commit (`git rev-parse --short HEAD`).
    - The environment: Windows version, PowerShell, Maven, the JDK of the build, the JRE 8 path and version, the browser and its version.
    - A table with the checks W-1 to W-14. Give the expected result, the actual result, and "Pass" or "Fail".
    - For each failed check: the first lines of the output, and the path `C:\smoke\wp12`.
    - "Not tested": Linux, a browser other than yours, a remote desktop (if you did not use one), and a build behind Nexus.
    Write in Simplified Technical English. Use short sentences, the active voice, and one term for one thing.
18. In `docs/history.md`, section "State on 2026-12-02 (WP-12)", write the result and a link to the report.

## Clean up

The check changes `$Session` (the scenario `walk`, its golden, runs), `$Repo\local\home\undo`, `C:\smoke\wp12`, `C:\tools`, and the build folders of the clone.
To put the session back as it was in step 3 (`ui` must not run):

```powershell
Remove-Item -Recurse -Force $Session
Copy-Item -Recurse C:\smoke\wp12\backup $Session
Remove-Item -Recurse -Force $Repo\local\home\undo\p2-product
Remove-Item -Recurse -Force C:\smoke\wp12
```

The undo folder of the session has the id of the session in the list. If the address of the Overview shows another id than `p2-product`, use that id.
