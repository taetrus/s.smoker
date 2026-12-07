package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.model.Action;
import smoker.core.model.JobResult;
import smoker.core.model.Locator;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Step;

import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** F-35, R-79: the request that adds an ignore rule for one attribute of one component. */
public class SessionIgnoreTest {

    private static final long START = System.currentTimeMillis() - 50000;
    private static final String R1 = "20240101-000001";
    private static final String R2 = "20240101-000002";
    private static final String PATH = "[Settings]/#@SettingsDialog.modelField";
    private static final String REGEX = "^\\[Settings\\]/#@SettingsDialog\\.modelField$";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path folder;
    private Path file;
    private SessionFile session;
    private SessionUndo undo;
    private UiRuns runs;

    @Before
    public void setUp() throws Exception {
        Path root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        folder = root.resolve("s1");
        Files.createDirectories(folder.resolve("scenarios"));
        SessionFile.write(folder, "S1", null, 20, null);
        Files.write(folder.resolve("suite.json"), ("{\"app\":\"java -jar app.jar\",\"workDir\":\""
                + folder.toString().replace("\\", "\\\\") + "\",\"scenarios\":[\"scenarios\"]}").getBytes("UTF-8"));
        session = SessionFile.read(folder);
        undo = new SessionUndo(root.resolve("home"));
        runs = new UiRuns(new SessionList(root.resolve("home")), null, UiRunsTest.REFUSE, root.resolve("home"));
        file = scenario("a");
        run(R1, "a");
    }

    private Path scenario(String key) throws Exception {
        Scenario sc = new Scenario();
        sc.name = key;
        Locator l = new Locator();
        l.name = "f.go";
        sc.steps.add(new Step("s001", "s001", Action.click(l)));
        Path f = folder.resolve("scenarios").resolve(key + ".json");
        Json.write(f, sc);
        Files.setLastModifiedTime(f, FileTime.fromMillis(START - 10000));
        return f;
    }

    private void run(String runId, String key) throws Exception {
        Path run = Files.createDirectories(folder.resolve("runs").resolve(runId));
        Path jobFile = run.resolve(JobResult.FILE);
        JobResult job = Files.exists(jobFile) ? Json.read(jobFile, JobResult.class) : new JobResult();
        job.startedAt = START;
        job.finishedAt = START + 1000;
        JobResult.Scenario js = new JobResult.Scenario();
        js.key = key;
        js.dir = key;
        js.name = key;
        js.status = RunResult.Status.FAIL;
        job.scenarios.add(js);
        Json.write(jobFile, job);
        RunResult rr = new RunResult();
        rr.status = RunResult.Status.FAIL;
        rr.startedAt = START;
        rr.finishedAt = START + 1000;
        rr.compare = "all";
        RunResult.StepResult sr = new RunResult.StepResult();
        sr.stepId = "s001";
        sr.stepName = "s001";
        sr.status = RunResult.Status.FAIL;
        rr.steps.add(sr);
        RunResult.StepResult sr2 = new RunResult.StepResult();
        sr2.stepId = "s002";
        sr2.stepName = "s002";
        sr2.status = RunResult.Status.FAIL;
        rr.steps.add(sr2);
        Files.createDirectories(run.resolve(key));
        Json.write(run.resolve(key).resolve("run-result.json"), rr);
    }

    private SessionIgnore.Result add(String path, String attribute) throws Exception {
        return SessionIgnore.add(session, "s1", R1, "a", path, attribute, undo, runs);
    }

