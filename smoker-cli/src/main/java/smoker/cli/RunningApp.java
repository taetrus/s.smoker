package smoker.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import smoker.core.io.Json;

/**
 * The record of the running application (WP-15, R-83): {@code <home>/app/app.json} (data) and {@code <home>/app/app.lock} (the agent in
 * the application holds an exclusive lock on it). The data file and the lock file are two files: this class never reads
 * {@code app.lock}, because on Windows a held Java lock is mandatory.
 */
final class RunningApp {

    static final String DIR = "app";
    static final String LOCK = "app.lock";
    static final String FILE = "app.json";
    /** Shown in a text when the record is damaged. */
    static final String UNKNOWN = "unknown session";
    /** Shown in a text when a lock is held and there is no record. */
    static final String NO_RECORD = "no record of its session";
    /** What a user does in the state {@code HELD_NO_RECORD} (final review M-2, D-4). */
    static final String HELD_TEXT = "app: an application holds the application lock and has no record. End that application,"
            + " or leave it with: app disconnect --pid <pid> --agent <agent jar>";

    private RunningApp() {
    }

    /** A process with its start time, so that a later command does not take another process with the same id. */
    static final class Proc {
        long pid;
        /** ISO-8601 instant. */
        String started;
    }

    /** The content of {@code app.json} (spec 5.1). A null field is not in the file. */
    static final class Record {
        int schemaVersion;
        /** {@code started} or {@code connected}. */
        String kind;
        String session;
        long pid;
        /**
         * The exact start time of {@code pid} (ISO-8601), read when the record was made. The force stop of {@code pid} needs it. A record
         * without it gets no force stop of {@code pid}.
         */
        String pidStarted;
        Proc launcher;
        String since;
        String name;
        String java;
        String agentId;
        /** The absolute path of the agent jar that the application loaded; {@code app close} uses it when it gets no {@code --agent}. */
        String agentJar;
        String build;
        String suite;
        List<Proc> background;
    }

    /**
     * {@code HELD_NO_RECORD}: a process holds {@code app.lock} and there is no {@code app.json} (the user deleted it, a failed
     * {@code app disconnect}, a start that did not finish). The machine is busy for a fresh job, no running application has a record to use,
     * and the clean-up never runs (final review M-2).
     */
    enum State {
        NONE, RUNNING, ENDED, HELD_NO_RECORD;

        /** True when an application lives and the machine is busy for a fresh job: {@code RUNNING} or {@code HELD_NO_RECORD}. */
        boolean holds() {
            return this == RUNNING || this == HELD_NO_RECORD;
        }
    }

    /** The clean-up of an ended application. The record is null when {@code app.json} is damaged. {@code home} is the home folder of the tool. */
    interface CleanUp {
        void run(Path home, Record r, PrintStream log);
    }

    static Path dir(Path home) {
        return home.resolve(DIR);
    }

    /**
     * No file and a free lock: NONE. No file and a held lock: HELD_NO_RECORD. A file and a held lock: RUNNING. A file and a free lock:
     * ENDED. A damaged file counts as a file.
     */
    static State state(Path home) {
        if (!Files.isRegularFile(dir(home).resolve(FILE), LinkOption.NOFOLLOW_LINKS)) return alive(home) ? State.HELD_NO_RECORD : State.NONE;
        return alive(home) ? State.RUNNING : State.ENDED;
    }

    /** The record, or null when the file is absent or damaged. */
    static Record read(Path home) {
        Path f = dir(home).resolve(FILE);
        if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) return null;
        try {
            return Json.read(f, Record.class);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Writes the record to a temporary file and moves it. */
    static void write(Path home, Record r) throws IOException {
        Files.createDirectories(dir(home));
        Json.writeAtomic(dir(home).resolve(FILE), r);
    }

    /** Deletes the record. Ignores each error. */
    static void delete(Path home) {
        try {
            Files.deleteIfExists(dir(home).resolve(FILE));
        } catch (IOException | RuntimeException e) {
            // ignore
        }
    }

    /**
     * True when the lock of {@code app.lock} is held. A file that cannot be opened or tested counts as held: a read error is not an
     * end, and a wrong end would start the clean-up of a live application (final review M-1).
     */
    static boolean alive(Path home) {
        return SessionRuns.isLocked(dir(home), LOCK, true);
    }

    /** True when the session folder is the owner of the application. Compares real paths; a missing folder is not equal. */
    static boolean owns(Record r, Path sessionFolder) {
        if (r == null || r.session == null || sessionFolder == null) return false;
        try {
            return java.nio.file.Paths.get(r.session).toRealPath().equals(sessionFolder.toRealPath());
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
