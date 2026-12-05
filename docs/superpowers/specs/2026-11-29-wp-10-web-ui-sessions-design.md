# WP-10 Web UI, part 1: sessions and data views — design

Date: 2026-11-29. Finding: none. Requirements: new, R-50 to R-53 (section 2).
Source: owner request of 2026-11-29. This work package is not in `docs/development-plan.md` yet; section 13 adds it.
Mockup: `docs/superpowers/specs/2026-11-29-wp-10-web-ui-mockup.html` (open it in a browser).

Facts in this document come from the code on `master` 939719d and from the tool documentation read on 2026-11-29.
Nothing in this document is built or tested. Section 15 lists what is not confirmed.

## 1. Intent

The owner wants a web UI, written in React and TypeScript, as the main entry point for people. The reasons, in the
owner's words:

1. A UI that controls the tool and shows its data is more intuitive than the CLI, and a better UI can bring more users.
2. The applications under test run full screen, and the small Swing toolbar is not easy to find.
3. New features need a real UI: the owner tests more than one application and wants to keep, for each one, its results,
   component names and scenarios. The owner calls the smoke test of one application a **session**.

The CLI stays the entry point for pipelines. The agent stays Java in the JVM of the application.

The full request has six parts. Each part is one work package with its own design:

| WP | Part | Content | Change to the agent |
|---|---|---|---|
| WP-10 | 1 | Sessions and data views (this document) | none |
| WP-11 | 2 | Start a run from the UI, live status | small: progress events |
| WP-12 | 3 | Approve for each step, scenario editor, name and baseline handling | none |
| WP-13 | 4 | Record from the UI | a control channel |
| WP-14 | 5 | Central page that collects the results of many PCs and CI | none |
| WP-15 | 6 | Connect to an application that already runs (`agentmain`) | uses the channel of WP-13 |

## 2. Goals, non-goals, anti-goals

Goals of WP-10:

- **R-50 Session folder.** One folder holds all data of one application under test: definition, scenarios, names and
  runs. The CLI and the UI read and write the same files.
- **R-51 Kept runs.** `run --session <folder>` keeps each run in its own folder. `lint --session <folder>` reads the
  names of the session.
- **R-52 Local web UI.** `ui` starts a server on the PC of the user and shows the sessions in a browser.
- **R-53 Data views.** The UI shows, for each session: the scenarios and their steps, the component names without a
  name and their proposals, the runs, and for each failed step its differences, log hits and screenshot.

Non-goals of WP-10 (they belong to the later parts):

- The UI starts no application and no command. `Run` and `Record` do not show.
- No live status. A page shows new data after a reload.
- No edit of a scenario, no approve, no change of the lint baseline in the UI.
- No record command for a session. The user records with `record` as today and saves into the scenario folder of
  the session. Record for a session comes with WP-13.
- No central server, no login, no users.
- No change to the recorder toolbar. A larger in-application control with keyboard shortcuts is a separate WP-06
  item for the full-screen problem (section 13).

Anti-goals (a result that has one of these is a failure):

- A second source of truth beside the files (a database, a cache that can differ from the files).
- A new runtime dependency in the agent jar or the CLI jar.
- A change in the behavior of a present command when `--session` is not given.
- A server that accepts requests from another PC or from another web page by default.
- Pages that show all data at one time (the owner rejected the first mockups for this reason).

## 3. Constraints

- Java 8 source level for all Java code. All case conversion uses `Locale.ROOT`.
- The CLI jar has no runtime dependency except relocated Gson. The built UI is static files inside the jar, not a
  dependency.
- The corporate build is behind Nexus. Nexus has an npm proxy (owner, 2026-11-29).
- The agent does not change in WP-10. Decision 3 of `docs/architecture.md` ("no socket protocol") stays true for
  WP-10 to WP-12.
- The UI must not show a password. The snapshot files already hold `***` (F-19); the UI shows what the files hold and
  reads no other source.
- Documentation in Simplified Technical English.

## 4. Approaches

The owner selected each of these in the conversation of 2026-11-29.

