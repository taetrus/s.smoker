# WP-16 Web UI redesign: look, layout and flows — design

Date: 2026-12-05. Requirements: new, R-67 to R-72 (section 2).
Source: the conversation with the owner of 2026-12-05 and the decision page of the same day.
Base designs: the WP-10, WP-11, WP-12 and WP-13 designs in `docs/superpowers/specs/`. This document changes only what
it names. It replaces section 8 "Look: Quiet" and rule 8 (scale) of the WP-10 design.
Mockup: `docs/superpowers/specs/2026-12-05-wp-16-web-ui-mockup.html` (static, no data, not the product code).
Direction contract: `.impeccable/surfaces/smoker-ui-src-main-frontend.md`. Product record: `PRODUCT.md`.

Facts in this document come from the code on `master` c453e36, read on 2026-12-05.
Nothing in this document is built or tested. Section 21 lists what is not confirmed.
A reviewer read the document against the code on 2026-12-05; its findings are in the text.
The owner approved the document and the mockup on 2026-12-05.

## 1. Intent

The owner said on 2026-12-05 that the web UI looks generic ("AI slop") and named eight defects.

Look:

1. Generic look: grey ground, blue accent, white boxes with an 8 px radius. Nothing says `s.smoker`.
2. Wasted space: `.page` is a column of 880 px at the left; half of a 1280 px screen is empty.
3. Weak hierarchy: PASS, FAIL and ERROR do not stand out.
4. Too much text: hint lines, status lines and long sentences.

Flows:

5. A failure is 4 clicks away (Session, Runs, Run, Scenario, Step).
6. The Overview is not a workplace: three cards and `Run`.
7. Scenario work is split over four pages (view, step, edit, record).
8. The record page is hard to read: bar, status line, hint line, list and preview compete.

The users are developers and testers of the Swing application. They work on Windows, with the application on the
first monitor and the browser on the second monitor (owner, 2026-12-05).

The owner chose the direction **Developer Console** on the decision page after five hands, and asked for a light theme
and a theme switch with System, Dark and Light (2026-12-05). The owner also liked the direction Safety Signs; this
design takes its status shapes (designer decision D-1).

## 2. Goals, non-goals, anti-goals

Goals:

- **R-67 One design system with two themes.** Each page uses the system of section 5 (`DESIGN.md` records it after
  the build). The UI has a dark and a light theme and a switch with System, Dark and Light. System is the default.
- **R-68 A failure comes first.** A run opens on its first failed step, with the difference on the screen. The list
  of scenarios, the steps of the selected scenario and the detail of the selected step are visible together at
  1280 px. One key and one button go to the next failed step.
- **R-69 The session page is a workplace.** It shows the result of the last run, the list of things that need an
  action, and the last runs. `Run` is in the top bar of each session page, and a run in progress shows there.
- **R-70 One place for a scenario.** The list of scenarios, the steps of a scenario, the detail of a step, the editor
  and the start of a recording are in one view.
- **R-71 A record page that reads at a look.** One state line, the step list as the main element, one side panel for
  the preview, the pick result or the `Wait for…` form, one message line.
- **R-72 Dense layout, short text.** At 1280 px a page uses the full width. Each page has one line of state. A hint
  shows only where the user cannot go on without it.

Non-goals:

- A change to a function, to the API contract or to a server rule of WP-10 to WP-13, other than section 14.
- `report.html` (`HtmlReportWriter`). It keeps its look.
- A new page for WP-14 or WP-15.
- A CSS framework, a UI component library or a chart library.
- A login, a setting for each user of the PC, or a theme setting in `session.json`. The theme is one setting of the
  home folder of `ui` (section 6).
- A layout for a width below 480 px.
- A translation of the UI. The texts stay English.

Anti-goals:

- A status that the user reads from colour only.
- A screen where a passed step is as loud as a failed step.
- Decoration that has no function: a shadow on a panel, a gradient, a card in a card, an icon without a meaning.
- A new page for each level of the data.

## 3. Constraints

- The CSP is `default-src 'self'; frame-ancestors 'none'` (`UiServer.java:56`). No font from a CDN, no `data:` URI,
  no inline `<style>`, no inline `<script>` and no `style=` in `index.html`.
- `UiServer.contentType` serves `woff2`, not `woff` or `ttf`. A font is a hashed `woff2` file in `/assets/`.
- `<div id="root">`, the SPA fallback and the output folder `smoker/ui/static` stay (`UiServerTest`, `SelfTestIT`).
- Plain CSS with variables (WP-10 design, section 9).
- The quality rules 1 to 7 and 9 of the WP-10 design, section 8, stay: contrast 4.5:1 for text and 3:1 for marks,
  focus and field borders; semantic elements; keyboard; one SVG icon set; correct from 480 px; control and page
  states; motion of 150 to 200 ms and none with reduced motion; `impeccable detect`.
- The behavior rules of WP-11 to WP-13 that the pages carry stay (section 16).
- Java 8 for the server change of section 14. No new Java dependency.
- npm packages are permitted through the Nexus proxy (owner, 2026-12-05). This design adds two font packages.

## 4. Approaches

