# F-36: paths with characters outside ASCII on Windows — design

Date: 2026-12-09. Finding: F-36 in `docs/development-plan.md`. Requirements: R-86, R-87 (new, section 6.6).
State: approved by the owner on 2026-12-09, with the decisions of section 12.
Plan: `docs/superpowers/plans/2026-12-09-f-36-non-ascii-paths-windows.md`.

Marks of each fact in this document:

- **S** (seen): a run showed it. The run is named.
- **C** (code): read in the OpenJDK source on GitHub on 2026-12-09 (`jdk8u`, `jdk17u`, `jdk21u`, `jdk` master). Not run on Windows.
- **V** (to verify): not seen and not read. Section 13 says how the spike settles it.

## 1. Problem

The tool starts other Java processes and gives them folder paths on the command line.
On Windows, a character outside the ANSI code page of the PC (`sun.jnu.encoding`) arrives as `?` or as another letter. The path is then wrong.
The owner cannot keep the paths of the field PCs in ASCII. An example is a Windows user `Çağrı`: the default home folder of `ui` is then `C:\Users\Çağrı\.smoker`.
Today the README names the limit ("Running application", item 8, "Folder names on Windows"), and the tests avoid such characters (`TestNames`, `SelfTestIT.carriedName()`, commit ac59a7a).

The owner asks for a fix. The user must get a result or a clear text, never a path with `?`.

## 2. Evidence

- **S** Windows CI run 48216489684 (GitHub-hosted, Temurin, English setting, code page 1252), folder `Çağrı Ö`:
  - JDK 21: a child process failed with `InvalidPathException: Illegal char <?>`.
  - JRE 8: a child process failed with `NoSuchFileException`.
  - `ğ` and `ı` broke. `Ç` and `Ö` passed. They are in code page 1252.
  - `AttachTest.anAgentLoadReachesAnotherJvm`: the argument `config=<path>` came back with other characters.
- **S** The PC of `p2.product` has code page 1252 too (`docs/wp-15-windows-report.md`, line 37). So `ğ`, `ı`, `ş`, `İ`, `Ş` and `Ğ` are outside its code page.
- **S** Run on this Mac on 2026-12-09 (scratch files, not in the repository):
  - A JRE 8 child with `-Dsun.jnu.encoding=US-ASCII` gets `Çağrı Ö` as 12 replacement characters. `check-release <folder Çağrı Ö>` then gives exit code 2.
  - JDK 17, 21 and 27 ignore `-Dsun.jnu.encoding`. `LC_ALL=C` changes nothing on macOS.
  - So a test can force the defect on macOS only with a JRE 8 child.

## 3. The hops

A hop is a place where the tool gives a text to another process.

| Hop | From → to | Class | Texts | Who writes the text |
|---|---|---|---|---|
| H-0 | user or pipeline → the tool | the shell → `java.exe` | each option value (`--session`, `--home`, `--agent`, `--build`, `--copy-to`, `--out`, …) | the user |
| H-1 | server → CLI child (`run --session`, `record --session`, `app …`) | `UiRuns`, `UiRecord`, `UiApp` (`UiRuns.PROCESS`) | `--session`, `--home`, `--agent`, `--build`, `--scenario`; also `-cp <java.class.path>` | the tool. The values come from `sessions.json`, the options of `ui` and the settings. |
| H-2 | CLI → application: the agent option | `Main.start` (callers: `Main.run`, `Main.record`, `SuiteRunner`, `RecordSession`, `AppCommand.start`) | `-javaagent:<agent jar>=config=<file>` | the tool. The user sets only the place (`{agent}`). |
| H-3 | CLI → application: the other words | `Main.start` | the words of `app` (suite file or `--app`), with `{build}` | the user. The tool puts the build folder in. |
| H-4 | CLI → running application: the attach call | `AgentCall.call` → `Attach.load` | the agent jar path and `config=<file>` | the tool |
| H-5 | CLI → `before`, `after`, `reset` and background commands | `SuiteCommands` → `Processes` | the words of the command, with `{build}` | the user |
| H-6 | agent → `reset` command | the agent → `Processes` | `resetCommand.<n>` of the configuration file | the user |
| H-7 | files | `ConfigFile`, `Json`, `JsonLines` | each path in `agent.cfg`, `app.json`, `session.json`, `sessions.json`, the wait files, the control files | the tool. UTF-8 (read in `ConfigFile`, `Json` and `JsonLines` of the tool). No loss. |
| H-8 | work folder of a child | `ProcessBuilder.directory` | `workDir` | the suite. UTF-16 (C). No loss. |
| H-9 | system properties | none | none | The tool adds no `-D` option (searched in the main code on 2026-12-09). |

