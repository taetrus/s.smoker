package smoker.cli;

import smoker.core.io.ArgCode;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Start and stop of a run by the server (WP-11, R-54, R-56). A start makes the run folder and starts
 * {@code run --session} as a child process. A stop makes the file {@code stop-request}. The state of a run is in the
 * files of the run folder. This class keeps only the child that it started. The server does not stop the child when it
 * ends itself: the run goes on (spec 6.3).
 */
final class UiRuns implements SessionRuns.Running {

    /** Starts a process for a command. The output (stdout and stderr) goes to the file {@code output}; the process has no input. */
    interface Starter {
        Process start(List<String> command, Path output) throws IOException;
    }

    /** A start or a stop that the server refuses (status 409). The text is for the user. */
    static final class Refused extends IOException {
        private static final long serialVersionUID = 1L;

        Refused(String message) {
            super(message);
        }
    }

    /** The child process did not start (status 500). The text starts with {@code run: }. */
    static final class StartFailed extends IOException {
        private static final long serialVersionUID = 1L;

        StartFailed(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** The run that is in progress. */
    static final class Active {
        final String sessionId;
        final String sessionName;
        final String runId;

        Active(String sessionId, String sessionName, String runId) {
            this.sessionId = sessionId;
            this.sessionName = sessionName;
            this.runId = runId;
        }
    }

    /** The {@code run} part of a session detail. A null field is not in the JSON. */
    static final class RunPart {
        boolean canRun;
        /** {@code noAgent}, {@code active}, {@code activeRecord} (WP-13), {@code application} (WP-15), {@code machine} (WP-14) or {@code invalid}. */
        String reason;
        Active activeRun;
        /** The recording in progress for the reason {@code activeRecord} (WP-13). */
        UiRecord.Active activeRecord;
        /** The jobs that wait for the machine, the oldest first (WP-14). Null when none waits. */
        List<Waiting> waiting;
        /** True when a running application of this session lives (WP-15). Null, so absent, otherwise. */
        Boolean running;
    }

    /** A job that waits for the machine (WP-14, R-74). A null field is not in the JSON. */
    static final class Waiting {
        /** The id of the listed session, or null for a folder that is not listed. */
        String sessionId;
        String sessionName;
        String origin;
        String build;
        long since;
        long limitS;
    }

    /** The starter of the server: {@link ProcessBuilder}, no shell. The input of the child is closed at once. */
    static final Starter PROCESS = new Starter() {
        @Override
        public Process start(List<String> command, Path output) throws IOException {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(output.toFile()));
            Process p = pb.start();
            try {
                p.getOutputStream().close();
            } catch (IOException e) {
                // The child ended already; nothing reads its input.
            }
            return p;
        }
    };

    private static final class Child {
        final Process process;
        final Path key;
        final String sessionId;
        final Path sessionFolder;
        final String runId;

        Child(Process process, Path key, String sessionId, Path sessionFolder, String runId) {
            this.process = process;
            this.key = key;
            this.sessionId = sessionId;
            this.sessionFolder = sessionFolder;
            this.runId = runId;
        }
    }

    private static final int ID_TRIES = 5;

    private final SessionList list;
    private final Path agentJar;
    private final Starter starter;
    private final AtomicReference<Child> child = new AtomicReference<Child>();
    /** The recordings of the server: no run starts while one is in progress (WP-13, spec section 8.6). */
    private volatile UiRecord record;
    /** The running application (WP-15): a run starts in it, or is refused when it is another session's. */
    private volatile UiApp app;

    private final Path home;

    UiRuns(SessionList list, Path agentJar, Starter starter, Path home) {
        this.list = list;
        this.agentJar = agentJar;
        this.starter = starter;
        this.home = home.toAbsolutePath().normalize();
    }

    /** The home folder of {@code ui}: the children take the machine lock there (WP-14). */
    Path home() {
        return home;
    }

    /** Sets the recordings that this class asks before a start and for a write of a session (WP-13). */
    void recordCheck(UiRecord r) {
        this.record = r;
    }

    /** Sets the running application of the server (WP-15). */
    void appCheck(UiApp a) {
        this.app = a;
    }

    /** The running application of the server, or null when none was set. */
    UiApp app() {
        return app;
    }

    /** The recordings of the server, or null when none were set. */
    UiRecord record() {
        return record;
    }

    /**
     * True when a recording of the session is in progress: the record child of this server for the folder lives, or a
     * process holds the lock of {@code record.lock} (WP-13, spec section 8.7). Writes of a session need false.
     */
    @Override
    public boolean sessionRecording(Path sessionFolder) {
        UiRecord r = record;
        return r != null ? r.inProgress(sessionFolder) : SessionRuns.Running.super.sessionRecording(sessionFolder);
    }

