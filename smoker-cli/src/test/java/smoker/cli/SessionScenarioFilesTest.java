package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** F-38, R-92: delete, rename and duplicate a scenario, with the suite entry and one undo slot for each session. */
public class SessionScenarioFilesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private Path folder;
    private Path home;
    private SessionFile session;
    private SessionUndo undo;
    private UiRuns runs;

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        folder = root.resolve("s1");
        home = root.resolve("home");
        Files.createDirectories(folder.resolve("scenarios"));
        Files.createDirectories(folder.resolve("extra"));
        SessionFile.write(folder, "S1", null, 20, null);
        suite("\"./extra/c.json\",\"scenarios\"", "");
        undo = new SessionUndo(home);
        runs = new UiRuns(new SessionList(home), null, UiRunsTest.REFUSE, home);
        scenario(folder.resolve("scenarios/a.json"), "a");
        text(folder.resolve("scenarios/a.golden.json"), "golden a");
        text(folder.resolve("scenarios/a.lint.json"), "lint a");
        text(folder.resolve("scenarios/a.record.log"), "log a");
        scenario(folder.resolve("scenarios/b.json"), "B display");
        text(folder.resolve("scenarios/b.golden.json"), "golden b");
        scenario(folder.resolve("extra/c.json"), "c");
        text(folder.resolve("extra/c.golden.json"), "golden c");
    }

    @After
    public void noHook() {
        SessionScenarioFiles.changeHook = null;
    }

    private void suite(String entries, String extra) throws Exception {
        text(folder.resolve("suite.json"), "{\"app\":\"java -jar app.jar\",\"workDir\":\""
                + folder.toString().replace("\\", "\\\\") + "\"," + extra + "\"scenarios\":[" + entries + "]}");
        session = SessionFile.read(folder);
    }

    private static void text(Path f, String s) throws IOException {
        Files.write(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private static void scenario(Path f, String name) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("schemaVersion", 2);
        o.addProperty("name", name);
        JsonArray steps = new JsonArray();
        JsonObject st = new JsonObject();
        st.addProperty("id", "s001");
        st.addProperty("name", "click");
        JsonObject a = new JsonObject();
        a.addProperty("type", "CLICK");
        JsonObject l = new JsonObject();
        l.addProperty("name", "f.go");
        a.add("locator", l);
        st.add("action", a);
        steps.add(st);
        o.add("steps", steps);
        Json.write(f, o);
    }

    private Path f(String relative) {
        return folder.resolve(relative);
    }

    private String nameIn(String relative) throws IOException {
        return Json.parse(new String(Files.readAllBytes(f(relative)), StandardCharsets.UTF_8)).getAsJsonObject().get("name").getAsString();
    }

    private List<String> entries() throws IOException {
        List<String> out = new ArrayList<String>();
        JsonArray a = Json.parse(new String(Files.readAllBytes(f("suite.json")), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("scenarios");
        for (int i = 0; i < a.size(); i++) out.add(a.get(i).getAsString());
        return out;
    }

    /** The bytes of each file in the session folder, by relative path. */
    private Map<String, String> snapshot() throws IOException {
        Map<String, String> out = new TreeMap<String, String>();
        try (Stream<Path> all = Files.walk(folder)) {
            for (Object o : all.toArray()) {
                Path p = (Path) o;
                if (Files.isRegularFile(p)) {
                    out.put(folder.relativize(p).toString().replace('\\', '/'), new String(Files.readAllBytes(p), StandardCharsets.ISO_8859_1));
                }
            }
        }
        return out;
    }

    private SessionScenarioFiles.Result delete(String key) throws IOException {
        return SessionScenarioFiles.delete(session, "s1", key, undo, runs);
    }

    private SessionScenarioFiles.Result rename(String key, String name) throws IOException {
        return SessionScenarioFiles.rename(session, "s1", key, name, undo, runs);
    }

    private SessionScenarioFiles.Result duplicate(String key, String name) throws IOException {
        return SessionScenarioFiles.duplicate(session, "s1", key, name, undo, runs);
    }

    private String undoLast() throws IOException {
        return SessionScenarioFiles.undo(session, "s1", undo, runs);
    }

    @Test
    public void deleteRemovesAllFilesAndTheSuiteEntry() throws Exception {
        SessionScenarioFiles.Result r = delete("c");
        assertEquals("c", r.key);
        assertTrue(r.suiteChanged);
        assertEquals(Arrays.asList("c.json", "c.golden.json"), r.files);
        assertFalse(Files.exists(f("extra/c.json")));
        assertFalse(Files.exists(f("extra/c.golden.json")));
        assertEquals(Arrays.asList("scenarios"), entries());
        assertTrue(new String(Files.readAllBytes(f("suite.json")), StandardCharsets.UTF_8).contains("java -jar app.jar"));

        byte[] suite = Files.readAllBytes(f("suite.json"));
        r = delete("a");
        assertFalse(r.suiteChanged);
        for (String n : new String[] {"a.json", "a.golden.json", "a.lint.json", "a.record.log"}) {
            assertFalse(n, Files.exists(f("scenarios/" + n)));
        }
        assertArrayEquals(suite, Files.readAllBytes(f("suite.json")));
        assertTrue(Files.exists(f("scenarios/b.json")));
    }

    @Test
    public void renameMovesAllFilesAndSetsTheName() throws Exception {
        SessionScenarioFiles.Result r = rename("a", "n");
        assertEquals("n", r.key);
        assertFalse(r.suiteChanged);
        assertEquals(Arrays.asList("n.json", "n.golden.json", "n.lint.json", "n.record.log"), r.files);
        for (String ext : new String[] {".json", ".golden.json", ".lint.json", ".record.log"}) {
            assertFalse(ext, Files.exists(f("scenarios/a" + ext)));
            assertTrue(ext, Files.exists(f("scenarios/n" + ext)));
        }
        assertEquals("golden a", new String(Files.readAllBytes(f("scenarios/n.golden.json")), StandardCharsets.UTF_8));
        assertEquals("n", nameIn("scenarios/n.json"));

        byte[] b = Files.readAllBytes(f("scenarios/b.json"));
        rename("b", "m");
        assertEquals("B display", nameIn("scenarios/m.json"));
        assertArrayEquals(b, Files.readAllBytes(f("scenarios/m.json")));

        r = rename("c", "d");
        assertTrue(r.suiteChanged);
        assertEquals(Arrays.asList("./extra/d.json", "scenarios"), entries());
        assertTrue(Files.exists(f("extra/d.golden.json")));
    }

    @Test
    public void renameKeepsTheWrittenFormOfAFileEntry() throws Exception {
        suite("\"./scenarios/a.json\",\"extra/c.json\"", "");
        Files.delete(f("scenarios/b.json"));
        Files.delete(f("scenarios/b.golden.json"));
        rename("a", "b");
        assertEquals(Arrays.asList("./scenarios/b.json", "extra/c.json"), entries());
        rename("c", "e");
        assertEquals(Arrays.asList("./scenarios/b.json", "extra/e.json"), entries());
    }

    private void refusedForName(Map<String, String> before, String key, String name) throws Exception {
        try {
            rename(key, name);
            fail("409 expected for " + name);
        } catch (SessionWrite.Refused e) {
            assertEquals("name", e.field);
        }
        try {
            duplicate(key, name);
            fail("409 expected for " + name);
        } catch (SessionWrite.Refused e) {
            assertEquals("name", e.field);
        }
        assertEquals(before, snapshot());
    }

    @Test
    public void renameToACaseVariantIsRefused() throws Exception {
        Map<String, String> before = snapshot();
        refusedForName(before, "a", "A");
        refusedForName(before, "b", "A");
        text(f("scenarios/Q.golden.json"), "stray");
        before = snapshot();
        refusedForName(before, "a", "q");
        refusedForName(before, "a", "Q");
    }

    @Test
    public void renameToAnExistingKeyIsRefused() throws Exception {
        Map<String, String> before = snapshot();
        refusedForName(before, "a", "b");
        refusedForName(before, "a", "c");
        refusedForName(before, "c", "a");
        try {
            rename("a", "c");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("rename: the scenario c exists", e.getMessage());
        }
    }

    /** F-49: a scenario name that a run folder uses for its own files breaks each later run. */
    @Test
    public void aReservedNameGives400() throws Exception {
        Map<String, String> before = snapshot();
        for (String name : new String[] {"stop-request", "Cli-Alive", "agent-end-2"}) {
            try {
                rename("a", name);
                fail("400 expected for " + name);
            } catch (SessionIgnore.Invalid e) {
                assertEquals("name", e.field);
                assertEquals("rename: the name \"" + name + "\" is reserved: a run folder uses it", e.getMessage());
            }
            try {
                duplicate("a", name);
                fail("400 expected for " + name);
            } catch (SessionIgnore.Invalid e) {
                assertEquals("name", e.field);
            }
        }
        assertEquals(before, snapshot());
    }

    @Test
    public void aWrongNameGives400() throws Exception {
        Map<String, String> before = snapshot();
        for (String name : new String[] {"a b", "", "x/y", "../a", null}) {
            try {
                rename("a", name);
                fail("400 expected for " + name);
            } catch (SessionIgnore.Invalid e) {
                assertEquals("name", e.field);
                assertEquals("rename: the name \"" + name + "\" is not valid: use 1 to 64 letters, digits, - and _", e.getMessage());
            }
            try {
                duplicate("a", name);
                fail("400 expected for " + name);
            } catch (SessionIgnore.Invalid e) {
                assertEquals("name", e.field);
            }
        }
        assertEquals(before, snapshot());
    }

    /** F-61: the command line reads a name that starts with -- as an option, so a new name must not. */
    @Test
    public void aNameWithTwoLeadingDashesGives400() throws Exception {
        Map<String, String> before = snapshot();
        for (String area : new String[] {"rename", "duplicate"}) {
            try {
                if (area.equals("rename")) rename("a", "--x");
                else duplicate("a", "--x");
                fail("400 expected for " + area);
            } catch (SessionIgnore.Invalid e) {
                assertEquals("name", e.field);
                assertEquals(area + ": the name \"--x\" starts with --; the command line reads it as an option", e.getMessage());
            }
        }
        assertEquals(before, snapshot());
        assertEquals("a--x", rename("a", "a--x").key); // -- inside the name stays valid
        assertEquals("-y", rename("a--x", "-y").key); // one leading dash stays valid
    }

    /** F-61: an old file with a leading -- stays, and a rename gives it a valid name. */
    @Test
    public void anOldNameWithTwoLeadingDashesCanBeRenamed() throws Exception {
        Path old = folder.resolve("scenarios").resolve("--x.json");
        Files.copy(folder.resolve("scenarios").resolve("a.json"), old);
        assertEquals("x2", rename("--x", "x2").key);
        assertFalse(Files.exists(old));
    }

    @Test
    public void duplicateCopiesTheGoldenAndAddsTheEntryAfterTheSource() throws Exception {
        SessionScenarioFiles.Result r = duplicate("c", "c2");
        assertEquals("c2", r.key);
        assertTrue(r.suiteChanged);
        assertEquals(Arrays.asList("c2.json", "c2.golden.json"), r.files);
        assertEquals(Arrays.asList("./extra/c.json", "./extra/c2.json", "scenarios"), entries());
        assertArrayEquals(Files.readAllBytes(f("extra/c.golden.json")), Files.readAllBytes(f("extra/c2.golden.json")));
        assertEquals("c2", nameIn("extra/c2.json"));
        assertEquals("c", nameIn("extra/c.json"));

        byte[] suite = Files.readAllBytes(f("suite.json"));
        r = duplicate("b", "b2");
        assertFalse(r.suiteChanged);
        assertArrayEquals(suite, Files.readAllBytes(f("suite.json")));
        assertEquals("b2", nameIn("scenarios/b2.json"));
        assertEquals("golden b", new String(Files.readAllBytes(f("scenarios/b2.golden.json")), StandardCharsets.UTF_8));
        assertTrue(ScenarioViews.keyedFiles(SessionFile.read(folder)).containsKey("b2"));
    }

    @Test
    public void theResetScenarioCannotBeDeletedOrRenamed() throws Exception {
        suite("\"./extra/c.json\",\"scenarios\"", "\"resetScenario\":\"scenarios/b.json\",");
        Map<String, String> before = snapshot();
        try {
            delete("b");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("delete: the reset scenario cannot be deleted or renamed", e.getMessage());
        }
        try {
            rename("b", "x");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("rename: the reset scenario cannot be deleted or renamed", e.getMessage());
        }
        assertEquals(before, snapshot());
    }

    @Test
    public void duplicateOfTheResetScenarioIsAllowed() throws Exception {
        suite("\"./extra/c.json\",\"scenarios\"", "\"resetScenario\":\"scenarios/b.json\",");
        assertEquals("b2", duplicate("b", "b2").key);
        assertTrue(Files.exists(f("scenarios/b2.json")));
    }

    @Test
    public void theLastEntryCannotBeDeleted() throws Exception {
        suite("\"./extra/c.json\"", "");
        Map<String, String> before = snapshot();
        try {
            delete("c");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("delete: the suite needs one scenario", e.getMessage());
        }
        assertEquals(before, snapshot());
    }

    @Test
    public void refusedDuringARunAndDuringARecording() throws Exception {
        Map<String, String> before = snapshot();
        Path run = Files.createDirectories(folder.resolve("runs").resolve("20240101-000000"));
        Closeable lock = SessionRuns.lock(run, 0);
        try {
            refusedAll("a run of this session is in progress");
        } finally {
            lock.close();
        }
        Path record = Files.createDirectories(folder.resolve(RecordSession.FOLDER));
        lock = SessionRuns.lock(record, RecordSession.LOCK, 0);
        try {
            refusedAll("a recording of this session is in progress");
        } finally {
            lock.close();
        }
        Map<String, String> after = snapshot();
        after.keySet().removeIf(k -> k.startsWith("runs/") || k.startsWith(RecordSession.FOLDER + "/"));
        assertEquals(before, after);
    }

    private void refusedAll(String text) throws Exception {
        try {
            delete("a");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("delete: " + text, e.getMessage());
        }
        try {
            rename("a", "n");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("rename: " + text, e.getMessage());
        }
        try {
            duplicate("a", "n");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("duplicate: " + text, e.getMessage());
        }
        try {
            undoLast();
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("undo: " + text, e.getMessage());
        }
    }

    @Test
    public void undoOfEachOperationPutsBackTheBytes() throws Exception {
        Map<String, String> before = snapshot();
        delete("c");
        assertEquals("c", undoLast());
        assertEquals(before, snapshot());

        delete("a");
        assertEquals("a", undoLast());
        assertEquals(before, snapshot());

        rename("c", "d");
        assertEquals("c", undoLast());
        assertEquals(before, snapshot());

        rename("a", "n");
        assertEquals("a", undoLast());
        assertEquals(before, snapshot());

        duplicate("c", "c2");
        assertNull(undoLast());
        assertEquals(before, snapshot());

        try {
            undoLast();
            fail("404 expected");
        } catch (SessionData.NotFound expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void theUndoStateNamesTheOperationAndTheKey() throws Exception {
        assertNull(SessionScenarioFiles.undoState(session, "s1", undo));
        delete("a");
        ApiReplies.FilesUndo u = SessionScenarioFiles.undoState(session, "s1", undo);
        assertEquals("delete", u.what);
        assertEquals("a", u.key);
        assertTrue(u.at > 0);
        rename("b", "n");
        u = SessionScenarioFiles.undoState(SessionFile.read(folder), "s1", undo);
        assertEquals("rename", u.what);
        assertEquals("n", u.key);
        duplicate("n", "n2");
        u = SessionScenarioFiles.undoState(SessionFile.read(folder), "s1", undo);
        assertEquals("duplicate", u.what);
        assertEquals("n2", u.key);
    }

    @Test
    public void undoAfterAnEditIsRefused() throws Exception {
        duplicate("a", "a2");
        text(f("scenarios/a2.json"), "{\"edited\":true}");
        Map<String, String> edited = snapshot();
        try {
            undoLast();
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("undo: a2.json changed after this change", e.getMessage());
        }
        assertEquals(edited, snapshot());

        delete("b");
        scenario(f("scenarios/b.json"), "new b");
        edited = snapshot();
        try {
            undoLast();
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("undo: b.json changed after this change", e.getMessage());
        }
        assertEquals(edited, snapshot());
    }

    @Test
    public void deleteAndRenameDropTheUndoSlotOfTheOldKey() throws Exception {
        SessionScenarioSkip.set(session, "s1", "a", true, null, undo, runs);
        SessionScenarioSkip.set(session, "s1", "b", true, null, undo, runs);
        Path slots = home.resolve("undo").resolve("s1");
        assertTrue(Files.isDirectory(slots.resolve(SessionUndo.scenarioSlot("a"))));
        assertTrue(Files.isDirectory(slots.resolve(SessionUndo.scenarioSlot("b"))));
        rename("a", "n");
        assertFalse(Files.exists(slots.resolve(SessionUndo.scenarioSlot("a"))));
        delete("b");
        assertFalse(Files.exists(slots.resolve(SessionUndo.scenarioSlot("b"))));
        assertTrue(Files.isDirectory(slots.resolve(SessionUndo.FILES_SLOT)));
        undoLast();
        assertFalse(Files.exists(slots.resolve(SessionUndo.scenarioSlot("b"))));
    }

    @Test
    public void aScenarioOutsideTheSessionFolderCannotBeDeletedOrRenamed() throws Exception {
        Path outside = Files.createDirectories(root.resolve("outside"));
        scenario(outside.resolve("o.json"), "o");
        text(outside.resolve("o.golden.json"), "golden o");
        suite("\"../outside/o.json\",\"scenarios\"", "");
        Map<String, String> before = snapshot();
        byte[] o = Files.readAllBytes(outside.resolve("o.json"));
        try {
            delete("o");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("delete: the scenario is outside the session folder and cannot be taken back", e.getMessage());
            assertNull(e.field);
        }
        try {
            rename("o", "p");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("rename: the scenario is outside the session folder and cannot be taken back", e.getMessage());
        }
        assertEquals(before, snapshot());
        assertArrayEquals(o, Files.readAllBytes(outside.resolve("o.json")));
        assertTrue(Files.exists(outside.resolve("o.golden.json")));
        assertFalse(Files.exists(outside.resolve("p.json")));

        duplicate("o", "o2");
        assertTrue(Files.exists(outside.resolve("o2.json")));
        assertNull(undoLast());
        assertFalse(Files.exists(outside.resolve("o2.json")));
        assertFalse(Files.exists(outside.resolve("o2.golden.json")));
        assertEquals(before, snapshot());
    }

    private void undoRefused(String file) throws Exception {
        Map<String, String> before = snapshot();
        try {
            undoLast();
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("undo: " + file + " changed after this change", e.getMessage());
        }
        assertEquals(before, snapshot());
    }

    @Test
    public void aFileOfTheNewKeyMadeAfterTheOperationRefusesTheUndo() throws Exception {
        Files.delete(f("scenarios/a.golden.json"));
        rename("a", "n");
        text(f("scenarios/n.golden.json"), "approved after the rename");
        undoRefused("n.golden.json");

        duplicate("b", "b2");
        text(f("scenarios/b2.lint.json"), "lint after the duplicate");
        undoRefused("b2.lint.json");

        delete("c");
        text(f("extra/c.golden.json"), "a new golden of the old name");
        undoRefused("c.golden.json");
    }

    @Test
    public void undoOfARenameOrADuplicateDropsTheSlotOfTheNewKey() throws Exception {
        Path slots = home.resolve("undo").resolve("s1");
        rename("a", "n");
        Files.createDirectories(slots.resolve(SessionUndo.scenarioSlot("n")));
        text(slots.resolve(SessionUndo.scenarioSlot("n")).resolve("change.json"), "{}");
        assertEquals("a", undoLast());
        assertFalse(Files.exists(slots.resolve(SessionUndo.scenarioSlot("n"))));

        duplicate("b", "b2");
        Files.createDirectories(slots.resolve(SessionUndo.scenarioSlot("b2")));
        assertNull(undoLast());
        assertFalse(Files.exists(slots.resolve(SessionUndo.scenarioSlot("b2"))));
        assertTrue(Files.exists(f("scenarios/b.json")));
    }

    @Test
    public void aFailedPutBackKeepsTheOldBytesAndSaysWhere() throws Exception {
        byte[] a = Files.readAllBytes(f("scenarios/a.json"));
        undo = new SessionUndo(home) {
            @Override
            void write(Path file, byte[] bytes) throws IOException {
                throw new IOException("locked");
            }
        };
        failSecond();
        try {
            delete("a");
            fail("an error expected");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("delete: java.io.IOException: disk full. These files were not put back: "));
            assertTrue(e.getMessage(), e.getMessage().contains(f("scenarios/a.json").toString()));
            assertTrue(e.getMessage(), e.getMessage().contains(". Their old bytes are in "));
        }
        Path kept = null;
        try (Stream<Path> all = Files.list(home.resolve("undo").resolve("s1"))) {
            for (Object o : all.toArray()) {
                if (((Path) o).getFileName().toString().startsWith(SessionUndo.FILES_SLOT + ".kept-")) kept = (Path) o;
            }
        }
        assertNotNull(kept);
        assertArrayEquals(a, Files.readAllBytes(kept.resolve("0")));
        assertTrue(new String(Files.readAllBytes(kept.resolve("kept.json")), StandardCharsets.UTF_8).contains("a.json"));
        assertFalse(Files.exists(home.resolve("undo").resolve("s1").resolve(SessionUndo.FILES_SLOT + ".new")));
    }

    @Test
    public void theFilesSlotCannotClashWithAScenarioSlot() {
        for (String key : new String[] {"scenarios", "s", "", "-", "scenarios.new"}) {
            assertFalse(key, SessionUndo.scenarioSlot(key).equals(SessionUndo.FILES_SLOT));
            assertFalse(key, SessionUndo.scenarioSlot(key).startsWith(SessionUndo.FILES_SLOT + "."));
        }
    }

    /** The hook fails at its second call: a file of the operation is changed before. */
    private void failSecond() {
        final AtomicInteger n = new AtomicInteger();
        SessionScenarioFiles.changeHook = p -> {
            if (n.incrementAndGet() == 2) throw new UncheckedIOException(new IOException("disk full"));
        };
    }

    @Test
    public void aFailureInTheMiddlePutsTheFilesBack() throws Exception {
        delete("b");
        ApiReplies.FilesUndo slot = SessionScenarioFiles.undoState(SessionFile.read(folder), "s1", undo);
        session = SessionFile.read(folder);
        Map<String, String> before = snapshot();
        String[][] ops = {{"rename", "a", "n"}, {"duplicate", "a", "n"}, {"delete", "a", null}, {"delete", "c", null},
                {"rename", "c", "d"}, {"duplicate", "c", "d"}};
        for (String[] op : ops) {
            failSecond();
            try {
                if (op[0].equals("rename")) rename(op[1], op[2]);
                else if (op[0].equals("duplicate")) duplicate(op[1], op[2]);
                else delete(op[1]);
                fail("an error expected for " + Arrays.toString(op));
            } catch (UncheckedIOException e) {
                assertEquals("disk full", e.getCause().getMessage());
            }
            assertEquals(Arrays.toString(op), before, snapshot());
            ApiReplies.FilesUndo now = SessionScenarioFiles.undoState(session, "s1", undo);
            assertEquals(Arrays.toString(op), slot.what, now.what);
            assertEquals(Arrays.toString(op), slot.at, now.at);
        }
        SessionScenarioFiles.changeHook = null;
        assertEquals("b", undoLast());
    }
}
