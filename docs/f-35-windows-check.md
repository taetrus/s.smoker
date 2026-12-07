# F-35 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks F-35 (a rule for one attribute of one component, R-78 and R-79) on the pilot application `p2.product`.
Then you write the test report `docs/f-35-windows-report.md`.

Status of this procedure: not done. Nobody ran it on Windows. The commands and the page texts are not tested on Windows. The feature is tested on macOS only (unit tests, Vitest, `SelfTestIT`); nobody looked at the pages in a browser.

## What the check proves

| Check | What | Where |
|---|---|---|
| A-1 | The build passes on Windows with Maven on JDK 17 or later. | step 2 |
| A-2 | A field rule for `text` of `@SettingsDialog.modelField` gives PASS when the model setting differs from the golden. | steps 4 and 5 |
| A-3 | The editor shows the rule on one line and saves it. A line without a space is refused. | step 4 |
| A-4 | A change of `enabled` of the same field still gives FAIL (the rule skips `text` only). | step 6 |
| A-5 | On the step page of a run, `Ignore this attribute` adds the rule. The next run gives PASS. | step 7 |
| A-6 | `Take back` puts the old scenario file back, and the next run gives FAIL again. | step 8 |

## Rules

- Do the steps in the given order. Use your desktop session, not a service.
- Use your session `$Repo\local\p2-product`. Step 3 makes a copy of it. The section "Clean up" puts it back.
- Do not change files in `D:\dev\p.osgi.ds`.
- If a result differs from the expected result, do not change code. Write the result in the report. Keep `C:\smoke\f35`.
- In PowerShell 5.1, put each `-D` argument in quotes.

## Procedure

1. In window A, set the variables, go to your clone and get the branch. Use `master` instead of the branch when F-35 is merged.
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   $Session = "$Repo\local\p2-product"
   $HomeUi = "$Repo\local\home"
   Set-Location $Repo
   git fetch origin
   git checkout f-35-field-ignore
   git pull
   git log --oneline -3
   ```
2. Build the jars and copy them to `C:\tools`:
   ```powershell
   mvn -B package -DskipTests
   New-Item -ItemType Directory -Force C:\tools | Out-Null
   Copy-Item $Repo\smoker-agent\target\smoker-agent.jar, $Repo\smoker-cli\target\smoker-cli.jar C:\tools\
   ```
   Expected: `BUILD SUCCESS` (A-1). Write the JDK version of Maven in the report.
3. Make a backup of the session and find the scenario `walk`:
   ```powershell
   Remove-Item -Recurse -Force C:\smoke\f35 -ErrorAction SilentlyContinue
   New-Item -ItemType Directory -Force C:\smoke\f35 | Out-Null
   Copy-Item -Recurse $Session C:\smoke\f35\backup
   Get-Content $Session\suite.json
   ```
   Write the path of `walk.json` and its `ignore` object in the report. Open `walk.json` in a text editor.
   The path rule of the WP-14 workaround (`"paths": ["@SettingsDialog\\.modelField$"]`) must be in `ignore.paths`, or the golden of `walk` must have the model value of this PC.
4. Replace the path rule by the field rule, in the editor of the UI.
   1. Start the UI: `java -jar C:\tools\smoker-cli.jar ui --home $HomeUi --session $Session --agent C:\tools\smoker-agent.jar`. Open the address with the token in Chrome.
   2. Open the scenario `walk`, click `Edit`, open the tab `Scenario settings`.
   3. In the list `Ignored paths`, remove the line `@SettingsDialog\.modelField$`.
   4. In the field `Ignored attributes of a component`, write the line `text @SettingsDialog\.modelField$`.
   5. Write the line `text` only (no space). Expected: the problem `Line 1: Write the attributes, a space, then the path regex.` at the field (A-3). Put the correct line back.
   6. Click `Save`. Expected: `Saved.` Open `walk.json` in the text editor. Expected: `ignore.paths` has no model path, and `ignore.fields` has `{"path": "@SettingsDialog\\.modelField$", "attributes": ["text"]}`.
5. Run the scenario with `Run` in the top bar. Make the model setting of the product different from the golden first (change the model in the product, or use the golden of an earlier approve).
   Expected: `walk` gives PASS, and no difference names `modelField` (A-2). Write the run id.
6. Check that the rule skips `text` only. In the editor, change `text` in the field rule to `visible`, save, and run again.
   Expected: `walk` gives FAIL with a `CHANGED` line for `modelField` `.text`. Then, optionally, change the product so that the field is disabled and put `text` back: expected FAIL with `.enabled` (A-4).
   Put `text` back in the rule and save.
7. Use the button on the step page of a run.
   1. Remove the line of the field rule in the editor and save. Run. Expected: FAIL with a `CHANGED` line for `modelField` `.text`.
   2. Open the page of the failed step in the run workbench. The difference row has the button `Ignore this attribute`.
   3. Click it. Expected: the question `Ignore text of #@SettingsDialog.modelField in all steps of this scenario?` (the exact component text can differ) with `Ignore` and `Cancel`.
   4. Click `Ignore`. Expected: the row says `Ignored. The next run does not compare it. You can take it back.`; the status of the run does not change.
   5. Run again. Expected: `walk` gives PASS (A-5). Open `walk.json`: `ignore.fields` has one entry with the path `^\[Settings\]/#@SettingsDialog\.modelField$` (the exact text can differ).
   6. Open the page of an older run of the scenario. Expected: no `Ignore this attribute` button there.
8. Take it back. On the step page of the run of step 7.1, the undo line shows `Last change in the UI: ignored text of ...` with `Undo`. Click `Undo`, then `Take back` in the question `Take back "ignored text of ..."?`. The difference row is the same as before the click.
   Expected: `walk.json` has the bytes of step 7.1. Run again: FAIL with the `modelField` line (A-6).
9. Optional: click `Ignore this attribute` for a count line (`.items:` or `.cells[0]:`) of another difference, when the run has one. Expected: a rule for `items` or `cells`.

## Clean up

```powershell
Remove-Item -Recurse -Force $Session
Copy-Item -Recurse C:\smoke\f35\backup $Session
```
End `ui` with Ctrl+C in window A.

## Report

Write `docs/f-35-windows-report.md` with one row for each check A-1 to A-6: what you did, what you saw, Pass or Fail. Mark each step that you did not do as "not done".
