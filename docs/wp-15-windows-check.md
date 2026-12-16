# WP-15 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks WP-15 (the running application) on the pilot application `p2.product`.
You start `p2.product` by hand, connect to it in the UI, run and record in it, and disconnect. Then the tool starts it, restarts it and closes it.
Then you write the test report `docs/wp-15-windows-report.md`.

This check is the last point of the completion criterion of the design (`docs/superpowers/specs/2026-12-08-wp-15-running-application-design.md`, sections 14.4 and 14.5).
Do it after the jobs `default` and `locale-tr-jre8` of the Windows workflow pass on the pull request of WP-15, and after the audit.
Status of this procedure: a scripted round and a click round ran on 2026-12-09 (`docs/wp-15-windows-report.md`). Steps 8.3 and 12.8 are corrected after that check.

## What the check proves

| Check | What | Where |
|---|---|---|
| A-1 | The build passes on Windows with Maven on JDK 17 or later. The Java of the tool is a JDK 17 or later. | steps 2 and 3 |
| A-2 | `ui` starts. The application line shows `Not running` with `Start` and `Connect…`. | steps 5 and 6 |
| A-3 | `Connect…` lists `p2.product` that you started by hand, and connects. The line shows `connected`. | step 7 |
| A-4 | Two runs in the connected application give a result. The application stays open. | step 8 |
| A-5 | A recording in the connected application saves a scenario. The application stays open. | step 9 |
| A-6 | A fresh job gives exit code 3 while the application runs. It makes no run folder. | step 10 |
| A-7 | `Disconnect` leaves `p2.product` open, and it looks and works as before. `app close` of a connected application refuses. | step 11 |
| A-8 | `Start` starts the application. Two runs pass. `Restart` gives a new process id, and a run passes. | step 12 |
| A-9 | A job with `--wait` waits while the application runs. After `Close` it runs. | step 13 |
| A-10 | `Restart` of an application that you started by hand ends your process and starts the product as the suite says. | step 14 |
| A-11 | The time of a run in the running application, against a fresh run. | step 15 |
| A-12 | `Close`, `Restart` and the force stop end the application and nothing else. | steps 12 to 14 and 16 |
| A-13 | At the end, no application JVM stays, `app.lock` and `machine.lock` are free and `app\` has no record. | step 17 |

## Windows and variables

You use three PowerShell windows (Windows PowerShell 5.1). A variable of one window does not exist in another window.

| Window | Use | Steps |
|---|---|---|
| A | build, then `ui` (the command keeps the window busy until Ctrl+C) | 1 to 5, 17 |
| B | commands while `ui` runs | 6 to 17 |
| C | the job that waits | 13 |

Put the browser (Chrome) on the second monitor. The application runs full screen and always on top on the first monitor.

## Rules

- Do the steps in the given order.
- Use your desktop session. Do not run the steps as a service.
- **Rex ends the process tree of a command.** `ui` must stay in an open window (window A) for the whole check. Do not start `ui` or an `app` command through Rex or through a scheduled task.
  A started application is a child of a command that ends. If a terminal or a service ends its whole process tree, the application ends too.
- The check uses your session `$Repo\local\p2-product` and your session list `$Repo\local\home`. Step 3 makes a copy of the session first. The section "Clean up" puts it back.
- `ui` and each command use the same home folder, `$HomeUi`. Give `--home $HomeUi` to each `app`, `run` and `record` command.
- Do not change files in `D:\dev\p.osgi.ds`. Do not change files in `C:\smoke` other than `C:\smoke\wp15`.
- The Java of the tool is a JDK 17 or later. The application runs on the JRE 8 of the product. The `app` commands refuse a JRE as the Java of the tool.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `C:\smoke\wp15` and `$Session\runs`.
- In PowerShell 5.1, put each `-D` argument in quotes. Write each inner quote of a command text as `\"`, and enclose the value in single quotes.
- Never end a process by hand with `taskkill /T` for this check, except in the section "Clean up".

## Procedure

