# F-35: ignore one attribute of one component — design

Date: 2026-12-07. Finding: F-35 in `docs/development-plan.md`. Requirements: R-78, R-79 (new).

## 1. Intent

A component can hold user data, for example the model name in `@SettingsDialog.modelField` of `p2.product`. Its `text` differs from PC to PC, so a golden of that text fails on each other PC.
Today the scenario can only skip the whole component (`ignore.paths`) or one attribute on every component (`ignore.attributes`). A path rule also hides a component that disappears, is hidden or is disabled.
The owner wants a rule that skips one attribute of one component and keeps all other checks of that component.

Field case: the WP-14 check (`docs/wp-14-windows-report.md`). The scenario `walk` of `p2.product` uses the path rule `@SettingsDialog\\.modelField$` as a workaround until this rule exists.

## 2. Goals

- G-1. A scenario rule that skips named attributes of the components whose path matches a regex. All other attributes of those components are compared as before. `MISSING` and `UNEXPECTED` of those components are reported as before.
- G-2. The rule applies wherever the ignore rules apply today: the replay diff, `approve` (no change needed), and the golden preview of the recorder.
- G-3. The scenario editor of the UI shows and edits the rules.
- G-4. The step page of a run adds such a rule with one click from a `CHANGED` difference.

## 3. Non-goals and anti-goals

- No rule in `session.json` or for a whole suite (decided by the owner: the rule lives in each scenario, choice A).
- No rule for one row or one cell of a list or a table. A difference in `items[3]` or `cells[2][1]` adds a rule for `items` or `cells` as a whole.
- No rule for one step. The rule applies to all steps of the scenario, like the other ignore rules.
- No change of the agent beyond the shared `smoker-core` model (the agent reads `Scenario.ignore` for the preview already).
- Anti-goal: the rule must never hide a component that is gone. A user who wants that uses `ignore.paths`.
- No change to `ignore.paths`, `ignore.attributes` and `ignore.valuePatterns`.
- No change to the golden (decided by the owner, 2026-12-07, choice A): `approve` and the recorder keep writing the full snapshot, ignored attributes included. The golden stays a full record of the screen. Known cost: the golden of a field with user data holds the value of the PC of the last approve, so an approve on another PC changes the golden in Git with no meaning for the test.

## 4. Constraints

- Java 8 source level; Gson only; all case conversion with `Locale.ROOT`.
- An old scenario file (no `fields`) gives the same results as before. A new file read by an old tool: Gson skips `fields`, so the old tool compares the attribute again (safe direction).
- The server writes a scenario file only on a request of the user, with an undo copy first, and never while a run or a recording of the session is in progress (rules of WP-12 and WP-13, `SessionWrite`).
- The web UI binds `127.0.0.1`, needs the start token, and shows no password (F-19). The new request follows the same rules as the other write requests.

## 5. Approaches

1. **A new list `ignore.fields` of objects** (chosen by the owner). Clear in the file, easy to check, and an old tool ignores it safely.
2. A path prefix inside `ignore.attributes` (`"<regex> text"`). Rejected: one list with two meanings; an old tool reads it as an attribute name that never matches.
3. An attribute suffix on `ignore.paths` (`"<regex>#text"`). Rejected: component paths already contain `#`.

## 6. File format (R-78)

```json
"ignore": {
  "paths": [],
  "attributes": ["itemCount"],
  "valuePatterns": [],
  "fields": [ { "path": "@SettingsDialog\\.modelField$", "attributes": ["text"] } ]
}
```

- `fields` is optional. Absent or `[]` means no rule.
- `path`: a regex, matched with `find` against the node path, as in `ignore.paths` (example path: `[Settings]/#@SettingsDialog.modelField`).
- `attributes`: one or more names of the set `type`, `text`, `title`, `visible`, `enabled`, `selected`, `rowCount`, `itemCount`, `selectedIndex`, `items`, `cells`. These are the attributes that `SnapshotDiff` compares.
- A node attribute is skipped when at least one rule has a `path` that matches the node path and has the attribute in `attributes`.
- `items` skips the count line and each `items[i]` line of that node. `cells` skips the row count, the column counts and each cell of that node.

## 7. Check (`ScenarioCheck`)

A save of the editor and the new request check `fields` before they write. Each problem has a field name, as the other ignore checks do:

| Condition | Field | Text |
|---|---|---|
| `fields` is not a list | `ignore.fields` | `the entry must be a list` |
| an entry is not an object | `ignore.fields[i]` | `the entry must be an object with path and attributes` |
| `path` missing, not a text, or empty | `ignore.fields[i].path` | `the entry must be a text` |
| `path` is not a valid regex | `ignore.fields[i].path` | `the entry is not a valid regular expression` |
| `attributes` missing, not a list, or empty | `ignore.fields[i].attributes` | `the entry must be a list of attribute names` |
| a name is not in the set of section 6 | `ignore.fields[i].attributes[j]` | `the attribute <name> is not known` |

The file reader (`Json` and the model) accepts what the check accepts. The reader does not refuse an unknown attribute name in a file that was edited by hand; the rule then has no effect for that name, as an unknown name in `ignore.attributes` has no effect today.
The check of attribute names applies to `fields` only. `ignore.attributes` is not checked, so an old file can still be saved (decision of 2026-12-07).

## 8. Scenario editor (G-3)

- Panel 3, tab `Scenario settings`: a fourth text area `Ignored attributes of a component`, below the three lists. Hint: `One rule on each line: the attributes, a space, the path regex. Example: text @SettingsDialog\.modelField$`.
- Line syntax: the attribute names separated by commas (no spaces), then one or more spaces, then the regex to the end of the line. The regex can contain spaces. Leading and trailing spaces of the line are removed; an empty line is no rule.
- The page converts the lines to the `fields` objects for the save and back for the display. A line without a space gives a problem on the line before the save is sent (the page shows it at the field, as for the other fields).
- The save sends `fields` only when the user changed it, like the other three lists. The server puts `fields` into the `ignore` object of the file and keeps other fields of `ignore`. When the file has no `ignore` object (or `null`), the server creates it. An emptied text area writes `"fields": []`, as an emptied list of the other three does.
- Each line is one entry of `fields`, in the order of the lines. The page does not merge two lines with the same regex and does not split an entry, so the text of the user stays as typed. Two entries can name the same component (one typed by hand, one added by a click); this is allowed.
- A rule added by the button of section 9 while the editor is open: the next save of the editor gets 409 `the file changed on the disk` (known limit M-1 of WP-16: the editor does not refresh on an outside change).
- The view mode of the scenario workbench (panel 3, `Settings and file`) shows the rules when the list is not empty, one line each in the same syntax.

## 9. One click on the step page of a run (G-4, R-79)

### 9.1 Page

- On the step page of a run, each `CHANGED` difference that `parseDiffLine` can split gets a button. This includes the count lines `.items: expected=3 rows actual=4 rows` and `.cells[0]: … columns`, which map to `items` and `cells` `Ignore this attribute` (beside `Approve this step`, same weight as a secondary button).
- The button is shown only when the run is the newest finished run of the scenario and no run or recording of the session is in progress (the same rule that hides `Approve`; builder: reuse that state).
- A click asks: `Ignore <attribute> of <component name> in all steps of this scenario?` with `Ignore` and `Cancel`. `<component name>` is the last part of the path after `/`.
- After a success the difference row shows `Ignored. The next run does not compare it. You can take it back.` and the undo line of the scenario offers `Take back`. The status of the run does not change: the run is a record of what happened.
- A refusal (400, 404 or 409) shows the server text without its prefix at the difference row, as the approve refusal does.

### 9.2 Request

`POST /api/v1/sessions/{id}/runs/{runId}/scenarios/{key}/ignore` with the body `{"path": "<node path>", "attribute": "<attr>"}`.

- The route names the run, as the approve request does. The server refuses with the same 409 texts as approve when a newer run of the scenario exists (`a newer run of this scenario exists`) or the scenario file changed after the run (`the scenario changed after this run`). So no rule is written for a difference that is out of date. The server uses the check of `SessionApprove` for this (one function).

