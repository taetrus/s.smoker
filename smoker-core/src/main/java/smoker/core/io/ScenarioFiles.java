package smoker.core.io;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.golden.GoldenCodec;
import smoker.core.model.Golden;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.WindowKey;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;

/**
 * Reads and writes the scenario file and the golden file {@code <scenario>.golden.json} beside it (F-06).
 * Both files have {@code schemaVersion} 2. The old format (goldens in the steps) is version 1 and is refused (F-17).
 */
public final class ScenarioFiles {

    public static final int SCHEMA_VERSION = 2;

    private static final String SCENARIO_EXT = ".json";
    private static final String GOLDEN_EXT = ".golden.json";
    private static final String LINT_EXT = ".lint.json";

    private ScenarioFiles() {}

    /** @throws IllegalArgumentException for the old format, a newer schemaVersion, a wrong compare or window key */
    public static Scenario readScenario(Path file) throws IOException {
        return scenarioOf(checkedRoot(file), file);
    }

    /**
     * The rules of {@link #readScenario} after the check of {@code schemaVersion}, for a tree (WP-12: the editor checks
     * a new tree before it writes it). {@code where} starts each message.
     *
     * @throws IllegalArgumentException for the old format, a wrong compare or window key
     * @throws RuntimeException of Gson when a field has the wrong form for the model
     */
    public static Scenario scenarioOf(JsonObject root, Object where) {
        JsonElement steps = root.get("steps");
        if (steps != null && steps.isJsonArray()) {
            for (JsonElement step : steps.getAsJsonArray()) {
                if (step.isJsonObject() && step.getAsJsonObject().has("expected")) throw oldFormat(where);
            }
        }
        checkSkipTypes(root, null, where);
        if (steps != null && steps.isJsonArray()) {
            for (JsonElement step : steps.getAsJsonArray()) {
                if (step.isJsonObject()) checkSkipTypes(step.getAsJsonObject(), step.getAsJsonObject().get("id"), where);
            }
        }
        Scenario sc = Json.fromTree(root, Scenario.class);
        if (!"all".equals(sc.compare) && !"named".equals(sc.compare)) {
            throw new IllegalArgumentException(where + ": compare must be \"all\" or \"named\", not \"" + sc.compare + "\".");
        }
        try {
            WindowKey.compile(sc.windowKeys);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(where + ": " + e.getMessage(), e);
        }
        return sc;
    }

    /** F-38: Gson reads the text "yes" as false, so the reader checks the types of {@code skip} and {@code skipReason}. */
    private static void checkSkipTypes(JsonObject o, JsonElement id, Object where) {
        String at = id != null && id.isJsonPrimitive() ? "step " + id.getAsString() + ": " : "";
        JsonElement skip = o.get("skip");
        if (skip != null && !skip.isJsonNull() && !(skip.isJsonPrimitive() && skip.getAsJsonPrimitive().isBoolean())) {
            throw new IllegalArgumentException(where + ": " + at + "skip must be true or false.");
        }
        JsonElement reason = o.get("skipReason");
        if (reason != null && !reason.isJsonNull() && !(reason.isJsonPrimitive() && reason.getAsJsonPrimitive().isString())) {
            throw new IllegalArgumentException(where + ": " + at + "skipReason must be a text.");
        }
    }

    /** {@code dir/greet.json} gives {@code dir/greet.golden.json}. */
    public static Path goldenPath(Path scenario) {
        String n = scenario.getFileName().toString();
        if (n.endsWith(SCENARIO_EXT)) n = n.substring(0, n.length() - SCENARIO_EXT.length());
        return scenario.resolveSibling(n + GOLDEN_EXT);
    }

    /** True for {@code *.golden.json}. A folder of scenarios also holds their golden files. */
    public static boolean isGoldenFile(Path file) {
        return file.getFileName().toString().endsWith(GOLDEN_EXT);
    }

    /** {@code dir/greet.json} gives {@code dir/greet.lint.json}: the lint of the record session (WP-09). */
    public static Path lintPath(Path scenario) {
        String n = scenario.getFileName().toString();
        if (n.endsWith(SCENARIO_EXT)) n = n.substring(0, n.length() - SCENARIO_EXT.length());
        return scenario.resolveSibling(n + LINT_EXT);
    }

    /** True for {@code *.lint.json}. The recorder writes it beside the scenario. */
    public static boolean isLintFile(Path file) {
        return file.getFileName().toString().endsWith(LINT_EXT);
    }

