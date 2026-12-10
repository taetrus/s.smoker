package smoker.core.io;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import smoker.core.model.Action;
import smoker.core.model.IgnoreRules;
import smoker.core.model.Scenario;
import smoker.core.model.WindowKey;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Checks a scenario tree that the editor changed (WP-12, R-60). It reads trees, so a field that the model does not
 * know is neither lost nor refused. The table of actions is only for steps that are new or whose action changed.
 */
public final class ScenarioCheck {

    /** One problem. {@code step} is the id; a step without an id has {@code index} (its place in the new tree). */
    public static final class Problem {
        public String step;
        public Integer index;
        public String field;
        public String message;

        Problem(String step, Integer index, String field, String message) {
            this.step = step;
            this.index = index;
            this.field = field;
            this.message = message;
        }

        @Override
        public String toString() {
            return (step != null ? step : "#" + index) + " " + field + ": " + message;
        }
    }

    private static final List<String> ATTRIBUTES = Arrays.asList(
            "text", "title", "visible", "enabled", "selected", "rowCount", "itemCount", "selectedIndex");

    /** The path of Gson for a field of the root: {@code $.ignore} at the end of the message. */
    private static final Pattern TOP_FIELD = Pattern.compile("path \\$\\.([A-Za-z]+)$");

    private static volatile Set<String> keyNames;

    private ScenarioCheck() {}

    /**
     * @param old  the tree of the file on the disk
     * @param next the new tree
     * @return the problems; an empty list means: no problem
     */
    public static List<Problem> check(JsonObject old, JsonObject next) {
        List<Problem> out = new ArrayList<Problem>();
        checkRoot(next, out);
        checkLimit(next, "startupTimeoutMs", null, null, out);
        checkLimit(next, "quietMs", null, null, out);
        checkLimit(next, "stepTimeoutMs", null, null, out);
        checkIgnore(next, out);
        checkSkip(next, null, null, out);

        Map<String, JsonElement> oldActions = new HashMap<String, JsonElement>();
        Map<String, JsonElement> oldSteps = new HashMap<String, JsonElement>();
        JsonElement oldList = old == null ? null : old.get("steps");
        if (oldList != null && oldList.isJsonArray()) {
            for (JsonElement e : oldList.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                JsonObject s = e.getAsJsonObject();
                String id = text(s.get("id"));
                if (id == null) continue;
                oldActions.put(id, s.get("action"));
                oldSteps.put(id, s);
            }
        }

        JsonElement list = next.get("steps");
        if (list == null || !list.isJsonArray()) {
            out.add(new Problem(null, null, "steps", "steps must be a list"));
            return out;
        }
        Set<String> seen = new HashSet<String>();
        int i = 0;
        for (JsonElement e : list.getAsJsonArray()) {
            int index = i++;
            if (!e.isJsonObject()) {
                out.add(new Problem(null, index, "steps", "a step must be an object"));
                continue;
            }
            JsonObject s = e.getAsJsonObject();
            String id = text(s.get("id"));
            if (id == null || id.isEmpty()) {
                out.add(new Problem(null, index, "id", "a step needs an \"id\""));
                id = null;
            } else if (!seen.add(id)) {
                out.add(new Problem(id, null, "steps", "the id \"" + id + "\" is used twice"));
            }
            checkSkip(s, id, index, out);
            boolean known = id != null && oldActions.containsKey(id);
            boolean stepChanged = !known || !s.equals(oldSteps.get(id));
            boolean actionChanged = !known || !equal(s.get("action"), oldActions.get(id));
            if (stepChanged) {
                oneLine(s, "name", id, index, out);
                oneLine(s, "group", id, index, out);
            }
            if (actionChanged) checkAction(s, id, index, out);
        }
        if (out.isEmpty()) readable(next, out);
        return out;
    }

    /** The rules of {@link ScenarioFiles#readScenario}: a tree that the reader refuses is never written. */
    private static void readable(JsonObject next, List<Problem> out) {
        try {
            ScenarioFiles.scenarioOf(next, "scenario");
        } catch (RuntimeException e) {
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().replaceFirst("^[a-z.]+\\.[A-Za-z]+Exception: ", "");
            Matcher top = TOP_FIELD.matcher(m);
            out.add(new Problem(null, null, top.find() ? top.group(1) : "scenario",
                    m.startsWith("scenario: ") ? m.substring("scenario: ".length()) : "the file reader refuses the scenario: " + m));
        }
    }

