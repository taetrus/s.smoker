package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;

import java.io.Closeable;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** F-38, R-88: the request that sets or takes away the root skip of a scenario. */
public class SessionScenarioSkipTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private Path folder;
    private SessionFile session;
    private SessionUndo undo;
    private UiRuns runs;

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        folder = root.resolve("s1");
        Files.createDirectories(folder.resolve("scenarios"));
        SessionFile.write(folder, "S1", null, 20, null);
        suite("");
        undo = new SessionUndo(root.resolve("home"));
        runs = new UiRuns(new SessionList(root.resolve("home")), null, UiRunsTest.REFUSE, root.resolve("home"));
        write("a", false);
        write("b", false);
    }

    private void suite(String extra) throws Exception {
        Files.write(folder.resolve("suite.json"), ("{\"app\":\"java -jar app.jar\",\"workDir\":\""
                + folder.toString().replace("\\", "\\\\") + "\"," + extra + "\"scenarios\":[\"scenarios\"]}").getBytes("UTF-8"));
        session = SessionFile.read(folder);
    }

    private Path file(String key) {
        return folder.resolve("scenarios").resolve(key + ".json");
    }

    private void write(String key, boolean skipped) throws Exception {
        JsonObject o = new JsonObject();
        o.addProperty("schemaVersion", 2);
        o.addProperty("name", key);
        o.addProperty("futureField", "keep me");
        if (skipped) {
            o.addProperty("skip", true);
            o.addProperty("skipReason", "old");
        }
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
        Json.write(file(key), o);
    }

    private JsonObject tree(String key) throws Exception {
        return Json.parse(new String(Files.readAllBytes(file(key)), "UTF-8")).getAsJsonObject();
    }

    private void set(String key, boolean skip, String reason) throws Exception {
        SessionScenarioSkip.set(session, "s1", key, skip, reason, undo, runs);
    }

    @Test
    public void skipSetsTheFieldsAndKeepsTheRest() throws Exception {
        JsonObject before = tree("a");
        set("a", true, "known failure");
        JsonObject after = tree("a");
        assertTrue(after.get("skip").getAsBoolean());
        assertEquals("known failure", after.get("skipReason").getAsString());
        after.remove("skip");
        after.remove("skipReason");
        assertEquals(before, after);
        assertEquals(before.keySet().toString(), after.keySet().toString());
    }

    @Test
    public void doNotSkipRemovesSkipAndKeepsTheReason() throws Exception {
        write("a", true);
        set("a", false, null);
        JsonObject after = tree("a");
        assertFalse(after.has("skip"));
        assertEquals("old", after.get("skipReason").getAsString());
        set("a", true, null);
        assertEquals("old", tree("a").get("skipReason").getAsString());
    }

    @Test
    public void theResetScenarioIsRefused() throws Exception {
        suite("\"resetScenario\":\"scenarios/b.json\",");
        byte[] before = Files.readAllBytes(file("b"));
        try {
            set("b", true, null);
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertTrue(e.getMessage(), e.getMessage().contains("the reset scenario cannot be skipped"));
        }
        assertArrayEquals(before, Files.readAllBytes(file("b")));
        set("a", true, null);
    }

    @Test
    public void refusedDuringARun() throws Exception {
        byte[] before = Files.readAllBytes(file("a"));
        Path run = Files.createDirectories(folder.resolve("runs").resolve("20240101-000000"));
        Closeable lock = SessionRuns.lock(run, 0);
        try {
            set("a", true, null);
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("skip: a run of this session is in progress", e.getMessage());
        } finally {
            lock.close();
        }
        assertArrayEquals(before, Files.readAllBytes(file("a")));
    }

    @Test
    public void undoPutsTheOldBytesBack() throws Exception {
        byte[] before = Files.readAllBytes(file("a"));
        set("a", true, "why");
        assertFalse(java.util.Arrays.equals(before, Files.readAllBytes(file("a"))));
        undo.undo("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertArrayEquals(before, Files.readAllBytes(file("a")));
    }

    @Test
    public void anUnknownKeyIsNotFoundAndWritesNoUndo() throws Exception {
        try {
            set("zz", true, null);
            fail("404 expected");
        } catch (SessionData.NotFound expected) {
            assertNull(undo.info("s1", SessionUndo.scenarioSlot("zz"), SessionUndo.scenarioFiles(session, "a")));
        }
    }
}
