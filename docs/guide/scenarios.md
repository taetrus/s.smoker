# Scenario files, locators and lint

The format of scenario and golden files, how a component is found, and the check of names. Overview and quick start: [README](../../README.md).

## Scenario file

```json
{
  "schemaVersion": 2,
  "name": "orders-create",
  "startupTimeoutMs": 60000, "quietMs": 400, "stepTimeoutMs": 15000, "compare": "all", "maxRows": 20, "autoNames": true,
  "windowKeys": [ { "pattern": "Editor - .*", "key": "Editor" } ],
  "ignore": { "paths": ["#statusbar\\.clock"], "attributes": [], "valuePatterns": ["\\d{2}:\\d{2}:\\d{2}"],
              "fields": [ { "path": "@SettingsDialog\\.modelField$", "attributes": ["text"] } ] },
  "steps": [
    { "id": "s001", "name": "open orders", "action": { "type": "CLICK",    "locator": { "name": "nav.orders" } } },
    { "id": "s002", "name": "customer",    "action": { "type": "SET_TEXT", "locator": { "name": "orders.customer" }, "value": "ACME" } },
    { "id": "s003", "name": "priority",    "action": { "type": "SELECT",   "locator": { "name": "orders.priority" }, "value": "High" } },
    { "id": "s004", "name": "save",        "action": { "type": "KEY",      "value": "ENTER", "modifiers": 128 } },
    { "id": "s005", "name": "close",       "action": { "type": "CLOSE_WINDOW", "locator": { "windowTitle": "New order" } } }
  ]
}
```

Ignore rules (the object `ignore`; each list is optional):

