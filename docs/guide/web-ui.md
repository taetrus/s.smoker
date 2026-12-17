# Web UI

The command `ui`, its pages and its requests. Overview and quick start: [README](../../README.md).

## Web UI

`ui` starts a local web server for the session folders (WP-10, R-52). It serves the API and the pages of the UI.

```
java -jar smoker-cli.jar ui [--port <n>] [--no-open] [--home <folder>] [--session <folder>] [--agent <agent jar>]
java -jar smoker-cli.jar --encoded-args <command> <argument> ...
```

`--encoded-args` as the first argument means: each other argument is in the ASCII form (F-36, R-86). A byte of the UTF-8 text outside U+0020 to U+007E, and `%`, becomes `%XX` (two hex digits). The CLI decodes the arguments before it reads the command. A wrong argument gives exit code 2 and `--encoded-args: not in the encoded form: <word>`. The server of `ui` gives this form to each child, so a folder name with a character outside the code page of Windows reaches the child. A command line with only plain arguments has no mark.

| option | meaning | default |
|---|---|---|
| `--port` | TCP port from 0 to 65535; 0 selects a free port | 8765 |
| `--no-open` | do not open the browser | the browser opens |
| `--home` | home folder of the tool: the session list, `settings.json`, `undo/`, (WP-14) `machine.lock` and `wait/`, and (WP-15) `app/` (the record of the running application, and `cli-output.log` of the `app` children); the children of `ui` get it as their `--home` | `<user.home>/.smoker` |
| `--session` | add this session folder to the list before the start | none |
| `--agent` | the agent jar that the shown commands name | `smoker-agent.jar` beside the CLI jar, if it is there |

- Build select (R-75): when the suite file has the token `{build}` and `session.json` has a build folder or a default build, the top bar shows the select `Build` before `Run all`.
  The two record forms (`Record a scenario`, `Record more steps`) show the same select. The default build is the first option, `<name> (default)`, or `<name> (default, not found)`.
  Without a default, the newest build of the list is selected. The choice is kept in the page for each session. A reload forgets it, and the default applies again.
  `Run all` sends the name of the build only when you chose one, the suite has the token and the name is in the list of builds. After a failed read of the list, or when the token left the suite, `Run all` sends no name. When the session has no default and no build exists, `Run all` is disabled with `No build: set a build folder in Settings.`
  Checked by Vitest only; not seen in a browser.
- The first line on stdout is `ui: http://127.0.0.1:<port>/?token=<token>`. The command prints and flushes it after the server is bound.
  The token has 32 hexadecimal characters. The server makes a new one at each start and keeps it in memory only. The browser opens this address.
  A message on stderr, for example about a damaged `sessions.json`, comes before it.
  A bookmark of the page needs the new link after each start of `ui`.