The user writes: the options of the tool (H-0), the `app` command (H-3) and the suite commands (H-5, H-6).
The tool builds: H-1, H-2 and H-4. The fix must cover these three hops fully.

## 4. The cause for each hop

### 4.1 The parent side has no loss

`java.lang.ProcessImpl` on Windows gives the command line, the environment and the folder to `CreateProcessW` as UTF-16, with `CREATE_UNICODE_ENVIRONMENT` (C: `ProcessImpl_md.c` in `jdk8u` and master).
So the tool does not lose the text. The child loses it.

### 4.2 The launcher of the child (`java.exe`): H-0, H-1, H-2, H-3

| JDK of the child | How the launcher reads its command line | Result for a character outside the code page |
|---|---|---|
| OpenJDK 8u (master, `main.c:109`) | `GetCommandLine()`, the ANSI function (C) | Windows uses a "best fit": `ğ` becomes `g`, `ı` becomes `i` (S, spike S-2). This fits `NoSuchFileException` on JRE 8 (S). |
| OpenJDK 17u and 21u (master of each) | `GetCommandLineW()`, then `WideCharToMultiByte(CP_ACP, WC_NO_BEST_FIT_CHARS …)` (C) | `?`. This fits `Illegal char <?>` on JDK 21 (S). The update release that got this code: V. |
| JDK 25 | Not read. `jdk21u` and master have the same code (C). | `?` (V) |

Then `LauncherHelper.makePlatformString` makes each argument with `new String(bytes, sun.jnu.encoding)` (C, all versions).
`sun.jnu.encoding` is the ANSI code page of Windows: the system locale on JDK 8, `GetACP()` on master (C).

What does not change it:

- `-Dfile.encoding=COMPAT` and `file.encoding=UTF-8` (JDK 18+): the launcher reads `sun.jnu.encoding`, not `file.encoding` (C). No effect.
- `-Dsun.jnu.encoding=<x>`: JDK 17, 21 and 27 ignore it (S, macOS). JRE 8 uses it for the decode (S, macOS), but the bytes are ANSI already, so it cannot repair the loss.
- A UTF-8 manifest (`activeCodePage`) in `java.exe`: the manifest of master has none (C). The tool must not change the `java.exe` of a product.

What changes it:

- The Windows setting "Beta: Use Unicode UTF-8 for worldwide language support" sets the code page to 65001. Master maps 65001 to UTF-8 (C). `jdk8u` has no case for 65001 in `java_props_md.c` (C), so the result on JRE 8 is V.
  The setting applies to each program of the PC that is not Unicode. The applications load Windows DLLs. The tool cannot ask for this setting.

### 4.3 The agent option: H-2

The whole word `-javaagent:<jar>=<options>` goes through the launcher (4.2). Then the JVM gives the bytes to the library `instrument`:

- The jar path: the library opens it as platform bytes (C: `InvocationAdapter.c`, `readAttributes`). The JVM makes its class path entry with the platform decode (C: `jvmtiEnv.cpp`). So a jar path works when the code page carries each character (S, spike S-7).
- The options: the library makes the Java text with `NewStringUTF` (C: `JPLISAgent.c`, line 581 in `jdk8u`, line 619 in master). The bytes are ANSI, not UTF-8.
  The decoder of HotSpot takes a byte that is wrong in UTF-8 as its own value (C: `utf8.cpp`, `UTF8::next`).
  - Code page 1252, bytes 0xA0 to 0xFF (`Ç`, `Ö`, `é`): right by accident. This fits the run (S).
  - Code page 1252, bytes 0x80 to 0x9F (`Š`, `Ž`, `œ`, `€`): wrong (S, spike S-5: `Š` comes out as U+008A and the last character of the option is lost).
  - Code page 1254 (Turkish): `ğ`, `ı`, `ş`, `İ`, `Ş` and `Ğ` are in the code page, but they come out as `ð`, `ý`, `þ`, `Ý`, `Þ` and `Ð` (V).

So the agent option is wrong for some characters on **each** code page, also on a Turkish PC. This is a second defect, apart from the launcher.
It is in the JDK of the application (JRE 8). The tool cannot repair that code. The tool can send ASCII.

