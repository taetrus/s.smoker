package smoker.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.ConfigFile;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.proc.Processes;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * {@code record --session <folder> --agent <jar> --scenario <key> [--new]} (WP-13, R-63, R-66). It prepares the record folder
 * {@code <session>/record/}, runs the {@code before} commands of the suite, starts the application with the agent in record mode
 * and the key {@code controlDir}, watches the stop file, runs the {@code after} commands and writes {@code record-result.json}.
 * It writes no file of the session outside {@code record/}. The server starts it as a child process; a person can start it too.
 */
final class RecordSession {

    /** The record folder in the session folder, and its files (spec section 5). */
    static final String FOLDER = "record";
    static final String LOCK = "record.lock";
    static final String GITIGNORE = ".gitignore";
    static final String RECORD = "record.json";
    static final String AGENT_CFG = "agent.cfg";
    static final String DRAFT = "draft";
    static final String COMMANDS = "commands.jsonl";
    static final String EVENTS = "events.jsonl";
    /** The server reads an event line up to this length; it counts a longer line and skips it (I-1). */
    static final int EVENT_LINE_LIMIT = 8 * 1024 * 1024;
    static final String STOP = "stop-request";
    static final String APP_OUTPUT = "app-output.log";
    static final String CLI_OUTPUT = "cli-output.log";
    static final String SAVED = "saved.json";
    static final String RESULT = "record-result.json";

    /** The name rule of a new scenario (spec section 9.2). */
    static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private static final Collection<String> OPTIONS = Arrays.asList("session", "agent", "scenario", "new", "home", "build");
    /** The agent keys that only a replay uses: a recording does not get them. */
    private static final Set<String> REPLAY_KEYS = new HashSet<String>(Arrays.asList("out", "aliveFile", "exitWhenDone",
            "stopOnFail", "failLevel", "failRegex", "allowRegex", "logPattern", "screenshots", "label", "resetScenario"));
    private static final long LOCK_WAIT_MS = 2000;
    private static final long POLL_MS = 500;
    private static final long DEFAULT_STOP_TIMEOUT_MS = 10_000;
    /** The exit value in {@code record-result.json} when the application gave none: it did not start, or Ctrl+C ended the CLI. */
    private static final int NO_EXIT = -1;

    /** Test seam: the stop of a process tree; {@link Processes#stopTree} by default. */
    static SuiteRunner.Stopper stopper = new SuiteRunner.Stopper() {
        @Override
        public boolean stopTree(Process p) {
            return Processes.stopTree(p);
        }
    };

    private RecordSession() {
    }

    /** {@code <session>/record}. */
    static Path folder(SessionFile s) {
        return s.folder.resolve(FOLDER);
    }

    /** True when a recording holds the lock of {@code record.lock}, in this JVM or in another process. Makes no file. */
    static boolean inProgress(Path recordFolder) {
        return SessionRuns.isLocked(recordFolder, LOCK);
    }

    /** Deletes each entry of the folder except {@code record.lock}. */
    static void clear(Path recordFolder) throws IOException {
        List<Path> entries = new ArrayList<Path>();
        try (DirectoryStream<Path> d = Files.newDirectoryStream(recordFolder)) {
            for (Path p : d) {
                if (!LOCK.equals(p.getFileName().toString())) entries.add(p);
            }
        }
        for (Path p : entries) SessionRuns.deleteTree(p);
    }