- `paths`: a regex for the path of a component. The diff skips the whole component, so a component that disappears is not reported.
- `attributes`: attribute names that the diff skips on every component.
- `valuePatterns`: a text that matches one of these regexes is not a difference.
- `fields` (F-35, R-78): a list of rules for one attribute of one component. Each rule has `path` (a regex, matched with `find` against the node path, as in `paths`) and `attributes` (one or more of `type`, `text`, `title`, `visible`, `enabled`, `selected`, `rowCount`, `itemCount`, `selectedIndex`, `selectedIndices`, `items`, `cells`).
  The diff skips an attribute when a rule matches the node path and names the attribute. It still compares each other attribute of that node. `MISSING` and `UNEXPECTED` of the node are still reported.
  `items` skips the count and each `items[i]` line of the node. `cells` skips the row count, the column counts and each cell.
  Use `fields` for a field with data of the user (for example the model name in `@SettingsDialog.modelField`): the tool still checks that the field exists, shows and is enabled.
  The rule applies to all steps of the scenario, in the replay, in the preview of the recorder, and in the check of `approve` (which needs no change). A name that is not in the list above has no effect. An old tool skips `fields` and compares the attribute again (from the code, not tested).
  `approve` and the recorder write the full snapshot, also the ignored attributes, so the golden holds the value of the PC of the last approve. The check of the editor refuses a `fields` entry without a valid regex or with an unknown name (see ["Editor requests"](web-ui.md#editor-requests)).
  Tested: unit tests and `SelfTestIT` (macOS, demo application): a rule for `text` and `selectedIndex` of the language field gives PASS for the changed step, and the same scenario without the rule gives FAIL. Tested on Windows with `p2.product`: a rule for `text` of the model field gives PASS when the model differs from the golden (`docs/f-35-windows-report.md`).

Actions: `CLICK`, `SET_TEXT`, `SELECT` (combo/list/tab by text or index, for a combo box the text comes first; table by row), `KEY` (VK name, `modifiers` =
`InputEvent.*_DOWN_MASK`), `WAIT` (ms), `CLOSE_WINDOW`, `WAIT_FOR` (see ["Wait for a condition"](#wait-for-a-condition)), `SET_CELL` (see below).

Optional action fields (all are absent in an old scenario):

| Field | Type | Used by | Meaning |
|---|---|---|---|
| `count` | integer | `CLICK` | Click count. Absent means 1. The recorder writes only 2. |
| `button` | integer | `CLICK` | Mouse button: 1 or 3. Absent means 1. The recorder writes only 3. |
| `row` | integer | `CLICK`, `SET_CELL` | View row index of a `JTable` or a `JList`. |
| `column` | string | `CLICK`, `SET_CELL` | Column of a `JTable`. A `CLICK` with `column` and no `row` is a click on the table header. |
| `path` | array of strings | `SELECT`, `CLICK` | Node of a `JTree`: the labels from the root to the node. |
| `values` | array of strings | `SELECT` | Two or more items of a `JList` or rows of a `JTable` (F-37). Each entry is an index (a list also takes an item text, as `value`; a table takes the view row index only). The last entry is the lead: the item that was clicked last. The recorder writes the other entries in ascending order. One selected item uses `value`. |
| `paths` | array of arrays of strings | `SELECT` | Two or more nodes of a `JTree` (F-37). Each entry is a path, as `path`. The last entry is the lead. The recorder writes the other entries in the order of their rows. One selected node uses `path`. |

`SET_CELL` sets one cell of a `JTable`. It has `locator`, `row`, `column` and `value`.
`SET_TEXT` accepts a `JSpinner`. `SELECT` accepts a `JTree` with `path` or `paths`, and a `JList` or a `JTable` with `values`.
The replay of `values` clears the selection, then selects the entries in their order, so the last entry becomes the lead.
The selection model is adjusting meanwhile, so a `ListSelectionListener` gets one final change, as at the release of the mouse.
A list in `SINGLE_SELECTION` mode gives the error `the list allows one selected item`. An index outside the list or an unknown text gives `item not found in list: <entry>`.
A table in that mode gives `the table allows one selected row`; a row outside the table gives `row not found in table: <entry>`.
`values` on another component gives `SELECT with values needs a JList or a JTable, not <type>`. A list or table that does not take all entries (for example `SINGLE_INTERVAL_SELECTION` with a gap) gives `the list did not take the selection [...]` or `the table did not take the selection [...]`.
The replay of `paths` selects the nodes in their order (`JTree.setSelectionPaths`), so the last path becomes the lead. A tree in `SINGLE_TREE_SELECTION` mode gives `the tree allows one selected node`; a tree that does not take all paths gives `the tree did not take the selection [...]`; `paths` on another component gives `SELECT with paths needs a JTree, not <type>`.

```json
{ "type": "SELECT",   "locator": {"name": "files.tree"},   "path": ["Root", "src", "Main.java"] }
{ "type": "SELECT",   "locator": {"name": "orders.tags"},  "values": ["0", "3", "2"] }
{ "type": "SELECT",   "locator": {"name": "files.tree"},   "paths": [["Root", "src", "Main.java"], ["Root", "docs"]] }
{ "type": "CLICK",    "locator": {"name": "orders.table"}, "row": 2, "column": "Status", "count": 2 }
{ "type": "CLICK",    "locator": {"name": "orders.table"}, "column": "Status" }
{ "type": "CLICK",    "locator": {"name": "files.tree"},   "path": ["Root", "src"], "button": 3 }
{ "type": "SET_CELL", "locator": {"name": "orders.table"}, "row": 2, "column": "Qty", "value": "5" }
{ "type": "SET_TEXT", "locator": {"name": "orders.count"}, "value": "7" }
```

Tree path: each label is the text that the tree shows for the node (the same text as in the snapshot). The path
starts with the root label, also when the root is hidden. Replay starts at the model root. The root label must equal
the first label. For each next label, replay takes the first child with that label. A node that is not found gives
ERROR `tree node not found: Root/src/X`.

Tree limit: a tree that loads its children in a background thread is not supported. Replay looks for the node at once
and gives ERROR `tree node not found` when the children are not in the model yet.

Table column: the recorder writes the header text when it is not empty and no other column has the same text.
Otherwise it writes the view index as a decimal string. Replay takes the first view column whose header text equals
`column`. If there is none and `column` is an integer, replay takes the view column with that index. Otherwise the
step gives ERROR `column not found: <column>`.

Table header: a click, a double-click or a right-click on a column header gives a `CLICK` on the table with `column` and
no `row`. Replay clicks the header of that column. A table without a header gives ERROR `the table has no header`.
A scenario that was recorded before this change has a `CLICK` on the `JTableHeader`: replay clicks the centre of the
header. Record such a step again.

Step `group` (string, optional): a step with `group` starts a group. The steps after it belong to the group until the
next step with `group`. The report shows a header row for each group. Replay ignores the field.

Skip (F-38, R-88, R-89): a scenario root and a step can have two optional fields. Use them for a known failure that you want to keep in the session but not run.

| field | type | where | meaning |
|---|---|---|---|
| `skip` | boolean | root, step | `true`: do not run. `false` or absent: run. |
| `skipReason` | text | root, step | A short text that the console, the reports and the pages show next to the skip. It has no effect without `"skip": true`. |

```json
{ "schemaVersion": 2, "name": "orders", "skip": true, "skipReason": "fails until ticket 123 is fixed", "steps": [ ... ] }
{ "id": "s004", "name": "print", "skip": true, "action": { "type": "CLICK", "locator": { "name": "orders.print" } } }
```

- A `skip` that is not a boolean, or a `skipReason` that is not a text, is a read error: `<file>: skip must be true or false.` or `<file>: step s004: skipReason must be a text.` The editor save gives 400 with the field `skip` or `skipReason`.
- A skipped scenario (root `skip`): `run --session` and `run --suite` do not run it and start no application for it. Its result is `SKIPPED` with the reason and no step. Its folder `<out>/<key>/` has `run-result.json` with the status `SKIPPED`. The console has `[smoker] scenario '<key>' SKIPPED (<reason>)`.
  When all scenarios are skipped, the run starts no application, runs the `before` and `after` commands, and gives exit code 0 (tested in `SuiteRunnerTest`).
  `run --scenario <file>` names one file, so it runs the file also with root `skip` (from the code, not tested). `run --session --only <key>` runs it too (see ["Run of some scenarios"](sessions-and-ci.md#run-of-some-scenarios-f-38-r-91)).
- The reset scenario of a suite (`resetScenario`) cannot be skipped: the suite reader gives exit code 2 and `suite: the reset scenario <name> is skipped`. A reset that does not run gives wrong results later.
- A skipped step: the agent does not run it, takes no snapshot and compares nothing. Its result is `SKIPPED` with the reason and the duration 0. The application output has `<step> SKIPPED (<reason>)`. The steps after it run.
  A later step that needs the skipped step can fail. A skipped `WAIT_FOR` step: the step before it still has no snapshot, as when the `WAIT_FOR` runs. So that step is not checked while the skip is on, and a skip never gives `NO_GOLDEN`.
- A scenario with skipped steps and passed steps is `PASS`, and `job-result.json` gives `skippedSteps`. A scenario without a root skip where each step is skipped still starts the application. Its status comes from the `startup` entry and the log check, else it is `SKIPPED`.
- A skip never changes the exit code. A run with only `PASS` and `SKIPPED` results gives exit code 0.
- `job-result.json`: the status `SKIPPED` and `skipReason` of a skipped scenario, `skippedSteps` of a scenario with skipped steps, and the run total `skipped` (the number of skipped scenarios). Each field is absent when it is 0 or has no value.
- `junit.xml`: a skipped step is a `testcase` with `<skipped message="<reason>"/>` (no `message` without a reason). A skipped scenario is one `testcase` named `scenario` with `<skipped/>`. The attribute `skipped` of a `testsuite` is the number of its `<skipped>` elements, so a step with `NO_GOLDEN` counts too.
- `report.html`: a row with the status `Skipped` and the reason, and a line `Skipped: <reason>`. When the run has skips, the head line says `<n> failed, <n> skipped`, else `<n> no golden, <n> skipped`, else `Passed, <n> skipped`; `<n> skipped` counts the skipped scenarios and the skipped steps of the other scenarios (a skipped scenario counts once). The run page has the same rule.
- The merged report (`report --merge`) and the history give the letter `S` for a skipped step.
- `approve`: a skipped step has no snapshot, so `approve` keeps its golden as it is and does not count it.
- An old tool (before F-38) ignores the two fields and runs a skipped scenario and a skipped step.
- A new scenario or a new step has no `skip` key unless it is true. The recorder, the editor and the skip request write `skip` only when it is true, and the editor and the skip request remove an empty `skipReason`. A file that already has `"skip": false` keeps that key when the recorder saves it (from the code, not tested). Tests: (`RecorderStepsTest.aSavedScenarioWithoutASkipHasNoSkipKey`, `SessionScenarioEditTest.anEmptyReasonAndAFalseSkipLeaveNoKey`).
- Tested: unit tests (`ScenarioFilesTest`, `ScenarioCheckTest`, `JobResultTest`, `PlayerTest`, `SuiteFileTest`, `SuiteRunnerTest`, `JUnitXmlWriterTest`, `HtmlReportWriterTest`, `MatrixReportWriterTest`, `RunHistoryTest`, `SessionApproveTest`) and `SelfTestIT#scenarioManagementSkipsRunsOneAndUndoes` (macOS, demo application): a session with a skipped scenario and a scenario with one skipped step gives exit code 0, the console line, `SKIPPED`, `skipped` 1, `skippedSteps` 1, the two `<skipped message=...>` elements in `junit.xml`, and `Passed, 2 skipped` in `report.html`. Not tested: Windows, `p2.product`.

`schemaVersion` is 2. The scenario file has no golden snapshots. s.smoker refuses a file without `schemaVersion`,
with `schemaVersion` 1, or with an `expected` block in a step: that is the old format. To convert an old file,
add `"schemaVersion": 2` as the first field, remove each `expected` block, then run and `approve` again.
`compare` selects the compared components. Use `all` (the default): the snapshot diff compares all components.
Use `named`: the diff compares only windows and components with a name from `setName()`. Any other value is refused.
The report lists names that more than one component has in one window ("Names that are not unique").

Golden file: `approve` and the recorder write the golden snapshots to `<scenario>.golden.json` in the folder of the
scenario (`orders-create.json` gives `orders-create.golden.json`). It has `schemaVersion` 2, the first step in full
(`full`), and for each later step the changes against the step before it (`changes`). A step without a golden
gives `NO_GOLDEN`. `approve --steps` replaces only those steps. The other steps keep their golden. A step that is
not in the scenario leaves the golden file. `approve` prints the number of approved steps, the number of changed
steps and, for each changed step, the number of changed components. `approve` warns about a `--steps` id that is not
in the run. If the run used another `compare` mode than the scenario, `approve` writes nothing and exits with 2.
`run` does not read `*.golden.json` as a scenario. Commit the golden file with the scenario.

Editor of the web UI (WP-12, R-60): the server also writes the scenario file (section ["Editor requests"](web-ui.md#editor-requests)). It keeps each field that it does not know.
Golden rule of the editor: a step keeps its golden only when all of these are true:

1. The step was in the file before and has a golden.
2. Its `action` did not change.
3. The steps before it that are in the old and in the new file are the same steps.
4. The next step is not a `WAIT_FOR` step.

So a change of a name, a group, the description, a time limit or the ignore rules removes no golden. A changed action removes the golden of the step.
A move removes the goldens of the steps that changed places. A new `WAIT_FOR` step removes the golden of the step before it. The golden of a removed step leaves the file.

Each change entry has the `path` of one component and an `op`. `add` gives the new component in full in `node`.
`set` gives in `node` only the attributes with a new value. `set` lists in `unset` the attributes that have no value now.
`remove` has no `node`. The entries are sorted by path. s.smoker refuses an entry with an unknown `op`.
s.smoker writes all JSON files with one layout: an object or array is on one line when its one-line form has at most
100 characters (indent and key not counted). A longer one has one member per line. A short change entry is one line with the path and the value.

Title rules: a window title can change while the application runs. `windowKeys` maps a title to a fixed key.
The first `pattern` (Java regex, matches the whole title) gives the `key`. The key replaces the title in paths and in
`windowTitle` locators. A named window keeps its name. The `title` attribute stays the real title.

Tables, lists and trees: the snapshot holds the text of the first `maxRows` rows (default 20). A table gives `cells`.
A list or a tree gives `items`. A tree row has two spaces of indent per level. The diff reports `.items[i]` and `.cells[row][col]`.
A list, a table or a tree with two or more selected items (rows for a table and a tree) also gives `selectedIndices`: all selected indices in ascending order (F-37).
A component with one or no selected item has no `selectedIndices`, so an existing golden does not change. The diff reports `CHANGED ... .selectedIndices: expected=[0, 2] actual=[0, 3]`.
A tree also gives `selectedIndex`: the smallest selected row, only when a row is selected. A tree without a selected row
does not change. An existing golden with a tree that has a selected row fails one time with `CHANGED ... .selectedIndex: expected=null`.
Run `approve` to repair it.
A spinner node gives `text`: the text of its editor field. A spinner with a custom editor gives no text. An existing golden
with a spinner fails one time with `CHANGED ... .text: expected=null`. Run `approve` to repair it.

Password fields (`JPasswordField`): the snapshot gives the text `***` when the field has a value, and `""` when it is empty.
The recorder does not record typing in a password field. If a scenario must fill one, add the `SET_TEXT` step by hand.
Do not put a real password in a scenario file.

## Wait for a condition

Use `WAIT_FOR` when the application needs time after a step. The player polls each 100 ms until the condition is true.

```json
{ "type": "WAIT_FOR", "locator": { "name": "demo.answer" },
  "attribute": "text", "matches": "ready .*", "timeoutMs": 10000 }
```

- `attribute` is one of `text`, `title`, `visible`, `enabled`, `selected`, `rowCount`, `itemCount`, `selectedIndex`.
- `matches` is a Java regex. The whole value must match.
- `timeoutMs` is optional. The default is 10000. It is independent of `stepTimeoutMs`.
- On timeout the step is FAIL. The message shows the last value, for example `last value: "waiting"`.
  If the player never finds the component, the last value is `<component not found>`.
  The player keeps polling while the component is missing: it can appear later.
- A component in a closed or hidden window gives `<component not found>`, not `visible = false`.
- After a timeout the step still has a snapshot. `approve` after a timed-out run approves the state before the answer.
- The step before a `WAIT_FOR` has no snapshot and no golden. Its status is PASS, unless its action fails or the log has a hit.
- Prefer `WAIT_FOR` to `WAIT`. `WAIT` always waits the full time. `WAIT_FOR` continues as soon as the condition is true.
- The application goes on during a `WAIT` (F-41). A `WAIT` can be longer than `stepTimeoutMs`.

To record a `WAIT_FOR` step:

1. Wait until the application shows the value.
2. Click `Wait for…` in the toolbar. The recorder pauses. Clicks do not go to the application.
3. Click the component. It must have a name, real or automatic. For a component without a name, the status line
   shows `needs a name` and a proposed name. ESC or a second click on `Wait for…` cancels. ESC does
   not go to the application.
4. In the dialog, set the attribute, the regex and the timeout. The default regex matches the current value.
5. Click OK. The recorder adds the step and removes the snapshot of the step before it.

Wait until the condition holds before the next input.

## Locators

`{"name": "orders.save"}` — from `component.setName("orders.save")`, the only stable key. Fallback
`{"windowTitle": "Orders", "className": "JButton", "text": "Save", "index": 0}`. Unnamed interactive components are
listed in the report ("locator lint"). Convention: `<view>.<widget>`.

`index` counts inside one window when the locator has `windowTitle` (F-40). Without `windowTitle` (for example in a dialog
without a title), `index` counts over all windows. When two open windows have the same title, the replay uses the front
window if it has the component. If not, it uses the first window that has it. For a step that acts on the component, the
agent then writes a line to its log: `2 windows have the component ...`. `KEY` and `WAIT_FOR` write no such line.
Give the component a name to prevent this.

## Automatic names

An unnamed component can have an automatic name. The name is `@<Class>.<field>`. Example: `@OrdersPanel.saveButton`.
The agent finds the field with reflection. The component must be in a field of an application class.
Classes in `java.`, `javax.`, `sun.`, `com.sun.`, `jdk.`, `com.apple.`, `apple.` and `smoker.` are not application classes.
The source code does not change.

- Automatic names are on by default. Set `"autoNames": false` in the scenario to turn them off.
- A real name from `setName()` always wins. A component with a real name has no automatic name.
- A locator can use an automatic name: `{"name": "@OrdersPanel.saveButton"}`. The agent uses it only when it is unique in the window.
- A locator with an automatic name still finds the component after the application adds the real name.
- Paths in the golden file use automatic names. After the application adds a real name, the paths change. Run `approve` again.
- The report marks the automatic names that the run used.
- An automatic name changes when a developer renames the field or the class.
- A component in a local variable has no field. It keeps the path rule and the locator fallback.
- Layout containers (`JPanel`, `JScrollPane`, `JSplitPane`, `JToolBar`, ...) never get an automatic name, also when a field refers to them.
- A menu item gets its automatic name from the class of its menu bar or of the invoker of its popup. The name is the same when the menu is closed.

## Lint

```bash
java -jar smoker-cli.jar lint --run out/ [--emit-patch names.patch] [--baseline <file> | --write-baseline <file>]
```

`lint` reads the `run-result.json` files and the `*.lint.json` files below the `--run` folder. It prints a table with
these columns: window, class, field, type, text, label, automatic name, proposed name and source. The proposed name is
`<view>.<type>.<stem>`. Example: field `saveButton` in `OrdersPanel` gives `orders.btn.save`.

The stem comes from the first source that gives one. The source column shows it:

1. `field`: the field name without its type suffix (`saveButton` gives `save`).
2. `text`: the visible text of the component, in lower camel case (`Base URL:` gives `baseUrl`).
3. `label`: the text of the label of the component, from `JLabel.setLabelFor`.
4. `field`: a generated field name, when no other source gives a stem.

A generated field name comes from a GUI builder (`jButton1`, `btnNewButton_1`) or only names the type
(`textField_1`, `comboBox`, `tabs`). It gives a poor name, so the text and the label come first.
Example: field `jButton1` with the text `Save` gives `orders.btn.save`. HTML tags in a text do not count.

The last line is a summary: the number of unnamed interactive components, the number with a proposed name (by
source: fields, text, labels), and the number with an automatic name. `lint` exits with 0. It exits with 2 if it finds no `run-result.json` and no
`*.lint.json`, or if it cannot write the file. With a baseline, the exit code differs (see ["Lint baseline"](#lint-baseline)).
`--emit-patch` writes one Java line for each proposed name, for example `saveButton.setName("orders.btn.save");`,
with the class where the developer must add it. A component with a generated field also gets this line
(`jButton1.setName("orders.btn.save");`). A component without a field gets a comment with its text or its label.
One field gives one line, also when the component shows in more than one window.
In one window, the second equal proposal gets the suffix `2`, the third `3` (`orders.btn.ok2`).

Interactive components are buttons, menu items, text components, combo boxes, lists, tables, trees, tabbed panes,
spinners and sliders. The text field inside a spinner is part of the spinner: it gives no entry of its own.

### Lint of a session

```bash
java -jar smoker-cli.jar lint --session session/ [--emit-patch names.patch] [--baseline [<file>] | --write-baseline [<file>]]
```

`--session` takes the place of `--run`. Use only one of them: both together exit with 2.
`lint --session` reads the `*.lint.json` files beside the scenario files of the suite, and then the files of the newest folder in `runs/` that has a `job-result.json`. A folder of a run in progress or of a run that did not start does not count.
It uses the same table, summary, patch and exit codes as `lint --run`.
One result stays for each key. The lint files come first, so they win over the run.
`--baseline` and `--write-baseline` without a file use `lintBaseline` of `session.json`.
With a file, they use that file.
With `--run`, `--baseline` and `--write-baseline` need a file. `lint --run <folder> --baseline` with no file gives exit code 2 and the text `lint: --baseline needs a file`.
An error in `session.json` exits with 2. Tested (macOS): unit tests (`LintTest`, `MainTest`), `SelfTestIT` (exit code 0 on a session with two runs), and by hand on a session with a baseline (`--baseline` without a file gave `0 new`).

### Lint baseline

```bash
java -jar smoker-cli.jar lint --run out/ --write-baseline lint-baseline.json
java -jar smoker-cli.jar lint --run out/ --baseline lint-baseline.json
```

The baseline file holds the lint results that the team accepts. Only a new result fails the pipeline.

1. `--write-baseline` writes all current results, sorted by key, and exits with 0. Commit the file.
2. `--baseline` prints the table and the summary of the results that are not in the file. It then prints
   `lint: <n> result(s), <m> in the baseline, <k> new, <f> baseline entries not found`.
3. `--baseline` exits with 1 when `k` is more than 0, else with 0. An entry that is not found does not fail the run:
   the component got a name, or the run did not show that window.
4. `--baseline` exits with 2 when the file does not exist, cannot be read or is not a path. `--baseline` and `--write-baseline`
   together exit with 2. There are two options on purpose: a lost baseline file must fail, not write a new baseline.
5. `--emit-patch` works as before, on all results.

The identity of a result is its baseline key. The window title and the proposed name are not part of it.
A change of the proposal rules or of a title does not make an old result new.

- A result with a field: `field|<class>|<field>`.
- A result with a text and no field: `text|<class>|<type>|<text>`.
- Other results: `none|<class>|<type>`.

Results with the same key are one entry. A change of the text of a component without a field gives a new result.
Only `key` is read back. The other entries help a person who reads the file or a diff. Tested on the demo (SelfTestIT).

The web UI writes the same file for a session with the button `Write baseline` (WP-12, R-61): see ["Baseline and undo from the UI"](web-ui.md#baseline-and-undo-from-the-ui).
The server copies the old file to its undo store first, and `Undo` puts it back. Not tested: the button in a browser.

### Lint without a run

The recorder also writes the lint. At each `Save`, it writes `<scenario>.lint.json` beside the scenario. The file
holds the components of all snapshots of the record session, and of one more snapshot at the save. That snapshot
is for the lint only: it gives no golden. A record session with no steps thus also gives a lint.

To find the components that need a name, without a scenario:

1. Start `record`.
2. Click `Record` in the toolbar. The title of the toolbar must end with `RECORDING`.
3. Open each window, dialog and tab of the application. Each click is a step, and each step takes a snapshot.
4. Close the dialogs, and click `Save`. The snapshot of the step that opened a dialog keeps the dialog in the lint.
   Then close the application.
5. `record` prints the summary line and the path of the lint file.
6. Run `lint --run scenarios/ --emit-patch names.patch` for the table and the patch.

`Save` without `Record` writes the lint of the windows that show at the save only.

The lint only sees the components that showed. A tab that you did not open is not in the lint.
Each save replaces the lint file: it holds the last record session only.
