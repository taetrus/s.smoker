# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

- Developers and testers of Swing applications (Equinox/OSGi, with a hardware simulator behind the UI). Confirmed by the owner on 2026-12-05.
- They work on Windows with two monitors. The application under test runs full screen and always on top on the first monitor. The browser with the web UI is on the second monitor.
- A developer uses the tool between coding tasks: run the smoke tests, find the failure, go back to the code.
- A tester uses the tool for longer periods: record scenarios, run them, read the results, approve an intended change.
- The owner of the tool is also a user, and does the checks on the pilot application `p2.product`.

## Product Purpose

`s.smoker` is a smoke tester for Swing applications. A `-javaagent` records and replays short UI scenarios in the JVM of the application. The tool compares semantic component snapshots with golden snapshots, and it reads the application log for failures.

The web UI is the workplace for one session folder. The user starts a run and sees it live, finds a failed step and its difference, approves an intended change, edits a scenario, and records a new scenario.

Success:
- The user sees first what failed, and why, without a search.
- The user approves a change on purpose, never by accident.
- The user records a scenario without code and its first run gives no error.

## Positioning

- The tool compares what the components say (text, selection, enabled, rows of a table), not pixels. A difference names the component and its expected and actual value.
- The agent runs in the JVM of the application and does no bytecode instrumentation. It works with Java 8 applications.
- The tool reads the application log (file, stdout, stderr) for failures in the time of each step.
- The tool works in an air-gapped company network. The web UI binds `127.0.0.1` only and loads nothing from the internet.

## Operating Context

- The command `ui` of `smoker-cli.jar` serves the web UI as static files from the jar. One PC, one user, no login. Each API request needs the start token.
- A session is a folder with `session.json`, a suite file, scenario files, golden files and lint files. Teams keep it in Git. `runs/` and `record/` belong to the tool.
- The same engine runs from the command line and in CI (`run --suite`, `report --merge`). The web UI is not the only way to use the tool.
- One application at a time on the whole machine: no run during a recording, no recording during a run, and no second job. A lock file in the home folder of the tool keeps this rule for the UI and for the command line (WP-14).
- A running application (WP-15) stays up between jobs, because its start takes long. The tool starts it, or connects to one that the user started. A job in it starts with a reset step. A running application holds the machine until the user closes or disconnects it.
- One shared Windows machine can serve people and a pipeline job. A job that finds the machine busy waits, up to a limit, and the pages show it (WP-14).
- A recording uses real clicks and keys in the application, while the record page in the browser shows the steps.
- Pilot application: `p2.product` of `p.osgi.ds` (Windows, JRE 8). Demo application: `smoker-demo`.

## Capabilities and Constraints

Terms (one term for one thing): session, scenario, step, group, golden, snapshot, run, approve, baseline, name (of a component), lint result, recording, undo.

Statuses of a step and a scenario: PASS, FAIL, ERROR, HANG, NO_GOLDEN; of a run in the UI also Running, Waiting, Stopped. A running run and a stopped run are not failures.

Capabilities of the web UI (WP-10 to WP-13, WP-14, WP-16): session list; session data; scenarios; names; runs; run from the UI with a live state and a stop; approve of a step; scenario editor with a component list; baseline of names; undo of the last change; record a scenario with `Pick`, `Wait for…`, rename, group, move, delete, save; choose a build for a run or a recording; see the origin and the build of each run and the jobs that wait for the machine (shared machine, WP-14).

Constraints:
- The server writes scenario, golden and baseline files only on a request of the user, and never during a run. It refuses each other write during a recording.
- The text of a password field is never shown.
- UI texts are English only.
- Static files only. Content Security Policy `default-src 'self'`: no external font, no `data:` URI, no inline style in `index.html`. The server serves `woff2` font files.
- Plain CSS with variables. No CSS framework and no UI component library.
- npm packages are permitted when they come through the Nexus proxy of the company (owner, 2026-12-05).
- The build is air-gapped: add no dependency without a clear need.
- `report.html` of the CLI is a different surface with its own style.

Open decisions: the number of developers in the pilot team. Closed (2026-12-06, decision 13 of the plan): WP-14 is not a central page that collects results. The team shares one Windows machine, and the results are in the session folders on its disk. Access to the UI from another PC is open and has no work package.

## Brand Commitments

- The name is `s.smoker`, written in lower case with the dot. There is no logo and no icon.
- Documents use Simplified Technical English: short sentences, active voice, one term for one thing. UI texts follow the same voice.
- The owner rejected the look of 2026-11-29 ("Quiet": neutral greys, one blue accent, white boxes) as generic on 2026-12-05.

## Evidence on Hand

- The demo application `smoker-demo` with its scenarios (`greet`, `table`, `wait`, `log`, `recorder`, `locale`) and the sessions of `SelfTestIT`.
- Test reports of the pilot application in `docs/wp-*-windows-report.md`.
- Screenshots of real runs come from the tool (`runs/<id>/<scenario>/*.png`).
- There are no customers, testimonials, benchmarks or prices. Do not invent them.

## Product Principles

1. A failure comes first. The user must not search for it.
2. Show meaning, not pixels: the component, the expected value, the actual value.
3. No write without a request of the user, and each write has an undo.
4. The tool stays out of the way of the application under test.
5. The tool works where the internet does not.

## Accessibility & Inclusion

- Text contrast 4.5:1 or more; marks, the focus ring and field borders 3:1 or more; in light and dark.
- A status is a mark and a word, never color only.
- Each control works with the keyboard and shows a focus ring.
- Motion only for a change of state; none with reduced motion.
- Light and dark follow the setting of the PC.
- Correct from a window width of 480 px. Phones are not a target.
