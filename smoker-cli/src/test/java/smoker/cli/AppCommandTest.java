package smoker.cli;

import java.nio.charset.Charset;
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

    /** A pid that names no process. Never use 1: it is the ancestor of all processes, and a force stop of its tree stops them all. */
    private static final long NO_PID = Long.MAX_VALUE;

    private final ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
    private final PrintStream out = utf8(outBytes);
    private final PrintStream err = utf8(errBytes);
    private static PrintStream utf8(ByteArrayOutputStream b) {
        try {
            return new PrintStream(b, true, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private final List<Process> holders = new ArrayList<Process>();
    private final List<Process> others = new ArrayList<Process>();
    private long oldPremain;
    private long oldStopWait;
    private long oldForceWait;
    private long oldCallLimit;
    private long oldBackgroundWait;
    private long oldLeaveWait;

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

        final Properties props = new Properties();
        int propertyCalls;

        public Properties properties(long pid) {
            propertyCalls++;
            return props;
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
        oldCallLimit = AppCommand.callLimitMs;
        oldBackgroundWait = AppCommand.backgroundWaitMs;
        oldLeaveWait = AppCommand.leaveWaitMs;
        AppCommand.backgroundWaitMs = 300; // the tests do not wait 5 s for a simulator that stays
    }

    @After
    public void clean() throws Exception {
        AppCommand.premainLimitMs = oldPremain;
        AppCommand.stopWaitMs = oldStopWait;
        AppCommand.forceWaitMs = oldForceWait;
        AppCommand.callLimitMs = oldCallLimit;
        AppCommand.backgroundWaitMs = oldBackgroundWait;
        AppCommand.leaveWaitMs = oldLeaveWait;
        if (ProcessIds.available()) {
            RunningApp.Record r = RunningApp.read(home());
            if (r != null) {
                if (r.launcher != null) ProcessIds.stopTreeIfSame(r.launcher.pid, r.launcher.started);
                if (r.background != null) for (RunningApp.Proc b : r.background) ProcessIds.stopTreeIfSame(b.pid, b.started);
            }
            long pid = appPidFromLog();
            stopIfOwnChild(pid);
        }
        for (Process p : holders) RunningAppTest.free(p);
        for (Process p : others) {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }

    /**
     * Stops the tree of {@code pid} only when it is a descendant of this test JVM, with its exact start time of now. A pid from a log
     * file can name another process later (final review N-1).
     */
    private static void stopIfOwnChild(long pid) {
        if (pid > 0 && ProcessIds.selfOrDescendant(ProcessIds.ownPid(), pid)) ProcessIds.stopTreeIfSame(pid, ProcessIds.started(pid));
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
        String before = beforeCommand != null ? beforeCommand : FakeCommand.line("append", marker("before.marker").toString());
        write(session().resolve("suite.json"), "{\"app\": " + q(app) + ","
                + " \"before\": [{\"command\": " + q(before) + "},"
                + " {\"command\": " + q(FakeCommand.line("sleep", "60000")) + ", \"background\": true}],"
                + " \"after\": [{\"command\": " + q(FakeCommand.line("append", marker("after.marker").toString())) + "}],"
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
        assertNotNull(r.pidStarted);
        assertEquals(ProcessIds.started(pid), r.pidStarted);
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
        RunningApp.write(home(), record("started", NO_PID, null, Instant.now().toString()));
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
                stopIfOwnChild(pid);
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
                stopIfOwnChild(pid);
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
        RunningApp.write(home(), record("started", NO_PID, null, Instant.now().toString()));
        Fake fake = new Fake();
        assertEquals(2, run("close", homeOnly(), fake));
        assertTrue(errText(), errText().contains("app: the record has no agent jar: give --agent"));
        assertTrue(fake.loads.isEmpty());
        assertNotNull(RunningApp.read(home()));
    }

    @Test
    public void forceDoesNotStopAProcessThatHasNoPidStarted() throws Exception {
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
                stopIfOwnChild(pid);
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
    public void theCleanUpWaitsForABackgroundProcessThatEndsByItself() throws Exception {
        needProcessIds();
        defaultSession();
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(FakeCommand.class.getName());
        cmd.add("sleeptouch");
        cmd.add("1500");
        cmd.add(marker("bg.marker").toString());
        Process bg = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        others.add(bg);
        RunningApp.Record r = record("started", NO_PID, null, Instant.now().toString());
        r.suite = null; // no after command: the background list only
        r.background = new ArrayList<RunningApp.Proc>();
        RunningApp.Proc b = new RunningApp.Proc();
        b.pid = ProcessIds.pid(bg);
        b.started = ProcessIds.started(b.pid);
        r.background.add(b);
        AppCommand.backgroundWaitMs = 5000;
        AppCommand.CLEAN_UP.run(home(), r, err);
        assertTrue("the process ended by itself: no hard stop", Files.exists(marker("bg.marker")));
    }

    @Test
    public void theCleanUpHasOneDeadlineForAllBackgroundProcesses() throws Exception {
        needProcessIds();
        defaultSession();
        RunningApp.Record r = record("started", NO_PID, null, Instant.now().toString());
        r.suite = null;
        r.background = new ArrayList<RunningApp.Proc>();
        for (int i = 0; i < 3; i++) {
            Process bg = otherProcess();
            RunningApp.Proc b = new RunningApp.Proc();
            b.pid = ProcessIds.pid(bg);
            b.started = ProcessIds.started(b.pid);
            r.background.add(b);
        }
        AppCommand.backgroundWaitMs = 1000;
        long t0 = System.nanoTime();
        AppCommand.CLEAN_UP.run(home(), r, err);
        long ms = (System.nanoTime() - t0) / 1000000L;
        assertTrue("one deadline of 1 s, not 3 s: " + ms, ms < 2500);
        for (RunningApp.Proc b : r.background) assertTrue("stopped", gone(b.pid));
    }

    @Test
    public void closeOfAnEndedApplicationOnlyCleansUp() throws Exception {
        defaultSession();
        RunningApp.write(home(), record("started", NO_PID, null, Instant.now().toString()));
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
        RunningApp.write(home(), record("connected", NO_PID, null, Instant.now().toString()));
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

    // ---- app connect, app disconnect, app restart -----------------------------------------------

    private Path handOver() {
        return root().resolve("handover");
    }

    /** As {@code loadAgent}: gives the argument to the process {@code FakeApp --attachable}. */
    private void giveToTheProcess(String argument) throws IOException {
        Path tmp = root().resolve("handover.tmp");
        write(tmp, argument);
        Files.move(tmp, handOver(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /** A fake application that the test starts without an agent. */
    private Process attachableApp() throws Exception {
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(FakeApp.class.getName());
        cmd.add("--attachable=" + handOver());
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        others.add(p);
        return p;
    }

    private Fake attacherFor(long pid) {
        Fake fake = new Fake();
        fake.vms.add(new Attach.Vm(pid, "p2.product"));
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                giveToTheProcess(argument);
            }
        };
        return fake;
    }

    private Map<String, String> connectOptions(long pid, String... kv) throws Exception {
        Map<String, String> o = startOptions(kv);
        o.put("pid", Long.toString(pid));
        return o;
    }

    /** A session with the token {build} in the application command. */
    private void tokenSession() throws Exception {
        write(session().resolve("session.json"), "{\"schemaVersion\": 1, \"name\": \"demo\"}");
        String app = javaLine(FakeApp.class.getName(), "--build={build}", "{agent}");
        write(session().resolve("suite.json"), "{\"app\": " + q(app) + ","
                + " \"before\": [{\"command\": " + q(FakeCommand.line("append", marker("before.marker").toString())) + "}],"
                + " \"after\": [{\"command\": " + q(FakeCommand.line("append", marker("after.marker").toString())) + "}],"
                + " \"agentConfig\": {\"stopTimeoutMs\": 4000},"
                + " \"scenarios\": []}");
    }

    private Path buildFolder() throws IOException {
        Path b = root().resolve("build");
        Files.createDirectories(b);
        return b;
    }

    private int lines(String marker) throws IOException {
        return Files.exists(marker(marker)) ? Files.readAllLines(marker(marker), StandardCharsets.UTF_8).size() : 0;
    }

    private static boolean waitForTheLock(Path home, boolean held) throws Exception {
        for (int i = 0; i < 200; i++) {
            if (RunningApp.alive(home) == held) return true;
            Thread.sleep(50);
        }
        return false;
    }

    @Test
    public void connectMakesTheRecord() throws Exception {
        needProcessIds();
        tokenSession();
        Process app = attachableApp();
        long pid = ProcessIds.pid(app);
        Path build = buildFolder();
        Fake fake = attacherFor(pid);
        assertEquals(errText(), 0, run("connect", connectOptions(pid, "build", build.toString()), fake));
        RunningApp.Record r = RunningApp.read(home());
        assertNotNull(r);
        assertEquals("connected", r.kind);
        assertEquals(pid, r.pid);
        assertEquals("p2.product", r.name);
        assertEquals(ProcessIds.started(pid), r.pidStarted);
        assertEquals(System.getProperty("java.version"), r.java);
        assertEquals(build.toString(), r.build);
        assertEquals(agentJar().toString(), r.agentJar);
        assertEquals(session().toRealPath().toString(), r.session);
        assertEquals(64, r.agentId.length());
        assertNotNull(r.since);
        assertNull(r.launcher);
        assertNull(r.suite);
        assertNull(r.background);
        assertEquals(1, fake.loads.size());
        Map<String, String> cfg = ConfigFile.read(RunningApp.dir(home()).resolve("agent.cfg"));
        assertEquals(new HashSet<String>(Arrays.asList("mode", "appLock", "ack", "agentId")), new HashSet<String>(cfg.keySet()));
        assertEquals("idle", cfg.get("mode"));
        assertEquals(RunningApp.State.RUNNING, RunningApp.state(home()));
        assertFalse("connect runs no before command", Files.exists(marker("before.marker")));
        assertTrue(outText(), outText().contains("app: connected, pid " + pid));
        assertFalse(MachineLock.isHeld(home()));
    }

    @Test
    public void connectWithATokenAndNoBuildGives2() throws Exception {
        tokenSession();
        Fake fake = attacherFor(NO_PID);
        assertEquals(2, run("connect", connectOptions(NO_PID), fake));
        assertTrue(errText(), errText().contains("app: the suite has {build}: give --build, or set build.default in session.json"));
        assertTrue(fake.loads.isEmpty());
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void connectToAPidThatIsNotInTheListGives2() throws Exception {
        defaultSession();
        Fake fake = attacherFor(NO_PID);
        assertEquals(2, run("connect", connectOptions(99999), fake));
        assertTrue(errText(), errText().contains("app: no Java process 99999 of this user"));
        assertTrue(fake.loads.isEmpty());
        assertEquals(0, fake.propertyCalls);
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void connectToTheToolItselfGives2() throws Exception {
        defaultSession();
        Fake fake = attacherFor(ProcessIds.ownPid());
        assertEquals(2, run("connect", connectOptions(ProcessIds.ownPid()), fake));
        assertTrue(errText(), errText().contains("no Java process " + ProcessIds.ownPid() + " of this user"));
        assertTrue(fake.loads.isEmpty());
    }

    @Test
    public void connectToAHeadlessProcessGives2() throws Exception {
        defaultSession();
        Fake fake = attacherFor(NO_PID);
        fake.props.setProperty("java.awt.headless", "true");
        assertEquals(2, run("connect", connectOptions(NO_PID), fake));
        assertTrue(errText(), errText().contains("app: the process " + NO_PID + " is headless"));
        assertEquals(1, fake.propertyCalls);
        assertTrue(fake.loads.isEmpty());
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void connectRefusedByTheAgentGives2WithItsText() throws Exception {
        defaultSession();
        Fake fake = attacherFor(NO_PID);
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                Path cfg = java.nio.file.Paths.get(argument.substring("config=".length()));
                write(java.nio.file.Paths.get(ConfigFile.read(cfg).get("ack")),
                        "{\"ok\":false,\"error\":\"the process has no Swing event thread\"}");
            }
        };
        assertEquals(2, run("connect", connectOptions(NO_PID), fake));
        assertTrue(errText(), errText().contains("app: the process has no Swing event thread"));
        assertNull(RunningApp.read(home()));
        assertFalse(MachineLock.isHeld(home()));
    }

    @Test
    public void connectWithNoAnswerGives2() throws Exception {
        defaultSession();
        Fake fake = attacherFor(NO_PID);
        fake.body = null;
        AppCommand.callLimitMs = 300;
        assertEquals(2, run("connect", connectOptions(NO_PID), fake));
        assertTrue(errText(), errText().contains("app: no answer of the agent in 1 s"));
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void connectWhileAnApplicationRunsGives3() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.write(home(), record("started", NO_PID, null, Instant.now().toString()));
        Fake fake = attacherFor(NO_PID);
        assertEquals(3, run("connect", connectOptions(NO_PID), fake));
        assertTrue(errText(), errText().contains("app: the machine is busy: an application is running (" + session().toRealPath() + ")"));
        assertTrue(fake.loads.isEmpty());
    }

    @Test
    public void connectNeedsItsOptions() throws Exception {
        defaultSession();
        assertEquals(2, run("connect", startOptions(), attacherFor(NO_PID)));
        assertTrue(errText(), errText().contains("app: --pid is missing"));
        Map<String, String> badPid = connectOptions(NO_PID);
        badPid.put("pid", "x");
        assertEquals(2, run("connect", badPid, attacherFor(NO_PID)));
        assertTrue(errText(), errText().contains("app: --pid is not a number: x"));
        Map<String, String> noSession = connectOptions(NO_PID);
        noSession.remove("session");
        assertEquals(2, run("connect", noSession, attacherFor(NO_PID)));
        assertTrue(errText(), errText().contains("app: --session is missing"));
    }

    @Test
    public void disconnectFreesTheLockAndKeepsTheProcess() throws Exception {
        needProcessIds();
        tokenSession();
        Process app = attachableApp();
        long pid = ProcessIds.pid(app);
        Fake fake = attacherFor(pid);
        assertEquals(errText(), 0, run("connect", connectOptions(pid, "build", buildFolder().toString()), fake));
        assertTrue("the lock is held", waitForTheLock(home(), true));
        assertEquals(errText(), 0, run("disconnect", homeOnly(), fake));
        assertEquals(2, fake.loads.size());
        Map<String, String> cfg = ConfigFile.read(RunningApp.dir(home()).resolve("agent.cfg"));
        assertEquals(new HashSet<String>(Arrays.asList("mode", "ack", "agentId")), new HashSet<String>(cfg.keySet()));
        assertEquals("leave", cfg.get("mode"));
        assertNull(RunningApp.read(home()));
        assertFalse(Files.exists(RunningApp.dir(home()).resolve(RunningApp.FILE)));
        assertTrue("the lock is free", waitForTheLock(home(), false));
        assertTrue("the process lives", app.isAlive());
        assertFalse(MachineLock.isHeld(home()));
    }

    @Test
    public void disconnectOfAStartedApplicationGives2() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.write(home(), record("started", NO_PID, null, Instant.now().toString()));
        Fake fake = new Fake();
        assertEquals(2, run("disconnect", homeOnly(), fake));
        assertTrue(errText(), errText().contains("app: the tool started the application. Use app close."));
        assertTrue(fake.loads.isEmpty());
        assertNotNull(RunningApp.read(home()));
    }

    @Test
    public void disconnectWithoutAnAnswerKeepsTheRecordAndGives2() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.Record r = record("connected", NO_PID, null, Instant.now().toString());
        r.agentJar = agentJar().toString();
        RunningApp.write(home(), r);
        Fake fake = new Fake();
        AppCommand.callLimitMs = 300;
        assertEquals(2, run("disconnect", homeOnly(), fake));
        assertTrue(errText(), errText().contains("app: the agent did not answer; the application keeps the lock and the record stays."
                + " End the application, or run app disconnect again."));
        assertEquals(1, fake.loads.size());
        assertNotNull(RunningApp.read(home()));
        assertEquals(RunningApp.State.RUNNING, RunningApp.state(home()));
    }

    @Test
    public void disconnectWithNoApplicationGives0() throws Exception {
        assertEquals(errText(), 0, run("disconnect", homeOnly(), new Fake()));
        assertTrue(outText(), outText().contains("app: no running application"));
    }

    @Test
    public void disconnectDuringAJobGives3() throws Exception {
        java.io.Closeable machine = MachineLock.take(home(), 0, null, null);
        try {
            assertEquals(3, run("disconnect", homeOnly(), new Fake()));
            assertTrue(errText(), errText().contains("app: the machine is busy"));
        } finally {
            machine.close();
        }
    }

    @Test
    public void restartOfAStartedApplication() throws Exception {
        needProcessIds();
        defaultSession();
        Fake fake = new Fake();
        fake.body = new Load() {
            public void run(long pid, String argument) throws IOException {
                stopIfOwnChild(pid);
                writeAck(argument, pid);
            }
        };
        assertEquals(errText(), 0, run("start", startOptions(), fake));
        RunningApp.Record old = RunningApp.read(home());
        assertEquals(1, lines("before.marker"));
        assertEquals(errText(), 0, run("restart", closeOptions(), fake));
        RunningApp.Record r = RunningApp.read(home());
        assertNotNull(r);
        assertEquals("started", r.kind);
        assertTrue("a new pid", r.pid != old.pid);
        assertTrue("the old application is gone", gone(old.pid));
        assertEquals(1, lines("after.marker"));
        assertEquals(2, lines("before.marker"));
        assertEquals(RunningApp.State.RUNNING, RunningApp.state(home()));
        assertEquals(agentJar().toString(), r.agentJar);
        assertEquals(session().toRealPath().toString(), r.session);
        assertEquals(1, r.background.size());
        assertEquals(errText(), 0, run("close", homeOnly(), fake));
        assertEquals(2, lines("after.marker"));
        assertEquals(2, lines("before.marker"));
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void restartOfAConnectedApplicationEndsItAndStartsTheSuiteCommand() throws Exception {
        needProcessIds();
        tokenSession();
        Process app = attachableApp();
        long pid = ProcessIds.pid(app);
        Path build = buildFolder();
        Fake fake = attacherFor(pid);
        assertEquals(errText(), 0, run("connect", connectOptions(pid, "build", build.toString()), fake));
        assertTrue(waitForTheLock(home(), true));
        assertEquals(errText(), 0, run("restart", homeOnly(), fake));
        assertTrue("the process of the test is gone", app.waitFor(30, TimeUnit.SECONDS));
        RunningApp.Record r = RunningApp.read(home());
        assertNotNull(r);
        assertEquals("started", r.kind);
        assertNotNull(r.launcher);
        assertTrue(r.pid != pid);
        assertEquals(build.toString(), r.build);
        assertEquals(agentJar().toString(), r.agentJar);
        assertNotNull(r.suite);
        assertEquals(1, lines("before.marker"));
        assertEquals("a connected application has no after command", 0, lines("after.marker"));
        assertEquals(RunningApp.State.RUNNING, RunningApp.state(home()));
    }

    @Test
    public void restartDoesNotStopAProcessThatHasNoPidStarted() throws Exception {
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
        final Process holder = RunningAppTest.hold(home());
        holders.add(holder);
        RunningApp.Record old = record("connected", pid, null, Instant.now().minusSeconds(3600).toString());
        old.agentJar = agentJar().toString();
        RunningApp.write(home(), old);
        Fake fake = new Fake();
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                writeAck(argument, p);
            }
        };
        AppCommand.stopWaitMs = 300;
        // the lock is freed after the force stop has run (and has left the newer process alone)
        Thread freeLater = new Thread() {
            public void run() {
                try {
                    Thread.sleep(1000);
                    RunningAppTest.free(holder);
                } catch (Exception e) {
                    // the test fails on its asserts
                }
            }
        };
        freeLater.start();
        assertEquals(errText(), 0, run("restart", homeOnly(), fake));
        freeLater.join();
        assertTrue("the newer process lives", other.isAlive());
        RunningApp.Record r = RunningApp.read(home());
        assertEquals("started", r.kind);
        assertTrue(r.pid != pid);
        assertEquals(1, lines("before.marker"));
    }

    @Test
    public void restartOfAnEndedApplicationCleansUpAndStartsIt() throws Exception {
        needProcessIds();
        defaultSession();
        RunningApp.Record old = record("started", NO_PID, null, Instant.now().toString());
        old.agentJar = agentJar().toString();
        RunningApp.write(home(), old); // no lock holder: the application has ended
        Fake fake = new Fake();
        assertEquals(errText(), 0, run("restart", homeOnly(), fake));
        assertTrue(errText() + outText(), (errText() + outText()).contains("app: restart: the application had ended"));
        assertEquals("the clean-up ran the after commands", 1, lines("after.marker"));
        assertEquals(1, lines("before.marker"));
        assertTrue("no stop call", fake.loads.isEmpty());
        RunningApp.Record r = RunningApp.read(home());
        assertNotNull(r);
        assertEquals("started", r.kind);
        assertTrue(r.pid != NO_PID);
        assertEquals(RunningApp.State.RUNNING, RunningApp.state(home()));
    }

    @Test
    public void theStopCallTextSaysForceOnlyWhenAForceCanFollow() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.Record r = record("connected", NO_PID, null, Instant.now().toString());
        r.agentJar = agentJar().toString();
        RunningApp.write(home(), r); // no launcher, no pidStarted: no force stop exists
        Fake fake = new Fake();
        fake.body = new Load() {
            public void run(long p, String argument) {
                throw new IllegalStateException("load broke");
            }
        };
        AppCommand.forceWaitMs = 200;
        assertEquals(2, run("restart", homeOnly(), fake));
        assertTrue(errText(), errText().contains("app: the stop call failed: load broke"));
        assertFalse(errText(), errText().contains("stopped by force"));
        assertTrue(errText(), errText().contains("app: the application did not end"));
    }

    @Test
    public void restartWithTheLockStillHeldGives2() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.Record old = record("started", NO_PID, null, Instant.now().toString());
        old.agentJar = agentJar().toString();
        RunningApp.write(home(), old);
        Fake fake = new Fake();
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                writeAck(argument, p);
            }
        };
        AppCommand.stopWaitMs = 200;
        AppCommand.forceWaitMs = 200;
        assertEquals(2, run("restart", homeOnly(), fake));
        assertTrue(errText(), errText().contains("app: the application did not end"));
        assertNotNull(RunningApp.read(home()));
        assertFalse(Files.exists(marker("before.marker")));
    }

    @Test
    public void restartWithABadSessionGives2AndStopsNothing() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.Record old = record("connected", NO_PID, null, Instant.now().toString());
        old.session = root().resolve("gone").toString();
        old.agentJar = agentJar().toString();
        RunningApp.write(home(), old);
        Fake fake = new Fake();
        assertEquals(2, run("restart", homeOnly(), fake));
        assertTrue(errText(), errText().startsWith("app: "));
        assertTrue(fake.loads.isEmpty());
        assertNotNull(RunningApp.read(home()));
    }

    @Test
    public void restartWithNoApplicationGives2() throws Exception {
        assertEquals(2, run("restart", homeOnly(), new Fake()));
        assertTrue(errText(), errText().contains("app: no running application to restart"));
    }

    @Test
    public void restartDuringAJobGives3() throws Exception {
        defaultSession();
        java.io.Closeable machine = MachineLock.take(home(), 0, null, null);
        try {
            assertEquals(3, run("restart", closeOptions(), new Fake()));
            assertTrue(errText(), errText().contains("app: the machine is busy"));
        } finally {
            machine.close();
        }
    }

    @Test
    public void theNewSubCommandsRefuseForeignOptions() throws Exception {
        assertEquals(2, run("disconnect", startOptions(), new Fake()));
        assertTrue(errText(), errText().contains("app: --session is not permitted with disconnect"));
        assertEquals(2, run("restart", connectOptions(NO_PID), new Fake()));
        assertTrue(errText(), errText().contains("app: --session is not permitted with restart"));
        assertEquals(2, run("connect", connectOptions(5, "x", "y"), new Fake()));
        assertTrue(errText(), errText().contains("app: --x is not permitted with connect"));
    }

    // ---- the force stop of pid needs its exact start time (final review I-1) ---------------------

    /** A process of the test that plays a process of another user: the force stop must leave it alone. */
    private Process otherProcess() throws Exception {
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(FakeCommand.class.getName());
        cmd.add("sleep");
        cmd.add("60000");
        Process other = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        others.add(other);
        return other;
    }

    /** A started record that names {@code pid} with the given {@code pidStarted}, and a lock that stays held. */
    private Fake forceRecord(long pid, String pidStarted) throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.Record r = record("started", pid, null, Instant.now().toString());
        r.pidStarted = pidStarted;
        r.agentJar = agentJar().toString();
        RunningApp.write(home(), r);
        Fake fake = new Fake();
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                writeAck(argument, p);
            }
        };
        AppCommand.stopWaitMs = 300;
        AppCommand.forceWaitMs = 300;
        return fake;
    }

    @Test
    public void forceDoesNotStopAPidWithoutPidStarted() throws Exception {
        needProcessIds();
        Process other = otherProcess();
        Fake fake = forceRecord(ProcessIds.pid(other), null);
        assertEquals(2, run("close", homeOnly(), fake));
        assertTrue(errText(), errText().contains("app: the application did not end"));
        assertTrue("the other process lives", other.isAlive());
        assertNotNull(RunningApp.read(home()));
    }

    @Test
    public void forceDoesNotStopAPidWithAWrongPidStarted() throws Exception {
        needProcessIds();
        Process other = otherProcess();
        Fake fake = forceRecord(ProcessIds.pid(other), Instant.now().minusSeconds(3600).toString());
        assertEquals(2, run("close", homeOnly(), fake));
        assertTrue("the other process lives", other.isAlive());
    }

    @Test
    public void forceStopsAPidWithItsExactPidStarted() throws Exception {
        needProcessIds();
        Process other = otherProcess();
        long pid = ProcessIds.pid(other);
        Fake fake = forceRecord(pid, ProcessIds.started(pid));
        assertEquals("the lock stays held by the fake holder", 2, run("close", homeOnly(), fake));
        assertTrue("the process with the exact start time is stopped", other.waitFor(30, TimeUnit.SECONDS));
    }

    @Test
    public void connectRefusesAnAnswerThatNamesAnotherPid() throws Exception {
        defaultSession();
        Fake fake = attacherFor(NO_PID);
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                writeAck(argument, Long.MAX_VALUE - 2);
            }
        };
        assertEquals(2, run("connect", connectOptions(NO_PID), fake));
        assertTrue(errText(), errText().contains("app: the agent answered for the process " + (Long.MAX_VALUE - 2) + ", not for the process " + NO_PID));
        assertNull(RunningApp.read(home()));
    }

    @Test
    public void startRefusesAnAnswerThatNamesAProcessOutsideTheLauncher() throws Exception {
        needProcessIds();
        session("--answer-pid=" + (Long.MAX_VALUE - 3), null, "{}");
        assertEquals(2, run("start", startOptions(), new Fake()));
        assertTrue(errText(), errText().contains("app: the application did not start: the agent answered for the process "
                + (Long.MAX_VALUE - 3) + ", which is not the application that was started"));
        assertNull(RunningApp.read(home()));
        assertTrue(Files.exists(marker("after.marker")));
        long pid = appPidFromLog();
        assertTrue(pid > 0);
        assertTrue("the process that the tool started is gone", gone(pid));
    }

    @Test
    public void closeWithAJarOfTheRecordThatIsGoneGives2AndStopsNothing() throws Exception {
        needProcessIds();
        Process other = otherProcess();
        long pid = ProcessIds.pid(other);
        Fake fake = forceRecord(pid, ProcessIds.started(pid));
        RunningApp.Record r = RunningApp.read(home());
        r.agentJar = root().resolve("gone.jar").toString();
        RunningApp.write(home(), r);
        assertEquals(2, run("close", homeOnly(), fake));
        assertTrue(errText(), errText().contains("app: the agent jar of the record is not a file: " + root().resolve("gone.jar") + ": give --agent"));
        assertTrue(fake.loads.isEmpty());
        assertTrue("no force stop", other.isAlive());
        assertNotNull(RunningApp.read(home()));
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

    // ---- a held lock without a record (final review M-2, N-3, D-4) ------------------------------------

    private static final String HELD_TEXT = "app: an application holds the application lock and has no record. End that application,"
            + " or leave it with: app disconnect --pid <pid> --agent <agent jar>";

    private Process holdWithoutARecord() throws Exception {
        Process h = RunningAppTest.hold(home());
        holders.add(h);
        assertFalse(Files.exists(RunningApp.dir(home()).resolve(RunningApp.FILE)));
        return h;
    }

    @Test
    public void startWhileALockIsHeldWithoutARecordGives3AndSaysWhatToDo() throws Exception {
        defaultSession();
        holdWithoutARecord();
        assertEquals(3, run("start", startOptions(), new Fake()));
        assertTrue(errText(), errText().contains("app: the machine is busy: an application is running (no record of its session)"));
        assertTrue(errText(), errText().contains(HELD_TEXT));
        assertFalse(Files.exists(marker("before.marker")));
    }

    @Test
    public void connectWhileALockIsHeldWithoutARecordGives3AndSaysWhatToDo() throws Exception {
        defaultSession();
        holdWithoutARecord();
        Fake fake = attacherFor(NO_PID);
        assertEquals(3, run("connect", connectOptions(NO_PID), fake));
        assertTrue(errText(), errText().contains(HELD_TEXT));
        assertTrue("no call", fake.loads.isEmpty());
    }

    @Test
    public void closeAndRestartWhileALockIsHeldWithoutARecordGive2AndStopNothing() throws Exception {
        defaultSession();
        Process h = holdWithoutARecord();
        Fake fake = new Fake();
        assertEquals(2, run("close", closeOptions(), fake));
        assertTrue(errText(), errText().contains(HELD_TEXT));
        assertEquals(2, run("restart", closeOptions(), fake));
        assertTrue(errText(), errText().contains(HELD_TEXT));
        assertTrue(fake.loads.isEmpty());
        assertTrue(h.isAlive());
    }

    @Test
    public void disconnectWithoutAPidWhileALockIsHeldWithoutARecordGives2() throws Exception {
        defaultSession();
        holdWithoutARecord();
        Fake fake = new Fake();
        assertEquals(2, run("disconnect", closeOptions(), fake));
        assertTrue(errText(), errText().contains(HELD_TEXT));
        assertTrue(fake.loads.isEmpty());
    }

    @Test
    public void disconnectWithAPidLeavesTheApplicationThatHoldsTheLockWithoutARecord() throws Exception {
        needProcessIds();
        tokenSession();
        Process app = attachableApp();
        long pid = ProcessIds.pid(app);
        Fake fake = attacherFor(pid);
        // the state of M-2: the agent holds the lock, the record is gone
        assertEquals(errText(), 0, run("connect", connectOptions(pid, "build", buildFolder().toString()), fake));
        assertTrue(waitForTheLock(home(), true));
        RunningApp.delete(home());
        assertEquals(RunningApp.State.HELD_NO_RECORD, RunningApp.state(home()));
        Map<String, String> o = closeOptions();
        o.put("pid", Long.toString(pid));
        assertEquals(errText(), 0, run("disconnect", o, fake));
        assertTrue(outText(), outText().contains("app: disconnected"));
        assertEquals("leave", ConfigFile.read(RunningApp.dir(home()).resolve("agent.cfg")).get("mode"));
        assertTrue("the lock is free", waitForTheLock(home(), false));
        assertTrue("the process lives", app.isAlive());
    }

    @Test
    public void disconnectWithAPidThatIsNotInTheListGives2() throws Exception {
        defaultSession();
        holdWithoutARecord();
        Fake fake = new Fake();
        Map<String, String> o = closeOptions();
        o.put("pid", Long.toString(NO_PID));
        assertEquals(2, run("disconnect", o, fake));
        assertTrue(errText(), errText().contains("app: no Java process " + NO_PID + " of this user"));
        assertTrue(fake.loads.isEmpty());
    }

    @Test
    public void disconnectWithAPidAndNoAgentGives2() throws Exception {
        defaultSession();
        holdWithoutARecord();
        Map<String, String> o = homeOnly();
        o.put("pid", Long.toString(NO_PID));
        assertEquals(2, run("disconnect", o, attacherFor(NO_PID)));
        assertTrue(errText(), errText().contains("app: --agent is missing"));
    }

    @Test
    public void disconnectWithAPidWhenARecordExistsGives2() throws Exception {
        defaultSession();
        holders.add(RunningAppTest.hold(home()));
        RunningApp.Record r = record("connected", NO_PID, null, Instant.now().toString());
        r.agentJar = agentJar().toString();
        RunningApp.write(home(), r);
        Fake fake = attacherFor(NO_PID);
        Map<String, String> o = closeOptions();
        o.put("pid", Long.toString(NO_PID));
        assertEquals(2, run("disconnect", o, fake));
        assertTrue(errText(), errText().contains("app: --pid is only for an application that has no record"));
        assertTrue(fake.loads.isEmpty());
        assertNotNull(RunningApp.read(home()));
    }

    @Test
    public void connectLeavesWhenTheRecordCannotBeWritten() throws Exception {
        needProcessIds();
        tokenSession();
        Process app = attachableApp();
        long pid = ProcessIds.pid(app);
        Fake fake = attacherFor(pid);
        // a folder in the place of the record file: the write fails after the agent took the lock
        Files.createDirectories(RunningApp.dir(home()).resolve(RunningApp.FILE));
        assertEquals(2, run("connect", connectOptions(pid, "build", buildFolder().toString()), fake));
        assertTrue(errText(), errText().contains("app: cannot write the record of the application:"));
        assertTrue(errText(), errText().contains("the agent left the application"));
        assertEquals(2, fake.loads.size());
        assertEquals("leave", ConfigFile.read(RunningApp.dir(home()).resolve("agent.cfg")).get("mode"));
        assertTrue("the lock is free", waitForTheLock(home(), false));
        assertTrue("the process lives", app.isAlive());
    }

    @Test
    public void connectLeavesWhenTheAnswerNamesAnotherPid() throws Exception {
        defaultSession();
        Fake fake = attacherFor(NO_PID);
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                if (fake.loads.size() == 1) writeAck(argument, Long.MAX_VALUE - 2); // the leave call gets no answer
            }
        };
        AppCommand.callLimitMs = 300;
        assertEquals(2, run("connect", connectOptions(NO_PID), fake));
        assertTrue(errText(), errText().contains("app: the agent answered for the process " + (Long.MAX_VALUE - 2) + ", not for the process " + NO_PID));
        assertEquals("a second call: leave", 2, fake.loads.size());
        assertEquals("leave", ConfigFile.read(RunningApp.dir(home()).resolve("agent.cfg")).get("mode"));
        assertTrue(errText(), errText().contains("the agent of the process " + NO_PID + " did not answer to leave"));
    }

    @Test
    public void startRefusesAForeignAnswerAndTellsThatAgentToLeave() throws Exception {
        needProcessIds();
        session("--answer-pid=" + (Long.MAX_VALUE - 3), null, "{}");
        Fake fake = new Fake();
        fake.vms.add(new Attach.Vm(Long.MAX_VALUE - 3, "x"));
        AppCommand.callLimitMs = 300;
        assertEquals(2, run("start", startOptions(), fake));
        assertTrue(errText(), errText().contains("which is not the application that was started"));
        assertEquals("leave to the answering process", 1, fake.loads.size());
        assertEquals("leave", ConfigFile.read(RunningApp.dir(home()).resolve("agent.cfg")).get("mode"));
        assertTrue(errText(), errText().contains("the agent of the process " + (Long.MAX_VALUE - 3) + " did not answer to leave"));
    }

    @Test
    public void startSendsNoLeaveToAnAnsweringProcessThatIsNotInTheList() throws Exception {
        needProcessIds();
        session("--answer-pid=" + (Long.MAX_VALUE - 3), null, "{}");
        Fake fake = new Fake();
        assertEquals(2, run("start", startOptions(), fake));
        assertTrue(errText(), errText().contains("which is not the application that was started"));
        assertTrue("no agent jar is loaded into a process that the list does not show", fake.loads.isEmpty());
        assertTrue(errText(), errText().contains("the agent of the process " + (Long.MAX_VALUE - 3) + " did not answer to leave"));
    }

    @Test
    public void disconnectWithAPidOfAProcessThatDoesNotHoldTheLockGives2() throws Exception {
        defaultSession();
        holdWithoutARecord();
        long other = Long.MAX_VALUE - 9;
        Fake fake = new Fake();
        fake.vms.add(new Attach.Vm(other, "an.ide.Main"));
        fake.body = new Load() {
            public void run(long p, String argument) throws IOException {
                writeAck(argument, other); // the agent of a JVM that holds no lock answers ok
            }
        };
        AppCommand.leaveWaitMs = 300;
        Map<String, String> o = closeOptions();
        o.put("pid", Long.toString(other));
        assertEquals(2, run("disconnect", o, fake));
        assertFalse(outText(), outText().contains("app: disconnected"));
        assertTrue(errText(), errText().contains("app: the process " + other + " does not hold the application lock; the lock is still held"));
        assertEquals(1, fake.loads.size());
    }

    @Test
    public void anAgentJarThatTheCodePageCannotCarryGivesT1() throws Exception {
        Path jar = Files.createDirectories(root().resolve("a\u011F")).resolve("smoker-agent.jar");
        write(jar, "bytes");
        Map<String, String> o = homeOnly();
        o.put("agent", jar.toString());
        Fake f = new Fake();
        CodePage.testCharset = Charset.forName("windows-1252");
        try {
            assertEquals(2, run("close", o, f));
        } finally {
            CodePage.testCharset = null;
        }
        assertTrue(errText(), errText().contains("app: the code page windows-1252 of this PC cannot carry the character U+11F in the path of the agent jar: " + jar.toAbsolutePath() + ". Put smoker-agent.jar in a folder with an ASCII path."));
        assertTrue(f.loads.isEmpty());
        assertNull(RunningApp.read(home()));
    }
}
