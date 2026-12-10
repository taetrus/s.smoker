# F-38 Windows test

Date: 2026-12-10. Commit: `9121b53` (`master`, PR #70 and PR #71). Procedure: `docs/f-38-windows-check.md`.

K-2 to K-13 pass. K-1 fails: one Vitest test fails in each full build on the PC (finding 1). The check had one scripted round through Rex and one click round in Chrome in the desktop session of the owner (section "Click round": checks 1 to 9 pass).
No result shows a defect of the product code. Three steps of the procedure did not agree with what the PC showed (findings 2 to 4). The procedure is corrected.

## Method (scripted round)

Claude Code did the check from the Mac through Rex (host `pc-rex`). The owner was not at the PC. No browser was used and no input went to the desktop.

1. Rex runs in Session 0 (user `karat`). `ui`, the jobs and the demo application ran in Session 0. The Swing windows of the demo (JRE 8) ran there.
2. The scripts were PowerShell files, written on the Mac and copied to `C:\smoke\f38`. Their logs stay there. Each request used `curl.exe`.
3. `ui` stayed alive in its own Rex block (`powershell -NoExit`). The command was `java -jar $Cli ui --no-open --home D:\f38\home --session D:\f38\session --agent $Agent` (pid 31032). Its first line was `ui: http://127.0.0.1:8765/?token=<32 hex>`. At the end `Stop-Process` ended this pid, after a check of its command line.
4. The clicks of the procedure were the requests that the buttons send. Each request had the header `X-Smoker-Token`. Each write had `Origin: http://127.0.0.1:8765` and `Content-Type: application/json`.
   - `Run`: `POST .../runs` `{}`. `Run this scenario`: `POST .../runs` `{"only": ["<key>"]}`. `Approve`: `POST .../runs/{runId}/scenarios/{key}/approve` `{}`.
   - `Skip`: `PUT .../scenarios/{key}/skip` `{"skip": true, "reason": "known failure"}`. `Do not skip`: the same path with `{"skip": false}`.
   - Editor (K-3): `GET .../scenarios/beta/edit` for `version`, then `PUT .../scenarios/beta` with `dryRun` true and then false. The body had the editable root fields of the file and the steps, with `"skip": true` and `"skipReason": "fails until fixed"` in `s002`.
   - `Duplicate…`, `Rename…`, `Delete…`: `POST .../duplicate`, `POST .../rename`, `DELETE .../scenarios/{key}`. `Take back`: `POST .../scenario-files/undo` `{}`.
   - Recording (K-13): `POST .../record`, `POST .../record/commands` `{"cmd": "record"}`, `POST .../record/save`, `POST .../record/stop`.
5. In place of a text typed into the demo, the test input of the demo (`-Ddemo.inputFile`, as in the WP-13 IT) got the line `type<TAB>demo.name<TAB>Ada`. The script added the option to `app` of the suite before step 17.
6. For an expected text on a page, the check read the data that the page uses: `canRun`, `reason`, `activeRun`, `canSave`, `scenarioFilesUndo`, `undo`, `only`, `savedAt`, the statuses and the skip fields. The visual part is "not seen (no browser)".

## Environment

- OS: Windows 11 (`10.0`). Shell: PowerShell 5.1.
- Build: Maven 3.9.6 on JDK 25.0.1 (Eclipse Adoptium). `git pull` moved the clone `D:\Dev\s.smoker` from `34ebeb7` to `9121b53` (fast-forward).
- Java of the tool (CLI, `ui`, the jobs): JDK 25.0.1 (`java` on the PATH), default locale `en_US`, platform encoding UTF-8.
- Java of the application: `C:\Program Files\Java\jdk1.8.0_341\bin\java.exe` (1.8.0_341).
- Application: the demo application (`smoker-demo.jar`), session `D:\f38\session` from step 3 (`alpha`, `beta`, `gamma`, copies of `suite/short.json`; the suite names each file). Home of `ui`: `D:\f38\home`.

## Results

| Check | Expected result | Actual result | Result |
|---|---|---|---|
| K-1 | `mvn -B package` gives `BUILD SUCCESS`. | Two full builds gave `BUILD FAILURE` in `smoker-ui`: Vitest `1 failed \| 935 passed (936)`, `src/pages/RunWorkbench.test.tsx > makes a skipped step quiet like a passed step`, `TestingLibraryElementError: Unable to find an accessible element with the role "navigation" and name "Steps"`. `smoker-core` 219 pass; `smoker-agent` 621 (408 skipped, no display in Session 0); `smoker-cli` did not build. The test file alone passed 2 of 2. See finding 1. For the check: `tsc -b` and `vite build` without Vitest (exit code 0), then `mvn -B package -Dskip.npm`: `BUILD SUCCESS` (4.7 min), `smoker-core` 219, `smoker-agent` 621 (408 skipped), `smoker-cli` 1321 (31 skipped). The jars of this build were used. | Fail |
| K-2 | `Skip this scenario` writes `"skip": true` and the reason; the page shows the skip. | `PUT .../alpha/skip`: 200, `skip` true, `skipReason` `known failure`, `undo` `skipped the scenario`. The file has `"skip": true,` and `"skipReason": "known failure"`. The list has `skip` true for `alpha`. The question, the row `Skipped · known failure` and the button `Do not skip`: not seen (no browser). | Pass |
| K-3 | The editor skips one step; no question about goldens; `Saved.` | Dry run: 200, `goldenRemoved` `[]`. Save: 200, `saved` true, `goldenRemoved` `[]`. The file has `"skip": true` and `"skipReason": "fails until fixed"` in `s002`. `GET .../scenarios/beta`: `s002` `skip` true, `skipReason` `fails until fixed`, `golden` true. The page texts: not seen. | Pass |
| K-4 | The run shows each skip: verdict, rows, `junit.xml`, `report.html`, `job-result.json`. | Run `20261210-153001` (from `POST .../runs`): `alpha` SKIPPED (`skipReason` `known failure`), `beta` PASS (`skippedSteps` 1), `gamma` PASS. `junit.xml`: `<skipped message="known failure"/>` and `<skipped message="fails until fixed"/>`; `testsuite` `skipped` 1, 1, 0. `report.html`: one hit of `Passed, 2 skipped`, and `Skipped: known failure`, `Skipped: fails until fixed`. `job-result.json`: `"skipped": 1`, `"skippedSteps": 1`, `"skipReason": "known failure"`. `app-output-1.log`: `[smoker] s002 SKIPPED (fails until fixed)`. The rows `beta` and `gamma` get `steps` 3 from the data (finding 4). `Needs action`: not seen. | Pass |
| K-5 | The CLI prints the skip and gives 0; `--only nope` gives 2 and no folder. | Run `20261210-153014`: `[smoker] scenario 'alpha' SKIPPED (known failure)`, `3 scenario(s), 0 failed.`, exit code 0. `--only nope`: `run: no scenario nope in the suite`, exit code 2, no new folder in `runs`. | Pass |
| K-6 | `Run this scenario` runs only `gamma`; the run list shows `only gamma`. | Run `20261210-153021`: one scenario folder `gamma`, PASS. `job-result.json` `"only": ["gamma"]`. The `GET .../runs` entry, the run summary, `lastRun` of the session (workplace `Last run`) and the Home card have `origin` `ui` and `only` `["gamma"]`. `GET .../scenarios`: `alpha` SKIPPED, `beta` PASS, `gamma` PASS. In progress (probe run `20261210-153102`, polled each 100 ms): at +0.0 s the summary had `running` true and no `only`; from +0.2 s (`job-progress.json` exists) it had `origin` `ui` and `only` `["gamma"]`. The page texts: not seen. | Pass |
| K-7 | `Duplicate…` copies the files and the suite entry; the copy passes; `Take back` removes it. | 201 `{"key": "gamma-copy", "files": ["gamma-copy.json", "gamma-copy.golden.json"], "suiteChanged": true}`. The suite: `scenarios/gamma-copy.json` directly after `scenarios/gamma.json`. `gamma-copy.json` has `"name": "gamma-copy"`. The golden files are equal. `scenarioFilesUndo` `{"what": "duplicate", "key": "gamma-copy"}`. Run `20261210-153024` with `only` `gamma-copy`: one folder, PASS. Undo: 200 `{}`; the two files are gone; the hash of `suite.json` equals `$Suite0`. | Pass |
| K-8 | `Rename…` moves the files and the suite entry; `Take back` puts back each byte. | 200 `{"key": "delta", "files": ["delta.json", "delta.golden.json"], "suiteChanged": true}`. No `gamma` file. `delta.json` has `"name": "delta"`. The suite has `scenarios/delta.json` in the place of `scenarios/gamma.json`. `scenarioFilesUndo` `rename` `delta`. Undo: 200 `{"key": "gamma"}`; no `delta` file; the hashes of `gamma.json`, `gamma.golden.json` and `suite.json` are equal. | Pass |
| K-9 | `Delete…` removes the files and the entry; `Take back` puts back each byte. | 200 `{"deleted": "beta", "files": ["beta.json", "beta.golden.json"], "suiteChanged": true}`. The suite has no `scenarios/beta.json`; the list is `alpha`, `gamma`. `scenarioFilesUndo` `delete` `beta`. Undo: 200 `{"key": "beta"}`; the hashes of `beta.json`, `beta.golden.json` and `suite.json` are equal; no `scenarioFilesUndo` after it. The question text: not seen. | Pass |
| K-10 | A wrong name or a name that exists is refused at the field `Name`. | `GAMMA`: 409 `{"error": "duplicate: the scenario gamma exists", "field": "name"}`. `a b`: 400 `{"error": "duplicate: the name \"a b\" is not valid: use 1 to 64 letters, digits, - and _", "field": "name"}`. No new file. | Pass |
| K-11 | During a run the write buttons are not available. | Run `20261210-153049`: the session detail has `canRun` false, `reason` `active`, `activeRun` `{"sessionId": "f38", ...}` (the page gives `A run is in progress.` from it). `GET .../gamma/edit`: `canSave` false, `reason` `scenario: a run of this session is in progress`. `DELETE` gave 409 `delete: a run of this session is in progress`; skip 409 `skip: a run of this session is in progress`; rename 409 `rename: a run of this session is in progress`. No file changed. After the run: `canRun` true. | Pass |
| K-12 | `Do not skip` takes the skip away and keeps the reason. | `PUT .../alpha/skip` `{"skip": false}`: 200, `skip` false, `skipReason` `known failure`, `undo` `took the skip away`. The file has no `"skip"` and keeps `"skipReason": "known failure"`. | Pass |
| K-13 | The record page has `Run this scenario` after a save and the end; the run passes. | As written: `POST .../record` `{"newScenario": "try"}` gave 409 `record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.` (finding 2). With `"scenarios": ["scenarios"]`: 201 `{"key": "try"}`; `ready` after 1 s; `record` ok; the input gave `s001` `SET_TEXT #demo.name = "Ada"` with `golden` `ok`; save 200 (`steps` 1, `snapshots` 1, `lint` 3); `try.json`, `try.golden.json`, `try.lint.json`; stop 202; the state `phase` `ended`, `savedAt` set, `key` `try`, `exit` 0, `forced` false. The Result panel shows `Run this scenario` for this state (from the code; not seen). Run `20261210-154218` with `only` `try`: one folder, PASS. | Pass |

## Findings

No finding is a defect of the product code.

1. **K-1: one Vitest test fails in a full build on the PC.** `RunWorkbench.test.tsx` `makes a skipped step quiet like a passed step` failed in 2 of 2 full builds. The test file alone passed 2 of 2. The Windows CI of PR #70 (run 48505305689) and PR #71 (run 48517511382) passed.
   The output shows the loading state of the page (heading `Loading`). The test waits for any heading of level 1 (`findByRole('heading', { level: 1 })`, line 483), and the heading `Loading` also matches. Then it reads the step list at once (`getByRole`), before the data loaded. Probable cause: a race in the test (not proven). The other tests of the file wait for a heading with a name. No product code was changed.
   Correction after the check (on the Mac, same branch): the test now waits for the step list itself (`findByRole('navigation', { name: 'Steps' })`). The file passes on macOS (46 tests). Not run again on the PC: the Windows CI of this pull request runs it.
2. **K-13: the session of step 3 cannot record a new scenario.** The suite names each scenario file, so `Record a scenario` gets `record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.` This is the documented rule (README "Record folder", "Record from the UI"). The session detail gives `canRecord` true, so the page shows the refusal only after the start. Procedure correction: step 17 sets `"scenarios": ["scenarios"]` before the recording.
3. **Step 1 has `D:\dev\s.smoker` and a branch.** The clone is `D:\Dev\s.smoker`. A path in another case makes Vitest load its setup file under another path, and each jest-dom matcher fails. F-38 is merged. Procedure correction: `D:\Dev\s.smoker` and `master`.
4. **K-4: the row of a scenario counts the start or reset entry.** The run data has `steps` 3 for `beta` and `gamma` (the entry `startup` or `reset` and two steps). The page text is `plural(steps) · <n> skipped` (`runView.ts`), so it is probably `3 steps · 1 skipped` and `3 steps`, not `2 steps` (from the code; not seen). The live page counts the steps of the scenario (accepted in WP-11). Procedure correction: step 8 names `3 steps`.
5. The run of step 6 to step 17 took 1 s to 3 s each. So the live state of K-6 and K-11 was read in a short time window (see K-6).

## Clean up

- `Stop-Process` ended `ui` (pid 31032) after a check of its command line. Then no `java.exe` with `D:\f38` in its command line was alive.
- `machine.lock` opened with no sharing: free. `wait\` was empty. `git status` of the clone was clean.
- `D:\f38` is removed. The scripts and logs stay in `C:\smoke\f38`.

## Click round

Date: 2026-12-10, 20:10 to 20:19 (local time). Same commit (`9121b53`) and the same jars as the scripted round.

### Method

- The owner unlocked the screen of Session 1 at 20:09. Before that, the first try stopped: `LogonUI` and `LockApp` ran in Session 1, and a desktop screenshot through the task gave `CopyFromScreen` `The handle is invalid`.
- A scheduled task `f38-exec` (logon type interactive, user `Karat`) ran each action in the desktop session of the owner (Session 1): the start of `ui`, real mouse and key input (`SetCursorPos`, `mouse_event`, `keybd_event`, `SendKeys`) and a desktop screenshot after each action. The owner approved the task. Claude Code deleted it at the end.
- Before each input the script brought the Chrome window of `s.smoker` to the front (each task run opens a terminal window that takes the focus).
- Claude Code chose each click from the last screenshot (1920 x 1080). The screenshots are not committed.
- Rex (Session 0) made the session of step 3 again in `D:\f38` (`alpha`, `beta`, `gamma`; the suite names each file; no recording, so K-13 was not in this round). It also made the goldens through the API (step 5: run `20261210-171039` NO_GOLDEN for the three scenarios, approve, run `20261210-171044` PASS) and read the files.
- `ui` ran in Session 1: `java -jar smoker-cli.jar ui --port 8765 --home D:\f38\home --session D:\f38\session --agent smoker-agent.jar` (JDK 25.0.1, pid 38020). It opened a tab in the Chrome of the owner. The demo application ran on JRE 8 in Session 1.

### Results

| Check | Result | Seen |
|---|---|---|
| 1. Skip a scenario (K-2) | Pass | `alpha`, `Skip this scenario`: the box `Skip "alpha"?` with `Reason`, the hint `Optional. The reports show it.`, `Skip` and `Cancel`. Enter in `Reason` sent the question. After `known failure`: the row `Skipped · known failure`, the button `Do not skip`, the line `Last change in the UI: skipped the scenario · today 20:12` with `Undo`. In the list `alpha` has an open ring mark in place of the dot. See finding 7 for the first try without a reason. |
| 2. Skip a step in the editor (K-3) | Pass | `beta`, `Edit`, `s002`: the check box `Skip this step` and the field `Reason` beside it. After `Apply`: `not saved`, the step row `s002` with an open ring and `changed`, the text `Save writes the scenario file. You can take it back.` After `Save` (no question): `Saved. Run the session and approve the changed steps.` The step row: `s002 clear name` with an open ring and `fails until fixed`. |
| 3. Run (K-4) | Pass | `Run` in the top bar gave run `20261210-171309`: verdict `Passed, 2 skipped`, below it `2 passed · 2.4 s`. Rows: `alpha` `known failure`, `beta` `3 steps · 1 skipped`, `gamma` `3 steps`. The `alpha` panel: `ALPHA · 0 STEPS`, `This run has no step details for this scenario.`, status `Skipped`. The `beta` panel: `startup main window visible 0.7 s`, `s001 enter name 0.4 s`, `s002 clear name Skipped`; status `Passed`. |
| 4. Run this scenario (K-6) | Pass, with finding 8 | `gamma`, `Run this scenario`: the run page `20261210-171400` opened at once. At 0.7 s: the top bar `Running... 0/1` and `Stop run`, the reason `A run is in progress.`, the row `gamma` `Running · 0/2`, `Running · scenario 1 of 1`, `CURRENT STEP application start`. At the end: `Passed`, `1 passed · 1.6 s`, one row `gamma` `3 steps`. `Run details`: `ORIGIN UI`, `ONLY gamma`. Workplace: `LAST RUN · TODAY 20:14` with the line `only gamma`; the `Runs` panel row `today 20:14` `UI · only gamma`. The head of the run page had no `UI · only gamma` (finding 8). |
| 5. Duplicate and take back (K-7) | Pass | `More` shows `Rename…`, `Duplicate…`, `Delete…`. `Duplicate…`: the box `Duplicate "gamma"`, `Name` `gamma-copy`, the hint `1 to 64 letters, digits, - and _`, `Duplicate` and `Cancel`. After `Duplicate`: the page of `gamma-copy` with `Duplicated as "gamma-copy".` and `Take back`, the list with 4 scenarios. On the disk: `gamma-copy.json`, `gamma-copy.golden.json`, and `scenarios/gamma-copy.json` after `scenarios/gamma.json` in the suite. `Take back`: the page of `alpha`, the list with 3 scenarios, the two files gone, the suite has the three file entries. |
| 6. Rename and take back (K-8) | Pass | `Rename…`: the box `Rename "gamma"` with `Name` `gamma`. After `delta` and `Rename`: the form closed, the page of `delta` with `Renamed to "delta".` and `Take back`. On the disk: `delta.json`, `delta.golden.json`, the suite entry `scenarios/delta.json`, no `gamma` file. `Take back`: the page of `gamma`, the `gamma` files and the suite entry back. |
| 7. Delete and take back (K-9) | Pass | `beta`, `Delete…`: the box with a red border `Delete "beta"? Its golden and lint files go too. You can take it back.`, `Delete` (red) and `Cancel`. After `Delete`, in the screenshot 1.5 s later and without a reload: the page of `alpha`, `SCENARIOS 2`, the line `Deleted "beta".` with `Take back` above the list. The `beta` files and the suite entry were gone. `Take back`: the page of `beta`; the SHA-256 of `beta.json`, `beta.golden.json` and `suite.json` equal the values before the delete. |
| 8. A refused name (K-10) | Pass | `alpha`, `Duplicate…`, `GAMMA`: below the hint, the red line `the scenario gamma exists`; the field has a red border. `a b`: `the name "a b" is not valid: use 1 to 64 letters, digits, - and _`. No prefix `duplicate:`. After `Cancel` no new file. |
| 9. Do not skip (K-12) | Pass | `alpha`, `Do not skip`: the row `Skipped · known failure` is gone, the button is `Skip this scenario`, the line `Last change in the UI: took the skip away · today 20:18`. The file has no `"skip"` and keeps `"skipReason": "known failure"`. The list mark of `alpha` stays an open ring: the newest run that has `alpha` gave `SKIPPED`. |

### Findings of the click round

No finding is a defect of the product code. Findings 7 and 8 are differences from the procedure.

7. **Enter in an empty `Reason` skips the scenario without a reason.** The first try sent Enter before the text came (a script error: `Type` is an alias of `Get-Content` in PowerShell). The page showed the row `Skipped` (no reason) and `Do not skip`. The procedure does not name this case. `Do not skip` and a new skip with `known failure` gave the expected state.
8. **The head of the finished run page has no `UI · only gamma`.** Step 10 of the procedure says that the head of the run page has `UI · only gamma` while the run is in progress and after it. After the run, the head is `RUN · TODAY 20:14 1` with `Passed`; `only` shows in `Run details` (`ONLY gamma`) only. From the code: only the live page (`RunLivePanels.tsx`) shows the line `originBuild(...)`; the finished page (`RunWorkbench.tsx`) has `Origin` and `Only` in `Run details`. In the live screenshot at 0.7 s the line was not there yet; the scripted round saw `only` in the run summary from 0.2 s, after `job-progress.json` came. The run took 1.6 s, so a later live view was not seen. Owner decision (2026-12-10): the procedure text is corrected (step 10 now says that only the live page has the line); the page does not change.
9. The list of scenarios marks a skipped scenario (`alpha`) and a scenario with no run (`gamma-copy`, `delta`) with the same open ring in the screenshots. The screenshot does not show an accessible name.
10. After `Take back` of a duplicate the page shows `alpha` (the first scenario), with no line about the undo.

### Not tested in the click round

K-1, K-5, K-11 and K-13 (the scripted round covers them); `Runs`, the Home card and the `Scenarios` marks after the run of step 10; a screen reader; the keyboard beyond Enter, Ctrl+A and the text; `p2.product`.

### Clean up of the click round

- Ctrl+W closed the tab of `ui` in Chrome (the script brought the window with the title `... - s.smoker - Google Chrome` to the front first). The other tabs of the owner stayed.
- `Stop-Process` ended `ui` (pid 38020) after a check of its command line. Then no `java.exe` with `D:\f38` in its command line was alive. `machine.lock` was free, `wait\` was empty, `git status` of the clone was clean.
- `schtasks /delete /tn f38-exec /f` deleted the task; `schtasks /query /tn f38-exec` gave `ERROR: The system cannot find the file specified.`
- `D:\f38` is removed. The scripts and logs stay in `C:\smoke\f38`.

## Not tested

- In the scripted round: the pages in a browser (all clicks were requests to the API), and a real click or key in the demo (the test input of the demo gave the text). The click round (above) covers the pages of checks 1 to 9 in Chrome.
- `p2.product` (the demo application was used).
- A run that lasts long enough to see the live page of K-6 and K-11; the live data was read through the API only.
- A screen reader. In the scripted round the tool and the demo ran in Session 0; in the click round `ui`, Chrome, the jobs of `ui` and the demo ran in Session 1.
