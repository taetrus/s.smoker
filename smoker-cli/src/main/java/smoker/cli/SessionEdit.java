package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Creates, adds and changes a session for the web UI (WP-10, R-50). A wrong value is an
 * {@link IllegalArgumentException} with a text that starts with {@code session: }; the API turns it into status 400.
 * Each file is written atomically. {@code create} overwrites no file.
 */
final class SessionEdit {

    private static final List<String> FAIL_LEVELS = Arrays.asList("TRACE", "DEBUG", "INFO", "WARN", "ERROR");
    private static final int DEFAULT_KEEP_RUNS = 20;

    private SessionEdit() {
    }

    /** The values of a change or create request, checked. A null value was not in the body. */
    private static final class Values {
        String path;
        String name;
        String app;
        String workDir;
        String buildDefault;
        String buildDir;
        List<String> log;
        String failLevel;
        Integer keepRuns;
    }

    // ---- create and add ----

    /**
     * Creates a session in an empty or missing folder ({@code mode} {@code create}), or adds a folder that has
     * {@code session.json} or {@code suite.json} ({@code mode} {@code add}).
     *
     * @throws IOException when a file or the session list cannot be written; files that were written stay
     */
    static SessionList.Entry create(SessionList list, JsonObject body) throws IOException {
        list.entries(); // a list that cannot be read stops the request before a file is written
        String mode = optString(body, "mode");
        if ("create".equals(mode)) return createNew(list, body);
        if ("add".equals(mode)) return add(list, body);
        throw new IllegalArgumentException("session: 'mode' must be create or add");
    }

