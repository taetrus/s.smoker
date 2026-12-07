# WP-14 Windows test

Date: 2026-12-07. Commit: `f308740` (branch `wp-14-shared-machine`, PR #56). Procedure: `docs/wp-14-windows-check.md`.

Z-1 to Z-12 passed. No new defect of the tool. The `walk` scenario gives FAIL in each run because of the state of the product, not because of WP-14 (see Findings).

The check had two rounds:

1. **Scripted round (screen locked).** Claude Code ran all steps through Rex. Rex operates as a Windows service, so each command ran in Session 0 (no desktop). The clicks of the pages were requests to the API of `ui` (the requests that the buttons send). The pictures of the pages came from a headless Chrome. This round proves the server, the jobs and the files, but not the buttons or a visible window.
2. **Click round (screen unlocked, owner present).** The owner registered a scheduled task (`wp14-exec`, logon type interactive) in the owner's session. Claude Code started `ui` through this task in the session of the owner (Session 1), and clicked and typed on the desktop with real input (`SetCursorPos`, `mouse_event`, `SendKeys`). A screenshot of the desktop followed each action. Claude Code chose the coordinates from the screenshots. The jobs (`run --session --wait`) still ran from Rex in Session 0.

## Environment

- OS: Windows 11, build 26300. Shell: PowerShell 5.1.26100.
- Build: Maven 3.9.6, JDK 25.0.1 (Eclipse Adoptium). The CLI, `ui` and the jobs ran on the same JDK.
- JRE 8 of the application: `C:\Program Files\Java\jdk1.8.0_341\bin\java.exe` (1.8.0_341).
- Application: `p2.product` of `p.osgi.ds`. No hardware simulator.
- Builds: a copy of the product folder as the default build (`C:\smoke\wp14\apps\current`) and one in the folder of builds (`C:\smoke\wp14\builds\4711`). The `workDir` of `suite.json` was `{build}`.
- Browser: Google Chrome of the owner (the version was not written down); headless Chrome in the scripted round. One monitor, 1024 x 768 in the screenshots.
- `ui --home D:\Dev\s.smoker\local\home --session D:\Dev\s.smoker\local\p2-product --agent C:\tools\smoker-agent.jar`, port 8765.

## Results

"Click" in the column Round means the click round. "Script" means the scripted round.

| Check | Expected result | Actual result | Round | Result |
|---|---|---|---|---|
| Z-1 | The build passes | `BUILD SUCCESS`. | Script | Pass |
| Z-2 | `Settings` shows the two build fields. A build select shows next to `Run`. | `Default build folder` `C:\smoke\wp14\apps\current` and `Folder of builds` `C:\smoke\wp14\builds`. The open select lists `current (default)` and `4711`. The record form has the same select. While a recording is in progress the top bar shows no select (`Run` is not available). | Script and Click | Pass |
| Z-3 | A job without `--wait` gives exit code 3 and no run folder | `run: the machine is busy`, exit code 3 after 2.2 s. The count of run folders stayed at 17. | Script | Pass |
| Z-4 | The wait line shows within 5 s, with the origin | Script: the server listed the waiting job 2.3 s after its start (`check job 1`, `current`, limit 900 s). Click: the record page showed `1 run waits for this machine: p2.product, check job 3, current (since 07:54).` The screenshot came 9 s after the start of the job, so 5 s is not proven by the click round. | Script and Click | Pass |
| Z-5 | After `End recording` the job runs with the default build, with origin and build in its result | `Save` gave `Saved. 0 steps, 0 goldens.` `End recording` asked `End the recording and stop the application?`. The job printed `the machine is free after 82 s` and ran (run `20261207-045612`). `job-result.json` of the scripted job had origin `check job 1` and build `C:\smoke\wp14\apps\current`. `wait\` was empty after. | Script and Click | Pass |
| Z-6 | The copy has `junit.xml`, `report.html`, `job-result.json`, no `run.lock` | `copy1` has the three files, the scenario folders, the logs and the agent files, and no `run.lock`. | Script | Pass |
| Z-7 | The second build runs from the UI | Click: select `4711`, then `Run`. The live page showed `UI · 4711`. `job-result.json` of run `20261207-045650` has origin `ui` and build `C:\smoke\wp14\builds\4711`. The Java button of the application showed in the taskbar of the owner. Chrome was in front, so the window of the product was not seen. Script: the build `..` gave 400 `run: the build .. is not in the list`; the run of `4711` wrote a log in the folder of `4711` only. | Script and Click | Pass |
| Z-8 | The run list shows origin and build | The `Runs` panel and the `Runs` page show `UI · 4711`, `check job 1 · current`, `check job 3 · current`. Runs from before WP-14 show no second line. | Script and Click | Pass |
| Z-9 | `Run` is not available during a run, with the reason. `--wait 1` gives exit code 3 after 1 s or more. | Session detail: `canRun` false, reason `active`. The job printed `run: the machine is busy`, exit code 3 after 2.2 s. | Script | Pass |
| Z-10 | Stop the run of a job in the UI; the job gives exit code 1 | Click: after a reload the workplace showed the job's run as `Running` with `check job 2 · current`. `Stop run` asked `Stop this run?`; `Stop` ended it. `walk` FAIL, `wp14-check2` `Not run`, the run `Stopped`. The job printed `not run: the run was stopped` and `exit=1`. Script: the stop request gave 202; the result had `"stopped": true` and origin `check job 2`. | Script and Click | Pass |
| Z-11 | `--copy-to` skips a junction | A run folder with the UTC id `20261207-042715` and a junction `jlink` to a folder with `target.txt`, then `--run-id` with `--copy-to copy2`: the copy has no `jlink` and no `target.txt`; the target folder kept `target.txt`. `cmd /c rmdir` removed the junction. | Script | Pass |
| Z-12 | No application JVM, `machine.lock` free, `wait\` empty | Script: after Ctrl+C on `ui` (Rex key to the tab) no `java.exe` of the tool or of the application stayed. Click round: `ui` was ended with `Stop-Process` (no Ctrl+C), with the same result. Both times `wait\` was empty and `machine.lock` opened with no lock. | Script and Click | Pass |

## Findings

No finding is a defect of WP-14.

1. `walk` gives FAIL in each run: `[Settings]/#@SettingsDialog.modelField` has `minimax/minimax-m3.1-flash:free`, and the golden has `""`. The product keeps a setting from an earlier use. Not changed (an approve is the decision of the owner).
2. `sessions.json` had the same folder two times, with a different case of the drive path (`D:\dev` and `D:\Dev`, written 2026-12-06 13:36). Home shows two cards `p2.product`. The tool compares the paths with their case. Not changed.
3. The page does not see a job that starts while `Run` is free. After `End recording` the ended record page kept the wait line and an enabled `Run` while the job ran. A job of the command line did not show on the workplace until a reload (F5). This is the known limit of README "Shared machine" (the pages read the session again only while `Run` is not free). A click on the place of `Stop run` then hit the theme button.
4. After a reload the build select showed `current (default)` again. Without a reload the page kept `4711` after the run.

Follow-up (2026-12-07, after the check, on a request of the owner):

- Finding 1: run `20261207-065549` (FAIL), then `approve` of `walk`: 3 steps approved. The golden of `s001` now has `modelField` `minimax/minimax-m3.1-flash:free`; `s000` got the new model count (408), which the ignore rules of the scenario cover. The next run (`20261207-065555`) gave PASS, exit code 0. The old golden is in `C:\smoke\walk.golden.json.bak`.
- Finding 2: the entry `p2-product-2` (`D:\Dev\...`) is removed from `sessions.json`; `p2-product` stays. The old file is in `C:\smoke\sessions.json.bak`. The folder of the session did not change.
- Finding 1, second part: the golden now depends on a setting of the user. `walk.json` got the ignore rule `"paths": ["@SettingsDialog\\.modelField$"]` (old file in `C:\\smoke\\walk.json.bak`). Run `20261207-070338` gave PASS. A run with the old golden (`modelField` `""`) also gave PASS (`20261207-070353`), so the rule operates; then the new golden was put back. A finer rule (one attribute of one component) does not exist: F-35 in `docs/development-plan.md`.

## Clean up

The session folder was put back from `C:\smoke\wp14\backup` (17 runs, no `build` in `session.json`, the old `workDir`). The undo folders of the session and `C:\smoke\wp14` were deleted. The jars of the branch stay in `C:\tools`; the old jars are in `C:\smoke\wp14-tools-old`. The clone stays on the branch `wp-14-shared-machine`.
The scheduled task `wp14-exec` and the permission rule of Claude Code for it belong to the owner; the owner removes them.

## Not tested

- The window of the product in front of Chrome during a run from the UI (only the taskbar button was seen).
- A job and its application in the session of the owner: the jobs ran in Session 0. They passed there, which is evidence for a runner that operates as a Windows service (spec section 19), but a real GitLab runner was not used.
- Ctrl+C on `ui` in the session of the owner.
- Two monitors, the application always on top, scale other than 100 %.
- A build folder on a network drive.
