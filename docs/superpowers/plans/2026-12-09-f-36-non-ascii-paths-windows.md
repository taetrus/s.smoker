# F-36 Paths With Characters Outside ASCII on Windows Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A home folder, a session folder and a build folder with characters outside the Windows code page (`C:\Users\Çağrı\.smoker`) work for a run, a recording and a running application. Where the tool cannot carry a path, the user gets a clear text.

**Architecture:** Each text that the tool builds for a child process or for the agent on a command line is sent in ASCII. One codec (`smoker.core.io.ArgCode`, a percent form of the UTF-8 bytes) serves three hops: the arguments of a CLI child (`--encoded-args`), the agent option (`configEncoded=`) and the attach argument. A plain ASCII text goes as today. One class (`smoker.cli.CodePage`) tests the texts that cannot be encoded (the agent jar path, the commands of the user, the options that the user gives) and makes the error texts.

**Tech Stack:** Java 8 source level, Maven on JDK 17 or later, JUnit 4. No front-end change. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-09-f-36-non-ascii-paths-windows-design.md` (a proposal; the owner must approve it before Task 0). The spec wins where this plan and the spec differ. Each "spec N" below is a section of it. T-1 to T-6 are the texts of spec 8. S-1 to S-11 are the spike items of spec 13. Q-1 to Q-6 are the questions of spec 12.

## Global Constraints

- Java 8 source level in all Java code: no `var`, `List.of`, `String.isBlank`, `Files.readString`. `java.util.Base64` is not needed. JSON only through `smoker.core.io.Json`.
- No new runtime dependency in the agent jar or the CLI jar. No native call. No bytecode instrumentation. The agent gets no socket and reads no new file.
- All case conversion uses `Locale.ROOT` (hex digits: `Character.forDigit` and `Character.toUpperCase`, or a fixed table). All new CLI, agent and server texts are ASCII; a character of a path shows as `U+<hex>`.
- A plain text (each character U+0020 to U+007E) keeps its present form on each command line. The present tests pass without a change of their assertions.
  The one permitted exception is `AgentCallTest.theArgumentKeepsABlankAndANonAsciiCharacter`: its old assertion is the defect.
- The encoded form is used on each OS, not only on Windows. No `if (windows)` around the codec. The one Windows test is in T-3 (`?` is a legal character of a file name on macOS and Linux).
- The owner's answers to Q-1 and Q-2 can change Tasks 6 and 7. The plan uses the proposals of the spec: T-2 is a warning, and the tool copies no jar.
- Documents in Simplified Technical English. When a task adds an option, a key or a text that a user sees, it updates `README.md` in the same commit. State only facts that a build, a test or a run showed; mark each other fact as "not tested".
- Branch `f-36-non-ascii-paths`, from `master` after PR #62 (WP-15) is merged. Commit messages start with `F-36:` and name R-86 or R-87. Never `git add -A`. The repository config sets the noreply author address; do not change it.
- One Maven build at a time, in the foreground only, with the prefix `caffeinate -d` on macOS. Do not type into the demo windows while the integration tests run. A test stops only the processes that it started.
- Focused Java run: `mvn -B -pl smoker-cli -am test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false` (or `-pl smoker-core`, `-pl smoker-agent`).
- After each task that changes `smoker-agent` or `smoker-core` (Tasks 2 and 3): `caffeinate -d mvn -B verify` and `caffeinate -d mvn -B verify -Plocale-tr`.
- JRE 8 on this Mac: `/Library/Java/JavaVirtualMachines/temurin-8.jdk/Contents/Home/bin/java` (option `"-Djvm=<path>"`).

## Review Focus

1. A plain path: the command of a CLI child, the `-javaagent` word and the attach argument are the present texts, character for character (Task 4 `aPlainPathKeepsConfig`, Task 5 `asciiFoldersKeepThePresentCommand`).
2. A path with `%` and a character outside ASCII (`C:\50% Çağrı`): the form goes there and back, and a plain path with `%` is not decoded (Task 2 `aPercentSignGoesThereAndBack`, `aPlainListDoesNotChange`).
3. Windows code page 1252 with `ğ`, `ı` and `Š`: the three hops carry the path (Task 8, Task 10). `Š` is in the code page and still breaks the plain agent option (spec 4.3).
4. No word that the tool builds has a character outside ASCII, except the agent jar path and the class path (Task 4 `eachWordAfterTheJarIsPlain`, Task 5 `eachArgumentOfTheChildIsPlain`).
5. A check never stops a job that works today: T-2 is a warning, and an unknown charset name makes each check pass (Task 6 `anUnknownCharsetCarriesEachText`).

## Names and shapes that more than one task uses

**The encoded form** (spec 6.2): UTF-8 bytes; a byte 0x20 to 0x7E stays, except `%`; each other byte and `%` become `%` and two upper-case hex digits. `C:\Users\Çağrı\.smoker` is `C:\Users\%C3%87a%C4%9Fr%C4%B1\.smoker`.

**The mark of a CLI child:** the first argument `--encoded-args`. **The agent option:** `configEncoded=<encoded absolute path>`.

**Folder names of the tests:** `Çağrı Ö` (as before commit ac59a7a), and `Çağrı Ö Š` where the agent option is in the test.

**Texts:** T-1 to T-6 of spec 8, character for character. Copy them from the spec, not from this plan.

**Exit codes:** 2 for T-1, T-3 and T-4. T-2 changes no exit code.

---

### Task 0: The plan documents

Do this task after the owner approves the spec. Write the answers to Q-1 to Q-6 into spec 12 first.

**Files:**
- Modify: `docs/development-plan.md` (the row F-36: design approved, with the date; the rows R-86 and R-87 of spec 6.6; a task list "F-36" in section 4.3 with the 11 titles below, in the form of the F-35 list)
- Modify: `CLAUDE.md` ("Read first": the two new document paths; F-36 is designed, not built)
- Modify: `docs/superpowers/specs/2026-12-09-f-36-non-ascii-paths-windows-design.md` (the state line; the answers)

- [ ] **Step 1:** Make the document changes.
- [ ] **Step 2:** `git add` the three files and this plan; `git commit -m "F-36: design and plan (R-86, R-87)"`.

---

### Task 1: The spike on the Windows CI runner

It settles the facts with the mark V (spec 13). It changes no product code. Skip it only if the owner says so (Q-5); then the rule of the agent jar is "ASCII only" in Task 6.

**Files (on the branch `hosted-check/f-36-spike` only; never merged):**
- Create: `smoker-cli/src/test/java/smoker/cli/SpikeF36Test.java`
- Create: `smoker-cli/src/test/java/smoker/cli/SpikeF36Child.java` (a `main` that writes its arguments, one environment variable, `user.dir` and one system property to a UTF-8 file; a `premain` and an `agentmain` that write their argument to a UTF-8 file)
- Modify: `MachineLockTest.java`, `AttachTest.java`, `SelfTestIT.java`: the name `Çağrı Ö` again (S-11)
- Modify (on the work branch, after the run): the spec, a new section 14 "Results of the spike"

**Interfaces:**
- Produces: lines in the build log with the prefix `F36 `, one for each of S-1 to S-10, with each character outside ASCII as `\uXXXX`. The test asserts nothing.

- [ ] **Step 1:** Make the branch `hosted-check/f-36-spike` from the present head. Write the two classes. `SpikeF36Test` builds the agent jar of S-5 to S-7 as `AttachTest` builds its jar (a `Manifest` with `Premain-Class` and `Agent-Class`). The file that a child writes has an ASCII path below `target/`.
- [ ] **Step 2:** Run it on this Mac: `mvn -B -pl smoker-cli -am test -Dtest=SpikeF36Test -Dsurefire.failIfNoSpecifiedTests=false`. Expected: eleven `F36 ` lines; each text is whole (UTF-8).
- [ ] **Step 3:** Push the branch. Read the `F36 ` lines of the jobs `default` and `locale-tr-jre8`, and the failures of the three tests (S-11).
- [ ] **Step 4:** Write the lines into spec 14 with the run number. For each of S-1 to S-10, write "as expected" or the difference. Change the mark V to S in spec 4 where the run showed the fact.
- [ ] **Step 5:** Decide the rule of the agent jar from S-7 (spec 7.2). If the result of S-2 or S-5 is not the expected one, STOP and plan again with the owner: the checks T-1 to T-3 depend on them. The choice of the encoded form does not.
- [ ] **Step 6:** Delete the remote branch. On the work branch: `git commit -m "F-36: results of the spike on the Windows CI (run <n>)"` (the spec only).

---

### Task 2: Core: the codec `ArgCode` (R-86)

**Files:**
- Create: `smoker-core/src/main/java/smoker/core/io/ArgCode.java`
- Test: `smoker-core/src/test/java/smoker/core/io/ArgCodeTest.java`

**Interfaces:**
- Produces:
  ```java
  public final class ArgCode {
      public static final String MARK = "--encoded-args";
      public static boolean plain(String s);                    // each character U+0020 to U+007E
      public static String encode(String s);
      public static String decode(String s);                    // IllegalArgumentException("not in the encoded form: <s>")
      public static List<String> encodeArgs(List<String> args); // all plain: a copy without a change; else MARK and encode(each)
      public static String[] decodeArgs(String[] argv);         // argv[0] is MARK: decode(each other); else argv itself
  }
  ```

- [ ] **Step 1: Write the failing tests** in `ArgCodeTest`:
  - `aNameWithTurkishLettersGoesThereAndBack`: `Çağrı Ö`; the encoded text is `%C3%87a%C4%9Fr%C4%B1 %C3%96`; `plain(encoded)` is true.
  - `aPercentSignGoesThereAndBack`: `C:\50% Çağrı` encodes with `%25`; the decode gives the text.
  - `aSurrogatePairAndAControlCharacterGoThereAndBack`: U+1F600 and a tab.
  - `aPlainTextWithoutPercentIsItsOwnEncodedForm`.
  - `decodeRefusesABadText`: `%`, `%4`, `%zz`, `ğ`, and `%C3` alone (not UTF-8); each message is `not in the encoded form: <text>`.
  - `aPlainListDoesNotChange`: `["run", "--session", "C:\\a b\\50%"]` comes back equal, without the mark.
  - `aListWithOneOtherCharacterGetsTheMarkAndEachArgumentEncoded`: the first element is `--encoded-args`; `decodeArgs` gives the first list.
  - `decodeArgsWithoutTheMarkGivesTheSameArray` (`assertSame`), also for an empty array.
  - `theHexDigitsAreUpperCaseInTheTurkishLocale`: set `Locale.setDefault(new Locale("tr", "TR"))` in the test and put it back in `finally`.
- [ ] **Step 2: Run them.** `mvn -B -pl smoker-core test -Dtest=ArgCodeTest`. Expected: FAIL (the class does not exist).
- [ ] **Step 3: Implement.** `encode`: loop on `s.getBytes(StandardCharsets.UTF_8)`. `decode`: collect the bytes, then decode with `StandardCharsets.UTF_8.newDecoder()` and `CodingErrorAction.REPORT` for both actions.
- [ ] **Step 4: Run the focused tests.** Expected: PASS.
- [ ] **Step 5:** `caffeinate -d mvn -B verify` and `-Plocale-tr`. Expected: pass; `smoker-core` has the new tests; IT 27.
- [ ] **Step 6: Commit.** `F-36: the ASCII form of an argument, ArgCode (R-86)`.

---

### Task 3: Agent: the option `configEncoded=` (R-86)

**Files:**
- Modify: `smoker-agent/src/main/java/smoker/agent/AgentConfig.java:114` (`fromArgs`, and the class comment at line 24)
- Modify: `smoker-agent/src/main/java/smoker/agent/SmokerAgent.java:18` (the class comment)
- Modify: `README.md` ("Agent configuration file": one paragraph on `configEncoded=`, with the example of this plan)
- Test: `smoker-agent/src/test/java/smoker/agent/AgentConfigTest.java`

**Interfaces:**
- Consumes: `ArgCode.decode`.
- Produces: `AgentConfig.fromArgs(String)` accepts `config=<path>` (as today) and `configEncoded=<text>`. A bad form gives `IllegalArgumentException("configEncoded: not in the encoded form: <text>")` (T-5; `SmokerAgent.parseConfig` adds `[smoker] fatal: `). Each other text gives the present `use config=<file> (see README)`.

- [ ] **Step 1: Write the failing tests** in `AgentConfigTest`:
  - `configEncodedReadsAFileInAFolderOutsideAscii`: write a configuration file in `<tmp>/Çağrı Ö Š/agent.cfg`; `fromArgs("configEncoded=" + ArgCode.encode(path))` gives its values.
  - `configEncodedWithABadFormIsRefused`: `configEncoded=%zz`; the message of T-5.
  - `configEncodedWithoutAValueGivesThePresentText`: `configEncoded=`.
  - `aPlainConfigWithAPercentSignIsNotDecoded`: a file in a folder `50%41`; `config=<path>` reads it.
- [ ] **Step 2: Run them.** `mvn -B -pl smoker-agent -am test -Dtest=AgentConfigTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL for the first three.
- [ ] **Step 3: Implement** in `fromArgs`. No other class changes.
- [ ] **Step 4: Run the focused tests, then the module.** Expected: PASS; the present test of `use config=<file> (see README)` passes without a change.
- [ ] **Step 5:** `caffeinate -d mvn -B verify` and `-Plocale-tr`. Expected: pass.
- [ ] **Step 6: Commit.** `F-36: the agent reads configEncoded= (R-86)`.

