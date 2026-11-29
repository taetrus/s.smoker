# WP-10 Windows check (procedure for the owner)

This procedure is for the owner on the Windows PC. It checks WP-10 on the pilot application `p2.product`: a session in the web UI, a recorded scenario, two runs, and each page of the UI.
Then it writes the test report `docs/wp-10-windows-report.md`.

WP-10 is code complete on branch `wp-10-web-ui-sessions`. This check is completion criterion 2 of the design (`docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md`, section 11).
Nothing in this procedure ran on Windows. The Windows workflow (a push to `hosted-check/**`) is a second, separate check that the owner approves.

## What the check proves

| Check | What | Where |
|---|---|---|
| U-1 | The build passes on Windows with Maven on JDK 21. The jar `smoker-cli.jar` has the UI. | step 2 |
| U-2 | `ui` prints `ui: http://127.0.0.1:<port>/`, and the browser opens or the address is given | step 4 |
| U-3 | The form `Create` makes a session folder with `session.json`, `suite.json`, `scenarios` and `.gitignore` | step 5 |
| U-4 | `record` saves a scenario into the scenario folder of the session | step 6 |
| U-5 | `run --session` two times gives two folders in `runs\`, and the exit code of each run is as the verdict says | step 7 |
| U-6 | Each page of the UI shows the data of these two runs | step 8 |
| U-7 | A session with a missing folder, a damaged `session.json` and a stopped server show the states of the design | step 9 |
| U-8 | `lint --session` gives the same numbers as the page `Names` | step 10 |
| U-9 | Ctrl+C ends `ui`. A second `ui` on the same port gives `ui: port <n> is in use; give --port` and exit code 2 | step 11 |

## Rules

- Do the steps in the given order.
- Use the desktop session of the owner, in Windows PowerShell 5.1. Do not run the steps as a service.
- Recording needs a person at the mouse. The application windows take the focus: do not type while a run is in progress (step 7).
- Do not change files in `D:\dev\p.osgi.ds`. Do not change files in `C:\smoke` other than `C:\smoke\wp10`.
- Use the JRE 8 of the product for the application. Maven runs on JDK 17 or later.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `C:\smoke\wp10`.
- Write each inner quote of `--app` as `\"` in a command of the CLI (`docs/wp-01-handoff.md` 4.2). Type the application command in the UI with plain quotes.

## Procedure

1. Get the branch and look at the commit:
   ```powershell
   git fetch origin
   git checkout wp-10-web-ui-sessions
   git pull
   git log --oneline -3
   ```
2. Build the jars and copy them to `C:\tools`. The first build needs the network for Node.js and npm (or the Nexus mirror):
   ```powershell
   mvn -B package -DskipTests "-Dsmoker.node.downloadRoot=https://nodejs.org/dist/" "-Dsmoker.npm.registry=https://registry.npmjs.org/"
   Copy-Item smoker-agent\target\smoker-agent.jar, smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS` (U-1). Write the JDK version of Maven in the report.
   A build behind Nexus uses the two Nexus addresses in place of the public ones. That case is not tested.
3. Make the work folder:
   ```powershell
   Remove-Item -Recurse -Force C:\smoke\wp10 -ErrorAction SilentlyContinue
   New-Item -ItemType Directory -Force C:\smoke\wp10\home | Out-Null
   ```
4. Start the UI. The window stays open until you press Ctrl+C. `--home` keeps the session list of this check apart from `%USERPROFILE%\.smoker`:
   ```powershell
   java -jar C:\tools\smoker-cli.jar ui --home C:\smoke\wp10\home --agent C:\tools\smoker-agent.jar
   ```
   Expected: the first line is `ui: http://127.0.0.1:8765/`, and the browser opens (U-2). If the browser does not open, copy the address into a browser.
   If the port 8765 is in use, add `--port 0` and use the address that is printed.