1. **Three panels that stay (chosen).** Scenarios, steps and detail are three panels of one view. Each selection has
   an address. This is the sketch that the owner chose. It answers defects 2, 5 and 7 with one layout.
2. Two panes, a list and a detail. Fewer changes. The scenarios and the steps then share one column, and a run with
   20 scenarios hides the steps of the selected scenario.
3. New style on the present pages. The smallest change. It does not answer defects 5 to 8. Rejected: the owner
   asked for new flows.

## 5. Design system

`DESIGN.md` is written after the build from the built UI (Impeccable rule). This section is the input for the build.

### 5.1 Colour

Colour carries state and nothing else. One accent marks the primary action and the selection.

| Role | Variable | Dark | Light |
|---|---|---|---|
| Ground | `--bg` | `#1b1d21` | `#f2f3f1` |
| Raised (head of a panel, menu) | `--raised` | `#22252a` | `#fafaf9` |
| Selection | `--sel` | `#262a30` | `#e4e7ea` |
| Seam (1 px rule between panels and rows) | `--seam` | `#2e3238` | `#d0d4d7` |
| Border of a control or a field | `--border` | `#717882` | `#7d848c` |
| Text | `--ink` | `#e6e8eb` | `#1b1d21` |
| Second text | `--ink-2` | `#9aa1ab` | `#565d66` |
| Failed, error, hang | `--fail` | `#f2777a` | `#b3262b` |
| Caution, no golden | `--warn` | `#ffcc66` | `#855400` |
| Passed | `--pass` | `#99cc99` | `#2a6e3f` |
| Accent (primary action, selection edge, running) | `--accent` | `#6699cc` | `#245a9c` |
| Text on the accent | `--on-accent` | `#14161a` | `#ffffff` |

Computed contrast against `--bg`, `--raised` and `--sel` (WCAG formula, 2026-12-05; not measured in a browser):
dark `--ink-2` 6.48, 5.90, 5.53; dark `--fail` 6.18, 5.63, 5.28; dark `--accent` 5.62, 5.12, 4.80;
light `--ink-2` 5.98, 6.38, 5.36; light `--fail` 5.84, 6.23, 5.24; light `--warn` 5.78, 6.16, 5.18;
light `--pass` 5.55, 5.91, 4.97; light `--accent` 6.25, 6.66, 5.61. `--border`: 3.05 or more on each ground.

Rules:

- **State colour rule.** `--fail`, `--warn` and `--pass` show a status. No other element uses them.
- **Quiet pass rule.** A passed row uses `--ink-2` for its text. A failed row keeps `--ink`.
- **One accent rule.** `--accent` is on the primary action of a view, on the 2 px edge of the selected row, on the
  focus ring and on the mark `Running`. A link uses `--ink` with an underline.
- **Seam rule.** Panels and rows are divided by 1 px seams. No panel has a shadow. No element is a card.
  One shadow is permitted: a menu or a tooltip that floats above the panels.

### 5.2 Type

- Sans: Onest (variable, weights 400 to 600), from the package `@fontsource-variable/onest` 5.3.1 (OFL-1.1).
- Mono: Azeret Mono (variable, weights 400 to 500), from `@fontsource-variable/azeret-mono` 5.3.0 (OFL-1.1).
- Subsets: `latin` and `latin-ext` (Turkish letters). The build copies the `woff2` files to `/assets/` with a hash.
  `vite.config.ts` gets `build.assetsInlineLimit: 0`.
- The mono face is for ids, locators, actions, values, times, counts and paths. Names and sentences are never mono.
- Scale in rem at a 16 px root: 0.6875 (label, capitals, tracking 0.12em, weight 600), 0.75 (mono), 0.8125 (second
  text), 0.84375 (body, line height 1.45), 1 (title of a detail), 1.375 (verdict count). No other size.
- Figures in tables use tabular figures.

### 5.3 Shape, space and motion

- Radius 4 px on buttons, fields and menus. Panels, rows and marks have no radius, except the round marks.
- Heights: top bar 44 px, head of a panel 36 px, row 32 px (34 px for a scenario row), button and field 30 px.
  A target that the user clicks is 24 px high or more.
- Space steps: 4, 8, 12, 16, 20 px.
- Motion: 160 ms for a state change of a control. The mark `Running` pulses (1.2 s). With reduced motion, no
  transition and no pulse.

### 5.4 Status marks

Each status has a shape, a colour and a text. The text is in the same row or in the accessible name of the mark.

| Status of the data | Text (as today) | Shape | Colour |
|---|---|---|---|
| `PASS` | `Passed` | dot, 8 px | `--pass` |
| `FAIL` | `Failed` | square with a cross, 12 px | `--fail` |
| `ERROR`, `HANG` | `Error`, `Hang` | square with a cross, 12 px | `--fail` |
| `NO_GOLDEN` | `No golden` | triangle, 12 px | `--warn` |
| `NO_RESULT`; a scenario that did not run (`notRun`, section 14) | `No result`; `Not run` (new text) | ring, 8 px | `--ink-2` |
| run in progress | `Running` | ring, 8 px, pulse | `--accent` |
| waits for its turn | `Waiting` | ring, 8 px | `--ink-2` |
| stopped by the user | `Stopped` | square outline, 12 px | `--ink-2` |

