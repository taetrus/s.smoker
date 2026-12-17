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

    /** Time between the first look that finds an ended application and the second look before the clean-up (final review M-1). */
    static long confirmMs = 250;
    /** Test seam: runs after the first look found an ended application. Null in production. */
    static volatile Runnable afterEndedSeen;

    private static final Pattern JSON_NAME = Pattern.compile("wait-([0-9a-f]{8})\\.json");
    private static final Pattern LOCK_NAME = Pattern.compile("wait-([0-9a-f]{8})\\.lock");

    private MachineLock() {
    }

    /** The lock is still held after the window, or after the wait. */
    static class Busy extends IOException {
        private static final long serialVersionUID = 1L;

        Busy(String message) {
            super(message);
        }
    }

    /** A running application of another owner holds the machine (WP-15, R-83). The command adds its prefix to the message. */
    static final class AppBusy extends Busy {
        private static final long serialVersionUID = 1L;
        final String session;

        AppBusy(String session) {
            super("the machine is busy: an application is running (" + session + ")");
            this.session = session;
        }
    }

    /** The job needs the running application of its session, and there is none (WP-15). */
    static final class NoRunningApp extends IOException {
        private static final long serialVersionUID = 1L;

        NoRunningApp() {
            super("no running application of this session");
        }
    }

    /** Who takes the machine (spec 5.7). CONTROL: app close, app disconnect, app restart. */
    enum Use { FRESH, RUNNING, CONTROL }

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
     * {@code waitS} is 0. A fresh job with no application of its own.
     *
     * @throws Busy when the lock is still held after the window or the wait
     */
    static Closeable take(Path home, long waitS, Waiter info, PrintStream log) throws IOException {
        return take(home, waitS, info, log, Use.FRESH, null, DELETE_ONLY, "run");
    }

    /** The clean-up that only deletes the record. {@code AppCommand.CLEAN_UP} is the real one. */
    static final RunningApp.CleanUp DELETE_ONLY = new RunningApp.CleanUp() {
        @Override
        public void run(Path home, RunningApp.Record r, PrintStream log) {
            // nothing: the caller deletes app.json
        }
    };

    /**
     * Takes the machine lock as {@link #take(Path, long, Waiter, PrintStream)}, then applies the rule of the running application (spec 5.7).
     * An ended application is cleaned up first (for each use). A fresh job is busy while an application runs: it waits when it has wait
     * time left, else {@link AppBusy}. A job in the running application needs {@code sessionFolder} to own it, else {@link NoRunningApp}.
     *
     * @param command the name of the command for the texts ({@code run}, {@code record})
     * @throws Busy when the machine is held after the window or the wait, or an application of another owner runs (a fresh job)
     * @throws NoRunningApp when the use is RUNNING and no application of the session runs
     */
    static Closeable take(Path home, long waitS, Waiter info, PrintStream log, Use use, Path sessionFolder,
            RunningApp.CleanUp cleanUp, String command) throws IOException {
        long start = System.nanoTime();
        PrintStream out = log != null ? log : System.err;
        Files.createDirectories(home);
        Closeable lock;
        try {
            lock = SessionRuns.lock(home, FILE, WINDOW_MS);
        } catch (SessionRuns.InUse e) {
            if (waitS * 1000 <= WINDOW_MS) throw new Busy("the machine is busy");
            Closeable waited = waitFor(home, waitS, info, out, start, use, sessionFolder, cleanUp, command, null);
            sweep(home);
            return waited;
        }
        if (accepted(home, lock, use, sessionFolder, cleanUp, command, out)) {
            sweep(home);
            return lock;
        }
        String session = sessionText(home);
        if (waitS * 1000 <= WINDOW_MS) throw new AppBusy(session);
        Closeable waited = waitFor(home, waitS, info, out, start, use, sessionFolder, cleanUp, command, session);
        sweep(home);
        return waited;
    }

    /** The session of the running application for a text. */
    private static String sessionText(Path home) {
        RunningApp.Record r = RunningApp.read(home);
        if (r == null && !Files.isRegularFile(RunningApp.dir(home).resolve(RunningApp.FILE), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return RunningApp.NO_RECORD;
        return r == null || r.session == null ? RunningApp.UNKNOWN : r.session;
    }

    /**
     * The rule of the running application, with the lock held. True: keep the lock. False: a fresh job meets a running application; the
     * lock is released. Throws {@link NoRunningApp} (lock released) or the error of the release.
     */
    private static boolean accepted(Path home, Closeable lock, Use use, Path sessionFolder, RunningApp.CleanUp cleanUp,
            String command, PrintStream out) throws IOException {
        try {
            RunningApp.State state = RunningApp.state(home);
            if (state == RunningApp.State.ENDED || state == RunningApp.State.HELD_NO_RECORD) {
                // a second look before the clean-up: a short failure of the first look must not end a live application (final review M-1);
                // the same for a lock without a record: a late release or a short error must not block the job (N-8)
                Runnable seam = afterEndedSeen;
                if (seam != null) seam.run();
                try {
                    Thread.sleep(confirmMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException("interrupted while waiting for the machine");
                }
                state = RunningApp.state(home);
            }
            if (state == RunningApp.State.ENDED) {
                RunningApp.Record r = RunningApp.read(home);
                out.println(command + ": clean-up of the ended application of " + (r == null || r.session == null ? RunningApp.UNKNOWN : r.session));
                try {
                    cleanUp.run(home, r, out);
                } catch (Exception e) {
                    out.println(command + ": clean-up failed: " + (e instanceof IOException ? CommandOptions.reason((IOException) e) : String.valueOf(e.getMessage())));
                }
                RunningApp.delete(home);
                state = RunningApp.State.NONE;
            }
            if (use == Use.FRESH && state.holds()) {
                lock.close();
                return false;
            }
            if (use == Use.RUNNING && !(state == RunningApp.State.RUNNING && RunningApp.owns(RunningApp.read(home), sessionFolder))) {
                lock.close();
                throw new NoRunningApp();
            }
            return true;
        } catch (IOException | RuntimeException | Error e) {
            try {
                lock.close();
            } catch (IOException | RuntimeException x) {
                // the first error counts
            }
            throw e;
        }
    }

    private static Closeable waitFor(Path home, long waitS, Waiter info, PrintStream log, long start, Use use, Path sessionFolder,
            RunningApp.CleanUp cleanUp, String command, String appSession) throws IOException {
        log.println(command + ": the machine is busy; waiting at most " + waitS + " s");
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
            String app = appSession;
            while (true) {
                Closeable lock = null;
                if (use == Use.FRESH && RunningApp.state(home).holds()) {
                    // do not take machine.lock only to give it back: a click of a person would meet it (final review M-5)
                    app = sessionText(home);
                } else {
                    try {
                        lock = SessionRuns.lock(home, FILE, 0);
                    } catch (SessionRuns.InUse e) {
                        app = null;
                    }
                }
                if (lock != null) {
                    if (accepted(home, lock, use, sessionFolder, cleanUp, command, log)) {
                        log.println(command + ": the machine is free after " + (System.nanoTime() - start) / 1000000000L + " s");
                        return lock;
                    }
                    app = sessionText(home);
                }
                if (System.nanoTime() - end >= 0) {
                    if (app != null) throw new AppBusy(app);
                    throw new Busy("the machine is busy");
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