- `attribute` is the text after ` .` in the difference line. The server maps `items[...]` to `items` and `cells[...]` to `cells`; each other value must be a name of the set of section 6, else 400 with `field` `attribute`.
- The server makes the regex: `^`, the path with each regex metacharacter escaped by a backslash, `$`. Not `Pattern.quote` (the `\Q…\E` form is hard to read in the editor).
- If `fields` has an entry with exactly this `path` text, the server adds the attribute to its `attributes` (no duplicate). Else it appends a new entry. A rule that is already there gives 200 with `added` false and writes nothing.
- When the file has no `ignore` object (or `null`), the server creates it with the four lists, `fields` with the new entry and the other three empty.
- The write follows `SessionWrite`: 409 while a run or a recording of the session is in progress, an undo copy of the scenario file in `<home>/undo/` first, an atomic write, and the order and the other fields of the file kept as the editor save keeps them.
- Answers: 200 `{"added": true, "path": "<regex>", "attribute": "<attr>"}`; 400 for a body that is not valid (`field` `path` or `attribute`); 404 for an unknown session or scenario; 409 as above.
- The undo of the scenario (`POST .../undo`) puts the old bytes back, as for an editor save.

## 10. Diff (`SnapshotDiff`, `IgnoreRules`)

- `IgnoreRules` gets `public List<FieldRule> fields` and a method `ignoresAttribute(String path, String attr)` that is true when the global list has `attr` or a field rule matches the path and has `attr`.
- `SnapshotDiff.compareAttr`, `compareItems` and `compareCells` use the new method with the node path. The global check stays first.
- Compiled patterns are cached as today (transient fields). A `null` list from Gson counts as empty.

## 11. Tests

- `IgnoreRulesTest`, `SnapshotDiffTest`: a field rule skips `text` of the matching node only; `enabled` of the same node and `text` of another node still give `CHANGED`; `MISSING` and `UNEXPECTED` of the matching node are still reported; `items` and `cells` rules skip the count and the element lines; no `fields` gives the old results.
- `ScenarioCheckTest`: each row of the table in section 7.
- `JsonTest`: a file without `fields` and a file with `fields` read and write back without loss.
- `SessionScenarioEditTest` and `UiApiTest`: an editor save with `fields`; an emptied list writes `[]`; a file without `ignore` gets the object. The new request: new rule, attribute added to an existing rule, already there (`added` false, no write), `items[3]` and the `.items` count line to `items`, `cells[2][1]` to `cells`, a path with regex metacharacters (`[`, `.`, `$`) gives a regex that matches only that path, unknown attribute 400, 409 during a run and during a recording, 409 `a newer run of this scenario exists`, 409 `the scenario changed after this run`, a file without `ignore`, undo puts the bytes back.
- Vitest: the line syntax both ways and its problem; two lines with the same regex stay two lines; the button, the question, the success text, a refusal text, the hidden button for an older run and during a run.
- `RecorderToolbarTest`: the preview skips an attribute of a field rule.
- `SelfTestIT`: one check with the demo, a scenario with a field rule on a component whose text differs from its golden: PASS; the same scenario without the rule: FAIL with that `CHANGED` line.

## 12. Documents

README sections "Scenario file", "Scenario editor", the step page of a run in "Run workbench", "Editor requests" (the new request). `docs/development-plan.md`: F-35 closed, R-78 and R-79. `CLAUDE.md` state. Windows check: a short procedure on `p2.product` (`walk` with the field rule instead of the path rule, and one click on the step page).

## 13. Left to the builder

- The names of the Java class (`FieldRule` is a proposal) and of the TypeScript types.
- Where the regex escape lives (`smoker-core` or `smoker-cli`), as long as one function does it.
- The exact place of the button in the difference row, inside the design system of WP-16.

## 14. Changes during the build

- 2026-12-07, Task 4: the ignore request does not refuse with `the scenario changed after this run`. Its own write makes the scenario file newer than the run, so a second click on the same run would get 409. A rule names only a component path: a rule from an old difference does no harm, and the undo takes it back. The request still refuses when the session has no file for the key, when the run has no result for the scenario, and when a newer run of the scenario exists. Known limit: after an ignore click, an approve of the same run gives 409 `approve: the scenario changed after this run. Run the session again.`
- 2026-12-07, final review (I-1, M-4, M-6, M-7b): the button does not reuse the approve state (section 9.1). After the own write the approve state is `refused`, so the button went. The step data of a run has `canIgnore`: no run or recording in progress and `staleReason` without the file time; the page shows the button from it. The undo copy of an ignore holds the scenario file only, not the golden file. A check problem of the request has the prefix `ignore: `. The second text `Writes the ignore rule to the scenario file. You can take it back.` shows in the question only, not below each difference.