    private static void checkRoot(JsonObject next, List<Problem> out) {
        JsonElement v = next.get("schemaVersion");
        if (v == null || !v.isJsonPrimitive() || !isWhole(v) || v.getAsBigDecimal().intValue() != ScenarioFiles.SCHEMA_VERSION) {
            out.add(new Problem(null, null, "schemaVersion", "schemaVersion must be " + ScenarioFiles.SCHEMA_VERSION));
        }
        JsonElement compare = next.get("compare");
        if (compare != null && !"all".equals(text(compare)) && !"named".equals(text(compare))) {
            out.add(new Problem(null, null, "compare", "compare must be \"all\" or \"named\""));
        }
        JsonElement steps = next.get("steps");
        if (steps != null && steps.isJsonArray()) {
            for (JsonElement s : steps.getAsJsonArray()) {
                if (s.isJsonObject() && s.getAsJsonObject().has("expected")) {
                    out.add(new Problem(text(s.getAsJsonObject().get("id")), null, "steps",
                            "a step has \"expected\": this is the old format"));
                    break;
                }
            }
        }
        JsonElement keys = next.get("windowKeys");
        if (keys != null) {
            try {
                Scenario sc = Json.fromTree(wrap(keys), Scenario.class);
                WindowKey.compile(sc.windowKeys);
            } catch (RuntimeException e) {
                out.add(new Problem(null, null, "windowKeys", "windowKeys are not valid"));
            }
        }
    }

    private static JsonObject wrap(JsonElement keys) {
        JsonObject o = new JsonObject();
        o.add("windowKeys", keys);
        return o;
    }

    private static void checkIgnore(JsonObject next, List<Problem> out) {
        JsonElement ig = next.get("ignore");
        if (ig == null || !ig.isJsonObject()) return;
        for (String key : new String[] {"paths", "valuePatterns"}) {
            JsonElement l = ig.getAsJsonObject().get(key);
            if (l == null || !l.isJsonArray()) continue;
            JsonArray a = l.getAsJsonArray();
            for (int i = 0; i < a.size(); i++) {
                String field = "ignore." + key + "[" + i + "]";
                String p = text(a.get(i));
                if (p == null) {
                    out.add(new Problem(null, null, field, "the entry must be a text"));
                } else if (!regexOk(p)) {
                    out.add(new Problem(null, null, field, "the entry is not a valid regular expression"));
                }
            }
        }
        checkFields(ig.getAsJsonObject().get("fields"), out);
    }

    /** The rules of ignore.fields: a path regex and a list of known attribute names for each entry. */
    private static void checkFields(JsonElement fields, List<Problem> out) {
        if (fields == null || fields.isJsonNull()) return;
        if (!fields.isJsonArray()) {
            out.add(new Problem(null, null, "ignore.fields", "the entry must be a list"));
            return;
        }
        JsonArray a = fields.getAsJsonArray();
        for (int i = 0; i < a.size(); i++) {
            String base = "ignore.fields[" + i + "]";
            if (!a.get(i).isJsonObject()) {
                out.add(new Problem(null, null, base, "the entry must be an object with path and attributes"));
                continue;
            }
            JsonObject f = a.get(i).getAsJsonObject();
            String path = text(f.get("path"));
            if (path == null || path.isEmpty()) {
                out.add(new Problem(null, null, base + ".path", "the entry must be a text"));
            } else if (!regexOk(path)) {
                out.add(new Problem(null, null, base + ".path", "the entry is not a valid regular expression"));
            }
            JsonElement at = f.get("attributes");
            if (at == null || !at.isJsonArray() || at.getAsJsonArray().size() == 0) {
                out.add(new Problem(null, null, base + ".attributes", "the entry must be a list of attribute names"));
                continue;
            }
            JsonArray names = at.getAsJsonArray();
            for (int j = 0; j < names.size(); j++) {
                String n = text(names.get(j));
                if (n == null || !IgnoreRules.KNOWN_ATTRIBUTES.contains(n)) {
                    out.add(new Problem(null, null, base + ".attributes[" + j + "]",
                            "the attribute " + (n == null ? names.get(j).toString() : n) + " is not known"));
                }
            }
        }
    }

    private static void checkLimit(JsonObject o, String field, String step, Integer index, List<Problem> out) {
        JsonElement v = o.get(field);
        if (v == null) return;
        if (!isWhole(v) || v.getAsBigDecimal().signum() <= 0) {
            out.add(new Problem(step, index, field, field + " must be a whole number above 0"));
        }
    }

    /** F-38: {@code skip} is a boolean and {@code skipReason} is a text, at the root and in each step. */
    private static void checkSkip(JsonObject o, String id, Integer index, List<Problem> out) {
        Integer ix = id == null ? index : null;
        JsonElement skip = o.get("skip");
        if (skip != null && !skip.isJsonNull() && !(skip.isJsonPrimitive() && skip.getAsJsonPrimitive().isBoolean())) {
            out.add(new Problem(id, ix, "skip", "skip must be true or false"));
        }
        JsonElement reason = o.get("skipReason");
        if (reason != null && !reason.isJsonNull() && !(reason.isJsonPrimitive() && reason.getAsJsonPrimitive().isString())) {
            out.add(new Problem(id, ix, "skipReason", "skipReason must be a text"));
        }
    }

