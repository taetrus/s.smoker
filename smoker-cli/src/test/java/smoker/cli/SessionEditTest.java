package smoker.cli;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Create, add and change of a session (WP-10, R-50). */
public class SessionEditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private SessionList list;

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        list = new SessionList(root.resolve("home"));
    }

    private static JsonObject body(String json) {
        return new JsonParser().parse(json).getAsJsonObject();
    }

    private static String q(Object o) {
        return o.toString().replace("\\", "\\\\");
    }

    private String createBody(Path folder, String extra) {
        return "{\"mode\":\"create\",\"path\":\"" + q(folder) + "\",\"name\":\"P2 product\",\"app\":\"java -jar app.jar\"" + extra + "}";
    }

    private static String read(Path f) throws Exception {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
    }

    private static JsonObject tree(Path f) throws Exception {
        return Json.readTree(f).getAsJsonObject();
    }

    private static void write(Path f, String s) throws Exception {
        Files.createDirectories(f.getParent());
        Files.write(f, s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void createRefusesAFolderThatCannotBeMade() throws Exception {
        Path file = root.resolve("afile");
        write(file, "x");
        Path folder = file.resolve("sub");
        expectRefused("session: cannot create the folder: " + folder, createBody(folder, ""));
    }

    private void expectRefused(String text, String body) throws Exception {
        try {
            SessionEdit.create(list, body(body));
            fail("expected: " + text);
        } catch (IllegalArgumentException e) {
            assertEquals(text, e.getMessage());
        }
    }

    // ---- create ----

    @Test
    public void createWritesTheSessionFiles() throws Exception {
        Path folder = root.resolve("p2");
        SessionList.Entry e = SessionEdit.create(list, body(createBody(folder,
                ",\"workDir\":\"" + q(root.resolve("work")) + "\",\"log\":[\"a.log\",\"b.log\"],\"failLevel\":\"WARN\"")));
        assertEquals("p2-product", e.id);
        assertEquals(folder.toString(), e.path);
        assertEquals(e.id, list.entries().get(0).id);
        JsonObject suite = tree(folder.resolve("suite.json"));
        assertEquals("java -jar app.jar", suite.get("app").getAsString());
        assertEquals(root.resolve("work").toString(), suite.get("workDir").getAsString());
        assertEquals(Arrays.asList("a.log", "b.log"),
                Arrays.asList(suite.getAsJsonObject("agentConfig").getAsJsonArray("log").get(0).getAsString(),
                        suite.getAsJsonObject("agentConfig").getAsJsonArray("log").get(1).getAsString()));
        assertEquals("WARN", suite.getAsJsonObject("agentConfig").get("failLevel").getAsString());
        assertEquals("scenarios", suite.getAsJsonArray("scenarios").get(0).getAsString());
        assertEquals(1, suite.getAsJsonArray("scenarios").size());
        assertTrue(Files.isDirectory(folder.resolve("scenarios")));
        assertTrue(Arrays.asList(read(folder.resolve(".gitignore")).split("\\r?\\n")).contains("runs/"));
        SessionFile s = SessionFile.read(folder);
        assertEquals("P2 product", s.name);
        assertEquals(20, s.keepRuns);
    }

    @Test
    public void workDirDefaultIsTheSessionFolder() throws Exception {
        Path folder = root.resolve("p2");
        SessionEdit.create(list, body(createBody(folder, "")));
        assertEquals(folder.toString(), tree(folder.resolve("suite.json")).get("workDir").getAsString());
    }

    @Test
    public void emptyOptionalValuesAreNotWritten() throws Exception {
        Path folder = root.resolve("p2");
        SessionEdit.create(list, body(createBody(folder, ",\"workDir\":\"\",\"log\":[],\"failLevel\":\"\"")));
        JsonObject suite = tree(folder.resolve("suite.json"));
        assertFalse(suite.has("agentConfig"));
        assertEquals(folder.toString(), suite.get("workDir").getAsString());
    }

    @Test
    public void createAcceptsAnExistingEmptyFolder() throws Exception {
        Path folder = root.resolve("p2");
        Files.createDirectories(folder);
        SessionEdit.create(list, body(createBody(folder, "")));
        assertTrue(Files.isRegularFile(folder.resolve("session.json")));
    }

    @Test
    public void createRefusesAFolderThatIsNotEmpty() throws Exception {
        Path folder = root.resolve("p2");
        write(folder.resolve("other.txt"), "x");
        expectRefused("session: the folder is not empty: " + folder, createBody(folder, ""));
        assertFalse(Files.exists(folder.resolve("session.json")));
        assertTrue(list.entries().isEmpty());
    }

    @Test
    public void createNeedsAnAbsolutePath() throws Exception {
        expectRefused("session: 'path' must be an absolute path",
                "{\"mode\":\"create\",\"path\":\"rel/p2\",\"name\":\"n\",\"app\":\"a\"}");
        expectRefused("session: 'path' is required", "{\"mode\":\"create\",\"name\":\"n\",\"app\":\"a\"}");
    }

    @Test
    public void createNeedsAnApp() throws Exception {
        Path folder = root.resolve("p2");
        expectRefused("session: 'app' is required",
                "{\"mode\":\"create\",\"path\":\"" + q(folder) + "\",\"name\":\"n\"}");
        expectRefused("session: 'app' is required",
                "{\"mode\":\"create\",\"path\":\"" + q(folder) + "\",\"name\":\"n\",\"app\":\"  \"}");
        assertFalse(Files.exists(folder));
    }

    @Test
    public void createNeedsAName() throws Exception {
        Path folder = root.resolve("p2");
        expectRefused("session: 'name' is required", "{\"mode\":\"create\",\"path\":\"" + q(folder) + "\",\"app\":\"a\"}");
    }

    @Test
    public void workDirMustBeAbsolute() throws Exception {
        expectRefused("session: 'workDir' must be an absolute path", createBody(root.resolve("p2"), ",\"workDir\":\"rel\""));
    }

    @Test
    public void failLevelMustBeALevel() throws Exception {
        try {
            SessionEdit.create(list, body(createBody(root.resolve("p2"), ",\"failLevel\":\"LOUD\"")));
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("session: 'failLevel' must be one of TRACE, DEBUG, INFO, WARN, ERROR", e.getMessage());
        }
    }

    @Test
    public void wrongTypesAreRefused() throws Exception {
        Path folder = root.resolve("p2");
        expectRefused("session: 'name' must be a string",
                "{\"mode\":\"create\",\"path\":\"" + q(folder) + "\",\"name\":5,\"app\":\"a\"}");
        expectRefused("session: 'log' must be a list of strings", createBody(folder, ",\"log\":\"a.log\""));
        expectRefused("session: 'log' must be a list of strings", createBody(folder, ",\"log\":[1]"));
        expectRefused("session: 'log' must not have an empty entry", createBody(folder, ",\"log\":[\"\"]"));
        assertFalse(Files.exists(folder));
    }

    @Test
    public void appWithALineBreakIsRefused() throws Exception {
        Path folder = root.resolve("p2");
        expectRefused("session: 'app' must not have a line break",
                "{\"mode\":\"create\",\"path\":\"" + q(folder) + "\",\"name\":\"n\",\"app\":\"a\\nb\"}");
        expectRefused("session: 'name' must not have a line break",
                "{\"mode\":\"create\",\"path\":\"" + q(folder) + "\",\"name\":\"n\\r\",\"app\":\"a\"}");
        expectRefused("session: 'log' must not have a line break", createBody(folder, ",\"log\":[\"a\\nb\"]"));
        assertFalse(Files.exists(folder));
    }

    @Test
    public void modeMustBeCreateOrAdd() throws Exception {
        expectRefused("session: 'mode' must be create or add", "{\"path\":\"" + q(root) + "\"}");
        expectRefused("session: 'mode' must be create or add", "{\"mode\":\"x\",\"path\":\"" + q(root) + "\"}");
    }

    @Test
    public void failedListWriteKeepsTheFiles() throws Exception {
        // a folder named like the temporary file makes the write of the list fail
        Files.createDirectories(root.resolve("home").resolve("sessions.json.tmp").resolve("sub"));
        list = new SessionList(root.resolve("home"));
        Path folder = root.resolve("p2");
        try {
            SessionEdit.create(list, body(createBody(folder, "")));
            fail("expected IOException");
        } catch (IOException expected) {
            // ok
        }
        assertTrue(Files.isRegularFile(folder.resolve("session.json")));
        assertTrue(Files.isRegularFile(folder.resolve("suite.json")));
    }

    // ---- add ----

    @Test
    public void addTakesAFolderWithSessionJson() throws Exception {
        Path folder = root.resolve("have");
        Files.createDirectories(folder);
        SessionFile.write(folder, "Kept name", null, 7, null);
        SessionList.Entry e = SessionEdit.create(list, body("{\"mode\":\"add\",\"path\":\"" + q(folder) + "\",\"name\":\"ignored\"}"));
        assertEquals("kept-name", e.id);
        assertEquals(7, SessionFile.read(folder).keepRuns);
    }

    @Test
    public void addOfAFolderWithAnUnreadableSessionJsonGivesItsText() throws Exception {
        Path folder = root.resolve("have");
        write(folder.resolve("session.json"), "{\"schemaVersion\":1}");
        expectRefused("session: 'name' is required", "{\"mode\":\"add\",\"path\":\"" + q(folder) + "\"}");
    }

    @Test
    public void addOfAFolderWithOnlySuiteJsonNeedsAName() throws Exception {
        Path folder = root.resolve("suite-only");
        write(folder.resolve("suite.json"), "{\"app\":\"a\",\"scenarios\":[\"s\"]}");
        expectRefused("session: 'name' is required", "{\"mode\":\"add\",\"path\":\"" + q(folder) + "\"}");
        assertFalse(Files.exists(folder.resolve("session.json")));
        SessionList.Entry e = SessionEdit.create(list, body("{\"mode\":\"add\",\"path\":\"" + q(folder) + "\",\"name\":\"Mine\"}"));
        assertEquals("mine", e.id);
        assertEquals("Mine", SessionFile.read(folder).name);
        assertEquals("{\"app\":\"a\",\"scenarios\":[\"s\"]}", read(folder.resolve("suite.json")));
    }

    @Test
    public void addOfAnEmptyFolderIsRefused() throws Exception {
        Path folder = root.resolve("empty");
        Files.createDirectories(folder);
        expectRefused("session: no session.json and no suite.json in " + folder,
                "{\"mode\":\"add\",\"path\":\"" + q(folder) + "\",\"name\":\"n\"}");
        expectRefused("session: no session.json and no suite.json in " + root.resolve("none"),
                "{\"mode\":\"add\",\"path\":\"" + q(root.resolve("none")) + "\",\"name\":\"n\"}");
    }

    @Test
    public void addNeedsAnAbsolutePath() throws Exception {
        expectRefused("session: 'path' must be an absolute path", "{\"mode\":\"add\",\"path\":\"rel\"}");
    }

    // ---- change ----

    private SessionList.Entry newSession(String suiteJson) throws Exception {
        Path folder = root.resolve("s1");
        Files.createDirectories(folder);
        SessionFile.write(folder, "S1", "suite.json", 20, "base.json");
        write(folder.resolve("suite.json"), suiteJson);
        return list.add(folder, "S1");
    }

    private static final String SUITE = "{\"app\":\"old\",\"workDir\":\"/w\",\"before\":[{\"command\":\"b\"}],"
            + "\"agentConfig\":{\"log\":[\"a.log\"],\"failLevel\":\"ERROR\",\"locale\":\"en-US\"},\"zzz\":1,\"resetScenario\":\"r.json\","
            + "\"scenarios\":[\"sc\"]}";

    private JsonObject sessionTree() throws Exception {
        return tree(root.resolve("s1").resolve("session.json"));
    }

    @Test
    public void buildFieldsAreWritten() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        SessionEdit.change(e, body("{\"buildDefault\":\"" + q(root) + "\",\"buildDir\":\"builds\"}"));
        JsonObject b = sessionTree().getAsJsonObject("build");
        assertEquals(root.toString(), b.get("default").getAsString());
        assertEquals("builds", b.get("dir").getAsString());
        assertEquals("S1", sessionTree().get("name").getAsString());
        assertEquals("base.json", sessionTree().get("lintBaseline").getAsString());
        assertEquals(SUITE, read(root.resolve("s1").resolve("suite.json")));
    }

    @Test
    public void anEmptyTextRemovesAField() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        SessionEdit.change(e, body("{\"buildDefault\":\"a\",\"buildDir\":\"b\"}"));
        SessionEdit.change(e, body("{\"buildDefault\":\"\"}"));
        JsonObject b = sessionTree().getAsJsonObject("build");
        assertFalse(b.has("default"));
        assertEquals("b", b.get("dir").getAsString());
    }

    @Test
    public void bothEmptyRemoveBuild() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        SessionEdit.change(e, body("{\"buildDefault\":\"a\",\"buildDir\":\"b\"}"));
        SessionEdit.change(e, body("{\"buildDefault\":\"\",\"buildDir\":\"\"}"));
        assertFalse(sessionTree().has("build"));
    }

    @Test
    public void aLineBreakGives400() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        for (String key : new String[] {"buildDefault", "buildDir"}) {
            try {
                SessionEdit.change(e, body("{\"" + key + "\":\"a\\nb\"}"));
                fail("expected a refusal");
            } catch (IllegalArgumentException x) {
                assertEquals("session: '" + key + "' must not have a line break", x.getMessage());
            }
        }
        assertFalse(sessionTree().has("build"));
    }

    /** Final review I-2: the server never writes a session.json that {@link SessionFile#read} refuses. */
    @Test
    public void aBuildTextThatTheReaderRefusesIsNotWritten() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        byte[] before = Files.readAllBytes(root.resolve("s1").resolve("session.json"));
        // A NUL character is not a path on each platform; on Windows also '"', '<', '>', '|', '?' and '*'.
        String[][] cases = {{"buildDefault", "a\\u0000b", "session: 'build.default' is not a path: a\u0000b"},
            {"buildDir", "a\\u0000b", "session: 'build.dir' is not a path: a\u0000b"},
            {"buildDefault", "   ", "session: 'build.default' must not be empty"},
            {"buildDir", " ", "session: 'build.dir' must not be empty"}};
        for (String[] c : cases) {
            try {
                SessionEdit.change(e, body("{\"" + c[0] + "\":\"" + c[1] + "\"}"));
                fail("expected a refusal: " + c[0]);
            } catch (UiRecord.Invalid x) {
                assertEquals(c[2], x.getMessage());
                assertEquals(c[0], x.field);
            }
        }
        assertArrayEquals(before, Files.readAllBytes(root.resolve("s1").resolve("session.json")));
        SessionFile.read(root.resolve("s1"));
    }

    @Test
    public void aBuildTextWithAQuoteIsRefusedOnWindows() throws Exception {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).startsWith("windows"));
        SessionList.Entry e = newSession(SUITE);
        try {
            SessionEdit.change(e, body("{\"buildDefault\":\"\\\"C:\\\\b\\\"\"}"));
            fail("expected a refusal");
        } catch (UiRecord.Invalid x) {
            assertEquals("session: 'build.default' is not a path: \"C:\\b\"", x.getMessage());
            assertEquals("buildDefault", x.field);
        }
        assertFalse(sessionTree().has("build"));
    }

    @Test
    public void aWorkDirThatStartsWithTheTokenIsAccepted() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        SessionEdit.change(e, body("{\"workDir\":\"{build}\"}"));
        assertEquals("{build}", tree(root.resolve("s1").resolve("suite.json")).get("workDir").getAsString());
        SessionEdit.change(e, body("{\"workDir\":\"{build}\\\\bin\"}"));
        assertEquals("{build}\\bin", tree(root.resolve("s1").resolve("suite.json")).get("workDir").getAsString());
    }

    @Test
    public void aRelativeWorkDirIsStillRefused() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        try {
            SessionEdit.change(e, body("{\"workDir\":\"bin/{build}\"}"));
            fail("expected a refusal");
        } catch (IllegalArgumentException x) {
            assertEquals("session: 'workDir' must be an absolute path", x.getMessage());
        }
    }

    @Test
    public void theDetailHasTheTwoTexts() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        assertEquals(null, SessionData.detail(e, Paths.get("cli.jar").toAbsolutePath(), null, new UiRuns(list, null, UiRunsTest.REFUSE, root.resolve("home"))).session.buildDefault);
        SessionEdit.change(e, body("{\"buildDefault\":\"cur\",\"buildDir\":\"builds\"}"));
        SessionData.SessionDetail d = SessionData.detail(e, Paths.get("cli.jar").toAbsolutePath(), null, new UiRuns(list, null, UiRunsTest.REFUSE, root.resolve("home")));
        assertEquals("cur", d.session.buildDefault);
        assertEquals("builds", d.session.buildDir);
    }

    @Test
    public void changeKeepsTheOtherSuiteFields() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        SessionEdit.change(e, body("{\"app\":\"new\",\"workDir\":\"" + q(root) + "\",\"log\":[\"x.log\"],\"failLevel\":\"WARN\"}"));
        JsonObject s = tree(root.resolve("s1").resolve("suite.json"));
        assertEquals(Arrays.asList("app", "workDir", "before", "agentConfig", "zzz", "resetScenario", "scenarios"),
                Arrays.asList(s.keySet().toArray()));
        assertEquals("new", s.get("app").getAsString());
        assertEquals(root.toString(), s.get("workDir").getAsString());
        assertEquals("b", s.getAsJsonArray("before").get(0).getAsJsonObject().get("command").getAsString());
        assertEquals(1, s.get("zzz").getAsInt());
        assertEquals("r.json", s.get("resetScenario").getAsString());
        JsonObject ac = s.getAsJsonObject("agentConfig");
        assertEquals("x.log", ac.getAsJsonArray("log").get(0).getAsString());
        assertEquals("WARN", ac.get("failLevel").getAsString());
        assertEquals("en-US", ac.get("locale").getAsString());
    }

    @Test
    public void changeNameAndKeepRunsKeepsTheIdAndTheOtherSessionValues() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        SessionEdit.change(e, body("{\"name\":\"Renamed\",\"keepRuns\":0}"));
        JsonObject s = tree(root.resolve("s1").resolve("session.json"));
        assertEquals("Renamed", s.get("name").getAsString());
        assertEquals(0, s.get("keepRuns").getAsInt());
        assertEquals("suite.json", s.get("suite").getAsString());
        assertEquals("base.json", s.get("lintBaseline").getAsString());
        assertEquals("s1", list.entries().get(0).id);
        assertEquals(SUITE, read(root.resolve("s1").resolve("suite.json")));
    }

    @Test
    public void changeWithAnEmptyLogOrFailLevelRemovesTheKeys() throws Exception {
        SessionList.Entry e = newSession("{\"app\":\"a\",\"agentConfig\":{\"log\":[\"a.log\"],\"failLevel\":\"ERROR\"},\"scenarios\":[\"sc\"]}");
        SessionEdit.change(e, body("{\"log\":[],\"failLevel\":\"\"}"));
        JsonObject s = tree(root.resolve("s1").resolve("suite.json"));
        assertFalse(s.has("agentConfig"));
        assertEquals("a", s.get("app").getAsString());
    }

    @Test
    public void changeRemovesOneKeyAndKeepsTheOthers() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        SessionEdit.change(e, body("{\"failLevel\":\"\"}"));
        JsonObject ac = tree(root.resolve("s1").resolve("suite.json")).getAsJsonObject("agentConfig");
        assertFalse(ac.has("failLevel"));
        assertTrue(ac.has("log"));
        assertTrue(ac.has("locale"));
    }

    @Test
    public void changeCreatesAgentConfigOnlyForAValue() throws Exception {
        SessionList.Entry e = newSession("{\"app\":\"a\",\"scenarios\":[\"sc\"]}");
        SessionEdit.change(e, body("{\"log\":[],\"failLevel\":\"\"}"));
        assertFalse(tree(root.resolve("s1").resolve("suite.json")).has("agentConfig"));
        SessionEdit.change(e, body("{\"failLevel\":\"INFO\"}"));
        assertEquals("INFO", tree(root.resolve("s1").resolve("suite.json")).getAsJsonObject("agentConfig").get("failLevel").getAsString());
    }

    @Test
    public void changeValidatesTheWholeBodyBeforeTheFirstWrite() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        String sessionBefore = read(root.resolve("s1").resolve("session.json"));
        try {
            SessionEdit.change(e, body("{\"name\":\"X\",\"app\":\"new\",\"keepRuns\":-1}"));
            fail();
        } catch (IllegalArgumentException ex) {
            assertEquals("session: 'keepRuns' must be a whole number, 0 or more", ex.getMessage());
        }
        assertEquals(sessionBefore, read(root.resolve("s1").resolve("session.json")));
        assertEquals(SUITE, read(root.resolve("s1").resolve("suite.json")));
        for (String bad : new String[] {"{\"keepRuns\":1.5}", "{\"keepRuns\":\"2\"}", "{\"name\":\" \"}", "{\"app\":\"\"}",
                "{\"workDir\":\"rel\"}", "{\"log\":[\"a\\nb\"]}", "{\"failLevel\":\"x\"}", "{\"app\":\"a\\rb\"}", "{\"name\":3}"}) {
            try {
                SessionEdit.change(e, body(bad));
                fail(bad);
            } catch (IllegalArgumentException ex) {
                assertTrue(ex.getMessage(), ex.getMessage().startsWith("session: "));
            }
        }
        assertEquals(SUITE, read(root.resolve("s1").resolve("suite.json")));
    }

    @Test
    public void changeOfAMissingOrUnreadableSessionIsRefused() throws Exception {
        try {
            SessionEdit.change(new SessionList.Entry("gone", root.resolve("nope").toString()), body("{\"name\":\"X\"}"));
            fail();
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage(), ex.getMessage().startsWith("session: "));
        }
        SessionList.Entry e = newSession(SUITE);
        write(root.resolve("s1").resolve("session.json"), "{\"schemaVersion\":1}");
        try {
            SessionEdit.change(e, body("{\"name\":\"X\"}"));
            fail();
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage(), ex.getMessage().startsWith("session: "));
        }
    }

    @Test
    public void changeOfASuiteThatIsNotAnObjectIsRefused() throws Exception {
        SessionList.Entry e = newSession("[1]");
        try {
            SessionEdit.change(e, body("{\"app\":\"x\",\"name\":\"N\"}"));
            fail();
        } catch (IllegalArgumentException ex) {
            assertEquals("session: the suite file is not readable", ex.getMessage());
        }
        assertEquals("S1", SessionFile.read(root.resolve("s1")).name);
        write(root.resolve("s1").resolve("suite.json"), "{");
        try {
            SessionEdit.change(e, body("{\"app\":\"x\"}"));
            fail();
        } catch (IllegalArgumentException ex) {
            assertEquals("session: the suite file is not readable", ex.getMessage());
        }
    }

    @Test
    public void changeOfNameAloneLeavesAWrongSuiteFileAlone() throws Exception {
        SessionList.Entry e = newSession("[1]");
        SessionEdit.change(e, body("{\"name\":\"N\"}"));
        assertEquals("N", SessionFile.read(root.resolve("s1")).name);
        assertEquals("[1]", read(root.resolve("s1").resolve("suite.json")));
    }

    @Test
    public void changeWithAnEmptyBodyChangesNothing() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        String before = read(root.resolve("s1").resolve("session.json"));
        SessionEdit.change(e, body("{}"));
        assertEquals(before, read(root.resolve("s1").resolve("session.json")));
        assertEquals(SUITE, read(root.resolve("s1").resolve("suite.json")));
    }

    @Test
    public void changeOfTheNameKeepsBuild() throws Exception {
        SessionList.Entry e = newSession(SUITE);
        Path sf = root.resolve("s1").resolve("session.json");
        JsonObject t = tree(sf);
        JsonObject b = new JsonObject();
        b.addProperty("default", "cur");
        t.add("build", b);
        write(sf, t.toString());
        SessionEdit.change(e, body("{\"name\":\"Renamed\"}"));
        JsonObject s = tree(sf);
        assertEquals("Renamed", s.get("name").getAsString());
        assertEquals("cur", s.getAsJsonObject("build").get("default").getAsString());
    }
}