    /**
     * Starts a run of the session.
     *
     * @return the run id
     * @throws Refused when the session is not valid, the server has no agent jar, or a run or a recording is in progress
     * @throws StartFailed when the child does not start; the run folder is removed again
     */
    synchronized String start(SessionList.Entry e) throws IOException {
        return start(e, null);
    }

    /**
     * As {@link #start(SessionList.Entry)} with a build name of the list of {@code GET .../builds}.
     *
     * @param buildName null or "" is the default build
     * @throws UiRecord.Invalid (400, field build) for a name that is not in the list, a missing choice or a suite without the token
     */
    synchronized String start(SessionList.Entry e, String buildName) throws IOException {
        return start(e, buildName, null);
    }

    /**
     * As {@link #start(SessionList.Entry, String)}; {@code only} (null for a full run) is the list of scenario keys to run (F-38, R-91).
     *
     * @throws UiRecord.Invalid (400, field only) for an empty list or a key that is not in the list of the server
     */
    synchronized String start(SessionList.Entry e, String buildName, List<String> only) throws IOException {
        checkOnly(e, only);
        boolean running = ownApp(e.path);
        if (running && buildName != null && !buildName.isEmpty()) {
            throw new UiRecord.Invalid("run: --build cannot be used with the running application", "build");
        }
        Path build = running ? null : buildOf("run", e, buildName);
        SessionData.SessionSummary summary = SessionData.summary(e, this);
        RunPart part = runPart(summary);
        if (!part.canRun) throw new Refused(refusalText(part, summary));
        String jarProblem = CodePage.agentJarProblem("run", agentJar);
        if (jarProblem != null) throw new Refused(jarProblem);
        Path folder = Paths.get(e.path).toAbsolutePath().normalize();
        Path runs = SessionFile.runs(folder);
        String id = null;
        Path runFolder = null;
        try {
            Files.createDirectories(runs);
            for (int i = 0; i < ID_TRIES && id == null; i++) {
                String candidate = SessionRuns.newRunId(runs, System.currentTimeMillis());
                try {
                    runFolder = Files.createDirectory(runs.resolve(candidate));
                    id = candidate;
                } catch (FileAlreadyExistsException ex) {
                    // Another process took the id between the check and the make: try the next id.
                }
            }
        } catch (IOException ex) {
            throw new StartFailed("run: the run folder cannot be made: " + ex, ex);
        }
        if (id == null) throw new StartFailed("run: no free run id in " + runs, null);
        Path output = runFolder.resolve(SessionRuns.CLI_OUTPUT);
        List<String> command = new ArrayList<String>();
        command.add("run");
        command.add("--session");
        command.add(folder.toString());
        command.add("--agent");
        command.add(agentJar.toString());
        command.add("--run-id");
        command.add(id);
        command.add("--home");
        command.add(home.toString());
        command.add("--origin");
        command.add("ui");
        if (only != null) {
            command.add("--only");
            command.add(String.join(",", only));
        }
        if (running) {
            command.add("--running");
        } else if (build != null) {
            command.add("--build");
            command.add(build.toString());
        }
        command = childCommand(command);
        Process p;
        try {
            p = starter.start(command, output);
        } catch (IOException | RuntimeException ex) {
            removeAfterFailedStart(runFolder);
            throw new StartFailed("run: the child process did not start: " + ex, ex);
        }
        final Child c = new Child(p, SessionRuns.key(runFolder), e.id, folder, id);
        child.set(c);
        Thread waiter = new Thread("ui-run-" + id) {
            @Override
            public void run() {
                try {
                    c.process.waitFor();
                } catch (InterruptedException ex) {
                    return;
                }
                child.compareAndSet(c, null);
            }
        };
        waiter.setDaemon(true);
        waiter.start();
        return id;
    }

    /** The 400 cases of {@code only}. A session that cannot be read passes: the later test of the session refuses it. */
    static void checkOnly(SessionList.Entry e, List<String> only) throws UiRecord.Invalid {
        if (only == null) return;
        if (only.isEmpty()) throw new UiRecord.Invalid("run: only needs at least one scenario", "only");
        for (String k : only) {
            if (k.indexOf(',') >= 0) { // the child gets the keys as one text with commas (F-53)
                throw new UiRecord.Invalid("run: the scenario key " + k + " has a comma; rename the scenario to run it alone", "only");
            }
            if (k.startsWith("--")) { // the child reads the key as an option (F-58)
                throw new UiRecord.Invalid("run: the scenario key " + k + " starts with --; rename the scenario to run it alone", "only");
            }
        }
        SessionFile s;
        try {
            s = SessionFile.read(Paths.get(e.path).toAbsolutePath().normalize());
        } catch (IOException | RuntimeException ex) {
            return;
        }
        java.util.Set<String> keys = SessionData.keyedFiles(s).keySet();
        for (String k : only) {
            if (!keys.contains(k)) throw new UiRecord.Invalid("run: no scenario " + k + " in the suite", "only");
        }
    }