5. In the browser, make the session (U-3):
   1. Click `+ New session`.
   2. In the form `Create`, enter these values:
      - Name: `p2.product`
      - Folder: `C:\smoke\wp10\session`
      - Application command: `"C:\Program Files\Java\jdk1.8.0_341\bin\java.exe" {agent} -jar plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog`
      - Work folder: `D:\dev\p.osgi.ds\distribution\target\products\com.kk.pde.ds.product\win32\win32\x86_64`
      - Log files and Fail level: leave them empty.
   3. Click `Create session`. Expected: the Overview page of the session shows. The session id is `p2-product`.
   4. In a second PowerShell window, look at the folder:
      ```powershell
      Get-ChildItem -Force C:\smoke\wp10\session
      Get-Content C:\smoke\wp10\session\session.json, C:\smoke\wp10\session\suite.json, C:\smoke\wp10\session\.gitignore
      ```
      Expected: `session.json`, `suite.json`, `scenarios` and `.gitignore` with the line `runs/`.
   5. Click `Scenarios`. Expected: `No scenario yet`, the path of the scenario folder with `Copy path`, and the command `record --scenario ...`.
6. Record one scenario (U-4). Ask the owner for the clicks. The `record` command ends when the application stops:
   ```powershell
   Set-Location D:\dev\p.osgi.ds\distribution\target\products\com.kk.pde.ds.product\win32\win32\x86_64
   $app = '\"C:\Program Files\Java\jdk1.8.0_341\bin\java.exe\" {agent} -jar plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog'
   java -jar C:\tools\smoker-cli.jar record --agent C:\tools\smoker-agent.jar --scenario C:\smoke\wp10\session\scenarios\walk.json --app $app
   ```
   The clicks, as in `docs/wp-09-windows-check.md` step 5: click `Record`, click `Settings` in the chat window, click `Cancel` in the dialog, click `Save` in the toolbar.
   Then stop the application: p2.product does not stop when its windows close. Stop the JVM that has `-javaagent:...smoker-agent.jar=config=` in its command line (`docs/wp-09-windows-check.ps1 -Mode Stop` does this).
   Expected: `walk.json`, `walk.golden.json` and `walk.lint.json` in `C:\smoke\wp10\session\scenarios`.
