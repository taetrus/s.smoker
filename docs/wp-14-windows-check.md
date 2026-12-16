# WP-14 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks WP-14 (one shared machine for people and pipelines) on the pilot application `p2.product`.
Window B plays the pipeline job. You record in the UI while the job waits. Then you write the test report `docs/wp-14-windows-report.md`.

This check is the last point of the completion criterion of the design (`docs/superpowers/specs/2026-12-06-wp-14-shared-machine-design.md`, sections 14.4 and 14.5).
Do it after the jobs `default` and `locale-tr-jre8` of the Windows workflow pass on the pull request of WP-14.
Status of this procedure: not done. Nobody ran it on Windows. The commands are not tested on Windows.

## What the check proves

| Check | What | Where |
|---|---|---|
| Z-1 | The build passes on Windows with Maven on JDK 17 or later. | step 2 |
| Z-2 | `ui` starts. `Settings` shows the two build fields. A build select shows next to `Run`. | steps 4 and 5 |
| Z-3 | A recording holds the machine. A job without `--wait` gives exit code 3 and makes no run folder. | step 7 |
| Z-4 | A job with `--wait` shows in the UI within 5 s as a wait line, with its origin. | step 8 |
| Z-5 | After `End recording`, the job runs with the default build. Its result has the origin and the build. | step 9 |
| Z-6 | The folder of `--copy-to` has `junit.xml`, `report.html` and `job-result.json`, and no `run.lock`. | step 9 |
| Z-7 | You choose the second build in the UI and run it. The application of that build starts. | step 10 |
| Z-8 | The run list shows the origin and the build of each run. | step 11 |
| Z-9 | During a run, `Run` is not available and the page says why. A job with `--wait 1` gives exit code 3 after 1 s or more. | step 12 |
| Z-10 | You stop the run of a job in the UI. The job ends with exit code 1. | step 13 |
| Z-11 | `--copy-to` skips a Windows junction in the run folder. | step 14 |
| Z-12 | At the end, no application JVM stays, `machine.lock` is free and `wait\` is empty. | step 15 |

## Windows and variables

You use three PowerShell windows (Windows PowerShell 5.1). A variable of one window does not exist in another window.

| Window | Use | Steps |
|---|---|---|
| A | build, then `ui` (the command keeps the window busy until Ctrl+C) | 1 to 4, 15 |
| B | the job, and commands while `ui` runs | 5 to 15 |
| C | commands while the job of window B waits | 8.3 |

Put the browser (Chrome) on the second monitor. The application runs full screen and always on top on the first monitor.

## Rules

- Do the steps in the given order.
- Use your desktop session. Do not run the steps as a service.
- The check uses your session `$Repo\local\p2-product` and your session list `$Repo\local\home`. Step 3 makes a copy of the session first. The section "Clean up" puts it back.
- `ui` and the job use the same home folder, `$HomeUi`. Give `--home $HomeUi` to each job command.
- Do not change files in `D:\dev\p.osgi.ds`. Do not change files in `C:\smoke` other than `C:\smoke\wp14`.
- Maven runs on JDK 17 or later. The application runs on the JRE 8 of the product.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `C:\smoke\wp14` and `$Session\runs`.
- In PowerShell 5.1, put each `-D` argument in quotes. Write each inner quote of a command text as `\"`, and enclose the value in single quotes.

## Procedure

1. In window A, set the variables, go to your clone, and get the branch. Change `$Repo` to the folder of your clone.
   Use `master` instead of the branch when WP-14 is merged.
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   $HomeUi = "$Repo\local\home"
   Set-Location $Repo
   git fetch origin
   git checkout wp-14-shared-machine
   git pull
   git log --oneline -3
   ```
2. In window A, build the jars and copy them to `C:\tools`:
   ```powershell
   mvn -B package -DskipTests
   New-Item -ItemType Directory -Force C:\tools | Out-Null
   Copy-Item $Repo\smoker-agent\target\smoker-agent.jar, $Repo\smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS` (Z-1). Write the JDK version of Maven in the report.
3. Make two builds of the product and change the session.
   1. Make a backup of the session:
      ```powershell
      Remove-Item -Recurse -Force C:\smoke\wp14 -ErrorAction SilentlyContinue
      New-Item -ItemType Directory -Force C:\smoke\wp14 | Out-Null
      Copy-Item -Recurse $Session C:\smoke\wp14\backup
      Get-Content $Session\session.json
      Get-Content $Session\suite.json
      ```
      Write the values of `app` and `workDir` in the report. You need them for the clean-up.
   2. Make two copies of the installed product folder. `current` is the default build. `4711` is a build of the list.
      Use the folder that the `app` command of the suite starts. Change `<product folder>` to that folder.
      ```powershell
      New-Item -ItemType Directory -Force C:\smoke\wp14\apps, C:\smoke\wp14\builds | Out-Null
      Copy-Item -Recurse '<product folder>' C:\smoke\wp14\apps\current
      Copy-Item -Recurse '<product folder>' C:\smoke\wp14\builds\4711
      ```
      Make a visible difference in `4711` so that you can see which build runs, for example a changed title in a file of the product, or a different log folder. Write what you changed.
   3. In `$Session\suite.json`, replace the path of the product folder with the token `{build}` in `app` and in `workDir`.
      Example: `"app": "\"{build}\\p2.exe\" -vmargs {agent}"` and `"workDir": "{build}"`. Write each quote of the path as in the old value.
      Do the same in each `command` of `before`, `reset` and `after`, and in each `agentConfig.log` value, when they name the product folder.
   4. In `$Session\session.json`, add the field `build`:
      ```json
      "build": { "default": "C:\\smoke\\wp14\\apps\\current", "dir": "C:\\smoke\\wp14\\builds" }
      ```
4. In window A, start the UI with the agent jar. The window stays busy until you press Ctrl+C:
   ```powershell
   java -jar C:\tools\smoker-cli.jar ui --home $HomeUi --session $Session --agent C:\tools\smoker-agent.jar
   ```
   Expected: the first line is `ui: http://127.0.0.1:8765/?token=<token>`. The browser opens.
   If the browser does not open, copy the complete address, with the token, into a browser on the second monitor.
   If the port 8765 is in use, add `--port 0` and use the address that the command prints.
