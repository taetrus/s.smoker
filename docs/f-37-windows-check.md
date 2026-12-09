# F-37 Windows check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC. It checks F-37 (several selected items of a list) on an application with a `JList` that allows several selected items.
Use the application where you found the defect. Then write the test report `docs/f-37-windows-report.md`.

Status of this procedure: not done.

## What the check proves

| Check | What | Where |
|---|---|---|
| L-1 | The build passes on Windows. | step 2 |
| L-2 | A Shift-click gives one `SELECT` step with `values`, and the lead is the last entry. | step 4 |
| L-3 | A series of Ctrl-clicks gives one `SELECT` step with all items. | step 4 |
| L-4 | A drag gives one `SELECT` step with the selection that the list shows. If the list does not select a range on a drag, the step has one `value`. | step 4 |
| L-5 | The replay gives PASS, and the list shows the recorded selection. | step 5 |
| L-6 | A wrong entry in `values` gives FAIL with `selectedIndices` in the difference. | step 6 |
| L-7 | The editor shows the field `Items` with one entry on each line, and keeps it at save. | step 7 |

## Rules

- Do the steps in the given order. Use your desktop session, not a service.
- If a result differs from the expected result, do not change code. Write the result in the report.

## Procedure

1. Get the branch. Use `master` instead of the branch when F-37 is merged.
   ```powershell
   $Repo = 'D:\dev\s.smoker'
   Set-Location $Repo
   git fetch origin
   git checkout f-37-list-multi-select
   git pull
   git log --oneline -3
   ```
2. Build:
   ```powershell
   mvn -B package
   ```
   Expected: `BUILD SUCCESS`.
3. Start `ui` with your session, open the page, and click `Record a scenario`. Give the name `list-multi`.
4. In the application, on the list:
   1. Click one item. Then hold Shift and click the third item below it.
      Expected: one step `SELECT ... = ["...", "...", "..."]`. The item that you clicked with Shift is the last entry.
   2. Click one item of the list without a key (a plain click gives a new step). Then hold Ctrl and click two more items.
      Expected: one new step with the three items. The item of the last Ctrl-click is the last entry.
   3. Press on an item, drag down over two items, and release.
      Expected: one new step with the selection that the list shows after the release.
   4. Click `Save`, then `End recording`.
5. Click `Run`. Expected: `list-multi` gives `No golden`, then (after `Approve`) a second run gives `Passed`.
6. Open the scenario file `list-multi.json`. In the step of 4.1, change one index of `values` to another item, then run again.
   Expected: `Failed`, with a difference `CHANGED ... .selectedIndices: expected=[...] actual=[...]`. Undo the change (the undo line of the scenario page, or the old file).
7. Open the scenario, click `Edit`, and select the step of 4.2.
   Expected: the field `Items` shows the entries, one on each line. Click `Apply` and `Save` with no change. The file keeps `values`.

## Report

Write `docs/f-37-windows-report.md` with the commit, the Java version of the application, the list component, and the result of L-1 to L-7.
