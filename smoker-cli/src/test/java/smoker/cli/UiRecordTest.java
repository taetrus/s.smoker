package smoker.cli;

import java.nio.charset.Charset;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.ArgCode;
import smoker.core.io.Json;
import smoker.core.io.JsonLines;
import smoker.core.model.Action;
import smoker.core.model.Locator;
import smoker.core.model.Scenario;
import smoker.core.model.Step;

import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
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

/** Start, stop and the active recording of the server (WP-13, R-63, R-66; spec sections 8.1, 8.5 and 8.6). */
public class UiRecordTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private Path folder;
    private Path agent;
    private SessionList list;
    private UiRunsTest.FakeStarter starter;
    private UiRuns runs;
    private UiRecord record;
    private final List<Closeable> locks = new ArrayList<Closeable>();

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        folder = session("s 1", "S1", "[\"scenarios\"]");
        agent = root.resolve("agent.jar");
        Files.write(agent, new byte[0]);
        list = new SessionList(root.resolve("home"));
        list.add(folder, "S1");
        starter = new UiRunsTest.FakeStarter();
        runs = new UiRuns(list, agent, starter, root.resolve("home"));
        record = new UiRecord(list, agent, starter, runs);
        runs.recordCheck(record);
    }

    @After
    public void tearDown() throws Exception {
        for (UiRunsTest.FakeProcess p : starter.processes) p.end();
        for (Closeable c : locks) c.close();
    }

    private Path session(String dir, String name, String scenarios) throws Exception {
        Path f = root.resolve(dir);
        Files.createDirectories(f.resolve("scenarios"));
        SessionFile.write(f, name, null, 20, null);
        String suite = "{\"app\":\"java -jar app.jar\",\"workDir\":\"" + f.toString().replace("\\", "\\\\")
                + "\",\"scenarios\":" + scenarios + "}";
        Files.write(f.resolve("suite.json"), suite.getBytes(StandardCharsets.UTF_8));
        Scenario sc = new Scenario();
        sc.name = "Name";
        Locator l = new Locator();
        l.name = "demo.go";
        sc.steps.add(new Step("s001", "step s001", Action.click(l)));
        Json.write(f.resolve("scenarios").resolve("a.json"), sc);
        return f;
    }

    private SessionList.Entry entry(String id) throws Exception {
        return list.find(id);
    }

    private Closeable holdRecordLock(Path sessionFolder, String key) throws Exception {
        Path rec = Files.createDirectories(sessionFolder.resolve(RecordSession.FOLDER));
        if (key != null) {
            Files.write(rec.resolve(RecordSession.RECORD), ("{\"schemaVersion\":1,\"id\":\"20261203-081500\",\"key\":\"" + key
                    + "\",\"newScenario\":false,\"startedAt\":1}").getBytes(StandardCharsets.UTF_8));
        }
        Closeable c = SessionRuns.lock(rec, RecordSession.LOCK, 0);
        locks.add(c);
        return c;
    }

    private static String javaCommand() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        return Paths.get(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString();
    }

    private interface Call {
        void call() throws Exception;
    }

    private static void refused(String text, Call c) throws Exception {
        try {
            c.call();
            fail("Refused expected: " + text);
        } catch (UiRuns.Refused e) {
            assertEquals(text, e.getMessage());
        }
    }

    private static void invalid(String text, Call c) throws Exception {
        try {
            c.call();
            fail("Invalid expected: " + text);
        } catch (UiRecord.Invalid e) {
            assertEquals(text, e.getMessage());
            assertEquals("newScenario", e.field);
        }
    }

    @Test
    public void aHeldMachineLockGivesTheReasonMachine() throws Exception {
        try (Closeable m = MachineLock.take(root.resolve("home"), 0, null, null)) {
            SessionData.RecordPart p = record.recordPart(SessionData.summary(entry("s1"), SessionRuns.LOCKED));
            assertFalse(p.canRecord);
            assertEquals("machine", p.reason);
            refused("record: the machine is in use", new Call() {
                public void call() throws Exception {
                    record.start(entry("s1"), "a", null, null);
                }
            });
        }
        assertEquals(0, starter.count());
    }

    @Test
    public void startMakesTheFolderClearsItAndStartsTheCommand() throws Exception {
        Path rec = Files.createDirectories(folder.resolve(RecordSession.FOLDER));
        Files.write(rec.resolve(RecordSession.RECORD), "{}".getBytes(StandardCharsets.UTF_8));
        Files.write(rec.resolve(RecordSession.EVENTS), "{\"t\":\"hello\"}\n".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(rec.resolve(RecordSession.DRAFT));
        Files.write(rec.resolve(RecordSession.DRAFT).resolve("a.json"), "{}".getBytes(StandardCharsets.UTF_8));
        Files.write(rec.resolve(RecordSession.LOCK), new byte[0]);

        assertEquals("a", record.start(entry("s1"), "a", null));

        assertEquals(1, starter.count());
        assertEquals(Arrays.asList(javaCommand(), "-cp", System.getProperty("java.class.path"), "smoker.cli.Main", "record",
                "--session", folder.toString(), "--agent", agent.toString(), "--scenario", "a",
                "--home", root.resolve("home").toString()), starter.commands.get(0));
        assertEquals(rec.resolve(RecordSession.CLI_OUTPUT), starter.outputs.get(0));
        assertFalse(Files.exists(rec.resolve(RecordSession.RECORD)));
        assertFalse(Files.exists(rec.resolve(RecordSession.EVENTS)));
        assertFalse(Files.exists(rec.resolve(RecordSession.DRAFT)));
        assertTrue("the lock file stays", Files.exists(rec.resolve(RecordSession.LOCK)));
        assertTrue(record.childAlive(folder));
        assertEquals("a", record.childKey(folder));
        assertTrue(record.inProgress(folder));
        UiRecord.Active a = record.active();
        assertEquals("s1", a.sessionId);
        assertEquals("S1", a.sessionName);
        assertEquals("a", a.key);

        starter.last().end();
        long end = System.currentTimeMillis() + 5000;
        while (record.childAlive(folder) && System.currentTimeMillis() < end) Thread.sleep(5);
        assertFalse(record.childAlive(folder));
        assertNull(record.childKey(folder));
        assertNull(record.active());

        assertEquals("b_2", record.start(entry("s1"), null, "b_2"));
        List<String> second = starter.commands.get(1);
        assertEquals(Arrays.asList("--scenario", "b_2", "--new", "--home", root.resolve("home").toString()), second.subList(second.size() - 5, second.size()));
    }

    @Test
    public void startMakesTheRecordFolderWhenItIsMissing() throws Exception {
        record.start(entry("s1"), "a", null);
        assertTrue(starter.folderExisted.get(0));
    }

    @Test
    public void aNewNameThatBreaksTheRuleGives400WithFieldNewScenario() throws Exception {
        invalid("record: the name \"a b\" is not valid: use 1 to 64 letters, digits, - and _", new Call() {
            public void call() throws Exception {
                record.start(entry("s1"), null, "a b");
            }
        });
        invalid("record: the name \"\" is not valid: use 1 to 64 letters, digits, - and _", new Call() {
            public void call() throws Exception {
                record.start(entry("s1"), null, "");
            }
        });
        assertEquals(0, starter.count());
    }

    /** F-58: the child reads a name that starts with -- as an option; an old scenario file can have such a name. */
    @Test
    public void aNameWithTwoLeadingDashesGives400() throws Exception {
        invalid("record: the name \"--x\" starts with --; the command line reads it as an option", new Call() {
            @Override
            public void call() throws Exception {
                record.start(entry("s1"), null, "--x");
            }
        });
        Files.copy(folder.resolve("scenarios").resolve("a.json"), folder.resolve("scenarios").resolve("--y.json"));
        try {
            record.start(entry("s1"), "--y", null);
            fail("Invalid expected");
        } catch (UiRecord.Invalid e) {
            assertEquals("scenario", e.field);
            assertEquals("record: the name \"--y\" starts with --; the command line reads it as an option", e.getMessage());
        }
    }

    /** F-49: a scenario name that a run folder uses for its own files. */
    @Test
    public void aReservedNewNameGives400() throws Exception {
        invalid("record: the name \"stop-request\" is reserved: a run folder uses it", new Call() {
            public void call() throws Exception {
                record.start(entry("s1"), null, "stop-request");
            }
        });
        assertEquals(0, starter.count());
    }

    @Test
    public void aNewNameThatExistsInOtherCaseGives400() throws Exception {
        invalid("record: the scenario A exists", new Call() {
            public void call() throws Exception {
                record.start(entry("s1"), null, "A");
            }
        });
        assertEquals(0, starter.count());
    }

    @Test
    public void anUnknownScenarioGives404() throws Exception {
        try {
            record.start(entry("s1"), "zz", null);
            fail("NotFound expected");
        } catch (SessionData.NotFound e) {
            assertEquals("record: no scenario zz", e.getMessage());
        }
        assertEquals(0, starter.count());
    }

    @Test
    public void noFolderEntryGives409WithTheText() throws Exception {
        Path other = session("files", "F", "[\"scenarios/a.json\"]");
        list.add(other, "F");
        refused("record: the suite names each scenario file. Add a folder to \"scenarios\" in suite.json, then record.", new Call() {
            public void call() throws Exception {
                record.start(entry("f"), null, "b");
            }
        });
        // A recording of a scenario that exists needs no folder entry.
        assertEquals("a", record.start(entry("f"), "a", null));
    }

    @Test
    public void noAgentGives409() throws Exception {
        final UiRecord noAgent = new UiRecord(list, null, starter, runs);
        refused("record: the server knows no agent jar; start ui with --agent", new Call() {
            public void call() throws Exception {
                noAgent.start(entry("s1"), "a", null);
            }
        });
        assertEquals(0, starter.count());
    }

    @Test
    public void anInvalidSessionGives409WithItsError() throws Exception {
        Files.write(folder.resolve("suite.json"), "not json".getBytes(StandardCharsets.UTF_8));
        try {
            record.start(entry("s1"), "a", null);
            fail("Refused expected");
        } catch (UiRuns.Refused e) {
            assertNotNull(e.getMessage());
            assertTrue(e.getMessage(), e.getMessage().startsWith("suite"));
        }
        assertEquals(0, starter.count());
    }

    @Test
    public void aRunInProgressGives409RecordARunIsInProgress() throws Exception {
        runs.start(entry("s1"));
        refused("record: a run is in progress", new Call() {
            public void call() throws Exception {
                record.start(entry("s1"), "a", null);
            }
        });
        assertEquals(1, starter.count());
    }

    @Test
    public void aSecondStartGives409RecordARecordingIsInProgress() throws Exception {
        record.start(entry("s1"), "a", null);
        refused("record: a recording is in progress", new Call() {
            public void call() throws Exception {
                record.start(entry("s1"), "a", null);
            }
        });
        assertEquals(1, starter.count());
    }

    @Test
    public void aRecordingOfAnotherListedSessionCounts() throws Exception {
        Path other = session("s2", "S2", "[\"scenarios\"]");
        list.add(other, "S2");
        holdRecordLock(other, "x");
        UiRecord.Active a = record.active();
        assertNotNull(a);
        assertEquals("s2", a.sessionId);
        assertEquals("S2", a.sessionName);
        assertEquals("x", a.key);
        assertFalse(record.childAlive(other));
        assertTrue(record.inProgress(other));
        assertFalse(record.inProgress(folder));
        refused("record: a recording is in progress", new Call() {
            public void call() throws Exception {
                record.start(entry("s1"), "a", null);
            }
        });
        assertEquals(0, starter.count());
    }

    @Test
    public void stopMakesTheStopRequestAndGives202() throws Exception {
        record.start(entry("s1"), "a", null);
        SessionFile s = SessionFile.read(folder);
        record.stop(s);
        assertTrue(Files.exists(folder.resolve(RecordSession.FOLDER).resolve(RecordSession.STOP)));
    }

    @Test
    public void stopOfARecordingOfAnotherProcessMakesTheStopRequest() throws Exception {
        holdRecordLock(folder, "a");
        record.stop(SessionFile.read(folder));
        assertTrue(Files.exists(folder.resolve(RecordSession.FOLDER).resolve(RecordSession.STOP)));
    }

    @Test
    public void stopWithoutARecordingGives409() throws Exception {
        final SessionFile s = SessionFile.read(folder);
        refused("record: no recording is in progress", new Call() {
            public void call() throws Exception {
                record.stop(s);
            }
        });
        assertFalse(Files.exists(folder.resolve(RecordSession.FOLDER).resolve(RecordSession.STOP)));
    }

    @Test
    public void aFailedStartLeavesNoChild() throws Exception {
        starter.fail = new java.io.IOException("no java");
        try {
            record.start(entry("s1"), "a", null);
            fail("StartFailed expected");
        } catch (UiRuns.StartFailed e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("record: the child process did not start: "));
        }
        assertNull(record.active());
        assertFalse(record.inProgress(folder));
    }

    @Test
    public void recordPartGivesEachReasonInItsSequence() throws Exception {
        SessionData.RecordPart p = record.recordPart(SessionData.summary(entry("s1"), runs));
        assertTrue(p.canRecord);
        assertNull(p.reason);

        UiRecord noAgent = new UiRecord(list, null, starter, runs);
        p = noAgent.recordPart(SessionData.summary(entry("s1"), runs));
        assertFalse(p.canRecord);
        assertEquals("noAgent", p.reason);

        runs.start(entry("s1"));
        p = record.recordPart(SessionData.summary(entry("s1"), runs));
        assertFalse(p.canRecord);
        assertEquals("activeRun", p.reason);
        starter.last().end();
        long end = System.currentTimeMillis() + 5000;
        while (runs.active() != null && System.currentTimeMillis() < end) Thread.sleep(5);

        record.start(entry("s1"), "a", null);
        p = record.recordPart(SessionData.summary(entry("s1"), runs));
        assertFalse(p.canRecord);
        assertEquals("active", p.reason);
        assertEquals("a", p.activeRecord.key);
        assertEquals("s1", p.activeRecord.sessionId);
    }

    @Test
    public void anEmptySuiteCanRecordItsFirstScenario() throws Exception {
        Files.delete(folder.resolve("scenarios").resolve("a.json"));
        SessionData.RecordPart p = record.recordPart(SessionData.summary(entry("s1"), runs));
        assertTrue(p.reason, p.canRecord);
        assertEquals("first", record.start(entry("s1"), null, "first"));
    }

    // ---- commands (Task 9, R-64; spec sections 7.3 and 8.4) ----

    /** A thread that acts as the agent: it reads commands.jsonl and answers with the function. */
    private abstract static class FakeAgent extends Thread {
        private final Path record;
        volatile boolean stop;
        volatile Throwable failure;

        FakeAgent(Path record) {
            super("fake-agent");
            setDaemon(true);
            this.record = record;
        }

        /** The answer line for a command, or null for no answer. */
        abstract JsonObject answer(JsonObject command);

        @Override
        public void run() {
            JsonLines.Reader reader = new JsonLines.Reader(record.resolve(RecordSession.COMMANDS));
            try {
                while (!stop) {
                    for (String line : reader.readNew()) {
                        JsonObject c = Json.parse(line).getAsJsonObject();
                        JsonObject a = answer(c);
                        if (a == null) continue;
                        a.addProperty("t", "answer");
                        a.addProperty("id", c.get("id").getAsString());
                        JsonLines.append(record.resolve(RecordSession.EVENTS), a.toString());
                    }
                    Thread.sleep(2);
                }
            } catch (Throwable t) {
                failure = t;
            }
        }
    }

    private static JsonObject okAnswer(JsonObject c) {
        JsonObject a = new JsonObject();
        a.addProperty("ok", true);
        JsonObject d = new JsonObject();
        d.addProperty("id", c.get("id").getAsString());
        d.addProperty("n", c.has("n") ? c.get("n").getAsInt() : 0);
        a.add("data", d);
        return a;
    }

    private final List<FakeAgent> agents = new ArrayList<FakeAgent>();

    @After
    public void endAgents() throws Exception {
        for (FakeAgent a : agents) {
            a.stop = true;
            a.join(2000);
            assertNull(a.failure);
        }
    }

    private FakeAgent startAgent(FakeAgent a) {
        agents.add(a);
        a.start();
        return a;
    }

    private Path recording() throws Exception {
        holdRecordLock(folder, "a");
        return folder.resolve(RecordSession.FOLDER);
    }

    private static JsonObject cmd(String json) {
        return Json.parse(json).getAsJsonObject();
    }

    private UiRecord.Answer command(JsonObject body, long ms) throws Exception {
        return record.command(SessionFile.read(folder), body, ms);
    }

    @Test
    public void aCommandGetsItsAnswer() throws Exception {
        Path rec = recording();
        startAgent(new FakeAgent(rec) {
            JsonObject answer(JsonObject c) {
                return okAnswer(c);
            }
        });
        UiRecord.Answer a = command(cmd("{\"cmd\":\"pick\",\"on\":true}"), 2000);
        assertTrue(a.ok);
        assertNull(a.error);
        String id = a.data.getAsJsonObject().get("id").getAsString();
        assertTrue(id, id.matches("[0-9a-f]{32}"));
        List<String> lines = Files.readAllLines(rec.resolve(RecordSession.COMMANDS), StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
        JsonObject line = cmd(lines.get(0));
        assertEquals(id, line.get("id").getAsString());
        assertEquals("pick", line.get("cmd").getAsString());
        assertTrue(line.get("on").getAsBoolean());
    }

    @Test
    public void aClientIdIsReplacedByTheServerId() throws Exception {
        Path rec = recording();
        startAgent(new FakeAgent(rec) {
            JsonObject answer(JsonObject c) {
                return okAnswer(c);
            }
        });
        UiRecord.Answer a = command(cmd("{\"id\":\"mine\",\"cmd\":\"record\"}"), 2000);
        assertTrue(a.data.getAsJsonObject().get("id").getAsString().matches("[0-9a-f]{32}"));
    }

    @Test
    public void aRefusalGivesOkFalseWithErrorAndField() throws Exception {
        Path rec = recording();
        startAgent(new FakeAgent(rec) {
            JsonObject answer(JsonObject c) {
                JsonObject a = new JsonObject();
                a.addProperty("ok", false);
                a.addProperty("error", "bad regex");
                a.addProperty("field", "matches");
                return a;
            }
        });
        UiRecord.Answer a = command(cmd("{\"cmd\":\"addWaitFor\",\"locator\":{},\"attribute\":\"text\",\"matches\":\"(\"}"), 2000);
        assertFalse(a.ok);
        assertEquals("bad regex", a.error);
        assertEquals("matches", a.field);
    }

    @Test
    public void noAnswerGivesNoAnswerAndTheLineStays() throws Exception {
        Path rec = recording();
        long t0 = System.nanoTime();
        try {
            command(cmd("{\"cmd\":\"pause\"}"), 200);
            fail("NoAnswer expected");
        } catch (UiRecord.NoAnswer e) {
            assertEquals("record: the application did not answer", e.getMessage());
        }
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0) >= 190);
        assertEquals(1, Files.readAllLines(rec.resolve(RecordSession.COMMANDS), StandardCharsets.UTF_8).size());
    }

    /** I-1: an answer line over 64 KB (a preview of long texts) arrives. */
    @Test
    public void anAnswerOver64KbArrives() throws Exception {
        Path rec = recording();
        final StringBuilder big = new StringBuilder();
        while (big.length() <= JsonLines.MAX_LINE) big.append('y');
        startAgent(new FakeAgent(rec) {
            JsonObject answer(JsonObject c) {
                JsonObject a = okAnswer(c);
                a.getAsJsonObject("data").addProperty("line", big.toString());
                return a;
            }
        });
        UiRecord.Answer a = command(cmd("{\"cmd\":\"preview\",\"step\":\"s001\"}"), 2000);
        assertTrue(a.ok);
        assertEquals(big.toString(), a.data.getAsJsonObject().get("line").getAsString());
    }

    /** M-5: the wait ends when the recording ends; it does not wait the full time. */
    @Test
    public void theWaitEndsWhenTheRecordingEnds() throws Exception {
        Path rec = recording();
        final Closeable lock = locks.remove(locks.size() - 1);
        Thread ender = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(300);
                    lock.close();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        ender.start();
        long t0 = System.nanoTime();
        try {
            command(cmd("{\"cmd\":\"pause\"}"), 20000);
            fail("Refused expected");
        } catch (UiRuns.Refused e) {
            assertEquals("record: no recording is in progress", e.getMessage());
        }
        ender.join();
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0) < 5000);
        assertEquals(1, Files.readAllLines(rec.resolve(RecordSession.COMMANDS), StandardCharsets.UTF_8).size());
    }

    @Test
    public void withoutARecordingGives409AndWritesNoLine() throws Exception {
        try {
            command(cmd("{\"cmd\":\"pause\"}"), 100);
            fail("Refused expected");
        } catch (UiRuns.Refused e) {
            assertEquals("record: no recording is in progress", e.getMessage());
        }
        assertFalse(Files.exists(folder.resolve(RecordSession.FOLDER).resolve(RecordSession.COMMANDS)));
    }

    @Test
    public void saveAndUnknownCommandsGive400AndWriteNoLine() throws Exception {
        Path rec = recording();
        for (String body : new String[] {"{\"cmd\":\"save\"}", "{\"cmd\":\"fly\"}", "{}", "{\"cmd\":5}", "{\"cmd\":null}"}) {
            try {
                command(cmd(body), 100);
                fail(body);
            } catch (IllegalArgumentException e) {
                assertTrue(e.getMessage(), e.getMessage().startsWith("record: "));
            }
        }
        assertFalse(Files.exists(rec.resolve(RecordSession.COMMANDS)));
    }

    @Test
    public void eachWrongTypeGives400() throws Exception {
        Path rec = recording();
        String[] wrong = {
            "{\"cmd\":\"pick\"}",
            "{\"cmd\":\"pick\",\"on\":\"yes\"}",
            "{\"cmd\":\"waitFor\",\"on\":1}",
            "{\"cmd\":\"addWaitFor\",\"attribute\":\"a\",\"matches\":\"b\"}",
            "{\"cmd\":\"addWaitFor\",\"locator\":[],\"attribute\":\"a\",\"matches\":\"b\"}",
            "{\"cmd\":\"addWaitFor\",\"locator\":{},\"attribute\":1,\"matches\":\"b\"}",
            "{\"cmd\":\"addWaitFor\",\"locator\":{},\"attribute\":\"a\",\"matches\":true}",
            "{\"cmd\":\"addWaitFor\",\"locator\":{},\"attribute\":\"a\",\"matches\":\"b\",\"timeoutMs\":\"5\"}",
            "{\"cmd\":\"addWaitFor\",\"locator\":{},\"attribute\":\"a\",\"matches\":\"b\",\"timeoutMs\":1.5}",
            "{\"cmd\":\"rename\",\"name\":\"x\"}",
            "{\"cmd\":\"rename\",\"step\":\"s001\",\"name\":3}",
            "{\"cmd\":\"rename\",\"step\":2,\"name\":\"x\"}",
            "{\"cmd\":\"group\",\"step\":\"s001\"}",
            "{\"cmd\":\"group\",\"step\":\"s001\",\"group\":false}",
            "{\"cmd\":\"move\",\"step\":\"s001\"}",
            "{\"cmd\":\"move\",\"step\":\"s001\",\"delta\":0}",
            "{\"cmd\":\"move\",\"step\":\"s001\",\"delta\":2}",
            "{\"cmd\":\"move\",\"step\":\"s001\",\"delta\":\"1\"}",
            "{\"cmd\":\"move\",\"step\":\"s001\",\"delta\":1.5}",
            "{\"cmd\":\"delete\"}",
            "{\"cmd\":\"delete\",\"step\":null}",
            "{\"cmd\":\"preview\",\"step\":[]}"
        };
        for (String body : wrong) {
            try {
                command(cmd(body), 100);
                fail(body);
            } catch (IllegalArgumentException e) {
                assertTrue(body + ": " + e.getMessage(), e.getMessage().startsWith("record: "));
            }
        }
        assertFalse(Files.exists(rec.resolve(RecordSession.COMMANDS)));
    }

    @Test
    public void eachRightTypeIsWrittenOnce() throws Exception {
        Path rec = recording();
        startAgent(new FakeAgent(rec) {
            JsonObject answer(JsonObject c) {
                return okAnswer(c);
            }
        });
        String[] right = {
            "{\"cmd\":\"record\"}", "{\"cmd\":\"pause\"}", "{\"cmd\":\"pick\",\"on\":false}",
            "{\"cmd\":\"waitFor\",\"on\":true}",
            "{\"cmd\":\"addWaitFor\",\"locator\":{\"name\":\"x\"},\"attribute\":\"text\",\"matches\":\"b\"}",
            "{\"cmd\":\"addWaitFor\",\"locator\":{},\"attribute\":\"a\",\"matches\":\"b\",\"timeoutMs\":5000}",
            "{\"cmd\":\"rename\",\"step\":\"s001\",\"name\":\"\"}",
            "{\"cmd\":\"group\",\"step\":\"s001\",\"group\":\"\"}",
            "{\"cmd\":\"move\",\"step\":\"s001\",\"delta\":-1}",
            "{\"cmd\":\"move\",\"step\":\"s001\",\"delta\":1}",
            "{\"cmd\":\"delete\",\"step\":\"s001\"}", "{\"cmd\":\"preview\",\"step\":\"s001\"}"
        };
        for (String body : right) assertTrue(body, command(cmd(body), 2000).ok);
        assertEquals(right.length, Files.readAllLines(rec.resolve(RecordSession.COMMANDS), StandardCharsets.UTF_8).size());
    }

    @Test
    public void anAnswerThatCameBeforeTheWaitStartedIsFound() throws Exception {
        Path rec = recording();
        // The agent answers each line at once, with no sleep between the read and the write.
        startAgent(new FakeAgent(rec) {
            JsonObject answer(JsonObject c) {
                return okAnswer(c);
            }
        });
        for (int i = 0; i < 30; i++) assertTrue(command(cmd("{\"cmd\":\"pause\"}"), 2000).ok);
    }

    @Test
    public void anOldAnswerInTheFileIsNotTakenForTheNewOne() throws Exception {
        Path rec = recording();
        JsonLines.append(rec.resolve(RecordSession.EVENTS), "{\"t\":\"answer\",\"id\":\"old\",\"ok\":true}");
        try {
            command(cmd("{\"cmd\":\"pause\"}"), 150);
            fail("NoAnswer expected");
        } catch (UiRecord.NoAnswer e) {
            // right: only an answer after the append of the new line counts
        }
    }

    @Test
    public void twoCommandsAtOnceGiveTwoWholeLinesAndTheirOwnAnswers() throws Exception {
        final Path rec = recording();
        startAgent(new FakeAgent(rec) {
            JsonObject answer(JsonObject c) {
                return okAnswer(c);
            }
        });
        final SessionFile s = SessionFile.read(folder);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> fs = new ArrayList<Future<Integer>>();
            for (int t = 0; t < 2; t++) {
                final int thread = t;
                fs.add(pool.submit(new Callable<Integer>() {
                    public Integer call() throws Exception {
                        int good = 0;
                        for (int i = 0; i < 50; i++) {
                            JsonObject body = cmd("{\"cmd\":\"pause\",\"n\":" + (thread * 100 + i) + "}");
                            UiRecord.Answer a = record.command(s, body, 5000);
                            JsonObject d = a.data.getAsJsonObject();
                            if (a.ok && d.get("n").getAsInt() == thread * 100 + i) good++;
                        }
                        return good;
                    }
                }));
            }
            for (Future<Integer> f : fs) assertEquals(Integer.valueOf(50), f.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        List<String> lines = Files.readAllLines(rec.resolve(RecordSession.COMMANDS), StandardCharsets.UTF_8);
        assertEquals(100, lines.size());
        java.util.Set<String> ids = new java.util.HashSet<String>();
        for (String l : lines) {
            JsonElement e = Json.parse(l);
            assertTrue(l, e.isJsonObject());
            ids.add(e.getAsJsonObject().get("id").getAsString());
        }
        assertEquals(100, ids.size());
    }

    // ---- build and home (WP-14, R-75) ----

    private Path withBuilds(String defaultName, boolean token) throws Exception {
        Path dir = Files.createDirectories(root.resolve("builds"));
        Files.createDirectories(dir.resolve("4711"));
        String def = defaultName == null ? "" : ", \"default\": \"" + Files.createDirectories(dir.resolve(defaultName)).toString().replace("\\", "\\\\") + "\"";
        Files.write(folder.resolve("session.json"), ("{\"schemaVersion\": 1, \"name\": \"S1\", \"build\": {\"dir\": \""
                + dir.toString().replace("\\", "\\\\") + "\"" + def + "}}").getBytes(StandardCharsets.UTF_8));
        String suite = "{\"app\":\"" + (token ? "{build}/app" : "app") + "\",\"workDir\":\"" + folder.toString().replace("\\", "\\\\")
                + "\",\"scenarios\":[\"scenarios\"]}";
        Files.write(folder.resolve("suite.json"), suite.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private void invalidBuild(String text, String build) throws Exception {
        try {
            record.start(entry("s1"), "a", null, build);
            fail("Invalid expected: " + text);
        } catch (UiRecord.Invalid e) {
            assertEquals(text, e.getMessage());
            assertEquals("build", e.field);
        }
        assertEquals(0, starter.count());
    }

    @Test
    public void theChildHasHomeAndNoOrigin() throws Exception {
        Path home = root.resolve("h ö me");
        runs = new UiRuns(list, agent, starter, home);
        record = new UiRecord(list, agent, starter, runs);
        runs.recordCheck(record);
        record.start(entry("s1"), "a", null);
        List<String> w = starter.commands.get(0);
        List<String> c = Arrays.asList(ArgCode.decodeArgs(w.subList(w.indexOf("smoker.cli.Main") + 1, w.size()).toArray(new String[0])));
        assertEquals(home.toString(), c.get(c.indexOf("--home") + 1));
        assertFalse(c.contains("--origin"));
        assertFalse(c.contains("--build"));
    }

    @Test
    public void aListedBuildGivesBuildWithItsPath() throws Exception {
        Path dir = withBuilds(null, true);
        record.start(entry("s1"), "a", null, "4711");
        List<String> c = starter.commands.get(0);
        assertEquals("--build", c.get(c.size() - 2));
        assertEquals(dir.resolve("4711").toString(), c.get(c.size() - 1));
        assertFalse(c.contains("--origin"));
    }

    @Test
    public void aBuildThatIsNotInTheListGives400WithTheFieldBuild() throws Exception {
        withBuilds(null, true);
        invalidBuild("record: the build .. is not in the list", "..");
        invalidBuild("record: the build C:\\x is not in the list", "C:\\x");
        invalidBuild("record: the build nope is not in the list", "nope");
    }

    @Test
    public void tokenWithoutDefaultAndWithoutBuildGivesChooseABuild() throws Exception {
        withBuilds(null, true);
        invalidBuild("record: choose a build", null);
    }

    @Test
    public void aBuildForASuiteWithoutTheTokenGives400() throws Exception {
        withBuilds(null, false);
        invalidBuild("record: the suite file has no {build}", "4711");
    }

    @Test
    public void theDefaultGivesNoBuildArgument() throws Exception {
        withBuilds("current", true);
        record.start(entry("s1"), "a", null, "");
        assertFalse(starter.commands.get(0).contains("--build"));
    }

    // ---- the running application (WP-15, R-84) ----

    private Closeable appRunning(String kind, Path sessionFolder) throws Exception {
        RunningApp.Record r = new RunningApp.Record();
        r.schemaVersion = 1;
        r.kind = kind;
        r.session = sessionFolder.toString();
        r.pid = Long.MAX_VALUE;
        r.name = "x";
        RunningApp.write(root.resolve("home"), r);
        runs.appCheck(new UiApp(root.resolve("home"), agent, starter, null, list));
        Closeable c = SessionRuns.lock(RunningApp.dir(root.resolve("home")), RunningApp.LOCK, 0);
        locks.add(c);
        return c;
    }

    @Test
    public void theReasonIsApplicationForAForeignRunningApplication() throws Exception {
        appRunning("started", root.resolve("another"));
        SessionData.RecordPart p = record.recordPart(SessionData.summary(entry("s1"), runs));
        assertEquals("application", p.reason);
        assertFalse(p.canRecord);
        assertNull(p.running);
        refused("record: an application of another session is running", new Call() {
            public void call() throws Exception {
                record.start(entry("s1"), "a", null);
            }
        });
        assertEquals(0, starter.count());
    }

    @Test
    public void theReasonIsApplicationForAHeldLockWithoutARecord() throws Exception {
        java.nio.file.Files.createDirectories(RunningApp.dir(root.resolve("home")));
        runs.appCheck(new UiApp(root.resolve("home"), agent, starter, null, list));
        locks.add(SessionRuns.lock(RunningApp.dir(root.resolve("home")), RunningApp.LOCK, 0));
        SessionData.RecordPart p = record.recordPart(SessionData.summary(entry("s1"), runs));
        assertEquals("application", p.reason);
        assertFalse(p.canRecord);
        refused("record: an application holds the application lock and has no record", new Call() {
            public void call() throws Exception {
                record.start(entry("s1"), "a", null);
            }
        });
        assertEquals(0, starter.count());
    }

    @Test
    public void eachArgumentOfTheRecordChildIsPlain() throws Exception {
        Path f = session("Çağrı Ö/s 1", "S2", "[\"scenarios\"]");
        list.add(f, "S2");
        record.start(entry("s2"), "a", null);
        List<String> c = starter.commands.get(starter.count() - 1);
        int main = c.indexOf("smoker.cli.Main");
        assertEquals(ArgCode.MARK, c.get(main + 1));
        for (String w : c.subList(main + 1, c.size())) assertTrue(w, ArgCode.plain(w));
        List<String> back = Arrays.asList(ArgCode.decodeArgs(c.subList(main + 1, c.size()).toArray(new String[0])));
        assertEquals("record", back.get(0));
        assertEquals(f.toString(), back.get(back.indexOf("--session") + 1));
    }

    @Test
    public void anOwnRunningApplicationAddsRunning() throws Exception {
        appRunning("connected", folder);
        SessionData.RecordPart p = record.recordPart(SessionData.summary(entry("s1"), runs));
        assertTrue(p.canRecord);
        assertEquals(Boolean.TRUE, p.running);
        record.start(entry("s1"), "a", null);
        assertEquals(Arrays.asList(javaCommand(), "-cp", System.getProperty("java.class.path"), "smoker.cli.Main", "record",
                "--session", folder.toString(), "--agent", agent.toString(), "--scenario", "a",
                "--home", root.resolve("home").toString(), "--running"), starter.commands.get(0));
    }

    @Test
    public void aBuildWithAnOwnRunningApplicationIs400() throws Exception {
        withBuilds("4711", true); // a session with a build list: a listed name is valid without the application
        appRunning("started", folder);
        try {
            record.start(entry("s1"), "a", null, "4711");
            fail("Invalid expected");
        } catch (UiRecord.Invalid e) {
            assertEquals("record: --build cannot be used with the running application", e.getMessage());
            assertEquals("build", e.field);
        }
        assertEquals(0, starter.count());
        // no build choice is needed: the application has its build
        record.start(entry("s1"), "a", null);
        assertFalse(starter.commands.get(0).contains("--build"));
    }

    @Test
    public void anAgentJarThatTheCodePageCannotCarryGives409WithT1() throws Exception {
        Path jar = Files.createDirectories(root.resolve("a\u011F")).resolve("smoker-agent.jar");
        Files.write(jar, new byte[0]);
        UiRecord rec = new UiRecord(list, jar, starter, runs);
        CodePage.testCharset = Charset.forName("windows-1252");
        try {
            rec.start(entry("s1"), "a", null);
            fail("Refused expected");
        } catch (UiRuns.Refused e) {
            assertEquals("record: the code page windows-1252 of this PC cannot carry the character U+11F in the path of the agent jar: " + jar + ". Put smoker-agent.jar in a folder with an ASCII path.", e.getMessage());
        } finally {
            CodePage.testCharset = null;
        }
        assertEquals(0, starter.count());
    }
}
