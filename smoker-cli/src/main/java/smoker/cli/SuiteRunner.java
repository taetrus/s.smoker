package smoker.cli;

import smoker.core.io.ConfigFile;
import smoker.core.io.Json;
import smoker.core.model.JobResult;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.proc.Processes;
import smoker.core.report.HtmlReportWriter;
import smoker.core.report.JUnitXmlWriter;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * {@code run --suite}: the CLI side of a suite (WP-05, F-03, F-04, R-36, R-37). It runs the commands around the
 * scenarios, starts the application with the launch list of {@link SuitePlan}, watches the run and writes the reports.
 * The cleanup (application, {@code after} commands, background processes) runs one time, also after an exception
 * and on Ctrl+C.
 */
final class SuiteRunner {

    private static final String STOPPED = "not run: the CLI was stopped";
    private static final String STOP_REASON = "the run was stopped";
    /** The error of a scenario that did not run because the run was stopped (the UI shows it as not run). */
    static final String NOT_RUN = "not run: " + STOP_REASON;
    private static final String BY_USER = "run stopped by the user"; // also the text of the agent
    private static final String BY_FORCE = BY_USER + "; the application did not end and was stopped with force";
    private static final long POLL_MS = 500;
    private static final long ALIVE_MS = 1000;
    private static final long DEFAULT_STOP_TIMEOUT_MS = 10_000;

    private final SuiteFile suite;
    private final Path agentJar;
    private final Path out;
    private final boolean strict;
    private final Long timeoutS;
    private final String label;
    private final long stopTimeoutMs;
    private final List<String> names = new ArrayList<String>();
    private final Map<String, Path> files = new LinkedHashMap<String, Path>();
    private SuitePlan plan;
    /** The keys of {@code --only}, or null for a full run. */
    private List<String> only;
    /** The scenarios with root {@code skip: true} (F-38): not in a launch list; their result is written at the start of the run. */
    private final Map<String, RunResult> skipped = new LinkedHashMap<String, RunResult>();
    private boolean cleaned;
    private final AtomicInteger cleanups = new AtomicInteger();
    /** The results that moved to {@code <name>.shared}, by identity: the verdict can be one of them. */
    private final Map<RunResult, Boolean> shared = new IdentityHashMap<RunResult, Boolean>();
    /** Null without {@link #sessionRun}. */
    private Path stopFile;
    private Path progressFile;
    private String origin;
    private String build;
    /** The runner saw the stop file (WP-11). */
    private boolean stopSeen;
    /** The stop request changed the run: a scenario ended early or did not run. */
    private boolean runStopped;
    /** The names with {@code "stopped": true} in the job result. */
    private final Set<String> stoppedNames = new HashSet<String>();
    private volatile Process app;
    /** Guards {@code stopping}, {@code app}, {@code background} and the cleanup: a process is refused or seen by it. */
    private final Object lock = new Object();
    private boolean stopping;
    private final SuiteCommands commands;
    private final BooleanSupplier stoppedCheck = new BooleanSupplier() {
        @Override
        public boolean getAsBoolean() {
            return isStopping();
        }
    };
    private final BooleanSupplier stopRequestCheck = new BooleanSupplier() {
        @Override
        public boolean getAsBoolean() {
            return stopRequested();
        }
    };
    /** Not null for a job in the running application (WP-15, R-82). */
    private RunningApp.Record runningApp;
    private Path home;
    private Attach.Attacher attacher;
    /** The agent refused a call or did not answer: exit code 2. */
    private boolean refused;
    /** The limit of a scenario passed: the runner made the stop file and left the application alone. */
    private boolean limitHit;
    /** The application ended during the job. */
    private boolean gone;
    /** Test seam: runs between two application starts. */
    Runnable betweenLaunches;
    /** Test seam: stops a process and its descendants; true when the descendants stopped too. */
    interface Stopper {
        boolean stopTree(Process p);
    }
    Stopper stopper = new Stopper() {
        @Override
        public boolean stopTree(Process p) {
            return Processes.stopTree(p);
        }
    };