---

### Task 4: CLI: the agent option and the attach argument in ASCII (R-86)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/AgentCall.java:73` (the argument of `load`)
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java:858` (`start`: the words come from the new `appCommand`)
- Test: `smoker-cli/src/test/java/smoker/cli/AgentCallTest.java`, `AttachTest.java`
- Create: `smoker-cli/src/test/java/smoker/cli/AgentOptionTest.java`

**Interfaces:**
- Consumes: `ArgCode.plain`, `ArgCode.encode`.
- Produces: `static String AgentCall.argument(Path cfgFile)`: `config=<absolute path>` for a plain path, else `configEncoded=<encoded absolute path>`.
- Produces: `static List<String> Main.appCommand(String appCmd, Path agentJar, Path configFile)`: the words of `Processes.split(appCmd)` with `-javaagent:<agentJar>=<AgentCall.argument(configFile)>` at `{agent}`, else after the first word. `Main.start` calls it and starts the process as today.

- [ ] **Step 1: Write the failing tests.**
  `AgentOptionTest`:
  - `aPlainPathKeepsConfig`: jar `/opt/smoker/smoker-agent.jar`, file `/tmp/a b/agent.cfg`, command `java -jar app.jar`; the result is `[java, -javaagent:<jar>=config=<absolute file>, -jar, app.jar]`.
  - `eachWordAfterTheJarIsPlain`: the file in `<tmp>/Çağrı Ö Š/agent.cfg`; the agent word is `-javaagent:<jar>=configEncoded=<text>`; `ArgCode.plain(text)`; `ArgCode.decode(text)` equals the absolute path.
  - `theTokenSetsThePlaceOfTheOption`: `p2.exe -vmargs {agent} -Dx=1`.
  `AgentCallTest`:
  - Change `theArgumentKeepsABlankAndANonAsciiCharacter`: `f.argument` starts with `configEncoded=`, is plain, and its decode equals `cfgFile.toAbsolutePath().toString()`. The other assertions stay.
  - New `aPlainFolderKeepsTheArgument`: the argument equals `config=` and the absolute path.
  `AttachTest.anAgentLoadReachesAnotherJvm`: the folder is `Çağrı Ö x` again (no `TestNames`); the argument is `AgentCall.argument(<folder>/a.cfg)`; the file that the test agent writes equals the argument, and its decode equals the path.
- [ ] **Step 2: Run them.** `mvn -B -pl smoker-cli -am test -Dtest=AgentOptionTest+AgentCallTest+AttachTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (`appCommand` and `argument` do not exist). On macOS `AttachTest` passes before and after the change; its failing run is S-11 of Task 1.
- [ ] **Step 3: Implement.** Move the lines 860 to 864 of `Main.start` into `appCommand`. No caller of `Main.start` changes.
- [ ] **Step 4: Run the focused tests, then** `mvn -B -pl smoker-cli -am test`. Expected: PASS, no new failure.
- [ ] **Step 5: Commit.** `F-36: the agent option and the attach argument are ASCII (R-86)`.