**Where the server runs:**

1. Server inside `smoker-cli.jar` with the JDK HTTP server, React build embedded. **Selected.** One jar, JRE 8, no new
   runtime dependency. Cost: hand-written routing, no WebSocket.
2. A second server jar with a web framework on Java 17. Less code, but new dependencies through Nexus and a second
   artifact.
3. A desktop shell (Electron or Tauri). It can be always-on-top, but it needs large binaries and Windows packaging.
   Approach 1 does not prevent a shell later.

**Who uses one server:** local on each PC now, with a result format that a central page can collect later (option C of
the conversation). Not a shared team server.

**"Attach":** both meanings. Add an application to the UI as a session (WP-10). Connect to an application that already
runs (WP-15).

**Layout:** a home page of session cards, then tabs inside a session. Not a sidebar, not a monitor wall.

**Details:** each level is its own page with a breadcrumb (run, scenario, step). Not a side panel.

**Look:** direction "Quiet": light, neutral, much white space, soft status colors. Not a dark console, not a full status
band.

## 5. Session folder (R-50)

```
<session>/
  session.json         name of the session and the settings of the UI
  suite.json           the suite file; its format does not change (README, "Suite file")
  scenarios/           scenario files with their golden and lint files (the default place; suite.json decides)
  lint-baseline.json   optional
  runs/<run-id>/       the result folder of one run
  .gitignore           written at creation: runs/
```

There is no history file in the session folder. The run folders are the history (section 7.2).

`session.json`:

```json
{ "schemaVersion": 1, "name": "p2.product", "suite": "suite.json", "keepRuns": 20, "lintBaseline": "lint-baseline.json" }
```

| field | meaning | default |
|---|---|---|
| `schemaVersion` | 1 | required |
| `name` | the name that the UI shows | required |
| `suite` | path of the suite file, relative to the session folder | `suite.json` |
| `keepRuns` | number of run folders to keep; 0 keeps all | 20 |
| `lintBaseline` | path of the baseline file, relative to the session folder | `lint-baseline.json`; a missing file means "no baseline" |

An unknown field is an error, as in the suite file (WP-05 decision 9). An error text starts with `session: `.

Why two files: `SuiteFile.read` rejects an unknown top-level field (`SuiteFile.java:73`). A separate `session.json`
keeps the suite format, and a present suite file becomes a session when a `session.json` is put beside it.

Relative paths in `suite.json` resolve as today: `scenarios`, `resetScenario` and `workDir` against the folder of the
suite file. A suite file without `workDir` uses the current directory of the CLI; the UI always writes `workDir`.

`runs/` belongs to the tool. The tool deletes old folders in it (section 6). The README must say this.

## 6. `run --session` (R-51)

```
java -jar smoker-cli.jar run --session <folder> --agent <agent jar> [--label <label>] [--strict] [--timeout <s>]
```

1. Read `session.json`. An error gives exit code 2.
2. Make the run id: the UTC time as `yyyyMMdd-HHmmss`. If `runs/<id>` exists, add `-2`, `-3`. The user cannot set
   the id, so the name sequence of the run folders is their time sequence.
3. Run as `run --suite <suite> --out <folder>/runs/<id>` with the same options. Output, verdicts and exit code are
   those of `run --suite`.
4. Delete the oldest run folders until `keepRuns` remain. Only direct subfolders of `runs/` count, in name sequence. Changed after the final review (R17): only plain folders whose name has the form of a run id (`yyyyMMdd-HHmmss`, optional `-n`) are deleted and counted, and only when `runs/<id>` of this call exists.
   Never delete the folder of the run that just ended. Do not follow a link. A delete error gives a `run:` warning
   and does not change the exit code.

`--session` with `--suite`, `--out` or `--scenarios` gives exit code 2. An unknown option gives exit code 2, as for
`run --suite`.

**`lint --session <folder>`** reads the same entries as the Names page (section 7.2): the `*.lint.json` files of the
scenario folders of the suite, and the newest run folder. `--baseline` and `--write-baseline` without a value use the
baseline file of `session.json`. Output and exit codes are those of `lint --run`. Without this command, the numbers
of the CLI and of the UI differ, because `lint --run <session>` reads all kept runs.

