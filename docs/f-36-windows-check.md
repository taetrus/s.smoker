# F-36 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks F-36 (paths with characters outside ASCII, R-86 and R-87) on the pilot application `p2.product`.
Then you write the test report `docs/f-36-windows-report.md`.

Status of this procedure: done on 2026-12-09 as a scripted round through Rex (`docs/f-36-windows-report.md`); the owner accepted it. Steps 6.3 and 9.2 are corrected after that check.
Design: `docs/superpowers/specs/2026-12-09-f-36-non-ascii-paths-windows-design.md` (sections 7, 8 and 9.5). README section "Paths with characters outside ASCII".
Decision Q-6 of the owner: a folder `C:\...\Çağrı Ö` is enough. You do not need a Windows user with such a name.

## What the check proves

| Check | What | Where |
|---|---|---|
| N-1 | The code page, the JDK of the tool and the JRE of the application are known. | step 4 |
| N-2 | An option with `ğ` on the command line gives exit code 2 and the text T-3. | step 5 |
| N-3 | In a session in a folder `Çağrı Ö`, with `cd` and `--home .`, `Run` gives the same result as the ASCII session. The output has `configEncoded=`. | step 6 |
| N-4 | A recording with `Save` in that session works, and a run of it passes. | step 7 |
| N-5 | `Start`, a run in the running application and `Close` work. `Connect…`, a run and `Disconnect` work on a product that you started. | step 8 |
| N-6 | An agent jar in a folder with `ğ` gives the text T-1 and starts no process. | step 9 |
| N-7 | A build folder with `ğ` and `{build}` in `app` gives the warning T-2. You record what `p2.product` does. | step 10 |
| N-8 | A command line with `--encoded-args` runs. | step 11 |
| N-9 | The ASCII session has `config=` in the output and the same results as before. | step 12 |

## Windows and variables

You use two PowerShell windows (Windows PowerShell 5.1). A variable of one window does not exist in another window.

| Window | Use | Steps |
|---|---|---|
| A | build, then `ui` (the command keeps the window busy until Ctrl+C) | 1 to 3, 6 to 10 |
| B | commands while `ui` runs | 3 to 12 |

Put the browser (Chrome) on the second monitor. The application runs on the first monitor.

## Rules

- Do the steps in the given order. Use your desktop session. Do not run the steps as a service.
- **Rex ends the process tree of a command.** `ui` must stay in an open window (window A). Do not start `ui` or an `app` command through Rex or through a scheduled task.
- Write each name outside ASCII in PowerShell as code points, as in step 2. A script file or a typed `ğ` can change with the code page of the console.
- The jars stay in `C:\tools` (an ASCII path). This is a rule of the check: the tool cannot carry a jar path that the code page cannot carry (README, limits that stay).
- Do not change files in `D:\dev\p.osgi.ds`. Do not change files in `C:\smoke` other than `C:\smoke\f36`.
- Your session `$Repo\local\p2-product` stays as it is. Each step uses a copy of it in `C:\smoke\f36`.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `C:\smoke\f36`.
- In PowerShell 5.1, put each `-D` argument in quotes. Write each inner quote of a command text as `\"`, and enclose the value in single quotes.
- Never end a process by hand with `taskkill /T` for this check, except in the section "Clean up". Never end a process that you did not start.

## Procedure

1. In window A, set the variables, go to your clone, and get the branch. Use `master` instead of the branch when F-36 is merged.
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   Set-Location $Repo
   git fetch origin
   git checkout f-36-non-ascii-paths
   git pull
   git log --oneline -3
   mvn -B package -DskipTests
   New-Item -ItemType Directory -Force C:\tools | Out-Null
   Copy-Item $Repo\smoker-agent\target\smoker-agent.jar, $Repo\smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS`. Write the commit.
2. Make the folders. Each name outside ASCII has code points: `Ç` is 0xC7, `ğ` is 0x11F, `ı` is 0x131, `Ö` is 0xD6, `Š` is 0x160. In window A:
   ```powershell
   $Name = "$([char]0xC7)a$([char]0x11F)r$([char]0x131) $([char]0xD6)"
   $Work = "C:\smoke\f36\ev $Name"
   $SesF = "$Work\oturum $Name"
   $Bad = "C:\smoke\f36\jar $([char]0x11F)"
   $SesA = 'C:\smoke\f36\ascii-session'
   Remove-Item -Recurse -Force C:\smoke\f36 -ErrorAction SilentlyContinue
   New-Item -ItemType Directory -Force $Work, $Bad | Out-Null
   Copy-Item -Recurse $Session C:\smoke\f36\backup
   Copy-Item -Recurse $Session $SesF
   Copy-Item -Recurse $Session $SesA
   Copy-Item C:\tools\smoker-agent.jar $Bad\smoker-agent.jar
   $Name; $Work; $SesF
   ```
   Expected: the three lines show the names with `Ç`, `ğ`, `ı` and `Ö` (if the console shows `?`, that is the console font, not the tool). `$Work` is the home folder of `ui`. `$SesF` and `$SesA` (an ASCII folder) are copies of your session.
3. Set the variables of window B:
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   $Name = "$([char]0xC7)a$([char]0x11F)r$([char]0x131) $([char]0xD6)"
   $Work = "C:\smoke\f36\ev $Name"
   $SesF = "$Work\oturum $Name"
   $Bad = "C:\smoke\f36\jar $([char]0x11F)"
   $SesA = 'C:\smoke\f36\ascii-session'
   ```
