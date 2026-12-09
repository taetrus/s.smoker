package smoker.cli;

import java.nio.charset.Charset;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import smoker.core.io.ArgCode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The running application for the server (WP-15, R-84). No test stops a real process: the starter is a fake, and each record has the
 * process id {@link #NO_PID} (no real process has it).
 */
public class UiAppTest {

    static final long NO_PID = Long.MAX_VALUE;
    /** A process id of the fake list. The server never stops a process by its id. */
    static final long LISTED = Long.MAX_VALUE - 7;

    /** A process that ends when the test says, with an exit code. */
    static final class ChildProcess extends Process {
        private final CountDownLatch ended = new CountDownLatch(1);
        private volatile int code;

        void end(int exit) {
            code = exit;
            ended.countDown();
        }

        @Override
        public OutputStream getOutputStream() {
            return new java.io.ByteArrayOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public InputStream getErrorStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public int waitFor() throws InterruptedException {
            ended.await();
            return code;
        }

        @Override
        public int exitValue() {
            if (ended.getCount() > 0) throw new IllegalThreadStateException();
            return code;
        }

        @Override
        public boolean isAlive() {
            return ended.getCount() > 0;
        }

        @Override
        public void destroy() {
            end(143);
        }
    }

    static final class Starter implements UiRuns.Starter {
        final List<List<String>> commands = new ArrayList<List<String>>();
        final List<ChildProcess> processes = new ArrayList<ChildProcess>();
        final List<Path> outputs = new ArrayList<Path>();
        /** Written to the output file at each start (the output of the child). */
        String output = "";

        @Override
        public synchronized Process start(List<String> command, Path output) throws IOException {
            commands.add(new ArrayList<String>(command));
            outputs.add(output);
            Files.write(output, this.output.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            ChildProcess p = new ChildProcess();
            processes.add(p);
            return p;
        }

        synchronized ChildProcess last() {
            return processes.get(processes.size() - 1);
        }
    }

    static final class FakeAttacher implements Attach.Attacher {
        public List<Attach.Vm> list() {
            return Arrays.asList(new Attach.Vm(LISTED, "org.example.Main"), new Attach.Vm(LISTED - 1, "smoker.cli.Main ui"));
        }

        public Properties properties(long pid) {
            return new Properties();
        }

        public void load(long pid, Path agentJar, String argument) {
            throw new AssertionError("the server loads no agent");
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private Path home;
    private Path agent;
    private Path folder;
    private SessionList list;
    private Starter starter;
    private UiApp app;
    private FileChannel held;
    private FileLock lock;

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        home = root.resolve("home");
        agent = root.resolve("agent.jar");
        Files.write(agent, new byte[0]);
        folder = Files.createDirectories(root.resolve("s1"));
        SessionFile.write(folder, "Session One", null, 20, null);
        Files.write(folder.resolve("suite.json"), "{\"app\":\"x\",\"scenarios\":[]}".getBytes(StandardCharsets.UTF_8));
        list = new SessionList(home);
        starter = new Starter();
        app = new UiApp(home, agent, starter, new FakeAttacher(), list);
    }

    @After
    public void tearDown() throws Exception {
        for (ChildProcess p : starter.processes) p.end(0);
        release();
    }

    private void release() throws IOException {
        if (lock != null) lock.release();
        if (held != null) held.close();
        lock = null;
        held = null;
    }

    private RunningApp.Record record(String kind, String session) {
        RunningApp.Record r = new RunningApp.Record();
        r.schemaVersion = 1;
        r.kind = kind;
        r.session = session;
        r.pid = NO_PID;
        r.since = Instant.now().toString();
        r.name = "org.example.Main -x";
        r.java = "1.8.0_341";
        r.agentId = "a";
        r.build = root.resolve("builds").resolve("second").toString();
        return r;
    }

    private void write(RunningApp.Record r) throws IOException {
        RunningApp.write(home, r);
    }

    private void hold() throws IOException {
        Path f = RunningApp.dir(home).resolve(RunningApp.LOCK);
        Files.createDirectories(f.getParent());
        held = FileChannel.open(f, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        lock = held.tryLock();
        assertNotNull(lock);
    }

    private void waitUntilIdle() throws Exception {
        long end = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < end) {
            if (!"working".equals(app.state(null).state)) return;
            Thread.sleep(10);
        }
        fail("the child did not end");
    }

    @Test
    public void theStateFollowsTheFolder() throws Exception {
        UiApp.AppState s = app.state(folder);
        assertTrue(s.available);
        assertEquals("none", s.state);
        assertEquals(Boolean.FALSE, s.own);
        assertNull(s.kind);

        write(record("started", folder.toString()));
        hold();
        s = app.state(folder);
        assertEquals("running", s.state);
        assertEquals("started", s.kind);
        assertEquals(Boolean.TRUE, s.own);
        assertEquals(Long.valueOf(NO_PID), s.pid);
        assertEquals("org.example.Main -x", s.name);
        assertEquals("1.8.0_341", s.java);
        assertEquals("second", s.build);
        assertNotNull(s.since);
        assertNull(app.state(null).own);
        assertTrue(app.runningFor(folder));
        assertFalse(app.runningForAnother(folder));

        write(record("connected", root.resolve("other").toString()));
        s = app.state(folder);
        assertEquals("connected", s.kind);
        assertEquals(Boolean.FALSE, s.own);
        assertFalse(app.runningFor(folder));
        assertTrue(app.runningForAnother(folder));

        release();
        s = app.state(folder);
        assertEquals("ended", s.state);
        assertFalse(app.runningFor(folder));
        assertFalse(app.runningForAnother(folder));
    }

    @Test
    public void aHeldLockWithoutARecordIsHeld() throws Exception {
        hold();
        UiApp.AppState s = app.state(folder);
        assertEquals("held", s.state);
        assertNull(s.kind);
        assertNull(s.session);
        assertNull(s.pid);
        assertEquals(Boolean.FALSE, s.own);
        assertFalse(app.runningFor(folder));
        assertFalse(app.runningForAnother(folder));
        assertTrue(app.heldWithoutRecord());
        release();
        assertEquals("none", app.state(folder).state);
        assertFalse(app.heldWithoutRecord());
    }

    @Test
    public void aDamagedRecordGivesNo500() throws Exception {
        Files.createDirectories(RunningApp.dir(home));
        Files.write(RunningApp.dir(home).resolve(RunningApp.FILE), "{ not json".getBytes(StandardCharsets.UTF_8));
        hold();
        UiApp.AppState s = app.state(folder);
        assertEquals("running", s.state);
        assertNull(s.session);
        assertNull(s.folder);
        assertNull(s.kind);
        assertEquals(Boolean.FALSE, s.own);
        assertTrue(app.runningForAnother(folder));
        release();
        assertEquals("ended", app.state(folder).state);
    }

    @Test
    public void theSessionIsARefWhenItIsInTheList() throws Exception {
        list.add(folder, "Session One");
        write(record("started", folder.toString()));
        hold();
        UiApp.AppState s = app.state(null);
        assertNotNull(s.session);
        assertEquals("Session One", s.session.name);
        assertEquals(list.entries().get(0).id, s.session.id);
        assertNull(s.folder);
    }

    @Test
    public void theFolderShowsWhenItIsNot() throws Exception {
        write(record("started", folder.toString()));
        hold();
        UiApp.AppState s = app.state(null);
        assertNull(s.session);
        assertEquals(folder.toString(), s.folder);
    }

    @Test
    public void aSecondRequestIs409() throws Exception {
        app.start(folder, null);
        try {
            app.close();
            fail("a second request must be refused");
        } catch (UiRuns.Refused e) {
            assertEquals("app: a request is in progress", e.getMessage());
        }
        assertEquals(1, starter.commands.size());
        starter.last().end(0);
        waitUntilIdle();
        app.close();
        assertEquals(2, starter.commands.size());
    }

    @Test
    public void aHeldLockWithoutARecordRefusesEachRequestAndStartsNoChild() throws Exception {
        hold();
        UiRuns.Refused e = null;
        try {
            app.start(folder, null);
        } catch (UiRuns.Refused x) {
            e = x;
        }
        assertNotNull(e);
        assertEquals("app: an application holds the application lock and has no record", e.getMessage());
        try {
            app.close();
            fail("refused");
        } catch (UiRuns.Refused x) {
            assertEquals("app: an application holds the application lock and has no record", x.getMessage());
        }
        assertEquals(0, starter.commands.size());
    }

    @Test
    public void workingShowsTheVerb() throws Exception {
        app.restart();
        UiApp.AppState s = app.state(null);
        assertEquals("working", s.state);
        assertEquals("restart", s.busy);
        starter.last().end(0);
        waitUntilIdle();
        s = app.state(null);
        assertEquals("none", s.state);
        assertNull(s.busy);
        assertNull(s.lastError);
    }

    @Test
    public void aFailedChildGivesLastError() throws Exception {
        starter.output = "noise\napp: this line comes first\napp: no answer of the agent in 60 s\nat the end\n";
        app.start(folder, null);
        starter.last().end(2);
        waitUntilIdle();
        assertEquals("app: no answer of the agent in 60 s", app.state(null).lastError);
        starter.output = "";
        app.close();
        assertNull("the next request clears it", app.state(null).lastError);
        starter.last().end(0);
        waitUntilIdle();
        assertNull(app.state(null).lastError);
    }

    @Test
    public void theChildCommandOfEachRequest() throws Exception {
        Path build = root.resolve("builds").resolve("second");
        String[] head = {UiRuns.javaCommand(), "-cp", System.getProperty("java.class.path"), "smoker.cli.Main", "app"};
        app.start(folder, build);
        assertEquals(command(head, "start", "--home", home.toString(), "--session", folder.toString(), "--agent", agent.toString(),
                "--build", build.toString()), starter.commands.get(0));
        assertEquals(RunningApp.dir(home).resolve(UiApp.LOG), starter.outputs.get(0));
        starter.last().end(0);
        waitUntilIdle();
        app.start(folder, null);
        assertEquals(command(head, "start", "--home", home.toString(), "--session", folder.toString(), "--agent", agent.toString()),
                starter.commands.get(1));
        starter.last().end(0);
        waitUntilIdle();
        app.connect(folder, LISTED, build);
        assertEquals(command(head, "connect", "--home", home.toString(), "--session", folder.toString(), "--agent", agent.toString(),
                "--pid", Long.toString(LISTED), "--build", build.toString()), starter.commands.get(2));
        starter.last().end(0);
        waitUntilIdle();
        app.close();
        assertEquals(command(head, "close", "--home", home.toString()), starter.commands.get(3));
        starter.last().end(0);
        waitUntilIdle();
        app.disconnect();
        assertEquals(command(head, "disconnect", "--home", home.toString()), starter.commands.get(4));
        starter.last().end(0);
        waitUntilIdle();
        app.restart();
        assertEquals(command(head, "restart", "--home", home.toString()), starter.commands.get(5));
    }

    private static List<String> command(String[] head, String... tail) {
        List<String> l = new ArrayList<String>(Arrays.asList(head));
        l.addAll(Arrays.asList(tail));
        return l;
    }

    @Test
    public void eachArgumentOfAnAppChildIsPlain() throws Exception {
        Path f = Files.createDirectories(root.resolve("Çağrı Ö"));
        app.start(f, null);
        List<String> c = starter.commands.get(0);
        int main = c.indexOf("smoker.cli.Main");
        assertEquals(ArgCode.MARK, c.get(main + 1));
        for (String w : c.subList(main + 1, c.size())) assertTrue(w, ArgCode.plain(w));
        List<String> back = Arrays.asList(ArgCode.decodeArgs(c.subList(main + 1, c.size()).toArray(new String[0])));
        assertEquals("app", back.get(0));
        assertEquals("start", back.get(1));
        assertEquals(f.toString(), back.get(back.indexOf("--session") + 1));
        starter.last().end(0);
        waitUntilIdle();
        app.connect(f, LISTED, null);
        c = starter.commands.get(1);
        back = Arrays.asList(ArgCode.decodeArgs(c.subList(c.indexOf("smoker.cli.Main") + 1, c.size()).toArray(new String[0])));
        assertEquals("connect", back.get(1));
        assertEquals(Long.toString(LISTED), back.get(back.indexOf("--pid") + 1));
    }

    @Test
    public void connectWithAPidThatIsNotInTheListIs400() throws Exception {
        try {
            app.connect(folder, 99999, null);
            fail("a pid that is not in the list must be refused");
        } catch (UiRecord.Invalid e) {
            assertEquals("app: no Java process 99999 in the list", e.getMessage());
            assertEquals("pid", e.field);
        }
        assertEquals(0, starter.commands.size());
        // the tool and the server itself are not in the list (AppCommand.connectable)
        try {
            app.connect(folder, LISTED - 1, null);
            fail("the tool is not in the list");
        } catch (UiRecord.Invalid e) {
            assertEquals(0, starter.commands.size());
        }
    }

    @Test
    public void notAvailableWithoutTheAttachModule() throws Exception {
        UiApp none = new UiApp(home, agent, starter, null, list);
        assertFalse(none.state(null).available);
        String text = "app: this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)";
        try {
            none.start(folder, null);
            fail();
        } catch (UiRuns.Refused e) {
            assertEquals(text, e.getMessage());
        }
        try {
            none.connect(folder, LISTED, null);
            fail();
        } catch (UiRuns.Refused e) {
            assertEquals(text, e.getMessage());
        }
        try {
            none.close();
            fail();
        } catch (UiRuns.Refused e) {
            assertEquals(text, e.getMessage());
        }
        try {
            none.processes();
            fail();
        } catch (UiRuns.Refused e) {
            assertEquals(text, e.getMessage());
        }
        assertEquals(0, starter.commands.size());
    }

    @Test
    public void processesListTheConnectableOnes() throws Exception {
        List<Attach.Vm> l = app.processes();
        assertEquals(1, l.size());
        assertEquals(LISTED, l.get(0).pid);
    }

    @Test
    public void noAgentJarRefusesAStart() throws Exception {
        UiApp noAgent = new UiApp(home, null, starter, new FakeAttacher(), list);
        try {
            noAgent.start(folder, null);
            fail();
        } catch (UiRuns.Refused e) {
            assertEquals("app: the server knows no agent jar; start ui with --agent", e.getMessage());
        }
    }

    @Test
    public void anAgentJarThatTheCodePageCannotCarryGives409WithT1() throws Exception {
        Path jar = Files.createDirectories(root.resolve("a\u011F")).resolve("smoker-agent.jar");
        Files.write(jar, new byte[0]);
        UiApp other = new UiApp(home, jar, starter, new FakeAttacher(), list);
        CodePage.testCharset = Charset.forName("windows-1252");
        try {
            other.start(folder, null);
            fail("Refused expected");
        } catch (UiRuns.Refused e) {
            assertEquals("app: the code page windows-1252 of this PC cannot carry the character U+11F in the path of the agent jar: " + jar + ". Put smoker-agent.jar in a folder with an ASCII path.", e.getMessage());
        } finally {
            CodePage.testCharset = null;
        }
        assertTrue(starter.commands.isEmpty());
    }
}
