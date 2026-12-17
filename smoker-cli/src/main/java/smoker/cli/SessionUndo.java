package smoker.cli;

import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * The undo store in the home folder of {@code ui}: <code>&lt;home&gt;/undo/&lt;session id&gt;/&lt;slot&gt;/</code>
 * (WP-12, R-62). A slot holds the last change of one scenario or of the baseline: {@code change.json} and the bytes
 * of each file before the change (files {@code 0}, {@code 1}). The caller holds the lock {@code changes}.
 */
class SessionUndo {

    static final String BASELINE = "baseline";

    /**
     * The slot of the last delete, rename or duplicate of a scenario of the session (F-38, spec section 9.4). No
     * {@link #scenarioSlot} gives this name or its siblings {@code .new} and {@code .old}: each of those starts with
     * {@code scenario-}.
     */
    static final String FILES_SLOT = "scenarios";

    private static final String CHANGE = "change.json";
    private static final String KEPT = "kept.json";

    private final Path store;

    SessionUndo(Path home) {
        this.store = home.toAbsolutePath().normalize().resolve("undo");
    }

    /** The slot name of a scenario key: each byte outside {@code [A-Za-z0-9._-]} as %XX of its UTF-8 form. */
    static String scenarioSlot(String key) {
        StringBuilder out = new StringBuilder("scenario-");
        for (byte b : key.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-') {
                out.append((char) c);
            } else {
                out.append('%').append(hex(c >> 4)).append(hex(c & 15));
            }
        }
        return out.toString();
    }

    private static char hex(int n) {
        return "0123456789ABCDEF".charAt(n);
    }

    /** What the page shows of a slot. */
    static final class Info {
        String what;
        String text;
        long at;
        boolean can;
        String reason;
        /** The key that the page of the change shows (F-38, slot {@link #FILES_SLOT} only), or null. */
        String key;
        /** The key that exists again after the undo (F-38, slot {@link #FILES_SLOT} only), or null. */
        String restores;
    }

    private static final class Entry {
        String path;
        boolean present;
        String after;
    }

    private static final class Change {
        String what;
        String text;
        long at;
        String key;
        String restores;
        List<Entry> files = new ArrayList<Entry>();
    }

    /** The change that is in work: the bytes before it are copied, and the slot is not yet replaced. */
    final class Pending {
        private final Path slot;
        private final Path fresh;
        private final String what;
        private final String text;
        private final List<Path> files;
        private final List<byte[]> before = new ArrayList<byte[]>();
        private String key;
        private String restores;

        private Pending(Path slot, Path fresh, String what, String text, List<Path> files) {
            this.slot = slot;
            this.fresh = fresh;
            this.what = what;
            this.text = text;
            this.files = files;
        }

        /** Sets the two keys of a change of the scenario files (F-38): the key of the page and the key of the undo answer. */
        Pending keys(String pageKey, String restoredKey) {
            this.key = pageKey;
            this.restores = restoredKey;
            return this;
        }

        /** Hashes each file now, writes {@code change.json} and replaces the slot. */
        void commit() throws IOException {
            Change c = new Change();
            c.what = what;
            c.text = text;
            c.key = key;
            c.restores = restores;
            c.at = System.currentTimeMillis();
            for (int i = 0; i < files.size(); i++) {
                Entry e = new Entry();
                e.path = files.get(i).toString();
                e.present = before.get(i) != null;
                e.after = hashOf(files.get(i));
                c.files.add(e);
            }
            Json.write(fresh.resolve(CHANGE), c);
            Path old = slot.resolveSibling(slot.getFileName() + ".old");
            deleteTree(old);
            boolean hadOld = Files.exists(slot, LinkOption.NOFOLLOW_LINKS);
            if (hadOld) move(slot, old);
            try {
                move(fresh, slot);
            } catch (IOException | RuntimeException e) {
                if (hadOld) {
                    try {
                        move(old, slot);
                    } catch (IOException | RuntimeException ignored) {
                        // best effort: the old slot stays as <slot>.old
                    }
                }
                throw e;
            }
            if (hadOld) {
                try {
                    deleteTree(old);
                } catch (IOException | RuntimeException ignored) {
                    // the new slot is in place; a stale .old is deleted by the next commit
                }
            }
        }

        /**
         * Puts back the bytes of {@code begin} and drops the new copy. The old slot stays, as long as {@code commit} was
         * not reached. Best effort: an error is not thrown. When a file cannot be put back, the copy stays (see
         * {@link #putBack}).
         */
        void rollback() {
            putBack();
        }

        /**
         * Puts back the bytes of {@code begin}. When each file is put back, it drops the new copy and returns null.
         * Else it keeps the copy in a folder {@code <slot>.kept-<ms>} beside the slot, with {@code kept.json} that names
         * the path of each copy file {@code 0}, {@code 1}, ..., and returns what it could not put back. Throws nothing.
         */
        Lost putBack() {
            List<Path> failed = new ArrayList<Path>();
            for (int i = 0; i < files.size(); i++) {
                try {
                    byte[] b = before.get(i);
                    if (b == null) Files.deleteIfExists(files.get(i));
                    else write(files.get(i), b);
                } catch (IOException | RuntimeException e) {
                    failed.add(files.get(i));
                }
            }
            if (failed.isEmpty()) {
                try {
                    deleteTree(fresh);
                } catch (IOException | RuntimeException e) {
                    // best effort
                }
                return null;
            }
            Lost lost = new Lost();
            lost.files = failed;
            lost.kept = fresh;
            try {
                Change c = new Change();
                c.what = what;
                c.text = text;
                c.at = System.currentTimeMillis();
                for (int i = 0; i < files.size(); i++) {
                    Entry e = new Entry();
                    e.path = files.get(i).toString();
                    e.present = before.get(i) != null;
                    c.files.add(e);
                }
                Json.write(fresh.resolve(KEPT), c);
                Path kept = slot.resolveSibling(slot.getFileName() + ".kept-" + c.at);
                move(fresh, kept);
                lost.kept = kept;
            } catch (IOException | RuntimeException e) {
                // the copy stays in the .new folder; the next begin of this slot deletes it
            }
            return lost;
        }
    }

    /** The files that a put-back could not write, and the folder that keeps their old bytes. */
    static final class Lost {
        List<Path> files;
        Path kept;
    }

    /** Writes the bytes of a file. A seam for the tests. */
    void write(Path file, byte[] bytes) throws IOException {
        Files.write(file, bytes);
    }

    /** Copies the present bytes of each file. Changes no slot. */
    Pending begin(String sessionId, String slot, String what, String text, List<Path> files) throws IOException {
        Path dir = slotDir(sessionId, slot);
        Path fresh = dir.resolveSibling(dir.getFileName() + ".new");
        Files.createDirectories(dir.getParent());
        deleteTree(fresh);
        Files.createDirectories(fresh);
        Pending p = new Pending(dir, fresh, what, text, new ArrayList<Path>(files));
        try {
            for (int i = 0; i < p.files.size(); i++) {
                Path f = p.files.get(i).toAbsolutePath().normalize();
                p.files.set(i, f);
                if (Files.isRegularFile(f)) {
                    byte[] b = Files.readAllBytes(f);
                    Files.write(fresh.resolve(String.valueOf(i)), b);
                    p.before.add(b);
                } else {
                    p.before.add(null);
                }
            }
        } catch (IOException | RuntimeException e) {
            deleteTree(fresh);
            throw e;
        }
        return p;
    }

    /** The files that the scenario slot of a key can hold: the scenario file and its golden. Empty for an unknown key. */
    static List<Path> scenarioFiles(SessionFile s, String key) {
        Path f = ScenarioViews.keyedFiles(s).get(key);
        if (f == null) return Collections.<Path>emptyList();
        return Arrays.asList(f, ScenarioFiles.goldenPath(f));
    }

    /** The file that the baseline slot can hold. */
    static List<Path> baselineFiles(SessionFile s) {
        return Collections.singletonList(s.lintBaseline);
    }

    /**
     * The last change of a slot, or null for an empty slot. A slot that names a file outside {@code expected} (a slot
     * of another folder with the same session id) counts as empty.
     */
    Info info(String sessionId, String slot, List<Path> expected) {
        return info(sessionId, slot, in(expected));
    }

    /** As {@link #info(String, String, List)}, with a rule for each file that the slot can name. */
    Info info(String sessionId, String slot, Predicate<Path> allowed) {
        Change c = read(sessionId, slot, allowed);
        if (c == null) return null;
        Info i = new Info();
        i.what = c.what;
        i.text = c.text;
        i.at = c.at;
        i.key = c.key;
        i.restores = c.restores;
        String changed = changedFile(c);
        i.can = changed == null;
        if (changed != null) i.reason = "undo: " + changed + " changed after this change";
        return i;
    }

    /**
     * Puts back the bytes of the last change and empties the slot.
     *
     * @throws SessionWrite.Refused when a file changed after the change
     * @throws SessionData.NotFound for an empty slot
     */
    void undo(String sessionId, String slot, List<Path> expected) throws IOException {
        undo(sessionId, slot, in(expected));
    }

    /** As {@link #undo(String, String, List)}, with a rule for each file that the slot can name. */
    void undo(String sessionId, String slot, Predicate<Path> allowed) throws IOException {
        Path dir = slotDir(sessionId, slot);
        Change c = read(sessionId, slot, allowed);
        if (c == null) throw new SessionData.NotFound("undo: no change to take back");
        String changed = changedFile(c);
        if (changed != null) throw new SessionWrite.Refused("undo: " + changed + " changed after this change");
        int n = c.files.size();
        Path[] target = new Path[n];
        Path[] tmp = new Path[n];
        byte[][] now = new byte[n][];
        List<Path> made = new ArrayList<Path>();
        try {
            // Step 1: write every .tmp. A failure here changes no session file.
            for (int i = 0; i < n; i++) {
                target[i] = Paths.get(c.files.get(i).path);
                if (Files.isRegularFile(target[i])) now[i] = Files.readAllBytes(target[i]);
                if (!c.files.get(i).present) continue;
                tmp[i] = target[i].resolveSibling(target[i].getFileName() + ".tmp");
                Files.write(tmp[i], Files.readAllBytes(dir.resolve(String.valueOf(i))));
                made.add(tmp[i]);
            }
        } catch (IOException | RuntimeException e) {
            removeAll(made);
            throw e;
        }
        // Step 2: move. A failure puts the files that are already done back.
        int done = 0;
        try {
            for (; done < n; done++) {
                if (tmp[done] != null) {
                    move(tmp[done], target[done]);
                    made.remove(tmp[done]);
                } else {
                    Files.deleteIfExists(target[done]);
                }
            }
        } catch (IOException | RuntimeException e) {
            for (int i = 0; i < done; i++) {
                try {
                    if (now[i] == null) Files.deleteIfExists(target[i]);
                    else Files.write(target[i], now[i]);
                } catch (IOException | RuntimeException ignored) {
                    // best effort
                }
            }
            removeAll(made);
            throw e;
        }
        deleteTree(dir);
    }

    /** The rule "one of these files". */
    private static Predicate<Path> in(List<Path> expected) {
        final Set<Path> set = new HashSet<Path>();
        for (Path p : expected) set.add(p.toAbsolutePath().normalize());
        return p -> set.contains(p);
    }

    /** The change of a slot, or null when the slot is empty, damaged or names a file that {@code allowed} refuses. */
    private Change read(String sessionId, String slot, Predicate<Path> allowed) {
        Path dir = slotDir(sessionId, slot);
        if (!Files.isRegularFile(dir.resolve(CHANGE))) return null;
        Change c;
        try {
            c = Json.read(dir.resolve(CHANGE), Change.class);
        } catch (IOException | RuntimeException e) {
            return null;
        }
        if (c == null || c.files == null || c.files.isEmpty()) return null;
        for (Entry e : c.files) {
            if (e == null || e.path == null) return null;
            try {
                if (!allowed.test(Paths.get(e.path).toAbsolutePath().normalize())) return null;
            } catch (InvalidPathException ex) {
                return null;
            }
        }
        return c;
    }

    /** Deletes the store of a session id: a new list entry with this id, or a removed entry. Best effort. */
    void forget(String sessionId) {
        try {
            Path dir = store.resolve(sessionId).normalize();
            if (!dir.startsWith(store) || dir.getNameCount() != store.getNameCount() + 1) return;
            deleteTree(dir);
        } catch (IOException | RuntimeException e) {
            System.err.println("ui: cannot delete the undo store of " + sessionId + ": " + e);
        }
    }

    /** Deletes one slot of a session: its address is gone (F-38, a deleted or renamed scenario). Best effort. */
    void drop(String sessionId, String slot) {
        try {
            deleteTree(slotDir(sessionId, slot));
        } catch (IOException | RuntimeException e) {
            System.err.println("ui: cannot delete the undo slot " + slot + " of " + sessionId + ": " + e);
        }
    }

    private static void removeAll(List<Path> files) {
        for (Path f : files) {
            try {
                Files.deleteIfExists(f);
            } catch (IOException | RuntimeException ignored) {
                // best effort
            }
        }
    }

    /** A move that replaces the target. Atomic when the file system can. A seam for the tests. */
    void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** The name of the first file that differs from its hash after the change, or null. */
    private static String changedFile(Change c) {
        for (Entry e : c.files) {
            Path p = Paths.get(e.path);
            String now;
            try {
                now = hashOf(p);
            } catch (IOException ex) {
                return p.getFileName().toString();
            }
            if (!now.equals(e.after)) return p.getFileName().toString();
        }
        return null;
    }

    /** SHA-256 of a file in lower case hex, or an empty text for a file that does not exist. */
    private static String hashOf(Path f) throws IOException {
        if (!Files.isRegularFile(f)) return "";
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f));
            StringBuilder s = new StringBuilder();
            for (byte b : d) s.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Path slotDir(String sessionId, String slot) {
        Path dir = store.resolve(sessionId).resolve(slot).normalize();
        if (!dir.startsWith(store) || dir.equals(store) || dir.getNameCount() != store.getNameCount() + 2) {
            throw new IllegalArgumentException("undo: the slot is not in the store");
        }
        return dir;
    }

    /** Deletes a folder or file in the store. Never leaves the store. */
    private void deleteTree(Path p) throws IOException {
        Path n = p.toAbsolutePath().normalize();
        if (!n.startsWith(store) || n.equals(store)) throw new IOException("undo: path is not in the store");
        if (!Files.exists(n, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isDirectory(n, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            DirectoryStream<Path> ds = Files.newDirectoryStream(n);
            try {
                for (Path c : ds) deleteTree(c);
            } catch (DirectoryIteratorException e) {
                throw e.getCause();
            } finally {
                ds.close();
            }
        }
        Files.delete(n);
    }
}
