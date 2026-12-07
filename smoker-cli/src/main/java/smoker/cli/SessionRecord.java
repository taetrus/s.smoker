package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import smoker.core.io.Json;
import smoker.core.io.JsonLines;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The state of a recording from the files of the record folder (WP-13, R-64, R-66; spec sections 5, 7.2 and 8.2).
 * It reads only. It does no HTTP. The page shape is the JSON of {@link State#toTree}.
 */
final class SessionRecord {

    /** The agent writes {@code alive} each 2 s; after this time without one, the application does not respond. */
    static final long RESPONDS_MS = 6000;
    /** The count of answers that a {@link Tail} keeps. */
    static final int KEPT_ANSWERS = 200;

    private SessionRecord() {
    }

    /** The fields of {@code RecordState} (shared names). A null field is absent, except the fields of {@link #NULLABLE}. */
    static final class State {
        String id;
        String key;
        String name;
        boolean newScenario;
        boolean inProgress;
        String phase;
        boolean responds;
        boolean stopRequested;
        /** The build folder of the recording ({@code build} of record.json, WP-14). Null when none. */
        String build;
        Long startedAt;
        boolean recording;
        String picking;
        boolean unsaved;
        Long savedAt;
        Status status;
        Hover hover;
        JsonElement picked;
        JsonArray steps;
        JsonElement result;
        List<String> log;
        /** The count of event lines over {@link RecordSession#EVENT_LINE_LIMIT} that the server skipped; null for none. */
        Integer skippedLines;

        /** The JSON tree of the page. {@code hover}, {@code picked}, {@code result}, {@code log} and {@code status} stay as JSON null. */
        JsonObject toTree() {
            JsonObject o = Json.parse(Json.toString(this)).getAsJsonObject();
            for (String k : NULLABLE) {
                if (!o.has(k)) o.add(k, JsonNull.INSTANCE);
            }
            return o;
        }
    }

    /** The members that the page gets as {@code null} when they have no value. */
    private static final List<String> NULLABLE = Arrays.asList("status", "hover", "picked", "result", "log");

    static final class Status {
        long n;
        String text;
    }

    static final class Hover {
        String text;
        boolean named;
    }

    /** Keeps a reader of events.jsonl and the last event of each topic. One for each stream. */
    static final class Tail {
        private final Path folder;
        private final JsonLines.Reader reader;
        private final Map<String, JsonObject> topics = new LinkedHashMap<String, JsonObject>();
        private final Map<String, JsonObject> answers = new LinkedHashMap<String, JsonObject>() {
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, JsonObject> eldest) {
                return size() > KEPT_ANSWERS;
            }
        };
        private boolean seenReady;
        /** The count of skipped lines before the present recording, and the count that the server log shows. */
        private int skippedBase;
        private int skippedLogged;

        Tail(Path recordFolder) {
            this.folder = recordFolder;
            this.reader = new JsonLines.Reader(recordFolder.resolve(RecordSession.EVENTS), 0, RecordSession.EVENT_LINE_LIMIT);
        }

        /**
         * Reads the new lines and gives the state. Null when no {@code record.json} exists and {@code childKey} is null.
         *
         * @param childKey   the key of a live child of this server, or null
         * @param childAlive that child lives
         */
        State state(String childKey, boolean childAlive, long nowMs) throws IOException {
            long before = reader.offset();
            int skippedBefore = reader.skipped();
            List<String> lines = reader.readNew();
            if (reader.offset() < before || (lines.isEmpty() && before > 0 && reader.offset() == 0)) {
                // The file was replaced by a shorter one or deleted: a new recording.
                topics.clear();
                answers.clear();
                seenReady = false;
                skippedBase = skippedBefore;
                skippedLogged = skippedBefore;
            }
            if (reader.skipped() > skippedLogged) {
                System.err.println("ui: record: skipped " + (reader.skipped() - skippedLogged) + " line(s) of "
                        + RecordSession.EVENTS + " over 8 MB in " + folder);
                skippedLogged = reader.skipped();
            }
            for (String line : lines) fold(line);

            JsonObject rec = readObject(folder.resolve(RecordSession.RECORD));
            if (rec == null && childKey == null) return null;
            State s = new State();
            if (rec != null) {
                s.id = string(rec, "id");
                s.key = string(rec, "key");
                s.newScenario = bool(rec, "newScenario");
                s.startedAt = number(rec, "startedAt");
                s.build = string(rec, "build");
            }
            if (s.key == null) s.key = childKey;
            s.inProgress = childAlive || RecordSession.inProgress(folder);
            s.stopRequested = Files.exists(folder.resolve(RecordSession.STOP));

            JsonObject phaseEvent = topics.get("phase");
            String phase = phaseEvent == null ? null : string(phaseEvent, "phase");
            if (phase == null) phase = "starting";
            s.phase = s.inProgress ? phase : "ended";

            JsonObject alive = topics.get("alive");
            s.responds = true;
            if ("ready".equals(s.phase) && alive != null) {
                Long at = number(alive, "at");
                if (!bool(alive, "edt") || (at != null && nowMs - at > RESPONDS_MS)) s.responds = false;
            }

            JsonObject mode = topics.get("mode");
            s.recording = mode != null && bool(mode, "recording");
            String picking = mode == null ? null : string(mode, "picking");
            s.picking = picking == null ? "off" : picking;

            JsonObject st = topics.get("status");
            if (st != null) {
                s.status = new Status();
                Long n = number(st, "n");
                s.status.n = n == null ? 0 : n;
                s.status.text = string(st, "text");
            }
            JsonObject hv = topics.get("hover");
            if (hv != null && string(hv, "text") != null) {
                s.hover = new Hover();
                s.hover.text = string(hv, "text");
                s.hover.named = bool(hv, "named");
            }
            JsonObject pk = topics.get("picked");
            if (pk != null && "waitForForm".equals(s.picking)) {
                JsonObject p = new JsonObject();
                for (String k : new String[] {"locator", "text", "values", "cut"}) {
                    if (pk.has(k)) p.add(k, pk.get(k));
                }
                s.picked = p;
            }

            JsonObject stepsEvent = topics.get("steps");
            s.steps = new JsonArray();
            String eventSaveId = null;
            boolean eventUnsaved = false;
            if (stepsEvent != null) {
                JsonElement list = stepsEvent.get("steps");
                if (list != null && list.isJsonArray()) s.steps = list.getAsJsonArray();
                eventSaveId = string(stepsEvent, "saveId");
                eventUnsaved = bool(stepsEvent, "unsaved");
            }
            JsonObject saved = readObject(folder.resolve(RecordSession.SAVED));
            String fileSaveId = saved == null ? null : string(saved, "saveId");
            s.savedAt = saved == null ? null : number(saved, "at");
            boolean sameId = eventSaveId == null ? fileSaveId == null : eventSaveId.equals(fileSaveId);
            s.unsaved = eventUnsaved || !sameId;

            if (reader.skipped() > skippedBase) s.skippedLines = reader.skipped() - skippedBase;
            s.name = draftName(s.key);
            if (s.phase.equals("ended")) {
                JsonObject r = readObject(folder.resolve(RecordSession.RESULT));
                if (r != null) s.result = r;
                if (!seenReady) {
                    String tail = SessionLive.cliTail(folder, SessionLive.logCharset(System.getProperty("native.encoding")));
                    if (tail != null) s.log = new ArrayList<String>(Arrays.asList(tail.split("\r?\n", -1)));
                }
            }
            return s;
        }

        /** The answer with this id among the lines read until now, or null. */
        JsonObject answer(String id) {
            return answers.get(id);
        }

        private void fold(String line) {
            JsonObject o;
            try {
                JsonElement e = Json.parse(line);
                if (e == null || !e.isJsonObject()) return;
                o = e.getAsJsonObject();
            } catch (RuntimeException e) {
                return;
            }
            String t = string(o, "t");
            if (t == null) return;
            if ("answer".equals(t)) {
                String id = string(o, "id");
                if (id != null) {
                    answers.remove(id);
                    answers.put(id, o);
                }
                return;
            }
            if ("phase".equals(t) && "ready".equals(string(o, "phase"))) seenReady = true;
            topics.put(t, o);
        }

        private String draftName(String key) {
            if (key == null) return null;
            if (key.indexOf('/') < 0 && key.indexOf('\\') < 0) {
                JsonObject d = readObject(folder.resolve(RecordSession.DRAFT).resolve(key + ".json"));
                if (d != null) {
                    String n = string(d, "name");
                    if (n != null && !n.isEmpty()) return n;
                }
            }
            return key;
        }
    }

    /** A full read from byte 0. Null when no {@code record.json} exists and {@code childKey} is null (404). */
    static State read(SessionFile s, String childKey, boolean childAlive, long nowMs) throws IOException {
        return new Tail(RecordSession.folder(s)).state(childKey, childAlive, nowMs);
    }

    /** {@code saved.json}: the last save that is in the session (spec section 9.1). */
    static void writeSaved(Path recordFolder, String saveId, long atMs) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("saveId", saveId);
        o.addProperty("at", atMs);
        Json.writeAtomic(recordFolder.resolve(RecordSession.SAVED), o);
    }

    /** The file as a JSON object, or null when it is absent, damaged or not an object. */
    private static JsonObject readObject(Path file) {
        try {
            if (!Files.isRegularFile(file)) return null;
            JsonElement e = Json.readTree(file);
            return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String string(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    private static Long number(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? Long.valueOf(e.getAsLong()) : null;
    }
}
