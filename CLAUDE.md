# s.smoker — project memory for Claude Code

Swing smoke tester. A `-javaagent` records and replays short UI scenarios in the JVM of the application,
compares semantic component snapshots with golden snapshots, and reads the application log for failures.

## Read first

1. `docs/development-plan.md` — findings F-01 and up, requirements, work packages WP-01 to WP-17, decisions. **This is the backlog.**
2. `docs/architecture.md` — design decisions and class map.
3. `README.md` — build and quick start. The reference is in `docs/guide/` (`scenarios`, `running`, `recording`, `sessions-and-ci`, `web-ui`, `running-application`).
4. `docs/integration-test.md` — what `SelfTestIT` checks, and the options of the demo application.
5. `docs/requirements.md` — original requirements. The development plan wins where they differ.

Read when the work needs it:

- `docs/history.md` — the state of each finished work package: what was built, tests, known limits, open minor points, what is not tested.
  Search it before you report a defect: it can be a known and accepted limit.
- `docs/superpowers/specs/` and `docs/superpowers/plans/` — the designs and plans of the work packages and findings.
- `docs/<item>-windows-check.md` — check procedures for the owner. `docs/<item>-windows-report.md` — their results. Reports stay in `docs/` (decision 6).
  `docs/wp-01-handoff.md` and `docs/wp-01-pilot-report.md` — the first pilot and the commands that operated on Windows.
- `smoker-triage/README.md`, `docs/wp-17-triage-experiment-report.md` and `docs/wp-17-work-check.md` — the failure triage agent (WP-17).
- `PRODUCT.md`, `DESIGN.md` and `.impeccable/surfaces/smoker-ui-src-main-frontend.md` — product record, design system and direction contract of the web UI.

## Hard constraints

- Java 8 source level. No `var`, no `List.of`, no `String.isBlank`, no `Files.readString`. Compile with `--release 8`.
- The agent jar and the CLI jar have no runtime dependency except relocated Gson (`smoker.shaded.gson`).
- The agent does no bytecode instrumentation.
- Every Swing access goes through the EDT. Never wait on an action `Runnable` directly: a modal dialog blocks it. Wait for a later ping (`Quiescence.edtResponds`).
- All case conversion uses `Locale.ROOT` (Turkish locale defect F-16).
- Each text that the tool gives to a child process, to the agent option or to an attach call is plain ASCII (U+0020 to U+007E). `ArgCode` encodes the rest: `--encoded-args` for the arguments of a CLI child, `configEncoded=` for the agent (F-36; Java on Windows loses a character that the ANSI code page cannot carry). The agent jar path cannot be encoded: `CodePage` tests it.
- Windows named `smoker.*` are the tool's own UI. Exclude them from recording and snapshots.
- Never write the text of a `JPasswordField` to a scenario, a snapshot or a report (F-19). The snapshot gives `***` or `""`.
- `Locators.resolve` and `Locators.find` must use the same class rule, `Locators.classNameOf` (F-23).
- Target applications: Swing in Equinox/OSGi, SLF4J + Logback in bundles, hardware simulator behind the UI.
- Corporate build is air-gapped behind Nexus: add no dependency without a clear need.
- Maven needs JDK 17 or later for the module `smoker-ui` (the plugin `frontend-maven-plugin` 2.0.2 needs it; from its documentation, a build on JDK 17 is not tested).
  The Java code stays at source level 8. The tests can use a JRE 8 with `-Djvm`.

### Web UI server

- The web UI is static files in `smoker-cli.jar`. It binds `127.0.0.1` only, has no login, and shows no password (F-19).
- Each API request needs the start token (rule 6, WP-11).
- The server starts a child process only when the user asks for it: `run --session` for a run (`UiRuns`), `record --session` for a recording (`UiRecord`, WP-13), and the `app` commands (`app start`, `connect`, `close`, `disconnect`, `restart`) for a request of the application line (`UiApp`, WP-15).
- The browser names a process by a process id of the list of the server. The browser names a build of a run or of a recording by a name of the list of the server, never by a path.
- The server writes scenario, golden and baseline files only on a request of the user (`POST` or `PUT`, WP-12; `DELETE` of a scenario and the suite file since F-38), never while a run of the session is in progress.
- The `Save` of a recording writes the scenario, golden and lint files with the rules of WP-12 (WP-13). While a recording of the session is in progress, the server refuses each other write of the session. Before each write it copies the old bytes to the undo store in the home folder of `ui` (`<home>/undo/`), not into the session folder.
- The user settings (the theme, WP-16) are `<home>/settings.json`; `PUT /api/v1/settings` writes it, and the server sets `data-theme` on `<html>` of `index.html`. `settings.json` has no undo copy; the server writes it only on a request of the user (`PUT`).

