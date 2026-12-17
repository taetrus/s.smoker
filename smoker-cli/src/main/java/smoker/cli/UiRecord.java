package smoker.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import smoker.core.io.Json;
import smoker.core.io.JsonLines;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.security.SecureRandom;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Start and stop of a recording by the server (WP-13, R-63, R-66; spec sections 8.1, 8.5 and 8.6). A start clears the
 * record folder and starts {@code record --session} as a child process. A stop makes the file {@code stop-request}. The
 * state of a recording is in the files of the record folder ({@link SessionRecord}). This class keeps only the child
 * that it started. The server does not stop the child when it ends itself: the recording goes on.
 */
final class UiRecord {

    /** A start that the server refuses with status 400: the new name. */
    static final class Invalid extends IOException {
        private static final long serialVersionUID = 1L;
        final String field;

        Invalid(String message, String field) {
            super(message);
            this.field = field;
        }
    }

    /** No answer of the agent came in time (status 504). The command stays in the file. */
    static final class NoAnswer extends IOException {
        private static final long serialVersionUID = 1L;

        NoAnswer() {
            super("record: the application did not answer");
        }
    }

    /** The draft of the recorder cannot be read (status 500). No file of the session changed. */
    static final class Damaged extends IOException {
        private static final long serialVersionUID = 1L;

        Damaged(Throwable cause) {
            super("record: the draft is damaged", cause);
        }
    }

    /** The answer of {@code POST .../record/save} (shared names {@code SaveAnswer}). {@code lint} is absent when null. */
    static final class SaveAnswer {
        boolean saved = true;
        String key;
        int steps;
        int snapshots;
        Integer lint;
        String message;
    }

    /** The answer of the agent to a command. {@code error} and {@code field} are null when absent. */
    static final class Answer {
        /** The id of the command line. */
        String id;
        boolean ok;
        String error;
        String field;
        JsonElement data;
    }

    /** The recording that is in progress. A null field is not in the JSON. */
    static final class Active {
        final String sessionId;
        final String sessionName;
        final String key;

        Active(String sessionId, String sessionName, String key) {
            this.sessionId = sessionId;
            this.sessionName = sessionName;
            this.key = key;
        }
    }

    private static final class Child {
        final Process process;
        final String sessionId;
        final Path sessionFolder;
        final Path folderKey;
        final String key;

        Child(Process process, String sessionId, Path sessionFolder, String key) {
            this.process = process;
            this.sessionId = sessionId;
            this.sessionFolder = sessionFolder;
            this.folderKey = SessionRuns.key(sessionFolder);
            this.key = key;
        }

        boolean alive() {
            return process.isAlive();
        }
    }

    private final SessionList list;
    private final Path agentJar;
    private final UiRuns.Starter starter;
    private final UiRuns runs;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long POLL_MS = 50;
    /** The longest wait for the answer to {@code save} (spec decision 13). A field for the tests. */
    volatile long saveTimeoutMs = 30000;
    private final Object appendLock = new Object();
    private final AtomicReference<Child> child = new AtomicReference<Child>();

    UiRecord(SessionList list, Path agentJar, UiRuns.Starter starter, UiRuns runs) {
        this.list = list;
        this.agentJar = agentJar;
        this.starter = starter;
        this.runs = runs;
    }

    /**
     * Starts a recording (spec section 8.1). The caller holds the lock {@code changes}. Give one of the two names.
     *
     * @param scenarioKey the key of a scenario of the suite, or null
     * @param newName     the name of a new scenario, or null
     * @return the key
     * @throws Invalid (400) for a new name that breaks the rule or exists
     * @throws SessionData.NotFound (404) for a key that is not in the suite
     * @throws UiRuns.Refused (409) for an invalid session, no agent jar, an application in use, no folder entry
     * @throws UiRuns.StartFailed (500) when the folder cannot be made or the child does not start
     */
    synchronized String start(SessionList.Entry e, String scenarioKey, String newName) throws IOException {
        return start(e, scenarioKey, newName, null);
    }