A run in progress and a stopped run are not a failure (`Status.tsx:23` today). The marks are SVG in `Icon.tsx`.

### 5.5 Components

- **Panel.** A region with a head (label in capitals at the left, count or actions at the right) and a body that
  scrolls. Panels stand side by side with a seam between them.
- **Row list.** Rows of 32 px: mark, id in mono, text, value at the right. The selected row has `--sel` and a 2 px
  accent edge at the left. A row is a link; the list is a `nav` or a `ul` (not a `table`) unless it has columns.
- **Fact rows.** Label in capitals, 140 px; value. A seam below each row.
- **Difference.** The golden value as a line with `-` in `--ink` (the expected value is neutral, as in the WP-10
  design), the value of the run as a line with `+` in `--fail`, both mono. The sign is text, so the lines read
  without colour.
- **History strip.** One cell for each of the last 20 runs, newest at the right: a cell of half height in
  `--border` for passed, a cell of full height in `--fail` for failed, an outline in `--border` for no golden and
  for no result. Each cell is a link to that run
  with an accessible name (`Run <time>: Failed`).
- **Buttons.** Default: 1 px `--border`, `--raised` fill. Primary: `--accent` fill, `--on-accent` text; one on
  the screen at a time. `Run` in the top bar has the primary style on the session workplace only. On each other
  view it has the default style, and the primary is the action of the view (`Approve`, `Save`). A button that writes (approve, save, baseline, undo, delete) stands alone: 16 px or more of space
  around it, and a second text that says what it writes and that the user can take it back.
- **Segmented control.** For the theme switch and for the navigation of the top bar.
- **Question.** `Ask` stays an inline question in the panel, not a modal dialog.
- **Tabs, fields, the copy button, alerts, empty states, the loading state** keep their behavior and get the tokens.
  An alert is a row with a mark and a seam, not a box with a tint.

## 6. Theme switch (R-67)

- A segmented control with three options is at the right of the top bar on each page: `System`, `Dark`, `Light`.
  Each option is an icon (screen, moon, sun) with the text as its accessible name and as a tooltip. The group has
  the accessible name `Theme`. It is a radio group: arrow keys move, the choice applies at once.
- `System` follows `prefers-color-scheme` and follows a change of the PC setting while the page is open.
- The choice is a user setting (owner, 2026-12-05). The server keeps it in `<home>/settings.json` (section 14.2),
  so it stays after a restart of `ui`, on another port and in another browser. The browser keeps nothing.
- The theme is the attribute `data-theme` on `<html>` (`dark` or `light`; absent means System). The server writes the
  attribute into the page that it serves (section 14.2), so the first paint has the right theme and the page needs
  no inline script. `tokens.css` defines the dark set for `:root`, the light set for `[data-theme=light]`, and the
  light set in `@media (prefers-color-scheme: light)` for `:root:not([data-theme])`. `color-scheme` follows the
  theme, so native controls and scroll bars match.
- A click on an option sets the attribute at once and sends `PUT /api/v1/settings`. When the request fails, the
  page keeps the theme until the next load and shows that the choice is not saved.
- A second tab takes the new theme at its next load.
- The Vite dev server does not write the attribute: there the theme starts as System (development only).
- Screenshots of a run and `report.html` do not change with the theme.

## 7. Shell and navigation

One frame for all pages: the top bar, then `main`, which fills the rest of the window. Panels scroll, the window
does not (at 760 px and more).

Top bar, 44 px, left to right:

1. The wordmark `s.smoker`, a link to Home.
2. In a session: the navigation `Workplace`, `Scenarios`, `Runs`, `Names`, `Settings` (segmented, `aria-current`).
3. A spacer.
4. In a session: the session name in mono, a button that opens the list of sessions (a menu with the sessions and
   `All sessions`).
5. The theme switch.
6. In a session: the run control (section 8.3), the last element.

This is the order of the direction contract.

The breadcrumb, `TopBar.tsx` and `SessionTabs.tsx` go. Each view sets the document title and one `h1`
(visually small: the head of the first panel or the detail title). A skip link goes to `main`.

Addresses (all present addresses stay valid):

| Address | View |
|---|---|
| `/` | Home: the sessions |
| `/sessions/new` | New session |
| `/sessions/:id` | Session workplace (section 8) |
| `/sessions/:id/runs` | All runs of the session |
| `/sessions/:id/runs/:runId` | Run workbench; goes to the first failed step, else to the first scenario (replace) |
| `/sessions/:id/runs/:runId/:key` | Run workbench, scenario selected |
| `/sessions/:id/runs/:runId/:key/:stepId` | Run workbench, step selected; `?tab=` as today |
| `/sessions/:id/scenarios` | Scenario workbench; goes to the first scenario when there is one (replace) |
| `/sessions/:id/scenarios/:key` | Scenario workbench, scenario selected |
| `/sessions/:id/scenarios/:key/edit` | Scenario workbench, edit mode (before `:stepId` in the route order) |
| `/sessions/:id/scenarios/:key/:stepId` | Scenario workbench, step selected |
| `/sessions/:id/record` | Record page |
| `/sessions/:id/names`, `/sessions/:id/settings` | Names, Settings |

Width rules:

- 1100 px and more: three panels side by side.
- 760 to 1099 px: the first panel becomes a select control in the head of the second panel; two panels show.
- Below 760 px: one column. The order is detail, steps, scenarios; a link `Back to the steps` is above the detail.
  The window scrolls. The navigation of the top bar becomes a menu button.

## 8. Session workplace (R-69)

Address `/sessions/:id`. It replaces the Overview. Data: `GET /sessions/{id}`, `GET .../runs` (panel 3)
and, when the session has a last run, `GET .../runs/{lastRun.id}` (with the new fields of section 14).

### 8.1 Panels

1. **Needs action** (360 px). The rows, in this order:
   - one row for each scenario of the last run, when it applies. A scenario that failed (`FAIL`, `ERROR`, `HANG`,
     not `notRun`): mark, scenario, the id of the first failed step, the count of differences and log hits; the row
     goes to that step of the run. Else a scenario with `approve.state` `open`: `Approve <n> steps`; the row goes to
     that scenario of the run. A failed scenario gets one row, also when it needs an approve;
   - `<n> scenarios have no golden`, when `withoutGolden` is more than 0 and no row `Approve <n> steps` shows (the
     action is then a run); the row goes to the scenario workbench;
   - `<n> new names`, when `names.newCount` is more than 0; the row goes to Names.
   While the last run is in progress: one row `A run is in progress.` in place of the scenario rows.
   Empty: `Nothing to do.` and, when there is no run, `No run yet. Start a run.`
2. **Last run** (flexible). Head: the time of the run and its status. Body: the verdict count at 1.375 rem
   (`2 failed`, `Passed`, `Stopped`, `No result`), the second line (`1 no golden · 3 passed · 14.2 s`), then one row
   for each scenario with its mark, name and value (`s003 of 5`, `1 log hit`, `4 steps`). A row goes to the scenario
   in the run. While a run of this session is in progress the panel shows the scenario rows of section 9.3 (panel 1) in place,
   from the stream of the session frame (section 8.4).
3. **Runs** (320 px). The last 10 runs: time, status mark, `failed/total`; a link `All runs`. Below: the fold
   `Run from a terminal` with the run command and the copy button (`RunCommand`).

A scenario row of panel 2 has no history strip (decision D-2): `GET .../runs` gives the run summaries only, and the
status of a scenario in each of the last runs would need one request for each run. The strip is on the step detail
(section 9.1), where the data exists.

### 8.2 States

A damaged session, a missing folder and a session without a scenario keep their texts of today in panel 2 as one
alert row. A session with no agent jar: the run control is disabled and its reason shows as a tooltip and in panel 1.

### 8.3 Run control in the top bar

- Ready: the primary button `Run`.
- A run of this session is in progress: `Running… <done>/<total>` (finished scenarios of all scenarios) with the
  pulse mark, a link to the run, and `Stop run` (the question of today, inline in a menu below the control). This
  is the only `Stop run` of the UI.
- A run or a recording of another session is in progress, or a recording of this session: `Run` is disabled; the
  reason of today (`run.reason`) shows as second text beside it and links to that run or recording.
- `POST .../runs` answers 201: the UI goes to the run workbench of the new run. 409: the reason shows in place.

### 8.4 Live state of the session

The session frame holds the one event stream of a run (D-11). It opens the stream of today
(`GET .../runs/{runId}/events`) when the session data names an active run of this session (`run.activeRun`), and
closes it at the event `end` or when the user leaves the session. The top bar, the workplace and the run workbench
of that run read its state. At `end` the frame loads the session data and the run again.
A run that starts from a terminal shows when the session data loads again (a change of the section, as today).
No page of a session opens a second run stream. The retry and close rules of `RunLive.tsx:153-231` stay.

## 9. Run workbench (R-68)

Addresses `/sessions/:id/runs/:runId[/:key[/:stepId]]`. Data: `GET .../runs/{runId}` once for panels 1 and 2 (new
fields, section 14); `GET .../runs/{runId}/scenarios/{key}/steps/{stepId}` for panel 3.

### 9.1 Finished run

1. **Scenarios** (300 px). Top: the verdict count and the second line. Then the scenarios, failed first, then no
   golden, then passed, then not run; the order of the run inside each group. Row: mark, name, value (`s003 · 1
   difference`, `1 log hit`, `no golden`, `4 steps`). A fold `Run details` at the bottom: Java version, OS, locale,
   time zone, look and feel, application starts, command errors, warnings.
2. **Steps** (420 px). Head: the scenario name and its step count. Rows: the steps of the run result (`stepList`):
   mark, id, the name of the step when it has one, else its action in mono (`action`; absent when the present
   scenario file has no step with this id: the row then shows the id only), duration or status at the right.
   Groups show as a label row. Above the rows, when they apply: the note of the scenario, its error, its warnings
   (one alert row each). Below the rows, alone: the scenario approve (`ApproveControl` for the scenario). This is
   its one place.
