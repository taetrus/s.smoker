# F-36 Windows test

Date: 2026-12-09. Commit: `ff1d636` (`master`, PR #63). Procedure: `docs/f-36-windows-check.md`.

N-1 to N-9 pass. The check had one scripted round through Rex. No result shows a defect of the tool.
Three expected results of the procedure did not agree with what the PC showed (findings 1 to 3). The procedure needs a correction for them.

## Method

Claude Code did the check from the Mac through Rex (host `pc-rex`). The owner was not at the PC. No browser was used and no input went to the desktop.

1. Rex runs in Session 0 (user `carloscarmen\karat`). `ui` and the product ran in Session 0 too. The attach call and `app connect` work when both processes are in the same session. The Swing windows of the product (JRE 8) ran in Session 0.
2. `ui` stayed alive in its own Rex tab (`powershell -NoExit`), started in `$Work` with `--home . --agent C:\tools\smoker-agent.jar --no-open --port 8765`. Its first line gave the token. At the end Ctrl+C ended it (`send-key ctrl+c`).
3. The clicks of the procedure were the requests that the buttons send: `POST /api/v1/sessions` (`New session`, `Add a present folder`), `POST .../runs` (`Run`), `POST .../record` (`Start recording`), `POST .../record/commands` (`addWaitFor`), `POST .../record/save`, `POST .../record/stop`, `POST .../app/start`, `POST /api/v1/app/close`, `GET /api/v1/app/processes`, `POST .../app/connect`, `POST /api/v1/app/disconnect`, `PUT /api/v1/sessions/{id}` (`Settings`, `buildDefault`).
   Each request had the header `X-Smoker-Token` and the own `Origin` (`http://127.0.0.1:8765`). The body was UTF-8 JSON, as in a browser.
4. The step "Click once in a window of the product" (step 7.2) was replaced by the recorder command `addWaitFor` (`#@ChatPanel.textPane`, `text`, `[\s\S]*`), as in the scripted round of WP-15. So the step is not a real click.
5. The product of step 8.4 was started by hand from a Rex tab (`java.exe -jar plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog` in the `workDir` of the suite, no `-javaagent`), pid 32552. The command line was read from `Win32_Process` before the connect.
6. The scripts and their logs were on the Mac. Each script wrote names with code points (`[char]0xC7` and so on) as in the procedure. The output of the scripts shows non-ASCII letters as `\uXXXX` where the console code page would change them.

## Environment

- OS: Windows 11 Pro, build 26300 (`10.0.26300`). Shell: PowerShell 5.1.26100.10068.
- Build: Maven 3.9.6 on JDK 25.0.1 (Eclipse Adoptium, `E:\Program Files\Eclipse Adoptium\jdk-25.0.1.8-hotspot`). `mvn -B package -DskipTests`: `BUILD SUCCESS` (40.6 s). `git log` head: `ff1d636`.
- Java of the tool (CLI, `ui`, the jobs, the `app` children): JDK 25.0.1 (`java` on the PATH).
- JRE 8 of the application: `C:\Program Files\Java\jdk1.8.0_341\bin\java.exe` (1.8.0_341).
- Application: `p2.product` of `p.osgi.ds`, started with `java.exe -jar plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar` (no launcher). No hardware simulator.
- Code page (N-1): `Get-WinSystemLocale` gives `en-US` (LCID 1033). `[Text.Encoding]::Default.CodePage` gives 1252. `sun.jnu.encoding` is `Cp1252`; `file.encoding` is `UTF-8` (JDK 25). The console of the scripts shows the OEM code page (437): `Ç` showed as U+255F in a console text.
- Characters outside ASCII in the user folder, the clone and `C:\tools`: none (`C:\Users\Karat`, `D:\Dev\s.smoker`, `C:\tools`).
- Suite `app` (before the check): `"C:\Program Files\Java\jdk1.8.0_341\bin\java.exe" {agent} -jar plugins\org.eclipse.osgi_3.23.0.v20250228-0640.jar -configuration configuration -consoleLog`. `workDir`: `D:\dev\p.osgi.ds\distribution\target\products\com.kk.pde.ds.product\win32\win32\x86_64`.
- Folders: home of `ui` `C:\smoke\f36\ev Çağrı Ö`, session `...\oturum Çağrı Ö`, ASCII session `C:\smoke\f36\ascii-session`, jar folder `C:\smoke\f36\jar ğ`. Each is a copy of `D:\Dev\s.smoker\local\p2-product` (not changed).
- Browser: none (see Method).

## Results

| Check | Expected result | Actual result | Result |
|---|---|---|---|
| N-1 | The code page, the JDK of the tool and the JRE of the application are known. | Code page 1252 (`en-US`), `sun.jnu.encoding` `Cp1252`. Tool: JDK 25.0.1. Application: JRE 8 `1.8.0_341`. Build `BUILD SUCCESS` at `ff1d636`. | Pass |
| N-2 | `ui --home C:\smoke\f36\ev-ğ` gives exit code 2 and text T-3, no stack trace. | Exit code 2. Text: `ui: --home is not a valid path: Illegal char <?> at index 16: C:\smoke\f36\ev-? Windows put "?" in the place of a character that the code page Cp1252 cannot carry. Go to the folder and give a relative path, or use --encoded-args.` No stack trace. No folder `ev-g` or `ev-?` was made. | Pass |
| N-3 | A session in `oturum Çağrı Ö`, `cd` to the home and `--home .`: `Run` gives PASS. The output has `configEncoded=`. | `POST /sessions` (`mode` `add`) gave 201; `sessions.json` has `C:\\smoke\\f36\\ev \u00C7a\u011Fr\u0131 \u00D6\\oturum \u00C7a\u011Fr\u0131 \u00D6` (UTF-8). `POST .../runs` gave run `20261209-120032`: PASS (`walk`, 4 steps, `applicationStarts` 1). `cli-output.log` has `-javaagent:C:\tools\smoker-agent.jar=configEncoded=C:\smoke\f36\ev %C3%87a%C4%9Fr%C4%B1 %C3%96\oturum %C3%87a%C4%9Fr%C4%B1 %C3%96\runs\20261209-120032\agent-1.cfg`. `job-result.json` status PASS. The end line of the log shows `?` for `ğ` and `ı` (finding 1). | Pass |
| N-4 | A recording with `Save` works. A run of it passes. | `POST .../record` (`newScenario` `f36-check`): 201, phase `ready` at once. `addWaitFor`: ok. `Save`: `saved` true, 1 step, 1 snapshot; files `f36-check.json`, `.golden.json`, `.lint.json` in `scenarios\`. `POST .../record/stop`: 202, ended after 5 polls. `record-result.json`: `{"exit": 0, "stopRequested": true, "forced": false}`. The product was gone (no `java.exe` of the product). Run `20261209-120110`: `f36-check` PASS, `walk` PASS. | Pass |
| N-5 | `Start`, a run in the running application and `Close` work. `Connect…`, a run and `Disconnect` work on a product that you started. | `POST .../app/start`: 202. `GET /app`: `running`, `started`, pid 40044. `app.json` `session` has the right letters (read as UTF-8). Run `20261209-120125`: PASS, `"application": "started"`, `"applicationStarts": 0` (in `suite-result.json`). `POST /app/close`: `none`, `app.json` gone, pid 40044 ended. By hand: pid 32552 (`/app/processes` listed only it). `POST .../app/connect`: `running`, `connected`, pid 32552. Run `20261209-120206`: PASS, `"application": "connected"`. `POST /app/disconnect`: `none`, `app.json` gone, pid 32552 alive and `Responding` true. `app.lock` free, `machine.lock` free. | Pass |
| N-6 | An agent jar in a folder with `ğ`: T-1 and no process. | 9.1 (plain `--agent "$Bad\smoker-agent.jar"`): exit code 2, `C:\smoke\f36\jar ?\smoker-agent.jar is not a path. Windows put "?" in the place of a character that the code page Cp1252 cannot carry. Go to the folder and give a relative path, or use --encoded-args.` Run folders of `ascii-session`: 20 before, 20 after. 9.2 (`--encoded-args`, `%C4%9F`): exit code 2, `run: the code page Cp1252 of this PC cannot carry the character U+11F in the path of the agent jar: C:\smoke\f36\jar ?\smoker-agent.jar. Put smoker-agent.jar in a folder with an ASCII path.` (the console shows `?` for `ğ`, finding 1). Run folders: 20 and 20. No new `java.exe`. 9.3 (the same case through the UI): not tested. | Pass |
| N-7 | A build folder with `ğ` and `{build}` in `app`: warning T-2. Record what the product does. | `-Df36.build={build}` after `{agent}`. `buildDefault` `C:\smoke\f36\build-ğ` saved with `PUT /sessions/p2-product-2` (200; `session.json` `build.default` has `\u011F`). The log has `warning: app: the code page Cp1252 of this PC cannot carry the character U+11F in "-Df36.build=C:\smoke\f36\build-?". A Java program gets another character in its place. Use workDir and a relative path.` The product started and `walk` gave PASS (run `20261209-120303`). The command line shows `-Df36.build=C:\smoke\f36\build-?`: the Java gets `?`. The product does not show the property. `job-result.json` `build` has the right path (`\u011F`). See finding 2 for the first, failed run. | Pass |
| N-8 | `--encoded-args run --session 'oturum %C3%87a%C4%9Fr%C4%B1 %C3%96' --home .` runs. | Exit code 0. `f36-check` PASS, `walk` PASS. New run folder `20261209-120316` in `$SesF\runs`. The log has `configEncoded=`. | Pass |
| N-9 | The ASCII session: `config=` in the output, same results as before. | Exit code 0, `walk` PASS. The line is `-javaagent:C:\tools\smoker-agent.jar=config=C:\smoke\f36\ascii-session\runs\20261209-120322\agent-1.cfg`. No `configEncoded=`. | Pass |

## Findings

No finding is a defect of the tool.

1. **A console text shows `?` for `ğ` and `ı`, and the code page 437 shows `Ç` as another letter.** The end line `Report: C:\smoke\f36\ev Ça?r? Ö\...\report.html` of a job, and the texts of N-6 (`jar ?`), have `?`. The end line of N-8 (the direct command) shows `Ç` as U+255F and `Ö` as U+2553 (OEM 437 against code page 1252 of the console pipe). The files and the pages show the right letters (`sessions.json`, `app.json`, `job-result.json`, `record-result.json`, the answers of the API). The design says this (section 14, "console texts and logs are in the console charset"). The expected result of step 6.3 ("no text has `?` in a path") and of step 9.2 (`ğ` in the text) is too strong for the console. Procedure correction: expect `?` for `ğ` and `ı` in console texts and logs.
2. **A product that you started by hand blocks the next run.** After N-5 the product of step 8.4 (pid 32552, port 8080) stayed alive. The first run of N-7 (`20261209-120240`) failed in all three starts with `startup FAIL` and `!ENTRY org.apache.felix.http.jetty 4 0` log hits, `applicationStarts` 3 (the port was in use). Claude Code ended the own pid 32552 (`Stop-Process`, after a check of its command line), and the second run passed. Step 8.5 of the procedure says "close the product with its own close button". In this round the close was missing (no desktop input). Not a defect of the tool: the check of the owner closes the product at step 8.5.
3. **The session id of a copy.** The copies of `p2.product` get the ids `p2-product` and `p2-product-2` (the name of the session file is `p2.product`). The request `PUT /sessions/f36-build` gave 404 because the id is not the name. Step 10.3 of the procedure does not need a change (the UI uses the id of the answer).
4. A copy of the session holds the runs of the old session. `keepRuns` is 20, so the number of folders in `runs\` stayed 20, and the new run replaced the oldest. The check of the run folder by count (steps 6.4, 9.1, 9.2) is valid only for 9.1 and 9.2 (no run was written: 20 and 20).
5. The session `D:\Dev\s.smoker\local\p2-product` was not changed. `git status` of the clone is clean.

## Clean up

- Ctrl+C on the `ui` tab ended `ui` (pid 38672). No `java.exe` stayed on the PC (`Win32_Process`: no `java.exe`, `javaw.exe` or `p2.exe`). Pids 38672 (`ui`), 40044 (started product) and 32552 (hand-started product) were not alive.
- `app.lock` and `machine.lock` of `$Work` opened with no sharing: both free. `app.json` did not exist. `wait\` was empty.
- `C:\smoke\f36` and the scripts folder `C:\smoke\f36s` were removed. The own Rex tabs were closed.

## Not tested

- The buttons and pages in a visible browser (all clicks were requests to the API), and a real click in the product during a recording (a `WAIT_FOR` step came from the command `addWaitFor`).
- The same case as N-6 through the UI (`409` with the text T-1): needs a `ui` that has the agent jar of `$Bad`. The unit tests `UiRunsTest` and `UiAppTest` cover it.
- Code page 1254, a Windows user with a name outside ASCII, a path with a surrogate pair, a launcher that is not `java.exe` (`p2.exe`), the Windows setting "Use Unicode UTF-8" (code page 65001), a JRE 8 as the Java of the tool.
- A product that runs in Session 1 (desktop of the owner): the tool and the product ran in Session 0.
