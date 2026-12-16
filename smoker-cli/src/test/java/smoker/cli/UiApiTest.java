package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.io.JsonLines;
import smoker.core.model.Action;
import smoker.core.model.JobResult;
import smoker.core.model.Locator;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Step;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The routes, the rulings and the errors of the API of the web UI (WP-10, R-52, R-53). */
public class UiApiTest {

    private static final String BASE = "/api/v1";
    private static final String[] KEYS = {"a", "(application start)", "a b#c%", "a+b"};

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private Path home;
    private Path folder;
    private SessionList list;
    private UiApi api;

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        home = root.resolve("home");
        folder = root.resolve("s1");
        Path scenarios = folder.resolve("scenarios");
        Files.createDirectories(scenarios);
        SessionFile.write(folder, "S1", null, 20, null);
        text(folder.resolve("suite.json"), "{\"app\":\"java -jar app.jar\",\"workDir\":\"" + esc(folder.toString())
                + "\",\"scenarios\":[\"scenarios\"]}");
        for (String key : KEYS) scenario(scenarios.resolve(key + ".json"));
        JobResult job = new JobResult();
        job.startedAt = 1000;
        job.finishedAt = 1500;
        for (String key : KEYS) {
            JobResult.Scenario js = new JobResult.Scenario();
            js.key = key;
            js.name = key;
            js.dir = "d-" + Integer.toHexString(key.hashCode());
            js.status = RunResult.Status.PASS;
            job.scenarios.add(js);
            RunResult rr = new RunResult();
            rr.status = RunResult.Status.PASS;
            RunResult.StepResult st = new RunResult.StepResult();
            st.stepId = "s001";
            st.stepName = "step s001";
            st.status = RunResult.Status.PASS;
            st.screenshot = "s001.png";
            rr.steps.add(st);
            Path d = folder.resolve("runs").resolve("r 1").resolve(js.dir);
            Files.createDirectories(d);
            Json.write(d.resolve("run-result.json"), rr);
            Files.write(d.resolve("s001.png"), new byte[] {(byte) 0x89, 'P', 'N', 'G'});
        }
        Json.write(folder.resolve("runs").resolve("r 1").resolve(JobResult.FILE), job);
        list = new SessionList(home);
        list.add(folder, "S1");
        api = new UiApi(list, Paths.get("cli.jar").toAbsolutePath(), null, new UiRuns(list, null, UiRunsTest.REFUSE, home), new SessionUndo(home));
    }

    /**
     * The contract of the web UI (PR 4): the answers of the main GET routes have the shape of the samples in the frontend
     * ({@code src/contract}). The shape is the keys and the value types, recursively; values are not compared. The frontend
     * renders its pages with the same samples ({@code contract.test.tsx}). After an intended change of an answer, write
     * the samples again: {@code mvn -B -pl smoker-cli -am test -Dtest=UiApiTest#theAnswersHaveTheShapeOfTheContractSamples
     * -Dsurefire.failIfNoSpecifiedTests=false -Dcontract.write=true} ({@code -am} builds smoker-core and smoker-ui first).
     */
    @Test
    public void theAnswersHaveTheShapeOfTheContractSamples() throws Exception {
        Path dir = Paths.get("..", "smoker-ui", "src", "main", "frontend", "src", "contract").toAbsolutePath().normalize();
        boolean write = Boolean.getBoolean("contract.write");
        String[][] routes = {
                {"sessions", "/sessions"},
                {"session", "/sessions/s1"},
                {"runs", "/sessions/s1/runs"},
                {"run", "/sessions/s1/runs/r%201"},
                {"runScenario", "/sessions/s1/runs/r%201/scenarios/a"},
                {"scenarios", "/sessions/s1/scenarios"},
                {"scenario", "/sessions/s1/scenarios/a"},
                {"edit", "/sessions/s1/scenarios/a/edit"},
        };
        StringBuilder problems = new StringBuilder();
        for (String[] r : routes) {
            String body = new String(ok(get(r[1])).body, StandardCharsets.UTF_8);
            Path file = dir.resolve(r[0] + ".json");
            if (write) {
                // The folder of the test and the module folder (the path of cli.jar) are not facts of the contract.
                String module = Paths.get("").toAbsolutePath().toString();
                String text = body.replace(esc(root.toString()), "/work").replace(root.toString(), "/work")
                        .replace(esc(module), "/cli").replace(module, "/cli");
                JsonElement pretty = JsonParser.parseString(text);
                Files.createDirectories(dir);
                Files.write(file, (new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls()
                        .create().toJson(pretty) + "\n").getBytes(StandardCharsets.UTF_8));
                continue;
            }
            if (!Files.isRegularFile(file)) {
                problems.append(r[0]).append(": no sample ").append(file).append('\n');
                continue;
            }
            String expected = shape(JsonParser.parseString(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)));
            String actual = shape(JsonParser.parseString(body));
            if (!expected.equals(actual)) {
                problems.append(r[0]).append(" (").append(r[1]).append("):\n  sample: ").append(expected)
                        .append("\n  server: ").append(actual).append('\n');
            }
        }
        assertEquals("The answers changed: update the frontend types and write the samples again (see the Javadoc).\n" + problems,
                "", problems.toString());
    }

    /** The keys and value types of a JSON tree, keys sorted; the elements of an array give one merged shape. */
    static String shape(JsonElement e) {
        if (e == null || e.isJsonNull()) return "null";
        if (e.isJsonPrimitive()) {
            com.google.gson.JsonPrimitive p = e.getAsJsonPrimitive();
            return p.isBoolean() ? "boolean" : p.isNumber() ? "number" : "string";
        }
        if (e.isJsonArray()) {
            java.util.TreeSet<String> elements = new java.util.TreeSet<String>();
            for (JsonElement x : e.getAsJsonArray()) elements.add(shape(x));
            return "[" + String.join("|", elements) + "]";
        }
        java.util.TreeMap<String, String> keys = new java.util.TreeMap<String, String>();
        for (java.util.Map.Entry<String, JsonElement> x : e.getAsJsonObject().entrySet()) keys.put(x.getKey(), shape(x.getValue()));
        StringBuilder b = new StringBuilder("{");
        for (java.util.Map.Entry<String, String> x : keys.entrySet()) {
            if (b.length() > 1) b.append(',');
            b.append(x.getKey()).append(':').append(x.getValue());
        }
        return b.append('}').toString();
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\");
    }

    private static void text(Path f, String s) throws Exception {
        Files.createDirectories(f.getParent());
        Files.write(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private static void scenario(Path file) throws Exception {
        Scenario sc = new Scenario();
        sc.name = "Name";
        Locator l = new Locator();
        l.name = "demo.go";
        sc.steps.add(new Step("s001", "step s001", Action.click(l)));
        Files.createDirectories(file.getParent());
        Json.write(file, sc);
    }

    private static String enc(String s) {
        return UiApi.encode(s);
    }

    private UiApi.Response get(String path) {
        return api.handle("GET", BASE + path, null);
    }

    private static JsonElement tree(UiApi.Response r) {
        return new JsonParser().parse(new String(r.body, StandardCharsets.UTF_8));
    }

    private static String errorOf(UiApi.Response r) {
        assertEquals("application/json; charset=utf-8", r.contentType);
        return tree(r).getAsJsonObject().get("error").getAsString();
    }

    private static UiApi.Response ok(UiApi.Response r) {
        assertEquals(new String(r.body, StandardCharsets.UTF_8), 200, r.status);
        return r;
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    // ---- one test for each route ----

    @Test
    public void theSessionDetailHasWaiting() throws Exception {
        Path w = Files.createDirectories(home.resolve(MachineLock.WAIT));
        text(w.resolve("wait-0000aaaa.json"), "{\"session\":\"" + esc(folder.toString())
                + "\",\"origin\":\"pipeline 7\",\"build\":\"/b/4711\",\"since\":42,\"limitS\":600}");
        try (java.io.Closeable c = SessionRuns.lock(w, "wait-0000aaaa.lock", 0)) {
            JsonObject run = tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("run");
            JsonObject x = run.getAsJsonArray("waiting").get(0).getAsJsonObject();
            assertEquals("s1", x.get("sessionId").getAsString());
            assertEquals("S1", x.get("sessionName").getAsString());
            assertEquals("pipeline 7", x.get("origin").getAsString());
            assertEquals("/b/4711", x.get("build").getAsString());
            assertEquals(42, x.get("since").getAsLong());
            assertEquals(600, x.get("limitS").getAsLong());
            assertTrue(run.get("canRun").getAsBoolean() || "noAgent".equals(run.get("reason").getAsString()));
        }
        assertFalse(tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("run").has("waiting"));
    }

    @Test
    public void listSessions() {
        UiApi.Response r = ok(get("/sessions"));
        assertEquals("application/json; charset=utf-8", r.contentType);
        JsonArray a = tree(r).getAsJsonArray();
        assertEquals(1, a.size());
        assertEquals("s1", a.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("S1", a.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("ok", a.get(0).getAsJsonObject().get("state").getAsString());
        assertEquals(4, a.get(0).getAsJsonObject().get("scenarioCount").getAsInt());
    }

    @Test
    public void createSessionGives201WithTheSummary() throws Exception {
        Path created = root.resolve("new one");
        String body = "{\"mode\":\"create\",\"path\":\"" + esc(created.toString()) + "\",\"name\":\"New\",\"app\":\"java -jar x.jar\"}";
        UiApi.Response r = api.handle("POST", BASE + "/sessions", bytes(body));
        assertEquals(201, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertEquals("new-2", o.get("id").getAsString()); // "new" is the route of the form (R10)
        assertEquals("New", o.get("name").getAsString());
        assertTrue(Files.isRegularFile(created.resolve("session.json")));
        assertEquals(2, list.entries().size());
    }

    @Test
    public void addSessionGives201() throws Exception {
        Path other = root.resolve("other");
        text(other.resolve("suite.json"), "{\"app\":\"x\",\"scenarios\":[\"scenarios\"]}");
        String body = "{\"mode\":\"add\",\"path\":\"" + esc(other.toString()) + "\",\"name\":\"Other\"}";
        UiApi.Response r = api.handle("POST", BASE + "/sessions", bytes(body));
        assertEquals(201, r.status);
        assertEquals("Other", tree(r).getAsJsonObject().get("name").getAsString());
    }

    /** NewSession.tsx (NAME_REQUIRED) compares this exact text to show the name field. Change both together. */
    @Test
    public void addWithoutANameOfAFolderWithOnlySuiteJsonGivesTheNameRequiredError() throws Exception {
        Path other = root.resolve("only-suite");
        text(other.resolve("suite.json"), "{\"app\":\"x\",\"scenarios\":[\"scenarios\"]}");
        String body = "{\"mode\":\"add\",\"path\":\"" + esc(other.toString()) + "\"}";
        UiApi.Response r = api.handle("POST", BASE + "/sessions", bytes(body));
        assertEquals(400, r.status);
        assertEquals("session: 'name' is required", errorOf(r));
    }

    @Test
    public void createRefusedFolderIs400() throws Exception {
        Path file = root.resolve("afile");
        text(file, "x");
        String body = "{\"mode\":\"create\",\"path\":\"" + esc(file.resolve("sub").toString()) + "\",\"name\":\"N\",\"app\":\"x\"}";
        UiApi.Response r = api.handle("POST", BASE + "/sessions", bytes(body));
        assertEquals(400, r.status);
        assertTrue(errorOf(r).startsWith("session: cannot create the folder: "));
    }

    @Test
    public void sessionDetail() {
        JsonObject o = tree(ok(get("/sessions/s1"))).getAsJsonObject();
        assertEquals("s1", o.getAsJsonObject("summary").get("id").getAsString());
        assertEquals("java -jar app.jar", o.getAsJsonObject("basic").get("app").getAsString());
        assertEquals(folder.resolve("scenarios").toString(), o.get("scenariosDir").getAsString());
    }

    @Test
    public void putChangesTheSessionAndGivesTheDetail() throws Exception {
        UiApi.Response r = api.handle("PUT", BASE + "/sessions/s1", bytes("{\"name\":\"Renamed\",\"keepRuns\":5}"));
        assertEquals(200, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertEquals("Renamed", o.getAsJsonObject("summary").get("name").getAsString());
        assertEquals(5, o.getAsJsonObject("session").get("keepRuns").getAsInt());
        assertEquals("Renamed", SessionFile.read(folder).name);
    }

    @Test
    public void putWithAWrongValueIs400() {
        UiApi.Response r = api.handle("PUT", BASE + "/sessions/s1", bytes("{\"name\":\"\"}"));
        assertEquals(400, r.status);
        assertTrue(errorOf(r).startsWith("session: "));
    }

    /** Final review I-2: a build text that the reader of session.json refuses gives 400 with the field, and no write. */
    @Test
    public void putOfABuildTextThatIsNotAPathIs400WithTheField() throws Exception {
        byte[] before = Files.readAllBytes(folder.resolve("session.json"));
        UiApi.Response r = put("{\"buildDefault\":\"a\\u0000b\"}");
        assertEquals(400, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertEquals("session: 'build.default' is not a path: a\u0000b", o.get("error").getAsString());
        assertEquals("buildDefault", o.get("field").getAsString());
        r = put("{\"buildDir\":\"  \"}");
        assertEquals(400, r.status);
        assertEquals("buildDir", tree(r).getAsJsonObject().get("field").getAsString());
        org.junit.Assert.assertArrayEquals(before, Files.readAllBytes(folder.resolve("session.json")));
        assertEquals(200, put("{\"buildDefault\":\"cur\",\"buildDir\":\"builds\"}").status);
        assertEquals(folder.resolve("cur"), SessionFile.read(folder).buildDefault);
    }

    @Test
    public void putOfAnUnknownSessionIs404() {
        assertEquals(404, api.handle("PUT", BASE + "/sessions/nope", bytes("{}")).status);
    }

    @Test
    public void deleteRemovesFromTheListOnly() throws Exception {
        UiApi.Response r = api.handle("DELETE", BASE + "/sessions/s1", null);
        assertEquals(204, r.status);
        assertEquals(0, r.body.length);
        assertTrue(list.entries().isEmpty());
        assertTrue(Files.isRegularFile(folder.resolve("session.json")));
        assertTrue(Files.isDirectory(folder.resolve("scenarios")));
        assertEquals(404, api.handle("DELETE", BASE + "/sessions/s1", null).status);
    }

    @Test
    public void scenarioList() {
        JsonArray a = tree(ok(get("/sessions/s1/scenarios"))).getAsJsonArray();
        assertEquals(4, a.size());
        assertEquals("(application start)", a.get(0).getAsJsonObject().get("key").getAsString());
    }

    @Test
    public void scenarioDetail() {
        JsonObject o = tree(ok(get("/sessions/s1/scenarios/a"))).getAsJsonObject();
        assertEquals("a", o.get("key").getAsString());
        assertEquals("s001", o.getAsJsonArray("steps").get(0).getAsJsonObject().get("id").getAsString());
    }

    @Test
    public void scenarioStep() {
        JsonObject o = tree(ok(get("/sessions/s1/scenarios/a/steps/s001"))).getAsJsonObject();
        assertEquals("s001", o.get("id").getAsString());
        assertEquals("CLICK #demo.go", o.get("action").getAsString());
    }

    @Test
    public void names() {
        JsonObject o = tree(ok(get("/sessions/s1/names"))).getAsJsonObject();
        assertEquals(0, o.getAsJsonObject("counts").get("unnamed").getAsInt());
        assertFalse(o.getAsJsonObject("baseline").get("present").getAsBoolean());
    }

    @Test
    public void namesPatchIsADownload() {
        UiApi.Response r = ok(get("/sessions/s1/names/patch"));
        assertEquals("names.patch", r.fileName);
        assertEquals("text/plain; charset=utf-8", r.contentType);
    }

    @Test
    public void runList() {
        JsonArray a = tree(ok(get("/sessions/s1/runs"))).getAsJsonArray();
        assertEquals(1, a.size());
        assertEquals("r 1", a.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("PASS", a.get(0).getAsJsonObject().get("status").getAsString());
    }

    @Test
    public void runDetail() {
        JsonObject o = tree(ok(get("/sessions/s1/runs/r%201"))).getAsJsonObject();
        assertEquals("r 1", o.getAsJsonObject("summary").get("id").getAsString());
        assertEquals(4, o.getAsJsonArray("scenarios").size());
    }

    @Test
    public void theRunHasTheStepListAndTheCountOfSteps() {
        JsonObject o = tree(ok(get("/sessions/s1/runs/r%201"))).getAsJsonObject();
        for (com.google.gson.JsonElement e : o.getAsJsonArray("scenarios")) {
            JsonObject sc = e.getAsJsonObject();
            assertTrue(sc.get("steps").getAsJsonPrimitive().isNumber());
            assertTrue(sc.get("stepList").isJsonArray());
            assertTrue(sc.getAsJsonObject("approve").get("state").getAsJsonPrimitive().isString());
            assertFalse(sc.has("notRun"));
        }
    }

    @Test
    public void runScenario() {
        JsonObject o = tree(ok(get("/sessions/s1/runs/r%201/scenarios/a"))).getAsJsonObject();
        assertEquals("a", o.get("key").getAsString());
        assertEquals("s001", o.getAsJsonArray("steps").get(0).getAsJsonObject().get("id").getAsString());
    }

    @Test
    public void runStepHasTheScreenshotUrlWithEncodedParts() {
        String dir = "d-" + Integer.toHexString("a".hashCode());
        JsonObject o = tree(ok(get("/sessions/s1/runs/r%201/scenarios/a/steps/s001"))).getAsJsonObject();
        assertEquals("PASS", o.get("status").getAsString());
        assertEquals(BASE + "/sessions/s1/runs/r%201/files/" + dir + "/s001.png", o.get("screenshot").getAsString());
    }

    @Test
    public void screenshotIsAPng() {
        String dir = "d-" + Integer.toHexString("a".hashCode());
        UiApi.Response r = ok(get("/sessions/s1/runs/r%201/files/" + dir + "/s001.png"));
        assertEquals("image/png", r.contentType);
        assertEquals(4, r.body.length);
        assertNull(r.fileName);
    }

    @Test
    public void screenshotOfTheUrlInRunStepIsReachable() {
        JsonObject o = tree(ok(get("/sessions/s1/runs/r%201/scenarios/a/steps/s001"))).getAsJsonObject();
        String url = o.get("screenshot").getAsString();
        assertEquals("image/png", api.handle("GET", url, null).contentType);
    }

    @Test
    public void screenshotOutsideRunsIs404() throws Exception {
        String dir = "d-" + Integer.toHexString("a".hashCode());
        Files.write(folder.resolve("secret.png"), new byte[] {1});
        Files.write(folder.resolve("runs").resolve("r 1").resolve(dir).resolve("note.txt"), new byte[] {1});
        String[] paths = {
            "/sessions/s1/runs/r%201/files/%2E%2E/secret.png",
            "/sessions/s1/runs/r%201/files/..%2F..%2Fsecret.png/x.png",
            "/sessions/s1/runs/r%201/files/" + dir + "/..%2F..%2F..%2Fsecret.png",
            "/sessions/s1/runs/r%201/files/" + dir + "/..%5C..%5Csecret.png",
            "/sessions/s1/runs/r%201/files/" + dir + "/s001.png%00",
            "/sessions/s1/runs/r%201/files/" + dir + "/note.txt",
            "/sessions/s1/runs/r%201/files/" + dir + "/none.png",
            "/sessions/s1/runs/..%2Fr%201/files/" + dir + "/s001.png"};
        for (String p : paths) assertEquals(p, 404, get(p).status);
    }

    // ---- rulings ----

    @Test
    public void keyWithSpecialCharactersIsDecoded() {
        String[] keys = {"(application start)", "a b#c%", "a+b"};
        for (String key : keys) {
            JsonObject o = tree(ok(get("/sessions/s1/scenarios/" + enc(key)))).getAsJsonObject();
            assertEquals(key, o.get("key").getAsString());
            JsonObject r = tree(ok(get("/sessions/s1/runs/r%201/scenarios/" + enc(key)))).getAsJsonObject();
            assertEquals(key, r.get("key").getAsString());
        }
        assertEquals("%28application%20start%29", enc("(application start)"));
        JsonObject o = tree(ok(get("/sessions/s1/scenarios/%28application%20start%29"))).getAsJsonObject();
        assertEquals("(application start)", o.get("key").getAsString());
    }

    @Test
    public void plusStaysAPlus() {
        assertEquals(404, get("/sessions/s1/scenarios/a+").status);
        assertEquals("a+b", tree(ok(get("/sessions/s1/scenarios/a+b"))).getAsJsonObject().get("key").getAsString());
    }

    @Test
    public void encodedSlashInAKeyDoesNotSplitThePath() {
        assertEquals(404, get("/sessions/s1/scenarios/a%2Fb").status);
        assertEquals(404, get("/sessions/s1/scenarios/a%2Fsteps%2Fs001").status);
        assertEquals(404, get("/sessions/s1/scenarios/a%5Cb").status);
        assertEquals(404, get("/sessions/s1/scenarios/a%00").status);
        assertEquals(404, get("/sessions/s1/scenarios/%2E%2E").status);
    }

    @Test
    public void wrongEscapesAre400() {
        String[] paths = {"/sessions/s1/scenarios/%", "/sessions/s1/scenarios/a%", "/sessions/s1/scenarios/a%2",
            "/sessions/s1/scenarios/%zz", "/sessions/s1/scenarios/%C3", "/sessions/s1/scenarios/%FF%FE", "/sessions/s%/names"};
        for (String p : paths) {
            UiApi.Response r = get(p);
            assertEquals(p, 400, r.status);
            assertEquals("ui: the path is not correctly encoded", errorOf(r));
        }
    }

    @Test
    public void emptyPartsAre404() {
        String[] paths = {"//sessions", "/sessions//s1", "/sessions/", "/sessions/s1/", "/sessions/s1/names/"};
        for (String p : paths) assertEquals(p, 404, get(p).status);
        assertEquals(404, api.handle("GET", "", null).status);
        assertEquals(404, api.handle("GET", "/", null).status);
        assertEquals(404, api.handle("GET", "sessions", null).status);
    }

    @Test
    public void unknownPathsAre404() {
        assertEquals(404, api.handle("GET", "/api/v2/sessions", null).status);
        assertEquals(404, api.handle("GET", "/api/v1", null).status);
        assertEquals(404, api.handle("GET", "/api", null).status);
        assertEquals(404, get("/nothing").status);
        assertEquals(404, get("/sessions/s1/nothing").status);
        assertEquals(404, get("/sessions/s1/scenarios/a/steps").status);
        assertEquals(404, get("/sessions/s1/runs/r%201/files/x").status);
        assertEquals(404, get("/sessions/s1/runs/r%201/scenarios/a/steps/s001/more").status);
    }

    @Test
    public void unknownSessionIs404() {
        String[] paths = {"/sessions/nope", "/sessions/nope/scenarios", "/sessions/nope/scenarios/a", "/sessions/nope/scenarios/a/steps/s001",
            "/sessions/nope/names", "/sessions/nope/names/patch", "/sessions/nope/runs", "/sessions/nope/runs/r1",
            "/sessions/nope/runs/r1/scenarios/a", "/sessions/nope/runs/r1/scenarios/a/steps/s001", "/sessions/nope/runs/r1/files/d/x.png"};
        for (String p : paths) {
            UiApi.Response r = get(p);
            assertEquals(p, 404, r.status);
            assertTrue(errorOf(r).startsWith("session: "));
        }
    }

    @Test
    public void unknownDataIs404() {
        assertEquals(404, get("/sessions/s1/scenarios/zzz").status);
        assertEquals(404, get("/sessions/s1/scenarios/a/steps/zzz").status);
        assertEquals(404, get("/sessions/s1/runs/zzz").status);
        assertEquals(404, get("/sessions/s1/runs/r%201/scenarios/zzz").status);
    }

    @Test
    public void wrongMethodIs405() {
        String[][] cases = {{"DELETE", "/sessions"}, {"PUT", "/sessions"}, {"POST", "/sessions/s1"}, {"PATCH", "/sessions/s1"},
            {"POST", "/sessions/s1/names"}, {"POST", "/sessions/s1/scenarios/a"}, {"DELETE", "/sessions/s1/runs"},
            {"PUT", "/sessions/s1/scenarios/a/edit"}, {"POST", "/sessions/s1/scenarios/a/components"},
            {"POST", "/sessions/s1/runs/r%201/files/d/x.png"}, {"GET2", "/sessions"}};
        for (String[] c : cases) {
            UiApi.Response r = api.handle(c[0], BASE + c[1], null);
            assertEquals(c[0] + " " + c[1], 405, r.status);
            assertFalse(errorOf(r).isEmpty());
        }
    }

    @Test
    public void headIsNotAMethodOfTheApi() {
        UiApi.Response r = api.handle("HEAD", BASE + "/sessions", null);
        assertEquals(405, r.status);
        assertFalse(errorOf(r).isEmpty());
        assertEquals(405, api.handle("HEAD", BASE + "/sessions/s1/runs", null).status);
    }

    @Test
    public void badBodyIs400() {
        String[] bodies = {"not json", "[1,2]", "\"text\"", "null", "", "{\"a\":1} x", "{"};
        for (String b : bodies) {
            UiApi.Response post = api.handle("POST", BASE + "/sessions", bytes(b));
            assertEquals(b, 400, post.status);
            assertTrue(errorOf(post).startsWith("ui: "));
            assertEquals(b, 400, api.handle("PUT", BASE + "/sessions/s1", bytes(b)).status);
        }
        assertEquals(400, api.handle("POST", BASE + "/sessions", null).status);
        assertEquals(400, api.handle("PUT", BASE + "/sessions/s1", null).status);
    }

    @Test
    public void invalidUtf8InTheBodyIs400AndChangesNothing() throws Exception {
        byte[] head = bytes("{\"name\":\"X");
        byte[] tail = bytes("Y\"}");
        byte[] body = new byte[head.length + 1 + tail.length];
        System.arraycopy(head, 0, body, 0, head.length);
        body[head.length] = (byte) 0xff;
        System.arraycopy(tail, 0, body, head.length + 1, tail.length);
        UiApi.Response r = api.handle("PUT", BASE + "/sessions/s1", body);
        assertEquals(400, r.status);
        assertEquals("ui: the body is not valid UTF-8", errorOf(r));
        assertEquals("S1", SessionFile.read(folder).name);
        assertEquals(400, api.handle("POST", BASE + "/sessions", body).status);
        assertEquals(1, list.entries().size());
    }

    /** Runs the two calls at the same moment, many times. */
    private void race(int rounds, final java.util.function.IntFunction<UiApi.Response> first,
                      final java.util.function.IntFunction<UiApi.Response> second, java.util.function.IntConsumer after) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < rounds; i++) {
                final int n = i;
                final CountDownLatch start = new CountDownLatch(1);
                Future<UiApi.Response> a = pool.submit(new Callable<UiApi.Response>() {
                    @Override
                    public UiApi.Response call() throws Exception {
                        start.await();
                        return first.apply(n);
                    }
                });
                Future<UiApi.Response> b = pool.submit(new Callable<UiApi.Response>() {
                    @Override
                    public UiApi.Response call() throws Exception {
                        start.await();
                        return second.apply(n);
                    }
                });
                start.countDown();
                assertEquals(200, a.get().status);
                assertEquals(200, b.get().status);
                after.accept(n);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private UiApi.Response put(String json) {
        return api.handle("PUT", BASE + "/sessions/s1", bytes(json));
    }

    @Test
    public void parallelPutsOfOneFileKeepBothChanges() throws Exception {
        race(300, n -> put("{\"name\":\"N" + n + "\"}"), n -> put("{\"keepRuns\":" + n + "}"), n -> {
            try {
                SessionFile s = SessionFile.read(folder);
                assertEquals("N" + n, s.name);
                assertEquals(n, s.keepRuns);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    public void parallelPutsOfTheSuiteFileKeepBothChanges() throws Exception {
        race(300, n -> put("{\"app\":\"app" + n + "\"}"), n -> put("{\"failLevel\":\"" + (n % 2 == 0 ? "WARN" : "ERROR") + "\"}"), n -> {
            try {
                JsonObject suite = Json.readTree(folder.resolve("suite.json")).getAsJsonObject();
                assertEquals("app" + n, suite.get("app").getAsString());
                assertEquals(n % 2 == 0 ? "WARN" : "ERROR", suite.getAsJsonObject("agentConfig").get("failLevel").getAsString());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    public void parallelPutOfNameAndAppKeepBothChanges() throws Exception {
        race(300, n -> put("{\"name\":\"N" + n + "\"}"), n -> put("{\"app\":\"app" + n + "\"}"), n -> {
            try {
                assertEquals("N" + n, SessionFile.read(folder).name);
                assertEquals("app" + n, Json.readTree(folder.resolve("suite.json")).getAsJsonObject().get("app").getAsString());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    public void parallelCreatesOfOneFolderGiveOneWinner() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 100; i++) {
                final Path target = root.resolve("race" + i);
                final CountDownLatch start = new CountDownLatch(1);
                List<Future<UiApi.Response>> fs = new ArrayList<Future<UiApi.Response>>();
                for (int k = 0; k < 2; k++) {
                    final int who = k;
                    fs.add(pool.submit(new Callable<UiApi.Response>() {
                        @Override
                        public UiApi.Response call() throws Exception {
                            start.await();
                            return api.handle("POST", BASE + "/sessions", bytes("{\"mode\":\"create\",\"path\":\"" + esc(target.toString())
                                    + "\",\"name\":\"W" + who + "\",\"app\":\"app" + who + "\"}"));
                        }
                    }));
                }
                start.countDown();
                int created = 0;
                int refused = 0;
                String winner = null;
                for (int k = 0; k < 2; k++) {
                    UiApi.Response r = fs.get(k).get();
                    if (r.status == 201) {
                        created++;
                        winner = tree(r).getAsJsonObject().get("name").getAsString();
                    } else if (r.status == 400) {
                        refused++;
                    }
                }
                assertEquals(1, created);
                assertEquals(1, refused);
                assertEquals(winner, SessionFile.read(target).name);
                assertEquals("app" + winner.substring(1), Json.readTree(target.resolve("suite.json")).getAsJsonObject().get("app").getAsString());
                int entries = 0;
                for (SessionList.Entry e : list.entries()) {
                    if (e.path.equals(target.toString())) entries++;
                }
                assertEquals(1, entries);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void getOnASessionWithAMissingFolderStillGives200() throws Exception {
        list.add(root.resolve("gone"), "Gone");
        JsonArray a = tree(ok(get("/sessions"))).getAsJsonArray();
        assertEquals("missing", a.get(1).getAsJsonObject().get("state").getAsString());
        JsonObject d = tree(ok(get("/sessions/gone"))).getAsJsonObject();
        assertEquals("missing", d.getAsJsonObject("summary").get("state").getAsString());
        String[] below = {"/scenarios", "/scenarios/a", "/names", "/names/patch", "/runs", "/runs/r1"};
        for (String p : below) {
            UiApi.Response r = get("/sessions/gone" + p);
            assertEquals(p, 404, r.status);
            assertTrue(errorOf(r).startsWith("session: "));
        }
    }

    @Test
    public void getOnASessionWithAnUnreadableSessionFileStillGives200() throws Exception {
        text(folder.resolve("session.json"), "{");
        assertEquals("invalid", tree(ok(get("/sessions"))).getAsJsonArray().get(0).getAsJsonObject().get("state").getAsString());
        ok(get("/sessions/s1"));
        UiApi.Response r = get("/sessions/s1/runs");
        assertEquals(404, r.status);
        assertTrue(errorOf(r).startsWith("session: "));
    }

    @Test
    public void anUnreadableHomeIs500WithoutAStackTrace() throws Exception {
        // a folder named like the temporary file makes the write fail
        Files.createDirectories(home.resolve("sessions.json.tmp").resolve("sub"));
        UiApi.Response r = api.handle("DELETE", BASE + "/sessions/s1", null);
        assertEquals(500, r.status);
        String e = errorOf(r);
        assertTrue(e, e.startsWith("java.nio.file.") && e.contains("sessions.json.tmp"));
        assertFalse(e.contains("\tat "));
        assertTrue(list.find("s1") != null);
    }

    @Test
    public void everyErrorHasAText() {
        UiApi.Response[] all = {get("/x"), get("/sessions/nope"), api.handle("DELETE", BASE + "/sessions", null),
            api.handle("POST", BASE + "/sessions", bytes("x")), get("/sessions/%")};
        for (UiApi.Response r : all) assertFalse(errorOf(r).isEmpty());
    }

    @Test
    public void handleIsThreadSafe() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Integer>> futures = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 40; i++) {
                futures.add(pool.submit(new Callable<Integer>() {
                    @Override
                    public Integer call() {
                        return get("/sessions/s1/scenarios/a%20").status + get("/sessions").status;
                    }
                }));
            }
            for (Future<Integer> f : futures) assertEquals(Integer.valueOf(604), f.get());
        } finally {
            pool.shutdownNow();
        }
        assertNotNull(list.find("s1"));
    }

    @Test
    public void anUnreadableSessionListIs500WithTheTextAndChangesNothing() throws Exception {
        Path f = home.resolve("sessions.json");
        String before = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
        org.junit.Assume.assumeTrue(f.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Files.setPosixFilePermissions(f, java.util.Collections.<java.nio.file.attribute.PosixFilePermission>emptySet());
        org.junit.Assume.assumeFalse("permissions are ignored", Files.isReadable(f));
        try {
            String body = "{\"mode\":\"create\",\"name\":\"N\",\"path\":\"" + esc(root.resolve("n").toString()) + "\",\"app\":\"x\"}";
            UiApi.Response[] all = {
                get("/sessions"), get("/sessions/s1"), get("/sessions/s1/scenarios"),
                api.handle("POST", BASE + "/sessions", bytes(body)),
                api.handle("PUT", BASE + "/sessions/s1", bytes("{\"keepRuns\":3}")),
                api.handle("DELETE", BASE + "/sessions/s1", null),
            };
            for (UiApi.Response r : all) {
                assertEquals(errorOf(r), 500, r.status);
                String e = errorOf(r);
                assertTrue(e, e.startsWith("The session list cannot be read: sessions.json ("));
                assertFalse(e, e.contains(root.toString()));
                assertFalse(e, e.contains("\tat "));
            }
        } finally {
            Files.setPosixFilePermissions(f, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
        }
        assertEquals(before, new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
        assertFalse(Files.exists(home.resolve("sessions.json.damaged")));
        assertFalse(Files.exists(root.resolve("n")));
        assertEquals(1, tree(ok(get("/sessions"))).getAsJsonArray().size());
    }

    @Test
    public void aHomeFolderWithoutPermissionIs500ForEachMethod() throws Exception {
        org.junit.Assume.assumeTrue(home.getFileSystem().supportedFileAttributeViews().contains("posix"));
        String before = new String(Files.readAllBytes(home.resolve("sessions.json")), StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(home, java.util.Collections.<java.nio.file.attribute.PosixFilePermission>emptySet());
        org.junit.Assume.assumeFalse("permissions are ignored", Files.isReadable(home) || Files.isExecutable(home));
        try {
            String body = "{\"mode\":\"create\",\"name\":\"N\",\"path\":\"" + esc(root.resolve("n").toString()) + "\",\"app\":\"x\"}";
            UiApi.Response[] all = {
                get("/sessions"), get("/sessions/s1"),
                api.handle("POST", BASE + "/sessions", bytes(body)),
                api.handle("PUT", BASE + "/sessions/s1", bytes("{\"keepRuns\":3}")),
                api.handle("DELETE", BASE + "/sessions/s1", null),
            };
            for (UiApi.Response r : all) {
                assertEquals(errorOf(r), 500, r.status);
                assertTrue(errorOf(r), errorOf(r).startsWith("The session list cannot be read: sessions.json ("));
            }
        } finally {
            Files.setPosixFilePermissions(home, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
        }
        assertEquals(before, new String(Files.readAllBytes(home.resolve("sessions.json")), StandardCharsets.UTF_8));
        assertFalse(Files.exists(root.resolve("n")));
    }

    @Test
    public void aListFileThatIsALinkIntoAnUnreadableFolderIs500AndTheLinkStays() throws Exception {
        org.junit.Assume.assumeTrue(home.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Path real = Files.createDirectories(root.resolve("real"));
        Path target = real.resolve("sessions.json");
        Files.move(home.resolve("sessions.json"), target);
        try {
            Files.createSymbolicLink(home.resolve("sessions.json"), target);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            org.junit.Assume.assumeNoException(e);
        }
        String before = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(real, java.util.Collections.<java.nio.file.attribute.PosixFilePermission>emptySet());
        org.junit.Assume.assumeFalse("permissions are ignored", Files.isReadable(real) || Files.isExecutable(real));
        try {
            String body = "{\"mode\":\"create\",\"name\":\"N\",\"path\":\"" + esc(root.resolve("n").toString()) + "\",\"app\":\"x\"}";
            UiApi.Response post = api.handle("POST", BASE + "/sessions", bytes(body));
            assertEquals(errorOf(post), 500, post.status);
            assertEquals(500, get("/sessions").status);
        } finally {
            Files.setPosixFilePermissions(real, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
        }
        assertTrue(Files.isSymbolicLink(home.resolve("sessions.json")));
        assertEquals(before, new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
        assertFalse(Files.exists(root.resolve("n")));
    }

    // ---- start and stop of a run (WP-11, R-54, R-56) ----

    private UiRunsTest.FakeStarter withRuns(Path agent) throws Exception {
        UiRunsTest.FakeStarter starter = new UiRunsTest.FakeStarter();
        api = new UiApi(list, Paths.get("cli.jar").toAbsolutePath(), agent, new UiRuns(list, agent, starter, home), new SessionUndo(home));
        return starter;
    }

    private UiApi.Response post(String path) {
        return api.handle("POST", BASE + path, bytes("{}"));
    }

    private static JsonObject runPart(UiApi.Response r) {
        return tree(r).getAsJsonObject().getAsJsonObject("run");
    }

    @Test
    public void aStartWaitsForAWriteRequest() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        final CountDownLatch held = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            pool.submit(new Callable<Void>() {
                public Void call() throws Exception {
                    synchronized (api.changesLock()) {
                        held.countDown();
                        release.await();
                    }
                    return null;
                }
            });
            assertTrue(held.await(10, java.util.concurrent.TimeUnit.SECONDS));
            Future<UiApi.Response> start = pool.submit(new Callable<UiApi.Response>() {
                public UiApi.Response call() {
                    return post("/sessions/s1/runs");
                }
            });
            try {
                start.get(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                org.junit.Assert.fail("the start must wait for the lock");
            } catch (java.util.concurrent.TimeoutException expected) {
                assertEquals(0, starter.count());
            }
            release.countDown();
            assertEquals(201, start.get(10, java.util.concurrent.TimeUnit.SECONDS).status);
            assertEquals(1, starter.count());
        } finally {
            release.countDown();
            pool.shutdownNow();
            for (UiRunsTest.FakeProcess p : starter.processes) p.end();
        }
    }

    @Test
    public void postRunsGives201WithTheId() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        try {
            UiApi.Response r = post("/sessions/s1/runs");
            assertEquals(new String(r.body, StandardCharsets.UTF_8), 201, r.status);
            String id = tree(r).getAsJsonObject().get("id").getAsString();
            assertTrue(SessionRuns.isRunId(id));
            assertTrue(Files.isDirectory(folder.resolve("runs").resolve(id)));
            assertEquals(1, starter.count());
        } finally {
            for (UiRunsTest.FakeProcess p : starter.processes) p.end();
        }
    }

    @Test
    public void aRefusedStartGives409WithTheText() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(null);
        UiApi.Response r = post("/sessions/s1/runs");
        assertEquals(409, r.status);
        assertEquals("run: the server knows no agent jar; start ui with --agent", errorOf(r));
        assertEquals(0, starter.count());
        starter = withRuns(folder.resolve("agent.jar"));
        try {
            assertEquals(201, post("/sessions/s1/runs").status);
            r = post("/sessions/s1/runs");
            assertEquals(409, r.status);
            assertEquals("run: a run is in progress", errorOf(r));
            assertEquals(404, post("/sessions/nope/runs").status);
        } finally {
            for (UiRunsTest.FakeProcess p : starter.processes) p.end();
        }
    }

    @Test
    public void aFailedStartGives500WithTheRunText() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        starter.fail = new java.io.IOException("no java");
        UiApi.Response r = post("/sessions/s1/runs");
        assertEquals(500, r.status);
        assertTrue(errorOf(r), errorOf(r).startsWith("run: "));
    }

    @Test
    public void postStopGives202() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        try {
            String id = tree(post("/sessions/s1/runs")).getAsJsonObject().get("id").getAsString();
            UiApi.Response r = post("/sessions/s1/runs/" + id + "/stop");
            assertEquals(new String(r.body, StandardCharsets.UTF_8), 202, r.status);
            assertEquals("{}", new String(r.body, StandardCharsets.UTF_8).replaceAll("\\s", ""));
            assertTrue(Files.isRegularFile(folder.resolve("runs").resolve(id).resolve(SessionRuns.STOP)));
            starter.last().end();
            r = post("/sessions/s1/runs/" + id + "/stop");
            assertEquals(409, r.status);
            assertEquals("run: the run is not in progress", errorOf(r));
        } finally {
            for (UiRunsTest.FakeProcess p : starter.processes) p.end();
        }
    }

    @Test
    public void postStopOfAnUnknownRunOrAPathIs404() throws Exception {
        withRuns(folder.resolve("agent.jar"));
        assertEquals(404, post("/sessions/s1/runs/20240101-000000/stop").status);
        assertEquals(404, post("/sessions/s1/runs/" + enc("..") + "/stop").status);
        assertEquals(404, post("/sessions/s1/runs/" + enc("r 1") + "/stop").status);
        assertEquals(404, post("/sessions/nope/runs/20240101-000000/stop").status);
        assertEquals(405, api.handle("GET", BASE + "/sessions/s1/runs/20240101-000000/stop", null).status);
    }

    @Test
    public void theSessionDetailHasTheRunPart() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        try {
            JsonObject run = runPart(ok(get("/sessions/s1")));
            assertTrue(run.get("canRun").getAsBoolean());
            assertFalse(run.has("reason"));
            assertFalse(run.has("activeRun"));
            String id = tree(post("/sessions/s1/runs")).getAsJsonObject().get("id").getAsString();
            run = runPart(ok(get("/sessions/s1")));
            assertFalse(run.get("canRun").getAsBoolean());
            assertEquals("active", run.get("reason").getAsString());
            JsonObject active = run.getAsJsonObject("activeRun");
            assertEquals("s1", active.get("sessionId").getAsString());
            assertEquals("S1", active.get("sessionName").getAsString());
            assertEquals(id, active.get("runId").getAsString());
            starter.last().end();
            Files.delete(folder.resolve("suite.json"));
            run = runPart(ok(get("/sessions/s1")));
            assertEquals("invalid", run.get("reason").getAsString());
        } finally {
            for (UiRunsTest.FakeProcess p : starter.processes) p.end();
        }
        withRuns(null);
        Files.write(folder.resolve("suite.json"), bytes("{\"app\":\"x\",\"scenarios\":[\"scenarios\"]}"));
        JsonObject run = runPart(ok(get("/sessions/s1")));
        assertFalse(run.get("canRun").getAsBoolean());
        assertEquals("noAgent", run.get("reason").getAsString());
    }

    @Test
    public void aFileInPlaceOfTheRunsFolderGives500WithTheRunText() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        Files.delete(folder.resolve("runs").resolve("r 1").resolve("job-result.json"));
        Files.walk(folder.resolve("runs")).sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        Files.write(folder.resolve("runs"), new byte[0]);
        UiApi.Response r = post("/sessions/s1/runs");
        assertEquals(500, r.status);
        assertTrue(errorOf(r), errorOf(r).startsWith("run: "));
        assertEquals(0, starter.count());
    }

    @Test
    public void stopWorksWithADamagedSessionFile() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        try {
            String id = tree(post("/sessions/s1/runs")).getAsJsonObject().get("id").getAsString();
            Files.write(folder.resolve("session.json"), bytes("{"));
            assertEquals(202, post("/sessions/s1/runs/" + id + "/stop").status);
            assertEquals(404, post("/sessions/nope/runs/" + id + "/stop").status);
        } finally {
            for (UiRunsTest.FakeProcess p : starter.processes) p.end();
        }
    }

    // ---- approve (WP-12, R-59) ----

    private static final String APPROVE = "/sessions/s1/runs/r%201/scenarios/a/approve";

    /** The result of the run "r 1" for the key a gets a snapshot and the status NO_GOLDEN. */
    private void withSnapshot() throws Exception {
        Path d = folder.resolve("runs").resolve("r 1").resolve("d-" + Integer.toHexString("a".hashCode()));
        RunResult rr = Json.read(d.resolve("run-result.json"), RunResult.class);
        rr.compare = "all";
        rr.steps.get(0).status = RunResult.Status.NO_GOLDEN;
        rr.steps.get(0).actual = new smoker.core.model.Snapshot();
        Json.write(d.resolve("run-result.json"), rr);
    }

    @Test
    public void postApproveGives200WithTheResult() throws Exception {
        withSnapshot();
        JsonObject o = tree(ok(api.handle("POST", BASE + APPROVE, bytes("{}")))).getAsJsonObject();
        assertEquals("s001", o.getAsJsonArray("approved").get(0).getAsString());
        assertEquals(0, o.getAsJsonArray("changed").size());
        assertEquals(0, o.getAsJsonArray("warnings").size());
        assertTrue(Files.isRegularFile(folder.resolve("scenarios").resolve("a.golden.json")));
        JsonObject again = tree(ok(api.handle("POST", BASE + APPROVE, bytes("{\"steps\":[]}")))).getAsJsonObject();
        assertEquals(0, again.getAsJsonArray("approved").size());
        UiApi.Response bad = api.handle("POST", BASE + APPROVE, bytes("{\"steps\":[\"s001\"]}"));
        assertEquals(409, bad.status);
        assertEquals("approve: step s001 needs no approve", errorOf(bad));
        assertEquals(400, api.handle("POST", BASE + APPROVE, bytes("{\"steps\":\"s001\"}")).status);
        assertEquals(404, api.handle("POST", BASE + "/sessions/s1/runs/r%201/scenarios/zz/approve", bytes("{}")).status);
    }

    @Test
    public void ignoreRequestAddsARule() throws Exception {
        String url = BASE + "/sessions/s1/runs/r%201/scenarios/a/ignore";
        UiApi.Response r = api.handle("POST", url, bytes("{\"path\":\"[f]/#f.a\",\"attribute\":\"items[1]\"}"));
        JsonObject o = tree(ok(r)).getAsJsonObject();
        assertTrue(o.get("added").getAsBoolean());
        assertEquals("^\\[f\\]/#f\\.a$", o.get("path").getAsString());
        assertEquals("items", o.get("attribute").getAsString());
        assertFalse(tree(ok(api.handle("POST", url, bytes("{\"path\":\"[f]/#f.a\",\"attribute\":\"items\"}"))))
                .getAsJsonObject().get("added").getAsBoolean());
        UiApi.Response bad = api.handle("POST", url, bytes("{\"path\":\"[f]\"}"));
        assertEquals(400, bad.status);
        assertEquals("attribute", tree(bad).getAsJsonObject().get("field").getAsString());
        assertEquals(404, api.handle("POST", BASE + "/sessions/s1/runs/r%201/scenarios/zz/ignore",
                bytes("{\"path\":\"x\",\"attribute\":\"text\"}")).status);
    }

    @Test
    public void ignoreThenLoadThenIgnoreAgainThenUndoKeepsCanIgnore() throws Exception {
        long start = System.currentTimeMillis() - 50000;
        Path d = folder.resolve("runs").resolve("r 1").resolve("d-" + Integer.toHexString("a".hashCode()));
        RunResult rr = Json.read(d.resolve("run-result.json"), RunResult.class);
        rr.startedAt = start;
        Json.write(d.resolve("run-result.json"), rr);
        Files.setLastModifiedTime(folder.resolve("scenarios").resolve("a.json"),
                java.nio.file.attribute.FileTime.fromMillis(start - 10000));
        String url = BASE + "/sessions/s1/runs/r%201/scenarios/a/ignore";
        String step = "/sessions/s1/runs/r%201/scenarios/a/steps/s001";
        assertTrue(tree(ok(get(step))).getAsJsonObject().get("canIgnore").getAsBoolean());
        ok(api.handle("POST", url, bytes("{\"path\":\"[f]/#f.a\",\"attribute\":\"text\"}")));
        JsonObject after = tree(ok(get(step))).getAsJsonObject();
        assertEquals("refused", after.getAsJsonObject("approve").get("state").getAsString());
        assertTrue(after.get("canIgnore").getAsBoolean());
        JsonObject second = tree(ok(api.handle("POST", url, bytes("{\"path\":\"[f]/#f.b\",\"attribute\":\"enabled\"}"))))
                .getAsJsonObject();
        assertTrue(second.get("added").getAsBoolean());
        ok(postBody("/sessions/s1/scenarios/a/undo"));
        JsonObject back = tree(ok(get(step))).getAsJsonObject();
        assertEquals("refused", back.getAsJsonObject("approve").get("state").getAsString());
        assertTrue(back.get("canIgnore").getAsBoolean());
    }

    @Test
    public void ignoreOfAnUnknownRunGives404() throws Exception {
        UiApi.Response r = api.handle("POST", BASE + "/sessions/s1/runs/20240101-000009/scenarios/a/ignore",
                bytes("{\"path\":\"[f]/#f.a\",\"attribute\":\"text\"}"));
        assertEquals(404, r.status);
        assertEquals("no run 20240101-000009", errorOf(r));
    }

    @Test
    public void postApproveDuringARunGives409() throws Exception {
        withSnapshot();
        Path run = Files.createDirectories(folder.resolve("runs").resolve("20240101-000000"));
        java.io.Closeable lock = SessionRuns.lock(run, 0);
        try {
            UiApi.Response r = api.handle("POST", BASE + APPROVE, bytes("{}"));
            assertEquals(409, r.status);
            assertEquals("approve: a run of this session is in progress", errorOf(r));
        } finally {
            lock.close();
        }
        assertFalse(Files.exists(folder.resolve("scenarios").resolve("a.golden.json")));
    }

    @Test
    public void getIsNotAllowedOnApprove() {
        assertEquals(405, get(APPROVE).status);
    }

    // ---- baseline and undo (WP-12, R-61, R-62) ----

    private void lintData() throws Exception {
        smoker.core.model.LintFile f = new smoker.core.model.LintFile();
        smoker.core.model.LintEntry e = new smoker.core.model.LintEntry();
        e.window = "w";
        e.runtimeClass = "app.Main";
        e.field = "okButton";
        e.type = "JButton";
        e.proposedName = "main.ok";
        e.source = "field";
        f.lint.add(e);
        Json.write(smoker.core.io.ScenarioFiles.lintPath(folder.resolve("scenarios").resolve("a.json")), f);
    }

    private UiApi.Response postBody(String path) {
        return api.handle("POST", BASE + path, bytes("{}"));
    }

    @Test
    public void postBaselineGivesTheNamesData() throws Exception {
        lintData();
        JsonObject o = tree(ok(postBody("/sessions/s1/names/baseline"))).getAsJsonObject();
        assertTrue(o.getAsJsonObject("baseline").get("present").getAsBoolean());
        assertTrue(o.get("canWrite").getAsBoolean());
        assertEquals("wrote the baseline", o.getAsJsonObject("undo").get("text").getAsString());
        assertTrue(Files.isRegularFile(folder.resolve("lint-baseline.json")));
        JsonObject back = tree(ok(postBody("/sessions/s1/names/baseline/undo"))).getAsJsonObject();
        assertFalse(back.getAsJsonObject("baseline").get("present").getAsBoolean());
        assertFalse(back.has("undo"));
        assertFalse(Files.exists(folder.resolve("lint-baseline.json")));
        assertEquals(405, get("/sessions/s1/names/baseline").status);
        assertEquals(404, postBody("/sessions/s2/names/baseline").status);
    }

    @Test
    public void postScenarioUndoGivesTheScenarioData() throws Exception {
        withSnapshot();
        ok(api.handle("POST", BASE + APPROVE, bytes("{}")));
        JsonObject d = tree(ok(get("/sessions/s1/scenarios/a"))).getAsJsonObject();
        assertEquals("approved s001", d.getAsJsonObject("undo").get("text").getAsString());
        assertTrue(d.getAsJsonArray("steps").get(0).getAsJsonObject().get("golden").getAsBoolean());
        JsonObject back = tree(ok(postBody("/sessions/s1/scenarios/a/undo"))).getAsJsonObject();
        assertFalse(back.has("undo"));
        assertFalse(back.getAsJsonArray("steps").get(0).getAsJsonObject().get("golden").getAsBoolean());
        assertFalse(Files.exists(folder.resolve("scenarios").resolve("a.golden.json")));
        assertEquals(405, get("/sessions/s1/scenarios/a/undo").status);
    }

    @Test
    public void anUndoOfAnEmptySlotGives404() throws Exception {
        UiApi.Response r = postBody("/sessions/s1/scenarios/a/undo");
        assertEquals(404, r.status);
        assertEquals("undo: no change to take back", errorOf(r));
        assertEquals(404, postBody("/sessions/s1/names/baseline/undo").status);
        assertEquals(404, postBody("/sessions/s1/scenarios/zz/undo").status);
    }

    @Test
    public void aSlotOfAnotherFolderWithTheSameIdGivesNoLineAnd404() throws Exception {
        withSnapshot();
        ok(api.handle("POST", BASE + APPROVE, bytes("{}")));
        lintData();
        ok(postBody("/sessions/s1/names/baseline"));
        // A second folder gets the id s1: the list changed outside this server, the store stays.
        Path other = root.resolve("other");
        copyTree(folder, other);
        assertTrue(list.remove("s1"));
        assertEquals("s1", list.add(other, "S1").id);
        JsonObject d = tree(ok(get("/sessions/s1/scenarios/a"))).getAsJsonObject();
        assertFalse(d.has("undo"));
        assertFalse(tree(ok(get("/sessions/s1/names"))).getAsJsonObject().has("undo"));
        UiApi.Response r = postBody("/sessions/s1/scenarios/a/undo");
        assertEquals(404, r.status);
        assertEquals("undo: no change to take back", errorOf(r));
        assertEquals(404, postBody("/sessions/s1/names/baseline/undo").status);
        assertTrue(Files.isRegularFile(folder.resolve("scenarios").resolve("a.golden.json")));
        assertTrue(Files.isRegularFile(other.resolve("scenarios").resolve("a.golden.json")));
        assertTrue(Files.isRegularFile(other.resolve("lint-baseline.json")));
    }

    private static void copyTree(final Path from, final Path to) throws IOException {
        Files.walkFileTree(from, new java.nio.file.SimpleFileVisitor<Path>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(Path dir, java.nio.file.attribute.BasicFileAttributes a)
                    throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes a)
                    throws IOException {
                Files.copy(file, to.resolve(from.relativize(file).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }

    @Test
    public void deleteOfASessionDeletesItsUndoStore() throws Exception {
        withSnapshot();
        ok(api.handle("POST", BASE + APPROVE, bytes("{}")));
        Path store = home.resolve("undo").resolve("s1");
        assertTrue(Files.isDirectory(store));
        assertEquals(204, api.handle("DELETE", BASE + "/sessions/s1", null).status);
        assertFalse(Files.exists(store));
        assertTrue(Files.isRegularFile(folder.resolve("scenarios").resolve("a.golden.json")));
    }

    @Test
    public void aNewListEntryDeletesAnOldStoreOfItsId() throws Exception {
        Path stale = Files.createDirectories(home.resolve("undo").resolve("new-2").resolve("baseline"));
        Files.write(stale.resolve("change.json"), bytes("{}"));
        SessionUndo store = new SessionUndo(home);
        list.idAdded = store::forget; // as UiCommand does
        Path created = root.resolve("new one");
        String body = "{\"mode\":\"create\",\"path\":\"" + esc(created.toString()) + "\",\"name\":\"New\",\"app\":\"java -jar x.jar\"}";
        assertEquals(201, api.handle("POST", BASE + "/sessions", bytes(body)).status);
        assertFalse(Files.exists(home.resolve("undo").resolve("new-2")));
    }

    @Test
    public void anUndoDuringARunGives409() throws Exception {
        withSnapshot();
        ok(api.handle("POST", BASE + APPROVE, bytes("{}")));
        Path run = Files.createDirectories(folder.resolve("runs").resolve("20240101-000000"));
        java.io.Closeable lock = SessionRuns.lock(run, 0);
        try {
            UiApi.Response r = postBody("/sessions/s1/scenarios/a/undo");
            assertEquals(409, r.status);
            assertEquals("undo: a run of this session is in progress", errorOf(r));
        } finally {
            lock.close();
        }
        assertTrue(Files.isRegularFile(folder.resolve("scenarios").resolve("a.golden.json")));
    }

    /** F-50: the session settings (suite file, session.json) are a write of the session too. */
    @Test
    public void aChangeOfTheSessionDuringARunGives409() throws Exception {
        byte[] before = Files.readAllBytes(folder.resolve("suite.json"));
        Path run = Files.createDirectories(folder.resolve("runs").resolve("20240101-000000"));
        java.io.Closeable lock = SessionRuns.lock(run, 0);
        try {
            UiApi.Response r = api.handle("PUT", BASE + "/sessions/s1", bytes("{\"app\":\"java -jar other.jar\"}"));
            assertEquals(409, r.status);
            assertEquals("session: a run of this session is in progress", errorOf(r));
        } finally {
            lock.close();
        }
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(folder.resolve("suite.json"))));
    }

    /** The run rule of F-50 reads only the folder: a damaged session.json stays a 400 of the change, as before. */
    @Test
    public void aChangeOfADamagedSessionStaysA400() throws Exception {
        Files.write(folder.resolve("session.json"), bytes("{not json"));
        UiApi.Response r = api.handle("PUT", BASE + "/sessions/s1", bytes("{\"app\":\"java -jar other.jar\"}"));
        assertEquals(400, r.status);
    }

    @Test
    public void aChangeOfTheSessionDuringARecordingGives409() throws Exception {
        byte[] before = Files.readAllBytes(folder.resolve("suite.json"));
        otherRecording("a");
        UiApi.Response r = api.handle("PUT", BASE + "/sessions/s1", bytes("{\"app\":\"java -jar other.jar\"}"));
        assertEquals(409, r.status);
        assertEquals("session: a recording of this session is in progress", errorOf(r));
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(folder.resolve("suite.json"))));
    }

    // ---- editor (WP-12, R-60) ----

    @Test
    public void getEditGivesTheTreeAndTheVersion() throws Exception {
        for (String key : KEYS) {
            JsonObject o = tree(ok(get("/sessions/s1/scenarios/" + enc(key) + "/edit"))).getAsJsonObject();
            assertEquals(64, o.get("version").getAsString().length());
            assertTrue(o.get("canSave").getAsBoolean());
            assertFalse(o.has("reason"));
            assertEquals(0, o.getAsJsonArray("golden").size());
            assertEquals("s001", o.getAsJsonObject("scenario").getAsJsonArray("steps").get(0).getAsJsonObject().get("id").getAsString());
        }
        assertEquals(404, get("/sessions/s1/scenarios/zz/edit").status);
    }

    @Test
    public void getComponentsReadsTheQuery() throws Exception {
        java.util.LinkedHashMap<String, smoker.core.model.Snapshot> g = new java.util.LinkedHashMap<String, smoker.core.model.Snapshot>();
        smoker.core.model.Snapshot snap = new smoker.core.model.Snapshot();
        smoker.core.model.NodeSnapshot w = new smoker.core.model.NodeSnapshot();
        w.path = "[Main]";
        w.type = "JFrame";
        w.title = "Main";
        snap.nodes.add(w);
        g.put("s001", snap);
        smoker.core.io.ScenarioFiles.writeGolden(folder.resolve("scenarios").resolve("a b#c%.json"), "x", g);
        String path = BASE + "/sessions/s1/scenarios/" + enc("a b#c%") + "/components";
        JsonObject after = tree(ok(api.handle("GET", path, "before=s001", null))).getAsJsonObject();
        assertEquals("golden", after.get("source").getAsString());
        assertEquals("after", after.get("position").getAsString());
        assertEquals("Main", after.getAsJsonArray("windows").get(0).getAsString());
        JsonObject last = tree(ok(api.handle("GET", path, "token=x&before=", null))).getAsJsonObject();
        assertEquals("before", last.get("position").getAsString());
        assertEquals("s001", last.get("step").getAsString());
        assertEquals(404, api.handle("GET", path, "before=s999", null).status);
        assertEquals("before", tree(ok(get("/sessions/s1/scenarios/" + enc("a b#c%") + "/components"))).getAsJsonObject()
                .get("position").getAsString());
    }

    @Test
    public void putScenarioGives400WithFields() throws Exception {
        JsonObject edit = tree(ok(get("/sessions/s1/scenarios/a/edit"))).getAsJsonObject();
        JsonObject sc = new JsonObject();
        JsonArray steps = edit.getAsJsonObject("scenario").getAsJsonArray("steps").deepCopy();
        JsonObject bad = new JsonObject();
        JsonObject action = new JsonObject();
        action.addProperty("type", "SET_TEXT");
        JsonObject l = new JsonObject();
        l.addProperty("name", "demo.text");
        action.add("locator", l);
        bad.add("action", action);
        steps.add(bad);
        sc.add("steps", steps);
        JsonObject body = new JsonObject();
        body.addProperty("version", edit.get("version").getAsString());
        body.addProperty("dryRun", false);
        body.add("scenario", sc);
        byte[] before = Files.readAllBytes(folder.resolve("scenarios").resolve("a.json"));
        UiApi.Response r = api.handle("PUT", BASE + "/sessions/s1/scenarios/a", bytes(body.toString()));
        assertEquals(400, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertTrue(o.get("error").getAsString().startsWith("scenario: "));
        JsonObject f = o.getAsJsonArray("fields").get(0).getAsJsonObject();
        assertEquals("value", f.get("field").getAsString());
        // The new step has no id in the request: the problem gives its place.
        assertFalse(f.has("step"));
        assertEquals(steps.size() - 1, f.get("index").getAsInt());
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(folder.resolve("scenarios").resolve("a.json"))));
        // a good body saves
        action.addProperty("value", "hello");
        body.getAsJsonObject("scenario").add("steps", steps);
        JsonObject saved = tree(ok(api.handle("PUT", BASE + "/sessions/s1/scenarios/a", bytes(body.toString())))).getAsJsonObject();
        assertTrue(saved.get("saved").getAsBoolean());
        assertEquals("s002", saved.getAsJsonArray("ids").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(1, saved.getAsJsonArray("ids").get(0).getAsJsonObject().get("index").getAsInt());
        assertEquals(2, saved.getAsJsonObject("edit").getAsJsonObject("scenario").getAsJsonArray("steps").size());
        UiApi.Response old = api.handle("PUT", BASE + "/sessions/s1/scenarios/a", bytes(body.toString()));
        assertEquals(409, old.status);
        assertEquals("scenario: the file changed on the disk. Load the page again.", errorOf(old));
        assertEquals(400, api.handle("PUT", BASE + "/sessions/s1/scenarios/a", bytes("{\"version\":\"x\"}")).status);
    }

    @Test
    public void aFileThatReadScenarioRefusesGives409OnEdit() throws Exception {
        text(folder.resolve("scenarios").resolve("a.json"), "{\"schemaVersion\": 1, \"steps\": []}");
        UiApi.Response r = get("/sessions/s1/scenarios/a/edit");
        assertEquals(409, r.status);
        assertTrue(errorOf(r), errorOf(r).contains("old scenario format"));
    }

    // ---- recording (WP-13, R-63, R-66) ----

    private UiRunsTest.FakeStarter recStarter;
    private UiRuns recRuns;
    private UiRecord rec;
    private final List<java.io.Closeable> recLocks = new ArrayList<java.io.Closeable>();

    @After
    public void endRecordProcesses() throws Exception {
        if (recStarter != null) {
            for (UiRunsTest.FakeProcess p : recStarter.processes) p.end();
        }
        for (java.io.Closeable c : recLocks) c.close();
    }

    /** The API with an agent jar, a fake starter for runs and recordings, and a UiRecord. */
    private void recordApi() throws Exception {
        Path agent = root.resolve("agent.jar");
        Files.write(agent, new byte[0]);
        recStarter = new UiRunsTest.FakeStarter();
        recRuns = new UiRuns(list, agent, recStarter, home);
        rec = new UiRecord(list, agent, recStarter, recRuns);
        recRuns.recordCheck(rec);
        api = new UiApi(list, Paths.get("cli.jar").toAbsolutePath(), agent, recRuns, new SessionUndo(home));
    }

    private UiApi.Response post(String path, String body) {
        return api.handle("POST", BASE + path, bytes(body));
    }

    /** Holds the lock of record.lock as the CLI of another process does, with record.json and the event lines. */
    private void otherRecording(String key, String... events) throws Exception {
        Path r = Files.createDirectories(folder.resolve(RecordSession.FOLDER));
        text(r.resolve(RecordSession.RECORD), "{\"schemaVersion\":1,\"id\":\"20261203-081500\",\"key\":\"" + key
                + "\",\"newScenario\":false,\"startedAt\":1796285700000}");
        StringBuilder sb = new StringBuilder();
        for (String e : events) sb.append(e).append('\n');
        text(r.resolve(RecordSession.EVENTS), sb.toString());
        recLocks.add(SessionRuns.lock(r, RecordSession.LOCK, 0));
    }

    private void awaitNoChild() throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (rec.childAlive(folder) && System.currentTimeMillis() < end) Thread.sleep(5);
    }

    @Test
    public void postRecordGives201WithTheKey() throws Exception {
        recordApi();
        UiApi.Response r = post("/sessions/s1/record", "{\"scenario\":\"a b#c%\"}");
        assertEquals(new String(r.body, StandardCharsets.UTF_8), 201, r.status);
        assertEquals("a b#c%", tree(r).getAsJsonObject().get("key").getAsString());
        assertEquals(1, recStarter.count());
        assertEquals(folder.resolve(RecordSession.FOLDER).resolve(RecordSession.CLI_OUTPUT), recStarter.outputs.get(0));
        recStarter.last().end();
        awaitNoChild();

        UiApi.Response bad = post("/sessions/s1/record", "{\"newScenario\":\"a b\"}");
        assertEquals(400, bad.status);
        assertEquals("record: the name \"a b\" is not valid: use 1 to 64 letters, digits, - and _", errorOf(bad));
        assertEquals("newScenario", tree(bad).getAsJsonObject().get("field").getAsString());
        UiApi.Response exists = post("/sessions/s1/record", "{\"newScenario\":\"A\"}");
        assertEquals(400, exists.status);
        assertEquals("record: the scenario A exists", errorOf(exists));
        assertEquals("newScenario", tree(exists).getAsJsonObject().get("field").getAsString());
        UiApi.Response unknown = post("/sessions/s1/record", "{\"scenario\":\"zz\"}");
        assertEquals(404, unknown.status);
        assertEquals("record: no scenario zz", errorOf(unknown));
        for (String body : new String[] {"{}", "{\"scenario\":1}", "{\"scenario\":\"a\",\"newScenario\":\"b\"}", "[]"}) {
            assertEquals(body, 400, post("/sessions/s1/record", body).status);
        }
        assertEquals(404, post("/sessions/nope/record", "{\"scenario\":\"a\"}").status);
        assertEquals(1, recStarter.count());

        UiApi.Response created = post("/sessions/s1/record", "{\"newScenario\":\"new_1\"}");
        assertEquals(201, created.status);
        assertEquals("new_1", tree(created).getAsJsonObject().get("key").getAsString());
        UiApi.Response second = post("/sessions/s1/record", "{\"scenario\":\"a\"}");
        assertEquals(409, second.status);
        assertEquals("record: a recording is in progress", errorOf(second));
    }

    @Test
    public void postRecordWithoutAnAgentGives409() throws Exception {
        UiApi.Response r = post("/sessions/s1/record", "{\"scenario\":\"a\"}");
        assertEquals(409, r.status);
        assertEquals("record: the server knows no agent jar; start ui with --agent", errorOf(r));
    }

    @Test
    public void getRecordGivesTheState() throws Exception {
        recordApi();
        assertEquals(201, post("/sessions/s1/record", "{\"scenario\":\"a\"}").status);
        JsonObject o = tree(ok(get("/sessions/s1/record"))).getAsJsonObject();
        assertEquals("a", o.get("key").getAsString());
        assertFalse(o.has("id"));
        assertTrue(o.get("inProgress").getAsBoolean());
        assertEquals("starting", o.get("phase").getAsString());
        assertEquals(0, o.getAsJsonArray("steps").size());
        recStarter.last().end();
        awaitNoChild();
        // No record.json and no child: no recording.
        assertEquals(404, get("/sessions/s1/record").status);
    }

    @Test
    public void getRecordWithoutARecordingGives404() throws Exception {
        recordApi();
        UiApi.Response r = get("/sessions/s1/record");
        assertEquals(404, r.status);
        assertFalse(errorOf(r).isEmpty());
        assertEquals(404, get("/sessions/s1/record/events").status);
        assertEquals(404, get("/sessions/nope/record").status);
        assertEquals(405, api.handle("DELETE", BASE + "/sessions/s1/record", null).status);
        assertEquals(405, api.handle("GET", BASE + "/sessions/s1/record/stop", null).status);
        assertEquals(405, api.handle("POST", BASE + "/sessions/s1/record/events", bytes("{}")).status);
    }

    @Test
    public void theRecordStreamGivesStateAndEnd() throws Exception {
        recordApi();
        assertEquals(201, post("/sessions/s1/record", "{\"scenario\":\"a\"}").status);
        UiApi.Response r = get("/sessions/s1/record/events");
        assertEquals(200, r.status);
        assertEquals("text/event-stream", r.contentType);
        UiStreams.Source src = r.stream;
        assertNotNull(src);
        assertEquals(100, src.periodMs());
        assertTrue(src.running());
        JsonObject first = Json.parse(src.state()).getAsJsonObject();
        assertEquals("starting", first.get("phase").getAsString());
        assertTrue(first.get("inProgress").getAsBoolean());
        Path events = folder.resolve(RecordSession.FOLDER).resolve(RecordSession.EVENTS);
        text(events, "{\"t\":\"phase\",\"phase\":\"ready\"}\n");
        assertEquals("ready", Json.parse(src.state()).getAsJsonObject().get("phase").getAsString());
        recStarter.last().end();
        awaitNoChild();
        assertFalse(src.running());
        JsonObject last = Json.parse(src.state()).getAsJsonObject();
        assertEquals("ended", last.get("phase").getAsString());
        assertFalse(last.get("inProgress").getAsBoolean());
    }

    @Test
    public void aReadErrorKeepsTheLastStateOfTheRecordStream() throws Exception {
        recordApi();
        otherRecording("a", "{\"t\":\"phase\",\"phase\":\"ready\"}");
        UiStreams.Source src = get("/sessions/s1/record/events").stream;
        String first = src.state();
        assertEquals("ready", Json.parse(first).getAsJsonObject().get("phase").getAsString());
        // A file that cannot be read for one moment (a lock on Windows): here a folder in place of events.jsonl.
        Path events = folder.resolve(RecordSession.FOLDER).resolve(RecordSession.EVENTS);
        Files.delete(events);
        Files.createDirectory(events);
        try {
            new SessionRecord.Tail(folder.resolve(RecordSession.FOLDER)).state(null, false, System.currentTimeMillis());
            org.junit.Assume.assumeTrue("this file system reads a folder as a file", false);
        } catch (IOException expected) {
            // The read fails, as on Windows for a locked file.
        }
        assertEquals(first, src.state());
        assertTrue(src.running());
    }

    @Test
    public void postRecordStopGives202AndWithoutARecording409() throws Exception {
        recordApi();
        UiApi.Response none = post("/sessions/s1/record/stop", "{}");
        assertEquals(409, none.status);
        assertEquals("record: no recording is in progress", errorOf(none));
        assertEquals(201, post("/sessions/s1/record", "{\"scenario\":\"a\"}").status);
        assertEquals(202, post("/sessions/s1/record/stop", "{}").status);
        assertTrue(Files.exists(folder.resolve(RecordSession.FOLDER).resolve(RecordSession.STOP)));
        assertTrue(tree(ok(get("/sessions/s1/record"))).getAsJsonObject().get("stopRequested").getAsBoolean());
        assertEquals(404, post("/sessions/nope/record/stop", "{}").status);
    }

    @Test
    public void theSessionDetailHasTheRecordPart() throws Exception {
        // noAgent: the API of setUp has no agent jar
        JsonObject p = tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("record");
        assertFalse(p.get("canRecord").getAsBoolean());
        assertEquals("noAgent", p.get("reason").getAsString());

        recordApi();
        p = tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("record");
        assertTrue(p.get("canRecord").getAsBoolean());
        assertFalse(p.has("reason"));

        assertEquals(201, post("/sessions/s1/runs", "{}").status);
        p = tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("record");
        assertFalse(p.get("canRecord").getAsBoolean());
        assertEquals("activeRun", p.get("reason").getAsString());
        UiApi.Response refused = post("/sessions/s1/record", "{\"scenario\":\"a\"}");
        assertEquals(409, refused.status);
        assertEquals("record: a run is in progress", errorOf(refused));
        recStarter.last().end();
        long end = System.currentTimeMillis() + 5000;
        while (recRuns.active() != null && System.currentTimeMillis() < end) Thread.sleep(5);

        assertEquals(201, post("/sessions/s1/record", "{\"scenario\":\"a\"}").status);
        p = tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("record");
        assertFalse(p.get("canRecord").getAsBoolean());
        assertEquals("active", p.get("reason").getAsString());
        assertEquals("s1", p.getAsJsonObject("activeRecord").get("sessionId").getAsString());
        assertEquals("S1", p.getAsJsonObject("activeRecord").get("sessionName").getAsString());
        assertEquals("a", p.getAsJsonObject("activeRecord").get("key").getAsString());
        recStarter.last().end();
        awaitNoChild();

        text(folder.resolve("suite.json"), "not json");
        p = tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("record");
        assertFalse(p.get("canRecord").getAsBoolean());
        assertEquals("invalid", p.get("reason").getAsString());
    }

    @Test
    public void aRecordingSetsCanRunFalseWithActiveRecord() throws Exception {
        recordApi();
        assertEquals(201, post("/sessions/s1/record", "{\"scenario\":\"a\"}").status);
        JsonObject run = tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("run");
        assertFalse(run.get("canRun").getAsBoolean());
        assertEquals("activeRecord", run.get("reason").getAsString());
        assertEquals("a", run.getAsJsonObject("activeRecord").get("key").getAsString());
        UiApi.Response r = post("/sessions/s1/runs", "{}");
        assertEquals(409, r.status);
        assertEquals("run: a recording is in progress", errorOf(r));
        assertEquals(1, recStarter.count());
    }

    @Test
    public void aNewUiShowsARecordingOfAnotherProcess() throws Exception {
        recordApi();
        otherRecording("a", "{\"t\":\"hello\",\"protocol\":1}", "{\"t\":\"phase\",\"phase\":\"ready\"}",
                "{\"t\":\"steps\",\"steps\":[{\"id\":\"s001\",\"name\":\"go\",\"type\":\"CLICK\",\"action\":\"CLICK #demo.go\",\"golden\":\"ok\"}],\"unsaved\":true}");
        JsonObject o = tree(ok(get("/sessions/s1/record"))).getAsJsonObject();
        assertTrue(o.get("inProgress").getAsBoolean());
        assertEquals("20261203-081500", o.get("id").getAsString());
        assertEquals("ready", o.get("phase").getAsString());
        assertEquals(1, o.getAsJsonArray("steps").size());
        assertEquals("s001", o.getAsJsonArray("steps").get(0).getAsJsonObject().get("id").getAsString());
        JsonObject d = tree(ok(get("/sessions/s1"))).getAsJsonObject();
        assertEquals("active", d.getAsJsonObject("record").get("reason").getAsString());
        assertEquals("a", d.getAsJsonObject("record").getAsJsonObject("activeRecord").get("key").getAsString());
        assertEquals("activeRecord", d.getAsJsonObject("run").get("reason").getAsString());
        assertEquals(202, post("/sessions/s1/record/stop", "{}").status);
        assertEquals(0, recStarter.count());
    }

    @Test
    public void anApproveDuringARecordingGives409() throws Exception {
        withSnapshot();
        otherRecording("a");
        UiApi.Response r = api.handle("POST", BASE + APPROVE, bytes("{}"));
        assertEquals(409, r.status);
        assertEquals("approve: a recording of this session is in progress", errorOf(r));
        assertFalse(Files.exists(folder.resolve("scenarios").resolve("a.golden.json")));
    }

    @Test
    public void aSaveOfTheEditorDuringARecordingGives409() throws Exception {
        JsonObject edit = tree(ok(get("/sessions/s1/scenarios/a/edit"))).getAsJsonObject();
        otherRecording("a");
        JsonObject body = new JsonObject();
        body.addProperty("version", edit.get("version").getAsString());
        JsonObject sc = new JsonObject();
        sc.add("steps", edit.getAsJsonObject("scenario").getAsJsonArray("steps").deepCopy());
        body.add("scenario", sc);
        byte[] before = Files.readAllBytes(folder.resolve("scenarios").resolve("a.json"));
        UiApi.Response r = api.handle("PUT", BASE + "/sessions/s1/scenarios/a", bytes(body.toString()));
        assertEquals(409, r.status);
        assertEquals("scenario: a recording of this session is in progress", errorOf(r));
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(folder.resolve("scenarios").resolve("a.json"))));
    }

    @Test
    public void theRunStreamIsReadEach500MsAndTheRecordStreamEach100Ms() throws Exception {
        UiApi.Response r = get("/sessions/s1/runs/r%201/events");
        assertEquals(200, r.status);
        assertEquals(500, r.stream.periodMs());
        otherRecording("a");
        assertEquals(100, get("/sessions/s1/record/events").stream.periodMs());
    }

    @Test
    public void aBaselineDuringARecordingGives409() throws Exception {
        lintData();
        otherRecording("a");
        UiApi.Response r = postBody("/sessions/s1/names/baseline");
        assertEquals(409, r.status);
        assertEquals("names: a recording of this session is in progress", errorOf(r));
        assertFalse(Files.exists(folder.resolve("lint-baseline.json")));
    }

    @Test
    public void anUndoDuringARecordingGives409() throws Exception {
        withSnapshot();
        ok(api.handle("POST", BASE + APPROVE, bytes("{}")));
        lintData();
        ok(postBody("/sessions/s1/names/baseline"));
        otherRecording("a");
        for (String path : new String[] {"/sessions/s1/scenarios/a/undo", "/sessions/s1/names/baseline/undo"}) {
            UiApi.Response r = postBody(path);
            assertEquals(path, 409, r.status);
            assertEquals("undo: a recording of this session is in progress", errorOf(r));
        }
        assertTrue(Files.isRegularFile(folder.resolve("scenarios").resolve("a.golden.json")));
        assertTrue(Files.isRegularFile(folder.resolve("lint-baseline.json")));
    }

    @Test
    public void theStatesSayARecordingIsInProgress() throws Exception {
        withSnapshot();
        ok(api.handle("POST", BASE + APPROVE, bytes("{}")));
        lintData();
        ok(postBody("/sessions/s1/names/baseline"));
        otherRecording("a");
        String text = ": a recording of this session is in progress";
        JsonObject edit = tree(ok(get("/sessions/s1/scenarios/a/edit"))).getAsJsonObject();
        assertFalse(edit.get("canSave").getAsBoolean());
        assertEquals("scenario" + text, edit.get("reason").getAsString());
        JsonObject approve = tree(ok(get("/sessions/s1/runs/r%201/scenarios/a"))).getAsJsonObject().getAsJsonObject("approve");
        assertEquals("refused", approve.get("state").getAsString());
        assertEquals("approve" + text, approve.get("reason").getAsString());
        JsonObject names = tree(ok(get("/sessions/s1/names"))).getAsJsonObject();
        assertFalse(names.get("canWrite").getAsBoolean());
        assertEquals("names" + text, names.get("reason").getAsString());
        assertFalse(names.getAsJsonObject("undo").get("can").getAsBoolean());
        assertEquals("undo" + text, names.getAsJsonObject("undo").get("reason").getAsString());
        JsonObject sc = tree(ok(get("/sessions/s1/scenarios/a"))).getAsJsonObject();
        assertFalse(sc.getAsJsonObject("undo").get("can").getAsBoolean());
        assertEquals("undo" + text, sc.getAsJsonObject("undo").get("reason").getAsString());
    }

    // ---- commands to the recorder (Task 9, R-64; spec section 8.4) ----

    private Thread fakeAgent(final Path rec, final boolean ok) {
        Thread t = new Thread() {
            @Override
            public void run() {
                JsonLines.Reader reader = new JsonLines.Reader(rec.resolve(RecordSession.COMMANDS));
                try {
                    long end = System.currentTimeMillis() + 10000;
                    while (System.currentTimeMillis() < end) {
                        for (String line : reader.readNew()) {
                            JsonObject c = tree(line).getAsJsonObject();
                            JsonObject a = new JsonObject();
                            a.addProperty("t", "answer");
                            a.addProperty("id", c.get("id").getAsString());
                            a.addProperty("ok", ok);
                            if (ok) {
                                JsonObject d = new JsonObject();
                                d.addProperty("cmd", c.get("cmd").getAsString());
                                a.add("data", d);
                            } else {
                                a.addProperty("error", "no step s009");
                                a.addProperty("field", "step");
                            }
                            JsonLines.append(rec.resolve(RecordSession.EVENTS), a.toString());
                            return;
                        }
                        Thread.sleep(2);
                    }
                } catch (Exception e) {
                    // the request then gets no answer and the test fails
                }
            }
        };
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static JsonElement tree(String s) {
        return new JsonParser().parse(s);
    }

    @Test
    public void aCommandGives200WithOkAndData() throws Exception {
        recordApi();
        otherRecording("a");
        fakeAgent(folder.resolve(RecordSession.FOLDER), true);
        UiApi.Response r = post("/sessions/s1/record/commands", "{\"cmd\":\"preview\",\"step\":\"s001\"}");
        assertEquals(new String(r.body, StandardCharsets.UTF_8), 200, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertTrue(o.get("ok").getAsBoolean());
        assertEquals("preview", o.getAsJsonObject("data").get("cmd").getAsString());
        assertEquals(2, o.entrySet().size());
    }

    @Test
    public void aRefusalGives409WithErrorAndField() throws Exception {
        recordApi();
        otherRecording("a");
        fakeAgent(folder.resolve(RecordSession.FOLDER), false);
        UiApi.Response r = post("/sessions/s1/record/commands", "{\"cmd\":\"delete\",\"step\":\"s009\"}");
        assertEquals(409, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertEquals("no step s009", o.get("error").getAsString());
        assertEquals("step", o.get("field").getAsString());
        assertEquals(2, o.entrySet().size());
    }

    @Test
    public void noAnswerGives504() throws Exception {
        recordApi();
        api.commandTimeoutMs = 150;
        otherRecording("a");
        UiApi.Response r = post("/sessions/s1/record/commands", "{\"cmd\":\"pause\"}");
        assertEquals(504, r.status);
        assertEquals("record: the application did not answer", errorOf(r));
    }

    @Test
    public void aCommandWithoutARecordingGives409AndBadInputGives400() throws Exception {
        recordApi();
        UiApi.Response none = post("/sessions/s1/record/commands", "{\"cmd\":\"pause\"}");
        assertEquals(409, none.status);
        assertEquals("record: no recording is in progress", errorOf(none));
        otherRecording("a");
        for (String body : new String[] {"{\"cmd\":\"save\"}", "{\"cmd\":\"fly\"}", "{\"cmd\":\"pick\",\"on\":1}", "[]", "x"}) {
            assertEquals(body, 400, post("/sessions/s1/record/commands", body).status);
        }
        assertEquals(404, post("/sessions/nope/record/commands", "{\"cmd\":\"pause\"}").status);
        assertEquals(405, get("/sessions/s1/record/commands").status);
    }

    // ---- save of a recording (Task 10, R-65; spec section 9) ----

    /** Answers the first save: writes the draft of {@code key} (2 steps, no golden entry, a lint file) and the answer. */
    private Thread saveAgent(final Path rec, final String key) {
        Thread t = new Thread() {
            @Override
            public void run() {
                JsonLines.Reader reader = new JsonLines.Reader(rec.resolve(RecordSession.COMMANDS));
                try {
                    long end = System.currentTimeMillis() + 10000;
                    while (System.currentTimeMillis() < end) {
                        for (String line : reader.readNew()) {
                            JsonObject c = tree(line).getAsJsonObject();
                            Path d = rec.resolve(RecordSession.DRAFT).resolve(key + ".json");
                            Scenario sc = new Scenario();
                            sc.name = key;
                            Locator l = new Locator();
                            l.name = "demo.go";
                            sc.steps.add(new Step("s001", "step s001", Action.click(l)));
                            sc.steps.add(new Step("s002", "step s002", Action.click(l)));
                            Json.write(d, sc);
                            smoker.core.io.ScenarioFiles.writeGolden(d, key, new java.util.LinkedHashMap<String, smoker.core.model.Snapshot>());
                            text(smoker.core.io.ScenarioFiles.lintPath(d), "{\"scenarioName\":\"x\",\"lint\":[]}");
                            JsonObject a = new JsonObject();
                            a.addProperty("t", "answer");
                            a.addProperty("id", c.get("id").getAsString());
                            a.addProperty("ok", true);
                            JsonObject data = new JsonObject();
                            data.addProperty("steps", 2);
                            data.addProperty("snapshots", 0);
                            data.addProperty("lint", 0);
                            data.addProperty("message", "saved");
                            a.add("data", data);
                            JsonLines.append(rec.resolve(RecordSession.EVENTS), a.toString());
                            return;
                        }
                        Thread.sleep(2);
                    }
                } catch (Exception e) {
                    // the request then gets no answer and the test fails
                }
            }
        };
        t.setDaemon(true);
        t.start();
        return t;
    }

    private void newRecording(String key) throws Exception {
        Path r = Files.createDirectories(folder.resolve(RecordSession.FOLDER).resolve(RecordSession.DRAFT)).getParent();
        text(r.resolve(RecordSession.RECORD), "{\"schemaVersion\":1,\"id\":\"20261203-081500\",\"key\":\"" + key
                + "\",\"newScenario\":true,\"startedAt\":1796285700000}");
        recLocks.add(SessionRuns.lock(r, RecordSession.LOCK, 0));
    }

    @Test
    public void postRecordSaveGives200WithTheCounts() throws Exception {
        recordApi();
        assertEquals(409, post("/sessions/s1/record/save", "{}").status);
        assertEquals("record: no recording is in progress", errorOf(post("/sessions/s1/record/save", "{}")));
        newRecording("first");
        Thread t = saveAgent(folder.resolve(RecordSession.FOLDER), "first");
        UiApi.Response r = post("/sessions/s1/record/save", "{}");
        assertEquals(new String(r.body, StandardCharsets.UTF_8), 200, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertTrue(o.get("saved").getAsBoolean());
        assertEquals("first", o.get("key").getAsString());
        assertEquals(2, o.get("steps").getAsInt());
        assertEquals(0, o.get("snapshots").getAsInt());
        assertEquals(0, o.get("lint").getAsInt());
        assertEquals("saved", o.get("message").getAsString());
        assertEquals(6, o.entrySet().size());
        t.join(2000);
        assertTrue(Files.isRegularFile(folder.resolve("scenarios").resolve("first.json")));
        assertEquals(405, get("/sessions/s1/record/save").status);
        assertEquals(400, post("/sessions/s1/record/save", "[]").status);
        assertEquals(404, post("/sessions/nope/record/save", "{}").status);
    }

    @Test
    public void theUndoRouteTakesBackTheSaveOfANewScenarioAfterTheRecording() throws Exception {
        recordApi();
        newRecording("first");
        Thread t = saveAgent(folder.resolve(RecordSession.FOLDER), "first");
        ok(post("/sessions/s1/record/save", "{}"));
        t.join(2000);
        // During the recording the undo is refused (spec section 8.7).
        UiApi.Response during = post("/sessions/s1/scenarios/first/undo", "{}");
        assertEquals(409, during.status);
        assertEquals("undo: a recording of this session is in progress", errorOf(during));
        for (java.io.Closeable c : recLocks) c.close();
        recLocks.clear();
        JsonObject undo = tree(ok(get("/sessions/s1/scenarios/first"))).getAsJsonObject().getAsJsonObject("undo");
        assertEquals("recorded the scenario", undo.get("text").getAsString());
        assertTrue(undo.get("can").getAsBoolean());
        UiApi.Response r = post("/sessions/s1/scenarios/first/undo", "{}");
        // The undo is done; the scenario is gone, so the scenario page of the answer gives 404 (reported to the controller).
        assertEquals(404, r.status);
        assertEquals("no scenario first", errorOf(r));
        Path f = folder.resolve("scenarios").resolve("first.json");
        assertFalse(Files.exists(f));
        assertFalse(Files.exists(folder.resolve("scenarios").resolve("first.golden.json")));
        assertTrue(Files.isRegularFile(folder.resolve("scenarios").resolve("first.lint.json")));
    }

    // ---- settings (WP-16, R-67) ----

    private void withSettings() {
        api = new UiApi(list, Paths.get("cli.jar").toAbsolutePath(), null, new UiRuns(list, null, UiRunsTest.REFUSE, home),
                new SessionUndo(home), new UiSettings(home));
    }

    private static String body(UiApi.Response r) {
        return new String(r.body, StandardCharsets.UTF_8);
    }

    @Test
    public void settingsGiveTheTheme() throws Exception {
        withSettings();
        UiApi.Response r = get("/settings");
        assertEquals(200, r.status);
        assertEquals("system", Json.parse(body(r)).getAsJsonObject().get("theme").getAsString());
    }

    @Test
    public void aPutSetsTheTheme() throws Exception {
        withSettings();
        UiApi.Response r = api.handle("PUT", BASE + "/settings", bytes("{\"theme\":\"dark\"}"));
        assertEquals(body(r), 200, r.status);
        assertEquals("dark", Json.parse(body(r)).getAsJsonObject().get("theme").getAsString());
        assertEquals("dark", Json.parse(body(get("/settings"))).getAsJsonObject().get("theme").getAsString());
        assertEquals("dark", api.theme());
    }

    @Test
    public void anUnknownThemeGives400WithTheField() throws Exception {
        withSettings();
        for (String b : new String[] {"{\"theme\":\"blue\"}", "{}", "{\"theme\":1}"}) {
            UiApi.Response r = api.handle("PUT", BASE + "/settings", bytes(b));
            assertEquals(b, 400, r.status);
            com.google.gson.JsonObject o = Json.parse(body(r)).getAsJsonObject();
            assertEquals("theme", o.get("field").getAsString());
            assertEquals("settings: the theme must be system, dark or light", o.get("error").getAsString());
        }
        assertEquals("system", api.theme());
    }

    @Test
    public void aWriteErrorGives500() throws Exception {
        Path notAFolder = root.resolve("file");
        Files.write(notAFolder, new byte[0]);
        api = new UiApi(list, Paths.get("cli.jar").toAbsolutePath(), null, new UiRuns(list, null, UiRunsTest.REFUSE, home),
                new SessionUndo(home), new UiSettings(notAFolder));
        assertEquals(500, api.handle("PUT", BASE + "/settings", bytes("{\"theme\":\"dark\"}")).status);
    }

    @Test
    public void withoutSettingsTheThemeIsSystemAndAPutGives500() throws Exception {
        assertEquals("system", api.theme());
        assertEquals(200, get("/settings").status);
        assertEquals(500, api.handle("PUT", BASE + "/settings", bytes("{\"theme\":\"dark\"}")).status);
    }

    @Test
    public void settingsRefuseAnotherMethod() throws Exception {
        withSettings();
        assertEquals(405, api.handle("DELETE", BASE + "/settings", null).status);
    }

    // ---- builds (WP-14, R-75, R-76) ----

    private Path buildSession(boolean token, String def) throws Exception {
        Path dir = Files.createDirectories(root.resolve("builds"));
        Files.createDirectories(dir.resolve("4711"));
        Files.createDirectories(dir.resolve("4712"));
        String d = def == null ? "" : ", \"default\": \"" + esc(Files.createDirectories(dir.resolve(def)).toString()) + "\"";
        text(folder.resolve("session.json"), "{\"schemaVersion\": 1, \"name\": \"S1\", \"build\": {\"dir\": \"" + esc(dir.toString()) + "\"" + d + "}}");
        text(folder.resolve("suite.json"), "{\"app\":\"" + (token ? "{build}/app" : "app") + "\",\"workDir\":\"" + esc(folder.toString())
                + "\",\"scenarios\":[\"scenarios\"]}");
        return dir;
    }

    @Test
    public void getBuilds() throws Exception {
        Path dir = buildSession(true, "current");
        UiApi.Response r = get("/sessions/s1/builds");
        assertEquals(200, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertTrue(o.get("token").getAsBoolean());
        assertEquals("current", o.getAsJsonObject("default").get("name").getAsString());
        assertEquals(dir.resolve("current").toString(), o.getAsJsonObject("default").get("path").getAsString());
        assertTrue(o.getAsJsonObject("default").get("exists").getAsBoolean());
        assertEquals(3, o.getAsJsonArray("list").size());
        assertTrue(o.getAsJsonArray("list").get(0).getAsJsonObject().has("modifiedAt"));
    }

    @Test
    public void buildsOfAMissingSessionGives404() throws Exception {
        assertEquals(404, get("/sessions/nope/builds").status);
    }

    @Test
    public void runOnlyWithAnUnknownKeyGives400() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        for (String body : new String[] {"{\"only\": [\"nope\"]}", "{\"only\": []}"}) {
            UiApi.Response r = api.handle("POST", BASE + "/sessions/s1/runs", bytes(body));
            assertEquals(body, 400, r.status);
            assertEquals("only", tree(r).getAsJsonObject().get("field").getAsString());
        }
        assertEquals(0, starter.count());
    }

    @Test
    public void runOnlyMustBeAnArrayOfTexts() throws Exception {
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        for (String body : new String[] {"{\"only\": \"a\"}", "{\"only\": [1]}"}) {
            UiApi.Response r = api.handle("POST", BASE + "/sessions/s1/runs", bytes(body));
            assertEquals(body, 400, r.status);
            assertEquals("only", tree(r).getAsJsonObject().get("field").getAsString());
        }
        assertEquals(0, starter.count());
        UiApi.Response ok = api.handle("POST", BASE + "/sessions/s1/runs", bytes("{\"only\": [\"a\"]}"));
        assertEquals(new String(ok.body, StandardCharsets.UTF_8), 201, ok.status);
        assertEquals(1, starter.count());
    }

    @Test
    public void postToBuildsGives405() throws Exception {
        assertEquals(405, post("/sessions/s1/builds").status);
    }

    @Test
    public void postRunsReadsBuild() throws Exception {
        buildSession(true, null);
        UiRunsTest.FakeStarter starter = withRuns(folder.resolve("agent.jar"));
        for (String body : new String[] {"{}", "{\"build\": null}", "{\"build\": \"\"}"}) {
            UiApi.Response r = api.handle("POST", BASE + "/sessions/s1/runs", bytes(body));
            assertEquals(body, 400, r.status);
            assertEquals("build", tree(r).getAsJsonObject().get("field").getAsString());
            assertEquals("run: choose a build", tree(r).getAsJsonObject().get("error").getAsString());
        }
        UiApi.Response bad = api.handle("POST", BASE + "/sessions/s1/runs", bytes("{\"build\": 7}"));
        assertEquals(400, bad.status);
        assertEquals("build", tree(bad).getAsJsonObject().get("field").getAsString());
        UiApi.Response unlisted = api.handle("POST", BASE + "/sessions/s1/runs", bytes("{\"build\": \"nope\"}"));
        assertEquals(400, unlisted.status);
        assertEquals(0, starter.count());
        UiApi.Response ok = api.handle("POST", BASE + "/sessions/s1/runs", bytes("{\"build\": \"4712\"}"));
        assertEquals(new String(ok.body, StandardCharsets.UTF_8), 201, ok.status);
        List<String> c = starter.commands.get(0);
        assertEquals("4712", Paths.get(c.get(c.size() - 1)).getFileName().toString());
        for (UiRunsTest.FakeProcess p : starter.processes) p.end();
    }

    @Test
    public void postRecordReadsBuild() throws Exception {
        buildSession(true, null);
        recordApi();
        UiApi.Response none = post("/sessions/s1/record", "{\"scenario\":\"a\"}");
        assertEquals(400, none.status);
        assertEquals("build", tree(none).getAsJsonObject().get("field").getAsString());
        UiApi.Response bad = post("/sessions/s1/record", "{\"scenario\":\"a\",\"build\":7}");
        assertEquals(400, bad.status);
        assertEquals("build", tree(bad).getAsJsonObject().get("field").getAsString());
        assertEquals(0, recStarter.count());
        UiApi.Response ok = post("/sessions/s1/record", "{\"scenario\":\"a\",\"build\":\"4711\"}");
        assertEquals(new String(ok.body, StandardCharsets.UTF_8), 201, ok.status);
        List<String> c = recStarter.commands.get(0);
        assertEquals("4711", Paths.get(c.get(c.size() - 1)).getFileName().toString());
    }

    // ---- the running application (WP-15, R-84) ----

    private UiRunsTest.FakeStarter withApp(Path agent) throws Exception {
        UiRunsTest.FakeStarter starter = new UiRunsTest.FakeStarter();
        UiRuns r = new UiRuns(list, agent, starter, home);
        r.appCheck(new UiApp(home, agent, starter, new UiAppTest.FakeAttacher(), list));
        api = new UiApi(list, Paths.get("cli.jar").toAbsolutePath(), agent, r, new SessionUndo(home));
        return starter;
    }

    private UiApi.Response postBody(String path, String body) {
        return api.handle("POST", BASE + path, bytes(body));
    }

    @Test
    public void theSessionDetailHasThePartApp() throws Exception {
        JsonObject d = tree(ok(get("/sessions/s1"))).getAsJsonObject();
        JsonObject a = d.getAsJsonObject("app");
        assertEquals("none", a.get("state").getAsString());
        assertFalse(a.get("available").getAsBoolean());
        assertEquals(false, a.get("own").getAsBoolean());
        withApp(null);
        a = tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("app");
        assertTrue(a.get("available").getAsBoolean());
    }

    @Test
    public void theAppRoutesWork() throws Exception {
        UiRunsTest.FakeStarter starter = withApp(folder.resolve("agent.jar"));
        assertEquals("none", tree(ok(get("/app"))).getAsJsonObject().get("state").getAsString());
        JsonArray p = tree(ok(get("/app/processes"))).getAsJsonArray();
        assertEquals(1, p.size());
        assertEquals(UiAppTest.LISTED, p.get(0).getAsJsonObject().get("pid").getAsLong());
        UiApi.Response r = postBody("/sessions/s1/app/start", "{}");
        assertEquals(202, r.status);
        assertEquals("{}", new String(r.body, StandardCharsets.UTF_8).replaceAll("\\s", ""));
        assertEquals(1, starter.count());
        assertEquals(409, postBody("/app/close", "{}").status);
        assertEquals("app: a request is in progress", errorOf(postBody("/app/close", "{}")));
        starter.last().end();
        long end = System.currentTimeMillis() + 10000;
        while ("working".equals(tree(ok(get("/app"))).getAsJsonObject().get("state").getAsString()) && System.currentTimeMillis() < end) {
            Thread.sleep(10);
        }
        assertEquals(202, postBody("/app/close", "{}").status);
        starter.last().end();
        long end2 = System.currentTimeMillis() + 10000;
        while ("working".equals(tree(ok(get("/app"))).getAsJsonObject().get("state").getAsString()) && System.currentTimeMillis() < end2) {
            Thread.sleep(10);
        }
        assertEquals(202, postBody("/app/disconnect", "{}").status);
        starter.last().end();
        assertEquals(405, api.handle("GET", BASE + "/app/close", null).status);
        assertEquals(405, postBody("/app", "{}").status);
        assertEquals(404, postBody("/app/kill", "{}").status);
        assertEquals(404, postBody("/sessions/nope/app/start", "{}").status);
    }

    @Test
    public void connectNamesAProcessOfTheList() throws Exception {
        UiRunsTest.FakeStarter starter = withApp(folder.resolve("agent.jar"));
        UiApi.Response r = postBody("/sessions/s1/app/connect", "{\"pid\":99999}");
        assertEquals(400, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertEquals("app: no Java process 99999 in the list", o.get("error").getAsString());
        assertEquals("pid", o.get("field").getAsString());
        assertEquals(400, postBody("/sessions/s1/app/connect", "{\"pid\":\"1\"}").status);
        assertEquals(400, postBody("/sessions/s1/app/connect", "{}").status);
        assertEquals(0, starter.count());
        assertEquals(202, postBody("/sessions/s1/app/connect", "{\"pid\":" + UiAppTest.LISTED + "}").status);
        starter.last().end();
    }

    @Test
    public void startWithABuildThatIsNotInTheListIs400() throws Exception {
        UiRunsTest.FakeStarter starter = withApp(folder.resolve("agent.jar"));
        UiApi.Response r = postBody("/sessions/s1/app/start", "{\"build\":\"../x\"}");
        assertEquals(400, r.status);
        assertEquals("build", tree(r).getAsJsonObject().get("field").getAsString());
        assertEquals(0, starter.count());
        assertEquals(400, postBody("/sessions/s1/app/start", "{\"build\":3}").status);
    }

    @Test
    public void skipRequestSetsAndClearsTheSkip() throws Exception {
        String url = BASE + "/sessions/s1/scenarios/a/skip";
        JsonObject o = tree(ok(api.handle("PUT", url, bytes("{\"skip\":true,\"reason\":\"why\"}")))).getAsJsonObject();
        assertTrue(o.get("skip").getAsBoolean());
        assertEquals("why", o.get("skipReason").getAsString());
        assertEquals("skipped the scenario", o.getAsJsonObject("undo").get("text").getAsString());
        assertFalse(tree(ok(api.handle("PUT", url, bytes("{\"skip\":false}")))).getAsJsonObject().get("skip").getAsBoolean());
        assertEquals(400, api.handle("PUT", url, bytes("{\"skip\":\"yes\"}")).status);
        assertEquals("skip", tree(api.handle("PUT", url, bytes("{}"))).getAsJsonObject().get("field").getAsString());
        assertEquals("reason", tree(api.handle("PUT", url, bytes("{\"skip\":true,\"reason\":1}"))).getAsJsonObject().get("field").getAsString());
        assertEquals(404, api.handle("PUT", BASE + "/sessions/s1/scenarios/zz/skip", bytes("{\"skip\":true}")).status);
        assertEquals(405, api.handle("POST", url, bytes("{}")).status);
    }

    @Test
    public void deleteRouteRemovesTheScenarioAndTheDetailNamesTheUndo() throws Exception {
        UiApi.Response r = api.handle("DELETE", BASE + "/sessions/s1/scenarios/a", null);
        JsonObject o = tree(ok(r)).getAsJsonObject();
        assertEquals("a", o.get("deleted").getAsString());
        assertFalse(o.get("suiteChanged").getAsBoolean());
        assertEquals("a.json", o.getAsJsonArray("files").get(0).getAsString());
        assertFalse(Files.exists(folder.resolve("scenarios/a.json")));
        JsonObject u = tree(ok(get("/sessions/s1"))).getAsJsonObject().getAsJsonObject("scenarioFilesUndo");
        assertEquals("delete", u.get("what").getAsString());
        assertEquals("a", u.get("key").getAsString());
        assertTrue(u.get("at").getAsLong() > 0);
        assertEquals(404, api.handle("DELETE", BASE + "/sessions/s1/scenarios/a", null).status);
    }

    @Test
    public void renameRouteMovesTheScenario() throws Exception {
        String url = BASE + "/sessions/s1/scenarios/" + enc("a b#c%") + "/rename";
        JsonObject o = tree(ok(api.handle("POST", url, bytes("{\"name\":\"n\"}")))).getAsJsonObject();
        assertEquals("n", o.get("key").getAsString());
        assertTrue(Files.exists(folder.resolve("scenarios/n.json")));
        assertFalse(Files.exists(folder.resolve("scenarios/a b#c%.json")));
        UiApi.Response clash = api.handle("POST", BASE + "/sessions/s1/scenarios/n/rename", bytes("{\"name\":\"A\"}"));
        assertEquals(409, clash.status);
        assertEquals("name", tree(clash).getAsJsonObject().get("field").getAsString());
        UiApi.Response bad = api.handle("POST", BASE + "/sessions/s1/scenarios/n/rename", bytes("{\"name\":3}"));
        assertEquals(400, bad.status);
        assertEquals("name", tree(bad).getAsJsonObject().get("field").getAsString());
        assertEquals(400, api.handle("POST", BASE + "/sessions/s1/scenarios/n/rename", bytes("{\"name\":\"a b\"}")).status);
        assertEquals(405, api.handle("GET", BASE + "/sessions/s1/scenarios/n/rename", null).status);
    }

    @Test
    public void duplicateRouteGives201() throws Exception {
        String url = BASE + "/sessions/s1/scenarios/a/duplicate";
        UiApi.Response r = api.handle("POST", url, bytes("{\"name\":\"a-copy\"}"));
        assertEquals(new String(r.body, StandardCharsets.UTF_8), 201, r.status);
        JsonObject o = tree(r).getAsJsonObject();
        assertEquals("a-copy", o.get("key").getAsString());
        assertFalse(o.get("suiteChanged").getAsBoolean());
        assertTrue(Files.exists(folder.resolve("scenarios/a-copy.json")));
        assertEquals(409, api.handle("POST", url, bytes("{\"name\":\"a-copy\"}")).status);
        assertEquals(404, api.handle("POST", BASE + "/sessions/s1/scenarios/zz/duplicate", bytes("{\"name\":\"q\"}")).status);
    }

    @Test
    public void undoRouteNamesTheKeyThatExistsAgain() throws Exception {
        String undoUrl = BASE + "/sessions/s1/scenario-files/undo";
        assertEquals(404, api.handle("POST", undoUrl, bytes("{}")).status);
        byte[] before = Files.readAllBytes(folder.resolve("scenarios/a.json"));
        ok(api.handle("DELETE", BASE + "/sessions/s1/scenarios/a", null));
        JsonObject o = tree(ok(api.handle("POST", undoUrl, bytes("{}")))).getAsJsonObject();
        assertEquals("a", o.get("key").getAsString());
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(folder.resolve("scenarios/a.json"))));
        assertNull(tree(ok(get("/sessions/s1"))).getAsJsonObject().get("scenarioFilesUndo"));
        assertEquals(201, api.handle("POST", BASE + "/sessions/s1/scenarios/a/duplicate", bytes("{\"name\":\"a2\"}")).status);
        o = tree(ok(api.handle("POST", undoUrl, bytes("{}")))).getAsJsonObject();
        assertNull(o.get("key"));
        assertFalse(Files.exists(folder.resolve("scenarios/a2.json")));
        assertEquals(405, api.handle("GET", undoUrl, null).status);
    }
}