3. **Detail** (flexible). Head: `<step id> · <n> differences` or `log hits`, and `Screenshot` (opens the tab).
   The tabs and their show rules of today (`RunStep.tsx:64-72`): `New golden`, `Differences`, `Log hits`,
   `Screenshot`, `Thread dump`, `Error`. Body of `Differences`: fact rows for action and component, then the
   difference lines. Below the tabs: the history strip of this step (`GET .../scenarios/{key}/steps/{stepId}`,
   loaded after the detail, no error when it fails). At the bottom, alone: the step approve (`ApproveControl`), with
   its texts and refusals of today. When the approve state is `done`, the undo line of the scenario shows below it
   (`UndoLine` with `undo` of `GET .../scenarios/{key}`, when `undo.what` is `approve`; D-12).

Selection: a click on a scenario selects its first failed step, else the scenario itself (panel 3 then shows the
scenario facts: status, note, error). A click on a step selects it.

Next failure: the button `Next failure` in the head of panel 2 and the key `J` go to the next failed step of the
run (over scenarios, in the order of panel 1); `K` goes to the previous one. The keys do nothing while the focus is
in a field or a menu. After the last failure the button is disabled.

### 9.2 Other states of a finished run

- Passed run: panel 1 shows `Passed`; the first scenario is selected.
- Stopped run: `Stopped` in panel 1. A scenario with `notRun` shows `Not run` with the ring mark and is not a
  failure: not in the verdict count, not in `Needs action`, not a target of `Next failure`. The other texts of
  today stay.
- Run without a result: panel 2 and 3 are one panel with the alert of today and the CLI output (`cliOutput`).
- A scenario or a step that is not in the run: the 404 text of today in panel 3; panels 1 and 2 stay.

### 9.3 Run in progress

The same view. The stream of the session frame (section 8.4, `RunLive`) gives the state.

- Panel 1: each scenario with `Waiting`, `Running` (with `<doneSteps>/<steps>`) or its status. The running scenario
  is selected until the user selects another one.
- Panel 2, scenario `done`: the steps of its result (`GET .../runs/{runId}/scenarios/{key}`, which answers for a
  finished scenario of a run in progress, `SessionData.java:1064-1072`), as in section 9.1. A click on a step shows
  its detail in panel 3.
- Panel 2, scenario `running` or `waiting`: the steps of the scenario file (`GET .../scenarios/{key}`). The first
  `doneSteps` rows show the id in `--ink` and no mark (the stream has no status for each step), the row of
  `currentStep` has the mark `Running`, the rows after it have `Waiting`, `firstFailedStep` has the mark `Failed`.
  Attempt 2 shows as the second text `second try in a new JVM`. These rows are not links.
- Panel 3, no step selected: the live facts of the selected scenario (state, done steps, the current step, the
  time since the start). `Stop run` is in the top bar (section 8.3).
- At the event `end` the view loads the run and goes to the first failed step (section 9.1) when the user did not
  select a step.
- The live regions, the focus rules and the stream rules of `RunLive.tsx` stay (section 16).

## 10. Scenario workbench (R-70)

Addresses `/sessions/:id/scenarios[/:key[/:stepId]]` and `.../scenarios/:key/edit`.

### 10.1 View mode

1. **Scenarios** (300 px). Head: the count and `Record a scenario` (opens the start form of today inline in the
   panel). Rows: mark of the last status, name, steps, the mark `no golden` when it applies.
2. **Steps** (420 px). Head: the scenario name; `Edit`; `Record more steps` (the question of today, inline). Rows:
   id, name or action, the mark `no golden` and `before wait` as today. The undo line of today (`UndoLine`) is the
   first row when the scenario has an undo.
3. **Detail** (flexible). No step selected: the facts of the scenario (file with the copy button, description, time
   limits, ignore rules). Step selected: the action, the golden changes of the step (`Changes of <id>`), and the
   history of the step as rows (run time, status) with links to the run.

### 10.2 Edit mode

`Edit` goes to `.../scenarios/:key/edit` in the same frame. Panel 1 stays. Panel 2 becomes the editable list (select,
move up and down, delete, `Add step`). Panel 3 holds `StepForm` for the selected step, with `ComponentPicker` as
today. The head of panel 2 has `Save` (primary) and `Cancel`; the fold `Settings and file` of today moves to the
head of panel 3 as a tab `Scenario settings`.

Everything of the editor of WP-12 stays: the version check, the dry run and its question, `canSave` and its reason,
the field problems (the form opens on the field), the 409 texts, the leave question for a draft that is not saved
(`useBlocker`), and the rule that `Save` stays available with `canSave` false. A click on another scenario in panel 1
with a draft that is not saved asks the leave question.

### 10.3 Empty states

No scenario: panel 1 shows `No scenario yet`, `Record a scenario` and the path of the scenario folder with the copy
button. Panels 2 and 3 are empty with one line: `Record a scenario, or put a scenario file into the folder.`

## 11. Record page (R-71)

Address `/sessions/:id/record`. The data is the event stream of today. No function changes.

- **State line** (36 px, below the top bar): the phase mark and text (`The application starts…`, `Recording`,
  `Paused`, `Stopping…`, `Ended`), the scenario name, `Saved` or `Not saved`, and at the
  right `Save` (primary when there is something to save, default else) and, alone, `End recording`.