4. Write the facts of this PC (N-1). In window B:
   ```powershell
   Get-WinSystemLocale
   [Text.Encoding]::Default.CodePage
   java -XshowSettings:properties -version 2>&1 | Select-String 'java.version|sun.jnu.encoding|file.encoding|java.home'
   Get-Content $Session\suite.json
   ```
   Expected: the output shows the code page (1252 is the code page of the PC of the earlier checks), and the JDK 17 or later of the tool. Write the values.
   Write the `app` command of the suite, and the JRE of the application (the JRE 8 of the product). Write whether the user folder, the clone and `C:\tools` have a character outside ASCII.
5. An option with a character outside the code page (N-2). In window B:
   ```powershell
   $Out = "C:\smoke\f36\ev-$([char]0x11F)"
   java -jar C:\tools\smoker-cli.jar ui --home $Out --no-open --port 0
   $LASTEXITCODE
   ```
   Expected: the exit code `2` and a text that starts with `ui: --home is not a valid path:` (the part after it comes from Java) and ends with `Windows put "?" in the place of a character that the code page Cp1252 cannot carry. Go to the folder and give a relative path, or use --encoded-args.` (T-3). The text has no stack trace. Write the text.
   If the code page of this PC carries `ğ` (code page 1254), `ui` starts and prints its address. Press Ctrl+C and write this in the report. Then use a letter that the code page cannot carry, for example `$([char]0x4E2D)`, in `$Out`, and repeat the step.
6. Work in the folder `$Work` (N-3).
   1. In window A, `cd` to the home folder and start `ui` with a relative home. Add no `--session`: the folder of the session has characters that a command line would lose.
      ```powershell
      Set-Location $Work
      java -jar C:\tools\smoker-cli.jar ui --home . --agent C:\tools\smoker-agent.jar
      ```
      Expected: the first line is `ui: http://127.0.0.1:8765/?token=<token>`. The browser opens. If the port 8765 is in use, add `--port 0`.
   2. In window B, copy the folder path of the session to the clipboard:
      ```powershell
      Set-Clipboard $SesF
      ```
      In the browser, click `New session`, the tab `Add a present folder`, paste the path (Ctrl+V), and click the button. Expected: the session shows in the list with the name of your session and the folder `...\oturum Çağrı Ö`.
   3. Open the session. Click `Run` and wait for the result.
      Expected: the run ends with the same statuses as a run of `$Session` before (PASS, or NO_GOLDEN when the copy has no golden: then use `Approve` and run again). The application starts. A console line (for example `Report: ...`) can show `?` for `ğ` and `ı`, because the console uses the code page; the files and the page show the right letters.
   4. In window B:
      ```powershell
      $Run = Get-ChildItem $SesF\runs | Sort-Object Name | Select-Object -Last 1
      Select-String -Path "$($Run.FullName)\cli-output.log" -Pattern 'configEncoded=' | Select-Object -First 2
      Get-Content "$($Run.FullName)\job-result.json" | Select-String 'status'
      Get-Content $Work\sessions.json
      ```
      Expected: the log has a line with `configEncoded=` and a `%C3%87` or `%C4%9F` in the path. `job-result.json` has the same status as the first run. `sessions.json` has the path with the right letters.
      Write the lines.
