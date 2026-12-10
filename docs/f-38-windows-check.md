# F-38 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks F-38 (skip a scenario or a step, run one scenario, and delete, rename and duplicate a scenario from the web UI, each with undo).
It uses a new session of the demo application with three scenarios. Then write the test report `docs/f-38-windows-report.md`.

Status of this procedure: done on 2026-12-10 as a scripted round through Rex (Session 0, requests to the API in place of clicks, no browser; `docs/f-38-windows-report.md`). The script of step 3 operated on Windows. Steps 1, 8 and 17 are corrected after that round. On 2026-12-10 a click round in Chrome in the desktop session of the owner (real mouse and key input through a scheduled task) did steps 6, 7, 8 (page part), 10 to 14 and 16 on the demo: all pass. Step 10 differs: the finished run page has `only gamma` in `Run details` only, not in its head (report, finding 8; the owner decides between a page line and a text correction). Other expected page texts come from the code and from the tests on macOS.
You can do the same steps in a copy of your `p2.product` session: use three of its scenarios in place of `alpha`, `beta` and `gamma`. Do not use your real session folder: the steps change and delete files.

## What the check proves

| Check | What | Where |
|---|---|---|
| K-1 | The build passes on Windows. | step 2 |
| K-2 | `Skip this scenario` writes `"skip": true` and the reason into the scenario file, and the page shows the skip. | step 6 |
| K-3 | The editor skips one step. | step 7 |
| K-4 | A run shows each skip: the verdict, the rows, `junit.xml`, `report.html`. | step 8 |
| K-5 | A run from the command line prints the skip, gives exit code 0, and `--only` refuses an unknown name. | step 9 |
| K-6 | `Run this scenario` runs only that scenario, and the run list shows `only <name>`. | step 10 |
| K-7 | `Duplicate…` copies the files and the suite entry; the copy passes; `Take back` removes the copy. | step 11 |
| K-8 | `Rename…` moves the files and the suite entry; `Take back` puts back each byte. | step 12 |
| K-9 | `Delete…` removes the files and the suite entry; `Take back` puts back each byte. | step 13 |
| K-10 | A wrong name or a name that exists is refused at the field `Name`. | step 14 |
| K-11 | During a run the write buttons are not available. | step 15 |
| K-12 | `Do not skip` takes the skip away. | step 16 |
| K-13 | The record page has `Run this scenario` after a save and the end of the recording. | step 17 |

## Rules

- Do the steps in the given order. Use your desktop session, not a service.
- If a result differs from the expected result, do not change code. Write the result in the report.
- The texts below are the exact texts of the tool. `<id>` is a run id, for example `20261210-101500`.

## Procedure

1. Get `master` (F-38 is merged). Write the path of the clone in its real case (`D:\Dev`): a path in another case makes Vitest fail.
   ```powershell
   $Repo = 'D:\Dev\s.smoker'
   Set-Location $Repo
   git fetch origin
   git checkout master
   git pull
   git log --oneline -3
   ```
2. Build:
   ```powershell
   mvn -B package
   ```
   Expected: `BUILD SUCCESS`. In the round of 2026-12-10 the Vitest test `RunWorkbench.test.tsx` `makes a skipped step quiet like a passed step` failed in each full build on the PC and passed alone (see the report).
3. Make the session. Change `$AppJava` to the Java of the application on your PC (JRE 8 in the earlier checks).
   ```powershell
   $S = 'D:\f38\session'
   $H = 'D:\f38\home'
   $AppJava = 'C:\Program Files\Java\jdk1.8.0_341\bin\java.exe'
   $Cli = "$Repo\smoker-cli\target\smoker-cli.jar"
   $Agent = "$Repo\smoker-agent\target\smoker-agent.jar"
   $Demo = "$Repo\smoker-demo\target\smoker-demo.jar"
   New-Item -ItemType Directory -Force "$S\scenarios", $H | Out-Null
   $short = Get-Content -Raw "$Repo\smoker-demo\suite\short.json"
   foreach ($k in 'alpha', 'beta', 'gamma') {
     [IO.File]::WriteAllText("$S\scenarios\$k.json", $short.Replace('"name": "short"', ('"name": "' + $k + '"')))
   }
   $suite = [ordered]@{
     app = '"' + $AppJava + '" -Ddemo.log=demo.log -jar "' + $Demo + '"'
     workDir = $S
     agentConfig = [ordered]@{ log = "$S\demo.log"; screenshots = 'off' }
     scenarios = @('scenarios/alpha.json', 'scenarios/beta.json', 'scenarios/gamma.json')
   }
   [IO.File]::WriteAllText("$S\suite.json", ($suite | ConvertTo-Json -Depth 5))
   [IO.File]::WriteAllText("$S\session.json", '{ "schemaVersion": 1, "name": "f38" }')
   Get-ChildItem "$S\scenarios"
   ```
   Expected: `alpha.json`, `beta.json` and `gamma.json`. The suite names each file (file entries), so a rename and a delete change `suite.json`.