---

### Task 5: CLI: `--encoded-args` and the commands of the server children (R-86)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java:62` (`main`: the decode is the first statement; the usage comment at line 38 and the text of `usage`)
- Modify: `smoker-cli/src/main/java/smoker/cli/UiRuns.java:218` (the child command), `UiRecord.java:204`, `UiApp.java:204` (`begin` and its callers)
- Modify: `README.md` (the usage block: `--encoded-args`; one sentence in "Run from the UI", "Record from the UI" and "Running application" on the child command)
- Test: `smoker-cli/src/test/java/smoker/cli/UiRunsTest.java`, `UiRecordTest.java`, `UiAppTest.java`, `MachineLockTest.java`, `RunningAppTest.java` (`hold`), `LockChild.java`
- Create: `smoker-cli/src/test/java/smoker/cli/EncodedArgsChildTest.java`
- Delete: `smoker-cli/src/test/java/smoker/cli/TestNames.java`

**Interfaces:**
- Consumes: `ArgCode.encodeArgs`, `ArgCode.decodeArgs`.
- Produces: `static List<String> UiRuns.childCommand(List<String> toolArgs)`: `javaCommand()`, `-cp`, the value of `java.class.path`, `smoker.cli.Main`, then `ArgCode.encodeArgs(toolArgs)`. The three server classes build only `toolArgs` (`run`, `--session`, …).
- Produces: `Main.main` with a first argument `--encoded-args` decodes the other arguments. A bad argument gives T-4 on `System.err` and exit code 2.