    private static void oneLine(JsonObject o, String field, String id, int index, List<Problem> out) {
        JsonElement v = o.get(field);
        if (v == null || v.isJsonNull()) return;
        String t = text(v);
        if (t == null) out.add(new Problem(id, id == null ? index : null, field, field + " must be a text"));
        else if (hasBreak(t)) out.add(new Problem(id, id == null ? index : null, field, field + " must be one line"));
    }

    private static void checkAction(JsonObject s, String id, int index, List<Problem> out) {
        Integer ix = id == null ? Integer.valueOf(index) : null;
        JsonElement ae = s.get("action");
        if (ae == null || !ae.isJsonObject()) {
            out.add(new Problem(id, ix, "type", "the step needs an action"));
            return;
        }
        JsonObject a = ae.getAsJsonObject();
        Action.Type type = null;
        String t = text(a.get("type"));
        if (t != null) {
            try {
                type = Action.Type.valueOf(t);
            } catch (IllegalArgumentException e) {
                type = null;
            }
        }
        if (type == null) {
            out.add(new Problem(id, ix, "type", "the action type is not known"));
            return;
        }
        Ctx c = new Ctx(a, id, ix, out);
        boolean locatorOk = true;
        JsonElement loc = a.get("locator");
        boolean needsLocator = type != Action.Type.KEY && type != Action.Type.WAIT;
        if (loc != null && !loc.isJsonNull() || needsLocator) locatorOk = checkLocator(c, loc, needsLocator, type != Action.Type.CLOSE_WINDOW);
        switch (type) {
            case CLICK:
                if (a.has("count") && !oneOf(a.get("count"), 1, 2)) c.add("count", "count must be 1 or 2");
                if (a.has("button") && !oneOf(a.get("button"), 1, 3)) c.add("button", "button must be 1 or 3");
                checkRow(c);
                checkPath(c);
                break;
            case SET_TEXT:
                if (text(a.get("value")) == null) c.add("value", type + " needs \"value\"");
                break;
            case SELECT:
                boolean hasPath = a.has("path") && !a.get("path").isJsonNull();
                boolean hasPaths = a.has("paths") && !a.get("paths").isJsonNull();
                boolean hasValues = a.has("values") && !a.get("values").isJsonNull();
                String v = text(a.get("value"));
                if (hasPath) checkPath(c);
                else if (hasPaths) checkPaths(c);
                else if (hasValues) checkValues(c);
                else if (v == null || v.isEmpty()) c.add("value", "SELECT needs \"value\", \"values\", \"path\" or \"paths\"");
                break;
            case KEY:
                String k = text(a.get("value"));
                if (k == null || !keyNames().contains(k)) c.add("value", "KEY needs a key name of KeyEvent, for example ENTER");
                if (a.has("modifiers") && !isWhole(a.get("modifiers"))) c.add("modifiers", "modifiers must be a whole number");
                break;
            case WAIT:
                if (!wholeText(a.get("value"))) c.add("value", "WAIT needs \"value\": a whole number of 0 or more");
                break;
            case CLOSE_WINDOW:
                if (locatorOk) {
                    JsonElement l = a.get("locator");
                    String w = l != null && l.isJsonObject() ? text(l.getAsJsonObject().get("windowTitle")) : null;
                    if (w == null || w.isEmpty()) c.add("locator", "CLOSE_WINDOW needs \"windowTitle\" in the locator");
                }
                break;
            case WAIT_FOR:
                String attr = text(a.get("attribute"));
                if (attr == null || !ATTRIBUTES.contains(attr)) {
                    c.add("attribute", "attribute must be one of " + String.join(", ", ATTRIBUTES));
                }
                String m = text(a.get("matches"));
                if (m == null) c.add("matches", "WAIT_FOR needs \"matches\"");
                else if (!regexOk(m)) c.add("matches", "matches is not a valid regular expression");
                if (a.has("timeoutMs")) checkLimit(a, "timeoutMs", id, ix, out);
                break;
            case SET_CELL:
                if (!a.has("row") || !isWhole(a.get("row")) || a.get("row").getAsBigDecimal().signum() < 0) {
                    c.add("row", "SET_CELL needs \"row\": a whole number of 0 or more");
                }
                String col = text(a.get("column"));
                if (col == null || col.isEmpty()) c.add("column", "SET_CELL needs \"column\"");
                if (text(a.get("value")) == null) c.add("value", "SET_CELL needs \"value\"");
                break;
            default:
                break;
        }
    }