    /** True for a {@code *.json} file that is not a golden file and not a lint file. */
    public static boolean isScenarioFile(Path file) {
        String n = file.getFileName().toString();
        return n.endsWith(SCENARIO_EXT) && !isGoldenFile(file) && !isLintFile(file);
    }

    /**
     * @return the golden snapshot per step id, in file order; an empty map when the golden file does not exist
     * @throws IllegalArgumentException for the old format, a newer schemaVersion or a wrong structure
     */
    public static LinkedHashMap<String, Snapshot> readGolden(Path scenario) throws IOException {
        Path file = goldenPath(scenario);
        if (!Files.exists(file)) return new LinkedHashMap<String, Snapshot>();
        Golden g = Json.fromTree(checkedRoot(file), Golden.class);
        if (g.steps == null) throw new IllegalArgumentException(file + ": \"steps\" is missing.");
        for (int i = 0; i < g.steps.size(); i++) {
            Golden.GoldenStep s = g.steps.get(i);
            if (s == null) throw new IllegalArgumentException(file + ": step " + (i + 1) + " of \"steps\" is null.");
            boolean ok = i == 0 ? s.full != null && s.changes == null : s.changes != null && s.full == null;
            if (!ok) {
                throw new IllegalArgumentException(file + ": step " + s.id
                        + (i == 0 ? " must have \"full\" and no \"changes\"." : " must have \"changes\" and no \"full\"."));
            }
            if (s.changes != null) {
                for (Golden.Change c : s.changes) checkChange(file, s.id, c);
            }
        }
        return GoldenCodec.decode(g);
    }

    /** {@code add} needs {@code node}; {@code set} needs {@code node} or {@code unset}; {@code remove} has neither. */
    private static void checkChange(Path file, String stepId, Golden.Change c) {
        String where = file + ": step " + stepId + ", change " + c.path;
        if (c.path == null) throw new IllegalArgumentException(file + ": step " + stepId + ": a change has no \"path\".");
        boolean hasUnset = c.unset != null && !c.unset.isEmpty();
        if (GoldenCodec.ADD.equals(c.op)) {
            if (c.node == null) throw new IllegalArgumentException(where + ": \"add\" must have \"node\".");
        } else if (GoldenCodec.SET.equals(c.op)) {
            if (c.node == null && !hasUnset) {
                throw new IllegalArgumentException(where + ": \"set\" must have \"node\" or \"unset\".");
            }
        } else if (GoldenCodec.REMOVE.equals(c.op)) {
            if (c.node != null || c.unset != null) {
                throw new IllegalArgumentException(where + ": \"remove\" must have no \"node\" and no \"unset\".");
            }
        } else {
            throw new IllegalArgumentException(where + ": unknown op \"" + c.op
                    + "\" (use \"add\", \"set\" or \"remove\").");
        }
    }

    /** Writes the golden file beside the scenario. The order of {@code byStep} is the order in the file. */
    public static void writeGolden(Path scenario, String name, LinkedHashMap<String, Snapshot> byStep) throws IOException {
        Json.write(goldenPath(scenario), GoldenCodec.encode(name, byStep));
    }

    /** Writes the same bytes as {@link #writeGolden}, through a temporary file and an atomic move (WP-12). */
    public static void writeGoldenAtomic(Path scenario, String name, LinkedHashMap<String, Snapshot> byStep) throws IOException {
        Json.writeAtomic(goldenPath(scenario), GoldenCodec.encode(name, byStep));
    }

    private static JsonObject checkedRoot(Path file) throws IOException {
        JsonElement tree = Json.readTree(file);
        if (!tree.isJsonObject()) throw new IllegalArgumentException(file + ": not a JSON object.");
        JsonObject root = tree.getAsJsonObject();
        JsonElement v = root.get("schemaVersion");
        if (v == null || v.isJsonNull()) throw oldFormat(file);
        int version;
        try {
            version = v.getAsInt();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(file + ": schemaVersion " + v + " is not a number.");
        }
        if (version < SCHEMA_VERSION) throw oldFormat(file);
        if (version > SCHEMA_VERSION) {
            throw new IllegalArgumentException(file + ": schemaVersion " + version
                    + " is newer than this s.smoker (" + SCHEMA_VERSION + ").");
        }
        return root;
    }

    private static IllegalArgumentException oldFormat(Object file) {
        return new IllegalArgumentException(file
                + ": old scenario format (schemaVersion 1). Convert it: see README, section Scenario file.");
    }
}
