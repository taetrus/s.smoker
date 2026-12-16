# Run scenarios from the command line

The commands `run`, `approve` and the suite file. Conditions, log rules, statuses and paths. Overview and quick start: [README](../../README.md).

## Command line

`--app` is the full command line. The agent option is inserted after the first word, or where you put the
token `{agent}`. Equinox product: `--app "myapp.exe -vmargs {agent}"`.
A fixed `-javaagent:...=config=<file>` line in `eclipse.ini` does not operate with `run`: each application start
has its own configuration file. Use that line only for a hand-made start (see ["Agent configuration file"](#agent-configuration-file--javaagentsmoker-agentjarconfigfile)).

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

## Agent configuration file (`-javaagent:smoker-agent.jar=config=<file>`)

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
| `resetCommand.1`, `resetCommand.2`, ... | command that resets the application state between two scenarios (see ["Suite file"](#suite-file)) | — |
| `resetTimeoutS.N` | time limit of `resetCommand.N` in seconds | 60 |
| `resetScenario` | scenario that the agent replays between two scenarios, without a snapshot (see ["Suite file"](#suite-file)) | — |
| `stopTimeoutMs` | time to wait after each stage of the stop of the application, in ms (see ["Stop of the application"](#stop-of-the-application)) | 10000 |
| `aliveFile` | file that the CLI touches each second; the agent stops the application when the file is older than 10 s (see ["Suite file"](#suite-file)) | — |
| `stopFile` | path of a stop file. When the file exists, the agent ends the scenario after the step in work (status ERROR, error `run stopped by the user`), runs no other scenario, and stops the application in the three stages. A `WAIT_FOR` step in work ends at its next poll and is not a step of the result. The same is true for a `WAIT` step (F-41). The agent prints `[smoker] stop request; stopping the application` one time. A file that cannot be looked at is no request. Without the key, nothing changes. The CLI sets the key for a session run only (see ["Stop of a session run"](sessions-and-ci.md#stop-of-a-session-run)). Tested in the unit tests, and on macOS in a `run --session` with the demo application. In record mode with `controlDir`, the file stops the recording too: the agent prints the same line, writes `phase` `stopping` to `events.jsonl` and stops the application in the three stages. Tested in the unit tests of `smoker-agent` only. | — |
| `controlDir` | only with `mode=record`: the folder of `commands.jsonl` and `events.jsonl`. With this key the recorder shows no toolbar. The web UI sends commands and reads events through these files. The agent sends `alive` each 2 s. The key with `mode=play` gives the error `controlDir needs mode=record`. Tested in the unit tests of `smoker-agent` only | — |
| `stopOnFail` | `true`: no step of a scenario runs after a `FAIL` step (see ["A replay acts on the application"](#a-replay-acts-on-the-application)) | false |
| `label` | label of the job; the agent writes it to the field `label` of `run-result.json` (see ["Matrix report"](sessions-and-ci.md#matrix-report)) | — |
| `locale` | default locale of the application: a language tag, `en-US` or `en_US` (see ["Stable conditions"](#stable-conditions)) | the locale of the PC |
| `timeZone` | default time zone of the application: a time zone ID, `UTC` or `Europe/Istanbul` | the time zone of the PC |
| `lookAndFeel` | look and feel: a class name, `system` or `crossplatform` | the default of the JRE |
| `windowSize` | size of the main window in pixels: `<width>x<height>`, `1280x800` | the size that the application sets |
| `appLock` | with `mode=idle`: the file of the application lock. The agent holds an exclusive lock on it while it is connected. Required for `idle` (`missing key 'appLock'`). WP-15; tested in the unit tests and in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product` | — |
| `ack` | the answer file of a call. The agent writes `<ack>.tmp` and moves it to `<ack>`: `ok`, `state` (`idle` or `job`), `agentId`, `java`, `pid` and, with `ok` false, `error`. WP-15; tested in the unit tests and in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product` | — |
| `agentId` | the identity of the agent jar of the caller: 64 characters `0-9a-f`. The agent keeps the first one. A call `idle`, `play` or `record` with another one gets `ok` false and `the application has another version of the agent. End the application and start it again.` `leave` and `stop` pass with each one. WP-15; tested in the unit tests and in the IT with the demo application on macOS (JDK of Maven, and JRE 8 as `-Djvm`). Not tested: Windows, `p2.product` | — |
| `stay` | `true`, with `mode=play` or `mode=record` (and `controlDir` for `record`): a job in the running application. With `mode=play` the job is built: the agent waits for a main window, runs the reset step (no `startup` step), keeps the JVM, removes what the job installed and goes idle again. `exitWhenDone` has no effect. `locale`, `timeZone` and `lookAndFeel` give a warning `<key>: not applied, the application was already up`; `windowSize` applies at each job. With `mode=record` the agent waits for a main window, runs the reset step, sends `phase` `resetting` and then `ready` or `failed`, and the stop file ends the recording, not the JVM (see ["Record folder"](recording.md#record-folder)). Tested: `StayPlayTest`, `StayRecordTest` (macOS). | false |
| `endFile` | with `stay`: the file that the agent makes (empty) when the job has ended and the agent is idle again. Built for `mode=play` (`StayPlayTest`) and `mode=record` (`StayRecordTest`) | — |

An unknown `failLevel`, an unknown `logCharset`, an unsupported part of `logPattern`, a wrong value of `stopOnFail`, `locale`,
`timeZone`, `lookAndFeel` or `windowSize`, or a wrong key stops the application at start with exit code 2.
System.err then has one line `[smoker] fatal: <message>`. `run` then gives ERROR for the scenario.

## Stable conditions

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
  1. Add an ignore rule for the component that shows the date or the number (see ["Scenario file"](scenarios.md#scenario-file)).
  2. Add `-Djava.locale.providers=COMPAT` to the test start of the product (JRE 21 then uses the older locale data; not tested).
  The agent does not set this property: the JRE can read it before the agent starts.

## Stop of the application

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

## Suite file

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
  `windowSize` is `<width>x<height>` (see ["Stable conditions"](#stable-conditions)); a wrong value gives `suite: <message>`.
- The names of the scenarios are compared without regard to case: `Login.json` and `login.json` are the same name.
- The file names of the scenarios, without the extension, must be different. Each name is the name of a result folder.
- The CLI checks the suite file, each scenario file and each golden file before it runs the first command.
  An unknown field, an unknown `agentConfig` key or a wrong file gives a message and exit code 2.
- `run --suite` permits only `--agent`, `--out`, `--strict`, `--timeout` and `--label`. Each other option gives
  `run: --<option> is not permitted with --suite; put it in the suite file` and exit code 2. The exception is `--only`: with `--suite` it gives `run: --only needs --session` and exit code 2 (`SuiteRunnerTest.onlyWithSuiteNamesTheSessionOption`).
- The CLI puts the agent option at the token `{agent}` in `app`, or after the first word. A fixed `-javaagent` line
  in `eclipse.ini` does not operate with `run`: each application start has its own configuration file.
  For a launcher, write `myapp.exe -vmargs {agent}`.
- `--timeout <s>` replaces the time limit of each scenario (the time limit of the stop is added). A value that is not a
  whole number gives `run: --timeout must be a whole number of seconds` and exit code 2.
- `run --scenarios`, `record` (without `--session`), `approve` and `lint` refuse an option that they do not know:
  `<command>: unknown option --<option>` and exit code 2 (F-52). Before, the CLI ignored it. A word without an option in front
  of it gives `unexpected word: <word> (each value needs an option --<name> before it)` and exit code 2.
- At the time limit of `run --scenarios`, the CLI stops the application and its child processes (F-51; Java 9 or later;
  Java 8 stops the application only).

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

## Log rules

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

## Statuses

`PASS` · `FAIL` (snapshot diff or log hit) · `HANG` (EDT blocked / action timed out, thread dump attached) ·
`ERROR` (component not found, exception thrown by the action, window blocked by a modal dialog) · `NO_GOLDEN` (nothing to compare yet) ·
`SKIPPED` (`"skip": true` in the scenario file, F-38; see ["Scenario file"](scenarios.md#scenario-file)).
The player continues after a `FAIL` step (not with `stopOnFail`) and stops after a `HANG` or `ERROR` step. The scenario status is the
worst step status: `ERROR` > `HANG` > `FAIL` > `NO_GOLDEN` > `PASS` > `SKIPPED`. A scenario where no step ran (each step skipped) is `SKIPPED`. One `approve` then covers all steps of the run.
A `SKIPPED` result does not change the exit code.
The next scenario starts a fresh JVM.

## A replay acts on the application

- A step on a window that a modal dialog blocks gives `ERROR` with `blocked by the dialog "<title>"` (F-34). The action does
  not run, and the scenario stops. `WAIT` and `WAIT_FOR` do not check this. When two modal dialogs have the same owner and
  none is active, the tool does not know which one is in front. Then it allows the step.
- An exception that a listener throws after its modal dialog closed is a log hit (F-39). It is in the step that is in work at
  that time: usually the step that closes the dialog, or the `reset` step when the dialog stayed open at the end of a
  scenario. That step gets `FAIL`.
- A check of the tool that fails after a modal dialog closed (for example `the list did not take the selection`, when a
  listener asked a question and put the old selection back) gives `ERROR` to the step in work. The error starts with
  `the action of step <id> failed after its modal dialog closed:`. It is no log hit.
- A snapshot that does not end in 15 s (or `stepTimeoutMs`, the larger one) gives `HANG` (F-45).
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
- A suite runs a scenario again in a new JVM when it failed in a shared JVM (see ["Suite file"](#suite-file)). The steps before the `FAIL` step
  then act two times, also with `stopOnFail`.
- For an application that saves settings or controls hardware, use a simulator, or save and restore the settings with
  the `before`, `reset` and `after` commands of the suite. Do not put a step such as `Save` or `Send` into a first recording.

## Paths with characters outside ASCII (F-36, R-86, R-87)

On Windows, Java gives the arguments of a process in the ANSI code page of the PC (`sun.jnu.encoding`, for example Cp1252). A character outside that code page is lost before the program runs: `?` on JDK 17 and later, another letter (`Çagri`) on JRE 8. A Windows user such as `Çağrı` has the default home folder `C:\Users\Çağrı\.smoker`, so this limit is real.

**The rule.** Each text that the tool builds and gives to a child process, to the agent option or to an attach call is plain ASCII (U+0020 to U+007E). The tool encodes each other character. A text that is plain does not change, so a PC with ASCII paths sees no change.
The encoded form is the UTF-8 bytes of the text. A byte of U+0020 to U+007E stays, except `%`. Each other byte, and `%`, becomes `%` and two upper-case hex digits. For example, `C:\Users\Çağrı\.smoker` becomes `C:\Users\%C3%87a%C4%9Fr%C4%B1\.smoker`.
The form is used in three places:

| Place | Form | Who gives it |
|---|---|---|
| A CLI child of the server (`run --session`, `record --session`, `app ...`) | `--encoded-args` first, then each argument encoded | the server |
| The agent option of the application and the argument of an attach call | `configEncoded=<encoded file>` in place of `config=<file>` | the CLI |
| A command line of a pipeline | `--encoded-args` (see ["Web UI"](web-ui.md#web-ui)) | you |

A hand-made `-javaagent` option (`eclipse.ini`) can use `configEncoded=` too (see ["Agent configuration file"](#agent-configuration-file--javaagentsmoker-agentjarconfigfile)). The CLI jar and the agent jar must come from one build: an old agent jar ends with `use config=<file>` for an encoded path.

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
3. Use `--encoded-args` (see ["Web UI"](web-ui.md#web-ui)).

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

## Remote desktop

Through a remote desktop, for example Chrome Remote Desktop, the windows of the application can show no content.
Turn off the Direct3D pipeline of Java 2D in the application JVM:

- Set the environment variable `J2D_D3D=false` before you start `record` or `run`. The application inherits it.
- Or add `-Dsun.java2d.d3d=false` to the JVM options of the application: in `--app` before `{agent}`, or in
  `eclipse.ini` after `-vmargs`.

The Windows check of the WP-09 follow-up (`docs/wp-09-windows-report.md`) used `J2D_D3D=false`. That check did not
test the cause separately.
