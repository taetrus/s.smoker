# WP-10 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks WP-10 on the pilot application `p2.product`.
You make a session in the web UI, record one scenario, run the session two times, and look at each page.
Then you write the test report `docs/wp-10-windows-report.md`.

WP-10 is code complete and merged to `master` (PR #29). This check is completion criterion 2 of the design (`docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md`, section 11).
The check is done (2026-11-30): `docs/wp-10-windows-report.md`. The Windows workflow is a separate check; it passes (PR #29).

## What the check proves

| Check | What | Where |
|---|---|---|
| U-1 | The build passes on Windows with Maven on JDK 17 or later. `smoker-cli.jar` has the UI. | step 2 |
| U-2 | `ui` prints `ui: http://127.0.0.1:<port>/?token=<token>`. The browser opens, or you open the address. | step 4 |
| U-3 | The form `Create` makes a session folder with `session.json`, `suite.json`, `scenarios` and `.gitignore`. | step 5 |
| U-4 | `record` saves a scenario into the scenario folder of the session. | step 6 |
| U-5 | `run --session` two times gives two folders in `runs\`. | step 7 |
| U-6 | Each page of the UI shows the data of these two runs. | step 8 |
| U-7 | A missing folder, a damaged `session.json` and a stopped server show the states of the design. | step 9 |
| U-8 | `lint --session` gives the same numbers as the page `Names`. | step 10 |
| U-9 | Ctrl+C ends `ui`. A second `ui` on the same port gives exit code 2. | step 11 |
| U-10 | With the session folder inside a OneDrive folder, the runs show on the page `Runs` (only if the PC has OneDrive). | step 9.6 |

## Windows and variables

You use three PowerShell windows (Windows PowerShell 5.1). A variable of one window does not exist in another window.

| Window | Use | Steps |
|---|---|---|
| A | build, then `ui` (the command keeps the window busy until Ctrl+C) | 1 to 4, 9.4, 9.5, 11.1, 11.2 and 11.4 |
| B | commands while `ui` runs: look at files, `record`, `run --session`, `lint --session`, a second `ui` | 5.4 to 7, 9.2, 9.3, 9.6, 10 and 11.3 |
| C | stop of the application after the record session | 6.7 |

The browser steps (5.1 to 5.3, 5.5, 8, 9.1) need no PowerShell window.

## Rules

- Do the steps in the given order.
- Use your desktop session. Do not run the steps as a service.
- The application windows take the focus. Do not type or use the mouse during a run (step 7).
- Do not change files in `D:\dev\p.osgi.ds`. Do not change files in `C:\smoke` other than `C:\smoke\wp10`.
- Maven runs on JDK 17 or later. The application runs on the JRE 8 of the product.
- In a command of the CLI, write each inner quote of `--app` as `\"` (`docs/wp-01-handoff.md` 4.2). In the UI, type the application command with plain quotes.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `C:\smoke\wp10`.

## Procedure

1. In window A, set the variables, go to your clone, and get `master`. Change `$Repo` to the folder of your clone:
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   Set-Location $Repo
   git fetch origin
   git checkout master
   git pull
   git log --oneline -3
   ```
2. In window A, build the jars and copy them to `C:\tools`. The first build needs the network for Node.js and npm, or a Nexus mirror:
   ```powershell
   mvn -B package -DskipTests
   New-Item -ItemType Directory -Force C:\tools | Out-Null
   Copy-Item smoker-agent\target\smoker-agent.jar, smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS` (U-1). Write the JDK version of Maven in the report.
   A build behind Nexus sets `"-Dsmoker.node.downloadRoot=<address>"` and `"-Dsmoker.npm.registry=<address>"`. That case is not tested.
3. In window A, make the work folder:
   ```powershell
   Remove-Item -Recurse -Force C:\smoke\wp10 -ErrorAction SilentlyContinue
   New-Item -ItemType Directory -Force C:\smoke\wp10\home | Out-Null
   ```
4. In window A, start the UI. The window stays busy until you press Ctrl+C.
   `--home` keeps the session list of this check apart from `%USERPROFILE%\.smoker`:
   ```powershell
   java -jar C:\tools\smoker-cli.jar ui --home C:\smoke\wp10\home --agent C:\tools\smoker-agent.jar
   ```
   Expected: the first line is `ui: http://127.0.0.1:8765/?token=<token>`, with a token of 32 hexadecimal characters. The browser opens (U-2).
   If the browser does not open, copy the complete address that the command prints, with the token, into a browser.
   If the port 8765 is in use, add `--port 0` and use the address that the command prints.
   Each start of `ui` makes a new token: after a restart, open the new address.
5. In the browser, make the session (U-3):
   1. Click `+ New session`.
   2. In the form `Create`, enter these values:
      - Name: `p2.product`
      - Folder: `C:\smoke\wp10\session`
      - Application command: `"C:\Program Files\Java\jdk1.8.0_341\bin\java.exe" {agent} -jar plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog`
      - Work folder: `D:\dev\p.osgi.ds\distribution\target\products\com.kk.pde.ds.product\win32\win32\x86_64`
      - Log files and Fail level: leave them empty.
   3. Click `Create session`. Expected: the Overview page shows. The session id in the address is `p2-product`.
      The page shows the hint `This session has no scenario yet.` with the link `Open the Scenarios page`. It shows no alert and no red or orange box.
      Click `Sessions` in the breadcrumb at the top. Expected: the card `p2.product` shows `No scenario yet` and no error text.
      The text `suite: 'scenarios' has no scenario` must not show. (Behavior after the final review; not tested on Windows.)
   4. Open window B (a second PowerShell window). Define the variables that window B needs from step 5 to step 11:
      ```powershell
      $Repo = 'D:\dev\s.smoker'
      $Session = 'C:\smoke\wp10\session'
      $P2 = 'D:\dev\p.osgi.ds\distribution\target\products\com.kk.pde.ds.product\win32\win32\x86_64'
      ```
      Then look at the folder:
      ```powershell
      Get-ChildItem -Force $Session
      Get-Content $Session\session.json, $Session\suite.json, $Session\.gitignore
      ```
      Expected: `session.json`, `suite.json`, `scenarios` and `.gitignore` with the line `runs/`.
   5. In the browser, click `Scenarios`. Expected: `No scenario yet`, the path of the scenario folder with `Copy path`, and the hint to run `record --scenario ...`.
6. Record one scenario (U-4). Use window B for the record command and window C for the stop:
   1. In window B, start the record session. The command ends when the application stops:
      ```powershell
      Set-Location $P2
      $app = '\"C:\Program Files\Java\jdk1.8.0_341\bin\java.exe\" {agent} -jar plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog'
      java -jar C:\tools\smoker-cli.jar record --agent C:\tools\smoker-agent.jar --scenario $Session\scenarios\walk.json --app $app
      ```
   2. Wait until the chat window `OSGi Chatbot` and the toolbar of the recorder show.
   3. Click `Record` in the toolbar.
   4. Click `Settings` in the chat window. Wait until the `Settings` dialog shows.
   5. Click `Cancel` in the dialog.
   6. Click `Save` in the toolbar.
   7. Open window C (a third PowerShell window). Stop the application: p2.product does not stop when its windows close.
      Change `$Repo` to the folder of your clone:
      ```powershell
      $Repo = 'D:\dev\s.smoker'
      powershell -NoProfile -ExecutionPolicy Bypass -File "$Repo\docs\wp-09-windows-check.ps1" -Mode Stop
      ```
      The script stops only the JVM that has `-javaagent:...smoker-agent.jar=config=` in its command line.
   8. In window B, wait until the record command ends. Close window C.
   Expected: `walk.json`, `walk.golden.json` and `walk.lint.json` in `$Session\scenarios` (U-4).
7. In window B, run the session two times (U-5). Each run takes about 1 minute. Do not use the keyboard or the mouse during a run:
   ```powershell
   Set-Location $Repo
   java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar
   $first = $LASTEXITCODE
   Start-Sleep -Seconds 2
   java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar
   "exit codes: $first, $LASTEXITCODE"
   Get-ChildItem $Session\runs
   ```
   Expected: two folders in `runs\` with names like `20261130-141500`.
   Each exit code is 0 for the status PASS or NO_GOLDEN.
   Write in the report the status of `walk` in each run and the two exit codes.
   Each run prints the line `1 scenario(s), 0 failed. Report: ...`.
8. In the browser, look at each page (U-6). Reload the page first: the UI shows new data after a reload.
   For each page, write in the report what shows and whether it is correct.
   1. `/` (Home): one card `p2.product` with the status of the second run and `1 scenario`.
   2. `/sessions/p2-product` (Overview): last run, scenarios and names.
      Click `Copy command` and paste the text into an editor. The paths are absolute and in double quotes.
   3. Click `Scenarios`. Expected: the row `walk`.
   4. Click `walk`. Expected: step `s001` (click `Settings`) and step `s002` (click `Cancel`), and the fold `Settings and file`.
   5. Click a step. Expected: the tabs `Golden changes` and `History`. `History` has two runs.
   6. Click `Names`. Expected: the components without a name and their proposals.
      Click `Download names.patch`. Expected: a file `names.patch`.
   7. Click `Runs`. Expected: two rows.
   8. Click the newer run, then `walk`, then a step. Expected: the tabs `Differences`, `Log hits` and `Screenshot`.
      Write what the `Screenshot` tab shows. A screenshot needs a user session.
      Through a remote desktop the picture can be black or empty. Set `J2D_D3D=false` (README, section "Remote desktop").
   9. Click `Settings`. Expected: the name, `keepRuns` and the basic fields have the values of step 5.
      Do not click `Remove from the list`.
   10. Make the browser window 480 px wide, and set the dark mode of Windows. Look at two pages. Write what is wrong, if anything.
   11. Use the keyboard on one page. Press Tab to reach each link. In the tabs of a run step, press the arrow keys, Home and End. Write the result.
9. Check the states (U-7):
   1. In the browser, click `+ New session`, then the tab `Add a present folder`.
      Enter the folder `C:\smoke\wp10\gone`, which does not exist, and click `Add session`. Expected: the form refuses it and shows a text.
   2. In window B, rename the folder:
      ```powershell
      Rename-Item $Session session-x
      ```
      Reload `/`. Expected: the card `p2.product` shows `Folder not found`, the path, and `Remove from the list`.
      Then rename the folder back:
      ```powershell
      Rename-Item C:\smoke\wp10\session-x session
      ```
   3. Open `$Session\session.json` in an editor. Add the line `"oops": 1,` directly after the first line `{`, and save.
      Reload the Overview page. Expected: the Overview shows an alert with the text `session: unknown field 'oops'`.
      Click `Sessions` in the breadcrumb. Expected: the card shows the same text in the warn tint, not `No scenario yet`. (Behavior after the final review; not tested on Windows.)
      Write what the card shows. Remove the line `"oops": 1,` again.
   4. In window A, press Ctrl+C. Click a link in the browser.
      Expected: the page `Problem` with the text `The server did not answer. Check that the ui command still runs.`
   5. In window A, start `ui` again with the command of step 4. Open the new address that it prints, with its token.
   6. Only if the PC has OneDrive (U-10): put a session folder inside a OneDrive folder and run it.
      If the PC has no OneDrive, write "not tested" for U-10 and go on to step 10.
      1. In window B, copy the session without its runs, and run it once:
         ```powershell
         $OneDrive = "$env:OneDrive\smoke-wp10-session"
         Copy-Item -Recurse $Session $OneDrive
         Remove-Item -Recurse -Force "$OneDrive\runs" -ErrorAction SilentlyContinue
         Set-Location $Repo
         java -jar C:\tools\smoker-cli.jar run --session $OneDrive --agent C:\tools\smoker-agent.jar
         Get-ChildItem $OneDrive\runs
         ```
      2. In the browser, click `+ New session`, then the tab `Add a present folder`. Enter the value of `$OneDrive` and click `Add session`.
      3. Click `Runs` of the new session. Expected: one row for the run. Write what shows.
         A OneDrive folder can be a placeholder that Windows loads on demand. If the row is missing, write that in the report.
10. In window B, compare the numbers of the names (U-8):
    ```powershell
    java -jar C:\tools\smoker-cli.jar lint --session $Session --emit-patch C:\smoke\wp10\names.patch
    ```
    Expected: the summary line has the same numbers as the facts on the page `Names`. Write both in the report.
11. End the UI (U-9):
    1. In window A, press Ctrl+C. Write whether the command ended at once.
    2. In window A, start `ui` again. Keep it running. Use the same options as in step 4, and add `--port 8765`:
       ```powershell
       java -jar C:\tools\smoker-cli.jar ui --home C:\smoke\wp10\home --agent C:\tools\smoker-agent.jar --port 8765
       ```
    3. In window B, start a second `ui`:
       ```powershell
       java -jar C:\tools\smoker-cli.jar ui --no-open --port 8765 --home C:\smoke\wp10\home
       "exit code: $LASTEXITCODE"
       ```
       Expected: the text `ui: port 8765 is in use; give --port` and `exit code: 2`.
    4. In window A, press Ctrl+C.
12. Write `docs/wp-10-windows-report.md`. Use the structure of `docs/wp-05-windows-report.md`. It has these parts:
    - Date, and the commit (`git rev-parse --short HEAD`).
    - The environment: Windows version, PowerShell, Maven, the JDK of the build, the JRE 8 path and version, the browser and its version.
    - A table with the checks U-1 to U-10. Give the expected result, the actual result, and "Pass" or "Fail".
    - For each page of step 8: what showed. Name the screenshot file if you saved one.
    - For each failed check: the first lines of the output, and the path `C:\smoke\wp10`.
    - "Not tested": Linux, a browser other than yours, a remote desktop (if you did not use one), and a build behind Nexus.
    - Junctions in `runs\`: the tests of `SessionRunsTest` for junctions run on Windows with `mvn -B verify`. Write their result.
    Write in Simplified Technical English. Use short sentences, the active voice, and one term for one thing.
13. In `docs/history.md`, section "State on 2026-11-30 (WP-10)", write the result and a link to the report (done for the check of 2026-11-30).
14. In window A, commit the report on a new branch, push it, and open a pull request:
    ```powershell
    Set-Location $Repo
    git checkout -b wp-10-windows-check
    git add docs/wp-10-windows-report.md CLAUDE.md
    git commit -m "WP-10: Windows check of the web UI on the pilot application"
    git push -u origin wp-10-windows-check
    gh pr create --base master --title "WP-10: Windows check of the web UI on the pilot application" --body "U-1 to U-10: <Pass or Fail for each>. Report: docs/wp-10-windows-report.md."
    ```
15. Give the table of step 12 and the link to the pull request to the person who asked for the check.

## Clean up

The check changes only `C:\smoke\wp10`, `C:\tools`, the build folders of the clone, and (step 9.6) `smoke-wp10-session` in your OneDrive folder.
To remove the check:

```powershell
Remove-Item -Recurse -Force C:\smoke\wp10
Remove-Item -Recurse -Force "$env:OneDrive\smoke-wp10-session" -ErrorAction SilentlyContinue
```

The session list of this check is in `C:\smoke\wp10\home`. The list in `%USERPROFILE%\.smoker` does not change.