    private JsonObject tree() throws Exception {
        return Json.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private JsonArray fields() throws Exception {
        return tree().getAsJsonObject("ignore").getAsJsonArray("fields");
    }

    private void refuses(String text) throws Exception {
        byte[] before = Files.readAllBytes(file);
        try {
            add(PATH, "text");
            fail("Refused expected: " + text);
        } catch (SessionWrite.Refused e) {
            assertEquals(text, e.getMessage());
        }
        assertArrayEquals(before, Files.readAllBytes(file));
        assertNull(undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")));
    }

    @Test
    public void twoClicksOnTheSameRunBothWrite() throws Exception {
        assertTrue(add(PATH, "text").added);
        assertTrue(add(PATH, "enabled").added);
        assertEquals("[\"text\",\"enabled\"]", fields().get(0).getAsJsonObject().getAsJsonArray("attributes").toString());
    }

    @Test
    public void aNewRuleIsAppended() throws Exception {
        JsonObject old = tree();
        SessionIgnore.Result r = add(PATH, "text");
        assertTrue(r.added);
        assertEquals(REGEX, r.path);
        assertEquals("text", r.attribute);
        JsonArray f = fields();
        assertEquals(1, f.size());
        assertEquals(REGEX, f.get(0).getAsJsonObject().get("path").getAsString());
        assertEquals("[\"text\"]", f.get(0).getAsJsonObject().getAsJsonArray("attributes").toString());
        JsonObject now = tree();
        now.remove("ignore");
        old.remove("ignore");
        assertEquals(old, now);
    }

    @Test
    public void aSecondAttributeJoinsTheSameRule() throws Exception {
        add(PATH, "text");
        assertTrue(add(PATH, "enabled").added);
        JsonArray f = fields();
        assertEquals(1, f.size());
        assertEquals("[\"text\",\"enabled\"]", f.get(0).getAsJsonObject().getAsJsonArray("attributes").toString());
    }

    @Test
    public void aRuleThatExistsWritesNothing() throws Exception {
        add(PATH, "text");
        byte[] before = Files.readAllBytes(file);
        SessionUndo.Info info = undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertFalse(add(PATH, "text").added);
        assertArrayEquals(before, Files.readAllBytes(file));
        assertEquals(info.text, undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")).text);
    }

    @Test
    public void itemsAndCellsMapToTheWholeAttribute() throws Exception {
        assertEquals("items", add(PATH, "items[3]").attribute);
        assertFalse(add(PATH, "items").added);
        assertEquals("cells", add(PATH, "cells[2][1]").attribute);
        assertFalse(add(PATH, "cells[0]").added);
        assertEquals("[\"items\",\"cells\"]", fields().get(0).getAsJsonObject().getAsJsonArray("attributes").toString());
    }

    @Test
    public void aPathWithSpecialCharactersIsEscaped() throws Exception {
        assertEquals("^a\\.b\\(c\\)$", add("a.b(c)", "text").path);
    }

    @Test
    public void anUnknownAttributeGives400() throws Exception {
        try {
            add(PATH, "colour");
            fail();
        } catch (SessionIgnore.Invalid e) {
            assertEquals("attribute", e.field);
        }
        try {
            add("", "text");
            fail();
        } catch (SessionIgnore.Invalid e) {
            assertEquals("path", e.field);
        }
    }

    @Test
    public void onlyItemsAndCellsTakeAnIndex() throws Exception {
        for (String bad : new String[] {"text[0]", "enabled[x", "text]", "items[x]", "items[", "cells[1]x", "items[]"}) {
            try {
                add(PATH, bad);
                fail("400 expected for " + bad);
            } catch (SessionIgnore.Invalid e) {
                assertEquals("attribute", e.field);
            }
        }
    }

    @Test
    public void aPathWithALineBreakGives400() throws Exception {
        for (String bad : new String[] {"a\nb", "a\rb"}) {
            try {
                add(bad, "text");
                fail("400 expected");
            } catch (SessionIgnore.Invalid e) {
                assertEquals("path", e.field);
            }
        }
    }

    @Test
    public void aDamagedFileGivesAnIgnoreRefusal() throws Exception {
        Files.write(file, "{ not json".getBytes("UTF-8"));
        Files.setLastModifiedTime(file, FileTime.fromMillis(START - 10000));
        try {
            add(PATH, "text");
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("ignore: "));
        }
    }

    @Test
    public void aFileWithoutIgnoreGetsTheObject() throws Exception {
        for (String ignore : new String[] {null, "null"}) {
            JsonObject t = tree();
            t.remove("ignore");
            if (ignore != null) t.add("ignore", com.google.gson.JsonNull.INSTANCE);
            Json.writeAtomic(file, t);
            assertTrue(add(PATH, "text").added);
            JsonObject ig = tree().getAsJsonObject("ignore");
            assertEquals(0, ig.getAsJsonArray("paths").size());
            assertEquals(0, ig.getAsJsonArray("attributes").size());
            assertEquals(0, ig.getAsJsonArray("valuePatterns").size());
            assertEquals(1, ig.getAsJsonArray("fields").size());
        }
    }

    @Test
    public void refusedDuringARunAndARecording() throws Exception {
        Path r1 = folder.resolve("runs").resolve(R1);
        Closeable lock = SessionRuns.lock(r1, 0);
        try {
            refuses("ignore: a run of this session is in progress");
        } finally {
            lock.close();
        }
        Path record = Files.createDirectories(folder.resolve(RecordSession.FOLDER));
        lock = SessionRuns.lock(record, RecordSession.LOCK, 0);
        try {
            refuses(SessionWrite.recordingText("ignore"));
        } finally {
            lock.close();
        }
    }

    @Test
    public void refusedForANewerRun() throws Exception {
        run(R2, "a");
        refuses("ignore: a newer run of this scenario exists (" + R2 + ")");
    }

    @Test
    public void aScenarioChangedAfterTheRunIsAccepted() throws Exception {
        Files.setLastModifiedTime(file, FileTime.fromMillis(START + 5000));
        assertTrue(add(PATH, "text").added);
        assertEquals(1, fields().size());
    }

    @Test
    public void anApproveOfTheSameRunAfterAnIgnoreGives409() throws Exception {
        assertTrue(add(PATH, "text").added);
        try {
            SessionApprove.approve(session, "s1", R1, "a", null, undo, runs);
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("approve: the scenario changed after this run. Run the session again.", e.getMessage());
        }
    }

    @Test
    public void theUndoPutsTheBytesBack() throws Exception {
        byte[] before = Files.readAllBytes(file);
        add(PATH, "text");
        assertFalse(Arrays.equals(before, Files.readAllBytes(file)));
        SessionUndo.Info info = undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertNotNull(info);
        assertEquals("ignore", info.what);
        assertEquals("ignored text of #@SettingsDialog.modelField", info.text);
        undo.undo("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    private SessionData.RunStep step(String id) {
        return SessionData.runStep(session, R1, "a", id, "/x", runs);
    }

    @Test
    public void canIgnoreStaysTrueAfterTheOwnWriteAndAfterTheUndo() throws Exception {
        assertTrue(step("s001").canIgnore);
        assertTrue(add(PATH, "text").added);
        SessionData.RunStep after = step("s001");
        assertEquals("refused", after.approve.state);
        assertTrue(after.canIgnore);
        // A second click on another step of the same run.
        assertTrue(SessionIgnore.add(session, "s1", R1, "a", "[F]/#f.other", "enabled", undo, runs).added);
        undo.undo("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        SessionData.RunStep back = step("s002");
        assertEquals("refused", back.approve.state);
        assertTrue(back.canIgnore);
    }

    @Test
    public void canIgnoreIsFalseForAnOlderRunAndDuringARunOrARecording() throws Exception {
        Path r1 = folder.resolve("runs").resolve(R1);
        Closeable lock = SessionRuns.lock(r1, 0);
        try {
            assertFalse(step("s001").canIgnore);
        } finally {
            lock.close();
        }
        Path record = Files.createDirectories(folder.resolve(RecordSession.FOLDER));
        lock = SessionRuns.lock(record, RecordSession.LOCK, 0);
        try {
            assertFalse(step("s001").canIgnore);
        } finally {
            lock.close();
        }
        assertTrue(step("s001").canIgnore);
        run(R2, "a");
        assertFalse(step("s001").canIgnore);
    }

    @Test
    public void theUndoIgnoresAChangeOfTheGolden() throws Exception {
        byte[] before = Files.readAllBytes(file);
        add(PATH, "text");
        Files.write(smoker.core.io.ScenarioFiles.goldenPath(file), "{}".getBytes("UTF-8"));
        undo.undo("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertArrayEquals(before, Files.readAllBytes(file));
        assertEquals("{}", new String(Files.readAllBytes(smoker.core.io.ScenarioFiles.goldenPath(file)), StandardCharsets.UTF_8));
    }

    @Test
    public void aCheckProblemHasTheIgnorePrefix() throws Exception {
        JsonObject t = tree();
        t.addProperty("stepTimeoutMs", 0);
        Json.writeAtomic(file, t);
        Files.setLastModifiedTime(file, FileTime.fromMillis(START - 10000));
        try {
            add(PATH, "text");
            fail("400 expected");
        } catch (SessionScenarioEdit.Invalid e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("ignore: "));
            assertFalse(e.fields.isEmpty());
        }
    }

    @Test
    public void anUnknownRunGives404() throws Exception {
        try {
            SessionIgnore.add(session, "s1", "20240101-000009", "a", PATH, "text", undo, runs);
            fail("404 expected");
        } catch (SessionData.NotFound e) {
            assertEquals("no run 20240101-000009", e.getMessage());
        }
    }
}