    /**
     * The folder of a listed build name, or null. The 400 cases come before the busy tests that give 409. A session
     * that cannot be read gives null: the later test of the session refuses it.
     */
    static Path buildOf(String prefix, SessionList.Entry e, String buildName) throws UiRecord.Invalid {
        SessionFile s;
        try {
            s = SessionFile.read(Paths.get(e.path).toAbsolutePath().normalize());
        } catch (IOException | RuntimeException ex) {
            return null;
        }
        return SessionBuild.forRequest(prefix, s, buildName);
    }

    /**
     * Asks a run to stop: makes {@code stop-request} in its run folder.
     *
     * @param runsFolder the {@code runs} folder of the session (it needs no right {@code session.json})
     * @param runId a run id that names a folder of the session (the caller checks it)
     * @throws Refused when the run is not in progress
     */
    void stop(Path runsFolder, String runId) throws IOException {
        Path runFolder = runsFolder.resolve(runId);
        if (!is(runFolder)) throw new Refused("run: the run is not in progress");
        try {
            Files.write(runFolder.resolve(SessionRuns.STOP), new byte[0]);
        } catch (NoSuchFileException e) {
            throw new Refused("run: the run is not in progress");
        }
    }

    /**
     * The run in progress, or null: the live child of this server, else the newest run folder of a listed session
     * that holds its lock. Does not wait for a running {@link #start}. A listed session that is missing or damaged is skipped.
     * The name of the session is read when the question comes.
     *
     * @throws SessionList.ReadError when the session list cannot be read
     */
    Active active() throws IOException {
        Child c = child.get();
        if (c != null && c.process.isAlive()) {
            return new Active(c.sessionId, nameOf(c.sessionId, c.sessionFolder), c.runId);
        }
        List<SessionList.Entry> all = list.entries();
        for (SessionList.Entry e : all) {
            try {
                Path folder = Paths.get(e.path).toAbsolutePath().normalize();
                Path newest = newestRun(SessionFile.runs(folder));
                if (newest != null && SessionRuns.isRunning(newest)) {
                    return new Active(e.id, nameOf(e.id, folder), newest.getFileName().toString());
                }
            } catch (RuntimeException ex) {
                // A path that is not a path: this session has no run for us.
            }
        }
        return null;
    }

    /** True for the folder of the live child from its start on, and for each folder that holds a run lock. */
    @Override
    public boolean is(Path runFolder) {
        Child c = child.get();
        if (c != null && c.process.isAlive() && c.key.equals(SessionRuns.key(runFolder))) return true;
        return SessionRuns.isRunning(runFolder);
    }

    /**
     * True when a run of the session is in progress: a folder of the runs folder holds a run lock (or is the folder of the live
     * child), or the live child of this server for this runs folder has no folder yet. Writes of a session need false (WP-12).
     */
    @Override
    public boolean sessionRunning(Path runsFolder) {
        for (Path f : SessionRuns.list(runsFolder)) {
            if (is(f)) return true;
        }
        Child c = child.get();
        return c != null && c.process.isAlive() && SessionRuns.key(SessionFile.runs(c.sessionFolder)).equals(SessionRuns.key(runsFolder));
    }

    /** The {@code run} part for the detail of a session. The first rule that applies wins: active, activeRecord, machine, invalid, noAgent. */
    RunPart runPart(SessionData.SessionSummary summary) throws IOException {
        RunPart r = new RunPart();
        Active a = active();
        UiRecord rec = record;
        UiRecord.Active ar = a == null && rec != null ? rec.active() : null;
        if (a != null) {
            r.reason = "active";
            r.activeRun = a;
        } else if (ar != null) {
            r.reason = "activeRecord";
            r.activeRecord = ar;
        } else if (anotherApp(summary.path)) {
            r.reason = "application";
        } else if (MachineLock.isHeld(home)) {
            r.reason = "machine";
        } else if (!"ok".equals(summary.state) || summary.error != null) {
            r.reason = "invalid";
        } else if (agentJar == null) {
            r.reason = "noAgent";
        } else {
            r.canRun = true;
        }
        if (ownApp(summary.path)) r.running = Boolean.TRUE;
        r.waiting = waiting();
        return r;
    }

    /** True when a running application of another session lives, or a lock is held without a record (WP-15). A path that is not a path is false. */
    boolean anotherApp(String sessionPath) {
        UiApp a = app;
        Path f = folderOfPath(sessionPath);
        return a != null && f != null && (a.runningForAnother(f) || a.heldWithoutRecord());
    }