- The command runs until you stop it (Ctrl+C). It starts a process only when a client asks for a run or a recording (sections "Run from the UI" and ["Record from the UI"](#record-from-the-ui) below).
- The browser opens through `java.awt.Desktop`. When that is not possible, the command prints the address only.
  On a PC that other users share (Linux), the link with the token can be visible in the command line of the browser that `ui` opens. Use `--no-open` there (not tested).
- Exit code 2 and a text that starts with `ui: ` or `session: `, for each of these errors:
  - an unknown option, or a `--port` that is not a number from 0 to 65535;
  - a missing value of `--home`, `--session` or `--agent`;
  - a path of one of them that is not valid (`ui: --<option> is not a valid path`);
  - an `--agent` that is not a file, or a `--session` folder that is not valid;
  - a `--home` where `sessions.json` cannot be written: this error comes only with `--session`, because only then does the command write the file at the start;
  - a port in use (`ui: port <n> is in use; give --port`);
  - a jar without the web UI (`ui: this jar has no web UI`).
- The user settings are `<home>/settings.json` (WP-16, R-67). Today the file has one key, `theme`: `dark` or `light`. No key means `system`: the page follows the setting of the browser.
  `GET /api/v1/settings` gives `{"theme":"system"}`. `PUT /api/v1/settings` with `{"theme":"dark"}` (`system`, `dark` or `light`) writes the file and gives 200 and the same form.
  Another value gives 400 with `"field":"theme"` and the error `settings: the theme must be system, dark or light`. A write error gives 500. A request needs the start token, like each API request.
  `PUT` keeps the unknown keys of the file and writes the file in one step (`Json.writeAtomic`). A missing or damaged file gives `system`; a read error prints one line `ui: settings.json was not readable (<reason>)` for each damage, not one at each read (tested in `UiSettingsTest`).
  The setting belongs to the user, not to a session: each `ui` process on the same `--home` shares it, and a second process reads it at each page request.
  For a theme `dark` or `light`, the server sets `data-theme` on `<html>` in `index.html` (`<html lang="en" data-theme="dark">`). With `system` the page is not changed.
  Tested with unit tests (`UiSettingsTest`, `UiApiTest`, `UiServerTest`).
  The top bar has the theme switch (WP-16, R-67): a group `Theme` of three icon buttons, `System`, `Dark` and `Light`. A click, or an arrow key, changes the page at once and sends `PUT /api/v1/settings`.
  The choice is stored on the server in `<home>/settings.json`, so it holds for each browser that opens this home folder. `System` removes `data-theme`, and the colours then follow the colour scheme of the PC (CSS media query).
  If the save fails, the page keeps the theme and shows `The theme was not saved.` Tested with Vitest (`theme.test.ts`, `ThemeSwitch.test.tsx`); not tested in a browser, and the `System` rule with a light PC is not tested.
  Each status shows a mark with its word (WP-16, R-72): a dot for `Passed`, a square with a cross for `Failed`, `Error` and `Hang`, a triangle for `No golden`, a ring for the states without a result, a ring that pulses for `Running`, and a square outline for `Stopped`. Tested with Vitest (`StatusMark.test.tsx`); not tested in a browser.
  An alert row uses the same shapes: a square with a cross for an error, a triangle for a caution, a ring for a note. A link has the text colour and an underline; the accent colour marks the primary button, the selection and the focus ring only.
  Fact labels and the labels `Expected`, `Actual`, `Before` and `After` are in small capitals; a section of a detail (`Changes of <id>`, `History`) has a title of 1 rem. A text of the server shows without its prefix (`session:`, `run:`, `names:`, `undo:`, ...). Tested with Vitest; not tested in a browser after this change.
  The fonts are self-hosted and licensed under the SIL Open Font License 1.1: Onest (text) and Azeret Mono (code and numbers), from the npm packages `@fontsource-variable/onest` 5.3.1 and `@fontsource-variable/azeret-mono` 5.3.0, subsets `latin` and `latin-ext`.
  The build writes them as four hashed `woff2` files in `/assets/` (no `data:` URI, no CDN, because of the Content-Security-Policy). The licence texts are in `smoker-ui/licenses/` (`OFL-Onest.txt`, `OFL-Azeret-Mono.txt`). A build showed 4 `woff2` files and no `data:` in the CSS; the fonts in a browser are not tested.
- The session list is `<home>/sessions.json`. The command keeps no copy of it: it reads the file at each call. A second `ui` process on the same
  `--home` and a hand edit of the file take effect at the next request. A listed folder that is missing stays in the list.
  Two processes that add a session at the same moment can still lose one entry, and both write `sessions.json.tmp`. The tool has no lock between processes. Run one `ui` for one home.
  A read error is each error except "no such file": for example a permission error on the file or on the folder, a symbolic link into an unreadable folder, a link loop,
  a link whose target is missing, or a file that another program holds. It is tried again 3 times with 50 ms before each try, 150 ms at most. If it stays,
  the call fails with `The session list cannot be read: sessions.json (<kind of error>)`: the API gives status 500 with that text, the UI shows it, and `ui` at the start gives exit code 2 and a text that starts with `ui: `.
  The file is not moved, not changed and not shown as an empty list. The list is complete again when the error ends.
  A file whose text does not parse (also an empty file, a cut file, or bytes that are not valid UTF-8) is tried again in the same way, because an editor can be in the middle of a write.
  A byte order mark at the start is allowed.
  If it stays, it is moved to `sessions.json.damaged` (`-2`, `-3` for a used name) and the list is empty; this also happens while the command runs, and the message goes to stderr.
  An add or a remove writes a new file only after the move. Only a file that is absent (no such file, and no link in its place) gives an empty list: at once when the process never read a list there, else after the same retries.
  A link whose target is missing is a read error, because a write would replace the link.
  Tested (macOS, `SessionListTest`, `UiApiTest`, `MainTest`; the permission tests are skipped on Windows and for root): read errors at `entries`, `find`, `add` and `remove`, the 500 text, a cut file that becomes whole during the retries and a cut file that stays. Not tested: a sharing violation on Windows.
  The id of a session comes from its name when it is added: lower case, each character that is not `a-z` or `0-9` becomes `-`.
  A used id gets `-2`, `-3` and so on. The id `new` is not free, because `/sessions/new` is a page: a session named `new` gets the id `new-2`.
- The shown commands, for example `java -jar "<CLI jar>" run --session "<folder>" --agent "<agent jar>"`, are for copy.
  The UI does not start these texts. Each path is in double quotes. When the session path, the jar path or the agent path has a character that a shell can change inside
  double quotes, the command is an empty text and the UI shows `The path of this session has a character that a shell can change. Write the command by hand.`
  without a copy button. These characters are `"`, U+201C, U+201D and U+201E (curly double quotes; PowerShell takes them as quotes), a backtick, `%`, `!` (interactive bash), a control character,
  a `$` that is not followed by `\` or the end of the text, and a `\` at the end.
  `\\server\D$\x` stays copyable. The `record` hint of the empty Scenarios panel puts the path in double quotes (`record --scenario "<folder>/<name>.json"`) and follows the same rule for the scenario folder.

The UI has no login. The server answers on the local address `127.0.0.1` only, so another PC cannot reach it.
Each user of the same PC can reach the port, because the port is open on the PC. Each API request needs the start token (rule 6 below); without it, the answer is status 401.
A client that has the token can change a session: the name, `keepRuns`, the `app` command, and the build fields `buildDefault` and `buildDir` (WP-14: the texts of `build.default` and `build.dir` in `session.json`; an empty text removes the field, no field left removes `build`, a line break gives 400; a text of blanks or a text that is not a path on this platform gives 400 with `field` `buildDefault` or `buildDir`, for example `session: 'build.default' is not a path: <text>`; the server parses the changed `session.json` with the rules of the reader before it writes, so it writes no file that a run cannot read). A `workDir` that starts with `{build}` is accepted; another `workDir` must be an absolute path. It can also start the session, so a changed `app` command runs.
For this, the token is as strong as a login of the PC user. The server does not ask who sends the request; it asks only for the token.
Another user of the PC without the token gets status 401 (from the code; no test shows this chain).
On a PC that other people use, stop `ui` when you do not use it.
The CLI stays the tool for pipelines: use `run`, `run --session` and `lint` in a job, not the UI.

Protection (the server reads and writes files; a request for a run or a recording starts one child process, see ["Run from the UI"](#run-from-the-ui) and ["Record from the UI"](#record-from-the-ui)):

1. The server binds `127.0.0.1` only.
2. A request whose `Host` header is not `127.0.0.1:<port>` or `localhost:<port>` gets status 403. Two `Host` or `Origin` headers give 403 too.
3. A request that is not `GET` needs `Content-Type: application/json`. Its `Origin` header must be `http://127.0.0.1:<port>` or `http://localhost:<port>`.
   Without them the status is 403, also for `HEAD`. A method other than `GET`, `POST`, `PUT` and `DELETE` gives 405.
   The server sends no CORS header.
4. A request body larger than 1 MB gives 413. The server reads at most 1 MB and one byte of it.
   The JDK server may read up to 64 KB more of an unread body when it closes the exchange.
   A client that is still sending can then get a connection reset instead of the 413.
5. Each response of the tool has `X-Content-Type-Options: nosniff`. API responses have `Cache-Control: no-store`.
   The JDK server makes some answers itself. Examples: 400 for a bad request line or a second `Host` header, and 404 for `OPTIONS *`.
   These answers have no such header.
   Pages have `Content-Security-Policy: default-src 'self'; frame-ancestors 'none'`.
   Each response that the tool makes also has `Referrer-Policy: no-referrer`.
6. A request to `/api` or below `/api/` needs the start token (WP-11, R-57). The token is the header `X-Smoker-Token`.
   A `GET` request can send it as the query parameter `token` instead. A request without the right token gets status 401 with `{"error": "ui: token needed"}`.
   Rules 1 and 2 come first: a wrong `Host` gives 403, not 401. The static files need no token.
   The page reads `token` from its address, keeps it in `localStorage` (key `smoker.token`; in memory when the browser gives no storage),
   removes it from the address, and sends the header on each `fetch` request. The screenshot and the `names.patch` download are loaded by the browser:
   their addresses have `?token=`. After a new start of `ui` the stored token is wrong: the API gives 401 and the page says
   `This page needs the link of the server`. Open the new link of the terminal to replace the stored token.
   Tested (macOS, Chromium via Playwright, 2026-12-01): the link with the token opens Home, the address has no `token` after the load,
   and an empty `localStorage` gives the token state. Not tested in a browser: the screenshot address, the `names.patch` link, a browser without storage (Vitest only), the dev server with a token.

### Run from the UI

The server starts and stops a run of a listed session (WP-11, R-54, R-56). The child command is `run --session ...`. When one argument has a character outside U+0020 to U+007E, the child gets `--encoded-args` first and all arguments in the ASCII form (see ["Web UI"](#web-ui)). Tested in unit tests (`UiRunsTest`) and with a real child (`EncodedArgsChildTest`, macOS). Not tested: Windows.
With a running application (WP-15, R-84) the page changes in three places. When the application of this session lives, the build select does not show: the run control shows `In the running application` and the build name of the application when it has one, and `Run` sends no build. When the application of another session lives, `Run` is off with the reason `An application of the session "<name>" is running.` The question of `Stop run` of a run in the running application has the sentence `The application stays open.` Tested in Vitest (`RunControl.test.tsx`). Not tested: a browser, Windows.

| Method and path | Answer |
|---|---|
| `POST /api/v1/sessions/{id}/runs` with the body `{}`, `{"build": "<name>"}` or `{"only": ["<key>", ...]}` | 201 `{"id": "<run id>"}`; 400 `{"error": "...", "field": "build"}` or `"field": "only"`; 409 `{"error": "..."}`; 500 `{"error": "run: ..."}` when the child does not start |
| `GET /api/v1/sessions/{id}/builds` | 200 `{"token": true, "default": {"name", "path", "exists"}, "list": [{"name", "modifiedAt"}]}`; 404 for an unknown session; `POST` gives 405 |
| `POST /api/v1/sessions/{id}/runs/{runId}/stop` with the body `{}` | 202 `{}`; 409 `run: the run is not in progress`; 404 when `{runId}` is not a run folder of the session |

- The two paths need the token, the own `Origin` and `Content-Type: application/json`, as each other `POST`.
- A start makes `runs/<id>/` (`SessionRuns.newRunId`) and starts one child process with a command list, not through a shell:
  `<java.home>/bin/java -cp <java.class.path> smoker.cli.Main run --session <folder> --agent <agent jar> --run-id <id> --home <home of ui> --origin ui [--build <path>]`.
  `--build` is present only for a build name of the list (see below). For the default build the child reads `session.json` itself.
  With `only` the child gets `--only <key>,<key>` (F-38, R-91; see ["Run of some scenarios"](sessions-and-ci.md#run-of-some-scenarios-f-38-r-91)). `only` must be an array of texts with one key or more of the list of the server, else 400 with `field` `only` (`run: only must be an array of texts`, `run: only needs at least one scenario`, `run: no scenario <key> in the suite`). Tested in `UiRunsTest` and `UiApiTest`.
  The folder comes from the session list, not from the request. stdout and stderr of the child go to `runs/<id>/cli-output.log`. The child gets no input (its stdin is closed).
  If the child does not start, the server removes the run folder again (when it is empty or holds only `cli-output.log`).
- One run at a time for all listed sessions. A start gives 409 when the child of this server lives, or when the newest run folder of a listed session holds its `run.lock`
  (a run of another process, for example a `run --session` in a terminal). The check has a gap: two `ui` servers of one home that get a start at the same moment (before the first child has the lock) can both start a run. An experiment on macOS (2026-12-01) gave two 201 answers and two applications. Use one `ui` server for one home. The newest run folder is the newest folder of `runs/` whose name is a run id; a folder such as `old` is not a run. A listed session that is missing or damaged does not stop the check.
  Order of the 409 texts: `run: a run is in progress`, `run: a recording is in progress` (WP-13, see ["Record from the UI"](#record-from-the-ui)), the `error` of the session summary (the session or its suite is not valid), `run: the server knows no agent jar; start ui with --agent`.
  `GET /api/v1/sessions/{id}` has the same rule as `run`: `canRun`, and `reason` (`active`, `activeRecord`, `machine`, `invalid` or `noAgent`, the first that applies), `activeRun` (`sessionId`, `sessionName`, `runId`) and, for `activeRecord`, `activeRecord` (`sessionId`, `sessionName`, `key`).
  The reason `machine` (WP-14): the machine lock in the home folder of `ui` is held, and no run and no recording of a listed session is in progress. A start gives 409 `run: the machine is in use` (a recording: `record: the machine is in use`). It comes after `active` and `activeRecord` and before `invalid`.
  `run.waiting` lists the jobs that wait for the machine, the oldest first, at most 20: `{"sessionId"?, "sessionName", "origin"?, "build"?, "since", "limitS"}`. It is absent when no job waits. A job of a session that is not in the list has no `sessionId`, and `sessionName` is the name of its folder. The server only reads the wait files and deletes none; a damaged file is skipped.
  The run data (`GET .../runs` and `GET .../runs/{runId}`) have `origin` and `build` when the run has them (from `job-result.json`, or `job-progress.json` while no result exists). `GET /api/v1/sessions/{id}` has `session.buildDefault` and `session.buildDir`, the texts of `session.json`, absent when not set. `GET .../record` has `build` from `record.json`.
  Tested (macOS, unit tests `UiRunsTest`, `UiRecordTest`, `SessionDataRunsTest`, `SessionRecordTest`, `UiApiTest`); not tested: a job that waits on another PC.
- Each start and each session page reads all listed sessions (the check for a run of another process). A session on a dead network drive can delay them (not tested).
  A read error of `sessions.json` gives status 500 and starts no run.
- A stop needs only the session in the list and a run folder: it works also when `session.json` is damaged. It accepts each run folder that is in progress, not only the newest.
  If the run folder cannot be made (for example `runs` is a file), the start gives 500 with a text that starts with `run: `.
- A stop makes the file `stop-request` in the run folder when the run is in progress (the child of this server, or a lock held by another process). It makes no other change.
- When `ui` ends, the server does not stop the child. The run goes on. When a terminal sends Ctrl+C to both processes, the child stops as `run` stops after Ctrl+C. On Windows, Ctrl+C on `ui` ended only `ui`, and the run ended normally (F-31, JDK 25 and Java 8, classic console, Windows Terminal).
- Tested (macOS, `UiRunsTest`, `UiApiTest`, `UiServerTest`, fake processes, and the packaged jar with `curl` and the demo application, 40 copies of `short.json`):
  a start gives 201 and a second start gives 409; the detail shows `active`; a stop gives 202 and the run ends with a `job-result.json` (the scenarios that did not run are ERROR);
  a stop after the end gives 409; a start after the end gives 201; the child ran on after `SIGTERM` to `ui` (no terminal) until a `stop-request` file was made by hand;
  a request without the token gives 401 and with a foreign `Origin` gives 403. A real child process through the production starter gets an empty input and writes its output to the file.
  A run whose lock a real second JVM holds refuses a start (`aRunOfARealSecondJvmRefusesTheStart`).
  Tested (macOS, `SelfTestIT`, `uiStartsARunShowsItLiveAndStopsIt`, demo application, JRE of the build): `ui --agent` prints the link with the token and `GET /api/v1/sessions` without it gives 401;
  a start gives 201 and the folder `runs/<id>/`; a second start at once gives 409 `run: a run is in progress`; the result has the statuses that `run --session` gives for the same session (NO_GOLDEN);
  `run.lock` is free and `job-progress.json` is gone after the end; a stop while a scenario waits gives 202, the application output has `stop request; stopping the application`, the scenario in work has its
  finished step and the error `run stopped by the user`, `job-result.json` has `"stopped": true`, the `after` marker exists, and `GET .../runs` shows `stopped`. The demo application holds an exclusive file lock while its JVM lives (`-Ddemo.holdLock`): the test sees with `tryLock` that the lock is held while a scenario is in work (runs 1, 2 and 3) and free within 30 s after the end of each of the three runs, so no application JVM stays.
  The integration test also passes on GitHub-hosted Windows (2026-12-01, JDK 21 and JRE 8). Tested on Windows with `p2.product` (scripted clicks, headless Chrome): `docs/wp-11-windows-report.md`. Not tested: Ctrl+C on `ui` during a run in a terminal on macOS and Linux.

- Build (WP-14, R-75, R-76). The body field `build` is the name of one subfolder of `build.dir`. Absent, `null` and `""` mean the default build. A value that is not a text gives 400 with `field` `build`.
  `GET .../builds` lists the plain subfolders of `build.dir` (the name matches `[A-Za-z0-9._-]{1,100}`, not `.` or `..`; no link is followed), the newest first, at most 50. The server reads the folder at each request.
  A name that is not in the list gives 400 `run: the build <name> is not in the list`. A suite with `{build}`, no `build.default` and no build in the request gives 400 `run: choose a build`. A build in the request and a suite without `{build}` gives 400 `run: the suite file has no {build}`.
  These 400 cases come before the 409 cases. The server never takes a path from the request. Tested in `SessionBuildTest`, `UiRunsTest` and `UiApiTest`.

### Running application from the UI

The server shows the running application and starts the `app` commands on a request of the user (WP-15, R-84). The state is in the files of `<home>/app/` (see ["Running application"](running-application.md#running-application-wp-15-r-80-to-r-85)). The server opens `app.json` only for the time of one read. It writes no record and deletes nothing. It makes the folder `app/` and the log of its child (`cli-output.log`). It never stops an application by a process id: a close is the child `app close`. The `app` children get `--encoded-args` and the ASCII form of their arguments when one has a character outside U+0020 to U+007E (see ["Web UI"](#web-ui); tested in `UiAppTest`, not tested on Windows).

| Method and path | Answer |
|---|---|
| `GET /api/v1/app` | 200, the state (below) without `own` |
| `GET /api/v1/app/processes` | 200 `[{"pid", "name"}]`, the list of `app list` (the server calls the attach API itself and starts no child); 409 without the module `jdk.attach` |
| `POST /api/v1/sessions/{id}/app/start` with `{}` or `{"build": "<name>"}` | 202 `{}`; 400 with `field` `build`; 409 |
| `POST /api/v1/sessions/{id}/app/connect` with `{"pid": <n>}` and optional `"build"` | 202 `{}`; 400 with `field` `pid` when `pid` is not a whole number or not in the present list of the server (`app: no Java process <n> in the list`); 409 |
| `POST /api/v1/app/close`, `POST /api/v1/app/disconnect`, `POST /api/v1/app/restart` with `{}` | 202 `{}`; 409 |

- Each request needs the token. Each `POST` needs the own `Origin` and `Content-Type: application/json`.
- The browser names a process by a process id of the present list and a build by a name of the build list, never by a path.
- The server keeps one child of the kind `app` at a time. A second request gives 409 `app: a request is in progress`. Without the module `jdk.attach` each `POST` gives 409 `app: this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)`. Without an agent jar a start or a connect gives 409.
- The child command is `<java> -cp <class path> smoker.cli.Main app <sub> --home <home> [--session <folder>] [--agent <jar>] [--pid <n>] [--build <path>]`. `--session` and `--agent` are in `start` and `connect` only; `close`, `disconnect` and `restart` read the agent jar from `app.json`. The output of the child goes to `<home>/app/cli-output.log` (appended).
- The state (`GET /api/v1/app`, and the part `app` of `GET /api/v1/sessions/{id}`): `available` (false without `jdk.attach`), `state` (`none`, `running`, `ended`, `held` (a lock without a record) or `working` while a child runs), `kind`, `own` (only in the session detail: the application belongs to this session), `session` (`{id, name}` when the session of the record is in the list) or `folder`, `pid`, `name`, `java`, `since`, `build` (the name of the build folder), `busy` (the verb of the working child), `lastError`.
  When the child ends with an exit code that is not 0, `lastError` is the last line of its output that starts with `app:` (else `app: the request failed`). The next request clears it. A damaged `app.json` gives `running` or `ended` with no `session` and no `folder`.
- `run` and `record` part of the session detail: the reason `application` (a running application of another session lives; `canRun` or `canRecord` false; a start gives 409 `run: an application of another session is running`, `record: ...`). It comes after `active` and `activeRecord` and before `machine`. For the own running application the part has `running` true and no reason, and a start adds `--running` to the child command. A `build` in the body is then 400 `run: --build cannot be used with the running application` (`record: ...`, field `build`).
- The run data have `application` (`started` or `connected`) for a run in the running application, from `job-result.json` or `job-progress.json`.
- Tested (macOS, `UiAppTest`, `UiRunsTest`, `UiRecordTest`, `UiApiTest`, `UiServerTest`, `SessionDataRunsTest`, fake children and a fake attach API). The IT starts a run through the server with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`); the pages have Vitest tests and a browser audit (Chromium, macOS). Not tested: Windows, `p2.product`, a browser other than Chromium.

### Record from the UI

The server starts and stops a recording of a listed session (WP-13, R-63, R-66). The child process is `record --session` (see ["Record folder"](recording.md#record-folder)). It gets `--encoded-args` and the ASCII form of its arguments when one has a character outside U+0020 to U+007E (see ["Web UI"](#web-ui)). Tested in `UiRecordTest`. Not tested: Windows.
With a running application (WP-15, R-84): `Record a scenario` and `Record more steps` show `In the running application` in place of the build select and send no build; for the application of another session they show the reason `An application of the session "<name>" is running.` The record page shows `In the running application` in its state line, `The application resets…` for the phase `resetting`, and the ended state for the phase `failed`. The question of `End recording` reads `End the recording?` with the sentence `The application stays open.` Tested in Vitest (`ScenarioPanels.test.tsx`, `Record.test.tsx`). Not tested: a browser, Windows.
All paths are below `/api/v1/sessions/{id}`. Each path needs the token. Each `POST` needs the own `Origin` and `Content-Type: application/json`.

| Method and path | Answer |
|---|---|
| `POST /record` with the body `{"scenario": "<key>"}` or `{"newScenario": "<name>"}`, and optional `"build": "<name>"` | 201 `{"key": "<key>"}`; 400 `{"error": "...", "field": "newScenario"}` (or `"build"`); 400 for a wrong body; 404 `record: no scenario <key>`; 409 `{"error": "..."}`; 500 `{"error": "record: ..."}` when the child does not start |
| `GET /record` | 200 the state of the recording; 404 when the session has no `record/record.json` and no child of this server |
| `GET /record/events` | `text/event-stream` with the events `state` and `end`; 404 as `GET /record`; 503 when 16 streams are open |
| `POST /record/stop` with the body `{}` | 202 `{}`; 409 `record: no recording is in progress` |
| `POST /record/commands` with the body `{"cmd": "<name>", ...}` | 200 `{"ok": true, "data": ...}`; 400 `{"error": "record: ..."}`; 409 `{"error": "...", "field": "..."}` or `record: no recording is in progress`; 504 `{"error": "record: the application did not answer"}` |
| `POST /record/save` with the body `{}` | 200 `{"saved": true, "key": "<key>", "steps": 3, "snapshots": 2, "lint": 4, "message": "<text>"}`; 409 `{"error": "..."}`; 500 `{"error": "record: the draft is damaged"}`; 504 `{"error": "record: the application did not answer"}` |

- The record child gets `--home <home of ui>` and, for a listed build name, `--build <path>` (no `--origin`). The body field `build` and its 400 cases are as for a run (texts with the prefix `record: `).
- Command. The body has `cmd` and the fields of the command. The server checks the types only. The recorder checks the meaning.
  The server makes a new `id` (32 hex characters), appends the line to `record/commands.jsonl`, and waits at most 2 s for the `answer` of this `id`.
  This request does not hold the lock for changes. Type rules (a wrong type gives 400):

  | `cmd` | Fields |
  |---|---|
  | `record`, `pause` | none |
  | `pick`, `waitFor` | `on`: true or false |
  | `addWaitFor` | `locator`: an object; `attribute` and `matches`: texts; `timeoutMs`: a whole number, may be absent |
  | `rename` | `step` and `name`: texts |
  | `group` | `step` and `group`: texts |
  | `move` | `step`: a text; `delta`: -1 or 1 |
  | `delete`, `preview` | `step`: a text |

  `save` and an unknown `cmd` give 400 (`record: save has its own request`, `record: unknown command <cmd>`). A line longer than 64 KB gives 400.
  Line limits: a command line has at most 64 KB. The server reads an event line of at most 8 MB; it skips a longer line, writes `ui: record: skipped <n> line(s)` to its output, and the state gets `skippedLines` (the page shows an alert).
  The agent shortens each value of `picked` and each preview line to 2000 characters and appends `…` (it does not split a surrogate pair).
  The event `picked` then has `cut`, the list of the shortened attributes. For such an attribute the default of `Matches` is the literal regex of the kept start, then `[\s\S]*`, so the full match of the replay passes on the real value.
  A client `id` is replaced. Answers: 200 when the recorder did the command; 409 with the `error` of the recorder, and `field` when it names one;
  409 `record: no recording is in progress` without a recording, also when the recording ends during the wait; 504 when no answer came in 2 s. After a 504 the line stays in the file,
  and the application runs it when it reacts again. The `steps` and `mode` events of the effect can come after the answer: read them from the stream.
  Tested in the unit tests with a thread as the agent. Not tested with a real agent.
- Save (R-65). The server copies the draft of the recorder into the session. The steps, in this order:
  1. 409 `record: no recording is in progress` when no recording of the session is in progress.
  2. The server sends the command `save` and waits at most 30 s for its answer. It does not hold the lock for changes in this time.
     No answer gives 504, and no file of the session changes. When the recording ends during the wait, the server gives 409 `record: no recording is in progress` at once. The command stays in the file. When the recorder saves later, the state has `unsaved` true, and the next save copies the draft.
     A refusal of the recorder gives 409 with its `error`.
  3. The server takes the lock for changes. A run of the session in progress (also one from the command line) gives 409 `record: a run of this session is in progress`.
     A recording of the session does not refuse this write: the save of a recording is the one exception of the record rule (see "Writes during a recording").
  4. The target. For a scenario of the suite: the scenario file of the key; 409 `record: the scenario <key> is not in the suite now` when the key is not in the suite now.
     For a new scenario: `<name>.json` in the folder of the first folder entry of `scenarios`. The server makes the folder when it does not exist.
  5. The server reads `record/draft/<key>.json` and its golden file with the readers of the tool. A file that it cannot read gives 500 `record: the draft is damaged` and no write.
  6. It copies the present scenario file and golden file of the target to the undo store (slot `scenario-<key>`, text `recorded the scenario`). A file that does not exist is stored as "not there".
  7. It writes the golden file, the scenario file and the lint file atomically, with the layout of the tool. A draft without a lint file leaves the lint file of the session as it is.
     A failed write puts back the files as they were and gives 500; `unsaved` stays true. Then the server writes `record/saved.json` with the `id` of the `save` command.
  8. 200. `steps`, `snapshots`, `lint` and `message` come from the answer of the recorder. `lint` is absent when the recorder wrote no lint file.
  Each save replaces the undo slot of the scenario. So the undo takes back the last save only. The undo is refused while the recording is in progress: take a save back after the end (see ["Undo"](#undo)).
  Tested in the unit tests (`UiRecordSaveTest`, `UiApiTest`) with a thread as the agent. Not tested with a real agent, and not on Windows.
- Start. Give one of the two members. The server holds its lock for changes during the checks and the start. The checks, in this order:
  1. 409 with the `error` of the session summary: the session or its suite is not valid. A suite without a scenario is valid here, so a new session can record its first scenario.
  2. 400 with `field` `newScenario`: `record: the scenario <key> exists` (the test ignores the case), or `record: the name "<name>" is not valid: use 1 to 64 letters, digits, - and _`,
     or `record: the name "<name>" is reserved: a run folder uses it` (F-49).
     400 with `field` `newScenario` or `scenario`: `record: the name "<name>" starts with --; the command line reads it as an option` (F-58).
     404: `record: no scenario <key>` for a `scenario` that is not a key of the suite.
  3. 409: `record: a recording is in progress`, `record: a run is in progress`, `record: the server knows no agent jar; start ui with --agent`,
     and for `newScenario` `record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.`
- Then the server makes `record/` when it does not exist and deletes each entry of it except `record.lock`. It starts one child process with a command list, not through a shell:
  `<java.home>/bin/java -cp <java.class.path> smoker.cli.Main record --session <folder> --agent <agent jar> --scenario <key>`, and `--new` for `newScenario`.
  stdout and stderr of the child go to `record/cli-output.log`. The child gets no input.
- State. The server reads only the files of `record/` and the life of its child. So it shows a recording that another process started (a `record --session` in a terminal, or a recording that a server before it started) in the same way (R-66).
  The state has `key`, `name`, `newScenario`, `inProgress`, `phase` (`starting`, `ready`, `stopping` or `ended`), `responds`, `stopRequested`, `recording`, `picking`, `unsaved`, `steps`, and when they have a value `id`, `startedAt`, `savedAt`, `status`, `hover`, `picked`, `result`, `log` and `skippedLines` (the count of event lines over 8 MB that the server skipped).
  An absent `status`, `hover`, `picked`, `result` or `log` means null. While the child lives and `record.json` does not exist yet, the state has the key of the request, no `id`, and `phase` `starting`.
- Stream. The rules are those of the stream of a run (see ["Live state of a run"](#live-state-of-a-run)): `state` at the start and at each change, `end` after the last `state`, the keep line, the limit of 16 open streams for runs and recordings together.
  The server reads the files of a recording each 100 ms and only the new bytes of `events.jsonl`; a run stays at 500 ms. A read error of one moment (for example a file that Windows locks) keeps the last state.
  A child that ends before it wrote `record.json` gives a last state with `phase` `ended` and the `log` lines.
- Stop. When a recording of the session is in progress (the child of this server lives, or a process holds the lock of `record/record.lock`), the server makes `record/stop-request`. It makes no other change.
  A change of the recorder that is not saved is lost.
- One application at a time. The server starts no recording and no run while one of these is true: a run is in progress, the record child of this server lives, or a recording of a listed session holds its lock.
  A start of a run then gives 409 `run: a recording is in progress`. A run or a recording that starts from the command line at the same time is not prevented.
- `GET /api/v1/sessions/{id}` has `record`: `{"canRecord": true}`, or `canRecord` false with `reason` (`active`, `activeRun`, `machine`, `invalid` or `noAgent`, the first that applies),
  and `activeRecord` (`sessionId`, `sessionName`, `key`) for `active`. The key of a recording of another process comes from its `record.json`; it is absent while that file does not exist.
- Writes during a recording. While a recording of the session is in progress, an approve, a save of the editor (also a dry run), a write of the baseline and an undo give 409 `<area>: a recording of this session is in progress`
  (`approve`, `scenario`, `names`, `undo`). The states of the pages say the same: the approve state is `refused` with this `reason`, the editor has `canSave` false with this `reason`,
  `GET .../names` has `canWrite` false and `reason`, and `undo` has `can` false and this `reason`.
- When `ui` ends, the server does not stop the child. The recording goes on (not tested).
- Tested (macOS, `UiRecordTest`, `UiApiTest`, `UiRunsTest`, `UiStreamsTest`, `SessionWriteTest`, `SessionApproveTest`, `SessionScenarioEditTest`, `SessionBaselineTest`, fake processes, default locale and `tr_TR`):
  the command line of the child and its output file, the clear of `record/`, each refusal and its text, the state while the child lives and after its end, the stream with its period of 100 ms and a kept state after a read error,
  the stop file, the `record` part with each `reason`, `run.reason` `activeRecord`, a recording of another process (a lock that the test holds), and the 409 of each write.
  Not tested: a real child process `record --session` started by the server, Windows, a run and a recording that two `ui` servers start at the same moment.

### Approve from the UI

The server writes the golden file of a scenario from the state of a run (WP-12, R-59).

| Method and path | Answer |
|---|---|
| `POST /api/v1/sessions/{id}/runs/{runId}/scenarios/{key}/approve` with the body `{}` or `{"steps":["s003"]}` | 200 `{"approved": [...], "changed": [{"step": "s003", "components": 2}], "warnings": [...]}`; 409 `{"error": "..."}`; 404 for an unknown session, run or scenario; 400 for a wrong `steps` |

- The path needs the token, the own `Origin` and `Content-Type: application/json`, as each other `POST`. `GET` on the path gives 405.
- The body `{}` approves each step that needs an approve. A step needs one when the run has a snapshot for it, the step has no `WAIT_FOR` timeout, and the golden file has no golden for it or a golden that differs from the snapshot.
  So `{}` writes fewer steps than `approve` without `--steps` in the terminal. A step in `steps` that needs none gives 409 `approve: step <id> needs no approve`.
  A step in `steps` that the run result does not have gives 404 `approve: no step <id>`. Both write nothing.
- The server gives 409 and writes nothing in this order: `approve: a run of this session is in progress`; `approve: this run has no result for the scenario`;
  `approve: a newer run of this scenario exists (<run id>)`; `approve: the scenario changed after this run. Run the session again.` (the scenario file is newer than the start of the run);
  the `compare` text of the terminal; the text of a damaged scenario or golden file. A run that a stop request ended does not count.
- A run of a shared JVM does not give 409. The answer has the warning `the run used a shared JVM; the golden holds the state after other scenarios`.
- The write is atomic and holds the lock of the server for changes. A start from the UI waits for it. Before the write, the server copies the golden file to the undo store of the home folder (`<home>/undo/<session id>/scenario-<key>/`). The text of the change is `approved <id>` or `approved <n> steps`.
- `GET .../runs/{runId}` gives for each scenario `steps` (the number of steps), `stepList` (the steps of its `run-result.json`, with the same fields as the steps of `GET .../scenarios/{key}`, `action` included), `approve` (the same state as the scenario request) and `notRun` (true when the run was stopped before the scenario ran; the member is absent in all other cases) (WP-16, R-68). A step without an entry in the present scenario file has no `action`.
  `GET .../scenarios/{key}` has `notRun` too, and each of its steps has `action`. One request reads each `run-result.json`, `job-result.json` and scenario file one time. (Tested on macOS: `SessionDataRunsTest`, `UiApiTest`.)
- `GET .../runs/{runId}/scenarios/{key}` has `approve` (`state` `open`, `done`, `none` or `refused`, with `steps`, `sharedJvm` or `reason`), and each step has `needsApprove`.
  `GET .../steps/{stepId}` has `approve`, `waitTimeout` and `newState`: the lines that the new golden of a step without a golden will get (`first golden: <n> components in <m> windows`, or the differences to the snapshot of the step before).
  `done` means that no step needs an approve now, and one or more steps of the run had a difference, `NO_GOLDEN`, or a log hit with a golden file that is newer than the start of the run. An approve in the terminal gives the same state.
- The run folder does not change. The statuses and the report of the run stay as they were.
- Tested (macOS, `SessionApproveTest`, `SessionDataRunsTest`, `UiApiTest`, default locale and `tr_TR`): the five refusals, the states, `newState`, the undo of an approve, a failed write.
  Tested (macOS, `SelfTestIT`, `uiApprovesEditsAndWritesTheBaseline`, demo `greet.json`, runs started with `POST .../runs`): `state` `open` with 5 steps, an approve with `{}` gives 5 steps and the golden file, then `done`, and the next run gives PASS;
  the approve of an older run gives 409 `a newer run of this scenario exists`; the approve of a run before a save gives 409 `the scenario changed after this run`; an approve with `{"steps":["s006"]}` writes that step only. Not tested: Windows.

### Baseline and undo from the UI

The server writes the lint baseline of a session and takes back its last change (WP-12, R-61, R-62). Each path needs the token, the own `Origin` and `Content-Type: application/json`. `GET` on them gives 405. The body is `{}`.

| Method and path | Answer |
|---|---|
| `POST /api/v1/sessions/{id}/names/baseline` | 200 the data of `GET .../names`; 409 `names: no lint data. Record a scenario or run the session.`; 409 `names: a run of this session is in progress`; 500 for a lint file that cannot be read |
| `POST /api/v1/sessions/{id}/names/baseline/undo` | 200 the data of `GET .../names`; 404 `undo: no change to take back`; 409 `undo: <file name> changed after this change`; 409 `undo: a run of this session is in progress` |
| `POST /api/v1/sessions/{id}/scenarios/{key}/undo` | 200 the data of `GET .../scenarios/{key}`; the same 404 and 409 |

- The baseline file is the same as the file of `lint --session <folder> --write-baseline <file>` (same bytes). A read error writes nothing.
- `GET .../names` has `canWrite` (false when the session has no lint file and no run result, or while a recording of the session is in progress; then `reason` has the text) and `undo`. `GET .../scenarios/{key}` has `undo`, and each step has `golden` (the golden file has a snapshot for the step) and `beforeWait` (the next step is a `WAIT_FOR` step).
- `undo` is absent for an empty slot. Else it is `{"what": "approve" | "edit" | "baseline" | "record", "text": "...", "at": <ms>, "can": true}`, or `can` false with a `reason`.
  `record` is the save of a recording (`recorded the scenario`, see ["Record from the UI"](#record-from-the-ui)).
- The undo of the save of a new scenario deletes its scenario file and its golden file. The scenario is then not in the suite, so the answer of `POST .../scenarios/{key}/undo` is 404 `no scenario <key>` after the undo is done.
- An undo puts back the bytes before the change and deletes a file that did not exist. It refuses when a file changed after the change. A slot holds the last change only: there is no redo.
- A slot belongs to the files of its address: the scenario file of the key and its golden file, or the baseline file of `session.json`. A slot that names another file is empty: no `undo`, and an undo gives 404.
  So a slot of an old session folder does not apply to a new folder with the same session id. `DELETE /api/v1/sessions/{id}` deletes `<home>/undo/<id>/`. A new list entry deletes an old store of its id.
- Tested (macOS, `SessionBaselineTest`, `SessionDataTest`, `UiApiTest`): the same bytes as the command line, the undo of a first and a second write, the refusals, a read error.
  Tested (macOS, `SelfTestIT`, demo application): the baseline of the server has the same bytes as the file of `lint --session --write-baseline`, and its undo deletes the file; the undo of an approve puts back the bytes of the golden file. Not tested: Windows.

### Change of the session settings

- `PUT /api/v1/sessions/{id}` gives 409 `session: a run of this session is in progress` or
  `session: a recording of this session is in progress` while a run or a recording of the session is in progress (F-50).
  The check reads only the session folder: a damaged `session.json` still gives the 400 of the change.
  Tested: `UiApiTest`.

### Questions and refusal texts

- After `Cancel` or Escape in a question, the focus goes back to the button that opened it (F-55). For a question without
  such a button (`Drop the changes of this page?`), it goes back to the element that had the focus before, when that element
  is still on the page. Safari and Firefox on macOS do not give the focus to a clicked button or link, so there this
  fallback works only after keyboard use (from the browser rules, not tested). Limit: after the 409 `needs no approve` of `Approve`, the page loads again and the focus is not moved.
- In the scenario editor the focus goes to the first field with a problem only after a save that failed; an edit does not move it (F-54).
- A refusal shows without the prefix of the server (for example `session: `) in the baseline question, `Remove from the
  list` and the runs list of the workplace (F-56). The new session page and the settings page still show it.
- Tested: Vitest (`Ask`, `UndoLine`, `ScenarioEditPanels`, `Names`, `Home`, `Workplace`). Not tested: a browser, a screen reader.

### API contract

- `smoker-ui/src/main/frontend/src/contract/` holds real answers of 8 GET routes (the session list, a session, the runs,
  a run, a scenario of a run, the scenario list, a scenario, the editor data), made from the fixture of `UiApiTest`.
- `UiApiTest.theAnswersHaveTheShapeOfTheContractSamples` fails when an answer gets another shape (keys and value types).
  `contract.test.tsx` renders the pages from the samples. A renamed key of a sample failed 2 frontend tests and the Java
  test (tested by hand, 2026-12-17).
- Limits: the samples hold only the keys of the fixture. The server leaves out a null value, so an optional key (for example
  `run.waiting`, `summary.error`) and the elements of an empty array (`warnings`, `golden`) are not compared.
  Nothing compares the samples with `types.ts`: a server change with new samples and an old `types.ts` can pass both sides.
- After an intended change of an answer, update `types.ts` and write the samples again:
  `mvn -B -pl smoker-cli -am test -Dtest=UiApiTest#theAnswersHaveTheShapeOfTheContractSamples -Dsurefire.failIfNoSpecifiedTests=false -Dcontract.write=true`.
  `-am` builds `smoker-core` and `smoker-ui` first; `npm run build` of `smoker-ui` then runs `contract.test.tsx` on the old samples.

### Editor requests

The server gives the data of the scenario editor and saves a scenario file (WP-12, R-60). Each path needs the token. `PUT` needs the own `Origin` and `Content-Type: application/json`.

| Method and path | Answer |
|---|---|
| `GET /api/v1/sessions/{id}/scenarios/{key}/edit` | 200 `{"version": "<SHA-256 hex>", "scenario": {...}, "golden": ["s001", ...], "canSave": true}`, or `canSave` false with `reason`; 409 with the text of a scenario file that `run` refuses; 404 for an unknown key |
| `GET /api/v1/sessions/{id}/scenarios/{key}/components?before=<step id>` | 200 `{"source": "golden" \| "run" \| "none", "step": "s004", "position": "before" \| "after", "windows": [...], "components": [...], "unnamed": 3}`; 404 for an unknown step |
| `PUT /api/v1/sessions/{id}/scenarios/{key}` with the body `{"version": "...", "dryRun": false, "scenario": {...}}` | 200 `{"saved": true, "goldenRemoved": [...], "ids": [{"index": 3, "id": "s004"}], "edit": {...}}`; 400 `{"error": "...", "fields": [{"step": "s004", "field": "value", "message": "..."}]}`; 409 `scenario: the file changed on the disk. Load the page again.`; 409 `scenario: a run of this session is in progress`; 409 with the text of a damaged golden file |

- `version` is the SHA-256 of the bytes of the file. A file with CRLF line ends or a byte order mark is correct. `scenario` is the JSON of the file with each field, also a field that the tool does not know.
- `canSave` is false while a run or a recording of the session is in progress, or when the golden file is damaged. `reason` then has the text, and a save gets 409 with the same text.
  The time limits of the root are checked on each save. A file with a limit of 0, or a limit as text, cannot be saved until the limit changes.
- `components`: the source is the golden of the nearest step before `before`. Without one, it is the snapshot of that step in the newest run with a result for the scenario (a stopped run does not count).
  Without one, it is the same two sources for the step itself and the steps after it, with `position` `after`. `before` without a value means: after the last step.
  A component has `name`, `type`, `window`, `text`, and when the snapshot has them `items`, `cells`, `rowCount`, `itemCount` and `values` (the `WAIT_FOR` attributes of the node as texts).
  Only a component with a name shows. An automatic name that more than one component of a window has does not show. A real name of more than one component shows one time with `notUnique` true.
  `unnamed` counts the component nodes that do not show. A window entry is the key of the window title, the form of `windowTitle`. A password field has the text of the snapshot (`***`).
- `ignore.fields` (F-35, R-78): the save checks each entry before it writes. A problem has the field `ignore.fields`, `ignore.fields[i]`, `ignore.fields[i].path`, `ignore.fields[i].attributes` or `ignore.fields[i].attributes[j]` and one of these texts:
  `the entry must be a list`, `the entry must be an object with path and attributes`, `the entry must be a text`, `the entry is not a valid regular expression`, `the entry must be a list of attribute names`, `the attribute <name> is not known`.
  `ignore.attributes` is not checked, so an old file can still be saved.
- The body `scenario` can have only `description`, `skip`, `skipReason` (F-38), `startupTimeoutMs`, `quietMs`, `stepTimeoutMs`, `ignore` and `steps`. Another field gives 400 `scenario: the field <name> cannot change here`.
  An absent `description` removes the field; an absent `skip` or `skipReason` stays as it is in the file. `"skip": true` on the reset scenario of the suite gives 409 `scenario: the reset scenario cannot be skipped`. Each other field of the file stays.
  `ignore`: the server puts the lists of the body into the `ignore` object of the file. A field of `ignore` that the body does not have stays.
- A step without `id` gets the next free id `s<number>` (one more than the highest number of the ids of the form `s` and three or more digits). `ids` gives the position and the id of each new step.
- The server checks the new tree (`ScenarioCheck`). It checks the table of actions only for a step that is new or whose action changed. A problem gives 400 with `fields`.
  `locator.index` must be a whole number of 0 or more (field `locator.index`). Then the tree must pass the rules of the file reader of `run` (`ScenarioFiles.scenarioOf`, the same code as `readScenario`).
  A tree that the reader refuses gives 400 and writes nothing. The field is the field of the root that the reader names (for example `ignore` for `"ignore": []`), else `scenario`.
  A problem of a step that the request sent without `id` has `index` (its place in `steps`) and no `step`, so the page can show it at its row.
- `dryRun` true writes nothing and gives `goldenRemoved`: the steps that lose their golden by the golden rule (section ["Scenario file"](scenarios.md#scenario-file)). A save without a change of the tree writes nothing and gives `saved` false.
- A save holds the lock of the server for changes. It copies the scenario file and the golden file to the undo store (text `saved the scenario`). It writes the golden file first, then the scenario file, each one atomic. A failed write puts back the two files.
  The scenario file gets the layout of the tool (LF line ends, no byte order mark). An undo puts back the bytes before the save. When no golden stays, the save deletes the golden file.
  When the server cannot read the file again after the write (for example, another program deleted it), the answer is still 200 with `saved` true, without `edit`.
- Tested (macOS, `SessionScenarioEditTest`, `UiApiTest`, `UiServerTest`, default locale and `tr_TR`): the golden rule for each row of the table, the ids, the refusals, a CRLF file with a byte order mark, a damaged golden file, a key with a blank and `ü`, a failed write of the scenario file, the components.
  Tested (macOS, `SelfTestIT`, demo `greet.json`): a dry run with a changed value of `s001` gives `goldenRemoved` `["s001"]` and changes no byte; the save removes the golden of `s001`, and the next run gives NO_GOLDEN for it;
  an old `version` gives 409; `matches` `(` gives 400 with the field `matches`; `components?before=s004` gives the golden of `s003` with `demo.greet`; a new `CLICK` on it gets the id `s006`, the next run gives NO_GOLDEN for it, and after the approve PASS. Not tested: Windows.

### Baseline in the UI

The page `Names` writes the baseline file (WP-12, R-61). It uses the request `POST .../names/baseline`.

1. Open the page `Names` of a session. Click `Write baseline`.
2. A question shows in its place. With a baseline file: `Write the baseline? 4 new results join it. 2 entries that were not found leave it.` Without one: `Write the baseline? It gets 14 results.` The focus is on `Cancel`.
3. Click `Write`. The page loads again and shows the new counts.

- Below the button: `Writes the baseline file. You can take it back.` (WP-16, spec 5.5; the accessible description of the button). Tested with Vitest.
- With no lint file and no run result, the button is not available. The page says `No lint data yet. Record a scenario or run the session.`
- A refusal (for example, a run of the session is in progress) shows the text of the server below the question. The question stays.
- Tested: Vitest (`Names`, `UndoLine`, `Ask`). Not tested: a browser, Windows, a screen reader.

### Undo

A change of the UI can be taken back (WP-12, R-62). The page `Names` and the scenario workbench (the first row of panel 2) show one line when the slot has a change: `Last change in the UI: approved s003 · today 07:12` and the button `Undo`.

1. Click `Undo`. The question is `Take back "approved s003"?` with `Take back` and `Cancel`.
2. Click `Take back`. The tool puts back the files as they were before the change. The page loads again.

- The copies are in the folder `undo/` of the home of `ui` (default `~/.smoker/undo/`). A slot holds the last change only. There is no redo.
- The skip request (F-38) uses the slot of the scenario. Delete, rename and duplicate of a scenario have their own slot for each session and their own line (see ["Scenario management from the UI"](#scenario-management-from-the-ui-f-38-r-88-r-91-r-92)).
- When a file changed after the change, the line shows the reason and no button. The same text shows if the request gets the 409.
- A step without a golden shows the quiet mark `no golden` in panel 2 of the scenario workbench. A step directly before a `WAIT_FOR` step has no mark.
- The save of a recording can be taken back after the end of the recording (WP-13, R-65). While the recording is in progress, the undo is refused.
  The undo puts back the scenario file and the golden file. For a new scenario it deletes the two files. The lint file is not in the undo: it stays as the save wrote it.
  Tested in the unit tests (`UiRecordSaveTest`, `UiApiTest`). Not tested: the page, Windows.
- Tested: Vitest (`UndoLine`, `Names`, `ScenarioPanels`). Not tested: a browser, Windows, a screen reader.

### Ignore one attribute from the UI

The step page of a run adds a field rule of the scenario with one click (F-35, R-79; the rule: see ["Scenario file"](scenarios.md#scenario-file)).

| Method and path | Answer |
|---|---|
| `POST /api/v1/sessions/{id}/runs/{runId}/scenarios/{key}/ignore` with the body `{"path": "<node path>", "attribute": "<attr>"}` | 200 `{"added": true, "path": "<regex>", "attribute": "<attr>"}`; 400; 404; 409 |

- The path needs the token, the own `Origin` and `Content-Type: application/json`, as each other `POST`. Each refusal text starts with `ignore: `, except the 404 of an unknown session or run id.
- `attribute` is one of the 11 names of the rule, or `items[...]` or `cells[...]` (the form `(items|cells)(\[\d+\])+`, mapped to `items` and `cells`). Another `attribute` gives 400 with `field` `attribute`. A `path` that is not a text, is empty, or has a line break gives 400 with `field` `path`. A body that is not a JSON object gives 400.
- The server writes the regex `^` + the path with each regex metacharacter escaped by a backslash + `$` (not the `\Q...\E` form). It adds the attribute to the entry of `fields` that has exactly this `path` text, else a new entry.
  A rule that is already there gives 200 with `added` false and writes nothing. A file without `ignore` gets the object.
- 404: an unknown session, an unknown run id (`no run <id>`), or a key that the session has no scenario file for (`ignore: no scenario <key>`).
  409: a run or a recording of the session is in progress; `ignore: this run has no result for the scenario`; `ignore: a newer run of this scenario exists (<run id>)`.
  The server checks these in the order: the body (400), a run in progress, a recording in progress, the key, the run and its result, a newer run (409). A rule that would make the scenario file wrong gives 400 with the problems of the check (`fields`, each problem with `field`), as the editor save does; the text starts with `ignore: `.
- Unlike `approve`, the request does not refuse a scenario that changed after the run (design, section 14). Its own write makes the file newer than the run, so a second click would get 409. A rule names only a component path, so a rule from an old difference does no harm.
  Known limit: after an ignore click, `approve` of the same run gives 409 `approve: the scenario changed after this run. Run the session again.` After `Take back` of the ignore, `approve` of the same run still gives this 409, because the undo writes the scenario file again (from the code, not tested).
- The write follows the rules of the editor: an undo copy first, an atomic write, the order and the other fields of the file kept. The text of the change is `ignored <attribute> of <part of the path after the last />`. The undo copy holds the scenario file only, so a later change of the golden file (for example `approve` from the command line) does not block the undo. `Take back` of the undo line puts the old bytes back.
- Page: each `CHANGED` difference of the step page that the page can split has the button `Ignore this attribute` (also for the count lines `.items:` and `.cells[n]:`), beside `Approve this step`. It shows only when the step data of the run has `canIgnore` true (`GET .../runs/{runId}/scenarios/{key}/steps/{stepId}`): no run and no recording is in progress, and no newer run of the scenario exists. The file time is not a rule, so the button stays after the own write and after `Take back`, also while the approve state is `refused`.
  The click asks `Ignore <attribute> of <component> in all steps of this scenario?` with the second text `Writes the ignore rule to the scenario file. You can take it back.`, `Ignore` and `Cancel`. After a success, the row says `Ignored. The next run does not compare it. You can take it back.`; the status of the run does not change. After `Take back` the row is the same as before the click.
  A refusal shows its text without the prefix at the row.
- Tested: Java unit tests (`SessionIgnoreTest`, `UiApiTest`), Vitest, and `SelfTestIT` for the rule (not for the request) on macOS. Tested on Windows with `p2.product` in Chrome, with real clicks (`docs/f-35-windows-report.md`).

### Scenario management from the UI (F-38, R-88, R-91, R-92)

The scenario page sets and takes away the skip of a scenario, runs one scenario, and deletes, renames and duplicates a scenario. Design: `docs/superpowers/specs/2026-12-10-f-38-scenario-management-design.md`.

| Method and path | Body | Answer |
|---|---|---|
| `PUT /api/v1/sessions/{id}/scenarios/{key}/skip` | `{"skip": true, "reason": "<text>"}` (`reason` optional) | 200, the scenario data of `GET .../scenarios/{key}` |
| `DELETE /api/v1/sessions/{id}/scenarios/{key}` | none | 200 `{"deleted": "<key>", "files": [...], "suiteChanged": true}` |
| `POST /api/v1/sessions/{id}/scenarios/{key}/rename` | `{"name": "<new name>"}` | 200 `{"key": "<new key>", "files": [...], "suiteChanged": false}` |
| `POST /api/v1/sessions/{id}/scenarios/{key}/duplicate` | `{"name": "<new name>"}` | 201 `{"key": "<new key>", "files": [...], "suiteChanged": false}` |
| `POST /api/v1/sessions/{id}/scenario-files/undo` | `{}` | 200 `{"key": "<key that exists again>"}`; after the undo of a duplicate `{}` |

- Each request needs the token. Each `POST`, `PUT` and `DELETE` needs the own `Origin` and `Content-Type: application/json`. The browser names a scenario by its key of the list of the server, never by a path.
- The skip request changes only `skip` and `skipReason` at the root of the scenario file. All other fields stay. `"skip": true` sets `skip`. `"skip": false` removes `skip` and keeps `skipReason`. A `reason` sets `skipReason`; an empty `reason` removes it; no `reason` keeps it.
  It copies the old bytes to the undo slot of the scenario (see ["Undo"](#undo); the text is `skipped the scenario` or `took the skip away`). It needs no `version`. An editor that is open on the same scenario gets 409 `the file changed on the disk` at its next save.
  Refusals: 400 with `field` `skip` (`skip: skip must be true or false`) or `reason` (`skip: reason must be a text`); 404 `skip: no scenario <key>`; 409 `skip: the reset scenario cannot be skipped`; 409 while a run or a recording of the session is in progress. The editor save refuses a skip of the reset scenario too.
- The files of a scenario are the scenario file, `<key>.golden.json`, `<key>.lint.json` and `<key>.record.log`, each when it exists, in the folder of the scenario file. `files` names the files that the request deleted or made.
  Delete removes them. Rename moves them to the new name in the same folder. Duplicate copies them, and the golden file too, so the copy passes at once.
  Rename sets the field `name` in the scenario file to the new name when it was equal to the old key; another text stays. Duplicate always sets `name` to the new name.
- The suite file: when the suite names the scenario file (a file entry such as `"scenarios/orders.json"`), delete removes that entry, rename replaces it with the new file name in the same written form, and duplicate adds an entry directly after it. Then `suiteChanged` is true.
  A scenario of a folder entry (the default `"scenarios"`) does not change the suite. The server changes only the array `scenarios` and writes the suite with the writer of the tool (two spaces), so the first write can change the layout of the suite file.
- Refusals of delete, rename and duplicate (each text starts with `delete: `, `rename: ` or `duplicate: `):
  - 404 `<area>: no scenario <key>`.
  - 400 with `field` `name`: `<area>: name must be a text`, `<area>: the name "<name>" is not valid: use 1 to 64 letters, digits, - and _`,
    `<area>: the name "<name>" starts with --; the command line reads it as an option` (F-61),
    or `<area>: the name "<name>" is reserved: a run folder uses it` (F-49).
  - 409 with `field` `name`: `<area>: the scenario <key> exists` (also when only the case differs), or `<area>: the file <file> exists` (a golden, lint or record log file of the new name is in the folder).
  - 409 `<area>: the reset scenario cannot be deleted or renamed` (a duplicate of the reset scenario is allowed); 409 `delete: the suite needs one scenario`.
  - 409 `<area>: the scenario is outside the session folder and cannot be taken back`: delete and rename need a scenario file in the session folder or in the folder of the suite, because the undo store keeps only files of these folders. Move such a file by hand.
  - 409 while a run or a recording of the session is in progress (`<area>: a run of this session is in progress`).
  - 500 when a write fails in the middle. The server puts back each file that it changed. When it cannot put back a file, the text names the files and the folder that keeps their old bytes: `<home>/undo/<session>/scenarios.kept-<ms>/` with `kept.json`.
- Undo: one slot for each session (`<home>/undo/<session>/scenarios/`). It holds the bytes of each file that the last delete, rename or duplicate changed, the suite file when it changed, and a mark for each file that was absent. A new operation replaces the slot.
  The undo puts back each file and deletes each file that was absent before. It refuses with 409 `undo: <file> changed after this change` when a file changed after the operation, also when a file of the new key was made after it. An empty slot gives 404 `undo: no change to take back`.
  A delete or a rename also deletes the undo slot of the old key (the scenario undo of "Undo"). The undo of a delete does not restore that old slot.
  `GET /api/v1/sessions/{id}` has `scenarioFilesUndo` (`what`: `delete`, `rename` or `duplicate`, `key`, `at`) while the slot holds a change.
- A delete keeps the run folders of the scenario. Its runs stay in `Runs` until `keepRuns` removes them.
- Pages (scenario workbench, panel 2, view mode):
  - The head has `Run this scenario` (a secondary button; the session `Run all` in the top bar stays the primary), `Skip this scenario` or `Do not skip`, and the menu `More` with `Rename…`, `Duplicate…` and `Delete…`.
    `Run this scenario` has the same refusals and reasons as `Run all`; a click opens the page of the new run. The write buttons are not available with the reason `A run is in progress.` or `A recording is in progress.`
  - `Skip this scenario` asks `Skip "<name>"?` with the field `Reason` (`Optional. The reports show it.`), `Skip` and `Cancel`. Enter in `Reason` sends, as `Skip` does. `Do not skip` sends the request at once.
    A skipped scenario shows the row `Skipped · <reason>` (or `Skipped`). A skipped step has the mark of the status `Skipped`; no step of a skipped scenario shows `no golden`.
  - `Rename…` and `Duplicate…` ask for the name (field `Name`, hint `1 to 64 letters, digits, - and _`; the default of a duplicate is `<key>-copy`). A refused name shows at the field. After the request the page shows the new key, and the question closes.
    A refusal shows without its prefix (`skip: `, `rename: `, `duplicate: `, `delete: `), as the other texts of the server (`text.test.ts`, `ScenarioPanels.test.tsx`).
  - `Delete…` asks `Delete "<name>"? Its golden and lint files go too. You can take it back.` with `Delete` (danger style) and `Cancel`. After the delete the page shows the Scenarios list.
  - The undo line: `Deleted "<key>".` with `Take back` in panel 1 after a delete; `Renamed to "<key>".` or `Duplicated as "<key>".` with `Take back` on the page of the new key. `Take back` shows the key that exists again (after a duplicate, the list).
    When the scenario undo (see ["Undo"](#undo)) of the same key is newer, the page shows only its line; the page compares the times `at` and shows the newer line.
  - After each of these writes (skip, `Do not skip`, rename, duplicate, delete, `Take back`) the page loads the session and the list again, also when the page moves to another scenario during that load (`reload.test.ts`, `ScenarioPanels.test.tsx`).
- Skip marks on the other pages: the status `Skipped` has a ring mark in a neutral tint, not a failure colour, and a skip is not a row of `Needs action` (from the code). A skipped step in a run, and a scenario row with a skipped status, are quiet rows.
  In panel 1 of the scenario workbench, a scenario with `skip: true` in its file has the mark `Skipped` (quiet), whatever its last status. The counts keep the status rule.
  The verdict of a run adds the number of skipped scenarios plus the skipped steps of the other scenarios at the end: `Passed, 1 skipped`, `1 failed, 2 skipped`, `1 no golden, 1 skipped`; `No result` and `Stopped` have no count. A skipped scenario counts once, also when it has skipped steps. For a finished run, `report.html` has the same head with the same rule (`runView.test.ts`, `HtmlReportWriterTest`). A stopped run shows `Stopped` on the page, with no count. A scenario row of a run shows the skip reason (or `skipped`), or `<n> steps · <n> skipped`.
  A skipped step in the step list of a scenario shows its reason (or `skipped`) and no `no golden`; a skipped scenario has no ` · no golden` in panel 1 and does not count in `<n> scenarios have no golden`. The history of a step shows `Skipped` for a run where the step was skipped.
  The run list and the `Runs` table show `only <key>, <key>` in the second text of a run with `only`, after the origin and the build. `Run details` has the row `Only` with the keys.
- Editor (see ["Scenario editor"](#scenario-editor)): the tab `Scenario settings` has the check box `Skip this scenario` and the field `Reason`; the step form has the check box `Skip this step` and the field `Reason`. A reason stays in the file when the skip is off. In the step list a skipped step has the neutral ring mark of the status `Skipped`.
- Live page of a run: a step with `skip: true`, and each step of a scenario with `skip: true`, shows `Skipped`, not `Waiting`.
- Known limits:
  - After a rename, the history of the scenario starts again. Old runs stay under the old name until `keepRuns` removes them.
  - The undo keeps only the last delete, rename or duplicate of a session.
  - The first write of the suite file by the server can change its layout.
  - A `scenarios.kept-<ms>` folder of a failed put-back stays in the undo store. Only `DELETE` of the session (or a new list entry with the same id) removes it.
  - An old tool (before F-38) runs a skipped scenario and a skipped step.
- Tested: unit tests (`SessionScenarioSkipTest`, `SessionScenarioFilesTest`, `SessionScenarioEditTest`, `SessionDataTest`, `SessionDataRunsTest`, `UiApiTest`, `UiRunsTest`, `UiServerTest`), Vitest (`ScenarioPanels`, `ScenarioWorkbench`, `ScenarioEditPanels`, `StepForm`, `RunWorkbench`, `Runs`, `Workplace`, `Record`, `runView`), and `SelfTestIT#scenarioManagementSkipsRunsOneAndUndoes` (macOS, demo application, suite with file entries):
  a duplicate gives a new key, a file entry after the source and the golden; a run of the copy with `only` passes; a rename moves the files, sets `name` and changes the file entry; a delete removes the files and the entry; each undo puts back the bytes of each file and of `suite.json`; the skip request sets the skip, and the scenario undo puts back the bytes; a delete during a run gives 409.
  Not tested: the pages in a browser, Windows, a screen reader, a failed put-back on a real disk (`.kept-*`; a unit test with a test hook only).

### Approve in the UI

The pages of a run have the approve (WP-12, R-59). The pages use the request of the section ["Approve from the UI"](#approve-from-the-ui).

1. Open the page of a step of a run. A step that needs an approve has the button `Approve this step`.
2. Click the button. A question shows in its place: `Make this state the golden of <id>?` with `Approve` and `Cancel`. The focus is on `Cancel`. Escape cancels.
3. Click `Approve`. The page says `Approved. Run the session again to see the new status.` The run keeps its old status.
4. In the run workbench, the button `Approve <n> steps` below the steps of a scenario (panel 2) approves each step that needs it. The question lists the step ids. After it the panel says `Approved <n> steps.` This is the one place of the scenario approve. `Approve this step` is at the bottom of panel 3 (WP-16).

- Below each approve button: `Writes the golden file. You can take it back.` (WP-16, spec 5.5; the accessible description of the button).
- One primary button on the screen (WP-16, spec 5.5): with a selected step, `Approve this step` has the primary style and `Approve <n> steps` the default style; the `Approve` of its question has the default style too. With no selected step, `Approve <n> steps` has the primary style. Tested with Vitest (`ApproveControl`, `RunWorkbench`, `RunStepDetail`) and seen in Chromium on macOS (2026-12-05).

- A step without a golden has the tab `New golden · <n>` as its first tab, also when a log hit gave it the status `Failed`. It shows the lines of `newState` as the tab `Golden changes` does.
- A run of a shared JVM adds the line `This run used a shared JVM: the golden holds the state after other scenarios.` to the question.
- A refusal shows the text of the server instead of the button, without its prefix (`approve: a newer run of this scenario exists` shows as `a newer run of this scenario exists`; WP-16). An error of the request shows below the question, also without the prefix, and the question stays.
- When the step has the approve state `done`, the undo line of the scenario (`Last change in the UI: …` and `Undo`) shows below `Approved.` when the last change of the scenario is an approve (WP-16, D-12). Tested with Vitest only.
- The 409 `approve: step <id> needs no approve` closes the question and loads the page again. Nothing was written, so the page shows no `Approved` text of its own: the state of the server after the load decides what shows.
- A step that needs no approve but has a log hit (state `none` or `done`) shows `An approve does not repair this step: the log has a hit.`, not `Approved.` A step with a `WAIT_FOR` timeout shows `An approve does not repair this step: the wait condition did not become true.` A step that needs an approve and has a log hit shows the button and `The log hit stays after an approve.` These notes are tested with unit tests only.
- Two clicks on `Approve` while the request is open send one request (unit test).
- Tested: Vitest (`Ask`, `ApproveControl`, `RunStepDetail`, `RunWorkbench`; before WP-16 `RunStep`, `RunScenario`). By hand in Chromium on macOS with the demo (2026-12-02, `short.json`): `Approve this step`, the question, `Approved.`, `Approve 1 step`, `Approved 1 step.`, then a new run gave `Passed` for the scenario. Widths 1280 px and 480 px, light and dark: no horizontal scroll.
  Not tested: Windows, a browser other than Chromium, a screen reader, a step with a log hit or a `WAIT_FOR` timeout in a browser, keyboard use in a browser.

### Scenario editor

Panel 2 of the scenario workbench has the link `Edit` (WP-12, R-60). Edit mode changes a scenario file (WP-16, R-70, spec section 10.2). It uses the requests of the section ["Editor requests"](#editor-requests).
Panel 1 stays. Panel 2 becomes the editable list, and panel 3 has the form of the selected step.

1. Select a scenario in panel 1. Click `Edit` in the head of panel 2.
   The head of panel 2 shows `<name> · edit`, the step count, the mark `not saved` when the draft changed, `Cancel` and `Save` (the primary button).
2. Click a row to select it. Its form shows in panel 3 on the tab `Step`. The focus goes to the field `Action`.
   The selected row has the icon buttons `Move up`, `Move down` and `Delete`. When a move takes the row to an end, the focus goes to the other move button. A deleted row stays in the list with `Restore`, and `Restore` gets the focus. A row that changed has the mark `changed`, `new` or `moved`.
3. Click `Add step` below the rows. The new step goes after the selected row; with no row selected, after the last row. Its form `New step` shows in panel 3, and the head of panel 3 says the place, for example `New step after s002`. Only one form is open at a time. When the form closes, the focus goes back to the row or to `Add step`.
4. Choose the action. The form shows the fields of that action. A field that the action can have, but needs not have, is in the fold `More`.
   Below the action fields, after a seam, are `Step name` (hint `Shown in reports. It does not change the action.`) and `Group`. The recorder gives a step the text of its action as its name, so the name of a recorded step reads like the action; change `Value` to change the action (WP-16 Windows check N-4).
5. Click `Apply` in the form. Click `Save`. `Save` is not available until something changed.
   While the draft has changes, the first row of panel 2 says `Save writes the scenario file. You can take it back.` (WP-16, spec 5.5; the accessible description of `Save`).
   When the editor loaded with `canSave` false, panel 2 shows the reason, and `Save` stays available with the default style: a run can end while the editor is open. The dry run then gets the 409 of the server, panel 2 shows its text, and the changes stay.
6. When the save removes a golden, a question in panel 2 names the steps. Click `Save` to confirm. After the save, panel 2 of the scenario says `Saved. Run the session and approve the changed steps.`, and panel 1 loads the list again.

- The tab `Scenario settings` of panel 3 has the description, the three time limits, the three ignore lists and the field `Ignored attributes of a component` (F-35, R-78). A problem of a time limit opens this tab, and the field gets the focus.
  One rule on each line: the attribute names separated by commas, one or more spaces, then the path regex to the end of the line. The regex can contain spaces. Example: `text @SettingsDialog\.modelField$`.
  A line without a space gives `Line <n>: Write the attributes, a space, then the path regex.` at the click on `Save`, and a line whose names end with a comma (`text, enabled #x$`) gives `Line <n>: Write the attributes without a space after a comma.`; the page sends nothing. A rule of the file without `attributes` shows as a line without names. Each line is one entry of `fields`, in the order of the lines; two lines with the same regex stay two entries.
  The save sends the four ignore lists (`paths`, `attributes`, `valuePatterns`, `fields`) only when you changed one of them. An emptied field writes `"fields": []`. A file without `ignore` gets the object. A rule that you add on the step page of a run while the editor is open gives 409 `the file changed on the disk` at the next save.
- The questions of the editor show in panel 2 above the rows: the question about the goldens, and `Drop the changes of this page?` when you leave with a draft that is not saved (`Cancel`, a link of the top bar, another scenario in panel 1, or the close of the tab).
- A refusal text of the server shows without its prefix `scenario:`, for example `the file changed on the disk. Load the page again.` with `Load again`. A scenario that is not there shows `no scenario <key>` over panels 2 and 3.
- Only `Load again` loads the editor data of the same address again. Another load of the page (the start of a run with `Run all` in the top bar, the end of a run) keeps the draft.
- A row problem shows at its row while the tab `Scenario settings` is open, and in the form when the tab `Step` is open. The row of a step with a problem has the error mark (a square with a cross), and its accessible name ends with `Error`.

- Component field: a text field with a list below it. The list comes from `GET .../components?before=<step id>`, when the form opens. Typing filters the list by name, type and text. You can type a name that is not in the list.
  Keys: `ArrowDown` opens the list and moves down, `ArrowUp` moves up, `Enter` selects, `Escape` closes the list. A line below the list gives the counts, for example `3 of 41 · 12 components have no usable name and do not show`.
  A name with the mark `not unique: the replay takes the first one` has more than one component in its window.
- For a table, a list or a tree that you select, the form shows its rows from the snapshot. For a table it shows the row numbers and the column numbers. For a tree it says that the path starts with the root label.
- `WAIT_FOR`: the form shows the present value of the attribute from the snapshot and a button `Use this regex`. The regex matches this value exactly. The form shows the regex (`Regex`) only when it is not the same text as the value.
- `CLICK`: `count` and `button` are in the file only for a double click (`count` 2) and the right button (`button` 3). `KEY`: four check boxes (Ctrl, Shift, Alt, Meta) write the mask in `modifiers`. `CLOSE_WINDOW`: the field `Window` writes `locator.windowTitle`.
- A step with a locator without `name` shows `windowTitle`, `className`, `text` and `index` as text fields. A problem of `index` shows at the field `Index`.
- Ignore rules: one entry on each line. The save sends the four lists (the three lists and `fields`) only when you changed one of them. A changed list is written trimmed: one entry for each line that is not empty.
- A change of the page closes the question about the goldens. Click `Save` again to get a new question.
- A `SET_TEXT` step on a password field shows `Do not put a real password in a scenario file.` The value field is a normal text field. The file holds the text as you type it.
- A change of the action type keeps the name, the group and the locator. It drops the fields that the new type does not have. A field that no action type names stays in the step.
  A step with an action type that the form does not know has no form: panel 3 says `No form for this step. Move it or delete it in the list.`, and its row has the mark `no form for this step`. A move and a save keep each field of that step.
- Limits of the component list: it shows only the components of one snapshot (a golden or a run) that have a name. A component that no snapshot holds, or that has no name, is not in the list: type its name.
  A new step cannot use the locator fields without a name (`windowTitle`, `className`, `text`, `index`) from the list. The agent takes no snapshot at the application start, so the list for the first step shows the state after it (`position` `after`).
  The list shows what the snapshot holds, and the page does not say these limits (from the code of the agent): with `compare` `named`, only windows and components with a name are in a snapshot.
  A table, a list or a tree has only its first `maxRows` rows (default 20). A window that was not open at that step is not in the list: type the name.
  The editor cannot open the reset scenario of a suite when its file is not in a folder of `scenarios` (from the design; not tested). A scenario file of 1 MB or more cannot be saved: the body limit gives 413 (not tested).
- `SELECT` with `value` and `path`: from the code of the agent (not tested), the replay uses `path` for a `JTree` and `value` for each other component. The form and the check accept both fields.
- `SELECT` has the fields `Items` (`values`, F-37): two or more items of a list or rows of a table, one on each line; and `Paths` (`paths`): two or more nodes of a tree, one label on each line and an empty line between two paths. The check needs at least one entry, and each entry must be a text (a path: one or more labels). When a step has `values`, the replay uses it and not `value`; on a tree it uses `path` before `paths`. The check reads `path`, then `paths`, then `values`, then `value`.
- A damaged golden file gives the mark `no golden` on each step of the page `Scenario`. The editor page shows the text of the file reader.
- Group rule: a step with the field `group` starts a group. The next steps belong to it until the next step with `group`. A move keeps the field `group` on its step. So a move can change the group of a step.
- Golden rule: a step keeps its golden only when its action and the steps before it did not change, and the next step is not a `WAIT_FOR` step (section ["Scenario file"](scenarios.md#scenario-file)). The question before the save names the steps that lose their golden.
- A problem of the check selects its row, opens the form of the step in panel 3 and shows at its field. The first field with a problem gets the focus. This is also true for a new step, which the server knows only by its place (`index`).
- Below 760 px panel 3 comes first and has the link `Back to the steps`.
- Skip (F-38, R-88, R-89): the tab `Scenario settings` has the check box `Skip this scenario` and the field `Reason`; the step form has the check box `Skip this step` and the field `Reason`. For a step, the save writes `"skip": true` only when the check box is on, else it removes `skip`. For the scenario, the page sends `skip` as `true` or `false` when the file has it or you changed it, so a skip that you take away in the editor stays in the file as `"skip": false`. A reason that is not empty stays in the file also when the skip is off. A skip of the reset scenario gives 409 `the reset scenario cannot be skipped`. Tested with Vitest (`StepForm`, `ScenarioEditPanels`) and `SessionScenarioEditTest` (`saveKeepsStepSkip`, `saveRefusesSkipOnTheResetScenario`).
- Tested: Vitest (`actionFields`, `ComponentPicker`, `StepForm`, `ScenarioEditPanels`).
  Edit mode of WP-16 (panels 2 and 3, the tabs, the icon buttons) is not tested in a browser: the layout, the width rules, the colours, the dark theme, a screen reader.
  The check by hand below is of the editor page of WP-12.
  By hand in Chromium on macOS with the demo `greet.json` (2026-12-02), at 1280 px and 480 px, light and dark: the value of `s001` changed. A `CLICK` on `demo.greet` was added after `s003` with the keyboard (Tab, `ArrowDown`, `Enter`). The page `Scenario` said `Saved.` after the question about the golden of `s001`.
  A run from the UI failed, `Approve 6 steps` approved it, and a second run passed.
  Not tested: Windows, a browser other than Chromium, a screen reader, the help for a table and a tree in a browser, a password field in a browser.

### Recording page

The page `/sessions/{id}/record` shows a recording of the session and sends the commands to the recorder (WP-13, R-64, R-65). It uses the requests of the section ["Record from the UI"](#record-from-the-ui).
It has no loader: it opens one `EventSource` on `.../record/events` and shows each `state`. After `end` it loads the state one time.
After an `error` of the stream it loads the state one time. Only the newest load counts, and a load that started before the last `state` changes nothing.
A load without an answer shows `No connection to the server. The state on this page is old.`; the next `state` removes it.

- The layout (WP-16, R-71): one state line below the top bar, the panel `Steps` (flexible) and a side panel (420 px; 320 px below 1100 px). Each panel body scrolls alone. Below 760 px the panels stack and the window scrolls.
- The state line: the title of the page (`Recording` in the title size, then the scenario name in mono), after a seam the phase mark and text (`The application starts…`, `Records each action`, `Paused`, `Stopping…`, `Ended`; the phase does not repeat the word `Recording` of the title, since 2026-12-13), the toggle `Record` or `Pause`, `Saved` or `Not saved`, then at the right `Save` and, 16 px apart, `End recording`. The phase text is a polite live region.
  After a save of the page the state line says `Saved` beside `Save`, and the message line says `Saved. <n> steps, <m> goldens.` (WP-16 Windows check N-2).
  The scenario name is the way up to the scenario: a link to its page when the scenario existed at the start or after the first save. Before the first save of a new scenario it is text, and the top bar navigation gives the way back.
  The level-1 heading of the page is `Recording <name>`, visible (WP-16 Windows check N-1; tested with Vitest, the look is not seen in a browser). Before the state comes, the heading is `Recording`. The top bar still marks `Scenarios`.
  `Not saved` shows while `unsaved` is true, except after a save of the page while the steps are the same as in the first clean state after that save: the server says `unsaved` also while it cannot read `saved.json` for a moment. `Save` has the primary style only while `unsaved` is true and no question, field or form (`End recording`, `Rename`, `Group`, `Wait for…`) is open; it stays available without changes.
  The toggle `Record` or `Pause` is beside the phase text, because it changes that state. The recorder starts paused, so `Record` is the next step of the user: `Record` has the primary style while the recorder is paused, `unsaved` is false and no question, field or form is open. `Pause` never has it. `Record` and `Pause` are not available during `Wait for…`: the recorder refuses them there. Tested with Vitest and seen in Chromium on macOS (2026-12-11, 1280 and 480 px, light theme).
  While `unsaved` is true, the text `Writes the scenario file and the golden file. You can take it back.` shows before `Save` (WP-16, spec 5.5; the accessible description of `Save`). Tested with Vitest and seen in Chromium on macOS (2026-12-05).
- The panel `Steps`: the head has the toggles `Pick` and `Wait for…`, and for the selected step `Rename`, `Group`, `Move up`, `Move down` and `Delete`.
  Without a step the panel says `No step yet. Nothing is recorded until you click Record.` while the recorder is paused, and `No step yet. Use the application: each action becomes a step.` while it records.
  Alert rows above the steps: `The application does not answer. A command acts when it answers again.` when `responds` is false, the skipped event lines, and the sign of an old state.
- The message line is the last row of the panel `Steps`, a polite live region. It shows the newest message only, and a new message replaces the old one:
  the save answer `Saved. <n> steps, <m> goldens.` (`1 step`, `1 golden` in the singular), the error of a request, or the status text of the recorder when it is newer.
  It does not show the file names of the draft: the save text of the recorder (`saved <draft file> (…)`, with the lint count) does not show. `Saved.` goes at the first change after the save (a state with `unsaved` and other steps than the first clean state after the save), and an error goes when the next request starts. A status text that the recorder sent in the mode `Pick` or `Wait for…` goes when the mode ends. The status texts `recording` and `paused` and the select-mode text of `Wait for…` do not show: the state line and the side panel say them.
  The row keeps its height when it is empty.
- The side panel shows one of three contents, with its name in the head: `Preview · <id>` (the changes of the selected step as the difference rows of the run workbench, `Before` and `After`, both lines without the fail colour; a line of another form shows as it is; without a selected step `The changes of a step show here.`; the page asks for them when the selection changes and when the entry of the selected step changes),
  `Pick` (the text of the component under the mouse, or `Move the mouse over a component of the application.`) or `Wait for…`.
- `Wait for…`: in the select mode the side panel says `Click a named component of the application. ESC in the application cancels.` After the click, the form of the `WAIT_FOR` step shows in the side panel: `Wait for <component>`, `Attribute` (the attributes of `picked.values`, `text` first), `Present value`,
  `Matches` (default: a regular expression that matches the present value literally, or for a value over 2000 characters its start and then any text; a change of `Attribute` sets it again, also after you typed, as the toolbar dialog does) and `Time limit (ms)` (empty: the time limit of the agent). `Add step` sends `addWaitFor`.
  An error with `field` shows at that field, and the field gets the focus. `Cancel` and Esc send `waitFor` off. The recorder stays paused until the step is added or the form is cancelled.
- Step list: one tab stop. The arrow keys, Home and End move the selection. A group shows as a header line. Each row has the id, the name (and the action when it differs) and the golden mark: `snapshot pending…`, `no snapshot: WAIT_FOR follows` or `no golden: run and approve`; a step with a golden has no mark.
  A new step gets the selection when the last step, or no step, was selected.
- `Rename` and `Group` open a field in a row of the panel over its full width, with `OK` and `Cancel`. `Move up`, `Move down` and `Delete` act at once. `Move up` is not available for the first step, `Move down` not for the last.
  The page does not change the list itself: the list changes when the stream gives the new state.
  While a field of `Rename` or `Group` is open, a new step does not take the selection.
  When `Move up` moves the step to the top, or `Delete` removes the last step, the focus goes to the step list, or to the heading `Steps` when the list is empty.
- The focus after a form or a control went: after `Cancel` or `Add step` of the `Wait for…` form (when the state leaves the mode) the focus goes to `Wait for…`; after `Save` to `Save`; after `OK`, `Cancel` or Esc of `Rename` and `Group` to the button that opened the field;
  after `Cancel` of the end question to `End recording`; after `End without save` (and the other ends) to the step list with the selected step, or to the heading `Steps` when the list is empty.
- `Save` shows `Saving…` during the request.
- `End recording` asks `End the recording and stop the application?` in a row below the state line. With changes that are not saved it asks `Changes are not saved.` with `Save and end`, `End without save` and `Cancel`. `Save and end` stops only after a save that passed.
  After the stop request the state line says `Stopping…`, and the page has no control. The step list stays.
- A button does not act while its request is open. A refusal (409) shows the text of the recorder or the server in the message line, without the server prefix `record:`. Status 504 shows `The application did not answer.`
- `phase` `starting`: the state line says `The application starts…` and has only `End recording`; the message line shows the status text of the recorder.
- The end: the state line says `Ended`, the message line `The recording ended.`. Alert rows above the steps say `The application was stopped with force.` when the stop used force, the error of the result, and `The changes after the last save are lost.` when changes were not saved.
  The side panel `Result` has the last lines of `cli-output.log` when the application ended before it was ready, and `Open scenario` when a save passed.
  After a save it also has `Run this scenario` (F-38, R-91): a run of the saved scenario only, as on the scenario page. So the loop to try a new recording is `Save`, `End recording`, `Run this scenario`. During a recording a run is refused, as before. Tested with Vitest (`Record.test.tsx`); not tested in a browser.
- No recording (404): `No recording.` and a link to the Scenarios page.
- Leaving the page does not stop the recording. A second browser tab shows the same state and can send commands too.

What you must know:

- A click in the browser takes the focus from the application. A text field then gives its `SET_TEXT` at once (the recorder ends a text input at each focus loss), and typing after the return gives a second `SET_TEXT`. Each command except `preview` also ends the text input, but only while the recorder records: text that you type while the recorder is paused, or while the form of `Wait for…` is open, gives no step. An open popup of the application closes.
- The application shows only the red border during `Pick` and `Wait for…`. The texts are on the page.
- A change that is not saved is lost when the application ends.
- For one monitor, or for a recording without a session, the command `record` and its toolbar stay.

Tested: Vitest (`Record.test.tsx`, `RecordStepList.test.tsx`, `RecordWaitForm.test.tsx`, `router.test.tsx`) with a test `EventSource` and a mocked API. The WP-13 pages were checked in Chromium on macOS with a real recording of the demo application (audit of 2026-12-03, see `docs/history.md`).
Not tested: the WP-16 layout of this page in a browser (the widths 1100 px and 760 px, the focus ring, the contrast, the live region with a screen reader); Windows, a browser other than Chromium, a screen reader.
The integration test `SelfTestIT#uiRecordsAScenarioAndItsRunPasses` drives a real recording of the demo application through the requests of "Record from the UI" (no browser). On 2026-12-03 (macOS) it passed alone and in `mvn -B verify` and `mvn -B verify -Plocale-tr`. The `type` input of the demo needs a screen that is not locked.

### Live state of a run

`GET /api/v1/sessions/{id}/runs/{runId}/events` gives server-sent events (`text/event-stream`, WP-11, R-55). The token can come as the query parameter `token`.
A run folder that does not exist gives 404. The protection rules apply before the stream opens.

| Text | When |
|---|---|
| `event: state` and `data: <the full live state as JSON on one line>` | at the start, then each time the state changes |
| `event: end` and `data: {}` | after the last `state`, when the run is not in progress; then the server closes the stream |
| `: keep` | when 15 s passed without an event |

- One thread serves all streams. Each 500 ms it reads the files of the run for each stream (a stream of a recording: each 100 ms, see ["Record from the UI"](#record-from-the-ui)). Two streams of one run read them two times.
- A finished run gives one `state` and `end` at once. The last `state` before `end` is the final one.
- The limit is 16 open streams. The next one gets status 503 with `{"error": "ui: too many open streams"}`.
- When the state cannot be read (for example, the run folder was deleted), the stream ends without `end`. The other streams go on.
- A write that takes longer than 5 s ends that stream: the client does not read. The other streams wait for that time.
  The server sees a client that went away at the next write, so its place can stay in use until a `: keep` (from the code: at most about 30 s).
- A read of a file that blocks, for example on a dead network drive, stops all streams (from the code, not tested). The other requests do not use this thread, but `SessionRuns.isRunning` holds one global monitor while it opens `run.lock`. A file open that blocks also blocks each request that tests a run (from the code, not tested).
- The end of `ui` closes the open streams without `end`.
- Tested (macOS, `UiStreamsTest`, `UiServerTest` on JDK 8, 21 and 27): the events, the limit of 16, a source that throws, a client that went away, a client that does not read (with a shorter limit),
  a normal request with 5 open streams, the end of the server. With the packaged jar and the demo application (JDK 21), `curl -N` showed 11 `state` events of a run of 4 scenarios and one `end`.
  `SelfTestIT` (`uiStartsARunShowsItLiveAndStopsIt`) read the stream of a run that the server started, of a stopped run, and of a `run --session` from the command line, with the demo application: `state` with a scenario `running` and its `currentStep`, then `end`; `GET .../runs` gave `running` for the run of the command line.
  Chromium read the stream in the check of the live page (section ["Live page of a run"](#live-page-of-a-run)). The integration test reads the stream on GitHub-hosted Windows too (2026-12-01). Not tested: Linux, a browser on Windows, a browser other than Chromium.

### Live page of a run

The run page decides from `running` of the loaded run (WP-11, R-55, R-56). While the run is in progress, it shows the live workbench (WP-16, R-68). Without `running`, it shows the run workbench of the result.

- One stream for each session (WP-16, R-69). The frame of the session pages opens one `EventSource` (section ["Live state of a run"](#live-state-of-a-run)) when the session data names a run of this session (`run.activeRun`), or when the address is a run that is in progress.
  The top bar, the workplace and the live workbench read this one stream; no page opens a second run stream. The stream stays open on each page of the session, and closes at `end` and when the user leaves the session.
  A run that starts from a terminal shows when the session data loads again (a change of the section of the top bar). Until then it streams only on its own run address: after the user leaves that address, the top bar shows `Run` again, and a click gives the 409 `a run is in progress` in place. The 409 also loads the session data again, so the top bar then shows the run (final review M-2; tested with Vitest).
- Run control (WP-16, R-69, spec 8.3), the last element of the top bar in a session. Ready: the button `Run all`; it has the primary style on the workplace only. A click posts to `/api/v1/sessions/<id>/runs`, opens the workbench of the new run and loads the session data again.
  A second click while the request is open sends nothing. A refused start (409) shows the text of the server without its prefix (`a run is in progress`) below the button (`role="alert"`) and does not change the address.
  While a run of this session is in progress: the pulse mark, the link `Running… <done>/<total>` (finished scenarios of all scenarios; `Running…` before the first state) to the run, and `Stop run`. Below 1100 px the word `Running…` is hidden; the link keeps it as its name.
  A run of another session, or a recording: `Run all` is not available, and beside it the link `A run of <name> is in progress.` or `A recording is in progress.` goes to that run or recording. On the record page of the recording the link does not show. At the end of a recording the page loads the session again, also when the load of the record state fails, so `Run all` is available without a reload (tested with Vitest). Without an agent jar, and for a damaged session, `Run all` is not available and its tooltip says `The server does not know the agent jar. Start ui with --agent <path of smoker-agent.jar>.` or `The session files are not valid.`.
  When the stream drops, the control keeps `Running…`: it does not give an enabled `Run all`. While the state is old, a warn mark replaces the pulse mark, and the sign of panel 3 (see below) is the tooltip and the description of the link. When the run stays in progress after `end` and the page gives up (10 loads), the link has the warn mark too, with the text `The run did not end yet. Reload this page to look again.` as its tooltip and description, on each view of the session (final review M-3; tested with Vitest).
- `Stop run` opens `Stop this run?` with `Stop` and `Continue` below the control (`aria-expanded`). The focus goes to `Stop`; after `Continue` or Escape it goes back to `Stop run`; after `Stop` it goes to the link `Running…`. A click outside closes the question.
  After `Stop`, after `end`, and also when the state has `stopRequested`, `Stop run` does not show. A refused or failed stop (for example 409) shows the text of the server below the control. `Stop run` is only in the top bar.
- Panel 1: each scenario is one row, in the order of the suite, and each row is a link that selects the scenario. A row shows `Running · <done>/<steps>` (only `Running` without a known count), `Waiting`, `<id> failed` for a failed scenario, or its status.
  `second try in a new JVM` shows for a scenario of attempt 2 (in the row and above the steps). A name that is empty shows the key. The running scenario is selected until the user selects another one.
- Panel 2, a finished scenario (`done`): the steps of `GET .../runs/<run>/scenarios/<key>` (the server gives them for a finished scenario of a run in progress), with the note, the warnings and the error, as in the run workbench; each step is a link to its detail in panel 3.
  A scenario in work or waiting: the steps of the scenario file (`GET .../scenarios/<key>`). The done steps show the id and no mark, the step in work has `Running`, the steps after it `Waiting`, and the first failed step `Failed`. A step with `skip: true` (or each step of a scenario with `skip: true`) has `Skipped` (F-38). These rows are not links. More done steps than the file has gives no error.
- Panel 3 without a selected step: the line `Starting…`, `Running · scenario <n> of <total>`, `Stopping… The application closes after the step in work.` or `Finishing…`, and the facts of the selected scenario: `State`, `Done steps` (`<n> of <total>`) and, for the scenario in work, `Current step` (`step <n> of <total>: <name>`; the application start and the reset show the name that the server sends, with no count; a scenario with 0 steps, or with more done steps than steps, shows the name only).
  The line and the facts are a polite live region (`role="status"`). `Time since the start` is outside of it: the browser counts it each second from `startedAt` and never shows less than `0:00`, and a screen reader does not announce it.
- After `end`, the frame closes the stream and loads the session and the run until the session names no run in progress, then the workbench shows the result. When the address selects no step, the view goes to the first failed step (else the first scenario) with replace; a selected step stays.
  The next load starts 1 s after the last one ended. After 10 loads panel 3 shows `The run did not end yet. Reload this page to look again.` and the frame loads no more.
- After each `error` of the stream, the frame loads the run one time. Status 401 (the server started again, new token) gives the token state and closes the stream. A run that is not in progress gives the result.
  A run in progress keeps the stream and the state. Only the newest load counts. When the load gets no answer, the page keeps the last state and panel 3 shows the sign `No connection to the server.`; the sign goes at the next `state` event or at the next load that works.
  Any other failure of that load (for example 500) keeps the page and the state, and panel 3 shows `The live state is not available. Reload this page to look again.` (the stream is in the frame of each session page, so the failure does not replace the page).
- When the browser ends the connection for good (status 401 or 503 on the stream), the page keeps the last state and panel 3 says `The live state is not available. Reload this page to look again.`. The frame does not open the stream again. The signs are alerts (`role="alert"`). While a sign shows, the time stops and the sign says that the rows and the time are old.
- Tested (Vitest, `liveRun.test.tsx`, `RunControl.test.tsx`, `RunLivePanels.test.tsx`, a test `EventSource`): one stream for two readers and in strict mode, the stream stays on another page of the session and closes when the user leaves the session, `end` and the limit after `end`, the results of an `error` load (also a 500 on the workplace and on the run page), no connection, a closed stream, the sign at the link `Running…`, the token in the address;
  `Run all`, a refused start, the primary style, `Running… 1/3`, the stop question, its focus and Escape, a refused stop, the reasons of a disabled `Run all`; the rows, the line and the clock, the live region, the steps of a waiting, a running and a finished scenario, more done steps than the file has, the view at the end.
  Earlier (WP-11, the live page before WP-16): tested in Chromium on macOS with the demo application (2026-12-01). The live workbench and the run control of WP-16 are not tested in a browser: the layout, the width rules (1100 px, 760 px, 480 px), the second line of the top bar below 760 px when the run control does not fit, the position of the question below the control, a screen reader. Not tested: Windows, Linux, a browser other than Chromium.

### Static files and the server

Static files come from the class path below `smoker/ui/static/` only. A path part that is empty, `.`, `..` or has `\`, `:` or a NUL gives `index.html`.
A path below `/assets/` that is not a file gives 404. Another path that is not a file gives `index.html` with status 200 (client-side routes).
The pages New session, the scenario editor, Names, Settings and the record page are separate script files below `/assets/`; the browser loads each one at the first visit of its page. Tested in Chromium on macOS (2026-12-06): Names, Settings and the editor loaded through `ui` with status 200, no console error.
A path below `/api/` that is not in `/api/v1/` gives 404 with a JSON body.

The JDK server has a pool of 4 threads and sets no time limit for a request. A slow request, or a refused request whose body is not sent,
can hold one of the 4 threads (seen on Temurin 8 and on JDK 21 in a review; the system property `sun.net.httpserver.maxReqTime` sets a limit; not tested).

Tested (macOS, `UiGuardTest`, `UiServerTest`, `MainTest`): the rules above with real sockets; the packaged jar on Temurin 8 and on JDK 21,
with `curl`, before the token (WP-10; not repeated with the token): the address line, the session list, `index.html`, a script of the UI, 403 for a wrong `Host` and for a `POST` without `Origin`, and
`kill` (SIGTERM) ends the command.
Tested (macOS, 2026-11-30): the pages in Chromium 1243 (playwright-core) at 1280 px and 480 px, light and dark, with a real session of the demo application.
The check covered all routes below, the states (no scenario, damaged `session.json`, missing folder, not found, server stopped), the keyboard
(Tab, arrow keys, Home and End in the tabs), reduced motion and the width of 200 % zoom.
Not tested: Windows, Linux, a browser other than Chromium, a screen reader, the browser start of `java.awt.Desktop`, a remote desktop, a build without the web UI.

### Frame of each page

Frame of each page (WP-16, R-69): one top bar of 44 px, then `main`. The top bar has, from left to right: the wordmark `s.smoker` (a link to Home);
in a session the navigation `Workplace`, `Scenarios`, `Runs`, `Names` and `Settings`; the session menu; the theme switch; in a session the run control (see ["Live page of a run"](#live-page-of-a-run)).
When the parts do not fit in one line, the run control goes to a second line at the right (no horizontal scroll; not tested in a browser).
`Workplace` opens `/sessions/<id>` (see ["Session workplace"](#session-workplace) below). The present link has `aria-current="page"`: `Scenarios` on each page below `scenarios` and on the record page, `Runs` on each page below `runs`.
Below 760 px the navigation is the button `Menu` with the same links. The session menu is a button with the session name: it loads the session list when it opens and has a link to each session and `All sessions` (Home).
The arrow keys, Home and End move in the menu; Escape closes it and gives the focus back to the button. A click outside closes it: a click on the page gives the focus back to the button, and a click on another control keeps the focus on that control. A link `Skip to the content` (visible only with the focus) goes to `main`.
The breadcrumb and the five session tabs (`Overview`, `Scenarios`, `Names`, `Runs`, `Settings`) are gone. Each page shows its panels in `main` (WP-16, R-67, R-72): Home, New session, Settings, Names and the error pages are rebuilt, and no page has the old line of actions below the top bar.
Keyboard and contrast themes (audit 2026-12-08): each row list (sessions on Home, scenarios, steps, runs, needs action) is one Tab stop: the row with the focus, else the selected row, else the first row. The arrow keys, Home and End move the focus in the list; a button of a row stays a Tab stop.
Each `Ignore this attribute` button has the path and the attribute of its difference as its description (`aria-describedby`), so a screen reader tells two buttons of one step apart.
In a Windows contrast theme (`forced-colors: active`) the selected row, the present link of the top bar, the chosen theme and the selected tab have the system colours of a selection, the bars of the history strip have the text colour, and the primary button has a 2 px border.
The root font size is the font size setting of the browser (`100%`), not 16 px. Tested with Vitest (`RowList.test.tsx`, `RunStepDetail.test.tsx`). Seen in Chromium on macOS (2026-12-08): the Tab order of the run workbench, the scenario workbench, the workplace and the editor; the emulated forced colors; a browser font size of 20 px (no horizontal scroll). Not tested: a real Windows contrast theme, a screen reader.
Load rule (R-72): a page loads its data again when the session or the run changes, when the user comes from another section of the top bar, and after a save, an approve or an undo (the same address).
A move to another step or scenario of the same run loads only the data of the new step or scenario, and a change of `?tab=` loads nothing.
Exception (F-38): a move that starts while a reload after a write is in progress loads the data of the session too (a delete goes to the list, and the list goes to its first scenario), so the undo line of the write shows.
Tested with Vitest (`AppBar.test.tsx`, `SessionMenu.test.tsx`, `reload.test.ts`, `router.test.tsx`). Seen in Chromium on macOS (2026-12-06): the layout at 1280 px and 480 px. Not tested in a browser: the scroll of `main` at each width, the skip link, a width between 480 px and 1280 px except 1024 px.

### Run workbench

Run workbench (WP-16, R-68): a finished run shows three panels side by side. Each panel has a head of 36 px and a body that scrolls alone.
- With a running application (WP-15, R-84): `Run details` has the row `Application` (`Started for this run`, `Running, started by the tool` or `Running, connected`). The list `Runs` and the workplace show `running application` in the second text of such a run, after the origin and the build. The live page shows `In the running application` beside the origin. The page of a scenario with the status HANG in such a run has the sentence `The application stays as it is. Restart ends it and starts it again.` Tested in Vitest. Not tested: a browser.
- Panel 1 (300 px), head `Run · <time>` and the scenario count: the verdict, the scenarios, and the fold `Run details` (run folder, Java, operating system, locale, time zone, look and feel, label, application starts, command errors).
  The verdict is the first match of `No result`, `Stopped`, `<n> failed` (fail colour), `<n> no golden` (warn colour) and `Passed`. Its second line has the other counts (`<n> failed` for a stopped run, `<n> no golden`, `<n> passed`, `<n> not run`) and the duration, joined with ` · `.
  The order of the scenarios is failed, no golden, passed, not run; inside a group the order of the run. A row has the status mark, the name and a value: `s003 · 1 difference`, `s001 · 2 log hits`, `1 log hit`, `no golden`, `Not run` or `<n> steps`. A failed scenario without a failed step shows the first line of its error.
  A scenario that did not run because the run was stopped (`notRun`) shows `Not run` with the ring mark. It is not a failure: not in the count `failed`, not a target of `Next failure`.
- Panel 2 (420 px), head `<scenario> · <n> steps`: the note, the warnings and the error of the scenario as alert rows; the steps of the run result (mark, id, the step name, else its action in mono, else the id only; the duration of a passed step, else the counts or the status); a group as a label row; below the steps the scenario approve.
- Panel 3, head `<step> · <n> differences`, `<step> · <n> log hits` or `<step> · <status>`, and `Screenshot` (opens the tab) when the step has a screenshot. The tabs of the step, then `History` with one cell for each kept run (a link to the step in that run, or to the run when the step was not in it), then `Approve this step`.
  Each `CHANGED` difference has the button `Ignore this attribute` (F-35, see ["Ignore one attribute from the UI"](#ignore-one-attribute-from-the-ui)).
  The history comes from the request of the scenario step after the detail; a failure of that request shows nothing.
- A click on a scenario selects its first failed step, else the scenario (panel 3 then shows its status, note and error). A click on a step selects it.
- `Next failure` in the head of panel 2 and the key `J` go to the next failed step of the run, over scenarios in the order of panel 1. `K` goes to the previous one. There is no wrap: after the last failure the button is not available.
  From a step that did not fail, `J` and `K` go to the next or previous failure after or before it. The keys do nothing with Ctrl, Alt, Shift or Meta, in a field, a select or a menu.
- Below 1100 px panel 1 (the verdict, the scenarios and `Run details`) is the first row over both columns, with the steps and the detail below it (N-6); this is also true for a run in progress. It is as high as its rows, at most 40 % of the height, and its list scrolls inside it. Seen in Chromium on macOS at 1024 px (2026-12-06, light and dark, a stopped run of a copy of the IT session `session-live`, panel 1 then still the second row): the verdict, the scenarios and the open `Run details` are reachable, no horizontal scroll.
  Below 760 px the window scrolls, the order is panel 3, 2, 1, and panel 3 has the link `Back to the steps`. The link moves the focus to the head label of panel 2 and adds no history entry (tested with Vitest; seen in Chromium at 480 px).
- The heads of panels 1 and 2 are labels, not headings: the `h1` of panel 3 is the first heading of the page. Each panel is a region with the name of its head (audit 2026-12-06, tested with Vitest).
  A panel head grows with large text: its items and its label wrap. Seen in Chromium at 1280 px with a root font size of 200 %: no head covers the next panel; at 100 % each head stays 36 px.
- Tested with Vitest (`runView.test.ts`, `RunWorkbench.test.tsx`, `RunStepDetail.test.tsx`), also a key with a blank and `ü` and a scenario of 200 steps. Not tested in a browser: the scroll of each panel, the width rule at 760 px, the keys `J` and `K`, Windows.
  A run in progress shows the live workbench (see ["Live page of a run"](#live-page-of-a-run)).

### Shared machine on the pages

Shared machine on the pages (WP-14, R-74, R-76):
- The wait line `1 run waits for this machine: <session>, <origin>, <build> (since <time>).` shows in `Needs action` of the workplace, in panel 1 of a run in progress and above the steps of the record page. For two or more jobs it reads `2 runs wait for this machine: <entry>; <entry>.` without a time. A job without an origin has `command line` in the place of the origin. The session name is a link when the session is in the list of the server. The line is an info line, with no warning tint. It shows nothing when no job waits.
- While `Run all` is not free for the reason `active`, `activeRecord` or `machine`, the pages read the session detail again each 4 s (a hidden page does not). A free `Run all` is not read again.
- The reason `machine` shows `This machine is in use.` beside the disabled `Run all` and in the record forms.
- A run shows its origin (`ui` reads `UI`) and its build folder name below the time in the `Runs` panel and in the `Runs` table, and the full texts as the rows `Origin` and `Build` in `Run details`. A run of the live page shows them under the head of panel 1. A run without both shows no text.
- `Settings` has the fields `Default build folder` and `Folder of builds` (`build.default` and `build.dir` of `session.json`). An empty field removes the text.
- Tested: Vitest (`WaitingLine`, `Workplace`, `Runs`, `RunWorkbench`, `RunLivePanels`, `Record`, `RunControl`, `ScenarioWorkbench`, `Settings`, `router`). Seen in Chromium on macOS (1280 px light, 480 px dark and light) with a live `ui`: a recording of the session and a second `run --wait 120` gave the wait line on the workplace and the record page; the run list, the run details and Settings showed origin and build. Not tested: two or more waiting jobs in a browser, the live page with a waiting job in a browser, Windows.

### Session workplace

Session workplace (WP-16, R-69, spec section 8): `/sessions/<id>` shows three panels side by side; it replaces the Overview. The data: the session, the run list (`GET .../runs`) and the newest run of the list (`GET .../runs/<run>`).
- Panel `Needs action` (360 px), with the count of its rows in the head. Its head is a label, not a heading, so the `h1` of `Last run` is the first heading. First, while a recording of the session is in progress, the line `A recording is in progress: <session> › <scenario>` with `Open recording`; the reason of the disabled `Run` (the text of its tooltip) for a session without an agent jar, and for damaged files only when the panel `Last run` has no row for the state (the server gives the reason `invalid` also for a missing folder and a new empty session).
  Then one row for each failed scenario of the newest run (status mark, name, `s003 · 1 difference` or alike; the row goes to the first failed step of the run, else to the scenario), else for each scenario with an open approve (`Approve <n> steps`; the row goes to the scenario in the run). A failed scenario has one row, also when it needs an approve; a scenario that did not run has no row, and a stopped run gives no failure row (its verdict is `Stopped`).
  Then `<n> scenarios have no golden` (only when no `Approve` row shows; the row goes to the Scenarios page) and `<n> new names` (the row goes to Names). While a run of the session is in progress, one row `A run is in progress.` stands in place of the scenario rows.
  With no row: `Nothing to do.`, or `No run yet. Start a run.` when the session has no run (not when the run list was not readable, and not for a session without a scenario).
- Panel `Last run · <time>` (the `h1` of the page): the verdict and its second line as in the run workbench, then one row for each scenario (status mark, name, the value of the run workbench); a row goes to the scenario in the run.
  While a run of the session is in progress, the panel shows the live scenario rows of the one stream of the session frame (see ["Live page of a run"](#live-page-of-a-run)); before the first state, the scenarios that the run data gives, without a verdict. A missing folder, damaged session files and a session without a scenario show their texts of the Overview as one row at the top of this panel (`Open settings`, or the link `Open the Scenarios page`).
- Panel `Runs` (320 px): the 10 newest runs (status mark, the time in mono, `failed/total`; `Running`, `Stopped` or `No result` in place of the count), the link `All runs`, and the fold `Run from a terminal` with the run command and `Copy command`.
  A run list that is not readable shows the error of the server in this panel for a valid session; for a missing or damaged session the server refuses the list, and the panel shows the fold only. A failed load of the newest run keeps the page.
- The line `Application` (WP-15, R-84) shows under the top bar on each page of a session, in the one row of the bar (a full row with a seam above it). It reads the part `app` of the session detail. The text and the buttons depend on the state:
  - `Starts with each run and recording` (no application is kept running: a run or a recording starts and stops its own application): `Start and keep running` (it sends the build of the build select, as `Run all` does) and `Connect…`. The button starts the application and keeps it running for the next runs and recordings; it is not a step before `Run all`.
    During a run of this server the text is `Started by the run`, and during a recording `Started by the recording`, with the dot mark. With the reason `machine` (a job of another starter) the text does not change. The line does not say `Not running`: the application of a job is on the screen then (owner, 2026-12-11).
  - `Starting…`, `Connecting…`, `Closing…`, `Disconnecting…` or `Restarting…` (the child of the server works): no button.
  - `Running · started here 13:02 · build default` with `Restart` and `Close`; `Running · connected 13:05 · pid 4321 · p2.product` with `Restart` and `Disconnect`.
  - An application of another session: `Running for the session "<name>"` with a link to that session and no button.
  - `Ended · started here 13:02` with `Clean up`. It sends `app close` and asks no question.
  - `Held without a record` (a process holds the application lock and `app.json` is not there): the text `End that application, or run app disconnect --pid <pid> on the command line.` and no button. `Run all` and `Record` are off with the reason `An application holds the application lock and has no record.` (a start gives 409 `run: an application holds the application lock and has no record`, `record:` for a recording).
  - `Not available: the tool needs a JDK, not a JRE.` and no button, when the server has no module `jdk.attach`.
  - `Close`, `Disconnect` and `Restart` ask first, in place of the buttons (`Close the application? The after commands run.`, `Disconnect? The application stays open.`, `Restart the application? The tool ends it and starts it again.`; for a connected application `End this application and start it with the tool?` with the process id in the second sentence). `Cancel` sends nothing, and the focus goes back to the button.
  - During a run, a recording or a job that holds the machine, all buttons are off, and the text `A run is in progress.`, `A recording is in progress.` or `This machine is in use.` shows beside them (and is the description of each button).
  - `lastError` of the state shows as a warn row below the line, without the prefix `app: `, until the next request.
  - `Connect…` opens a panel with the Java processes of the user (`GET /api/v1/app/processes`): one radio button for each process (process id and name, mono), `Refresh`, `Cancel`, the build select `Build of this application` (only when the session has the token `{build}`) and the primary button `Connect`. `Connect` is off until a row is selected. An empty list shows `No Java process of this user. Start the application first.` A refusal of the server shows at the panel, and the panel stays open. After the server took the request (202) the panel closes.
  - Each page of a session reads `GET /api/v1/app` at the start and then each 4 s while the document is visible. When an answer differs from the last one, the page loads its data again one time. A hidden document makes no request, a read does not start while the last one runs, and a failed read is ignored.
  - Tested: Vitest (`ApplicationLine.test.tsx`, `ConnectPanel.test.tsx`, `appPoll.test.tsx`, `api.test.ts`) and a look in Chromium on macOS with the demo application (`Start`, the `Close` question and `Close`, 1280, 760 and 480 px, `Connect…` panel with an empty list at 1280 px, no horizontal scroll at 320 px). Since 2026-12-11 (Vitest; seen in Chromium on macOS at 1280 and 480 px with the demo application): `Start and keep running`, `Starts with each run and recording` and `Started by the recording`; `Started by the run` has Vitest only. Not tested: `Connect` to a real process in a browser, `Restart`, `Disconnect`, `Clean up` and the line of another session in a browser, a screen reader, Windows.
- Below 1100 px the panel `Runs` is a second row over both columns. Below 760 px the window scrolls, and the order is `Last run`, `Needs action`, `Runs`.
- Tested with Vitest (`needsAction.test.ts`, `Workplace.test.tsx`). Not tested in a browser: the scroll of each panel, the width rule at 760 px, Windows, a screen reader.

### Scenario workbench

Scenario workbench (WP-16, R-70, spec section 10): the pages below `/sessions/<id>/scenarios` show three panels side by side. Each panel has a body that scrolls alone.
- Panel 1 (300 px), head `Scenarios`, the count and `Record a scenario` (the name form of "Record from the UI" opens in the head). The form has the line `Nothing is recorded until you click Record.` (the description of its button) and the button `Start application`; with a running application of this session the button reads `Use running application`. The button does not say that the recording starts, because the recorder starts paused: `Record` of the recording page starts the capture (owner, 2026-12-11). First, while a recording of the session is in progress, the line `A recording is in progress: <session> › <scenario>` with `Open recording`; after the undo of a new scenario, `The change was taken back.`
  Then one row for each scenario: the mark of the last status (its name is the status word; `No run` without a run; `Skipped` for a scenario with `skip: true`), the name, `<n> steps` and ` · no golden` when the scenario has no golden. Without a scenario: `No scenario yet`, the folder of the scenarios with `Copy path` and the `record` hint; damaged session files show the error with `Open settings`.
- Panel 2 (420 px), head: the scenario name (the `h1` of the page), the step count, `Edit` and `Record more steps` (the question opens in the head; its button is `Start application` or `Use running application`, as in the name form; with a running application of this session its first sentence is `The recording uses the running application.` in place of `The application starts.`). The first row is the undo line when the scenario has one (see ["Undo"](#undo)); after a save of the editor, `Saved. Run the session and approve the changed steps.`
  Then the steps: id, the step name, else its action in mono; a group as a label row; the quiet mark `no golden` for a step without a golden (not for the step directly before a `WAIT_FOR`).
  The head also has `Run this scenario`, `Skip this scenario` or `Do not skip`, and `More` (F-38, see ["Scenario management from the UI"](#scenario-management-from-the-ui-f-38-r-88-r-91-r-92)).
- Panel 3, no step selected: head `Settings and file`, the file with `Copy path`, the description, the three time limits and each ignore list that is not empty, with `fields` as one line for each rule in the syntax of the editor (F-35).
  A step selected: head `<step> · <name>`, the name and the action, `Changes of <step>` (the golden changes against the step before, as `Before` and `After`), and `History`: one row for each kept run (mark, time, status word), a link to the step in that run, or to the run when the step was not in it.
- `/sessions/<id>/scenarios` goes on with replace to the first scenario. Without a scenario panels 2 and 3 are one panel with `Record a scenario, or put a scenario file into the folder.`
- The list loads one time; a click on another scenario loads only that scenario, a click on a step only that step. The list loads again from another section of the top bar, after an undo, a save or a recording (same address), and when the address goes back from a scenario to `/sessions/<id>/scenarios`.
- During a run or a recording, `Record a scenario`, `Record more steps` and `Undo` are not available. The reason that a recording cannot start shows one time, in the head of panel 1; the undo line shows its own reason. A refusal text of the server shows without its prefix `record:`.
- The head of panel 1 is a label, not a heading (the `h1` of panel 2 is the first heading); without a scenario it is the `h1`.
- Below 1100 px panel 1 is the first row over both columns (it has `Record a scenario`), with the steps and the detail below it (N-6). It is as high as its rows, at most 40 % of the height, and its list scrolls inside it. Seen in Chromium on macOS at 1024 px (2026-12-06, light, a copy of the IT session `session-edit` with 1 and 31 scenarios, view and edit mode, and its run): no horizontal scroll, the page does not scroll; at 1280 px and 480 px the layout did not change. Below 760 px the window scrolls, the order is panel 3, 2, 1, and panel 3 has the link `Back to the steps`.
  When no step is selected (view mode, and edit mode without the add form), the order is panel 2, 3, 1 and panel 3 has no link back (audit 2026-12-06; tested with Vitest, seen in Chromium at 480 px in edit mode).
- `/sessions/<id>/scenarios/<key>/edit` is edit mode: panel 1 stays, panels 2 and 3 are the editor (see ["Scenario editor"](#scenario-editor)). A move out of edit mode loads the list of panel 1 again.
- Tested with Vitest (`ScenarioWorkbench.test.tsx`, `ScenarioPanels.test.tsx`, `ScenarioStepDetail.test.tsx`), also a key with a blank and `ü`. Seen in Chromium on macOS (2026-12-05, Vite dev server against `ui` of an earlier build, a copy of the IT session `session-edit`, light theme): panel 1, 2 and 3 at 1280 px, a step at 1280 px and 900 px, the order 3, 2, 1 and no horizontal scroll at 480 px.
  Not tested in a browser: the empty state, the open forms in the panel heads, the undo line, the dark theme, a scenario of 200 steps, a screen reader.

### Differences from the design

Differences between the WP-16 pages and the design text (the design section "Changes during the build" gives the reasons):
- Scenario workbench between 760 px and 1099 px: panel 1 stays a row over both columns, the first row. It is not a select, because it holds `Record a scenario` and the recording line. It is the first row because the user selects a scenario there before the steps and the detail (N-6).
- Workplace between 760 px and 1099 px: the panel `Runs` stays a row over both columns. It is not hidden, because it holds the run command.
- Run workbench between 760 px and 1099 px: panel 1 stays a row over both columns, the first row (N-6). It is not a select, because it holds the verdict and `Run details` (final review I-2).
- The page `Names` stays a list of rows, not a table.
- A stopped run gives no failure row in `Needs action`. The verdict of a run is the first match of `No result`, `Stopped`, `<n> failed`, `<n> no golden`, `Passed`.
- Each screen has one primary button. A button that writes a file has the second text `You can take it back.` as its accessible description.
- The pages remove the server prefix `scenario:` from a refusal text, as they remove `approve:` and `record:`.

### Pages

Pages (all data comes from the files of the session folder; the page shows new data after a reload or a click on a link):

| Route | Shows |
|---|---|
| `/` | one panel `Sessions` with one row for each session: the status mark, the name, the path of the folder (mono), the status word, the count of scenarios, and the first failed scenario with the time or the time; the button `New session` (primary) in the head. A new session shows `No scenario yet`. The error of a damaged session shows in an alert row (a mark and a seam, no tinted box) below its row. A missing folder shows the name, `Folder not found: <path>` and `Remove from the list` in an alert row, and no link. The old cards are gone. Tested with Vitest; not tested in a browser |
| `/sessions/new` | one panel `New session` of 640 px at the left (from 1100 px; below it, the full width): the tabs `Create` and `Add a present folder` and their forms. Fields, texts and requests did not change. Not tested in a browser |
| `/sessions/<id>` | the session workplace (see ["Session workplace"](#session-workplace) above): `Needs action`, `Last run` and `Runs`. The button `Run all` is the run control of the top bar (see ["Live page of a run"](#live-page-of-a-run)). A new session without a scenario shows a hint with a link to the Scenarios page, not an alert; another damage of the session files shows an alert row with the error |
| `/sessions/<id>/scenarios` | the scenario workbench (see ["Scenario workbench"](#scenario-workbench) above). The address goes on with replace to the first scenario. Without a scenario: `No scenario yet` in panel 1; a damaged suite that gives no scenario shows the error |
| `/sessions/<id>/scenarios/<key>` | the workbench with this scenario: its steps in panel 2, the file, the description, the time limits and the ignore rules in panel 3 |
| `/sessions/<id>/scenarios/<key>/edit` | the scenario workbench in edit mode (WP-12, R-60; WP-16, R-70): in panel 2 the step list with `Move up`, `Move down`, `Delete`, `Restore` and `Add step`, `Cancel` and `Save`; in panel 3 the form of the selected step with the component list, and the tab `Scenario settings` (description, time limits, ignore rules). A save sends a dry run first. See the section ["Scenario editor"](#scenario-editor) |
| `/sessions/<id>/scenarios/<key>/<step>` | the workbench with this step in panel 3: its action, its golden changes and its history in the kept runs |
| `/sessions/<id>/names` | one panel `Names`: the three facts as fact rows, `Write baseline` alone at the right with its question and its undo line, then one row for each component with its proposal (a row opens its fields; a password field shows no text), and `Download names.patch`. Tested with Vitest; not tested in a browser |
| `/sessions/<id>/runs` | one panel `Runs` with a table over the full width: `Time` (a link to the run that covers the row), `Label`, `Status` (mark and word), `Failed` (`failed/total`) and `First failed scenario`. Runs of the same minute show seconds. A run in progress shows `Running`, a stopped run shows `Stopped` (the files keep ERROR), a run without a result `No result`; these three have no count and no first failed scenario. Home and the workplace show the same words. No run: `No run yet`, `Start this command in a terminal on the PC of the application.` and the command (tested with Vitest). Below 760 px only the box of the table scrolls sideways, not the page; a box that scrolls is the region `Runs table` and a Tab stop (audit 2026-12-06; seen in Chromium at 320 px: the page 320 px wide, the table box 425 px, a click on a row cell hits the link of the row). These pages open no stream of their own; while a run of the session is in progress, the one stream of the session frame stays open on them |
| `/sessions/<id>/runs/<run>` | the run workbench (see ["Run workbench"](#run-workbench) above). The address goes on with replace to the first failed step, else to the first scenario |
| `/sessions/<id>/runs/<run>` while the run is in progress | the live workbench on each address of the run, also of a scenario or a step (see ["Live page of a run"](#live-page-of-a-run) above). A run in progress that the `Runs` page lists opens this page |
| `/sessions/<id>/runs/<run>` of a run without a result | panel 1 with `No result`; panels 2 and 3 are one panel with `The run has no result. If it has a log, the end of it shows below.` and the `cliOutput` (the end of `cli-output.log`; focus with the Tab key, label `End of the log of the run`). A run with a result and no scenario shows `No scenario ran` |
| `/sessions/<id>/runs/<run>/<key>` | the workbench with this scenario: its steps in panel 2, its status, note and error in panel 3. A key that is not in the run shows `no scenario <key>` in panel 3 |
| `/sessions/<id>/runs/<run>/<key>/<step>` | the workbench with this step in panel 3: the tabs (the differences, the log hits, the screenshot, and the thread dump or the error; the tab `New golden`), the history strip and `Approve this step` (see ["Approve in the UI"](#approve-in-the-ui)) |
| `/sessions/<id>/settings` | the panel `Settings` with the form (name, `keepRuns`, the basic suite fields), the panel `Suite` with the folder and the suite fields that the form does not edit (read-only, as fact rows), and the panel `Remove` with `Remove from the list` (the files stay). From 1100 px the form and `Remove` are a column of 640 px and `Suite` is beside them. Tested with Vitest; not tested in a browser |

An error page (a failed load, a missing page, a request without the token) is one panel with an alert row and the link `Back to sessions` to Home. Not tested in a browser.

### Data of a run in progress

Data of a run in progress (WP-11, R-55; tested with unit tests; the live page showed it in Chromium, see ["Live page of a run"](#live-page-of-a-run)). A run folder whose `run.lock` is held
has `running: true` in the run list and in the run summary, also after `job-result.json` is written. Without `job-result.json` its status is `NO_RESULT`. The API also gives the scenario and the step of a scenario that is done
in a run in progress, from `job-progress.json` or from the final `run-result.json` of the scenario folder. A scenario that is not done gives 404
(`the scenario is still in work`). A run without a result that is not in progress has `cliOutput`: the last 40 lines (8 KB at most) of `cli-output.log`. The child writes this file in the native charset of its platform. The server decodes it with the system property `native.encoding` when the JVM has it and knows the charset, else with the default charset of the JVM (unit tests with a given charset; the property on a JDK 21 on Windows is not tested).

The `Run` button and the statuses `Running` and `Stopped` are tested with unit tests (Vitest) and by hand in Chromium on macOS with the demo application (2026-12-01, the `Run` button of the Overview before WP-16): a click opened the run page, and during the run the Overview and the Runs page showed `Running` (the Overview is now the workplace). The run control in the top bar (WP-16) is tested with Vitest only. The live page showed `Running`, `Waiting` and the `Stopped` page in Chromium (2026-12-01, see ["Live page of a run"](#live-page-of-a-run)).