### Machine lock and running application

- One application at a time on the machine (WP-14): the exclusive lock on `<home>/machine.lock` keeps this rule for `run --session` and `record --session` from each starter (the UI, a command line, a pipeline job). The server keeps its own tests of a listed session; the lock is the rule that holds for all.
- A running application (WP-15) holds the machine through `<home>/app/app.lock`, which the agent in the application holds. Only a job with `--running` of the owning session, `app close`, `app disconnect` and `app restart` pass it.
- The home folder of `ui` has two more entries of the tool: `machine.lock` and `wait/` (WP-14), and one more since WP-15: `app/` (`app.json`, `app.lock`, `app-output.log`, `agent.cfg`, `ack.json`). The commands write `app/`; the server writes no record and deletes nothing there, and it makes the folder and the log of its child (`cli-output.log`). A job that waits writes `wait/`; the server only reads it and deletes nothing. `runs/` and `record/` of a session are folders that belong to the tool and are not for Git. Each file of `record/` has one writer; a reader opens a file only for the time of one read.
- The tool never ends an application that the user started, except in `app restart`. It never kills a process for the time limit of a job in the running application. The force stop of `app close` and `app restart` uses `ProcessIds` only: it refuses pid 1 or lower, its own process and each ancestor (the tree of pid 1 holds all processes of the user; two test runs on 2026-12-08 stopped it). A test record or fake uses `Long.MAX_VALUE` or the pid of a process that the test started, never pid 0 or 1 or a real pid. The `app` commands need a JDK 17 or later as the Java of the tool (module `jdk.attach`); `com.sun.tools.attach` and `ProcessHandle` are called through reflection (Java 8 source level).

### Agent changes for the web UI

- The agent changes in two points: it reads the stop file (key `stopFile`, WP-11; also in record mode since WP-13), and in a session recording it reads `commands.jsonl` and appends `events.jsonl` in the record folder (key `controlDir`, WP-13).
- The agent changes in two more points (WP-15): it takes a call through `agentmain` (the modes `idle`, `leave`, `stop`, and a job with `stay`), and it holds the application lock. With `stay` it never ends the JVM, and it removes all that a job installed. It loads no AWT class and does not wait for the EDT in the modes `idle`, `leave` and `stop`.
- The agent gets no socket. The path of each configuration file comes from the JVM (the option of `-javaagent` or the argument of the attach call). The agent reads no path and no command line from a control file. No control thread of the agent waits for the EDT.

## Commands

```bash
mvn -B package                         # build all modules, run the unit tests
mvn -B verify                          # also the integration test smoker-it (macOS / Windows / Linux with a display)
xvfb-run -a mvn -B verify              # Linux, no display
mvn -B verify -Plocale-tr              # all tests in tr_TR (F-16)
(cd smoker-ui/src/main/frontend && npm run build)   # UI only: type check, Biome lint, Vitest, Vite build (needs Node.js on the PATH; the Maven build has its own copy in smoker-ui/target/node)
java -jar smoker-cli/target/smoker-cli.jar ui --no-open --port 0 --home <folder> [--session <folder>]   # the UI server; Ctrl+C ends it
java -jar smoker-cli/target/smoker-cli.jar app start|connect|close|disconnect|restart|list --home <folder> ...   # the running application (WP-15; needs a JDK 17 or later)
java -jar smoker-cli/target/smoker-cli.jar run --session <folder> --agent <jar> --running   # a job in it; also record --session ... --running
```

Windows (PowerShell 5.1): put each `-D` argument in quotes, for example `"-Djvm=C:\Program Files\Java\jdk1.8.0_341\bin\java.exe"`.
For the CLI, write each inner quote of `--app` as `\"` and enclose the value in single quotes. `!` in Claude Code runs Git Bash, not PowerShell.