### 4.4 The attach call: H-4

- The client (the Java of the tool, JDK 17 or later) on Windows copies each argument with `JNU_GetStringPlatformChars`, that is, in `sun.jnu.encoding` with `?` for a missing character (C: `VirtualMachineImpl.c` in `jdk21u`; the same in `jdk8u`). This fits the changed argument in `AttachTest` (S).
- The copy has a limit of 1023 bytes for `<jar>=<options>`. `jdk8u` and `jdk21u` cut a longer text without a sign (C). Master reports it (C).
- The target (JRE 8) uses the same library as 4.3: the options go through `NewStringUTF`.
- Master has a second protocol version that sends UTF-8 (C). It needs a target that knows it; a JRE 8 application does not. The first JDK with it: V.

### 4.5 The user commands: H-3, H-5, H-6

The tool gives these words to `CreateProcessW` whole (4.1). What comes next is in the program of the user:

- A Java program reads its arguments through 4.2: loss outside the code page.
- `cmd.exe`, PowerShell and a program with a wide `main` read UTF-16: no loss (V).
- The Equinox launcher (`p2.exe`) has a wide `main`. From its source, it gives the program arguments to Java as UTF-16 and the JVM options in the code page (V).

So the tool cannot know if a word of a user command arrives whole.

### 4.6 The class path of a child: H-1

A child gets `-cp` with the value of `java.class.path` of its parent. The parent got this text through its own launcher, so the same text passes the launcher of the child. No new loss.

## 5. The options

| | Option | The user's suite command changes | JRE 8 application and its agent | Attach (H-4) | Rules of `CLAUDE.md` | Cost and risk |
|---|---|---|---|---|---|---|
| a | The tool sends ASCII: each text that it builds is encoded | no | yes (one new agent option) | yes | kept | One small codec. The command line is longer and less easy to read. |
| b | Environment variable (Java reads and writes the environment as UTF-16: C, V) | no | yes for `premain` | **no**: a running process gets no new variable | kept | Two ways (b for the start, another for attach). The variable goes to each grandchild (the application, the suite commands). |
| c | A UTF-8 job file in a folder with an ASCII path | no | yes | yes | kept | It needs a folder that is ASCII and that the user can write. The temporary folder is below the user folder (`C:\Users\Çağrı\AppData\…`), so it has the same problem. A shared folder (`C:\ProgramData`) lets another user put a file there. |
| d | 8.3 short names (`GetShortPathName`) | no | yes | yes | no native call without a new dependency; a child `cmd` is an extra process | Short names can be off for a volume (V). A short name can change when the folder is made again. |
| e1 | Relative paths and the work folder of the child (UTF-16) | no | only when the jar and the file are below `workDir` | no | kept | It changes the work folder of the CLI child, and a suite without `workDir` uses that folder. |
| e2 | The Windows UTF-8 setting, or a manifest in `java.exe` | no | V on JRE 8 | V | kept | A change of the PC or of the product. Not a function of the tool. |
| e3 | `JAVA_TOOL_OPTIONS` for the agent option | no | no gain: the JVM reads it with `getenv` (V) | no | kept | It reaches each JVM that the application starts. |

## 6. The choice: option (a), a percent form in ASCII

### 6.1 Reasons

1. ASCII is the same in each code page, in the best fit, and in the UTF-8 decode of the agent options. So option (a) is right on JDK 8, 17, 21 and 25, with each code page, and for a start and an attach call. It needs no fact that is still V.
2. One codec serves the three hops that the tool builds (H-1, H-2, H-4). Options b and e1 need a second way for attach.
3. The user's suite command does not change. The `{agent}` token stays.
4. The rules stay: no socket, no new dependency, no new file that the agent reads. The agent still gets one path, in its option, as today.
5. A text in plain ASCII goes as today, character for character. A PC that has only ASCII paths sees no change.

### 6.2 The encoded form (`smoker.core.io.ArgCode`, new)

- A text is **plain** when each character is U+0020 to U+007E.
- `encode`: take the UTF-8 bytes. A byte 0x20 to 0x7E stays, except `%`. Each other byte, and `%`, becomes `%` and two upper-case hex digits.
  `C:\Users\Çağrı\.smoker` becomes `C:\Users\%C3%87a%C4%9Fr%C4%B1\.smoker`. The ASCII parts stay easy to read.