1. In window A, set the variables, go to your clone, and get the branch. Change `$Repo` to the folder of your clone.
   Use `master` instead of the branch when WP-15 is merged.
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   $HomeUi = "$Repo\local\home"
   Set-Location $Repo
   git fetch origin
   git checkout wp-15-running-application
   git pull
   git log --oneline -3
   ```
2. In window A, build the jars and copy them to `C:\tools`:
   ```powershell
   mvn -B package -DskipTests
   New-Item -ItemType Directory -Force C:\tools | Out-Null
   Copy-Item $Repo\smoker-agent\target\smoker-agent.jar, $Repo\smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS` (A-1). Write the JDK version of Maven in the report.
3. Check the Java of the tool and make a backup of the session.
   1. In window A:
      ```powershell
      java -version
      Remove-Item -Recurse -Force C:\smoke\wp15 -ErrorAction SilentlyContinue
      New-Item -ItemType Directory -Force C:\smoke\wp15 | Out-Null
      Copy-Item -Recurse $Session C:\smoke\wp15\backup
      Get-Content $Session\session.json
      Get-Content $Session\suite.json
      ```
      Expected: the Java version is 17 or later (A-1). Write the Java version, and the values of `app` and `workDir` of the suite, in the report.
   2. Make a list of the processes of your user before the check. You use it in steps 12 to 14 and 16 (A-12):
      ```powershell
      Get-CimInstance Win32_Process | Where-Object { $_.Name -in 'java.exe','javaw.exe','p2.exe' } | Select-Object ProcessId, Name, CommandLine | Format-List | Out-File C:\smoke\wp15\processes-before.txt
      Get-Content C:\smoke\wp15\processes-before.txt
      ```
      Close each Java process of the product that you do not need. Write the file in the report.
4. Do not change the suite. If the suite has the token `{build}`, `session.json` must have a default build (`build.default`), else the `app` commands give exit code 2.
   Write the command of `app` in the suite. You start the application by hand with the same command **without** the token `{agent}` (no `-javaagent` option).
   Example: the suite has `"app": "\"D:\\apps\\p2\\p2.exe\" -vmargs {agent}"`. You start `D:\apps\p2\p2.exe` without `-vmargs`. Keep the working folder of the suite (`workDir`).
5. In window A, start the UI with the agent jar. The window stays busy until you press Ctrl+C:
   ```powershell
   java -jar C:\tools\smoker-cli.jar ui --home $HomeUi --session $Session --agent C:\tools\smoker-agent.jar
   ```
   Expected: the first line is `ui: http://127.0.0.1:8765/?token=<token>`. The browser opens.
   If the browser does not open, copy the complete address, with the token, into a browser on the second monitor.
   If the port 8765 is in use, add `--port 0` and use the address that the command prints.