- [ ] **Step 1: Write the failing tests.**
  `UiRunsTest`:
  - `eachArgumentOfTheChildIsPlain`: a home and a session folder below `<tmp>/Çağrı Ö`; after `POST …/runs` the command of the fake starter has `--encoded-args` after `smoker.cli.Main`; each later word is plain; `ArgCode.decodeArgs` of the words after `smoker.cli.Main` has `--session`, the folder, `--home` and the home.
  - `asciiFoldersKeepThePresentCommand`: the present assertion at line 203 passes without a change; add one assertion that the command has no `--encoded-args`.
  `UiRecordTest` and `UiAppTest`: one test each of the same form (`record --session`; `app start` and `app connect --pid`).
  `EncodedArgsChildTest`:
  - `aChildReadsAFolderOutsideAscii`: a folder `<tmp>/Çağrı Ö Š` with an `eclipse.ini` that has the line `-javaagent:C:\smoker\smoker-agent.jar=config=x.cfg`; start `java -cp <java.class.path> smoker.cli.Main` and `ArgCode.encodeArgs(["check-release", <folder>])` with the Java of `java.home`; exit code 1 (the child read the file).
  - `aChildWithAnAsciiArgumentEncodingReadsTheFolder`: `Assume` that `java.version` starts with `1.8`; the same child with `-Dsun.jnu.encoding=US-ASCII` before `-cp`; exit code 1. A second child with the plain arguments gives exit code 2: this assertion shows that the option forces the defect.
  - `aBadEncodedArgumentGivesExitCode2`: `--encoded-args check-release %zz`; exit code 2 and the output has T-4.
  `MachineLockTest.aHomeWithABlankAndANonAsciiCharacterHoldsARunningApp` (line 573): the folder `Çağrı Ö` again, no `TestNames`. `RunningAppTest.hold` gives its arguments through `ArgCode.encodeArgs`; `LockChild.main` starts with `args = ArgCode.decodeArgs(args)`. The other callers of `LockChild` give plain arguments and do not change.