7. A recording in that session (N-4).
   1. In the browser, click `Record a scenario`, type `f36-check` and click `Start recording`. Expected: the record page shows the bar with `Record`, and the product starts.
   2. Click once in a window of the product. Expected: a step shows in the list. Click `Save`. Expected: `Saved.`
   3. Click `End recording` and confirm. Expected: the recording ends and the product closes (it started with the recording).
   4. Click `Run`. Expected: `f36-check` shows in the result with the status of the first run (NO_GOLDEN, then PASS after `Approve` and a second `Run`).
      In window B: `Get-Content $SesF\record\record-result.json`. Expected: no `exit` text with an error.
8. The running application (N-5).
   1. In the browser, click `Start`. Expected: `Starting…`, then `Running · started here <time>`. Write the time.
   2. Click `Run`. Expected: a result with the status of step 6, and `"applicationStarts": 0` in `suite-result.json` (as in the check of WP-15, step 8.3). The product stays open.
   3. Click `Close` and confirm. Expected: the line shows `Not running`, and `Test-Path $Work\app\app.json` gives `False`.
   4. Start `p2.product` by hand, without `-javaagent` (as in step 4 of `docs/wp-15-windows-check.md`). Click `Connect…`, select its row and click `Connect`. Expected: `Running · connected <time> · pid <n> · <name>`.
   5. Click `Run`. Expected: a result with `"application": "connected"`. Click `Disconnect` and confirm. Expected: `Not running`, the product stays open and works. Close the product with its own close button.
   6. In window B: `Get-ChildItem $Work\app`. Expected: no `app.json` and no `app.lock` that is held (`app.lock` can exist and is free).
9. The agent jar in a folder with `ğ` (N-6). In window B:
   1. A plain command line loses `ğ` in the option (the code page cannot carry it):
      ```powershell
      Set-Location $Work
      java -jar C:\tools\smoker-cli.jar run --session $SesA --agent "$Bad\smoker-agent.jar" --home .
      $LASTEXITCODE
      ```
      Expected: the exit code `2` and this text on one line (T-3, the tool runs on JDK 25 or another JDK 17 or later, so the launcher gives `?` for `ğ`):
      ```
      C:\smoke\f36\jar ?\smoker-agent.jar is not a path. Windows put "?" in the place of a character that the code page Cp1252 cannot carry. Go to the folder and give a relative path, or use --encoded-args.
      ```
      The code page name can differ on your PC (step 4). The text is not T-1: the tool cannot see `ğ` here. The text is not a stack trace. The run folder that the command makes is removed again, so `(Get-ChildItem $SesA\runs).Count` does not change. Write the text that you see. (On a JRE 8 as the Java of the tool the launcher gives `g`, and the text differs: not the case on this PC.)
   2. `--encoded-args` carries `ğ` (`%C4%9F`) to the tool, so the tool can test the jar path:
      ```powershell
      java -jar C:\tools\smoker-cli.jar --encoded-args run --session C:\smoke\f36\ascii-session --agent "C:\smoke\f36\jar %C4%9F\smoker-agent.jar" --home .
      $LASTEXITCODE
      (Get-ChildItem $SesA\runs -ErrorAction SilentlyContinue).Count
      ```
      Expected: the exit code `2` and the text `run: the code page Cp1252 of this PC cannot carry the character U+11F in the path of the agent jar: C:\smoke\f36\jar ğ\smoker-agent.jar. Put smoker-agent.jar in a folder with an ASCII path.` (T-1). In the console, `ğ` in the path can show as `?`: the tool writes the text in the code page of the console. The run folder count did not change: no process started.
   3. The same case through the UI (`409` with the same text) needs a `ui` that has the agent jar of `$Bad`, and a command line cannot give it. The unit tests `UiRunsTest` and `UiAppTest` cover it. Write "not tested on this PC".