    SuiteRunner(SuiteFile suite, Path agentJar, Path out, boolean strict, Long timeoutS, String label) {
        this.suite = suite;
        this.agentJar = agentJar;
        this.out = out;
        this.strict = strict;
        this.timeoutS = timeoutS;
        this.label = label;
        String st = suite.agentConfig.get("stopTimeoutMs");
        this.stopTimeoutMs = st == null ? DEFAULT_STOP_TIMEOUT_MS : Long.parseLong(st);
        for (Path p : suite.scenarios) {
            String name = CommandOptions.stripExt(p.getFileName().toString());
            names.add(name);
            files.put(name, p);
        }
        buildPlan(null);
        this.commands = new SuiteCommands(suite, out, lock);
    }

    /** The plan of the names in {@link #names}; a scenario with root {@code skip} true, and not in {@code named}, is left out and has its SKIPPED result (F-38). */
    private void buildPlan(List<String> named) {
        names.clear();
        for (Path p : suite.scenarios) {
            String name = CommandOptions.stripExt(p.getFileName().toString());
            if (named == null || named.contains(name)) names.add(name);
        }
        this.plan = new SuitePlan(names);
        if (runningApp != null) plan.running();
        skipped.clear();
        for (Path p : suite.scenarios) {
            String name = CommandOptions.stripExt(p.getFileName().toString());
            Scenario sc = suite.parsed.get(p);
            if (!names.contains(name) || (named != null && named.contains(name)) || sc == null || !sc.skipped()) continue;
            RunResult r = new RunResult();
            r.scenarioName = sc.name;
            r.scenarioFile = p.toString();
            r.status = RunResult.Status.SKIPPED;
            r.skipReason = sc.skipReason;
            skipped.put(name, r);
            plan.skip(name, r);
        }
    }

    /**
     * Before {@link #run}, before or after {@link #running}: runs only the named scenarios, in the order of the suite (F-38, R-91). A named
     * scenario with root {@code skip} true runs. A scenario that is not named is not in the run: no result, no row.
     *
     * @param keys the scenario keys as the user gave them; the job result shows this list
     */
    void only(List<String> keys) {
        this.only = new ArrayList<String>(keys);
        buildPlan(keys);
    }

    /** For a session run, before {@link #run}: the stop file that the runner and the agent look for, and the progress file. */
    void sessionRun(Path stopFile, Path progressFile) {
        this.stopFile = stopFile.toAbsolutePath();
        this.progressFile = progressFile;
    }

    /**
     * Before {@link #run}: the job acts in the running application of {@code record}. The runner runs no {@code before}, {@code after}
     * or reset command, starts no process and stops no process (WP-15, R-82, R-84).
     */
    void running(RunningApp.Record record, Path home, Attach.Attacher attacher) {
        this.runningApp = record;
        this.home = home;
        this.attacher = attacher;
        plan.running();
    }

    /** Before {@link #run}: the origin and the build folder (or null) that the progress file and the result show (WP-14, R-76). */
    void describe(String origin, String build) {
        this.origin = origin;
        this.build = build;
    }

    int cleanupCount() {
        return cleanups.get();
    }

    // ---- pure rules ----------------------------------------------------------------------------

    /** Time limit of the scenario in work (design section 6.4). */
    static long limitMs(Scenario sc, boolean first, SuiteFile suite, long stopTimeoutMs, Long timeoutS) {
        long stop = 3 * stopTimeoutMs;
        if (timeoutS != null) return timeoutS * 1000 + stop;
        long ms = RunScenariosCommand.budgetMs(sc);
        if (first) return ms + stop;
        ms -= sc.startupTimeoutMs;
        for (SuiteFile.Command c : suite.reset) ms += c.timeoutS * 1000;
        if (suite.parsedReset != null) ms += RunScenariosCommand.budgetMs(suite.parsedReset) - suite.parsedReset.startupTimeoutMs;
        return ms + stop;
    }

    /** Time that the application gets to end after a stop request (WP-11). The agent does not look at the stop file in a reset command. */
    static long stopLimitMs(Scenario sc, boolean first, SuiteFile suite, long stopTimeoutMs) {
        long ms = sc.stepTimeoutMs + 3 * stopTimeoutMs;
        if (first) return ms;
        for (SuiteFile.Command c : suite.reset) ms += c.timeoutS * 1000;
        if (suite.parsedReset != null) ms += suite.parsedReset.stepTimeoutMs;
        return ms;
    }