- [ ] **Step 2: Run them.** `mvn -B -pl smoker-cli -am test -Dtest=UiRunsTest+UiRecordTest+UiAppTest+EncodedArgsChildTest+MachineLockTest+RunningAppTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (`childCommand` does not exist; then the words are not plain; the child gives exit code 2 for the mark).
  Then one run of `EncodedArgsChildTest` on JRE 8: add `"-Djvm=<JRE 8>"`. Expected: the forced test runs and fails.
- [ ] **Step 3: Implement.** `Main.main`:
  ```java
  try {
      argv = ArgCode.decodeArgs(argv);
  } catch (IllegalArgumentException e) {
      System.err.println(ArgCode.MARK + ": " + e.getMessage());
      System.exit(2);
  }
  ```
  `UiRuns.childCommand`, and its use in `UiRuns`, `UiRecord` and `UiApp`.
- [ ] **Step 4: Run the focused tests (default Java and JRE 8), then** `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: Commit.** `F-36: the server gives its children ASCII arguments, --encoded-args (R-86)`.

---

### Task 6: CLI: the check of the agent jar path and the limit of the attach argument (R-87)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/CodePage.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java:140`, `:494`, `:649`; `RecordSession.java:231`; `AppCommand.java:166` (after each read of `--agent`)
- Modify: `smoker-cli/src/main/java/smoker/cli/UiRuns.java` (the start of a run, beside the test for `noAgent`), `UiRecord.java:191`, `UiApp.java:219`
- Modify: `smoker-cli/src/main/java/smoker/cli/UiCommand.java:96` (the warning at the start)
- Modify: `smoker-cli/src/main/java/smoker/cli/AgentCall.java` (`call`: T-6 before `load`)
- Modify: `README.md` (the new section "Paths with characters outside ASCII": the rule of the agent jar and T-1)
- Test: create `smoker-cli/src/test/java/smoker/cli/CodePageTest.java`; `MainTest.java`, `RecordSessionTest.java`, `AppCommandTest.java`, `UiRunsTest.java`, `UiRecordTest.java`, `UiAppTest.java`, `AgentCallTest.java`