    /** {@code identity}: the locator needs a name or a className (not for CLOSE_WINDOW, which reads windowTitle only). */
    private static boolean checkLocator(Ctx c, JsonElement loc, boolean required, boolean identity) {
        if (loc == null || loc.isJsonNull()) {
            if (required) c.add("locator", c.type() + " needs a locator");
            return !required;
        }
        if (!loc.isJsonObject()) {
            c.add("locator", "locator must be an object");
            return false;
        }
        JsonObject l = loc.getAsJsonObject();
        String name = text(l.get("name"));
        String cls = text(l.get("className"));
        boolean ok = true;
        if (identity && (name == null || name.isEmpty()) && (cls == null || cls.isEmpty())) {
            c.add("locator", "the locator needs a \"name\" or a \"className\"");
            ok = false;
        }
        if (name != null && hasBreak(name)) {
            c.add("locator", "the name of the locator must be one line");
            ok = false;
        }
        JsonElement index = l.get("index");
        if (index != null && !index.isJsonNull() && (!isWhole(index) || index.getAsBigDecimal().signum() < 0)) {
            c.add("locator.index", "index must be a whole number of 0 or more");
            ok = false;
        }
        return ok;
    }

    private static void checkRow(Ctx c) {
        JsonElement r = c.a.get("row");
        if (r != null && (!isWhole(r) || r.getAsBigDecimal().signum() < 0)) {
            c.add("row", "row must be a whole number of 0 or more");
        }
    }

    private static void checkValues(Ctx c) {
        JsonElement p = c.a.get("values");
        boolean ok = p.isJsonArray() && p.getAsJsonArray().size() > 0;
        if (ok) {
            for (JsonElement e : p.getAsJsonArray()) {
                String t = text(e);
                if (t == null || t.isEmpty()) ok = false;
            }
        }
        if (!ok) c.add("values", "values needs one or more items");
    }

    private static void checkPaths(Ctx c) {
        JsonElement p = c.a.get("paths");
        boolean ok = p.isJsonArray() && p.getAsJsonArray().size() > 0;
        if (ok) {
            for (JsonElement one : p.getAsJsonArray()) {
                if (!one.isJsonArray() || one.getAsJsonArray().size() == 0) {
                    ok = false;
                    continue;
                }
                for (JsonElement e : one.getAsJsonArray()) {
                    String t = text(e);
                    if (t == null || t.isEmpty()) ok = false;
                }
            }
        }
        if (!ok) c.add("paths", "paths needs one or more paths, each with one or more labels");
    }

    private static void checkPath(Ctx c) {
        JsonElement p = c.a.get("path");
        if (p == null || p.isJsonNull()) return;
        boolean ok = p.isJsonArray() && p.getAsJsonArray().size() > 0;
        if (ok) {
            for (JsonElement e : p.getAsJsonArray()) {
                String t = text(e);
                if (t == null || t.isEmpty()) ok = false;
            }
        }
        if (!ok) c.add("path", "path needs one or more labels");
    }

    private static final class Ctx {
        final JsonObject a;
        final String id;
        final Integer index;
        final List<Problem> out;

        Ctx(JsonObject a, String id, Integer index, List<Problem> out) {
            this.a = a;
            this.id = id;
            this.index = index;
            this.out = out;
        }

        String type() {
            return text(a.get("type"));
        }

        void add(String field, String message) {
            out.add(new Problem(id, index, field, message));
        }
    }

    private static boolean oneOf(JsonElement e, int a, int b) {
        if (!isWhole(e)) return false;
        int v = e.getAsBigDecimal().intValue();
        return v == a || v == b;
    }

    /** A whole number as a JSON number, or as a JSON string of digits. */
    private static boolean wholeText(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) return false;
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isNumber()) return isWhole(p) && p.getAsBigDecimal().signum() >= 0;
        return p.isString() && p.getAsString().matches("[0-9]+");
    }

    private static boolean isWhole(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return false;
        BigDecimal d = e.getAsBigDecimal();
        return d.signum() == 0 || d.stripTrailingZeros().scale() <= 0;
    }

    private static String text(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) return null;
        return e.getAsString();
    }

    private static boolean hasBreak(String s) {
        return s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0;
    }

    private static boolean regexOk(String p) {
        try {
            Pattern.compile(p);
            return true;
        } catch (PatternSyntaxException e) {
            return false;
        }
    }

    private static boolean equal(JsonElement a, JsonElement b) {
        return a == null ? b == null : a.equals(b);
    }

    private static Set<String> keyNames() {
        Set<String> n = keyNames;
        if (n == null) {
            n = new HashSet<String>();
            for (Field f : java.awt.event.KeyEvent.class.getFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == int.class && f.getName().startsWith("VK_")) {
                    n.add(f.getName().substring(3));
                }
            }
            keyNames = n;
        }
        return n;
    }
}
