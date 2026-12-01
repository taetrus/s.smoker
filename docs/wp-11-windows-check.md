# WP-11 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks WP-11 on the pilot application `p2.product`.
You start a run from the web UI, watch it on the second screen, stop it, and start a run from the command line that the UI shows live.
Then you write the test report `docs/wp-11-windows-report.md`.

WP-11 is code complete: the three jobs of the Windows workflow pass (run 46612996721). WP-11 is complete only after this check passes.
The branch `wp-11-run-from-ui` is pushed (PR #37).
This check is part of the completion criterion of the design (`docs/superpowers/specs/2026-11-30-wp-11-run-from-ui-design.md`, section 9).
Not tested before this check: the web UI in a browser on Windows, a product application, Ctrl+C in a terminal with a run in progress.

## What the check proves

| Check | What | Where |
|---|---|---|
| V-1 | The build passes on Windows with Maven on JDK 17 or later. `smoker-cli.jar` and `smoker-agent.jar` are from the same build. | step 2 |
| V-2 | `ui` prints `ui: http://127.0.0.1:<port>/?token=<token>`. The page opens with this link. In a private window (no stored token), the address without the token gives the token state. | step 4 |
| V-3 | `Run` on the Overview starts a run and opens the live page. The rows change without a reload. | step 6 |
| V-4 | `Stop run` asks, stops the run, and the page shows `Stopped`. The application closes. No application JVM stays. | step 7 |
| V-5 | While a run is in progress, the Overview has no `Run` button. A second `Run` through the API gives 409. | step 8 |
| V-6 | A run from the command line shows live on the page of its run. | step 9 |
| V-7 | `Stop run` stops a run that was started from the command line. | step 9 |
| V-8 | Ctrl+C on `ui` during a run ends the run as Ctrl+C on `run` does. | step 10 |
| V-9 | After a new start of `ui` with `--no-open`, a tab with the old token shows the token state when you reload it before you open the new link. | step 11 |
| V-10 | At the end, no application JVM stays and no process has a `run.lock` open. | step 12 |
| V-11 | No `app-output*.log` of the runs has a line `cannot write result` or `cannot write progress`. | step 12 |
| V-12 | Optional, with a JDK 21: the log tail of a run without a result shows a letter outside ASCII (`ü`) without damage. | step 13 |

## Windows and variables

You use two PowerShell windows (Windows PowerShell 5.1). A variable of one window does not exist in another window.

| Window | Use | Steps |
|---|---|---|
| A | build, then `ui` (the command keeps the window busy until Ctrl+C) | 1 to 4, 10 to 13 |
| B | commands while `ui` runs: look at files and processes, `run --session` | 5, 7 to 10, 12, 13 |

The browser steps need no PowerShell window. Use two screens when you can: the browser on the second screen.

## Rules

- Do the steps in the given order.
- Use your desktop session. Do not run the steps as a service.
- The application windows take the focus. Do not type or use the mouse in them during a run.
- Do not change files in `D:\dev\p.osgi.ds`. Do not change files in `C:\smoke` other than `C:\smoke\wp11`.
- The check uses the session list folder `$Repo\local\wp11-home`. It does not touch the session list in `%USERPROFILE%\.smoker` or another folder that you used before.
- Maven runs on JDK 17 or later. The application runs on the JRE 8 of the product.
- In a command of the CLI, write each inner quote of `--app` as `\"` (`docs/wp-01-handoff.md` 4.2). In the UI, type the application command with plain quotes.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `C:\smoke\wp11`.

## Procedure

1. In window A, set the variables, go to your clone, and get the branch of WP-11. Change `$Repo` to the folder of your clone.
   If the branch is merged, use `master`:
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = 'C:\smoke\wp11\session'
   $Home11 = "$Repo\local\wp11-home"
   Set-Location $Repo
   git fetch origin
   git checkout wp-11-run-from-ui
   git pull
   git log --oneline -3
   ```
2. In window A, build the jars and copy them to `C:\tools`:
   ```powershell
   mvn -B package -DskipTests
   New-Item -ItemType Directory -Force C:\tools | Out-Null
   Copy-Item $Repo\smoker-agent\target\smoker-agent.jar, $Repo\smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS` (V-1). Write the JDK version of Maven in the report.
3. In window A, make the work folder and the session. The session has the scenario `walk` of the WP-10 check.
   This step needs the session folder of that check, `C:\smoke\wp10\session`, with `walk.json` and `walk.golden.json` in `scenarios`.
   If it does not exist, make it first: do steps 3 to 6 of `docs/wp-10-windows-check.md` (they start `ui` and record `walk`), press Ctrl+C in the window of `ui`, and go on here.
   ```powershell
   Remove-Item -Recurse -Force C:\smoke\wp11 -ErrorAction SilentlyContinue
   New-Item -ItemType Directory -Force C:\smoke\wp11 | Out-Null
   Copy-Item -Recurse C:\smoke\wp10\session $Session
   Remove-Item -Recurse -Force $Session\runs -ErrorAction SilentlyContinue
   Remove-Item -Recurse -Force $Home11 -ErrorAction SilentlyContinue
   New-Item -ItemType Directory -Force $Home11 | Out-Null
   Get-ChildItem -Force $Session, $Session\scenarios
   ```
   Expected: `session.json`, `suite.json`, `.gitignore`, and `walk.json`, `walk.golden.json` in `scenarios`.
4. In window A, start the UI with the agent jar. The window stays busy until you press Ctrl+C:
   ```powershell
   java -jar C:\tools\smoker-cli.jar ui --home $Home11 --session $Session --agent C:\tools\smoker-agent.jar
   ```
   Expected: the first line is `ui: http://127.0.0.1:8765/?token=<token>`, with a token of 32 hexadecimal characters. The browser opens (V-2).
   If the browser does not open, copy the complete address, with the token, into a browser.
   Then open `http://127.0.0.1:8765/` without the token in a private window of the browser (a private window has no stored token).
   Expected: the title `This page needs the link of the server` and the text `Start the ui command again, or copy the line that starts with "ui:" from its terminal.` Close the private window.
   If the port 8765 is in use, add `--port 0` and use the address that the command prints.
5. In window B, define the variables and look at the session:
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = 'C:\smoke\wp11\session'
   $Home11 = "$Repo\local\wp11-home"
   $Port = 8765   # the port of the address in window A (step 4); with --port 0, write the port that the command printed
   Get-ChildItem -Force $Session
   ```
   Expected: no folder `runs`. In the browser, open `Sessions`, then the session. Expected: the Overview with the section `Run this session` and the button `Run`.
6. Start a run from the UI (V-3). Do not use the keyboard or the mouse in the application windows:
   1. Click `Run`. Expected: the page of the new run opens with the title `Run in progress`. The line below it shows `Starting…` for a short time, then `Running · scenario 1 of 1 · <time>`.
   2. Watch the row `walk` on the second screen. Expected: the status `Running` and the text `step <n> of <total>: <name>`. While the application starts, the text is `application start`. The text changes while the application runs.
   3. Wait until the run ends. Expected: the page shows the result of the run (the normal run page) without a reload. Write the status of `walk` and the time of the run.
   4. In window B, look at the run folder:
      ```powershell
      Get-ChildItem $Session\runs
      Get-ChildItem $Session\runs\* | Select-Object Name
      ```
      Expected: one run folder with `job-result.json`, `run.lock` and `cli-output.log`, and no `job-progress.json`.
7. Stop a run from the UI (V-4):
   1. Click `Overview`, then `Run`. Wait until the row `walk` shows `Running`.
   2. Click `Stop run`. Expected: the text `Stop this run?` with the buttons `Stop` and `Continue`. Click `Continue`. Expected: the run goes on and the button `Stop run` shows again.
   3. Click `Stop run`, then `Stop`. Expected: the line `Stopping… The application closes after the step in work.` and no `Stop run` button.
   4. Wait until the page shows the title `Stopped`. Write how long it took. `p2.product` does not stop Equinox when its windows close; the stop can take some seconds more than for the demo.
   5. Expected: the row `walk` has the status `Error` and the text `run stopped by the user`. Another possible text, from the design (not tested), is `run stopped by the user; the application did not end and was stopped with force`. Write the text that shows.
   6. In window B, check that no application JVM stays:
      ```powershell
      Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*-javaagent:*smoker-agent.jar=config=*' } | Select-Object ProcessId, CommandLine
      ```
      The filter finds the JVM of the application only: it has `-javaagent:...smoker-agent.jar=config=` in its command line. The `ui` process has `--agent` and does not match.
      Expected: no line. If a line shows, write it in the report.
8. A second start (V-5):
   1. Click `Overview`, then `Run`. While the run is in progress, open the Overview in a second tab.
      Expected: the text `A run is in progress.` with the link `Open run`, and no `Run` button.
   2. In window B, start a second run through the API. The token is in the address of window A (the 32 characters after `token=`):
      ```powershell
      $Token = '<token>'
      curl.exe -s -i -X POST -H "X-Smoker-Token: $Token" -H "Content-Type: application/json" -H "Origin: http://127.0.0.1:$Port" -d "{}" http://127.0.0.1:$Port/api/v1/sessions/p2-product/runs
      ```
      Expected: status 409 and the text `run: a run is in progress`. The session id in the path is `p2-product`. If your session has another name, use the id that the address of the Overview shows.
   3. Click `Stop run`, then `Stop`, and wait for `Stopped`.
9. A run from the command line (V-6, V-7). Do not use the keyboard or the mouse in the application windows:
   1. In window B, start the run:
      ```powershell
      Set-Location $Repo
      java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar
      ```
   2. In the browser, open `Runs` of the session and reload. Expected: the new run has the status `Running`. Click it.
      Expected: the live page. The rows change on the second screen (V-6). Write what shows.
   3. Wait until the run ends. Expected: the page shows the result. Window B prints the line `1 scenario(s), 0 failed. Report: ...`. The exit code (`$LASTEXITCODE`) is 0 for PASS or NO_GOLDEN.
   4. Start the command of step 9.1 again. When the live page shows the row `Running`, click `Stop run`, then `Stop` (V-7).
      Expected: window B ends the command with the exit code 1 (write it with `$LASTEXITCODE`), and the page shows `Stopped`.
10. Ctrl+C on `ui` during a run (V-8):
    1. In the browser, click `Overview`, then `Run`. Wait until the row `walk` shows `Running`.
    2. In window A, press Ctrl+C. Write whether `ui` ended at once.
    3. In window B, watch the application. Write whether the application windows closed, and how long it took.
    4. In window B, look at the run folder:
       ```powershell
       Get-ChildItem (Get-ChildItem $Session\runs | Sort-Object Name | Select-Object -Last 1).FullName
       Get-Content (Join-Path (Get-ChildItem $Session\runs | Sort-Object Name | Select-Object -Last 1).FullName cli-output.log)
       ```
       Expected from the design (not tested): the run ends as `run` ends after Ctrl+C, the application stops, and the folder has no `job-result.json`.
       If the application goes on, write that, and stop it with the script `docs\wp-09-windows-check.ps1 -Mode Stop`.
11. Check the token after a new start (V-9). `ui` ended in step 10. Keep a browser tab of the UI open from before (it holds the old token), or open one with the old link now.
    1. In window A, start `ui` again with `--no-open`, so that it opens no new link:
       ```powershell
       java -jar C:\tools\smoker-cli.jar ui --no-open --port <port of step 4> --home $Home11 --session $Session --agent C:\tools\smoker-agent.jar
       ```
       Expected: the first line is `ui: http://127.0.0.1:<port of step 4>/?token=<new token>`. Use the same port as in step 4, also when step 4 used `--port 0`: the old tab needs it.
    2. In the browser, reload the old tab now, before you open the new link. All tabs of this address share one stored token, so a tab that opens the new link replaces the old token for the other tabs too.
       Expected: the title `This page needs the link of the server` and the text `Start the ui command again, or copy the line that starts with "ui:" from its terminal.`
    3. Copy the new link from window A into the browser. Expected: the Overview. Click `Runs`.
       Expected, from the design (not tested): the run of step 10 has the status `No result`. Click it and write the text of the log.
12. Clean up and check (V-10):
    1. In window A, press Ctrl+C.
    2. In window B, check that no application JVM stays:
       ```powershell
       Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*-javaagent:*smoker-agent.jar=config=*' } | Select-Object ProcessId, CommandLine
       ```
       Expected: no line. Write each line that shows.
    3. In window B, check each `run.lock`. A process that holds the lock also has the file open, so an exclusive open fails while a process holds it:
       ```powershell
       Get-ChildItem $Session\runs -Directory | ForEach-Object {
         $f = Join-Path $_.FullName 'run.lock'
         if (Test-Path $f) {
           $n = $_.Name
           try { $s = [System.IO.File]::Open($f, 'Open', 'ReadWrite', 'None'); $s.Close(); "${n}: free" }
           catch { "${n}: HELD" }
         }
       }
       ```
       Expected: each run folder that has a `run.lock` shows `free`. Write each `HELD`. (Not tested on Windows: this open test.)
    4. In window B, look for the two error texts of the agent in the output files of all runs (V-11):
       ```powershell
       Get-ChildItem $Session\runs -Recurse -Filter 'app-output*.log' | Select-String -Pattern 'cannot write result', 'cannot write progress'
       ```
       Expected: no line. Write each line that shows, with the file name.
13. Optional (V-12). Do this step only when the PC has a JDK 21. Write "not done" in the report when it has none.
    The log tail shows only for a run without `job-result.json`. `Stop run` and a wrong `app` both write that file. So this step ends the child process of `ui` by force.
    1. In window B, set the path of the JDK 21 `java.exe`, for example `$Java21 = 'C:\Program Files\Java\jdk-21\bin\java.exe'`. Write the output of these commands:
       ```powershell
       & $Java21 -version
       & $Java21 -XshowSettings:properties -version 2>&1 | Select-String 'native.encoding', 'file.encoding'
       ```
    2. In window B, make a copy of the suite file and open the file. Put `-Dwp11=ü` and a space after `{agent} ` in the value of `app`. Save the file as UTF-8 without a BOM:
       ```powershell
       Copy-Item $Session\suite.json C:\smoke\wp11\suite.json.bak
       notepad $Session\suite.json
       ```
       If `app` has no `{agent}`, put the argument directly after the path of `java.exe`. If `native.encoding` is `Cp1254`, use `-Dwp11=üş`. Cp1252 has no `ş` and no `ı`.
    3. In window A, start `ui` with the JDK 21, with the port of step 4:
       ```powershell
       & '<path of the JDK 21 java.exe>' -jar C:\tools\smoker-cli.jar ui --no-open --port <port of step 4> --home $Home11 --session $Session --agent C:\tools\smoker-agent.jar
       ```
    4. In the browser, open the new link. Click `Overview`, then `Run`. Wait until the row `walk` shows `Running`.
    5. In window B, end the child process of `ui` by force:
       ```powershell
       $child = @(Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*smoker.cli.Main run --session*' })
       $child | Select-Object ProcessId, CommandLine
       $child | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
       ```
       Expected: one line. The application ends by itself. Write how long it took.
    6. In the browser, look at the page of the run. Expected: the title `No result`, and a log tail with a line that starts with `$` and has `-Dwp11=ü` (or `-Dwp11=üş`), without a replacement sign (`�`) and without `?` in its place.
    7. In window A, press Ctrl+C. In window B, put the suite file back:
       ```powershell
       Copy-Item C:\smoke\wp11\suite.json.bak $Session\suite.json -Force
       ```
    8. Do steps 12.2 to 12.4 again.

    Tested on macOS (2026-12-01, JDK 21, the demo, `native.encoding` `ISO8859-9`): after a kill of the child, the server gave the run `NO_RESULT` and the log tail with `wp11=üş`. The log file had the letters in ISO 8859-9, not in UTF-8. The demo ended within about 5 s of the kill.
    Not tested: this step on Windows, and the text in the browser.
14. Write `docs/wp-11-windows-report.md`. Use the structure of `docs/wp-10-windows-report.md`. It has these parts:
    - Date, and the commit (`git rev-parse --short HEAD`).
    - The environment: Windows version, PowerShell, Maven, the JDK of the build, the JRE 8 path and version, the browser and its version.
    - A table with the checks V-1 to V-12. Give the expected result, the actual result, and "Pass" or "Fail".
    - For each failed check: the first lines of the output, and the path `C:\smoke\wp11`.
    - "Not tested": Linux, a browser other than yours, a remote desktop (if you did not use one), and a build behind Nexus.
    Write in Simplified Technical English. Use short sentences, the active voice, and one term for one thing.
15. In `CLAUDE.md`, section "State on 2026-12-01 (WP-11)", write the result and a link to the report.
16. Give the table of step 14 to the person who asked for the check.

## Clean up

The check changes only `C:\smoke\wp11`, `$Repo\local\wp11-home`, `C:\tools`, and the build folders of the clone.
To remove the check:

```powershell
Remove-Item -Recurse -Force C:\smoke\wp11
Remove-Item -Recurse -Force $Repo\local\wp11-home
```

The session list in `%USERPROFILE%\.smoker` and each other folder that you used before do not change.