- **Steps** (flexible, the main panel). Head: `Record` or `Pause`, `Pick`, `Wait for…`, and the actions of the
  selected step (`Rename`, `Delete`, `Group`, `Up`, `Down`). Rows: id, action, the golden mark (`ok`, `pending`,
  `before wait`, `none`). New steps come at the bottom and the list follows them unless the user scrolled up.
- **Side panel** (420 px). One of three contents, with its name in the head: `Preview` (the golden changes of the
  selected step), `Pick` (the text of the component under the pointer, `hover`), `Wait for…` (the form of today with the picked
  values).
- **Message line** (the last row of the steps panel, `aria-live="polite"`): the newest message only. A new message
  replaces the old one. After a save it says `Saved. <n> steps, <m> goldens.`; the draft file names do not show.
  It is empty when there is no message; the row keeps its height, so the list does not move.
- Alerts (`The application does not answer.`, skipped event lines, the end with `forced` or `error`) are one alert
  row above the steps.
- The ended state shows the result facts and the log lines of today in the side panel, and a link to the scenario.

Corrections of open P2 findings of the WP-13 audit, because this design rebuilds their elements:

- After `Cancel` of a form, `Add step`, `Save`, the end of `Rename`, `Cancel` of the end question and
  `End without save`, the focus goes to the control that opened the form or to the selected step row, not to the
  page body.
- The scenario name in the state line is a link to the scenario after the first save; before it, it is text, and
  the top bar navigation gives the way back.

## 12. Other pages

- **Home.** One panel: a row for each session (name, path in mono, last run mark and time, scenario count), the
  errors of a damaged or missing session as an alert row in the session row, and `New session` (primary). The row
  actions (`Remove from the list`) stay.
- **New session, Settings.** A form in one panel of 640 px at the left, the facts of the session (`basic`, the suite)
  in a second panel. Texts and checks as today.
- **Names.** One panel over the full width: the counts as fact rows in the head area, `Write baseline` alone at the
  right with its question and its undo line, then the table of the entries. The password rule of today stays.
- **Runs.** A table over the full width: time, label, status mark, `failed/total`, first failed scenario.
- **Error and not found.** One panel with the alert row and a link to Home.

## 13. Text rule and status words

- One line of state for each view (the verdict line, the state line of the record page).
- A hint is permitted only where the user cannot go on without it: an empty state, a disabled control (its reason),
  a button that writes (what it writes; `You can take it back.`).
- A text that says what the user sees already goes: `Overview of the session`, `Steps of the scenario`, and
  alike. The implementation plan lists each text that goes.
- The status words of today stay (section 5.4). The server prefixes in refusal texts (`approve:`, `record:`) do not
  show on the page: the page shows the text after the prefix.
- Simplified Technical English applies to each new text.

## 14. Server changes (additive)

### 14.1 Run data (read only)

1. `GET /api/v1/sessions/{id}/runs/{runId}`: each entry of `scenarios` gets three new fields. The present fields
   stay; `steps` stays the count of steps (`SessionData.java:100-101`).
   - `stepList`: the list of `GET .../runs/{runId}/scenarios/{key}` (`id`, `name`, `group`, `status`, `durationMs`,
     `differences`, `logHits`, `needsApprove`), and for each step `action`: the action text of the step request
     (absent when the present scenario file has no step with this id).
   - `approve`: the `ApproveState` of the scenario.
   - `notRun`: true for a scenario that did not run because the run was stopped (the server writes its error
     `not run: the run was stopped`); absent else.
2. `GET .../runs/{runId}/scenarios/{key}`: the same `action` for each step, and `notRun`.
3. One request reads `run-result.json` one time. Today a step request reads it about 4 times
   (`SessionData.java:392`, `SessionApprove.java:258,283`).

No new address for the run data. `types.ts` gets the new fields. The requests for one scenario and one step stay.

### 14.2 User settings (the theme)

- The file `<home>/settings.json` (the home folder of `ui`, default `~/.smoker`, beside `sessions.json`):
  `{"theme": "dark"}` or `{"theme": "light"}`. No file, no key or another value means System. The server is its
  one writer. It writes with a temporary file and a move, as for `sessions.json`. A file that is not readable
  means System and gives one line `ui: settings.json was not readable` in the server output; the next save
  replaces it.
- `GET /api/v1/settings` gives `{"theme": "system" | "dark" | "light"}`.
- `PUT /api/v1/settings` with `{"theme": "system" | "dark" | "light"}` gives 200 and the same body. `system`
  removes the key. Another value gives 400 with the field `theme`. Unknown keys of the file stay.
- Both requests have the token, `Host` and `Origin` rules of each API request (WP-11, rule 6).
- The setting is not a file of a session: a run or a recording in progress does not refuse the `PUT`, and it has
  no undo.
- The page: when the setting is `dark` or `light`, the server answers each request for the page (`index.html`, also
  the SPA fallback) with `<html lang="en" data-theme="...">` in place of `<html lang="en">`. The page has
  `Cache-Control: no-cache` today (`UiServer.java:336`), so a reload gets the new attribute. A page without that
  exact tag is served as it is.
- The setting belongs to the home folder, not to a user of the browser: the UI has no login (WP-10).

## 15. Client structure

