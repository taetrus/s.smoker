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
`npm run build` runs the type check, the Vitest tests and the Vite build.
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
Not tested: a build behind Nexus, a build on Windows, a build on Linux, a build on JDK 17 (the JDK 17 claim comes from the documentation of the plugin).
Open: one `install-node-and-npm` run failed once on JDK 27 during the work on WP-10. The later builds passed. The cause is not known.
Open: one `mvn clean` failed once on macOS with `Failed to delete .../smoker-ui/target/node/node_modules/npm`. The second run passed. The cause is not known.
npm prints a warning about the install script of `fsevents`; the plugin shows it as `[ERROR]`, and the build still passes.
For UI work: `cd smoker-ui/src/main/frontend && npm run dev` starts the Vite dev server.
It proxies `/api` to `http://127.0.0.1:8765` (start `ui --port 8765` first). The proxy sets the `Host` and `Origin` headers of the target,
because the server refuses the headers of the dev server (see "Protection"). The proxy passes the token header through:
open the dev page with `?token=<token>` (not tested).
Tested before the token (macOS, WP-10; not repeated with the token): with the Vite dev server on port 5199 and the jar on port 8765, `curl` got 200 for a `GET`, 201 for a session `POST` and 200 for a `PUT`
through the proxy, each with the browser `Origin` `http://localhost:5199`. The same `PUT` sent to the jar directly got 403.

The integration test runs `run`, `approve`, `run`, `run` on `smoker-demo/scenarios` and `run` on
`smoker-demo/scenarios-failing`. It expects NO_GOLDEN, PASS, FAIL with `CHANGED …#demo.lang`, ERROR for `empty-name` and HANG.
`empty-name` gives FAIL for s001 (a log hit) and ERROR for s002 (the action throws an exception).
It also adds a step, removes a step and approves one step, and checks the golden file after each change.
It copies the scenarios to `smoker-it/target/it-work` and does not change the files in the repository.
The CLI and the demo application use the JVM and the locale of the test.
The demo application has two system properties for the log analysis (WP-04).
`-Ddemo.logPanel=true` shows a "Log" panel with the buttons `demo.logTrace`, `demo.logInfoError`, `demo.printTrace` and `demo.exit`.
The panel is off by default, so the goldens of the other scenarios do not change.
`-Ddemo.equinoxError=true` prints an Equinox start error to `System.out` before the UI is built.
`smoker-demo/scenarios-log/` holds `log.json` and `exit.json`. Both need `-Ddemo.logPanel=true`.
`-Ddemo.recorderPanel=true` shows a panel on the east side with a tree (`demo.tree`), an editable table (`demo.items`),
two popup menus and a spinner (`demo.count`) for the recorder scenarios (WP-06). The panel is off by default.
`smoker-demo/scenarios-recorder/recorder.json` (9 steps in three groups) and `smoker-demo/scenarios-failing-recorder/bad-cell.json`
need this option. The integration test checks R-20a with them: NO_GOLDEN, then PASS, a changed value gives FAIL,
and a value that the cell editor refuses gives ERROR.
`-Ddemo.localePanel=true` shows a label `demo.localeText` on the west side (WP-07, R-34). It shows a fixed instant and
the number 1234567 in the default locale and time zone. For `en-US` and `UTC` the text is `1 January 1970 14:00  1,234,567`.
The panel is off by default. `smoker-demo/scenarios-locale/locale.json` and its golden need this option and the run options
`--locale en-US --timeZone UTC`. The integration test checks that the run passes on a PC with the locale `tr_TR` and
the time zone `Europe/Istanbul`, and that the same run without the two options fails.
`-Ddemo.holdLock=<file>` (WP-11) makes the JVM open the file and hold an exclusive lock on it until the JVM ends. Nothing releases the lock before that.
Another process sees with `tryLock` that the application lives. `-Ddemo.queryDelayMs=<ms>` sets the delay of the answer to `Query` (default 3000).
`-Ddemo.inputFile=<file>` (WP-13) starts a reader thread. It reads the file every 100 ms and acts only on complete lines (UTF-8, tab-separated).
`click<TAB><name>` posts mouse pressed, released and clicked events to the window of the showing component with this name, at the center of the component.
Swing gives them to the component under that point, as for a real click: a visible glass pane (the select mode of `Wait for…`) gets them first.
`type<TAB><name><TAB><text>` gives the component, on the EDT, focus gained, then key pressed, typed and released for each character, then focus lost.
These events go through `KeyboardFocusManager.redispatchEvent`: they reach the component and the recorder without the keyboard focus of the OS.
A JVM that a background process started (Maven under Rex, a hosted runner job) does not always get that focus, not even after a real click (Windows CI, 2026-12-03).
So the integration test does not prove the OS focus path of typing; check X-17 of `docs/wp-13-windows-check.md` covers it with real input.
A click goes to the system event queue, so the recorder sees it as user input. Each line done prints `[demo] input: <line> done`; an unknown name prints `[demo] input: <line> no component <name>`.
The text cannot contain a tab. A malformed line prints `[demo] input: <line> unknown line`. A name that is not found is searched for 2 s before the message. `done` means the events are posted, not handled: a test waits for the visible effect.
The integration test checks these results:
a JUL error with a 40-line stack trace gives one hit in s001 (`log.json`);
`Error count 0 of 3` and `Exception handler ready` give no hit;
`printStackTrace` gives one `stderr` hit;
`System.exit(7)` in a step gives ERROR with `during step s001` and exit code 1 of the CLI (`exit.json`);
the Equinox error gives FAIL of the step `startup` with 4 `stdout` hits and no run of s001;
`approve` without `run-result.json` gives exit code 2.
Without a display the integration test fails, and `LocatorsWindowTest` is skipped.

Windows (PowerShell): `mvn -B verify` then run the commands below; no Xvfb needed on a logged-in desktop.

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

`--app` is the full command line. The agent option is inserted after the first word, or where you put the
token `{agent}`. Equinox product: `--app "myapp.exe -vmargs {agent}"`.
A fixed `-javaagent:...=config=<file>` line in `eclipse.ini` does not operate with `run`: each application start
has its own configuration file. Use that line only for a hand-made start (see "Agent configuration file").

Windows: if a path in `--app` contains spaces, put the path in double quotes and write each inner quote as `\"`.
If you do not, Windows splits the `--app` value into many arguments.

```powershell
# Windows PowerShell 5.1: enclose the --app value in single quotes
java -jar smoker-cli.jar run --agent smoker-agent.jar --app '\"C:\Program Files\Java\bin\java.exe\" -jar myapp.jar' --scenarios scenarios --out out
```

```bat
rem cmd.exe: enclose the --app value in double quotes
java -jar smoker-cli.jar run --agent smoker-agent.jar --app "\"C:\Program Files\Java\bin\java.exe\" -jar myapp.jar" --scenarios scenarios --out out
```

A path without spaces needs no quotes. This is the easier procedure.

The CLI writes the console output of the application to `<scenario>.record.log` (record) and to `app-output.log`
(run). The application writes this output in its console charset, not in UTF-8: Cp1252 on a Windows with English
or German settings, Cp1254 on a Turkish Windows. The CLI copies the bytes and does not convert them.
The `[smoker]` lines of the agent are ASCII, except for texts of the application, for example a label text.
Scenario, golden and `run-result.json` files are always UTF-8.

The agent writes `run-result.json` before startup, before each action and at the end. Until the end, `finishedAt`
is 0 and `currentStep` names the step that runs (`startup` included). When the application calls `System.exit`
before the end, a shutdown hook writes the file with status ERROR, the error
`the application exited during step <id>` and the log hits of that step.

The CLI deletes an old `run-result.json` before it starts the application. After the run it reads the file:

- The file has `finishedAt` 0: the application stopped before the end. The CLI sets the status ERROR and the error
  `the application stopped during step <id>; exit code <n>`. If the CLI killed the application at the time limit,
  the status is HANG and the error ends with `killed after <ms> ms`.
- The file comes from the exit hook: the CLI adds `; exit code <n>` to the error.
- There is no file: ERROR `no run-result.json produced; app exit code <n>`, or HANG after a kill.

`run` passes `--log`, `--screenshots`, `--failRegex`, `--allowRegex`, `--logPattern`, `--failLevel`, `--logCharset`,
`--stopTimeoutMs`, `--stopOnFail`, `--label`, `--locale`, `--timeZone`, `--lookAndFeel` and `--windowSize` to the agent. `record` passes
`--log`, `--logPattern`, `--failLevel`, `--logCharset`, `--locale`, `--timeZone`, `--lookAndFeel` and `--windowSize`.
`--log a.log,b.log` becomes `log.1` and `log.2`.
`run` writes the agent configuration file `<out>/agent-<k>.cfg` for scenario *k*. `record` writes a temporary file; `record --session` writes `record/agent.cfg`.

`approve` without a `run-result.json` in the `--run` folder prints `approve: no run-result.json in <dir>` and exits with 2.

### Agent configuration file (`-javaagent:smoker-agent.jar=config=<file>`)

The only agent argument is `config=<file>`. Everything after `config=` is the path, so the path can contain `;`,
spaces and `=`. The old form `mode=play;scenario=...` stops the application with exit code 2 and the line
`[smoker] fatal: use config=<file> (see README)`. A hand-made `-javaagent` option needs `config=<file>`.
The CLI writes this file for you.

The agent also takes `configEncoded=<encoded path>` (F-36). The encoded path is the path in UTF-8 bytes. A byte
that is not a plain ASCII character, and `%`, become `%` and two upper-case hex digits. For example,
`C:\Users\Çağrı\.smoker` becomes `C:\Users\%C3%87a%C4%9Fr%C4%B1\.smoker`. A path without such a character
stays as it is. This form passes each code page of a command line. A wrong form stops the application with exit code 2 and the
line `[smoker] fatal: configEncoded: not in the encoded form: <text>`. `config=<file>` is not decoded: a `%` in it stays a `%`.

Format rules:

- One `key=value` per line. UTF-8. A BOM at the start is allowed.
- The first `=` ends the key. The agent trims key and value.
- An empty line and a line that starts with `#` have no meaning.
- A value has no escape rules. A backslash, `;` and `=` stay as they are.
- A line without `=` and a key that occurs two times are errors.
- An unknown key is an error: `unknown key '<key>' in <file>`.
- Numbered keys (`scenario.N`, `log.N`, `resetCommand.N`) start at 1 and have no gap:
  `missing key 'scenario.2' in <file>`. `resetTimeoutS.N` needs `resetCommand.N`.