**Change to `job-result.json`:** a scenario gets the optional field `dir`: the name of its result folder in the job
folder (`orders-create` or `orders-create.shared`). Today only `SuiteRunner` knows which folder holds the verdict
(`SuiteRunner.java:448`). The CLI writes `dir` only when that folder exists. The entry `(application start)` and a
scenario that did not run have no `dir`; a reader then shows the verdict without details. `version` stays 1.
`run --scenarios` and `run --suite` write the field too.

## 7. `ui` command (R-52)

```
java -jar smoker-cli.jar ui [--port <n>] [--no-open] [--home <folder>] [--session <folder>] [--agent <agent jar>]
```

| option | meaning | default |
|---|---|---|
| `--port` | TCP port; 0 selects a free port | 8765 |
| `--no-open` | do not open the browser | the browser opens |
| `--home` | folder of the session list | `<user.home>/.smoker` |
| `--session` | add this session folder to the list before the start | none |
| `--agent` | the agent jar that the shown commands name | `smoker-agent.jar` beside the CLI jar, if it is there |

- The first line on stdout is `ui: http://127.0.0.1:<port>/`. Tests read the port from it.
- The command runs until the user stops it (Ctrl+C). It starts no other process.
- A port in use gives `ui: port <n> is in use; give --port` and exit code 2. An unknown option gives exit code 2.
- The browser opens through `java.awt.Desktop`. If that is not possible, the command prints the address only.

**Session list:** `<home>/sessions.json`, written atomically: `{ "version": 1, "sessions": [ { "id": "p2-product",
"path": "C:\\work\\p2\\smoke" } ] }`. The id comes from the name of the session at the time of the add
(`p2.product` gives `p2-product`): lower case (`Locale.ROOT`), each character that is not `a-z` or `0-9` becomes `-`,
and a used id gets `-2`. It does not change later, also when the name changes. A listed folder that is missing stays
in the list and shows as "folder not found".

**Shown commands.** The UI starts no command in WP-10, so some pages show a command to copy. The server makes it:
`java -jar "<CLI jar>" run --session "<folder>" --agent "<agent jar>"`. The CLI jar is the jar that runs the server.
Without an agent jar, the text has the placeholder `<path of smoker-agent.jar>`. All paths are absolute and in double
quotes, so one text is correct for PowerShell and for cmd. The application command stays in `suite.json`; no shown
command contains it.

### 7.1 Server

- JDK `com.sun.net.httpserver.HttpServer`, bound to `127.0.0.1` only, with a small thread pool.
- `GET /api/v1/...` gives JSON. Each other `GET` gives a static file of the UI, or `index.html` with status 200 when
  no file matches (the UI has client-side routes).
- New classes go into the package `smoker.cli`, as the present classes do: `Session*` for the file logic (session
  folder, session list, summaries) and `Ui*` for the HTTP code. `Lint` and `SuiteFile` are package-private there, so
  a second package would need them public. The file logic is separate from the HTTP code, so unit tests call it
  without a server.

Protection (the server reads files, and WP-11 will start commands):

1. A request whose `Host` header is not `127.0.0.1:<port>` or `localhost:<port>` gets status 403.
2. A request that is not `GET` needs `Content-Type: application/json` and an `Origin` header equal to the address of
   the server. If not, status 403.
3. The file endpoint gives `.png` files below `runs/` of a listed session only. The server normalizes the path and
   rejects a path that leaves `runs/`. No other endpoint gives the content of a file as it is. The other endpoints
   read only these files, and give data from them as JSON: `session.json`, the suite file, the scenario, golden and
   lint files that the suite names, the baseline file, and the result files below `runs/`. These paths can be outside
   the session folder, because a suite can name scenarios in the repository of the application.
4. `POST /sessions` creates files only in a folder that is empty or does not exist, or adds a folder that has
   `session.json` or `suite.json`. It overwrites no file.
