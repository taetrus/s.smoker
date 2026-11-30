package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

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

    private final Path file;
    /** The text for a damaged file, else null. Set when a read finds a damaged file. */
    private String message;
    /** True when a damaged file could not be moved away. A write would destroy it. */
    private boolean blocked;

    /**
     * The list is the file, not a copy in memory: each call reads the file again, so a second process or a hand edit
     * is seen. A damaged file does not throw: it is moved away and {@link #message()} says so.
     */
    SessionList(Path home) {
        this.file = home.resolve(FILE);
        read(false);
    }

    /** Reads the file. A missing file gives an empty list. A damaged file is moved away and gives an empty list. */
    private List<Entry> read(boolean report) {
        blocked = false;
        if (!Files.exists(file)) return new ArrayList<Entry>();
        try {
            return parse(Json.readTree(file));
        } catch (IOException e) {
            return damaged(e.toString(), report);
        } catch (RuntimeException e) {
            return damaged(e.getMessage(), report);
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
                    + e + "). The list is empty. Fix or delete the file, then start again.";
        }
        if (report) System.err.println(message);
        return new ArrayList<Entry>();
    }

    /** The text for a damaged file that a read found, else null. */
    synchronized String message() {
        return message;
    }

    /** The list as the file has it now. */
    synchronized List<Entry> entries() {
        return read(true);
    }

    synchronized Entry find(String id) {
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
     * True when the text can stand inside double quotes without a change by a shell: no double quote, backtick,
     * percent sign or control character; a dollar sign only before a backslash or at the end (a UNC share such as
     * {@code \\server\D$\x}); no backslash at the end.
     */
    static boolean shellSafe(String s) {
        if (s.endsWith("\\")) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '`' || c == '%' || c < 0x20 || c == 0x7f) return false;
            if (c == '$' && i + 1 < s.length() && s.charAt(i + 1) != '\\') return false;
        }
        return true;
    }

    private static String text(Path p) {
        return p.toAbsolutePath().normalize().toString();
    }
}