| key | values | default |
|---|---|---|
| `mode` | `play` / `record` / `idle` / `leave` / `stop`. The last three are calls to a running application (WP-15): `idle` takes the application lock and waits, `leave` releases it, `stop` stops the application in the three stages. Tested in the unit tests of `smoker-agent` and in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product`, a native launcher, a Java 21 application | play |
| `scenario.1`, `scenario.2`, ... | scenario JSON (play: input, record: output); `scenario.1` is required for `play` and `record` only | required |
| `out` | root folder of the results; the agent writes the result of a scenario to `<out>/<scenario file name without extension>/` (run-result.json, screenshots) | smoker-out |
| `log.1`, `log.2`, ... | one log file to tail for each key (Logback/Log4j output) | — |
| `logPattern` | Logback pattern of the log lines (the text of `<pattern>` in `logback.xml`) | `%d{HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n` |
| `failLevel` | `TRACE` / `DEBUG` / `INFO` / `WARN` / `ERROR`; a Logback event at this level or higher fails the step | ERROR |
| `failRegex` | regex for plain events (not Logback, not Equinox); a match on the first line fails the step | `\b(ERROR\|SEVERE\|FATAL)\b` |
| `allowRegex` | regex on the full text of an event; a matching event is never a hit | — |
| `logCharset` | charset of the log files | the platform charset (Cp1252 on a Windows with English settings) |
| `screenshots` | `evidence` / `off` | evidence |
| `edtHangMs` | EDT blocked longer than this → HANG + thread dump | 5000 |
| `exitWhenDone` | play: stop the application after writing results | true |
| `resetCommand.1`, `resetCommand.2`, ... | command that resets the application state between two scenarios (see "Suite file") | — |
| `resetTimeoutS.N` | time limit of `resetCommand.N` in seconds | 60 |
| `resetScenario` | scenario that the agent replays between two scenarios, without a snapshot (see "Suite file") | — |
| `stopTimeoutMs` | time to wait after each stage of the stop of the application, in ms (see "Stop of the application") | 10000 |
| `aliveFile` | file that the CLI touches each second; the agent stops the application when the file is older than 10 s (see "Suite file") | — |
| `stopFile` | path of a stop file. When the file exists, the agent ends the scenario after the step in work (status ERROR, error `run stopped by the user`), runs no other scenario, and stops the application in the three stages. A `WAIT_FOR` step in work ends at its next poll and is not a step of the result. The agent prints `[smoker] stop request; stopping the application` one time. A file that cannot be looked at is no request. Without the key, nothing changes. The CLI sets the key for a session run only (see "Stop of a session run"). Tested in the unit tests, and on macOS in a `run --session` with the demo application. In record mode with `controlDir`, the file stops the recording too: the agent prints the same line, writes `phase` `stopping` to `events.jsonl` and stops the application in the three stages. Tested in the unit tests of `smoker-agent` only. | — |
| `controlDir` | only with `mode=record`: the folder of `commands.jsonl` and `events.jsonl`. With this key the recorder shows no toolbar. The web UI sends commands and reads events through these files. The agent sends `alive` each 2 s. The key with `mode=play` gives the error `controlDir needs mode=record`. Tested in the unit tests of `smoker-agent` only | — |
| `stopOnFail` | `true`: no step of a scenario runs after a `FAIL` step (see "A replay acts on the application") | false |
| `label` | label of the job; the agent writes it to the field `label` of `run-result.json` (see "Matrix report") | — |
| `locale` | default locale of the application: a language tag, `en-US` or `en_US` (see "Stable conditions") | the locale of the PC |
| `timeZone` | default time zone of the application: a time zone ID, `UTC` or `Europe/Istanbul` | the time zone of the PC |
| `lookAndFeel` | look and feel: a class name, `system` or `crossplatform` | the default of the JRE |
| `windowSize` | size of the main window in pixels: `<width>x<height>`, `1280x800` | the size that the application sets |
| `appLock` | with `mode=idle`: the file of the application lock. The agent holds an exclusive lock on it while it is connected. Required for `idle` (`missing key 'appLock'`). WP-15; tested in the unit tests and in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product` | — |
| `ack` | the answer file of a call. The agent writes `<ack>.tmp` and moves it to `<ack>`: `ok`, `state` (`idle` or `job`), `agentId`, `java`, `pid` and, with `ok` false, `error`. WP-15; tested in the unit tests and in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product` | — |
| `agentId` | the identity of the agent jar of the caller: 64 characters `0-9a-f`. The agent keeps the first one. A call `idle`, `play` or `record` with another one gets `ok` false and `the application has another version of the agent. End the application and start it again.` `leave` and `stop` pass with each one. WP-15; tested in the unit tests and in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product` | — |
| `stay` | `true`, with `mode=play` or `mode=record` (and `controlDir` for `record`): a job in the running application. With `mode=play` the job is built: the agent waits for a main window, runs the reset step (no `startup` step), keeps the JVM, removes what the job installed and goes idle again. `exitWhenDone` has no effect. `locale`, `timeZone` and `lookAndFeel` give a warning `<key>: not applied, the application was already up`; `windowSize` applies at each job. With `mode=record` the agent waits for a main window, runs the reset step, sends `phase` `resetting` and then `ready` or `failed`, and the stop file ends the recording, not the JVM (see "Record folder"). Tested: `StayPlayTest`, `StayRecordTest` (macOS). | false |
| `endFile` | with `stay`: the file that the agent makes (empty) when the job has ended and the agent is idle again. Built for `mode=play` (`StayPlayTest`) and `mode=record` (`StayRecordTest`) | — |

An unknown `failLevel`, an unknown `logCharset`, an unsupported part of `logPattern`, a wrong value of `stopOnFail`, `locale`,
`timeZone`, `lookAndFeel` or `windowSize`, or a wrong key stops the application at start with exit code 2.
System.err then has one line `[smoker] fatal: <message>`. `run` then gives ERROR for the scenario.

### Stable conditions

The keys `locale`, `timeZone`, `lookAndFeel` and `windowSize` make a run independent of the settings of the PC.
They apply in play mode and in record mode: a recording and its replays have the same conditions.
`run` and `record` have the options `--locale`, `--timeZone`, `--lookAndFeel` and `--windowSize`. The suite file
has the same keys in `agentConfig`.

```
java -jar smoker-cli.jar run --agent smoker-agent.jar --app "java -jar myapp.jar" --scenarios scenarios/ --out out/ --locale en-US --timeZone UTC --lookAndFeel crossplatform --windowSize 1280x800
```

| key | example | the agent does |
|---|---|---|
| `locale` | `en-US`, `en_US`, `tr-TR`, `tr` | `Locale.setDefault`, and the system properties `user.language`, `user.country` and `user.variant`. A locale without a country (or variant) removes `user.country` (or `user.variant`) |
| `timeZone` | `UTC`, `Europe/Istanbul` | `TimeZone.setDefault`, and the system property `user.timezone` |
| `lookAndFeel` | `system`, `crossplatform`, `javax.swing.plaf.nimbus.NimbusLookAndFeel` | sets the system property `swing.defaultlaf` |
| `windowSize` | `1280x800` | sets the size of the main window |

- The agent sets `locale`, `timeZone` and `lookAndFeel` before the `main` method of the application starts.
  The agent log has one line for each key, for example `[smoker] locale=en-US`.
- `system` becomes the system look and feel of the operating system (Windows, Aqua on macOS, else Metal).
  `crossplatform` becomes `javax.swing.plaf.metal.MetalLookAndFeel`.
- `windowSize`: when the main window shows, the agent sets the first main window to the normal state if it is
  maximized, and sets its size. The location does not change. The agent does this one time for each application
  start, before the first step (play) or before the recorder starts (record).
  The first main window is the first frame that shows. On `p2.product` it is a small clock frame, not the chatbot
  window, so `windowSize` changes the clock frame (`docs/wp-07-windows-report.md`).
- The application can replace a value: Equinox sets the locale from `-nl`, an application sets its own look and
  feel, a window has a minimum size. The agent does not force a value. On `p2.product` with `-nl tr_TR` and the key
  `locale` `en-US`, the result has the locale `tr-TR` and a warning (`docs/wp-07-windows-report.md`). Remove `-nl`
  from the application command, or give it the same value as `locale`. At the start of each scenario the agent
  writes the actual values to the fields `locale`, `timeZone`, `lookAndFeel` and `windowSize` of `run-result.json`.
  For each configured key with a different actual value, the result gets a warning in the field `warnings`, for
  example `locale is tr-TR, not the configured en-US`. The status does not change. `run` prints each warning as
  `warning: <text>` below the status. `report.html` shows each warning below the heading of the scenario.
- The CLI checks `locale` and `windowSize` before the application starts: a wrong value gives
  `run: <message>` or `record: <message>` and exit code 2. A `locale` value must be a full language tag with a
  language of 2 or 3 letters: `en-USA`, `en--US`, `english` and `--locale` without a value give exit code 2.
  The agent uses the same rule for the key `locale` of its configuration file. The CLI does not check `timeZone` and `lookAndFeel`: the
  JRE of the application can know other time zones and classes than the JRE of the CLI. The agent checks them.
- Limit: JRE 8 and JRE 21 format some dates and numbers differently for the same locale. From Java 9 the JRE uses
  the CLDR locale data by default. The `locale` key does not remove this difference. There are two remedies:
  1. Add an ignore rule for the component that shows the date or the number (see "Scenario file").
  2. Add `-Djava.locale.providers=COMPAT` to the test start of the product (JRE 21 then uses the older locale data; not tested).
  The agent does not set this property: the JRE can read it before the agent starts.

### Stop of the application

When `exitWhenDone` is true, the agent stops the application after it writes the result. The stop has three stages.
After stages 1 and 2, the agent waits at most `stopTimeoutMs`.

1. The agent sends `WINDOW_CLOSING` to each main frame. The application can close itself and release its resources.
   When no main frame shows any more, the agent goes to stage 2 at once: an Equinox product can close its windows
   and keep the JVM alive. A frame that stays open (for example behind a "Save changes?" dialog) makes the agent wait
   `stopTimeoutMs`. The agent skips this stage when the status is HANG: the EDT is blocked.
2. The agent stops the OSGi system bundle by reflection. It finds the bundle before stage 1, through the class loaders
   of the windows, and else through `EclipseStarter`. Without an OSGi framework, it goes to stage 3 at once.
3. The agent calls `System.exit(code)`. The code is 0 for PASS and NO_GOLDEN, and 1 for all other statuses.
   A thread `smoker-halt` calls `Runtime.halt(code)` after `stopTimeoutMs`, when `System.exit` does not return.

The agent writes one line `[smoker] stop: ...` for each stage to the console. The stop does not change the result file:
the agent writes it before stage 1. When the application exits itself in stage 1, the exit code is the code of the application.

### Session folder

A session folder holds all data of one application under test (WP-10, R-50). `run --session <folder>` keeps each run in its own folder (R-51).

```
<session>/
  session.json         name of the session and the settings of the UI
  suite.json           the suite file (see "Suite file")
  scenarios/           scenario files with their golden and lint files (the suite file decides)
  lint-baseline.json   optional
  runs/<run-id>/       the result folder of one run
  record/              the files of the last recording (WP-13, see "Record folder"); it has its own .gitignore
```

`session.json`:

```json
{ "schemaVersion": 1, "name": "p2.product", "suite": "suite.json", "keepRuns": 20, "lintBaseline": "lint-baseline.json" }
```

| field | meaning | default |
|---|---|---|
| `schemaVersion` | must be 1 | required |
| `name` | the name of the session | required |
| `suite` | path of the suite file, relative to the session folder | `suite.json` |
| `keepRuns` | number of run folders to keep; 0 keeps all | 20 |
| `lintBaseline` | path of the baseline file, relative to the session folder | `lint-baseline.json` |

An unknown field is an error. An error text starts with `session: `, and the exit code is 2.

The web UI writes files of a session only when the user asks for it (WP-12): a scenario file (`Save` of the editor), its golden file (`Approve`, `Save`) and the baseline file (`Write baseline`).
The `Save` of a recording (WP-13) writes the scenario file, its golden file and its lint file.
`Skip this scenario` writes the scenario file; `Delete…`, `Rename…` and `Duplicate…` write the files of one scenario and the suite file (F-38, see "Scenario management from the UI").
It writes nothing while a run of the session is in progress. While a recording of the session is in progress, it writes only the `Save` of that recording. Before each write, it copies the old bytes to the undo store in the home folder of `ui` (`<home>/undo/`), not into the session folder (section "Undo").

`run --session <folder> --agent <agent jar> [--run-id <id>] [--strict] [--timeout <s>] [--label <text>] [--home <folder>] [--wait <s>] [--build <folder>] [--origin <text>] [--copy-to <folder>] [--running] [--only <key>,<key>]` works in six steps (`--running`: see "Run in the running application"; `--only`: see "Run of some scenarios"):

1. It reads `session.json`.
2. It takes the machine lock (WP-14, R-73), after it checked the options, the suite file and the build (see "Build folder"), and before it makes the run id.
   The lock is the exclusive lock on `<home>/machine.lock`. The home folder is `--home`, else `<user home>/.smoker`, the default of `ui --home`.
   The command makes the home folder when it does not exist. When it cannot make the folder or take the lock for another reason than a busy machine, the exit code is 2 (`run: cannot take the machine lock in <path>: <reason>`, without the name of the Java exception).
   A `--home` or `--copy-to` text that is not a path (on Windows for example `C:\out dir"`) gives exit code 2 (`run: --home is not a path: <text>`, `run: --copy-to is not a path: <text>`), not a stack trace.
   The lock keeps one application at a time on the machine. The tool holds it to the end of the process, and the operating system frees it at the end of the process, also after a kill.
   The command tries the lock for 2000 ms. When another process still holds it, the command prints `run: the machine is busy` and the exit code is 3.
   It makes no run folder and starts no application and no `before` command. A folder `runs/<id>` that exists before the call (`--run-id`) stays as it is.
   The suite file is read again after the lock, so a change during a wait counts.
3. It makes the run id. (The check of the form of `--run-id` comes before the lock: a wrong id gives exit code 2 also when the machine is busy.) The default id is the UTC time as `yyyyMMdd-HHmmss`. When `runs/<id>` exists, it adds `-2`, `-3` and so on.
   With `--run-id <id>`, it uses that id. The id must have the form of a run id, else the exit code is 2 (`run: --run-id is not a run id: <text>`).
   When `runs/<id>` has a `job-result.json`, the exit code is 2 (`run: the run <id> exists`). A folder without it is used again.
   The folder `runs/<id>` can exist before the call. When `runs/<id>` is not a plain folder, the exit code is 2 (`run: runs/<id> is not a folder`).
   `run --run-id` without `--session` gives exit code 2.
   A scenario of the suite (or the reset scenario) whose name is `run.lock`, `stop-request`, `job-progress.json` or `cli-output.log`, in any case,
   gives exit code 2 (`run: the scenario name <name> is reserved`) before the tool makes a folder.
   The tool checks the options and the suite file before it makes a folder, so a wrong option or suite file leaves no new folder.
4. It makes the folder `runs/<id>` when it does not exist, and takes an exclusive lock on `runs/<id>/run.lock`.
   It waits at most 2000 ms for the lock. When another run holds it, the exit code is 2 (`run: the run <id> is in use`).
   The file `run.lock` marks a run in progress: another process tests the lock to see this. The file stays after the run.
   The exception: when the call made the folder and the folder has no other file at the end (the run did not start), the tool deletes the lock file and the folder.
   It first tries this while it holds the lock. If that delete fails (on Windows it can fail while the file is open; not tested), it tries again after the release.
5. It runs `run --suite <suite> --out <session>/runs/<id>`. Output, verdicts and exit code are those of `run --suite`.
   Two points are different: a stop request can end the run, and the tool writes a progress file (see below).
6. It deletes the oldest run folders in `runs/` until `keepRuns` of them remain. The folder of the run that just ended stays and counts as one of them.
   This step runs only when `runs/<id>/job-result.json` exists. A suite file that the tool cannot read gives exit code 2 and deletes nothing.
   A run in progress (a held `run.lock`) is not deleted. The tool releases the lock after this step, also when the run fails with an exception.
   A run folder is a plain subfolder whose name is the UTC time `yyyyMMdd-HHmmss`, with an optional `-2`, `-3` and so on.
   The tool does not delete and does not count a folder with another name, a file or a link. The run list of the UI shows all plain subfolders.
   They count in name sequence. The tool does not follow a symbolic link, and it is meant to skip a Windows junction (not tested). A delete error prints a `run:` warning and does not change the exit code.
   The tool releases the machine lock last.

`--wait <s>` makes the command wait for the machine (WP-14, R-74). `<s>` is a whole number from 0 to 86400, else the exit code is 2
(`run: --wait must be a whole number of seconds from 0 to 86400`). `--wait 0` is the same as no `--wait`.
`--wait` and `--home` need `--session` (`run: --wait needs --session`). `--wait` with `--run-id` gives exit code 2 (`run: --run-id cannot be used with --wait`): the run id of a job that waited comes after the lock.
The four steps:

1. The command tries the machine lock for 2000 ms. When it gets the lock, it runs as without `--wait`.
2. When the lock is still held and `<s>` is more than 2, the command prints `run: the machine is busy; waiting at most <s> s`. It writes its wait files in `<home>/wait/` and tries the lock two times each second.
3. When it gets the lock, it deletes its wait files, prints `run: the machine is free after <n> s` and runs.
4. When the limit passes, it deletes its wait files, prints `run: the machine is busy` and the exit code is 3. The limit counts from the start of the command. A limit of 2 s or less ends after the 2000 ms of step 1.

The waiters have no order: the first one that tries after the release gets the lock. The limits `--timeout` and `stepTimeoutMs` do not count the wait.
A cancel of the job ends the process, and its wait files stay until the next `run --session` that gets the lock deletes them (a pair whose lock is free).

Exit codes of `run --session`:

| code | meaning |
|---|---|
| 0 | each scenario is PASS (or the rules of `--strict`) |
| 1 | a scenario failed, or the run was stopped |
| 2 | a wrong argument, a wrong file, a failed command of the suite, a failed copy (`--copy-to`) |
| 3 | the machine was busy: no application and no command started |

Tested (macOS, unit tests of `MainTest`): the exit codes 2 and 3 above, no run folder after exit code 3, the run id made after the wait, a suite that breaks during the wait, and a free lock after a run.
The runner and `ui` must operate as one user with one home folder: another `--home` is another lock (not tested).
The pages show a job that waits (see "Shared machine on the pages"). The server starts its children with `--home` of `ui`, so a run and a recording from the UI take the machine lock in the home folder of `ui` (tested in `UiRunsTest` and `UiRecordTest` with a fake child; not tested with a real child on another PC).

To approve a scenario of a session run, give `approve` the scenario folder in the run folder and the scenario file of the session:

```
java -jar smoker-cli.jar approve --run "<session>/runs/20261130-002545/short" --scenario "<session>/scenarios/short.json"
```

Tested (macOS, 2026-11-30): with a session of the demo application (`smoker-demo/suite/short.json`), `run --session` gave `NO_GOLDEN`, and the command above
gave `approved 2 step(s)` and wrote `scenarios/short.golden.json`.

Progress file (WP-11, R-55). While a session run is in progress, `runs/<id>/job-progress.json` holds the verdicts so far.
The file has the form of `job-result.json`. The tool writes it through a temporary file and a move, after each application start ends, and when it gives up.
It holds the verdict of an application that the tool stopped at a time limit (HANG). A scenario that waits for its retry has no entry.
The tool deletes the file after it wrote `job-result.json`. It also replaces an old file of a hard-ended run with the same id, before the first command, by a first file (WP-14, R-76): it has the fields `origin` and `build` (when the run has them) and no scenario. The server reads the origin and the build of a run from that file (reading such a file in `SessionLive`: from the code, not tested). A file that cannot be written gives a `suite:` warning and does not change the run.

#### Run of some scenarios (F-38, R-91)

`run --session <folder> --agent <agent jar> --only <key>[,<key>...]` runs only the named scenarios of the suite. Use it to try a new recording without the other scenarios.

1. `<key>` is the file name of the scenario without `.json`, as in the scenario list of the UI. Give one option with a comma list: `--only orders,invoices`. The scenarios run in the order of the suite, not in the order of the list.
2. The command checks each key before it takes the machine lock. A key that is not in the suite gives exit code 2 and `run: no scenario <key> in the suite`. An empty key (for example `--only orders,`) gives exit code 2 and `run: --only needs scenario names, separated by commas`. Then no run folder is made.
3. A named scenario with `"skip": true` runs: you asked for it by name. The skipped steps of that scenario stay skipped.
4. The `before`, `reset` and `after` commands and the reset scenario run as in a full run. With `--running` the run uses the running application (tested in `SuiteRunnerTest.onlyAfterRunningKeepsBothEffects` with a fake agent; not tested with a real application).
5. A scenario that is not named has no result folder and no entry in `job-result.json`. `job-result.json` has the field `only` (the keys as you gave them). A full run has no field `only`.
6. The run is a normal run of the session: it is in `runs/`, it counts for `keepRuns`, and its step results go into the history of each step.
   The last status of a scenario in the UI is its status in the newest run that has a result for it. So after a run with `--only orders`, the other scenarios keep the status of the run before.
   The same rule gives the scenario rows of `Needs action` on the workplace (the failures and open approves of the other scenarios stay), the Names data, `lint --session` and a baseline (`lint --session --write-baseline`, `Write baseline`): each scenario of the suite comes from the newest run that has a usable result for it that is not `SKIPPED` (`Workplace.test.tsx`, `LintTest.afterARunOfOneScenarioTheOtherScenarioKeepsItsNamesOfAnEarlierRun`).
   The head of `Last run` on the workplace, the Home card, the live page and `Run details` (row `Only`) name the scenarios: `only orders`.
   While the run is in progress, the live page and the workplace show only the named scenarios (`SessionLiveTest.anOnlyRunShowsOnlyItsScenarios`).
7. `--only` is for `run --session` only. `run --suite` with `--only` gives exit code 2 and `run: --only needs --session` (`SuiteRunnerTest.onlyWithSuiteNamesTheSessionOption`).

Tested: `MainTest.onlyWithANameNotInTheSuiteGivesExitCode2`, `SuiteRunnerTest` (`onlyRunsTheNamedScenariosInSuiteOrder`, `onlyRunsASkippedScenario`), and `SelfTestIT#scenarioManagementSkipsRunsOneAndUndoes` (macOS, demo application): `--only nope` gives exit code 2 and no run folder; `--only partial` gives one scenario folder, `"only": ["partial"]`, and the scenario list keeps the status `SKIPPED` of another scenario from the run before. Not tested: Windows.

#### Run in the running application (WP-15, R-82, R-84)

`run --session <folder> --agent <agent jar> --running` runs the suite in the running application of the session (see "Running application"). It takes the same options as `run --session`, except `--build`.

1. The command takes `machine.lock` as a job in the running application. `app.json` must exist, `app.lock` must be held, and `session` of the record must be the session folder.
   Else the exit code is 2 and the text is `run: no running application of this session`. `--running` with `--build` gives exit code 2 and `run: --build cannot be used with --running`.
   `--running` without `--session` gives exit code 2 and `run: --running needs --session`. On a JRE as the Java of the tool the exit code is 2 and the text is the one of `app` (module `jdk.attach`).
2. The build of the job (the token `{build}`) is `build` of `app.json`. A suite with `{build}` and a record without a build gives exit code 2 (`run: the suite has {build}, but the running application has no build: start it with app start --build, or connect it with app connect --build`).
3. The command starts no application, runs no `before`, `after` or reset command, and stops no process. The agent runs the reset commands and the reset scenario (the `reset` step) before each launch list.
4. One attach call carries one launch list. The configuration file is `agent-<k>.cfg` in the run folder. It has the keys of a fresh job, `stay=true`, `endFile` (`agent-end-<k>`) and `ack` (`ack-<k>.json`, at most 10 s for the answer).
   For an application that the tool started it has no `locale`, `timeZone` or `lookAndFeel`. For a connected application it has them, and the agent warns that it did not apply them.
5. The job ends when `agent-end-<k>` exists. When `app.lock` is free before that, the application ended: the scenario in work gets ERROR `the application ended` and each other scenario `not run: the application ended`.
   A job that ends with no result file gives the scenario in work ERROR `the job ended without a result for the scenario`.
6. There is no retry. A scenario that is not good keeps its status and gets the note `ran in a running application`. The scenarios after it run in one more attach call.
7. At the time limit of the scenario (the limit of a fresh job without the start part), the command makes `stop-request` and waits for the stop limit. Then the scenario gets HANG and each other scenario `not run: the application did not answer`.
8. Ctrl+C (or a kill of the command) makes `stop-request`: the agent ends the job and the application stays. Not tested: Ctrl+C.
   If the application ends during that wait, the result is the one of an ended application (item 5). After a scenario with HANG the others get that text too. A scenario that a user stop ended gets no note. The command never stops the application, not at a limit and not at the end. Use `app restart`.
8. A refusal of the agent (for example `a job is in progress`) gives each scenario `not run: <text>` and exit code 2. `Stop run` (`stop-request`) works as in a fresh job.
9. `job-result.json` and `job-progress.json` have `"application": "started"` or `"connected"`. A fresh job has no such field. `applicationStarts` is 0. The console has `application starts: 0` and `in the running application (<kind>, pid <n>)`.
10. Tested on macOS with a fake agent in `SuiteRunnerTest` and `SuitePlanTest` (the fake plays the job in a thread; the application is a process that holds `app.lock`). Tested also in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product`, a native launcher, a Java 21 application.

#### Stop of a session run

The file `runs/<id>/stop-request` stops a session run (WP-11, R-56). Its content has no meaning. The tool does not delete it.
The tool looks for it before each `before` and `reset` command, before each application start, and two times each second while an application runs.
The agent looks for it too (the key `stopFile`). The agent jar and the CLI jar must be from the same build: an older agent refuses the key.
When the file exists:

1. The tool starts no application and no other `before` or `reset` command. A command in work runs to its end.
2. The agent ends the scenario after the step in work and stops the application (see "Stop of the application"). The tool waits for the end.
3. The tool waits at most `stepTimeoutMs` of the scenario in work plus 3 times `stopTimeoutMs`, from the time that it saw the file.
   When that scenario is not the first of its launch, the limits of the `reset` commands and `stepTimeoutMs` of the reset scenario come on top.
   The time limit of the scenario (see "Suite file") applies too. At the first of these limits, the tool stops the application with force.
   The limits also apply while the application starts.
4. No scenario runs again in a new JVM. The `after` commands run, and the tool writes the reports.

| scenario | result |
|---|---|
| the scenario in work | ERROR `run stopped by the user`; its finished steps stay |
| the scenario in work, and the application did not end | ERROR `run stopped by the user; the application did not end and was stopped with force` |
| a scenario without a result | ERROR `not run: the run was stopped` |
| a scenario that finished, also after the request | its result; it can be PASS |
| a scenario that waits for its retry, or whose retry did not start | its result of the shared JVM, with the note `failed in a shared JVM; not run again: the run was stopped` |
| a retry in work | as the scenario in work, with the note `failed in a shared JVM; the run was stopped during the retry` |

`job-result.json` then has `"stopped": true`. The entries of the first three rows and of a retry in work have `"stopped": true` too.
A run that was not stopped has no such field. A request that comes when no scenario is left changes nothing.
The exit code of a stopped run is 1, or 2 when a command failed.
The last status of a scenario and the history of a step in the UI do not count an entry with `"stopped": true`.
`junit.xml` shows the error of a stopped scenario: in the step that has it, else in the test case `scenario` (with steps) or `startup` (without steps). This is so for each error of a scenario (F-30).

Tested (macOS): `SuiteRunnerTest`, `SuitePlanTest` and `MainTest` with a child process in place of the application (all rows, the limits, the exit codes, the progress file);
`SessionDataTest` and `SessionDataRunsTest`; and by hand `run --session` with the demo application and the agent: a stop in a `WAIT_FOR` step and a stop during the application start
(exit code 1, the application ended after less than 1 s), and a stop of an application without the agent (force after 40 s).
The stop through the server and the CLI also passes on GitHub-hosted Windows (2026-12-01, JDK 21 and JRE 8, `SelfTestIT` with the demo). Not tested: a stop of a product application.

`--session` with `--suite`, `--out` or `--scenarios` gives exit code 2. An option that is not in the list above gives exit code 2.

`runs/` must be a plain folder, not a link. When `runs/` is a symbolic link, the tool deletes nothing in it (tested; a junction is not tested).
`runs/` belongs to the tool. The tool deletes old run folders in it (names as in step 5). A folder with another name stays.
`runs/` is not for Git. The web UI writes a `.gitignore` with the line `runs/` when it creates a session (tested in the unit tests).
For a session that you made by hand, add the line `runs/` to `.gitignore` yourself.

Tested: the run id, the list and the deletion of run folders with a symbolic link (`SessionRunsTest`, macOS), and the option checks (`MainTest`).
Tested (macOS): a full `run --session` with the demo application in `SelfTestIT` (`sessionKeepsRunsAndTheUiShowsThem`): two runs leave two folders, and with `keepRuns` 1 a third run leaves one folder.
Tested (macOS, `SessionRunsTest`, `MainTest`): folders with foreign names stay and do not count; a broken suite file deletes no old run.
Tested (macOS, `SessionRunsTest`, `MainTest`): the lock of a run is seen as running by the same JVM and by a child process; a second lock gives `in use`;
a check in the same JVM does not release the lock (a test with a child process; it fails on code that opens the file in the same JVM); `prune` skips a run in progress;
`--run-id` checks.
Tested (macOS, `MainTest`): the lock is held while `prune` runs (a child process sees it) and is free after the call; an interrupted run (`InterruptedException`) releases the lock,
keeps old runs and keeps a folder that has more than the lock file; a run without `job-result.json` deletes no old run; the reset scenario name is reserved too.
The lock tests also pass on GitHub-hosted Windows (2026-12-01). Not tested: a lock on a network drive.
Not tested: a junction (the tests exist and run on Windows only), a delete on Windows, and `run --session` with a product application.

#### Record folder

`record --session <folder> --agent <agent jar> --scenario <key> [--new] [--home <folder>] [--build <folder>] [--running]` records one scenario (`--running`: see "Record in the running application") of a session (WP-13, R-63).
The command shows no toolbar. The web UI controls the recorder through the files of `<session>/record/`. You can start the command by hand too.
`<key>` is the name of the scenario file without `.json`. With `--new`, `<key>` is the name of a new scenario.
The command works in these steps:

1. It reads `session.json` and the suite file, as `run --session` does.
2. It checks the key. Without `--new`, the key must be a scenario of the suite, and the scenario file must pass the check of `record`.
   With `--new`, no scenario of the suite can have the key (case ignored). The name must have 1 to 64 characters of `A` to `Z`, `a` to `z`, `0` to `9`, `-` and `_`.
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
| `--new`, and the name breaks the rule | `record: the name "<name>" is not valid: use 1 to 64 letters, digits, - and _` | 2 |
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

#### Record in the running application (WP-15, R-82)

`record --session <folder> --agent <agent jar> --scenario <key> --running [--new] [--home <folder>]` records in the running application of the session (see "Running application").
It does not take `--build` (exit code 2, `record: --build cannot be used with --running`). `--running` without `--session` gives exit code 2 and `record: --running needs --session`.
Without a running application of the session the exit code is 2 and the text is `record: no running application of this session`. The build for the token `{build}` is `build` of `app.json` (as for `run --running`).

- The command takes `machine.lock`. It runs no `before` and no `after` command and starts and stops no process.
- One attach call gives the job to the agent. `agent.cfg` has the keys of a fresh recording and `stay=true`, `endFile=<record>/agent-end`, `ack=<record>/ack.json` (at most 10 s for the answer), `agentId`, `resetCommand.N`, `resetTimeoutS.N` and `resetScenario`.
  For an application that the tool started it has no `locale`, `timeZone` or `lookAndFeel`. The phases are `resetting`, then `ready` (see above).
- The recording ends when `agent-end` exists, or when `app.lock` is free (`error` `the application ended`), or when the agent makes no `agent-end` in 3 times `stopTimeoutMs` after `stop-request` (`forced` true and `error` `the agent did not answer; the application was left`).
  The command never stops a process. A last `phase` event `failed` gives its text as `error`. A refusal of the agent (for example `a job is in progress`) gives exit code 2 and the same text as `error`.
- `record.json` and `record-result.json` have `"application": "started"` or `"connected"`. `record-result.json` has `"left": true` and no `exit`. A fresh recording has none of these fields.
- Ctrl+C on the command makes `stop-request`, so the agent ends the recording. The application stays.
- Tested on macOS with a fake agent in `RecordSessionTest` (the application is a process that holds `app.lock`). Tested also in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product`, a native launcher, a Java 21 application, Ctrl+C.

In a running application (agent keys `stay=true`, `mode=record`, `controlDir`; WP-15, R-82) the events are `hello`, `phase` `resetting`, then `phase` `ready`, or `phase` `failed` with the field `error`.
The agent first waits for a main window (the `startupTimeoutMs` of the scenario), then runs the reset step: it closes the open dialogs, runs the `resetCommand.N` commands and replays the `resetScenario`.
A log hit in the reset step does not fail the recording. A missing main window gives `error` `no main window shows`. A failed reset command or a reset step with ERROR or HANG gives `error` `reset: <text>`.
After `failed` the agent goes idle, makes `endFile` and starts no recorder. The stop file gives `phase` `stopping`; the agent then closes the recorder and the control, goes idle and makes `endFile`. It ends no application. A fresh recording (no `stay`) does not change: it sends `starting`, and with no main window at the time limit it still goes to `ready`.
Tested (macOS, `StayRecordTest` with a test frame): the order `resetting`, `ready`; the closed dialog; `failed` for a failing reset command and for no main window; no `failed` for a log hit; the stop file ends the recording, goes idle, makes `endFile`, leaves the JVM as it was and records no later click; `leave` ends a recording. Tested also in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product`, a native launcher, a Java 21 application.

Tested (macOS, `RecordSessionTest`, `SessionRunsTest`, a child JVM in place of the application): the rows of the table above, the lock, the clear of an earlier recording,
the kept `stop-request` (no `before` command, no application start, the `after` commands run), the draft copy without the lint file, the keys of `agent.cfg`,
the exit code 0 for another exit code of the application, the stop with force within 3 s with `stopTimeoutMs` 200, the `.gitignore` line, and that no file of the session outside `record/` changes.
Not tested: Ctrl+C on the command, the command with the real agent and an application, Windows.

### Web UI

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
- The command runs until you stop it (Ctrl+C). It starts a process only when a client asks for a run or a recording (sections "Run from the UI" and "Record from the UI" below).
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

Protection (the server reads and writes files; a request for a run or a recording starts one child process, see "Run from the UI" and "Record from the UI"):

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

#### Run from the UI

The server starts and stops a run of a listed session (WP-11, R-54, R-56). The child command is `run --session ...`. When one argument has a character outside U+0020 to U+007E, the child gets `--encoded-args` first and all arguments in the ASCII form (see "Web UI"). Tested in unit tests (`UiRunsTest`) and with a real child (`EncodedArgsChildTest`, macOS). Not tested: Windows.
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
  With `only` the child gets `--only <key>,<key>` (F-38, R-91; see "Run of some scenarios"). `only` must be an array of texts with one key or more of the list of the server, else 400 with `field` `only` (`run: only must be an array of texts`, `run: only needs at least one scenario`, `run: no scenario <key> in the suite`). Tested in `UiRunsTest` and `UiApiTest`.
  The folder comes from the session list, not from the request. stdout and stderr of the child go to `runs/<id>/cli-output.log`. The child gets no input (its stdin is closed).
  If the child does not start, the server removes the run folder again (when it is empty or holds only `cli-output.log`).
- One run at a time for all listed sessions. A start gives 409 when the child of this server lives, or when the newest run folder of a listed session holds its `run.lock`
  (a run of another process, for example a `run --session` in a terminal). The check has a gap: two `ui` servers of one home that get a start at the same moment (before the first child has the lock) can both start a run. An experiment on macOS (2026-12-01) gave two 201 answers and two applications. Use one `ui` server for one home. The newest run folder is the newest folder of `runs/` whose name is a run id; a folder such as `old` is not a run. A listed session that is missing or damaged does not stop the check.
  Order of the 409 texts: `run: a run is in progress`, `run: a recording is in progress` (WP-13, see "Record from the UI"), the `error` of the session summary (the session or its suite is not valid), `run: the server knows no agent jar; start ui with --agent`.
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

#### Running application from the UI

The server shows the running application and starts the `app` commands on a request of the user (WP-15, R-84). The state is in the files of `<home>/app/` (see "Running application"). The server opens `app.json` only for the time of one read. It writes no record and deletes nothing. It makes the folder `app/` and the log of its child (`cli-output.log`). It never stops an application by a process id: a close is the child `app close`. The `app` children get `--encoded-args` and the ASCII form of their arguments when one has a character outside U+0020 to U+007E (see "Web UI"; tested in `UiAppTest`, not tested on Windows).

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

#### Record from the UI

The server starts and stops a recording of a listed session (WP-13, R-63, R-66). The child process is `record --session` (see "Record folder"). It gets `--encoded-args` and the ASCII form of its arguments when one has a character outside U+0020 to U+007E (see "Web UI"). Tested in `UiRecordTest`. Not tested: Windows.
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
  Each save replaces the undo slot of the scenario. So the undo takes back the last save only. The undo is refused while the recording is in progress: take a save back after the end (see "Undo").
  Tested in the unit tests (`UiRecordSaveTest`, `UiApiTest`) with a thread as the agent. Not tested with a real agent, and not on Windows.
- Start. Give one of the two members. The server holds its lock for changes during the checks and the start. The checks, in this order:
  1. 409 with the `error` of the session summary: the session or its suite is not valid. A suite without a scenario is valid here, so a new session can record its first scenario.
  2. 400 with `field` `newScenario`: `record: the scenario <key> exists` (the test ignores the case), or `record: the name "<name>" is not valid: use 1 to 64 letters, digits, - and _`.
     404: `record: no scenario <key>` for a `scenario` that is not a key of the suite.
  3. 409: `record: a recording is in progress`, `record: a run is in progress`, `record: the server knows no agent jar; start ui with --agent`,
     and for `newScenario` `record: the suite names each scenario file. Add a folder to "scenarios" in suite.json, then record.`
- Then the server makes `record/` when it does not exist and deletes each entry of it except `record.lock`. It starts one child process with a command list, not through a shell:
  `<java.home>/bin/java -cp <java.class.path> smoker.cli.Main record --session <folder> --agent <agent jar> --scenario <key>`, and `--new` for `newScenario`.
  stdout and stderr of the child go to `record/cli-output.log`. The child gets no input.
- State. The server reads only the files of `record/` and the life of its child. So it shows a recording that another process started (a `record --session` in a terminal, or a recording that a server before it started) in the same way (R-66).
  The state has `key`, `name`, `newScenario`, `inProgress`, `phase` (`starting`, `ready`, `stopping` or `ended`), `responds`, `stopRequested`, `recording`, `picking`, `unsaved`, `steps`, and when they have a value `id`, `startedAt`, `savedAt`, `status`, `hover`, `picked`, `result`, `log` and `skippedLines` (the count of event lines over 8 MB that the server skipped).
  An absent `status`, `hover`, `picked`, `result` or `log` means null. While the child lives and `record.json` does not exist yet, the state has the key of the request, no `id`, and `phase` `starting`.
- Stream. The rules are those of the stream of a run (see "Live state of a run"): `state` at the start and at each change, `end` after the last `state`, the keep line, the limit of 16 open streams for runs and recordings together.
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

#### Approve from the UI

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

#### Baseline and undo from the UI

The server writes the lint baseline of a session and takes back its last change (WP-12, R-61, R-62). Each path needs the token, the own `Origin` and `Content-Type: application/json`. `GET` on them gives 405. The body is `{}`.

| Method and path | Answer |
|---|---|
| `POST /api/v1/sessions/{id}/names/baseline` | 200 the data of `GET .../names`; 409 `names: no lint data. Record a scenario or run the session.`; 409 `names: a run of this session is in progress`; 500 for a lint file that cannot be read |
| `POST /api/v1/sessions/{id}/names/baseline/undo` | 200 the data of `GET .../names`; 404 `undo: no change to take back`; 409 `undo: <file name> changed after this change`; 409 `undo: a run of this session is in progress` |
| `POST /api/v1/sessions/{id}/scenarios/{key}/undo` | 200 the data of `GET .../scenarios/{key}`; the same 404 and 409 |

- The baseline file is the same as the file of `lint --session <folder> --write-baseline <file>` (same bytes). A read error writes nothing.
- `GET .../names` has `canWrite` (false when the session has no lint file and no run result, or while a recording of the session is in progress; then `reason` has the text) and `undo`. `GET .../scenarios/{key}` has `undo`, and each step has `golden` (the golden file has a snapshot for the step) and `beforeWait` (the next step is a `WAIT_FOR` step).
- `undo` is absent for an empty slot. Else it is `{"what": "approve" | "edit" | "baseline" | "record", "text": "...", "at": <ms>, "can": true}`, or `can` false with a `reason`.
  `record` is the save of a recording (`recorded the scenario`, see "Record from the UI").
- The undo of the save of a new scenario deletes its scenario file and its golden file. The scenario is then not in the suite, so the answer of `POST .../scenarios/{key}/undo` is 404 `no scenario <key>` after the undo is done.
- An undo puts back the bytes before the change and deletes a file that did not exist. It refuses when a file changed after the change. A slot holds the last change only: there is no redo.
- A slot belongs to the files of its address: the scenario file of the key and its golden file, or the baseline file of `session.json`. A slot that names another file is empty: no `undo`, and an undo gives 404.
  So a slot of an old session folder does not apply to a new folder with the same session id. `DELETE /api/v1/sessions/{id}` deletes `<home>/undo/<id>/`. A new list entry deletes an old store of its id.
- Tested (macOS, `SessionBaselineTest`, `SessionDataTest`, `UiApiTest`): the same bytes as the command line, the undo of a first and a second write, the refusals, a read error.
  Tested (macOS, `SelfTestIT`, demo application): the baseline of the server has the same bytes as the file of `lint --session --write-baseline`, and its undo deletes the file; the undo of an approve puts back the bytes of the golden file. Not tested: Windows.

#### Editor requests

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
- `dryRun` true writes nothing and gives `goldenRemoved`: the steps that lose their golden by the golden rule (section "Scenario file"). A save without a change of the tree writes nothing and gives `saved` false.
- A save holds the lock of the server for changes. It copies the scenario file and the golden file to the undo store (text `saved the scenario`). It writes the golden file first, then the scenario file, each one atomic. A failed write puts back the two files.
  The scenario file gets the layout of the tool (LF line ends, no byte order mark). An undo puts back the bytes before the save. When no golden stays, the save deletes the golden file.
  When the server cannot read the file again after the write (for example, another program deleted it), the answer is still 200 with `saved` true, without `edit`.
- Tested (macOS, `SessionScenarioEditTest`, `UiApiTest`, `UiServerTest`, default locale and `tr_TR`): the golden rule for each row of the table, the ids, the refusals, a CRLF file with a byte order mark, a damaged golden file, a key with a blank and `ü`, a failed write of the scenario file, the components.
  Tested (macOS, `SelfTestIT`, demo `greet.json`): a dry run with a changed value of `s001` gives `goldenRemoved` `["s001"]` and changes no byte; the save removes the golden of `s001`, and the next run gives NO_GOLDEN for it;
  an old `version` gives 409; `matches` `(` gives 400 with the field `matches`; `components?before=s004` gives the golden of `s003` with `demo.greet`; a new `CLICK` on it gets the id `s006`, the next run gives NO_GOLDEN for it, and after the approve PASS. Not tested: Windows.

#### Baseline in the UI

The page `Names` writes the baseline file (WP-12, R-61). It uses the request `POST .../names/baseline`.

1. Open the page `Names` of a session. Click `Write baseline`.
2. A question shows in its place. With a baseline file: `Write the baseline? 4 new results join it. 2 entries that were not found leave it.` Without one: `Write the baseline? It gets 14 results.` The focus is on `Cancel`.
3. Click `Write`. The page loads again and shows the new counts.

- Below the button: `Writes the baseline file. You can take it back.` (WP-16, spec 5.5; the accessible description of the button). Tested with Vitest.
- With no lint file and no run result, the button is not available. The page says `No lint data yet. Record a scenario or run the session.`
- A refusal (for example, a run of the session is in progress) shows the text of the server below the question. The question stays.
- Tested: Vitest (`Names`, `UndoLine`, `Ask`). Not tested: a browser, Windows, a screen reader.

#### Undo

A change of the UI can be taken back (WP-12, R-62). The page `Names` and the scenario workbench (the first row of panel 2) show one line when the slot has a change: `Last change in the UI: approved s003 · today 07:12` and the button `Undo`.

1. Click `Undo`. The question is `Take back "approved s003"?` with `Take back` and `Cancel`.
2. Click `Take back`. The tool puts back the files as they were before the change. The page loads again.

- The copies are in the folder `undo/` of the home of `ui` (default `~/.smoker/undo/`). A slot holds the last change only. There is no redo.
- The skip request (F-38) uses the slot of the scenario. Delete, rename and duplicate of a scenario have their own slot for each session and their own line (see "Scenario management from the UI").
- When a file changed after the change, the line shows the reason and no button. The same text shows if the request gets the 409.
- A step without a golden shows the quiet mark `no golden` in panel 2 of the scenario workbench. A step directly before a `WAIT_FOR` step has no mark.
- The save of a recording can be taken back after the end of the recording (WP-13, R-65). While the recording is in progress, the undo is refused.
  The undo puts back the scenario file and the golden file. For a new scenario it deletes the two files. The lint file is not in the undo: it stays as the save wrote it.
  Tested in the unit tests (`UiRecordSaveTest`, `UiApiTest`). Not tested: the page, Windows.
- Tested: Vitest (`UndoLine`, `Names`, `ScenarioPanels`). Not tested: a browser, Windows, a screen reader.

#### Ignore one attribute from the UI

The step page of a run adds a field rule of the scenario with one click (F-35, R-79; the rule: see "Scenario file").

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

#### Scenario management from the UI (F-38, R-88, R-91, R-92)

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
  It copies the old bytes to the undo slot of the scenario (see "Undo"; the text is `skipped the scenario` or `took the skip away`). It needs no `version`. An editor that is open on the same scenario gets 409 `the file changed on the disk` at its next save.
  Refusals: 400 with `field` `skip` (`skip: skip must be true or false`) or `reason` (`skip: reason must be a text`); 404 `skip: no scenario <key>`; 409 `skip: the reset scenario cannot be skipped`; 409 while a run or a recording of the session is in progress. The editor save refuses a skip of the reset scenario too.
- The files of a scenario are the scenario file, `<key>.golden.json`, `<key>.lint.json` and `<key>.record.log`, each when it exists, in the folder of the scenario file. `files` names the files that the request deleted or made.
  Delete removes them. Rename moves them to the new name in the same folder. Duplicate copies them, and the golden file too, so the copy passes at once.
  Rename sets the field `name` in the scenario file to the new name when it was equal to the old key; another text stays. Duplicate always sets `name` to the new name.
- The suite file: when the suite names the scenario file (a file entry such as `"scenarios/orders.json"`), delete removes that entry, rename replaces it with the new file name in the same written form, and duplicate adds an entry directly after it. Then `suiteChanged` is true.
  A scenario of a folder entry (the default `"scenarios"`) does not change the suite. The server changes only the array `scenarios` and writes the suite with the writer of the tool (two spaces), so the first write can change the layout of the suite file.
- Refusals of delete, rename and duplicate (each text starts with `delete: `, `rename: ` or `duplicate: `):
  - 404 `<area>: no scenario <key>`.
  - 400 with `field` `name`: `<area>: name must be a text`, or `<area>: the name "<name>" is not valid: use 1 to 64 letters, digits, - and _`.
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
    When the scenario undo (see "Undo") of the same key is newer, the page shows only its line; the page compares the times `at` and shows the newer line.
  - After each of these writes (skip, `Do not skip`, rename, duplicate, delete, `Take back`) the page loads the session and the list again, also when the page moves to another scenario during that load (`reload.test.ts`, `ScenarioPanels.test.tsx`).
- Skip marks on the other pages: the status `Skipped` has a ring mark in a neutral tint, not a failure colour, and a skip is not a row of `Needs action` (from the code). A skipped step in a run, and a scenario row with a skipped status, are quiet rows.
  In panel 1 of the scenario workbench, a scenario with `skip: true` in its file has the mark `Skipped` (quiet), whatever its last status. The counts keep the status rule.
  The verdict of a run adds the number of skipped scenarios plus the skipped steps of the other scenarios at the end: `Passed, 1 skipped`, `1 failed, 2 skipped`, `1 no golden, 1 skipped`; `No result` and `Stopped` have no count. A skipped scenario counts once, also when it has skipped steps. For a finished run, `report.html` has the same head with the same rule (`runView.test.ts`, `HtmlReportWriterTest`). A stopped run shows `Stopped` on the page, with no count. A scenario row of a run shows the skip reason (or `skipped`), or `<n> steps · <n> skipped`.
  A skipped step in the step list of a scenario shows its reason (or `skipped`) and no `no golden`; a skipped scenario has no ` · no golden` in panel 1 and does not count in `<n> scenarios have no golden`. The history of a step shows `Skipped` for a run where the step was skipped.
  The run list and the `Runs` table show `only <key>, <key>` in the second text of a run with `only`, after the origin and the build. `Run details` has the row `Only` with the keys.
- Editor (see "Scenario editor"): the tab `Scenario settings` has the check box `Skip this scenario` and the field `Reason`; the step form has the check box `Skip this step` and the field `Reason`. A reason stays in the file when the skip is off. In the step list a skipped step has the neutral ring mark of the status `Skipped`.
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

#### Approve in the UI

The pages of a run have the approve (WP-12, R-59). The pages use the request of the section "Approve from the UI".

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

#### Scenario editor

Panel 2 of the scenario workbench has the link `Edit` (WP-12, R-60). Edit mode changes a scenario file (WP-16, R-70, spec section 10.2). It uses the requests of the section "Editor requests".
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
- Golden rule: a step keeps its golden only when its action and the steps before it did not change, and the next step is not a `WAIT_FOR` step (section "Scenario file"). The question before the save names the steps that lose their golden.
- A problem of the check selects its row, opens the form of the step in panel 3 and shows at its field. The first field with a problem gets the focus. This is also true for a new step, which the server knows only by its place (`index`).
- Below 760 px panel 3 comes first and has the link `Back to the steps`.
- Skip (F-38, R-88, R-89): the tab `Scenario settings` has the check box `Skip this scenario` and the field `Reason`; the step form has the check box `Skip this step` and the field `Reason`. For a step, the save writes `"skip": true` only when the check box is on, else it removes `skip`. For the scenario, the page sends `skip` as `true` or `false` when the file has it or you changed it, so a skip that you take away in the editor stays in the file as `"skip": false`. A reason that is not empty stays in the file also when the skip is off. A skip of the reset scenario gives 409 `the reset scenario cannot be skipped`. Tested with Vitest (`StepForm`, `ScenarioEditPanels`) and `SessionScenarioEditTest` (`saveKeepsStepSkip`, `saveRefusesSkipOnTheResetScenario`).
- Tested: Vitest (`actionFields`, `ComponentPicker`, `StepForm`, `ScenarioEditPanels`).
  Edit mode of WP-16 (panels 2 and 3, the tabs, the icon buttons) is not tested in a browser: the layout, the width rules, the colours, the dark theme, a screen reader.
  The check by hand below is of the editor page of WP-12.
  By hand in Chromium on macOS with the demo `greet.json` (2026-12-02), at 1280 px and 480 px, light and dark: the value of `s001` changed. A `CLICK` on `demo.greet` was added after `s003` with the keyboard (Tab, `ArrowDown`, `Enter`). The page `Scenario` said `Saved.` after the question about the golden of `s001`.
  A run from the UI failed, `Approve 6 steps` approved it, and a second run passed.
  Not tested: Windows, a browser other than Chromium, a screen reader, the help for a table and a tree in a browser, a password field in a browser.

#### Recording page

The page `/sessions/{id}/record` shows a recording of the session and sends the commands to the recorder (WP-13, R-64, R-65). It uses the requests of the section "Record from the UI".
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

Tested: Vitest (`Record.test.tsx`, `RecordStepList.test.tsx`, `RecordWaitForm.test.tsx`, `router.test.tsx`) with a test `EventSource` and a mocked API. The WP-13 pages were checked in Chromium on macOS with a real recording of the demo application (audit of 2026-12-03, see `CLAUDE.md`).
Not tested: the WP-16 layout of this page in a browser (the widths 1100 px and 760 px, the focus ring, the contrast, the live region with a screen reader); Windows, a browser other than Chromium, a screen reader.
The integration test `SelfTestIT#uiRecordsAScenarioAndItsRunPasses` drives a real recording of the demo application through the requests of "Record from the UI" (no browser). On 2026-12-03 (macOS) it passed alone and in `mvn -B verify` and `mvn -B verify -Plocale-tr`. The `type` input of the demo needs a screen that is not locked.

#### Live state of a run

`GET /api/v1/sessions/{id}/runs/{runId}/events` gives server-sent events (`text/event-stream`, WP-11, R-55). The token can come as the query parameter `token`.
A run folder that does not exist gives 404. The protection rules apply before the stream opens.

| Text | When |
|---|---|
| `event: state` and `data: <the full live state as JSON on one line>` | at the start, then each time the state changes |
| `event: end` and `data: {}` | after the last `state`, when the run is not in progress; then the server closes the stream |
| `: keep` | when 15 s passed without an event |

- One thread serves all streams. Each 500 ms it reads the files of the run for each stream (a stream of a recording: each 100 ms, see "Record from the UI"). Two streams of one run read them two times.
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
  Chromium read the stream in the check of the live page (section "Live page of a run"). The integration test reads the stream on GitHub-hosted Windows too (2026-12-01). Not tested: Linux, a browser on Windows, a browser other than Chromium.

#### Live page of a run

The run page decides from `running` of the loaded run (WP-11, R-55, R-56). While the run is in progress, it shows the live workbench (WP-16, R-68). Without `running`, it shows the run workbench of the result.

- One stream for each session (WP-16, R-69). The frame of the session pages opens one `EventSource` (section "Live state of a run") when the session data names a run of this session (`run.activeRun`), or when the address is a run that is in progress.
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

Frame of each page (WP-16, R-69): one top bar of 44 px, then `main`. The top bar has, from left to right: the wordmark `s.smoker` (a link to Home);
in a session the navigation `Workplace`, `Scenarios`, `Runs`, `Names` and `Settings`; the session menu; the theme switch; in a session the run control (see "Live page of a run").
When the parts do not fit in one line, the run control goes to a second line at the right (no horizontal scroll; not tested in a browser).
`Workplace` opens `/sessions/<id>` (see "Session workplace" below). The present link has `aria-current="page"`: `Scenarios` on each page below `scenarios` and on the record page, `Runs` on each page below `runs`.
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

Run workbench (WP-16, R-68): a finished run shows three panels side by side. Each panel has a head of 36 px and a body that scrolls alone.
- With a running application (WP-15, R-84): `Run details` has the row `Application` (`Started for this run`, `Running, started by the tool` or `Running, connected`). The list `Runs` and the workplace show `running application` in the second text of such a run, after the origin and the build. The live page shows `In the running application` beside the origin. The page of a scenario with the status HANG in such a run has the sentence `The application stays as it is. Restart ends it and starts it again.` Tested in Vitest. Not tested: a browser.
- Panel 1 (300 px), head `Run · <time>` and the scenario count: the verdict, the scenarios, and the fold `Run details` (run folder, Java, operating system, locale, time zone, look and feel, label, application starts, command errors).
  The verdict is the first match of `No result`, `Stopped`, `<n> failed` (fail colour), `<n> no golden` (warn colour) and `Passed`. Its second line has the other counts (`<n> failed` for a stopped run, `<n> no golden`, `<n> passed`, `<n> not run`) and the duration, joined with ` · `.
  The order of the scenarios is failed, no golden, passed, not run; inside a group the order of the run. A row has the status mark, the name and a value: `s003 · 1 difference`, `s001 · 2 log hits`, `1 log hit`, `no golden`, `Not run` or `<n> steps`. A failed scenario without a failed step shows the first line of its error.
  A scenario that did not run because the run was stopped (`notRun`) shows `Not run` with the ring mark. It is not a failure: not in the count `failed`, not a target of `Next failure`.
- Panel 2 (420 px), head `<scenario> · <n> steps`: the note, the warnings and the error of the scenario as alert rows; the steps of the run result (mark, id, the step name, else its action in mono, else the id only; the duration of a passed step, else the counts or the status); a group as a label row; below the steps the scenario approve.
- Panel 3, head `<step> · <n> differences`, `<step> · <n> log hits` or `<step> · <status>`, and `Screenshot` (opens the tab) when the step has a screenshot. The tabs of the step, then `History` with one cell for each kept run (a link to the step in that run, or to the run when the step was not in it), then `Approve this step`.
  Each `CHANGED` difference has the button `Ignore this attribute` (F-35, see "Ignore one attribute from the UI").
  The history comes from the request of the scenario step after the detail; a failure of that request shows nothing.
- A click on a scenario selects its first failed step, else the scenario (panel 3 then shows its status, note and error). A click on a step selects it.
- `Next failure` in the head of panel 2 and the key `J` go to the next failed step of the run, over scenarios in the order of panel 1. `K` goes to the previous one. There is no wrap: after the last failure the button is not available.
  From a step that did not fail, `J` and `K` go to the next or previous failure after or before it. The keys do nothing with Ctrl, Alt, Shift or Meta, in a field, a select or a menu.
- Below 1100 px panel 1 (the verdict, the scenarios and `Run details`) is the first row over both columns, with the steps and the detail below it (N-6); this is also true for a run in progress. It is as high as its rows, at most 40 % of the height, and its list scrolls inside it. Seen in Chromium on macOS at 1024 px (2026-12-06, light and dark, a stopped run of a copy of the IT session `session-live`, panel 1 then still the second row): the verdict, the scenarios and the open `Run details` are reachable, no horizontal scroll.
  Below 760 px the window scrolls, the order is panel 3, 2, 1, and panel 3 has the link `Back to the steps`. The link moves the focus to the head label of panel 2 and adds no history entry (tested with Vitest; seen in Chromium at 480 px).
- The heads of panels 1 and 2 are labels, not headings: the `h1` of panel 3 is the first heading of the page. Each panel is a region with the name of its head (audit 2026-12-06, tested with Vitest).
  A panel head grows with large text: its items and its label wrap. Seen in Chromium at 1280 px with a root font size of 200 %: no head covers the next panel; at 100 % each head stays 36 px.
- Tested with Vitest (`runView.test.ts`, `RunWorkbench.test.tsx`, `RunStepDetail.test.tsx`), also a key with a blank and `ü` and a scenario of 200 steps. Not tested in a browser: the scroll of each panel, the width rule at 760 px, the keys `J` and `K`, Windows.
  A run in progress shows the live workbench (see "Live page of a run").

Shared machine on the pages (WP-14, R-74, R-76):
- The wait line `1 run waits for this machine: <session>, <origin>, <build> (since <time>).` shows in `Needs action` of the workplace, in panel 1 of a run in progress and above the steps of the record page. For two or more jobs it reads `2 runs wait for this machine: <entry>; <entry>.` without a time. A job without an origin has `command line` in the place of the origin. The session name is a link when the session is in the list of the server. The line is an info line, with no warning tint. It shows nothing when no job waits.
- While `Run all` is not free for the reason `active`, `activeRecord` or `machine`, the pages read the session detail again each 4 s (a hidden page does not). A free `Run all` is not read again.
- The reason `machine` shows `This machine is in use.` beside the disabled `Run all` and in the record forms.
- A run shows its origin (`ui` reads `UI`) and its build folder name below the time in the `Runs` panel and in the `Runs` table, and the full texts as the rows `Origin` and `Build` in `Run details`. A run of the live page shows them under the head of panel 1. A run without both shows no text.
- `Settings` has the fields `Default build folder` and `Folder of builds` (`build.default` and `build.dir` of `session.json`). An empty field removes the text.
- Tested: Vitest (`WaitingLine`, `Workplace`, `Runs`, `RunWorkbench`, `RunLivePanels`, `Record`, `RunControl`, `ScenarioWorkbench`, `Settings`, `router`). Seen in Chromium on macOS (1280 px light, 480 px dark and light) with a live `ui`: a recording of the session and a second `run --wait 120` gave the wait line on the workplace and the record page; the run list, the run details and Settings showed origin and build. Not tested: two or more waiting jobs in a browser, the live page with a waiting job in a browser, Windows.

Session workplace (WP-16, R-69, spec section 8): `/sessions/<id>` shows three panels side by side; it replaces the Overview. The data: the session, the run list (`GET .../runs`) and the newest run of the list (`GET .../runs/<run>`).
- Panel `Needs action` (360 px), with the count of its rows in the head. Its head is a label, not a heading, so the `h1` of `Last run` is the first heading. First, while a recording of the session is in progress, the line `A recording is in progress: <session> › <scenario>` with `Open recording`; the reason of the disabled `Run` (the text of its tooltip) for a session without an agent jar, and for damaged files only when the panel `Last run` has no row for the state (the server gives the reason `invalid` also for a missing folder and a new empty session).
  Then one row for each failed scenario of the newest run (status mark, name, `s003 · 1 difference` or alike; the row goes to the first failed step of the run, else to the scenario), else for each scenario with an open approve (`Approve <n> steps`; the row goes to the scenario in the run). A failed scenario has one row, also when it needs an approve; a scenario that did not run has no row, and a stopped run gives no failure row (its verdict is `Stopped`).
  Then `<n> scenarios have no golden` (only when no `Approve` row shows; the row goes to the Scenarios page) and `<n> new names` (the row goes to Names). While a run of the session is in progress, one row `A run is in progress.` stands in place of the scenario rows.
  With no row: `Nothing to do.`, or `No run yet. Start a run.` when the session has no run (not when the run list was not readable, and not for a session without a scenario).
- Panel `Last run · <time>` (the `h1` of the page): the verdict and its second line as in the run workbench, then one row for each scenario (status mark, name, the value of the run workbench); a row goes to the scenario in the run.
  While a run of the session is in progress, the panel shows the live scenario rows of the one stream of the session frame (see "Live page of a run"); before the first state, the scenarios that the run data gives, without a verdict. A missing folder, damaged session files and a session without a scenario show their texts of the Overview as one row at the top of this panel (`Open settings`, or the link `Open the Scenarios page`).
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

Scenario workbench (WP-16, R-70, spec section 10): the pages below `/sessions/<id>/scenarios` show three panels side by side. Each panel has a body that scrolls alone.
- Panel 1 (300 px), head `Scenarios`, the count and `Record a scenario` (the name form of "Record from the UI" opens in the head). The form has the line `Nothing is recorded until you click Record.` (the description of its button) and the button `Start application`; with a running application of this session the button reads `Use running application`. The button does not say that the recording starts, because the recorder starts paused: `Record` of the recording page starts the capture (owner, 2026-12-11). First, while a recording of the session is in progress, the line `A recording is in progress: <session> › <scenario>` with `Open recording`; after the undo of a new scenario, `The change was taken back.`
  Then one row for each scenario: the mark of the last status (its name is the status word; `No run` without a run; `Skipped` for a scenario with `skip: true`), the name, `<n> steps` and ` · no golden` when the scenario has no golden. Without a scenario: `No scenario yet`, the folder of the scenarios with `Copy path` and the `record` hint; damaged session files show the error with `Open settings`.
- Panel 2 (420 px), head: the scenario name (the `h1` of the page), the step count, `Edit` and `Record more steps` (the question opens in the head; its button is `Start application` or `Use running application`, as in the name form; with a running application of this session its first sentence is `The recording uses the running application.` in place of `The application starts.`). The first row is the undo line when the scenario has one (see "Undo"); after a save of the editor, `Saved. Run the session and approve the changed steps.`
  Then the steps: id, the step name, else its action in mono; a group as a label row; the quiet mark `no golden` for a step without a golden (not for the step directly before a `WAIT_FOR`).
  The head also has `Run this scenario`, `Skip this scenario` or `Do not skip`, and `More` (F-38, see "Scenario management from the UI").
- Panel 3, no step selected: head `Settings and file`, the file with `Copy path`, the description, the three time limits and each ignore list that is not empty, with `fields` as one line for each rule in the syntax of the editor (F-35).
  A step selected: head `<step> · <name>`, the name and the action, `Changes of <step>` (the golden changes against the step before, as `Before` and `After`), and `History`: one row for each kept run (mark, time, status word), a link to the step in that run, or to the run when the step was not in it.
- `/sessions/<id>/scenarios` goes on with replace to the first scenario. Without a scenario panels 2 and 3 are one panel with `Record a scenario, or put a scenario file into the folder.`
- The list loads one time; a click on another scenario loads only that scenario, a click on a step only that step. The list loads again from another section of the top bar, after an undo, a save or a recording (same address), and when the address goes back from a scenario to `/sessions/<id>/scenarios`.
- During a run or a recording, `Record a scenario`, `Record more steps` and `Undo` are not available. The reason that a recording cannot start shows one time, in the head of panel 1; the undo line shows its own reason. A refusal text of the server shows without its prefix `record:`.
- The head of panel 1 is a label, not a heading (the `h1` of panel 2 is the first heading); without a scenario it is the `h1`.
- Below 1100 px panel 1 is the first row over both columns (it has `Record a scenario`), with the steps and the detail below it (N-6). It is as high as its rows, at most 40 % of the height, and its list scrolls inside it. Seen in Chromium on macOS at 1024 px (2026-12-06, light, a copy of the IT session `session-edit` with 1 and 31 scenarios, view and edit mode, and its run): no horizontal scroll, the page does not scroll; at 1280 px and 480 px the layout did not change. Below 760 px the window scrolls, the order is panel 3, 2, 1, and panel 3 has the link `Back to the steps`.
  When no step is selected (view mode, and edit mode without the add form), the order is panel 2, 3, 1 and panel 3 has no link back (audit 2026-12-06; tested with Vitest, seen in Chromium at 480 px in edit mode).
- `/sessions/<id>/scenarios/<key>/edit` is edit mode: panel 1 stays, panels 2 and 3 are the editor (see "Scenario editor"). A move out of edit mode loads the list of panel 1 again.
- Tested with Vitest (`ScenarioWorkbench.test.tsx`, `ScenarioPanels.test.tsx`, `ScenarioStepDetail.test.tsx`), also a key with a blank and `ü`. Seen in Chromium on macOS (2026-12-05, Vite dev server against `ui` of an earlier build, a copy of the IT session `session-edit`, light theme): panel 1, 2 and 3 at 1280 px, a step at 1280 px and 900 px, the order 3, 2, 1 and no horizontal scroll at 480 px.
  Not tested in a browser: the empty state, the open forms in the panel heads, the undo line, the dark theme, a scenario of 200 steps, a screen reader.

Differences between the WP-16 pages and the design text (the design section "Changes during the build" gives the reasons):
- Scenario workbench between 760 px and 1099 px: panel 1 stays a row over both columns, the first row. It is not a select, because it holds `Record a scenario` and the recording line. It is the first row because the user selects a scenario there before the steps and the detail (N-6).
- Workplace between 760 px and 1099 px: the panel `Runs` stays a row over both columns. It is not hidden, because it holds the run command.
- Run workbench between 760 px and 1099 px: panel 1 stays a row over both columns, the first row (N-6). It is not a select, because it holds the verdict and `Run details` (final review I-2).
- The page `Names` stays a list of rows, not a table.
- A stopped run gives no failure row in `Needs action`. The verdict of a run is the first match of `No result`, `Stopped`, `<n> failed`, `<n> no golden`, `Passed`.
- Each screen has one primary button. A button that writes a file has the second text `You can take it back.` as its accessible description.
- The pages remove the server prefix `scenario:` from a refusal text, as they remove `approve:` and `record:`.

Pages (all data comes from the files of the session folder; the page shows new data after a reload or a click on a link):

| Route | Shows |
|---|---|
| `/` | one panel `Sessions` with one row for each session: the status mark, the name, the path of the folder (mono), the status word, the count of scenarios, and the first failed scenario with the time or the time; the button `New session` (primary) in the head. A new session shows `No scenario yet`. The error of a damaged session shows in an alert row (a mark and a seam, no tinted box) below its row. A missing folder shows the name, `Folder not found: <path>` and `Remove from the list` in an alert row, and no link. The old cards are gone. Tested with Vitest; not tested in a browser |
| `/sessions/new` | one panel `New session` of 640 px at the left (from 1100 px; below it, the full width): the tabs `Create` and `Add a present folder` and their forms. Fields, texts and requests did not change. Not tested in a browser |
| `/sessions/<id>` | the session workplace (see "Session workplace" above): `Needs action`, `Last run` and `Runs`. The button `Run all` is the run control of the top bar (see "Live page of a run"). A new session without a scenario shows a hint with a link to the Scenarios page, not an alert; another damage of the session files shows an alert row with the error |
| `/sessions/<id>/scenarios` | the scenario workbench (see "Scenario workbench" above). The address goes on with replace to the first scenario. Without a scenario: `No scenario yet` in panel 1; a damaged suite that gives no scenario shows the error |
| `/sessions/<id>/scenarios/<key>` | the workbench with this scenario: its steps in panel 2, the file, the description, the time limits and the ignore rules in panel 3 |
| `/sessions/<id>/scenarios/<key>/edit` | the scenario workbench in edit mode (WP-12, R-60; WP-16, R-70): in panel 2 the step list with `Move up`, `Move down`, `Delete`, `Restore` and `Add step`, `Cancel` and `Save`; in panel 3 the form of the selected step with the component list, and the tab `Scenario settings` (description, time limits, ignore rules). A save sends a dry run first. See the section "Scenario editor" |
| `/sessions/<id>/scenarios/<key>/<step>` | the workbench with this step in panel 3: its action, its golden changes and its history in the kept runs |
| `/sessions/<id>/names` | one panel `Names`: the three facts as fact rows, `Write baseline` alone at the right with its question and its undo line, then one row for each component with its proposal (a row opens its fields; a password field shows no text), and `Download names.patch`. Tested with Vitest; not tested in a browser |
| `/sessions/<id>/runs` | one panel `Runs` with a table over the full width: `Time` (a link to the run that covers the row), `Label`, `Status` (mark and word), `Failed` (`failed/total`) and `First failed scenario`. Runs of the same minute show seconds. A run in progress shows `Running`, a stopped run shows `Stopped` (the files keep ERROR), a run without a result `No result`; these three have no count and no first failed scenario. Home and the workplace show the same words. No run: `No run yet`, `Start this command in a terminal on the PC of the application.` and the command (tested with Vitest). Below 760 px only the box of the table scrolls sideways, not the page; a box that scrolls is the region `Runs table` and a Tab stop (audit 2026-12-06; seen in Chromium at 320 px: the page 320 px wide, the table box 425 px, a click on a row cell hits the link of the row). These pages open no stream of their own; while a run of the session is in progress, the one stream of the session frame stays open on them |
| `/sessions/<id>/runs/<run>` | the run workbench (see "Run workbench" above). The address goes on with replace to the first failed step, else to the first scenario |
| `/sessions/<id>/runs/<run>` while the run is in progress | the live workbench on each address of the run, also of a scenario or a step (see "Live page of a run" above). A run in progress that the `Runs` page lists opens this page |
| `/sessions/<id>/runs/<run>` of a run without a result | panel 1 with `No result`; panels 2 and 3 are one panel with `The run has no result. If it has a log, the end of it shows below.` and the `cliOutput` (the end of `cli-output.log`; focus with the Tab key, label `End of the log of the run`). A run with a result and no scenario shows `No scenario ran` |
| `/sessions/<id>/runs/<run>/<key>` | the workbench with this scenario: its steps in panel 2, its status, note and error in panel 3. A key that is not in the run shows `no scenario <key>` in panel 3 |
| `/sessions/<id>/runs/<run>/<key>/<step>` | the workbench with this step in panel 3: the tabs (the differences, the log hits, the screenshot, and the thread dump or the error; the tab `New golden`), the history strip and `Approve this step` (see "Approve in the UI") |
| `/sessions/<id>/settings` | the panel `Settings` with the form (name, `keepRuns`, the basic suite fields), the panel `Suite` with the folder and the suite fields that the form does not edit (read-only, as fact rows), and the panel `Remove` with `Remove from the list` (the files stay). From 1100 px the form and `Remove` are a column of 640 px and `Suite` is beside them. Tested with Vitest; not tested in a browser |

An error page (a failed load, a missing page, a request without the token) is one panel with an alert row and the link `Back to sessions` to Home. Not tested in a browser.

Data of a run in progress (WP-11, R-55; tested with unit tests; the live page showed it in Chromium, see "Live page of a run"). A run folder whose `run.lock` is held
has `running: true` in the run list and in the run summary, also after `job-result.json` is written. Without `job-result.json` its status is `NO_RESULT`. The API also gives the scenario and the step of a scenario that is done
in a run in progress, from `job-progress.json` or from the final `run-result.json` of the scenario folder. A scenario that is not done gives 404
(`the scenario is still in work`). A run without a result that is not in progress has `cliOutput`: the last 40 lines (8 KB at most) of `cli-output.log`. The child writes this file in the native charset of its platform. The server decodes it with the system property `native.encoding` when the JVM has it and knows the charset, else with the default charset of the JVM (unit tests with a given charset; the property on a JDK 21 on Windows is not tested).

The `Run` button and the statuses `Running` and `Stopped` are tested with unit tests (Vitest) and by hand in Chromium on macOS with the demo application (2026-12-01, the `Run` button of the Overview before WP-16): a click opened the run page, and during the run the Overview and the Runs page showed `Running` (the Overview is now the workplace). The run control in the top bar (WP-16) is tested with Vitest only. The live page showed `Running`, `Waiting` and the `Stopped` page in Chromium (2026-12-01, see "Live page of a run").

### Shared machine (WP-14, R-73 to R-77)

One Windows machine can serve people and a pipeline together. People record and run scenarios in the web UI. A pipeline job runs `run --session` on the same machine.
The reference parts are in other sections: "Session folder" (options, exit codes, `--wait`), "Build folder", "Origin", "Result copy for a job", "Web UI" (the requests) and "Shared machine on the pages".
This section gives the use and the limits.

1. **Layout.** Use one folder for the tool (the two jars). Use one session folder for each product. Each session has one default build folder (`build.default`)
   and, if people choose between builds, one folder of builds (`build.dir`: each subfolder is one build). The suite file names the build with the token `{build}`.
   Example: `D:\smoker\` with the jars, `D:\smoker\sessions\p2\` with `session.json` and `suite.json`, `D:\apps\p2\current\` and `D:\builds\p2\4711\`. Not tested on Windows.
2. **The runner.** The job must run in the desktop of a user who is logged on, not as a Windows service: a Swing application needs a desktop.
   `ui` and the job must run as the same Windows user, so that both use the same home folder (`<user home>\.smoker`, or one `--home` for both). A different home folder is a different machine lock.
   What a Swing application does in a service (Session 0) is not tested. The home folder holds `machine.lock` (the lock, no content), `wait\` (the files of the jobs that wait, written by the jobs; the server only reads them), `sessions.json`, `settings.json` and `undo\`.
3. **The job.** Example for GitLab and PowerShell (not tested; a GitLab runner on the machine and `artifacts:reports:junit` with the copied file are not tested):

   ```yaml
   smoke:
     tags: [smoke-pc]
     script:
       - java -jar D:\smoker\smoker-cli.jar run --session D:\smoker\sessions\p2 --agent D:\smoker\smoker-agent.jar --wait 900 --origin "pipeline $env:CI_PIPELINE_ID, $env:CI_COMMIT_SHORT_SHA" --copy-to smoke-result
     artifacts:
       when: always
       paths: [smoke-result/]
       reports:
         junit: smoke-result/junit.xml
   ```

   A job on a PC with a code page that cannot carry a character of the path can start with `--encoded-args` (see "Paths with characters outside ASCII"). The agent jar path must be carried by the code page.
   `--wait 900` makes the job wait up to 900 s for the machine. `--origin` shows in the run list of the UI. `--copy-to` puts the result files in the folder of the job, so that the pipeline can keep them. `--copy-to` needs a folder that does not exist yet or is empty.
   Add `--build <folder>` to test a build other than `build.default`.
4. **The exit codes.** 0: each scenario passed. 1: a scenario failed, or a person stopped the run. 2: a wrong argument or file, a failed command of the suite, or a failed copy. 3: the machine was busy and the job did not start.
   Exit code 3 is "busy", not "failed": no application and no `before` command started, no run folder was made, and the golden files did not change. Let the pipeline treat it as a retry, not as a failed test.
5. **`keepRuns`.** The runs of jobs and the runs of people share one list in the session. Set `keepRuns` to the number of runs that the team needs: a run of a job can delete an older run of a person.
6. **A running application (WP-15, R-83).** A running application holds the machine. The agent in it holds an exclusive lock on `<home>/app/app.lock`, and `<home>/app/app.json` is its record.
   A fresh `run --session` or `record --session` takes `machine.lock` as before, then tests the application. If an application runs, the command gives up the lock.
   With `--wait` it keeps waiting (its wait files stay in `<home>/wait/`); else it gives exit code 3 and `run: the machine is busy: an application is running (<session folder>)` (`record:` for a recording), and it makes no run folder.
   A held lock with no `app.json` shows `(no record of its session)` (see "Running application", item 5b). A damaged `app.json` with a held lock shows `(unknown session)` in the busy text. If `app.json` is there and the lock is free, the application ended: the command prints `<command>: clean-up of the ended application of <session folder>` (`of unknown session` for a damaged `app.json`), runs the clean-up, deletes `app.json` and goes on.
   The clean-up is described in "Running application". An error of a clean-up step is printed and does not stop the command. Tested with fake records and a lock held by a child process in `RunningAppTest`, `MachineLockTest`, `MainTest`, `RecordSessionTest` and `AppCommandTest`; tested also in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product`.
7. **The limits.**
   - One application at a time for all products on the machine, not for one session. A job for product B waits while a person records product A.
   - The waiters have no order: the first one that tries after the release gets the machine. A `Run all` in the UI can get it before a job that waits.
   - A recording that nobody ends holds the machine, and each job waits until its limit. The UI has no cancel for a waiting job.
   - A person can stop the run of a job in the UI, as each run. The job then ends with exit code 1.
   - The step history of a scenario mixes the builds. The run list shows the build of each run.
   - A job that is killed leaves its wait files until the next `run --session` that gets the machine deletes them. An application that lives after a killed command line process (WP-13, M-4) is not covered by the lock.
   - `Run all` and `Record` in the UI answer 201 before the child process holds `machine.lock`. A job on the command line can take the machine in that gap. The child of the UI then ends with exit code 3.
     From the code: a run leaves its run folder with `cli-output.log` and no result, so it shows as `No result` with the text of the log (`run: the machine is busy`). A recording has cleared `record/` before it started the child, so the child that ends with exit code 3 leaves no recording, and the page shows `No recording.`
     This case is accepted. It is not tested (not in the IT, not in a browser).
   - The pages read the session again each 4 s only while `Run all` is not free for the reason `active`, `activeRecord` or `machine`. A job that starts to wait while the page shows a free `Run all` shows at the next load of the page. A hidden page does not read.
   - A start of the UI is refused with 409 `run: the machine is in use` when the lock is held and no listed session explains it (a run of a session that is not in the list, or the gap above).
   - Not tested: Windows, a build folder on a network drive, the time of last change of a folder on NTFS as the order of the build list, a real CI runner.

Tested (macOS): `SelfTestIT#aJobWaitsForTheMachineAndUsesItsBuild` with the demo application: a recording holds the machine, two jobs without `--wait` give exit code 3 and no run folder, a job with `--wait` and `--origin` and `--copy-to` shows as `waiting` in two sessions, runs after the recording, and copies its result; the build list; a `Run` from the UI with a second build writes its log in that build folder; a `--wait 1` job gives exit code 3 after 1 s; two waiting jobs run one after the other and their times do not overlap.
The IT checks the first appearance of the `waiting` entry with a limit of 30 s, not 5 s.

### Running application (WP-15, R-80 to R-85)

A running application is an application that stays up between jobs. Use it when the start of the application takes long and a person works at the PC.
A pipeline uses fresh jobs (`run --session` as before). This section describes `app start`, `app connect`, `app close`, `app disconnect`, `app restart` and `app list`. A job in the running application is in "Run in the running application".

1. **The Java of the tool.** The command `app` needs a JDK as the Java of the tool, version 17 or later (module `jdk.attach`).
   On a JRE each sub-command gives exit code 2 and `app: this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)`. The application needs no change.
   A Java 21 application prints a warning at the first connection (`app connect`); `-XX:+EnableDynamicAgentLoading` in its command hides it, and a later Java version can need that option (not tested).
2. **The folder `<home>/app/`.** `app.lock` (the lock, no content; the agent in the application holds it), `app.json` (the record), `app-output.log` (the output of the application, new at each `app start`),
   `agent.cfg` and `ack.json` (the configuration and the answer file of the last call), and `before-<n>.log` and `after-<n>.log` of the commands of the suite.
3. **`app start --session <folder> --agent <jar> [--build <path>] [--home <folder>]`.**
   1. The command reads `session.json` and the suite file (the suite can have no scenario) and resolves the build as `run --session` does.
   2. It takes `machine.lock` without a wait. A running application of any session gives exit code 3 and `app: the machine is busy: an application is running (<session folder>)`.
      An ended application is cleaned up first.
   3. It runs the `before` commands of the suite. A failed command gives exit code 2, and the `after` commands run.
   4. It writes `app/agent.cfg` with `mode=idle`, `appLock`, `ack`, `agentId` and the suite keys `locale`, `timeZone` and `lookAndFeel` that the suite sets. No other suite key is in the file.
   5. It starts the application as `run --session` does (the token `{agent}`, `workDir`). The output goes to `app/app-output.log`. The input is the null device (`NUL` on Windows, `/dev/null` else).
   6. It waits at most 60 s for the answer file of the agent. The agent writes it in `premain`, so the time covers only the start of the JVM; the command does not wait for the main window.
      No answer, or a process that ends before it answers: the command stops the process tree, runs the `after` commands and stops the background processes. Exit code 2 and `app: the application did not start: <reason>`.
   7. It accepts the `pid` of the answer only when it is the process that the command made or a descendant of it. Else exit code 2 and `app: the application did not start: the agent answered for the process <n>, which is not the application that was started; the agent of the process <n> left the application`; the process tree that the command made is stopped. The process that answered got `leave` (a call to its agent), so it does not keep the lock. If it does not answer, the text says `did not answer to leave; it keeps the lock until that process ends` and the state is a lock without a record (item 5b).
      It writes `app.json` (`kind` `started`, `session`, `pid` of the JVM from the answer, `pidStarted` (the exact start time of `pid`), `launcher` with the start time, `since`, `name`, `java`, `agentId`, `agentJar` (the absolute path of the agent jar), `build`, `suite` and the `background` processes with their start times) and ends with exit code 0.
      The application and the background processes stay up.
4. **`app close [--agent <jar>] [--home <folder>]`.** The call of the agent loads an agent jar into the application. The command uses `--agent` when given, else `agentJar` of the record (the jar that `app start` loaded).
   A record without `agentJar` and no `--agent` give exit code 2 and `app: the record has no agent jar: give --agent`. An `agentJar` that is no file any more gives exit code 2 and `app: the agent jar of the record is not a file: <path>: give --agent`; no force stop runs then.
   1. It takes `machine.lock` as a control command: a job in progress holds it, so the command gives exit code 3 and `app: the machine is busy`.
   2. No record: `app: no running application`, exit code 0. An ended application: the clean-up runs (below), exit code 0.
   3. `kind` `connected` gives exit code 2 and `app: the application is connected. Use app disconnect.`
   4. The command calls the agent with `mode=stop` and the `stopTimeoutMs` of the suite (default 10000). The agent stops the application with its three stages.
      The command waits for the free `app.lock` at most `3 x stopTimeoutMs` and at most 30 s (decision of the owner, 2026-12-08).
   5. If the lock is still held, the command stops by force: the process tree of `launcher`, only when the process with that id has the start time of the record, and the process `pid`, only when its start time is exactly `pidStarted`.
      A record without `pidStarted` gets no force stop of `pid`. Another process that got the id later is not stopped. The command also refuses to stop a process of another user (when Java tells the user of both). It waits 5 s for the free lock.
      The command never stops by force the process 1 (or a lower id), its own process or an ancestor of its own process: the tree of process 1 holds all processes of the user.
   6. If the lock is still held: exit code 2 and `app: the application did not end`. The record stays and no clean-up runs.
   7. Else the clean-up runs, `app.json` is deleted, and the command gives exit code 0. A stop call that fails (no answer, the agent refuses, or an error) is printed and the command goes on to the force stop.
5. **`app list [--home <folder>]`.** It prints one line `<pid> <name>` for each Java process of the user that `app connect` can take. It leaves out the tool itself: the own process, each name that starts with `smoker.cli.Main` and each name that has `smoker-cli`.
5a. **`app connect --session <folder> --agent <jar> --pid <n> [--build <path>] [--home <folder>]` (`Connect…` in the UI).** It makes an application that the user started the running application of the session.
   1. It reads the session and the suite and resolves the build as `app start` does. The build starts nothing: it says which build the application is. A suite with `{build}` and no build gives exit code 2 (`app: the suite has {build}: give --build, or set build.default in session.json`).
   2. It takes `machine.lock`. The process id must be in the list of `app list` now, else exit code 2 and `app: no Java process <n> of this user`.
   3. It reads the system properties of the process. `java.awt.headless=true` gives exit code 2 and `app: the process <n> is headless`; the agent is not loaded.
   4. It writes `app/agent.cfg` (`mode=idle`, `appLock`, `ack`, `agentId`), loads the agent and waits at most 10 s for the answer. A refusal of the agent (for example `the process has no Swing event thread`), no answer or an error of the attach call gives exit code 2 and `app: <reason>`.
   5. The `pid` of the answer must be the `--pid` of the command. Else exit code 2 and `app: the agent answered for the process <a>, not for the process <n>`; no record is written. The command then sends `leave` to the agent of `--pid` and prints `app: the agent of the process <n> left the application` (or `did not answer to leave; it keeps the lock until that process ends`).
   6. It writes `app.json` with `kind` `connected`, `pid`, `pidStarted` (the exact start time of `pid`), `name` (from the list), `java` (from the answer), `build`, `agentJar` and `since`. It has no `launcher`, `suite` or `background`. When the write fails, the command sends `leave` to the agent and prints `app: cannot write the record of the application: <reason>; the agent left the application` (or `the agent did not answer to leave; it keeps the lock until that process ends`).
5b. **`app disconnect [--agent <jar>] [--home <folder>] [--pid <n>]`.** `kind` `started` gives exit code 2 and `app: the tool started the application. Use app close.` Else the command calls the agent with `mode=leave` (the keys `mode`, `ack`, `agentId` only), waits at most 10 s, and deletes `app.json`.
   The application keeps running. With no answer and a lock that is still held, the record stays (the state stays `RUNNING`), and the command gives exit code 2 and `app: the agent did not answer; the application keeps the lock and the record stays. End the application, or run app disconnect again.` With no answer and a free lock, the record is deleted, exit code 2.
   **A lock without a record.** Then a process holds `app.lock` and `app.json` is not there (a record that someone deleted, a start that did not finish, an `app start` that refused a foreign answer and could not tell its agent to leave).
   The machine is busy, as for a running application: a fresh job gives exit code 3 and `<command>: the machine is busy: an application is running (no record of its session)`; `run --running` gives `run: no running application of this session`; no clean-up runs.
   `app start` and `app connect` give exit code 3, and `app close`, `app restart` and `app disconnect` give exit code 2, with the line `app: an application holds the application lock and has no record. End that application, or leave it with: app disconnect --pid <pid> --agent <agent jar>`.
   Two ways out. End the application by hand: its lock goes, and the next command finds no application. Or run `app disconnect --agent <jar> --pid <n>` (`app list` shows the process ids): the agent in that process leaves, the application keeps running, and the lock goes. The tool stops no process.
   After the answer the command waits 2 s for the free lock. If the lock is still held (the process `<n>` is not the holder, because the agent answers `ok` also in a process that holds no lock), the exit code is 2 and the text is `app: the process <n> does not hold the application lock; the lock is still held`. The agent jar stays loaded in that process and does nothing.
   For an application that the tool started, `app disconnect --pid` runs no `after` command and stops no background process of the suite: the user ends them. An `app.lock` that cannot be opened (rights, a file system without locks) also gives this state when no record exists: repair the rights or delete `app.lock`. A refused `app start` sends `leave` only to a process that `app list` shows.
   A held lock is tested twice (250 ms apart) before a fresh job is refused, as for the end of an application.
   `--pid` with another state gives exit code 2 and `app: --pid is only for an application that has no record`; `--pid` needs `--agent`. Tested in `AppCommandTest` (a fake application); not tested: Windows, a real application.
5c. **`app restart [--agent <jar>] [--home <folder>]` (`Restart` in the UI).** It works for each kind. It takes `machine.lock` as a control command (exit code 3 during a job).
   It reads the session and the build of the record first: a session that cannot start the application does not end it. Then it stops the application as `app close` does (stop call, wait, force stop; the force stop takes the process `pid` only when its start time is exactly `pidStarted`).
   The lock still held gives exit code 2 and `app: the application did not end`. Else the clean-up runs and the command does the steps 3 to 7 of `app start` with the session and the build of the record.
   The new record has `kind` `started`, also for a connected application: **the process of a connected application ends and the suite starts the application** (the `before` commands run). If the user started the application in another way (a script, an IDE), it comes back as the suite starts it. An ended application is cleaned up first, and then the command starts it again (a note `app: restart: the application had ended` shows). No record gives exit code 2 and `app: no running application to restart`.
   `app disconnect` and `app restart` use `agentJar` of the record when they get no `--agent`.
   Security: `Connect…` loads code into a process of the user. The server binds `127.0.0.1` and needs the token. Another user of the PC who has the token can do the same, as with each write of a session.
   The process name can hold program arguments. A password in an argument of the program shows in `app list`, in the `Connect…` panel and in `app.json`. The rule of F-19 covers `JPasswordField` only.
6. **The clean-up of an ended application.** It runs when `app.json` is there and the lock is free: in `app close`, `app disconnect` and `app restart`, and in each command that takes the machine lock (`run --session`, `record --session`, `app start`, `app connect`).
   For `kind` `started` it runs the `after` commands of the suite of the record with the build of the record. Then it waits at most 5 s (one limit for all) for each background process of the record to end by itself, and it stops each one that lives and whose start time matches.
   For `kind` `connected` it only deletes `app.json`. Each step is best effort: an error is printed and does not stop the command.
7. **A job in the running application, and the machine.** `run --session --running` and `record --session --running` start no application. The job starts with the reset step, has no retry in a new JVM, reads the log from the start of the job, and leaves the application as it is (see "Run in the running application" and "Record in the running application").
   So a session that uses a running application needs a reset scenario that brings the application to its base state. State that the reset does not undo goes into the next job.
   A running application holds the machine (see "Shared machine", item 6). A fresh job of each session waits or gives exit code 3. Close or disconnect before a pipeline needs the machine.
7a. **Windows check.** WP-15 is complete. A scripted round and a click round on `p2.product` (Windows 11, JDK 25 as the Java of the tool, JRE 8 for the product, Chrome) passed on 2026-12-09: connect, runs, a recording with a real click, disconnect, start, restart, close, a job that waits, and Ctrl+C on `ui` (`docs/wp-15-windows-report.md`). Where an item below says "Not tested: Windows", the report has the facts of those rounds.
8. **Known limits.**
   - The start of a started application has no log check and no `startup` step.
   - **Session 0.** `app list` and `app connect` from Session 0 (a Windows service, for example a CI runner that operates as a service) do not see a Java process of the desktop session of the user: `app list` prints no line (seen on Windows 11 on 2026-12-09, same user). So a runner that operates as a service cannot connect to an application on the desktop. It can still use `app start`, and a fresh job (`run --session`) works from Session 0.
   - A new agent jar does not replace the agent of a running application, also not of a connected one: the agent keeps the identity of the first jar (`agentId`), and a new connection with a new jar gets `the application has another version of the agent`. End the application too (close it, or disconnect and end it yourself), then start or connect again.
   - A record without `pidStarted` (a record of a build before the final review of WP-15) gets no force stop of `pid`. If the application hangs and the process of `launcher` is gone, `app close` and `app restart` give exit code 2 and `app: the application did not end`. End the process yourself: the next command cleans up. Or run `app disconnect` and `app connect` (a connected record only): they write a new record with the field.
   - **Folder names on Windows.** The tool sends each path to a child process and to the agent in an ASCII form (F-36). Limits that stay: the agent jar and the class path need a code page that carries their characters. See "Paths with characters outside ASCII".
   - A lock without a record blocks each fresh job like a running application. How to leave it: item 5b. Tested with fake applications and a child process that holds the lock; not tested: a real application, Windows.
   - An `app.lock` that cannot be opened counts as held, not as the end of the application, so a read error never starts a clean-up.
   - The agent refuses `idle` when the lock file of the call is not the lock file that it holds (`the application lock is held for another lock file: <path>`), for example a connection from a second home. It tries to take the lock three times, 100 ms apart.
   - A running application that the user forgets blocks each pipeline job and each other session.
   - After `Disconnect` the agent classes stay in the JVM. They do nothing.
   - A HANG leaves the application as it is. Use `Restart`.
   - `Restart` of a connected application starts it as the suite says, not as the user started it.
   - The process list shows the name that the JVM gives. Two copies of one product differ only in the process id.
   - The application of `app start` is a child of a command that ends. A terminal or a service that ends its whole process tree ends the application too (seen with Rex: a command of Rex ends its process tree, so use `ui` and `app start` in an open window).
9. **Not tested.** Tested on macOS with a fake application (also one that takes the agent through a fake attach call) in `AppCommandTest` and `ProcessIdsTest`, and in the IT with the demo application (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: `p2.product`, Windows,
   a native launcher that starts the JVM as a child (the force stop of the tree is from the design, not run), a Java 21 application (it prints a warning at the first connection), a tool on Java 8 (the `app` commands are refused there).
   On a Java 8 test JVM (`-Djvm=<JRE 8>`) the tests that need `ProcessHandle` are skipped.

### Suite file

`run --suite <file> [--build <folder>]` runs many scenarios in one application start. It also runs commands around them: a simulator
before the scenarios, a reset between them, a clean-up after them. The demo has an example:
`smoker-demo/suite/suite.json`.

```json
{
  "app": "java -Ddemo.simPort=5555 -Ddemo.log=demo.log -jar ../target/smoker-demo.jar",
  "workDir": ".",
  "agentConfig": { "log": "demo.log", "failLevel": "ERROR", "stopTimeoutMs": 10000 },
  "before": [
    { "command": "sh ../sim/start-sim.sh ../target/smoker-demo.jar 5555", "background": true, "readyPort": 5555, "readyTimeoutS": 30 }
  ],
  "reset": [ { "command": "java -cp ../target/smoker-demo.jar smoker.demo.DemoSimulator --send 5555 RESET", "timeoutS": 20 } ],
  "resetScenario": "reset.json",
  "after": [ { "command": "java -cp ../target/smoker-demo.jar smoker.demo.DemoSimulator --send 5555 QUIT", "timeoutS": 20 } ],
  "scenarios": ["sim-a.json", "sim-b.json"]
}
```

| field | meaning | default |
|---|---|---|
| `app` | command line of the application, as `--app`, with the token `{agent}` | required |
| `workDir` | working directory of the application and of all commands | the current directory of the CLI (for a run from the UI, the current directory of the `ui` command: the child process inherits it) |
| `agentConfig` | agent keys: `log` (a string or an array of strings), `logPattern`, `failLevel`, `failRegex`, `allowRegex`, `logCharset`, `screenshots`, `edtHangMs`, `stopTimeoutMs`, `stopOnFail`, `locale`, `timeZone`, `lookAndFeel`, `windowSize` | none |
| `before` | commands that run before the first application start, in sequence | none |
| `reset` | commands that run between two scenarios and before each later application start | none |
| `resetScenario` | scenario that the agent replays between two scenarios, without a snapshot | none |
| `after` | commands that run at the end of the suite, always | none |
| `scenarios` | scenario files and folders in run sequence; a folder gives its `*.json` files in name sequence, without golden files | required |

#### Build folder (WP-14, R-75)

`session.json` can have the field `build`, an object with `default` (the build folder of a run that names no build) and `dir` (a folder; each plain subfolder is one build). Each key is optional, but `build` needs one of them. An unknown key is an error. A relative path is relative to the session folder. The reader does not test that the folders exist.

The suite file can have the token `{build}` in `app`, in `workDir`, in the `command` of each `before`, `reset` and `after` entry, and in each `agentConfig.log` value.
The tool replaces each `{build}` with the absolute, normalized path of the build folder, as plain text. It adds no quote: for a path with a space, write the quotes in the suite file (`"\"{build}\\p2.exe\" -vmargs {agent}"`).
The token in `scenarios` or in `resetScenario` is an error of the suite file (`suite: {build} is not permitted in '<field>'`).
A command that starts nothing reads the suite file without a build (`lint --session`, `approve`): for them the token stays as text.

`run --suite`, `run --session` and `record --session` take `--build <folder>` (absolute, or relative to the current directory). The tool chooses the folder like this:

| the suite has `{build}` | `--build` | `build.default` | result |
|---|---|---|---|
| yes | given | any | the folder of `--build` |
| yes | not given | set | the folder of `build.default` |
| yes | not given | not set, or `run --suite` | exit code 2: `run: the suite has {build}: give --build, or set build.default in session.json` |
| no | given | any | exit code 2: `run: --build needs the token {build} in the suite file` |
| no | not given | any | as before; the run records no build |

The build must be a folder when the tool checks it, else exit code 2 (`run: the build is not a folder: <path>`). An empty `--build` or a text that is not a path gives the same text. The check comes before the machine lock. `run --session --wait` checks it again when it has the lock.
`record` uses the prefix `record: ` in these texts. `run --scenarios` (one application, no suite file) takes no `--build`.

#### Origin (WP-14, R-76)

`run --session ... --origin <text>` names the starter of the run, for example `pipeline 4711, a1b2c3d`. The text has 1 to 200 characters and no control character, else exit code 2 (`run: --origin must have 1 to 200 characters and no control character`). `--origin` needs `--session`. The tool gives the text no meaning.
`job-result.json` and `job-progress.json` have the field `origin` (absent without `--origin`) and the field `build` (the absolute path; absent when the suite has no token). `run --suite --build` writes `build` too. `record.json` has `build`. The wait file of `--wait` has both. The IT checks the origin in the `waiting` entry of the server; the build showed in a browser on macOS.
`report.html`, `junit.xml` and the matrix report do not change.
Tested (macOS, unit tests in `MainTest`, `SuiteRunnerTest`, `RecordSessionTest`): the default build, the option, the errors above, a build folder removed during the wait, and the fields in the files. Not tested: Windows, a build path with a space or a `$`.

#### Result copy for a job (WP-14, R-77)

`run --session ... --copy-to <folder>` copies the result files of the run to `<folder>`, so that a pipeline job can keep them as artifacts.

- `--copy-to` needs `--session` (`run: --copy-to needs --session`). The path is absolute, or relative to the current directory.
- `<folder>` must not exist, or must be an empty folder, else exit code 2 (`run: --copy-to is not an empty folder: <path>`).
  `<folder>` must not be in the session folder, else exit code 2 (`run: --copy-to must not be in the session folder`).
  Both checks come with the other option checks, before the machine lock: a busy machine and a wrong `--copy-to` give exit code 2.
- After the tool wrote the reports and deleted the old run folders, it copies each file and folder of `runs/<id>/` to `<folder>`, except `run.lock` and `stop-request`.
  It holds the machine lock during the copy. The copy runs when the run folder has an entry other than `run.lock`, also when the run has no result.
  It copies no symbolic link (skipped). It is meant to skip a Windows junction too: the unit test `SessionRunsTest.copyRunSkipsAJunction` checks it on Windows only. It did not run yet (it runs in the Windows CI).
- A copy error prints `run: copy: <reason>` (the file and the reason, without the name of the Java exception). The exit code is then 2, also when the run gave 0 or 1.
- Exit code 3 (the machine was busy) makes no run folder and no copy.

Tested (macOS, unit tests in `MainTest` and `SessionRunsTest`): the checks, the copy after a run with exit code 0 and 1, the skip of the two control files, symbolic links, a copy error (read-only target), a busy machine.
Not tested: Windows (the junction test did not run yet), a copy during a stopped run, the copy of a very large run folder.

A command is an object:

| field | meaning | default |
|---|---|---|
| `command` | command line; the CLI splits it as it splits `--app` | required |
| `timeoutS` | time limit of a command that the CLI waits for | 60 |
| `background` | `true`: the CLI keeps the process in operation and does not wait for its end; only in `before` | false |
| `readyPort` | the CLI waits until `127.0.0.1:<port>` accepts a TCP connection; only with `background` | none |
| `readyTimeoutS` | time limit of the wait for `readyPort` | 60 |

Rules:

- A relative path in `scenarios`, `resetScenario` and `workDir` is relative to the folder of the suite file.
- A relative path in a command or in `agentConfig.log` is relative to `workDir`.
  The CLI resolves the first word of a command against `workDir` only when it is a regular file. Write the file
  extension: `sim\stop-sim.bat`, not `sim\stop-sim`.
- `app` and each `command` must not be empty and must not contain a line break. `stopTimeoutMs` and `edtHangMs` are
  whole numbers, 0 or more. `screenshots` is `"evidence"` or `"off"`. `stopOnFail` is `true` or `false`, without quotes. `locale` is a language tag and
  `windowSize` is `<width>x<height>` (see "Stable conditions"); a wrong value gives `suite: <message>`.
- The names of the scenarios are compared without regard to case: `Login.json` and `login.json` are the same name.
- The file names of the scenarios, without the extension, must be different. Each name is the name of a result folder.
- The CLI checks the suite file, each scenario file and each golden file before it runs the first command.
  An unknown field, an unknown `agentConfig` key or a wrong file gives a message and exit code 2.
- `run --suite` permits only `--agent`, `--out`, `--strict`, `--timeout` and `--label`. Each other option gives
  `run: --<option> is not permitted with --suite; put it in the suite file` and exit code 2. The exception is `--only`: with `--suite` it gives `run: --only needs --session` and exit code 2 (`SuiteRunnerTest.onlyWithSuiteNamesTheSessionOption`).
- The CLI puts the agent option at the token `{agent}` in `app`, or after the first word. A fixed `-javaagent` line
  in `eclipse.ini` does not operate with `run`: each application start has its own configuration file.
  For a launcher, write `myapp.exe -vmargs {agent}`.
- `--timeout <s>` replaces the time limit of each scenario (the time limit of the stop is added).

Sequence:

1. The CLI runs the `before` commands. The output of command *n* goes to `<out>/before-<n>.log`.
   A command that fails, or a `readyPort` that does not open, gives exit code 2 and no scenario runs.
2. The CLI starts the application with the scenarios that have no verdict. The agent runs them one after the other.
3. Between two scenarios the agent does the reset step. It closes the dialogs, runs the `reset` commands
   (output in `<out>/<next scenario>/reset-command.log`; on JRE 8 a command that times out gives the text
   `reset command <k> timed out; child processes can remain`) and replays `resetScenario`. The result of the step has the
   step id `reset`. A step of the reset that is not PASS gives that status to the next scenario.
4. The agent stops the application after a scenario with the status FAIL, HANG or ERROR. It does not run the scenarios that remain.
5. The CLI runs the `reset` commands, and starts the application again for the scenarios that have no verdict.
6. The CLI runs the `after` commands, also after an error and after Ctrl+C. A failed `after` command does not stop the others.
   Then it stops each background process. On Java 9 or later, this includes the child processes. On Java 8, only the
   process stops: the CLI prints `cannot stop child processes on Java 8: use an 'after' command` and the exit code is 2.
   Stop the simulator with an `after` command in this case.
   Before it stops a background process, the CLI waits up to 5 s for the end of all of them. An `after` command
   that stops the simulator can leave its wrapper script alive for a short time.
   Ctrl+C does not skip this step: the CLI waits for the time limits of the `after` commands before it ends.
   An error in the run itself (for example an application that cannot start) gives exit code 2. The CLI still writes
   the reports and `suite-result.json`; a scenario without a verdict has the status ERROR,
   except a scenario that waits for its retry: it keeps its result of the shared JVM (it can be FAIL) with the note
   `failed in a shared JVM; not run again: <reason>`. If the CLI cannot write the reports, it prints
   `suite: cannot write the reports: <message>` and the exit code is 2.
7. The CLI writes `junit.xml`, `report.html` and `suite-result.json` and prints `application starts: <n>`.

Retry rule. A scenario that is the first of a launch runs in a new JVM. Its result is its verdict.
A scenario that runs later in a shared JVM and gets FAIL, HANG or ERROR has no verdict yet.
The CLI moves its result folder to `<out>/<name>.shared/` and runs the scenario first in the next launch.
The result of that launch is the verdict. The verdict has a note in the reports and in `suite-result.json`:

- `failed in a shared JVM, passed in a new JVM`: the reset is not complete. The verdict is PASS.
- `failed in a shared JVM and in a new JVM`: the verdict is the result of the new JVM.
- `failed in a shared JVM; the application did not start for the retry`: the result of the shared JVM stays.

A failed `startup` step is not a verdict. After 3 failed starts in sequence, each scenario without a verdict gets
ERROR `not run: the application did not start 3 times`, and the reports have the entry `(application start)`.
`approve` on a result from a shared JVM prints a warning: the golden then holds the state after other scenarios.
Approve a golden from a result that ran first in its JVM, or from a run of the scenario alone.

`suite-result.json` has `applicationStarts`, `scenarios` (each with `name`, `status`, `attempts` and `note`) and
`commandErrors`. Exit code: 2 when a `before`, `reset` or `after` command failed or a background process did not
stop; else 1 when a verdict is not PASS (NO_GOLDEN counts as PASS without `--strict`); else 0.

Time limit. The CLI polls the result files two times each second. The limit of the scenario in work is its `budgetMs`
(without the startup part when it is not the first), the limits of the `reset` commands and of the reset scenario, and
3 times `stopTimeoutMs`. Past the limit, the CLI stops the application with force. The scenario in work gets HANG.

Hard stop of the CLI. The CLI writes the time to `<out>/cli-alive` each second while an application runs.
A hard stop (a cancelled pipeline job on Windows) runs no shutdown hook. The agent then sees that the file is older
than 10 s, prints `[smoker] the CLI stopped; stopping the application`, and stops the application after the scenario
in work. The tool cannot stop the simulator in this case. The `before` script must tolerate, or stop, a simulator
that an earlier job left.

Screenshots. Set `"screenshots": "off"` in `agentConfig` when a suite does not need them. The windows of the application paint
into the picture; the screen is not copied. A window of another program is not in the picture, also when it covers the application (F-27).
Each picture is one more paint of the windows on the EDT. A title bar shows its text only. Heavyweight AWT components are not in the picture.
Java gives no order of the windows on the screen: an owner is below its windows, and the windows of the active window are in front.
A blocked EDT gives no picture after 2 s.

### Log rules

The agent reads these sources: the files of `log`, `System.out`, `System.err`, `java.util.logging` and uncaught
exceptions. It decodes `System.out` and `System.err` with the charset of the stream, and the files with `logCharset`.
Lines that start with `[smoker] ` are the output of the agent. They are not events.
The agent assembles the console lines of each writing thread apart, so the output of two threads does not mix in
the hits. The console itself can show mixed lines.

The agent removes ANSI color codes (`ESC[...m`, from Logback `%highlight`, `%red` and others) from each line first.
Then it joins the lines of one source into events:

1. A line that agrees with `logPattern` starts a Logback event.
2. An `!ENTRY` line or a `!SESSION` line starts an Equinox event. The header of a `!SESSION` event ends at its
   first empty line. `!MESSAGE`, `!SUBENTRY` and `!STACK` lines join an open Equinox event.
3. A continuation line joins the open event: a line that starts with whitespace (`\tat …`), `Caused by:`,
   `Suppressed:` or `... N more`. With no open event, a continuation line starts a plain event.
4. An exception name line (for example `java.lang.IllegalStateException: x`) joins the open event. On the console
   it joins only when the same write call gave it and the line before it. Logback writes an event in one call.
   `printStackTrace` writes each line in a separate call, so its trace after a Logback line is a new plain event.
   The exception name line after the `!STACK` line of an Equinox event always joins that event.
5. An empty line joins the open event only when a continuation line follows it.
6. Each other line starts a plain event.

The fail rule runs once for each event:

| Event | Hit when |
|---|---|
| Logback | level ≥ `failLevel` |
| Equinox | severity 4 or 8, or severity 2 when `failLevel` ≤ `WARN` |
| plain | the event has a stack trace, or the first line matches `failRegex` |
| `java.util.logging` | the record has an exception, or level ≥ `failLevel` (SEVERE is ERROR, WARNING is WARN) |
| uncaught exception | always |

`allowRegex` applies to the full text of the event and wins over all other rules.
A hit keeps the first line in `line` and the full text in `text` (at most 50 lines and 8000 characters).
At most 200 hits wait for a step. The agent counts the hits after that and does not keep them. The step then
gets one more hit with source `smoker` and the line `<N> more hits not shown`.

Before a step closes, the agent reads each log file to its end. Each step gets the hits in (end of the last step,
now]. A hit between two steps goes to the next step. A file event has the time of its log line. A file event with
a time before the window of the step goes to the current step, with the prefix `late:` in `source`.

An event that the application still writes at the end of a step can go into two parts in two steps. This is rare:
it occurs only for Equinox output and for output in more than one write call.

A file that exists when the agent starts is read from its end. A file that appears later is read from its start.

Duplicate hits: when the application writes the same Logback lines to the console and to a file, each ERROR gives
two hits. Do not use `log` for a product that logs to the console.
The same is true for `java.util.logging` and uncaught exceptions: the default JUL `ConsoleHandler` writes each
record to `System.err`, and the uncaught hook writes the stack trace to `System.err`. Such an event then gives a
second hit on `stderr`.

### Scenario file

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
  `approve` and the recorder write the full snapshot, also the ignored attributes, so the golden holds the value of the PC of the last approve. The check of the editor refuses a `fields` entry without a valid regex or with an unknown name (see "Editor requests").
  Tested: unit tests and `SelfTestIT` (macOS, demo application): a rule for `text` and `selectedIndex` of the language field gives PASS for the changed step, and the same scenario without the rule gives FAIL. Tested on Windows with `p2.product`: a rule for `text` of the model field gives PASS when the model differs from the golden (`docs/f-35-windows-report.md`).

Actions: `CLICK`, `SET_TEXT`, `SELECT` (combo/list/tab by text or index, for a combo box the text comes first; table by row), `KEY` (VK name, `modifiers` =
`InputEvent.*_DOWN_MASK`), `WAIT` (ms), `CLOSE_WINDOW`, `WAIT_FOR` (see "Wait for a condition"), `SET_CELL` (see below).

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
  `run --scenario <file>` names one file, so it runs the file also with root `skip` (from the code, not tested). `run --session --only <key>` runs it too (see "Run of some scenarios").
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

Editor of the web UI (WP-12, R-60): the server also writes the scenario file (section "Editor requests"). It keeps each field that it does not know.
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

### Recorder toolbar

- The recorder starts paused. Click `Record` to record the clicks. The title of the toolbar ends with `paused` or
  `RECORDING`, and the toggle shows `● Record` or `❚❚ Pause`. At the start, the status line shows
  `paused: click Record to record the clicks`.
- `Save` with no steps while the recorder is paused adds `no steps: the recorder is paused, click Record to record the clicks`
  to the save message. A save with no steps still writes the lint file (see "Lint without a run").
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

### Recorder notes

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

### Paths with characters outside ASCII (F-36, R-86, R-87)

On Windows, Java gives the arguments of a process in the ANSI code page of the PC (`sun.jnu.encoding`, for example Cp1252). A character outside that code page is lost before the program runs: `?` on JDK 17 and later, another letter (`Çagri`) on JRE 8. A Windows user such as `Çağrı` has the default home folder `C:\Users\Çağrı\.smoker`, so this limit is real.

**The rule.** Each text that the tool builds and gives to a child process, to the agent option or to an attach call is plain ASCII (U+0020 to U+007E). The tool encodes each other character. A text that is plain does not change, so a PC with ASCII paths sees no change.
The encoded form is the UTF-8 bytes of the text. A byte of U+0020 to U+007E stays, except `%`. Each other byte, and `%`, becomes `%` and two upper-case hex digits. For example, `C:\Users\Çağrı\.smoker` becomes `C:\Users\%C3%87a%C4%9Fr%C4%B1\.smoker`.
The form is used in three places:

| Place | Form | Who gives it |
|---|---|---|
| A CLI child of the server (`run --session`, `record --session`, `app ...`) | `--encoded-args` first, then each argument encoded | the server |
| The agent option of the application and the argument of an attach call | `configEncoded=<encoded file>` in place of `config=<file>` | the CLI |
| A command line of a pipeline | `--encoded-args` (see "Web UI") | you |

A hand-made `-javaagent` option (`eclipse.ini`) can use `configEncoded=` too (see "Agent configuration file"). The CLI jar and the agent jar must come from one build: an old agent jar ends with `use config=<file>` for an encoded path.

**What the tool cannot encode.** The Java option `-javaagent:<jar>` has no encoded form. The JVM opens the jar from the bytes that the code page of the PC gives.
So the code page of the PC must carry each character of the absolute path of the agent jar.
The tool tests this before it starts a process. The commands `run`, `record` and `app`, and the start requests of `ui`, give this text and exit code 2 (the server gives 409):

```
run: the code page <cp> of this PC cannot carry the character U+<hex> in the path of the agent jar: <path>. Put smoker-agent.jar in a folder with an ASCII path.
```

`ui` prints the same text with the first word `ui: warning:` at its start and continues.
`<cp>` is the value of `sun.jnu.encoding`. When Java gives an unknown name, the tool gives no text.
An agent call in a running application has a limit: `<jar>=<argument>` must not be longer than 1000 bytes in the code page. A longer call gives `the call of the agent has <n> bytes and the limit is 1000: use a shorter folder path (<configuration file>)`.
**A word of a user command.** The tool cannot know which program a command starts. Before it starts `app` or a `before`, `reset` or `after` command, it tests each word of the user against the code page. The agent option is not tested here. A word that the code page cannot carry gives a warning. The command still starts and the exit code does not change:

```
warning: <field>: the code page <cp> of this PC cannot carry the character U+<hex> in "<word>". A Java program gets another character in its place. Use workDir and a relative path.
```

`<field>` is `app`, `before[<n>]`, `reset-<k>[<n>]` or `after[<n>]`. A native program can read the word whole, so this is a warning and not an error.

**An option of the tool with a character outside the code page.** The launcher of Java loses the character before the tool runs. The tool cannot repair it. On Windows, on JDK 17 or later, the lost character is `?`, and `?` is never in a Windows path. When an option value that is a path has `?` (`--home`, `--copy-to`, `--agent`, `--session` of `run`, `record` and `lint`, `--build`, `check-release` and `report --merge`, and any other path that `Main.main` reads), the text `... is not a path: <text>` (or `<text> is not a path.`) has this addition. The exit code is 2 for each command except `check-release` and `report --merge`, which keep their own exit codes. The hint comes on Windows only:

```
 Windows put "?" in the place of a character that the code page <cp> cannot carry. Go to the folder and give a relative path, or use --encoded-args.
```

Three ways out:

1. Go to the folder (`cd`) and give a relative path. Java reads the current folder as UTF-16.
2. Give no `--home`. The default is `<user.home>/.smoker`, and Java reads `user.home` as UTF-16. In the UI, the session folder comes in a request, not on a command line.
3. Use `--encoded-args` (see "Web UI").

For a command of the user, set `workDir` (it has no loss) and write relative paths in the command.
On a JRE 8 as the Java of the tool, the launcher gives another letter (`Çagri`) and the tool cannot see it: the text is the present "not found" text with the changed name (from the design, not tested).

The texts of this section: T-1 (the agent jar path), T-2 (the warning for a word of a user command), T-3 (the hint for `?` in an option), T-4 (`--encoded-args: not in the encoded form: <word>`, exit code 2), T-5 (`[smoker] fatal: configEncoded: not in the encoded form: <text>`, from the agent) and T-6 (the limit of the attach argument).

**Limits that stay.**

- The class path of a child has the same limit as the agent jar: the code page must carry each character. In the spike, a `-cp` folder `Ç Ö` ran, and a `-cp` folder `Çağrı Ö` gave `Could not find or load main class` (Windows CI, Cp1252). So install `smoker-cli.jar`, `smoker-agent.jar` and the JDK in a folder that the code page carries, or an ASCII folder.
- A `-D` option of a child loses the character like an argument does (spike S-9). The tool adds no `-D` option.
- The console texts and the logs (`cli-output.log`, `app-output.log`) are in the console charset. A path in a log line can show `?`. The JSON files and the pages show the right path.
- A path with a character outside the Unicode BMP (a surrogate pair): the encoded form carries it (tested on macOS in `ArgCodeTest`). Not tested: Windows.
- An 8.3 short name is not a way out: the spike runner had no short name for the folder `Çağrı Ö`.
- The Windows setting "Use Unicode UTF-8 for worldwide language support" (code page 65001) is not tested. The tool does not need it and does not ask for it.

**Evidence.**

- Windows CI run 48216489684 (GitHub-hosted, Cp1252, folder `Çağrı Ö`, before the fix): JDK 21 gave `InvalidPathException: Illegal char <?>`, JRE 8 gave `NoSuchFileException`, and `AttachTest` got other characters than the call gave.
- The spike on the Windows CI (runs 48253779063 and 48255251391, a branch that is deleted): a child gets `Ça?r? Ö Š` (JDK 21) and `Çagri Ö Š` (JRE 8) for a plain argument, and the whole text through the encoded form. A plain agent option loses `ğ` and `ı`, gives `Š` as U+008A and loses the character after it. The encoded option arrives whole, also in an attach call from JDK 21 to JRE 8. An agent jar in a folder `Ç Ö` or `Š` works and in a folder `ğ` or `ı` does not. The work folder of a child (`workDir`) arrives whole. See the design, section 14.
- macOS, Maven on JDK 27 (head c857e73): `mvn -B verify` and `mvn -B verify -Plocale-tr` pass. The tests that cover this section: `ArgCodeTest`, `AgentConfigTest`, `AgentOptionTest`, `AgentCallTest`, `AttachTest`, `EncodedArgsChildTest` (a real child process), `UiRunsTest`, `UiRecordTest` and `UiAppTest` (`eachArgumentOfTheChildIsPlain`), `CodePageTest`, `MainTest`, `SuiteCommandsTest` and `SelfTestIT#aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi`. Not run: these tests against the old code, and the child test on a JRE 8 with `-Dsun.jnu.encoding=US-ASCII` (`EncodedArgsChildTest`; it is skipped on the JDK 27 of the Mac, and no JRE 8 build ran on the Mac).
- Windows CI run 48282328195 (head 4faaa3a): both jobs failed in three tests of `smoker-cli` (test defects: the code page name in the text, a test stream in the default charset); `smoker-it` did not run. Fixed in the fix wave of the final review. Windows CI run 48286068626 (head 36a5a43): `default` and `locale-tr-jre8` pass: `smoker-core` 200 (1 skipped on JRE 8), `smoker-agent` 587, `smoker-ui` 883, `smoker-cli` 1259 (23 skipped; 67 on JRE 8), IT 28 with `aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi` and the running-application IT in `home Çağrı Ö`.
- Windows PC (2026-12-09, head ff1d636, code page 1252, tool on JDK 25.0.1, application `p2.product` on JRE 8): `docs/f-36-windows-check.md` checks N-1 to N-9 pass, in one scripted round through Rex in Session 0 (requests to the API in place of clicks). Report: `docs/f-36-windows-report.md`. Console texts and logs show `?` for `ğ` and `ı`; the files and the API show the right letters.
- Not tested: code page 1254 (from the JDK source, the Turkish letters in a plain agent option come out as other letters; no run showed it), a JRE 8 as the Java of the tool, a launcher that is not `java.exe` (`p2.exe`), the buttons of the pages in a visible browser on Windows, a Windows user name outside ASCII.

### Remote desktop

Through a remote desktop, for example Chrome Remote Desktop, the windows of the application can show no content.
Turn off the Direct3D pipeline of Java 2D in the application JVM:

- Set the environment variable `J2D_D3D=false` before you start `record` or `run`. The application inherits it.
- Or add `-Dsun.java2d.d3d=false` to the JVM options of the application: in `--app` before `{agent}`, or in
  `eclipse.ini` after `-vmargs`.

The Windows check of the WP-09 follow-up (`docs/wp-09-windows-report.md`) used `J2D_D3D=false`. That check did not
test the cause separately.

### Wait for a condition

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
- Prefer `WAIT_FOR` to `WAIT`. `WAIT` always sleeps the full time. `WAIT_FOR` continues as soon as the condition is true.

To record a `WAIT_FOR` step:

1. Wait until the application shows the value.
2. Click `Wait for…` in the toolbar. The recorder pauses. Clicks do not go to the application.
3. Click the component. It must have a name, real or automatic. For a component without a name, the status line
   shows `needs a name` and a proposed name. ESC or a second click on `Wait for…` cancels. ESC does
   not go to the application.
4. In the dialog, set the attribute, the regex and the timeout. The default regex matches the current value.
5. Click OK. The recorder adds the step and removes the snapshot of the step before it.

Wait until the condition holds before the next input.

### Locators

`{"name": "orders.save"}` — from `component.setName("orders.save")`, the only stable key. Fallback
`{"windowTitle": "Orders", "className": "JButton", "text": "Save", "index": 0}`. Unnamed interactive components are
listed in the report ("locator lint"). Convention: `<view>.<widget>`.

### Automatic names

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

### Lint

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
`*.lint.json`, or if it cannot write the file. With a baseline, the exit code differs (see "Lint baseline").
`--emit-patch` writes one Java line for each proposed name, for example `saveButton.setName("orders.btn.save");`,
with the class where the developer must add it. A component with a generated field also gets this line
(`jButton1.setName("orders.btn.save");`). A component without a field gets a comment with its text or its label.
One field gives one line, also when the component shows in more than one window.
In one window, the second equal proposal gets the suffix `2`, the third `3` (`orders.btn.ok2`).

Interactive components are buttons, menu items, text components, combo boxes, lists, tables, trees, tabbed panes,
spinners and sliders. The text field inside a spinner is part of the spinner: it gives no entry of its own.

#### Lint of a session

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

#### Lint baseline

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

The web UI writes the same file for a session with the button `Write baseline` (WP-12, R-61): see "Baseline and undo from the UI".
The server copies the old file to its undo store first, and `Undo` puts it back. Not tested: the button in a browser.

#### Lint without a run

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

### Matrix report

`run` has the option `--label <text>`. The label names the job, for example `jre8` or `jre21`. It has 1 to 40
characters: letters, digits, `.`, `_` and `-`. A wrong label gives exit code 2 before the application starts.
`--label` is permitted with `--suite` too. `--label` without a value gives exit code 2.

```
java -jar smoker-cli.jar run --agent smoker-agent.jar --app "java -jar myapp.jar" --scenarios scenarios/ --out out/ --label jre8
```

- The CLI writes the label to the agent configuration file (key `label`). The agent writes it to the field `label`
  of `run-result.json`. A result that the CLI makes itself has the label too. Without `--label` the field is absent.
- `run` writes `<out>/job-result.json` when it writes `report.html`. The file has the label, the times, the Java
  version, the operating system and, for each scenario, the key, the name, the status and the steps.
  The `key` of a scenario is its file name without the extension (in suite mode: the name in the suite).
  The optional field `dir` of a scenario names its result folder in `<out>`, for example `orders` or `orders.shared`
  (suite mode, second attempt). It is absent when the folder does not exist, for example for `(application start)`.
  The optional fields `origin` and `build` (WP-14, see "Origin") name the starter and the build folder of the job; they are absent when the job has none.
  The matrix report reads this file.

`report --merge` joins the `job-result.json` files of several jobs into one page:

```
java -jar smoker-cli.jar report --merge out-jre8 out-jre21 --out merged
```

- `--merge` takes one or more job folders: the `--out` folders of the jobs. `--out` is the folder of the page.
  The command writes `<out>/report.html`. `--out` must not be a job folder.
- The column name of a job is its label. A job without a label gets the name of its folder.
- The page has the Java version, the operating system, the locale and the number of passed scenarios of each job.
  Below, it has one row for each scenario and one row for each step. The scenarios have the order of the first job.
  Scenarios and steps that only later jobs have come after them. A cell is `-` when the job did not run it.
- A status cell links to the scenario or the step in the `report.html` of the job. The link is relative to `--out`.
  When no relative path exists (another drive on Windows), the link is a `file:` URI.
  The page therefore works when the job folders stay beside the page.
- A note, an error or a warning of a scenario shows below its row, with the column name before it.
- The header of the page shows the time of the merge (UTC), and the run id and the ref when given.
- Exit code 0: the page is written. The jobs give the verdict of the pipeline, not the merge.
  Exit code 2: a wrong argument, two jobs with one column name, a folder without a readable `job-result.json`,
  or a page that cannot be written. The error text names the folder. An argument that is not a path also gives
  exit code 2. Write each job folder, not `out-*`: Windows cmd and PowerShell do not expand `*` (not tested).
- A `job-result.json` that has no `scenarios` list, or a scenario without `key`, gives exit code 2 and the text
  `report: <folder>/job-result.json is not a job result`.

#### History

`report --merge` has three more options:

```
java -jar smoker-cli.jar report --merge out-jre8 out-jre21 --out merged --history history.json --run-id $CI_PIPELINE_ID --ref $CI_COMMIT_REF_NAME
```

- `--history <file>`: the command reads the file, adds the current run and writes the file back. The page then
  shows the last 20 runs. Without this option the command reads and writes no history file.
- `--run-id` and `--ref` are free texts. The command stores them in the history and shows them in the header of the page.
  `--history`, `--run-id` or `--ref` without a value gives exit code 2.
  A run with a `--run-id` that the file already has replaces that run (a pipeline job that runs again).
  A run without `--run-id` is always added.
- The file keeps the last 20 runs. The page has the column `Last 20 runs: <job>` for each job, with one letter
  for each stored run, the oldest first and the current run last:
  `P` PASS, `F` FAIL, `H` HANG, `E` ERROR, `N` NO_GOLDEN, `-` not run.
  The title of a letter has the time, the id and the ref of the run.
- A step gets the text `unstable` when the stored runs of one job have a PASS and also a FAIL, HANG or ERROR.
- A history file that does not exist starts a new history (the page says `history: new file`).
  A file that is not a version 1 history file is moved to `<file>.damaged`. An existing `.damaged` file is replaced.
  A new history starts, and the command prints `history: the file was damaged, a new history starts` on `System.err`.
  The command prints the text `history: new file` on `System.err` too. The exit code stays 0.
- The file format:

```json
{
  "version": 1,
  "runs": [
    { "time": 1764050090000, "id": "4711", "ref": "master",
      "jobs": { "jre8": { "orders": { "status": "PASS", "steps": { "s001": "PASS", "s002": "PASS" } } } } }
  ]
}
```

Example with two pipeline jobs and a merge job (in `.gitlab-ci.yml` style):

```
test-jre8:   run ... --out out-jre8  --label jre8      # artifact: out-jre8
test-jre21:  run ... --out out-jre21 --label jre21     # artifact: out-jre21
report:      report --merge out-jre8 out-jre21 --out merged --history history.json --run-id $CI_PIPELINE_ID --ref $CI_COMMIT_REF_NAME
```

The merge job needs the artifacts of both jobs. It must keep `history.json` between pipelines (a cache or an artifact of the last run).
The merge job must run also when a test job failed (GitLab: `when: always`), else a failed job gives no page.
This example is not tested.

### Release guard

A product that ships must not start with the agent of the smoke tester. `check-release` finds the `-javaagent`
option in the `.ini` files of a product:

```
java -jar smoker-cli.jar check-release target/products [<path> ...]
```

- A path is a folder, an `.ini` file or a `.zip` file. The command reads each `.ini` file below a folder and each
  `.ini` entry of each `.zip` file below a folder. It does not read an archive in an archive.
- A hit is a line that starts with `-javaagent:` (leading blanks are allowed) and has the text `smoker` after it, in
  any case. The command prints `<file>:<line number>: <line>` for each hit (`<zip>!<entry>:<line number>: <line>` for an archive).
- Exit code 1: there is a hit. Exit code 0: no hit; the command prints `check-release: <n> file(s) checked, no agent option`.
  Exit code 2: a path does not exist, a file cannot be read, or a path has no `.ini` file. A guard that checked
  nothing for a path must not pass. Exit code 2 wins over exit code 1. An argument that is not a path (Windows: `*`,
  `?`, `"`) and a `.zip` file with an entry name that the JRE cannot read (JRE 8: a name that is not UTF-8) also
  give exit code 2: `check-release: cannot read <path>: <message>`.
- The command reads the `.ini` files as ISO-8859-1.

Example for a Maven or Tycho build, after the product is assembled (`exec-maven-plugin`, phase `verify`):

```xml
<plugin>
  <groupId>org.codehaus.mojo</groupId>
  <artifactId>exec-maven-plugin</artifactId>
  <executions>
    <execution>
      <phase>verify</phase>
      <goals><goal>exec</goal></goals>
      <configuration>
        <executable>java</executable>
        <arguments>
          <argument>-jar</argument><argument>tools/smoker-cli.jar</argument>
          <argument>check-release</argument><argument>${project.build.directory}/products</argument>
        </arguments>
      </configuration>
    </execution>
  </executions>
</plugin>
```

Example for a pipeline job (in `.gitlab-ci.yml` style):

```
release-guard:
  script: java -jar smoker-cli.jar check-release target/products
```

The Maven example and the pipeline example are not tested.

### Statuses

`PASS` · `FAIL` (snapshot diff or log hit) · `HANG` (EDT blocked / action timed out, thread dump attached) ·
`ERROR` (component not found, exception thrown by the action, window blocked by a modal dialog) · `NO_GOLDEN` (nothing to compare yet) ·
`SKIPPED` (`"skip": true` in the scenario file, F-38; see "Scenario file").
The player continues after a `FAIL` step (not with `stopOnFail`) and stops after a `HANG` or `ERROR` step. The scenario status is the
worst step status: `ERROR` > `HANG` > `FAIL` > `NO_GOLDEN` > `PASS` > `SKIPPED`. A scenario where no step ran (each step skipped) is `SKIPPED`. One `approve` then covers all steps of the run.
A `SKIPPED` result does not change the exit code.
The next scenario starts a fresh JVM.

### A replay acts on the application

- A step on a window that a modal dialog blocks gives `ERROR` with `blocked by the dialog "<title>"` (F-34). The action does
  not run, and the scenario stops. `WAIT` and `WAIT_FOR` do not check this. When two modal dialogs have the same owner and
  none is active, the tool does not know which one is in front. Then it allows the step.
- **After a `FAIL` step, the player runs the steps that remain**, unless `stopOnFail` is set. It can thus press `Save` or `Send` in a wrong state.
  A step without a golden never gives a `FAIL` for a difference, so a first run has no such check at all.
- `stopOnFail` ends the scenario after a `FAIL` step (R-58). Set `"stopOnFail": true` in `agentConfig` of the suite, or use
  `run --stopOnFail true`. The option without a value also means `true`. The scenario status stays `FAIL`, and the result has the
  warning `stopOnFail: stopped at s002, 3 step(s) did not run`. `NO_GOLDEN` does not stop a scenario.
- `stopOnFail` also stops at a harmless difference. Make the scenario stable first: use `ignore` for parts that always change
  and `WAIT_FOR` for parts that come late. Set the key when the scenario gives `PASS` two times or more with no change of the application.
- `stopOnFail` is not an undo: the actions up to the `FAIL` step ran. The step before a `WAIT_FOR` has no snapshot, so only a
  log hit stops there.
- With `stopOnFail`, `approve` takes the steps that ran and keeps the goldens of the others. After a wanted change of the
  application, each run stops at the next changed step.
- A suite runs a scenario again in a new JVM when it failed in a shared JVM (see "Suite file"). The steps before the `FAIL` step
  then act two times, also with `stopOnFail`.
- For an application that saves settings or controls hardware, use a simulator, or save and restore the settings with
  the `before`, `reset` and `after` commands of the suite. Do not put a step such as `Save` or `Send` into a first recording.

### Failure triage (experiment, WP-17)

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

For development, `.github/workflows/windows.yml` runs three Windows builds on GitHub-hosted runners: default and
`-Plocale-tr` on JDK 21, and tr_TR with JRE 8. They run on each pull request, each push to `master` and each push to a
branch `hosted-check/**`, except when the change has only Markdown files (`*.md`).

Do not add a self-hosted runner while the repository is public: a pull request can run any code on it.
