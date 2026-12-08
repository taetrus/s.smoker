package smoker.cli;

import com.google.gson.JsonPrimitive;
import org.junit.After;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.ConfigFile;
import smoker.core.io.Json;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code app start}, {@code app close} and {@code app list} with a fake application (WP-15, R-81). */
public class AppCommandTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
    private final PrintStream out = new PrintStream(outBytes, true);
    private final PrintStream err = new PrintStream(errBytes, true);
    private final List<Process> holders = new ArrayList<Process>();
    private final List<Process> others = new ArrayList<Process>();
    private long oldPremain;
    private long oldStopWait;
    private long oldForceWait;

    private interface Load {
        void run(long pid, String argument) throws IOException;
    }

    private static final class Fake implements Attach.Attacher {
        final List<Attach.Vm> vms = new ArrayList<Attach.Vm>();
        final List<String> loads = new ArrayList<String>();
        Load body;

        public List<Attach.Vm> list() {
            return vms;
        }

        public Properties properties(long pid) {
            return new Properties();
        }

        public void load(long pid, Path agentJar, String argument) throws IOException {
            loads.add(argument);
            if (body != null) body.run(pid, argument);
        }
    }

    {
        oldPremain = AppCommand.premainLimitMs;
        oldStopWait = AppCommand.stopWaitMs;
        oldForceWait = AppCommand.forceWaitMs;
    }

    @After
    public void clean() throws Exception {
        AppCommand.premainLimitMs = oldPremain;
        AppCommand.stopWaitMs = oldStopWait;
        AppCommand.forceWaitMs = oldForceWait;
        if (ProcessIds.available()) {
            RunningApp.Record r = RunningApp.read(home());
            if (r != null) {
                if (r.launcher != null) ProcessIds.stopTreeIfSame(r.launcher.pid, r.launcher.started);
                if (r.background != null) for (RunningApp.Proc b : r.background) ProcessIds.stopTreeIfSame(b.pid, b.started);
            }
            long pid = appPidFromLog();
            if (pid > 0) ProcessIds.stopTree(pid, Instant.now().plusSeconds(60).toString());
        }
        for (Process p : holders) RunningAppTest.free(p);
        for (Process p : others) {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private Path root() {
        return tmp.getRoot().toPath();
    }

    private Path home() {
        return root().resolve("home");
    }

    private Path session() {
        return root().resolve("session");
    }

    private Path agentJar() throws IOException {
        Path j = root().resolve("agent.jar");
        if (!Files.exists(j)) write(j, "bytes");
        return j;
    }

    private Path marker(String name) {
        return root().resolve(name);
    }

    private static void write(Path f, String text) throws IOException {
        Files.createDirectories(f.getParent());
        Files.write(f, text.getBytes(StandardCharsets.UTF_8));
    }

    private static String q(String s) {
        return new JsonPrimitive(s).toString();
    }

    private static String javaLine(String... args) {
        StringBuilder sb = new StringBuilder();
        sb.append('"').append(System.getProperty("java.home")).append(File.separator).append("bin").append(File.separator)
                .append("java\" -cp \"").append(System.getProperty("java.class.path")).append('"');
        for (String a : args) sb.append(' ').append(a);
        return sb.toString();
    }

    /**
     * A session whose suite starts the fake application, with a {@code before} marker, a background process and an {@code after}
     * marker. {@code appFlag} is an extra argument of the fake ({@code --no-answer}), {@code agentConfig} the JSON of the field.
     */
    private void session(String appFlag, String beforeCommand, String agentConfig) throws Exception {
        write(session().resolve("session.json"), "{\"schemaVersion\": 1, \"name\": \"demo\"}");
        String app = javaLine(FakeApp.class.getName(), appFlag, "{agent}");
        String before = beforeCommand != null ? beforeCommand : FakeCommand.line("touch", marker("before.marker").toString());
        write(session().resolve("suite.json"), "{\"app\": " + q(app) + ","
                + " \"before\": [{\"command\": " + q(before) + "},"
                + " {\"command\": " + q(FakeCommand.line("sleep", "60000")) + ", \"background\": true}],"
                + " \"after\": [{\"command\": " + q(FakeCommand.line("touch", marker("after.marker").toString())) + "}],"
                + " \"agentConfig\": " + agentConfig + ","
                + " \"scenarios\": []}");
    }

    private void defaultSession() throws Exception {
        session("--none", null, "{\"locale\": \"en-US\", \"timeZone\": \"UTC\", \"screenshots\": \"off\", \"stopTimeoutMs\": 4000}");
    }

    private Map<String, String> startOptions(String... kv) throws Exception {
        Map<String, String> o = new LinkedHashMap<String, String>();
        o.put("session", session().toString());
        o.put("agent", agentJar().toString());
        o.put("home", home().toString());
        for (int i = 0; i < kv.length; i += 2) o.put(kv[i], kv[i + 1]);
        return o;
    }

    private Map<String, String> homeOnly() {
        Map<String, String> o = new LinkedHashMap<String, String>();
        o.put("home", home().toString());
        return o;
    }

    private Map<String, String> closeOptions() throws Exception {
        Map<String, String> o = homeOnly();
        o.put("agent", agentJar().toString());
        return o;
    }

    private int run(String sub, Map<String, String> o, Attach.Attacher a) throws Exception {
        outBytes.reset();
        errBytes.reset();
        return AppCommand.run(sub, o, a, out, err);
    }

    private String errText() {
        return new String(errBytes.toByteArray(), StandardCharsets.UTF_8);
    }

    private String outText() {
        return new String(outBytes.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void needProcessIds() {
        Assume.assumeTrue("needs Java 9 or later (ProcessHandle)", ProcessIds.available());
    }

    private long appPidFromLog() {
        try {
            for (String line : Files.readAllLines(RunningApp.dir(home()).resolve("app-output.log"), StandardCharsets.UTF_8)) {
                if (line.startsWith("pid ")) return Long.parseLong(line.substring(4).trim());
            }
        } catch (IOException | RuntimeException e) {
            // no log
        }
        return -1;
    }

    private static boolean gone(long pid) throws Exception {
        for (int i = 0; i < 200; i++) {
            if (ProcessIds.started(pid) == null) return true;
            Thread.sleep(50);
        }
        return false;
    }

    private static void writeAck(String cfgArgument, long pid) throws IOException {
        Path cfg = java.nio.file.Paths.get(cfgArgument.substring("config=".length()));
        Map<String, String> c = ConfigFile.read(cfg);
        write(java.nio.file.Paths.get(c.get("ack")), "{\"ok\":true,\"state\":\"idle\",\"pid\":" + pid + "}");
    }

    private RunningApp.Record record(String kind, long pid, RunningApp.Proc launcher, String since) throws Exception {
        RunningApp.Record r = new RunningApp.Record();
        r.schemaVersion = 1;
        r.kind = kind;
        r.session = session().toRealPath().toString();
        r.pid = pid;
        r.launcher = launcher;
        r.since = since;
        r.suite = session().resolve("suite.json").toString();
        return r;
    }

    // ---- app start ------------------------------------------------------------------------------

    @Test
    public void startLeavesTheApplicationUp() throws Exception {
        needProcessIds();
        write(session().resolve("session.json"), "{\"schemaVersion\": 1, \"name\": \"demo\"}");
        Path build = root().resolve("build");
        Files.createDirectories(build);
        String app = javaLine(FakeApp.class.getName(), "{agent}");
        write(session().resolve("suite.json"), "{\"app\": " + q(app) + ","
                + " \"before\": [{\"command\": " + q(FakeCommand.line("touch", "{build}/before.marker")) + "},"
                + " {\"command\": " + q(FakeCommand.line("sleep", "60000")) + ", \"background\": true}],"
                + " \"after\": [{\"command\": " + q(FakeCommand.line("touch", marker("after.marker").toString())) + "}],"
                + " \"agentConfig\": {\"locale\": \"en-US\", \"timeZone\": \"UTC\", \"screenshots\": \"off\"},"
                + " \"scenarios\": []}");
        Fake fake = new Fake();
        assertEquals(errText(), 0, run("start", startOptions("build", build.toString()), fake));
        RunningApp.Record r = RunningApp.read(home());
        assertNotNull(r);
        assertEquals("started", r.kind);
        assertEquals(session().toRealPath().toString(), r.session);
        long pid = appPidFromLog();
        assertTrue(pid > 0);
        assertEquals(pid, r.pid);
        assertEquals(pid, r.launcher.pid);
        assertNotNull(r.launcher.started);
        assertNotNull(r.since);
        assertEquals(build.toString(), r.build);
        assertEquals(session().resolve("suite.json").toString(), r.suite);
        assertEquals(1, r.background.size());
        assertNotNull(r.background.get(0).started);
        assertTrue(Files.exists(build.resolve("before.marker")));
        assertFalse(Files.exists(marker("after.marker")));
        assertEquals(RunningApp.State.RUNNING, RunningApp.state(home()));
        Map<String, String> cfg = ConfigFile.read(RunningApp.dir(home()).resolve("agent.cfg"));
        assertEquals("idle", cfg.get("mode"));
        assertEquals(RunningApp.dir(home()).resolve(RunningApp.LOCK).toString(), cfg.get("appLock"));
        assertNotNull(cfg.get("ack"));
        assertEquals(64, cfg.get("agentId").length());
        Set<String> keys = new HashSet<String>(cfg.keySet());
        assertEquals(new HashSet<String>(Arrays.asList("mode", "appLock", "ack", "agentId", "locale", "timeZone")), keys);
        assertEquals("en-US", cfg.get("locale"));
        assertTrue(outText().contains("app: started"));
    }

    @Test
    public void startWithoutAnAnswerGives2AndCleansUp() throws Exception {
        needProcessIds();
        session("--no-answer", null, "{}");
        AppCommand.premainLimitMs = 1000;
        assertEquals(2, run("start", startOptions(), new Fake()));
        assertTrue(errText(), errText().contains("app: the application did not start: no answer of the agent in 1 s"));
        long pid = appPidFromLog();
        assertTrue(pid > 0);
        assertTrue("the process is gone", gone(pid));
        assertTrue(Files.exists(marker("after.marker")));
        assertNull(RunningApp.read(home()));
        assertEquals(RunningApp.State.NONE, RunningApp.state(home()));
        assertFalse(MachineLock.isHeld(home()));
    }

    @Test
    public void startOfAProcessThatEndsGives2() throws Exception {
        needProcessIds();
        session("--exit", null, "{}");
        long t0 = System.nanoTime();
        assertEquals(2, run("start", startOptions(), new Fake()));
        assertTrue(errText(), errText().contains("app: the application did not start: the application ended before the agent answered"));
        assertTrue("fast, not the 60 s limit", System.nanoTime() - t0 < 30_000_000_000L);
        assertTrue(Files.exists(marker("after.marker")));
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void startWithAFailedBeforeGives2() throws Exception {
        session("--none", FakeCommand.line("exit", "1"), "{}");
        assertEquals(2, run("start", startOptions(), new Fake()));
        assertTrue(errText(), errText().contains("before[1]: exit code 1"));
        assertTrue(Files.exists(marker("after.marker")));
        assertFalse("no process started", Files.exists(RunningApp.dir(home()).resolve("app-output.log")));
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void startWhileAnApplicationRunsGives3() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.write(home(), record("started", 1, null, Instant.now().toString()));
        assertEquals(3, run("start", startOptions(), new Fake()));
        assertTrue(errText(), errText().contains("app: the machine is busy: an application is running (" + session().toRealPath() + ")"));
        assertFalse(Files.exists(marker("before.marker")));
    }

    @Test
    public void startOnAJreGives2() throws Exception {
        defaultSession();
        assertEquals(2, run("start", startOptions(), null));
        assertTrue(errText(), errText().contains("app: this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)"));
        assertFalse(Files.exists(marker("before.marker")));
        assertFalse(Files.exists(RunningApp.dir(home())));
    }

    @Test
    public void startChecksItsOptions() throws Exception {
        defaultSession();
        Map<String, String> noSession = startOptions();
        noSession.remove("session");
        assertEquals(2, run("start", noSession, new Fake()));
        assertTrue(errText(), errText().contains("app: --session is missing"));
        Map<String, String> noAgent = startOptions();
        noAgent.remove("agent");
        assertEquals(2, run("start", noAgent, new Fake()));
        assertTrue(errText(), errText().contains("app: --agent is missing"));
        assertEquals(2, run("start", startOptions("pid", "5"), new Fake()));
        assertTrue(errText(), errText().contains("app: --pid is not permitted with start"));
        assertEquals(2, run("start", startOptions("build", "x"), new Fake()));
        assertTrue(errText(), errText().contains("--build needs the token {build}"));
        assertEquals(2, run("nope", startOptions(), new Fake()));
        assertTrue(errText(), errText().contains("app: unknown sub-command nope"));
        assertFalse(Files.exists(marker("before.marker")));
    }

    // ---- app close ------------------------------------------------------------------------------

    @Test
    public void closeEndsTheApplicationAndRunsAfter() throws Exception {
        needProcessIds();
        defaultSession();
        Fake fake = new Fake();
        assertEquals(errText(), 0, run("start", startOptions(), fake));
        RunningApp.Record r = RunningApp.read(home());
        final long bg = r.background.get(0).pid;
        fake.body = new Load() {
            public void run(long pid, String argument) throws IOException {
                ProcessIds.stopTree(pid, Instant.now().plusSeconds(60).toString());
                writeAck(argument, pid);
            }
        };
        assertEquals(errText(), 0, run("close", closeOptions(), fake));
        assertEquals(1, fake.loads.size());
        assertTrue(fake.loads.get(0).startsWith("config="));
        assertTrue(Files.exists(marker("after.marker")));
        assertTrue("the background process is gone", gone(bg));
        assertNull(RunningApp.read(home()));
        assertEquals(RunningApp.State.NONE, RunningApp.state(home()));
        assertFalse(MachineLock.isHeld(home()));
    }

    @Test
    public void closeUsesForceWhenTheAgentDoesNotStop() throws Exception {
        needProcessIds();
        defaultSession();
        Fake fake = new Fake();
        assertEquals(errText(), 0, run("start", startOptions(), fake));
        long pid = RunningApp.read(home()).pid;
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                writeAck(argument, p);
            }
        };
        AppCommand.stopWaitMs = 1000;
        assertEquals(errText(), 0, run("close", closeOptions(), fake));
        assertEquals("the stop call was made", 1, fake.loads.size());
        assertTrue("the application is gone", gone(pid));
        assertTrue(Files.exists(marker("after.marker")));
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void closeUsesForceWhenTheStopCallFails() throws Exception {
        needProcessIds();
        defaultSession();
        Fake fake = new Fake();
        assertEquals(errText(), 0, run("start", startOptions(), fake));
        long pid = RunningApp.read(home()).pid;
        fake.body = new Load() {
            public void run(long p, String argument) {
                throw new IllegalStateException("load broke");
            }
        };
        assertEquals(errText(), 0, run("close", closeOptions(), fake));
        assertEquals(1, fake.loads.size());
        assertTrue(errText(), errText().contains("app: the stop call failed: load broke; the application is stopped by force"));
        assertTrue("the application is gone", gone(pid));
        assertTrue(Files.exists(marker("after.marker")));
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void closeWithoutAgentUsesTheJarOfTheRecord() throws Exception {
        needProcessIds();
        defaultSession();
        Fake fake = new Fake();
        assertEquals(errText(), 0, run("start", startOptions(), fake));
        assertEquals(agentJar().toString(), RunningApp.read(home()).agentJar);
        fake.body = new Load() {
            public void run(long pid, String argument) throws IOException {
                ProcessIds.stopTree(pid, Instant.now().plusSeconds(60).toString());
                writeAck(argument, pid);
            }
        };
        assertEquals(errText(), 0, run("close", homeOnly(), fake));
        assertEquals(1, fake.loads.size());
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void closeWithoutAgentAndWithoutAJarInTheRecordGives2() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.write(home(), record("started", 1, null, Instant.now().toString()));
        Fake fake = new Fake();
        assertEquals(2, run("close", homeOnly(), fake));
        assertTrue(errText(), errText().contains("app: the record has no agent jar: give --agent"));
        assertTrue(fake.loads.isEmpty());
        assertNotNull(RunningApp.read(home()));
    }

    @Test
    public void forceDoesNotStopAProcessThatStartedAfterSince() throws Exception {
        needProcessIds();
        defaultSession();
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(FakeCommand.class.getName());
        cmd.add("sleep");
        cmd.add("60000");
        Process other = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        others.add(other);
        long pid = ProcessIds.pid(other);
        holders.add(RunningAppTest.hold(home()));
        String hourBack = Instant.now().minusSeconds(3600).toString();
        RunningApp.Proc launcher = new RunningApp.Proc();
        launcher.pid = pid;
        launcher.started = hourBack;
        RunningApp.write(home(), record("started", pid, launcher, hourBack));
        Fake fake = new Fake();
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                writeAck(argument, p);
            }
        };
        AppCommand.stopWaitMs = 500;
        AppCommand.forceWaitMs = 500;
        assertEquals(2, run("close", closeOptions(), fake));
        assertTrue(errText(), errText().contains("app: the application did not end"));
        assertTrue("the other process lives", other.isAlive());
        assertNotNull(RunningApp.read(home()));
        assertFalse(Files.exists(marker("after.marker")));
    }

    @Test
    public void theStopCallHasTheStopTimeoutOfTheSuite() throws Exception {
        needProcessIds();
        defaultSession();
        Fake fake = new Fake();
        assertEquals(errText(), 0, run("start", startOptions(), fake));
        final Map<String, Map<String, String>> seen = new LinkedHashMap<String, Map<String, String>>();
        fake.body = new Load() {
            public void run(long pid, String argument) throws IOException {
                seen.put("cfg", ConfigFile.read(java.nio.file.Paths.get(argument.substring("config=".length()))));
                ProcessIds.stopTree(pid, Instant.now().plusSeconds(60).toString());
                writeAck(argument, pid);
            }
        };
        assertEquals(errText(), 0, run("close", closeOptions(), fake));
        Map<String, String> cfg = seen.get("cfg");
        assertEquals(new HashSet<String>(Arrays.asList("mode", "ack", "agentId", "stopTimeoutMs")), new HashSet<String>(cfg.keySet()));
        assertEquals("stop", cfg.get("mode"));
        assertEquals("4000", cfg.get("stopTimeoutMs"));
        assertEquals(64, cfg.get("agentId").length());
    }

    @Test
    public void theWaitForTheLockIsThreeStopTimeoutsAndThirtySecondsAtMost() {
        assertEquals(3000, AppCommand.waitMs(1000));
        assertEquals(30000, AppCommand.waitMs(10000));
        assertEquals(30000, AppCommand.waitMs(60000));
        AppCommand.stopWaitMs = 77;
        assertEquals(77, AppCommand.waitMs(60000));
    }

    @Test
    public void closeOfAnEndedApplicationOnlyCleansUp() throws Exception {
        defaultSession();
        RunningApp.write(home(), record("started", 1, null, Instant.now().toString()));
        Fake fake = new Fake();
        assertEquals(errText(), 0, run("close", closeOptions(), fake));
        assertTrue(Files.exists(marker("after.marker")));
        assertNull(RunningApp.read(home()));
        assertTrue(fake.loads.isEmpty());
        assertTrue(errText() + outText(), (errText() + outText()).contains("clean-up of the ended application of " + session().toRealPath()));
    }

    @Test
    public void closeWithNoApplicationGives0() throws Exception {
        assertEquals(errText(), 0, run("close", closeOptions(), new Fake()));
        assertTrue(outText(), outText().contains("app: no running application"));
    }

    @Test
    public void closeOfADamagedRecordWithAnEndedApplicationCleansUp() throws Exception {
        write(RunningApp.dir(home()).resolve(RunningApp.FILE), "{not json");
        assertEquals(errText(), 0, run("close", closeOptions(), new Fake()));
        assertNull(RunningApp.read(home()));
        assertFalse(Files.exists(RunningApp.dir(home()).resolve(RunningApp.FILE)));
        assertTrue(errText() + outText(), (errText() + outText()).contains("clean-up of the ended application of unknown session"));
    }

    @Test
    public void closeOfAConnectedApplicationGives2() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.write(home(), record("connected", 1, null, Instant.now().toString()));
        Fake fake = new Fake();
        assertEquals(2, run("close", closeOptions(), fake));
        assertTrue(errText(), errText().contains("app: the application is connected. Use app disconnect."));
        assertNotNull(RunningApp.read(home()));
        assertTrue(fake.loads.isEmpty());
    }

    @Test
    public void closeDuringAJobGives3() throws Exception {
        defaultSession();
        java.io.Closeable machine = MachineLock.take(home(), 0, null, null);
        try {
            assertEquals(3, run("close", closeOptions(), new Fake()));
            assertTrue(errText(), errText().contains("app: the machine is busy"));
        } finally {
            machine.close();
        }
    }

    @Test
    public void closeNeedsAJdk() throws Exception {
        assertEquals(2, run("close", closeOptions(), null));
        assertTrue(errText(), errText().contains("app: this function needs a JDK"));
    }

    // ---- app list -------------------------------------------------------------------------------

    @Test
    public void listLeavesOutTheTool() throws Exception {
        Fake fake = new Fake();
        fake.vms.add(new Attach.Vm(100, "smoker.cli.Main run --agent x"));
        fake.vms.add(new Attach.Vm(101, "C:\\tools\\smoker-cli.jar ui"));
        fake.vms.add(new Attach.Vm(ProcessIds.ownPid(), "some.Name"));
        fake.vms.add(new Attach.Vm(555, "p2.product"));
        assertEquals(0, run("list", new LinkedHashMap<String, String>(), fake));
        assertEquals("555 p2.product" + System.lineSeparator(), outText());
        assertEquals(1, AppCommand.connectable(fake).size());
    }

    @Test
    public void listOnAJreGives2() throws Exception {
        assertEquals(2, run("list", new LinkedHashMap<String, String>(), null));
        assertTrue(errText(), errText().contains("app: this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)"));
        assertEquals("", outText());
    }

    @Test
    public void listRefusesAnOption() throws Exception {
        Map<String, String> o = new LinkedHashMap<String, String>();
        o.put("session", "x");
        assertEquals(2, run("list", o, new Fake()));
        assertTrue(errText(), errText().contains("app: --session is not permitted with list"));
    }

    // ---- the clean-up with no record ---------------------------------------------------------------

    @Test
    public void theCleanUpOfANullRecordDoesNothing() {
        AppCommand.CLEAN_UP.run(home(), null, err);
        assertEquals("", errText());
    }
}
