package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;
import smoker.core.io.ScenarioCheck;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.JobResult;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;
import smoker.core.model.WindowKey;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The scenario editor of the web UI (WP-12, R-60): the data of the page, the components to select and the save with
 * the golden rule. The rules are in the design, sections 7.1 to 7.5. The caller holds the lock {@code changes} for a
 * save. A save builds the new tree from the tree of the file, so each field that the tool does not know stays.
 */
final class SessionScenarioEdit {

    /** The fields of the scenario that a save can change. Each other top-level field stays as it is in the file. */
    private static final List<String> EDITABLE = Arrays.asList(
            "description", "skip", "skipReason", "startupTimeoutMs", "quietMs", "stepTimeoutMs", "ignore", "steps");
    private static final Pattern STEP_ID = Pattern.compile("s([0-9]{3,})");
    private static final String CHANGED = "scenario: the file changed on the disk. Load the page again.";

    /** The data of the page ({@code ScenarioEdit}). Null fields are absent in the JSON. */
    static final class EditData {
        /** The SHA-256 of the bytes of the file, lower-case hex. */
        String version;
        /** The JSON tree of the file, with each field. */
        JsonObject scenario;
        /** The ids of the steps that have a golden now. */
        List<String> golden;
        boolean canSave;
        String reason;
    }

    /** A new tree that the check refuses: status 400 with {@code fields}. */
    static final class Invalid extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        final transient List<ScenarioCheck.Problem> fields;

        Invalid(List<ScenarioCheck.Problem> fields) {
            this("scenario", fields);
        }

