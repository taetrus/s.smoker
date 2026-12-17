package smoker.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * The route table of {@link UiApi} (PR 6): each route has a sample path and the methods that it takes. A method that the route
 * does not take gives 405 with the text of the method; a method that it takes does not give 405; an unknown path gives 404.
 * The session {@code s1} is not listed, so that no request changes a file or starts a process. The answers of all routes and
 * methods (status, content type and body) were the same before and after the route table (a dump, compared by hand; not a test).
 */
public class UiApiRoutesTest {

    private static final String BASE = "/api/v1";
    /** The methods of the walk: the methods of the API, other HTTP methods, a lower-case name and a word that is not a method. */
    private static final List<String> METHODS = Arrays.asList("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS", "get", "GET2");

    /** Route, sample path, the methods that the route takes. This is the API before the route table, written out by hand. */
    private static final String[][] ROUTES = {
            {"settings", "/settings", "GET PUT"},
            {"app", "/app", "GET"},
            {"appProcesses", "/app/processes", "GET"},
            {"appClose", "/app/close", "POST"},
            {"appDisconnect", "/app/disconnect", "POST"},
            {"appRestart", "/app/restart", "POST"},
            {"sessions", "/sessions", "GET POST"},
            {"session", "/sessions/s1", "GET PUT DELETE"},
            {"scenarios", "/sessions/s1/scenarios", "GET"},
            {"scenario", "/sessions/s1/scenarios/a", "GET PUT DELETE"},
            {"scenarioUndo", "/sessions/s1/scenarios/a/undo", "POST"},
            {"scenarioEdit", "/sessions/s1/scenarios/a/edit", "GET"},
            {"scenarioSkip", "/sessions/s1/scenarios/a/skip", "PUT"},
            {"scenarioRename", "/sessions/s1/scenarios/a/rename", "POST"},
            {"scenarioDuplicate", "/sessions/s1/scenarios/a/duplicate", "POST"},
            {"components", "/sessions/s1/scenarios/a/components", "GET"},
            {"scenarioStep", "/sessions/s1/scenarios/a/steps/s001", "GET"},
            {"scenarioFilesUndo", "/sessions/s1/scenario-files/undo", "POST"},
            {"builds", "/sessions/s1/builds", "GET"},
            {"appStart", "/sessions/s1/app/start", "POST"},
            {"appConnect", "/sessions/s1/app/connect", "POST"},
            {"names", "/sessions/s1/names", "GET"},
            {"patch", "/sessions/s1/names/patch", "GET"},
            {"baseline", "/sessions/s1/names/baseline", "POST"},
            {"baselineUndo", "/sessions/s1/names/baseline/undo", "POST"},
            {"record", "/sessions/s1/record", "GET POST"},
            {"recordEvents", "/sessions/s1/record/events", "GET"},
            {"recordStop", "/sessions/s1/record/stop", "POST"},
            {"recordCommands", "/sessions/s1/record/commands", "POST"},
            {"recordSave", "/sessions/s1/record/save", "POST"},
            {"runs", "/sessions/s1/runs", "GET POST"},
            {"run", "/sessions/s1/runs/r1", "GET"},
            {"runStop", "/sessions/s1/runs/r1/stop", "POST"},
            {"runEvents", "/sessions/s1/runs/r1/events", "GET"},
            {"runScenario", "/sessions/s1/runs/r1/scenarios/a", "GET"},
            {"runStep", "/sessions/s1/runs/r1/scenarios/a/steps/s001", "GET"},
            {"file", "/sessions/s1/runs/r1/files/d/x.png", "GET"},
            {"approve", "/sessions/s1/runs/r1/scenarios/a/approve", "POST"},
            {"ignore", "/sessions/s1/runs/r1/scenarios/a/ignore", "POST"},
    };

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private UiApi api;

    @Before
    public void setUp() throws Exception {
        Path home = tmp.getRoot().toPath().toAbsolutePath().normalize().resolve("home");
        SessionList list = new SessionList(home);
        api = new UiApi(list, Paths.get("cli.jar").toAbsolutePath(), null, new UiRuns(list, null, UiRunsTest.REFUSE, home), new SessionUndo(home));
    }

    @Test
    public void theTableHasEachRouteWithItsMethods() {
        Map<String, Set<String>> expected = new TreeMap<String, Set<String>>();
        for (String[] r : ROUTES) expected.put(r[0], new TreeSet<String>(Arrays.asList(r[2].split(" "))));
        Map<String, Set<String>> actual = new TreeMap<String, Set<String>>();
        for (Map.Entry<String, Set<String>> e : api.routes().entrySet()) actual.put(e.getKey(), new TreeSet<String>(e.getValue()));
        assertEquals(expected, actual);
    }

    /**
     * The methods come from the list of this test, not from the table under test. An allowed method is checked only for
     * "not 405" and "not 404": {@code UiApiTest} covers the answer of each handler.
     */
    @Test
    public void aMethodThatTheRouteDoesNotTakeIs405AndEachOtherIsNot() {
        for (String[] r : ROUTES) {
            Set<String> allowed = new HashSet<String>(Arrays.asList(r[2].split(" ")));
            for (String m : METHODS) {
                UiApi.Response res = api.handle(m, BASE + r[1], null);
                String what = m + " " + r[1];
                if (allowed.contains(m)) {
                    assertNotEquals(what, 405, res.status);
                    assertNotEquals(what, error("ui: no such path"), body(res));
                } else {
                    assertEquals(what, 405, res.status);
                    assertEquals(what, error("ui: the method is not allowed: " + m), body(res));
                    assertEquals(what, "application/json; charset=utf-8", res.contentType);
                    assertEquals(what, null, res.fileName);
                }
            }
        }
    }

    @Test
    public void anUnknownPathIs404ForEachMethod() {
        String[] paths = {"/nothing", "/settings/x", "/app/x", "/app/close/x", "/sessions/s1/x", "/sessions/s1/scenarios/a/x",
            "/sessions/s1/scenario-files", "/sessions/s1/names/x", "/sessions/s1/record/x", "/sessions/s1/runs/r1/x",
            "/sessions/s1/runs/r1/files/d", "/sessions/s1/app/x", "/sessions/s1/builds/x"};
        Map<String, String> other = new LinkedHashMap<String, String>();
        other.put("/api/v2/sessions", "prefix");
        other.put("/api", "short");
        other.put("/api/v1", "no route");
        other.put("/api/v1/sessions/", "empty part");
        for (String m : METHODS) {
            for (String p : paths) {
                UiApi.Response res = api.handle(m, BASE + p, null);
                assertEquals(m + " " + p, 404, res.status);
                assertEquals(m + " " + p, error("ui: no such path"), body(res));
            }
            for (Map.Entry<String, String> e : other.entrySet()) {
                UiApi.Response res = api.handle(m, e.getKey(), null);
                assertEquals(m + " " + e.getValue(), 404, res.status);
                assertEquals(m + " " + e.getValue(), error("ui: no such path"), body(res));
            }
        }
    }

    /** The body as JSON: the API writes it with line breaks. */
    private static JsonElement body(UiApi.Response r) {
        return Json.parse(new String(r.body, StandardCharsets.UTF_8));
    }

    private static JsonElement error(String text) {
        JsonObject o = new JsonObject();
        o.addProperty("error", text);
        return o;
    }
}
