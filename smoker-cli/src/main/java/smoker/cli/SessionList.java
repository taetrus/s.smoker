package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The list of the known sessions, {@code <home>/sessions.json}, and the command text that the UI shows (WP-10, R-52).
 * The HTTP server uses one instance from more than one thread, so each public method is synchronized.
 */
final class SessionList {

    static final String FILE = "sessions.json";
    private static final String PLACEHOLDER = "<path of smoker-agent.jar>";

    /** One session in the list. The id does not change. */
    static final class Entry {
        final String id;
        final String path;

        Entry(String id, String path) {
            this.id = id;
            this.path = path;
        }
    }

    /** The session list cannot be read (a read error that stayed). The text is for the user: the file name and the kind of error. */
    static final class ReadError extends IOException {
        private static final long serialVersionUID = 1L;

        ReadError(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Tries after the first read: 3 more, with 50 ms before each (the limits of {@code Json.writeAtomic}). The wait is 150 ms at most. */
    private static final int RETRIES = 3;
    private static final long WAIT_MS = 50;

    private final Path file;
    /** The text for a damaged file, else null. Set when a read finds a damaged file. */
    private String message;
    /** True when a damaged file could not be moved away. A write would destroy it. */
    private boolean blocked;
    /** True when this process read or wrote a list at {@link #file}. A file that then is absent is retried before the list is empty. */
    private boolean known;
    /** Called before each wait of a retry. A test uses it to change the file at that moment. */
    Runnable beforeRetry;
    /** Called with the id of each new entry after the write (WP-12: {@code ui} deletes an old undo store of the id). */
    Consumer<String> idAdded;

    /**
     * The list is the file, not a copy in memory: each call reads the file again, so a second process or a hand edit
     * is seen. A damaged file does not throw: it is moved away and {@link #message()} says so.
     *
     * @throws ReadError when the file cannot be read; nothing is moved or written
     */
    SessionList(Path home) throws IOException {
        this.file = home.resolve(FILE);
        read(false);
    }

    /**
     * Reads the file in two steps: the bytes, then the parse. A read error (not "no such file") is retried, then it throws
     * and nothing changes. Text that does not parse is retried too (an editor can be in the middle of a write); if it stays,
     * the file is moved away and the list is empty. An absent file gives an empty list, but only when this process never
     * read a list there, or when the file stays absent after the retries.
     */
    private List<Entry> read(boolean report) throws IOException {
        blocked = false;
        for (int attempt = 0; ; attempt++) {
            boolean last = attempt >= RETRIES;
            byte[] bytes;
            try {
                bytes = Files.readAllBytes(file);
            } catch (NoSuchFileException e) {
                // Absent. A link whose target is missing is not absent: the entry exists, and a write would replace the link.
                if (!Files.isSymbolicLink(file)) {
                    if (!known || last) return new ArrayList<Entry>();
                    pause();
                    continue;
                }
                if (last) throw readError(e);
                pause();
                continue;
            } catch (IOException e) {
                // Every other error (no permission, a loop, a file below a file, a lock) is a read error, not an absent file.
                if (last) throw readError(e);
                pause();
                continue;
            }
            try {
                List<Entry> list = parse(Json.parse(decode(bytes)));
                known = true;
                return list;
            } catch (RuntimeException | CharacterCodingException e) {
                if (last) return damaged(e.getMessage() == null ? e.toString() : e.getMessage(), report);
                pause();
            }
        }
    }

    private ReadError readError(IOException e) {
        return new ReadError("The session list cannot be read: " + file.getFileName() + " (" + e.getClass().getSimpleName() + ")", e);
    }

    /** Strict UTF-8: a byte that is not UTF-8 is an error. A byte order mark stays; the JSON parser skips it. */
    private static String decode(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }

    private void pause() {
        if (beforeRetry != null) beforeRetry.run();
        try {
            Thread.sleep(WAIT_MS);
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
        }
    }

    private static List<Entry> parse(JsonElement tree) {
        if (tree == null || !tree.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
        JsonObject root = tree.getAsJsonObject();
        JsonElement version = root.get("version");
        if (version == null || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isNumber()
                || version.getAsDouble() != 1) {
            throw new IllegalArgumentException("version is not 1");
        }
        JsonElement list = root.get("sessions");
        if (list == null || !list.isJsonArray()) throw new IllegalArgumentException("'sessions' is not a list");
        List<Entry> out = new ArrayList<Entry>();
        Set<String> ids = new HashSet<String>();
        for (JsonElement e : (JsonArray) list) {
            if (!e.isJsonObject()) throw new IllegalArgumentException("an entry is not an object");
            String id = string(e.getAsJsonObject(), "id");
            String path = string(e.getAsJsonObject(), "path");
            if (id == null || id.isEmpty() || path == null || path.isEmpty()) {
                throw new IllegalArgumentException("an entry has no id or no path");
            }
            if (!ids.add(id)) throw new IllegalArgumentException("duplicate id '" + id + "'");
            out.add(new Entry(id, path));
        }
        return out;
    }

    private static String string(JsonObject o, String key) {
        JsonElement v = o.get(key);
        return v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isString() ? v.getAsString() : null;
    }

    /** Moves the damaged file to a name that is free. The list is empty. A later read says it on stderr when {@code report}. */
    private List<Entry> damaged(String reason, boolean report) {
        Path target = null;
        for (int n = 1; target == null; n++) {
            Path candidate = file.resolveSibling(FILE + ".damaged" + (n == 1 ? "" : "-" + n));
            if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) target = candidate;
        }
        try {
            Files.move(file, target);
            message = "ui: sessions.json was not readable (" + reason + "). It is kept as " + target
                    + ". The list is empty.";
        } catch (IOException e) {
            blocked = true;
            message = "ui: sessions.json was not readable (" + reason + ") and could not be moved away ("
                    + e + "). The list is empty. Fix or delete the file.";
        }
        if (report) System.err.println(message);
        return new ArrayList<Entry>();
    }

    /** The text for a damaged file that a read found, else null. */
    synchronized String message() {
        return message;
    }

    /** The list as the file has it now. */
    synchronized List<Entry> entries() throws IOException {
        return read(true);
    }

    synchronized Entry find(String id) throws IOException {
        for (Entry e : read(true)) if (e.id.equals(id)) return e;
        return null;
    }

    /** Adds the folder with an id from the name. The same normalized path gives the present entry. */
    synchronized Entry add(Path folder, String name) throws IOException {
        String path = folder.toAbsolutePath().normalize().toString();
        List<Entry> now = read(true);
        for (Entry e : now) if (e.path.equals(path)) return e;
        List<String> used = new ArrayList<String>();
        for (Entry e : now) used.add(e.id);
        Entry added = new Entry(idOf(name, used), path);
        now.add(added);
        write(now);
        if (idAdded != null) idAdded.accept(added.id);
        return added;
    }

    /** Removes the entry, not the files of the session. Gives false when the id is not in the list. */
    synchronized boolean remove(String id) throws IOException {
        List<Entry> now = read(true);
        Entry hit = null;
        for (Entry e : now) if (e.id.equals(id)) hit = e;
        if (hit == null) return false;
        now.remove(hit);
        write(now);
        return true;
    }

    private void write(List<Entry> list) throws IOException {
        if (blocked) throw new IOException(message);
        JsonArray sessions = new JsonArray();
        for (Entry e : list) {
            JsonObject o = new JsonObject();
            o.addProperty("id", e.id);
            o.addProperty("path", e.path);
            sessions.add(o);
        }
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.add("sessions", sessions);
        Json.writeAtomic(file, root);
        known = true;
    }

    private static final String RESERVED = "new";

    /**
     * The id for a name: lower case, each character that is not a-z or 0-9 becomes '-'. A name with no such
     * character gives "session". A used id gets {@code -2}, {@code -3}, and so on.
     * The id "new" counts as used: {@code /sessions/new} is the route of the form for a new session.
     */
    static String idOf(String name, Collection<String> used) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder();
        boolean any = false;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
            any |= ok;
            b.append(ok ? c : '-');
        }
        String base = any ? b.toString() : "session";
        String id = base;
        for (int n = 2; used.contains(id) || RESERVED.equals(id); n++) id = base + "-" + n;
        return id;
    }

