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
    private final List<Entry> entries = new ArrayList<Entry>();
    private String message;
    /** True when a damaged file could not be moved away. A write would destroy it. */
    private boolean blocked;

    /** Reads the list. A damaged file does not throw: it is moved away and {@link #message()} says so. */
    SessionList(Path home) {
        this.file = home.resolve(FILE);
        if (!Files.exists(file)) return;
        try {
            entries.addAll(parse(Json.readTree(file)));
        } catch (IOException e) {
            damaged(e.toString());
        } catch (RuntimeException e) {
            damaged(e.getMessage());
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

    /** Moves the damaged file to a name that is free. The list stays empty. */
    private void damaged(String reason) {
        entries.clear();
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
    }

    /** The text for a damaged file, else null. */
    synchronized String message() {
        return message;
    }

    /** A copy of the list. */
    synchronized List<Entry> entries() {
        return new ArrayList<Entry>(entries);
    }

    synchronized Entry find(String id) {
        for (Entry e : entries) if (e.id.equals(id)) return e;
        return null;
    }

    /**
     * Adds the folder with an id from the name. The same normalized path gives the present entry.
     * The list in memory changes only after the write succeeded.
     */
    synchronized Entry add(Path folder, String name) throws IOException {
        String path = folder.toAbsolutePath().normalize().toString();
        for (Entry e : entries) if (e.path.equals(path)) return e;
        List<Entry> next = new ArrayList<Entry>(entries);
        List<String> used = new ArrayList<String>();
        for (Entry e : entries) used.add(e.id);
        Entry added = new Entry(idOf(name, used), path);
        next.add(added);
        write(next);
        entries.add(added);
        return added;
    }

    /** Removes the entry, not the files of the session. Gives false when the id is not in the list. */
    synchronized boolean remove(String id) throws IOException {
        Entry hit = find(id);
        if (hit == null) return false;
        List<Entry> next = new ArrayList<Entry>(entries);
        next.remove(hit);
        write(next);
        entries.remove(hit);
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

    /** The command that the UI shows. All paths are absolute and in double quotes. */
    static String runCommand(Path cliJar, Path agentJar, Path folder) {
        return "java -jar " + quoted(cliJar) + " run --session " + quoted(folder) + " --agent "
                + (agentJar == null ? "\"" + PLACEHOLDER + "\"" : quoted(agentJar));
    }

    private static String quoted(Path p) {
        return "\"" + p.toAbsolutePath().normalize() + "\"";
    }
}