4. Start `ui` in a second PowerShell window (it runs until Ctrl+C). Set `$Repo`, `$S`, `$H`, `$Cli` and `$Agent` there too.
   ```powershell
   java -jar $Cli ui --home $H --session $S --agent $Agent
   ```
   Expected: the first line `ui: http://127.0.0.1:8765/?token=<32 hex>`, and the browser opens the page. Open the session `f38`.
5. Make the goldens. Click `Run` in the top bar. Expected: the run ends with `3 no golden`. In panel 2 of the run, for each scenario, click `Approve 2 steps` and then `Approve`.
   Click `Run` again. Expected: `Passed`.
6. K-2. Open `Scenarios`, then `alpha`. Click `Skip this scenario`.
   Expected: the question `Skip "alpha"?` with the field `Reason` (hint `Optional. The reports show it.`), `Skip` and `Cancel`.
   Type `known failure` and click `Skip`.
   Expected: below the head of panel 2 the row `Skipped · known failure`; the button is now `Do not skip`. Check the file:
   ```powershell
   Select-String -Path "$S\scenarios\alpha.json" -Pattern '"skip"', '"skipReason"'
   ```
   Expected: `"skip": true` and `"skipReason": "known failure"`.
7. K-3. Open `beta`. Click `Edit`. Select the step `s002`. Turn on `Skip this step`. Type `fails until fixed` in the field `Reason` beside it. Click `Apply`, then `Save`.
   Expected: no question about goldens, then `Saved. Run the session and approve the changed steps.` In the step list, `s002` shows `fails until fixed` with the mark `Skipped`.
8. K-4. Click `Run` in the top bar. When the run ends:
   - Expected verdict in panel 1: `Passed, 2 skipped` (the page counts the skipped scenarios and the skipped steps).
   - Expected rows: `alpha` shows `known failure`; `beta` shows `3 steps · 1 skipped`; `gamma` shows `3 steps` (the count of a finished run has the start or reset entry). `Workplace` shows no row in `Needs action` for the skips.
   - Check the files of the run (`<id>` is the newest folder in `$S\runs`):
     ```powershell
     $Run = (Get-ChildItem "$S\runs" -Directory | Sort-Object Name | Select-Object -Last 1).FullName
     Select-String -Path "$Run\junit.xml" -Pattern '<skipped'
     Select-String -Path "$Run\report.html" -Pattern 'Passed, 2 skipped'
     Get-Content "$Run\job-result.json" | Select-String '"skipped"', '"skippedSteps"', '"skipReason"'
     ```
     Expected: `<skipped message="known failure"/>` and `<skipped message="fails until fixed"/>`; one hit of `Passed, 2 skipped` (`report.html` counts the skipped scenario and the skipped step); `"skipped": 1`, `"skippedSteps": 1` and `"skipReason": "known failure"`.
9. K-5. In the first window (the `ui` window stays open):
   ```powershell
   java -jar $Cli run --session $S --agent $Agent --home $H
   $LASTEXITCODE
   java -jar $Cli run --session $S --agent $Agent --home $H --only nope
   $LASTEXITCODE
   ```
   Expected: the first run prints `[smoker] scenario 'alpha' SKIPPED (known failure)` and gives `0`. The second command prints `run: no scenario nope in the suite`, gives `2`, and makes no new folder in `$S\runs`.
10. K-6. Open `gamma`. Click `Run this scenario` (beside `Skip this scenario`).
    Expected: the page of the new run opens. While the run is in progress and after it, the run has the row `gamma` only. Only the live page (while the run is in progress) has `UI · only gamma` in its head; a short run can end before you see it. The run gives `Passed`. Open `Runs`: the row of this run has `UI · only gamma` below the time. `Run details` has the row `Only` with `gamma`.
    Open the workplace: `Last run` has the line `only gamma`. Home: the card of the session has `only gamma`.
    Open `Scenarios`: `alpha` still has the mark `Skipped`, and `beta` the mark `Passed` (the status of the run before).
