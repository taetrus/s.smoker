package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Delete, rename and duplicate a scenario of a session (F-38, R-92, spec section 9). The files of a scenario are the
 * scenario file, its golden, lint and record log files, each when it exists. A file entry of the suite follows the
 * change; a folder entry does not change. Each operation replaces the undo slot {@link SessionUndo#FILES_SLOT} of the
 * session, and a failure puts back each file that the operation changed. The caller holds the lock {@code changes}.
 */
final class SessionScenarioFiles {

    /** The text of the refusal for the reset scenario of the suite. */
    static final String RESET = "the reset scenario cannot be deleted or renamed";
    /** The text of the refusal for the delete of the last scenario. */
    static final String LAST = "the suite needs one scenario";
    /** The text of the refusal for a scenario whose files the undo slot cannot hold (owner decision D-2). */
    static final String OUTSIDE = "the scenario is outside the session folder and cannot be taken back";

    private static final String LOG_EXT = ".record.log";

    /** Test hook: gets each file directly before the operation changes it. Null in production. */
    static volatile Consumer<Path> changeHook;

    /** The answer of an operation. */
    static final class Result {
        /** The deleted key, or the new key of a rename or a duplicate. */
        String key;
        /** The names of the files that the operation deleted or made. */
        List<String> files = new ArrayList<String>();
        boolean suiteChanged;
    }

    private interface Work {
        void run() throws IOException;
    }

    private SessionScenarioFiles() {
    }

    /**
     * @throws SessionData.NotFound (404) when the key is not in the suite
     * @throws SessionWrite.Refused (409) for a run or a recording in progress, the reset scenario, the last scenario
     */
    static Result delete(SessionFile s, String sessionId, String key, SessionUndo undo, UiRuns runs) throws IOException {
        Map<String, Path> keyed = ScenarioViews.keyedFiles(s);
        Path file = source(s, runs, keyed, "delete", key);
        if (keyed.size() == 1) throw new SessionWrite.Refused("delete: " + LAST);
        final List<Path> present = present(family(file));
        JsonObject suite = suiteTree(s, "delete");
        JsonArray list = scenarios(suite);
        JsonArray next = new JsonArray();
        for (int i = 0; i < list.size(); i++) {
            if (!namesFile(s, list.get(i), file)) next.add(list.get(i));
        }
        final JsonObject newSuite = next.size() == list.size() ? null : suite;
        if (newSuite != null) newSuite.add("scenarios", next);
        Result r = new Result();
        r.key = key;
        for (Path p : present) r.files.add(p.getFileName().toString());
        r.suiteChanged = newSuite != null;
        List<Path> files = new ArrayList<Path>(family(file.toAbsolutePath().normalize()));
        if (newSuite != null) files.add(s.suite);
        run(s, sessionId, undo, "delete", "deleted the scenario " + key, key, key, files, () -> {
            for (Path p : present) {
                hook(p);
                Files.delete(p);
            }
            writeSuite(s, newSuite);
        });
        undo.drop(sessionId, SessionUndo.scenarioSlot(key));
        return r;
    }

    /**
     * @throws SessionIgnore.Invalid (400, field {@code name}) for a name that breaks the rule of a new scenario
     * @throws SessionWrite.Refused (409; field {@code name} when the new name exists) as {@link #delete}, without the last-scenario rule
     */
    static Result rename(SessionFile s, String sessionId, String key, String name, SessionUndo undo, UiRuns runs) throws IOException {
        Map<String, Path> keyed = ScenarioViews.keyedFiles(s);
        Path file = source(s, runs, keyed, "rename", key);
        checkName(keyed, "rename", name, file.getParent());
        JsonObject tree = scenarioTree(file, "rename");
        final JsonObject renamed;
        if (isText(tree.get("name"), key)) {
            renamed = tree.deepCopy();
            renamed.addProperty("name", name);
        } else {
            renamed = null;
        }
        final List<Path> from = present(family(file));
        final List<Path> to = counterparts(from, file, name);
        final JsonObject newSuite = suiteWithRename(s, "rename", file, name);
        Result r = result(name, to, newSuite);
        List<Path> files = new ArrayList<Path>(family(file.toAbsolutePath().normalize()));
        files.addAll(family(file.toAbsolutePath().normalize().resolveSibling(name + ".json")));
        if (newSuite != null) files.add(s.suite);
        run(s, sessionId, undo, "rename", "renamed the scenario " + key + " to " + name, name, key, files, () -> {
            for (int i = 0; i < from.size(); i++) {
                hook(from.get(i));
                if (i == 0 && renamed != null) {
                    Json.writeAtomic(to.get(i), renamed);
                    Files.delete(from.get(i));
                } else {
                    Files.move(from.get(i), to.get(i));
                }
            }
            writeSuite(s, newSuite);
        });
        undo.drop(sessionId, SessionUndo.scenarioSlot(key));
        return r;
    }

    /**
     * Copies the files to the new name; the copy of the scenario file gets the new name in {@code name}. The reset
     * scenario can be copied.
     *
     * @throws SessionIgnore.Invalid (400) and SessionWrite.Refused (409) as {@link #rename}
     */
    static Result duplicate(SessionFile s, String sessionId, String key, String name, SessionUndo undo, UiRuns runs) throws IOException {
        SessionWrite.noRun(s, runs, "duplicate");
        SessionWrite.noRecording(s, runs, "duplicate");
        Map<String, Path> keyed = ScenarioViews.keyedFiles(s);
        Path file = keyed.get(key);
        if (file == null) throw new SessionData.NotFound("duplicate: no scenario " + key);
        checkName(keyed, "duplicate", name, file.getParent());
        final JsonObject copy = scenarioTree(file, "duplicate").deepCopy();
        copy.addProperty("name", name);
        final List<Path> from = present(family(file));
        final List<Path> to = counterparts(from, file, name);
        final JsonObject newSuite = suiteWithCopy(s, file, name);
        Result r = result(name, to, newSuite);
        List<Path> files = new ArrayList<Path>(family(file.toAbsolutePath().normalize().resolveSibling(name + ".json")));
        if (newSuite != null) files.add(s.suite);
        run(s, sessionId, undo, "duplicate", "duplicated the scenario " + key + " as " + name, name, null, files, () -> {
            for (int i = 0; i < from.size(); i++) {
                hook(to.get(i));
                if (i == 0) {
                    Json.writeAtomic(to.get(i), copy);
                } else {
                    Files.copy(from.get(i), to.get(i));
                }
            }
            writeSuite(s, newSuite);
        });
        return r;
    }

    /**
     * Takes back the last delete, rename or duplicate of the session.
     *
     * @return the key that exists again, or null after the undo of a duplicate
     * @throws SessionData.NotFound (404) for an empty slot
     * @throws SessionWrite.Refused (409) for a run or a recording in progress, or a file that changed after the operation
     */
    static String undo(SessionFile s, String sessionId, SessionUndo undo, UiRuns runs) throws IOException {
        SessionWrite.noRun(s, runs, "undo");
        SessionWrite.noRecording(s, runs, "undo");
        Predicate<Path> allowed = slotFiles(s);
        SessionUndo.Info info = undo.info(sessionId, SessionUndo.FILES_SLOT, allowed);
        if (info == null) throw new SessionData.NotFound("undo: no change to take back");
        undo.undo(sessionId, SessionUndo.FILES_SLOT, allowed);
        // The new key of a rename or a duplicate is gone: its address is gone too.
        if (("rename".equals(info.what) || "duplicate".equals(info.what)) && info.key != null) {
            undo.drop(sessionId, SessionUndo.scenarioSlot(info.key));
        }
        return info.restores;
    }

    /** The part {@code scenarioFilesUndo} of the session detail, or null when the slot is empty. */
    static ApiReplies.FilesUndo undoState(SessionFile s, String sessionId, SessionUndo undo) {
        SessionUndo.Info info = undo.info(sessionId, SessionUndo.FILES_SLOT, slotFiles(s));
        if (info == null) return null;
        ApiReplies.FilesUndo u = new ApiReplies.FilesUndo();
        u.what = info.what;
        u.key = info.key;
        u.at = info.at;
        return u;
    }

    /**
     * The files that the slot of a session can name: the suite file, and the files in the session folder, in the folder
     * of the suite and in the folder of each scenario. A slot of another folder with the same session id counts as empty.
     */
    static Predicate<Path> slotFiles(SessionFile s) {
        final Path suite = s.suite.toAbsolutePath().normalize();
        final Set<Path> dirs = new HashSet<Path>();
        dirs.add(s.folder.toAbsolutePath().normalize());
        dirs.add(suite.getParent());
        for (Path f : ScenarioViews.keyedFiles(s).values()) dirs.add(f.toAbsolutePath().normalize().getParent());
        return p -> {
            if (p.equals(suite)) return true;
            for (Path d : dirs) {
                if (p.startsWith(d)) return true;
            }
            return false;
        };
    }

    /**
     * The checks of a delete and a rename: no run, no recording, a known key, not the reset scenario, and a file in the
     * session folder or in the folder of the suite. The undo slot holds a file only in these folders (see
     * {@link #slotFiles}); a file in another folder can be the last scenario there, so its undo would read as empty.
     */
    private static Path source(SessionFile s, UiRuns runs, Map<String, Path> keyed, String area, String key) throws IOException {
        SessionWrite.noRun(s, runs, area);
        SessionWrite.noRecording(s, runs, area);
        Path file = keyed.get(key);
        if (file == null) throw new SessionData.NotFound(area + ": no scenario " + key);
        Path f = file.toAbsolutePath().normalize();
        if (f.equals(s.resetScenarioFile())) throw new SessionWrite.Refused(area + ": " + RESET);
        if (!f.startsWith(s.folder.toAbsolutePath().normalize()) && !f.startsWith(s.suite.toAbsolutePath().normalize().getParent())) {
            throw new SessionWrite.Refused(area + ": " + OUTSIDE);
        }
        return file;
    }

    /**
     * The rule of {@code newScenario} of a recording, then no key and no file of the new name in the folder, also when
     * only the case differs. The file check reads the folder, so it holds on a file system that ignores the case too.
     */
    private static void checkName(Map<String, Path> keyed, String area, String name, Path dir) throws IOException {
        if (name != null && name.startsWith("--")) {
            throw new SessionIgnore.Invalid(area + ": " + RecordSession.dashesText(name), "name"); // F-61
        }
        if (name == null || !RecordSession.NAME.matcher(name).matches()) {
            throw new SessionIgnore.Invalid(area + ": the name \"" + name + "\" is not valid: use 1 to 64 letters, digits, - and _", "name");
        }
        if (SessionRuns.isReserved(name)) {
            throw new SessionIgnore.Invalid(area + ": the name \"" + name + "\" is reserved: a run folder uses it", "name");
        }
        String low = name.toLowerCase(Locale.ROOT);
        for (String k : keyed.keySet()) {
            if (k.toLowerCase(Locale.ROOT).equals(low)) throw new SessionWrite.Refused(area + ": the scenario " + k + " exists", "name");
        }
        Set<String> targets = new HashSet<String>();
        for (Path p : family(dir.resolve(name + ".json"))) targets.add(p.getFileName().toString().toLowerCase(Locale.ROOT));
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                if (targets.contains(p.getFileName().toString().toLowerCase(Locale.ROOT))) {
                    throw new SessionWrite.Refused(area + ": the file " + p.getFileName() + " exists", "name");
                }
            }
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
    }

    /** The scenario file, its golden, lint and record log files, in this order (spec section 9.2). */
    private static List<Path> family(Path scenario) {
        String key = CommandOptions.stripExt(scenario.getFileName().toString());
        return Arrays.asList(scenario, ScenarioFiles.goldenPath(scenario), ScenarioFiles.lintPath(scenario),
                scenario.resolveSibling(key + LOG_EXT));
    }

    /** The files that exist. The scenario file is first. */
    private static List<Path> present(List<Path> files) {
        List<Path> out = new ArrayList<Path>();
        for (Path p : files) {
            if (Files.isRegularFile(p)) out.add(p.toAbsolutePath().normalize());
        }
        return out;
    }

    /** The file of the new name for each file of {@code from}, in the same order. */
    private static List<Path> counterparts(List<Path> from, Path scenario, String name) {
        List<Path> oldFamily = family(scenario.toAbsolutePath().normalize());
        List<Path> newFamily = family(scenario.toAbsolutePath().normalize().resolveSibling(name + ".json"));
        List<Path> out = new ArrayList<Path>();
        for (Path p : from) out.add(newFamily.get(oldFamily.indexOf(p)));
        return out;
    }

    private static Result result(String key, List<Path> files, JsonObject newSuite) {
        Result r = new Result();
        r.key = key;
        for (Path p : files) r.files.add(p.getFileName().toString());
        r.suiteChanged = newSuite != null;
        return r;
    }

    /**
     * Begins the undo slot, does the work and commits the slot. The slot holds each file of {@code files}, also each
     * file that is absent: a file that comes later with one of these names makes the undo refuse. A failure puts back
     * each file; when a file cannot be put back, the error names it and the folder that keeps its old bytes.
     */
    private static void run(SessionFile s, String sessionId, SessionUndo undo, String what, String text, String pageKey,
                            String restoredKey, List<Path> files, Work work) throws IOException {
        SessionUndo.Pending pending = undo.begin(sessionId, SessionUndo.FILES_SLOT, what, text, files).keys(pageKey, restoredKey);
        try {
            work.run();
            pending.commit();
        } catch (IOException | RuntimeException e) {
            SessionUndo.Lost lost = pending.putBack();
            if (lost == null) throw e;
            StringBuilder names = new StringBuilder();
            for (Path p : lost.files) names.append(names.length() == 0 ? "" : ", ").append(p);
            throw new IOException(what + ": " + (e.getMessage() == null ? e.toString() : e.getMessage())
                    + ". These files were not put back: " + names + ". Their old bytes are in " + lost.kept, e);
        }
    }

    private static void hook(Path p) {
        Consumer<Path> h = changeHook;
        if (h != null) h.accept(p);
    }

    private static JsonObject scenarioTree(Path file, String area) throws IOException {
        try {
            JsonElement tree = Json.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (tree != null && tree.isJsonObject()) return tree.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new SessionWrite.Refused(area + ": " + file.getFileName() + ": " + e.getMessage());
        }
        throw new SessionWrite.Refused(area + ": " + file.getFileName() + ": not a JSON object.");
    }

    private static boolean isText(JsonElement e, String text) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && text.equals(e.getAsString());
    }

    private static JsonObject suiteTree(SessionFile s, String area) throws IOException {
        try {
            JsonElement tree = Json.readTree(s.suite);
            if (tree != null && tree.isJsonObject() && tree.getAsJsonObject().get("scenarios") != null
                    && tree.getAsJsonObject().get("scenarios").isJsonArray()) {
                return tree.getAsJsonObject();
            }
        } catch (IOException | RuntimeException e) {
            throw new SessionWrite.Refused(area + ": the suite file is not readable");
        }
        throw new SessionWrite.Refused(area + ": the suite file is not readable");
    }

    private static JsonArray scenarios(JsonObject suite) {
        return suite.getAsJsonArray("scenarios");
    }

    /** True when the entry is a text that names this file (a file entry, not a folder entry). */
    private static boolean namesFile(SessionFile s, JsonElement entry, Path file) {
        if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) return false;
        try {
            Path p = s.suite.getParent().resolve(entry.getAsString()).toAbsolutePath().normalize();
            return p.equals(file.toAbsolutePath().normalize()) && !Files.isDirectory(p);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The entry text for the new file in the written form of the old entry: the same folder text, the new file name. */
    private static String entryFor(SessionFile s, String oldText, Path oldFile, Path newFile) {
        String oldName = oldFile.getFileName().toString();
        if (oldText.endsWith(oldName)) {
            String head = oldText.substring(0, oldText.length() - oldName.length());
            if (head.isEmpty() || head.endsWith("/") || head.endsWith("\\")) return head + newFile.getFileName();
        }
        return s.suite.getParent().relativize(newFile).toString().replace('\\', '/');
    }

    /** The suite with each file entry of {@code file} replaced, or null when no entry names it. */
    private static JsonObject suiteWithRename(SessionFile s, String area, Path file, String name) throws IOException {
        JsonObject suite = suiteTree(s, area);
        JsonArray list = scenarios(suite);
        Path newFile = file.resolveSibling(name + ".json");
        boolean changed = false;
        JsonArray next = new JsonArray();
        for (int i = 0; i < list.size(); i++) {
            JsonElement e = list.get(i);
            if (namesFile(s, e, file)) {
                next.add(entryFor(s, e.getAsString(), file, newFile));
                changed = true;
            } else {
                next.add(e);
            }
        }
        if (!changed) return null;
        suite.add("scenarios", next);
        return suite;
    }

    /** The suite with an entry of the copy directly after the first file entry of {@code file}, or null when no entry names it. */
    private static JsonObject suiteWithCopy(SessionFile s, Path file, String name) throws IOException {
        JsonObject suite = suiteTree(s, "duplicate");
        JsonArray list = scenarios(suite);
        Path newFile = file.resolveSibling(name + ".json");
        boolean added = false;
        JsonArray next = new JsonArray();
        for (int i = 0; i < list.size(); i++) {
            JsonElement e = list.get(i);
            next.add(e);
            if (!added && namesFile(s, e, file)) {
                next.add(entryFor(s, e.getAsString(), file, newFile));
                added = true;
            }
        }
        if (!added) return null;
        suite.add("scenarios", next);
        return suite;
    }

    /** Writes the changed suite with the writer of {@link SessionEdit}. Null writes nothing. */
    private static void writeSuite(SessionFile s, JsonObject suite) throws IOException {
        if (suite == null) return;
        hook(s.suite);
        Json.writeAtomic(s.suite, suite);
    }
}
