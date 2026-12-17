package smoker.cli;

import com.google.gson.JsonObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.io.JsonLines;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Action;
import smoker.core.model.LintFile;
import smoker.core.model.Locator;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The save of a recording into the session (WP-13, R-65; spec section 9). */
public class UiRecordSaveTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private Path folder;
    private Path scenarios;
    private Path rec;
    private SessionList list;
    private UiRunsTest.FakeStarter starter;
    private UiRuns runs;
    private UiRecord record;
    private SessionUndo undo;
    private final Object changes = new Object();
    private Closeable recordLock;
    private final List<Closeable> locks = new ArrayList<Closeable>();
    private final List<TestAgent> agents = new ArrayList<TestAgent>();

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        folder = root.resolve("s 1");
        scenarios = folder.resolve("scenarios");
        Files.createDirectories(scenarios);
        SessionFile.write(folder, "S1", null, 20, null);
        text(folder.resolve("suite.json"), "{\"app\":\"java -jar app.jar\",\"workDir\":\""
                + folder.toString().replace("\\", "\\\\") + "\",\"scenarios\":[\"scenarios\"]}");
        writeScenario(scenarios.resolve("a.json"), "Name", 1);
        golden(scenarios.resolve("a.json"), "Name", 1, "old");
        rec = folder.resolve(RecordSession.FOLDER);
        Path agent = root.resolve("agent.jar");
        Files.write(agent, new byte[0]);
        list = new SessionList(root.resolve("home"));
        list.add(folder, "S1");
        starter = new UiRunsTest.FakeStarter();
        runs = new UiRuns(list, agent, starter, root.resolve("home"));
        record = new UiRecord(list, agent, starter, runs);
        runs.recordCheck(record);
        record.saveTimeoutMs = 5000;
        undo = new SessionUndo(root.resolve("home"));
    }

    @After
    public void tearDown() throws Exception {
        for (TestAgent a : agents) {
            a.stop = true;
            a.join(2000);
        }
        for (TestAgent a : agents) assertNull(String.valueOf(a.failure), a.failure);
        endRecording();
        for (Closeable c : locks) c.close();
    }

    // ---- helpers ----

    private static void text(Path f, String s) throws Exception {
        Files.write(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private static Scenario scenario(String name, int steps) {
        Scenario sc = new Scenario();
        sc.name = name;
        for (int i = 1; i <= steps; i++) {
            Locator l = new Locator();
            l.name = "demo.go" + i;
            String id = String.format(java.util.Locale.ROOT, "s%03d", i);
            sc.steps.add(new Step(id, "step " + id, Action.click(l)));
        }
        return sc;
    }

    private static void writeScenario(Path f, String name, int steps) throws Exception {
        Json.write(f, scenario(name, steps));
    }

    private static Snapshot snap(String text) {
        Snapshot s = new Snapshot();
        NodeSnapshot f = new NodeSnapshot();
        f.path = "[#f]";
        f.type = "JFrame";
        f.name = "f";
        f.title = "Main";
        s.nodes.add(f);
        NodeSnapshot n = new NodeSnapshot();
        n.path = "[#f]/#f.a";
        n.type = "JLabel";
        n.name = "f.a";
        n.text = text;
        s.nodes.add(n);
        return s;
    }

    private static void golden(Path scenarioFile, String name, int steps, String text) throws Exception {
        LinkedHashMap<String, Snapshot> g = new LinkedHashMap<String, Snapshot>();
        for (int i = 1; i <= steps; i++) g.put(String.format(java.util.Locale.ROOT, "s%03d", i), snap(text + i));
        ScenarioFiles.writeGolden(scenarioFile, name, g);
    }

    private static byte[] read(Path f) throws Exception {
        return Files.readAllBytes(f);
    }

    /** Holds the lock of record.lock with record.json, as the CLI does, and one steps event with unsaved true. */
    private void startRecording(String key, boolean isNew) throws Exception {
        Files.createDirectories(rec.resolve(RecordSession.DRAFT));
        JsonObject r = new JsonObject();
        r.addProperty("schemaVersion", 1);
        r.addProperty("id", "20261203-081500");
        r.addProperty("key", key);
        r.addProperty("newScenario", isNew);
        r.addProperty("startedAt", 1L);
        Json.writeAtomic(rec.resolve(RecordSession.RECORD), r);
        JsonLines.append(rec.resolve(RecordSession.EVENTS), "{\"t\":\"phase\",\"phase\":\"ready\"}");
        JsonLines.append(rec.resolve(RecordSession.EVENTS), "{\"t\":\"steps\",\"steps\":[],\"unsaved\":true}");
        recordLock = SessionRuns.lock(rec, RecordSession.LOCK, 0);
    }

    private void endRecording() throws Exception {
        if (recordLock != null) {
            recordLock.close();
            recordLock = null;
        }
    }

    private Path draft(String key) {
        return rec.resolve(RecordSession.DRAFT).resolve(key + ".json");
    }

    /** What the test agent writes at a save. */
    private abstract static class Draft {
        /** Writes the draft files. Gives the answer data, or null for a refusal. */
        abstract JsonObject write(String saveId) throws Exception;
    }

    /** A draft of {@code steps} steps with a golden for each step, and a lint file when {@code lint} is true. */
    private Draft draftOf(final String key, final String name, final int steps, final boolean lint, final String text) {
        return new Draft() {
            JsonObject write(String saveId) throws Exception {
                Path d = draft(key);
                writeScenario(d, name, steps);
                golden(d, name, steps, text);
                JsonObject data = new JsonObject();
                data.addProperty("steps", steps);
                data.addProperty("snapshots", steps);
                if (lint) {
                    LintFile lf = new LintFile();
                    lf.scenarioName = name;
                    Json.write(ScenarioFiles.lintPath(d), lf);
                    data.addProperty("lint", 0);
                }
                data.addProperty("message", "saved " + d + " (" + steps + " steps, " + steps + " snapshots)");
                return data;
            }
        };
    }

    /** A thread that acts as the agent: it answers save with the draft, after a delay. Other commands get no answer. */
    private final class TestAgent extends Thread {
        volatile boolean stop;
        volatile Throwable failure;
        volatile long delayMs;
        volatile Draft draft;
        final List<String> saveIds = new ArrayList<String>();

        TestAgent(Draft draft) {
            super("test-agent");
            setDaemon(true);
            this.draft = draft;
        }

        @Override
        public void run() {
            JsonLines.Reader reader = new JsonLines.Reader(rec.resolve(RecordSession.COMMANDS));
            try {
                while (!stop) {
                    for (String line : reader.readNew()) {
                        JsonObject c = Json.parse(line).getAsJsonObject();
                        if (!"save".equals(c.get("cmd").getAsString())) continue;
                        String id = c.get("id").getAsString();
                        if (delayMs > 0) Thread.sleep(delayMs);
                        JsonObject data = draft.write(id);
                        JsonObject a = new JsonObject();
                        a.addProperty("t", "answer");
                        a.addProperty("id", id);
                        if (data == null) {
                            a.addProperty("ok", false);
                            a.addProperty("error", "save failed: java.io.IOException: disk full");
                        } else {
                            JsonLines.append(rec.resolve(RecordSession.EVENTS),
                                    "{\"t\":\"steps\",\"steps\":[],\"unsaved\":false,\"saveId\":\"" + id + "\"}");
                            a.addProperty("ok", true);
                            a.add("data", data);
                        }
                        synchronized (saveIds) {
                            saveIds.add(id);
                        }
                        JsonLines.append(rec.resolve(RecordSession.EVENTS), a.toString());
                    }
                    Thread.sleep(2);
                }
            } catch (Throwable t) {
                failure = t;
            }
        }
    }

    private TestAgent agent(Draft d) {
        TestAgent a = new TestAgent(d);
        agents.add(a);
        a.start();
        return a;
    }

    private UiRecord.SaveAnswer save() throws Exception {
        return record.save(SessionFile.read(folder), "s1", undo, changes);
    }

    private SessionFile session() throws Exception {
        return SessionFile.read(folder);
    }

    private SessionRecord.State state() throws Exception {
        return SessionRecord.read(session(), null, false, System.currentTimeMillis());
    }

    private interface Call {
        void call() throws Exception;
    }

    private static void refused(String text, Call c) throws Exception {
        try {
            c.call();
            fail("409 expected: " + text);
        } catch (SessionWrite.Refused e) {
            assertEquals(text, e.getMessage());
        } catch (UiRuns.Refused e) {
            assertEquals(text, e.getMessage());
        }
    }

    private SessionUndo.Info undoInfo(String key) throws Exception {
        return undo.info("s1", SessionUndo.scenarioSlot(key), SessionUndo.scenarioFiles(session(), key));
    }

    // ---- tests ----

    @Test
    public void aSaveOfANewScenarioWritesTheThreeFiles() throws Exception {
        startRecording("first", true);
        agent(draftOf("first", "first", 2, true, "new"));
        UiRecord.SaveAnswer a = save();
        assertTrue(a.saved);
        assertEquals("first", a.key);
        assertEquals(2, a.steps);
        assertEquals(2, a.snapshots);
        assertEquals(Integer.valueOf(0), a.lint);
        assertTrue(a.message, a.message.startsWith("saved "));
        Path f = scenarios.resolve("first.json");
        assertArrayEquals(read(draft("first")), read(f));
        assertArrayEquals(read(ScenarioFiles.goldenPath(draft("first"))), read(ScenarioFiles.goldenPath(f)));
        assertArrayEquals(read(ScenarioFiles.lintPath(draft("first"))), read(ScenarioFiles.lintPath(f)));
        assertEquals(2, ScenarioFiles.readGolden(f).size());
        JsonObject tree = Json.parse(Json.toString(a)).getAsJsonObject();
        assertEquals(6, tree.entrySet().size());
    }

    @Test
    public void aNewScenarioFolderIsMadeWhenItDoesNotExist() throws Exception {
        text(folder.resolve("suite.json"), "{\"app\":\"java -jar app.jar\",\"scenarios\":[\"new dir\",\"scenarios\"]}");
        startRecording("first", true);
        agent(draftOf("first", "first", 1, true, "new"));
        save();
        assertTrue(Files.isRegularFile(folder.resolve("new dir").resolve("first.json")));
        assertTrue(Files.isRegularFile(folder.resolve("new dir").resolve("first.golden.json")));
    }

    @Test
    public void theScenarioListHasTheNewScenarioAfterTheSave() throws Exception {
        startRecording("first", true);
        agent(draftOf("first", "first", 2, true, "new"));
        save();
        List<String> keys = new ArrayList<String>();
        for (ApiReplies.ScenarioSummary s : ScenarioViews.scenarios(session())) {
            keys.add(s.key);
            if (s.key.equals("first")) {
                assertEquals(2, s.steps);
                assertTrue(s.golden);
            }
        }
        assertTrue(keys.toString(), keys.contains("first"));
        assertEquals(2, keys.size());
    }

    @Test
    public void aSaveOfAPresentScenarioReplacesItsFiles() throws Exception {
        startRecording("a", false);
        agent(draftOf("a", "Name", 3, true, "rec"));
        UiRecord.SaveAnswer ans = save();
        assertEquals("a", ans.key);
        Path f = scenarios.resolve("a.json");
        assertArrayEquals(read(draft("a")), read(f));
        assertEquals(3, ScenarioFiles.readScenario(f).steps.size());
        assertEquals("rec1", ScenarioFiles.readGolden(f).get("s001").nodes.get(1).text);
        assertTrue(Files.isRegularFile(ScenarioFiles.lintPath(f)));
    }

    @Test
    public void theUndoOfANewScenarioDeletesTheScenarioAndTheGoldenAndKeepsTheLint() throws Exception {
        startRecording("first", true);
        agent(draftOf("first", "first", 2, true, "new"));
        save();
        endRecording();
        SessionUndo.Info i = undoInfo("first");
        assertNotNull(i);
        assertEquals("record", i.what);
        assertEquals("recorded the scenario", i.text);
        assertTrue(i.can);
        undo.undo("s1", SessionUndo.scenarioSlot("first"), SessionUndo.scenarioFiles(session(), "first"));
        Path f = scenarios.resolve("first.json");
        assertFalse(Files.exists(f));
        assertFalse(Files.exists(ScenarioFiles.goldenPath(f)));
        assertTrue(Files.isRegularFile(ScenarioFiles.lintPath(f)));
    }

    @Test
    public void theUndoOfAPresentScenarioPutsBackTheBytes() throws Exception {
        Path f = scenarios.resolve("a.json");
        byte[] before = read(f);
        byte[] beforeGolden = read(ScenarioFiles.goldenPath(f));
        startRecording("a", false);
        agent(draftOf("a", "Name", 3, true, "rec"));
        save();
        endRecording();
        undo.undo("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session(), "a"));
        assertArrayEquals(before, read(f));
        assertArrayEquals(beforeGolden, read(ScenarioFiles.goldenPath(f)));
    }

    @Test
    public void aSecondSaveReplacesTheUndoSlot() throws Exception {
        Path f = scenarios.resolve("a.json");
        startRecording("a", false);
        TestAgent t = agent(draftOf("a", "Name", 2, true, "one"));
        save();
        byte[] first = read(f);
        byte[] firstGolden = read(ScenarioFiles.goldenPath(f));
        t.draft = draftOf("a", "Name", 3, true, "two");
        save();
        assertEquals(3, ScenarioFiles.readScenario(f).steps.size());
        endRecording();
        undo.undo("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session(), "a"));
        assertArrayEquals(first, read(f));
        assertArrayEquals(firstGolden, read(ScenarioFiles.goldenPath(f)));
        assertNull(undoInfo("a"));
    }

    @Test
    public void aDraftWithoutALintLeavesTheLintOfTheSession() throws Exception {
        Path lint = ScenarioFiles.lintPath(scenarios.resolve("a.json"));
        text(lint, "{\"scenarioName\":\"old\",\"lint\":[]}\n");
        byte[] before = read(lint);
        startRecording("a", false);
        agent(draftOf("a", "Name", 2, false, "rec"));
        UiRecord.SaveAnswer a = save();
        assertNull(a.lint);
        assertFalse(Json.parse(Json.toString(a)).getAsJsonObject().has("lint"));
        assertArrayEquals(before, read(lint));
        assertEquals(2, ScenarioFiles.readScenario(scenarios.resolve("a.json")).steps.size());
    }

    @Test
    public void aRunInProgressGives409AndWritesNothing() throws Exception {
        Path f = scenarios.resolve("a.json");
        byte[] before = read(f);
        Path run = Files.createDirectories(folder.resolve("runs").resolve("20240101-000000"));
        locks.add(SessionRuns.lock(run, 0));
        startRecording("a", false);
        agent(draftOf("a", "Name", 3, true, "rec"));
        refused("record: a run of this session is in progress", new Call() {
            public void call() throws Exception {
                save();
            }
        });
        assertArrayEquals(before, read(f));
        assertFalse(Files.exists(ScenarioFiles.lintPath(f)));
        assertFalse(Files.exists(rec.resolve(RecordSession.SAVED)));
        assertNull(undoInfo("a"));
        assertTrue(state().unsaved);
    }

    @Test
    public void aKeyThatLeftTheSuiteGives409() throws Exception {
        startRecording("a", false);
        agent(draftOf("a", "Name", 3, true, "rec"));
        Files.delete(scenarios.resolve("a.json"));
        refused("record: the scenario a is not in the suite now", new Call() {
            public void call() throws Exception {
                save();
            }
        });
        assertFalse(Files.exists(scenarios.resolve("a.json")));
        assertFalse(Files.exists(rec.resolve(RecordSession.SAVED)));
    }

    @Test
    public void aDamagedDraftGives500AndWritesNothing() throws Exception {
        Path f = scenarios.resolve("a.json");
        byte[] before = read(f);
        byte[] beforeGolden = read(ScenarioFiles.goldenPath(f));
        startRecording("a", false);
        final Draft good = draftOf("a", "Name", 3, true, "rec");
        TestAgent t = agent(new Draft() {
            JsonObject write(String saveId) throws Exception {
                JsonObject d = good.write(saveId);
                text(draft("a"), "{\"schemaVersion\":2,\"steps\":[");
                return d;
            }
        });
        for (int round = 0; round < 2; round++) {
            try {
                save();
                fail("500 expected");
            } catch (UiRecord.Damaged e) {
                assertEquals("record: the draft is damaged", e.getMessage());
            }
            assertArrayEquals(before, read(f));
            assertArrayEquals(beforeGolden, read(ScenarioFiles.goldenPath(f)));
            assertFalse(Files.exists(ScenarioFiles.lintPath(f)));
            assertFalse(Files.exists(rec.resolve(RecordSession.SAVED)));
            assertNull(undoInfo("a"));
            // Round 2: the scenario is good, the golden is damaged.
            t.draft = new Draft() {
                JsonObject write(String saveId) throws Exception {
                    JsonObject d = good.write(saveId);
                    text(ScenarioFiles.goldenPath(draft("a")), "{\"schemaVersion\":2,\"steps\":[{\"id\":\"s001\"}]}");
                    return d;
                }
            };
        }
    }

    @Test
    public void aRefusalOfTheAgentGives409AndWritesNothing() throws Exception {
        Path f = scenarios.resolve("a.json");
        byte[] before = read(f);
        startRecording("a", false);
        agent(new Draft() {
            JsonObject write(String saveId) {
                return null;
            }
        });
        refused("save failed: java.io.IOException: disk full", new Call() {
            public void call() throws Exception {
                save();
            }
        });
        assertArrayEquals(before, read(f));
        assertFalse(Files.exists(rec.resolve(RecordSession.SAVED)));
    }

    @Test
    public void withoutARecordingGives409() throws Exception {
        refused("record: no recording is in progress", new Call() {
            public void call() throws Exception {
                save();
            }
        });
        assertFalse(Files.exists(rec.resolve(RecordSession.COMMANDS)));
    }

    @Test
    public void noAnswerGives504AndUnsavedStaysTrue() throws Exception {
        Path f = scenarios.resolve("a.json");
        byte[] before = read(f);
        startRecording("a", false);
        record.saveTimeoutMs = 200;
        try {
            save();
            fail("504 expected");
        } catch (UiRecord.NoAnswer e) {
            assertEquals("record: the application did not answer", e.getMessage());
        }
        assertArrayEquals(before, read(f));
        assertFalse(Files.exists(rec.resolve(RecordSession.SAVED)));
        assertTrue(state().unsaved);
        List<String> lines = Files.readAllLines(rec.resolve(RecordSession.COMMANDS), StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
        assertEquals("save", Json.parse(lines.get(0)).getAsJsonObject().get("cmd").getAsString());
    }

    @Test
    public void aFailedWriteRollsBackAndUnsavedStaysTrue() throws Exception {
        Path f = scenarios.resolve("a.json");
        byte[] before = read(f);
        Path goldenFile = ScenarioFiles.goldenPath(f);
        Files.delete(goldenFile);
        Files.createDirectories(goldenFile);
        text(goldenFile.resolve("keep"), "x");
        startRecording("a", false);
        agent(draftOf("a", "Name", 3, true, "rec"));
        try {
            save();
            fail("a failed write expected");
        } catch (java.io.IOException e) {
            assertFalse(e instanceof SessionWrite.Refused);
        }
        assertArrayEquals(before, read(f));
        assertTrue(Files.isDirectory(goldenFile));
        assertFalse(Files.exists(ScenarioFiles.lintPath(f)));
        assertFalse(Files.exists(rec.resolve(RecordSession.SAVED)));
        assertNull(undoInfo("a"));
        assertTrue(state().unsaved);
    }

    @Test
    public void aFailedWriteOfTheLintRollsBackTheScenarioAndTheGolden() throws Exception {
        Path f = scenarios.resolve("a.json");
        byte[] before = read(f);
        byte[] beforeGolden = read(ScenarioFiles.goldenPath(f));
        Path lint = ScenarioFiles.lintPath(f);
        Files.createDirectories(lint);
        text(lint.resolve("keep"), "x");
        startRecording("a", false);
        agent(draftOf("a", "Name", 3, true, "rec"));
        try {
            save();
            fail("a failed write expected");
        } catch (java.io.IOException e) {
            assertFalse(e instanceof SessionWrite.Refused);
        }
        assertArrayEquals(before, read(f));
        assertArrayEquals(beforeGolden, read(ScenarioFiles.goldenPath(f)));
        assertTrue(Files.isDirectory(lint));
        assertFalse(Files.exists(rec.resolve(RecordSession.SAVED)));
        assertNull(undoInfo("a"));
        assertTrue(state().unsaved);
    }

    @Test
    public void aLateAnswerOfTheAgentLeavesUnsavedTrue() throws Exception {
        Path f = scenarios.resolve("a.json");
        byte[] before = read(f);
        startRecording("a", false);
        record.saveTimeoutMs = 200;
        TestAgent t = agent(draftOf("a", "Name", 3, true, "late"));
        t.delayMs = 600;
        try {
            save();
            fail("504 expected");
        } catch (UiRecord.NoAnswer e) {
            assertEquals("record: the application did not answer", e.getMessage());
        }
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            synchronized (t.saveIds) {
                if (!t.saveIds.isEmpty()) break;
            }
            Thread.sleep(10);
        }
        synchronized (t.saveIds) {
            assertEquals(1, t.saveIds.size());
        }
        assertArrayEquals(before, read(f));
        assertTrue(state().unsaved);
        // The next save copies the draft.
        t.delayMs = 0;
        record.saveTimeoutMs = 5000;
        save();
        assertArrayEquals(read(draft("a")), read(f));
        assertEquals("late1", ScenarioFiles.readGolden(f).get("s001").nodes.get(1).text);
        assertFalse(state().unsaved);
    }

    @Test
    public void saveOfAKeyWithABlankAndANonAsciiCharacter() throws Exception {
        String key = "orders create ü";
        Path f = scenarios.resolve(key + ".json");
        writeScenario(f, "Orders", 1);
        byte[] before = read(f);
        startRecording(key, false);
        agent(draftOf(key, "Orders", 2, true, "rec"));
        UiRecord.SaveAnswer a = save();
        assertEquals(key, a.key);
        assertArrayEquals(read(draft(key)), read(f));
        assertTrue(Files.isRegularFile(ScenarioFiles.goldenPath(f)));
        assertTrue(Files.isRegularFile(ScenarioFiles.lintPath(f)));
        endRecording();
        SessionUndo.Info i = undoInfo(key);
        assertNotNull(i);
        assertTrue(i.can);
        undo.undo("s1", SessionUndo.scenarioSlot(key), SessionUndo.scenarioFiles(session(), key));
        assertArrayEquals(before, read(f));
        assertFalse(Files.exists(ScenarioFiles.goldenPath(f)));
    }

    @Test
    public void savedJsonHasTheIdOfTheSaveCommand() throws Exception {
        startRecording("a", false);
        TestAgent t = agent(draftOf("a", "Name", 2, true, "rec"));
        assertTrue(state().unsaved);
        long t0 = System.currentTimeMillis();
        save();
        JsonObject saved = Json.readTree(rec.resolve(RecordSession.SAVED)).getAsJsonObject();
        List<String> lines = Files.readAllLines(rec.resolve(RecordSession.COMMANDS), StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
        String id = Json.parse(lines.get(0)).getAsJsonObject().get("id").getAsString();
        assertEquals(id, saved.get("saveId").getAsString());
        synchronized (t.saveIds) {
            assertEquals(id, t.saveIds.get(0));
        }
        assertTrue(saved.get("at").getAsLong() >= t0);
        SessionRecord.State st = state();
        assertFalse(st.unsaved);
        assertEquals(Long.valueOf(saved.get("at").getAsLong()), st.savedAt);
    }

    @Test
    public void theWaitDoesNotHoldTheLockChanges() throws Exception {
        startRecording("a", false);
        final Draft good = draftOf("a", "Name", 2, true, "rec");
        agent(new Draft() {
            JsonObject write(String saveId) throws Exception {
                final boolean[] got = new boolean[1];
                Thread other = new Thread() {
                    @Override
                    public void run() {
                        synchronized (changes) {
                            got[0] = true;
                        }
                    }
                };
                other.setDaemon(true);
                other.start();
                other.join(2000);
                if (!got[0]) throw new IllegalStateException("the lock changes is held during the wait");
                return good.write(saveId);
            }
        });
        assertTrue(save().saved);
    }
}