6. In window B, set the variables. In the browser, open the session `p2.product` (A-2).
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   $HomeUi = "$Repo\local\home"
   ```
   Expected: the application line `Application` shows `Not running` with the buttons `Start` and `Connect…`. Write what you see.
   If it shows `Not available: the tool needs a JDK, not a JRE.`, the Java of `ui` is a JRE: stop and write this in the report.
7. A connection (A-3).
   1. Start `p2.product` by hand (step 4). Wait until its main window shows.
   2. In the browser, click `Connect…`.
      Expected: a panel with the Java processes of your user. One row (process id and name) shows `p2.product`. The names of the rows come from the JVM; `p2.product` shows a name such as `plugins\org.eclipse.osgi_… -configuration configuration -consoleLog`.
      Write the list. Write the process id of `p2.product`.
   3. Select the row of `p2.product`. If the panel has the select `Build of this application`, select a build. Click `Connect`.
      Expected: the busy text `Connecting…`, then the line `Running · connected <time> · pid <n> · <name>` with the buttons `Restart` and `Disconnect`. The product shows no new window.
      `<name>` is the JVM name that the list of step 7.2 showed for the row (not the text `p2.product`). Write the line and compare the name with the row.
   4. In window B:
      ```powershell
      Get-Content $HomeUi\app\app.json
      java -jar C:\tools\smoker-cli.jar app list --home $HomeUi
      ```
      Expected: `app.json` has `"kind": "connected"`, the process id of step 7.2, and the Java version of the product (1.8.0_…). `app list` does not list `ui` or the tool.
      Java 21 applications print a warning at the first connection; the product runs on Java 8 and prints none. Write whether the product printed a warning.
8. Two runs in the connected application (A-4).
   1. In the browser, click `Run`. The top bar shows `In the running application` in place of the build select.
      Expected: the run starts with a `reset` step, in place of a `startup` step. The run ends with a result. Write the statuses. A first run of scenarios with no golden gives NO_GOLDEN: use `approve` in the UI.
   2. Click `Run` again. Expected: the same statuses as the first run (PASS after the approve). The product stays open and shows the base state of its reset scenario.
   3. In window B:
      ```powershell
      Get-ChildItem $Session\runs | Sort-Object Name | Select-Object -Last 2 | ForEach-Object { Get-Content "$($_.FullName)\job-result.json" | Select-String 'application','origin'; Get-Content "$($_.FullName)\suite-result.json" | Select-String 'applicationStarts' }
      ```
      Expected: `"application": "connected"` in `job-result.json` and `"applicationStarts": 0` in `suite-result.json`, in both runs. `job-result.json` has no field `applicationStarts`.
   4. Open `Run details` of the last run. Expected: the row `Application` shows `Running, connected`. A failed scenario would show the note `ran in a running application`.
9. A recording in the connected application (A-5).
   1. In the browser, click `Scenarios`, then `Record a scenario`. Type `wp15-check` and click `Start recording`.
      Expected: the record page shows `The application resets…`, then the bar with `Record`. The product does not start again.
   2. Click once in a window of the product. Expected: a step shows in the list. Click `Save`. Expected: `Saved.`
   3. Click `End recording`. The question reads `End the recording?` and has the sentence `The application stays open.`. Confirm.
      Expected: the product stays open. The line shows `Running · connected`.
   4. In window B:
      ```powershell
      Get-Content $Session\record\record-result.json
      ```
      Expected: `"left": true`, and no `exit`.
10. A fresh job while the application runs (A-6). In window B:
    ```powershell
    $Before = (Get-ChildItem $Session\runs).Count
    java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar --home $HomeUi
    $LASTEXITCODE
    (Get-ChildItem $Session\runs).Count - $Before
    ```
    Expected: the text `run: the machine is busy: an application is running (<session folder>)`, the exit code `3`, and `0` new folders. Write the output.
    In the browser, look at `Run` of another session, if you have one. Expected: `Run` is disabled with the reason `An application of the session "<name>" is running.`
11. Disconnect (A-7).
    1. In the browser, click `Disconnect`. Expected: the question `Disconnect? The application stays open.`. Confirm.
       Expected: the busy text `Disconnecting…`, then the line `Not running`. The product stays open.
    2. Use the product by hand for one minute: open and close its windows, and use its functions. Expected: it looks and works as before the connection. Write each difference, such as a window, a toolbar or a delay.
    3. In window B:
       ```powershell
       Test-Path $HomeUi\app\app.json
       $f = [IO.File]::Open("$HomeUi\app\app.lock", 'Open', 'ReadWrite', 'None'); $f.Close()
       Get-CimInstance Win32_Process -Filter "ProcessId=<process id of step 7.2>" | Select-Object ProcessId, Name
       ```
       Expected: `False` (no `app.json`), no error from the last but one command (`app.lock` is free), and the process of the product still lives.
    4. Connect again (step 7) and test the refusal of `app close` for a connected application:
       ```powershell
       java -jar C:\tools\smoker-cli.jar app close --home $HomeUi
       $LASTEXITCODE
       Get-CimInstance Win32_Process -Filter "ProcessId=<process id of step 7.2>" | Select-Object ProcessId, Name
       ```
       Expected: `app: the application is connected. Use app disconnect.`, the exit code `2`, and the process of the product lives. Then click `Disconnect` in the browser again.
    5. Close `p2.product` by hand (its own close button).
12. `Start`, runs and `Restart` (A-8, A-12).
    1. In the browser, click `Start`. Expected: the busy text `Starting…`, then `Running · started here <time>`. The product starts with its window, and no `startup` step runs. Write the time from the click to the window of the product.
    2. In window B, write the record, and make a list of the processes:
       ```powershell
       Get-Content $HomeUi\app\app.json
       Get-Content $HomeUi\app\app-output.log -TotalCount 20
       Get-CimInstance Win32_Process | Where-Object { $_.Name -in 'java.exe','javaw.exe','p2.exe' } | Select-Object ProcessId, Name, CommandLine | Format-List | Out-File C:\smoke\wp15\processes-started.txt
       ```
       Expected: `"kind": "started"` with a `pid`, a `pidStarted` (the start time of that process), a `launcher` with a start time, `agentJar` and `since`. Write the `pid`. A connected record (step 7.4) has `pidStarted` too.
    3. Click `Run` two times. Expected: two results with `"application": "started"` and `"applicationStarts": 0`. The product stays open.
    4. Click `Restart`. The question reads `Restart the application? The tool ends it and starts it again.`. Confirm.
       Expected: the busy text `Restarting…`, the old process ends, a new product starts, and the line shows `Running · started here <time>`. The `pid` in `app.json` differs from step 12.2.
    5. Click `Run`. Expected: a result as before.
    6. Make a list of the processes again and compare it with `processes-before.txt` (A-12):
       ```powershell
       Get-CimInstance Win32_Process | Where-Object { $_.Name -in 'java.exe','javaw.exe','p2.exe' } | Select-Object ProcessId, Name, CommandLine | Format-List | Out-File C:\smoke\wp15\processes-restarted.txt
       Get-Content C:\smoke\wp15\processes-restarted.txt
       ```
       Expected: the old product process of step 12.2 is gone. The process of the new product is there. Each other process of `processes-before.txt` is still there. Write each process that is gone.
    7. Ctrl+C on `ui` while the application lives (A-8; spec 20 did not confirm this on Windows). In window A, press Ctrl+C. In window B, write whether the process of the product lives:
       ```powershell
       Get-CimInstance Win32_Process -Filter "ProcessId=<the pid in app.json now>" | Select-Object ProcessId, Name
       ```
       Expected: the product process lives (a console event on Windows can reach each process of the console: write it if the product ended). Start `ui` again as in step 5. Expected: the line shows `Running · started here <time>` (or `Ended` when the product ended). If the product ended, the line `Ended` is the correct state; click `Clean up` and `Start` again.
    8. Close the product with its own close button. Expected within a few seconds: the line shows `Ended · started here <time>` with the button `Clean up` (no question). Click `Clean up`. Expected: the line shows `Not running`, and `Test-Path $HomeUi\app\app.json` gives `False`. Then click `Start` again, so that step 13 has a running application.
       Note for `p2.product` (seen on 2026-12-09): the product keeps its JVM after all its windows close (also the window `OSGi Clock`). Then the line stays `Running · started here <time>`, which is correct, because the process lives and holds `app.lock`. `Ended` does not show. Click `Close` to end the application, then `Start`.
13. A job that waits, and `Close` (A-9).
    1. In window C, start a job that waits. The command keeps the window busy:
       ```powershell
       $Repo = 'D:\dev\s.smoker'
       $Session = "$Repo\local\p2-product"
       $HomeUi = "$Repo\local\home"
       java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar --home $HomeUi --wait 900 --origin 'check job 1' --copy-to C:\smoke\wp15\copy1
       ```
       Expected: the text `run: the machine is busy; waiting at most 900 s`. The command does not end.
    2. In the browser, look at the workplace. Expected within a few seconds: the line `1 run waits for this machine: p2.product, check job 1, … (since <time>).` Write how long the line takes to show.
    3. Click `Close`. The question reads `Close the application? The after commands run.`. Confirm.
       Expected: the busy text `Closing…`, the product closes, and the line shows `Not running`. Write the time of the close.
    4. In window C: the job prints `run: the machine is free after <n> s` and runs a fresh application. Wait until it ends. Write the exit code (`$LASTEXITCODE`).
    5. In window B:
       ```powershell
       Test-Path $HomeUi\app\app.json
       Get-ChildItem $HomeUi\wait
       Get-Content C:\smoke\wp15\copy1\job-result.json | Select-String 'origin','application'
       $f = [IO.File]::Open("$HomeUi\app\app.lock", 'Open', 'ReadWrite', 'None'); $f.Close()
       ```
       Expected: `False`, an empty folder `wait`, `origin` is `check job 1`, no `application` field (a fresh job), and no error from the last command.
       The `after` commands of the suite ran after the `Close`: write the proof (a marker file or a log line of your suite, if it has one).
14. `Restart` of an application that you started by hand (A-10, A-12).
    1. Start `p2.product` by hand (step 4). Connect to it (step 7). Write its process id: the process of the owner.
    2. Click `Restart`. The question for a connected application reads `End this application and start it with the tool? The tool ends the process <pid>, by force when it does not answer. Then it starts the application of the session.`
       Confirm.
    3. Expected: the process of the owner ends. The tool starts the product as the suite says (the `before` commands run). The line shows `Running · started here <time>`, with a new `pid`.
       In window B:
       ```powershell
       Get-Content $HomeUi\app\app.json
       Get-CimInstance Win32_Process -Filter "ProcessId=<process id of step 14.1>" | Select-Object ProcessId, Name
       ```
       Expected: `"kind": "started"`, and no process with the id of step 14.1.
    4. Make a list of the processes and compare it with `processes-before.txt`, as in step 12.6. Expected: only the old product process is gone, and the new product process is there.
    5. Click `Run`. Expected: a result.
    6. Click `Close`. Expected: the product closes.
15. The time of a run (A-11). Do this with the same session and the same scenarios.
    1. Start the application with `Start`. Click `Run` three times. Write the time of each run (the `Run details` show the start and the end, or use the console time of the CLI).
       In the running application the `startup` step is gone, so the time covers the reset step and the scenarios.
    2. Click `Close`. Start three fresh jobs in window B, one after the other:
       ```powershell
       1..3 | ForEach-Object { Measure-Command { java -jar C:\tools\smoker-cli.jar run --session $Session --agent C:\tools\smoker-agent.jar --home $HomeUi } | Select-Object TotalSeconds }
       ```
       Write the three times. In the report, give the two averages and the difference. There is no expected value: this check measures.
16. The force stop (A-12). The tool uses the force stop only when the stop call does not end the application. You cannot cause this on the product without a tool. So check the rules that a person can see:
    1. With no running application, click `Close` or run in window B:
       ```powershell
       java -jar C:\tools\smoker-cli.jar app close --home $HomeUi --agent C:\tools\smoker-agent.jar
       $LASTEXITCODE
       ```
       Expected: `app: no running application` and exit code `0`. No process ends.
    2. Compare the list of the processes now with `processes-before.txt`. Expected: the same processes, except the ones that you started or ended on purpose. `ui` (window A) is there.
    3. Write in the report: no process other than the application of the tool (and the product processes of steps 12 and 14) ended during the check. The tool never ends process 1, its own process or an ancestor of its own process (a test shows this on macOS; on Windows this is not tested).
    4. The refusals that you cannot cause on the product: a stop call that cannot be made (a missing agent jar), a connection to a process that answers for another process id, and a force stop of a process that is not the recorded one. The unit tests cover them on macOS. They are not checked here (write "not checked" in the report).
17. Clean up and check (A-13).
    1. In window A, press Ctrl+C.
    2. In window B:
       ```powershell
       Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*smoker-agent.jar=config=*' -or $_.CommandLine -like '*run --session*' -or $_.CommandLine -like '*record --session*' -or $_.CommandLine -like '* app *' } | Select-Object ProcessId, CommandLine
       Test-Path $HomeUi\app\app.json
       Get-ChildItem $HomeUi\wait
       $f = [IO.File]::Open("$HomeUi\app\app.lock", 'Open', 'ReadWrite', 'None'); $f.Close()
       $f = [IO.File]::Open("$HomeUi\machine.lock", 'Open', 'ReadWrite', 'None'); $f.Close()
       ```
       Expected: no process, `False`, an empty folder `wait`, and no error from the last two commands.
18. Write `docs/wp-15-windows-report.md`. Use the structure of `docs/wp-14-windows-report.md`. It has these parts:
    - Date, and the commit (`git rev-parse --short HEAD`).
    - The environment: Windows version, PowerShell, Maven, the JDK of the build and of the tool, the JRE 8 path and version, the browser and its version, the two monitors.
    - The code page for non-Unicode programs (`Get-WinSystemLocale` and `[Text.Encoding]::Default.CodePage`), and whether `$HomeUi`, `$Session` or the user folder has a letter outside ASCII. Since F-36 the tool sends each path to a child process and to the agent in an ASCII form, but the agent jar path still needs a code page that carries it (README "Paths with characters outside ASCII"; the check is `docs/f-36-windows-check.md`).
    - A table with the checks A-1 to A-13. Give the expected result, the actual result, and "Pass" or "Fail".
    - The times of step 12.1, step 13.3 and step 15.
    - For each failed check: the first lines of the output, and the paths `$Session\runs`, `$HomeUi\app` and `C:\smoke\wp15`.
    - "Not tested": a runner that operates as a Windows service (Session 0), a real GitLab runner, an application on Java 21 (its warning), a native launcher that starts the JVM as a child, Linux, a browser other than Chrome.
    Write in Simplified Technical English. Use short sentences, the active voice, and one term for one thing.
19. In `docs/history.md`, section "State on 2026-12-08 (WP-15)", write the result and a link to the report. If all checks pass, change WP-15 from "code complete" to "complete" in `CLAUDE.md`, `docs/development-plan.md` and `README.md`.

## Clean up

The check changes `$Session` (`session.json` is not changed, but `record`, `runs`, the scenario `wp15-check`, its golden and lint files and the goldens that you approved), `$Repo\local\home` (`machine.lock`, `wait`, `undo`, `app`), `C:\smoke\wp15`, `C:\tools`, and the build folders of the clone.
To put the session back as it was in step 3 (`ui` must not run, and no run or recording may be in progress):

```powershell
Remove-Item -Recurse -Force $Session
Copy-Item -Recurse C:\smoke\wp15\backup $Session
Remove-Item -Recurse -Force $HomeUi\undo\p2-product -ErrorAction SilentlyContinue
Remove-Item -Recurse -Force $HomeUi\app -ErrorAction SilentlyContinue
Remove-Item -Recurse -Force C:\smoke\wp15
```

The undo folder of the session has the id of the session in the list. If the address of the workplace shows another id than `p2-product`, use that id.
If a product process stays after the check, close it with its own close button. If it does not close, use the Task Manager. Do not use a tree stop on a process that you did not start.