- `decode`: strict. A `%` without two hex digits, a character that is not plain, or bytes that are not UTF-8 give an `IllegalArgumentException`.
- Java 8 only, no dependency. The class is in `smoker-core`, so the agent, the CLI and the tests use the same code.

A percent form, not Base64: the user reads the command in the console line `$ …`, in the process list and in the logs.

### 6.3 H-1: the arguments of a CLI child (`--encoded-args`)

- `ArgCode.encodeArgs(list)`: when each argument is plain, the list does not change. If not, the result is the word `--encoded-args` and then each argument in the encoded form.
- `Main.main` looks at its first argument. When it is `--encoded-args`, `Main` decodes each other argument and continues as before.
- `UiRuns`, `UiRecord` and `UiApp` build the child command in one new function, `UiRuns.childCommand(args)`: the Java command, `-cp`, the class path, `smoker.cli.Main`, then `ArgCode.encodeArgs(args)`.
- The rule is the same on each OS. So the tests on macOS run the same code as Windows.
- `--encoded-args` is also a documented form for a pipeline (H-0, section 7.1). A pipeline is then free of the code page of its runner.

### 6.4 H-2 and H-4: the agent option (`configEncoded=`)

- `AgentCall.argument(Path cfgFile)` (new): `config=<absolute path>` for a plain path, as today. If not, `configEncoded=<encoded path>`.
- `Main.start` and `AgentCall.call` use it. `Main.start` gets a function without a process, `Main.appCommand(appCmd, agentJar, configFile)`, so a test can read the words.
- The agent: `AgentConfig.fromArgs` accepts `config=<path>` and `configEncoded=<text>`. The file and all other keys do not change.
- A user who writes the agent option by hand (`eclipse.ini`) can use `configEncoded=` too.

### 6.5 What the fix does not change

- The `app` command of the user and the suite commands (text and tokens).
- The configuration file of the agent, the control files, the session files.
- The agent jar path in the option. It cannot be encoded: the JVM opens the jar before the agent runs (section 7.2).
- Each present command line with plain ASCII paths.

### 6.6 Requirements (new)

| ID | Pri. | Requirement | Acceptance criterion |
|---|---|---|---|
| R-86 | M | Each path that the tool gives to its own child process, to the agent option and to an attach call shall arrive whole, for each character and each Windows code page. | On Windows with code page 1252, with a home folder and a session folder `Çağrı Ö Š`: a run from the UI, a recording, and a run in a running application give the same results as with ASCII folders. |
| R-87 | S | For a path that the tool cannot carry, the tool shall give a text that names the path, the code page and the way out. It shall not give a stack trace or a path with `?` without a reason. | The cases of section 8 give their texts. |

## 7. The limits that stay

### 7.1 H-0: the options that the user gives to the tool

The launcher of the tool loses the character before the tool runs. The tool cannot repair it. Three ways out, all in the README:

1. Go to the folder (`cd`) and give a relative path. The current folder is UTF-16 in Java (C: `GetCurrentDirectoryW`).
2. Give no `--home`: the default is `<user.home>/.smoker`, and Java reads `user.home` as UTF-16 (C: `SHGetKnownFolderPath`). In the UI, the session folder comes in a request (UTF-8), not on a command line.
3. Use `--encoded-args` (6.3).

Check: on JDK 17 or later the lost character is `?`, and `?` is never in a Windows path. The tool gives text T-3.
On a JRE 8 as the Java of the tool, the best fit gives another letter (`Çagri`). The tool cannot see that. The user gets the present "not found" text with the changed name. The README says it.

### 7.2 The agent jar path

The JVM opens the jar from the bytes of the option. The path cannot be encoded.
Rule: the code page of the PC must carry each character of the absolute path of the agent jar (S, spike S-7: a folder `Ç Ö` and a folder `Š` work, a folder `ğ` or `ı` does not).
Check: the commands `run`, `record` and `app` and the three start requests of the server test the path before they start a process. Text T-1.

The tool does not copy the jar to another folder. Reasons: the temporary folder is below the user folder; a shared folder lets another user of the PC replace the jar that the application loads; the copies need a clean-up.
The user installs the tool one time and can choose its folder. This is question Q-2 for the owner.

The same rule applies to `smoker-cli.jar` and to the JDK: a Java that cannot read its own path does not start. The tool cannot give a text for that.

### 7.3 The user commands: H-3, H-5, H-6