What `SelfTestIT` checks: `docs/integration-test.md`. Run `mvn -B verify` and `mvn -B verify -Plocale-tr`
after every change to `smoker-agent` or `smoker-core`.

## Open now

- Project review of 2026-12-16 (F-39 to F-59): the fixes and the CI setup are merged step by step. Open: F-59 (8 Biome rules
  stay off in the frontend: a fix changes behavior).
- WP-17 (failure triage agent, an experiment) is merged (PR #75). Open: the owner check of two reports (`docs/wp-17-triage-experiment-report.md` section 7),
  the use by hand of plan Task 11 step 3, and the work round at the company (`docs/wp-17-work-check.md`, J-1 to J-8; not done).
- The field phase (decision 8): Milestone 1, WP-06 tasks 1 and 8, WP-07 task 4. The owner has no pilot team now. F-13, F-14 and F-21 stay open until then.
- WP-08 (extensions: hints API, Logback fragment, robot fallback, region screenshots) is not started. F-12 and a part of F-18 wait for it.
- Not verified: JRE 21 at run time on a target application, a product with the hardware simulator, a build behind Nexus, a screen reader.
- What was built, the accepted limits and the open minor points of the finished packages: `docs/history.md`.

## Decisions already made

- Smoke tests run on Windows only: the target applications load Windows DLLs (2026-11-15).
- Pilot application for WP-01 (2026-11-14): p.osgi.ds. `p2.product` for the five-step scenario, `spike.master` for HANG. No simulator: F-02 and F-04 stay untested until WP-03 and WP-05.
- Naming rule `<view>.<widget>` applies to all teams.
- Lint results fail the pipeline from version 1.1, against a baseline file (only new results fail).
- WP-09 (naming assistant) follows WP-01.
- Development continues before Milestone 1 (decision 8, 2026-11-24). A work package without its field tasks is "code complete", not complete.
- The JRE matrix is JRE 8 and JRE 21 (decision 9, 2026-11-24). No JRE 11 or JRE 17 jobs or runners.
- The Windows workflow has two jobs, `default` (JDK 21, `en`) and `locale-tr-jre8` (JRE 8, `tr_TR`), and one run for each commit: the pull request, or a push to `hosted-check/**` when no pull request exists. A push to `master` and a change only to `**.md`, `docs/**`, `.impeccable/**`, `.claude/**`, `smoker-triage/**` or `.github/workflows/checks.yml` run no build (decision 12, 2026-12-06). A Windows CI pass means these two jobs.
  `checks.yml` (Ubuntu) tests `smoker-triage` and the documents for each pull request.
- Open: number of developers.

## Working rules

- Work one work package at a time, in the order of the plan. State the WP and the finding IDs in each commit message.
- Each work package has a completion criterion in the plan. Do not report a work package as complete before the criterion passes.
- When a change alters the scenario or golden file format, update `docs/guide/scenarios.md` and the demo scenarios in the same commit.
- Write documentation in Simplified Technical English: short sentences, active voice, one term for one thing.
- Commit with the GitHub noreply address `6750412+taetrus@users.noreply.github.com`. GitHub rejects a push that contains
  the private address (GH007). The repository config (`git config --local user.email`) sets the noreply address.
- When a work package is complete, move its state section to `docs/history.md`. Keep only open items in "Open now".
- Windows checks: the Windows CI for each pull request with code; checks on `p2.product` run by hand on the Windows PC.
- After a change of a Markdown file, run `python3 scripts/check_docs.py`: links, headings and paths must exist.

## Test rules

- Run one Maven build at a time, with the screen unlocked: a locked screen gives no paint and no focus, and the UI tests then hang or fail.
- Do not type into the demo windows while `SelfTestIT` runs: they take the focus, and a key press changes a text field.
- A test must not leave a window that reports "showing": `Window.getWindows()` keeps it for later test classes.
- A test that makes a `Recorder` calls `recorder.close()` in `@After`: an open recorder pings the EDT and delays the quiet wait of later tests.
- A test stops only the processes that it started. It never uses a real pid, pid 0 or pid 1 in a record.
- The record log and `app-output.log` are in the console charset of the application (Cp1252 on Windows), not in UTF-8.