        /** @param area the prefix of the message, for example {@code ignore} (F-35) */
        Invalid(String area, List<ScenarioCheck.Problem> fields) {
            super(area + ": " + fields.get(0));
            this.fields = fields;
        }
    }

    /** The answer of a save or a dry run ({@code SaveResult}). */
    static final class Saved {
        boolean saved;
        List<String> goldenRemoved = new ArrayList<String>();
        List<NewId> ids = new ArrayList<NewId>();
        /** The data of the page for the new file; only after a write. */
        EditData edit;
    }

    /** The position of a new step and its id. */
    static final class NewId {
        int index;
        String id;

        NewId(int index, String id) {
            this.index = index;
            this.id = id;
        }
    }

    /** The components to select ({@code Components}). */
    static final class Components {
        /** {@code golden}, {@code run} or {@code none}. */
        String source;
        String step;
        /** {@code before} or {@code after}. */
        String position;
        List<String> windows = new ArrayList<String>();
        List<ComponentEntry> components = new ArrayList<ComponentEntry>();
        /** The number of component nodes that are not in the list. */
        int unnamed;
    }

    /** One component with a name ({@code ComponentEntry}). */
    static final class ComponentEntry {
        String name;
        String type;
        String window;
        String text;
        Boolean notUnique;
        List<String> items;
        List<List<String>> cells;
        Integer rowCount;
        Integer itemCount;
        /** The WAIT_FOR attributes that the node has, as texts. */
        Map<String, String> values;
    }

    private SessionScenarioEdit() {
    }

    // ---- data of the page (spec 7.1) ----

    /** @throws SessionWrite.Refused (409) with the text of the reader when {@code readScenario} refuses the file */
    static EditData load(SessionFile s, String key, UiRuns runs) throws IOException {
        Path file = fileOf(s, key);
        byte[] bytes = Files.readAllBytes(file);
        readScenario(file);
        EditData d = new EditData();
        d.version = sha256(bytes);
        d.scenario = treeOf(file, bytes);
        d.golden = new ArrayList<String>();
        d.canSave = true;
        try {
            d.golden.addAll(readGolden(file).keySet());
        } catch (SessionWrite.Refused e) {
            d.canSave = false;
            d.reason = e.getMessage();
        }
        if (runs.sessionRunning(SessionFile.runs(s.folder))) {
            d.canSave = false;
            d.reason = "scenario: a run of this session is in progress";
        } else if (runs.sessionRecording(s.folder)) {
            d.canSave = false;
            d.reason = SessionWrite.recordingText("scenario");
        }
        return d;
    }

    // ---- save (spec 7.3) ----

    static Saved save(SessionFile s, String sessionId, String key, JsonObject body, SessionUndo undo, UiRuns runs)
            throws IOException {
        JsonElement v = body.get("version");
        if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("scenario: version must be a text");
        }
        boolean dryRun = false;
        JsonElement dry = body.get("dryRun");
        if (dry != null && !dry.isJsonNull()) {
            if (!dry.isJsonPrimitive() || !dry.getAsJsonPrimitive().isBoolean()) {
                throw new IllegalArgumentException("scenario: dryRun must be true or false");
            }
            dryRun = dry.getAsBoolean();
        }
        JsonElement scElement = body.get("scenario");
        if (scElement == null || !scElement.isJsonObject()) throw new IllegalArgumentException("scenario: scenario must be an object");
        JsonObject edited = scElement.getAsJsonObject();
        for (String name : edited.keySet()) {
            if (!EDITABLE.contains(name)) throw new IllegalArgumentException("scenario: the field " + name + " cannot change here");
        }
        JsonElement bodySteps = edited.get("steps");
        if (bodySteps != null && !bodySteps.isJsonArray()) throw new IllegalArgumentException("scenario: steps must be a list");

        // 1. no run and no recording; 2. the version
        SessionWrite.noRun(s, runs, "scenario");
        SessionWrite.noRecording(s, runs, "scenario");
        Path file = fileOf(s, key);
        byte[] bytes = Files.readAllBytes(file);
        if (!sha256(bytes).equals(v.getAsString())) throw new SessionWrite.Refused(CHANGED);
        Scenario oldScenario = readScenario(file);
        LinkedHashMap<String, Snapshot> golden = readGolden(file);
        JsonObject old = treeOf(file, bytes);

        // 3. the new tree; 4. the ids
        JsonObject next = old.deepCopy();
        for (String name : EDITABLE) {
            JsonElement e = edited.get(name);
            if (e != null && name.equals("ignore") && e.isJsonObject() && old.get(name) != null && old.get(name).isJsonObject()) {
                // The lists of the page go into the ignore object of the file: a field that the page does not know stays.
                JsonObject merged = old.getAsJsonObject(name).deepCopy();
                for (Map.Entry<String, JsonElement> list : e.getAsJsonObject().entrySet()) merged.add(list.getKey(), list.getValue().deepCopy());
                next.add(name, merged);
            } else if (e != null && !e.isJsonNull()) next.add(name, e.deepCopy());
            else if (name.equals("description")) next.remove(name);
        }
        // F-38: as the skip request, a false skip and an empty reason leave no key in the file.
        if (isPrimitive(next.get("skip"), false)) next.remove("skip");
        if (isPrimitive(next.get("skipReason"), "")) next.remove("skipReason");
        JsonArray oldSteps = stepsOf(old);
        JsonArray steps = stepsOf(next);
        Saved out = new Saved();
        out.ids = giveIds(oldSteps, steps);
        for (NewId n : out.ids) steps.set(n.index, withId(steps.get(n.index).getAsJsonObject(), n.id));
        if (next.equals(old)) return out;
        JsonElement nextSkip = next.get("skip");
        if (nextSkip != null && nextSkip.isJsonPrimitive() && nextSkip.getAsJsonPrimitive().isBoolean() && nextSkip.getAsBoolean()
                && file.toAbsolutePath().normalize().equals(s.resetScenarioFile())) {
            throw new SessionWrite.Refused("scenario: " + SessionScenarioSkip.RESET);
        }

        // 5. the check; 6. the golden rule
        List<ScenarioCheck.Problem> problems = ScenarioCheck.check(old, next);
        if (!problems.isEmpty()) {
            // The page knows a new step by its place: it sent the step without an id.
            for (ScenarioCheck.Problem p : problems) {
                for (NewId n : out.ids) {
                    if (n.id.equals(p.step)) {
                        p.step = null;
                        p.index = n.index;
                    }
                }
            }
            throw new Invalid(problems);
        }
        Set<String> keep = keeps(oldSteps, steps, golden.keySet());
        LinkedHashMap<String, Snapshot> nextGolden = new LinkedHashMap<String, Snapshot>();
        Set<String> nextIds = new HashSet<String>();
        for (JsonElement e : steps) {
            String id = idOf(e);
            if (id == null) continue;
            nextIds.add(id);
            if (keep.contains(id)) nextGolden.put(id, golden.get(id));
        }
        for (String id : golden.keySet()) {
            if (nextIds.contains(id) && !keep.contains(id)) out.goldenRemoved.add(id);
        }
        // 7. the dry run
        if (dryRun) return out;

        // 8. the copy; 9. the golden first, then the scenario
        boolean goldenChanges = !new ArrayList<String>(nextGolden.keySet()).equals(new ArrayList<String>(golden.keySet()));
        Path goldenFile = ScenarioFiles.goldenPath(file);
        SessionUndo.Pending pending = undo.begin(sessionId, SessionUndo.scenarioSlot(key), "edit", "saved the scenario",
                Arrays.asList(file, goldenFile));
        try {
            if (goldenChanges) {
                if (nextGolden.isEmpty()) {
                    Files.deleteIfExists(goldenFile);
                } else {
                    String name = oldScenario.name != null ? oldScenario.name : CommandOptions.stripExt(file.getFileName().toString());
                    ScenarioFiles.writeGoldenAtomic(file, name, nextGolden);
                }
            }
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
        // 10. the answer. The write is done: a reload that fails (the file changed again) gives the answer without the page data.
        out.saved = true;
        try {
            out.edit = load(s, key, runs);
        } catch (IOException | RuntimeException e) {
            out.edit = null;
        }
        return out;
    }

    /** The ids of the steps of next that keep their golden (spec section 7.4). Pure. */
    static Set<String> keeps(JsonArray oldSteps, JsonArray nextSteps, Set<String> hasGolden) {
        Map<String, JsonElement> oldAction = new HashMap<String, JsonElement>();
        List<String> oldIds = new ArrayList<String>();
        for (JsonElement e : oldSteps) {
            String id = idOf(e);
            oldIds.add(id);
            if (id != null && !oldAction.containsKey(id)) oldAction.put(id, e.getAsJsonObject().get("action"));
        }
        Set<String> common = new HashSet<String>();
        for (JsonElement e : nextSteps) {
            String id = idOf(e);
            if (id != null && oldAction.containsKey(id)) common.add(id);
        }
        Map<String, Set<String>> oldBefore = new HashMap<String, Set<String>>();
        Set<String> seen = new HashSet<String>();
        for (String id : oldIds) {
            if (id == null || !common.contains(id)) continue;
            if (!oldBefore.containsKey(id)) oldBefore.put(id, new HashSet<String>(seen));
            seen.add(id);
        }
        Set<String> out = new LinkedHashSet<String>();
        seen.clear();
        for (int i = 0; i < nextSteps.size(); i++) {
            String id = idOf(nextSteps.get(i));
            if (id == null || !common.contains(id)) continue;
            boolean keep = hasGolden.contains(id)
                    && equal(nextSteps.get(i).getAsJsonObject().get("action"), oldAction.get(id))
                    && seen.equals(oldBefore.get(id))
                    && !(i + 1 < nextSteps.size() && isWaitFor(nextSteps.get(i + 1)));
            if (keep) out.add(id);
            seen.add(id);
        }
        return out;
    }

    /** Gives an id to each step of next without one (spec section 7.5). Pure. */
    static List<NewId> giveIds(JsonArray oldSteps, JsonArray nextSteps) {
        long highest = Math.max(highest(oldSteps), highest(nextSteps));
        List<NewId> out = new ArrayList<NewId>();
        for (int i = 0; i < nextSteps.size(); i++) {
            JsonElement e = nextSteps.get(i);
            if (!e.isJsonObject() || !withoutId(e.getAsJsonObject())) continue;
            highest++;
            out.add(new NewId(i, String.format(Locale.ROOT, "s%03d", highest)));
        }
        return out;
    }

    // ---- components (spec 7.2) ----

    static Components components(SessionFile s, String key, String before, UiRuns runs) throws IOException {
        Path file = fileOf(s, key);
        Scenario sc = readScenario(file);
        List<String> ids = new ArrayList<String>();
        for (Step st : ScenarioViews.steps(sc)) {
            if (st.id != null) ids.add(st.id);
        }
        int at = ids.size();
        if (before != null && !before.isEmpty()) {
            at = ids.indexOf(before);
            if (at < 0) throw new SessionData.NotFound("scenario: no step " + before);
        }
        Map<String, Snapshot> golden;
        try {
            golden = readGolden(file);
        } catch (SessionWrite.Refused e) {
            golden = Collections.emptyMap();
        }
        Map<String, Snapshot> run = newestRun(s, key);
        List<Pattern> windowKeys = WindowKey.compile(sc.windowKeys);
        for (int i = at - 1; i >= 0; i--) {
            if (golden.containsKey(ids.get(i))) return of("golden", ids.get(i), "before", golden.get(ids.get(i)), sc, windowKeys);
        }
        for (int i = at - 1; i >= 0; i--) {
            if (run.containsKey(ids.get(i))) return of("run", ids.get(i), "before", run.get(ids.get(i)), sc, windowKeys);
        }
        for (int i = at; i < ids.size(); i++) {
            if (golden.containsKey(ids.get(i))) return of("golden", ids.get(i), "after", golden.get(ids.get(i)), sc, windowKeys);
            if (run.containsKey(ids.get(i))) return of("run", ids.get(i), "after", run.get(ids.get(i)), sc, windowKeys);
        }
        Components none = new Components();
        none.source = "none";
        none.position = "before";
        return none;
    }

    /** The snapshots of the newest run that has a usable result for the key, by step id. Empty when no run has one. */
    private static Map<String, Snapshot> newestRun(SessionFile s, String key) {
        Map<String, Snapshot> out = new HashMap<String, Snapshot>();
        List<Path> folders = SessionRuns.list(s.runs());
        for (int i = folders.size() - 1; i >= 0; i--) {
            JobResult job = RunFiles.readJob(folders.get(i));
            if (job == null) continue;
            for (JobResult.Scenario js : job.scenarios) {
                if (!RunFiles.usableResult(js) || !js.key.equals(key) || !SessionApprove.usableEntry(folders.get(i), js)) continue;
                RunResult rr = RunFiles.readRunResult(folders.get(i), js.dir);
                if (rr == null) continue;
                for (RunResult.StepResult sr : rr.steps) {
                    if (sr != null && sr.stepId != null && sr.actual != null) out.put(sr.stepId, sr.actual);
                }
                return out;
            }
        }
        return out;
    }

    private static Components of(String source, String step, String position, Snapshot snap, Scenario sc, List<Pattern> windowKeys) {
        Components c = new Components();
        c.source = source;
        c.step = step;
        c.position = position;
        List<NodeSnapshot> nodes = new ArrayList<NodeSnapshot>();
        for (NodeSnapshot n : snap.nodes) {
            if (n != null && n.path != null) nodes.add(n);
        }
        Collections.sort(nodes, new Comparator<NodeSnapshot>() {
            @Override
            public int compare(NodeSnapshot a, NodeSnapshot b) {
                return a.path.compareTo(b.path);
            }
        });
        // A window node has a path of one part; the nodes of its components follow it and start with "<part>/".
        Map<String, List<NodeSnapshot>> byName = new LinkedHashMap<String, List<NodeSnapshot>>();
        Map<String, String> windowOf = new HashMap<String, String>();
        String part = null;
        String window = null;
        for (NodeSnapshot n : nodes) {
            if (part == null || !n.path.startsWith(part + "/")) {
                part = n.path;
                window = windowEntry(n, sc, windowKeys);
                if (!c.windows.contains(window)) c.windows.add(window);
                continue;
            }
            if (n.name == null || n.name.isEmpty()) {
                c.unnamed++;
                continue;
            }
            String k = part + "\n" + n.name;
            List<NodeSnapshot> same = byName.get(k);
            if (same == null) {
                same = new ArrayList<NodeSnapshot>();
                byName.put(k, same);
                windowOf.put(k, window);
            }
            same.add(n);
        }
        for (Map.Entry<String, List<NodeSnapshot>> e : byName.entrySet()) {
            List<NodeSnapshot> same = e.getValue();
            NodeSnapshot first = same.get(0);
            if (same.size() > 1 && first.name.startsWith("@")) {
                // the agent does not use an automatic name that is not unique (Locators)
                c.unnamed += same.size();
                continue;
            }
            ComponentEntry ce = entry(first, windowOf.get(e.getKey()));
            if (same.size() > 1) {
                ce.notUnique = Boolean.TRUE;
                c.unnamed += same.size() - 1;
            }
            c.components.add(ce);
        }
        return c;
    }

    /** The form that the recorder writes to {@code windowTitle}: the key of the title, else the window part. */
    private static String windowEntry(NodeSnapshot w, Scenario sc, List<Pattern> windowKeys) {
        if (w.title != null) {
            for (int i = 0; i < windowKeys.size(); i++) {
                Matcher m = windowKeys.get(i).matcher(w.title);
                if (m.matches()) return sc.windowKeys.get(i).key;
            }
            return w.title;
        }
        String p = w.path;
        if (p.startsWith("[") && p.endsWith("]") && p.length() >= 2) return p.substring(1, p.length() - 1);
        return p;
    }

    private static ComponentEntry entry(NodeSnapshot n, String window) {
        ComponentEntry e = new ComponentEntry();
        e.name = n.name;
        e.type = n.type;
        e.window = window;
        e.text = n.text;
        e.items = n.items;
        e.cells = n.cells;
        e.rowCount = n.rowCount;
        e.itemCount = n.itemCount;
        Map<String, String> values = new LinkedHashMap<String, String>();
        put(values, "text", n.text);
        put(values, "title", n.title);
        put(values, "visible", n.visible);
        put(values, "enabled", n.enabled);
        put(values, "selected", n.selected);
        put(values, "rowCount", n.rowCount);
        put(values, "itemCount", n.itemCount);
        put(values, "selectedIndex", n.selectedIndex);
        e.values = values;
        return e;
    }

    private static void put(Map<String, String> values, String name, Object value) {
        if (value != null) values.put(name, String.valueOf(value));
    }

    // ---- files ----

    private static Path fileOf(SessionFile s, String key) {
        Path file = key == null ? null : ScenarioViews.keyedFiles(s).get(key);
        if (file == null) throw new SessionData.NotFound("scenario: no scenario " + key);
        return file;
    }

    /** @throws SessionWrite.Refused with the text of the reader */
    private static Scenario readScenario(Path file) throws SessionWrite.Refused {
        try {
            return ScenarioFiles.readScenario(file);
        } catch (IllegalArgumentException e) {
            throw new SessionWrite.Refused(e.getMessage());
        } catch (RuntimeException e) {
            // a JSON syntax error of a damaged file
            throw new SessionWrite.Refused("scenario: " + file.getFileName() + ": " + e.getMessage());
        } catch (IOException e) {
            throw new SessionWrite.Refused("scenario: " + file.getFileName() + ": " + e);
        }
    }

    /** @throws SessionWrite.Refused with the text of the reader for a damaged golden file */
    private static LinkedHashMap<String, Snapshot> readGolden(Path file) throws SessionWrite.Refused {
        Path g = ScenarioFiles.goldenPath(file);
        try {
            return ScenarioFiles.readGolden(file);
        } catch (IllegalArgumentException e) {
            throw new SessionWrite.Refused(e.getMessage());
        } catch (RuntimeException e) {
            throw new SessionWrite.Refused("scenario: " + g.getFileName() + ": " + e.getMessage());
        } catch (IOException e) {
            throw new SessionWrite.Refused("scenario: " + g.getFileName() + ": " + e);
        }
    }

    /** The tree of the bytes; {@code readScenario} accepted the file, so it is an object. */
    private static JsonObject treeOf(Path file, byte[] bytes) throws SessionWrite.Refused {
        try {
            JsonElement tree = Json.parse(new String(bytes, StandardCharsets.UTF_8));
            if (tree != null && tree.isJsonObject()) return tree.getAsJsonObject();
        } catch (RuntimeException e) {
            // the file changed between the two reads
        }
        throw new SessionWrite.Refused("scenario: " + file.getFileName() + ": not a JSON object.");
    }

    private static JsonArray stepsOf(JsonObject tree) {
        JsonElement e = tree.get("steps");
        if (e != null && e.isJsonArray()) return e.getAsJsonArray();
        JsonArray a = new JsonArray();
        tree.add("steps", a);
        return a;
    }

    private static String idOf(JsonElement step) {
        if (step == null || !step.isJsonObject()) return null;
        JsonElement id = step.getAsJsonObject().get("id");
        if (id == null || !id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString() || id.getAsString().isEmpty()) return null;
        return id.getAsString();
    }

    private static boolean withoutId(JsonObject step) {
        JsonElement id = step.get("id");
        return id == null || id.isJsonNull() || (id.isJsonPrimitive() && id.getAsJsonPrimitive().isString() && id.getAsString().isEmpty());
    }

    private static long highest(JsonArray steps) {
        long max = 0;
        for (JsonElement e : steps) {
            String id = idOf(e);
            if (id == null) continue;
            Matcher m = STEP_ID.matcher(id);
            if (!m.matches() || m.group(1).length() > 15) continue;
            max = Math.max(max, Long.parseLong(m.group(1)));
        }
        return max;
    }

    /** The step with the id as its first field. */
    private static JsonObject withId(JsonObject step, String id) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        for (Map.Entry<String, JsonElement> e : step.entrySet()) {
            if (!e.getKey().equals("id")) o.add(e.getKey(), e.getValue());
        }
        return o;
    }

    private static boolean isWaitFor(JsonElement step) {
        if (step == null || !step.isJsonObject()) return false;
        JsonElement a = step.getAsJsonObject().get("action");
        if (a == null || !a.isJsonObject()) return false;
        JsonElement t = a.getAsJsonObject().get("type");
        return t != null && t.isJsonPrimitive() && "WAIT_FOR".equals(t.getAsString());
    }

    private static boolean equal(JsonElement a, JsonElement b) {
        return a == null ? b == null : a.equals(b);
    }

    private static String sha256(byte[] bytes) {
        try {
            StringBuilder s = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) s.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** True when {@code e} is the boolean or the text {@code value}. */
    private static boolean isPrimitive(JsonElement e, Object value) {
        if (e == null || !e.isJsonPrimitive()) return false;
        com.google.gson.JsonPrimitive p = e.getAsJsonPrimitive();
        if (value instanceof Boolean) return p.isBoolean() && p.getAsBoolean() == (Boolean) value;
        return p.isString() && p.getAsString().equals(value);
    }
}
