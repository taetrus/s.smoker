package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.JobResult;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.Snapshot;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** WP-12, R-60: the editor requests of the server, the golden rule (spec 7.4) and the step ids (spec 7.5). */
public class SessionScenarioEditTest {

    private static final String S1 = "s1";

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
        Files.write(folder.resolve("suite.json"), ("{\"app\":\"java -jar app.jar\",\"workDir\":\""
                + folder.toString().replace("\\", "\\\\") + "\",\"scenarios\":[\"scenarios\"]}").getBytes("UTF-8"));
        session = SessionFile.read(folder);
        undo = new SessionUndo(root.resolve("home"));
        runs = new UiRuns(new SessionList(root.resolve("home")), null, UiRunsTest.REFUSE, root.resolve("home"));
    }

    // ---- fixtures ----

    private static JsonObject step(String id, String type) {
        JsonObject s = new JsonObject();
        if (id != null) s.addProperty("id", id);
        s.addProperty("name", id == null ? "new" : "step " + id);
        JsonObject a = new JsonObject();
        a.addProperty("type", type);
        JsonObject l = new JsonObject();
        l.addProperty("name", "f.go");
        a.add("locator", l);
        if (type.equals("WAIT_FOR")) {
            a.addProperty("attribute", "text");
            a.addProperty("matches", "ok");
        }
        s.add("action", a);
        return s;
    }

    private static JsonObject click(String id) {
        return step(id, "CLICK");
    }

    private static JsonArray steps(JsonObject... s) {
        JsonArray a = new JsonArray();
        for (JsonObject x : s) a.add(x.deepCopy());
        return a;
    }

    private static JsonArray clicks(String... ids) {
        JsonArray a = new JsonArray();
        for (String id : ids) a.add(click(id));
        return a;
    }

    private static Set<String> set(String... ids) {
        return new HashSet<String>(Arrays.asList(ids));
    }

    private static Set<String> all(JsonArray steps) {
        Set<String> out = new HashSet<String>();
        for (JsonElement e : steps) {
            JsonElement id = e.getAsJsonObject().get("id");
            if (id != null) out.add(id.getAsString());
        }
        return out;
    }

    private static JsonObject tree(JsonArray steps) {
        JsonObject o = new JsonObject();
        o.addProperty("schemaVersion", 2);
        o.addProperty("name", "a");
        o.add("steps", steps);
        return o;
    }

    private Path file(String key) {
        return folder.resolve("scenarios").resolve(key + ".json");
    }

    private Path goldenOf(String key) {
        return ScenarioFiles.goldenPath(file(key));
    }

    private Path write(String key, JsonObject tree) throws Exception {
        Json.write(file(key), tree);
        return file(key);
    }

    private static Snapshot snap(String text) {
        Snapshot s = new Snapshot();
        s.nodes.add(node("[#f]", "JFrame", "f", null));
        s.nodes.get(0).title = "Main";
        s.nodes.add(node("[#f]/#f.a", "JLabel", "f.a", text));
        return s;
    }

    private static NodeSnapshot node(String path, String type, String name, String text) {
        NodeSnapshot n = new NodeSnapshot();
        n.path = path;
        n.type = type;
        n.name = name;
        n.text = text;
        return n;
    }

    private void golden(String key, Object... idAndSnapshot) throws Exception {
        LinkedHashMap<String, Snapshot> g = new LinkedHashMap<String, Snapshot>();
        for (int i = 0; i < idAndSnapshot.length; i += 2) {
            Object v = idAndSnapshot[i + 1];
            g.put((String) idAndSnapshot[i], v instanceof Snapshot ? (Snapshot) v : snap((String) v));
        }
        ScenarioFiles.writeGolden(file(key), key, g);
    }

    private static byte[] read(Path f) throws IOException {
        return Files.readAllBytes(f);
    }

    private static String sha(byte[] b) throws Exception {
        StringBuilder s = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format(Locale.ROOT, "%02x", x & 0xff));
        return s.toString();
    }

    private static JsonObject body(SessionScenarioEdit.EditData e, boolean dryRun) {
        JsonObject sc = new JsonObject();
        for (String k : new String[] {"description", "startupTimeoutMs", "quietMs", "stepTimeoutMs", "ignore", "steps"}) {
            if (e.scenario.has(k)) sc.add(k, e.scenario.get(k).deepCopy());
        }
        JsonObject b = new JsonObject();
        b.addProperty("version", e.version);
        b.addProperty("dryRun", dryRun);
        b.add("scenario", sc);
        return b;
    }

    private static JsonArray stepsOf(JsonObject body) {
        return body.getAsJsonObject("scenario").getAsJsonArray("steps");
    }

    private SessionScenarioEdit.EditData load(String key) throws IOException {
        return SessionScenarioEdit.load(session, key, runs);
    }

    private SessionScenarioEdit.Saved save(String key, JsonObject body) throws IOException {
        return SessionScenarioEdit.save(session, S1, key, body, undo, runs);
    }

    private static void changeAction(JsonArray steps, int index, String locatorName) {
        steps.get(index).getAsJsonObject().getAsJsonObject("action").getAsJsonObject("locator").addProperty("name", locatorName);
    }

    // ---- keeps: one test for each row of the table in spec section 7.4 ----

    @Test
    public void aChangedNameKeepsEachGolden() {
        JsonArray old = clicks("s001", "s002", "s003");
        JsonArray next = clicks("s001", "s002", "s003");
        next.get(1).getAsJsonObject().addProperty("name", "other");
        next.get(2).getAsJsonObject().addProperty("group", "G");
        assertEquals(set("s001", "s002", "s003"), SessionScenarioEdit.keeps(old, next, all(old)));
    }

    @Test
    public void aChangedActionLosesItsGolden() {
        JsonArray old = clicks("s001", "s002", "s003");
        JsonArray next = clicks("s001", "s002", "s003");
        changeAction(next, 1, "f.other");
        assertEquals(set("s001", "s003"), SessionScenarioEdit.keeps(old, next, all(old)));
    }

    @Test
    public void aNewStepKeepsTheOthers() {
        JsonArray old = clicks("s001", "s002", "s003");
        JsonArray next = steps(click("s001"), click(null), click("s002"), click("s003"));
        assertEquals(set("s001", "s002", "s003"), SessionScenarioEdit.keeps(old, next, all(old)));
    }

    @Test
    public void aRemovalKeepsTheLaterGoldens() {
        JsonArray old = clicks("s001", "s002", "s003", "s004");
        JsonArray next = clicks("s001", "s003", "s004");
        assertEquals(set("s001", "s003", "s004"), SessionScenarioEdit.keeps(old, next, all(old)));
    }

    @Test
    public void twoStepsThatChangePlacesLoseTheirGoldens() {
        JsonArray old = clicks("s001", "s002", "s003", "s004");
        JsonArray next = clicks("s001", "s003", "s002", "s004");
        assertEquals(set("s001", "s004"), SessionScenarioEdit.keeps(old, next, all(old)));
    }

    @Test
    public void aMoveOver3StepsLoses4Goldens() {
        JsonArray old = clicks("s001", "s002", "s003", "s004", "s005", "s006");
        JsonArray next = clicks("s001", "s003", "s004", "s005", "s002", "s006");
        assertEquals(set("s001", "s006"), SessionScenarioEdit.keeps(old, next, all(old)));
    }

    @Test
    public void aNewWaitForRemovesTheGoldenOfTheStepBeforeIt() {
        JsonArray old = clicks("s001", "s002", "s003");
        JsonArray next = steps(click("s001"), click("s002"), step(null, "WAIT_FOR"), click("s003"));
        assertEquals(set("s001", "s003"), SessionScenarioEdit.keeps(old, next, all(old)));
    }

    @Test
    public void aRemovalThatPutsAStepBeforeAWaitForRemovesItsGolden() {
        JsonArray old = steps(click("s001"), click("s002"), step("s003", "WAIT_FOR"), click("s004"));
        JsonArray next = steps(click("s001"), step("s003", "WAIT_FOR"), click("s004"));
        assertEquals(set("s003", "s004"), SessionScenarioEdit.keeps(old, next, set("s001", "s003", "s004")));
    }

    @Test
    public void aChangeOfTheIgnoreRulesKeepsEachGolden() throws Exception {
        write("a", tree(clicks("s001", "s002")));
        golden("a", "s001", "one", "s002", "two");
        JsonObject b = body(load("a"), true);
        JsonObject ignore = new JsonObject();
        JsonArray paths = new JsonArray();
        paths.add(".*clock.*");
        ignore.add("paths", paths);
        ignore.add("attributes", new JsonArray());
        ignore.add("valuePatterns", new JsonArray());
        b.getAsJsonObject("scenario").add("ignore", ignore);
        b.getAsJsonObject("scenario").addProperty("quietMs", 900);
        b.getAsJsonObject("scenario").addProperty("description", "new text");
        assertEquals(set("s001", "s002"), SessionScenarioEdit.keeps(clicks("s001", "s002"), clicks("s001", "s002"), set("s001", "s002")));
        SessionScenarioEdit.Saved r = save("a", b);
        assertFalse(r.saved);
        assertEquals(Collections.<String>emptyList(), r.goldenRemoved);
        b.addProperty("dryRun", false);
        r = save("a", b);
        assertTrue(r.saved);
        assertEquals(Collections.<String>emptyList(), r.goldenRemoved);
        assertEquals(Arrays.asList("s001", "s002"), new ArrayList<String>(ScenarioFiles.readGolden(file("a")).keySet()));
        assertEquals(900, ScenarioFiles.readScenario(file("a")).quietMs);
    }

    // ---- giveIds ----

    @Test
    public void aNewStepGetsOneMoreThanTheHighestNumber() {
        JsonArray old = clicks("s001", "s002", "s003", "s004", "s005", "s006", "s007", "s008", "s009");
        JsonArray next = clicks("s001", "s002", "s003", "s004", "s005", "s006", "s007", "s008");
        next.add(click(null));
        List<SessionScenarioEdit.NewId> ids = SessionScenarioEdit.giveIds(old, next);
        assertEquals(1, ids.size());
        assertEquals(8, ids.get(0).index);
        assertEquals("s010", ids.get(0).id);
        assertFalse(next.get(8).getAsJsonObject().has("id"));
    }

    @Test
    public void idsOfAnotherFormDoNotCount() {
        JsonArray old = clicks("s001", "s12", "x900", "step99", "s0042a");
        JsonArray next = clicks("s001", "s12", "x900", "step99", "s0042a");
        next.add(click(null));
        List<SessionScenarioEdit.NewId> ids = SessionScenarioEdit.giveIds(old, next);
        assertEquals(1, ids.size());
        assertEquals("s002", ids.get(0).id);
        assertEquals(5, ids.get(0).index);
    }

    @Test
    public void twoNewStepsGetTwoIds() {
        JsonArray old = clicks("s001", "s002");
        JsonArray next = steps(click(null), click("s001"), click(null), click("s002"));
        List<SessionScenarioEdit.NewId> ids = SessionScenarioEdit.giveIds(old, next);
        assertEquals(2, ids.size());
        assertEquals(0, ids.get(0).index);
        assertEquals("s003", ids.get(0).id);
        assertEquals(2, ids.get(1).index);
        assertEquals("s004", ids.get(1).id);
    }

    // ---- load and save ----

    @Test
    public void loadGivesTheTreeTheVersionAndTheGolden() throws Exception {
        write("a", tree(clicks("s001", "s002")));
        golden("a", "s002", "two");
        SessionScenarioEdit.EditData e = load("a");
        assertEquals(sha(read(file("a"))), e.version);
        assertEquals(64, e.version.length());
        assertEquals(tree(clicks("s001", "s002")), e.scenario);
        assertEquals(Arrays.asList("s002"), e.golden);
        assertTrue(e.canSave);
        assertNull(e.reason);
    }

    @Test
    public void anOldVersionGives409AndWritesNothing() throws Exception {
        write("a", tree(clicks("s001", "s002")));
        byte[] before = read(file("a"));
        JsonObject b = body(load("a"), false);
        stepsOf(b).get(0).getAsJsonObject().addProperty("name", "x");
        b.addProperty("version", sha("other".getBytes(StandardCharsets.UTF_8)));
        try {
            save("a", b);
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("scenario: the file changed on the disk. Load the page again.", e.getMessage());
        }
        assertArrayEquals(before, read(file("a")));
        assertNull(undo.info(S1, SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")));
    }

    @Test
    public void aRunInProgressGives409() throws Exception {
        write("a", tree(clicks("s001")));
        byte[] before = read(file("a"));
        JsonObject b = body(load("a"), false);
        stepsOf(b).get(0).getAsJsonObject().addProperty("name", "x");
        Path run = Files.createDirectories(folder.resolve("runs").resolve("20240101-000000"));
        Closeable lock = SessionRuns.lock(run, 0);
        try {
            SessionScenarioEdit.EditData e = load("a");
            assertFalse(e.canSave);
            assertEquals("scenario: a run of this session is in progress", e.reason);
            save("a", b);
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("scenario: a run of this session is in progress", e.getMessage());
        } finally {
            lock.close();
        }
        assertArrayEquals(before, read(file("a")));
    }

    @Test
    public void anUnknownFieldStays() throws Exception {
        JsonObject t = tree(clicks("s001", "s002"));
        JsonObject future = new JsonObject();
        future.addProperty("a", 1);
        t.add("future", future);
        JsonObject s1 = t.getAsJsonArray("steps").get(0).getAsJsonObject();
        s1.addProperty("extra", "e");
        s1.getAsJsonObject("action").addProperty("newField", 7);
        s1.getAsJsonObject("action").getAsJsonObject("locator").addProperty("x", 5);
        s1.getAsJsonObject("action").getAsJsonObject("locator").addProperty("y", 6);
        write("a", t);
        JsonObject b = body(load("a"), false);
        stepsOf(b).get(1).getAsJsonObject().addProperty("name", "renamed");
        assertTrue(save("a", b).saved);
        JsonObject now = Json.readTree(file("a")).getAsJsonObject();
        assertEquals(future, now.get("future"));
        assertEquals(s1, now.getAsJsonArray("steps").get(0));
        assertEquals("renamed", now.getAsJsonArray("steps").get(1).getAsJsonObject().get("name").getAsString());
    }

    @Test
    public void aStepWithAnUnknownActionTypeThatDidNotChangeCanMove() throws Exception {
        JsonObject hover = step("s002", "HOVER");
        hover.getAsJsonObject("action").addProperty("speed", 3);
        write("a", tree(steps(click("s001"), hover, click("s003"))));
        JsonObject b = body(load("a"), false);
        JsonArray st = stepsOf(b);
        JsonElement moved = st.remove(1);
        st.add(moved);
        assertTrue(save("a", b).saved);
        JsonArray now = Json.readTree(file("a")).getAsJsonObject().getAsJsonArray("steps");
        assertEquals("s003", now.get(1).getAsJsonObject().get("id").getAsString());
        assertEquals(hover, now.get(2));
    }

    @Test
    public void aFieldThatCannotChangeGives400() throws Exception {
        write("a", tree(clicks("s001")));
        byte[] before = read(file("a"));
        JsonObject b = body(load("a"), false);
        b.getAsJsonObject("scenario").addProperty("compare", "named");
        try {
            save("a", b);
            fail("400 expected");
        } catch (SessionScenarioEdit.Invalid e) {
            fail("no field problem expected");
        } catch (IllegalArgumentException e) {
            assertEquals("scenario: the field compare cannot change here", e.getMessage());
        }
        assertArrayEquals(before, read(file("a")));
    }

    @Test
    public void aCheckProblemGives400WithTheField() throws Exception {
        write("a", tree(clicks("s001", "s002", "s003")));
        byte[] before = read(file("a"));
        JsonObject b = body(load("a"), false);
        JsonObject bad = step(null, "SET_TEXT");
        stepsOf(b).add(bad);
        try {
            save("a", b);
            fail("400 expected");
        } catch (SessionScenarioEdit.Invalid e) {
            assertEquals(1, e.fields.size());
            assertEquals("value", e.fields.get(0).field);
            // The page sent the step without an id, so the problem names its place, not the id that the save gave it.
            assertNull(e.fields.get(0).step);
            assertEquals(Integer.valueOf(3), e.fields.get(0).index);
            assertTrue(e.getMessage(), e.getMessage().startsWith("scenario: "));
            assertTrue(e.getMessage(), e.getMessage().contains(e.fields.get(0).message));
        }
        assertArrayEquals(before, read(file("a")));
    }

    @Test
    public void anIndexThatIsNotAWholeNumberGives400AndWritesNothing() throws Exception {
        write("a", tree(clicks("s001")));
        byte[] before = read(file("a"));
        JsonObject b = body(load("a"), false);
        JsonObject bare = step(null, "CLICK");
        JsonObject l = new JsonObject();
        l.addProperty("className", "JButton");
        l.addProperty("index", "1a");
        bare.getAsJsonObject("action").add("locator", l);
        stepsOf(b).add(bare);
        try {
            save("a", b);
            fail("400 expected");
        } catch (SessionScenarioEdit.Invalid e) {
            assertEquals("locator.index", e.fields.get(0).field);
            assertEquals(Integer.valueOf(1), e.fields.get(0).index);
        }
        assertArrayEquals(before, read(file("a")));
        assertNull(undo.info(S1, SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")));
    }

    @Test
    public void aChangedIgnoreKeepsAnUnknownFieldOfIgnore() throws Exception {
        JsonObject t = tree(clicks("s001"));
        JsonObject ig = new JsonObject();
        JsonArray paths = new JsonArray();
        paths.add("x");
        ig.add("paths", paths);
        ig.addProperty("future", "k");
        t.add("ignore", ig);
        write("a", t);
        JsonObject b = body(load("a"), false);
        JsonObject sent = new JsonObject();
        JsonArray p2 = new JsonArray();
        p2.add("y");
        sent.add("paths", p2);
        sent.add("attributes", new JsonArray());
        sent.add("valuePatterns", new JsonArray());
        b.getAsJsonObject("scenario").add("ignore", sent);
        assertTrue(save("a", b).saved);
        JsonObject now = Json.parse(new String(read(file("a")), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("ignore");
        assertEquals("k", now.get("future").getAsString());
        assertEquals("y", now.getAsJsonArray("paths").get(0).getAsString());
        assertEquals(0, now.getAsJsonArray("attributes").size());
    }

    private static JsonObject fieldRule(String path, String... attributes) {
        JsonObject r = new JsonObject();
        r.addProperty("path", path);
        JsonArray a = new JsonArray();
        for (String x : attributes) a.add(x);
        r.add("attributes", a);
        return r;
    }

    private static JsonObject ignoreWith(JsonArray attributes, JsonArray fields) {
        JsonObject ig = new JsonObject();
        ig.add("paths", new JsonArray());
        ig.add("attributes", attributes);
        ig.add("valuePatterns", new JsonArray());
        ig.add("fields", fields);
        return ig;
    }

    private JsonObject savedIgnore() throws Exception {
        return Json.parse(new String(read(file("a")), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("ignore");
    }

    @Test
    public void aSaveWritesFieldsAndKeepsTheOtherIgnoreLists() throws Exception {
        JsonObject t = tree(clicks("s001"));
        t.add("ignore", ignoreWith(new JsonArray(), new JsonArray()));
        write("a", t);
        JsonObject b = body(load("a"), false);
        JsonArray attrs = new JsonArray();
        attrs.add("itemCount");
        JsonArray fields = new JsonArray();
        fields.add(fieldRule("#f$", "text"));
        b.getAsJsonObject("scenario").add("ignore", ignoreWith(attrs, fields));
        assertTrue(save("a", b).saved);
        JsonObject now = savedIgnore();
        assertEquals(0, now.getAsJsonArray("paths").size());
        assertEquals("itemCount", now.getAsJsonArray("attributes").get(0).getAsString());
        assertEquals(0, now.getAsJsonArray("valuePatterns").size());
        assertEquals(fieldRule("#f$", "text"), now.getAsJsonArray("fields").get(0));
    }

    @Test
    public void anEmptiedFieldsListIsWrittenAsAnEmptyList() throws Exception {
        JsonObject t = tree(clicks("s001"));
        JsonArray old = new JsonArray();
        old.add(fieldRule("#f$", "text"));
        t.add("ignore", ignoreWith(new JsonArray(), old));
        write("a", t);
        JsonObject b = body(load("a"), false);
        b.getAsJsonObject("scenario").add("ignore", ignoreWith(new JsonArray(), new JsonArray()));
        assertTrue(save("a", b).saved);
        assertEquals(0, savedIgnore().getAsJsonArray("fields").size());
        assertTrue(new String(read(file("a")), StandardCharsets.UTF_8).replaceAll("\\s", "").contains("\"fields\":[]"));
    }

    @Test
    public void aSaveCreatesTheIgnoreObject() throws Exception {
        write("a", tree(clicks("s001")));
        JsonObject b = body(load("a"), false);
        JsonArray fields = new JsonArray();
        fields.add(fieldRule("#f$", "text"));
        b.getAsJsonObject("scenario").add("ignore", ignoreWith(new JsonArray(), fields));
        assertTrue(save("a", b).saved);
        assertEquals(fieldRule("#f$", "text"), savedIgnore().getAsJsonArray("fields").get(0));
    }

    @Test
    public void aBadFieldRuleGives400WithItsField() throws Exception {
        write("a", tree(clicks("s001")));
        byte[] before = read(file("a"));
        JsonObject b = body(load("a"), false);
        JsonArray fields = new JsonArray();
        fields.add(fieldRule("(", "text"));
        b.getAsJsonObject("scenario").add("ignore", ignoreWith(new JsonArray(), fields));
        try {
            save("a", b);
            fail("400 expected");
        } catch (SessionScenarioEdit.Invalid e) {
            assertEquals("ignore.fields[0].path", e.fields.get(0).field);
        }
        assertArrayEquals(before, read(file("a")));
    }

    @Test
    public void anIgnoreThatIsAListGives400AndWritesNothing() throws Exception {
        write("a", tree(clicks("s001")));
        byte[] before = read(file("a"));
        JsonObject b = body(load("a"), false);
        b.getAsJsonObject("scenario").add("ignore", new JsonArray());
        try {
            save("a", b);
            fail("400 expected");
        } catch (SessionScenarioEdit.Invalid e) {
            assertEquals("ignore", e.fields.get(0).field);
        }
        assertArrayEquals(before, read(file("a")));
        assertFalse(Files.exists(goldenOf("a")));
    }

    @Test
    public void aLoadThatFailsAfterTheWriteStillGivesSaved() throws Exception {
        write("a", tree(clicks("s001", "s002")));
        JsonObject b = body(load("a"), false);
        changeAction(stepsOf(b), 1, "f.other");
        // Another process deletes the file directly after the write: the reload of the answer fails.
        SessionUndo racing = new SessionUndo(root.resolve("home")) {
            @Override
            void move(Path from, Path to) throws IOException {
                super.move(from, to);
                if (from.getFileName().toString().endsWith(".new")) Files.delete(file("a"));
            }
        };
        SessionScenarioEdit.Saved r = SessionScenarioEdit.save(session, S1, "a", b, racing, runs);
        assertTrue(r.saved);
        assertNull(r.edit);
        assertEquals("saved the scenario", racing.info(S1, SessionUndo.scenarioSlot("a"), Arrays.asList(file("a"), goldenOf("a"))).text);
    }

    @Test
    public void theDryRunWritesNothingAndGivesTheRemovedGoldens() throws Exception {
        write("a", tree(clicks("s001", "s002", "s003")));
        golden("a", "s001", "one", "s002", "two", "s003", "three");
        byte[] scenario = read(file("a"));
        byte[] golden = read(goldenOf("a"));
        JsonObject b = body(load("a"), true);
        JsonArray st = stepsOf(b);
        st.add(st.remove(1));
        st.add(click(null));
        SessionScenarioEdit.Saved r = save("a", b);
        assertFalse(r.saved);
        assertEquals(Arrays.asList("s002", "s003"), r.goldenRemoved);
        assertEquals(1, r.ids.size());
        assertEquals(3, r.ids.get(0).index);
        assertEquals("s004", r.ids.get(0).id);
        assertNull(r.edit);
        assertArrayEquals(scenario, read(file("a")));
        assertArrayEquals(golden, read(goldenOf("a")));
        assertNull(undo.info(S1, SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")));
    }

    @Test
    public void aSaveWithoutAChangeWritesNothing() throws Exception {
        write("a", tree(clicks("s001", "s002")));
        golden("a", "s001", "one");
        Files.setLastModifiedTime(file("a"), FileTime.fromMillis(1000000000000L));
        Files.setLastModifiedTime(goldenOf("a"), FileTime.fromMillis(1000000000000L));
        SessionScenarioEdit.Saved r = save("a", body(load("a"), false));
        assertFalse(r.saved);
        assertEquals(Collections.<String>emptyList(), r.goldenRemoved);
        assertEquals(Collections.<SessionScenarioEdit.NewId>emptyList(), r.ids);
        assertEquals(1000000000000L, Files.getLastModifiedTime(file("a")).toMillis());
        assertEquals(1000000000000L, Files.getLastModifiedTime(goldenOf("a")).toMillis());
        assertNull(undo.info(S1, SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")));
    }

    @Test
    public void theGoldenFileLosesTheRemovedGoldensAndKeepsTheOrderOfTheScenario() throws Exception {
        write("a", tree(clicks("s001", "s002", "s003", "s004")));
        golden("a", "s001", "one", "s002", "two", "s003", "three", "s004", "four");
        JsonObject b = body(load("a"), false);
        JsonArray st = stepsOf(b);
        changeAction(st, 1, "f.other");
        st.remove(2);
        SessionScenarioEdit.Saved r = save("a", b);
        assertTrue(r.saved);
        assertEquals(Arrays.asList("s002"), r.goldenRemoved);
        LinkedHashMap<String, Snapshot> g = ScenarioFiles.readGolden(file("a"));
        assertEquals(Arrays.asList("s001", "s004"), new ArrayList<String>(g.keySet()));
        assertEquals("four", g.get("s004").nodes.get(1).text);
        assertEquals("one", g.get("s001").nodes.get(1).text);
        assertNotNull(r.edit);
        assertEquals(Arrays.asList("s001", "s004"), r.edit.golden);
        assertEquals(sha(read(file("a"))), r.edit.version);
    }

    @Test
    public void aSaveThatRemovesTheLastGoldenRemovesTheGoldenFile() throws Exception {
        write("a", tree(clicks("s001", "s002")));
        golden("a", "s002", "two");
        JsonObject b = body(load("a"), false);
        changeAction(stepsOf(b), 1, "f.other");
        assertEquals(Arrays.asList("s002"), save("a", b).goldenRemoved);
        assertFalse(Files.exists(goldenOf("a")));
        undo.undo(S1, SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertTrue(Files.isRegularFile(goldenOf("a")));
    }

    @Test
    public void theGoldenIsWrittenBeforeTheScenario() throws Exception {
        write("a", tree(clicks("s001", "s002", "s003")));
        golden("a", "s001", "one", "s002", "two", "s003", "three");
        byte[] scenario = read(file("a"));
        byte[] golden = read(goldenOf("a"));
        JsonObject b = body(load("a"), false);
        changeAction(stepsOf(b), 1, "f.other");
        // the atomic write needs the file "<scenario>.tmp": a folder with a file in it makes the scenario write fail
        Path tmpFolder = file("a").resolveSibling(file("a").getFileName() + ".tmp");
        Files.createDirectories(tmpFolder);
        Files.write(tmpFolder.resolve("x"), new byte[1]);
        try {
            save("a", b);
            fail("IOException expected");
        } catch (SessionWrite.Refused e) {
            fail("no refusal expected: " + e.getMessage());
        } catch (IOException e) {
            // expected
        }
        assertArrayEquals(scenario, read(file("a")));
        assertArrayEquals(golden, read(goldenOf("a")));
        assertNull(undo.info(S1, SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")));
    }

    @Test
    public void aSaveCanBeTakenBack() throws Exception {
        write("a", tree(clicks("s001", "s002")));
        golden("a", "s001", "one", "s002", "two");
        // Git autocrlf on Windows: CRLF line ends and a byte order mark
        String text = new String(read(file("a")), StandardCharsets.UTF_8).replace("\n", "\r\n");
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] t = text.getBytes(StandardCharsets.UTF_8);
        byte[] crlf = new byte[bom.length + t.length];
        System.arraycopy(bom, 0, crlf, 0, bom.length);
        System.arraycopy(t, 0, crlf, bom.length, t.length);
        Files.write(file("a"), crlf);
        byte[] golden = read(goldenOf("a"));
        SessionScenarioEdit.EditData e = load("a");
        assertEquals(sha(crlf), e.version);
        assertTrue(e.canSave);
        JsonObject b = body(e, false);
        changeAction(stepsOf(b), 1, "f.other");
        SessionScenarioEdit.Saved r = save("a", b);
        assertTrue(r.saved);
        byte[] written = read(file("a"));
        assertEquals('{', written[0]);
        assertFalse(new String(written, StandardCharsets.UTF_8).contains("\r"));
        SessionUndo.Info info = undo.info(S1, SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertEquals("saved the scenario", info.text);
        assertEquals("edit", info.what);
        assertTrue(info.can);
        undo.undo(S1, SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertArrayEquals(crlf, read(file("a")));
        assertArrayEquals(golden, read(goldenOf("a")));
    }

    @Test
    public void aDamagedGoldenGivesCanSaveFalseAndA409OnSave() throws Exception {
        write("a", tree(clicks("s001", "s002")));
        Files.write(goldenOf("a"), "{\"schemaVersion\": 2, \"steps\": [{\"id\": \"s001\"}]}".getBytes(StandardCharsets.UTF_8));
        byte[] scenario = read(file("a"));
        byte[] golden = read(goldenOf("a"));
        SessionScenarioEdit.EditData e = load("a");
        assertFalse(e.canSave);
        assertTrue(e.reason, e.reason.endsWith("step s001 must have \"full\" and no \"changes\"."));
        JsonObject b = body(e, false);
        stepsOf(b).get(0).getAsJsonObject().addProperty("name", "x");
        try {
            save("a", b);
            fail("409 expected");
        } catch (SessionWrite.Refused x) {
            assertEquals(e.reason, x.getMessage());
        }
        assertArrayEquals(scenario, read(file("a")));
        assertArrayEquals(golden, read(goldenOf("a")));
    }

    @Test
    public void aKeyWithABlankAndANonAsciiCharacter() throws Exception {
        String key = "orders create ü";
        write(key, tree(clicks("s001")));
        byte[] before = read(file(key));
        SessionScenarioEdit.EditData e = load(key);
        JsonObject b = body(e, false);
        stepsOf(b).get(0).getAsJsonObject().addProperty("name", "x");
        assertTrue(save(key, b).saved);
        assertEquals("saved the scenario", undo.info(S1, SessionUndo.scenarioSlot(key), SessionUndo.scenarioFiles(session, key)).text);
        undo.undo(S1, SessionUndo.scenarioSlot(key), SessionUndo.scenarioFiles(session, key));
        assertArrayEquals(before, read(file(key)));
    }

    @Test
    public void aFileThatReadScenarioRefusesIsRefusedOnLoad() throws Exception {
        Files.write(file("a"), "{\"schemaVersion\": 1, \"steps\": []}".getBytes(StandardCharsets.UTF_8));
        try {
            load("a");
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertTrue(e.getMessage(), e.getMessage().contains("old scenario format"));
        }
    }

    // ---- components ----

    private static final String R1 = "20240101-000001";
    private static final String R2 = "20240101-000002";
    private static final String R3 = "20240101-000003";

    private void run(String runId, String key, boolean stopped, Object... idAndText) throws Exception {
        Path run = Files.createDirectories(folder.resolve("runs").resolve(runId));
        JobResult job = new JobResult();
        JobResult.Scenario js = new JobResult.Scenario();
        js.key = key;
        js.dir = key;
        js.name = key;
        js.status = RunResult.Status.FAIL;
        if (stopped) js.stopped = Boolean.TRUE;
        job.scenarios.add(js);
        Json.write(run.resolve(JobResult.FILE), job);
        RunResult rr = new RunResult();
        rr.status = RunResult.Status.FAIL;
        for (int i = 0; i < idAndText.length; i += 2) {
            RunResult.StepResult sr = new RunResult.StepResult();
            sr.stepId = (String) idAndText[i];
            sr.actual = snap((String) idAndText[i + 1]);
            rr.steps.add(sr);
        }
        Files.createDirectories(run.resolve(key));
        Json.write(run.resolve(key).resolve("run-result.json"), rr);
    }

    private SessionScenarioEdit.Components components(String before) throws IOException {
        return SessionScenarioEdit.components(session, "a", before, runs);
    }

    private static SessionScenarioEdit.ComponentEntry entry(SessionScenarioEdit.Components c, String name) {
        for (SessionScenarioEdit.ComponentEntry e : c.components) {
            if (e.name.equals(name)) return e;
        }
        return null;
    }

    private void oneGolden(Snapshot s) throws Exception {
        write("a", tree(clicks("s001", "s002")));
        golden("a", "s001", s);
    }

    @Test
    public void theGoldenOfTheNearestStepBefore() throws Exception {
        write("a", tree(clicks("s001", "s002", "s003", "s004")));
        Snapshot two = snap("two");
        two.nodes.get(1).enabled = Boolean.TRUE;
        two.nodes.get(1).rowCount = 3;
        golden("a", "s001", "one", "s002", two);
        run(R1, "a", false, "s003", "three");
        SessionScenarioEdit.Components c = components("s004");
        assertEquals("golden", c.source);
        assertEquals("s002", c.step);
        assertEquals("before", c.position);
        assertEquals(Arrays.asList("Main"), c.windows);
        assertEquals(1, c.components.size());
        SessionScenarioEdit.ComponentEntry e = c.components.get(0);
        assertEquals("f.a", e.name);
        assertEquals("JLabel", e.type);
        assertEquals("Main", e.window);
        assertEquals("two", e.text);
        assertEquals(Integer.valueOf(3), e.rowCount);
        assertEquals("two", e.values.get("text"));
        assertEquals("true", e.values.get("enabled"));
        assertEquals("3", e.values.get("rowCount"));
        assertFalse(e.values.containsKey("selected"));
        assertEquals(0, c.unnamed);
    }

    @Test
    public void withoutAGoldenTheSnapshotOfTheNewestUsableRun() throws Exception {
        write("a", tree(clicks("s001", "s002", "s003")));
        run(R1, "a", false, "s002", "old");
        run(R2, "a", false, "s001", "first", "s002", "new");
        run(R3, "a", true, "s002", "stopped");
        SessionScenarioEdit.Components c = components("s003");
        assertEquals("run", c.source);
        assertEquals("s002", c.step);
        assertEquals("before", c.position);
        assertEquals("new", entry(c, "f.a").text);
    }

    @Test
    public void forTheFirstStepTheStateAfterItWithPositionAfter() throws Exception {
        oneGolden(snap("one"));
        SessionScenarioEdit.Components c = components("s001");
        assertEquals("golden", c.source);
        assertEquals("s001", c.step);
        assertEquals("after", c.position);
        assertEquals("one", entry(c, "f.a").text);
    }

    @Test
    public void withoutAGoldenAndARunTheListIsEmptyWithSourceNone() throws Exception {
        write("a", tree(clicks("s001", "s002")));
        SessionScenarioEdit.Components c = components("s002");
        assertEquals("none", c.source);
        assertNull(c.step);
        assertEquals("before", c.position);
        assertTrue(c.windows.isEmpty());
        assertTrue(c.components.isEmpty());
        assertEquals(0, c.unnamed);
    }

    @Test
    public void anAutomaticNameIsInTheList() throws Exception {
        Snapshot s = snap("x");
        s.nodes.add(node("[#f]/#@ChatFrame.modelCombo", "JComboBox", "@ChatFrame.modelCombo", "gpt"));
        oneGolden(s);
        SessionScenarioEdit.ComponentEntry e = entry(components(null), "@ChatFrame.modelCombo");
        assertNotNull(e);
        assertEquals("JComboBox", e.type);
        assertNull(e.notUnique);
    }

    @Test
    public void anAutomaticNameThatIsNotUniqueStaysOutAndCounts() throws Exception {
        Snapshot s = snap("x");
        s.nodes.add(node("[#f]/#@F.box", "JTextField", "@F.box", "1"));
        s.nodes.add(node("[#f]/#@F.box[1]", "JTextField", "@F.box", "2"));
        s.nodes.add(node("[#f]/JPanel[0]", "JPanel", null, null));
        oneGolden(s);
        SessionScenarioEdit.Components c = components(null);
        assertNull(entry(c, "@F.box"));
        assertEquals(3, c.unnamed);
        assertEquals(1, c.components.size());
    }

    @Test
    public void aRealNameThatIsNotUniqueShowsOneTimeWithTheMark() throws Exception {
        Snapshot s = snap("x");
        s.nodes.add(node("[#f]/#f.dup", "JButton", "f.dup", "first"));
        s.nodes.add(node("[#f]/#f.dup[1]", "JButton", "f.dup", "second"));
        oneGolden(s);
        SessionScenarioEdit.Components c = components(null);
        int n = 0;
        for (SessionScenarioEdit.ComponentEntry e : c.components) if (e.name.equals("f.dup")) n++;
        assertEquals(1, n);
        assertEquals(Boolean.TRUE, entry(c, "f.dup").notUnique);
        assertEquals("first", entry(c, "f.dup").text);
        assertEquals(1, c.unnamed);
    }

    @Test
    public void aNameWithASlash() throws Exception {
        Snapshot s = snap("x");
        s.nodes.add(node("[#f]/#a/b", "JButton", "a/b", "go"));
        oneGolden(s);
        SessionScenarioEdit.ComponentEntry e = entry(components(null), "a/b");
        assertNotNull(e);
        assertEquals("Main", e.window);
        assertEquals("go", e.text);
    }

    @Test
    public void aWindowWithANameIsAWindowEntryAndNoComponent() throws Exception {
        Snapshot s = snap("x");
        NodeSnapshot dialog = node("[Settings]", "JDialog", "settings.dialog", null);
        dialog.title = "Settings";
        s.nodes.add(dialog);
        s.nodes.add(node("[Settings]/#settings.ok", "JButton", "settings.ok", "OK"));
        oneGolden(s);
        SessionScenarioEdit.Components c = components(null);
        assertEquals(Arrays.asList("Main", "Settings"), c.windows);
        assertNull(entry(c, "f"));
        assertNull(entry(c, "settings.dialog"));
        assertEquals("Settings", entry(c, "settings.ok").window);
        assertEquals(0, c.unnamed);
    }

    @Test
    public void aPasswordFieldHasTheTextOfTheSnapshot() throws Exception {
        Snapshot s = snap("x");
        s.nodes.add(node("[#f]/#f.password", "JPasswordField", "f.password", "***"));
        oneGolden(s);
        SessionScenarioEdit.ComponentEntry e = entry(components(null), "f.password");
        assertEquals("***", e.text);
        assertEquals("JPasswordField", e.type);
    }

    @Test
    public void beforeWithoutAValueMeansAfterTheLastStep() throws Exception {
        write("a", tree(clicks("s001", "s002", "s003")));
        golden("a", "s001", "one", "s002", "two", "s003", "three");
        for (String before : new String[] {null, ""}) {
            SessionScenarioEdit.Components c = components(before);
            assertEquals("golden", c.source);
            assertEquals("s003", c.step);
            assertEquals("before", c.position);
            assertEquals("three", entry(c, "f.a").text);
        }
    }

    @Test
    public void anUnknownStepGives404() throws Exception {
        write("a", tree(clicks("s001")));
        try {
            components("s999");
            fail("404 expected");
        } catch (SessionData.NotFound e) {
            assertEquals("scenario: no step s999", e.getMessage());
        }
    }

    @Test
    public void aSaveOfTheEditorDuringARecordingGives409() throws Exception {
        write("a", tree(clicks("s001")));
        byte[] before = read(file("a"));
        JsonObject b = body(load("a"), false);
        stepsOf(b).get(0).getAsJsonObject().addProperty("name", "x");
        Path record = Files.createDirectories(folder.resolve(RecordSession.FOLDER));
        Closeable lock = SessionRuns.lock(record, RecordSession.LOCK, 0);
        try {
            SessionScenarioEdit.EditData e = load("a");
            assertFalse(e.canSave);
            assertEquals("scenario: a recording of this session is in progress", e.reason);
            save("a", b);
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("scenario: a recording of this session is in progress", e.getMessage());
        } finally {
            lock.close();
        }
        assertArrayEquals(before, read(file("a")));
    }

    @Test
    public void editorSaveAfterASkipGives409() throws Exception {
        write("a", tree(clicks("s001")));
        JsonObject b = body(load("a"), false);
        SessionScenarioSkip.set(session, S1, "a", true, null, undo, runs);
        try {
            save("a", b);
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("scenario: the file changed on the disk. Load the page again.", e.getMessage());
        }
    }

    @Test
    public void saveKeepsStepSkip() throws Exception {
        JsonArray st = clicks("s001", "s002");
        st.get(1).getAsJsonObject().addProperty("skip", true);
        st.get(1).getAsJsonObject().addProperty("skipReason", "later");
        JsonObject t = tree(st);
        t.addProperty("skip", true);
        t.addProperty("skipReason", "root");
        write("a", t);
        JsonObject b = body(load("a"), false);
        b.getAsJsonObject("scenario").addProperty("description", "d");
        assertTrue(save("a", b).saved);
        JsonObject after = Json.parse(new String(read(file("a")), "UTF-8")).getAsJsonObject();
        assertTrue(after.get("skip").getAsBoolean());
        assertEquals("root", after.get("skipReason").getAsString());
        JsonObject s2 = after.getAsJsonArray("steps").get(1).getAsJsonObject();
        assertTrue(s2.get("skip").getAsBoolean());
        assertEquals("later", s2.get("skipReason").getAsString());
    }

    @Test
    public void anEmptyReasonAndAFalseSkipLeaveNoKey() throws Exception {
        JsonObject t = tree(clicks("s001"));
        t.addProperty("skip", true);
        t.addProperty("skipReason", "root");
        write("a", t);
        JsonObject b = body(load("a"), false);
        b.getAsJsonObject("scenario").addProperty("skip", false);
        b.getAsJsonObject("scenario").addProperty("skipReason", "");
        assertTrue(save("a", b).saved);
        JsonObject after = Json.parse(new String(read(file("a")), "UTF-8")).getAsJsonObject();
        assertFalse(after.toString(), after.has("skip"));
        assertFalse(after.toString(), after.has("skipReason"));
    }

    @Test
    public void saveRefusesSkipOnTheResetScenario() throws Exception {
        Files.write(folder.resolve("suite.json"), ("{\"app\":\"java -jar app.jar\",\"workDir\":\""
                + folder.toString().replace("\\", "\\\\") + "\",\"resetScenario\":\"scenarios/a.json\",\"scenarios\":[\"scenarios\"]}").getBytes("UTF-8"));
        session = SessionFile.read(folder);
        write("a", tree(clicks("s001")));
        JsonObject b = body(load("a"), false);
        b.getAsJsonObject("scenario").addProperty("skip", true);
        byte[] before = read(file("a"));
        try {
            save("a", b);
            fail("409 expected");
        } catch (SessionWrite.Refused e) {
            assertTrue(e.getMessage(), e.getMessage().contains("the reset scenario cannot be skipped"));
        }
        assertArrayEquals(before, read(file("a")));
    }
}