- **Tokens and fonts.** `tokens.css` (the two sets), `base.css` and `controls.css` are written again; the other style files follow the new views. `components.css` was deleted in Task 13 of the build. Old class names
  that tests assert (about 40) go with their tests in the task that rebuilds their view.
- **Frame.** `Shell` renders the top bar and `main`. A hook sets the document title and the `h1` text. `Page.tsx`
  goes at the end.
- **Routes.** `runs/:runId` and `scenarios` become layout routes with an `Outlet` for panel 3 (and panel 2 where
  the address selects it). `freshOnNewPath` goes. New rule: the loader of a layout route runs again when its own
  parameter changes, when the user comes from another section of the top bar, and after `revalidate()` (approve,
  save, undo, end of a run). A change of the selected scenario or step loads only the data of the new selection.
- **Extractions**, each before the view that needs it: `useRunStream` and `StopControl` from `RunLive.tsx:61-231`
  (the stream then moves to the session frame, section 8.4: a change of its owner, not of its rules); `useRecording` from `Record.tsx:112-265`; the step detail from `RunStep.tsx:18-150` and
  `ScenarioStep.tsx:18-52`.
- **Reused with new style only:** `Ask`, `UndoLine`, `StepForm`, `ComponentPicker`, `Diffs`,
  `Tabs`, `Field`, `CopyText`, `RunCommand`, `RecordWaitForm`, `RecordStart`, `RemoveFromList`, `SessionFields`,
  `PageState`, `lib/`, `api.ts`, `test-utils.tsx`.
- **Reused with two changes:** `ApproveControl`: the server prefix of a refusal does not show (section 13), and the
  undo line of section 9.1.
- **New:** `Panel`, `RowList`, `StatusMark`, `HistoryStrip`, `ThemeSwitch`, `RunControl`, `theme.ts`.

## 16. Rules that carry over

Each rule below is true today and stays true. The implementation plan names the test that proves each one.

- No write during a run or a recording: `ApproveControl.tsx:93`, `ScenarioEdit.tsx:325`, `Names.tsx:109,117`,
  `UndoLine.tsx:38`, `RecordStart.tsx:43-47`, `Overview.tsx:65-80`.
- The 409 texts: `ApproveControl.tsx:10,73`, `ScenarioEdit.tsx:186,334-341`.
- The dry-run question of a save: `ScenarioEdit.tsx:213-225,362-372`. One request for each button.
- The undo line and its question: `Scenario.tsx:93-111`.
- Focus: `Ask.tsx:29-37`, `RunLive.tsx:68-78`, `Record.tsx:257-265`.
- Live regions: `RunLive.tsx:253-258`, `Record.tsx:383,406,414,500`.
- Stream rules (one run stream for each session frame, one record stream for the record page, close on leave, the
  retry): `RunLive.tsx:153-231`, `Record.tsx:178-255`.
- A running or stopped run is not a failure: `Status.tsx:23`.
- No password on a page: `Names.tsx:16-27,135`.
- The token on each address that the browser loads: `RunStep.tsx:53-54`, `api.ts:96,102,136`.
- The route order: `edit` before `:stepId`.

## 17. Tests and the completion criterion

Tests:

- Vitest: each new component and view has its tests. Each test of a view that goes is rewritten for the new view in
  the same task; a rule of section 16 keeps a test. `theme.ts`: the three values, the start value from the
  attribute of the page, a failed `PUT`, the change of the PC setting.
- Java: `SessionDataRunsTest`, `SessionApproveTest`, `UiApiTest` for section 14.1, also that a step request reads
  `run-result.json` one time. For section 14.2: `UiApiTest` and `UiServerTest` (the three values, 400, a damaged
  file, the attribute in the page and in the SPA fallback, a second server on the same home gives the same theme).
- `mvn -B verify` and `mvn -B verify -Plocale-tr` pass. `SelfTestIT` needs no change of its assertions.
- A live `ui` with the demo session in Chromium at 1280 px and 480 px, dark and light: each view and its states.
- Measured contrast from computed styles: text 4.5:1 or more, marks, focus and field borders 3:1 or more, in both
  themes.
- `impeccable detect --json` on the changed files and the live addresses: `[]`.
- The Impeccable finish review against the direction contract; then `DESIGN.md` and `.impeccable/design.json`.
- The three jobs of the Windows workflow pass.

Completion criterion (owner check on Windows in Chrome on `p2.product`, procedure `docs/wp-16-windows-check.md`):

1. From the workplace of a session whose last run failed, one click shows the difference of the failed step.
2. `Run` in the top bar starts a run; the workbench shows it live; at its end the first failed step shows.
3. The owner approves a step in the run workbench and takes it back there. The owner edits a step and saves,
   without leaving the scenario workbench.
4. The owner records a scenario and saves it; the record page shows one state line and one message line.
5. The theme switch changes the theme at once. A reload and a restart of `ui` on another port keep it. System
   follows the Windows setting.
6. The owner says that the look is not generic.

## 18. Documents

`README.md` (the sections of the web UI and of each page), `docs/architecture.md` section 3c (frame, routes, the two
new fields), `docs/development-plan.md` (section 19), `CLAUDE.md` (state, "Read first", the constraint about light
and dark), `DESIGN.md` and `.impeccable/design.json` (new), the WP-10 design section 8 (one note that this document
replaces "Look: Quiet" and rule 8), `docs/wp-16-windows-check.md`, `docs/wp-16-windows-report.md`.
The README names the two fonts and their licence (OFL-1.1); the licence texts go into `smoker-ui/licenses/`.

