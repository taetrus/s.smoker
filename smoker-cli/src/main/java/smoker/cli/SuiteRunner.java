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
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code run --suite}: the CLI side of a suite (WP-05, F-03, F-04, R-36, R-37). It runs the commands around the
 * scenarios, starts the application with the launch list of {@link SuitePlan}, watches the run and writes the reports.
 * The cleanup (application, {@code after} commands, background processes) runs one time, also after an exception
 * and on Ctrl+C.
 */
final class SuiteRunner {

    private static final String STOPPED = "not run: the CLI was stopped";
    private static final String STOP_REASON = "the run was stopped";
    private static final String BY_USER = "run stopped by the user"; // also the text of the agent
    private static final String BY_FORCE = BY_USER + "; the application did not end and was stopped with force";
    private static final long POLL_MS = 500;
    private static final long ALIVE_MS = 1000;
    private static final long BACKGROUND_WAIT_MS = 5000;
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
    private final SuitePlan plan;
    private boolean cleaned;
    private final AtomicInteger cleanups = new AtomicInteger();
    private final List<Process> background = Collections.synchronizedList(new ArrayList<Process>());
    private final List<String> commandErrors = Collections.synchronizedList(new ArrayList<String>());
    /** The results that moved to {@code <name>.shared}, by identity: the verdict can be one of them. */
    private final Map<RunResult, Boolean> shared = new IdentityHashMap<RunResult, Boolean>();
    /** Null without {@link #sessionRun}. */
    private Path stopFile;
    private Path progressFile;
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
            String name = Main.stripExt(p.getFileName().toString());
            names.add(name);
            files.put(name, p);
        }
        this.plan = new SuitePlan(names);
    }

    /** For a session run, before {@link #run}: the stop file that the runner and the agent look for, and the progress file. */
    void sessionRun(Path stopFile, Path progressFile) {
        this.stopFile = stopFile.toAbsolutePath();
        this.progressFile = progressFile;
    }

    int cleanupCount() {
        return cleanups.get();
    }

    // ---- pure rules ----------------------------------------------------------------------------

    /** Time limit of the scenario in work (design section 6.4). */
    static long limitMs(Scenario sc, boolean first, SuiteFile suite, long stopTimeoutMs, Long timeoutS) {
        long stop = 3 * stopTimeoutMs;
        if (timeoutS != null) return timeoutS * 1000 + stop;
        long ms = Main.budgetMs(sc);
        if (first) return ms + stop;
        ms -= sc.startupTimeoutMs;
        for (SuiteFile.Command c : suite.reset) ms += c.timeoutS * 1000;
        if (suite.parsedReset != null) ms += Main.budgetMs(suite.parsedReset) - suite.parsedReset.startupTimeoutMs;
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
            if (r.status == RunResult.Status.PASS) continue;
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

    int run() throws Exception {
        Thread hook = new Thread(new Runnable() {
            @Override
            public void run() {
                cleanup();
            }
        }, "smoker-suite-cleanup");
        Runtime.getRuntime().addShutdownHook(hook);
        try {
            try {
                Files.createDirectories(out);
                deleteProgress(); // of a run with the same id that ended hard
                for (String n : names) {
                    deleteTree(out.resolve(n));
                    deleteTree(out.resolve(n + ".shared"));
                }
                boolean ready = runBefore();
                if (stopRequested()) giveUpStopped();
                else if (ready) runLaunches();
                else giveUp("not run: a before command failed", "not run: a before command failed");
            } catch (IOException e) {
                failRun(e);
            } catch (RuntimeException e) {
                failRun(e);
            }
            cleanup();
            try {
                return report();
            } catch (IOException e) {
                System.err.println("suite: cannot write the reports: " + e.getMessage());
                return 2;
            }
        } finally {
            cleanup();
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (IllegalStateException e) {
                // the JVM is already in shutdown: the hook runs
            }
        }
    }

    /** A failure that the run did not expect (a wrong executable, a locked file): the reports still get written. */
    private void failRun(Exception e) {
        String m = e.getMessage() != null ? e.getMessage() : e.toString();
        fail("run stopped: " + m);
        giveUp("not run: " + m, "failed in a shared JVM; not run again: " + m);
    }

    private void runLaunches() throws Exception {
        while (!plan.done()) {
            if (isStopping()) {
                giveUp(STOPPED, "failed in a shared JVM; not run again: " + STOPPED);
                break;
            }
            boolean ready = plan.applicationStarts() == 0 || runCommands(suite.reset, "reset-" + plan.applicationStarts());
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
        stoppedNames.addAll(plan.giveUp("not run: " + STOP_REASON, "failed in a shared JVM; not run again: " + STOP_REASON));
        writeProgress();
    }

    /**
     * A result of a launch that a stop request ended: a result that is not final, and a final result with the error of
     * the stop, get the status and the error of the stop. Another final result stays.
     */
    private RunResult stoppedResult(Path runDir, String n, int exit, String outputLog) throws IOException {
        RunResult r = Main.resultOf(runDir, n, files.get(n), exit, 0, outputLog);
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

    private boolean runBefore() throws Exception {
        int n = 0;
        for (SuiteFile.Command c : suite.before) {
            if (stopRequested()) return true; // the caller looks at the stop request first
            n++;
            String where = "before[" + n + "]";
            Path log = out.resolve("before-" + n + ".log");
            System.out.println("   $ " + c.command);
            if (!c.background) {
                if (isStopping()) return fail(where + ": not started: the CLI was stopped");
                if (!runOne(c, log, where)) return false;
                continue;
            }
            Process p;
            try {
                synchronized (lock) {
                    if (stopping) return fail(where + ": not started: the CLI was stopped");
                    p = Processes.start(Processes.split(c.command), suite.workDir, log);
                    background.add(p);
                }
            } catch (IOException e) {
                return fail(where + ": cannot start: " + e.getMessage());
            }
            if (c.readyPort != null && !waitForPort(c.readyPort, c.readyTimeoutS * 1000, p)) {
                return fail(where + ": port " + c.readyPort + " did not open (the process ended or " + c.readyTimeoutS + " s passed)");
            }
        }
        return true;
    }

    /** Runs the commands in sequence; stops at the first failure. */
    private boolean runCommands(List<SuiteFile.Command> list, String logPrefix) throws Exception {
        int n = 0;
        for (SuiteFile.Command c : list) {
            if (stopRequested()) return true; // the caller looks at the stop request first
            n++;
            if (isStopping()) return fail(logPrefix + "[" + n + "]: not started: the CLI was stopped");
            System.out.println("   $ " + c.command);
            if (!runOne(c, out.resolve(logPrefix + "-" + n + ".log"), logPrefix + "[" + n + "]")) return false;
        }
        return true;
    }

    private boolean runOne(SuiteFile.Command c, Path log, String where) throws Exception {
        int code;
        try {
            code = Processes.run(Processes.split(c.command), suite.workDir, log, c.timeoutS * 1000);
        } catch (IOException e) {
            return fail(where + ": cannot start: " + e.getMessage());
        }
        if (code == Processes.TIMEOUT) return fail(where + ": no end within " + c.timeoutS + " s");
        if (code != 0) return fail(where + ": exit code " + code + "; see " + log.getFileName());
        return true;
    }

    private boolean fail(String message) {
        System.err.println("suite: " + message);
        commandErrors.add(message);
        return false;
    }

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
            p = Main.start(suite.app, agentJar, cfgFile, suite.workDir, out.resolve("app-output-" + k + ".log"));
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
                    : Main.resultOf(runDir, n, files.get(n), exit, limitOf(launched, i), outputLog);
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
        Process p = app;
        if (p != null && p.isAlive()) Processes.stopTree(p);
        int n = 0;
        for (SuiteFile.Command c : suite.after) {
            n++;
            System.out.println("   $ " + c.command);
            try {
                runOne(c, out.resolve("after-" + n + ".log"), "after[" + n + "]");
            } catch (Exception e) {
                fail("after[" + n + "]: " + e);
            }
        }
        synchronized (background) {
            // An 'after' command can stop a process, but the wrapper (a .bat) ends some time later: wait for it.
            long deadline = System.currentTimeMillis() + BACKGROUND_WAIT_MS;
            boolean interrupted = false;
            for (Process b : background) {
                try {
                    if (!interrupted) b.waitFor(Math.max(0, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
            for (Process b : background) {
                if (!b.isAlive()) continue;
                if (!stopper.stopTree(b)) {
                    String m = "cannot stop child processes on Java 8: use an 'after' command";
                    System.err.println(m);
                    commandErrors.add(m);
                }
            }
        }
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
        sr.commandErrors.addAll(commandErrors);
        JUnitXmlWriter.write(out.resolve("junit.xml"), verdicts);
        HtmlReportWriter.write(out.resolve("report.html"), verdicts);
        Json.write(out.resolve("suite-result.json"), sr);
        Json.write(out.resolve(JobResult.FILE), jobResult(keys, dirs, verdicts));
        deleteProgress();
        int failures = 0;
        for (RunResult r : verdicts) {
            System.out.println("== " + r.scenarioName);
            Main.printResult(r);
            if (r.note != null) System.out.println("   note: " + r.note);
            if (r.status != RunResult.Status.PASS && !(r.status == RunResult.Status.NO_GOLDEN && !strict)) failures++;
        }
        System.out.println("\napplication starts: " + plan.applicationStarts());
        System.out.println(verdicts.size() + " scenario(s), " + failures + " failed. Report: " + out.resolve("report.html"));
        return exitCode(!commandErrors.isEmpty(), verdicts, strict);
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