5. Responses have `X-Content-Type-Options: nosniff`. API responses have `Cache-Control: no-store`.

### 7.2 API

All paths start with `/api/v1`. The exact JSON shapes are left to the builder, with these contents:

| Method and path | Content |
|---|---|
| `GET /sessions` | each session: id, name, path, state (`ok`, `missing`, `invalid` with the error text), number of scenarios, last run (id, time, status, failed and total scenarios) |
| `POST /sessions` | create a session (path, name, application command, work folder, log files, fail level) or add a present folder (path, name) |
| `GET /sessions/{id}` | `session.json`, the suite file as it is, the state, the summary of the overview page |
| `PUT /sessions/{id}` | change the name, `keepRuns` and the basic suite fields of the form |
| `DELETE /sessions/{id}` | remove the session from the list; no file is deleted |
| `GET /sessions/{id}/scenarios` | each scenario: key, name, description, number of steps, golden present, last status |
| `GET /sessions/{id}/scenarios/{key}` | the scenario: steps (id, name, group, action), ignore rules, time limits, file path |
| `GET /sessions/{id}/scenarios/{key}/steps/{stepId}` | the golden changes of the step against the step before it, and its status in each kept run (20 maximum) |
| `GET /sessions/{id}/names` | the lint entries with the state `new` or `baseline`, the counts, the number of baseline entries not found |
| `GET /sessions/{id}/names/patch` | the text of `lint --emit-patch` as a download |
| `GET /sessions/{id}/runs` | each run folder: id, label, start and end time, status, failed and total scenarios |
| `GET /sessions/{id}/runs/{runId}` | `job-result.json` and `suite-result.json` of the run |
| `GET /sessions/{id}/runs/{runId}/scenarios/{key}` | the result of the scenario without the `actual` snapshots: note, warnings, error, and for each step id, name, group, status, time, number of differences and log hits |
| `GET /sessions/{id}/runs/{runId}/scenarios/{key}/steps/{stepId}` | the step: differences, log hits, error, thread dump, name of the screenshot |
| `GET /sessions/{id}/runs/{runId}/files/{dir}/{file}.png` | a screenshot |

Rules for the data:

- The sequence of the runs is the name sequence of the run folders. The last run is the last folder in that sequence.
- The status of a run is the worst status of its scenarios. A run folder without `job-result.json` has the status
  `no result`.
- Status, note, error and warnings of a scenario come from `job-result.json` only. The CLI changes some of them in
  memory, so `run-result.json` can differ (`Main.java:251-263`, `SuitePlan.java:67`). The steps and their details
  come from `<dir>/run-result.json`. A scenario without `dir` shows its verdict and no steps.
- A scenario key in a URL is percent-encoded. The key `(application start)` has a space and parentheses.
- History: there is no history file. The status of a step in earlier runs comes from the `job-result.json` files of
  the kept run folders, the newest 20 at most. The server can put them into a `RunHistory` in memory
  (`RunHistory.runOf`, `add`) to use its letters and its `unstable` rule. The column is the label, or `local`.
- Golden changes: read the golden snapshots with `ScenarioFiles.readGolden`. Compare the snapshot of the step with
  the snapshot of the nearest earlier step that has one, with `SnapshotDiff.diff` and the ignore rules of the
  scenario. This is the rule of the recorder (`Recorder.java:235-242`); its code is in `smoker-agent`, which
  `smoker-cli` cannot use, so the rule is written again. The first step shows
  `first golden: no earlier step to compare`.
- Names: the entries come from `Lint.load` on the folders of the scenarios (the `*.lint.json` files) and on the newest
  run folder. `lint --session` uses the same set. The counts and the baseline comparison are today inline in
  `Main.lint` (`Main.java:441-474`) and `Lint.summary` gives one string. Move them into methods that give data, and
  let `Main.lint` use these methods. The output of `lint --run` must not change.
- The suite file is read two times: as a JSON tree for the pages, and with `SuiteFile.read` for the state. A suite
  file that `SuiteFile.read` rejects gives the state `invalid` with the error text. A new session has no scenario, so
  it is `invalid` until the first scenario exists; the UI shows this as a hint, not as a failure.