    /** The folder for a new scenario, or null (the first folder entry of the suite, as {@link SessionData#firstFolder} gives it). */
    static Path newScenarioFolder(SessionFile s) {
        try {
            JsonElement tree = Json.readTree(s.suite);
            if (tree == null || !tree.isJsonObject()) return null;
            return SessionData.firstFolder(tree.getAsJsonObject(), s.suite.getParent());
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The command. Exit code 2 for an error before the recording and for a failed {@code before} command, else 0. */
    static int run(Map<String, String> o) throws Exception {
        for (String k : new String[] {"app", "log"}) {
            if (o.containsKey(k)) return error("record: --session cannot be used with --" + k);
        }
        for (String k : o.keySet()) {
            if (!OPTIONS.contains(k)) return error("record: --" + k + " is not permitted with --session");
        }
        for (String k : new String[] {"agent", "scenario"}) {
            if (!o.containsKey(k)) return error("missing --" + k);
        }
        String key = o.get("scenario");
        boolean isNew = o.containsKey("new");
        if (key.indexOf('/') >= 0 || key.indexOf('\\') >= 0 || key.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return error("record: with --session, --scenario is a scenario key, not a path");
        }
        // Step 1: the session file and the suite, as run --session reads them.
        SessionFile session;
        SuiteFile suite;
        try {
            session = SessionFile.read(Paths.get(o.get("session")));
            suite = SuiteFile.read(session.suite, isNew);
        } catch (IllegalArgumentException e) {
            return error("record: " + e.getMessage());
        }
        Path build;
        try {
            build = SessionBuild.resolve("record", suite, session, o.get("build"));
        } catch (IllegalArgumentException e) {
            return error(e.getMessage()); // the text has its prefix
        }
        suite.applyBuild(build);
        // Step 2: the key.
        Map<String, Path> keyed = SessionData.keyedFiles(session);
        Path scenario = keyed.get(key);
        if (!isNew) {
            if (scenario == null) return error("record: no scenario " + key);
            try {
                Main.validated(scenario);
            } catch (IllegalArgumentException e) {
                return error("record: " + e.getMessage());
            }
        } else {
            for (String k : keyed.keySet()) {
                if (k.toLowerCase(Locale.ROOT).equals(key.toLowerCase(Locale.ROOT))) return error("record: the scenario " + key + " exists");
            }
            if (!NAME.matcher(key).matches()) {
                return error("record: the name \"" + key + "\" is not valid: use 1 to 64 letters, digits, - and _");
            }
            if (newScenarioFolder(session) == null) {
                return error("record: the suite names each scenario file. Add a folder to \"scenarios\" in suite.json, then record.");
            }
        }
        // Step 2a: the machine lock (WP-14, R-73). A recording and a pipeline run never operate at the same time.
        Path home;
        try {
            home = MachineLock.home(o.get("home"));
        } catch (java.nio.file.InvalidPathException e) {
            return error("record: --home is not a path: " + o.get("home"));
        }
        Closeable machine;
        try {
            machine = MachineLock.take(home, 0, null, System.err, MachineLock.Use.FRESH, session.folder, MachineLock.DELETE_ONLY, "record");
        } catch (MachineLock.Busy e) {
            System.err.println("record: " + e.getMessage());
            return Main.EXIT_BUSY;
        } catch (java.io.InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            return error("record: cannot take the machine lock in " + home + ": " + Main.reason(e));
        }
        try {
            // Step 3: the folder and its lock.
            Path folder = folder(session);
            Closeable lock;
            try {
                Files.createDirectories(folder);
                lock = SessionRuns.lock(folder, LOCK, LOCK_WAIT_MS);
            } catch (SessionRuns.InUse e) {
                return error("record: a recording of this session is in progress");
            } catch (java.io.InterruptedIOException e) {
                throw e;
            } catch (IOException e) {
                return error("record: cannot make " + folder + ": " + e);
            }
            Path agent = Paths.get(o.get("agent")).toAbsolutePath();
            return new Recording(suite, folder.toAbsolutePath(), agent, key, scenario, isNew, lock, build).run();
        } finally {
            machine.close();
        }
    }

    private static int error(String text) {
        System.err.println(text);
        return 2;
    }

    /** One recording, from step 4 on. The end (steps 8 to 10) runs one time, also on Ctrl+C. */
    private static final class Recording {
        private final SuiteFile suite;
        private final Path folder;
        private final Path agent;
        private final String key;
        private final Path scenario;
        private final boolean isNew;
        private final Closeable lock;
        private final Path build;
        private final Path stopFile;
        private final long stopTimeoutMs;
        /** Guards {@code ended}, {@code app} and the start of a process. */
        private final Object guard = new Object();
        private final SuiteCommands commands;
        private boolean ended;
        private Process app;
        private volatile boolean stopSeen;
        private volatile boolean forced;

        Recording(SuiteFile suite, Path folder, Path agent, String key, Path scenario, boolean isNew, Closeable lock, Path build) {
            this.build = build;
            this.suite = suite;
            this.folder = folder;
            this.agent = agent;
            this.key = key;
            this.scenario = scenario;
            this.isNew = isNew;
            this.lock = lock;
            this.stopFile = folder.resolve(STOP);
            String st = suite.agentConfig.get("stopTimeoutMs");
            this.stopTimeoutMs = st == null ? DEFAULT_STOP_TIMEOUT_MS : Long.parseLong(st);
            this.commands = new SuiteCommands(suite, folder, guard);
        }

        /** True from the first time that the stop file exists. */
        private boolean stopRequested() {
            if (!stopSeen && Files.exists(stopFile)) stopSeen = true;
            return stopSeen;
        }

        private boolean isEnded() {
            synchronized (guard) {
                return ended;
            }
        }

        int run() throws Exception {
            try {
                prepare();
            } catch (IOException e) {
                lock.close();
                return error("record: cannot prepare " + folder + ": " + e);
            }
            Thread hook = new Thread(new Runnable() {
                @Override
                public void run() {
                    end(NO_EXIT, null);
                }
            }, "smoker-record-cleanup");
            Runtime.getRuntime().addShutdownHook(hook);
            int exit = NO_EXIT;
            String error = null;
            boolean beforeFailed = false;
            try {
                boolean ready = commands.before(new BooleanSupplier() {
                    @Override
                    public boolean getAsBoolean() {
                        return stopRequested();
                    }
                }, new BooleanSupplier() {
                    @Override
                    public boolean getAsBoolean() {
                        return isEnded();
                    }
                });
                if (!ready) {
                    beforeFailed = true;
                    error = join(commands.errors());
                } else if (!stopRequested()) {
                    exit = startAndWatch();
                }
            } catch (IOException e) {
                error = "the application did not start: " + e.getMessage();
                System.err.println("record: " + error);
            } finally {
                end(exit, error);
                try {
                    Runtime.getRuntime().removeShutdownHook(hook);
                } catch (IllegalStateException e) {
                    // the JVM is in shutdown: the hook runs, and end() does nothing more
                }
            }
            if (beforeFailed) return 2;
            if (exit != NO_EXIT) System.out.println("application exited with " + exit + "; draft: " + draft());
            return 0;
        }

        private Path draft() {
            return folder.resolve(DRAFT).resolve(key + ".json");
        }

        /** Step 4: the files of the folder. A folder with {@code record.json} holds an earlier recording. */
        private void prepare() throws IOException {
            if (Files.exists(folder.resolve(RECORD))) clear(folder);
            Files.write(folder.resolve(GITIGNORE), "*\n".getBytes(StandardCharsets.UTF_8));
            long now = System.currentTimeMillis();
            JsonObject r = new JsonObject();
            r.addProperty("schemaVersion", 1);
            r.addProperty("id", SessionRuns.newRunId(folder, now));
            r.addProperty("key", key);
            r.addProperty("newScenario", isNew);
            r.addProperty("startedAt", now);
            if (build != null) r.addProperty("build", build.toString());
            Json.writeAtomic(folder.resolve(RECORD), r);
            Path draft = draft();
            Files.createDirectories(draft.getParent());
            if (!isNew) {
                Files.copy(scenario, draft, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                Path golden = ScenarioFiles.goldenPath(scenario);
                if (Files.isRegularFile(golden)) {
                    Files.copy(golden, ScenarioFiles.goldenPath(draft), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }

        /** Steps 6 and 7: starts the application and waits for its end. After a stop request: force at 3 times {@code stopTimeoutMs}. */
        private int startAndWatch() throws Exception {
            Path cfg = folder.resolve(AGENT_CFG);
            ConfigFile.write(cfg, agentConfig());
            Process p;
            synchronized (guard) {
                if (ended) return NO_EXIT;
                p = Main.start(suite.app, agent, cfg, suite.workDir, folder.resolve(APP_OUTPUT));
                app = p;
            }
            long forceAt = Long.MAX_VALUE;
            while (!p.waitFor(POLL_MS, TimeUnit.MILLISECONDS)) {
                if (forceAt == Long.MAX_VALUE && stopRequested()) forceAt = System.currentTimeMillis() + 3 * stopTimeoutMs;
                if (System.currentTimeMillis() >= forceAt) {
                    forced = true;
                    stopper.stopTree(p);
                    p.waitFor(10, TimeUnit.SECONDS);
                    break;
                }
            }
            stopRequested(); // the application can end before the poll sees the file
            return p.isAlive() ? Processes.TIMEOUT : p.exitValue();
        }

        /** The agent configuration of a recording: the keys of the suite without the keys of a replay. */
        LinkedHashMap<String, String> agentConfig() {
            LinkedHashMap<String, String> c = new LinkedHashMap<String, String>();
            c.put("mode", "record");
            c.put("scenario.1", draft().toString());
            for (int i = 0; i < suite.logFiles.size(); i++) {
                c.put("log." + (i + 1), suite.workDir.resolve(suite.logFiles.get(i)).normalize().toString());
            }
            for (Map.Entry<String, String> e : suite.agentConfig.entrySet()) {
                if (!REPLAY_KEYS.contains(e.getKey())) c.put(e.getKey(), e.getValue());
            }
            c.put("controlDir", folder.toString());
            c.put("stopFile", stopFile.toString());
            return c;
        }

        /** Steps 8 to 10, one time: stops the application, runs {@code after}, writes the result, releases the lock. */
        private void end(int exit, String error) {
            synchronized (guard) {
                if (ended) return;
                ended = true;
                try {
                    Process p = app;
                    if (p != null && p.isAlive()) stopper.stopTree(p);
                    commands.after();
                    commands.stopBackground(stopper);
                    JsonObject r = new JsonObject();
                    r.addProperty("endedAt", System.currentTimeMillis());
                    r.addProperty("exit", exit);
                    r.addProperty("stopRequested", stopRequested());
                    r.addProperty("forced", forced);
                    if (error != null) r.addProperty("error", error);
                    try {
                        Json.writeAtomic(folder.resolve(RESULT), r);
                    } catch (IOException e) {
                        System.err.println("record: cannot write " + RESULT + ": " + e);
                    }
                } finally {
                    try {
                        lock.close();
                    } catch (IOException e) {
                        System.err.println("record: cannot release " + LOCK + ": " + e);
                    }
                }
            }
        }

        private static String join(List<String> errors) {
            StringBuilder sb = new StringBuilder();
            synchronized (errors) {
                for (String e : errors) sb.append(sb.length() == 0 ? "" : "; ").append(e);
            }
            return sb.toString();
        }
    }
}
