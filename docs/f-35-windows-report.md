# F-35 Windows test

Date: 2026-12-07. Commit: `81e8a80` (branch `f-35-field-ignore`, PR #58). Procedure: `docs/f-35-windows-check.md`.

A-1 to A-7 passed. Step 9 (optional) and the `enabled` part of step 6 (optional) were not done. Two findings of the pages (P-1, P-2), no defect of the function.

How the check ran: Claude Code ran the build, the backup, the file checks and the clean-up through Rex (Session 0). The pages ran in the session of the owner (Session 1): a scheduled task of the owner (`wp14-exec`, logon type interactive) started `ui` and Chrome, and Claude Code clicked and typed with real input (`SetCursorPos`, `mouse_event`, `SendKeys`). A screenshot of the desktop followed each action. The runs of the scenario were started with `Run` in the top bar.

## Environment

- OS: Windows 11. Shell: PowerShell 5.1.
- Build: Maven 3.9.6, JDK 25.0.1 (Eclipse Adoptium). `ui` ran on the same JDK.
- JRE 8 of the application: `C:\Program Files\Java\jdk1.8.0_341\bin\java.exe`.
- Application: `p2.product` of `p.osgi.ds`. No hardware simulator.
- Browser: Google Chrome of the owner, one monitor, 1920 x 1080 in the screenshots.
- `ui --no-open --port 8765 --home D:\Dev\s.smoker\local\home --session D:\Dev\s.smoker\local\p2-product --agent C:\tools\smoker-agent.jar`.
- To make the model setting differ from the golden (step 5), the golden of `walk` before the WP-14 approve (`C:\smoke\walk.golden.json.bak`, `modelField` `""`) replaced the golden during the check. The product has `minimax/minimax-m3.1-flash:free`.

## Results

| Check | What was done | What was seen | Result |
|---|---|---|---|
| A-1 | Step 2: `mvn -B package -DskipTests`, the two jars to `C:\tools`. | Exit code 0. | Pass |
| A-3 | Steps 4.2 to 4.6 in the editor: `Ignored paths` emptied; the line `text` alone, `Save`; then `text @SettingsDialog\.modelField$`, `Save`. | The new field `Ignored attributes of a component` shows below the three lists. The line `text` gives a red border and `Line 1: Write the attributes, a space, then the path regex.`; `not saved` stays. The correct line gives `Saved. Run the session and approve the changed steps.`, and the view shows the row `Ignored attributes of a component` with the line. `walk.json`: `"paths": []` and `"fields": [{"path": "@SettingsDialog\\.modelField$", "attributes": ["text"]}]`. | Pass, with finding P-1 |
| A-2 | Step 5: `Run`. | Run `20261207-182423`: `walk` PASS, golden `""` against `minimax/...` in the product. | Pass |
| A-4 | Step 6: the rule changed to `visible @SettingsDialog\.modelField$`, `Save`, `Run`. | Run `20261207-182524`: FAIL, one `CHANGED` line `[Settings]/#@SettingsDialog.modelField · text`, expected `""`, actual `"minimax/minimax-m3.1-flash:free"`. The rule skips only the named attribute. The optional `enabled` part was not done. | Pass |
| A-5 | Steps 7.1 to 7.4 and 7.8: the rule line removed, `Save`, `Run`; on the step page `Ignore this attribute`, then `Ignore`; `Run`. | Run `20261207-182607`: FAIL with the same line, and the row has `Ignore this attribute` (secondary style; `Approve this step` keeps the primary style). The question: `Ignore text of #@SettingsDialog.modelField in all steps of this scenario?` with `Writes the ignore rule to the scenario file. You can take it back.`, `Ignore` and `Cancel`. After `Ignore`: `Ignored. The next run does not compare it. You can take it back.`, the run stays `1 failed`, and the undo line `Last change in the UI: ignored text of #@SettingsDialog.modelField · today 21:26` with `Undo` shows below the step. `walk.json`: `{"path": "^\\[Settings\\]/#@SettingsDialog\\.modelField$", "attributes": ["text"]}`. Run `20261207-182900`: PASS, one entry in `fields`. | Pass, with finding P-2 |
| A-6 | Step 7.5: `Undo`, `Take back` on the step page. Step 8: `Undo`, `Take back` on the scenario page, `Run`. | Step page: the question `Take back "ignored text of #@SettingsDialog.modelField"?`; after `Take back` the undo line goes and `Ignore this attribute` shows again; `walk.json` has the bytes of the save of step 7.1 (SHA-256 compared). The approve area shows `the scenario changed after this run. Run the session again.` (known limit, design section 14). Scenario page: the same undo line and question; after `Take back` the field row is gone and `walk.json` has the bytes of step 7.1. Run `20261207-183013`: FAIL with the `modelField` line. | Pass |
| A-7 | Step 7.6: `Ignore this attribute` and `Ignore` again on the same run. Step 7.7: F5 on the same page (only `s001` has a difference), `Ignore this attribute`, `Ignore`. Step 7.9: the step page of run `20261207-182607` after the run of step 7.8. | 7.6: the success text. 7.7: after F5 the button shows (from `canIgnore`); the click gives the success text, and the hash of `walk.json` did not change (`added` false). The undo line keeps the time of step 7.6. 7.9: no button; the page says `a newer run of this scenario exists (20261207-182900)`. | Pass |

The end of step 6 (put `text` back and save) and step 7.1 (remove the line and save) were done in one save, because the file then has the same content: an empty field.

## Findings

- P-1 (editor): after `Save` with a line problem, the focus goes to the field, but the problem text below the field stayed outside the visible part of the panel (1920 x 1080, the field is the last one of the tab). Only the red border was visible until the panel was scrolled.
- P-2 (step page of a run): the undo line below the step (`Last change in the UI: …`) has no left padding: its text starts at the border of panel 3, not at the left edge of the other content.
- Home showed two cards `p2.product` again: `ui` started with `D:\Dev\…`, `sessions.json` had `D:\dev\…`, and the tool compares the paths with their case (WP-14 finding 2). The second entry was removed in the clean-up.

Follow-up: P-1 and P-2 are fixed on 2026-12-07, merged in PR #59 (commit c91de70): the first problem of the editor scrolls its whole field box (with the problem text) into view; the ignore undo line of the step page is in its own padded section (`write write--undo`). Vitest (`ScenarioEditPanels.test.tsx`, `RunStepDetail.test.tsx`, both failed on the old code) and a check in Chromium (Playwright, 1920 x 700 and 1920 x 1080, light theme). Not checked on Windows.

## Clean up

- `ui` was ended with `Stop-Process`; no Java process stayed.
- The session folder was put back from `C:\smoke\f35\backup` (20 runs, the golden and `walk.json` from before the check). The checked session is in `C:\smoke\f35\after-check`.
- `sessions.json` has one entry again (`D:\dev\s.smoker\local\p2-product`); the file with two entries is in `C:\smoke\f35\sessions.json.after-check`.
- The undo folder of the session in `D:\Dev\s.smoker\local\home\undo\p2-product` stays.
- The scheduled task `wp14-exec` belongs to the owner; the owner removes it.

Follow-up (2026-12-07, on a request of the owner): `walk.json` of the real session now uses the field rule in place of the path rule: `"paths": []` and `"fields": [{"path": "@SettingsDialog\\.modelField$", "attributes": ["text"]}]`. The old file is in `C:\smoke\walk.json.before-fields`. `run --session` with the jars of the branch: run `20261207-183408`, PASS, exit code 0. A tool without F-35 skips `fields` and compares `text` again; on this PC the golden has the value of the product, so it also gives PASS there (from the code, not tested).

## Not tested

- Step 9: a count line (`.items:` or `.cells[0]:`); the runs had none.
- A change of `enabled` of the model field (optional part of step 6).
- Two monitors, the application always on top, scale other than 100 %.
- A screen reader, the keyboard order of the new button and field.