    /**
     * As {@link #start(SessionList.Entry, String, String)} with a build name of the list of {@code GET .../builds}
     * (null or "" is the default). @throws Invalid (400, field build) as for a run
     */
    synchronized String start(SessionList.Entry e, String scenarioKey, String newName, String buildName) throws IOException {
        boolean running = runs.ownApp(e.path);
        if (running && buildName != null && !buildName.isEmpty()) {
            throw new Invalid("record: --build cannot be used with the running application", "build");
        }
        Path build = running ? null : UiRuns.buildOf("record", e, buildName);
        ApiReplies.SessionSummary summary = SessionData.summary(e, runs);
        ApiReplies.RecordPart part = recordPart(summary);
        if ("invalid".equals(part.reason)) throw new UiRuns.Refused(UiRuns.invalidText(summary));
        SessionFile s;
        try {
            s = SessionFile.read(Paths.get(e.path).toAbsolutePath().normalize());
        } catch (IOException | RuntimeException ex) {
            throw new UiRuns.Refused(UiRuns.invalidText(summary));
        }
        boolean isNew = newName != null;
        String key = isNew ? newName : scenarioKey;
        if (key.startsWith("--")) { // the child reads the name as an option (F-58)
            throw new Invalid("record: the name \"" + key + "\" starts with --; the command line reads it as an option",
                    isNew ? "newScenario" : "scenario");
        }
        Map<String, Path> keyed = ScenarioViews.keyedFiles(s);
        if (isNew) {
            for (String k : keyed.keySet()) {
                if (k.toLowerCase(Locale.ROOT).equals(key.toLowerCase(Locale.ROOT))) {
                    throw new Invalid("record: the scenario " + key + " exists", "newScenario");
                }
            }
            if (!RecordSession.NAME.matcher(key).matches()) {
                throw new Invalid("record: the name \"" + key + "\" is not valid: use 1 to 64 letters, digits, - and _", "newScenario");
            }
            if (SessionRuns.isReserved(key)) {
                throw new Invalid("record: the name \"" + key + "\" is reserved: a run folder uses it", "newScenario");
            }
        } else if (keyed.get(key) == null) {
            throw new SessionData.NotFound("record: no scenario " + key);
        }
        if ("active".equals(part.reason)) throw new UiRuns.Refused("record: a recording is in progress");
        if ("activeRun".equals(part.reason)) throw new UiRuns.Refused("record: a run is in progress");
        if ("application".equals(part.reason)) throw new UiRuns.Refused(runs.applicationText("record"));
        if ("machine".equals(part.reason)) throw new UiRuns.Refused("record: the machine is in use");
        if ("noAgent".equals(part.reason)) throw new UiRuns.Refused("record: the server knows no agent jar; start ui with --agent");
        String jarProblem = CodePage.agentJarProblem("record", agentJar);
        if (jarProblem != null) throw new UiRuns.Refused(jarProblem);
        if (isNew && RecordSession.newScenarioFolder(s) == null) {
            throw new UiRuns.Refused("record: the suite names each scenario file. Add a folder to \"scenarios\" in suite.json, then record.");
        }
        Path folder = s.folder.toAbsolutePath().normalize();
        Path record = folder.resolve(RecordSession.FOLDER);
        try {
            Files.createDirectories(record);
            RecordSession.clear(record);
        } catch (IOException ex) {
            throw new UiRuns.StartFailed("record: the record folder cannot be made ready: " + ex, ex);
        }
        List<String> command = new ArrayList<String>();
        command.add("record");
        command.add("--session");
        command.add(folder.toString());
        command.add("--agent");
        command.add(agentJar.toString());
        command.add("--scenario");
        command.add(key);
        if (isNew) command.add("--new");
        command.add("--home");
        command.add(runs.home().toString());
        if (running) {
            command.add("--running");
        } else if (build != null) {
            command.add("--build");
            command.add(build.toString());
        }
        command = UiRuns.childCommand(command);
        Process p;
        try {
            p = starter.start(command, record.resolve(RecordSession.CLI_OUTPUT));
        } catch (IOException | RuntimeException ex) {
            throw new UiRuns.StartFailed("record: the child process did not start: " + ex, ex);
        }
        final Child c = new Child(p, e.id, folder, key);
        child.set(c);
        Thread waiter = new Thread("ui-record-" + e.id) {
            @Override
            public void run() {
                try {
                    c.process.waitFor();
                } catch (InterruptedException ex) {
                    return;
                }
                child.compareAndSet(c, null);
            }
        };
        waiter.setDaemon(true);
        waiter.start();
        return key;
    }

