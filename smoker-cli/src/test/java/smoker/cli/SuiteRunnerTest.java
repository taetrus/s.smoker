package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.model.JobResult;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.proc.Processes;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code run --suite} (WP-05, F-03, F-04, R-36, R-37). */
public class SuiteRunnerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** F-60: the delete of an old result folder removes a junction as an entry; its target stays (Windows only). */
    @Test
    public void deleteTreeRemovesAJunctionAndKeepsItsTarget() throws Exception {
        SuiteRunner.deleteTree(tmp.getRoot().toPath().resolve("missing")); // a missing folder gives no error
        Path dir = tmp.newFolder("old-result").toPath();
        Path outside = tmp.newFolder("junction-outside").toPath();
        Files.write(outside.resolve("keep.txt"), new byte[] {1});
        Files.write(dir.resolve("result.json"), new byte[] {2});
        SessionRunsTest.junction(dir.resolve("j"), outside);
        SuiteRunner.deleteTree(dir);
        assertFalse(Files.exists(dir, java.nio.file.LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.exists(outside.resolve("keep.txt")));
    }

    private static String q(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private Path file(String rel, String content) throws Exception {
        Path f = tmp.getRoot().toPath().resolve(rel);
        Files.createDirectories(f.getParent());
        Files.write(f, content.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private static RunResult result(RunResult.Status s) {
        RunResult r = new RunResult();
        r.status = s;
        return r;
    }

    private static Scenario scenario(long startupMs, long stepMs, int steps) {
        Scenario sc = new Scenario();
        sc.startupTimeoutMs = startupMs;
        sc.stepTimeoutMs = stepMs;
        for (int i = 0; i < steps; i++) sc.steps.add(new smoker.core.model.Step());
        return sc;
    }

    // ---- limits and exit code ------------------------------------------------------------------

    @Test
    public void limitOfFirstAndLaterScenario() throws Exception {
        Path sc = file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        Path reset = file("reset.json", "{\"schemaVersion\": 2, \"name\": \"reset\", \"steps\": []}");
        Path suiteFile = file("suite.json", "{\"app\": \"x\", \"resetScenario\": \"reset.json\","
                + " \"reset\": [{\"command\": \"x\", \"timeoutS\": 30}, {\"command\": \"y\", \"timeoutS\": 5}],"
                + " \"scenarios\": [\"a.json\"]}");
        SuiteFile suite = SuiteFile.read(suiteFile);
        Scenario s = scenario(1000, 2000, 3);
        long budget = RunScenariosCommand.budgetMs(s);
        assertEquals(budget + 3 * 7000, SuiteRunner.limitMs(s, true, suite, 7000, null));
        long resetBudget = RunScenariosCommand.budgetMs(suite.parsedReset) - suite.parsedReset.startupTimeoutMs;
        assertEquals(budget - 1000 + 35_000 + resetBudget + 3 * 7000, SuiteRunner.limitMs(s, false, suite, 7000, null));
    }

    @Test
    public void limitWithTimeoutOption() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        SuiteFile suite = SuiteFile.read(file("suite.json", "{\"app\": \"x\", \"scenarios\": [\"a.json\"]}"));
        Scenario s = scenario(1000, 2000, 3);
        assertEquals(20_000 + 3 * 7000, SuiteRunner.limitMs(s, true, suite, 7000, 20L));
        assertEquals(20_000 + 3 * 7000, SuiteRunner.limitMs(s, false, suite, 7000, 20L));
    }

    @Test
    public void exitCodeRules() {
        List<RunResult> pass = Arrays.asList(result(RunResult.Status.PASS));
        assertEquals(0, SuiteRunner.exitCode(false, pass, false));
        assertEquals(2, SuiteRunner.exitCode(true, pass, false));
        assertEquals(1, SuiteRunner.exitCode(false, Arrays.asList(result(RunResult.Status.PASS),
                result(RunResult.Status.FAIL)), false));
        assertEquals(2, SuiteRunner.exitCode(true, Arrays.asList(result(RunResult.Status.FAIL)), false));
        List<RunResult> noGolden = Arrays.asList(result(RunResult.Status.NO_GOLDEN));
        assertEquals(0, SuiteRunner.exitCode(false, noGolden, false));
        assertEquals(1, SuiteRunner.exitCode(false, noGolden, true));
    }

    // ---- waitForPort ---------------------------------------------------------------------------

    @Test
    public void waitForPortSeesAListener() throws Exception {
        ServerSocket server = new ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"));
        try {
            assertTrue(SuiteRunner.waitForPort(server.getLocalPort(), 5000, null));
        } finally {
            server.close();
        }
    }

    @Test
    public void waitForPortGivesUpAtTheLimit() throws Exception {
        ServerSocket probe = new ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"));
        int port = probe.getLocalPort();
        probe.close();
        long t0 = System.currentTimeMillis();
        assertFalse(SuiteRunner.waitForPort(port, 600, null));
        assertTrue(System.currentTimeMillis() - t0 < 3000);
    }

    @Test
    public void waitForPortStopsWhenTheProcessEnds() throws Exception {
        Path log = tmp.getRoot().toPath().resolve("fake.log");
        Process p = Processes.start(Processes.split(FakeCommand.line("exit", "0")), null, log);
        long t0 = System.currentTimeMillis();
        try {
            assertFalse(SuiteRunner.waitForPort(1, 60_000, p));
            assertTrue(System.currentTimeMillis() - t0 < 2000 + 2000);
        } finally {
            Processes.stopTree(p);
        }
    }

    // ---- Main and run() ------------------------------------------------------------------------

    @Test
    public void suiteOptionRefusesOtherOptions() throws Exception {
        PrintStream old = System.err;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setErr(new PrintStream(buf, true, "UTF-8"));
        int code;
        try {
            Map<String, String> o = new LinkedHashMap<String, String>();
            o.put("suite", "s.json");
            o.put("log", "a.log");
            code = Main.run(o);
        } finally {
            System.setErr(old);
        }
        assertEquals(2, code);
        assertTrue(buf.toString("UTF-8"), buf.toString("UTF-8")
                .contains("run: --log is not permitted with --suite; put it in the suite file"));
    }

    @Test
    public void onlyWithSuiteNamesTheSessionOption() throws Exception {
        PrintStream old = System.err;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setErr(new PrintStream(buf, true, "UTF-8"));
        int code;
        try {
            Map<String, String> o = new LinkedHashMap<String, String>();
            o.put("suite", "s.json");
            o.put("only", "a");
            code = Main.run(o);
        } finally {
            System.setErr(old);
        }
        assertEquals(2, code);
        String err = buf.toString("UTF-8");
        assertTrue(err, err.contains("run: --only needs --session"));
        assertFalse(err, err.contains("put it in the suite file"));
    }

    @Test
    public void beforeFailureSkipsTheScenariosAndRunsAfter() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        Path marker = tmp.getRoot().toPath().resolve("after.marker");
        Path suiteFile = file("suite.json", "{\"app\": \"x\","
                + " \"before\": [{\"command\": " + q(FakeCommand.line("exit", "1")) + "}],"
                + " \"after\": [{\"command\": " + q(FakeCommand.line("touch", marker.toString())) + "}],"
                + " \"scenarios\": [\"a.json\"]}");
        Path out = tmp.getRoot().toPath().resolve("out");
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"),
                out, false, null, null);
        assertEquals(2, runner.run());
        assertFalse(Files.exists(out.resolve("agent-1.cfg")));
        assertTrue(Files.exists(marker));
        assertTrue(Files.exists(out.resolve("before-1.log")));
        assertTrue(Files.exists(out.resolve("suite-result.json")));
        assertTrue(Files.exists(out.resolve("report.html")));
    }

    @Test
    public void afterRunsOnceAndOtherAfterCommandsRunWhenOneFails() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        Path marker = tmp.getRoot().toPath().resolve("after.marker");
        List<String> after = new ArrayList<String>();
        after.add("{\"command\": " + q(FakeCommand.line("exit", "3")) + "}");
        after.add("{\"command\": " + q(FakeCommand.line("touch", marker.toString())) + "}");
        Path suiteFile = file("suite.json", "{\"app\": \"x\","
                + " \"before\": [{\"command\": " + q(FakeCommand.line("exit", "1")) + "}],"
                + " \"after\": [" + after.get(0) + "," + after.get(1) + "],"
                + " \"scenarios\": [\"a.json\"]}");
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"),
                tmp.getRoot().toPath().resolve("out"), false, null, null);
        assertEquals(2, runner.run());
        assertTrue(Files.exists(marker));
        assertEquals(1, runner.cleanupCount());
    }

    @Test
    public void labelGoesToTheConfigurationAndTheJobResult() throws Exception {
        Path suiteFile = suiteWithApp(FakeCommand.line("exit", "0"), "");
        Path out = tmp.getRoot().toPath().resolve("out");
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"),
                out, false, null, "a");
        assertEquals("a", runner.agentConfig(Arrays.asList("a")).get("label"));
        runner.run();
        smoker.core.model.JobResult j = smoker.core.io.Json.read(out.resolve("job-result.json"),
                smoker.core.model.JobResult.class);
        assertEquals("a", j.label);
        assertEquals("a", j.scenarios.get(0).key);
    }

    /** One entry for each suite name, also after a second attempt in {@code <name>.shared} (final review m-10). */
    @Test
    public void jobResultHasOneEntryForEachNameAfterASecondAttempt() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        file("b.json", "{\"schemaVersion\": 2, \"name\": \"b\", \"steps\": []}");
        Path suiteFile = file("suite.json", "{\"app\": " + q(FakeCommand.line("results") + " {agent}")
                + ", \"scenarios\": [\"a.json\", \"b.json\"]}");
        Path out = tmp.getRoot().toPath().resolve("out");
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"),
                out, false, null, null);
        assertEquals(0, runner.run());
        assertTrue(Files.exists(out.resolve("b.shared").resolve("run-result.json")));
        smoker.core.model.JobResult j = smoker.core.io.Json.read(out.resolve("job-result.json"),
                smoker.core.model.JobResult.class);
        assertEquals(2, j.scenarios.size());
        assertEquals("a", j.scenarios.get(0).key);
        assertEquals("b", j.scenarios.get(1).key);
        assertEquals("Scenario b", j.scenarios.get(1).name);
        assertEquals(RunResult.Status.PASS, j.scenarios.get(1).status);
        assertEquals("failed in a shared JVM, passed in a new JVM", j.scenarios.get(1).note);
        assertEquals("a", j.scenarios.get(0).dir);
        // the verdict is the pass of the new JVM; b.shared holds the failed first attempt
        assertEquals("b", j.scenarios.get(1).dir);
    }

    // ---- F-38: a skipped scenario ----------------------------------------------------------------

    @Test
    public void aSkippedScenarioIsNotLaunched() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        file("b.json", "{\"schemaVersion\": 2, \"name\": \"b\", \"skip\": true, \"skipReason\": \"known failure\", \"steps\": []}");
        Path suiteFile = file("suite.json", "{\"app\": " + q(FakeCommand.line("results") + " {agent}")
                + ", \"scenarios\": [\"a.json\", \"b.json\"]}");
        Path out = tmp.getRoot().toPath().resolve("out");
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int code;
        System.setOut(new PrintStream(buf, true, "UTF-8"));
        try {
            code = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null).run();
        } finally {
            System.setOut(old);
        }
        assertEquals(0, code);
        Map<String, String> cfg = smoker.core.io.ConfigFile.read(out.resolve("agent-1.cfg"));
        assertTrue(cfg.get("scenario.1").endsWith("a.json"));
        assertFalse(cfg.containsKey("scenario.2"));
        assertFalse(Files.exists(out.resolve("agent-2.cfg")));
        RunResult b = Json.read(out.resolve("b").resolve("run-result.json"), RunResult.class);
        assertEquals(RunResult.Status.SKIPPED, b.status);
        assertEquals("known failure", b.skipReason);
        assertTrue(b.steps.isEmpty());
        JobResult j = Json.read(out.resolve("job-result.json"), JobResult.class);
        assertEquals(RunResult.Status.SKIPPED, j.scenarios.get(1).status);
        assertEquals("known failure", j.scenarios.get(1).skipReason);
        assertEquals(Integer.valueOf(1), j.skipped);
        String text = buf.toString("UTF-8");
        assertTrue(text, text.contains("scenario 'b' SKIPPED (known failure)"));
    }

    @Test
    public void onlyRunsTheNamedScenariosInSuiteOrder() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        file("b.json", "{\"schemaVersion\": 2, \"name\": \"b\", \"steps\": []}");
        file("c.json", "{\"schemaVersion\": 2, \"name\": \"c\", \"steps\": []}");
        Path suiteFile = file("suite.json", "{\"app\": " + q(FakeCommand.line("results") + " {agent}")
                + ", \"scenarios\": [\"a.json\", \"b.json\", \"c.json\"]}");
        Path out = tmp.getRoot().toPath().resolve("out");
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null);
        runner.only(Arrays.asList("c", "a"));
        runner.run();
        Map<String, String> cfg = smoker.core.io.ConfigFile.read(out.resolve("agent-1.cfg"));
        assertTrue(cfg.get("scenario.1").endsWith("a.json"));
        assertTrue(cfg.get("scenario.2").endsWith("c.json"));
        assertFalse(cfg.containsKey("scenario.3"));
        JobResult j = Json.read(out.resolve("job-result.json"), JobResult.class);
        assertEquals(Arrays.asList("c", "a"), j.only);
        assertEquals(2, j.scenarios.size());
        assertEquals("a", j.scenarios.get(0).key);
        assertEquals("c", j.scenarios.get(1).key);
        assertFalse(Files.exists(out.resolve("b")));
    }

    @Test
    public void onlyRunsASkippedScenario() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"skip\": true, \"steps\": []}");
        file("b.json", "{\"schemaVersion\": 2, \"name\": \"b\", \"skip\": true, \"steps\": []}");
        Path suiteFile = file("suite.json", "{\"app\": " + q(FakeCommand.line("results") + " {agent}")
                + ", \"scenarios\": [\"a.json\", \"b.json\"]}");
        Path out = tmp.getRoot().toPath().resolve("out");
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null);
        runner.only(Arrays.asList("a"));
        runner.run();
        Map<String, String> cfg = smoker.core.io.ConfigFile.read(out.resolve("agent-1.cfg"));
        assertTrue(cfg.get("scenario.1").endsWith("a.json"));
        assertFalse(cfg.containsKey("scenario.2"));
        JobResult j = Json.read(out.resolve("job-result.json"), JobResult.class);
        assertEquals(1, j.scenarios.size());
        assertTrue(j.scenarios.get(0).status != RunResult.Status.SKIPPED);
    }

    @Test
    public void allSkippedStartsNoApplicationAndRunsBeforeAndAfter() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"skip\": true, \"steps\": []}");
        Path before = tmp.getRoot().toPath().resolve("before.marker");
        Path after = tmp.getRoot().toPath().resolve("after.marker");
        Path suiteFile = file("suite.json", "{\"app\": " + q(FakeCommand.line("results") + " {agent}")
                + ", \"before\": [{\"command\": " + q(FakeCommand.line("touch", before.toString())) + "}]"
                + ", \"after\": [{\"command\": " + q(FakeCommand.line("touch", after.toString())) + "}]"
                + ", \"scenarios\": [\"a.json\"]}");
        Path out = tmp.getRoot().toPath().resolve("out");
        int code = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null).run();
        assertEquals(0, code);
        assertFalse(Files.exists(out.resolve("agent-1.cfg")));
        assertTrue(Files.exists(before));
        assertTrue(Files.exists(after));
        assertEquals(RunResult.Status.SKIPPED, Json.read(out.resolve("a").resolve("run-result.json"), RunResult.class).status);
    }

    @Test
    public void exitCodeIgnoresSkipped() {
        assertEquals(0, SuiteRunner.exitCode(false, Arrays.asList(result(RunResult.Status.PASS), result(RunResult.Status.SKIPPED)), false));
        assertEquals(0, SuiteRunner.exitCode(false, Arrays.asList(result(RunResult.Status.SKIPPED)), true));
    }

    private Path suiteWithApp(String appArgs, String extra) throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        return file("suite.json", "{\"app\": " + q(appArgs + " {agent}") + ", " + extra + " \"scenarios\": [\"a.json\"]}");
    }

    @Test
    public void applicationThatNeverWritesAResultGivesUpAfterThreeStarts() throws Exception {
        Path marker = tmp.getRoot().toPath().resolve("reset.marker");
        Path suiteFile = suiteWithApp(FakeCommand.line("exit", "0"),
                "\"reset\": [{\"command\": " + q(FakeCommand.line("touch", marker.toString())) + "}],");
        Path out = tmp.getRoot().toPath().resolve("out");
        int code = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null).run();
        assertEquals(1, code);
        String json = new String(Files.readAllBytes(out.resolve("suite-result.json")), StandardCharsets.UTF_8);
        assertTrue(json, json.contains("\"applicationStarts\": 3"));
        assertTrue(json, json.contains("(application start)"));
        smoker.core.model.JobResult j = smoker.core.io.Json.read(out.resolve("job-result.json"),
                smoker.core.model.JobResult.class);
        assertEquals(2, j.scenarios.size());
        assertEquals("a", j.scenarios.get(0).key);
        assertEquals("(application start)", j.scenarios.get(1).key);
        assertEquals(RunResult.Status.ERROR, j.scenarios.get(1).status);
        assertEquals(Files.isDirectory(out.resolve("a")) ? "a" : null, j.scenarios.get(0).dir);
        assertNull(j.scenarios.get(1).dir);
        String report = new String(Files.readAllBytes(out.resolve("report.html")), StandardCharsets.UTF_8);
        assertTrue(report, report.contains("not run: the application did not start 3 times"));
        assertTrue(Files.exists(out.resolve("agent-3.cfg")));
        assertTrue(Files.exists(out.resolve("reset-2-1.log")));
        assertTrue(Files.exists(marker));
        String cfg = new String(Files.readAllBytes(out.resolve("agent-1.cfg")), StandardCharsets.UTF_8);
        assertTrue(cfg, cfg.contains("mode=play"));
        assertTrue(cfg, cfg.contains("scenario.1="));
        assertTrue(cfg, cfg.contains("resetCommand.1="));
        assertTrue(cfg, cfg.contains("aliveFile="));
    }

    @Test
    public void applicationThatHangsIsStoppedAtTheLimit() throws Exception {
        Path suiteFile = suiteWithApp(FakeCommand.line("sleep", "60000"),
                "\"agentConfig\": {\"stopTimeoutMs\": 0},");
        Path out = tmp.getRoot().toPath().resolve("out");
        long t0 = System.currentTimeMillis();
        int code = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, 1L, null).run();
        assertEquals(1, code);
        assertTrue(System.currentTimeMillis() - t0 < 30_000);
        String json = new String(Files.readAllBytes(out.resolve("suite-result.json")), StandardCharsets.UTF_8);
        assertTrue(json, json.contains("\"applicationStarts\": 3"));
    }

    @Test
    public void hookBetweenLaunchesStartsNoNewApplication() throws Exception {
        Path suiteFile = suiteWithApp(FakeCommand.line("exit", "0"), "");
        Path out = tmp.getRoot().toPath().resolve("out");
        final SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile),
                tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null);
        runner.betweenLaunches = new Runnable() {
            @Override
            public void run() {
                runner.cleanup(); // the body of the shutdown hook
            }
        };
        int code = runner.run();
        assertEquals(1, code);
        assertTrue(Files.exists(out.resolve("agent-1.cfg")));
        assertFalse(Files.exists(out.resolve("agent-2.cfg")));
        assertEquals(1, runner.cleanupCount());
        String report = new String(Files.readAllBytes(out.resolve("report.html")), StandardCharsets.UTF_8);
        assertTrue(report, report.contains("not run: the CLI was stopped"));
    }

    @Test
    public void secondCleanupWaitsForTheFirst() throws Exception {
        Path marker = tmp.getRoot().toPath().resolve("slow.marker");
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        Path suiteFile = file("suite.json", "{\"app\": \"x\","
                + " \"after\": [{\"command\": " + q(FakeCommand.line("sleeptouch", "1000", marker.toString())) + "}],"
                + " \"scenarios\": [\"a.json\"]}");
        final SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile),
                tmp.getRoot().toPath().resolve("agent.jar"), tmp.getRoot().toPath().resolve("out"), false, null, null);
        Files.createDirectories(tmp.getRoot().toPath().resolve("out"));
        Thread first = new Thread(new Runnable() {
            @Override
            public void run() {
                runner.cleanup();
            }
        });
        first.start();
        long end = System.currentTimeMillis() + 10_000;
        while (runner.cleanupCount() == 0 && System.currentTimeMillis() < end) Thread.sleep(10);
        runner.cleanup();
        assertTrue(Files.exists(marker));
        first.join();
        assertEquals(1, runner.cleanupCount());
    }

    private SuiteResult resultOf(Path out) throws Exception {
        return smoker.core.io.Json.read(out.resolve("suite-result.json"), SuiteResult.class);
    }

    @Test
    public void wrongExecutableGivesExitCode2AndTheReports() throws Exception {
        Path missing = tmp.getRoot().toPath().resolve("no-such-dir").resolve("no-such-program");
        Path suiteFile = suiteWithApp(missing.toString(), "");
        Path out = tmp.getRoot().toPath().resolve("out");
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null);
        assertEquals(2, runner.run());
        SuiteResult sr = resultOf(out);
        assertEquals(1, sr.scenarios.size());
        assertEquals(RunResult.Status.ERROR, sr.scenarios.get(0).status);
        assertEquals(1, sr.commandErrors.size());
        assertTrue(sr.commandErrors.get(0), sr.commandErrors.get(0).contains("no-such-program"));
        assertTrue(Files.exists(out.resolve("junit.xml")));
        assertTrue(Files.exists(out.resolve("report.html")));
        assertEquals(1, runner.cleanupCount());
    }

    @Test
    public void reportWriteFailureGivesExitCode2WithoutAnException() throws Exception {
        Path suiteFile = suiteWithApp(FakeCommand.line("exit", "0"), "");
        Path out = tmp.getRoot().toPath().resolve("out");
        Files.createDirectories(out.resolve("report.html")); // the HTML write fails
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null);
        assertEquals(2, runner.run());
        assertEquals(1, runner.cleanupCount());
    }

    @Test
    public void outputFolderThatCannotBeMadeGivesExitCode2() throws Exception {
        Path suiteFile = suiteWithApp(FakeCommand.line("exit", "0"), "");
        Path out = file("blocker", "x"); // a file, not a folder
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null);
        assertEquals(2, runner.run());
        assertEquals(1, runner.cleanupCount());
    }

    @Test
    public void backgroundProcessThatEndsAfterTheAfterCommandIsNotStopped() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        // The background process (4 s) ends 2 to 3 s after the 'after' command ran, inside the 5 s wait; stopTree reports "no tree" (Java 8).
        Path suiteFile = file("suite.json", "{\"app\": \"x\","
                + " \"before\": [{\"command\": " + q(FakeCommand.line("sleep", "4000")) + ", \"background\": true},"
                + " {\"command\": " + q(FakeCommand.line("exit", "1")) + "}],"
                + " \"after\": [{\"command\": " + q(FakeCommand.line("exit", "0")) + "}],"
                + " \"scenarios\": [\"a.json\"]}");
        Path out = tmp.getRoot().toPath().resolve("out");
        SuiteRunner runner = new SuiteRunner(SuiteFile.read(suiteFile), tmp.getRoot().toPath().resolve("agent.jar"), out, false, null, null);
        final AtomicInteger stops = new AtomicInteger();
        runner.stopper = new SuiteRunner.Stopper() {
            @Override
            public boolean stopTree(Process p) {
                stops.incrementAndGet();
                p.destroyForcibly();
                return false;
            }
        };
        assertEquals(2, runner.run()); // the failed before command
        assertEquals(0, stops.get());
        SuiteResult sr = resultOf(out);
        assertEquals(1, sr.commandErrors.size()); // only the before command; no "cannot stop child processes"
        assertTrue(sr.commandErrors.get(0), sr.commandErrors.get(0).startsWith("before[2]"));
    }

    // ---- WP-11: stop request and progress file of a session run (R-55, R-56) --------------------

    private static final String BY_USER = "run stopped by the user";
    private static final String BY_FORCE = "run stopped by the user; the application did not end and was stopped with force";
    private static final String NOT_RUN = "not run: the run was stopped";
    private static final String NO_RETRY = "failed in a shared JVM; not run again: the run was stopped";

    private Path out() throws Exception {
        Path out = tmp.getRoot().toPath().resolve("out");
        Files.createDirectories(out);
        return out;
    }

    private Path stopFile() throws Exception {
        return out().resolve(SessionRuns.STOP);
    }

    private Path progressFile() throws Exception {
        return out().resolve(SessionRuns.PROGRESS);
    }

    private Path marker(String name) {
        return tmp.getRoot().toPath().resolve(name + ".marker");
    }

    private static void touch(Path f) throws Exception {
        Files.write(f, new byte[0]);
    }

    /** A command list of a suite file. */
    private static String commands(String field, String... lines) {
        StringBuilder sb = new StringBuilder("\"" + field + "\": [");
        for (int i = 0; i < lines.length; i++) sb.append(i == 0 ? "" : ", ").append("{\"command\": ").append(q(lines[i])).append("}");
        return sb.append("],").toString();
    }

    /** A runner of scenarios with {@code stepTimeoutMs} 200, or a minute when {@code timeoutS} is given. {@code app}: tokens of FakeCommand. */
    private SuiteRunner runner(String app, String extra, Long timeoutS, String... names) throws Exception {
        StringBuilder list = new StringBuilder();
        for (String n : names) {
            file(n + ".json", "{\"schemaVersion\": 2, \"name\": \"" + n + "\", \"stepTimeoutMs\": " + (timeoutS == null ? 200 : 60000)
                    + ", \"steps\": []}");
            list.append(list.length() == 0 ? "" : ", ").append(q(n + ".json"));
        }
        List<String> args = new ArrayList<String>();
        args.add("play");
        args.addAll(Arrays.asList(app.split(" ")));
        Path suite = file("suite.json", "{\"app\": " + q(FakeCommand.line(args.toArray(new String[0])) + " {agent}") + ", " + extra
                + " \"scenarios\": [" + list + "]}");
        return new SuiteRunner(SuiteFile.read(suite), tmp.getRoot().toPath().resolve("agent.jar"), out(), false, timeoutS, null);
    }

    /** As {@link #runner}, for a session run. The stopper of the test counts its calls in {@link #stops}. */
    private SuiteRunner sessionRunner(String app, String extra, Long timeoutS, String... names) throws Exception {
        SuiteRunner r = runner(app, extra, timeoutS, names);
        r.sessionRun(stopFile(), progressFile());
        r.stopper = new SuiteRunner.Stopper() {
            @Override
            public boolean stopTree(Process p) {
                stops.incrementAndGet();
                stoppedAt = System.currentTimeMillis();
                aliveAtStop = p.isAlive();
                return Processes.stopTree(p);
            }
        };
        return r;
    }

    private final AtomicInteger stops = new AtomicInteger();
    private volatile long stoppedAt;
    private volatile boolean aliveAtStop;

    private static void requestBetweenLaunches(SuiteRunner r, final Path stop) {
        r.betweenLaunches = new Runnable() {
            @Override
            public void run() {
                try {
                    touch(stop);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        };
    }

    private JobResult job() throws Exception {
        return Json.read(out().resolve(JobResult.FILE), JobResult.class);
    }

    private static void assertEntry(JobResult.Scenario s, String key, RunResult.Status status, String error, Boolean stopped) {
        assertEquals(key, s.key);
        assertEquals(status, s.status);
        assertEquals(error, s.error);
        assertEquals(stopped, s.stopped);
    }

    @Test
    public void theAgentConfigurationOfASessionRunHasTheStopFile() throws Exception {
        SuiteRunner r = runner("pass:a", "", null, "a");
        assertFalse(r.agentConfig(Arrays.asList("a")).containsKey("stopFile"));
        r.sessionRun(stopFile(), progressFile());
        assertEquals(stopFile().toAbsolutePath().toString(), r.agentConfig(Arrays.asList("a")).get("stopFile"));
    }

    @Test
    public void aStopRequestWaitsForTheApplicationToEnd() throws Exception {
        SuiteRunner r = sessionRunner("pass:a begin:b request await stopped:b exit:1",
                commands("after", FakeCommand.line("touch", marker("after").toString())), null, "a", "b", "c");
        assertEquals(1, r.run());
        assertEquals(0, stops.get());
        JobResult j = job();
        assertEquals(Boolean.TRUE, j.stopped);
        assertEquals(3, j.scenarios.size());
        assertEntry(j.scenarios.get(0), "a", RunResult.Status.PASS, null, null);
        assertEntry(j.scenarios.get(1), "b", RunResult.Status.ERROR, BY_USER, Boolean.TRUE);
        assertEquals(2, j.scenarios.get(1).steps.size());
        assertEquals("s001", j.scenarios.get(1).steps.get(1).id);
        assertEquals("b", j.scenarios.get(1).dir);
        assertNull(j.scenarios.get(1).note);
        assertEntry(j.scenarios.get(2), "c", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
        assertNull(j.scenarios.get(2).dir);
        assertTrue(Files.exists(marker("after")));
        SuiteResult sr = resultOf(out());
        assertEquals(1, sr.applicationStarts);
        assertEquals(1, sr.scenarios.get(1).attempts);
        assertEquals(0, sr.scenarios.get(2).attempts);
        assertFalse(Files.exists(out().resolve("b.shared")));
        String json = new String(Files.readAllBytes(out().resolve(JobResult.FILE)), StandardCharsets.UTF_8);
        assertEquals(json, 3, json.split("\"stopped\": true", -1).length - 1);
        assertEquals(json, 3, json.split("\"stopped\"", -1).length - 1);
        String junit = new String(Files.readAllBytes(out().resolve("junit.xml")), StandardCharsets.UTF_8);
        assertTrue(junit, junit.contains(NOT_RUN));
        String report = new String(Files.readAllBytes(out().resolve("report.html")), StandardCharsets.UTF_8);
        assertTrue(report, report.contains(BY_USER));
    }

    @Test
    public void stopLimitOfFirstAndLaterScenario() throws Exception {
        file("a.json", "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}");
        file("reset.json", "{\"schemaVersion\": 2, \"name\": \"reset\", \"stepTimeoutMs\": 4000, \"steps\": []}");
        SuiteFile suite = SuiteFile.read(file("suite.json", "{\"app\": \"x\", \"resetScenario\": \"reset.json\","
                + " \"reset\": [{\"command\": \"x\", \"timeoutS\": 30}, {\"command\": \"y\", \"timeoutS\": 5}],"
                + " \"scenarios\": [\"a.json\"]}"));
        Scenario s = scenario(1000, 2000, 3);
        assertEquals(2000 + 3 * 7000, SuiteRunner.stopLimitMs(s, true, suite, 7000));
        assertEquals(2000 + 3 * 7000 + 35_000 + 4000, SuiteRunner.stopLimitMs(s, false, suite, 7000));
    }

    @Test
    public void anApplicationThatDoesNotEndAfterAStopGetsTheForce() throws Exception {
        SuiteRunner r = sessionRunner("begin:a request hang", "\"agentConfig\": {\"stopTimeoutMs\": 100},", null, "a", "b");
        assertEquals(1, r.run());
        assertEquals(1, stops.get());
        assertTrue(aliveAtStop);
        long waited = stoppedAt - Files.getLastModifiedTime(stopFile()).toMillis();
        assertTrue("force after " + waited + " ms", waited >= 500 && waited < 20_000);
        JobResult j = job();
        assertEquals(Boolean.TRUE, j.stopped);
        assertEntry(j.scenarios.get(0), "a", RunResult.Status.ERROR, BY_FORCE, Boolean.TRUE);
        assertEquals(2, j.scenarios.get(0).steps.size());
        assertEntry(j.scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
        assertEquals(1, resultOf(out()).applicationStarts);
    }

    /** The agent ended the scenario, but the application stays alive. */
    @Test
    public void anApplicationThatStaysAfterTheStopOfItsScenarioGetsTheForce() throws Exception {
        SuiteRunner r = sessionRunner("begin:a request stopped:a hang", "\"agentConfig\": {\"stopTimeoutMs\": 100},", null, "a", "b");
        assertEquals(1, r.run());
        assertEquals(1, stops.get());
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.ERROR, BY_FORCE, Boolean.TRUE);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    /** The limits of the scenario that does not run (reset command of 300 s) do not count. The runner sees the result with the request. */
    @Test
    public void theNextScenarioDoesNotExtendTheForceLimit() throws Exception {
        forceIsNotExtended("begin:a request stopped:a hang");
    }

    /** As above, but the runner sees the request first and the result of the scenario later. */
    @Test
    public void theNextScenarioDoesNotExtendAForceLimitThatRuns() throws Exception {
        forceIsNotExtended("begin:a request pause:1500 stopped:a hang");
    }

    /** The limit is 200 ms and 3 times 1000 ms. */
    private void forceIsNotExtended(String app) throws Exception {
        final SuiteRunner r = sessionRunner(app, "\"agentConfig\": {\"stopTimeoutMs\": 1000},"
                + " \"reset\": [{\"command\": " + q(FakeCommand.line("exit", "0")) + ", \"timeoutS\": 300}],", null, "a", "b");
        Thread limit = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(30_000);
                } catch (InterruptedException e) {
                    return; // the run ended in time
                }
                r.cleanup(); // ends the application, so that a fault does not stop the test for minutes
            }
        });
        limit.start();
        try {
            assertEquals(1, r.run());
        } finally {
            limit.interrupt();
            limit.join(10_000);
        }
        assertEquals("the runner used the force", 1, stops.get());
        long waited = stoppedAt - Files.getLastModifiedTime(stopFile()).toMillis();
        assertTrue("force after " + waited + " ms", waited >= 3200 && waited < 20_000);
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.ERROR, BY_FORCE, Boolean.TRUE);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    @Test
    public void anApplicationThatStillStartsGetsTheForce() throws Exception {
        SuiteRunner r = sessionRunner("startup:a request hang", "\"agentConfig\": {\"stopTimeoutMs\": 100},", null, "a", "b");
        assertEquals(1, r.run());
        assertEquals(1, stops.get());
        assertEquals(2, job().scenarios.size()); // no entry "(application start)"
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.ERROR, BY_FORCE, Boolean.TRUE);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    @Test
    public void aStopBeforeTheFirstResultGivesNotRun() throws Exception {
        SuiteRunner r = sessionRunner("request hang", "\"agentConfig\": {\"stopTimeoutMs\": 100},", null, "a", "b");
        assertEquals(1, r.run());
        assertEquals(1, stops.get());
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
        assertEquals(1, resultOf(out()).applicationStarts);
    }

    /** The application ends after the request, but its scenario has no final result. */
    @Test
    public void aScenarioWithoutAFinalResultAfterAStopIsStopped() throws Exception {
        SuiteRunner r = sessionRunner("begin:a request exit:3", "", null, "a", "b");
        assertEquals(1, r.run());
        assertEquals(0, stops.get());
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.ERROR, BY_USER, Boolean.TRUE);
        assertEquals(2, job().scenarios.get(0).steps.size());
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    /** {@code --timeout} 20 gives the limit of 20.3 s, so that a slow start of the child does not count; the limit of the stop is more than a minute. */
    @Test
    public void theTimeLimitOfTheScenarioStillAppliesAfterAStop() throws Exception {
        SuiteRunner r = sessionRunner("begin:a request hang", "\"agentConfig\": {\"stopTimeoutMs\": 100},", 20L, "a", "b");
        long t0 = System.currentTimeMillis();
        assertEquals(1, r.run());
        assertTrue(System.currentTimeMillis() - t0 < 55_000);
        assertEquals(1, stops.get());
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.ERROR, BY_FORCE, Boolean.TRUE);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    @Test
    public void aStopRequestBeforeTheRunStartsNothing() throws Exception {
        touch(stopFile());
        SuiteRunner r = sessionRunner("pass:a", commands("before", FakeCommand.line("touch", marker("before").toString()))
                + commands("after", FakeCommand.line("touch", marker("after").toString())), null, "a");
        assertEquals(1, r.run());
        assertFalse(Files.exists(marker("before")));
        assertTrue(Files.exists(marker("after")));
        assertFalse(Files.exists(out().resolve("agent-1.cfg")));
        assertEquals(0, resultOf(out()).applicationStarts);
        assertEquals(Boolean.TRUE, job().stopped);
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
        assertFalse(Files.exists(progressFile()));
    }

    @Test
    public void aStopRequestBeforeAStartStartsNoApplication() throws Exception {
        SuiteRunner r = sessionRunner("fail:a exit:1 next pass:b exit:0", "", null, "a", "b");
        requestBetweenLaunches(r, stopFile());
        assertEquals(1, r.run());
        assertEquals(1, resultOf(out()).applicationStarts);
        assertFalse(Files.exists(out().resolve("agent-2.cfg")));
        assertEquals(Boolean.TRUE, job().stopped);
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.FAIL, null, null);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    @Test
    public void aStopRequestBetweenBeforeCommandsRunsNoMoreBeforeCommand() throws Exception {
        SuiteRunner r = sessionRunner("pass:a", commands("before", FakeCommand.line("touch", stopFile().toString()),
                FakeCommand.line("touch", marker("second").toString())), null, "a");
        assertEquals(1, r.run());
        assertTrue(Files.exists(out().resolve("before-1.log")));
        assertFalse(Files.exists(marker("second")));
        assertFalse(Files.exists(out().resolve("agent-1.cfg")));
        assertTrue(resultOf(out()).commandErrors.isEmpty());
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    @Test
    public void aBeforeCommandThatFailsInAStoppedRunGivesExitCode2() throws Exception {
        SuiteRunner r = sessionRunner("pass:a", commands("before", FakeCommand.line("touchexit", stopFile().toString(), "4")), null, "a");
        assertEquals(2, r.run());
        assertEquals(1, resultOf(out()).commandErrors.size());
        assertEquals(Boolean.TRUE, job().stopped);
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    @Test
    public void aStopRequestBetweenResetCommandsRunsNoMoreResetCommandAndNoApplication() throws Exception {
        SuiteRunner r = sessionRunner("fail:a exit:1 next pass:b exit:0", commands("reset", FakeCommand.line("touch", stopFile().toString()),
                FakeCommand.line("touch", marker("second").toString())), null, "a", "b");
        assertEquals(1, r.run());
        assertTrue(Files.exists(out().resolve("reset-1-1.log")));
        assertFalse(Files.exists(marker("second")));
        assertFalse(Files.exists(out().resolve("agent-2.cfg")));
        assertEquals(1, resultOf(out()).applicationStarts);
        assertTrue(resultOf(out()).commandErrors.isEmpty());
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    @Test
    public void aStopRequestGivesNoRetryInANewJvm() throws Exception {
        SuiteRunner r = sessionRunner("pass:a fail:b exit:1 next pass:b exit:0", "", null, "a", "b", "c");
        requestBetweenLaunches(r, stopFile());
        assertEquals(1, r.run());
        assertNoRetryOfB();
        assertEntry(job().scenarios.get(2), "c", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    /** The request comes while the application runs; b ends with a difference. Only the retry of b is left. */
    @Test
    public void aStopRequestInAFailedSharedScenarioGivesNoRetry() throws Exception {
        SuiteRunner r = sessionRunner("pass:a begin:b request fail:b exit:1 next pass:b exit:0", "", null, "a", "b");
        assertEquals(1, r.run());
        assertNoRetryOfB();
    }

    private void assertNoRetryOfB() throws Exception {
        assertEquals(1, resultOf(out()).applicationStarts);
        assertEquals(Boolean.TRUE, job().stopped);
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.PASS, null, null);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.FAIL, null, null);
        assertEquals(NO_RETRY, job().scenarios.get(1).note);
        assertEquals("b.shared", job().scenarios.get(1).dir);
    }

    @Test
    public void aStopRequestInARetryStopsTheRetry() throws Exception {
        SuiteRunner r = sessionRunner("pass:a fail:b exit:1 next begin:b request await stopped:b exit:1", "", null, "a", "b");
        assertEquals(1, r.run());
        assertEquals(2, resultOf(out()).applicationStarts);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, BY_USER, Boolean.TRUE);
        assertEquals("failed in a shared JVM; the run was stopped during the retry", job().scenarios.get(1).note);
        assertEquals("b", job().scenarios.get(1).dir);
    }

    @Test
    public void aRetryThatDidNotBeginKeepsTheSharedResult() throws Exception {
        SuiteRunner r = sessionRunner("pass:a fail:b exit:1 next request exit:1", "", null, "a", "b");
        assertEquals(1, r.run());
        assertEquals(2, resultOf(out()).applicationStarts);
        assertEquals(Boolean.TRUE, job().stopped);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.FAIL, null, null);
        assertEquals(NO_RETRY, job().scenarios.get(1).note);
        assertEquals("b.shared", job().scenarios.get(1).dir);
    }

    @Test
    public void aScenarioThatFinishesAfterTheRequestKeepsItsResult() throws Exception {
        SuiteRunner r = sessionRunner("begin:a request pass:a exit:1", "", null, "a", "b");
        assertEquals(1, r.run());
        assertEquals(Boolean.TRUE, job().stopped);
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.PASS, null, null);
        assertEntry(job().scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
    }

    @Test
    public void aStopInTheLastStepOfTheLastScenarioStopsNothing() throws Exception {
        SuiteRunner r = sessionRunner("begin:a request pass:a exit:0", "", null, "a");
        assertEquals(0, r.run());
        assertNull(job().stopped);
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.PASS, null, null);
    }

    @Test
    public void aStopAfterTheLastApplicationEndStopsNothing() throws Exception {
        SuiteRunner r = sessionRunner("pass:a exit:0", "", null, "a");
        requestBetweenLaunches(r, stopFile());
        assertEquals(0, r.run());
        assertTrue(Files.exists(stopFile()));
        assertNull(job().stopped);
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.PASS, null, null);
    }

    @Test
    public void theProgressFileHoldsTheVerdictsAfterEachStart() throws Exception {
        SuiteRunner r = sessionRunner("pass:a fail:b exit:1 next pass:b pass:c exit:0", "", null, "a", "b", "c");
        final List<JobResult> progress = readProgressBetweenLaunches(r);
        assertEquals(0, r.run());
        assertEquals(2, progress.size());
        JobResult first = progress.get(0);
        assertEquals(1, first.version);
        assertTrue(first.startedAt > 0);
        assertNull(first.stopped);
        assertEquals(1, first.scenarios.size()); // b waits for its retry, c did not run
        assertEntry(first.scenarios.get(0), "a", RunResult.Status.PASS, null, null);
        assertEquals("a", first.scenarios.get(0).dir);
        assertEquals("Scenario a", first.scenarios.get(0).name);
        assertEquals(2, first.scenarios.get(0).steps.size());
        assertEquals(3, progress.get(1).scenarios.size());
        assertEquals("failed in a shared JVM, passed in a new JVM", progress.get(1).scenarios.get(1).note);
    }

    private List<JobResult> readProgressBetweenLaunches(SuiteRunner r) throws Exception {
        final List<JobResult> progress = new ArrayList<JobResult>();
        final Path f = progressFile();
        r.betweenLaunches = new Runnable() {
            @Override
            public void run() {
                try {
                    progress.add(Json.read(f, JobResult.class));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        return progress;
    }

    @Test
    public void theProgressFileHoldsTheVerdictOfAKilledApplication() throws Exception {
        SuiteRunner r = sessionRunner("begin:a hang next pass:b exit:0", "\"agentConfig\": {\"stopTimeoutMs\": 100},", 20L, "a", "b");
        List<JobResult> progress = readProgressBetweenLaunches(r);
        assertEquals(1, r.run());
        assertEquals(1, stops.get());
        JobResult.Scenario a = progress.get(0).scenarios.get(0);
        assertEquals("a", a.key);
        assertEquals(RunResult.Status.HANG, a.status);
        assertTrue(a.error, a.error.startsWith("the application stopped during step s002; killed after "));
        assertNull(a.stopped);
    }

    @Test
    public void theProgressFileHoldsTheVerdictsOfAGiveUp() throws Exception {
        Path f = progressFile();
        SuiteRunner r = sessionRunner("fail:a exit:1", commands("reset", FakeCommand.line("exit", "1"))
                + commands("after", FakeCommand.line("waitfile", marker("started").toString(), marker("end").toString(), marker("ended").toString())),
                null, "a", "b");
        ProgressReader reader = new ProgressReader(marker("started"), f, marker("end"));
        reader.start();
        try {
            assertEquals(2, r.run());
        } finally {
            touch(marker("end"));
            reader.join(30_000);
        }
        assertFalse(reader.isAlive());
        assertNotNull(reader.progress);
        assertEquals(2, reader.progress.scenarios.size());
        assertEntry(reader.progress.scenarios.get(1), "b", RunResult.Status.ERROR, "not run: reset command failed", null);
    }

    /** Reads the progress file while an {@code after} command waits for {@code end}. */
    private static final class ProgressReader extends Thread {
        private final Path started;
        private final Path file;
        private final Path end;
        volatile JobResult progress;

        ProgressReader(Path started, Path file, Path end) {
            this.started = started;
            this.file = file;
            this.end = end;
        }

        @Override
        public void run() {
            try {
                long limit = System.currentTimeMillis() + 20_000;
                while (Files.notExists(started) && System.currentTimeMillis() < limit) Thread.sleep(20);
                progress = Json.read(file, JobResult.class);
                touch(end);
            } catch (Exception e) {
                // the field stays null: the test fails
            }
        }
    }

    @Test
    public void theProgressFileIsGoneAtTheEnd() throws Exception {
        SuiteRunner r = sessionRunner("pass:a exit:0", "", null, "a");
        List<JobResult> progress = readProgressBetweenLaunches(r);
        assertEquals(0, r.run());
        assertEquals(1, progress.size());
        assertTrue(Files.exists(out().resolve(JobResult.FILE)));
        assertFalse(Files.exists(progressFile()));
        assertFalse(Files.exists(out().resolve(SessionRuns.PROGRESS + ".tmp")));
    }

    /** An old file of a run that ended hard: a run with the same id replaces it before the first command (WP-14: by the first file). */
    @Test
    public void anOldProgressFileIsReplacedBeforeTheFirstCommand() throws Exception {
        Files.write(progressFile(), "{\"scenarios\": [{\"key\": \"old\"}]}".getBytes(StandardCharsets.UTF_8));
        final Path started = marker("started");
        final Path end = marker("end");
        final SuiteRunner r = sessionRunner("pass:a exit:0", commands("before",
                FakeCommand.line("waitfile", started.toString(), end.toString(), marker("ended").toString())), null, "a");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    r.run();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        t.start();
        try {
            for (int i = 0; i < 600 && !Files.exists(started); i++) Thread.sleep(50);
            assertTrue(Files.exists(started));
            assertTrue(Json.read(progressFile(), JobResult.class).scenarios.isEmpty());
        } finally {
            touch(end);
            t.join(60000);
        }
        assertFalse(Files.exists(progressFile()));
    }

    @Test
    public void aProgressFileThatCannotBeWrittenDoesNotChangeTheRun() throws Exception {
        Files.createDirectories(progressFile().resolve("blocker")); // a folder that is not empty: no move can replace it
        SuiteRunner r = sessionRunner("pass:a exit:0", "", null, "a");
        PrintStream old = System.err;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setErr(new PrintStream(buf, true, "UTF-8"));
        int code;
        try {
            code = r.run();
        } finally {
            System.setErr(old);
        }
        assertEquals(0, code);
        assertTrue(buf.toString("UTF-8"), buf.toString("UTF-8").contains("suite: cannot write the progress file: "));
        assertTrue(resultOf(out()).commandErrors.isEmpty());
        assertEntry(job().scenarios.get(0), "a", RunResult.Status.PASS, null, null);
    }

    private String text(String name) throws Exception {
        return new String(Files.readAllBytes(out().resolve(name)), StandardCharsets.UTF_8).replaceAll("[0-9]{13}", "0");
    }

    @Test
    public void progressWritesDoNotChangeTheResult() throws Exception {
        String app = "pass:a fail:b exit:1 next pass:b pass:c exit:0";
        assertEquals(0, runner(app, "", null, "a", "b", "c").run());
        String job = text(JobResult.FILE);
        String suite = text("suite-result.json");
        String report = text("report.html");
        assertEquals(0, sessionRunner(app, "", null, "a", "b", "c").run());
        assertEquals(job, text(JobResult.FILE));
        assertEquals(suite, text("suite-result.json"));
        for (String n : new String[] {"a", "b", "c"}) {
            assertTrue(report, report.contains("'" + n + "/s001.png") || report.contains("\"" + n + "/s001.png"));
            assertEquals(count(report, n + "/s001.png"), count(text("report.html"), n + "/s001.png"));
            assertFalse(text("report.html").contains(n + "/" + n + "/"));
        }
    }

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    @Test
    public void withoutSessionRunNoNewFileIsWritten() throws Exception {
        touch(stopFile()); // only a session run looks for it
        SuiteRunner r = runner("pass:a exit:0", "", null, "a");
        final Path f = progressFile();
        final AtomicInteger seen = new AtomicInteger();
        r.betweenLaunches = new Runnable() {
            @Override
            public void run() {
                if (Files.exists(f)) seen.incrementAndGet();
            }
        };
        assertEquals(0, r.run());
        assertEquals(0, seen.get());
        assertFalse(Files.exists(f));
        String cfg = text("agent-1.cfg");
        assertFalse(cfg, cfg.contains("stopFile"));
        assertFalse(text(JobResult.FILE), text(JobResult.FILE).contains("stopped"));
    }

    // ---- WP-14: origin and build in the progress file and the result (R-76) --------------------

    @Test
    public void theFirstProgressFileHasOriginAndBuildAndNoScenario() throws Exception {
        final Path started = marker("started");
        final Path end = marker("end");
        Path ended = marker("ended");
        final SuiteRunner r = sessionRunner("pass:a exit:0", commands("before", FakeCommand.line("waitfile", started.toString(), end.toString(), ended.toString())),
                null, "a");
        r.describe("pipeline 1", "/builds/b1");
        final int[] code = {-1};
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    code[0] = r.run();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        t.start();
        try {
            for (int i = 0; i < 600 && !Files.exists(started); i++) Thread.sleep(50);
            assertTrue(Files.exists(started));
            JobResult p = Json.read(progressFile(), JobResult.class);
            assertEquals("pipeline 1", p.origin);
            assertEquals("/builds/b1", p.build);
            assertTrue(p.scenarios.isEmpty());
        } finally {
            touch(end);
            t.join(60000);
        }
        assertEquals(0, code[0]);
        assertEquals("pipeline 1", job().origin);
        assertEquals("/builds/b1", job().build);
        assertFalse(Files.exists(progressFile()));
    }

    @Test
    public void eachLaterProgressFileKeepsBoth() throws Exception {
        SuiteRunner r = sessionRunner("pass:a fail:b exit:1 next pass:b pass:c exit:0", "", null, "a", "b", "c");
        r.describe("o", "/b");
        List<JobResult> progress = readProgressBetweenLaunches(r);
        assertEquals(0, r.run());
        assertEquals(2, progress.size());
        for (JobResult p : progress) {
            assertEquals("o", p.origin);
            assertEquals("/b", p.build);
        }
    }

    @Test
    public void aRunWithoutDescribeWritesNoField() throws Exception {
        SuiteRunner r = sessionRunner("pass:a exit:0", "", null, "a");
        List<JobResult> progress = readProgressBetweenLaunches(r);
        assertEquals(0, r.run());
        assertNull(progress.get(0).origin);
        assertNull(job().origin);
        assertNull(job().build);
        String text = text(JobResult.FILE);
        assertFalse(text, text.contains("origin"));
        assertFalse(text, text.contains("\"build\""));
    }

    // ---- WP-15: a job in the running application (R-82, R-84) ----------------------------------

    private static final long NO_PID = Long.MAX_VALUE;

    /** A fake agent: a thread that plays the job, as the agent in the application would. */
    private final class FakeAgent implements smoker.cli.Attach.Attacher {
        final List<Map<String, String>> configs = new ArrayList<Map<String, String>>();
        final Map<String, RunResult.Status> statuses = new LinkedHashMap<String, RunResult.Status>();
        String refusal;
        final Map<String, String> errors = new LinkedHashMap<String, String>();
        /** This scenario stays in work: its result has no finish time, {@code atWork} runs, and the job ends only when {@code finishAfterWork}. */
        String inWork;
        boolean noResults;
        Runnable atStart;
        Runnable atWork;
        boolean finishAfterWork;

        @Override
        public List<smoker.cli.Attach.Vm> list() {
            return new ArrayList<smoker.cli.Attach.Vm>();
        }

        @Override
        public java.util.Properties properties(long pid) {
            return new java.util.Properties();
        }

        @Override
        public synchronized void load(long pid, Path agentJar, String argument) throws java.io.IOException {
            final Path cfgFile = Paths.get(argument.substring("config=".length()));
            final Map<String, String> cfg = smoker.core.io.ConfigFile.read(cfgFile);
            configs.add(cfg);
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        play(cfg);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        private void play(Map<String, String> cfg) throws Exception {
            StringBuilder a = new StringBuilder("{\"ok\": " + (refusal == null));
            if (refusal != null) a.append(", \"error\": \"").append(refusal).append("\"");
            else a.append(", \"state\": \"job\"");
            a.append("}");
            Files.write(Paths.get(cfg.get("ack")), a.toString().getBytes(StandardCharsets.UTF_8));
            if (refusal != null) return;
            Path out = Paths.get(cfg.get("out"));
            if (atStart != null) atStart.run();
            for (int i = 1; !noResults && cfg.containsKey("scenario." + i); i++) {
                String file = Paths.get(cfg.get("scenario." + i)).getFileName().toString();
                String name = file.substring(0, file.lastIndexOf('.'));
                RunResult.Status st = statuses.containsKey(name) ? statuses.get(name) : RunResult.Status.PASS;
                RunResult r = new RunResult();
                r.scenarioName = name;
                r.startedAt = System.currentTimeMillis();
                RunResult.StepResult step = new RunResult.StepResult();
                step.stepId = "s001";
                step.status = st;
                r.steps.add(step);
                Files.createDirectories(out.resolve(name));
                if (name.equals(inWork)) {
                    r.currentStep = "s002"; // in work: no finish time
                    Json.writeAtomic(out.resolve(name).resolve("run-result.json"), r);
                    if (atWork != null) atWork.run();
                    if (!finishAfterWork) return; // the job does not end
                }
                r.status = st;
                r.error = errors.get(name);
                r.finishedAt = r.startedAt + 1;
                Json.writeAtomic(out.resolve(name).resolve("run-result.json"), r);
                if (st != RunResult.Status.PASS && st != RunResult.Status.NO_GOLDEN) break;
            }
            Files.write(Paths.get(cfg.get("endFile")), new byte[0]);
        }
    }

    private Path home() {
        return tmp.getRoot().toPath().resolve("home");
    }

    private long appPid = NO_PID;

    /** The process that plays the application: holds app.lock. The record gets its pid, so a stop of that pid would show. */
    private Process holdApp() throws Exception {
        Process p = RunningAppTest.hold(home());
        try {
            appPid = ((Long) Process.class.getMethod("pid").invoke(p)).longValue();
        } catch (ReflectiveOperationException e) {
            appPid = NO_PID; // Java 8: no Process.pid
        }
        return p;
    }

    private RunningApp.Record appRecord(String kind) {
        RunningApp.Record r = RunningAppTest.record("session");
        r.kind = kind;
        r.pid = appPid;
        return r;
    }

    /** A runner in the running application: the scenarios have a step time limit of 200 ms. */
    private SuiteRunner runningRunner(FakeAgent fake, String kind, String extra, Long timeoutS, String... names) throws Exception {
        StringBuilder list = new StringBuilder();
        for (String n : names) {
            file(n + ".json", "{\"schemaVersion\": 2, \"name\": \"" + n + "\", \"stepTimeoutMs\": 200, \"steps\": []}");
            list.append(list.length() == 0 ? "" : ", ").append(q(n + ".json"));
        }
        Path agent = file("agent.jar", "jar");
        Path suite = file("suite.json", "{\"app\": \"x\", " + extra + " \"scenarios\": [" + list + "]}");
        SuiteRunner r = new SuiteRunner(SuiteFile.read(suite), agent, out(), false, timeoutS, null);
        r.sessionRun(stopFile(), progressFile());
        r.describe("o", "/b");
        r.running(appRecord(kind), home(), fake);
        r.stopper = new SuiteRunner.Stopper() {
            @Override
            public boolean stopTree(Process p) {
                stops.incrementAndGet();
                return false;
            }
        };
        return r;
    }

    private String runCapturingOut(SuiteRunner r, int[] code) throws Exception {
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true, "UTF-8"));
        try {
            code[0] = r.run();
        } finally {
            System.setOut(old);
        }
        return buf.toString("UTF-8");
    }

    @Test
    public void aRunInTheRunningApplicationStartsNoProcess() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            SuiteRunner r = runningRunner(fake, "started", "", null, "a", "b");
            int[] code = new int[1];
            String console = runCapturingOut(r, code);
            assertEquals(0, code[0]);
            assertEquals(1, fake.configs.size());
            assertFalse(Files.exists(out().resolve("app-output-1.log")));
            JobResult j = job();
            assertEquals("started", j.application);
            assertEquals("/b", j.build);
            assertEquals(RunResult.Status.PASS, j.scenarios.get(0).status);
            assertEquals(RunResult.Status.PASS, j.scenarios.get(1).status);
            assertEquals(0, resultOf(out()).applicationStarts);
            assertTrue(console, console.contains("in the running application (started, pid " + appPid + ")"));
            assertTrue(console, console.contains("application starts: 0"));
            assertTrue(holder.isAlive());
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void onlyAfterRunningKeepsBothEffects() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            SuiteRunner r = runningRunner(fake, "started", "", null, "a", "b");
            r.only(Arrays.asList("b"));
            r.only(Arrays.asList("a", "b")); // a second call widens the list
            r.only(Arrays.asList("b"));
            int[] code = new int[1];
            runCapturingOut(r, code);
            assertEquals(0, code[0]);
            JobResult j = job();
            assertEquals("started", j.application);
            assertEquals(Arrays.asList("b"), j.only);
            assertEquals(1, j.scenarios.size());
            assertEquals("b", j.scenarios.get(0).key);
            assertEquals("no application start in the running application", 0, resultOf(out()).applicationStarts);
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void aShutdownOfAJobInTheRunningApplicationMakesTheStopFile() throws Exception {
        Process holder = holdApp();
        try {
            SuiteRunner r = runningRunner(new FakeAgent(), "started", "", null, "a");
            Files.createDirectories(out()); // the runner makes it in run()
            assertFalse(Files.exists(stopFile()));
            r.onShutdown();
            assertTrue("the agent ends the job and the application stays", Files.exists(stopFile()));
            assertEquals("no process was stopped", 0, stops.get());
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void aShutdownOfAFreshJobMakesNoStopFile() throws Exception {
        SuiteRunner r = sessionRunner("pass:a exit:0", "", null, "a");
        r.onShutdown();
        assertFalse(Files.exists(stopFile()));
    }

    @Test
    public void aFreshRunHasNoApplicationField() throws Exception {
        SuiteRunner r = sessionRunner("pass:a exit:0", "", null, "a");
        assertEquals(0, r.run());
        String text = new String(Files.readAllBytes(out().resolve(JobResult.FILE)), StandardCharsets.UTF_8);
        assertFalse(text, text.contains("application"));
        assertNull(job().application);
    }

    private static final String CONDITIONS = "\"agentConfig\": {\"locale\": \"en-US\", \"timeZone\": \"UTC\", \"lookAndFeel\": \"system\", \"stopTimeoutMs\": 0},";

    @Test
    public void theConfigurationHasStayAndNoEarlyKeyForAStartedApplication() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            SuiteRunner r = runningRunner(fake, "started", CONDITIONS, null, "a");
            assertEquals(0, r.run());
            Map<String, String> c = fake.configs.get(0);
            assertEquals("true", c.get("stay"));
            assertEquals(out().resolve("agent-end-1").toString(), c.get("endFile"));
            assertEquals(stopFile().toAbsolutePath().toString(), c.get("stopFile"));
            assertEquals(out().resolve("cli-alive").toString(), c.get("aliveFile"));
            assertEquals(out().resolve("ack-1.json").toAbsolutePath().toString(), c.get("ack"));
            assertEquals(64, c.get("agentId").length());
            assertEquals("play", c.get("mode"));
            assertFalse(c.containsKey("locale"));
            assertFalse(c.containsKey("timeZone"));
            assertFalse(c.containsKey("lookAndFeel"));
            assertEquals("0", c.get("stopTimeoutMs"));
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void theEarlyKeysStayForAConnectedApplication() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            SuiteRunner r = runningRunner(fake, "connected", CONDITIONS, null, "a");
            assertEquals(0, r.run());
            Map<String, String> c = fake.configs.get(0);
            assertEquals("en-US", c.get("locale"));
            assertEquals("UTC", c.get("timeZone"));
            assertEquals("system", c.get("lookAndFeel"));
            assertEquals("connected", job().application);
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void theScenariosAfterAFailureRunInOneMoreCall() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.statuses.put("b", RunResult.Status.FAIL);
            SuiteRunner r = runningRunner(fake, "started", "", null, "a", "b", "c");
            assertEquals(1, r.run());
            assertEquals(2, fake.configs.size());
            assertTrue(fake.configs.get(1).get("scenario.1").endsWith("c.json"));
            assertFalse(fake.configs.get(1).containsKey("scenario.2"));
            assertTrue(fake.configs.get(1).get("endFile").endsWith("agent-end-2"));
            JobResult j = job();
            assertEquals(RunResult.Status.PASS, j.scenarios.get(0).status);
            assertEquals(RunResult.Status.FAIL, j.scenarios.get(1).status);
            assertEquals("ran in a running application", j.scenarios.get(1).note);
            assertEquals(RunResult.Status.PASS, j.scenarios.get(2).status);
            SuiteResult sr = resultOf(out());
            assertEquals(1, sr.scenarios.get(1).attempts);
            assertEquals(0, sr.applicationStarts);
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void afterAHangTheOthersDoNotRun() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.statuses.put("a", RunResult.Status.HANG);
            SuiteRunner r = runningRunner(fake, "started", "", null, "a", "b", "c");
            assertEquals(1, r.run());
            assertEquals(1, fake.configs.size());
            JobResult j = job();
            assertEquals(RunResult.Status.HANG, j.scenarios.get(0).status);
            assertEquals("not run: the application did not answer", j.scenarios.get(1).error);
            assertEquals("not run: the application did not answer", j.scenarios.get(2).error);
            assertEquals(RunResult.Status.ERROR, j.scenarios.get(1).status);
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void theApplicationEndsDuringTheJob() throws Exception {
        final Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.inWork = "b"; // b starts, then the application ends: no end file
            fake.atWork = new Runnable() {
                @Override
                public void run() {
                    holder.destroyForcibly();
                }
            };
            SuiteRunner r = runningRunner(fake, "started", "", null, "a", "b", "c");
            long t0 = System.currentTimeMillis();
            assertEquals(1, r.run());
            assertTrue("took " + (System.currentTimeMillis() - t0), System.currentTimeMillis() - t0 < 10_000);
            JobResult j = job();
            assertEquals(RunResult.Status.PASS, j.scenarios.get(0).status);
            assertEntry(j.scenarios.get(1), "b", RunResult.Status.ERROR, "the application ended", null);
            assertEntry(j.scenarios.get(2), "c", RunResult.Status.ERROR, "not run: the application ended", null);
            assertEquals(1, fake.configs.size());
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void atTheLimitTheRunnerStopsAndKillsNothing() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.inWork = "a"; // the first scenario starts and never ends
            SuiteRunner r = runningRunner(fake, "started", "\"agentConfig\": {\"stopTimeoutMs\": 0},", 1L, "a", "b");
            assertEquals(1, r.run());
            assertTrue(Files.exists(stopFile()));
            JobResult j = job();
            assertEquals(RunResult.Status.HANG, j.scenarios.get(0).status);
            assertEquals("not run: the application did not answer", j.scenarios.get(1).error);
            assertEquals(1, fake.configs.size());
            assertEquals(0, stops.get());
            assertNull(j.stopped);
            assertTrue("the application was killed", holder.isAlive());
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void aRefusalOfTheAgentIsAnErrorOfTheRun() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.refusal = "a job is in progress";
            SuiteRunner r = runningRunner(fake, "started", "", null, "a", "b");
            assertEquals(2, r.run());
            JobResult j = job();
            assertEntry(j.scenarios.get(0), "a", RunResult.Status.ERROR, "not run: a job is in progress", null);
            assertEntry(j.scenarios.get(1), "b", RunResult.Status.ERROR, "not run: a job is in progress", null);
            assertEquals(1, fake.configs.size());
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void theStopFileGivesTheStoppedResult() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.inWork = "a";
            fake.finishAfterWork = true;
            fake.statuses.put("a", RunResult.Status.ERROR);
            fake.errors.put("a", BY_USER);
            fake.atWork = new Runnable() {
                @Override
                public void run() {
                    try {
                        touch(stopFile()); // the user asks for the stop while a is in work
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
            };
            SuiteRunner r = runningRunner(fake, "started", "", null, "a", "b");
            assertEquals(1, r.run());
            JobResult j = job();
            assertEquals(Boolean.TRUE, j.stopped);
            assertEntry(j.scenarios.get(0), "a", RunResult.Status.ERROR, BY_USER, Boolean.TRUE);
            assertEntry(j.scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
            assertEquals("started", j.application);
            assertNull(j.scenarios.get(0).note);
            assertEquals(1, fake.configs.size());
            assertEquals(0, stops.get());
            assertTrue(holder.isAlive());
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void aJobThatEndsWithoutAResultIsAnErrorOfTheScenarioInWork() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.noResults = true; // a failed install: the end file and no result file
            SuiteRunner r = runningRunner(fake, "started", "", null, "a", "b");
            assertEquals(1, r.run());
            JobResult j = job();
            assertEquals(RunResult.Status.ERROR, j.scenarios.get(0).status);
            assertTrue(j.scenarios.get(0).error, j.scenarios.get(0).error.startsWith("the job ended without a result"));
            assertEquals(RunResult.Status.ERROR, j.scenarios.get(1).status);
            assertEquals(2, fake.configs.size()); // the scenario after the one in work runs in one more call
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void theApplicationEndsDuringTheStopWait() throws Exception {
        final Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.inWork = "a";
            fake.atWork = new Runnable() { // the application ends after the runner made the stop file
                @Override
                public void run() {
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                while (!Files.exists(stopFile())) Thread.sleep(20);
                                holder.destroyForcibly();
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                        }
                    }).start();
                }
            };
            SuiteRunner r = runningRunner(fake, "started", "\"agentConfig\": {\"stopTimeoutMs\": 1000},", 1L, "a", "b");
            assertEquals(1, r.run());
            JobResult j = job();
            assertEntry(j.scenarios.get(0), "a", RunResult.Status.ERROR, "the application ended", null);
            assertEntry(j.scenarios.get(1), "b", RunResult.Status.ERROR, "not run: the application ended", null);
            assertEquals(0, stops.get());
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void theProgressFileOfARunningJobHasTheApplication() throws Exception {
        Process holder = holdApp();
        try {
            final FakeAgent fake = new FakeAgent();
            fake.statuses.put("b", RunResult.Status.FAIL);
            fake.inWork = "c"; // the second call: the progress file has the verdicts of the first one
            fake.finishAfterWork = true;
            final String[] seen = new String[1];
            fake.atWork = new Runnable() {
                @Override
                public void run() {
                    try {
                        seen[0] = new String(Files.readAllBytes(progressFile()), StandardCharsets.UTF_8);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
            };
            SuiteRunner r = runningRunner(fake, "connected", "", null, "a", "b", "c");
            assertEquals(1, r.run());
            assertNotNull(seen[0]);
            assertTrue(seen[0], seen[0].contains("\"application\": \"connected\""));
            assertTrue(seen[0], seen[0].contains("\"key\": \"a\""));
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void theProgressFileOfAFreshRunHasNoApplication() throws Exception {
        SuiteRunner r = sessionRunner("pass:a fail:b exit:1 next pass:b exit:0", "", null, "a", "b");
        List<JobResult> progress = readProgressBetweenLaunches(r);
        r.run();
        assertFalse(progress.isEmpty());
        String text = new String(Files.readAllBytes(progressFile().getParent().resolve(JobResult.FILE)), StandardCharsets.UTF_8);
        assertFalse(text, text.contains("application"));
        for (JobResult p : progress) assertNull(p.application);
    }

    @Test
    public void aStopTheAgentIgnoresGivesHang() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.inWork = "a";
            fake.atWork = new Runnable() {
                @Override
                public void run() {
                    try {
                        touch(stopFile());
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
            }; // the job never ends
            SuiteRunner r = runningRunner(fake, "started", "\"agentConfig\": {\"stopTimeoutMs\": 0},", null, "a", "b");
            assertEquals(1, r.run());
            JobResult j = job();
            assertEquals(RunResult.Status.HANG, j.scenarios.get(0).status);
            assertEquals("not run: the application did not answer", j.scenarios.get(1).error);
            assertEquals(0, stops.get());
            assertTrue(holder.isAlive());
        } finally {
            RunningAppTest.free(holder);
        }
    }

    @Test
    public void aStopBeforeTheFirstResultGivesTheStoppedText() throws Exception {
        Process holder = holdApp();
        try {
            FakeAgent fake = new FakeAgent();
            fake.noResults = true;
            fake.atStart = new Runnable() {
                @Override
                public void run() {
                    try {
                        touch(stopFile());
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
            };
            SuiteRunner r = runningRunner(fake, "started", "", null, "a", "b");
            assertEquals(1, r.run());
            JobResult j = job();
            assertEntry(j.scenarios.get(0), "a", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
            assertEntry(j.scenarios.get(1), "b", RunResult.Status.ERROR, NOT_RUN, Boolean.TRUE);
            assertEquals(1, fake.configs.size());
        } finally {
            RunningAppTest.free(holder);
        }
    }
}