The tool cannot know the program (4.5). Check: before the tool starts `app`, a `before`, an `after` or a `reset` command, it tests each word against the code page. A word that the code page cannot carry gives the warning T-2. The command starts.
Way out for the user: set `workDir` (it has no loss) and write relative paths in the command.
A warning, not an error: a native program can read the word whole. This is question Q-1 for the owner.
The `reset` commands that the agent runs (H-6) are the same texts as the `reset` commands of the suite. The CLI gives the warning at the start of the job; the agent gives none.

### 7.4 Other limits

- A word that the code page carries, but that has bytes 0x80 to 0x9F or Turkish letters, is right for a program argument and wrong only in an agent option (4.3). The tool builds each agent option, so no user word is in this case.
- The console texts and the logs (`cli-output.log`, `app-output.log`) are in the console charset. A path in a log line can show `?`. The files and the pages (JSON, UTF-8) show the right path. No change.
- A path with a character that is not in Unicode BMP (a surrogate pair): the encoded form carries it. No test on Windows.

## 8. The error texts

`<cp>` is the value of `sun.jnu.encoding`, for example `Cp1252`. `U+<hex>` is the first character that the code page cannot carry. All fixed parts are ASCII.

| ID | Case | Where | Exit code or status | Text |
|---|---|---|---|---|
| T-1 | The code page cannot carry the agent jar path | `run`, `record`, `app` | 2 | `<command>: the code page <cp> of this PC cannot carry the character U+<hex> in the path of the agent jar: <path>. Put smoker-agent.jar in a folder with an ASCII path.` |
| T-1 | the same | server: `POST …/runs`, `POST …/record`, the `app` requests | 409 | the same text, with `run`, `record` or `app` |
| T-1 | the same | `ui`, at its start | none: `ui` continues | `ui: warning: ` and the text without its first word |
| T-2 | The code page cannot carry a word of a user command | CLI, before the line `$ <command>` | none: the command starts | `warning: <field>: the code page <cp> of this PC cannot carry the character U+<hex> in "<word>". A Java program gets another character in its place. Use workDir and a relative path.` `<field>` is `app`, or the name that the tool gives the command in its other texts: `before[<n>]`, `reset-<k>[<n>]`, `after[<n>]`. |
| T-3 | An option value that is a path has `?` (Windows) | CLI | 2 | the present text, for example `run: --home is not a path: <text>`, and then: ` Windows put "?" in the place of a character that the code page <cp> cannot carry. Go to the folder and give a relative path, or use --encoded-args.` An option without its own text gets: `<text> is not a path.` and the same sentences. |
| T-4 | An argument after `--encoded-args` is not in the encoded form | CLI | 2 | `--encoded-args: not in the encoded form: <word>` |
| T-5 | The value of `configEncoded=` is not in the encoded form | agent | as a wrong `config=` today (`premain`: exit code 2; attach: the call fails) | `[smoker] fatal: configEncoded: not in the encoded form: <text>` |
| T-6 | The attach argument (`<jar>=<argument>`) is longer than 1000 bytes in the code page | CLI | as each failed agent call | `the call of the agent has <n> bytes and the limit is 1000: use a shorter folder path (<configuration file>)` |

T-3 on other systems: the present text only. T-6 is new because the encoded form is longer, and JDK 8 and 21 cut the text without a sign (4.4).

## 9. The tests

### 9.1 Unit tests on each OS (they fail on macOS before the fix)

- `ArgCodeTest` (`smoker-core`): `Çağrı Ö`, `%`, a blank, a surrogate pair and a control character go there and back; a plain list does not change; the strict decode refuses a bad text.
- `AgentConfigTest`: `configEncoded=` reads a file in a folder `Çağrı Ö`; T-5.
- `AgentCallTest`, new `AgentOptionTest`: for a file in `Çağrı Ö Š`, the argument and the `-javaagent` word after the jar path are plain, and `ArgCode.decode` gives the path. For a plain path the word equals the present text.
  `AgentCallTest.theArgumentKeepsABlankAndANonAsciiCharacter` gets a new assertion: the old one asserts the defect.
- `UiRunsTest`, `UiRecordTest`, `UiAppTest`: with a home and a session folder `Çağrı Ö`, each word that the fake starter gets after `smoker.cli.Main` is plain, the first is `--encoded-args`, and the decode gives the folders. With ASCII folders the present assertions pass without a change.
- `CodePageTest`: with the charsets `windows-1252` and `windows-1254` as parameters: `ğ` is carried by 1254 and not by 1252; the texts T-1, T-2, T-3 and T-6 character for character.

