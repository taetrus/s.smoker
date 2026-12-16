package smoker.cli;

import java.nio.charset.Charset;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.ArgCode;
import smoker.core.io.Json;
import smoker.core.model.Action;
import smoker.core.model.Locator;
import smoker.core.model.Scenario;
import smoker.core.model.Step;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Start and stop of a run by the server (WP-11, R-54, R-56). The tests use a fake process that the test ends. */
public class UiRunsTest {

    /** A process that lives until the test ends it. */
    static final class FakeProcess extends Process {
        private final CountDownLatch ended = new CountDownLatch(1);
        final ByteArrayOutputStream input = new ByteArrayOutputStream();

        void end() {
            ended.countDown();
        }

        @Override
        public OutputStream getOutputStream() {
            return input;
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
            return 0;
        }

        @Override
        public int exitValue() {
            if (ended.getCount() > 0) throw new IllegalThreadStateException();
            return 0;
        }

        @Override
        public boolean isAlive() {
            return ended.getCount() > 0;
        }

        @Override
        public void destroy() {
            end();
        }
    }

    /** A starter for a test that must start no process: each start fails. */
    static final UiRuns.Starter REFUSE = new UiRuns.Starter() {
        @Override
        public Process start(List<String> command, Path output) throws IOException {
            throw new IOException("this test starts no process");
        }
    };

    /** Records each start and gives a fake process. */
    static final class FakeStarter implements UiRuns.Starter {
        final List<List<String>> commands = new ArrayList<List<String>>();
        final List<Path> outputs = new ArrayList<Path>();
        final List<FakeProcess> processes = new ArrayList<FakeProcess>();
        final List<Boolean> folderExisted = new ArrayList<Boolean>();
        IOException fail;

        @Override
        public synchronized Process start(List<String> command, Path output) throws IOException {
            commands.add(new ArrayList<String>(command));
            outputs.add(output);
            folderExisted.add(Files.isDirectory(output.getParent()));
            if (fail != null) {
                Files.write(output, "x".getBytes(StandardCharsets.UTF_8));
                throw fail;
            }
            FakeProcess p = new FakeProcess();
            processes.add(p);
            return p;
        }

        synchronized FakeProcess last() {
            return processes.get(processes.size() - 1);
        }

        synchronized int count() {
            return commands.size();
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private Path folder;
    private Path agent;
    private SessionList list;
    private FakeStarter starter;
    private UiRuns runs;

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        folder = session("s 1", "S1");
        agent = root.resolve("agent.jar");
        Files.write(agent, new byte[0]);
        list = new SessionList(root.resolve("home"));
        list.add(folder, "S1");
        starter = new FakeStarter();
        runs = new UiRuns(list, agent, starter, root.resolve("home"));
    }

    @After
    public void endProcesses() {
        for (FakeProcess p : starter.processes) p.end();
    }

    private Path session(String dir, String name) throws Exception {
        Path f = root.resolve(dir);
        Path scenarios = f.resolve("scenarios");
        Files.createDirectories(scenarios);
        SessionFile.write(f, name, null, 20, null);
        String suite = "{\"app\":\"java -jar app.jar\",\"workDir\":\"" + f.toString().replace("\\", "\\\\")
                + "\",\"scenarios\":[\"scenarios\"]}";
        Files.write(f.resolve("suite.json"), suite.getBytes(StandardCharsets.UTF_8));
        Scenario sc = new Scenario();
        sc.name = "Name";
        Locator l = new Locator();
        l.name = "demo.go";
        sc.steps.add(new Step("s001", "step s001", Action.click(l)));
        Json.write(scenarios.resolve("a.json"), sc);
        return f;
    }

    private SessionList.Entry entry(String id) throws Exception {
        return list.find(id);
    }

    private static String javaCommand() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        return java.nio.file.Paths.get(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString();
    }

    private void refused(String text, Callable0 c) throws Exception {
        try {
            c.call();
            fail("Refused expected: " + text);
        } catch (UiRuns.Refused e) {
            assertEquals(text, e.getMessage());
        }
    }

    private interface Callable0 {
        void call() throws Exception;
    }

