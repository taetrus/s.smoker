# WP-11 Windows test

Date: 2026-12-01. Commit: `9a3983d` (`master`, PR #38). Procedure: `docs/wp-11-windows-check.md`.

V-1 to V-7 and V-9 to V-11 passed. V-8 did not give the result that the procedure expected: Ctrl+C on `ui` does not end the run on Windows (finding F-31). The owner accepted this behavior on 2026-12-01. V-12 passed with a JDK 25, not with a JDK 21.
Claude Code did the steps from a Mac through Rex, in the desktop session of the owner. Then the owner clicked `Run` and `Stop run` on the Windows PC. See "Runs of the owner".

## Environment

- OS: Windows 11 Pro 10.0.26300. Shell: PowerShell 5.1.26100.10068. Session 1 (console).
- Build: Maven 3.9.6, JDK 25.0.1 (Eclipse Adoptium), `-DskipTests`. The CLI and `ui` ran on the same JDK.
- JRE 8: `C:\Program Files\Java\jdk1.8.0_341\bin\java.exe` (1.8.0_341).
- Browser: Chrome 158.0.8127.88. Application: `p2.product` of `p.osgi.ds`. No hardware simulator.

## Results

| Check | Expected result | Actual result | Result |
|---|---|---|---|
| V-1 | Build passes, jars of the same build | `BUILD SUCCESS`. The jars in `C:\tools` are equal to the build. | Pass |
| V-2 | Link with token, browser opens, token state without it | `ui: http://127.0.0.1:8765/?token=<32 hex>`. Chrome opened with the title `Sessions - s.smoker`. A browser profile without a token showed the title `This page needs the link of the server` and the text of the procedure. The address bar had no token after the page opened. | Pass |
| V-3 | Live page, rows change without a reload | `Starting…`, `Running · scenario 1 of 1 · 0:00`, `application start`, `step 1 of 3` to `step 3 of 3`, `Finishing…`, then the result page. No reload (a mark on the page stayed). Two runs: PASS, 3 s and 4 s. Folder with `job-result.json`, `run.lock`, `cli-output.log`, no `job-progress.json`. | Pass |
| V-4 | Question, stop, `Stopped`, no JVM | `Stop this run?` with `Stop` and `Continue`. `Continue`: the run went on. `Stop`: `Stopping… The application closes after the step in work.` `Stopped` after 2.2 s. Row: `Error`, `run stopped by the user`. No application JVM. | Pass |
| V-5 | No `Run` button, second start 409 | The second tab showed `A run is in progress.`, the links `Open run` and no `Run` button. A start from the browser and from `curl.exe` gave 409 `run: a run is in progress`. | Pass |
| V-6 | A run of the command line shows live | `Runs` showed `Running`, `in progress`. The live page showed the steps and then the result. Exit code 0. | Pass |
| V-7 | `Stop run` stops a run of the command line | `Stopped` about 2.4 s after the stop. Exit code 1, `1 scenario(s), 1 failed`. | Pass |
| V-8 | Ctrl+C on `ui` ends the run as Ctrl+C on `run` does | `ui` ended at once. The run went on and ended with PASS and a `job-result.json`. See "Finding F-31". | Fail, then accepted |
| V-9 | Old token gives the token state | Reload of the old tab: `This page needs the link of the server`. The new link gave the pages. The run of step 10 had a result, so a run that Ctrl+C on `run` ended served for `No result`. | Pass |
| V-10 | No application JVM, no held lock | No Java process of the tool. 13 runs, each `run.lock` free. | Pass |
| V-11 | No write error of the agent | 13 `app-output` files, no line. | Pass |
| V-12 | Log tail with `ü` without damage | JDK 25.0.1, `native.encoding` `Cp1252`, `file.encoding` `UTF-8`. The child was killed. The page `No result` showed `-Dwp11=ü`, no replacement sign and no `?`. The application ended 4.2 s after the kill. | Pass (JDK 25) |

## Finding F-31: on Windows, Ctrl+C on `ui` does not end the run

The design says that the terminal sends Ctrl+C to the child too. On Windows it did not.

| Terminal | `ui` on | `ui` after Ctrl+C | The run |
|---|---|---|---|
| Rex pane | JDK 25 | ended at once | PASS, `job-result.json` |
| classic console (`conhost.exe`) | JDK 25 | ended after 0.4 s | PASS, `job-result.json` |
| Windows Terminal | JDK 25 | ended after 0.3 s | PASS, `job-result.json` |
| classic console (`conhost.exe`) | Java 8 | ended after 0.5 s | PASS, `job-result.json` |

In the last three trials a helper sent the console event CTRL_C to the console of `ui`.
The console of `ui` had no child process in its list. A `conhost.exe` of its own belonged to the child and one to the application.
So the event did not reach the child. Why Java gives the child its own console is not known.
Control: Ctrl+C on `run` in a Rex pane ended the run without a `job-result.json`, and the application stopped.
After Ctrl+C on `ui` the run ended normally, with its reports. No application JVM stayed.
Decision (owner, 2026-12-01): keep this behavior. The design and the procedure now say it.
Not tested: a `Stop run` from a new `ui` on a run that `ui` left behind, the same trials on macOS and Linux.

## Runs of the owner

Date: 2026-12-01, 18:38 to 18:41. Session `C:\smoke\wp11\session`, `ui` on the JDK 25, a visible browser in dark mode. The owner said that `Run` and `Stop run` worked, and that the row of the live page changed by itself.
The run folders show these results:

| Run | Result |
|---|---|
| `20261201-153834` | PASS. A `stop-request` came 0.7 s after the end of the scenario. It had no effect on the result. |
| `20261201-153858`, `20261201-153917`, `20261201-153938` | PASS, no stop request |
| `20261201-154056` | Stopped while step `s000` waited: `"stopped": true`, `walk` ERROR `run stopped by the user`. The page showed `Stopped`, `Error` and `run stopped by the user` (picture of the owner). |

After it: no application JVM, 18 runs, each `run.lock` free, no write error of the agent.
The owner did not see the application window: it was in the background. The cause was not examined. The runs passed.

## Deviations from the procedure

- `C:\smoke\wp10` did not exist. The session is a copy of `local\p2-product` without its runs. Its scenario `walk` has three steps. The first one is `WAIT_FOR`.
- The pages were driven in a second, headless Chrome with a temporary profile. `ui` also opened its link in the Chrome of the desktop.
- Steps 7 and 8: the clicks were made by a script, 0.1 s after the row showed `Running`.
- Steps 9 and 10: Ctrl+C and the commands were sent through Rex.
- V-12: no JDK 21 was found in the usual folders, so `ui` ran on the JDK 25.

## Observations

- In the console, the line of a stopped scenario shows `ERROR ? run stopped by the user`. The sign before the text did not print (Cp1252 console). It is not a fault of WP-11 and was not examined.
- A run that a Ctrl+C on `run` ended shows `No result` and `did not end` on `Runs`.

## Not tested

Linux, a browser other than Chrome, a visible browser beyond the pages of "Runs of the owner", a remote desktop, a build behind Nexus, a JDK 21 for V-12.

Files: `C:\smoke\wp11` (session with the 18 runs, `suite.json.bak`) and `local\wp11-home` of the clone.