## 8. Pages (R-53)

The density rule applies to each page:

1. A page answers one question.
2. A list row has a name, a status and one fact.
3. Passed items fold into one line. Failed items show.
4. Details open on demand: a page of their own, or a tab.

Routes and contents:

| Route | Question | Content |
|---|---|---|
| `/` | Which application needs attention? | One card for each session, failed sessions first: name, status of the last run, one fact (`1 of 12 scenarios`), and one line with the first failed scenario or the time. No separate line above the cards. `+ New session`. |
| `/sessions/new` | — | Two forms. Create: name, folder, application command, work folder, log file, fail level. Add a present folder: folder, and a name if the folder has no `session.json`. |
| `/sessions/:id` | What is the state of this application? | Three blocks with one fact and a link each: last run, scenarios (number, number without golden), names (number without a name, number new since the baseline). The shown command to run the session (section 7), with a copy button. |
| `/sessions/:id/scenarios` | Which scenarios exist? | Rows: name, last status, number of steps. With no scenario: the path of the scenario folder with a copy button, and the hint to record with `record --scenario <that folder>/<name>.json` (README, "Use"). |
| `/sessions/:id/scenarios/:key` | What does this scenario do? | Steps in groups: id, name, action as one readable line. A fold with the ignore rules, time limits and file path. |
| `/sessions/:id/scenarios/:key/:stepId` | What does this step expect? | Tabs: `Golden changes`, `History` (the kept runs of the step, 20 maximum, each with a link to its run). |
| `/sessions/:id/names` | Which components need a name? | Three facts: without a name, with a proposal, new since the baseline. Rows: window, component (field, or text, or label), proposed name, `new` mark. A row opens to show all fields. `Download names.patch`. |
| `/sessions/:id/runs` | What ran? | Rows: time, status, one fact (`1 of 12 failed`), label. |
| `/sessions/:id/runs/:runId` | What failed? | Title (`1 of 12 scenarios failed`). Failed scenarios as rows with the first failed step and one reason. One folded line for the passed scenarios. A fold `run details`: Java, operating system, locale, time zone, look and feel, label, application starts, command errors. |
| `/sessions/:id/runs/:runId/:key` | Where did it fail? | Note, warnings and error of the scenario. Steps in groups: status, id, name; a failed step also shows its counts. |
| `/sessions/:id/runs/:runId/:key/:stepId` | Why did it fail? | Title, the action. Tabs: `Differences · n`, `Log hits · n`, `Screenshot`, and `Thread dump` or `Error` only when present. |
| `/sessions/:id/settings` | — | The form of "create" with the present values. The other suite fields read-only, with the hint to edit `suite.json`. `Remove from the list` (the files stay). |

Inside a session, the tabs are Overview, Scenarios, Names, Runs, Settings. The tabs show on these five pages only.
A page below them (one run, one scenario, one step) has the breadcrumb and no session tabs, so two rows of tabs never
show together.

Details:

- **Differences.** A line of the form `CHANGED <path> .<attr>: expected=<v> actual=<v>` shows as path, attribute,
  expected value and actual value. Each other line (`MISSING`, `UNEXPECTED`, `WARN`, `WAIT_FOR`) shows as it is. If a
  `CHANGED` line does not parse, it shows as it is. The mockup shows the form. The expected value is neutral. Only
  the actual value has the failure color, because it is the wrong one; green here would say "passed". On the
  `Golden changes` tab the two values are a before and an after, and the two are neutral.
- **Log hits.** Each hit shows its source and its first line. A click shows the full text.
- **Times.** The UI shows local time, with `today` and `yesterday`.
- **Folder fields.** A browser cannot give a folder path to the page. The user types or pastes the path. The server
  checks it and the form shows the result.
- **States without data.** No session: an explanation and `+ New session`. No run: the shown command to run the
  session. A missing folder: the path and `Remove from the list`.