    @Test
    public void theChildCommandIsRunSessionWithTheRunId() throws Exception {
        String id = runs.start(entry("s1"));
        assertEquals(1, starter.count());
        assertEquals(Arrays.asList(javaCommand(), "-cp", System.getProperty("java.class.path"), "smoker.cli.Main", "run",
                "--session", folder.toString(), "--agent", agent.toString(), "--run-id", id,
                "--home", root.resolve("home").toString(), "--origin", "ui"), starter.commands.get(0));
        assertTrue(SessionRuns.isRunId(id));
        Path runFolder = folder.resolve("runs").resolve(id);
        assertTrue(Files.isDirectory(runFolder));
        assertTrue("the folder exists before the start", starter.folderExisted.get(0));
        assertEquals(runFolder.resolve(SessionRuns.CLI_OUTPUT), starter.outputs.get(0));
    }

    /** Makes the suite of the session use {build} and gives session.json a build section; returns the build folder. */
    private Path withBuilds(String defaultName, boolean token) throws Exception {
        Path dir = Files.createDirectories(root.resolve("builds"));
        Files.createDirectories(dir.resolve("4711"));
        Files.createDirectories(dir.resolve("4712"));
        String def = defaultName == null ? "" : ", \"default\": \"" + Files.createDirectories(dir.resolve(defaultName)).toString().replace("\\", "\\\\") + "\"";
        Files.write(folder.resolve("session.json"), ("{\"schemaVersion\": 1, \"name\": \"S1\", \"build\": {\"dir\": \""
                + dir.toString().replace("\\", "\\\\") + "\"" + def + "}}").getBytes(StandardCharsets.UTF_8));
        String suite = "{\"app\":\"" + (token ? "{build}/app" : "app") + "\",\"workDir\":\"" + folder.toString().replace("\\", "\\\\")
                + "\",\"scenarios\":[\"scenarios\"]}";
        Files.write(folder.resolve("suite.json"), suite.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private void invalid(String text, String build) throws Exception {
        try {
            runs.start(entry("s1"), build);
            fail("Invalid expected: " + text);
        } catch (UiRecord.Invalid e) {
            assertEquals(text, e.getMessage());
            assertEquals("build", e.field);
        }
        assertEquals(0, starter.count());
    }

    @Test
    public void onlyIsPassedToTheChild() throws Exception {
        Files.copy(folder.resolve("scenarios").resolve("a.json"), folder.resolve("scenarios").resolve("b.json"));
        runs.start(entry("s1"), null, Arrays.asList("a", "b"));
        List<String> w = starter.commands.get(0);
        List<String> c = Arrays.asList(ArgCode.decodeArgs(w.subList(w.indexOf("smoker.cli.Main") + 1, w.size()).toArray(new String[0])));
        assertEquals("a,b", c.get(c.indexOf("--only") + 1));
    }

    @Test
    public void anOnlyKeyThatIsNotInTheSuiteGives400WithTheFieldOnly() throws Exception {
        for (List<String> only : Arrays.asList(Arrays.asList("nope"), Arrays.<String>asList())) {
            try {
                runs.start(entry("s1"), null, only);
                fail("Invalid expected");
            } catch (UiRecord.Invalid e) {
                assertEquals("only", e.field);
            }
        }
        assertEquals(0, starter.count());
    }

    /** F-53: the child gets the keys as one text with commas, so a key with a comma would become two keys. */
    @Test
    public void anOnlyKeyWithACommaGives400() throws Exception {
        Files.copy(folder.resolve("scenarios").resolve("a.json"), folder.resolve("scenarios").resolve("x,y.json"));
        try {
            runs.start(entry("s1"), null, Arrays.asList("x,y"));
            fail("Invalid expected");
        } catch (UiRecord.Invalid e) {
            assertEquals("only", e.field);
            assertEquals("run: the scenario key x,y has a comma; rename the scenario to run it alone", e.getMessage());
        }
        assertEquals(0, starter.count());
    }

    /** F-58: the child reads a key that starts with -- as an option. */
    @Test
    public void anOnlyKeyWithTwoLeadingDashesGives400() throws Exception {
        Files.copy(folder.resolve("scenarios").resolve("a.json"), folder.resolve("scenarios").resolve("--x.json"));
        try {
            runs.start(entry("s1"), null, Arrays.asList("--x"));
            fail("Invalid expected");
        } catch (UiRecord.Invalid e) {
            assertEquals("only", e.field);
            assertEquals("run: the scenario key --x starts with --; rename the scenario to run it alone", e.getMessage());
        }
        assertEquals(0, starter.count());
    }

    @Test
    public void theChildGetsTheHomeAsOneArgument() throws Exception {
        Path home = root.resolve("h ö me");
        runs = new UiRuns(list, agent, starter, home);
        runs.start(entry("s1"));
        List<String> w = starter.commands.get(0);
        List<String> c = Arrays.asList(ArgCode.decodeArgs(w.subList(w.indexOf("smoker.cli.Main") + 1, w.size()).toArray(new String[0])));
        assertEquals(home.toString(), c.get(c.indexOf("--home") + 1));
        assertEquals("ui", c.get(c.indexOf("--origin") + 1));
        assertEquals(c.size() - 1, c.indexOf("ui"));
    }

    @Test
    public void aListedBuildGivesBuildWithItsPath() throws Exception {
        Path dir = withBuilds(null, true);
        runs.start(entry("s1"), "4712");
        List<String> c = starter.commands.get(0);
        assertEquals("--build", c.get(c.size() - 2));
        assertEquals(dir.resolve("4712").toString(), c.get(c.size() - 1));
        assertEquals("ui", c.get(c.size() - 3));
    }

    @Test
    public void aBuildThatIsNotInTheListGives400WithTheFieldBuild() throws Exception {
        withBuilds(null, true);
        invalid("run: the build .. is not in the list", "..");
        invalid("run: the build C:\\x is not in the list", "C:\\x");
        invalid("run: the build nope is not in the list", "nope");
    }

    @Test
    public void tokenWithoutDefaultAndWithoutBuildGivesChooseABuild() throws Exception {
        withBuilds(null, true);
        invalid("run: choose a build", null);
        invalid("run: choose a build", "");
    }

    @Test
    public void aBuildForASuiteWithoutTheTokenGives400() throws Exception {
        withBuilds(null, false);
        invalid("run: the suite file has no {build}", "4711");
    }

    @Test
    public void theDefaultGivesNoBuildArgument() throws Exception {
        withBuilds("current", true);
        runs.start(entry("s1"), null);
        new UiRuns(list, agent, starter, root.resolve("home")).start(entry("s1"), "");
        assertEquals(2, starter.count());
        assertFalse(starter.commands.get(0).contains("--build"));
        assertFalse(starter.commands.get(1).contains("--build"));
    }

    @Test
    public void the400ComesBeforeTheBusy409() throws Exception {
        withBuilds(null, true);
        runs.start(entry("s1"), "4711");
        try {
            runs.start(entry("s1"), "nope");
            fail("Invalid expected");
        } catch (UiRecord.Invalid e) {
            assertEquals("build", e.field);
        }
        assertEquals(1, starter.count());
    }

    @Test
    public void eachArgumentOfTheChildIsPlain() throws Exception {
        Path home = root.resolve("Çağrı Ö").resolve("home");
        Path f = session("Çağrı Ö/s 1", "S2");
        list.add(f, "S2");
        UiRuns r = new UiRuns(list, agent, starter, home);
        r.start(entry("s2"));
        List<String> c = starter.commands.get(starter.count() - 1);
        int main = c.indexOf("smoker.cli.Main");
        assertEquals(ArgCode.MARK, c.get(main + 1));
        for (String w : c.subList(main + 1, c.size())) assertTrue(w, ArgCode.plain(w));
        List<String> back = Arrays.asList(ArgCode.decodeArgs(c.subList(main + 1, c.size()).toArray(new String[0])));
        assertEquals("run", back.get(0));
        assertEquals(f.toString(), back.get(back.indexOf("--session") + 1));
        assertEquals(home.toString(), back.get(back.indexOf("--home") + 1));
    }

    @Test
    public void asciiFoldersKeepThePresentCommand() throws Exception {
        org.junit.Assume.assumeTrue(smoker.core.io.ArgCode.plain(root.toAbsolutePath().toString()));
        runs.start(entry("s1"));
        assertFalse(starter.commands.get(0).contains(ArgCode.MARK));
    }

    @Test
    public void aSecondStartWhileTheChildLivesIsRefused() throws Exception {
        runs.start(entry("s1"));
        refused("run: a run is in progress", new Callable0() {
            public void call() throws Exception {
                runs.start(entry("s1"));
            }
        });
        assertEquals(1, starter.count());
    }

    @Test
    public void twoStartsAtTheSameMomentGiveOneChild() throws Exception {
        final CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<String>> f = new ArrayList<Future<String>>();
            for (int i = 0; i < 2; i++) {
                f.add(pool.submit(new java.util.concurrent.Callable<String>() {
                    public String call() throws Exception {
                        barrier.await();
                        try {
                            return runs.start(entry("s1"));
                        } catch (UiRuns.Refused e) {
                            return "refused: " + e.getMessage();
                        }
                    }
                }));
            }
            List<String> r = new ArrayList<String>();
            for (Future<String> x : f) r.add(x.get(10, TimeUnit.SECONDS));
            int refused = 0;
            for (String s : r) if (s.startsWith("refused: ")) refused++;
            assertEquals(r.toString(), 1, refused);
            assertEquals(1, starter.count());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void aRunOfAnotherProcessRefusesTheStart() throws Exception {
        Path other = session("s2", "S2");
        list.add(other, "S2");
        Path runFolder = other.resolve("runs").resolve("20240101-000000");
        Files.createDirectories(runFolder);
        try (Closeable lock = SessionRuns.lock(runFolder, 0)) {
            assertEquals("run: a run is in progress", refusal(entry("s1")));
            UiRuns.Active a = runs.active();
            assertNotNull(a);
            assertEquals("s2", a.sessionId);
            assertEquals("S2", a.sessionName);
            assertEquals("20240101-000000", a.runId);
        }
        assertEquals(0, starter.count());
        assertNull(runs.active());
        runs.start(entry("s1"));
    }

    private Path homeOf() {
        return root.resolve("home");
    }

    /** A wait file of a job and its held lock. The lock stays until the closeable closes. */
    private Closeable waitFile(String token, String json) throws Exception {
        Path w = Files.createDirectories(homeOf().resolve(MachineLock.WAIT));
        Files.write(w.resolve("wait-" + token + ".json"), json.getBytes(StandardCharsets.UTF_8));
        return SessionRuns.lock(w, "wait-" + token + ".lock", 0);
    }

    private static String q(Object o) {
        return o.toString().replace("\\", "\\\\");
    }

    private String waitJson(Path session, String origin, long since) {
        return "{\"session\":\"" + q(session) + "\",\"origin\":\"" + origin + "\",\"since\":" + since + ",\"limitS\":600}";
    }

    private UiRuns.RunPart part() throws Exception {
        return runs.runPart(SessionData.summary(entry("s1"), SessionRuns.LOCKED));
    }

    @Test
    public void aWaitingJobOfAListedSessionHasItsIdAndName() throws Exception {
        try (Closeable w = waitFile("0000aaaa", waitJson(folder, "pipeline 7", 5))) {
            List<UiRuns.Waiting> l = part().waiting;
            assertEquals(1, l.size());
            assertEquals("s1", l.get(0).sessionId);
            assertEquals("S1", l.get(0).sessionName);
            assertEquals("pipeline 7", l.get(0).origin);
            assertEquals(5, l.get(0).since);
            assertEquals(600, l.get(0).limitS);
        }
    }

    @Test
    public void aWaitingJobOfAnUnlistedFolderHasTheFolderNameAndNoId() throws Exception {
        Path other = root.resolve("other-folder");
        try (Closeable w = waitFile("0000aaaa", waitJson(other, "x", 1))) {
            UiRuns.Waiting x = part().waiting.get(0);
            assertNull(x.sessionId);
            assertEquals("other-folder", x.sessionName);
            assertFalse(Json.toString(part()).contains("sessionId"));
        }
    }

    @Test
    public void nothingWaitsGivesNoField() throws Exception {
        assertNull(part().waiting);
        assertFalse(Json.toString(part()).contains("waiting"));
    }

    @Test
    public void aDamagedWaitFileIsSkipped() throws Exception {
        Path w = Files.createDirectories(homeOf().resolve(MachineLock.WAIT));
        Files.write(w.resolve("wait-zz.json"), "{".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(w.resolve("wait-0000bbbb.json"));
        Files.write(w.resolve("notes.txt"), "x".getBytes(StandardCharsets.UTF_8));
        try (Closeable c = waitFile("0000aaaa", waitJson(folder, "ok", 1))) {
            List<UiRuns.Waiting> l = part().waiting;
            assertEquals(1, l.size());
            assertEquals("ok", l.get(0).origin);
        }
    }

    @Test
    public void aHeldMachineLockWithoutARunGivesTheReasonMachine() throws Exception {
        try (Closeable m = MachineLock.take(homeOf(), 0, null, null)) {
            UiRuns.RunPart p = part();
            assertFalse(p.canRun);
            assertEquals("machine", p.reason);
            assertEquals("run: the machine is in use", refusal(entry("s1")));
        }
        assertEquals(0, starter.count());
        assertTrue(part().canRun);
    }

    @Test
    public void aRunInProgressStillGivesTheReasonActive() throws Exception {
        Path runFolder = folder.resolve("runs").resolve("20240101-000000");
        Files.createDirectories(runFolder);
        try (Closeable m = MachineLock.take(homeOf(), 0, null, null); Closeable lock = SessionRuns.lock(runFolder, 0)) {
            assertEquals("active", part().reason);
            assertEquals("run: a run is in progress", refusal(entry("s1")));
        }
    }

    @Test
    public void aMissingOrDamagedListedSessionDoesNotBreakTheCheck() throws Exception {
        list.add(root.resolve("gone"), "gone");
        Path bad = root.resolve("bad");
        Files.createDirectories(bad);
        Files.write(bad.resolve(SessionFile.FILE), "{".getBytes(StandardCharsets.UTF_8));
        list.add(bad, "bad");
        assertNull(runs.active());
        runs.start(entry("s1"));
        assertEquals(1, starter.count());
    }

    @Test
    public void withoutAnAgentJarTheStartIsRefused() throws Exception {
        final UiRuns none = new UiRuns(list, null, starter, root.resolve("home"));
        refused("run: the server knows no agent jar; start ui with --agent", new Callable0() {
            public void call() throws Exception {
                none.start(entry("s1"));
            }
        });
        assertEquals(0, starter.count());
        assertFalse(Files.exists(folder.resolve("runs")));
    }

    @Test
    public void anInvalidSessionIsRefusedWithItsError() throws Exception {
        Files.delete(folder.resolve("suite.json"));
        final String error = SessionData.summary(entry("s1"), SessionRuns.LOCKED).error;
        assertNotNull(error);
        refused(error, new Callable0() {
            public void call() throws Exception {
                runs.start(entry("s1"));
            }
        });
        assertEquals(0, starter.count());
    }

    @Test
    public void afterTheChildEndsAStartIsPossible() throws Exception {
        String first = runs.start(entry("s1"));
        starter.last().end();
        assertNull(runs.active());
        assertTrue("the folder of the ended child stays", Files.isDirectory(folder.resolve("runs").resolve(first)));
        String second = runs.start(entry("s1"));
        assertEquals(2, starter.count());
        assertFalse(first.equals(second));
    }

    @Test
    public void aFailedStartRemovesTheRunFolderAndLeavesNoActiveRun() throws Exception {
        starter.fail = new IOException("no java");
        try {
            runs.start(entry("s1"));
            fail("StartFailed expected");
        } catch (UiRuns.StartFailed e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("run: "));
            assertTrue(e.getMessage(), e.getMessage().contains("no java"));
        }
        assertEquals(Collections.<Path>emptyList(), SessionRuns.list(folder.resolve("runs")));
        assertNull(runs.active());
        starter.fail = null;
        runs.start(entry("s1"));
    }

    @Test
    public void stopCreatesTheStopFile() throws Exception {
        String id = runs.start(entry("s1"));
        runs.stop(folder.resolve("runs"), id);
        assertTrue(Files.isRegularFile(folder.resolve("runs").resolve(id).resolve(SessionRuns.STOP)));
    }

    @Test
    public void stopOfARunThatEndedIsRefused() throws Exception {
        final String id = runs.start(entry("s1"));
        starter.last().end();
        refused("run: the run is not in progress", new Callable0() {
            public void call() throws Exception {
                runs.stop(folder.resolve("runs"), id);
            }
        });
        assertFalse(Files.exists(folder.resolve("runs").resolve(id).resolve(SessionRuns.STOP)));
    }

    @Test
    public void activeNamesTheSessionAndTheRun() throws Exception {
        assertNull(runs.active());
        String id = runs.start(entry("s1"));
        UiRuns.Active a = runs.active();
        assertEquals("s1", a.sessionId);
        assertEquals("S1", a.sessionName);
        assertEquals(id, a.runId);
    }

    @Test
    public void theLiveChildIsRunningBeforeItHasTheLock() throws Exception {
        String id = runs.start(entry("s1"));
        Path runFolder = folder.resolve("runs").resolve(id);
        assertFalse(Files.exists(runFolder.resolve(SessionRuns.LOCK)));
        assertTrue(runs.is(runFolder));
        assertFalse(runs.is(folder.resolve("runs").resolve("20240101-000000")));
        starter.last().end();
        assertFalse(runs.is(runFolder));
    }

    @Test
    public void startDoesNotBlockActive() throws Exception {
        final CountDownLatch inside = new CountDownLatch(1);
        final CountDownLatch go = new CountDownLatch(1);
        final UiRuns slow = new UiRuns(list, agent, new UiRuns.Starter() {
            public Process start(List<String> command, Path output) throws IOException {
                inside.countDown();
                try {
                    go.await();
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                return starter.start(command, output);
            }
        }, root.resolve("home"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> f = pool.submit(new java.util.concurrent.Callable<String>() {
                public String call() throws Exception {
                    return slow.start(entry("s1"));
                }
            });
            assertTrue(inside.await(10, TimeUnit.SECONDS));
            Future<Object> a = pool.submit(new java.util.concurrent.Callable<Object>() {
                public Object call() throws Exception {
                    return slow.active();
                }
            });
            try {
                a.get(5, TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                fail("active() waited on the start in work");
            }
            go.countDown();
            f.get(10, TimeUnit.SECONDS);
        } finally {
            go.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    public void theProductionStarterGivesTheChildNoInputAndWritesTheOutput() throws Exception {
        Path out = root.resolve("out.log");
        Process p = UiRuns.PROCESS.start(Arrays.asList(javaCommand(), "-cp", System.getProperty("java.class.path"),
                FakeCommand.class.getName(), "stdin"), out);
        try {
            assertTrue("the child waits for its input", p.waitFor(30, TimeUnit.SECONDS));
            assertEquals(0, p.exitValue());
        } finally {
            p.destroy();
        }
        String text = new String(Files.readAllBytes(out), StandardCharsets.UTF_8);
        assertTrue(text, text.contains("stdin 0"));
        assertTrue(text, text.contains("to stderr"));
    }

    @Test
    public void aFileInPlaceOfTheRunsFolderIsAFailedStart() throws Exception {
        Files.write(folder.resolve("runs"), new byte[0]);
        try {
            runs.start(entry("s1"));
            fail("StartFailed expected");
        } catch (UiRuns.StartFailed e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("run: "));
        }
        assertEquals(0, starter.count());
        assertNull(runs.active());
    }

    @Test
    public void aFolderThatIsNoRunDoesNotHideARunOfAnotherProcess() throws Exception {
        Path other = session("s2", "S2");
        list.add(other, "S2");
        Path runFolder = other.resolve("runs").resolve("20240101-000000");
        Files.createDirectories(runFolder);
        Files.createDirectories(other.resolve("runs").resolve("old"));
        Files.createDirectories(other.resolve("runs").resolve("notes"));
        try (Closeable lock = SessionRuns.lock(runFolder, 0)) {
            UiRuns.Active a = runs.active();
            assertNotNull(a);
            assertEquals("20240101-000000", a.runId);
            assertEquals("run: a run is in progress", refusal(entry("s1")));
        }
    }

    @Test
    public void aReadErrorOfTheSessionListIsNotNoRun() throws Exception {
        SessionList.Entry e = entry("s1");
        Path file = root.resolve("home").resolve("sessions.json");
        Files.delete(file);
        Files.createDirectory(file);
        try {
            runs.start(e);
            fail("ReadError expected");
        } catch (SessionList.ReadError ex) {
            // the start does not go on
        }
        assertEquals(0, starter.count());
    }

    @Test
    public void runPartTakesTheErrorOfTheSessionListToo() throws Exception {
        SessionData.SessionSummary summary = SessionData.summary(entry("s1"), runs);
        Path file = root.resolve("home").resolve("sessions.json");
        Files.delete(file);
        Files.createDirectory(file);
        try {
            runs.runPart(summary);
            fail("ReadError expected");
        } catch (SessionList.ReadError ex) {
            // the detail gives 500
        }
    }

    @Test
    public void theNameOfTheActiveSessionIsTheNameAtTheTimeOfTheQuestion() throws Exception {
        runs.start(entry("s1"));
        SessionFile.write(folder, "Renamed", null, 20, null);
        assertEquals("Renamed", runs.active().sessionName);
    }

    @Test
    public void stopOfARunThatIsDeletedAfterTheCheckIsRefusedNotAnError() throws Exception {
        // With the real path, the key of the deleted folder is still the key of the live child: is() stays true.
        Path real = folder.toRealPath();
        SessionList other = new SessionList(root.resolve("home2"));
        other.add(real, "R");
        UiRuns realRuns = new UiRuns(other, agent, starter, root.resolve("home"));
        String id = realRuns.start(other.find("r"));
        Path runFolder = real.resolve("runs").resolve(id);
        Files.delete(runFolder);
        assertTrue("the check of the stop passes", realRuns.is(runFolder));
        try {
            realRuns.stop(real.resolve("runs"), id);
            fail("Refused expected");
        } catch (UiRuns.Refused e) {
            assertEquals("run: the run is not in progress", e.getMessage());
        }
    }

    @Test
    public void isWorksThroughASymbolicLinkOfTheSessionFolder() throws Exception {
        Path link = root.resolve("link");
        try {
            Files.createSymbolicLink(link, folder);
        } catch (UnsupportedOperationException | IOException e) {
            org.junit.Assume.assumeNoException(e);
        }
        SessionList other = new SessionList(root.resolve("home2"));
        other.add(link, "L");
        UiRuns viaLink = new UiRuns(other, agent, starter, root.resolve("home"));
        String id = viaLink.start(other.find("l"));
        assertTrue(viaLink.is(folder.resolve("runs").resolve(id)));
        assertTrue(viaLink.is(link.resolve("runs").resolve(id)));
    }

    @Test
    public void aRunOfARealSecondJvmRefusesTheStart() throws Exception {
        Path other = session("s2", "S2");
        list.add(other, "S2");
        Path runFolder = other.resolve("runs").resolve("20240101-000000");
        Files.createDirectories(runFolder);
        Files.createDirectories(other.resolve("runs").resolve("old"));
        List<String> cmd = new ArrayList<String>(Arrays.asList(javaCommand(), "-cp", System.getProperty("java.class.path"),
                LockChild.class.getName(), "hold", runFolder.toString()));
        final Process c = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            String line = pool.submit(new java.util.concurrent.Callable<String>() {
                public String call() throws Exception {
                    return new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), "UTF-8")).readLine();
                }
            }).get(30, TimeUnit.SECONDS);
            assertEquals("locked", line);
            assertEquals("run: a run is in progress", refusal(entry("s1")));
            assertEquals("20240101-000000", runs.active().runId);
            c.getOutputStream().write('\n');
            c.getOutputStream().flush();
            assertTrue("the child ends", c.waitFor(30, TimeUnit.SECONDS));
            assertNull(runs.active());
            runs.start(entry("s1"));
        } finally {
            c.destroyForcibly();
            pool.shutdownNow();
        }
    }

    @Test
    public void sessionRunningIsTrueForAnOlderRunFolderWithAHeldLock() throws Exception {
        Path runsFolder = folder.resolve("runs");
        Path older = Files.createDirectories(runsFolder.resolve("20240101-000000"));
        Files.createDirectories(runsFolder.resolve("20240102-000000"));
        assertFalse(runs.sessionRunning(runsFolder));
        Closeable lock = SessionRuns.lock(older, 0);
        try {
            assertTrue(runs.sessionRunning(runsFolder));
        } finally {
            lock.close();
        }
        assertFalse(runs.sessionRunning(runsFolder));
    }

    @Test
    public void sessionRunningIsTrueBetweenTheStartOfTheChildAndItsLock() throws Exception {
        Path runsFolder = folder.resolve("runs");
        String id = runs.start(entry("s1"));
        assertFalse("the child takes no lock", SessionRuns.isRunning(runsFolder.resolve(id)));
        assertTrue(runs.sessionRunning(runsFolder));
        starter.last().end();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (runs.sessionRunning(runsFolder) && System.nanoTime() < end) Thread.sleep(20);
        assertFalse(runs.sessionRunning(runsFolder));
    }

    @Test
    public void sessionRunningIsFalseForASessionWithoutRuns() throws Exception {
        assertFalse(runs.sessionRunning(folder.resolve("runs")));
        Files.createDirectories(folder.resolve("runs").resolve("old"));
        assertFalse(runs.sessionRunning(folder.resolve("runs")));
    }

    private String refusal(SessionList.Entry e) throws Exception {
        try {
            runs.start(e);
        } catch (UiRuns.Refused r) {
            return r.getMessage();
        }
        return null;
    }

    @Test
    public void aRunDuringARecordingGives409RunARecordingIsInProgress() throws Exception {
        UiRecord record = new UiRecord(list, agent, starter, runs);
        runs.recordCheck(record);
        record.start(entry("s1"), "a", null);
        refused("run: a recording is in progress", new Callable0() {
            public void call() throws Exception {
                runs.start(entry("s1"));
            }
        });
        assertEquals(1, starter.count());
        UiRuns.RunPart part = runs.runPart(SessionData.summary(entry("s1"), runs));
        assertFalse(part.canRun);
        assertEquals("activeRecord", part.reason);
        assertEquals("a", part.activeRecord.key);
        starter.last().end();
    }

    // ---- the running application (WP-15, R-84) ----

    private java.io.Closeable appRunning(String kind, Path sessionFolder) throws Exception {
        RunningApp.Record r = new RunningApp.Record();
        r.schemaVersion = 1;
        r.kind = kind;
        r.session = sessionFolder.toString();
        r.pid = Long.MAX_VALUE;
        r.name = "x";
        RunningApp.write(root.resolve("home"), r);
        runs.appCheck(new UiApp(root.resolve("home"), agent, starter, null, list));
        return SessionRuns.lock(RunningApp.dir(root.resolve("home")), RunningApp.LOCK, 0);
    }

    @Test
    public void theReasonIsApplicationForAForeignRunningApplication() throws Exception {
        try (java.io.Closeable held = appRunning("started", root.resolve("another"))) {
            assertEquals("application", part().reason);
            assertFalse(part().canRun);
            assertNull(part().running);
            refused("run: an application of another session is running", new Callable0() {
                public void call() throws Exception {
                    runs.start(entry("s1"));
                }
            });
            assertEquals(0, starter.count());
        }
    }

    @Test
    public void theReasonIsApplicationForAHeldLockWithoutARecord() throws Exception {
        java.nio.file.Files.createDirectories(RunningApp.dir(root.resolve("home")));
        runs.appCheck(new UiApp(root.resolve("home"), agent, starter, null, list));
        try (java.io.Closeable held = SessionRuns.lock(RunningApp.dir(root.resolve("home")), RunningApp.LOCK, 0)) {
            assertEquals("application", part().reason);
            assertFalse(part().canRun);
            refused("run: an application holds the application lock and has no record", new Callable0() {
                public void call() throws Exception {
                    runs.start(entry("s1"));
                }
            });
            assertEquals(0, starter.count());
        }
    }

    @Test
    public void anOwnRunningApplicationAddsRunning() throws Exception {
        try (java.io.Closeable held = appRunning("connected", folder)) {
            assertTrue(part().canRun);
            assertEquals(Boolean.TRUE, part().running);
            String id = runs.start(entry("s1"));
            assertEquals(Arrays.asList(javaCommand(), "-cp", System.getProperty("java.class.path"), "smoker.cli.Main", "run",
                    "--session", folder.toString(), "--agent", agent.toString(), "--run-id", id,
                    "--home", root.resolve("home").toString(), "--origin", "ui", "--running"), starter.commands.get(0));
        }
    }

    @Test
    public void aBuildWithAnOwnRunningApplicationIs400() throws Exception {
        withBuilds("4711", true);
        try (java.io.Closeable held = appRunning("started", folder)) {
            invalid("run: --build cannot be used with the running application", "4712");
            // no build choice is needed: the application has its build
            runs.start(entry("s1"));
            assertFalse(starter.commands.get(0).contains("--build"));
        }
    }

    @Test
    public void anAgentJarThatTheCodePageCannotCarryGives409WithT1() throws Exception {
        Path jar = Files.createDirectories(root.resolve("a\u011F")).resolve("smoker-agent.jar");
        Files.write(jar, new byte[0]);
        UiRuns r = new UiRuns(list, jar, starter, root.resolve("home"));
        CodePage.testCharset = Charset.forName("windows-1252");
        try {
            r.start(entry("s1"));
            fail("Refused expected");
        } catch (UiRuns.Refused e) {
            assertEquals("run: the code page windows-1252 of this PC cannot carry the character U+11F in the path of the agent jar: " + jar + ". Put smoker-agent.jar in a folder with an ASCII path.", e.getMessage());
        } finally {
            CodePage.testCharset = null;
        }
        assertEquals(0, starter.count());
    }
}
