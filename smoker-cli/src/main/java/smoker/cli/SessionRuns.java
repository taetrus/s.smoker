package smoker.cli;

import java.io.Closeable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Pattern;

/** The run folders of a session: names and deletion of old folders (WP-10, R-51). */
final class SessionRuns {

    /** The file names in a run folder (WP-11). */
    static final String LOCK = "run.lock";
    static final String STOP = "stop-request";
    static final String PROGRESS = "job-progress.json";
    static final String CLI_OUTPUT = "cli-output.log";
    static final String RESULT = smoker.core.model.JobResult.FILE;

    /** The names of the files that the CLI writes at the top of a run folder, besides the folder of each scenario. */
    private static final java.util.Set<String> FILES = new java.util.HashSet<String>(java.util.Arrays.asList(LOCK, STOP,
            PROGRESS, CLI_OUTPUT, RESULT, "cli-alive", "junit.xml", "report.html", "suite-result.json"));
    /**
     * The numbered and derived names: the files of each application start (SuiteRunner, {@code run --scenarios}), the logs
     * of the suite commands (SuiteCommands), the temporary file of an atomic write ({@code Json.writeAtomic}) and the
     * folder of a first attempt in a shared JVM ({@code <name>.shared}).
     */
    private static final java.util.regex.Pattern DERIVED = java.util.regex.Pattern.compile(
            "agent-end-[0-9]+|agent-[0-9]+\\.cfg|ack-[0-9]+\\.json|app-output-[0-9]+\\.log"
                    + "|(before|after|reset-[0-9]+)-[0-9]+\\.log|.*\\.tmp|.*\\.shared");

    /**
     * True when a scenario name is the name of a file at the top of a run folder, without regard to case. The result
     * folder of the scenario would have that name (F-49: {@code stop-request} stopped each later run).
     */
    static boolean isReserved(String scenarioName) {
        String n = scenarioName.toLowerCase(Locale.ROOT);
        return FILES.contains(n) || DERIVED.matcher(n).matches();
    }

    private SessionRuns() {
    }