## 19. Changes to the development plan

- Decision 11 (2026-12-05): the web UI gets a new look, layout and flows in WP-16, before WP-14. Direction:
  Developer Console, with a dark and a light theme.
- A row WP-16 "Web UI: redesign" with R-67 to R-72. WP-14 and WP-15 keep their numbers and follow WP-16.
- The requirement rows R-67 to R-72 and the WP-16 task list.

## 20. Decisions of the designer (the owner did not decide these)

- D-1: the status shapes of Safety Signs are part of the system (section 5.4).
- D-2: the workplace shows no history strip for a scenario (no data for it without a new request).
- D-3: the keys `J` and `K` for the next and previous failure.
- D-4: (replaced by the owner, 2026-12-05) the theme is a user setting in the home folder of `ui`. Designer part:
  the file `settings.json`, the two requests, and the attribute that the server writes into the page.
- D-5: the fonts Onest and Azeret Mono (the faces of the chosen sketch), with `latin` and `latin-ext`.
- D-6: the steps of a run in progress come from the scenario file, with marks from the count of done steps.
- D-7: the new fields of the run data (section 14.1) in place of a new request.
- D-8: the corrections of the two P2 findings of the WP-13 audit on the record page (section 11).
- D-9: the breadcrumb goes; the top bar and the panels show where the user is.
- D-10: the light values of section 5.1.
- D-11: one run stream in the session frame; the top bar, the workplace and the run workbench read it (section 8.4).
- D-12: the undo line of an approve shows in the run workbench (section 9.1).
- D-13: the server field `notRun`, and the text `Not run` (sections 5.4, 9.2, 14).
- D-14: the server field `action` in the step lists of a run (section 14).
- D-15: `Run` has the primary style on the workplace only (section 5.5).
- D-16: the golden line of a difference is neutral; only the line of the run has the fail colour (section 5.5).
- D-17: `Stop run` is in the top bar only (section 8.3).

## 21. Not confirmed

- The Nexus proxy of the corporate build serves the two font packages. Not tested.
- The contrast values are computed, not measured in a browser.
- Onest and Azeret Mono on Windows in Chrome at 100 % and 125 % scale. Not tested.
- The panel layout with 50 scenarios or with a scenario of 200 steps. Not tested; panels scroll.
- A run in progress whose scenario file changed after its start (the step list of section 9.3 can then differ).
- The mockup is static HTML with fonts from a CDN. It does not prove the CSP, the fonts in the jar or a state.

## 22. Left to the builder

The exact CSS, the class names, the SVG of the marks and icons, the split of the work into tasks, the text of each
tooltip, the rows of the fold `Run details`, the width steps between 760 and 1100 px, and the order of the
extractions.

## 23. Changes during the build

The build changed these points of the text above. Each change has its reason. The README states the same changes.

1. Section 10.1: the scenario workbench between 760 px and 1099 px keeps panel 1 as a row over both columns. It is not a select. Reason: panel 1 holds `Record a scenario` and the recording line, and a select cannot hold them.
2. Section 8.1: the panel `Runs` of the workplace stays as a row over both columns between 760 px and 1099 px. It is not hidden. Reason: the panel holds the run command that the user copies (WP-10).
3. Section 8.1: a stopped run gives no failure row in `Needs action`. Reason: the verdict is `Stopped`, and the rule of the old Overview was the same. A real failure before the stop shows in the run.
4. Section 9.1: the verdict is the first match of `No result`, `Stopped`, `<n> failed`, `<n> no golden`, `Passed`.
5. Section 5.5: each screen has one primary button. A write button has a second text, for example `You can take it back.`, as its accessible description. Reason: each write has an undo (WP-12, WP-13).
6. Section 13: `scenario` is a server prefix that the pages remove from a refusal text, as `approve:` and `record:`. Reason: without it the editor texts kept the prefix.
7. Section 15: `components.css` and `Page.tsx` are deleted. The styles are in the files of the folder `styles/`.
8. Section 7 and 9.1: the run workbench between 760 px and 1099 px keeps panel 1 as a row over both columns, also for a run in progress. It is not a select. Reason: panel 1 holds the verdict and the fold `Run details` with the command errors, which show nowhere else (final review I-2). The same rule is item 1 for the scenario workbench and item 2 for the workplace.
9. Section 12: the page `Names` stays a list of rows (`ul`), not a table. Reason: the rows of WP-09 and WP-12 carry the proposal, the label and the password rule in a layout that the tests cover; a table gives the user no new function (final review M-12).
10. Items 1 and 8: panel 1 is the first row, not the second, in the scenario workbench and in the run workbench (2026-12-06, finding N-6 of the Windows check). Reason: the user selects a scenario in panel 1 before the steps and the detail, so it comes first, as from 1100 px. The row is as high as its rows, at most 40 % of the height (`fit-content(40%)`). The panel `Runs` of the workplace stays the second row: the workplace starts at `Needs action`, and the top bar has the tab `Runs`.
