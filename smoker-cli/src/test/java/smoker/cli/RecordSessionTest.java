package smoker.cli;

import com.google.gson.JsonObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.ConfigFile;
import smoker.core.io.Json;
import smoker.core.proc.Processes;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The command {@code record --session} and the record folder (WP-13, R-63, R-66). */
public class RecordSessionTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    private PrintStream oldOut;
    private PrintStream oldErr;
    private SuiteRunner.Stopper oldStopper;
    private final List<Thread> threads = new ArrayList<Thread>();

    /**
     * The application of the tests. Arguments: {@code <marker> <end file> <max ms> <exit code>}, then the agent option. It makes
     * the marker, waits until the end file exists or the time passes, and ends with the exit code.
     */
    public static final class StubApp {
        public static void main(String[] args) throws Exception {
            Files.write(new File(args[0]).toPath(), new ArrayList<String>());
            Path end = new File(args[1]).toPath();
            long until = System.currentTimeMillis() + Long.parseLong(args[2]);
            while (System.currentTimeMillis() < until && Files.notExists(end)) Thread.sleep(20);
            System.exit(Integer.parseInt(args[3]));
        }
    }

    @Before
    public void capture() throws Exception {
        oldOut = System.out;
        oldErr = System.err;
        System.setOut(new PrintStream(out, true, "UTF-8"));
        System.setErr(new PrintStream(err, true, "UTF-8"));
        oldStopper = RecordSession.stopper;
    }

    @After
    public void restore() throws Exception {
        // The end file ends each stub application that still waits.
        Files.write(endFile(), new byte[0]);
        for (Thread t : threads) {
            t.join(30000);
            t.interrupt();
        }
        RecordSession.stopper = oldStopper;
        System.setOut(oldOut);
        System.setErr(oldErr);
    }

    private String err() {
        return new String(err.toByteArray(), StandardCharsets.UTF_8);
    }

    private Path root() {
        return tmp.getRoot().toPath();
    }

    private Path session() {
        return root().resolve("session");
    }

    private Path record() {
        return session().resolve("record");
    }

    private Path marker() {
        return root().resolve("app-started");
    }

    private Path endFile() {
        return root().resolve("app-end");
    }

    private static String q(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static void write(Path f, String text) throws Exception {
        Files.createDirectories(f.getParent());
        Files.write(f, text.getBytes(StandardCharsets.UTF_8));
    }

    /** The command line of the stub application, with the token of the agent option. */
    private String app(long maxMs, int exit) {
        return "\"" + System.getProperty("java.home") + File.separator + "bin" + File.separator + "java\" -cp \""
                + System.getProperty("java.class.path") + "\" " + StubApp.class.getName() + " \"" + marker() + "\" \""
                + endFile() + "\" " + maxMs + " " + exit + " {agent}";
    }

    /**
     * A session with the scenario {@code scenarios/greet.json}. {@code extra} is put into the suite object (with a comma at
     * its end), {@code scenarios} is the JSON array of the field.
     */
    private void session(String app, String extra, String scenarios) throws Exception {
        write(session().resolve("session.json"), "{\"schemaVersion\": 1, \"name\": \"demo\"}");
        write(session().resolve("scenarios/greet.json"), "{\"schemaVersion\": 2, \"name\": \"greet\", \"steps\": []}");
        write(session().resolve("suite.json"), "{\"app\": " + q(app) + ", " + extra + " \"scenarios\": " + scenarios + "}");
    }

    private void defaultSession() throws Exception {
        session(app(0, 0), "", "[\"scenarios\"]");
    }

    private Map<String, String> options(String... kv) {
        Map<String, String> o = new LinkedHashMap<String, String>();
        o.put("session", session().toString());
        o.put("agent", root().resolve("smoker-agent.jar").toString());
        for (int i = 0; i < kv.length; i += 2) o.put(kv[i], kv[i + 1]);
        return o;
    }

    private JsonObject result() throws Exception {
        return Json.readTree(record().resolve("record-result.json")).getAsJsonObject();
    }

    private void assertTwoAndNoFile(Map<String, String> o, String text) throws Exception {
        err.reset();
        assertEquals(2, RecordSession.run(o));
        assertTrue(err(), err().contains(text));
        assertFalse("no record folder", Files.exists(record()));
    }

    // ---- steps 1 and 2: exit code 2 and no file ------------------------------------------------

    @Test
    public void optionErrorsGiveExitCode2AndNoFile() throws Exception {
        defaultSession();
        assertTwoAndNoFile(options("scenario", "greet", "app", "x"), "record: --session cannot be used with --app");
        assertTwoAndNoFile(options("scenario", "greet", "log", "x.log"), "record: --session cannot be used with --log");
        assertTwoAndNoFile(options("scenario", "greet", "windowSize", "800x600"), "record: --windowSize is not permitted with --session");
        String path = "record: with --session, --scenario is a scenario key, not a path";
        assertTwoAndNoFile(options("scenario", "scenarios/greet"), path);
        assertTwoAndNoFile(options("scenario", "scenarios\\greet"), path);
        assertTwoAndNoFile(options("scenario", "greet.JSON"), path);
        assertTwoAndNoFile(options("scenario", "nope"), "record: no scenario nope");
        assertTwoAndNoFile(options("scenario", "greet", "new", "true"), "record: the scenario greet exists");
        assertTwoAndNoFile(options("scenario", "a b", "new", "true"),
                "record: the name \"a b\" is not valid: use 1 to 64 letters, digits, - and _");
        Map<String, String> noSession = options("scenario", "greet");
        noSession.put("session", root().resolve("missing").toString());
        assertTwoAndNoFile(noSession, "record: session: no session.json");
    }

    @Test
    public void aKeyThatIsNotInTheSuiteGives2() throws Exception {
        defaultSession();
        assertTwoAndNoFile(options("scenario", "Greet"), "record: no scenario Greet");
    }

    @Test
    public void newWithAnExistingKeyInOtherCaseGives2() throws Exception {
        defaultSession();
        assertTwoAndNoFile(options("scenario", "Greet", "new", "true"), "record: the scenario Greet exists");
    }

    @Test
    public void aNameThatBreaksTheRuleGives2() throws Exception {
        defaultSession();
        String text = "is not valid: use 1 to 64 letters, digits, - and _";
        char[] c65 = new char[65];
        Arrays.fill(c65, 'a');
        for (String name : new String[] {"", "café", "a.b", new String(c65)}) {
            assertTwoAndNoFile(options("scenario", name, "new", "true"), "record: the name \"" + name + "\" " + text);
        }
        char[] c64 = new char[64];
        Arrays.fill(c64, 'a');
        assertTrue(RecordSession.NAME.matcher(new String(c64)).matches());
        assertTrue(RecordSession.NAME.matcher("orders-create_2").matches());
    }

    @Test
    public void newWithoutAFolderEntryGives2() throws Exception {
        session(app(0, 0), "", "[\"scenarios/greet.json\"]");
        assertTwoAndNoFile(options("scenario", "fresh", "new", "true"),
                "record: the suite names each scenario file. Add a folder to \"scenarios\" in suite.json, then record.");
        assertNull(RecordSession.newScenarioFolder(SessionFile.read(session())));
    }

    @Test
    public void aDamagedScenarioGives2() throws Exception {
        defaultSession();
        Path golden = session().resolve("scenarios/greet.golden.json");
        write(golden, "{\"scenario\": \"greet\", \"steps\": []}");
        String text;
        try {
            Main.validated(session().resolve("scenarios/greet.json"));
            throw new AssertionError("the golden file must be refused");
        } catch (IllegalArgumentException e) {
            text = e.getMessage();
        }
        assertTwoAndNoFile(options("scenario", "greet"), text);
        assertTrue(err(), err().startsWith("record: "));
    }

    // ---- steps 3 and 4: lock and folder --------------------------------------------------------

    @Test
    public void aHeldLockGives2AfterTwoSeconds() throws Exception {
        defaultSession();
        Files.createDirectories(record());
        Closeable lock = SessionRuns.lock(record(), RecordSession.LOCK, 0);
        try {
            assertTrue(RecordSession.inProgress(record()));
            long t = System.currentTimeMillis();
            assertEquals(2, RecordSession.run(options("scenario", "greet")));
            assertTrue(System.currentTimeMillis() - t >= 1900);
            assertTrue(err(), err().contains("record: a recording of this session is in progress"));
            assertFalse(Files.exists(record().resolve(RecordSession.RECORD)));
            assertFalse(Files.exists(marker()));
        } finally {
            lock.close();
        }
        assertFalse(RecordSession.inProgress(record()));
    }

    // ---- the machine lock (WP-14, R-73) -------------------------------------------------------

    @Test
    public void aBusyMachineGives3AndChangesNoFileOfTheRecordFolder() throws Exception {
        defaultSession();
        Path home = root().resolve("home");
        write(record().resolve(RecordSession.RECORD), "{\"old\": true}");
        write(record().resolve("draft/x.json"), "{\"x\": 1}");
        byte[] a = Files.readAllBytes(record().resolve(RecordSession.RECORD));
        byte[] b = Files.readAllBytes(record().resolve("draft/x.json"));
        Closeable machine = MachineLock.take(home, 0, null, null);
        try {
            assertEquals(3, RecordSession.run(options("scenario", "greet", "home", home.toString())));
        } finally {
            machine.close();
        }
        assertTrue(err(), err().contains("record: the machine is busy"));
        assertTrue(Arrays.equals(a, Files.readAllBytes(record().resolve(RecordSession.RECORD))));
        assertTrue(Arrays.equals(b, Files.readAllBytes(record().resolve("draft/x.json"))));
        assertFalse(Files.exists(record().resolve(RecordSession.LOCK)));
        assertFalse(Files.exists(marker()));
    }

    @Test
    public void recordSessionGivesExit3WhileAnApplicationRuns() throws Exception {
        defaultSession();
        Path home = root().resolve("home");
        RunningApp.write(home, RunningAppTest.record(session().toString()));
        Process p = RunningAppTest.hold(home);
        try {
            assertEquals(3, RecordSession.run(options("scenario", "greet", "home", home.toString())));
        } finally {
            RunningAppTest.free(p);
        }
        assertTrue(err(), err().contains("record: the machine is busy: an application is running ("));
        assertFalse(Files.exists(record().resolve(RecordSession.LOCK)));
        assertFalse(Files.exists(marker()));
    }

    /** Final review I-4 and M-2: a home text that is not a path gives 2 and a text, not a stack trace; a home that cannot be made says why. */
    @Test
    public void aHomeThatIsNotAPathGives2() throws Exception {
        defaultSession();
        assertTwoAndNoFile(options("scenario", "greet", "home", "a\u0000b"), "record: --home is not a path: a\u0000b");
        Path file = Files.createFile(root().resolve("not-a-folder"));
        Path home = file.resolve("h");
        assertTwoAndNoFile(options("scenario", "greet", "home", home.toString()), "record: cannot take the machine lock in " + home + ": ");
        assertFalse(err(), err().contains("Exception"));
    }

    @Test
    public void theMachineLockIsHeldDuringTheRecordingAndFreeAfterIt() throws Exception {
        session(app(60000, 0), "", "[\"scenarios\"]");
        final Path home = root().resolve("home");
        final int[] code = {-1};
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    code[0] = RecordSession.run(options("scenario", "greet", "home", home.toString()));
                } catch (Exception e) {
                    code[0] = -2;
                }
            }
        });
        threads.add(t);
        t.start();
        long until = System.currentTimeMillis() + 20000;
        while (!Files.exists(marker()) && System.currentTimeMillis() < until) Thread.sleep(20);
        assertTrue(Files.exists(marker()));
        assertTrue(MachineLock.isHeld(home));
        Files.write(endFile(), new byte[0]);
        t.join(30000);
        assertEquals(0, code[0]);
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void theMachineLockIsFreeAfterAFailedBeforeCommand() throws Exception {
        session(app(0, 0), "\"before\": [{\"command\": " + q(FakeCommand.line("exit", "3")) + "}],", "[\"scenarios\"]");
        Path home = root().resolve("home");
        assertEquals(2, RecordSession.run(options("scenario", "greet", "home", home.toString())));
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void aHeldRecordLockStillGivesTheTextOfToday() throws Exception {
        defaultSession();
        Path home = root().resolve("home");
        Files.createDirectories(record());
        Closeable lock = SessionRuns.lock(record(), RecordSession.LOCK, 0);
        try {
            assertEquals(2, RecordSession.run(options("scenario", "greet", "home", home.toString())));
        } finally {
            lock.close();
        }
        assertTrue(err(), err().contains("record: a recording of this session is in progress"));
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void aFolderWithRecordJsonIsClearedExceptTheLock() throws Exception {
        defaultSession();
        write(record().resolve(RecordSession.LOCK), "keep");
        write(record().resolve(RecordSession.RECORD), "{}");
        write(record().resolve(RecordSession.EVENTS), "{\"t\":\"hello\"}\n");
        write(record().resolve(RecordSession.STOP), "");
        write(record().resolve("draft/old.json"), "{}");
        assertEquals(0, RecordSession.run(options("scenario", "greet")));
        assertTrue("the stop request of the old recording is gone: the application started", Files.exists(marker()));
        assertEquals("keep", new String(Files.readAllBytes(record().resolve(RecordSession.LOCK)), StandardCharsets.UTF_8));
        assertFalse(Files.exists(record().resolve(RecordSession.EVENTS)));
        assertFalse(Files.exists(record().resolve("draft/old.json")));
        JsonObject r = Json.readTree(record().resolve(RecordSession.RECORD)).getAsJsonObject();
        assertEquals(1, r.get("schemaVersion").getAsInt());
        assertEquals("greet", r.get("key").getAsString());
        assertFalse(r.get("newScenario").getAsBoolean());
        assertTrue(SessionRuns.isRunId(r.get("id").getAsString()));
        assertTrue(r.get("startedAt").getAsLong() > 0);
        assertFalse(result().get("stopRequested").getAsBoolean());
    }

    @Test
    public void aFolderWithoutRecordJsonKeepsAStopRequest() throws Exception {
        Path afterMarker = root().resolve("after-ran");
        Path beforeMarker = root().resolve("before-ran");
        session(app(0, 0), "\"before\": [{\"command\": " + q(FakeCommand.line("touch", beforeMarker.toString())) + "}],"
                + " \"after\": [{\"command\": " + q(FakeCommand.line("touch", afterMarker.toString())) + "}],", "[\"scenarios\"]");
        write(record().resolve(RecordSession.STOP), "");
        write(record().resolve(RecordSession.COMMANDS), "{\"id\":\"1\",\"cmd\":\"record\"}\n");
        assertEquals(0, RecordSession.run(options("scenario", "greet")));
        assertFalse("no before command", Files.exists(beforeMarker));
        assertFalse("no application start", Files.exists(marker()));
        assertTrue("the after commands run", Files.exists(afterMarker));
        assertTrue(Files.exists(record().resolve(RecordSession.STOP)));
        assertTrue(Files.exists(record().resolve(RecordSession.COMMANDS)));
        assertTrue(result().get("stopRequested").getAsBoolean());
        assertFalse(result().get("forced").getAsBoolean());
    }

    @Test
    public void theDraftHasTheScenarioAndTheGoldenAndNoLint() throws Exception {
        defaultSession();
        write(session().resolve("scenarios/greet.golden.json"), "{\"schemaVersion\": 2, \"scenario\": \"greet\", \"steps\": []}");
        write(session().resolve("scenarios/greet.lint.json"), "{\"lint\": []}");
        assertEquals(0, RecordSession.run(options("scenario", "greet")));
        Path draft = record().resolve(RecordSession.DRAFT);
        assertTrue(Arrays.equals(Files.readAllBytes(session().resolve("scenarios/greet.json")), Files.readAllBytes(draft.resolve("greet.json"))));
        assertTrue(Arrays.equals(Files.readAllBytes(session().resolve("scenarios/greet.golden.json")),
                Files.readAllBytes(draft.resolve("greet.golden.json"))));
        assertFalse(Files.exists(draft.resolve("greet.lint.json")));
    }

    @Test
    public void gitignoreHasTheLineStar() throws Exception {
        defaultSession();
        assertEquals(0, RecordSession.run(options("scenario", "greet")));
        assertEquals(Arrays.asList("*"), Files.readAllLines(record().resolve(RecordSession.GITIGNORE), StandardCharsets.UTF_8));
    }

    // ---- steps 5 to 10 -------------------------------------------------------------------------

    @Test
    public void theAgentConfigurationHasTheKeysOfARecording() throws Exception {
        session(app(0, 0), "\"workDir\": \".\", \"agentConfig\": {\"log\": \"logs/app.log\", \"windowSize\": \"800x600\","
                + " \"stopOnFail\": true, \"failLevel\": \"WARN\", \"screenshots\": \"off\", \"stopTimeoutMs\": 3000, \"locale\": \"en-US\"},"
                + " \"reset\": [{\"command\": \"x\"}],", "[\"scenarios\"]");
        assertEquals(0, RecordSession.run(options("scenario", "greet")));
        Map<String, String> c = ConfigFile.read(record().resolve(RecordSession.AGENT_CFG));
        Path rec = record().toRealPath();
        assertEquals("record", c.get("mode"));
        assertEquals(rec.resolve("draft").resolve("greet.json"), new File(c.get("scenario.1")).toPath().toRealPath());
        assertEquals(rec, new File(c.get("controlDir")).toPath().toRealPath());
        Path stop = new File(c.get("stopFile")).toPath();
        assertEquals(RecordSession.STOP, stop.getFileName().toString());
        assertEquals(rec, stop.getParent().toRealPath());
        assertEquals(session().toAbsolutePath().normalize().resolve("logs").resolve("app.log").toString(), c.get("log.1"));
        assertEquals("800x600", c.get("windowSize"));
        assertEquals("3000", c.get("stopTimeoutMs"));
        assertEquals("en-US", c.get("locale"));
        for (String k : new String[] {"stopOnFail", "out", "failLevel", "screenshots", "aliveFile", "exitWhenDone", "label",
                "resetCommand.1", "resetTimeoutS.1", "resetScenario"}) {
            assertFalse(k, c.containsKey(k));
        }
        assertTrue(Files.exists(record().resolve(RecordSession.APP_OUTPUT)));
    }

    @Test
    public void aFailedBeforeCommandGivesExitCode2AndRunsAfter() throws Exception {
        Path afterMarker = root().resolve("after-ran");
        session(app(0, 0), "\"before\": [{\"command\": " + q(FakeCommand.line("exit", "3")) + "}],"
                + " \"after\": [{\"command\": " + q(FakeCommand.line("touch", afterMarker.toString())) + "}],", "[\"scenarios\"]");
        assertEquals(2, RecordSession.run(options("scenario", "greet")));
        assertFalse(Files.exists(marker()));
        assertTrue(Files.exists(afterMarker));
        assertTrue(Files.exists(record().resolve("before-1.log")));
        assertTrue(result().toString(), result().get("error").getAsString().contains("before[1]: exit code 3"));
        assertFalse(RecordSession.inProgress(record()));
    }

    @Test
    public void theApplicationExitCodeDoesNotChangeExitCode0() throws Exception {
        session(app(0, 7), "", "[\"scenarios\"]");
        assertEquals(0, RecordSession.run(options("scenario", "greet")));
        assertTrue(Files.exists(marker()));
        JsonObject r = result();
        assertEquals(7, r.get("exit").getAsInt());
        assertFalse(r.has("error"));
        assertFalse(r.get("forced").getAsBoolean());
        assertTrue(r.get("endedAt").getAsLong() > 0);
        assertFalse(RecordSession.inProgress(record()));
    }

    @Test
    public void aStopRequestWhileTheApplicationLivesEndsItWithForceAfterTheLimit() throws Exception {
        session(app(120000, 0), "\"agentConfig\": {\"stopTimeoutMs\": 200},", "[\"scenarios\"]");
        final AtomicInteger stops = new AtomicInteger();
        RecordSession.stopper = new SuiteRunner.Stopper() {
            @Override
            public boolean stopTree(Process p) {
                stops.incrementAndGet();
                return Processes.stopTree(p);
            }
        };
        final int[] code = {-100};
        final Map<String, String> o = options("scenario", "greet");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    code[0] = RecordSession.run(o);
                } catch (Exception e) {
                    code[0] = -200;
                }
            }
        });
        threads.add(t);
        t.start();
        for (int i = 0; i < 600 && Files.notExists(marker()); i++) Thread.sleep(50);
        assertTrue("the application started", Files.exists(marker()));
        assertTrue(RecordSession.inProgress(record()));
        long at = System.currentTimeMillis();
        Files.write(record().resolve(RecordSession.STOP), new byte[0]);
        t.join(10000);
        assertFalse("the command ended", t.isAlive());
        assertTrue("within 3 s: " + (System.currentTimeMillis() - at), System.currentTimeMillis() - at < 3000);
        assertEquals(0, code[0]);
        assertEquals(1, stops.get());
        JsonObject r = result();
        assertTrue(r.get("forced").getAsBoolean());
        assertTrue(r.get("stopRequested").getAsBoolean());
        assertFalse(RecordSession.inProgress(record()));
    }

    @Test
    public void newInAFolderEntryStartsWithAnEmptyDraft() throws Exception {
        write(session().resolve("session.json"), "{\"schemaVersion\": 1, \"name\": \"demo\"}");
        Files.createDirectories(session().resolve("scenarios"));
        write(session().resolve("suite.json"), "{\"app\": " + q(app(0, 0)) + ", \"scenarios\": [\"scenarios\"]}");
        assertEquals(session().toRealPath().resolve("scenarios"),
                RecordSession.newScenarioFolder(SessionFile.read(session())).toRealPath());
        assertEquals(0, RecordSession.run(options("scenario", "orders-create", "new", "true")));
        assertTrue(Files.exists(marker()));
        assertTrue(Files.isDirectory(record().resolve(RecordSession.DRAFT)));
        assertFalse(Files.exists(record().resolve(RecordSession.DRAFT).resolve("orders-create.json")));
        JsonObject r = Json.readTree(record().resolve(RecordSession.RECORD)).getAsJsonObject();
        assertEquals("orders-create", r.get("key").getAsString());
        assertTrue(r.get("newScenario").getAsBoolean());
    }

    @Test
    public void clearDeletesEachEntryExceptTheLock() throws Exception {
        write(record().resolve(RecordSession.LOCK), "");
        write(record().resolve("a/b/c.txt"), "x");
        write(record().resolve(RecordSession.RESULT), "{}");
        RecordSession.clear(record());
        List<String> left = new ArrayList<String>();
        for (Path p : Files.newDirectoryStream(record())) left.add(p.getFileName().toString());
        assertEquals(Arrays.asList(RecordSession.LOCK), left);
        defaultSession();
        assertEquals(session().toAbsolutePath().normalize().resolve("record"), RecordSession.folder(SessionFile.read(session())));
    }

    @Test
    public void noFileOfTheSessionChangesOutsideRecord() throws Exception {
        Path afterMarker = root().resolve("after-ran");
        session(app(0, 0), "\"after\": [{\"command\": " + q(FakeCommand.line("touch", afterMarker.toString())) + "}],", "[\"scenarios\"]");
        write(session().resolve("scenarios/greet.golden.json"), "{\"schemaVersion\": 2, \"scenario\": \"greet\", \"steps\": []}");
        Map<String, String> before = hashes();
        assertEquals(0, RecordSession.run(options("scenario", "greet")));
        assertTrue(Files.exists(record().resolve(RecordSession.RESULT)));
        assertEquals(before, hashes());
    }

    /** The SHA-256 of each file of the session folder outside {@code record/}, by relative path. */
    private Map<String, String> hashes() throws Exception {
        final Map<String, String> h = new TreeMap<String, String>();
        final Path base = session();
        Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
                return d.equals(base.resolve("record")) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws java.io.IOException {
                try {
                    byte[] d = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f));
                    StringBuilder sb = new StringBuilder();
                    for (byte b : d) sb.append(String.format(java.util.Locale.ROOT, "%02x", b));
                    h.put(base.relativize(f).toString(), sb.toString());
                } catch (java.security.NoSuchAlgorithmException e) {
                    throw new IllegalStateException(e);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return h;
    }

    // ---- WP-14: --build (R-75) -----------------------------------------------------------------

    private void buildSession(String defaultBuild) throws Exception {
        String sess = "{\"schemaVersion\": 1, \"name\": \"demo\"" + (defaultBuild == null ? "" : ", \"build\": {\"default\": " + q(defaultBuild) + "}") + "}";
        session(FakeCommand.line("touch", "wd-marker.txt") + " {agent}", "\"workDir\": \"{build}\",", "[\"scenarios\"]");
        write(session().resolve("session.json"), sess);
    }

    @Test
    public void recordJsonHasTheBuild() throws Exception {
        Path build = Files.createDirectories(root().resolve("build-a"));
        buildSession(null);
        assertEquals(0, RecordSession.run(options("scenario", "greet", "build", build.toString(), "home", root().resolve("home").toString())));
        JsonObject r = Json.readTree(record().resolve(RecordSession.RECORD)).getAsJsonObject();
        assertEquals(build.toAbsolutePath().normalize().toString(), r.get("build").getAsString());
    }

    @Test
    public void theRecordingStartsTheApplicationOfTheBuild() throws Exception {
        Path build = Files.createDirectories(root().resolve("build-b"));
        buildSession(build.toString());
        assertEquals(0, RecordSession.run(options("scenario", "greet", "home", root().resolve("home").toString())));
        assertTrue(err(), Files.exists(build.resolve("wd-marker.txt")));
    }

    @Test
    public void recordWithoutABuildForATokenGives2() throws Exception {
        buildSession(null);
        assertTwoAndNoFile(options("scenario", "greet", "home", root().resolve("home").toString()),
                "record: the suite has {build}: give --build, or set build.default in session.json");
        assertEquals("record: the suite has {build}: give --build, or set build.default in session.json", err().trim());
    }

    @Test
    public void aRecordBuildThatIsEmptyGives2() throws Exception {
        buildSession(null);
        assertTwoAndNoFile(options("scenario", "greet", "build", "", "home", root().resolve("home").toString()),
                "record: the build is not a folder: ");
        assertEquals("record: the build is not a folder:", err().trim());
    }

    @Test
    public void aRecordJsonWithoutABuildHasNoField() throws Exception {
        defaultSession();
        assertEquals(0, RecordSession.run(options("scenario", "greet", "home", root().resolve("home").toString())));
        assertFalse(Json.readTree(record().resolve(RecordSession.RECORD)).getAsJsonObject().has("build"));
    }
}
