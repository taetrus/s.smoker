package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The API of the web UI (WP-10, R-52, R-53): a method, the raw path and a body give a response. This class has no
 * HTTP code. The only processes that it starts are the children of {@link UiRuns} (WP-11) and {@link UiRecord}
 * (WP-13). It has no state of its own, and {@link SessionList}, {@link UiRuns} and {@link UiRecord} are synchronized,
 * so the HTTP server can call {@link #handle} from more than one thread.
 *
 * <p>A decoded part of the path is only data. It is never resolved as a path here. The screenshot check is in
 * {@link RunFiles#screenshot}.
 */
final class UiApi {

    private static final String JSON = "application/json; charset=utf-8";
    private static final String PREFIX = "/api/v1";
    /** The stream of a run reads the files each 500 ms, the stream of a recording each 100 ms (spec section 8.3). */
    static final long RUN_PERIOD_MS = 500;
    static final long RECORD_PERIOD_MS = 100;

    /** One response. A {@code fileName} that is not null makes the browser download the body. */
    static final class Response {
        final int status;
        final String contentType;
        final byte[] body;
        final String fileName;
        /** Not null for an event stream: the server keeps the connection open and {@link UiStreams} writes to it. */
        final UiStreams.Source stream;

        Response(int status, String contentType, byte[] body, String fileName) {
            this(status, contentType, body, fileName, null);
        }

        /** An event stream (WP-11, R-55). */
        Response(UiStreams.Source stream) {
            this(200, "text/event-stream", null, null, stream);
        }

        private Response(int status, String contentType, byte[] body, String fileName, UiStreams.Source stream) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
            this.fileName = fileName;
            this.stream = stream;
        }
    }

    /** One lock for POST, PUT and DELETE: a change reads, edits and writes the files of a session. Reads need none. */
    private final Object changes = new Object();
    /** The lock {@code changes}, for a test that holds it. */
    Object changesLock() {
        return changes;
    }

    private final SessionList list;
    private final Path cliJar;
    private final Path agentJar;
    private final UiRuns runs;
    private final UiRecord record;
    private final UiApp app;
    /** The longest wait for the answer to a command (spec section 8.4). Tests set a shorter time. */
    volatile long commandTimeoutMs = 2000;
    private final SessionUndo undo;
    /** The user settings of the home folder (WP-16), or null in a test: the theme is then {@code system} and a write fails. */
    private final UiSettings settings;

    /** A server without settings: for the tests. */
    UiApi(SessionList list, Path cliJar, Path agentJar, UiRuns runs, SessionUndo undo) {
        this(list, cliJar, agentJar, runs, undo, null);
    }

    /** The theme for the page: {@code system}, {@code dark} or {@code light}. */
    String theme() {
        return settings == null ? "system" : settings.theme();
    }

    /** The recordings are those of {@code runs} ({@link UiRuns#recordCheck}); without them, a server that starts no recording. */
    UiApi(SessionList list, Path cliJar, Path agentJar, UiRuns runs, SessionUndo undo, UiSettings settings) {
        this.settings = settings;
        this.list = list;
        this.cliJar = cliJar;
        this.agentJar = agentJar;
        this.runs = runs;
        this.undo = undo;
        if (runs.record() == null) runs.recordCheck(new UiRecord(list, agentJar, NO_RECORDING, runs));
        this.record = runs.record();
        if (runs.app() == null) runs.appCheck(new UiApp(runs.home(), agentJar, NO_RECORDING, null, list));
        this.app = runs.app();
        routeTable();
    }

    /** The starter of a server that was made without recordings: a start fails (status 500). */
    private static final UiRuns.Starter NO_RECORDING = new UiRuns.Starter() {
        @Override
        public Process start(List<String> command, Path output) throws IOException {
            throw new IOException("this server starts no recording");
        }
    };

    /** As {@link #handle(String, String, String, byte[])} without a query. */
    Response handle(String method, String rawPath, byte[] body) {
        return handle(method, rawPath, null, body);
    }

    /**
     * @param rawPath the path of the request as it came, still percent-encoded, without the query
     * @param rawQuery the query of the request as it came, still percent-encoded, or null
     * @param body the body of the request, or null
     */
    Response handle(String method, String rawPath, String rawQuery, byte[] body) {
        try {
            return dispatch(method, rawPath, rawQuery, body);
        } catch (SessionData.NotFound e) {
            return error(404, e.getMessage(), "ui: not found");
        } catch (UiRuns.Refused e) {
            return error(409, e.getMessage(), "run: refused");
        } catch (SessionWrite.Refused e) {
            if (e.field == null) return error(409, e.getMessage(), "write: refused");
            JsonObject o = new JsonObject();
            o.addProperty("error", e.getMessage());
            o.addProperty("field", e.field);
            return json(409, o);
        } catch (UiRecord.Invalid e) {
            JsonObject o = new JsonObject();
            o.addProperty("error", e.getMessage());
            o.addProperty("field", e.field);
            return json(400, o);
        } catch (SessionIgnore.Invalid e) {
            JsonObject o = new JsonObject();
            o.addProperty("error", e.getMessage());
            o.addProperty("field", e.field);
            return json(400, o);
        } catch (UiRecord.NoAnswer e) {
            return error(504, e.getMessage(), "record: the application did not answer");
        } catch (UiRecord.Damaged e) {
            System.err.println("ui: " + e.getMessage() + ": " + e.getCause());
            return error(500, e.getMessage(), "record: the draft is damaged");
        } catch (UiRuns.StartFailed e) {
            System.err.println(e.getMessage());
            return error(500, e.getMessage(), "run: the child process did not start");
        } catch (SessionScenarioEdit.Invalid e) {
            JsonObject o = new JsonObject();
            o.addProperty("error", e.getMessage());
            o.add("fields", Json.parse(Json.toString(e.fields)));
            return json(400, o);
        } catch (IllegalArgumentException e) {
            return error(400, e.getMessage(), "ui: bad request");
        } catch (SessionList.ReadError e) {
            System.err.println("ui: " + e.getMessage() + ": " + e.getCause());
            return error(500, e.getMessage(), "ui: the session list cannot be read");
        } catch (IOException e) {
            return internal(e);
        } catch (RuntimeException e) {
            return internal(e);
        }
    }

    private static Response internal(Exception e) {
        e.printStackTrace();
        String text = e.getClass().getName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        return error(500, text, text);
    }

    private static Response error(int status, String message, String fallback) {
        JsonObject o = new JsonObject();
        o.addProperty("error", message == null || message.isEmpty() ? fallback : message);
        return json(status, o);
    }

    private static Response json(int status, Object value) {
        return new Response(status, JSON, Json.toString(value).getBytes(StandardCharsets.UTF_8), null);
    }

    /** One handler of a route and a method: the decoded parts after {@code /api/v1}, the raw query and the body. */
    private interface Handler {
        Response handle(List<String> r, String rawQuery, byte[] body) throws IOException;
    }

    /** A {@code GET} handler of a route below {@code /sessions/{id}}: it gets the session file of the listed session. */
    private interface SessionGet {
        Response handle(SessionFile s, List<String> r, String rawQuery) throws IOException;
    }

    /**
     * The route table: for each route of {@link #routeOf}, its methods and their handlers. A route with another method gives 405,
     * before the body or the session is read.
     */
    private final Map<String, Map<String, Handler>> routes = new LinkedHashMap<String, Map<String, Handler>>();

    /** Fills the route table: one line for each route and method. The constructor calls it. */
    private void routeTable() {
        route("settings", "GET", (r, q, body) -> settingsJson());
        route("settings", "PUT", (r, q, body) -> putSettings(body));
        route("app", "GET", (r, q, body) -> json(200, app.state(null)));
        route("appProcesses", "GET", (r, q, body) -> appProcesses());
        for (String a : new String[] {"appClose", "appDisconnect", "appRestart", "appStart", "appConnect"}) {
            route(a, "POST", (r, q, body) -> appRequest(a, r, body));
        }
        route("sessions", "GET", (r, q, body) -> listSessions());
        route("sessions", "POST", (r, q, body) -> createSession(body));
        route("session", "GET", (r, q, body) -> json(200, sessionDetail(entry(r.get(1)))));
        route("session", "PUT", (r, q, body) -> changeSession(r, body));
        route("session", "DELETE", (r, q, body) -> deleteSession(r));
        route("runs", "POST", (r, q, body) -> startRun(r, body));
        route("runStop", "POST", (r, q, body) -> stopRun(r, body));
        route("record", "POST", (r, q, body) -> startRecord(r, body));
        route("recordStop", "POST", (r, q, body) -> stopRecord(r, body));
        route("recordCommands", "POST", (r, q, body) -> recordCommand(r, body));
        route("recordSave", "POST", (r, q, body) -> saveRecord(r, body));
        route("approve", "POST", (r, q, body) -> approve(r, body));
        route("ignore", "POST", (r, q, body) -> ignore(r, body));
        route("baseline", "POST", (r, q, body) -> baseline(r, body));
        route("baselineUndo", "POST", (r, q, body) -> baselineUndo(r, body));
        route("scenarioUndo", "POST", (r, q, body) -> scenarioUndo(r, body));
        route("scenario", "PUT", (r, q, body) -> saveScenario(r, body));
        route("scenarioSkip", "PUT", (r, q, body) -> skipScenario(r, body));
        route("scenario", "DELETE", (r, q, body) -> deleteScenario(r));
        route("scenarioRename", "POST", (r, q, body) -> renameScenario(r, body));
        route("scenarioDuplicate", "POST", (r, q, body) -> duplicateScenario(r, body));
        route("scenarioFilesUndo", "POST", (r, q, body) -> scenarioFilesUndo(r, body));
        get("builds", (s, r, q) -> json(200, SessionBuild.list(s)));
        get("scenarios", (s, r, q) -> json(200, ScenarioViews.scenarios(s)));
        get("scenario", (s, r, q) -> json(200, scenarioData(s, r.get(1), r.get(3))));
        get("scenarioStep", (s, r, q) -> json(200, ScenarioViews.scenarioStep(s, r.get(3), r.get(5))));
        get("scenarioEdit", (s, r, q) -> json(200, SessionScenarioEdit.load(s, r.get(3), runs)));
        get("components", (s, r, q) -> json(200, SessionScenarioEdit.components(s, r.get(3), queryValue(q, "before"), runs)));
        get("names", (s, r, q) -> json(200, namesData(s, r.get(1))));
        get("patch", (s, r, q) -> new Response(200, "text/plain; charset=utf-8",
                ScenarioViews.namesPatch(s).getBytes(StandardCharsets.UTF_8), "names.patch"));
        get("record", (s, r, q) -> json(200, recordState(s)));
        get("recordEvents", (s, r, q) -> {
            recordState(s);
            return new Response(recordEvents(s));
        });
        get("runs", (s, r, q) -> json(200, RunViews.runs(s, runs)));
        get("run", (s, r, q) -> json(200, RunViews.run(s, r.get(3), runs)));
        get("runEvents", (s, r, q) -> new Response(events(s, r.get(3))));
        get("runScenario", (s, r, q) -> json(200, RunViews.runScenario(s, r.get(3), r.get(5), runs)));
        get("runStep", (s, r, q) -> {
            String prefix = PREFIX + "/sessions/" + encode(r.get(1)) + "/runs/" + encode(r.get(3));
            return json(200, RunViews.runStep(s, r.get(3), r.get(5), r.get(7), prefix, runs));
        });
        get("file", (s, r, q) -> {
            Path png = RunFiles.screenshot(s, r.get(3), r.get(5), r.get(6));
            return new Response(200, "image/png", Files.readAllBytes(png), null);
        });
    }

    private void route(String route, String method, Handler h) {
        Map<String, Handler> methods = routes.get(route);
        if (methods == null) {
            methods = new LinkedHashMap<String, Handler>();
            routes.put(route, methods);
        }
        methods.put(method, h);
    }

    private void get(String route, SessionGet h) {
        route(route, "GET", (r, q, body) -> h.handle(session(r.get(1)), r, q));
    }

    /** The routes of the table and their methods: for the tests. */
    Map<String, java.util.Set<String>> routes() {
        Map<String, java.util.Set<String>> out = new LinkedHashMap<String, java.util.Set<String>>();
        for (Map.Entry<String, Map<String, Handler>> e : routes.entrySet()) out.put(e.getKey(), e.getValue().keySet());
        return out;
    }

    private Response dispatch(String method, String rawPath, String rawQuery, byte[] body) throws IOException {
        List<String> parts = parts(rawPath);
        if (parts == null || parts.size() < 3 || !"api".equals(parts.get(0)) || !"v1".equals(parts.get(1))) {
            return error(404, "ui: no such path", "");
        }
        List<String> r = parts.subList(2, parts.size());
        String route = routeOf(r);
        if (route == null) return error(404, "ui: no such path", "");
        Handler h = routes.get(route).get(method);
        if (h == null) return notAllowed(method);
        return h.handle(r, rawQuery, body);
    }

    /** {@code POST /api/v1/sessions}: makes or adds a session. */
    private Response createSession(byte[] body) throws IOException {
        JsonObject o = object(body);
        synchronized (changes) {
            return json(201, SessionData.summary(SessionEdit.create(list, o), runs));
        }
    }

    /** {@code PUT /api/v1/sessions/{id}}: changes the fields of a session. */
    private Response changeSession(List<String> r, byte[] body) throws IOException {
        SessionList.Entry e = entry(r.get(1));
        JsonObject o = object(body);
        synchronized (changes) {
            // The suite file is a file of the session (F-50). The folder only: a damaged session.json stays a 400 of the change.
            Path folder = Paths.get(e.path).toAbsolutePath().normalize();   // as SessionFile.read
            SessionWrite.noRun(folder, runs, "session");
            SessionWrite.noRecording(folder, runs, "session");
            SessionEdit.change(e, o);
            return json(200, sessionDetail(e));
        }
    }

    /** {@code DELETE /api/v1/sessions/{id}}: removes the session from the list. */
    private Response deleteSession(List<String> r) throws IOException {
        synchronized (changes) {
            if (!list.remove(r.get(1))) throw new SessionData.NotFound("session: no session with the id " + r.get(1));
            undo.forget(r.get(1));
        }
        return new Response(204, JSON, new byte[0], null);
    }

    /** {@code POST .../runs}: starts a run. */
    private Response startRun(List<String> r, byte[] body) throws IOException {
        JsonObject req = object(body);
        String build = buildName(req);
        List<String> only = onlyKeys(req);
        SessionList.Entry e = entry(r.get(1));
        // A start waits for a write request: a write checks "no run" and writes under this lock (WP-12).
        // It waits for the start of a recording too: both check "one application at a time" (WP-13).
        synchronized (changes) {
            return json(201, idOf(runs.start(e, build, only)));
        }
    }

    /** {@code POST .../runs/{runId}/stop}: asks a run to stop. */
    private Response stopRun(List<String> r, byte[] body) throws IOException {
        object(body);
        // The stop needs only the folder: a run of a session with a damaged session.json blocks each start.
        SessionList.Entry e = entry(r.get(1));
        Path runsFolder;
        try {
            runsFolder = SessionFile.runs(Paths.get(e.path).toAbsolutePath().normalize());
        } catch (InvalidPathException ex) {
            throw new SessionData.NotFound("session: the path of the session is not a path");
        }
        String runId = r.get(3);
        if (!SessionRuns.isRunId(runId) || !SessionRuns.isPlainDirectory(runsFolder.resolve(runId))) {
            throw new SessionData.NotFound("run: no run with the id " + runId);
        }
        runs.stop(runsFolder, runId);
        return json(202, new JsonObject());
    }

    /** {@code POST .../record/stop}. */
    private Response stopRecord(List<String> r, byte[] body) throws IOException {
        object(body);
        record.stop(session(r.get(1)));
        return json(202, new JsonObject());
    }

    /** {@code POST .../record/save}. */
    private Response saveRecord(List<String> r, byte[] body) throws IOException {
        object(body);
        return json(200, record.save(session(r.get(1)), r.get(1), undo, changes));
    }

    /** {@code GET /api/v1/app/processes}: the Java processes that {@code app connect} can take (WP-15). */
    private Response appProcesses() throws IOException {
        JsonArray out = new JsonArray();
        for (Attach.Vm v : app.processes()) {
            JsonObject o = new JsonObject();
            o.addProperty("pid", v.pid);
            o.addProperty("name", v.name);
            out.add(o);
        }
        return json(200, out);
    }

    /**
     * The requests of the running application (WP-15, R-84). A start or a connect names a build by a name of the list and a
     * process by a process id of the present list; each other request has no data. Each {@code POST} gives 202 and an empty object.
     */
    private Response appRequest(String route, List<String> r, byte[] body) throws IOException {
        JsonObject o = object(body);
        if (route.equals("appClose")) {
            app.close();
        } else if (route.equals("appDisconnect")) {
            app.disconnect();
        } else if (route.equals("appRestart")) {
            app.restart();
        } else {
            String build = buildName(o);
            SessionList.Entry e = entry(r.get(1));
            Path folder = Paths.get(e.path).toAbsolutePath().normalize();
            Path buildPath = UiRuns.buildOf("app", e, build);
            if (route.equals("appStart")) {
                app.start(folder, buildPath);
            } else {
                app.connect(folder, pidOf(o), buildPath);
            }
        }
        return json(202, new JsonObject());
    }

    private static long pidOf(JsonObject o) throws UiRecord.Invalid {
        JsonElement v = o.get("pid");
        if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
            try {
                java.math.BigDecimal d = v.getAsBigDecimal();
                if (d.signum() > 0 && d.stripTrailingZeros().scale() <= 0) return d.longValueExact();
            } catch (ArithmeticException | NumberFormatException e) {
                // not a process id
            }
        }
        throw new UiRecord.Invalid("app: pid must be a whole number", "pid");
    }

    /** {@code PUT /api/v1/settings}: {@code {"theme":"system|dark|light"}} (WP-16, R-67). {@code GET} is {@link #settingsJson}. */
    private Response putSettings(byte[] body) throws IOException {
        JsonObject o = object(body);
        JsonElement t = o.get("theme");
        String theme = t != null && t.isJsonPrimitive() && t.getAsJsonPrimitive().isString() ? t.getAsString() : null;
        if (!"system".equals(theme) && !"dark".equals(theme) && !"light".equals(theme)) {
            JsonObject e = new JsonObject();
            e.addProperty("error", "settings: the theme must be system, dark or light");
            e.addProperty("field", "theme");
            return json(400, e);
        }
        if (settings == null) throw new IOException("this server has no settings");
        settings.setTheme(theme);
        return settingsJson();
    }

    private Response settingsJson() {
        JsonObject o = new JsonObject();
        o.addProperty("theme", theme());
        return json(200, o);
    }

    /** The name of the route that the parts after {@code /api/v1} match, or null. */
    private static String routeOf(List<String> r) {
        int n = r.size();
        if (n == 1 && "settings".equals(r.get(0))) return "settings";
        if (n == 1 && "app".equals(r.get(0))) return "app";
        if (n == 2 && "app".equals(r.get(0))) {
            String x = r.get(1);
            if (x.equals("processes")) return "appProcesses";
            if (x.equals("close")) return "appClose";
            if (x.equals("disconnect")) return "appDisconnect";
            if (x.equals("restart")) return "appRestart";
            return null;
        }
        if (n == 0 || !"sessions".equals(r.get(0))) return null;
        if (n == 1) return "sessions";
        if (n == 2) return "session";
        String sub = r.get(2);
        if (sub.equals("scenarios")) {
            if (n == 3) return "scenarios";
            if (n == 4) return "scenario";
            if (n == 5 && r.get(4).equals("undo")) return "scenarioUndo";
            if (n == 5 && r.get(4).equals("edit")) return "scenarioEdit";
            if (n == 5 && r.get(4).equals("skip")) return "scenarioSkip";
            if (n == 5 && r.get(4).equals("rename")) return "scenarioRename";
            if (n == 5 && r.get(4).equals("duplicate")) return "scenarioDuplicate";
            if (n == 5 && r.get(4).equals("components")) return "components";
            if (n == 6 && r.get(4).equals("steps")) return "scenarioStep";
        } else if (sub.equals("scenario-files")) {
            if (n == 4 && r.get(3).equals("undo")) return "scenarioFilesUndo";
        } else if (sub.equals("builds")) {
            if (n == 3) return "builds";
        } else if (sub.equals("app")) {
            if (n == 4 && r.get(3).equals("start")) return "appStart";
            if (n == 4 && r.get(3).equals("connect")) return "appConnect";
        } else if (sub.equals("names")) {
            if (n == 3) return "names";
            if (n == 4 && r.get(3).equals("patch")) return "patch";
            if (n == 4 && r.get(3).equals("baseline")) return "baseline";
            if (n == 5 && r.get(3).equals("baseline") && r.get(4).equals("undo")) return "baselineUndo";
        } else if (sub.equals("record")) {
            if (n == 3) return "record";
            if (n == 4 && r.get(3).equals("events")) return "recordEvents";
            if (n == 4 && r.get(3).equals("stop")) return "recordStop";
            if (n == 4 && r.get(3).equals("commands")) return "recordCommands";
            if (n == 4 && r.get(3).equals("save")) return "recordSave";
        } else if (sub.equals("runs")) {
            if (n == 3) return "runs";
            if (n == 4) return "run";
            if (n == 5 && r.get(4).equals("stop")) return "runStop";
            if (n == 5 && r.get(4).equals("events")) return "runEvents";
            if (n == 6 && r.get(4).equals("scenarios")) return "runScenario";
            if (n == 8 && r.get(4).equals("scenarios") && r.get(6).equals("steps")) return "runStep";
            if (n == 7 && r.get(4).equals("files")) return "file";
            if (n == 7 && r.get(4).equals("scenarios") && r.get(6).equals("approve")) return "approve";
            if (n == 7 && r.get(4).equals("scenarios") && r.get(6).equals("ignore")) return "ignore";
        }
        return null;
    }

    /** {@code POST .../runs/{runId}/scenarios/{key}/approve}, body {@code {}} or {@code {"steps":["s003"]}} (WP-12, R-59). */
    private Response approve(List<String> r, byte[] body) throws IOException {
        JsonObject o = object(body);
        List<String> steps = null;
        if (o.has("steps")) {
            JsonElement e = o.get("steps");
            if (!e.isJsonArray()) throw new IllegalArgumentException("approve: steps must be a list of step ids");
            steps = new ArrayList<String>();
            for (JsonElement x : e.getAsJsonArray()) {
                if (!x.isJsonPrimitive() || !x.getAsJsonPrimitive().isString()) {
                    throw new IllegalArgumentException("approve: steps must be a list of step ids");
                }
                steps.add(x.getAsString());
            }
        }
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            Approve.Result res = SessionApprove.approve(s, r.get(1), r.get(3), r.get(5), steps, undo, runs);
            JsonObject out = new JsonObject();
            out.add("approved", strings(res.approved));
            JsonArray changed = new JsonArray();
            for (Map.Entry<String, Integer> c : res.changed.entrySet()) {
                JsonObject one = new JsonObject();
                one.addProperty("step", c.getKey());
                one.addProperty("components", c.getValue());
                changed.add(one);
            }
            out.add("changed", changed);
            out.add("warnings", strings(res.warnings));
            return json(200, out);
        }
    }

    /** {@code POST .../runs/{runId}/scenarios/{key}/ignore}, body {@code {"path":"…","attribute":"text"}} (F-35, R-79). */
    private Response ignore(List<String> r, byte[] body) throws IOException {
        JsonObject o = object(body);
        String path = ignoreText(o, "path");
        String attribute = ignoreText(o, "attribute");
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            SessionIgnore.Result res = SessionIgnore.add(s, r.get(1), r.get(3), r.get(5), path, attribute, undo, runs);
            JsonObject out = new JsonObject();
            out.addProperty("added", res.added);
            out.addProperty("path", res.path);
            out.addProperty("attribute", res.attribute);
            return json(200, out);
        }
    }

    private static String ignoreText(JsonObject o, String name) {
        JsonElement e = o.get(name);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            throw new SessionIgnore.Invalid("ignore: " + name + " must be a text", name);
        }
        return e.getAsString();
    }

    private ApiReplies.ScenarioDetail scenarioData(SessionFile s, String id, String key) {
        return ScenarioViews.scenario(s, key, undoInfo(s, undo.info(id, SessionUndo.scenarioSlot(key), SessionUndo.scenarioFiles(s, key))));
    }

    private ApiReplies.Names namesData(SessionFile s, String id) {
        ApiReplies.Names n = ScenarioViews.names(s, undoInfo(s, undo.info(id, SessionUndo.BASELINE, SessionUndo.baselineFiles(s))));
        if (runs.sessionRecording(s.folder)) {
            n.canWrite = false;
            n.reason = SessionWrite.recordingText("names");
        }
        return n;
    }

    /** The undo line says that a recording of the session is in progress (WP-13, spec section 8.7). */
    private SessionUndo.Info undoInfo(SessionFile s, SessionUndo.Info info) {
        if (info != null && runs.sessionRecording(s.folder)) {
            info.can = false;
            info.reason = SessionWrite.recordingText("undo");
        }
        return info;
    }

    // ---- recording (WP-13, R-63, R-66) ----

    /** {@code POST .../record}, body {@code {"scenario":"<key>"}} or {@code {"newScenario":"<name>"}} (spec section 8.1). */
    private Response startRecord(List<String> r, byte[] body) throws IOException {
        JsonObject o = object(body);
        String scenario = text(o, "scenario");
        String newName = text(o, "newScenario");
        if ((scenario == null) == (newName == null)) {
            throw new IllegalArgumentException("record: give scenario or newScenario as a text");
        }
        String build = buildName(o);
        SessionList.Entry e = entry(r.get(1));
        // A start waits for a write request and for the start of a run: both check under this lock (spec section 8.6).
        synchronized (changes) {
            JsonObject out = new JsonObject();
            out.addProperty("key", record.start(e, scenario, newName, build));
            return json(201, out);
        }
    }

    /** {@code POST .../record/commands} (spec section 8.4). It holds no lock {@code changes}. */
    private Response recordCommand(List<String> r, byte[] body) throws IOException {
        JsonObject o = object(body);
        UiRecord.Answer a = record.command(session(r.get(1)), o, commandTimeoutMs);
        JsonObject out = new JsonObject();
        if (a.ok) {
            out.addProperty("ok", true);
            if (a.data != null) out.add("data", a.data);
            return json(200, out);
        }
        out.addProperty("error", a.error == null || a.error.isEmpty() ? "record: the command was refused" : a.error);
        if (a.field != null) out.addProperty("field", a.field);
        return json(409, out);
    }

    /** The field {@code build} of a start request: a text, or null for the default. @throws UiRecord.Invalid for another type */
    private static String buildName(JsonObject o) throws UiRecord.Invalid {
        JsonElement v = o.get("build");
        if (v == null || v.isJsonNull()) return null;
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) {
            throw new UiRecord.Invalid("ui: build must be a text", "build");
        }
        return v.getAsString();
    }

    /** The field {@code only} of a run request: an array of texts, or null when absent. @throws UiRecord.Invalid for another type */
    private static List<String> onlyKeys(JsonObject o) throws UiRecord.Invalid {
        JsonElement v = o.get("only");
        if (v == null || v.isJsonNull()) return null;
        if (!v.isJsonArray()) throw new UiRecord.Invalid("run: only must be an array of texts", "only");
        List<String> out = new ArrayList<String>();
        for (JsonElement x : v.getAsJsonArray()) {
            if (!x.isJsonPrimitive() || !x.getAsJsonPrimitive().isString()) {
                throw new UiRecord.Invalid("run: only must be an array of texts", "only");
            }
            out.add(x.getAsString());
        }
        return out;
    }

    /** A text member, or null when it is absent. @throws IllegalArgumentException for a member that is not a text */
    private static String text(JsonObject o, String name) {
        JsonElement v = o.get(name);
        if (v == null || v.isJsonNull()) return null;
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("record: " + name + " must be a text");
        }
        return v.getAsString();
    }

    /** The state of the recording of a session (spec section 8.2). @throws SessionData.NotFound without a recording */
    private SessionRecord.State recordState(SessionFile s) throws IOException {
        SessionRecord.State st = SessionRecord.read(s, record.childKey(s.folder), record.childAlive(s.folder), System.currentTimeMillis());
        if (st == null) throw new SessionData.NotFound("record: the session has no recording");
        return st;
    }

    /**
     * The live state of a recording for an event stream: read each 100 ms, only the new bytes of {@code events.jsonl}.
     * A read error (a file that Windows locks for one moment) keeps the last state. A child that ends before it wrote
     * {@code record.json} keeps its key, so the last state is {@code ended} with the log.
     */
    private UiStreams.Source recordEvents(final SessionFile s) {
        final SessionRecord.Tail tail = new SessionRecord.Tail(RecordSession.folder(s));
        return new UiStreams.Source() {
            private String last;
            private String key;

            @Override
            public String state() throws IOException {
                try {
                    String childKey = record.childKey(s.folder);
                    if (childKey != null) key = childKey;
                    SessionRecord.State st = tail.state(key, childKey != null, System.currentTimeMillis());
                    if (st != null) last = Json.toString(st);
                } catch (IOException e) {
                    if (last == null) throw e;
                }
                if (last == null) throw new SessionData.NotFound("record: the session has no recording");
                return last;
            }

            @Override
            public boolean running() {
                return record.inProgress(s.folder);
            }

            @Override
            public long periodMs() {
                return RECORD_PERIOD_MS;
            }
        };
    }

    /** {@code POST .../names/baseline}: writes the lint baseline of the session (WP-12, R-61). */
    private Response baseline(List<String> r, byte[] body) throws IOException {
        object(body);
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            SessionBaseline.write(s, r.get(1), undo, runs);
            return json(200, namesData(s, r.get(1)));
        }
    }

    /** {@code POST .../names/baseline/undo}: takes back the last write of the baseline (WP-12, R-62). */
    private Response baselineUndo(List<String> r, byte[] body) throws IOException {
        object(body);
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            SessionWrite.noRun(s, runs, "undo");
            SessionWrite.noRecording(s, runs, "undo");
            undo.undo(r.get(1), SessionUndo.BASELINE, SessionUndo.baselineFiles(s));
            return json(200, namesData(s, r.get(1)));
        }
    }

    /** {@code POST .../scenarios/{key}/undo}: takes back the last change of a scenario (WP-12, R-62). */
    private Response scenarioUndo(List<String> r, byte[] body) throws IOException {
        object(body);
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            String key = r.get(3);
            if (ScenarioViews.keyedFiles(s).get(key) == null) throw new SessionData.NotFound("scenario: no scenario " + key);
            SessionWrite.noRun(s, runs, "undo");
            SessionWrite.noRecording(s, runs, "undo");
            undo.undo(r.get(1), SessionUndo.scenarioSlot(key), SessionUndo.scenarioFiles(s, key));
            return json(200, scenarioData(s, r.get(1), key));
        }
    }

    /** The session detail with the undo state of the scenario files (F-38, spec section 9.4). */
    private ApiReplies.SessionDetail sessionDetail(SessionList.Entry e) throws IOException {
        ApiReplies.SessionDetail d = SessionData.detail(e, cliJar, agentJar, runs);
        if (d.session == null) return d;
        try {
            SessionFile s = SessionFile.read(Paths.get(e.path).toAbsolutePath().normalize());
            d.scenarioFilesUndo = SessionScenarioFiles.undoState(s, e.id, undo);
        } catch (IOException | RuntimeException ex) {
            // a session file that cannot be read has no undo state
        }
        return d;
    }

    /** {@code DELETE .../scenarios/{key}}: deletes the files of a scenario and its file entry of the suite (F-38, R-92). */
    private Response deleteScenario(List<String> r) throws IOException {
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            SessionScenarioFiles.Result res = SessionScenarioFiles.delete(s, r.get(1), r.get(3), undo, runs);
            JsonObject o = new JsonObject();
            o.addProperty("deleted", res.key);
            o.add("files", Json.parse(Json.toString(res.files)));
            o.addProperty("suiteChanged", res.suiteChanged);
            return json(200, o);
        }
    }

    /** {@code POST .../scenarios/{key}/rename}, body {@code {"name":"…"}} (F-38, R-92). */
    private Response renameScenario(List<String> r, byte[] body) throws IOException {
        String name = newName(object(body), "rename");
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            return json(200, SessionScenarioFiles.rename(s, r.get(1), r.get(3), name, undo, runs));
        }
    }

    /** {@code POST .../scenarios/{key}/duplicate}, body {@code {"name":"…"}} (F-38, R-92). */
    private Response duplicateScenario(List<String> r, byte[] body) throws IOException {
        String name = newName(object(body), "duplicate");
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            return json(201, SessionScenarioFiles.duplicate(s, r.get(1), r.get(3), name, undo, runs));
        }
    }

    /** {@code POST .../scenario-files/undo}: takes back the last delete, rename or duplicate (F-38, spec section 9.4). */
    private Response scenarioFilesUndo(List<String> r, byte[] body) throws IOException {
        object(body);
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            JsonObject o = new JsonObject();
            o.addProperty("key", SessionScenarioFiles.undo(s, r.get(1), undo, runs));
            return json(200, o);
        }
    }

    /** The field {@code name} of a rename or duplicate request. @throws SessionIgnore.Invalid when it is not a text */
    private static String newName(JsonObject o, String area) {
        JsonElement e = o.get("name");
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            throw new SessionIgnore.Invalid(area + ": name must be a text", "name");
        }
        return e.getAsString();
    }

    /** {@code PUT .../scenarios/{key}/skip}, body {@code {"skip":true,"reason":"…"}}: the root skip of a scenario (F-38, R-88). */
    private Response skipScenario(List<String> r, byte[] body) throws IOException {
        JsonObject o = object(body);
        JsonElement sk = o.get("skip");
        if (sk == null || !sk.isJsonPrimitive() || !sk.getAsJsonPrimitive().isBoolean()) {
            throw new SessionIgnore.Invalid("skip: skip must be true or false", "skip");
        }
        String reason = null;
        JsonElement re = o.get("reason");
        if (re != null && !re.isJsonNull()) {
            if (!re.isJsonPrimitive() || !re.getAsJsonPrimitive().isString()) {
                throw new SessionIgnore.Invalid("skip: reason must be a text", "reason");
            }
            reason = re.getAsString();
        }
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            SessionScenarioSkip.set(s, r.get(1), r.get(3), sk.getAsBoolean(), reason, undo, runs);
            return json(200, scenarioData(s, r.get(1), r.get(3)));
        }
    }

    /** {@code PUT .../scenarios/{key}}: saves the scenario of the editor, or a dry run (WP-12, R-60). */
    private Response saveScenario(List<String> r, byte[] body) throws IOException {
        JsonObject o = object(body);
        synchronized (changes) {
            SessionFile s = session(r.get(1));
            return json(200, SessionScenarioEdit.save(s, r.get(1), r.get(3), o, undo, runs));
        }
    }

    /** The decoded value of a query parameter: null when it is absent, an empty text for {@code name=} or {@code name}. */
    static String queryValue(String rawQuery, String name) {
        if (rawQuery == null || rawQuery.isEmpty()) return null;
        for (String pair : rawQuery.split("&", -1)) {
            int eq = pair.indexOf('=');
            String k = decode(eq < 0 ? pair : pair.substring(0, eq));
            if (k.equals(name)) return eq < 0 ? "" : decode(pair.substring(eq + 1));
        }
        return null;
    }

    private static JsonArray strings(List<String> list) {
        JsonArray a = new JsonArray();
        for (String x : list) a.add(x);
        return a;
    }

    /** The live state of a run for an event stream. */
    private UiStreams.Source events(final SessionFile s, final String runId) {
        final Path folder = RunFiles.runFolder(s, runId);
        return new UiStreams.Source() {
            @Override
            public String state() {
                return Json.toString(SessionLive.state(s, runId, runs));
            }

            @Override
            public boolean running() {
                return runs.is(folder);
            }

            @Override
            public long periodMs() {
                return RUN_PERIOD_MS;
            }
        };
    }

    private Response listSessions() throws IOException {
        List<ApiReplies.SessionSummary> out = new ArrayList<ApiReplies.SessionSummary>();
        for (SessionList.Entry e : list.entries()) out.add(SessionData.summary(e, runs));
        return json(200, out);
    }

    private static JsonObject idOf(String id) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        return o;
    }

    private static Response notAllowed(String method) {
        return error(405, "ui: the method is not allowed: " + method, "");
    }

    private SessionList.Entry entry(String id) throws IOException {
        SessionList.Entry e = list.find(id);
        if (e == null) throw new SessionData.NotFound("session: no session with the id " + id);
        return e;
    }

    /** The session file of a listed session. A missing or wrong folder or file gives NotFound. */
    private SessionFile session(String id) throws IOException {
        SessionList.Entry e = entry(id);
        try {
            return SessionFile.read(Paths.get(e.path));
        } catch (IOException ex) {
            throw new SessionData.NotFound("session: " + ex.getMessage());
        } catch (IllegalArgumentException ex) {
            String m = ex.getMessage() == null ? "" : ex.getMessage();
            throw new SessionData.NotFound(m.startsWith("session: ") ? m : "session: " + m);
        }
    }

    /** The body as a JSON object. */
    private static JsonObject object(byte[] body) {
        JsonElement tree;
        try {
            tree = Json.parse(StrictUtf8.decode(body == null ? new byte[0] : body));
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("ui: the body is not valid UTF-8");
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("ui: the body is not valid JSON");
        }
        if (tree == null || !tree.isJsonObject()) throw new IllegalArgumentException("ui: the body must be a JSON object");
        return tree.getAsJsonObject();
    }

    // ---- percent-encoding ----

    /** The decoded parts of the path, or null when a part is empty. @throws IllegalArgumentException for a wrong escape */
    private static List<String> parts(String rawPath) {
        if (rawPath == null || !rawPath.startsWith("/")) return null;
        String[] raw = rawPath.substring(1).split("/", -1);
        List<String> out = new ArrayList<String>();
        for (String p : raw) {
            if (p.isEmpty()) return null;
            out.add(decode(p));
        }
        return out;
    }

    private static String decode(String part) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int i = 0; i < part.length(); ) {
            char c = part.charAt(i);
            if (c == '%') {
                if (i + 2 >= part.length()) throw badEscape();
                int a = Character.digit(part.charAt(i + 1), 16);
                int b = Character.digit(part.charAt(i + 2), 16);
                if (a < 0 || b < 0) throw badEscape();
                bytes.write(a * 16 + b);
                i += 3;
            } else {
                int cp = part.codePointAt(i);
                byte[] u = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8);
                bytes.write(u, 0, u.length);
                i += Character.charCount(cp);
            }
        }
        try {
            return StrictUtf8.decode(bytes.toByteArray());
        } catch (CharacterCodingException e) {
            throw badEscape();
        }
    }

    private static IllegalArgumentException badEscape() {
        return new IllegalArgumentException("ui: the path is not correctly encoded");
    }

    /** Percent-encodes UTF-8 bytes; only A-Z, a-z, 0-9, {@code - . _ ~} stay. */
    static String encode(String part) {
        StringBuilder sb = new StringBuilder();
        for (byte b : part.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%').append("0123456789ABCDEF".charAt(c >> 4)).append("0123456789ABCDEF".charAt(c & 15));
            }
        }
        return sb.toString();
    }
}
