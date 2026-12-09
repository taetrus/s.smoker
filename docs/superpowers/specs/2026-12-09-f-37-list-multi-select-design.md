# F-37: several selected items of a list (short design)

Date: 2026-12-09. Approved by the owner on 2026-12-09 (plan in the session; "go").

## Intent

The owner recorded a selection of several items of a `JList` and got one item.
All of these must record correctly: Ctrl-click, Shift-click, and a drag.
The replay must give the same selection, and a run must see a different selection.

## Cause

- `Recorder.onMouse` read a list only at `MOUSE_CLICKED`, and wrote `getSelectedIndex()`, the smallest index.
  - A Shift-click range gave its first item.
  - A drag gives no `MOUSE_CLICKED`, so it gave no step.
  - Each Ctrl-click gave its own step, and each step held the smallest index.
- `ActionExecutor.select` called `setSelectedIndex`, which always selects one item.
- The snapshot held `selectedIndex` only, so a run did not see the difference.

## Approaches

1. **The end state of the selection (chosen).** At the release of the mouse button, the recorder writes the selection that the list shows. The replay sets that selection.
2. Each gesture with its keys, replayed as gestures. Rejected: the result depends on the selection before the step, and a drag is hard to replay.

The owner was not sure which way to go. The choice of approach 1 is my call.
The reason: the application reacts to the selection, not to the keys that made it.
To stay close to a real user, the replay also restores the lead (the item that was clicked last).

## Design

- **Recording.**
  - For a `JList` (not the list of a combo box), the recorder reads the selection at `MOUSE_RELEASED` of button 1, in `invokeLater` (after Swing processed the event).
  - The second click of a double-click goes on to the `CLICK` with a row (spec 6.2).
- **Format.**
  - One item: `value`, as before.
  - Two or more items: the new field `values`. Each entry is an index or an item text. The last entry is the lead, and the other entries are in ascending order.
  - A lead that is not selected (an item taken away with Ctrl) is not in the list.
- **Merge.**
  - With Shift, Ctrl or Command held, the new selection replaces that of the last step when it is a `SELECT` of the same list. The step then waits for a new snapshot.
  - A plain click or a drag gives a new step.
  - A selection equal to that of the last step gives no step.
  - An empty selection gives no step.
- **Replay.**
  - The replay clears the selection, then adds each entry in its order, while the selection model is adjusting.
  - Error texts:
    - `the list allows one selected item` (`SINGLE_SELECTION`)
    - `item not found in list: <entry>`
    - `SELECT with values needs a JList, not <type>`
    - `the list did not take the selection [...]`
- **Snapshot.**
  - `selectedIndices` (ascending), only for a list with two or more selected items. An existing golden therefore does not change.
  - The attribute is in `GoldenCodec`, `SnapshotDiff` and `IgnoreRules.KNOWN_ATTRIBUTES` (an F-35 rule can name it).
- **Check and editor.**
  - `SELECT` needs `path`, `values` (one or more texts) or `value`.
  - The step form has the field `Items` (one entry on each line).

## Found during the build

The standard list of Swing (`BasicListUI.Handler.mouseDragged`) calls `setSelectionInterval(row, row)`, so a plain drag moves a single selection.
A drag selects a range only when the list of the application does that.
The recorder reads the end state, so it records what the list shows in both cases.
The test `RecorderPlaceTest.aDragRecordsTheRange` adds a listener that stands in for such a list.

## Non-goals of part 1

- Several rows of a `JTable`.
- A selection with the keyboard (Shift+arrow, Ctrl+A).
- A `JTree` with several paths.
- `WAIT_FOR` on `selectedIndices`.

## Part 2 (second pull request; owner decision 2026-12-09)

The owner needs tables, trees and the keyboard too, in a second pull request after part 1.
The owner restarts the session between the two parts. The rule stays the same: the recorder writes the selection that the component shows, at the end of the gesture.

| Component | Mouse (click, Shift, Ctrl, drag) | Keyboard | Format |
|---|---|---|---|
| `JList` | part 1 | part 2 | `value` / `values` |
| `JTable` (rows) | part 2, same rules as the list | part 2 | `value` / `values` (view row indices, the lead last) |
| `JTree` | part 2, same rules as the list | part 2 | `path` / new `paths` (a list of label paths, the lead last) |

- **Keyboard, today (from the code of `Recorder.onKey`):** a plain arrow key and Shift+arrow give no step, so a move of the selection with the keyboard is lost. Ctrl+A gives a `KEY` step.
- **Keyboard, part 2:**
  - The selection keys are the arrows, Home, End, Page Up and Page Down (with or without Shift or Ctrl), Ctrl+A and Ctrl+Space (Command on macOS).
  - A selection key on a list, table or tree that changes the selection gives a `SELECT` with the end state, not a `KEY` step.
  - Consecutive key moves on the same component change the last `SELECT` of that component, so five presses of Down give one step. (Changed in the build: only a step that keys made; see "Built in part 2".)
  - Enter, Tab, Esc, Delete and the F-keys keep their `KEY` steps. The `EndKey` rule of a cell edit stays.
- **Snapshot:** `selectedIndices` also for a table (rows) and a tree (rows), only for two or more.
- **Replay:**
  - Table: clear the selection, then `addRowSelectionInterval` for each entry, in order.
  - Tree: `paths` in order, so the last path is the lead. Confirm the lead rule of `DefaultTreeSelectionModel.setSelectionPaths` in the JDK 8 source.
- **Out of part 2:** cell or column selection of a table, the expand and collapse of a tree, and `WAIT_FOR` on `selectedIndices`.

### Built in part 2 (branch `f-37-part-2-table-tree-keys`)

- The recorder keeps the selection before the press of the mouse. A release that leaves the selection as it was gives no step.
  This replaces the old rule of the tree (no step for a click outside a row, for example on the expand handle) for the three components.
  A single plain click on a row that is already selected still gives a new `SELECT` step, as before part 2 (owner decision 2026-12-09: the application can act on that click).
- A click on a check box cell starts a cell edit at the press, and the edit takes the release. The `MOUSE_CLICKED` then reads the selection (found by `RecorderCellEditTest.checkBoxCellRoundTrip`).
- Keys change only a step that keys made (`keyStep`). A click before the keys keeps its own step (owner decision 2026-12-09): a click on item 1 and Down twice give two steps.
- Keys: the recorder keeps the selection at the first key press of a move. The key release reads it again. The selection keys, and each key without Ctrl, Alt or Command that is not Enter, Tab, Esc, Delete or an F-key (for example a letter of the search of a list), give no `KEY` step. A mouse press ends the move.
- The replay of `values` on a table uses the row selection model. The replay of `paths` uses `JTree.setSelectionPaths`: in the JDK source (`DefaultTreeSelectionModel.setSelectionPaths`) the last new path becomes the lead.
- The snapshot gives `selectedIndices` for a table (`getSelectedRows`) and a tree (`getSelectionRows`, sorted), only for two or more.
- The editor has the field `Paths`: one label on each line, and an empty line between two paths.