### 9.2 Tests with a real child process

- `EncodedArgsChildTest` (`smoker-cli`): `smoker.cli.Main` as a child, with `check-release <folder Çağrı Ö Š>` through `ArgCode.encodeArgs`; the folder has an `eclipse.ini` with the agent option; exit code 1.
  A second test adds `-Dsun.jnu.encoding=US-ASCII` to the child and runs only on a JRE 8 (`Assume`). It forces the defect on macOS (S, section 2): the plain command gives exit code 2 there.
- `AttachTest.anAgentLoadReachesAnotherJvm` with `Çağrı Ö` again and the argument of `AgentCall.argument`.
- `MachineLockTest` and `RunningAppTest` with `Çağrı Ö` again. `TestNames` is deleted. The test child `LockChild` gets its folder in the encoded form.

On macOS these tests pass before and after the fix (UTF-8), except the JRE 8 test. Their failing run is the Windows CI.

### 9.3 Windows CI (code page 1252, jobs `default` and `locale-tr-jre8`)

- Before the fix: the failing run is 48216489684 (S). The spike run (section 13) gives a second record with the present head.
- After the fix: both jobs pass with `ğ`, `ı` and `Š` in the names of 9.2 and 9.4.

### 9.4 Integration test

- `SelfTestIT#aRunningApplicationServesJobsAndHoldsTheMachine`: the home folder is `home Çağrı Ö` again. `carriedName()` is deleted.
  The test starts the CLI as a pipeline does, so its own command lines use `ArgCode.encodeArgs`.
- New `SelfTestIT#aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi`: a session folder `oturum Çağrı Ö Š` and a home folder `ev Çağrı Ö`.
  `run --session` (encoded) gives NO_GOLDEN; after `approve`, PASS. `ui` with that home: `POST …/runs` gives PASS. `app-output-1.log` or the CLI output has `configEncoded=`. A run of an ASCII session has `config=`.

### 9.5 Check on `p2.product` (owner, `docs/f-36-windows-check.md`)

1. Record the code page (`Get-WinSystemLocale`, `[Text.Encoding]::Default.CodePage`), the JDK of the tool and the JRE of the application.
2. `ui --home "<absolute folder with ğ>"` in PowerShell: exit code 2 and T-3.
3. `cd` to that folder, `ui --home .`: a session in a folder `Çağrı Ö`; `Run` gives the same result as the ASCII session; the output has `configEncoded=`.
4. A recording with `Save` in that session; a run of it passes.
5. `Start`, a run in the running application, `Close`; `Connect…` to a `p2.product` that the owner started, a run, `Disconnect`.
6. The agent jar in a folder with `ğ`: `Run` shows T-1.
7. A build folder with `ğ` and `{build}` in `app`: the warning T-2 is in the output. Record what `p2.product` does.
8. A command line with `--encoded-args`: the run passes.
9. The ASCII session: the output has `config=`, the results do not change.

## 10. The documents

- `README.md`: a new section "Paths with characters outside ASCII" (the rule, the three ways out of 7.1, the limits of section 7, the texts); item 8 of "Running application" points to it; "Agent configuration file" (`configEncoded=`); the usage block and `Main` (`--encoded-args`); "Run from the UI", "Record from the UI", "Running application" (the child command); "Shared machine" (the pipeline example).
- `docs/architecture.md`: section 3c and the class map (`ArgCode`, `CodePage`), one decision: each text that the tool gives to a child process or to the agent on a command line is ASCII.
- `docs/development-plan.md`: F-36, R-86, R-87, a task list.
- `CLAUDE.md`: one hard constraint (the decision above), the `SelfTestIT` paragraph, a state entry, "Read first".
- `docs/f-36-windows-check.md` and `docs/f-36-windows-report.md`.
- `docs/wp-15-windows-check.md`: the note on folder names points to the new section.

## 11. The risks