11. K-7. Keep a copy of the suite hash: `$Suite0 = (Get-FileHash "$S\suite.json").Hash`. Open `gamma`. Click `More`, then `Duplicate…`.
    Expected: the field `Name` with `gamma-copy` and the hint `1 to 64 letters, digits, - and _`. Click `Duplicate`.
    Expected: the page of `gamma-copy` with the line `Duplicated as "gamma-copy".` and `Take back`. `$S\scenarios` has `gamma-copy.json` and `gamma-copy.golden.json`, and `suite.json` has `scenarios/gamma-copy.json` directly after `scenarios/gamma.json`.
    Click `Run this scenario`. Expected: `Passed`. Go back to `gamma-copy` and click `Take back`.
    Expected: the Scenarios list without `gamma-copy`; the two files are gone; `(Get-FileHash "$S\suite.json").Hash -eq $Suite0` gives `True`.
12. K-8. Keep the hashes: `$G0 = (Get-FileHash "$S\scenarios\gamma.json").Hash; $GG0 = (Get-FileHash "$S\scenarios\gamma.golden.json").Hash`. Open `gamma`, `More`, `Rename…`. Type `delta` and click `Rename`.
    Expected: the page of `delta` with the line `Renamed to "delta".` and `Take back`. `$S\scenarios` has `delta.json` and `delta.golden.json` and no `gamma` file. `delta.json` has `"name": "delta"`. `suite.json` has `scenarios/delta.json` in the place of `scenarios/gamma.json`.
    Click `Take back`. Expected: the page of `gamma`; no `delta` file; the hashes of `gamma.json`, `gamma.golden.json` and `suite.json` equal `$G0`, `$GG0` and `$Suite0`.
13. K-9. Keep the hashes of `beta.json` and `beta.golden.json` as in step 12. Open `beta`, `More`, `Delete…`.
    Expected: the question `Delete "beta"? Its golden and lint files go too. You can take it back.` with `Delete` (danger style) and `Cancel`. Click `Delete`.
    Expected: the Scenarios list without `beta`, with the line `Deleted "beta".` and `Take back`. The `beta` files are gone, and `suite.json` has no `scenarios/beta.json`.
    Click `Take back`. Expected: the page of `beta`; the hashes of `beta.json`, `beta.golden.json` and `suite.json` equal the kept hashes.
14. K-10. Open `alpha`, `More`, `Duplicate…`. Type `GAMMA` and click `Duplicate`. Expected at the field `Name`: `the scenario gamma exists`. Type `a b` and click `Duplicate`. Expected: `the name "a b" is not valid: use 1 to 64 letters, digits, - and _`. (The server sends these texts with the prefix `duplicate: `; the page does not show the prefix, as for the other texts of the server.) Click `Cancel`. Expected: no new file in `$S\scenarios`.
15. K-11. Click `Run` in the top bar and at once open `gamma`. Expected while the run is in progress: `Skip this scenario` and `More` are not available, and the text `A run is in progress.` shows. Wait for the end of the run.
16. K-12. Open `alpha`. Click `Do not skip`. Expected: the row `Skipped · known failure` goes away, and the button is `Skip this scenario`. The file has no `"skip"` and keeps `"skipReason": "known failure"`.
17. K-13. The suite of step 3 names each file, and a new scenario needs a folder entry (else `record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.`). Change the suite first:
    ```powershell
    $suite = Get-Content -Raw "$S\suite.json" | ConvertFrom-Json
    $suite.scenarios = @('scenarios')
    [IO.File]::WriteAllText("$S\suite.json", ($suite | ConvertTo-Json -Depth 5))
    ```
    Open `Scenarios` and click `Record a scenario`. Give the name `try`. When the application shows, click `Record` (the page), type a name in the field of the demo, click `Save`, then `End recording` and confirm.
    Expected: the side panel `Result` has `Open scenario` and `Run this scenario`. Click `Run this scenario`. Expected: a run of `try` only (`Passed`: the save of the recording wrote the golden file).
18. End `ui` with Ctrl+C. Delete `D:\f38` when the report is written.

## Report

Write `docs/f-38-windows-report.md` with the commit, the Java versions of the tool and of the application, and the result of K-1 to K-13. Name each text that differs from the expected text.
