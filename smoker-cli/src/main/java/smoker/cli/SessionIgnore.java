package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import smoker.core.io.Json;
import smoker.core.io.ScenarioCheck;
import smoker.core.model.IgnoreRules;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The ignore rule of the web UI (F-35, R-79): adds the attribute of one component to {@code ignore.fields} of a
 * scenario file, from a difference of a run. The caller holds the lock {@code changes} for a write.
 */
final class SessionIgnore {

    /** The answer of {@link #add}. {@link #path} is the regex of the rule. */
    static final class Result {
        boolean added;
        String path;
        String attribute;
    }

    /** A body that is wrong: status 400 with the name of the field. */
    static final class Invalid extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        final String field;

        Invalid(String message, String field) {
            super(message);
            this.field = field;
        }
    }

    /** The two attributes that a difference line writes with an index: {@code items[3]}, {@code cells[2][1]}. */
    private static final Pattern INDEXED = Pattern.compile("(items|cells)(\\[\\d+\\])+");

    private SessionIgnore() {
    }

    /**
     * @param path the path of the component, as the difference line shows it
     * @param attribute an attribute name; an index such as {@code items[3]} or {@code cells[2][1]} is cut off
     * @throws IllegalArgumentException (400) for a path or an attribute that is wrong
     * @throws SessionWrite.Refused (409) when a write is not allowed now
     */
    static Result add(SessionFile s, String sessionId, String runId, String key, String path, String attribute,
                      SessionUndo undo, UiRuns runs) throws IOException {
        String name = attribute == null ? "" : attribute;
        if (INDEXED.matcher(name).matches()) name = name.substring(0, name.indexOf('['));
        if (!IgnoreRules.KNOWN_ATTRIBUTES.contains(name)) {
            throw new Invalid("ignore: not an attribute of a component: " + attribute, "attribute");
        }
        if (path == null || path.isEmpty()) throw new Invalid("ignore: path must not be empty", "path");
        if (path.indexOf('\n') >= 0 || path.indexOf('\r') >= 0) {
            throw new Invalid("ignore: path must not have a line break", "path");
        }
        SessionWrite.noRun(s, runs, "ignore");
        SessionWrite.noRecording(s, runs, "ignore");
        Path file = SessionData.keyedFiles(s).get(key);
        if (file == null) throw new SessionData.NotFound("ignore: no scenario " + key);
        String stale = SessionApprove.staleReason(s, runId, key, "ignore", false, new SessionData.Reads());
        if (stale != null) throw new SessionWrite.Refused(stale);

        JsonObject old = treeOf(file);
        JsonObject next = old.deepCopy();
        String regex = IgnoreRules.exactPathRegex(path);
        Result out = new Result();
        out.path = regex;
        out.attribute = name;
        out.added = change(next, regex, name);
        if (!out.added) return out;
        List<ScenarioCheck.Problem> problems = ScenarioCheck.check(old, next);
        if (!problems.isEmpty()) throw new SessionScenarioEdit.Invalid("ignore", problems);

        String last = path.substring(path.lastIndexOf('/') + 1);
        SessionUndo.Pending pending = undo.begin(sessionId, SessionUndo.scenarioSlot(key), "ignore",
                "ignored " + name + " of " + last, Collections.singletonList(file));
        try {
            Json.writeAtomic(file, next);
            pending.commit();
        } catch (IOException | RuntimeException e) {
            try {
                pending.rollback();
            } catch (RuntimeException second) {
                e.addSuppressed(second);
            }
            throw e;
        }
        return out;
    }

    /** Puts the attribute into the rule of the path. False when the rule has it already. */
    private static boolean change(JsonObject tree, String regex, String attribute) {
        JsonElement ig = tree.get("ignore");
        JsonObject ignore;
        if (ig != null && ig.isJsonObject()) {
            ignore = ig.getAsJsonObject();
        } else {
            ignore = new JsonObject();
            ignore.add("paths", new JsonArray());
            ignore.add("attributes", new JsonArray());
            ignore.add("valuePatterns", new JsonArray());
            tree.add("ignore", ignore);
        }
        JsonElement fe = ignore.get("fields");
        JsonArray fields;
        if (fe != null && fe.isJsonArray()) {
            fields = fe.getAsJsonArray();
        } else {
            fields = new JsonArray();
            ignore.add("fields", fields);
        }
        for (JsonElement e : fields) {
            if (!e.isJsonObject()) continue;
            JsonObject rule = e.getAsJsonObject();
            JsonElement p = rule.get("path");
            if (p == null || !p.isJsonPrimitive() || !regex.equals(p.getAsString())) continue;
            JsonElement a = rule.get("attributes");
            if (a == null || !a.isJsonArray()) {
                a = new JsonArray();
                rule.add("attributes", a);
            }
            for (JsonElement x : a.getAsJsonArray()) {
                if (x.isJsonPrimitive() && attribute.equals(x.getAsString())) return false;
            }
            a.getAsJsonArray().add(new JsonPrimitive(attribute));
            return true;
        }
        JsonObject rule = new JsonObject();
        rule.addProperty("path", regex);
        JsonArray attrs = new JsonArray();
        attrs.add(new JsonPrimitive(attribute));
        rule.add("attributes", attrs);
        fields.add(rule);
        return true;
    }

    private static JsonObject treeOf(Path file) throws IOException {
        try {
            JsonElement tree = Json.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (tree != null && tree.isJsonObject()) return tree.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new SessionWrite.Refused("ignore: " + file.getFileName() + ": " + e.getMessage());
        }
        throw new SessionWrite.Refused("ignore: " + file.getFileName() + ": not a JSON object.");
    }
}
