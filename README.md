# s.smoker — Swing smoke tester

Record a short scenario on a Swing app, replay it on every build, and fail when the UI state, the
application log, or the EDT misbehaves. Attaches with `-javaagent`, no app code changes; JRE 8+.

```
smoker-core   model (Scenario/Step/Action/Locator/Snapshot), diff, JSON, JUnit-XML + HTML reports — no Swing
smoker-agent  -javaagent: recorder toolbar, semantic player, snapshot taker, log tailer, EDT watchdog   → smoker-agent.jar (shaded)
smoker-ui     web UI (React, Vite): the built files are in smoker-cli.jar below smoker/ui/static   → smoker-ui.jar
smoker-cli    launches the app with the agent, approves goldens, writes reports                           → smoker-cli.jar   (shaded)
smoker-demo   tiny Swing app + scenarios for the self-test
smoker-it     integration test: CLI + agent + demo app, full record-free cycle
```

## Build

```bash
mvn -B package                 # Maven on JDK 17 or later; compiles with --release 8; runs the unit tests
mvn -B verify                  # also runs the integration test in smoker-it (needs a display)
mvn -B verify -Plocale-tr      # all tests in the Turkish locale (tr_TR)
xvfb-run -a mvn -B verify      # Linux without a display
```

Maven needs JDK 17 or later: `frontend-maven-plugin` 2.0.2 needs it.
The Java code keeps source level 8, and the applications run on Java 8.
The tests can use a JRE 8 with `-Djvm`, for example `-Djvm=/path/to/jre8/bin/java`.
Build result: the build ran on JDK 27 (Homebrew) and on JDK 21 (Temurin) on macOS.
On JDK 21 the build ran with `package -DskipTests`; the Java tests did not run there.

The module `smoker-ui` builds the web UI.
The build downloads Node.js v26.13.1 into `smoker-ui/target/node`, runs `npm ci`, and runs `npm run build`.
`npm run build` runs the type check, the lint (Biome, no format rules), the Vitest tests and the Vite build.
`.nvmrc` names the same Node.js version for a shell (`nvm use`) and for the CI.
The build needs the npm package `@biomejs/biome` 2.6.11 and its platform package in Nexus: `@biomejs/cli-win32-x64` on Windows,
`@biomejs/cli-linux-x64` for the GitLab job on the Linux image (not tested). Without the platform package `biome lint` fails, and no jar is built.
The Vitest tests need no network.
Vite writes the files to `smoker-ui/target/classes/smoker/ui/static`.
The shade step copies them to `smoker-cli.jar`. `smoker-agent.jar` has none.
The first build needs the network for Node.js, for npm and for the Maven plugin.
The Maven plugin keeps the Node.js archive in `~/.m2`. After `mvn clean`, a build on macOS unpacked Node.js from `~/.m2` and downloaded nothing (no download line in the log).
`npm ci` then took 1 s and added 102 packages, so npm probably used its own cache. Whether it asked the registry: not known. A first build on a PC without these caches needs the network (not tested).
Two properties set the addresses for a build behind Nexus:

```bash
mvn -B package -Dsmoker.node.downloadRoot=https://nexus.example/repository/nodejs-dist/ \
               -Dsmoker.npm.registry=https://nexus.example/repository/npm-group/
```