**Interfaces:**
- Produces:
  ```java
  final class CodePage {
      static Charset ofThisPc();                                   // sun.jnu.encoding; null for an unknown name
      static int firstNotCarried(String text, Charset cp);         // a code point, or -1; cp null gives -1
      static String agentJarProblem(String command, Path agentJar, Charset cp);   // null, or T-1
      static String callTooLong(Path agentJar, String argument, Path cfgFile, Charset cp);  // null, or T-6
      static Charset testCharset;                                  // for tests: replaces ofThisPc() when not null
  }
  ```
  The name `<cp>` in a text is `System.getProperty("sun.jnu.encoding")`, or `cp.name()` in a test.
- If S-7 of Task 1 failed, `agentJarProblem` uses the rule "each character is ASCII" and the text says `an ASCII path is necessary`. Then change T-1 in the spec first.

- [ ] **Step 1: Write the failing tests.**
  `CodePageTest`:
  - `code1252DoesNotCarryTheTurkishG`: `firstNotCarried("Çağrı Ö", Charset.forName("windows-1252"))` is `0x11F`.
  - `code1254CarriesIt`: `-1` with `windows-1254`.
  - `anUnknownCharsetCarriesEachText`: `firstNotCarried("ğ", null)` is `-1`; `agentJarProblem(…, null)` is null.
  - `theTextOfTheAgentJar`: T-1 character for character, with `run`, the charset `windows-1252` and a path `…/Çağrı/smoker-agent.jar`.
  - `theCallLimit`: a jar path and an argument of 1001 bytes together give T-6; 1000 bytes give null.
  `MainTest`, `RecordSessionTest`, `AppCommandTest` (one test each, with `CodePage.testCharset = Charset.forName("windows-1252")`, put back in `finally`): `--agent <tmp>/ağ/smoker-agent.jar` (the file exists) gives exit code 2 and T-1, and no process starts.
  `UiRunsTest`, `UiRecordTest`, `UiAppTest` (one test each): the start request gives 409 with T-1, and the fake starter got no command.
  `AgentCallTest.aCallThatIsTooLongIsRefusedBeforeTheLoad`: `Failed` with T-6; the fake attacher got no call.
- [ ] **Step 2: Run them.** `mvn -B -pl smoker-cli -am test -Dtest=CodePageTest+MainTest+RecordSessionTest+AppCommandTest+UiRunsTest+UiRecordTest+UiAppTest+AgentCallTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL.
- [ ] **Step 3: Implement.** `firstNotCarried` uses `cp.newEncoder().canEncode(...)` on each code point. `ofThisPc` catches each `RuntimeException` of `Charset.forName` and gives null. `ui` prints the warning of T-1 and continues.
- [ ] **Step 4: Run the focused tests, then** `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: Commit.** `F-36: a clear text for an agent jar path that the code page cannot carry (R-87)`.

---

### Task 7: CLI: the warning for a user command and the text for `?` in an option (R-87)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/CodePage.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/Main.java:865` (`start`: T-2 for `app`, before the line `$`), `:62` (`main`: a catch of `InvalidPathException`), `:234`, `:242`
- Modify: `smoker-cli/src/main/java/smoker/cli/SuiteCommands.java:58`, `:89`, `:100` (T-2 before each line `$`)
- Modify: `smoker-cli/src/main/java/smoker/cli/RecordSession.java:186`; `AppCommand.java:160`, `:169`; `UiCommand.java:93`
- Modify: `README.md` (the new section: the three ways out of spec 7.1, T-2, T-3; the way out with `workDir`)
- Test: `CodePageTest.java`, `MainTest.java`, `SuiteCommandsTest.java` (or the test class that covers `SuiteCommands` today), `AppCommandTest.java`

