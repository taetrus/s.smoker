package smoker.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import smoker.core.io.Json;
import smoker.core.io.JsonLines;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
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

    /** The answer of the agent to a command. {@code error} and {@code field} are null when absent. */
    static final class Answer {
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
        SessionData.SessionSummary summary = SessionData.summary(e, runs);
        SessionData.RecordPart part = recordPart(summary);
        if ("invalid".equals(part.reason)) throw new UiRuns.Refused(UiRuns.invalidText(summary));
        SessionFile s;
        try {
            s = SessionFile.read(Paths.get(e.path).toAbsolutePath().normalize());
        } catch (IOException | RuntimeException ex) {
            throw new UiRuns.Refused(UiRuns.invalidText(summary));
        }
        boolean isNew = newName != null;
        String key = isNew ? newName : scenarioKey;
        Map<String, Path> keyed = SessionData.keyedFiles(s);
        if (isNew) {
            for (String k : keyed.keySet()) {
                if (k.toLowerCase(Locale.ROOT).equals(key.toLowerCase(Locale.ROOT))) {
                    throw new Invalid("record: the scenario " + key + " exists", "newScenario");
                }
            }
            if (!RecordSession.NAME.matcher(key).matches()) {
                throw new Invalid("record: the name \"" + key + "\" is not valid: use 1 to 64 letters, digits, - and _", "newScenario");
            }
        } else if (keyed.get(key) == null) {
            throw new SessionData.NotFound("record: no scenario " + key);
        }
        if ("active".equals(part.reason)) throw new UiRuns.Refused("record: a recording is in progress");
        if ("activeRun".equals(part.reason)) throw new UiRuns.Refused("record: a run is in progress");
        if ("noAgent".equals(part.reason)) throw new UiRuns.Refused("record: the server knows no agent jar; start ui with --agent");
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
        command.add(UiRuns.javaCommand());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add("smoker.cli.Main");
        command.add("record");
        command.add("--session");
        command.add(folder.toString());
        command.add("--agent");
        command.add(agentJar.toString());
        command.add("--scenario");
        command.add(key);
        if (isNew) command.add("--new");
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
     * @throws UiRuns.Refused (409) when no recording of the session is in progress
     * @throws IllegalArgumentException (400) for an unknown command, {@code save}, or a field of the wrong type
     * @throws NoAnswer (504) when no answer came; the line stays in {@code commands.jsonl}
     */
    Answer command(SessionFile s, JsonObject body, long timeoutMs) throws IOException {
        if (!inProgress(s.folder)) throw new UiRuns.Refused("record: no recording is in progress");
        checkTypes(body);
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
        JsonLines.Reader events = new JsonLines.Reader(eventsFile, eventsSize);
        synchronized (appendLock) {
            JsonLines.append(record.resolve(RecordSession.COMMANDS), text);
        }
        long end = System.nanoTime() + timeoutMs * 1000000L;
        while (true) {
            for (String l : events.readNew()) {
                Answer a = answerOf(l, id);
                if (a != null) return a;
            }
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

    /** The {@code record} part of a session detail. The first rule that applies wins: active, activeRun, invalid, noAgent. */
    SessionData.RecordPart recordPart(SessionData.SessionSummary summary) throws IOException {
        SessionData.RecordPart r = new SessionData.RecordPart();
        Active a = active();
        if (a != null) {
            r.reason = "active";
            r.activeRecord = a;
        } else if (runs.active() != null) {
            r.reason = "activeRun";
        } else if ("missing".equals(summary.state) || (summary.error != null && !Boolean.TRUE.equals(summary.noScenario))) {
            // A suite without a scenario can record its first scenario (spec section 9.2).
            r.reason = "invalid";
        } else if (agentJar == null) {
            r.reason = "noAgent";
        } else {
            r.canRecord = true;
        }
        return r;
    }

    private Child liveChild(Path sessionFolder) {
        Child c = child.get();
        if (c == null || !c.alive()) return null;
        return c.folderKey.equals(SessionRuns.key(sessionFolder.toAbsolutePath().normalize())) ? c : null;
    }

    /** The key of {@code record.json}, or null while the file is missing or damaged. */
    private static String keyOf(Path record) {
        try {
            JsonElement tree = Json.readTree(record.resolve(RecordSession.RECORD));
            if (tree == null || !tree.isJsonObject()) return null;
            JsonElement k = tree.getAsJsonObject().get("key");
            return k != null && k.isJsonPrimitive() && k.getAsJsonPrimitive().isString() ? k.getAsString() : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