7. Run the session two times (U-5). Wait about 1 minute for each run. Do not touch the keyboard or the mouse:
   ```powershell
   java -jar C:\tools\smoker-cli.jar run --session C:\smoke\wp10\session --agent C:\tools\smoker-agent.jar
   $first = $LASTEXITCODE
   Start-Sleep -Seconds 2
   java -jar C:\tools\smoker-cli.jar run --session C:\smoke\wp10\session --agent C:\tools\smoker-agent.jar
   "exit codes: $first, $LASTEXITCODE"
   Get-ChildItem C:\smoke\wp10\session\runs
   ```
   Expected: two folders in `runs\` with names like `20261130-141500` and exit code 0 for a result PASS or NO_GOLDEN.
   Write the status of `walk` in each run (the line `1 scenario(s), 0 failed. Report: ...`) and the two exit codes in the report.
8. Look at each page (U-6). Reload the browser page first: the UI shows new data after a reload. For each page, write in the report what shows, and whether it is correct:
   1. `/` (Home): one card `p2.product` with the status of the second run and `1 scenario`.
   2. `/sessions/p2-product` (Overview): last run, scenarios, names, and the command to run the session. Click `Copy command` and paste it in a text editor. The paths are absolute and in double quotes.
   3. `Scenarios`: row `walk`. Click it: the steps `s001` (click `Settings`) and `s002` (click `Cancel`), the fold `Settings and file`. Click a step: the tabs `Golden changes` and `History`. `History` has two runs.
   4. `Names`: the components without a name and their proposals. The numbers are the same as in `lint --session` (step 10). Click `Download names.patch`: a file `names.patch` comes.
   5. `Runs`: two rows. Click the newer run. Click `walk`. Click a step. The tabs `Differences`, `Log hits` and `Screenshot` show.
      Write what the `Screenshot` tab shows. A screenshot needs a user session: the picture can be black or empty on a remote desktop (set `J2D_D3D=false`, README section "Remote desktop").
   6. `Settings`: the name, `keepRuns` and the basic fields have the values of step 5. Do not click `Remove from the list` yet.
   7. Look at the pages in a window 480 px wide (a window beside the application), and with the dark setting of Windows. Write what is wrong, if anything.
   8. Use the keyboard on one page: Tab to each link, and the arrow keys, Home and End in the tabs of a run step. Write the result.
9. Check the states (U-7):
   1. Click `+ New session`, then the tab `Add a present folder`, and add the folder `C:\smoke\wp10\gone` that does not exist. Click `Add session`. Expected: the form refuses it with a text.
   2. Rename the folder `C:\smoke\wp10\session` to `session-x`. Reload `/`. Expected: the card `p2.product` shows `Folder not found` with the path and `Remove from the list`. Rename the folder back.
   3. Open `C:\smoke\wp10\session\session.json` in an editor, add the line `"oops": 1` and save. Reload the Overview. Expected: a warning `session: unknown field 'oops'`. Remove the line again.
   4. Press Ctrl+C in the window of `ui`. Click a link in the browser. Expected: the page `Problem` with the text `The server did not answer. Check that the ui command still runs.`
   5. Start `ui` again (step 4) and reload.
10. Compare the numbers of the names (U-8):
    ```powershell
    java -jar C:\tools\smoker-cli.jar lint --session C:\smoke\wp10\session --emit-patch C:\smoke\wp10\names.patch
    ```
    Expected: the summary line has the same numbers as the facts of the page `Names`. Write both in the report.
11. End the UI (U-9). Press Ctrl+C in the window of `ui`. Then start two `ui` commands with `--port 8765` in two windows:
    Expected for the second: `ui: port 8765 is in use; give --port` and exit code 2. Write whether Ctrl+C ended the first command at once.
12. Write `docs/wp-10-windows-report.md`. Use the structure of `docs/wp-05-windows-report.md`:
    - Date, environment (Windows version, PowerShell, Maven, the JDK of the build, the JRE 8 path and version, the browser and its version), and the commit (`git rev-parse --short HEAD`).
    - A table with the checks U-1 to U-9: the expected result, the actual result, and "Pass" or "Fail".
    - For each page of step 8: what showed, and the screenshot file name if you saved one.
    - For each failed check: the first lines of the relevant output, and the path `C:\smoke\wp10`.
    - "Not tested": Linux, a browser other than the one you used, a remote desktop (if not used), a build behind Nexus, junctions in `runs\` (the junction tests of `SessionRunsTest` run on Windows with `mvn -B verify`; write their result).
    - Write in Simplified Technical English: short sentences, active voice, one term for one thing.
13. In `CLAUDE.md`, section "State on 2026-11-30 (WP-10)", replace the line "the owner's check on `p2.product` is open" with the result and the link to the report.
14. Commit the report on a new branch, push it, and open a pull request:
    ```powershell
    git checkout -b wp-10-windows-check
    git add docs/wp-10-windows-report.md CLAUDE.md
    git commit -m "WP-10: Windows check of the web UI on the pilot application"
    git push -u origin wp-10-windows-check
    gh pr create --base master --title "WP-10: Windows check of the web UI on the pilot application" --body "U-1 to U-9: <Pass or Fail for each>. Report: docs/wp-10-windows-report.md."
    ```
15. Give the owner the table of step 12 with the actual results, and the link to the pull request.

## Clean up

The check changes only `C:\smoke\wp10`, `C:\tools` and the build folders of the clone. To remove the check:

```powershell
Remove-Item -Recurse -Force C:\smoke\wp10
```

The session list of this check is in `C:\smoke\wp10\home`. The list in `%USERPROFILE%\.smoker` is not changed.