**Interfaces:**
- Produces:
  ```java
  static List<String> CodePage.commandWarnings(String field, List<String> words, Charset cp);  // one T-2 line for each word with a problem; never the agent word
  static String CodePage.questionMarkHint(String text, boolean windows, String cpName);       // "" or the two sentences of T-3, with a blank first
  ```
- Produces: `static List<String> Main.startLines(String appCmd, Path agentJar, Path configFile, Charset cp)`: the T-2 lines for the words of the user, then the line `   $ <command>`. `Main.start` prints them.
- `startLines` gives the words of the user to `commandWarnings` before the agent option is in the list. So a jar path with a problem gives T-1 (Task 6), not T-2.

- [ ] **Step 1: Write the failing tests.**
  `CodePageTest`:
  - `aWordOutsideTheCodePageGivesOneWarning`: T-2 character for character for the field `app` and the word `C:\Çağrı\app.jar` with `windows-1252`; a second word with `Ö` gives no line.
  - `theHintIsOnlyForAQuestionMarkOnWindows`: `questionMarkHint("C:\\Ça?r?", true, "Cp1252")` is the two sentences of T-3; with `false`, or without `?`, it is empty.
  `MainTest`:
  - `theAppCommandWarningComesBeforeTheCommandLine`: `Main.startLines` with `windows-1252` and the command `java -jar C:\Çağrı\app.jar`: the first line is T-2 for the field `app`, the last line starts with `   $ `, and no line names the agent word.
  - `anOptionThatIsNotAPathGivesTheTextAndExitCode2`: on Windows only (`Assume`): `run --session` with a text that has `?`; exit code 2; the output has T-3 and no `Exception`.
  `SuiteCommandsTest`: a `before` command with a word outside `windows-1252` prints T-2 with the field `before[1]`, and the command runs (the marker file of the test command exists).
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** In `Main.main`, wrap the command dispatch: a `java.nio.file.InvalidPathException` that no command caught prints `<input> is not a path.` and the hint, and gives exit code 2. Add the hint to the seven present texts `… is not a path: <text>` (the files above). The present tests of these texts pass on macOS without a change, because the hint is empty there.
- [ ] **Step 4: Run the focused tests, then** `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: Commit.** `F-36: a warning for a user command and a text for "?" in an option (R-87)`.

---

### Task 8: `SelfTestIT` with folders outside ASCII (R-86)

**Files:**
- Modify: `smoker-it/src/test/java/smoker/it/SelfTestIT.java` (`startCliWith` at line 2569, `cliWith` at line 2936, the home at line 1761, `carriedName` at line 3063; one new test)

**Interfaces:**
- Consumes: all tasks. `smoker-it` has `smoker-core` on its class path (`ArgCode`).

- [ ] **Step 1: Change the two CLI helpers.** They build the arguments, then `ArgCode.encodeArgs`, then `windowsArg` for each word. With plain arguments the command does not change. The test is a pipeline that uses the encoded form (spec 7.1, way out 3).
- [ ] **Step 2: The home of `aRunningApplicationServesJobsAndHoldsTheMachine` is `home Çağrı Ö` again.** Delete `carriedName()` and its two imports.
- [ ] **Step 3: Write `SelfTestIT#aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi`** (spec 9.4): a session folder `it-work/oturum Çağrı Ö Š` from `suite/short.json` (as `sessionKeepsRunsAndTheUiShowsThem` makes `session-demo`), a home `it-work/ev Çağrı Ö`.
  1. `run --session <folder> --home <home>`: NO_GOLDEN. `approve`. A second run: PASS, exit code 0.
  2. The CLI output of the run has `configEncoded=` and no `config=`.
  3. `ui --port 0 --no-open --home <home> --session <folder> --agent <agent jar>`; `POST …/runs` gives 201; the run ends with PASS; its `cli-output.log` has `configEncoded=`.
  4. A run of the present ASCII session of another test is not needed here: Task 4 asserts the plain form.
  The clean-up (in `finally`) ends `ui` and only the processes of this test.
