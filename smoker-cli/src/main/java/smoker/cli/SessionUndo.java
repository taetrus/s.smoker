package smoker.cli;

import smoker.core.io.Json;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The undo store in the home folder of {@code ui}: <code>&lt;home&gt;/undo/&lt;session id&gt;/&lt;slot&gt;/</code>
 * (WP-12, R-62). A slot holds the last change of one scenario or of the baseline: {@code change.json} and the bytes
 * of each file before the change (files {@code 0}, {@code 1}). The caller holds the lock {@code changes}.
 */
final class SessionUndo {

    static final String BASELINE = "baseline";

    private static final String CHANGE = "change.json";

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

        private Pending(Path slot, Path fresh, String what, String text, List<Path> files) {
            this.slot = slot;
            this.fresh = fresh;
            this.what = what;
            this.text = text;
            this.files = files;
        }

        /** Hashes each file now, writes {@code change.json} and replaces the slot. */
        void commit() throws IOException {
            Change c = new Change();
            c.what = what;
            c.text = text;
            c.at = System.currentTimeMillis();
            for (int i = 0; i < files.size(); i++) {
                Entry e = new Entry();
                e.path = files.get(i).toString();
                e.present = before.get(i) != null;
                e.after = hashOf(files.get(i));
                c.files.add(e);
            }
            Json.write(fresh.resolve(CHANGE), c);
            deleteTree(slot);
            try {
                Files.move(fresh, slot, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(fresh, slot);
            }
        }

        /** Puts back the bytes of {@code begin} and drops the new copy. The old slot stays. Best effort. */
        void rollback() {
            for (int i = 0; i < files.size(); i++) {
                try {
                    byte[] b = before.get(i);
                    if (b == null) Files.deleteIfExists(files.get(i));
                    else Files.write(files.get(i), b);
                } catch (IOException | RuntimeException e) {
                    // best effort
                }
            }
            try {
                deleteTree(fresh);
            } catch (IOException | RuntimeException e) {
                // best effort
            }
        }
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

    /** The last change of a slot, or null for an empty slot. */
    Info info(String sessionId, String slot) {
        Path dir = slotDir(sessionId, slot);
        if (!Files.isRegularFile(dir.resolve(CHANGE))) return null;
        Change c;
        try {
            c = Json.read(dir.resolve(CHANGE), Change.class);
        } catch (IOException | RuntimeException e) {
            return null;
        }
        if (c == null) return null;
        Info i = new Info();
        i.what = c.what;
        i.text = c.text;
        i.at = c.at;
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
    void undo(String sessionId, String slot) throws IOException {
        Path dir = slotDir(sessionId, slot);
        if (!Files.isRegularFile(dir.resolve(CHANGE))) throw new SessionData.NotFound("undo: no change to take back");
        Change c = Json.read(dir.resolve(CHANGE), Change.class);
        String changed = changedFile(c);
        if (changed != null) throw new SessionWrite.Refused("undo: " + changed + " changed after this change");
        for (int i = 0; i < c.files.size(); i++) {
            Path target = Paths.get(c.files.get(i).path);
            if (c.files.get(i).present) {
                Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
                Files.write(tmp, Files.readAllBytes(dir.resolve(String.valueOf(i))));
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } else {
                Files.deleteIfExists(target);
            }
        }
        deleteTree(dir);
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
            } catch (UncheckedIOException e) {
                throw e.getCause();
            } finally {
                ds.close();
            }
        }
        Files.delete(n);
    }
}