    private static SessionList.Entry createNew(SessionList list, JsonObject body) throws IOException {
        Values v = new Values();
        v.path = absolutePath(body);
        v.name = required(body, "name");
        v.app = required(body, "app");
        v.workDir = optString(body, "workDir");
        v.log = optLog(body);
        v.failLevel = optFailLevel(body);
        noBreak(v.workDir, "workDir");
        if (v.workDir != null && !v.workDir.isEmpty() && !isAbsolute(v.workDir)) {
            throw new IllegalArgumentException("session: 'workDir' must be an absolute path");
        }
        Path folder = Paths.get(v.path);
        if (Files.exists(folder) && !isEmptyFolder(folder)) {
            throw new IllegalArgumentException("session: the folder is not empty: " + folder);
        }
        JsonObject suite = new JsonObject();
        suite.addProperty("app", v.app);
        suite.addProperty("workDir", v.workDir == null || v.workDir.isEmpty() ? folder.toString() : v.workDir);
        JsonObject agent = new JsonObject();
        if (v.log != null && !v.log.isEmpty()) agent.add("log", array(v.log));
        if (v.failLevel != null && !v.failLevel.isEmpty()) agent.addProperty("failLevel", v.failLevel);
        if (agent.size() > 0) suite.add("agentConfig", agent);
        JsonArray scenarios = new JsonArray();
        scenarios.add("scenarios");
        suite.add("scenarios", scenarios);
        try {
            Files.createDirectories(folder.resolve("scenarios"));
        } catch (IOException ex) {
            throw new IllegalArgumentException("session: cannot create the folder: " + folder, ex);
        }
        Json.writeAtomic(folder.resolve("suite.json"), suite);
        SessionFile.write(folder, v.name, null, DEFAULT_KEEP_RUNS, null);
        Files.write(folder.resolve(".gitignore"), "runs/\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
        return list.add(folder, v.name);
    }

    private static SessionList.Entry add(SessionList list, JsonObject body) throws IOException {
        Path folder = Paths.get(absolutePath(body));
        String name;
        if (Files.isRegularFile(folder.resolve(SessionFile.FILE))) {
            name = SessionFile.read(folder).name;
        } else if (Files.isRegularFile(folder.resolve("suite.json"))) {
            name = required(body, "name");
            SessionFile.write(folder, name, null, DEFAULT_KEEP_RUNS, null);
        } else {
            throw new IllegalArgumentException("session: no session.json and no suite.json in " + folder);
        }
        return list.add(folder, name);
    }

    // ---- change ----

    /**
     * Changes the fields that are in the body. The whole body is checked before the first write. The other fields of
     * the suite file, also unknown ones, and the other values of session.json stay as they are.
     */
    static void change(SessionList.Entry e, JsonObject body) throws IOException {
        Path folder = Paths.get(e.path).toAbsolutePath().normalize();
        SessionFile s;
        try {
            s = SessionFile.read(folder);
        } catch (IOException ex) {
            throw new IllegalArgumentException("session: cannot read " + folder + ": " + ex.getMessage(), ex);
        }
        Values v = new Values();
        v.name = optString(body, "name");
        if (v.name != null && v.name.trim().isEmpty()) throw new IllegalArgumentException("session: 'name' must not be empty");
        v.keepRuns = optKeepRuns(body);
        v.app = optString(body, "app");
        if (v.app != null && v.app.trim().isEmpty()) throw new IllegalArgumentException("session: 'app' must not be empty");
        v.workDir = optString(body, "workDir");
        if (v.workDir != null && !v.workDir.startsWith(SuiteFile.BUILD_TOKEN) && !isAbsolute(v.workDir)) {
            throw new IllegalArgumentException("session: 'workDir' must be an absolute path");
        }
        v.buildDefault = optString(body, "buildDefault");
        v.buildDir = optString(body, "buildDir");
        noBreak(v.buildDefault, "buildDefault");
        noBreak(v.buildDir, "buildDir");
        v.log = optLog(body);
        v.failLevel = optFailLevel(body);
        noBreak(v.workDir, "workDir");
        boolean suiteChanges = v.app != null || v.workDir != null || v.log != null || v.failLevel != null;
        JsonObject suite = suiteChanges ? editedSuite(s.suite, v) : null;
        JsonObject session = null;
        if (v.name != null || v.keepRuns != null || v.buildDefault != null || v.buildDir != null) {
            session = sessionTree(folder.resolve(SessionFile.FILE));
            if (v.name != null) session.addProperty("name", v.name);
            if (v.keepRuns != null) session.addProperty("keepRuns", v.keepRuns);
            if (v.buildDefault != null || v.buildDir != null) {
                checkBuild(folder, v.buildDefault, "build.default", "buildDefault");
                checkBuild(folder, v.buildDir, "build.dir", "buildDir");
                editBuild(session, v);
            }
            SessionFile.parse(folder, session); // the reader must accept each file that the server writes
        }
        if (suite != null) Json.writeAtomic(s.suite, suite);
        if (session != null) Json.writeAtomic(folder.resolve(SessionFile.FILE), session);
    }

    /** Sets or removes {@code build.default} and {@code build.dir}; an empty text removes. No field left removes {@code build}. */
    private static void editBuild(JsonObject session, Values v) {
        JsonElement old = session.get("build");
        JsonObject b = old != null && old.isJsonObject() ? old.getAsJsonObject() : new JsonObject();
        if (v.buildDefault != null) setOrRemove(b, "default", v.buildDefault);
        if (v.buildDir != null) setOrRemove(b, "dir", v.buildDir);
        if (b.size() == 0) session.remove("build");
        else session.add("build", b);
    }

    /** A build text with the rule of {@link SessionFile#read}; an empty text removes the field and is not checked. */
    private static void checkBuild(Path folder, String text, String name, String field) throws UiRecord.Invalid {
        if (text == null || text.isEmpty()) return;
        if (text.trim().isEmpty()) throw new UiRecord.Invalid("session: '" + name + "' must not be empty", field);
        try {
            SessionFile.path(folder, text, name);
        } catch (IllegalArgumentException e) {
            throw new UiRecord.Invalid(e.getMessage(), field);
        }
    }

    private static void setOrRemove(JsonObject o, String key, String value) {
        if (value.isEmpty()) o.remove(key);
        else o.addProperty(key, value);
    }

    private static JsonObject sessionTree(Path file) throws IOException {
        try {
            return Json.readTree(file).getAsJsonObject();
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("session: cannot read " + file, ex);
        }
    }

    /** The suite tree with the changed fields. Nothing is written. */
    private static JsonObject editedSuite(Path file, Values v) throws IOException {
        JsonObject root;
        try {
            JsonElement tree = Json.readTree(file);
            if (tree == null || !tree.isJsonObject()) throw new IllegalArgumentException("session: the suite file is not readable");
            root = tree.getAsJsonObject();
        } catch (IOException ex) {
            throw new IllegalArgumentException("session: the suite file is not readable", ex);
        } catch (com.google.gson.JsonParseException ex) {
            throw new IllegalArgumentException("session: the suite file is not readable", ex);
        }
        if (v.app != null) root.addProperty("app", v.app);
        if (v.workDir != null) root.addProperty("workDir", v.workDir);
        if (v.log == null && v.failLevel == null) return root;
        JsonElement present = root.get("agentConfig");
        if (present != null && !present.isJsonObject()) {
            throw new IllegalArgumentException("session: 'agentConfig' in the suite file must be an object");
        }
        JsonObject agent = present == null ? new JsonObject() : present.getAsJsonObject();
        boolean removed = false;
        if (v.log != null) {
            if (v.log.isEmpty()) removed |= agent.remove("log") != null;
            else agent.add("log", array(v.log));
        }
        if (v.failLevel != null) {
            if (v.failLevel.isEmpty()) removed |= agent.remove("failLevel") != null;
            else agent.addProperty("failLevel", v.failLevel);
        }
        if (agent.size() == 0) {
            if (removed) root.remove("agentConfig");
        } else if (present == null) {
            root.add("agentConfig", agent);
        }
        return root;
    }

    // ---- checks ----

    private static JsonArray array(List<String> values) {
        JsonArray a = new JsonArray();
        for (String x : values) a.add(x);
        return a;
    }

    /** A string, or null when the key is not in the body or is JSON null. */
    private static String optString(JsonObject body, String key) {
        JsonElement v = body.get(key);
        if (v == null || v.isJsonNull()) return null;
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("session: '" + key + "' must be a string");
        String text = v.getAsString();
        if (!"mode".equals(key)) noBreak(text, key);
        return text;
    }

    private static String required(JsonObject body, String key) {
        String v = optString(body, key);
        if (v == null || v.trim().isEmpty()) throw new IllegalArgumentException("session: '" + key + "' is required");
        return v;
    }

    private static void noBreak(String v, String key) {
        if (v != null && (v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0)) {
            throw new IllegalArgumentException("session: '" + key + "' must not have a line break");
        }
    }

    private static boolean isAbsolute(String p) {
        try {
            return Paths.get(p).isAbsolute();
        } catch (InvalidPathException e) {
            return false;
        }
    }

    /** The {@code path} of the body: required, absolute, normalized. */
    private static String absolutePath(JsonObject body) {
        String p = required(body, "path");
        if (!isAbsolute(p)) throw new IllegalArgumentException("session: 'path' must be an absolute path");
        return Paths.get(p).normalize().toString();
    }

    private static boolean isEmptyFolder(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) throw new IllegalArgumentException("session: not a folder: " + folder);
        DirectoryStream<Path> ds = Files.newDirectoryStream(folder);
        try {
            return !ds.iterator().hasNext();
        } finally {
            ds.close();
        }
    }