| Risk | Effect | Answer |
|---|---|---|
| A new CLI with an old agent jar | The old agent does not know `configEncoded=` and ends with `use config=<file>`. Only for a path that is not plain. | The two jars ship together. An attach call compares `agentId` already. The README says it. |
| The command line is less easy to read | A user reads `%C4%9F` in the `$` line and in the process list. | Percent form, not Base64: the ASCII parts stay. Plain paths do not change. |
| The encoded form is longer | The attach argument can pass 1023 bytes, and JDK 8 and 21 cut it without a sign (C). | T-6. |
| The check uses the code page of the Java of the tool | A program that reads UTF-16 gets a warning without a cause. | T-2 is a warning. Q-1. |
| The defect does not show on macOS | A change can break Windows and pass here. | The unit tests assert "each word is plain" on each OS. The JRE 8 child test forces the decode defect. The Windows CI runs `ğ`, `ı`, `Š`. |
| An unknown charset name in `sun.jnu.encoding` (JRE 8 with code page 65001: V) | The check cannot test. | The check then passes each text. The encoded form does not need the charset. |
| The facts of 4.3 for code page 1254 are C and V, not S | The README could state a wrong cause. | The choice does not depend on them (6.1). The spike tests `Š` on code page 1252, which is the same code path. The README marks 1254 as "not tested". |

## 12. Decisions of the owner (2026-12-09)

- **Q-1.** A word of the user's `app` command or of a suite command that the code page cannot carry gives a warning (T-2), not an error.
- **Q-2.** An agent jar in such a folder gives the text T-1. The tool does not copy the jar.
- **Q-3.** `--encoded-args` is a public form for pipelines. The README documents it.
- **Q-4.** The code page of the field PCs is not known. The fix covers 1252 and 1254. The check on `p2.product` records the code page, and the README marks 1254 as "not tested" until a run shows it.
- **Q-5.** The spike (section 13) runs first, as Task 1 of the plan.
- **Q-6.** A folder `C:\…\Çağrı Ö` is enough for the check on `p2.product`. A real Windows user with such a name is not necessary.

## 13. The spike on the Windows CI runner

No key fact changes the choice (6.1). The spike settles the facts with the mark V that set the checks and the README texts. It is not run yet.

Branch `hosted-check/f-36-spike`, from the present head. It holds one test class that asserts nothing and prints lines with the prefix `F36 ` (each character outside ASCII as `\uXXXX`), and the names `Çağrı Ö` in `MachineLockTest`, `AttachTest` and `SelfTestIT` again. The branch is deleted after the run. It is never merged.

| ID | What it prints (jobs `default` on JDK 21 and `locale-tr-jre8` on JRE 8) | Expected | What it decides |
|---|---|---|---|
| S-1 | `java.version`, `sun.jnu.encoding`, `file.encoding`, `native.encoding`, the output of `chcp` | `Cp1252` | the evidence line of the README |
| S-2 | The argument `Çağrı Ö Š` as a child gets it | JDK 21: `Ça?r? Ö Š`. JRE 8: `Çagri Ö Š`. | 4.2; T-3 can see only `?` |
| S-3 | The same argument through `--encoded-args` (a copy of the codec in the test) | whole | 6.3 |
| S-4 | An environment variable `Çağrı Ö` as a child reads it | whole | option b (for the record) |
| S-5 | The options of `-javaagent:<jar>=config=<…\Çağrı Ö Š\a.cfg>` as `premain` gets them, plain and encoded | plain: `Ö` right, `ğ` lost, `Š` as U+008A. Encoded: whole. | 4.3; the cause text for code page 1254 |
| S-6 | The argument of an attach call as `agentmain` gets it: JDK 21 → JDK 21 and JDK 21 → JRE 8, plain and encoded | plain: `?` for `ğ` and `ı`. Encoded: whole. | 4.4 |
| S-7 | The agent jar in a folder `Ç Ö` and in a folder `ğ`: does `premain` run, does the attach call pass, and the error text of the JVM | `Ç Ö`: yes. `ğ`: no. | the rule of 7.2: "the code page carries it", or "ASCII only" |
| S-8 | `user.dir` of a child with the work folder `Çağrı Ö`, and the read of a relative file there | whole | way out 1 of 7.1, the way out of T-2 |
| S-9 | A child with `-Dx=Ç Ö` and with `-cp` in a folder `Ç Ö` | whole | 4.6 |
| S-10 | The short name of `…\Çağrı Ö` from `cmd /c for %I in ("<path>") do @echo %~sI` | an ASCII name, or the long name | option d (for the record) |
| S-11 | The three tests with `Çağrı Ö` again | they fail as in run 48216489684 | the failing run of 9.3 |

## 14. Results of the spike

