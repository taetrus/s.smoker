package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The session file {@code session.json}: one folder for each application under test (WP-10, R-50). */
final class SessionFile {

    static final String FILE = "session.json";

    private static final Set<String> FIELDS = new HashSet<String>(Arrays.asList(
            "schemaVersion", "name", "suite", "keepRuns", "lintBaseline", "build"));
    private static final String DEFAULT_SUITE = "suite.json";
    private static final String DEFAULT_BASELINE = "lint-baseline.json";
    private static final int DEFAULT_KEEP_RUNS = 20;

    final Path folder;
    final String name;
    final Path suite;
    final int keepRuns;
    final Path lintBaseline;
    /** The build folder of a run without a choice, or null. */
    final Path buildDefault;
    /** The folder whose subfolders are the builds that the UI offers, or null. */
    final Path buildDir;

    private SessionFile(Path folder, String name, Path suite, int keepRuns, Path lintBaseline, Path buildDefault, Path buildDir) {
        this.folder = folder;
        this.name = name;
        this.suite = suite;
        this.keepRuns = keepRuns;
        this.lintBaseline = lintBaseline;
        this.buildDefault = buildDefault;
        this.buildDir = buildDir;
    }

    /** @throws IllegalArgumentException with a text that starts with {@code session: } for each wrong file */
    static SessionFile read(Path folder) throws IOException {
        Path base = folder.toAbsolutePath().normalize();
        Path file = base.resolve(FILE);
        if (!Files.isRegularFile(file)) throw new IllegalArgumentException("session: no " + FILE + " in " + folder);
        JsonElement tree;
        try {
            tree = Json.readTree(file);
        } catch (IOException e) {
            throw new IllegalArgumentException("session: cannot read " + file + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("session: " + file + " is not valid JSON: " + e.getMessage(), e);
        }
        if (tree == null || !tree.isJsonObject()) throw new IllegalArgumentException("session: " + file + " must hold a JSON object");
        return parse(base, tree.getAsJsonObject());
    }

    /**
     * The rules of {@link #read} on a tree. {@link SessionEdit} calls it before a write, so the server writes no file that
     * {@code read} refuses (WP-14 final review I-2).
     *
     * @param base the session folder, absolute and normalized
     * @throws IllegalArgumentException with a text that starts with {@code session: }
     */
    static SessionFile parse(Path base, JsonObject root) {
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            if (!FIELDS.contains(e.getKey())) throw new IllegalArgumentException("session: unknown field '" + e.getKey() + "'");
        }
        if (!isNumber(root.get("schemaVersion")) || root.get("schemaVersion").getAsDouble() != 1) {
            throw new IllegalArgumentException("session: schemaVersion must be 1");
        }
        String name = string(root, "name");
        if (name == null || name.trim().isEmpty()) throw new IllegalArgumentException("session: 'name' is required");
        String suite = string(root, "suite");
        String baseline = string(root, "lintBaseline");
        int keep = DEFAULT_KEEP_RUNS;
        if (root.has("keepRuns")) {
            JsonElement k = root.get("keepRuns");
            if (!isNumber(k) || k.getAsDouble() != Math.rint(k.getAsDouble()) || k.getAsDouble() < 0 || k.getAsDouble() > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("session: keepRuns must be 0 or more");
            }
            keep = k.getAsInt();
        }
        Path buildDefault = null;
        Path buildDir = null;
        if (root.has("build")) {
            JsonElement b = root.get("build");
            if (!b.isJsonObject()) throw new IllegalArgumentException("session: 'build' must be an object");
            JsonObject bo = b.getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : bo.entrySet()) {
                if (!"default".equals(e.getKey()) && !"dir".equals(e.getKey())) {
                    throw new IllegalArgumentException("session: unknown field 'build." + e.getKey() + "'");
                }
            }
            if (bo.size() == 0) throw new IllegalArgumentException("session: 'build' needs 'default' or 'dir'");
            String d = string(bo, "default", "build.default");
            String dir = string(bo, "dir", "build.dir");
            if (d != null) buildDefault = path(base, d, "build.default");
            if (dir != null) buildDir = path(base, dir, "build.dir");
        }
        return new SessionFile(base, name, path(base, suite == null ? DEFAULT_SUITE : suite, "suite"), keep,
                path(base, baseline == null ? DEFAULT_BASELINE : baseline, "lintBaseline"), buildDefault, buildDir);
    }

    /**
     * A path text of the file against the session folder, normalized.
     *
     * @throws IllegalArgumentException {@code session: '<name>' is not a path: <text>} for a text that is not a path on this
     *         platform (on Windows for example a text with {@code "}, {@code <}, {@code >}, {@code |}, {@code ?} or {@code *})
     */
    static Path path(Path base, String text, String name) {
        try {
            return base.resolve(text).normalize();
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("session: '" + name + "' is not a path: " + text);
        }
    }

    /** Writes session.json in the folder. A null {@code suite} or {@code lintBaseline} gives the default name. */
    static void write(Path folder, String name, String suite, int keepRuns, String lintBaseline) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("schemaVersion", 1);
        o.addProperty("name", name);
        o.addProperty("suite", suite == null ? DEFAULT_SUITE : suite);
        o.addProperty("keepRuns", keepRuns);
        o.addProperty("lintBaseline", lintBaseline == null ? DEFAULT_BASELINE : lintBaseline);
        Json.writeAtomic(folder.resolve(FILE), o);
    }

    /** The folder of the runs of this session. */
    Path runs() {
        return runs(folder);
    }

    /** The run folder does not depend on the content of the session file. */
    static Path runs(Path folder) {
        return folder.resolve("runs");
    }

    /** The name in a session file that {@link #read} refuses, or null. This method throws no exception. */
    static String nameOfInvalid(Path folder) {
        try {
            String name = string(Json.readTree(folder.resolve(FILE)).getAsJsonObject(), "name");
            return name == null || name.trim().isEmpty() ? null : name;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The scenario files that the suite names, in suite sequence. A missing or wrong suite file,
     * or a missing entry, gives no files for that part. This method throws no exception.
     */
    List<Path> scenarioFiles() {
        List<Path> out = new ArrayList<Path>();
        try {
            if (!Files.isRegularFile(suite)) return out;
            JsonElement tree = Json.readTree(suite);
            if (tree == null || !tree.isJsonObject()) return out;
            JsonElement list = tree.getAsJsonObject().get("scenarios");
            if (list == null || !list.isJsonArray()) return out;
            Path base = suite.getParent();
            for (JsonElement e : (JsonArray) list) {
                if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) continue;
                Path p = base.resolve(e.getAsString()).toAbsolutePath().normalize();
                if (Files.isDirectory(p)) out.addAll(RunScenariosCommand.scenariosIn(p));
                else if (Files.isRegularFile(p)) out.add(p);
            }
        } catch (IOException e) {
            // an unreadable suite gives the files found so far
        } catch (RuntimeException e) {
            // a suite that is not valid JSON gives the files found so far
        }
        return out;
    }

    /** The file of {@code resetScenario} of the suite, or null when there is none or the suite cannot be read. */
    Path resetScenarioFile() {
        try {
            if (!Files.isRegularFile(suite)) return null;
            JsonElement tree = Json.readTree(suite);
            if (tree == null || !tree.isJsonObject()) return null;
            JsonElement rs = tree.getAsJsonObject().get("resetScenario");
            if (rs == null || !rs.isJsonPrimitive() || !rs.getAsJsonPrimitive().isString()) return null;
            return suite.getParent().resolve(rs.getAsString()).toAbsolutePath().normalize();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static boolean isNumber(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber();
    }

    /** A non-empty path text of a field of {@code build}, or null when the field is absent. */
    private static String string(JsonObject o, String key, String name) {
        JsonElement e = o.get(key);
        if (e == null) return null;
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("session: '" + name + "' must be a string");
        if (e.getAsString().trim().isEmpty()) throw new IllegalArgumentException("session: '" + name + "' must not be empty");
        return e.getAsString();
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null) return null;
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("session: '" + key + "' must be a string");
        return e.getAsString();
    }
}