- **Statuses.** `PASS`, `FAIL`, `HANG`, `ERROR`, `NO_GOLDEN`, `no result`. Each status shows as a mark and a word
  (`Passed`, `Failed`, `Error`, `Hang`, `No golden`, `No run`), never as color only. `Passed` is a quiet mark and
  word with no tint. Each other status has a tinted label, so a failure is the only color in a list of passed items.

Note (2026-12-05, WP-16): `DESIGN.md` and the design `docs/superpowers/specs/2026-12-05-wp-16-web-ui-redesign-design.md` replace the direction "Quiet" of this section and quality rule 8. The direction is now "Developer Console", with a dark and a light theme. `DESIGN.md` is not written yet (WP-16 task 15).

Look (direction "Quiet", see the mockup for the values):

- Light and dark from one set of CSS variables, selected by the setting of the PC.
- System font; a monospace font for locators, actions and values.
- One accent color. Status colors are soft tints. A failed row has a light failure tint over its full width. A
  failed card has a border in the failure color. No bar on one side of a box.
- English only.
- The builder of the UI loads the `frontend-design` skill (Anthropic plugin `frontend-design`) before the first UI
  code, and gives this section and the mockup to it as the fixed direction. The skill refines type, spacing and
  detail inside "Quiet"; it does not select another direction. An agent that gets a UI task must get this instruction
  in its task text.

Quality rules (from the Impeccable audit of the mockup on 2026-11-29; the mockup obeys them):

1. **Contrast.** Text has a contrast of 4.5:1 or more against its background, in the light and the dark set, also on a
   tinted row and on a row with the pointer over it. Marks, the focus ring and the border of a form field have 3:1
   or more.
2. **Elements.** A link is `a`, an action is `button`, a list is `ul` or `ol`, a fold is `details`. The breadcrumb is
   a `nav` with a label. The tabs of a page have the tab roles. Headings are in sequence. No `div` or `span` acts as
   a control.
3. **Keyboard.** The user reaches each control with the keyboard. The focus ring is 2 px in the accent color.
4. **Icons.** One set of drawn SVG icons with one stroke width. No text character (`›`, `▾`, `+`) is an icon. An icon
   beside its word is hidden from a screen reader.
5. **Narrow window.** The UI is correct from a width of 480 px (a window beside the application). Cards go into one
   column, the breadcrumb becomes one link back to the parent, the fact of a row goes below its name, and a tab row
   scrolls. Phones are not a target.
6. **States.** Each control has these states: default, pointer over, focus, not available. Each page has these
   states: loading (grey lines in the form of the rows, no spinner), error (the problem and the action), no data.
7. **Motion.** 150 ms to 200 ms, for a change of state only. None when the PC asks for reduced motion.
8. **Type and space.** One fixed scale (12, 13, 14, 16, 20 px), numbers with equal widths, space in steps of 4 px,
   corner radius 8 px for boxes, 6 px for controls, 4 px for labels.
9. **Check.** Before a UI task is complete, the builder runs the Impeccable detector on the UI source
   (`impeccable detect`). Each finding is corrected, or has a written reason.

## 9. Front-end build

New Maven module `smoker-ui`, before `smoker-cli` in the reactor. Its jar holds the built files below
`smoker/ui/static/`. `smoker-cli` depends on it, and the shade step puts the files into `smoker-cli.jar`.

Tools (versions from the documentation of 2026-11-29; the set is not tested as a whole):

| Tool | Version | Note |
|---|---|---|
| frontend-maven-plugin | 2.0.2 | goals `install-node-and-npm` and `npm` (`ci`, then `run build`). **It needs Java 17 or later for the JVM that runs Maven.** |
| Node.js | v26.13.1 (Active LTS) | installed by the plugin below `target/`; it brings npm 11 |
| Vite | 8 | template `react-ts`; `base: '/'`; `build.outDir` below `target/classes/smoker/ui/static` |
| React | 19 | |
| TypeScript | 7.0 | the version of the Vite template |
| React Router | 8 | Data mode: `createBrowserRouter` with one loader for each route |
| Vitest, React Testing Library, jsdom | 5, 16, 31 | |