    static int exitCode(boolean commandFailed, Collection<RunResult> verdicts, boolean strict) {
        if (commandFailed) return 2;
        for (RunResult r : verdicts) {
            if (r.status == RunResult.Status.PASS || r.status == RunResult.Status.SKIPPED) continue;
            if (r.status == RunResult.Status.NO_GOLDEN && !strict) continue;
            return 1;
        }
        return 0;
    }

    /** Waits until {@code 127.0.0.1:port} accepts a connection. False at the time limit and when {@code p} ended. */
    static boolean waitForPort(int port, long timeoutMs, Process p) throws InterruptedException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (true) {
            if (p != null && !p.isAlive()) return false;
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress("127.0.0.1", port), 500);
                return true;
            } catch (IOException e) {
                // not open yet
            } finally {
                try {
                    s.close();
                } catch (IOException e) {
                    // ignored
                }
            }
            long left = end - System.currentTimeMillis();
            if (left <= 0) return false;
            Thread.sleep(Math.min(250, left));
        }
    }

    // ---- run -----------------------------------------------------------------------------------

    /**
     * The shutdown hook (Ctrl+C or a kill of the CLI). A job in the running application makes the stop file, so the agent ends the job
     * at once and the application stays (final review M-6); then the clean-up runs.
     */
    void onShutdown() {
        if (runningApp != null) makeStopFile();
        cleanup();
    }

    int run() throws Exception {
        Thread hook = new Thread(new Runnable() {
            @Override
            public void run() {
                onShutdown();
            }
        }, "smoker-suite-cleanup");
        Runtime.getRuntime().addShutdownHook(hook);
        try {
            try {
                Files.createDirectories(out);
                deleteProgress(); // of a run with the same id that ended hard
                if (progressFile != null) writeProgress(); // the first one: origin and build, no scenario
                for (String n : names) {
                    deleteTree(out.resolve(n));
                    deleteTree(out.resolve(n + ".shared"));
                }
                writeSkipped();
                if (runningApp != null) {
                    System.out.println("in the running application (" + runningApp.kind + ", pid " + runningApp.pid + ")");
                    runLaunchesRunning();
                } else {
                    boolean ready = commands.before(stopRequestCheck, stoppedCheck);
                    if (stopRequested()) giveUpStopped();
                    else if (ready) runLaunches();
                    else giveUp("not run: a before command failed", "not run: a before command failed");
                }
            } catch (IOException e) {
                failRun(e);
            } catch (RuntimeException e) {
                failRun(e);
            }
            cleanup();
            return reportOrFail();
        } finally {
            cleanup();
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (IllegalStateException e) {
                // the JVM is already in shutdown: the hook runs
            }
        }
    }

    /** The result of each skipped scenario goes to its folder, as the result of each other scenario (F-38, R-88). */
    private void writeSkipped() throws IOException {
        for (Map.Entry<String, RunResult> e : skipped.entrySet()) {
            RunResult r = e.getValue();
            long now = System.currentTimeMillis();
            r.startedAt = now;
            r.finishedAt = now;
            Files.createDirectories(out.resolve(e.getKey()));
            Json.writeAtomic(out.resolve(e.getKey()).resolve("run-result.json"), r);
            System.out.println("[smoker] scenario '" + e.getKey() + "' SKIPPED" + (r.skipReason == null ? "" : " (" + r.skipReason + ")"));
        }
    }

    private int reportOrFail() {
        try {
            return report();
        } catch (IOException e) {
            System.err.println("suite: cannot write the reports: " + e.getMessage());
            return 2;
        }
    }

    /** A failure that the run did not expect (a wrong executable, a locked file): the reports still get written. */
    private void failRun(Exception e) {
        String m = e.getMessage() != null ? e.getMessage() : e.toString();
        commands.fail("run stopped: " + m);
        giveUp("not run: " + m, "failed in a shared JVM; not run again: " + m);
    }

    private void runLaunches() throws Exception {
        while (!plan.done()) {
            if (isStopping()) {
                giveUp(STOPPED, "failed in a shared JVM; not run again: " + STOPPED);
                break;
            }
            boolean ready = plan.applicationStarts() == 0 || commands.runCommands(suite.reset, "reset-" + plan.applicationStarts(), stopRequestCheck, stoppedCheck);
            if (stopRequested()) {
                giveUpStopped();
                break;
            }
            if (!ready) {
                giveUp("not run: reset command failed", "failed in a shared JVM; not run again: reset command failed");
                break;
            }
            List<String> launched = plan.launchList();
            Map<String, RunResult> results = launch(plan.applicationStarts(), launched);
            if (results == null) {
                giveUp(STOPPED, "failed in a shared JVM; not run again: " + STOPPED);
                break;
            }
            List<String> toMove = stopSeen ? plan.recordStopped(launched, results, stoppedNames) : plan.record(launched, results);
            for (String n : toMove) {
                Path dir = out.resolve(n);
                Path moved = out.resolve(n + ".shared");
                deleteTree(moved);
                if (Files.isDirectory(dir)) Files.move(dir, moved);
                shared.put(results.get(n), Boolean.TRUE);
            }
            writeProgress();
            if (betweenLaunches != null) betweenLaunches.run();
        }
    }

    // ---- a job in the running application (WP-15, R-82, R-84) ---------------------------------

    private static final long ANSWER_MS = 10_000;
    private static final long END_POLL_MS = 250;
    private static final String APP_ENDED = "the application ended";
    private static final String NOT_ANSWERED = "the application did not answer";

    private void runLaunchesRunning() throws Exception {
        int k = 0;
        while (!plan.done()) {
            if (stopRequested()) {
                giveUpStopped();
                break;
            }
            if (isStopping()) {
                giveUp(STOPPED, "");
                break;
            }
            List<String> launched = plan.launchList();
            k++;
            limitHit = false;
            gone = false;
            Map<String, RunResult> results = launchRunning(k, launched);
            if (results == null) {
                if (!refused) giveUp(STOPPED, "");
                break;
            }
            boolean byUser = stopSeen && !limitHit;
            if (byUser) plan.recordStopped(launched, results, stoppedNames);
            else plan.record(launched, results);
            if (plan.verdict(launched.get(0)) == null) { // nothing came back: do not start the same list again
                if (byUser) {
                    giveUpStopped();
                    break;
                }
                giveUp("not run: no result of the job", "");
                break;
            }
            boolean hang = false;
            for (String n : launched) {
                RunResult r = plan.verdict(n);
                if (r != null && r.status == RunResult.Status.HANG) hang = true;
            }
            if (limitHit || hang) {
                giveUp("not run: " + NOT_ANSWERED, "");
                break;
            }
            if (gone) {
                giveUp("not run: " + APP_ENDED, "");
                break;
            }
            if (byUser) {
                giveUpStopped();
                break;
            }
            writeProgress();
        }
        writeProgress();
    }

    /** One attach call for a launch list. Null when the run is stopped by the CLI, or the agent refused ({@link #refused}). */
    private Map<String, RunResult> launchRunning(int k, List<String> launched) throws Exception {
        for (String n : launched) deleteTree(out.resolve(n));
        if (isStopping()) return null;
        Path cfgFile = out.resolve("agent-" + k + ".cfg");
        Path endFile = out.resolve("agent-end-" + k);
        Path ack = out.resolve("ack-" + k + ".json");
        Files.deleteIfExists(endFile);
        LinkedHashMap<String, String> cfg = agentConfig(launched);
        if ("started".equals(runningApp.kind)) {
            cfg.remove("locale");
            cfg.remove("timeZone");
            cfg.remove("lookAndFeel");
        }
        cfg.put("stay", "true");
        cfg.put("endFile", endFile.toString());
        Path alive = out.resolve("cli-alive");
        touch(alive);
        System.out.println("== job " + k + " in the running application: " + launched);
        try {
            AgentCall.call(attacher, runningApp.pid, agentJar, cfgFile, cfg, ack, ANSWER_MS);
        } catch (AgentCall.Failed e) {
            return refusal(e.getMessage());
        } catch (IOException e) {
            return refusal(CommandOptions.reason(e));
        }
        watchRunning(launched, endFile, alive);
        stopRequested(); // the job can end before the poll sees the file
        return collectRunning(launched);
    }

    private Map<String, RunResult> refusal(String text) {
        refused = true;
        System.err.println("run: " + text);
        giveUp("not run: " + text, "");
        return null;
    }

    /**
     * Waits until the agent ends the job ({@code endFile}), the application ends, or a limit passes. At a limit the runner makes the
     * stop file and waits for the stop limit; it never stops a process. It sets {@link #limitHit} or {@link #gone}.
     */
    private void watchRunning(List<String> launched, Path endFile, Path alive) throws Exception {
        long workStart = System.currentTimeMillis();
        long lastAlive = workStart;
        long lastPoll = 0;
        int inWork = 0;
        long stopAt = 0;
        long stopEnd = Long.MAX_VALUE;
        while (true) {
            if (Files.exists(endFile)) return;
            if (!RunningApp.alive(home)) {
                if (!Files.exists(endFile)) gone = true;
                return;
            }
            long now = System.currentTimeMillis();
            if (now - lastAlive >= ALIVE_MS) {
                touch(alive);
                lastAlive = now;
            }
            if (now - lastPoll >= POLL_MS) {
                lastPoll = now;
                int before = inWork;
                while (inWork < launched.size() && isFinal(out.resolve(launched.get(inWork)))) inWork++;
                if (inWork != before) workStart = now;
                if (stopRequested() && stopAt == 0) {
                    stopAt = now;
                    if (inWork < launched.size()) {
                        stopEnd = stopAt + stopLimitMs(scenarioOf(launched.get(inWork)), false, suite, stopTimeoutMs);
                    }
                }
            }
            if (inWork < launched.size()) {
                Scenario sc = scenarioOf(launched.get(inWork));
                if (now > stopEnd) {
                    limitHit = true;
                    return;
                }
                if (now - workStart > limitMs(sc, false, suite, stopTimeoutMs, timeoutS)) {
                    makeStopFile();
                    long end = System.currentTimeMillis() + stopLimitMs(sc, false, suite, stopTimeoutMs);
                    while (System.currentTimeMillis() < end && !Files.exists(endFile) && RunningApp.alive(home)) {
                        Thread.sleep(END_POLL_MS);
                    }
                    if (!Files.exists(endFile) && !RunningApp.alive(home)) gone = true; // it ended during the wait
                    else limitHit = true;
                    return;
                }
            } else if (now - workStart > 3 * stopTimeoutMs + ANSWER_MS) {
                limitHit = true; // every scenario has its result, the job does not end
                return;
            }
            Thread.sleep(END_POLL_MS);
        }
    }

    private void makeStopFile() {
        if (stopFile == null || Files.exists(stopFile)) return;
        try {
            Files.write(stopFile, new byte[0]);
        } catch (IOException e) {
            System.err.println("suite: cannot make the stop file: " + e);
        }
    }

    /**
     * The results of a job. The first scenario without a final result is the one in work: it gets the result of the end that the
     * runner saw. A scenario after a scenario that is not good, or after the one in work, did not run: null.
     */
    private Map<String, RunResult> collectRunning(List<String> launched) throws IOException {
        Map<String, RunResult> results = new LinkedHashMap<String, RunResult>();
        boolean stopped = false;
        boolean byUser = stopSeen && !limitHit && !gone;
        for (String n : launched) {
            Path runDir = out.resolve(n);
            if ((stopped || byUser) && !Files.exists(runDir.resolve("run-result.json"))) {
                results.put(n, null);
                continue;
            }
            RunResult r;
            if (isFinal(runDir)) {
                r = byUser ? stoppedResult(runDir, n, 0, "app-output.log") : RunScenariosCommand.resultOf(runDir, n, files.get(n), 0, 0, "app-output.log");
            } else if (byUser) {
                r = stoppedResult(runDir, n, 0, "app-output.log");
            } else {
                r = unfinished(runDir, n);
            }
            results.put(n, r);
            if (r.status != RunResult.Status.PASS && r.status != RunResult.Status.NO_GOLDEN) stopped = true;
        }
        return results;
    }

    /** The result of the scenario in work when the job ended without a final result for it. */
    private RunResult unfinished(Path runDir, String n) {
        RunResult r = null;
        try {
            if (Files.exists(runDir.resolve("run-result.json"))) r = Json.read(runDir.resolve("run-result.json"), RunResult.class);
        } catch (IOException | RuntimeException e) {
            r = null; // the agent was writing the file
        }
        if (r == null) {
            r = new RunResult();
            r.scenarioName = n;
            r.scenarioFile = files.get(n).toString();
            r.startedAt = System.currentTimeMillis();
        }
        String step = r.currentStep != null ? " during step " + r.currentStep : "";
        if (limitHit) {
            r.status = RunResult.Status.HANG;
            r.error = "the scenario did not end in time" + step + "; the application was left running";
        } else {
            r.status = RunResult.Status.ERROR;
            r.error = gone ? APP_ENDED : "the job ended without a result for the scenario" + step;
        }
        r.finishedAt = System.currentTimeMillis();
        return r;
    }

    private void giveUp(String error, String retryNote) {
        plan.giveUp(error, retryNote);
        writeProgress();
    }

    // ---- stop request and progress file (WP-11) ------------------------------------------------

    /** True from the first time that the stop file exists. */
    private boolean stopRequested() {
        if (!stopSeen && stopFile != null && Files.exists(stopFile)) stopSeen = true;
        return stopSeen;
    }

    private void giveUpStopped() {
        runStopped = true;
        stoppedNames.addAll(plan.giveUp(NOT_RUN, "failed in a shared JVM; not run again: " + STOP_REASON));
        writeProgress();
    }

    /**
     * A result of a launch that a stop request ended: a result that is not final, and a final result with the error of
     * the stop, get the status and the error of the stop. Another final result stays.
     */
    private RunResult stoppedResult(Path runDir, String n, int exit, String outputLog) throws IOException {
        RunResult r = RunScenariosCommand.resultOf(runDir, n, files.get(n), exit, 0, outputLog);
        if (isFinal(runDir) && !BY_USER.equals(r.error)) return r;
        r.status = RunResult.Status.ERROR;
        r.error = exit == Processes.TIMEOUT ? BY_FORCE : BY_USER;
        stoppedNames.add(n);
        runStopped = true;
        return r;
    }

    /** Writes the verdicts so far. A failure does not change the run. */
    private void writeProgress() {
        if (progressFile == null) return;
        List<String> keys = new ArrayList<String>();
        List<String> dirs = new ArrayList<String>();
        List<RunResult> verdicts = new ArrayList<RunResult>();
        for (String n : names) {
            RunResult r = plan.verdict(n);
            if (r == null) continue;
            keys.add(n);
            dirs.add(dirOf(n, r));
            verdicts.add(r);
        }
        try {
            Json.writeAtomic(progressFile, jobResult(keys, dirs, verdicts));
        } catch (IOException e) {
            System.err.println("suite: cannot write the progress file: " + e);
        }
    }

    private void deleteProgress() {
        if (progressFile == null) return;
        try {
            Files.deleteIfExists(progressFile);
        } catch (IOException e) {
            System.err.println("suite: cannot delete the progress file: " + e);
        }
    }

    /** Copies the verdicts: a later change of them does not change the job result. */
    private JobResult jobResult(List<String> keys, List<String> dirs, List<RunResult> verdicts) {
        JobResult j = JobResult.of(label, keys, dirs, verdicts);
        if (runStopped) j.stopped = Boolean.TRUE;
        j.origin = origin;
        j.build = build;
        j.only = only == null ? null : new ArrayList<String>(only);
        if (runningApp != null) j.application = runningApp.kind;
        for (JobResult.Scenario s : j.scenarios) if (stoppedNames.contains(s.key)) s.stopped = Boolean.TRUE;
        return j;
    }

    /** The result folder of a verdict: {@code <name>}, or {@code <name>.shared} for a first attempt without a retry. */
    private String folderOf(String n, RunResult r) {
        return shared.containsKey(r) ? n + ".shared" : n;
    }

    private String dirOf(String n, RunResult r) {
        String folder = folderOf(n, r);
        return Files.isDirectory(out.resolve(folder)) ? folder : null;
    }

    // ---- commands ------------------------------------------------------------------------------

    // ---- one application start -----------------------------------------------------------------

    private Map<String, RunResult> launch(int k, List<String> launched) throws Exception {
        for (String n : launched) deleteTree(out.resolve(n));
        if (isStopping()) return null;
        Path cfgFile = out.resolve("agent-" + k + ".cfg");
        ConfigFile.write(cfgFile, agentConfig(launched));
        Path alive = out.resolve("cli-alive");
        touch(alive);
        System.out.println("== application start " + k + ": " + launched);
        Process p;
        synchronized (lock) {
            if (stopping) return null;
            p = AppLaunch.start(suite.app, agentJar, cfgFile, suite.workDir, out.resolve("app-output-" + k + ".log"));
            app = p;
        }
        int exit = watch(p, launched, alive);
        return collect(launched, exit, k);
    }

    LinkedHashMap<String, String> agentConfig(List<String> launched) {
        LinkedHashMap<String, String> c = new LinkedHashMap<String, String>();
        c.put("mode", "play");
        c.put("out", out.toString());
        for (int i = 0; i < launched.size(); i++) c.put("scenario." + (i + 1), files.get(launched.get(i)).toString());
        for (int i = 0; i < suite.logFiles.size(); i++) {
            c.put("log." + (i + 1), suite.workDir.resolve(suite.logFiles.get(i)).normalize().toString());
        }
        c.putAll(suite.agentConfig);
        if (label != null) c.put("label", label);
        for (int i = 0; i < suite.reset.size(); i++) {
            c.put("resetCommand." + (i + 1), suite.reset.get(i).command);
            c.put("resetTimeoutS." + (i + 1), Long.toString(suite.reset.get(i).timeoutS));
        }
        if (suite.resetScenario != null) c.put("resetScenario", suite.resetScenario.toString());
        c.put("aliveFile", out.resolve("cli-alive").toString());
        if (stopFile != null) c.put("stopFile", stopFile.toString());
        return c;
    }

    /**
     * Watches the application until it ends or the limit of the scenario in work passes. After a stop request, the limit of
     * the stop applies too.
     */
    private int watch(Process p, List<String> launched, Path alive) throws Exception {
        long workStart = System.currentTimeMillis();
        long lastAlive = workStart;
        long lastPoll = 0;
        int inWork = 0;
        long stopAt = 0;
        long stopEnd = Long.MAX_VALUE;
        while (!p.waitFor(250, TimeUnit.MILLISECONDS)) {
            long now = System.currentTimeMillis();
            if (now - lastAlive >= ALIVE_MS) {
                touch(alive);
                lastAlive = now;
            }
            if (now - lastPoll >= POLL_MS) {
                lastPoll = now;
                int before = inWork;
                while (inWork < launched.size() && isFinal(out.resolve(launched.get(inWork)))) inWork++;
                if (inWork != before) workStart = now;
                if (stopRequested() && (stopAt == 0 || inWork != before)) {
                    if (stopAt == 0) stopAt = now;
                    // A scenario that the stop ended is the last one: the next one never runs, so its limit does not count.
                    int last = inWork > 0 && endedByStop(out.resolve(launched.get(inWork - 1))) ? inWork - 1 : inWork;
                    if (last < launched.size()) { // else the run ended: the limit of limitOf applies
                        // The agent can start the next scenario at the moment of the request: the later end applies.
                        long end = stopAt + stopLimitMs(scenarioOf(launched.get(last)), last == 0, suite, stopTimeoutMs);
                        stopEnd = stopEnd == Long.MAX_VALUE ? end : Math.max(stopEnd, end);
                    }
                }
            }
            if (now - workStart > limitOf(launched, inWork) || now > stopEnd) {
                stopRequested(); // a request that the poll did not see yet
                stopper.stopTree(p);
                p.waitFor(10, TimeUnit.SECONDS);
                return Processes.TIMEOUT;
            }
        }
        stopRequested(); // the application can end before the poll sees the file
        return p.exitValue();
    }

    private Scenario scenarioOf(String name) {
        return suite.parsed.get(files.get(name));
    }

    private long limitOf(List<String> launched, int inWork) {
        if (inWork >= launched.size()) return 3 * stopTimeoutMs; // the run ended: the application stops itself
        return limitMs(scenarioOf(launched.get(inWork)), inWork == 0, suite, stopTimeoutMs, timeoutS);
    }

    /** True when the agent ended the scenario because of the stop file. */
    private static boolean endedByStop(Path runDir) {
        try {
            return BY_USER.equals(Json.read(runDir.resolve("run-result.json"), RunResult.class).error);
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isFinal(Path runDir) {
        try {
            Path f = runDir.resolve("run-result.json");
            return Files.exists(f) && Json.read(f, RunResult.class).finishedAt != 0;
        } catch (Exception e) {
            return false; // the agent is still writing the file
        }
    }

    /**
     * The raw results. A scenario after the first one without a good result did not run: null. After a stop request, each
     * scenario without a result did not run.
     */
    private Map<String, RunResult> collect(List<String> launched, int exit, int k) throws IOException {
        Map<String, RunResult> results = new LinkedHashMap<String, RunResult>();
        boolean stopped = false;
        for (int i = 0; i < launched.size(); i++) {
            String n = launched.get(i);
            Path runDir = out.resolve(n);
            if ((stopped || stopSeen) && !Files.exists(runDir.resolve("run-result.json"))) {
                results.put(n, null);
                continue;
            }
            String outputLog = "app-output-" + k + ".log";
            RunResult r = stopSeen ? stoppedResult(runDir, n, exit, outputLog)
                    : RunScenariosCommand.resultOf(runDir, n, files.get(n), exit, limitOf(launched, i), outputLog);
            results.put(n, r);
            if (r.status != RunResult.Status.PASS && r.status != RunResult.Status.NO_GOLDEN) stopped = true;
        }
        return results;
    }

    // ---- cleanup -------------------------------------------------------------------------------

    /** Stops the application, runs the {@code after} commands, stops the background processes. Runs one time. */
    void cleanup() {
        synchronized (lock) { // a second caller waits until the first one ends
            stopping = true;
            if (cleaned) return;
            cleaned = true;
            cleanupBody();
        }
    }

    private boolean isStopping() {
        synchronized (lock) {
            return stopping;
        }
    }

    private void cleanupBody() {
        cleanups.incrementAndGet();
        if (runningApp != null) return; // no process of the tool, no command: the application is not ours to stop
        Process p = app;
        if (p != null && p.isAlive()) Processes.stopTree(p);
        commands.after();
        commands.stopBackground(stopper);
    }

    // ---- reports -------------------------------------------------------------------------------

    private int report() throws IOException {
        List<RunResult> verdicts = new ArrayList<RunResult>();
        List<String> keys = new ArrayList<String>();
        List<String> dirs = new ArrayList<String>();
        SuiteResult sr = new SuiteResult();
        sr.applicationStarts = plan.applicationStarts();
        for (String n : names) {
            RunResult r = plan.verdict(n);
            String dir = folderOf(n, r) + "/";
            for (RunResult.StepResult s : r.steps) if (s.screenshot != null) s.screenshot = dir + s.screenshot;
            r.label = label;
            verdicts.add(r);
            keys.add(n);
            dirs.add(dirOf(n, r));
            sr.scenarios.add(entry(n, r, plan.attempts(n)));
        }
        if (plan.startupFailuresInSequence() >= 3 && plan.applicationStartEntry() != null) {
            RunResult e = plan.applicationStartEntry();
            e.label = label;
            verdicts.add(e);
            keys.add(e.scenarioName);
            dirs.add(null);
            sr.scenarios.add(entry(e.scenarioName, e, plan.startupFailuresInSequence()));
        }
        sr.commandErrors.addAll(commands.errors());
        JUnitXmlWriter.write(out.resolve("junit.xml"), verdicts);
        HtmlReportWriter.write(out.resolve("report.html"), verdicts);
        Json.writeAtomic(out.resolve("suite-result.json"), sr);
        Json.writeAtomic(out.resolve(JobResult.FILE), jobResult(keys, dirs, verdicts));
        deleteProgress();
        int failures = 0;
        for (RunResult r : verdicts) {
            System.out.println("== " + r.scenarioName);
            RunScenariosCommand.printResult(r);
            if (r.note != null) System.out.println("   note: " + r.note);
            if (r.status != RunResult.Status.PASS && r.status != RunResult.Status.SKIPPED
                    && !(r.status == RunResult.Status.NO_GOLDEN && !strict)) failures++;
        }
        System.out.println("\napplication starts: " + plan.applicationStarts());
        System.out.println(verdicts.size() + " scenario(s), " + failures + " failed. Report: " + out.resolve("report.html"));
        return exitCode(!commands.errors().isEmpty() || refused, verdicts, strict);
    }

    private static SuiteResult.Entry entry(String name, RunResult r, int attempts) {
        SuiteResult.Entry e = new SuiteResult.Entry();
        e.name = name;
        e.status = r.status;
        e.attempts = attempts;
        e.note = r.note;
        return e;
    }

    // ---- files ---------------------------------------------------------------------------------

    /** Writes the alive file. A short lock (Windows) is no failure: the agent tolerates 10 s without a change. */
    private static void touch(Path f) {
        try {
            Files.write(f, Long.toString(System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // tried again at the next tick
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                Files.delete(f);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