    /** The text of the reason {@code application} for a command prefix ({@code run} or {@code record}). */
    String applicationText(String prefix) {
        UiApp a = app;
        return prefix + (a != null && a.heldWithoutRecord() ? ": an application holds the application lock and has no record"
                : ": an application of another session is running");
    }

    /** True when a running application of this session lives (WP-15). */
    boolean ownApp(String sessionPath) {
        UiApp a = app;
        Path f = folderOfPath(sessionPath);
        return a != null && f != null && a.runningFor(f);
    }

    static Path folderOfPath(String sessionPath) {
        try {
            return sessionPath == null ? null : Paths.get(sessionPath).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The jobs that wait for the machine, the oldest first, or null when none waits (WP-14, R-74). Throws no exception. */
    List<Waiting> waiting() {
        List<MachineLock.Waiter> found = MachineLock.waiting(home);
        if (found.isEmpty()) return null;
        List<SessionList.Entry> listed;
        try {
            listed = list.entries();
        } catch (IOException | RuntimeException e) {
            listed = new ArrayList<SessionList.Entry>();
        }
        List<Waiting> out = new ArrayList<Waiting>();
        for (MachineLock.Waiter w : found) {
            Waiting x = new Waiting();
            x.origin = w.origin;
            x.build = w.build;
            x.since = w.since;
            x.limitS = w.limitS;
            Path folder = null;
            try {
                folder = w.session == null ? null : Paths.get(w.session).toAbsolutePath().normalize();
            } catch (RuntimeException e) {
                // not a path: no match
            }
            for (SessionList.Entry e : listed) {
                try {
                    if (folder != null && SessionRuns.key(Paths.get(e.path).toAbsolutePath().normalize()).equals(SessionRuns.key(folder))) {
                        x.sessionId = e.id;
                        x.sessionName = nameOf(e.id, folder);
                        break;
                    }
                } catch (RuntimeException ex) {
                    // a path that is not a path: no match
                }
            }
            if (x.sessionName == null) {
                Path fn = folder == null ? null : folder.getFileName();
                x.sessionName = fn != null ? fn.toString() : String.valueOf(w.session);
            }
            out.add(x);
        }
        return out;
    }

    private String refusalText(RunPart part, SessionData.SessionSummary summary) {
        if ("active".equals(part.reason)) return "run: a run is in progress";
        if ("activeRecord".equals(part.reason)) return "run: a recording is in progress";
        if ("application".equals(part.reason)) return applicationText("run");
        if ("machine".equals(part.reason)) return "run: the machine is in use";
        if ("invalid".equals(part.reason)) return invalidText(summary);
        return "run: the server knows no agent jar; start ui with --agent";
    }

    /** The refusal text of an invalid or missing session. */
    static String invalidText(SessionData.SessionSummary summary) {
        return summary.error != null ? summary.error : "session: no " + SessionFile.FILE + " in " + summary.path;
    }

    /** The newest folder whose name is a run id: another folder (for example {@code old}) sorts after the run ids and is no run. */
    private static Path newestRun(Path runsFolder) {
        List<Path> all = SessionRuns.list(runsFolder);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (SessionRuns.isRunId(all.get(i).getFileName().toString())) return all.get(i);
        }
        return null;
    }

    static String nameOf(String id, Path folder) {
        try {
            return SessionFile.read(folder).name;
        } catch (IOException | RuntimeException ex) {
            String name = SessionFile.nameOfInvalid(folder);
            return name != null ? name : id;
        }
    }

    /** The command line of a CLI child: the Java, the class path, the main class and the tool arguments in the ASCII form (R-86). */
    static List<String> childCommand(List<String> toolArgs) {
        List<String> command = new ArrayList<String>();
        command.add(javaCommand());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add("smoker.cli.Main");
        command.addAll(ArgCode.encodeArgs(toolArgs));
        return command;
    }

    static String javaCommand() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        return Paths.get(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString();
    }

    /** Removes the run folder when it is empty or holds only the output file of this start. */
    private static void removeAfterFailedStart(Path runFolder) {
        try (DirectoryStream<Path> s = Files.newDirectoryStream(runFolder)) {
            for (Path p : s) {
                if (!SessionRuns.CLI_OUTPUT.equals(p.getFileName().toString())) return;
            }
        } catch (IOException e) {
            return;
        }
        try {
            Files.deleteIfExists(runFolder.resolve(SessionRuns.CLI_OUTPUT));
            Files.delete(runFolder);
        } catch (IOException e) {
            // The folder stays; it is a run folder without a result (spec 6.5).
        }
    }
}