    /**
     * Copies each entry of a run folder to {@code target}, with the subfolders, except the top-level {@code run.lock} and
     * {@code stop-request} (WP-14, R-77). It follows no link and copies none: a symbolic link or a junction is skipped.
     * It makes {@code target} and its parents.
     */
    static void copyRun(final Path runFolder, final Path target) throws IOException {
        Files.createDirectories(target);
        Files.walkFileTree(runFolder, new java.nio.file.SimpleFileVisitor<Path>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(Path dir, java.nio.file.attribute.BasicFileAttributes a) throws IOException {
                if (a.isSymbolicLink() || a.isOther() || (!dir.equals(runFolder) && !isPlainDirectory(dir))) return java.nio.file.FileVisitResult.SKIP_SUBTREE;
                Files.createDirectories(target.resolve(runFolder.relativize(dir).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes a) throws IOException {
                if (!a.isRegularFile()) return java.nio.file.FileVisitResult.CONTINUE;
                String name = file.getFileName().toString();
                if (file.getParent().equals(runFolder) && (LOCK.equals(name) || STOP.equals(name))) return java.nio.file.FileVisitResult.CONTINUE;
                Files.copy(file, target.resolve(runFolder.relativize(file).toString()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }

    /** The lock of a run folder is in use. */
    static final class InUse extends IOException {
        private static final long serialVersionUID = 1L;

        InUse(String message) {
            super(message);
        }
    }

    /**
     * The lock files that this JVM has locked ({@code <real folder>/<file name>}). A {@link FileLock} belongs to the whole JVM, and
     * on macOS and Linux a close of any channel of the file releases the locks of the JVM on it. So this JVM never opens a lock file
     * in this set. All access to a lock file is inside {@code synchronized (HELD)}.
     */
    private static final Set<Path> HELD = new HashSet<Path>();

    static Path key(Path runFolder) {
        try {
            return runFolder.toRealPath();
        } catch (IOException e) {
            return runFolder.toAbsolutePath().normalize();
        }
    }

    /** The key of one lock file in {@link #HELD}. */
    private static Path key(Path folder, String fileName) {
        return key(folder).resolve(fileName);
    }

    /**
     * Takes the exclusive lock of {@code run.lock} in the run folder and makes the file. Tries each 50 ms until {@code waitMs}.
     * {@code close()} releases the lock and keeps the file.
     *
     * @throws InUse when the lock is still held after the wait
     */
    static Closeable lock(Path runFolder, long waitMs) throws IOException {
        return lock(runFolder, LOCK, waitMs);
    }

    /**
     * Takes the exclusive lock of the file {@code fileName} in the folder and makes the file (WP-13: {@code record.lock}). Tries each
     * 50 ms until {@code waitMs}. {@code close()} releases the lock and keeps the file.
     *
     * @throws InUse when the lock is still held after the wait
     */
    static Closeable lock(Path runFolder, String fileName, long waitMs) throws IOException {
        final Path key = key(runFolder, fileName);
        long end = System.nanoTime() + waitMs * 1000000L;
        while (true) {
            synchronized (HELD) {
                if (!HELD.contains(key)) {
                    FileChannel ch = FileChannel.open(runFolder.resolve(fileName), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                    FileLock l = null;
                    try {
                        l = ch.tryLock();
                    } catch (OverlappingFileLockException e) {
                        l = null;
                    } catch (IOException e) {
                        ch.close();
                        throw e;
                    }
                    if (l != null) {
                        HELD.add(key);
                        return new Held(key, ch, l);
                    }
                    ch.close();
                }
            }
            if (System.nanoTime() - end >= 0) throw new InUse("the run " + runFolder.getFileName() + " is in use");
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("interrupted while waiting for the run lock");
            }
        }
    }

    private static final class Held implements Closeable {
        private final Path key;
        private final FileChannel channel;
        private final FileLock lock;
        private boolean closed;

        Held(Path key, FileChannel channel, FileLock lock) {
            this.key = key;
            this.channel = channel;
            this.lock = lock;
        }

        @Override
        public void close() throws IOException {
            synchronized (HELD) {
                if (closed) return;
                closed = true;
                try {
                    lock.release();
                } finally {
                    try {
                        channel.close();
                    } finally {
                        HELD.remove(key);
                    }
                }
            }
        }
    }

    /**
     * True when a run holds the lock of the folder, in this JVM or in another process. Makes no file. A missing file or folder
     * gives false. A folder that this JVM has locked gives true without a file access.
     */
    static boolean isRunning(Path runFolder) {
        return isLocked(runFolder, LOCK);
    }

    /**
     * True when the lock of the file {@code fileName} in the folder is held, in this JVM or in another process (WP-13:
     * {@code record.lock}). Makes no file. A missing file or folder gives false.
     */
    static boolean isLocked(Path runFolder, String fileName) {
        return isLocked(runFolder, fileName, false);
    }

    /**
     * As {@link #isLocked(Path, String)}, with the answer for a file that exists but cannot be opened or tested ({@code onError}). A
     * file that goes away between the check and the open gives false.
     */
    static boolean isLocked(Path runFolder, String fileName, boolean onError) {
        Path file = runFolder.resolve(fileName);
        synchronized (HELD) {
            if (HELD.contains(key(runFolder, fileName))) return true;
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return false;
            try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
                FileLock l = ch.tryLock(0L, Long.MAX_VALUE, true);
                if (l == null) return true;
                l.release();
                return false;
            } catch (OverlappingFileLockException e) {
                return true;
            } catch (java.nio.file.NoSuchFileException e) {
                return false;
            } catch (IOException e) {
                return onError;
            }
        }
    }

    /** Tells whether a run is in progress in a run folder. The server adds its own child process to the lock test (WP-11). */
    interface Running {
        boolean is(Path runFolder);

        /** True when {@link #is} is true for one run folder of the runs folder. {@link UiRuns} adds its child process (WP-12). */
        default boolean sessionRunning(Path runsFolder) {
            for (Path f : list(runsFolder)) {
                if (is(f)) return true;
            }
            return false;
        }

        /** True when a recording of the session holds its lock (WP-13). {@link UiRuns} adds its record child. */
        default boolean sessionRecording(Path sessionFolder) {
            return RecordSession.inProgress(sessionFolder.resolve(RecordSession.FOLDER));
        }
    }

    /** The test of the lock: {@link #isRunning}. */
    static final Running LOCKED = new Running() {
        @Override
        public boolean is(Path runFolder) {
            return isRunning(runFolder);
        }
    };

    /** The newest run folder that has {@code job-result.json}, or null. */
    static Path newestWithResult(Path runs) {
        List<Path> all = list(runs);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (Files.isRegularFile(all.get(i).resolve(RESULT))) return all.get(i);
        }
        return null;
    }

    /** The UTC time as {@code yyyyMMdd-HHmmss}. When the folder exists, the id gets {@code -2}, {@code -3} and so on. */
    static String newRunId(Path runs, long nowMs) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        String base = f.format(new Date(nowMs));
        String id = base;
        for (int n = 2; Files.exists(runs.resolve(id), LinkOption.NOFOLLOW_LINKS); n++) id = base + "-" + n;
        return id;
    }

    /**
     * A folder that is not a link and not another special entry. A Windows junction is a directory and also {@code isOther}
     * (JDK 8 {@code WindowsFileAttributes}: {@code isOther} is true for a reparse point that is not a symbolic link).
     */
    static boolean isPlainDirectory(Path p) {
        try {
            BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return a.isDirectory() && !a.isOther();
        } catch (IOException e) {
            return false;
        }
    }

    /** The direct subfolders in name sequence. A file, a link and a junction do not count. A missing folder gives an empty list. */
    static List<Path> list(Path runs) {
        List<Path> out = new ArrayList<Path>();
        if (!isPlainDirectory(runs)) return out;
        try (DirectoryStream<Path> s = Files.newDirectoryStream(runs)) {
            for (Path p : s) {
                if (isPlainDirectory(p)) out.add(p);
            }
        } catch (IOException e) {
            return out;
        }
        Collections.sort(out);
        return out;
    }

    private static final Pattern RUN_ID = Pattern.compile("[0-9]{8}-[0-9]{6}(-[0-9]+)?");

    /** True when the name has the form of a run id: {@code yyyyMMdd-HHmmss} with an optional {@code -n}. */
    static boolean isRunId(String name) {
        return RUN_ID.matcher(name).matches();
    }

    /**
     * Deletes the oldest run folders until {@code keepRuns} remain. The folder {@code keepId} stays and counts as one of them.
     * A run in progress (see {@link #isRunning}) stays. Only a plain folder whose name has the form of a run id is deleted and counted; other folders stay (R17).
     * {@code keepRuns} 0 deletes nothing. A link or a junction inside a folder is removed as an entry; its target stays.
     *
     * @return one text for each delete error
     */
    static List<String> prune(Path runs, int keepRuns, String keepId) {
        List<String> errors = new ArrayList<String>();
        if (keepRuns <= 0) return errors;
        List<Path> all = new ArrayList<Path>();
        for (Path p : list(runs)) if (isRunId(p.getFileName().toString())) all.add(p);
        int remaining = all.size();
        for (Path p : all) {
            if (remaining <= keepRuns) break;
            if (p.getFileName().toString().equals(keepId)) continue;
            if (isRunning(p)) continue;
            try {
                deleteTree(p);
                remaining--;
            } catch (IOException e) {
                errors.add("cannot delete " + p + ": " + e);
            }
        }
        return errors;
    }

    /** Deletes a file or a folder with its content. A link or a junction is removed as an entry; its target stays. */
    static void deleteTree(Path root) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) throws IOException {
                if (!a.isOther()) return FileVisitResult.CONTINUE;
                Files.delete(d);
                return FileVisitResult.SKIP_SUBTREE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                Files.delete(f);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                if (e != null) throw e;
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