10. A build folder with `ğ` and `{build}` in `app` (N-7).
    1. Make a second copy of the session and a build folder:
       ```powershell
       $SesB = "$Work\build-session"
       $BuildF = "C:\smoke\f36\build-$([char]0x11F)"
       New-Item -ItemType Directory -Force $BuildF | Out-Null
       Copy-Item -Recurse $Session $SesB
       Get-Content $SesB\suite.json
       ```
    2. In `$SesB\suite.json`, add `-Df36.build={build}` to the `app` command after `-vmargs` and before `{agent}`. Example: `"app": "\"D:\\apps\\p2\\p2.exe\" -vmargs -Df36.build={build} {agent}"`. Keep the other words of your command. The build folder name has no blank, so the word stays one word.
       Write the old and the new `app` text.
    3. Add the session in the UI as in step 6.2 (the path is `$SesB`). Open `Settings` of the session, write `$BuildF` in `Default build folder` and save. Click `Run`.
       Expected: the run starts. The output (`cli-output.log` of the run, or the console of `ui`) has the warning `warning: app: the code page Cp1252 of this PC cannot carry the character U+11F in "-Df36.build=C:\smoke\f36\build-ğ". A Java program gets another character in its place. Use workDir and a relative path.` (T-2).
       Write what `p2.product` does: it starts or it fails. Write the value of the property if the product shows it (the Java gets `g` or `?` for `ğ`).
       ```powershell
       Get-ChildItem $SesB\runs | Sort-Object Name | Select-Object -Last 1 | ForEach-Object { Select-String -Path "$($_.FullName)\cli-output.log" -Pattern 'warning:' }
       ```
11. `--encoded-args` on a command line (N-8). In window B:
    ```powershell
    Set-Location $Work
    $EncSes = 'oturum %C3%87a%C4%9Fr%C4%B1 %C3%96'
    java -jar C:\tools\smoker-cli.jar --encoded-args run --session $EncSes --agent C:\tools\smoker-agent.jar --home .
    $LASTEXITCODE
    ```
    Expected: the exit code is 0 (all PASS) or 1 (a status that differs from the golden: write it). The text has no `?` in a path. A run folder with the new run id shows in `Get-ChildItem "$SesF\runs"`.
12. The ASCII session (N-9). In window B:
    ```powershell
    Set-Location C:\smoke\f36
    java -jar C:\tools\smoker-cli.jar run --session $SesA --agent C:\tools\smoker-agent.jar --home C:\smoke\f36\ascii-home 2>&1 | Tee-Object C:\smoke\f36\ascii-run.txt
    $LASTEXITCODE
    Select-String -Path C:\smoke\f36\ascii-run.txt -Pattern 'config=|configEncoded=' | Select-Object -First 3
    ```
    Expected: the exit code and the statuses equal those of your session before F-36. The line has `config=` and no `configEncoded=` (the same text as before the change). Write the lines.
    A direct command of the CLI writes no `cli-output.log` (only the server writes it into the run folder, as in step 6.4), so the check reads the console output in `ascii-run.txt`.
    If the output does not show the agent option, use `Get-CimInstance Win32_Process` during the run, as in the earlier checks, and look for `smoker-agent.jar=config=`.
13. Write `docs/f-36-windows-report.md`. Use the structure of `docs/wp-15-windows-report.md`. It has these parts:
    - Date, and the commit (`git rev-parse --short HEAD`).
    - The environment: Windows version, PowerShell, Maven, the JDK of the build and of the tool, the JRE 8 path and version, the browser, the code page (step 4).
    - A table with the checks N-1 to N-9. Give the expected result, the actual result, and "Pass" or "Fail".
    - For each failed check: the first lines of the output and the paths `$SesF\runs`, `$Work\app` and `C:\smoke\f36`.
    - "Not tested": code page 1254, a Windows user with a name outside ASCII, a path with a surrogate pair, a jar in a folder with `ğ` through the UI, a launcher that is not `java.exe`, the Windows setting "Use Unicode UTF-8".
    Write in Simplified Technical English. Use short sentences, the active voice, and one term for one thing.
14. In `docs/history.md`, section "State on 2026-12-09 (F-36)", write the result and a link to the report. If all checks pass, change F-36 from "code complete" to "complete" in `CLAUDE.md`, `docs/development-plan.md` (item 12 and the row F-36) and the README.

## Clean up

The check writes only in `C:\smoke\f36`, `C:\tools` and the build folders of the clone. Your session `$Repo\local\p2-product` and `$Repo\local\home` are not changed.
If a product process stays after the check, close it with its own close button. If it does not close, use the Task Manager. Do not use a tree stop on a process that you did not start.

1. In window A, press Ctrl+C (`ui` ends).
2. In window B:
   ```powershell
   Get-CimInstance Win32_Process | Where-Object { $_.Name -in 'java.exe','javaw.exe','p2.exe' } | Select-Object ProcessId, Name, CommandLine | Format-List
   ```
   Expected: no process of this check. Close each product that you started with its own close button.
3. When you wrote the report, remove the folder:
   ```powershell
   Remove-Item -Recurse -Force C:\smoke\f36
   ```