- No UI component library and no CSS framework: plain CSS with variables. No state or data library: the route loaders
  call one small API module.
- Two Maven properties make the build work behind Nexus: the Node download root (`nodeDownloadRoot` of the plugin) and
  the npm registry (`npmRegistryURL`). The defaults are the public addresses.
- `package-lock.json` is made against the public registry. npm then takes the packages from the configured registry
  (`replace-registry-host`, default `npmjs`).
- `npm run build` runs the type check, the unit tests of the UI and the Vite build. A failure fails the Maven build.
- For UI work: the Vite dev server with `server.proxy` for `/api` to a `ui` server on port 8765.
- `.gitignore` gets `node_modules/` and `.superpowers/`.

Effect on the present build: Maven must run on JDK 17 or later. The tests can still use a JRE 8 with `-Djvm`. The
Windows workflow already runs Maven on JDK 21. Two places say JDK 8 today and must change: `.gitlab-ci.yml:11` (the
image `maven:3.9-eclipse-temurin-8`) and `README.md:17` ("JDK 8-21").

**Decided (owner, 2026-11-29):** the builds run on JDK 21; the applications run on Java 1.8. So Maven runs on JDK 21
in each build, with no profile and no build without the UI. The example pipeline changes to a JDK 21 image (for
example `maven:3.9-eclipse-temurin-21` from the Nexus Docker proxy; the image name is not confirmed). All Java code
stays at source level 8, and the tests use a JRE 8 with `-Djvm`.

## 10. Shared decisions for the later parts

These are directions, not designs. Each later work package confirms or changes them.

- The API stays below `/api/v1`. The UI reaches all data through one API module, so a central page (WP-14) can use
  the same pages with another data source.
- Live status (WP-11) uses server-sent events on one connection for each browser tab. A browser allows about 6
  connections to one address over HTTP/1.1.
- The control channel to the agent (WP-13) changes decision 3 of `docs/architecture.md`. WP-13 decides its form.

## 11. Tests and the completion criterion

Unit tests (`smoker-cli`, JUnit 4): `session.json` (fields, defaults, errors), the session list (ids, missing folder),
the run id, the delete of old run folders (never the run that just ended), the step history from run folders, the
lint counts and the baseline comparison, the shown command, each API path against folders in a temporary folder, and
the five protection rules of section 7.1.

Unit tests (`smoker-ui`, Vitest): the status element, the fold of passed items, the parse of a difference line with
its fallback, and each route with example API data.

`SelfTestIT`, new test `sessionKeepsRunsAndTheUiShowsThem`, with a session folder made from the demo suite:

1. `run --session` gives NO_GOLDEN. For each scenario: `approve --run runs/<id>/<key> --scenario <file>`
   (`approve` takes the result folder of one scenario, `Main.java:333`). A second `run --session` gives PASS.
2. `runs/` has two folders. Each `job-result.json` has `dir` for each scenario that ran.
   `lint --session` gives exit code 0.
3. `ui --port 0 --no-open --home <temporary folder> --session <folder>` prints `ui: http://127.0.0.1:<port>/`.
4. `GET /api/v1/sessions` gives the session with the last status PASS. The step path of one scenario step gives two
   kept runs. `GET /` and `GET /sessions/x/runs` give the same HTML page. A request with `Host: example.org` gives
   status 403. The test then stops the process.
5. With `keepRuns` 1, a third run leaves one folder in `runs/`: the folder of the third run.

No browser test runs in the Maven build.

Completion criterion of WP-10 (item 3 comes from the audit of the mockup):

1. `mvn -B verify` and `mvn -B verify -Plocale-tr` pass on macOS, and the three jobs of the Windows workflow pass.
2. On the Windows PC with `p2.product`: the owner makes a session in the UI, runs `run --session` two times from the
   CLI, and each page of section 8 shows the data of these runs. The report is `docs/wp-10-windows-report.md`.
3. An Impeccable audit of the built UI gives no P0 finding and no P1 finding.

## 12. Documents

Update in the same pull request:

- `README.md`: new sections "Session folder", "Web UI", `run --session` and `lint --session`; the build section
  (Node, JDK 17 for Maven in place of "JDK 8-21", the two properties); the `dir` field in "Matrix report".
- `docs/architecture.md`: the diagram, the module map (`smoker-ui`, the `Session*` and `Ui*` classes), a new section for the UI server.
- `docs/development-plan.md`: section 13 of this document.
- `docs/requirements.md` or the plan: R-50 to R-53.
- `CLAUDE.md`: the commands, the `SelfTestIT` paragraph, a state section.
- `.gitlab-ci.yml`: the JDK 21 build image and the two Nexus properties (section 9).
- `.github/workflows/windows.yml`: only if the build needs a change there.

## 13. Changes to the development plan

- New decision 10 (owner, 2026-11-29): the tool gets a web UI in six parts, WP-10 to WP-15. The CLI stays for
  pipelines.
- The order against the field phase (decision 8) is open: the owner decides if WP-10 starts before Milestone 1.
- New WP-06 item: a larger recording control in the application, docked to a screen edge, with keyboard shortcuts for
  record, pause and mark step. It answers the full-screen problem without the web UI.

## 14. Decisions of the designer (the owner did not decide these)

1. Two files, `session.json` and `suite.json`, not one (section 5).
2. `run --session` is always suite mode: one application start for all scenarios, with the retry rule.
3. The run id is the UTC time, and the user cannot set it.
4. The tool keeps 20 run folders and deletes older ones (`keepRuns`).
5. No history file: the run folders are the history, 20 runs at most in a view. `runs/` is not for Git; the tool
   writes a `.gitignore`.
6. `job-result.json` gets the field `dir`.
7. The default port is 8765. The session list is in `<user.home>/.smoker`. The session id comes from the name.
8. The `Host` and `Origin` checks of section 7.1. The server reads the files that a listed suite names, also outside
   the session folder; only the screenshot endpoint gives file content as it is.
9. Folder paths are typed, with no folder browser.
10. The Settings page edits only the basic fields. The other suite fields are edited in `suite.json` by hand.
11. The first mockup showed "86 % named". The files do not hold the number of all interactive components, so the UI
    shows only the number without a name and the number with a proposal.
12. No link to the attempt in the shared JVM (`<name>.shared`) in WP-10.
13. React Router in Data mode, plain CSS, no component library, no data library.
14. No browser test in the Maven build.
15. Requirement numbers R-50 to R-53 and work package numbers WP-10 to WP-15.
16. New command `lint --session`, so the CLI and the Names page give the same numbers.
17. No `record --session` in WP-10. The UI shows the scenario folder and the user records as today. A record command
    for a session needs the `before` and `after` commands of the suite (a simulator), which is work for WP-13.
18. The UI shows one command, `run --session`, made by the server with absolute paths in double quotes.
19. Results of the Impeccable audit (2026-11-29), which change points the owner saw in the mockups: the home page has
    no line above the cards; a failed row has a tint and not a colored edge on the left; a passed status has no
    green label; the session tabs show on five pages only; the expected value is neutral.
20. The UI is correct from a width of 480 px. Phones are not a target.
21. Two skills for the UI work: `frontend-design` when the builder writes UI code, and the Impeccable detector and
    audit as the check.

## 15. Not confirmed

- The name of the JDK 21 Maven image in the Nexus Docker proxy.
- The layout that the Nexus proxy needs for the Node download, and the behavior of `npm ci` against the Nexus npm
  proxy.
- frontend-maven-plugin on JDK 21 and JDK 27 (its own tests use 17 and 25).
- `com.sun.net.httpserver` on the JRE 8 of the Windows PC, and `java.awt.Desktop` through a remote desktop.
- TypeScript 7 against earlier versions: not examined.

## 16. Left to the builder

- The private structure of the `Session*` and `Ui*` classes and of the components in `smoker-ui`.
- The exact JSON shapes of the API.
- The CSS values for the dark set, spacing and type sizes, with the mockup as the guide.
- The wording of hints and empty states.
- How the unit tests of the API start the server.