- [ ] **Step 4: Run the two tests alone.** `caffeinate -d mvn -B verify -Dit.test=SelfTestIT#aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi+aRunningApplicationServesJobsAndHoldsTheMachine -Dfailsafe.failIfNoSpecifiedTests=false`. Then with `"-Djvm=<JRE 8>"`. Expected: PASS two times each. A failure here is a defect of Tasks 2 to 7: repair it there, with a unit test that fails first.
- [ ] **Step 5: Full builds.** `caffeinate -d mvn -B verify`, `caffeinate -d mvn -B verify -Plocale-tr`, and one `caffeinate -d mvn -B verify "-Djvm=<JRE 8>"`. Expected: all pass, IT 28. Write the counts of each module.
- [ ] **Step 6: Commit.** `F-36: the integration tests use folders outside ASCII (R-86)`.

---

### Task 9: Documents and the Windows procedure

**Files:**
- Modify: `README.md`, `docs/architecture.md`, `docs/development-plan.md`, `CLAUDE.md`, `docs/wp-15-windows-check.md`
- Create: `docs/f-36-windows-check.md`

- [ ] **Step 1: README.** Finish the section "Paths with characters outside ASCII" (spec 10): the rule, the encoded form with one example, the three ways out for the options of the user, the limits of spec 7, the texts T-1 to T-6, and the evidence (the two CI runs, the spike). Item 8 of "Running application" becomes one sentence with a link to the section. Mark each fact of spec 4 that no run showed as "not tested" or "from the JDK source".
- [ ] **Step 2: Search.** `rg -n "config=|Folder names on Windows|sun.jnu.encoding|code page|carriedName|TestNames" README.md docs CLAUDE.md smoker-*/src` and correct each place that the change makes wrong. Do not change the reports of earlier checks.
- [ ] **Step 3:** `docs/architecture.md`: section 3c and the class map (`ArgCode`, `CodePage`, `UiRuns.childCommand`, `AgentCall.argument`, `Main.appCommand`), and the decision "each text that the tool gives to a child process or to the agent on a command line is ASCII".
- [ ] **Step 4:** `docs/development-plan.md`: the task list of F-36 (DONE for Tasks 0 to 8), the row F-36 ("FIXED in the tool", with the test names; the Windows check is open). `CLAUDE.md`: one line in "Hard constraints" (the decision of Step 3), the `SelfTestIT` paragraph (the new test, the home `home Çağrı Ö`), a state entry with the test counts and the "not tested" list.
- [ ] **Step 5: Write `docs/f-36-windows-check.md`** for the owner: the nine checks of spec 9.5 as numbered steps with the expected result of each, the folders to make, and a clean-up part. Use the commands and the notes of `docs/wp-15-windows-check.md` (PowerShell 5.1 quotes, `ui` in an open window).
- [ ] **Step 6: Commit.** `F-36: documents and the Windows check procedure (R-86, R-87)`.

---

### Task 10: Windows CI and the pull request

- [ ] **Step 1:** Push the branch to `hosted-check/f-36-non-ascii-paths`. Expected: `default` and `locale-tr-jre8` pass. The log shows that `EncodedArgsChildTest`, `AttachTest`, `MachineLockTest` and the two integration tests ran, with no skip that this plan did not name. On the JRE 8 job `aChildWithAnAsciiArgumentEncodingReadsTheFolder` runs.
- [ ] **Step 2:** Repair what fails, at its root, with a test that fails first. If something goes sideways (a hop that the spec does not name), STOP and plan again.
- [ ] **Step 3:** Write the run number and the counts into the state entry of `CLAUDE.md` and the row F-36.
- [ ] **Step 4:** Open the pull request `F-36: paths with characters outside ASCII on Windows (R-86, R-87)`. The description lists the updated documents and the "not tested" list. F-36 is "code complete", not complete.

---

### Task 11: The check on `p2.product` and the completion

- [ ] **Step 1:** The owner does `docs/f-36-windows-check.md` on the Windows PC (or Claude Code through Rex for the scripted steps; the clicks are the owner's). Record the code page of the PC first.
- [ ] **Step 2:** Write `docs/f-36-windows-report.md`: the commit, the code page, the JDK of the tool and the JRE of the application, the result of each check, each finding.
- [ ] **Step 3:** Repair each finding with a unit test that fails first. A finding that is a limit of the JDK or of the product goes into the README section as a limit.
- [ ] **Step 4:** When each check passes: the row F-36 gets "the Windows check passed on <date>", `CLAUDE.md` gets the state, and "Read first" names the report. Commit `F-36: complete (the Windows check passed)`.