    /**
     * The recording in progress, or null: the live child of this server, else a listed session whose record folder
     * holds its lock. Does not wait for a running {@link #start}. A missing or damaged listed session is skipped.
     *
     * @throws SessionList.ReadError when the session list cannot be read
     */
    Active active() throws IOException {
        Child c = child.get();
        if (c != null && c.alive()) return new Active(c.sessionId, UiRuns.nameOf(c.sessionId, c.sessionFolder), c.key);
        for (SessionList.Entry e : list.entries()) {
            try {
                Path folder = Paths.get(e.path).toAbsolutePath().normalize();
                Path record = folder.resolve(RecordSession.FOLDER);
                if (RecordSession.inProgress(record)) return new Active(e.id, UiRuns.nameOf(e.id, folder), keyOf(record));
            } catch (RuntimeException ex) {
                // A path that is not a path: this session has no recording for us.
            }
        }
        return null;
    }

    /** True when the child of this server lives and records the session of this folder. */
    boolean childAlive(Path sessionFolder) {
        return liveChild(sessionFolder) != null;
    }

    /** The key of the live child of this server for this folder, or null. */
    String childKey(Path sessionFolder) {
        Child c = liveChild(sessionFolder);
        return c == null ? null : c.key;
    }

    /** True when the child of this server for this folder lives, or a process holds the lock of its record folder. */
    boolean inProgress(Path sessionFolder) {
        return childAlive(sessionFolder) || RecordSession.inProgress(sessionFolder.resolve(RecordSession.FOLDER));
    }

    /**
     * Asks the recording of the session to end: makes {@code stop-request} (spec section 8.5).
     *
     * @throws UiRuns.Refused when no recording of the session is in progress
     */
    void stop(SessionFile s) throws IOException {
        if (!inProgress(s.folder)) throw new UiRuns.Refused("record: no recording is in progress");
        try {
            Files.write(RecordSession.folder(s).resolve(RecordSession.STOP), new byte[0]);
        } catch (NoSuchFileException e) {
            throw new UiRuns.Refused("record: no recording is in progress");
        }
    }

    /**
     * Sends a command to the recorder and waits for its answer (spec sections 7.3 and 8.4). The line gets a new id.
     *
     * @param timeoutMs the longest wait for the answer
     * @throws UiRuns.Refused (409) when no recording of the session is in progress, also when it ends during the wait
     * @throws IllegalArgumentException (400) for an unknown command, {@code save}, or a field of the wrong type
     * @throws NoAnswer (504) when no answer came; the line stays in {@code commands.jsonl}
     */
    Answer command(SessionFile s, JsonObject body, long timeoutMs) throws IOException {
        if (!inProgress(s.folder)) throw new UiRuns.Refused("record: no recording is in progress");
        checkTypes(body);
        return send(s, body, timeoutMs);
    }