    /**
     * The command that the UI shows. All paths are absolute and in double quotes. When a path has a character that a
     * shell can change inside double quotes, the result is an empty text (R16): the UI says to write the command by hand.
     */
    static String runCommand(Path cliJar, Path agentJar, Path folder) {
        String cli = text(cliJar);
        String agent = agentJar == null ? null : text(agentJar);
        String session = text(folder);
        if (!shellSafe(cli) || !shellSafe(session) || (agent != null && !shellSafe(agent))) return "";
        return "java -jar \"" + cli + "\" run --session \"" + session + "\" --agent \""
                + (agent == null ? PLACEHOLDER : agent) + "\"";
    }

    /**
     * True when the text can stand inside double quotes without a change by a shell: no double quote (also U+201C to U+201E, which PowerShell
     * takes as quotes), backtick, percent sign, exclamation mark (interactive bash) or control character; a dollar sign only before a backslash or at the end (a UNC share such as
     * {@code \\server\D$\x}); no backslash at the end.
     */
    static boolean shellSafe(String s) {
        if (s.endsWith("\\")) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '`' || c == '%' || c == '!' || c < 0x20 || c == 0x7f || (c >= 0x201C && c <= 0x201E)) return false;
            if (c == '$' && i + 1 < s.length() && s.charAt(i + 1) != '\\') return false;
        }
        return true;
    }

    private static String text(Path p) {
        return p.toAbsolutePath().normalize().toString();
    }
}