Run 48255251391 (commit 0ff5830 of the branch `hosted-check/f-36-spike`, deleted after the run; jobs `default` and `locale-tr-jre8`, Windows Server 2025, GitHub-hosted).
The first run, 48253779063 (commit before 0ff5830), gave the same lines for S-1 to S-8 and S-10. Its S-9 used a folder with `ğ` and `ı` only, so it tested nothing for `Ç Ö`. S-9 was changed for run 48255251391.
The full lines are in `.superpowers/sdd/2026-12-09-f-36-non-ascii-paths-windows/task-1-report.md` (not in Git).
In the lines below, JDK 21 and JRE 8 are the Java of the child. Each character outside ASCII is written as `\uXXXX` in the test output.

| ID | Result | Against the expectation |
|---|---|---|
| S-1 | `sun.jnu.encoding=Cp1252`, `native.encoding=Cp1252` (JDK 21), `file.encoding=UTF-8` (JDK 21) or `Cp1252` (JRE 8), `chcp` gives `437` (the OEM code page, not the ANSI one). JDK 21.0.13.1 and 8.0.514. | as expected (a new fact: `chcp` is 437) |
| S-2 | JDK 21: `\u00C7a?r? \u00D6 \u0160`. JRE 8: `\u00C7agri \u00D6 \u0160`. | as expected |
| S-3 | `--encoded-args` form: whole text after decode, on both JDKs | as expected |
| S-4 | Environment variable `Çağrı Ö`: whole, on both JDKs | as expected |
| S-5 | Plain option, JDK 21 child: `\u00C7a?r? \u00D6 \u008A` and the last character `g` of `a.cfg` is lost (`a.cf`). JRE 8 child: `\u00C7agri \u00D6 \u008A`, also `a.cf`. Encoded option: whole, on both. | as expected, with one new fact: the character after `Š` is lost too |
| S-6 | Attach, JDK 21 to JDK 21: plain `?` for `ğ` and `ı`, `Š` as U+008A, last character lost; encoded whole. JDK 21 to JRE 8: the same text in `agentmain`, but the call ends with `NoAnswerCode: Failed to load agent library: 0` (the code that the tool accepts as an answer). Encoded whole. | as expected |
| S-7 | Jar in a folder `Ç Ö`: `premain` runs (JDK 21 and JRE 8) and the attach call passes. Folder `Š`: the same. Folder `ğ` or `ı`: `premain` does not run, the JVM ends with exit code 1 and `Error opening zip file or JAR manifest missing : ...\jar ?\a.jar` (JRE 8 shows `jar g\a.jar` or `jar i\a.jar`); the attach call gives `IOException: Agent JAR not found or no Agent-Class attribute` (JDK 21) or `Failed to load agent library: 100` (JRE 8). | as expected |
| S-8 | A child with the work folder `Çağrı Ö`: `user.dir` whole and the relative file is read, on both JDKs | as expected |
| S-9 | `-cp` in a folder `Ç Ö`: runs. `-cp` in a folder `Çağrı Ö`: `Could not find or load main class` (both JDKs). `-Dx=Çağrı Ö`: `\u00C7a?r? \u00D6` (JDK 21), `\u00C7agri \u00D6` (JRE 8). | different from the table: the property loses the character, as the argument does (4.2); the class path works as 4.6 says for characters of the code page |
| S-10 | `cmd /c for %I in (.) do @echo %~sfI` in `...\Çağrı Ö` gives the long path with `g` for `ğ` and no 8.3 name | different: no ASCII short name exists on the runner (option d is not an option there) |
| S-11 | Both runs: `MachineLockTest.aHomeWithABlankAndANonAsciiCharacterHoldsARunningApp` fails (`InvalidPathException: Illegal char <?>` on JDK 21, `NoSuchFileException ...\?agri ?\app\app.lock` on JRE 8). `AttachTest.anAgentLoadReachesAnotherJvm` fails on JDK 21 (`...\u00C7a[?r?] ...` was expected whole). In run 48255251391, with `-Dmaven.test.failure.ignore=true`, `SelfTestIT.aRunningApplicationServesJobsAndHoldsTheMachine` fails in both jobs (`ui: --home is not a valid path: Illegal char <?>`). `AttachTest` does not run on JRE 8 (no attach). | as expected |

Not tested by the spike: JDK 25, code page 1254, the Windows UTF-8 setting, a launcher that is not `java.exe`. These keep the mark V.
The rule of the agent jar (7.2) is: the code page of the PC must carry each character of the absolute path. S-2 and S-5 are as expected, so the design text of sections 6 and 7 does not change.
