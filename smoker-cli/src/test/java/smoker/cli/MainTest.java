package smoker.cli;

import java.nio.charset.Charset;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.ConfigFile;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Action;
import smoker.core.model.LintEntry;
import smoker.core.model.LintFile;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The CLI commands without a process start: file checks and approve (WP-02, F-17). */
public class MainTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    private PrintStream oldOut;
    private PrintStream oldErr;

    @Before
    public void captureOutput() throws Exception {
        oldOut = System.out;
        oldErr = System.err;
        System.setOut(new PrintStream(out, true, "UTF-8"));
        System.setErr(new PrintStream(err, true, "UTF-8"));
    }

    @After
    public void restoreOutput() {
        System.setOut(oldOut);
        System.setErr(oldErr);
    }

    private String out() {
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private String err() {
        return new String(err.toByteArray(), StandardCharsets.UTF_8);
    }

    private Path file(String name, String json) throws Exception {
        Path f = tmp.getRoot().toPath().resolve(name);
        Files.write(f, json.replace('\'', '"').getBytes(StandardCharsets.UTF_8));
        return f;
    }

    /** WP-09: the lint file of a record session beside the scenario is not a scenario. */
    @Test
    public void scenarioFolderSkipsGoldenAndLintFiles() throws Exception {
        file("greet.json", "{'schemaVersion': 2, 'name': 'greet', 'steps': []}");
        file("greet.golden.json", "{'scenario': 'greet', 'steps': []}");
        file("greet.lint.json", "{'scenarioName': 'greet', 'lint': []}");
        List<Path> found = RunScenariosCommand.scenariosIn(tmp.getRoot().toPath());
        assertEquals(found.toString(), Arrays.asList(tmp.getRoot().toPath().resolve("greet.json")), found);
    }

    /** WP-09: after a record session that saved, record prints the lint summary. */
    @Test
    public void recordPrintsTheLintOfTheSession() throws Exception {
        Path sc = tmp.getRoot().toPath().resolve("walk.json");
        LintFile f = new LintFile();
        LintEntry e = new LintEntry();
        e.field = "saveButton";
        e.autoName = "@OrdersPanel.saveButton";
        e.proposedName = "orders.btn.save";
        e.source = "field";
        f.lint.add(e);
        Json.write(ScenarioFiles.lintPath(sc), f);
        RecordCommand.printRecordLint(sc, System.currentTimeMillis() - 1000);
        assertTrue(out(), out().contains("lint file: " + ScenarioFiles.lintPath(sc)));
        assertTrue(out(), out().contains("1 unnamed interactive component(s), 1 with a proposed name (100 %"));
    }

    /** WP-09: a lint file from an earlier session gives no summary. */
    @Test
    public void recordIgnoresALintFileOfAnEarlierSession() throws Exception {
        Path sc = tmp.getRoot().toPath().resolve("walk.json");
        Json.write(ScenarioFiles.lintPath(sc), new LintFile());
        Files.setLastModifiedTime(ScenarioFiles.lintPath(sc),
                java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() - 60000));
        RecordCommand.printRecordLint(sc, System.currentTimeMillis());
        assertEquals("", out());
        RecordCommand.printRecordLint(tmp.getRoot().toPath().resolve("none.json"), 0);
        assertEquals("", out() + err());
    }

    private static NodeSnapshot node(String path, String text) {
        NodeSnapshot n = new NodeSnapshot();
        n.path = path;
        n.type = "JLabel";
        n.text = text;
        return n;
    }

    private static Snapshot snap(NodeSnapshot... nodes) {
        Snapshot s = new Snapshot();
        for (NodeSnapshot n : nodes) s.nodes.add(n);
        return s;
    }

    private static Map<String, String> options(String... kv) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    // ---- label ---------------------------------------------------------------------------------

    @Test
    public void checkLabel() {
        assertNull(CommandOptions.checkLabel("jre8"));
        assertNull(CommandOptions.checkLabel("a.b_c-1"));
        String error = "run: --label must have 1 to 40 characters of letters, digits, '.', '_' and '-'";
        assertEquals(error, CommandOptions.checkLabel(""));
        assertEquals(error, CommandOptions.checkLabel("a b"));
        assertEquals(error, CommandOptions.checkLabel("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        assertEquals(error, CommandOptions.checkLabel("\u00e4"));
    }

    @Test
    public void agentConfigHasTheLabel() {
        Map<String, String> c = CommandOptions.agentConfig(options("label", "jre8"), Arrays.asList(tmp.getRoot().toPath()), null);
        assertEquals("jre8", c.get("label"));
        assertFalse(CommandOptions.agentConfig(options(), Arrays.asList(tmp.getRoot().toPath()), null).containsKey("label"));
    }

    @Test
    public void labelIsPermittedWithSuite() throws Exception {
        Map<String, String> o = options("suite", tmp.getRoot().toPath().resolve("none.json").toString(),
                "agent", "agent.jar", "label", "jre8");
        assertEquals(2, Main.run(o));
        assertFalse(err(), err().contains("--label"));
        assertTrue(err(), err().contains("none.json"));
    }

    @Test
    public void wrongLabelGivesExitCode2() throws Exception {
        assertEquals(2, Main.run(options("agent", "a.jar", "app", "x", "scenarios", "s", "label", "a b")));
        assertTrue(err(), err().contains("--label must have 1 to 40"));
    }

    /** parse() gives "true" for --label without a value (final review m-3). */
    @Test
    public void labelWithoutValueGivesExitCode2() throws Exception {
        assertEquals(2, Main.run(Main.parse(new String[] {"--agent", "a.jar", "--app", "x", "--scenarios", "s", "--label"})));
        assertTrue(err(), err().contains("run: --label must have 1 to 40"));
        assertEquals(2, Main.run(Main.parse(new String[] {"--suite", "none.json", "--agent", "a.jar", "--label", "--strict"})));
        assertTrue(err(), err().contains("run: --label must have 1 to 40"));
    }

    // ---- stable conditions (WP-07, R-34) ---------------------------------------------------------

    /** parse() gives "true" for --locale without a value (final review I-1). */
    @Test
    public void localeWithoutValueGives2() throws Exception {
        assertEquals(2, Main.run(Main.parse(new String[] {"--agent", "a.jar", "--app", "x", "--scenarios", "s", "--locale"})));
        assertTrue(err(), err().contains("run: locale: 'true' is not a language tag (example: en-US)"));
    }

    @Test
    public void agentConfigPassesTheConditions() {
        Map<String, String> c = CommandOptions.agentConfig(options("locale", "en-US", "timeZone", "UTC", "lookAndFeel", "system",
                "windowSize", "1280x800"), Arrays.asList(tmp.getRoot().toPath()), null);
        assertEquals("en-US", c.get("locale"));
        assertEquals("UTC", c.get("timeZone"));
        assertEquals("system", c.get("lookAndFeel"));
        assertEquals("1280x800", c.get("windowSize"));
        Map<String, String> none = CommandOptions.agentConfig(options(), Arrays.asList(tmp.getRoot().toPath()), null);
        for (String k : new String[] {"locale", "timeZone", "lookAndFeel", "windowSize"}) assertFalse(k, none.containsKey(k));
    }

    @Test
    public void wrongLocaleGives2() throws Exception {
        String agent = tmp.getRoot().toPath().resolve("none.jar").toString();
        assertEquals(2, Main.run(options("agent", agent, "app", "x", "scenarios", "s", "locale", "_US")));
        assertTrue(err(), err().contains("run: locale: '_US' is not a language tag (example: en-US)"));
        assertEquals(2, RecordCommand.run(options("agent", agent, "app", "x", "scenario",
                tmp.getRoot().toPath().resolve("r.json").toString(), "locale", "_US")));
        assertTrue(err(), err().contains("record: locale: '_US' is not a language tag (example: en-US)"));
    }

    @Test
    public void stopOnFailOption() throws Exception {
        List<Path> scenarios = Arrays.asList(tmp.getRoot().toPath());
        assertEquals("true", CommandOptions.agentConfig(options("stopOnFail", "true"), scenarios, null).get("stopOnFail"));
        assertFalse(CommandOptions.agentConfig(options(), scenarios, null).containsKey("stopOnFail"));
        // An option without a value has the value true.
        assertEquals("true", CommandOptions.agentConfig(Main.parse(new String[] {"--stopOnFail"}), scenarios, null).get("stopOnFail"));
        String agent = tmp.getRoot().toPath().resolve("none.jar").toString();
        assertEquals(2, Main.run(options("agent", agent, "app", "x", "scenarios", "s", "stopOnFail", "yes")));
        assertTrue(err(), err().contains("run: stopOnFail: 'yes' is not true or false"));
        assertEquals(2, Main.run(options("agent", agent, "suite", "s.json", "stopOnFail", "true")));
        assertTrue(err(), err().contains("stopOnFail"));
    }

    @Test
    public void wrongWindowSizeGives2() throws Exception {
        String agent = tmp.getRoot().toPath().resolve("none.jar").toString();
        assertEquals(2, Main.run(options("agent", agent, "app", "x", "scenarios", "s", "windowSize", "big")));
        assertTrue(err(), err().contains("run: windowSize: 'big' is not <width>x<height> (example: 1280x800)"));
        assertEquals(2, RecordCommand.run(options("agent", agent, "app", "x", "scenario",
                tmp.getRoot().toPath().resolve("r.json").toString(), "windowSize", "0x5")));
        assertTrue(err(), err().contains("record: windowSize: '0x5' is not <width>x<height> (example: 1280x800)"));
    }

    @Test
    public void printResultPrintsTheWarnings() {
        RunResult r = new RunResult();
        r.status = RunResult.Status.PASS;
        r.warnings.add("locale is tr-TR, not the configured en-US");
        RunScenariosCommand.printResult(r);
        assertTrue(out(), out().contains("   warning: locale is tr-TR, not the configured en-US"));
    }

    // ---- validated -----------------------------------------------------------------------------

    @Test
    public void validatedReadsScenarioAndGolden() throws Exception {
        Path sc = file("greet.json", "{'schemaVersion': 2, 'name': 'greet', 'steps': []}");
        assertEquals("greet", RunScenariosCommand.validated(sc).name);
        file("greet.golden.json", "{'scenario': 'greet', 'steps': []}");
        try {
            RunScenariosCommand.validated(sc);
            fail("old golden format accepted");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("old scenario format"));
        }
    }

    // ---- record --------------------------------------------------------------------------------

    /** The command does not exist: without the check, record fails at the process start with an IOException. */
    @Test
    public void recordRefusesAnOldScenarioBeforeTheApplicationStarts() throws Exception {
        Path sc = file("old.json", "{'name': 'old', 'steps': []}");
        int code = RecordCommand.run(options("agent", "agent.jar", "app", "no-such-command-smoker", "scenario", sc.toString()));
        assertEquals(2, code);
        assertTrue(err(), err().contains(sc + ": old scenario format"));
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("old.record.log")));
    }

    /** WP-09 follow-up: a scenario in a folder that does not exist. Before, the record log could not be created. */
    @Test
    public void recordCreatesTheScenarioFolder() throws Exception {
        Path sc = tmp.getRoot().toPath().resolve("names/new/walk.json");
        assertEquals(0, RecordCommand.run(options("agent", "agent.jar", "app", FakeCommand.line("exit", "0"),
                "scenario", sc.toString())));
        assertTrue(Files.isDirectory(sc.getParent()));
        assertTrue(Files.exists(sc.getParent().resolve("walk.record.log")));
        assertTrue(out(), out().contains("application exited with"));
    }

    /** A file where the scenario folder must be: a message and exit code 2, no stack trace. */
    @Test
    public void recordWithAFileAsScenarioFolderExitsTwo() throws Exception {
        Path blocker = file("blocker", "x");
        assertEquals(2, RecordCommand.run(options("agent", "agent.jar", "app", "no-such-command-smoker",
                "scenario", blocker.resolve("walk.json").toString())));
        assertTrue(err(), err().contains("record: cannot create " + blocker));
    }

    @Test
    public void recordRefusesAnOldGoldenBeforeTheApplicationStarts() throws Exception {
        Path sc = file("g.json", "{'schemaVersion': 2, 'name': 'g', 'steps': []}");
        file("g.golden.json", "{'scenario': 'g', 'steps': []}");
        assertEquals(2, RecordCommand.run(options("agent", "agent.jar", "app", "no-such-command-smoker", "scenario", sc.toString())));
        assertTrue(err(), err().contains("old scenario format"));
    }

    // ---- approve -------------------------------------------------------------------------------

    private Path scenario(String compare) throws Exception {
        Scenario sc = new Scenario();
        sc.name = "greet";
        sc.compare = compare;
        sc.steps.add(new Step("s001", "one", null));
        sc.steps.add(new Step("s002", "two", null));
        Path f = tmp.getRoot().toPath().resolve("greet.json");
        Json.write(f, sc);
        return f;
    }

    private Path run(String compare, Snapshot s001, Snapshot s002) throws Exception {
        RunResult r = new RunResult();
        r.compare = compare;
        for (Object[] st : new Object[][] {{"s001", s001}, {"s002", s002}}) {
            RunResult.StepResult sr = new RunResult.StepResult();
            sr.stepId = (String) st[0];
            sr.actual = (Snapshot) st[1];
            r.steps.add(sr);
        }
        Path dir = tmp.getRoot().toPath().resolve("run");
        Json.write(dir.resolve("run-result.json"), r);
        return dir;
    }

    @Test
    public void approvePrintsTheChangedStepsAndTheirChangedComponents() throws Exception {
        Path sc = scenario("all");
        LinkedHashMap<String, Snapshot> old = new LinkedHashMap<String, Snapshot>();
        old.put("s001", snap(node("[W]/#a", "a")));
        old.put("s002", snap(node("[W]/#a", "b")));
        ScenarioFiles.writeGolden(sc, "greet", old);
        Path run = run("all", snap(node("[W]/#a", "a")), snap(node("[W]/#a", "c"), node("[W]/#b", "new")));

        assertEquals(0, ApproveCommand.run(options("run", run.toString(), "scenario", sc.toString())));
        String o = out();
        String nl = System.lineSeparator();
        assertTrue(o, o.contains("approved 2 step(s) into " + ScenarioFiles.goldenPath(sc) + nl));
        assertTrue(o, o.contains("changed 1 step(s)" + nl));
        assertTrue(o, o.contains("  s002: 2 component(s) changed" + nl));
        assertFalse(o, o.contains("  s001: "));
        assertEquals("", err());
    }

    @Test
    public void approveWarnsOnASharedJvmResult() throws Exception {
        Path sc = scenario("all");
        Path run = run("all", snap(node("[W]/#a", "a")), snap(node("[W]/#a", "b")));
        RunResult r = Json.read(run.resolve("run-result.json"), RunResult.class);
        r.sharedJvm = true;
        Json.write(run.resolve("run-result.json"), r);
        assertEquals(0, ApproveCommand.run(options("run", run.toString(), "scenario", sc.toString())));
        assertTrue(err(), err().contains("approve: warning: the run used a shared JVM; the golden holds the state after other scenarios"));
    }

    @Test
    public void approveWarnsForAStepThatIsNotInTheRun() throws Exception {
        Path sc = scenario("all");
        Path run = run("all", snap(node("[W]/#a", "a")), snap(node("[W]/#a", "b")));
        assertEquals(0, ApproveCommand.run(options("run", run.toString(), "scenario", sc.toString(), "steps", "s002,s009")));
        assertTrue(err(), err().contains("approve: step s009 is not in the run"));
        assertFalse(err(), err().contains("s002"));
        assertTrue(out(), out().contains("approved 1 step(s) into "));
    }

    @Test
    public void approveRefusesARunWithAnotherCompareMode() throws Exception {
        Path sc = scenario("named");
        Path run = run("all", snap(node("[W]/#a", "a")), snap(node("[W]/#a", "b")));
        assertEquals(2, ApproveCommand.run(options("run", run.toString(), "scenario", sc.toString())));
        assertTrue(err(), err().contains("approve: run used compare=all, scenario has compare=named; golden would not match"));
        assertFalse(Files.exists(ScenarioFiles.goldenPath(sc)));
    }

    @Test
    public void changedComponentsCountsAddedRemovedAndChangedPaths() {
        Snapshot before = snap(node("[W]/#same", "x"), node("[W]/#changed", "a"), node("[W]/#removed", "r"));
        Snapshot after = snap(node("[W]/#same", "x"), node("[W]/#changed", "b"), node("[W]/#added", "n"));
        assertEquals(3, ApproveCommand.changedComponents(before, after));
        assertEquals(0, ApproveCommand.changedComponents(before, before));
        assertEquals(2, ApproveCommand.changedComponents(null, snap(node("[W]/#a", "a"), node("[W]/#b", "b"))));
    }

    @Test
    public void budgetAddsWaitForTimeouts() {
        smoker.core.model.Locator l = new smoker.core.model.Locator();
        l.name = "x";
        Scenario sc = new Scenario();
        sc.steps.add(new Step("s001", "a", smoker.core.model.Action.click(l)));
        long base = RunScenariosCommand.budgetMs(sc);
        sc.steps.add(new Step("s002", "b", smoker.core.model.Action.waitFor(l, "text", "a", 20000L)));
        long old = sc.startupTimeoutMs + (sc.steps.size() + 1) * (sc.stepTimeoutMs + 2000) + 10_000;
        assertEquals(old + 20000, RunScenariosCommand.budgetMs(sc));
        assertTrue(base > 0);
    }

    /** A WAIT runs in the player and can be longer than the time limit of a step (F-41). */
    @Test
    public void budgetCountsTheTimeOfAWait() {
        Scenario sc = new Scenario();
        Action a = new Action();
        a.type = Action.Type.WAIT;
        a.value = "0";
        sc.steps.add(new Step("s001", "wait", a));
        long base = RunScenariosCommand.budgetMs(sc);
        a.value = "60000";
        assertEquals(base + 60_000, RunScenariosCommand.budgetMs(sc));
        a.value = "soon";
        assertEquals(base, RunScenariosCommand.budgetMs(sc));
    }

    // ---- WP-04: unfinished results, log options, approve without a result ---------------------

    private Path runDirWith(String json) throws Exception {
        Path dir = tmp.newFolder().toPath();
        if (json != null) Files.write(dir.resolve("run-result.json"), json.replace('\'', '"').getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    @Test
    public void approveWithoutRunResultGivesExitCode2() throws Exception {
        Path dir = tmp.newFolder().toPath();
        Path sc = file("a.json", "{'schemaVersion':2,'steps':[]}");
        assertEquals(2, ApproveCommand.run(options("run", dir.toString(), "scenario", sc.toString())));
        assertTrue(err(), err().contains("approve: no run-result.json in " + dir));
        assertFalse(err(), err().contains("Exception"));
        assertFalse(err(), err().contains("\tat "));
    }

    @Test
    public void unfinishedResultNamesTheStep() throws Exception {
        Path dir = runDirWith("{'scenarioName':'x','status':'PASS','currentStep':'s003','finishedAt':0}");
        Path sc = tmp.getRoot().toPath().resolve("x.json");
        RunResult r = RunScenariosCommand.resultOf(dir, "x", sc, 7, 5000, "app-output.log");
        assertEquals(RunResult.Status.ERROR, r.status);
        assertEquals("the application stopped during step s003; exit code 7", r.error);
        RunResult k = RunScenariosCommand.resultOf(dir, "x", sc, -999, 5000, "app-output.log");
        assertEquals(RunResult.Status.HANG, k.status);
        assertTrue(k.error, k.error.contains("s003"));
    }

    @Test
    public void hookResultGetsTheExitCode() throws Exception {
        Path dir = runDirWith("{'scenarioName':'x','status':'ERROR','finishedAt':5,"
                + "'error':'the application exited during step s001'}");
        RunResult r = RunScenariosCommand.resultOf(dir, "x", tmp.getRoot().toPath().resolve("x.json"), 7, 5000, "app-output.log");
        assertEquals(RunResult.Status.ERROR, r.status);
        assertEquals("the application exited during step s001; exit code 7", r.error);
    }

    @Test
    public void finishedResultIsKept() throws Exception {
        Path dir = runDirWith("{'scenarioName':'x','status':'PASS','finishedAt':5}");
        RunResult r = RunScenariosCommand.resultOf(dir, "x", tmp.getRoot().toPath().resolve("x.json"), 0, 5000, "app-output.log");
        assertEquals(RunResult.Status.PASS, r.status);
        assertEquals(null, r.error);
    }

    @Test
    public void missingResultKeepsTheOldMessage() throws Exception {
        Path dir = runDirWith(null);
        RunResult r = RunScenariosCommand.resultOf(dir, "x", tmp.getRoot().toPath().resolve("x.json"), 7, 5000, "app-output.log");
        assertEquals(RunResult.Status.ERROR, r.status);
        assertEquals("no run-result.json produced; app exit code 7 \u2014 see app-output.log", r.error);
        RunResult k = RunScenariosCommand.resultOf(dir, "x", tmp.getRoot().toPath().resolve("x.json"), -999, 5000, "app-output.log");
        assertEquals(RunResult.Status.HANG, k.status);
        assertEquals("application did not exit within 5000 ms (killed)", k.error);
    }

    @Test
    public void agentConfigCarriesTheOptions() throws Exception {
        Path sc = tmp.getRoot().toPath().resolve("x.json");
        Path out = tmp.getRoot().toPath().resolve("out");
        Map<String, String> c = CommandOptions.agentConfig(options("logPattern", "%d;%msg%n", "failLevel", "WARN", "logCharset", "UTF-8"),
                Arrays.asList(sc), out);
        assertEquals(out.toString(), c.get("out"));
        assertEquals(sc.toAbsolutePath().toString(), c.get("scenario.1"));
        assertEquals("%d;%msg%n", c.get("logPattern"));
        assertEquals("WARN", c.get("failLevel"));
        assertEquals("UTF-8", c.get("logCharset"));
        assertFalse(CommandOptions.agentConfig(options(), Arrays.asList(sc), out).containsKey("logPattern"));
    }

    @Test
    public void agentConfigNumbersTheLogFiles() throws Exception {
        Path sc = tmp.getRoot().toPath().resolve("x.json");
        Map<String, String> c = CommandOptions.agentConfig(options("log", "a.log,b.log"), Arrays.asList(sc), tmp.getRoot().toPath());
        assertEquals("a.log", c.get("log.1"));
        assertEquals("b.log", c.get("log.2"));
        assertFalse(c.containsKey("log"));
    }

    @Test
    public void runAcceptsALogPatternWithASemicolon() throws Exception {
        Path sc = file("x.json", "{'schemaVersion':2,'steps':[]}");
        Path out = tmp.getRoot().toPath().resolve("o");
        try {
            Main.run(options("agent", "none.jar", "app", "no-such-app", "scenarios", sc.toString(),
                    "out", out.toString(), "logPattern", "%d;%msg"));
            fail("the application cannot start");
        } catch (java.io.IOException e) {
            // expected: the command does not exist; the configuration file was written before the start
        }
        assertFalse(err(), err().contains("must not contain ';'"));
        assertEquals("%d;%msg", ConfigFile.read(out.resolve("agent-1.cfg")).get("logPattern"));
    }

    // ---- WP-07: lint baseline (F-18, R-41) -------------------------------------------------------

    private Path lintRun(String name, String... fields) throws Exception {
        Path d = tmp.getRoot().toPath().resolve(name);
        Files.createDirectories(d);
        RunResult r = new RunResult();
        for (String f : fields) {
            LintEntry e = new LintEntry();
            e.window = "Orders";
            e.runtimeClass = "p.OrdersPanel";
            e.field = f;
            e.type = "JButton";
            e.text = f;
            e.proposedName = "orders." + f;
            e.source = "field";
            r.lint.add(e);
        }
        Json.write(d.resolve("run-result.json"), r);
        return d;
    }

    private int lint(String... args) throws Exception {
        return LintCommand.run(Main.parse(args));
    }

    private Path writeBaseline(Path run) throws Exception {
        Path b = tmp.getRoot().toPath().resolve("b.json");
        assertEquals(0, lint("--run", run.toString(), "--write-baseline", b.toString()));
        return b;
    }

    @Test
    public void writeBaselineThenCompareGives0() throws Exception {
        Path run = lintRun("r", "aButton", "bButton");
        Path b = writeBaseline(run);
        assertTrue(new String(Files.readAllBytes(b), StandardCharsets.UTF_8).contains("\"version\": 1"));
        out.reset();
        assertEquals(0, lint("--run", run.toString(), "--baseline", b.toString()));
        assertTrue(out(), out().contains("lint: 2 result(s), 2 in the baseline, 0 new, 0 baseline entries not found"));
    }

    @Test
    public void newResultGives1() throws Exception {
        Path b = writeBaseline(lintRun("r", "aButton", "bButton"));
        Path run3 = lintRun("r3", "aButton", "bButton", "cButton");
        out.reset();
        assertEquals(1, lint("--run", run3.toString(), "--baseline", b.toString()));
        assertTrue(out(), out().contains("lint: 3 result(s), 2 in the baseline, 1 new, 0 baseline entries not found"));
        assertTrue(out(), out().contains("orders.cButton"));
        assertFalse(out(), out().contains("orders.aButton"));
    }

    @Test
    public void entryNotFoundDoesNotFail() throws Exception {
        Path b = writeBaseline(lintRun("r", "aButton", "bButton"));
        Path run1 = lintRun("r1", "aButton");
        out.reset();
        assertEquals(0, lint("--run", run1.toString(), "--baseline", b.toString()));
        assertTrue(out(), out().contains("1 baseline entries not found"));
    }

    @Test
    public void changedProposedNameIsNotNew() throws Exception {
        Path b = writeBaseline(lintRun("r", "aButton"));
        Path run = lintRun("r2", "aButton");
        RunResult r = Json.read(run.resolve("run-result.json"), RunResult.class);
        r.lint.get(0).proposedName = "changed.name";
        r.lint.get(0).window = "Other title";
        Json.write(run.resolve("run-result.json"), r);
        out.reset();
        assertEquals(0, lint("--run", run.toString(), "--baseline", b.toString()));
        assertTrue(out(), out().contains("0 new"));
    }

    @Test
    public void missingBaselineGives2() throws Exception {
        Path run = lintRun("r", "aButton");
        Path b = tmp.getRoot().toPath().resolve("none.json");
        assertEquals(2, lint("--run", run.toString(), "--baseline", b.toString()));
        assertTrue(err(), err().contains("lint: cannot read the baseline " + b));
    }

    /** Exit code 1 means "new result": a value that is not a path gives 2 (final review I-2). */
    @Test
    public void baselineThatIsNotAPathGives2() throws Exception {
        Path run = lintRun("r", "aButton");
        assertEquals(2, lint("--run", run.toString(), "--baseline", "b\u0000.json"));
        assertTrue(err(), err().contains("lint: cannot read the baseline b\u0000.json: "));
    }

    @Test
    public void damagedBaselineGives2() throws Exception {
        Path run = lintRun("r", "aButton");
        Path b = file("damaged.json", "{'version': 1, 'entries': [");
        assertEquals(2, lint("--run", run.toString(), "--baseline", b.toString()));
        assertTrue(err(), err().contains("lint: cannot read the baseline " + b));
    }

    @Test
    public void bothOptionsGive2() throws Exception {
        Path run = lintRun("r", "aButton");
        assertEquals(2, lint("--run", run.toString(), "--baseline", "x.json", "--write-baseline", "y.json"));
        assertTrue(err(), err().contains("lint: use --baseline or --write-baseline, not both"));
    }

    @Test
    public void withoutTheOptionsAsToday() throws Exception {
        Path run = lintRun("r", "aButton", "bButton");
        assertEquals(0, lint("--run", run.toString()));
        Path b = writeBaseline(lintRun("r0", "aButton"));
        Path patch = tmp.getRoot().toPath().resolve("p.patch");
        assertEquals(1, lint("--run", run.toString(), "--baseline", b.toString(), "--emit-patch", patch.toString()));
        String p = new String(Files.readAllBytes(patch), StandardCharsets.UTF_8);
        assertTrue(p, p.contains("aButton.setName") && p.contains("bButton.setName"));
    }

    @Test
    public void baselineWithoutEntriesGives2() throws Exception {
        Path run = lintRun("r", "aButton");
        Path b = file("noentries.json", "{'version': 1}");
        assertEquals(2, lint("--run", run.toString(), "--baseline", b.toString()));
        assertTrue(err(), err().contains("lint: cannot read the baseline " + b));
    }

    @Test
    public void baselineEntryWithoutKeyGives2() throws Exception {
        Path run = lintRun("r", "aButton");
        Path b = file("nokey.json", "{'version': 1, 'entries': [{'window': 'w'}]}");
        assertEquals(2, lint("--run", run.toString(), "--baseline", b.toString()));
        assertTrue(err(), err().contains("lint: cannot read the baseline " + b));
        Path n = file("nullentry.json", "{'version': 1, 'entries': [null]}");
        assertEquals(2, lint("--run", run.toString(), "--baseline", n.toString()));
    }

    @Test
    public void baselineOptionWithoutAFileGives2() throws Exception {
        Path run = lintRun("r", "aButton");
        assertEquals(2, lint("--run", run.toString(), "--baseline"));
        assertTrue(err(), err().contains("--baseline needs a file"));
        assertEquals(2, lint("--run", run.toString(), "--write-baseline"));
        assertTrue(err(), err().contains("--write-baseline needs a file"));
        assertFalse(Files.exists(Paths.get("true")));
    }

    @Test
    public void sessionWithSuiteIsRefused() throws Exception {
        for (String k : new String[] {"suite", "out", "scenarios"}) {
            err.reset();
            assertEquals(k, 2, Main.run(options("session", "x", "agent", "a.jar", k, "y")));
            assertTrue(err(), err().contains("run: --session cannot be used with --" + k));
        }
    }

    @Test
    public void sessionWithoutFileGivesExitCode2() throws Exception {
        assertEquals(2, Main.run(options("session", tmp.getRoot().toPath().toString(), "agent", "a.jar")));
        assertTrue(err(), err().contains("session: no session.json in "));
    }

    @Test
    public void sessionWithUnknownOptionGivesExitCode2() throws Exception {
        assertEquals(2, Main.run(options("session", "x", "agent", "a.jar", "log", "a.log")));
        assertTrue(err(), err().contains("run: --log is not permitted with --session"));
    }

    @Test
    public void sessionRunWithABrokenSuiteDeletesNoOldRun() throws Exception {
        Path s = tmp.getRoot().toPath().resolve("broken-session");
        Files.createDirectories(s.resolve("runs").resolve("20260101-000000"));
        Files.createDirectories(s.resolve("runs").resolve("20260102-000000"));
        SessionFile.write(s, "app", null, 1, null);
        Files.write(s.resolve("suite.json"), "{".getBytes(StandardCharsets.UTF_8));
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar")));
        assertTrue(err(), err().contains("suite:"));
        assertTrue(Files.isDirectory(s.resolve("runs").resolve("20260101-000000")));
        assertTrue(Files.isDirectory(s.resolve("runs").resolve("20260102-000000")));
    }

    // ---- WP-11: run id and run lock (R-54) -------------------------------------------------------

    private Path brokenSession(String name) throws Exception {
        Path s = tmp.getRoot().toPath().resolve(name);
        Files.createDirectories(s.resolve("runs"));
        SessionFile.write(s, "app", null, 1, null);
        Files.write(s.resolve("suite.json"), "{".getBytes(StandardCharsets.UTF_8));
        return s;
    }

    @Test
    public void runIdMustHaveTheFormOfARunId() throws Exception {
        Path s = validSession("s-id", "a");
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "../x")));
        assertTrue(err(), err().contains("run: --run-id is not a run id: ../x"));
    }

    @Test
    public void runIdOfAFolderWithAResultIsRefused() throws Exception {
        Path s = validSession("s-result", "a");
        Path run = s.resolve("runs").resolve("20260101-000001");
        Files.createDirectories(run);
        Files.write(run.resolve("job-result.json"), "{}".getBytes(StandardCharsets.UTF_8));
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "20260101-000001")));
        assertTrue(err(), err().contains("run: the run 20260101-000001 exists"));
    }

    @Test
    public void runIdIsNotPermittedWithoutSession() throws Exception {
        assertEquals(2, Main.run(options("suite", "x.json", "agent", "a.jar", "run-id", "20260101-000001")));
        assertTrue(err(), err().contains("run: --run-id needs --session"));
    }

    @Test
    public void aRunInUseIsRefused() throws Exception {
        Path s = validSession("s-use", "a");
        Path run = s.resolve("runs").resolve("20260101-000001");
        Files.createDirectories(run);
        java.io.Closeable lock = SessionRuns.lock(run, 0);
        try {
            assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "20260101-000001")));
            assertTrue(err(), err().contains("run: the run 20260101-000001 is in use"));
        } finally {
            lock.close();
        }
    }

    @Test
    public void aBrokenSuiteWithoutRunIdLeavesNoFolder() throws Exception {
        Path s = brokenSession("s-none");
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar")));
        assertTrue(err(), err().contains("suite:"));
        try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
            assertEquals(0, l.count());
        }
    }

    @Test
    public void aBrokenSuiteWithAPresentRunFolderDeletesNoOldRun() throws Exception {
        Path s = brokenSession("s-present");
        Files.createDirectories(s.resolve("runs").resolve("20260101-000000"));
        Files.createDirectories(s.resolve("runs").resolve("20260102-000000"));
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "20260102-000000")));
        assertTrue(Files.isDirectory(s.resolve("runs").resolve("20260101-000000")));
        assertTrue(Files.isDirectory(s.resolve("runs").resolve("20260102-000000")));
        assertFalse("the lock is released", SessionRuns.isRunning(s.resolve("runs").resolve("20260102-000000")));
    }

    // ---- WP-11: fix round 1 (R-54) ---------------------------------------------------------------

    /** A session with a valid suite of the scenarios, each a file {@code scenarios/<name>.json}. */
    private Path validSession(String name, String... scenarioNames) throws Exception {
        Path s = tmp.getRoot().toPath().resolve(name);
        Files.createDirectories(s.resolve("scenarios"));
        Files.createDirectories(s.resolve("runs"));
        SessionFile.write(s, "app", null, 1, null);
        StringBuilder list = new StringBuilder();
        for (String n : scenarioNames) {
            Files.write(s.resolve("scenarios").resolve(n + ".json"),
                    ("{'schemaVersion': 2, 'name': '" + n + "', 'steps': []}").replace('\'', '"').getBytes(StandardCharsets.UTF_8));
            list.append(list.length() == 0 ? "" : ",").append("\"scenarios/").append(n).append(".json\"");
        }
        Files.write(s.resolve("suite.json"), ("{\"app\": \"java {agent} -version\", \"scenarios\": [" + list + "]}").getBytes(StandardCharsets.UTF_8));
        return s;
    }

    @Test
    public void aResultThatAppearsDuringTheWaitIsNotOverwritten() throws Exception {
        final Path s = validSession("s-late", "a");
        final Path run = s.resolve("runs").resolve("20260101-000001");
        Files.createDirectories(run);
        final java.io.Closeable lock = SessionRuns.lock(run, 0);
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(300);
                    Files.write(run.resolve("job-result.json"), "{\"first\":true}".getBytes(StandardCharsets.UTF_8));
                    lock.close();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        t.start();
        try {
            assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "20260101-000001")));
        } finally {
            t.join();
        }
        assertTrue(err(), err().contains("run: the run 20260101-000001 exists"));
        assertEquals("{\"first\":true}", new String(Files.readAllBytes(run.resolve("job-result.json")), StandardCharsets.UTF_8));
        try (java.util.stream.Stream<Path> l = Files.list(run)) {
            assertEquals(2, l.count());
        }
    }

    @Test
    public void onlyWithANameNotInTheSuiteGivesExitCode2() throws Exception {
        Path s = validSession("s-only", "a", "b");
        Path home = tmp.getRoot().toPath().resolve("home-only");
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "home", home.toString(), "only", "a,x")));
        assertTrue(err(), err().contains("run: no scenario x in the suite"));
        try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
            assertEquals(0, l.count());
        }
        assertFalse(Files.exists(home.resolve("machine.lock")));
    }

    /** F-52: an unknown option gave no error: a typing error changed nothing and the run went on. */
    @Test
    public void anUnknownOptionGivesExitCode2() throws Exception {
        String[] commands = {"run", "record", "approve", "lint"};
        Map<String, Map<String, String>> valid = new LinkedHashMap<String, Map<String, String>>();
        valid.put("run", options("agent", "a.jar", "app", "x", "scenarios", "s"));
        valid.put("record", options("agent", "a.jar", "app", "x", "scenario", "s"));
        valid.put("approve", options("run", "r", "scenario", "s"));
        valid.put("lint", options("run", "r"));
        for (String c : commands) {
            err.reset();
            Map<String, String> o = valid.get(c);
            o.put("bogus", "1");
            int code = "run".equals(c) ? Main.run(o) : "record".equals(c) ? RecordCommand.run(o) : "approve".equals(c) ? ApproveCommand.run(o) : LintCommand.run(o);
            assertEquals(c, 2, code);
            assertTrue(err(), err().contains(c + ": unknown option --bogus"));
        }
    }

    @Test
    public void aTimeoutThatIsNotANumberGivesExitCode2() throws Exception {
        err.reset();
        assertEquals(2, Main.run(options("agent", "a.jar", "app", "x", "scenarios", "s", "timeout", "abc")));
        assertTrue(err(), err().contains("run: --timeout must be a whole number of seconds"));
    }

    @Test
    public void aWordWithoutAnOptionIsRefused() {
        try {
            Main.parse(new String[] {"--out", "dir", "extra"});
            fail("IllegalArgumentException expected");
        } catch (IllegalArgumentException e) {
            assertEquals("unexpected word: extra (each value needs an option --<name> before it)", e.getMessage());
        }
        assertEquals("true", Main.parse(new String[] {"--strict", "--out", "dir"}).get("strict"));
    }

    /** F-51: the time limit of {@code run --scenarios} stops the children of the application too (Java 9 or later). */
    @Test(timeout = 60_000)
    public void theTimeLimitStopsTheChildrenOfTheApplication() throws Exception {
        org.junit.Assume.assumeTrue("needs ProcessHandle", javaNineOrLater());
        Path beat = tmp.getRoot().toPath().resolve("beat");
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        StringBuilder app = new StringBuilder();
        for (String w : Arrays.asList(java, "-cp", System.getProperty("java.class.path"), TreeChild.class.getName(), "parent", beat.toString())) {
            app.append('"').append(w).append("\" ");
        }
        app.append("{agent}");   // the agent option is an argument of TreeChild: no agent runs
        long end = System.currentTimeMillis() + 20_000;
        int exit = AppLaunch.launch(app.toString(), tmp.getRoot().toPath().resolve("agent.jar"), tmp.getRoot().toPath().resolve("agent.cfg"),
                null, tmp.getRoot().toPath().resolve("app-output.log"), 10_000);   // two JVM starts: a slow runner needs time
        assertEquals(-999, exit);
        assertTrue("the leaf started", Files.exists(beat));
        Thread.sleep(500);
        long size = Files.size(beat);
        Thread.sleep(1000);
        assertEquals("the leaf stopped with its parent", size, Files.size(beat));
        assertTrue(System.currentTimeMillis() < end + 10_000);
    }

    private static boolean javaNineOrLater() {
        try {
            Class.forName("java.lang.ProcessHandle");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /** F-49: each name of the files that the CLI writes at the top of a run folder. */
    @Test
    public void eachFileNameOfARunFolderIsReserved() {
        for (String n : new String[] {"run.lock", "stop-request", "job-progress.json", "cli-output.log", "job-result.json",
                "cli-alive", "agent-end-1", "agent-12.cfg", "ack-3.json", "app-output-2.log", "junit.xml", "report.html",
                "suite-result.json", "STOP-REQUEST", "before-1.log", "after-2.log", "reset-3-1.log", "job-result.json.tmp",
                "greet.shared"}) {
            assertTrue(n, SessionRuns.isReserved(n));
        }
        // agent.cfg, ack.json and app-output.log are not at the top of a run folder (the home folder, record/, a scenario folder)
        for (String n : new String[] {"stop", "agent-end", "agent-end-x", "cli-alive2", "greet", "report", "agent.cfg", "ack.json",
                "app-output.log", "before-x.log", "reset-1.log"}) {
            assertFalse(n, SessionRuns.isReserved(n));
        }
    }

    @Test
    public void aReservedScenarioNameIsRefusedBeforeAFolderIsMade() throws Exception {
        for (String name : new String[] {"run.lock", "Stop-Request", "job-progress", "cli-output"}) {
            // "job-progress.json" and "cli-output.log" as scenario names come from a file name with two extensions
            String file = "job-progress".equals(name) ? "job-progress.json" : "cli-output".equals(name) ? "cli-output.log" : name;
            Path s = validSession("s-res-" + name.toLowerCase(java.util.Locale.ROOT), "x");
            Files.move(s.resolve("scenarios").resolve("x.json"), s.resolve("scenarios").resolve(file + ".json"));
            Files.write(s.resolve("suite.json"), ("{\"app\": \"java {agent} -version\", \"scenarios\": [\"scenarios/" + file + ".json\"]}")
                    .getBytes(StandardCharsets.UTF_8));
            err.reset();
            assertEquals(file, 2, Main.run(options("session", s.toString(), "agent", "a.jar")));
            assertTrue(err(), err().contains("run: the scenario name " + file + " is reserved"));
            try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
                assertEquals(0, l.count());
            }
        }
    }

    /** F-49: {@code run --suite} and {@code run --scenarios} refuse a reserved name too, before they make the output folder. */
    @Test
    public void aReservedNameIsRefusedByEachRunCommand() throws Exception {
        Path s = validSession("s-res-suite", "cli-alive");
        Path out = tmp.getRoot().toPath().resolve("out-suite");
        err.reset();
        assertEquals(2, Main.run(options("suite", s.resolve("suite.json").toString(), "agent", "a.jar", "out", out.toString())));
        assertTrue(err(), err().contains("run: the scenario name cli-alive is reserved"));
        assertFalse(Files.exists(out));

        Path out2 = tmp.getRoot().toPath().resolve("out-scenarios");
        err.reset();
        assertEquals(2, Main.run(options("agent", "a.jar", "app", "x", "out", out2.toString(),
                "scenarios", s.resolve("scenarios").resolve("cli-alive.json").toString())));
        assertTrue(err(), err().contains("run: the scenario name cli-alive is reserved"));
        assertFalse(Files.exists(out2));
    }

    /** F-52: {@code main} gives exit code 2 and the text for a word without an option. */
    @Test(timeout = 60_000)
    public void aStrayWordEndsMainWithExitCodeTwo() throws Exception {
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        Process p = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), Main.class.getName(), "lint", "extra")
                .redirectErrorStream(true).start();
        String text = new String(readAll(p.getInputStream()), StandardCharsets.UTF_8);
        assertEquals(text, 2, p.waitFor());
        assertTrue(text, text.contains("unexpected word: extra"));
    }

    private static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        return b.toByteArray();
    }

    @Test
    public void aRunFolderWithAnotherFileIsNotRemoved() throws Exception {
        Path folder = tmp.newFolder("rf1").toPath();
        Files.write(folder.resolve(SessionRuns.LOCK), new byte[0]);
        Files.write(folder.resolve("other.txt"), new byte[0]);
        assertTrue(RunSuiteCommand.removeIfOnlyLock(folder));
        assertTrue(Files.exists(folder.resolve(SessionRuns.LOCK)));
        assertTrue(Files.exists(folder.resolve("other.txt")));
        Files.delete(folder.resolve("other.txt"));
        assertTrue(RunSuiteCommand.removeIfOnlyLock(folder));
        assertFalse(Files.exists(folder));
        assertTrue("a missing folder is finished", RunSuiteCommand.removeIfOnlyLock(folder));
    }

    @Test
    public void aRunIdThatIsNotAPlainFolderIsRefused() throws Exception {
        Path s = validSession("s-file", "a");
        Files.write(s.resolve("runs").resolve("20260101-000001"), new byte[0]);
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "20260101-000001")));
        assertTrue(err(), err().contains("run: runs/20260101-000001 is not a folder"));
    }

    @Test
    public void aMissingAgentLeavesNoRunFolder() throws Exception {
        Path s = validSession("s-noagent", "a");
        java.util.List<String> cmd = new java.util.ArrayList<String>();
        cmd.add(System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(Main.class.getName());
        cmd.add("run");
        cmd.add("--session");
        cmd.add(s.toString());
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        try {
            assertTrue("the child ends", p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, p.exitValue());
        } finally {
            p.destroyForcibly();
        }
        try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
            assertEquals(0, l.count());
        }
    }

    // ---- WP-11: fix round 2 (R-54) ---------------------------------------------------------------

    private static String q(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Puts a {@code before} command into the suite of a session made by {@link #validSession}. */
    private static void beforeCommand(Path session, String command) throws Exception {
        Files.write(session.resolve("suite.json"), ("{\"app\": \"java {agent} -version\","
                + " \"before\": [{\"command\": " + q(command) + ", \"timeoutS\": 60}],"
                + " \"scenarios\": [\"scenarios/a.json\"]}").getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void theLockIsHeldWhileOldRunsAreDeleted() throws Exception {
        org.junit.Assume.assumeTrue(java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        final Path s = validSession("s-prune", "a");
        beforeCommand(s, FakeCommand.line("exit", "1"));
        Path sub = s.resolve("runs").resolve("20250101-000000").resolve("sub");
        Files.createDirectories(sub);
        Files.write(sub.resolve("f.txt"), new byte[0]);
        org.junit.Assume.assumeTrue(sub.toFile().setWritable(false));
        org.junit.Assume.assumeFalse("a user that ignores permissions", Files.isWritable(sub));
        final java.util.List<String> answers = new java.util.ArrayList<String>();
        PrintStream watching = new PrintStream(err, true, "UTF-8") {
            @Override
            public void println(String line) {
                super.println(line);
                if (line.startsWith("run: cannot delete")) {
                    try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
                        for (Path p : l.collect(java.util.stream.Collectors.<Path>toList())) {
                            if (!p.getFileName().toString().equals("20250101-000000")) answers.add(SessionRunsTest.answerOfAChild(p));
                        }
                    } catch (Exception e) {
                        answers.add(e.toString());
                    }
                }
            }
        };
        System.setErr(watching);
        try {
            assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar")));
        } finally {
            sub.toFile().setWritable(true);
        }
        assertTrue(err(), err().contains("run: cannot delete"));
        assertEquals(Arrays.asList("running=true"), answers);
        try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
            for (Path p : l.collect(java.util.stream.Collectors.<Path>toList())) assertFalse(SessionRuns.isRunning(p));
        }
    }

    /** Runs {@code Main.run} of a session in a thread, with a before command that waits; interrupts it; returns what the thread threw. */
    private Throwable interruptedRun(Path session, String... extra) throws Exception {
        final Path started = tmp.getRoot().toPath().resolve("started-" + session.getFileName());
        final Path end = tmp.getRoot().toPath().resolve("end-" + session.getFileName());
        final Path ended = tmp.getRoot().toPath().resolve("ended-" + session.getFileName());
        beforeCommand(session, FakeCommand.line("waitfile", started.toString(), end.toString(), ended.toString()));
        String[] kv = new String[4 + extra.length];
        kv[0] = "session";
        kv[1] = session.toString();
        kv[2] = "agent";
        kv[3] = "a.jar";
        System.arraycopy(extra, 0, kv, 4, extra.length);
        final Map<String, String> o = options(kv);
        final Throwable[] thrown = new Throwable[1];
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    Main.run(o);
                } catch (Throwable e) {
                    thrown[0] = e;
                }
            }
        });
        t.start();
        try {
            for (int i = 0; i < 600 && !Files.exists(started); i++) Thread.sleep(50);
            assertTrue("the before command started", Files.exists(started));
            t.interrupt();
            t.join(30000);
            assertFalse("the run ended", t.isAlive());
        } finally {
            Files.write(end, new byte[0]);
            if (t.isAlive()) t.interrupt();
            // the child makes the file as its last action: wait for it, so that no child is left when the test ends
            for (int i = 0; i < 600 && !Files.exists(ended); i++) Thread.sleep(50);
            assertTrue("the before command ended", Files.exists(ended));
        }
        return thrown[0];
    }

    @Test
    public void anInterruptedRunReleasesTheLockAndKeepsOldRunsAndTheCallersFolder() throws Exception {
        Path s = validSession("s-int1", "a");
        Path old = s.resolve("runs").resolve("20250101-000000");
        Files.createDirectories(old);
        Path run = s.resolve("runs").resolve("20260101-000001");
        Files.createDirectories(run);
        Throwable t = interruptedRun(s, "run-id", "20260101-000001");
        assertTrue(String.valueOf(t), t instanceof InterruptedException);
        assertFalse(SessionRuns.isRunning(run));
        assertEquals("running=false", SessionRunsTest.answerOfAChild(run));
        SessionRuns.lock(run, 0).close();
        assertTrue(Files.isDirectory(old));
        assertTrue(Files.isDirectory(run));
    }

    @Test
    public void anInterruptedRunKeepsAFolderWithMoreThanTheLockFile() throws Exception {
        Path s = validSession("s-int2", "a");
        Throwable t = interruptedRun(s);
        assertTrue(String.valueOf(t), t instanceof InterruptedException);
        try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
            java.util.List<Path> made = l.collect(java.util.stream.Collectors.<Path>toList());
            assertEquals(1, made.size());
            assertTrue(Files.exists(made.get(0).resolve(SessionRuns.LOCK)));
            assertTrue("the log of the before command stays", Files.exists(made.get(0).resolve("before-1.log")));
            assertFalse(SessionRuns.isRunning(made.get(0)));
        }
    }

    @Test
    public void oldRunsStayWhenTheRunLeavesNoResult() throws Exception {
        Path s = validSession("s-nores", "a");
        beforeCommand(s, FakeCommand.line("exit", "1"));
        Path old = s.resolve("runs").resolve("20250101-000000");
        Files.createDirectories(old);
        Path run = s.resolve("runs").resolve("20260101-000001");
        // a folder in place of the result file: the reports cannot be written
        Files.createDirectories(run.resolve("job-result.json").resolve("x"));
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "20260101-000001")));
        assertTrue(err(), err().contains("cannot write the reports"));
        assertTrue("the old run stays", Files.isDirectory(old));
        assertTrue(Files.isDirectory(run));
    }

    /** R-55, R-56: the runner of a session run gets the stop file and the progress file of the run folder. */
    @Test
    public void aSessionRunLooksForItsStopFileAndGivesItToTheAgent() throws Exception {
        Path s = validSession("s-stop", "a");
        Files.write(s.resolve("suite.json"), ("{\"app\": " + q(FakeCommand.line("play", "begin:a", "request", "await", "stopped:a", "exit:1")
                + " {agent}") + ", \"scenarios\": [\"scenarios/a.json\"]}").getBytes(StandardCharsets.UTF_8));
        assertEquals(1, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "20260101-000001")));
        Path run = s.resolve("runs").resolve("20260101-000001");
        assertEquals(run.resolve("stop-request").toAbsolutePath().toString(),
                smoker.core.io.ConfigFile.read(run.resolve("agent-1.cfg")).get("stopFile"));
        smoker.core.model.JobResult j = smoker.core.io.Json.read(run.resolve("job-result.json"), smoker.core.model.JobResult.class);
        assertEquals(Boolean.TRUE, j.stopped);
        assertEquals("run stopped by the user", j.scenarios.get(0).error);
        assertFalse(Files.exists(run.resolve("job-progress.json")));
    }

    @Test
    public void theResetScenarioNameIsReservedToo() throws Exception {
        Path s = validSession("s-reset", "a", "run.lock");
        Files.write(s.resolve("suite.json"), ("{\"app\": \"java {agent} -version\", \"resetScenario\": \"scenarios/run.lock.json\","
                + " \"scenarios\": [\"scenarios/a.json\"]}").getBytes(StandardCharsets.UTF_8));
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar")));
        assertTrue(err(), err().contains("run: the scenario name run.lock is reserved"));
        try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
            assertEquals(0, l.count());
        }
    }

    // ---- WP-10: lint --session (R-51) ------------------------------------------------------------

    private Path lintSession() throws Exception {
        Path s = tmp.getRoot().toPath().resolve("session");
        Files.createDirectories(s.resolve("scenarios"));
        SessionFile.write(s, "app", null, 20, null);
        Files.write(s.resolve("suite.json"), "{\"scenarios\": [\"scenarios/walk.json\"]}".getBytes(StandardCharsets.UTF_8));
        Json.write(s.resolve("scenarios/walk.json"), new RunResult());
        LintFile f = new LintFile();
        LintEntry e = new LintEntry();
        e.window = "Orders";
        e.runtimeClass = "p.OrdersPanel";
        e.field = "saveButton";
        e.type = "JButton";
        e.proposedName = "orders.save";
        e.source = "field";
        f.lint.add(e);
        Json.write(s.resolve("scenarios/walk.lint.json"), f);
        return s;
    }

    @Test
    public void lintSessionUsesTheBaselineOfTheSession() throws Exception {
        Path s = lintSession();
        assertEquals(0, lint("--session", s.toString(), "--write-baseline"));
        assertTrue(Files.isRegularFile(s.resolve("lint-baseline.json")));
        out.reset();
        assertEquals(0, lint("--session", s.toString(), "--baseline"));
        assertTrue(out(), out().contains("lint: 1 result(s), 1 in the baseline, 0 new, 0 baseline entries not found"));
    }

    @Test
    public void lintSessionWithRunIsRefused() throws Exception {
        Path s = lintSession();
        assertEquals(2, lint("--session", s.toString(), "--run", s.toString()));
        assertTrue(err(), err().contains("lint:"));
    }

    // ---- WP-10: ui (R-52) ------------------------------------------------------------------------

    /** A refusal returns at once. A timeout makes a broken refusal fail: the real run would wait for ever. */
    private int ui(String... kv) throws Exception {
        final Map<String, String> o = options(kv);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            return pool.submit(new java.util.concurrent.Callable<Integer>() {
                public Integer call() throws Exception {
                    return UiCommand.run(o);
                }
            }).get(30, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void uiWithUnknownOptionGivesExitCode2() throws Exception {
        assertEquals(2, ui("no-open", "true", "log", "a.log"));
        assertTrue(err(), err().contains("ui: unknown option --log"));
        assertEquals("", out());
    }

    @Test
    public void uiWithAPortThatIsNotANumberGivesExitCode2() throws Exception {
        for (String p : new String[] {"abc", "-1", "65536", "true", "", "1.5", "99999999999"}) {
            err.reset();
            assertEquals(p, 2, ui("no-open", "true", "port", p));
            assertTrue(p + err(), err().contains("ui: --port must be a number from 0 to 65535"));
        }
        assertEquals("", out());
    }

    @Test
    public void uiWithAMissingValueGivesExitCode2() throws Exception {
        for (String k : new String[] {"home", "session", "agent"}) {
            err.reset();
            assertEquals(k, 2, ui("no-open", "true", k, "true"));
            assertTrue(k + err(), err().contains("ui: --" + k + " needs a value"));
        }
    }

    @Test
    public void uiWithAnAgentThatIsNotAFileGivesExitCode2() throws Exception {
        Path missing = tmp.getRoot().toPath().resolve("no-agent.jar");
        assertEquals(2, ui("no-open", "true", "home", tmp.getRoot().toPath().toString(), "agent", missing.toString()));
        assertTrue(err(), err().contains("ui: --agent is not a file: " + missing));
        assertEquals("", out());
    }

    @Test
    public void uiWithASessionFolderWithoutSessionJsonGivesExitCode2() throws Exception {
        assertEquals(2, ui("no-open", "true", "home", tmp.newFolder("h").toString(), "session", tmp.newFolder("s").toString()));
        assertTrue(err(), err().contains("session: no session.json in "));
        assertEquals("", out());
    }

    @Test
    public void uiWithAHomeThatCannotBeWrittenGivesExitCode2() throws Exception {
        Path s = tmp.getRoot().toPath().resolve("session");
        SessionFile.write(s, "demo", null, 5, null);
        Path home = file("home-is-a-file", "x");
        assertEquals(2, ui("no-open", "true", "home", home.toString(), "session", s.toString()));
        // The text depends on the system: a read error below a file, or a failed write.
        assertTrue(err(), err().startsWith("ui: "));
        assertFalse(err(), err().contains("\tat "));
        assertEquals("", out());
    }

    @Test
    public void uiWithAnUnreadableSessionListGivesExitCode2AndKeepsTheFile() throws Exception {
        Path home = tmp.newFolder("unreadable-home").toPath();
        Path f = home.resolve("sessions.json");
        Files.write(f, "{\"version\":1,\"sessions\":[]}".getBytes(StandardCharsets.UTF_8));
        org.junit.Assume.assumeTrue(f.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Files.setPosixFilePermissions(f, java.util.Collections.<java.nio.file.attribute.PosixFilePermission>emptySet());
        org.junit.Assume.assumeFalse("permissions are ignored", Files.isReadable(f));
        try {
            assertEquals(2, ui("no-open", "true", "home", home.toString()));
            assertTrue(err(), err().startsWith("ui: The session list cannot be read: sessions.json ("));
            assertFalse(err(), err().contains("\tat "));
            assertEquals("", out());
        } finally {
            Files.setPosixFilePermissions(f, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
        }
        assertFalse(Files.exists(home.resolve("sessions.json.damaged")));
    }

    @Test
    public void uiWithAHomeFolderWithoutPermissionGivesExitCode2() throws Exception {
        Path home = tmp.newFolder("noaccess-home").toPath();
        Files.write(home.resolve("sessions.json"), "{\"version\":1,\"sessions\":[]}".getBytes(StandardCharsets.UTF_8));
        org.junit.Assume.assumeTrue(home.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Files.setPosixFilePermissions(home, java.util.Collections.<java.nio.file.attribute.PosixFilePermission>emptySet());
        org.junit.Assume.assumeFalse("permissions are ignored", Files.isReadable(home) || Files.isExecutable(home));
        try {
            assertEquals(2, ui("no-open", "true", "home", home.toString()));
            assertTrue(err(), err().startsWith("ui: The session list cannot be read: sessions.json ("));
            assertEquals("", out());
        } finally {
            Files.setPosixFilePermissions(home, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
        }
    }

    @Test
    public void uiWithAPortInUseGivesExitCode2() throws Exception {
        java.net.ServerSocket taken = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
        try {
            int port = taken.getLocalPort();
            assertEquals(2, ui("no-open", "true", "home", tmp.newFolder("h").toString(), "port", String.valueOf(port)));
            assertTrue(err(), err().contains("ui: port " + port + " is in use; give --port"));
            assertEquals("", out());
        } finally {
            taken.close();
        }
    }

    @Test
    public void uiPrintsTheAddressLineFirstAndServesTheListWithTheSession() throws Exception {
        Path s = tmp.getRoot().toPath().resolve("session");
        SessionFile.write(s, "P2 Product", null, 5, null);
        Path home = tmp.newFolder("h").toPath();
        UiCommand.Started st = UiCommand.start(options("no-open", "true", "home", home.toString(), "port", "0",
                "session", s.toString()));
        try {
            assertNotNull(st);
            assertEquals("ui: http://127.0.0.1:" + st.port + "/?token=" + st.token + "\n", out().replace("\r\n", "\n"));
            assertTrue(st.token, st.token.matches("[0-9a-f]{32}"));
            assertEquals(err(), "", err());
            java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                    new java.net.URL("http://127.0.0.1:" + st.port + "/api/v1/sessions").openConnection();
            c.setRequestProperty("X-Smoker-Token", st.token);
            assertEquals(200, c.getResponseCode());
            java.io.InputStream in = c.getInputStream();
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) body.write(buf, 0, n);
            assertTrue(body.toString("UTF-8"), body.toString("UTF-8").contains("p2-product"));
        } finally {
            if (st != null) st.server.stop();
        }
    }

    @Test
    public void uiWithADamagedSessionListPrintsTheMessageOnStderrBeforeTheAddress() throws Exception {
        Path home = tmp.newFolder("h").toPath();
        Files.write(home.resolve("sessions.json"), "not json".getBytes(StandardCharsets.UTF_8));
        UiCommand.Started st = UiCommand.start(options("no-open", "true", "home", home.toString(), "port", "0"));
        try {
            assertNotNull(st);
            assertTrue(err(), err().contains("ui: sessions.json was not readable"));
            assertTrue(out(), out().startsWith("ui: http://127.0.0.1:"));
        } finally {
            if (st != null) st.server.stop();
        }
    }

    @Test
    public void uiTellsThatADamagedListWasMovedAlsoWhenTheSessionIsWrong() throws Exception {
        Path home = tmp.newFolder("h").toPath();
        Files.write(home.resolve("sessions.json"), "not json".getBytes(StandardCharsets.UTF_8));
        assertEquals(2, ui("no-open", "true", "home", home.toString(), "session", tmp.newFolder("s").toString()));
        assertTrue(err(), err().contains("ui: sessions.json was not readable"));
        assertTrue(err(), err().contains("session: no session.json in "));
        assertTrue(err(), err().indexOf("sessions.json was not readable") < err().indexOf("session: no session.json"));
    }

    @Test
    public void uiWithAPathThatIsNotValidGivesExitCode2() throws Exception {
        Path ok = tmp.newFolder("h").toPath();
        for (String k : new String[] {"agent", "home", "session"}) {
            err.reset();
            assertEquals(k, 2, ui("no-open", "true", "home", ok.toString(), k, "a\u0000b"));
            assertTrue(k + err(), err().contains("ui: --" + k + " is not a valid path"));
            assertFalse(err(), err().contains("Exception"));
        }
    }

    // ---- WP-14: machine lock, --home, --wait, exit code 3 (R-73, R-74) -----------------------------

    private Path homeFolder(String name) throws Exception {
        return Files.createDirectories(tmp.getRoot().toPath().resolve(name));
    }

    @Test
    public void waitWithAWrongValueGives2() throws Exception {
        Path s = validSession("s-wait", "a");
        for (String v : new String[] {"-1", "86401", "1.5", "x"}) {
            err.reset();
            assertEquals(v, 2, Main.run(options("session", s.toString(), "agent", "a.jar", "wait", v, "home", homeFolder("h-wait").toString())));
            assertTrue(v + err(), err().contains("run: --wait must be a whole number of seconds from 0 to 86400"));
        }
    }

    @Test
    public void waitWithRunIdGives2() throws Exception {
        Path s = validSession("s-wait-id", "a");
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "wait", "5", "run-id", "20260101-000001",
                "home", homeFolder("h-wait-id").toString())));
        assertTrue(err(), err().contains("run: --run-id cannot be used with --wait"));
    }

    @Test
    public void waitAndHomeWithoutSessionGive2() throws Exception {
        for (String k : new String[] {"wait", "home"}) {
            err.reset();
            assertEquals(k, 2, Main.run(options("suite", "x.json", "agent", "a.jar", k, "5")));
            assertTrue(k + err(), err().contains("run: --" + k + " needs --session"));
        }
    }

    @Test
    public void aHomeThatCannotBeMadeGives2() throws Exception {
        Path s = validSession("s-home", "a");
        Path file = tmp.newFile("not-a-folder").toPath();
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "home", file.resolve("h").toString())));
        assertTrue(err(), err().contains("run: cannot take the machine lock in " + file.resolve("h") + ": "));
        assertFalse(err(), err().contains("Exception"));
        assertFalse(Files.exists(s.resolve("runs").resolve("x")));
    }

    /** Final review I-4: a text of --home or --copy-to that is not a path gives 2 and a text, not a stack trace. */
    @Test
    public void aHomeOrCopyToThatIsNotAPathGives2() throws Exception {
        Path s = validSession("s-badpath", "a");
        for (String k : new String[] {"home", "copy-to"}) {
            err.reset();
            assertEquals(k, 2, Main.run(options("session", s.toString(), "agent", "a.jar", k, "a\u0000b")));
            assertTrue(k + err(), err().contains("run: --" + k + " is not a path: a\u0000b"));
            assertEquals(0, runFolders(s));
        }
    }

    private static int runFolders(Path session) throws Exception {
        try (java.util.stream.Stream<Path> l = Files.list(session.resolve("runs"))) {
            return l.collect(java.util.stream.Collectors.<Path>toList()).size();
        }
    }

    @Test
    public void aBusyMachineGives3AndMakesNoRunFolder() throws Exception {
        Path s = validSession("s-busy", "a");
        Path home = homeFolder("h-busy");
        java.io.Closeable held = MachineLock.take(home, 0, null, null);
        try {
            assertEquals(3, Main.run(options("session", s.toString(), "agent", "a.jar", "home", home.toString())));
        } finally {
            held.close();
        }
        assertTrue(err(), err().contains("run: the machine is busy"));
        assertEquals(0, runFolders(s));
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void aFreshSessionRunGivesExit3WhileAnApplicationRuns() throws Exception {
        Path s = validSession("s-app", "a");
        Path home = homeFolder("h-app");
        RunningApp.write(home, RunningAppTest.record(s.toString()));
        Process p = RunningAppTest.hold(home);
        try {
            assertEquals(3, Main.run(options("session", s.toString(), "agent", "a.jar", "home", home.toString())));
        } finally {
            RunningAppTest.free(p);
        }
        assertTrue(err(), err().contains("run: the machine is busy: an application is running (" + s + ")"));
        assertEquals(0, runFolders(s));
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void aWrongRunIdGives2AlsoWhenTheMachineIsBusy() throws Exception {
        Path s = validSession("s-busy-badid", "a");
        Path home = homeFolder("h-busy-badid");
        java.io.Closeable held = MachineLock.take(home, 0, null, null);
        try {
            assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "../x", "home", home.toString())));
        } finally {
            held.close();
        }
        assertTrue(err(), err().contains("run: --run-id is not a run id: ../x"));
    }

    @Test
    public void aBusyMachineKeepsTheFolderOfRunId() throws Exception {
        Path s = validSession("s-busy-id", "a");
        Path home = homeFolder("h-busy-id");
        Path folder = s.resolve("runs").resolve("20260101-000001");
        Files.createDirectories(folder);
        Files.write(folder.resolve("note.txt"), "x".getBytes(StandardCharsets.UTF_8));
        java.io.Closeable held = MachineLock.take(home, 0, null, null);
        try {
            assertEquals(3, Main.run(options("session", s.toString(), "agent", "a.jar", "run-id", "20260101-000001", "home", home.toString())));
        } finally {
            held.close();
        }
        assertTrue(err(), err().contains("run: the machine is busy"));
        assertTrue(Files.isDirectory(folder));
        assertTrue(Files.exists(folder.resolve("note.txt")));
        assertEquals(1, Files.list(folder).count());
    }

    /** Runs {@code Main.run} in a thread; the holder gives the machine free after 2500 ms. Returns the exit code and the release time. */
    private long[] runWhileHeld(final Path s, final Path home, final Runnable duringTheHold) throws Exception {
        final java.io.Closeable held = MachineLock.take(home, 0, null, null);
        final long[] result = {-1, 0};
        final Map<String, String> o = options("session", s.toString(), "agent", "a.jar", "wait", "30", "home", home.toString());
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    result[0] = Main.run(o);
                } catch (Throwable e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        t.start();
        try {
            Thread.sleep(2500);
            if (duringTheHold != null) duringTheHold.run();
            result[1] = System.currentTimeMillis();
        } finally {
            held.close();
        }
        t.join(60000);
        assertFalse("the run ended", t.isAlive());
        return result;
    }

    @Test
    public void theRunIdIsMadeAfterTheLock() throws Exception {
        Path s = validSession("s-after-lock", "a");
        Path home = homeFolder("h-after-lock");
        long[] r = runWhileHeld(s, home, null);
        assertTrue(err(), err().contains("run: the machine is busy; waiting at most 30 s"));
        assertTrue(err(), err().contains("run: the machine is free after "));
        try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
            java.util.List<Path> made = l.collect(java.util.stream.Collectors.<Path>toList());
            assertEquals(1, made.size());
            String floor = SessionRuns.newRunId(homeFolder("ids").resolve("runs"), r[1]);
            String id = made.get(0).getFileName().toString();
            assertTrue(id + " is before " + floor, id.compareTo(floor) >= 0);
        }
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void aSuiteThatBreaksDuringTheWaitGives2AndFreesTheMachine() throws Exception {
        final Path s = validSession("s-break", "a");
        Path home = homeFolder("h-break");
        long[] r = runWhileHeld(s, home, new Runnable() {
            public void run() {
                try {
                    Files.write(s.resolve("suite.json"), "{".getBytes(StandardCharsets.UTF_8));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        assertEquals(2, r[0]);
        assertTrue(err(), err().contains("suite:"));
        assertEquals(0, runFolders(s));
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void theMachineLockIsFreeAfterARun() throws Exception {
        Path home = homeFolder("h-free");
        Path ok = validSession("s-free-1", "a");
        Main.run(options("session", ok.toString(), "agent", "a.jar", "home", home.toString()));
        assertFalse(MachineLock.isHeld(home));
        Path hook = validSession("s-free-2", "a");
        beforeCommand(hook, FakeCommand.line("exit", "1"));
        assertEquals(2, Main.run(options("session", hook.toString(), "agent", "a.jar", "home", home.toString())));
        assertFalse(MachineLock.isHeld(home));
        Path broken = brokenSession("s-free-3");
        assertEquals(2, Main.run(options("session", broken.toString(), "agent", "a.jar", "home", home.toString())));
        assertFalse(MachineLock.isHeld(home));
    }

    // ---- WP-14: --build and --origin (R-75, R-76) ----------------------------------------------

    /** A session whose suite has the token {build} in {@code workDir}; the fake application makes {@code marker.txt} in its working folder. */
    private Path buildSession(String name, Path defaultBuild) throws Exception {
        Path s = validSession(name, "a");
        Files.write(s.resolve("suite.json"), ("{\"app\": " + q(FakeCommand.line("touch", "marker.txt") + " {agent}")
                + ", \"workDir\": \"{build}\", \"scenarios\": [\"scenarios/a.json\"]}").getBytes(StandardCharsets.UTF_8));
        if (defaultBuild != null) {
            Files.write(s.resolve("session.json"), ("{\"schemaVersion\": 1, \"name\": \"app\", \"build\": {\"default\": " + q(defaultBuild.toString())
                    + "}}").getBytes(StandardCharsets.UTF_8));
        }
        return s;
    }

    private Path onlyRun(Path session) throws Exception {
        try (java.util.stream.Stream<Path> l = Files.list(session.resolve("runs"))) {
            java.util.List<Path> made = l.collect(java.util.stream.Collectors.<Path>toList());
            assertEquals(1, made.size());
            return made.get(0);
        }
    }

    private smoker.core.model.JobResult jobOf(Path run) throws Exception {
        return smoker.core.io.Json.read(run.resolve("job-result.json"), smoker.core.model.JobResult.class);
    }

    @Test
    public void originWithAWrongTextGives2() throws Exception {
        Path s = validSession("s-origin", "a");
        StringBuilder long201 = new StringBuilder();
        for (int i = 0; i < 201; i++) long201.append('x');
        for (String v : new String[] {"", long201.toString(), "a\nb"}) {
            err.reset();
            assertEquals(v, 2, Main.run(options("session", s.toString(), "agent", "a.jar", "origin", v, "home", homeFolder("h-origin").toString())));
            assertTrue(v + err(), err().contains("run: --origin must have 1 to 200 characters and no control character"));
        }
        assertEquals(0, runFolders(s));
        assertNull(RunSuiteCommand.checkOrigin("pipeline 4711, a1b2c3d"));
    }

    @Test
    public void originWithoutSessionGives2() throws Exception {
        assertEquals(2, Main.run(options("suite", "x.json", "agent", "a.jar", "origin", "x")));
        assertTrue(err(), err().contains("run: --origin needs --session"));
    }

    @Test
    public void aSessionRunUsesTheDefaultBuild() throws Exception {
        Path build = homeFolder("b-default");
        Path s = buildSession("s-bdef", build);
        Main.run(options("session", s.toString(), "agent", "a.jar", "home", homeFolder("h-bdef").toString()));
        assertTrue(err(), Files.exists(build.resolve("marker.txt")));
        assertEquals(build.toAbsolutePath().normalize().toString(), jobOf(onlyRun(s)).build);
    }

    @Test
    public void buildOptionWinsOverTheDefault() throws Exception {
        Path def = homeFolder("b-def2");
        Path opt = homeFolder("b-opt");
        Path s = buildSession("s-bopt", def);
        Main.run(options("session", s.toString(), "agent", "a.jar", "build", opt.toString(), "home", homeFolder("h-bopt").toString()));
        assertTrue(Files.exists(opt.resolve("marker.txt")));
        assertFalse(Files.exists(def.resolve("marker.txt")));
        assertEquals(opt.toAbsolutePath().normalize().toString(), jobOf(onlyRun(s)).build);
    }

    @Test
    public void noBuildForATokenGives2BeforeTheLock() throws Exception {
        Path s = buildSession("s-bnone", null);
        Path home = homeFolder("h-bnone");
        java.io.Closeable held = MachineLock.take(home, 0, null, null);
        try {
            assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "home", home.toString())));
        } finally {
            held.close();
        }
        assertTrue(err(), err().contains("run: the suite has {build}: give --build, or set build.default in session.json"));
        assertEquals(0, runFolders(s));
    }

    @Test
    public void buildWithoutATokenGives2() throws Exception {
        Path s = validSession("s-bnotoken", "a");
        assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "build", homeFolder("b-x").toString(),
                "home", homeFolder("h-bnotoken").toString())));
        assertTrue(err(), err().contains("run: --build needs the token {build} in the suite file"));
        assertEquals(0, runFolders(s));
    }

    @Test
    public void aBuildThatIsEmptyOrNotAPathGives2() throws Exception {
        Path s = buildSession("s-bempty", null);
        for (String v : new String[] {"", "a\u0000b"}) {
            err.reset();
            assertEquals(v, 2, Main.run(options("session", s.toString(), "agent", "a.jar", "build", v, "home", homeFolder("h-bempty").toString())));
            assertTrue(v + err(), err().contains("run: the build is not a folder: " + v));
            assertFalse(err(), err().contains("Exception"));
        }
        assertEquals(0, runFolders(s));
    }

    @Test
    public void aBuildFolderRemovedDuringTheWaitGives2() throws Exception {
        final Path build = homeFolder("b-gone");
        final Path s = buildSession("s-bgone", build);
        Path home = homeFolder("h-bgone");
        final java.io.Closeable held = MachineLock.take(home, 0, null, null);
        final int[] code = {-1};
        final Map<String, String> o = options("session", s.toString(), "agent", "a.jar", "wait", "30", "home", home.toString());
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    code[0] = Main.run(o);
                } catch (Throwable e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        t.start();
        try {
            Thread.sleep(2500);
            Files.delete(build);
        } finally {
            held.close();
        }
        t.join(60000);
        assertFalse(t.isAlive());
        assertEquals(2, code[0]);
        assertTrue(err(), err().contains("run: the build is not a folder: " + build.toAbsolutePath().normalize()));
        assertEquals(0, runFolders(s));
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void runSuiteWithBuild() throws Exception {
        Path build = homeFolder("b-suite");
        Path s = buildSession("s-bsuite", null);
        Path out = tmp.getRoot().toPath().resolve("suite-out");
        assertEquals(2, Main.run(options("suite", s.resolve("suite.json").toString(), "agent", "a.jar", "out", out.toString())));
        assertTrue(err(), err().contains("run: the suite has {build}: give --build, or set build.default in session.json"));
        Main.run(options("suite", s.resolve("suite.json").toString(), "agent", "a.jar", "out", out.toString(), "build", build.toString()));
        assertTrue(Files.exists(build.resolve("marker.txt")));
        assertEquals(build.toAbsolutePath().normalize().toString(), jobOf(out).build);
    }

    @Test
    public void originIsInTheResult() throws Exception {
        Path s = validSession("s-orig", "a");
        Path home = homeFolder("h-orig");
        Main.run(options("session", s.toString(), "agent", "a.jar", "origin", "pipeline 4711, a1b2c3d", "home", home.toString()));
        Path run = onlyRun(s);
        assertEquals("pipeline 4711, a1b2c3d", jobOf(run).origin);
        Main.run(options("session", s.toString(), "agent", "a.jar", "home", home.toString()));
        try (java.util.stream.Stream<Path> l = Files.list(s.resolve("runs"))) {
            for (Path r : l.collect(java.util.stream.Collectors.<Path>toList())) {
                if (r.equals(run)) continue;
                String text = new String(Files.readAllBytes(r.resolve("job-result.json")), StandardCharsets.UTF_8);
                assertFalse(text, text.contains("\"origin\""));
                assertFalse(text, text.contains("\"build\""));
            }
        }
    }

    // ---- WP-14: --copy-to (R-77) -----------------------------------------------------------------

    /** A session whose one scenario ends with {@code pass:a} (exit code 0) or {@code fail:a} (exit code 1). */
    private Path playSession(String name, String token) throws Exception {
        Path s = validSession(name, "a");
        Files.write(s.resolve("suite.json"), ("{\"app\": " + q(FakeCommand.line("play", token) + " {agent}")
                + ", \"scenarios\": [\"scenarios/a.json\"]}").getBytes(StandardCharsets.UTF_8));
        return s;
    }

    @Test
    public void copyToThatIsAFileOrANonEmptyFolderGives2() throws Exception {
        Path s = validSession("s-copy-bad", "a");
        Path home = homeFolder("h-copy-bad");
        Path file = tmp.getRoot().toPath().resolve("copy-file");
        Files.write(file, new byte[] {1});
        Path full = Files.createDirectories(tmp.getRoot().toPath().resolve("copy-full"));
        Files.write(full.resolve("x"), new byte[] {1});
        java.io.Closeable held = MachineLock.take(home, 0, null, null);
        try {
            for (Path t : new Path[] {file, full}) {
                err.reset();
                assertEquals(t.toString(), 2, Main.run(options("session", s.toString(), "agent", "a.jar", "copy-to", t.toString(), "home", home.toString())));
                assertTrue(err(), err().contains("run: --copy-to is not an empty folder: " + t.toAbsolutePath().normalize()));
            }
        } finally {
            held.close();
        }
        assertEquals(0, runFolders(s));
    }

    @Test
    public void copyToInsideTheSessionGives2() throws Exception {
        Path s = validSession("s-copy-in", "a");
        Path home = homeFolder("h-copy-in");
        for (Path t : new Path[] {s.resolve("runs").resolve("x"), s.resolve("scenarios").resolve("out"), s}) {
            err.reset();
            assertEquals(t.toString(), 2, Main.run(options("session", s.toString(), "agent", "a.jar", "copy-to", t.toString(), "home", home.toString())));
            assertTrue(err(), err().contains("run: --copy-to must not be in the session folder"));
        }
        assertEquals(0, runFolders(s));
        assertFalse(Files.exists(s.resolve("scenarios").resolve("out")));
    }

    @Test
    public void copyToWithoutSessionGives2() throws Exception {
        assertEquals(2, Main.run(options("suite", "x.json", "agent", "a.jar", "copy-to", "x")));
        assertTrue(err(), err().contains("run: --copy-to needs --session"));
    }

    @Test
    public void aRunCopiesItsFolder() throws Exception {
        String[] tokens = {"pass:a", "fail:a"};
        for (int i = 0; i < 2; i++) {
            Path s = playSession("s-copy-" + i, tokens[i]);
            Path home = homeFolder("h-copy-" + i);
            Path target = tmp.getRoot().toPath().resolve("copy-out-" + i).resolve("deep");
            assertEquals(i, Main.run(options("session", s.toString(), "agent", "a.jar", "copy-to", target.toString(), "home", home.toString())));
            Path run = onlyRun(s);
            assertTrue(Files.isRegularFile(target.resolve("junit.xml")));
            assertTrue(Files.isRegularFile(target.resolve("report.html")));
            assertFalse(Files.exists(target.resolve("run.lock")));
            assertFalse(Files.exists(target.resolve("stop-request")));
            assertArrayEquals(Files.readAllBytes(run.resolve("job-result.json")), Files.readAllBytes(target.resolve("job-result.json")));
            assertFalse(MachineLock.isHeld(home));
        }
    }

    @Test
    public void aRelativeCopyToIsTakenFromTheCurrentFolder() throws Exception {
        Path s = playSession("s-copy-rel", "pass:a");
        Path home = homeFolder("h-copy-rel");
        String rel = "target/copy-rel-" + System.nanoTime();
        try {
            assertEquals(0, Main.run(options("session", s.toString(), "agent", "a.jar", "copy-to", rel, "home", home.toString())));
            assertTrue(Files.isRegularFile(Paths.get(rel).toAbsolutePath().resolve("job-result.json")));
        } finally {
            deleteTree(Paths.get(rel).toAbsolutePath());
        }
    }

    private static void deleteTree(Path p) throws Exception {
        if (!Files.exists(p)) return;
        java.util.List<Path> all;
        try (java.util.stream.Stream<Path> w = Files.walk(p)) {
            all = w.sorted(java.util.Collections.reverseOrder()).collect(java.util.stream.Collectors.<Path>toList());
        }
        for (Path x : all) Files.delete(x);
    }

    @Test
    public void aBusyMachineMakesNoCopy() throws Exception {
        Path s = playSession("s-copy-busy", "pass:a");
        Path home = homeFolder("h-copy-busy");
        Path target = tmp.getRoot().toPath().resolve("copy-busy-out");
        java.io.Closeable held = MachineLock.take(home, 0, null, null);
        try {
            assertEquals(3, Main.run(options("session", s.toString(), "agent", "a.jar", "copy-to", target.toString(), "home", home.toString())));
        } finally {
            held.close();
        }
        assertFalse(Files.exists(target));
    }

    @Test
    public void aCopyErrorGives2() throws Exception {
        String[] tokens = {"pass:a", "fail:a"};
        for (int i = 0; i < 2; i++) {
            Path s = playSession("s-copy-err-" + i, tokens[i]);
            Path home = homeFolder("h-copy-err-" + i);
            // an empty folder passes the option check; it cannot take a file
            Path target = Files.createDirectories(tmp.getRoot().toPath().resolve("copy-ro-" + i));
            org.junit.Assume.assumeTrue(target.getFileSystem().supportedFileAttributeViews().contains("posix"));
            org.junit.Assume.assumeTrue(target.toFile().setWritable(false));
            org.junit.Assume.assumeFalse(Files.isWritable(target));
            err.reset();
            try {
                assertEquals(2, Main.run(options("session", s.toString(), "agent", "a.jar", "copy-to", target.toString(), "home", home.toString())));
            } finally {
                target.toFile().setWritable(true);
            }
            assertTrue(err(), err().contains("run: copy: "));
            assertTrue(Files.isRegularFile(onlyRun(s).resolve("job-result.json")));
            assertFalse(MachineLock.isHeld(home));
        }
    }

    // ---- WP-15: run --session --running --------------------------------------------------------

    private String errOf(java.util.concurrent.Callable<Integer> call, int[] code) throws Exception {
        java.io.PrintStream old = System.err;
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        System.setErr(new java.io.PrintStream(buf, true, "UTF-8"));
        try {
            code[0] = call.call();
        } finally {
            System.setErr(old);
        }
        return buf.toString("UTF-8");
    }

    private java.nio.file.Path sessionFolder() throws Exception {
        java.nio.file.Path d = tmp.getRoot().toPath().resolve("sess");
        java.nio.file.Files.createDirectories(d.resolve("scenarios"));
        java.nio.file.Files.write(d.resolve("scenarios").resolve("a.json"),
                "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}".getBytes("UTF-8"));
        java.nio.file.Files.write(d.resolve("suite.json"), "{\"app\": \"x\", \"scenarios\": [\"scenarios/a.json\"]}".getBytes("UTF-8"));
        java.nio.file.Files.write(d.resolve("session.json"), "{\"schemaVersion\": 1, \"name\": \"s\"}".getBytes("UTF-8"));
        return d;
    }

    @Test
    public void runningWithBuildGives2() throws Exception {
        final Map<String, String> o = options("session", sessionFolder().toString(), "agent", "a.jar", "running", "true", "build", "b");
        int[] code = new int[1];
        String err = errOf(new java.util.concurrent.Callable<Integer>() {
            public Integer call() throws Exception {
                return RunSuiteCommand.runSession(o, new NoAttach());
            }
        }, code);
        assertEquals(2, code[0]);
        assertTrue(err, err.contains("run: --build cannot be used with --running"));
    }

    @Test
    public void runningWithoutSessionGives2() throws Exception {
        final Map<String, String> o = options("suite", "s.json", "agent", "a.jar", "running", "true");
        int[] code = new int[1];
        String err = errOf(new java.util.concurrent.Callable<Integer>() {
            public Integer call() throws Exception {
                return Main.run(o);
            }
        }, code);
        assertEquals(2, code[0]);
        assertTrue(err, err.contains("run: --running needs --session"));
    }

    @Test
    public void runningWithoutAnApplicationGives2() throws Exception {
        java.nio.file.Path session = sessionFolder();
        final Map<String, String> o = options("session", session.toString(), "agent", "a.jar", "running", "true",
                "home", tmp.getRoot().toPath().resolve("home").toString());
        int[] code = new int[1];
        String err = errOf(new java.util.concurrent.Callable<Integer>() {
            public Integer call() throws Exception {
                return RunSuiteCommand.runSession(o, new NoAttach());
            }
        }, code);
        assertEquals(2, code[0]);
        assertTrue(err, err.contains("run: no running application of this session"));
        assertFalse(java.nio.file.Files.exists(session.resolve("runs")));
    }

    @Test
    public void runningOnAJreGives2() throws Exception {
        final Map<String, String> o = options("session", sessionFolder().toString(), "agent", "a.jar", "running", "true");
        int[] code = new int[1];
        String err = errOf(new java.util.concurrent.Callable<Integer>() {
            public Integer call() throws Exception {
                return RunSuiteCommand.runSession(o, null);
            }
        }, code);
        assertEquals(2, code[0]);
        assertTrue(err, err.contains("module jdk.attach"));
    }

    /** Takes the call: keeps the configuration file and answers with a refusal, so that no job runs. */
    private static final class RefusingAttach implements Attach.Attacher {
        java.nio.file.Path cfg;

        public java.util.List<Attach.Vm> list() {
            return new java.util.ArrayList<Attach.Vm>();
        }

        public java.util.Properties properties(long pid) {
            return new java.util.Properties();
        }

        public void load(long pid, java.nio.file.Path jar, String argument) throws java.io.IOException {
            cfg = java.nio.file.Paths.get(argument.substring("config=".length()));
            java.util.Map<String, String> c = smoker.core.io.ConfigFile.read(cfg);
            java.nio.file.Files.write(java.nio.file.Paths.get(c.get("ack")), "{\"ok\": false, \"error\": \"refused\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private int runningWithBuild(String build, RefusingAttach attach, int[] code, java.nio.file.Path[] session) throws Exception {
        java.nio.file.Path folder = sessionFolder();
        session[0] = folder;
        java.nio.file.Files.write(folder.resolve("suite.json"), ("{\"app\": \"x\", \"agentConfig\": {\"log\": [\"{build}/x.log\"]},"
                + " \"scenarios\": [\"scenarios/a.json\"]}").getBytes("UTF-8"));
        java.nio.file.Path home = tmp.getRoot().toPath().resolve("home");
        RunningApp.Record r = RunningAppTest.record(folder.toString());
        r.build = build;
        RunningApp.write(home, r);
        Process holder = RunningAppTest.hold(home);
        try {
            final Map<String, String> o = options("session", folder.toString(), "agent", java.nio.file.Files.write(
                    tmp.getRoot().toPath().resolve("agent.jar"), new byte[] {1}).toString(), "running", "true", "home", home.toString());
            final RefusingAttach a = attach;
            errOf(new java.util.concurrent.Callable<Integer>() {
                public Integer call() throws Exception {
                    return RunSuiteCommand.runSession(o, a);
                }
            }, code);
            return code[0];
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void theBuildOfTheRecordFillsTheToken() throws Exception {
        java.nio.file.Path build = java.nio.file.Files.createDirectories(tmp.getRoot().toPath().resolve("buildA"));
        RefusingAttach a = new RefusingAttach();
        int[] code = new int[1];
        runningWithBuild(build.toString(), a, code, new java.nio.file.Path[1]);
        assertEquals(2, code[0]); // the fake agent refuses: the configuration is all that counts here
        assertNotNull(a.cfg);
        String log = smoker.core.io.ConfigFile.read(a.cfg).get("log.1");
        assertTrue(log, log.contains("buildA"));
        assertFalse(log, log.contains("{build}"));
    }

    @Test
    public void aRecordWithoutABuildGives2ForASuiteWithTheToken() throws Exception {
        RefusingAttach a = new RefusingAttach();
        int[] code = new int[1];
        java.nio.file.Path[] session = new java.nio.file.Path[1];
        runningWithBuild(null, a, code, session);
        assertEquals(2, code[0]);
        assertNull(a.cfg);
        assertFalse(java.nio.file.Files.exists(session[0].resolve("runs")));
    }

    private static final class NoAttach implements Attach.Attacher {
        public java.util.List<Attach.Vm> list() {
            return new java.util.ArrayList<Attach.Vm>();
        }

        public java.util.Properties properties(long pid) {
            return new java.util.Properties();
        }

        public void load(long pid, java.nio.file.Path jar, String argument) {
        }
    }

    @Test
    public void theUsageNamesAllSixAppSubCommandsAndAnOptionalAgentForClose() {
        String u = Main.usageText();
        for (String sub : new String[] {"start", "connect", "close", "disconnect", "restart", "list"}) {
            assertTrue(sub, u.contains("  app     " + sub));
        }
        assertTrue(u, u.contains("close   [--agent smoker-agent.jar]"));
    }

    @Test
    public void anAgentJarThatTheCodePageCannotCarryGivesT1() throws Exception {
        Path jar = Files.createDirectories(tmp.getRoot().toPath().resolve("a\u011F")).resolve("smoker-agent.jar");
        Files.write(jar, new byte[0]);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream old = System.err;
        System.setErr(new PrintStream(err, true, "UTF-8"));
        CodePage.testCharset = Charset.forName("windows-1252");
        try {
            assertEquals(2, Main.run(options("agent", jar.toString(), "app", "x", "scenarios", "s")));
            assertEquals(2, Main.run(options("agent", jar.toString(), "suite", "none.json")));
        } finally {
            CodePage.testCharset = null;
            System.setErr(old);
        }
        String text = new String(err.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(text, text.contains("run: the code page windows-1252 of this PC cannot carry the character U+11F in the path of the agent jar: "
                + jar.toAbsolutePath() + ". Put smoker-agent.jar in a folder with an ASCII path."));
    }

    @Test
    public void theAppCommandWarningComesBeforeTheCommandLine() throws Exception {
        Charset old = CodePage.testCharset;
        CodePage.testCharset = Charset.forName("windows-1252");
        try {
            List<String> lines = AppLaunch.startLines("java -jar C:\\\u00c7a\u011fr\u0131\\app.jar {agent}", Paths.get("a.jar"),
                    Paths.get("c.cfg"), CodePage.testCharset);
            assertTrue(lines.get(0), lines.get(0).startsWith("warning: app: the code page windows-1252 "));
            assertTrue(lines.get(lines.size() - 1).startsWith("   $ "));
            assertEquals(2, lines.size());
            for (String l : lines) assertFalse(l, l.contains("-javaagent") && l.startsWith("warning"));
        } finally {
            CodePage.testCharset = old;
        }
    }

    private Path homeSession() throws Exception {
        Path s = tmp.getRoot().toPath().resolve("home-session");
        SessionFile.write(s, "app", null, 1, null);
        return s;
    }

    @Test
    public void anOptionThatIsNotAPathGivesTheTextAndExitCode2() throws Exception {
        org.junit.Assume.assumeTrue(System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows"));
        assertEquals(2, Main.run(options("session", homeSession().toString(), "agent", "a.jar", "home", "C:\\a?b")));
        assertTrue(err(), err().contains("run: --home is not a path: C:\\a?b"));
        assertTrue(err(), err().contains("Go to the folder and give a relative path"));
        assertFalse(err(), err().contains("Exception"));
    }

    @Test
    public void anOptionThatIsNotAPathHasNoHintOffWindows() throws Exception {
        org.junit.Assume.assumeFalse(System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows"));
        assertEquals(2, Main.run(options("session", homeSession().toString(), "agent", "a.jar", "home", "a\u0000b?")));
        assertTrue(err(), err().contains("run: --home is not a path: "));
        assertFalse(err(), err().contains("Go to the folder"));
        assertFalse(err(), err().contains("Exception"));
    }

    @Test
    public void aSessionThatIsNotAPathGivesTheTextOfT3ForRunAndLint() throws Exception {
        assertEquals(2, RunSuiteCommand.runSession(options("session", "a\u0000b", "agent", "a.jar")));
        assertTrue(err(), err().contains("run: --session is not a path: a?b"));
        err.reset();
        assertEquals(2, LintCommand.run(options("session", "a\u0000b")));
        assertTrue(err(), err().contains("lint: --session is not a path: a?b"));
        assertFalse(err(), err().contains("Nul character"));
    }
}
