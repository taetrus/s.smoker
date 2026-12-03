package smoker.cli;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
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
        folder = session("s 1 ä", "S1", "[\"scenarios\"]");
        agent = root.resolve("agent.jar");
        Files.write(agent, new byte[0]);
        list = new SessionList(root.resolve("home"));
        list.add(folder, "S1");
        starter = new UiRunsTest.FakeStarter();
        runs = new UiRuns(list, agent, starter);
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
                "--session", folder.toString(), "--agent", agent.toString(), "--scenario", "a"), starter.commands.get(0));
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
        assertEquals(Arrays.asList("--scenario", "b_2", "--new"), second.subList(second.size() - 3, second.size()));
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
}
