# WP-15 Windows test

Date: 2026-12-09. Commit: `ad85c5d` (branch `wp-15-running-application`, PR #62). Procedure: `docs/wp-15-windows-check.md`.

A-1 to A-13 pass. The check had two rounds: a scripted round (07:43 to 08:13, screen locked) and a click round (09:00 to 09:11, after the owner unlocked the screen).
The click round showed each button, question and busy text of the application line, a real click in the product during a recording, and the use of the product after `Disconnect` (step 11.2).
No result shows a defect of the tool. Two expected results of the procedure did not agree with the tool or with the product (findings 1 and 2); the procedure is corrected.
A-6, A-11 and A-13 are commands with no button, so only the scripted round showed them. The state `Ended` was not seen (finding 2).

## Method

Claude Code did the check from the Mac through Rex. The owner was not at the PC.

1. **Scripted round.** Rex operates as a Windows service, so each Rex command runs in Session 0 (user `carloscarmen\karat`, no desktop).
   `ui` and the product must run in the owner's session (Session 1), so Claude Code started them through the scheduled task `wp14-exec` (logon type interactive, user `Karat`).
   The task started `ui` in a new PowerShell window (`Start-Process powershell -NoExit`, output also to `C:\smoke\wp15\ui.out`). The task ended, and `ui` stayed.
   The task also started `p2.product` "by hand": the command of the suite without `{agent}`, in the `workDir` of the suite.
   The clicks of the pages were requests to the API of `ui` from Rex (the requests that the buttons send, with the token and the own `Origin`).
   The pictures of the pages came from a headless Chrome in Session 0. The pictures of the product came from `PrintWindow` in Session 1 (it works on a locked screen).
   The jobs (`run --session` and `run --session --wait`) ran from Rex in Session 0.
2. **Click round (09:00 to 09:11).** In the scripted round the screen was locked: each desktop screenshot (`CopyFromScreen`, 07:43 and 07:57) showed the lock screen. `LogonUI` (pid 37436) and `LockApp` (pid 31432) ran in Session 1. `query user` gave `Active` for `karat`, but the console showed the lock screen.
   A mouse message that the task posted to the product window (`WM_LBUTTONDOWN` on `Clear`) had no effect. Claude Code did not force input on the locked screen. The owner unlocked the screen at 08:59 and did not use the PC after that.
   Claude Code then clicked and typed on the desktop of the owner with real input through the task (`SetCursorPos`, `mouse_event`, `SendKeys`), as in WP-14. A desktop screenshot (1920 x 1080) followed each action, and Claude Code chose each click from the last screenshot.
   `ui` ran in Session 1 again (with `--no-open`); the owner's Chrome tab opened the workplace with the token. The product was started by hand again (pid 29632, the command of the suite without `{agent}`).
   One problem of the method: the console window of the task took the front in a long task, so three clicks and one typed text went into that console. Claude Code repeated these actions with the product window in front.
   In the scripted round, two inputs that need a person were replaced by an equal signal: Ctrl+C on `ui` (step 12.7) was `GenerateConsoleCtrlEvent` on the console of the `ui` window only, and the close button of the product (step 12.8) was `WM_CLOSE` to its windows.

## Environment

- OS: Windows 11 Pro, build 26300. Shell: PowerShell 5.1.26100.10068.
- Build: Maven 3.9.6 on JDK 25.0.1 (Eclipse Adoptium, `E:\Program Files\Eclipse Adoptium\jdk-25.0.1.8-hotspot`). The CLI, `ui` and the jobs ran on the same JDK 25.0.1 (A-1: 17 or later).
- JRE 8 of the application: `C:\Program Files\Java\jdk1.8.0_341\bin\java.exe` (1.8.0_341-b10).
- Application: `p2.product` of `p.osgi.ds` (`OSGi Chatbot` and `OSGi Clock`). No hardware simulator.
- Suite: `app` = `"C:\Program Files\Java\jdk1.8.0_341\bin\java.exe" {agent} -jar plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog`; `workDir` = `D:\dev\p.osgi.ds\distribution\target\products\com.kk.pde.ds.product\win32\win32\x86_64`. No `build`, no `before` or `after` command, no reset scenario, no `{build}`.
- Browser: Google Chrome 158.0.8127.108. `ui` opened a tab in the owner's Chrome (title `Sessions - s.smoker`); the headless pictures came from the same Chrome binary. One monitor, 1920 x 1080 (Session 1).
- `ui --home D:\dev\s.smoker\local\home --session D:\dev\s.smoker\local\p2-product --agent C:\tools\smoker-agent.jar`, port 8765.
- Code page for non-Unicode programs: `Get-WinSystemLocale` gives `en-US` (LCID 1033); `[Text.Encoding]::Default.CodePage` gives 1252 (OEM 437).
  `$HomeUi` (`D:\dev\s.smoker\local\home`), `$Session` (`D:\dev\s.smoker\local\p2-product`) and the user folder (`C:\Users\Karat`) have only ASCII letters. So this check does not test a folder name with other letters.

## Results

"Script" in the column Round means the scripted round. "Click" means the click round. Texts in quotes are the exact texts of the page.

| Check | Expected result | Actual result | Round | Result |
|---|---|---|---|---|
| A-1 | The build passes with Maven on JDK 17 or later. The Java of the tool is 17 or later. | `mvn -B package -DskipTests`: `BUILD SUCCESS` in 43 s, Maven on JDK 25.0.1. `java -version`: 25.0.1. Tests (Session 1, locked screen): `smoker-core` 191, `smoker-agent` 576 (without `RecorderToolbarFocusTest`, finding 6), `smoker-ui` 883 (Vitest, 61 files), `smoker-cli` 1228 (29 skipped), IT 27 (`SelfTestIT`, `BUILD SUCCESS`, 424 s). All pass. Click round: `RecorderToolbarFocusTest` alone (`mvn -B -pl smoker-agent -am test -Dtest=RecorderToolbarFocusTest`) gave 7 of 7 pass in 33 s, so the full agent count is 583. | Script and Click | Pass |
| A-2 | `ui` starts. The line shows `Not running` with `Start` and `Connect…`. | First line `ui: http://127.0.0.1:8765/?token=<32 hex>`. `GET /api/v1/app`: `available` true, `state` `none`. Without the token: 401. Picture: `Application ○ Not running`, buttons `Start` and `Connect…`. Click: the line `Application ○ Not running` with `Start` and `Connect…`. | Script and Click | Pass |
| A-3 | `Connect…` lists the hand-started `p2.product` and connects; the line shows `connected`. | `GET /api/v1/app/processes`: one row, pid 34444, name `plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog`. `POST .../app/connect` with the pid: 202, `running` after 0.6 s. Picture: `Running · connected 07:44 · pid 34444 · plugins\org.eclipse.osgi_… -consoleLog` with `Restart` and `Disconnect`; the name is the name of the row. `app.json`: `kind` `connected`, pid 34444, `pidStarted`, `java` `1.8.0_341`. `app list` in Session 1: only pid 34444 (not `ui`, not the tool). The product showed no new window (`PrintWindow`: the same two windows). The console of the product was not seen, so a warning was not seen. Click: `Connect…` opened the panel "Java processes of this user" with one row `29632 plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar …` and the buttons `Connect`, `Refresh`, `Cancel`. Select and `Connect` gave "Running · connected 09:01 · pid 29632 · plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog" with `Restart` and `Disconnect`; the top bar showed "In the running application". | Script and Click | Pass |
| A-4 | Two runs in the connected application give a result. The application stays open. | Runs `20261209-044532` and `20261209-044537`: `walk` PASS, each with the step `reset` and no `startup`. `job-result.json`: `"application": "connected"`, origin `ui`. `applicationStarts` 0 is in `suite-result.json` (finding 1). The run page shows `In the running application` in the top bar. pid 34444 lived. `Run details` was not opened (a fold in a headless picture). Click: `Run` showed no question and gave run `20261209-060155`, "Passed", steps `reset`, `s000`, `s001`, `s002`. `Run details` showed "Application: Running, connected" and "Application starts: 0". | Script and Click | Pass |
| A-5 | A recording in the connected application saves a scenario. The application stays open. | `POST .../record` with `newScenario` `wp15-check`: 201, phase `ready` after 1.1 s; the child had `--running`. The step came from the command `addWaitFor` (`@ChatPanel.textPane`, `text`), not from a click (see "Method"). `Save`: 200, 1 step, files `wp15-check.json`, `.golden.json`, `.lint.json`. `POST .../record/stop`: 202; `record-result.json`: `"left": true`, `"application": "connected"`, `"forced": false`, no `exit`. The line stayed `running`, `connected`, pid 34444. Click: `Record a scenario` showed the field `Name`, "1 to 64 letters, digits, - and _", "In the running application" and `Start recording`. The record page showed "Recording wp15-check ○ Paused In the running application". After `Record`, one real click on `Clear` in the product gave "s001 CLICK #@InputPanel.clearButton" and "Not saved". `Save` gave "Saved. 1 step, 1 golden." `End recording` asked "End the recording?" with "The application stays open."; after the confirm the page showed "Ended" and "The recording ended.", and the line stayed "Running · connected". `record-result.json`: `left` true, no `exit`. | Script and Click | Pass |
| A-6 | A fresh job gives exit code 3 while the application runs, and no run folder. | `run: the machine is busy: an application is running (D:\Dev\s.smoker\local\p2-product)`, exit code 3, 0 new folders. The UI has one session only, so the reason on `Run` of another session was not seen. | Script | Pass |
| A-7 | `Disconnect` leaves `p2.product` open. `app close` of a connected application refuses. | `POST /api/v1/app/disconnect`: 202, `none` after 0.6 s. `Test-Path app.json`: `False`; `app.lock` opened with no lock; pid 34444 lived with its two windows (`PrintWindow`). Connect again: 202. `app close` from Rex: `app: the application is connected. Use app disconnect.`, exit code 2, pid 34444 lived. `POST /api/v1/app/close` gave the same text as `lastError`. Click: `Disconnect` asked "Disconnect? The application stays open."; the confirm gave `Not running` with `Start` and `Connect…`, no `app.json`, pid 29632 alive. Step 11.2 (about one minute, real input): `Settings` opened its dialog, `Cancel` closed it, text typed into the input field showed, and the chat showed "Conversation cleared." from the recorded click. No window or toolbar of the tool stayed in the product. No difference from before the connection was seen. | Script and Click | Pass |
| A-8 | `Start` starts the application. Two runs pass. `Restart` gives a new pid, and a run passes. | `POST .../app/start`: `running` after 0.6 s, main window after 1.4 s (pid 35112). `app.json`: `kind` `started`, `pid`, `pidStarted`, `launcher` with start time, `agentJar`, `since`. Runs `20261209-044854`, `-044902`, `-044909` and three more in step 15: PASS, `"application": "started"`, `applicationStarts` 0. `Restart` of the started application: 2.1 s, pid 42912 became 40072, the old process ended. Ctrl+C on `ui` (step 12.7): `ui` ended, the product (pid 40072) lived; it has its own console host. A new `ui` showed `running`, `started`, pid 40072. Step 12.8: see finding 2. Click: `Start` showed "Starting…", then "Running · started here 09:09" with `Restart` and `Close` (pid 40908). `Restart` of a started application asked "Restart the application? The tool ends it and starts it again."; the confirm gave a new pid (25408 to 26788), and the old process ended. A `Run` in the started application passed (`20261209-060928`, `walk` and `wp15-check`, `"application": "started"`). The product window opened behind Chrome (finding 7). | Script and Click | Pass |
| A-9 | A job with `--wait` waits while the application runs. After `Close` it runs. | `run: the machine is busy; waiting at most 900 s`. The session detail listed the waiting job (`check job 1`, limit 900 s) about 1.4 s after the start of the job; the picture shows `1 run waits for this machine: p2.product, check job 1 (since 07:51).` `Close`: 1.9 s, the product ended. The job printed `run: the machine is free after 18 s`, ran a fresh application (`application starts: 1`, both scenarios PASS) and gave exit code 0. Then `app.json` was gone, `wait\` was empty, `app.lock` was free; the copy has origin `check job 1` and no `application`. The suite has no `after` command, so no proof of it. Click: `Close` asked "Close the application? The after commands run."; the confirm showed "Closing…" (the top bar "This machine is in use."), then `Not running`. The wait line with a job was seen only in the scripted round. | Script and Click | Pass |
| A-10 | `Restart` of a hand-started application ends that process and starts the product as the suite says. | Connected pid 34444 (started by the task, without the agent). `POST /api/v1/app/restart`: 2.2 s. pid 34444 ended. The new pid 42912 has `-javaagent:C:\tools\smoker-agent.jar=config=...\app\agent.cfg` in its command line; `app.json` `kind` `started`. Then a run passed (`20261209-044854`). The process list after it: `ui` and pid 42912 only. Click: after `Connect…` to pid 29632, `Restart` asked "End this application and start it with the tool?" and "The tool ends the process 29632, by force when it does not answer. Then it starts the application of the session." The confirm showed "Restarting…", then "Running · started here 09:08". pid 29632 ended; `app.json` `kind` `started`, pid 25408. | Script and Click | Pass |
| A-11 | The time of a run in the running application, against a fresh run. | See "Times". The running application saves about 1.0 s for each job of this suite. | Script | Pass (a measurement) |
| A-12 | `Close`, `Restart` and the force stop end the application and nothing else. | `processes-before.txt` had no Java process. After each `Close` and `Restart` only the application of the tool had gone; `ui` stayed (pid 41436, after step 12.7 pid 26800). `app close` with no application: `app: no running application`, exit code 0; the server answered 202 and the state stayed `none`. The force stop did not run (no stop needed it). Click: after each `Close` and `Restart` of the click round only the application of the tool had gone; after the end of `ui` no `java.exe` stayed (count 0). | Script and Click | Pass |
| A-13 | No application JVM, `app.lock` and `machine.lock` free, `app\` has no record. | After Ctrl+C on `ui` (console event): no `java.exe` on the PC (count 0). `Test-Path app.json`: `False`. `wait\` empty. `app.lock` and `machine.lock` opened with no lock. | Script | Pass |

## Times

- Step 12.1 (`Start` to the main window of the product): 1.4 s (`running` after 0.6 s). The task measured it from the request, not from a click.
- Step 13.3 (`Close`): 1.9 s from the request to the state `none`. The job started its fresh application 2.0 s after the request. A `Close` of the product with no window (after finding 2) took 1.7 s.
- `Restart`: 2.2 s (connected, pid 34444) and 2.1 s (started).
- Step 15 (suite `walk` and `wp15-check`):

  | Kind | Job time (`job-result.json`) | Wall time |
  |---|---|---|
  | Running application, runs from the UI | 2.98 s, 2.92 s, 3.28 s: average 3.06 s | 4.1 s each, request to `job-result.json` |
  | Fresh job, `run --session` from Rex | 4.16 s, 3.96 s, 4.05 s: average 4.06 s | 5.82 s, 5.58 s, 5.68 s: average 5.69 s (`Measure-Command`) |

  The difference is 1.0 s for each job (job time). `p2.product` starts in about 1.4 s, so the gain is small for this product. The fresh jobs ran in Session 0, the running application in Session 1.

## Findings

No finding is a defect of the tool.

1. **Procedure, step 8.3:** the procedure expects `"applicationStarts": 0` in `job-result.json`. `job-result.json` has no field `applicationStarts`; a fresh run of 2026-12-07 has none too. The value is in `suite-result.json` (`"applicationStarts": 0` in each run in the running application). Correct the procedure.
2. **Procedure, step 12.8, and the product:** `WM_CLOSE` to the window `OSGi Chatbot` closed that window; the window `OSGi Clock` and the JVM stayed. `WM_CLOSE` to `OSGi Clock` closed it; the JVM (pid 40072) still lived after 20 s, with no window. The line stayed `Running · started here`, which is correct: the process lives and holds `app.lock`.
   So the state `Ended` and its button `Clean up` were not seen on Windows. The cause is the product: it does not stop Equinox when its windows close (WP-05). `Close` of the tool then ended the JVM in 1.7 s. Correct the procedure for `p2.product`.
3. **Session 0 cannot see the application.** `app list` from Rex (Session 0, same user `karat`, same `TEMP`) printed no line; in Session 1 it printed pid 34444. The server in Session 1 lists and connects as expected. So a pipeline that runs as a service cannot `app connect` to an application on the desktop. The jobs of A-6 and A-9 do not need the attach API, and they passed from Session 0.
4. **Paths in `app.json`.** `session` in `app.json` is `D:\Dev\s.smoker\local\p2-product` (the case of the folder on the disk), and the text of A-6 names this path. `ui` and `sessions.json` use `D:\dev\...`. The server matched the record to the session `p2-product` (`own` true, the session name in the state). No effect was seen.
5. The suite has no reset scenario. Each run in the running application had a `reset` step (`reset between scenarios`, PASS, 0.4 s), and `walk` passed in all runs.
6. **`mvn -B verify` on a locked screen.** The first full build failed in `RecorderToolbarFocusTest` only (6 of its tests; Windows only; it uses real `Robot` input, which does not reach a locked desktop). The same head passed in the Windows CI (run 48221648032). The second build left out this class; a third build ran the IT alone. Not a defect of WP-15. In the click round (screen unlocked) the class alone passed: 7 of 7.
7. **The window of a started product opens behind Chrome.** After `Start` and `Restart` from the page, the windows of `p2.product` did not come in front of Chrome (Windows gives the front to the window of the user's last input). The field setup has the product always on top, so this is probably no problem there (not tested).

## Clean up

- `ui` ended with the console event Ctrl+C (pid 26800). Claude Code closed its own two PowerShell windows of `ui` (pids 32640 and 32408) by their pids. The tool ended each application that it started; the hand-started process 34444 ended through `Restart` (A-10). No process was ended with `taskkill`.
- The session folder was put back from `C:\smoke\wp15\backup`: 249 files, no difference in name or hash. `$HomeUi\app` was deleted. The undo slots of `p2-product` were put back from the copy of the home folder made before the check.
- `C:\smoke\task.ps1` was put back (same hash as the copy `C:\smoke\wp15\task.ps1.orig`).
- The new jars stay in `C:\tools`; the old jars are in `C:\smoke\wp15\tools-old`. The clone stays on `wp-15-running-application` (ad85c5d), with no change. The logs, scripts and pictures stay in `C:\smoke\wp15` (the pictures in `shots\`). The files of the WP-15 spike in `C:\smoke\wp15` were not deleted, so the procedure step that deletes the folder was not done.
- Click round: `ui` (pid 20884) ended with the console event Ctrl+C; Claude Code closed its own shell window (pid 37484). The tool ended each application of the click round (`Restart`, `Close`). The same checks gave the same result: no `java.exe` (count 0), no `app.json`, `wait\` empty, `app.lock` and `machine.lock` free, the session put back (249 files, 0 differences), `task.ps1` put back (same hash).
- The tab that `ui` opened in the owner's Chrome stays open. The scheduled task `wp14-exec` belongs to the owner.

## Not tested

- The state `Ended` and its button `Clean up` on Windows (finding 2).
- A real Ctrl+C key in the console of `ui` (the scripted round sent the same console event), and the real close button of the product (the scripted round sent `WM_CLOSE`).
- The wait line of a waiting job in a visible browser (only in a headless picture), and `Run` while a job waits.
- The force stop, a stop call without an agent jar, a connection to a process that answers for another pid (unit tests on macOS only).
- A warning of the product at the first connection (its console was not seen; Java 8 prints none).
- The application line of another session, and `Run` of another session with the reason `An application of the session "<name>" is running.` (one session only).
- `before` and `after` commands of the suite (the suite has none).
- A folder name with letters outside ASCII (code page 1252, all paths ASCII).
- Two monitors with the product always on top (one monitor, 1920 x 1080).
- A runner that operates as a Windows service with the running application (finding 3), a real GitLab runner, an application on Java 21, a native launcher that starts the JVM as a child, Linux, a browser other than Chrome.