    /** Appends the command with a new id and waits for its answer. The caller checked the recording and the types. */
    private Answer send(SessionFile s, JsonObject body, long timeoutMs) throws IOException {
        byte[] rnd = new byte[16];
        RANDOM.nextBytes(rnd);
        StringBuilder hex = new StringBuilder();
        for (byte b : rnd) hex.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        String id = hex.toString();
        JsonObject line = new JsonObject();
        line.addProperty("id", id);
        for (Map.Entry<String, JsonElement> m : body.entrySet()) {
            if (!"id".equals(m.getKey())) line.add(m.getKey(), m.getValue());
        }
        String text = line.toString();
        if (text.getBytes(StandardCharsets.UTF_8).length >= JsonLines.MAX_LINE) {
            throw new IllegalArgumentException("record: the command is longer than 64 KB");
        }
        Path record = RecordSession.folder(s);
        Path eventsFile = record.resolve(RecordSession.EVENTS);
        // Only lines that come after this size can answer. If the size is inside a partial last line, the rest of that
        // line is a fragment, and answerOf ignores it.
        long eventsSize = Files.exists(eventsFile) ? Files.size(eventsFile) : 0;
        JsonLines.Reader events = new JsonLines.Reader(eventsFile, eventsSize, RecordSession.EVENT_LINE_LIMIT);
        synchronized (appendLock) {
            JsonLines.append(record.resolve(RecordSession.COMMANDS), text);
        }
        long end = System.nanoTime() + timeoutMs * 1000000L;
        while (true) {
            // Read the state before the lines: an answer that the agent wrote before its end is still found (M-5).
            boolean alive = inProgress(s.folder);
            for (String l : events.readNew()) {
                Answer a = answerOf(l, id);
                if (a != null) {
                    a.id = id;
                    return a;
                }
            }
            if (!alive) throw new UiRuns.Refused("record: no recording is in progress");
            long left = end - System.nanoTime();
            if (left <= 0) throw new NoAnswer();
            try {
                Thread.sleep(Math.max(1, Math.min(POLL_MS, left / 1000000L)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new NoAnswer();
            }
        }
    }

    /**
     * Saves the draft of the recording into the session (spec section 9.1, R-65). The command {@code save} and its wait
     * of at most {@link #saveTimeoutMs} run without the lock {@code changes}; the copy into the session runs inside it,
     * with the write rules of WP-12: no run of the session, the undo copy first, atomic writes. The save of a recording
     * is the one write that the record rule ({@link SessionWrite#noRecording}) does not refuse.
     *
     * @param changes the lock {@code changes} of the server
     * @throws UiRuns.Refused (409) when no recording of the session is in progress, also when it ends during the wait
     * @throws SessionWrite.Refused (409) when the agent refused, a run is in progress, or the key left the suite
     * @throws NoAnswer (504) when no answer came; no file of the session changed
     * @throws Damaged (500) when the draft cannot be read; no file of the session changed
     */
    SaveAnswer save(SessionFile s, String sessionId, SessionUndo undo, Object changes) throws IOException {
        // Steps 1 and 2: the command save, outside the lock changes.
        if (!inProgress(s.folder)) throw new UiRuns.Refused("record: no recording is in progress");
        JsonObject body = new JsonObject();
        body.addProperty("cmd", "save");
        Answer a = send(s, body, saveTimeoutMs);
        if (!a.ok) {
            throw new SessionWrite.Refused(a.error == null || a.error.isEmpty() ? "record: the application refused the save" : a.error);
        }
        Path record = RecordSession.folder(s);
        synchronized (changes) {
            // Step 3: no run of the session.
            SessionWrite.noRun(s, runs, "record");
            // Step 4: the target.
            JsonObject rec = readRecord(record);
            String key = rec == null ? childKey(s.folder) : str(rec, "key");
            if (key == null) throw new Damaged(null);
            boolean isNew = rec != null && rec.get("newScenario") != null && rec.get("newScenario").isJsonPrimitive()
                    && rec.get("newScenario").getAsJsonPrimitive().isBoolean() && rec.get("newScenario").getAsBoolean();
            Path target = isNew ? newTarget(s, key) : ScenarioViews.keyedFiles(s).get(key);
            if (target == null) throw new SessionWrite.Refused("record: the scenario " + key + " is not in the suite now");
            target = target.toAbsolutePath().normalize();
            // Step 5: the draft, with the readers of the tool.
            Path draft = record.resolve(RecordSession.DRAFT).resolve(key + ".json");
            Path draftGolden = ScenarioFiles.goldenPath(draft);
            Path draftLint = ScenarioFiles.lintPath(draft);
            Scenario sc;
            JsonElement tree;
            LinkedHashMap<String, Snapshot> golden;
            boolean hasGolden;
            JsonElement lint = null;
            try {
                sc = ScenarioFiles.readScenario(draft);
                tree = Json.readTree(draft);
                hasGolden = Files.isRegularFile(draftGolden);
                golden = ScenarioFiles.readGolden(draft);
                if (Files.isRegularFile(draftLint)) lint = Json.readTree(draftLint);
            } catch (IOException | RuntimeException e) {
                throw new Damaged(e);
            }
            // Step 6: the copy first.
            Path goldenFile = ScenarioFiles.goldenPath(target);
            Path lintFile = ScenarioFiles.lintPath(target);
            SessionUndo.Pending pending = undo.begin(sessionId, SessionUndo.scenarioSlot(key), "record", "recorded the scenario",
                    Arrays.asList(target, goldenFile));
            // The lint file is not in the undo store; a failure puts back its old bytes.
            byte[] oldLint = null;
            boolean lintWritten = false;
            try {
                if (lint != null && Files.isRegularFile(lintFile)) oldLint = Files.readAllBytes(lintFile);
                // Step 7: the golden first, then the scenario, then the lint.
                Files.createDirectories(target.getParent());
                if (hasGolden) {
                    String name = sc.name != null ? sc.name : CommandOptions.stripExt(target.getFileName().toString());
                    ScenarioFiles.writeGoldenAtomic(target, name, golden);
                } else {
                    Files.deleteIfExists(goldenFile);
                }
                Json.writeAtomic(target, tree);
                if (lint != null) {
                    lintWritten = true;
                    Json.writeAtomic(lintFile, lint);
                }
                pending.commit();
            } catch (IOException | RuntimeException e) {
                try {
                    pending.rollback();
                } catch (RuntimeException second) {
                    e.addSuppressed(second);
                }
                if (lintWritten) putBack(lintFile, oldLint);
                throw e;
            }
            SessionRecord.writeSaved(record, a.id, System.currentTimeMillis());
            // Step 8: the answer, from the answer of the agent.
            SaveAnswer out = new SaveAnswer();
            out.key = key;
            JsonObject data = a.data != null && a.data.isJsonObject() ? a.data.getAsJsonObject() : new JsonObject();
            Long steps = whole(data, "steps");
            Long snapshots = whole(data, "snapshots");
            Long lintCount = whole(data, "lint");
            out.steps = steps != null ? steps.intValue() : sc.steps == null ? 0 : sc.steps.size();
            out.snapshots = snapshots != null ? snapshots.intValue() : golden.size();
            out.lint = lintCount == null ? null : Integer.valueOf(lintCount.intValue());
            String message = str(data, "message");
            out.message = message == null ? "" : message;
            return out;
        }
    }

    /** The file of a new scenario (spec section 9.2), or null when the name or the folder entry is gone. */
    private static Path newTarget(SessionFile s, String key) {
        if (!RecordSession.NAME.matcher(key).matches()) return null;
        Path dir = RecordSession.newScenarioFolder(s);
        return dir == null ? null : dir.resolve(key + ".json");
    }

    /** Puts back the bytes of a file, or deletes it when it did not exist. Best effort. */
    private static void putBack(Path file, byte[] bytes) {
        try {
            if (bytes == null) Files.deleteIfExists(file);
            else Files.write(file, bytes);
        } catch (IOException | RuntimeException e) {
            // best effort
        }
    }

    /** {@code record.json} as an object, or null when it is absent or damaged. */
    private static JsonObject readRecord(Path record) {
        try {
            JsonElement tree = Json.readTree(record.resolve(RecordSession.RECORD));
            return tree != null && tree.isJsonObject() ? tree.getAsJsonObject() : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static Long whole(JsonObject o, String name) {
        JsonElement v = o.get(name);
        if (v == null || !isWhole(v)) return null;
        return Long.valueOf(v.getAsLong());
    }

    private static Answer answerOf(String line, String id) {
        JsonObject o;
        try {
            JsonElement e = Json.parse(line);
            if (e == null || !e.isJsonObject()) return null;
            o = e.getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
        if (!"answer".equals(str(o, "t")) || !id.equals(str(o, "id"))) return null;
        Answer a = new Answer();
        JsonElement ok = o.get("ok");
        a.ok = ok != null && ok.isJsonPrimitive() && ok.getAsJsonPrimitive().isBoolean() && ok.getAsBoolean();
        a.error = str(o, "error");
        a.field = str(o, "field");
        JsonElement d = o.get("data");
        a.data = d == null || d.isJsonNull() ? null : d;
        return a;
    }

    private static String str(JsonObject o, String name) {
        JsonElement v = o.get(name);
        return v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isString() ? v.getAsString() : null;
    }

    private static final Set<String> NO_FIELDS = new TreeSet<String>(java.util.Arrays.asList("record", "pause"));

    /** The type rules of spec section 8.4 step 2. The agent checks the meaning. */
    private static void checkTypes(JsonObject b) {
        JsonElement c = b.get("cmd");
        if (c == null || !c.isJsonPrimitive() || !c.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("record: cmd must be a text");
        }
        String cmd = c.getAsString();
        if ("save".equals(cmd)) throw new IllegalArgumentException("record: save has its own request");
        if (NO_FIELDS.contains(cmd)) return;
        if ("pick".equals(cmd) || "waitFor".equals(cmd)) {
            bool(b, "on");
        } else if ("addWaitFor".equals(cmd)) {
            JsonElement l = b.get("locator");
            if (l == null || !l.isJsonObject()) throw new IllegalArgumentException("record: locator must be an object");
            text(b, "attribute");
            text(b, "matches");
            JsonElement t = b.get("timeoutMs");
            if (t != null && !t.isJsonNull() && !isWhole(t)) {
                throw new IllegalArgumentException("record: timeoutMs must be a whole number");
            }
        } else if ("rename".equals(cmd)) {
            text(b, "step");
            text(b, "name");
        } else if ("group".equals(cmd)) {
            text(b, "step");
            text(b, "group");
        } else if ("move".equals(cmd)) {
            text(b, "step");
            JsonElement d = b.get("delta");
            if (d == null || !isWhole(d) || Math.abs(d.getAsInt()) != 1) {
                throw new IllegalArgumentException("record: delta must be -1 or 1");
            }
        } else if ("delete".equals(cmd) || "preview".equals(cmd)) {
            text(b, "step");
        } else {
            throw new IllegalArgumentException("record: unknown command " + cmd);
        }
    }

    private static void bool(JsonObject b, String name) {
        JsonElement v = b.get(name);
        if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("record: " + name + " must be true or false");
        }
    }

    private static void text(JsonObject b, String name) {
        JsonElement v = b.get(name);
        if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("record: " + name + " must be a text");
        }
    }

    private static boolean isWhole(JsonElement v) {
        if (!v.isJsonPrimitive()) return false;
        JsonPrimitive p = v.getAsJsonPrimitive();
        if (!p.isNumber()) return false;
        try {
            BigDecimal d = p.getAsBigDecimal();
            return d.signum() == 0 || (d.stripTrailingZeros().scale() <= 0 && d.abs().compareTo(new BigDecimal(Integer.MAX_VALUE)) <= 0);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The {@code record} part of a session detail. The first rule that applies wins: active, activeRun, machine, invalid, noAgent. */
    ApiReplies.RecordPart recordPart(ApiReplies.SessionSummary summary) throws IOException {
        ApiReplies.RecordPart r = new ApiReplies.RecordPart();
        Active a = active();
        if (a != null) {
            r.reason = "active";
            r.activeRecord = a;
        } else if (runs.active() != null) {
            r.reason = "activeRun";
        } else if (runs.anotherApp(summary.path)) {
            r.reason = "application";
        } else if (MachineLock.isHeld(runs.home())) {
            r.reason = "machine";
        } else if ("missing".equals(summary.state) || (summary.error != null && !Boolean.TRUE.equals(summary.noScenario))) {
            // A suite without a scenario can record its first scenario (spec section 9.2).
            r.reason = "invalid";
        } else if (agentJar == null) {
            r.reason = "noAgent";
        } else {
            r.canRecord = true;
        }
        if (runs.ownApp(summary.path)) r.running = Boolean.TRUE;
        return r;
    }

    private Child liveChild(Path sessionFolder) {
        Child c = child.get();
        if (c == null || !c.alive()) return null;
        return c.folderKey.equals(SessionRuns.key(sessionFolder.toAbsolutePath().normalize())) ? c : null;
    }

    /** The key of {@code record.json}, or null while the file is missing or damaged. */
    private static String keyOf(Path record) {
        JsonObject o = readRecord(record);
        return o == null ? null : str(o, "key");
    }
}