The defaults are `https://nodejs.org/dist/` and `https://registry.npmjs.org/`.
Not tested: a build behind Nexus, a build on Linux, a build on JDK 17 (the JDK 17 claim comes from the documentation of the plugin).
Open: one `install-node-and-npm` run failed once on JDK 27 during the work on WP-10. The later builds passed. The cause is not known.
Open: one `mvn clean` failed once on macOS with `Failed to delete .../smoker-ui/target/node/node_modules/npm`. The second run passed. The cause is not known.
npm prints a warning about the install script of `fsevents`; the plugin shows it as `[ERROR]`, and the build still passes.
For UI work: `cd smoker-ui/src/main/frontend && npm run dev` starts the Vite dev server.
It proxies `/api` to `http://127.0.0.1:8765` (start `ui --port 8765` first). The proxy sets the `Host` and `Origin` headers of the target,
because the server refuses the headers of the dev server (see "Protection" in [Web UI](docs/guide/web-ui.md#web-ui)). The proxy passes the token header through:
open the dev page with `?token=<token>` (not tested).
Tested before the token (macOS, WP-10; not repeated with the token): with the Vite dev server on port 5199 and the jar on port 8765, `curl` got 200 for a `GET`, 201 for a session `POST` and 200 for a `PUT`
through the proxy, each with the browser `Origin` `http://localhost:5199`. The same `PUT` sent to the jar directly got 403.

Windows (PowerShell): `mvn -B verify` then run the commands below; no Xvfb needed on a logged-in desktop.

The integration test and the options of the demo application: [docs/integration-test.md](docs/integration-test.md).

## Use

```bash
# 1. record (floating toolbar appears over the app: Record / Pick / Wait for… / Rename / Delete / Save)
#    Save also writes scenarios/orders-create.lint.json: the components without a real name (see "Lint")
java -jar smoker-cli.jar record --agent smoker-agent.jar --app "java -jar myapp.jar" --scenario scenarios/orders-create.json

# 2. run — first run has no goldens → NO_GOLDEN (exit 0 unless --strict)
java -jar smoker-cli.jar run --agent smoker-agent.jar --app "java -jar myapp.jar" --scenarios scenarios/ --out out/ --log logs/app.log

# 3. approve the observed state as golden: writes scenarios/orders-create.golden.json (all steps, or --steps s003,s004)
java -jar smoker-cli.jar approve --run out/orders-create --scenario scenarios/orders-create.json

# 4. run again → PASS / FAIL; out/junit.xml + out/report.html

# 5. many scenarios in one application start, with a simulator and a reset (see "Suite file")
java -jar smoker-cli.jar run --agent smoker-agent.jar --suite suite.json --out out/

# 6. the same, with the files and the runs of one application in a session folder (see "Session folder")
java -jar smoker-cli.jar run --agent smoker-agent.jar --session session/

# 7. record a scenario of a session with no toolbar: the web UI controls the recorder (see "Record folder")
java -jar smoker-cli.jar record --agent smoker-agent.jar --session session/ --scenario orders-create [--new] [--build <folder>]

# 8. the same conditions on each PC: locale, time zone, look and feel, window size (see "Stable conditions")
java -jar smoker-cli.jar run --agent smoker-agent.jar --app "java -jar myapp.jar" --scenarios scenarios/ --out out/ --locale en-US --timeZone UTC --windowSize 1280x800
```

`--app` is the full command line. Where the agent option goes, and the quotes on Windows: ["Command line"](docs/guide/running.md#command-line).

## Reference

The reference is in `docs/guide/`. A text that names a section of this README means the section in this table, or a term in the guide.

| Guide | Sections |
|---|---|
| [Run scenarios from the command line](docs/guide/running.md) | [Command line](docs/guide/running.md#command-line) · [Agent configuration file](docs/guide/running.md#agent-configuration-file--javaagentsmoker-agentjarconfigfile) · [Stable conditions](docs/guide/running.md#stable-conditions) · [Stop of the application](docs/guide/running.md#stop-of-the-application) · [Suite file](docs/guide/running.md#suite-file) · [Log rules](docs/guide/running.md#log-rules) · [Statuses](docs/guide/running.md#statuses) · [A replay acts on the application](docs/guide/running.md#a-replay-acts-on-the-application) · [Paths with characters outside ASCII](docs/guide/running.md#paths-with-characters-outside-ascii-f-36-r-86-r-87) · [Remote desktop](docs/guide/running.md#remote-desktop) |
| [Scenario files, locators and lint](docs/guide/scenarios.md) | [Scenario file](docs/guide/scenarios.md#scenario-file) · [Wait for a condition](docs/guide/scenarios.md#wait-for-a-condition) · [Locators](docs/guide/scenarios.md#locators) · [Automatic names](docs/guide/scenarios.md#automatic-names) · [Lint](docs/guide/scenarios.md#lint) · [Lint of a session](docs/guide/scenarios.md#lint-of-a-session) · [Lint baseline](docs/guide/scenarios.md#lint-baseline) · [Lint without a run](docs/guide/scenarios.md#lint-without-a-run) |
| [Record a scenario](docs/guide/recording.md) | [Recorder toolbar](docs/guide/recording.md#recorder-toolbar) · [Recorder notes](docs/guide/recording.md#recorder-notes) · [Record folder](docs/guide/recording.md#record-folder) |
| [Session folders, the shared machine and pipelines](docs/guide/sessions-and-ci.md) | [Session folder](docs/guide/sessions-and-ci.md#session-folder) · [Run of some scenarios](docs/guide/sessions-and-ci.md#run-of-some-scenarios-f-38-r-91) · [Stop of a session run](docs/guide/sessions-and-ci.md#stop-of-a-session-run) · [Shared machine](docs/guide/sessions-and-ci.md#shared-machine-wp-14-r-73-to-r-77) · [Build folder](docs/guide/sessions-and-ci.md#build-folder-wp-14-r-75) · [Origin](docs/guide/sessions-and-ci.md#origin-wp-14-r-76) · [Result copy for a job](docs/guide/sessions-and-ci.md#result-copy-for-a-job-wp-14-r-77) · [Matrix report](docs/guide/sessions-and-ci.md#matrix-report) · [History](docs/guide/sessions-and-ci.md#history) · [Release guard](docs/guide/sessions-and-ci.md#release-guard) |
| [Web UI](docs/guide/web-ui.md) | [Web UI](docs/guide/web-ui.md#web-ui) · [Run from the UI](docs/guide/web-ui.md#run-from-the-ui) · [Running application from the UI](docs/guide/web-ui.md#running-application-from-the-ui) · [Record from the UI](docs/guide/web-ui.md#record-from-the-ui) · [Approve from the UI](docs/guide/web-ui.md#approve-from-the-ui) · [Baseline and undo from the UI](docs/guide/web-ui.md#baseline-and-undo-from-the-ui) · [Editor requests](docs/guide/web-ui.md#editor-requests) · [Baseline in the UI](docs/guide/web-ui.md#baseline-in-the-ui) · [Undo](docs/guide/web-ui.md#undo) · [Ignore one attribute from the UI](docs/guide/web-ui.md#ignore-one-attribute-from-the-ui) · [Scenario management from the UI](docs/guide/web-ui.md#scenario-management-from-the-ui-f-38-r-88-r-91-r-92) · [Approve in the UI](docs/guide/web-ui.md#approve-in-the-ui) · [Scenario editor](docs/guide/web-ui.md#scenario-editor) · [Recording page](docs/guide/web-ui.md#recording-page) · [Live state of a run](docs/guide/web-ui.md#live-state-of-a-run) · [Live page of a run](docs/guide/web-ui.md#live-page-of-a-run) · [Static files and the server](docs/guide/web-ui.md#static-files-and-the-server) · [Frame of each page](docs/guide/web-ui.md#frame-of-each-page) · [Run workbench](docs/guide/web-ui.md#run-workbench) · [Shared machine on the pages](docs/guide/web-ui.md#shared-machine-on-the-pages) · [Session workplace](docs/guide/web-ui.md#session-workplace) · [Scenario workbench](docs/guide/web-ui.md#scenario-workbench) · [Differences from the design](docs/guide/web-ui.md#differences-from-the-design) · [Pages](docs/guide/web-ui.md#pages) · [Data of a run in progress](docs/guide/web-ui.md#data-of-a-run-in-progress) |
| [Running application](docs/guide/running-application.md) | [Running application](docs/guide/running-application.md#running-application-wp-15-r-80-to-r-85) · [Run in the running application](docs/guide/running-application.md#run-in-the-running-application-wp-15-r-82-r-84) · [Record in the running application](docs/guide/running-application.md#record-in-the-running-application-wp-15-r-82) |

## Failure triage (experiment, WP-17)

`smoker-triage/` is a separate TypeScript tool. It reads one finished run and proposes a class for each failed scenario
(`REAL_BUG`, `FLAKY`, `GOLDEN_OUTDATED`, `ENVIRONMENT`, `UNCLEAR`) with evidence that the tool finds again in a file.
It uses the Claude Agent SDK. It is not in the Maven build, not in the two jars and not in the Windows workflow.
It only reads the session folder and the source folder, and writes under `--out` (seen in the home round of 2026-12-14).

```bash
cd smoker-triage && npm ci && npm test
node dist/cli.js triage --run <session>/runs/<id> --source <checkout> --out <folder> --model <id>
```

Built: the code, 8 demo cases (`c01` to `c08`) and 192 Vitest tests (run on macOS; on Windows 191 pass and 1 is skipped). Real calls on Windows passed (2026-12-16). Not tested: the gateway, Nexus. Procedure of the work round: `docs/wp-17-work-check.md`.
The whole environment of the caller goes to the SDK child process. Before the first model call the tool writes `triage: model endpoint: ...`:
without `ANTHROPIC_BASE_URL` the call goes to the public API. `--max-cost` (default 1.00 USD) limits each call.
Home round 2026-12-14 (`claude-sonnet-5-5`, subscription login): `single` 8 of 8 cases right, `agent` 8 of 8; no `REAL_BUG` as `GOLDEN_OUTDATED`; verified evidence 94.4 % (single) and 93.3 % (agent). Report: `docs/wp-17-triage-experiment-report.md`. Use, options, environment variables and the Nexus package list: `smoker-triage/README.md`.

## CI

See `.gitlab-ci.yml`. It builds on a JDK 21 image (`maven:3.9-eclipse-temurin-21`; the image name in the Nexus Docker proxy is not tested) and passes the two Nexus properties of the build. Linux runners: `xvfb-run -a`. Windows runners: run the GitLab runner as a
logged-in-user process. A service in Session 0 is not tested. Semantic replay works without focus.

For development, `.github/workflows/windows.yml` runs two Windows builds on GitHub-hosted runners: `default` (JDK 21) and
`locale-tr-jre8` (tests on JRE 8 in `tr_TR`). They run for each pull request and for each push to a branch `hosted-check/**`.
A push to `master`, and a change only to Markdown files, `docs/**`, `.impeccable/**`, `.claude/**`, `smoker-triage/**` or
`.github/workflows/checks.yml`, run no build (decision 12).
`.github/workflows/checks.yml` runs on Ubuntu for each pull request: the type check, the lint and the tests of `smoker-triage`,
and `scripts/check_docs.py`.
`.gitattributes` gives LF line ends in the work tree on each OS (CRLF only for `*.bat`).
Git does not write the files of a clone again when the attributes change: on a Windows clone made before, run
`git rm -r -q --cached .` and `git reset --hard` in a clean work tree, or clone again.
A new test file that needs CRLF must have the attribute `-text`.

Do not add a self-hosted runner while the repository is public: a pull request can run any code on it.
