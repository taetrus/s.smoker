package smoker.cli;

import java.io.Closeable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.PrintStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import smoker.core.io.Json;

/**
 * The lock of the machine: one application at a time (WP-14, R-73, R-74). {@code <home>/machine.lock} is held by the starter of an
 * application. A starter that waits writes a pair of files in {@code <home>/wait/}: {@code wait-<token>.lock} (held while it waits)
 * and {@code wait-<token>.json} (the data). A pair with a free lock is a leftover.
 */
final class MachineLock {

    static final String FILE = "machine.lock";
    static final String WAIT = "wait";
    static final long WINDOW_MS = 2000;
    static final long POLL_MS = 500;
    static final int MAX_WAITING = 20;

    private static final Pattern JSON_NAME = Pattern.compile("wait-([0-9a-f]{8})\\.json");
    private static final Pattern LOCK_NAME = Pattern.compile("wait-([0-9a-f]{8})\\.lock");

    private MachineLock() {
    }

    /** The lock is still held after the window, or after the wait. */
    static final class Busy extends IOException {
        private static final long serialVersionUID = 1L;

        Busy(String message) {
            super(message);
        }
    }

    /** The content of {@code wait-<token>.json}. A null field is not in the file. */
    static final class Waiter {
        String session;
        String origin;
        String build;
        long since;
        long limitS;
    }

    /** The option when given, else {@code <user.home>/.smoker}; absolute and normalized. */
    static Path home(String option) {
        Path p = option != null ? Paths.get(option) : Paths.get(System.getProperty("user.home"), ".smoker");
        return p.toAbsolutePath().normalize();
    }

    /**
     * Takes the machine lock: tries for {@link #WINDOW_MS}; then, when {@code waitS} is more than the window, waits and shows the wait
     * in {@code <home>/wait/}. The limit counts from the call. Makes the home folder. {@code info} and {@code log} can be null when
     * {@code waitS} is 0.
     *
     * @throws Busy when the lock is still held after the window or the wait
     */
    static Closeable take(Path home, long waitS, Waiter info, PrintStream log) throws IOException {
        long start = System.nanoTime();
        Files.createDirectories(home);
        Closeable lock;
        try {
            lock = SessionRuns.lock(home, FILE, WINDOW_MS);
        } catch (SessionRuns.InUse e) {
            if (waitS * 1000 <= WINDOW_MS) throw new Busy("the machine is busy");
            lock = waitFor(home, waitS, info, log, start);
        }
        sweep(home);
        return lock;
    }

    private static Closeable waitFor(Path home, long waitS, Waiter info, PrintStream log, long start) throws IOException {
        log.println("run: the machine is busy; waiting at most " + waitS + " s");
        Path folder = home.resolve(WAIT);
        Files.createDirectories(folder);
        String token = String.format(Locale.ROOT, "%08x", ThreadLocalRandom.current().nextInt());
        String lockName = "wait-" + token + ".lock";
        Path json = folder.resolve("wait-" + token + ".json");
        // A lock test of a sweep in another process can hold the new file for an instant: wait as for the machine lock.
        Closeable mark = SessionRuns.lock(folder, lockName, WINDOW_MS);
        try {
            info.limitS = waitS;
            Json.writeAtomic(json, info);
            long end = start + waitS * 1000000000L;
            while (true) {
                try {
                    Closeable lock = SessionRuns.lock(home, FILE, 0);
                    log.println("run: the machine is free after " + (System.nanoTime() - start) / 1000000000L + " s");
                    return lock;
                } catch (SessionRuns.InUse e) {
                    if (System.nanoTime() - end >= 0) throw new Busy("the machine is busy");
                }
                try {
                    Thread.sleep(POLL_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException("interrupted while waiting for the machine");
                }
            }
        } finally {
            // An error here must not replace the lock or Busy (on Windows a scanner can hold a new file open). The next sweep
            // deletes a pair that stays.
            deleteQuietly(json);
            try {
                mark.close();
            } catch (IOException | RuntimeException e) {
                // ignore
            }
            deleteQuietly(folder.resolve(lockName));
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException | RuntimeException e) {
            // ignore
        }
    }

    static boolean isHeld(Path home) {
        return SessionRuns.isLocked(home, FILE);
    }

    /** The pairs whose lock is held, the oldest first, at most {@link #MAX_WAITING}. Throws no exception. */
    static List<Waiter> waiting(Path home) {
        List<Waiter> out = new ArrayList<Waiter>();
        Path folder = home.resolve(WAIT);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(folder)) {
            for (Path f : ds) {
                java.util.regex.Matcher m = JSON_NAME.matcher(f.getFileName().toString());
                if (!m.matches() || !Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) continue;
                if (!SessionRuns.isLocked(folder, "wait-" + m.group(1) + ".lock")) continue;
                try {
                    Waiter w = Json.read(f, Waiter.class);
                    if (w != null) out.add(w);
                } catch (IOException | RuntimeException e) {
                    // not readable: skip
                }
            }
        } catch (IOException | RuntimeException e) {
            // no folder, or not readable: no waiters
        }
        Collections.sort(out, new Comparator<Waiter>() {
            @Override
            public int compare(Waiter a, Waiter b) {
                return a.since < b.since ? -1 : a.since > b.since ? 1 : 0;
            }
        });
        return out.size() > MAX_WAITING ? new ArrayList<Waiter>(out.subList(0, MAX_WAITING)) : out;
    }

    /** Deletes the pairs whose lock is free. Ignores each error. */
    static void sweep(Path home) {
        Path folder = home.resolve(WAIT);
        List<String> tokens = new ArrayList<String>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(folder)) {
            for (Path f : ds) {
                String n = f.getFileName().toString();
                java.util.regex.Matcher m = LOCK_NAME.matcher(n);
                if (!m.matches()) m = JSON_NAME.matcher(n);
                if (m.matches() && !tokens.contains(m.group(1))) tokens.add(m.group(1));
            }
        } catch (IOException | RuntimeException e) {
            return;
        }
        for (String t : tokens) {
            try {
                if (SessionRuns.isLocked(folder, "wait-" + t + ".lock")) continue;
                Files.deleteIfExists(folder.resolve("wait-" + t + ".json"));
                Files.deleteIfExists(folder.resolve("wait-" + t + ".lock"));
            } catch (IOException | RuntimeException e) {
                // ignore
            }
        }
    }
}
