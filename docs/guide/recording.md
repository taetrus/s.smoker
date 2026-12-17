# Record a scenario

The recorder toolbar, what the recorder writes, and the record folder of a session. Overview and quick start: [README](../../README.md).

## Recorder toolbar

- The recorder starts paused. Click `Record` to record the clicks. The title of the toolbar ends with `paused` or
  `RECORDING`, and the toggle shows `● Record` or `❚❚ Pause`. At the start, the status line shows
  `paused: click Record to record the clicks`.
- `Save` with no steps while the recorder is paused adds `no steps: the recorder is paused, click Record to record the clicks`
  to the save message. A save with no steps still writes the lint file (see ["Lint without a run"](scenarios.md#lint-without-a-run)).
- The toolbar takes no focus: the application keeps it when the toolbar shows and when you click the toolbar. The keys
  thus go to the application. You cannot use the keyboard in the step list or copy text from the right pane.
  The dialogs of the toolbar (`Rename`, `Group...`, `Wait for…`) take the keyboard.
- A click on the toolbar ends the text input of the current field: the recorder writes its `SET_TEXT`.
  A table cell edit stays open. End the edit before you click `Pause` or `Save`.
- A modal dialog of the application can block the toolbar. Close the dialog, then click `Save`.
- The status line shows `password field: typing is not recorded` at the first key that changes a password field:
  a character, Backspace or Delete. It shows the warning once each time the field gets the focus.
- The right pane of the toolbar shows the changes of the selected step: the difference between its golden and the golden
  of the nearest earlier step. It shows `no changes`, `first golden: no earlier step to compare`, or the reason why the
  step has no golden (`snapshot pending...`, `no snapshot: WAIT_FOR follows`, `no golden: run and approve`).
- `Group...` sets the group of the selected step. An empty name removes the group. The list shows the group as a
  header line above the step. A header is not a row: you cannot select it.
- `Up` and `Down` move the selected step one row. The step keeps its id, its name and its group. A golden holds the
  state after all steps before it, so the goldens of the two steps that changed places are wrong. The recorder removes
  both and marks them `(no golden: run and approve)`. `Save` writes the golden file without them. The next run gives
  `NO_GOLDEN` for them, and `approve` repairs them.
- `Delete` keeps the goldens of the later steps.
- A recorded `SET_CELL` has no golden. The input that ends the cell edit acts before the recorder can take the
  snapshot: a check box toggles, Enter moves the selection, a button acts. The step shows
  `(no golden: run and approve)`. The next run gives `NO_GOLDEN` for it, and `approve` repairs it.
- A cell edit that a button action ends (for example a click on `Save` while the cell is open) gives `SET_CELL`
  directly before the `CLICK`.
- Enter or Tab that ends a cell edit and moves the selection of the table gives a `KEY` step after `SET_CELL`
  (`ENTER` or `TAB`, on the table when it has a name). The replay then moves the selection too. This `KEY` step gets
  its golden at record time, unless a fast click follows before the recorder sees the end of the edit. Then `SET_CELL` and
  the `KEY` step come before the step of the click, and the `KEY` step has no golden. Escape cancels the edit and gives no step.
- The step ids can be out of order after a move or after such an insert. The ids stay as they are.
- The toolbar writes its status line, the Record toggle and the step list to the record log.

## Recorder notes

- Give each item of a context menu a name (`setName`). The replay does not find an item without a name in a
  heavyweight popup (a popup that does not fit in the window: Swing shows it in a window of its own).
- The recorder does not record the keys inside a cell edit. The edit gives one `SET_CELL` when it ends. Enter or Tab
  that moves the selection is the exception (see above).
- Enter or Tab that ends a cell edit with no change of the value gives no step, also when it moves the selection.
  Add a `SELECT` step for the new row if a later step needs it.
- A password field as cell editor gives no step. The status line shows `password field: a table cell edit is not
  recorded. Add a SET_CELL step by hand, or set the value outside the scenario.`
- A spinner with a custom editor (not a `JSpinner.DefaultEditor`) gives no step for an arrow click or a typed value.
  The status line shows `spinner with a custom editor: the value is not recorded` once for each spinner.
- A list (`JList`, not the list of a combo box), a table (rows) and a tree give `SELECT` at the release of the mouse button,
  with the selection after the release (F-37). One item gives `value` (a tree: `path`), two or more give `values` (a tree:
  `paths`), the lead last. So a Shift-click, a Ctrl-click (Command on macOS) and a drag give the selection that the component
  shows. A click, Shift-click or Ctrl-click that adds to the selection of the last step, when that step is a `SELECT` of the
  same component, changes that step and does not add one: a series of Ctrl-clicks gives one step. A plain click or a drag
  gives a new step. A release that leaves the selection as it was before the press gives no step (the expand handle of a
  tree, a click below the rows, the second click of a double-click, which gives its `CLICK`). A single plain click on the
  row that is already selected is the exception: it gives a new `SELECT` step, as before. An empty selection gives
  no step. The standard list of Swing moves a single selection on a drag; a table selects the range. A list selects a range
  on a drag only when the list of the application does that. A click on a check box cell starts a cell edit at the press;
  the click then reads the selection.
- On a list, a table or a tree, a key that moves the selection gives `SELECT` with the selection after the key, not a `KEY`
  step (F-37): the arrows, Home, End, Page Up and Page Down (with or without Shift, Ctrl or Command), Space,
  Ctrl+A or Command+A, and each other key without Ctrl, Alt or Command (for example a letter of the search of a list or a tree). The recorder reads the selection at the release of
  the key. Keys that follow each other change the step of the earlier keys, so five presses of Down give one step.
  A click before the keys keeps its own step (a click on item 1 and Down twice give two steps); a click also ends the series. A key that leaves the selection as it was gives no step. Enter, Tab, Esc, Delete and the F-keys
  stay `KEY` steps. The expand and collapse of a tree node with Left or Right give no step (the snapshot shows the rows).
  A selection of cells or columns of a table is not recorded: only the rows.
- A pick with the mouse in a combo box list gives `SELECT` on the combo box with the text of the item. Typed text of an editable
  combo box gives `SET_TEXT` on the combo box, and the replay commits it. The arrow gives no step (F-32). A pick with the
  keyboard gives no `SELECT`. The replay sets the text without keys: an application that filters the list in a `KeyListener`
  shows another list in the replay (seen on `p2.product`).
- The close of a dialog gives `CLOSE_WINDOW`, also the close of a frame while another frame shows. A close by application
  code gives no step. Code that posts `WINDOW_CLOSING` to the event queue looks like the close button (F-33, not tested).
- The recorder records a right-click at the press, on each platform.
- The recorder does not record an expand or a collapse of a tree node through its handle. The snapshot shows the
  rows of the tree, so the golden of the next step has the change.
- A cell edit that stays open while you act outside the table is part of the goldens of these actions. Its `SET_CELL`
  comes where the edit ends. While the editor of one table stays open, the recorder does not record an edit in a
  second table.

## Record folder

`record --session <folder> --agent <agent jar> --scenario <key> [--new] [--home <folder>] [--build <folder>] [--running]` records one scenario (`--running`: see ["Record in the running application"](running-application.md#record-in-the-running-application-wp-15-r-82)) of a session (WP-13, R-63).
The command shows no toolbar. The web UI controls the recorder through the files of `<session>/record/`. You can start the command by hand too.
`<key>` is the name of the scenario file without `.json`. With `--new`, `<key>` is the name of a new scenario.
The command works in these steps:

1. It reads `session.json` and the suite file, as `run --session` does.
2. It checks the key. Without `--new`, the key must be a scenario of the suite, and the scenario file must pass the check of `record`.
   With `--new`, no scenario of the suite can have the key (case ignored). The name must have 1 to 64 characters of `A` to `Z`, `a` to `z`, `0` to `9`, `-` and `_`, and must not start with `--` (F-61).
   The suite must have a folder entry in `scenarios`: the new scenario goes into the first folder entry. A suite with only a folder entry and no scenario file is permitted with `--new`.
3. It takes the machine lock, as `run --session` does (the folder is `--home`, default `<user home>/.smoker`). It tries for at most 2 s and does not wait longer.
   When another job or recording holds the machine lock, the command prints `record: the machine is busy`, ends with exit code 3, and changes no file of `record/`. The lock stays until step 9.
   Then it makes `record/` and takes an exclusive lock on `record/record.lock`. It waits at most 2 s for the lock.
4. When `record/` has a `record.json`, the folder holds the files of an earlier recording: the command deletes each entry except `record.lock`.
   A folder without `record.json` keeps its files, so a `stop-request` or a command that came before this step stays.
   Then it writes `.gitignore` and `record.json`. Without `--new`, it copies the scenario file and its golden file to `draft/`. It does not copy the lint file.
5. It runs the `before` commands of the suite, with the rules of a run. Their output goes to `record/before-<n>.log`.
6. It starts the application with the agent in record mode. The output goes to `record/app-output.log`.
7. It waits for the end of the application, with no time limit.
8. It runs the `after` commands of the suite, always (`record/after-<n>.log`), and stops the background processes of `before`.
9. It writes `record-result.json` and releases the lock.

The command writes no file of the session outside `record/`, prints no lint summary and deletes no old run.
The agent configuration file `record/agent.cfg` has `mode=record`, `scenario.1=<record>/draft/<key>.json`, `controlDir=<record>`,
`stopFile=<record>/stop-request`, the `log.<n>` keys of the suite, and the other `agentConfig` keys of the suite except the keys that only a replay uses
(`stopOnFail`, `failLevel`, `failRegex`, `allowRegex`, `logPattern`, `screenshots`). The agent jar and the CLI jar must be from the same build: an older agent refuses the key `controlDir`.

The file `record/stop-request` ends a recording. Its content has no meaning. The command looks for it before each `before` command,
before the application start, and each 500 ms while the application lives. When it exists, the command starts no other `before` command and no application.
The agent sees the file too and stops the application. When the application is alive 3 times `stopTimeoutMs` (the key of the suite, default 10 000 ms) after the command saw the file,
the command stops it with force. Ctrl+C on the command stops the application, runs the `after` commands, writes `record-result.json` with `exit` -1 and releases the lock.

| case | text on stderr | exit code |
|---|---|---|
| `--session` with `--app` or `--log` | `record: --session cannot be used with --<option>` | 2 |
| another option than `--session`, `--agent`, `--scenario`, `--new`, `--home`, `--build` | `record: --<option> is not permitted with --session` | 2 |
| `--scenario` holds `/` or `\`, or ends in `.json` | `record: with --session, --scenario is a scenario key, not a path` | 2 |
| a wrong session file, suite file or scenario file | `record: ` and the text of the check | 2 |
| the key is not a scenario of the suite | `record: no scenario <key>` | 2 |
| `--new`, and the key exists (case ignored) | `record: the scenario <key> exists` | 2 |
| `--new`, and the name starts with `--` (F-61) | `record: --<rest> is not permitted with --session`: the command line reads the name as an option | 2 |
| `--new`, and the name breaks the rule | `record: the name "<name>" is not valid: use 1 to 64 letters, digits, - and _` | 2 |
| `--new`, and the name is the name of a file of a run folder (F-49) | `record: the name "<name>" is reserved: a run folder uses it` | 2 |
| `--new`, and the suite has no folder entry | `record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.` | 2 |
| another recording holds the lock after 2 s | `record: a recording of this session is in progress` | 2 |
| the machine lock is held (another job or recording) | `record: the machine is busy` | 3 |
| `--home` is not a path | `record: --home is not a path: <text>` | 2 |
| the home folder cannot be made, or another error of the machine lock | `record: cannot take the machine lock in <path>: <reason>` | 2 |
| a `before` command failed | `suite: before[<n>]: ...`; `record-result.json` has `error` | 2 |
| the application ended, with any exit code, or after a stop | — | 0 |

The errors of the first nine rows make no file, except `record/` and `record.lock` for the row of the record lock.
The three rows of the machine lock make no file in the session folder. They can make the home folder and `<home>/machine.lock`.

The files of `record/`. Each file has one writer.

| file | writer | content |
|---|---|---|
| `record.lock` | CLI | The CLI holds a lock on it while the recording is in progress (as `run.lock`). The file stays. |
| `.gitignore` | CLI | One line, `*`. Git then ignores the folder. The `.gitignore` of the session does not change. |
| `record.json` | CLI | `{ "schemaVersion": 1, "id": "<UTC start as a run id>", "key": "<key>", "newScenario": false, "startedAt": <ms> }`, and `"build": "<absolute path>"` when the suite has the token `{build}` (WP-14). Written atomically, one time. |
| `agent.cfg` | CLI | The agent configuration file. |
| `draft/<key>.json`, `draft/<key>.golden.json`, `draft/<key>.lint.json` | CLI (copy at the start), then the agent | The scenario files of the recorder. |
| `commands.jsonl` | server | One command on each line. |
| `events.jsonl` | agent | One event on each line. |
| `stop-request` | server | Its existence asks for the end of the recording. |
| `app-output.log` | CLI | The output of the application, with the `[smoker]` lines (the record log). |
| `cli-output.log` | server | stdout and stderr of the child process `record --session`. |
| `saved.json` | server | `{ "saveId": "<id>", "at": <ms> }`: the last save that is in the session. Written atomically. |
| `record-result.json` | CLI | `{ "endedAt": <ms>, "exit": <n>, "stopRequested": <bool>, "forced": <bool>, "error": "<text>" }`. Written atomically, at the end. |

In `record-result.json`, `exit` is the exit code of the application. It is -1 when the application did not start (a failed `before` command, a stop request before the start, a start error) or when Ctrl+C ended the command. It is -999 when the application still lived 10 s after the stop with force (`forced` is then true).
`forced` is true when the command stopped the application with force. `error` holds the text of a start failure (a failed `before` command,
an application that did not start); else the field is absent.