    /** The log files: null when not in the body, else a list of non-empty strings without a line break. */
    private static List<String> optLog(JsonObject body) {
        JsonElement v = body.get("log");
        if (v == null || v.isJsonNull()) return null;
        if (!v.isJsonArray()) throw new IllegalArgumentException("session: 'log' must be a list of strings");
        List<String> out = new ArrayList<String>();
        for (JsonElement x : v.getAsJsonArray()) {
            if (!x.isJsonPrimitive() || !x.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("session: 'log' must be a list of strings");
            }
            String t = x.getAsString();
            noBreak(t, "log");
            if (t.isEmpty()) throw new IllegalArgumentException("session: 'log' must not have an empty entry");
            out.add(t);
        }
        return out;
    }

    /** The fail level: null when not in the body, "" to remove it, else one of the levels of the agent. */
    private static String optFailLevel(JsonObject body) {
        String v = optString(body, "failLevel");
        if (v == null || v.isEmpty()) return v;
        String level = v.trim().toUpperCase(Locale.ROOT);
        if (!FAIL_LEVELS.contains(level)) {
            throw new IllegalArgumentException("session: 'failLevel' must be one of TRACE, DEBUG, INFO, WARN, ERROR");
        }
        return level;
    }

    private static Integer optKeepRuns(JsonObject body) {
        JsonElement v = body.get("keepRuns");
        if (v == null || v.isJsonNull()) return null;
        if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
            double d = v.getAsDouble();
            if (d == Math.rint(d) && d >= 0 && d <= Integer.MAX_VALUE) return (int) d;
        }
        throw new IllegalArgumentException("session: 'keepRuns' must be a whole number, 0 or more");
    }
}