5. In the browser, open the session `p2.product` (Z-2).
   1. Open `Settings`. Expected: the fields `Default build folder` and `Folder of builds` have the two paths of step 3.4.
   2. Look at the top bar. Expected: a select `Build` before `Run`. The first option is `current (default)`, then `4711`.
   3. Write the options that show.
6. In window B, set the variables:
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   $HomeUi = "$Repo\local\home"
   ```
7. A busy machine (Z-3).
   1. In the browser, click `Scenarios`, then `Record a scenario`. Type `wp14-check` and click `Start recording`.
      Expected: the record page. Wait until the bar with `Record` shows. The application is open.
      Do not end the recording before step 9. `End recording` asks a question before it ends the recording.
   2. In window B, start a job without `--wait`:
      ```powershell
      java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar --home $HomeUi
      $LASTEXITCODE
      Get-ChildItem $Session\runs
      ```
      Expected: the text `run: the machine is busy`, the exit code `3`, and no new folder in `runs`.
      Write the output.
8. A job that waits (Z-4).
   1. In window B, start the job. The command keeps the window busy:
      ```powershell
      java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar --home $HomeUi --wait 900 --origin 'check job 1' --copy-to C:\smoke\wp14\copy1
      ```
      Expected: the text `run: the machine is busy; waiting at most 900 s`.
   2. In the browser, look at the record page and at the workplace of the session.
      Expected within 5 s: the line `1 run waits for this machine: p2.product, check job 1, current (since <time>).` Write how long the line takes to show.
      Open the workplace in a second tab if the page does not change. Write whether you had to load the page again.
   3. Open a third PowerShell window (window C). Set the variable and look at the wait files:
      ```powershell
      $Repo = 'D:\dev\s.smoker'
      $HomeUi = "$Repo\local\home"
      Get-ChildItem "$HomeUi\wait"
      ```
      Use the same value of `$Repo` as in step 1.
      Expected: one `wait-<8 characters>.json` and one `.lock` in that folder. Write the names.
9. The job runs (Z-5, Z-6).
   1. In the application, click once in a window of the application. In the browser, click `Save`, then `End recording`.
      The page asks `End the recording and stop the application?`. Click `End recording` in the question.
      If the page shows `End without save`, the save did not go through. Click `Cancel`, click `Save` again, and write this in the report.
      Expected: the application closes. In window B, the job prints `run: the machine is free after <n> s` and runs. The application of `current` starts.
   2. Wait until the job ends. Write the exit code (`$LASTEXITCODE`).
   3. In window B:
      ```powershell
      Get-Content C:\smoke\wp14\copy1\job-result.json | Select-String 'origin','build'
      Get-ChildItem -Force C:\smoke\wp14\copy1
      Get-ChildItem "$HomeUi\wait"
      ```
      Expected: `origin` is `check job 1` and `build` is `C:\smoke\wp14\apps\current`. The folder has `junit.xml`, `report.html` and `job-result.json`, and has no `run.lock`. The folder `wait` is empty.
10. A run of the second build (Z-7).
    1. In the browser, select `4711` in the select `Build` and click `Run`. Wait for the result.
    2. Expected: the application of `4711` starts (you see your change of step 3.2). The run has a result.
    3. In window B:
       ```powershell
       Get-ChildItem $Session\runs | Sort-Object Name | Select-Object -Last 1 | ForEach-Object { Get-Content "$($_.FullName)\job-result.json" | Select-String 'origin','build' }
       ```
       Expected: `origin` is `ui` and `build` is `C:\smoke\wp14\builds\4711`.
11. The run list (Z-8). In the browser, open `Runs`.
    Expected: each run shows its origin and the folder name of its build. The run of step 9 shows `check job 1` and `current`. The run of step 10 shows `UI` and `4711`. Open the details of one run: the rows `Origin` and `Build` show the full path.
12. A run in progress (Z-9).
    1. In the browser, click `Run`. While the application runs, look at the top bar. Expected: `Run` is not available.
    2. In window B, start a job with a short limit:
       ```powershell
       java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar --home $HomeUi --wait 1
       $LASTEXITCODE
       ```
       Expected: `run: the machine is busy`, the exit code `3` and a time of 1 s or more. Write the output.
    3. Wait until the run ends.
13. Stop the run of a job (Z-10).
    1. In window B, start a job:
       ```powershell
       java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar --home $HomeUi --origin 'check job 2'
       ```
    2. In the browser, open the live run. Click `Stop run`, then confirm.
       Expected: the application stops. The job ends with the exit code `1`. Write the exit code and the text in the job output.
14. A junction (Z-11). `--copy-to` copies only the folder of the new run. So you make the folder of the new run before the job, with a junction in it.
    A job with `--run-id` uses a run folder again when the folder has no `job-result.json`.
    1. In window B, make the run folder and the junction. The run id is in UTC, as the tool makes it:
       ```powershell
       $Id = (Get-Date).ToUniversalTime().ToString('yyyyMMdd-HHmmss')
       $Run = "$Session\runs\$Id"
       New-Item -ItemType Directory -Force $Run | Out-Null
       New-Item -ItemType Directory -Force C:\smoke\wp14\junction-target | Out-Null
       Set-Content C:\smoke\wp14\junction-target\target.txt 'target'
       cmd /c mklink /J "$Run\jlink" C:\smoke\wp14\junction-target
       ```
       Expected: `Junction created for ...`.
    2. Run the job in that folder, with a copy:
       ```powershell
       java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar --home $HomeUi --run-id $Id --copy-to C:\smoke\wp14\copy2
       $LASTEXITCODE
       Get-ChildItem -Force C:\smoke\wp14\copy2
       Get-ChildItem -Recurse -Force C:\smoke\wp14\copy2 | Where-Object { $_.Name -in 'jlink','target.txt' }
       Get-ChildItem C:\smoke\wp14\junction-target
       ```
       Expected: the copy has `job-result.json`. The last but one command shows nothing: the copy has no `jlink` and no `target.txt`.
       The last command shows `target.txt`: the job did not change the target. Write what the copy has.
    3. Remove the junction. This command does not remove the target: `cmd /c rmdir "$Run\jlink"`.
15. Clean up and check (Z-12).
    1. In window A, press Ctrl+C.
    2. In window B, check that no application JVM and no `run --session` process stays, and that the lock is free:
       ```powershell
       Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*smoker-agent.jar=config=*' -or $_.CommandLine -like '*run --session*' -or $_.CommandLine -like '*record --session*' } | Select-Object ProcessId, CommandLine
       Get-ChildItem "$HomeUi\wait"
       $f = [IO.File]::Open("$HomeUi\machine.lock", 'Open', 'ReadWrite', 'None'); $f.Close()
       ```
       Expected: no process, an empty folder `wait`, and no error from the last command (the file `machine.lock` is not locked). Write each line that shows.
16. Write `docs/wp-14-windows-report.md`. Use the structure of `docs/wp-13-windows-report.md`. It has these parts:
    - Date, and the commit (`git rev-parse --short HEAD`).
    - The environment: Windows version, PowerShell, Maven, the JDK of the build, the JRE 8 path and version, the browser and its version, the two monitors.
    - A table with the checks Z-1 to Z-12. Give the expected result, the actual result, and "Pass" or "Fail".
    - For each failed check: the first lines of the output, and the paths `$Session\runs` and `C:\smoke\wp14`.
    - "Not tested": a runner that operates as a Windows service (Session 0), a real GitLab runner, a build folder on a network drive, Linux, a browser other than Chrome.
    Write in Simplified Technical English. Use short sentences, the active voice, and one term for one thing.
17. In `docs/history.md`, section "State on 2026-12-06 (WP-14)", write the result and a link to the report.

## Clean up

The check changes `$Session` (`session.json`, `suite.json`, `record`, `runs`, the lint file of `wp14-check`), `$Repo\local\home` (`machine.lock`, `wait`, `undo`), `C:\smoke\wp14`, `C:\tools`, and the build folders of the clone.
To put the session back as it was in step 3 (`ui` must not run, and no run or recording may be in progress):

```powershell
Remove-Item -Recurse -Force $Session
Copy-Item -Recurse C:\smoke\wp14\backup $Session
Remove-Item -Recurse -Force $HomeUi\undo\p2-product -ErrorAction SilentlyContinue
Remove-Item -Recurse -Force C:\smoke\wp14
```

The undo folder of the session has the id of the session in the list. If the address of the workplace shows another id than `p2-product`, use that id.
