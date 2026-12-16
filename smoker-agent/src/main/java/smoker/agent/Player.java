package smoker.agent;

import smoker.core.diff.SnapshotDiff;
import smoker.core.io.Json;
import smoker.core.model.Action;
import smoker.core.model.LintEntry;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;
import smoker.core.proc.Processes;

import javax.swing.SwingUtilities;
import java.awt.Frame;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Replays a scenario inside the app's JVM (R-30, R-35) and writes {@code run-result.json} into the out dir.
 * The {@link Session} calls it on its thread and owns the shutdown hook and the stop. Every UI touch goes through the EDT.
 */
final class Player {

    /** The first step of a scenario: the start of the application, or the reset after an earlier scenario (WP-05). */
    enum First { STARTUP, RESET }

    private final AgentConfig cfg;
    private final Path scenarioFile;
    private final Path outDir;
    private final Scenario scenario;
    private final Map<String, Snapshot> golden;
    private final Observations obs;
    private final EdtWatchdog watchdog;
    private final boolean sharedJvm;
    private final SnapshotTaker taker;
    private final Screenshots shots = new Screenshots();
    private final RunResult result = new RunResult();
    /** End of the last step window: each step takes the hits in (lastEnd, now] (WP-04, F-08). The hook reads it. */
    private volatile long lastEnd = Long.MIN_VALUE;
    private Scenario resetScenario;
    /** Guards {@link #result} and the file, {@link #finished} and {@link #exiting}: the player and the hook (F-22). */
    final ReentrantLock resultLock = new ReentrantLock();
    /** The stop file ended this scenario (WP-11). Read by the session after {@link #play}. */
    private volatile boolean stopped;
    /** True for the reset step of a recording (WP-15): no progress file. */
    private boolean noResultFile;
    /** The player wrote its final result. Guarded by {@link #resultLock}. */
    private boolean finished;
    /** The shutdown hook took the result. Guarded by {@link #resultLock}. */
    private boolean exiting;

    /** The error of a scenario that the stop file ended (WP-11, R-56). */
    static final String STOPPED_ERROR = "run stopped by the user";
    /** The error of a scenario that a {@code leave} or {@code stop} call ended (WP-15). */
    static final String ABORTED_ERROR = "run stopped: the agent left";
    /** A call ended the job (WP-15): the step loop and a {@code WAIT_FOR} end as for the stop file. */
    private volatile boolean aborted;

    /** @param golden golden snapshot per step id, from the golden file; a step without an entry gives NO_GOLDEN */
    Player(AgentConfig cfg, Scenario scenario, Map<String, Snapshot> golden, Observations obs, EdtWatchdog watchdog) {
        this(cfg, cfg.scenarios.isEmpty() ? null : cfg.scenarios.get(0), scenario, golden, obs, watchdog, cfg.out);
    }

    /** @param outDir the folder of the result file and the screenshots of this scenario */
    Player(AgentConfig cfg, Path scenarioFile, Scenario scenario, Map<String, Snapshot> golden, Observations obs,
            EdtWatchdog watchdog, Path outDir) {
        this(cfg, scenarioFile, scenario, golden, obs, watchdog, outDir, false);
    }

    /** @param sharedJvm true when an earlier scenario ran in this JVM */
    Player(AgentConfig cfg, Path scenarioFile, Scenario scenario, Map<String, Snapshot> golden, Observations obs,
            EdtWatchdog watchdog, Path outDir, boolean sharedJvm) {
        this.sharedJvm = sharedJvm;
        this.cfg = cfg;
        this.scenarioFile = scenarioFile;
        this.outDir = outDir;
        this.scenario = scenario;
        this.golden = golden;
        this.taker = new SnapshotTaker(scenario.maxRows, "named".equals(scenario.compare));
        this.obs = obs;
        this.watchdog = watchdog;
    }

    /** Sets the header of the result and writes the first progress, before the hook can need it (F-22). */
    void begin(First first) {
        result.scenarioName = scenario.name;
        result.compare = scenario.compare;
        result.scenarioFile = scenarioFile == null ? null : scenarioFile.toString();
        result.startedAt = System.currentTimeMillis();
        result.javaVersion = System.getProperty("java.version");
        result.os = System.getProperty("os.name") + " " + System.getProperty("os.version");
        result.sharedJvm = sharedJvm;
        result.label = cfg.label;
        writeProgress(first == First.STARTUP ? "startup" : "reset");
    }

    /**
     * Runs the first step and the steps, and writes the final result. Does not register a hook and does not stop
     * the JVM.
     *
     * @param lastEnd end of the log window of the player before; the window of the first step starts there
     * @return the status of the scenario
     */
    RunResult.Status play(First first, long lastEnd) {
        this.lastEnd = lastEnd;
        Throwable failure = null;
        try {
            boolean go = first == First.STARTUP ? startup() : reset();
            if (go) describeConditions();
            for (int i = 0; go && i < scenario.steps.size(); i++) {
                if (stopRequested()) {
                    stopped = true;
                    break;
                }
                Step current = scenario.steps.get(i);
                if (current.skipped()) { // F-38: no EDT access, no snapshot, no compare
                    addStep(skippedStep(current));
                    continue;
                }
                RunResult.StepResult sr = runStep(current, !skipsSnapshot(scenario, i), current.id, scenario);
                if (stopped) break; // a WAIT or WAIT_FOR that the stop ended is no step: it did not pass and did not fail
                addStep(sr);
                // Continue after FAIL, so that one approve covers all steps (F-21). The key stopOnFail changes that.
                // After HANG or ERROR the state of the UI is not known: stop (R-35).
                if (sr.status == RunResult.Status.HANG || sr.status == RunResult.Status.ERROR) break;
                if (cfg.stopOnFail && sr.status == RunResult.Status.FAIL) { // R-58
                    warnStopOnFail(sr.stepId, scenario.steps.size() - i - 1);
                    break;
                }
            }
        } catch (Throwable t) {
            failure = t;
        } finally {
            writeFinal(failure);
            SmokerAgent.log("scenario '" + scenario.name + "' " + result.status + " (" + (result.finishedAt - result.startedAt) + " ms)");
        }
        return result.status;
    }

    /**
     * Runs the reset step only, for a recording in a running application (WP-15, spec 7.2). Writes no result file.
     * A log hit does not make it fail.
     *
     * @param holder gets the player, so that a call can abort it
     * @return null, or the error text of a failed command or of a reset step with ERROR or HANG; it starts with
     *         {@code reset: }
     */
    static String runResetOnly(AgentConfig cfg, Scenario resetScenario, Observations obs, EdtWatchdog watchdog,
            java.util.concurrent.atomic.AtomicReference<Player> holder) {
        Scenario sc = resetScenario != null ? resetScenario : new Scenario();
        Player p = new Player(cfg, null, sc, new java.util.HashMap<String, Snapshot>(), obs, watchdog, cfg.controlDir, true);
        p.noResultFile = true;
        p.resetScenario = resetScenario;
        holder.set(p);
        try {
            p.reset();
        } catch (Throwable t) {
            return "reset: " + t;
        }
        p.resultLock.lock();
        try {
            for (RunResult.StepResult sr : p.result.steps) {
                if (sr.status != RunResult.Status.ERROR && sr.status != RunResult.Status.HANG) continue;
                String e = sr.error != null ? sr.error : String.valueOf(sr.status);
                return e.startsWith("reset: ") ? e : "reset: " + e;
            }
        } finally {
            p.resultLock.unlock();
        }
        return null;
    }

    /** As above, without a holder. */
    static String runResetOnly(AgentConfig cfg, Scenario resetScenario, Observations obs, EdtWatchdog watchdog) {
        return runResetOnly(cfg, resetScenario, obs, watchdog,
                new java.util.concurrent.atomic.AtomicReference<Player>());
    }

    /** Ends the scenario as the stop file does, with the error {@link #ABORTED_ERROR}. */
    void abort() {
        aborted = true;
    }

    /**
     * Waits until a main window shows. Gives false at the time limit and when {@code stop} gives true; a window that
     * shows at the first look gives true also with a limit of 0.
     */
    static boolean waitForMainWindow(long timeoutMs, java.util.function.BooleanSupplier stop) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            if (stop != null && stop.getAsBoolean()) return false;
            if (mainWindowShown(1000)) return true;
            if (System.currentTimeMillis() >= deadline) return false;
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    /** True when the stop file ended this scenario (WP-11). */
    boolean stopped() {
        return stopped;
    }

    /** True when the key {@code stopFile} is set and the file exists. A file that cannot be looked at is no request. */
    private boolean stopRequested() {
        return aborted || stopRequested(cfg);
    }

    static boolean stopRequested(AgentConfig cfg) {
        if (cfg.stopFile == null) return false;
        try {
            return Files.exists(cfg.stopFile);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** End of the last log window of this player. The next player starts its window there. */
    long lastEnd() {
        return lastEnd;
    }

    private Path resultFile() {
        return outDir.resolve("run-result.json");
    }

    /** The result of a step with {@code skip} true (F-38): duration 0, no snapshot, no difference. */
    private static RunResult.StepResult skippedStep(Step step) {
        RunResult.StepResult sr = new RunResult.StepResult();
        sr.stepId = step.id;
        sr.stepName = step.name;
        sr.group = step.group;
        sr.status = RunResult.Status.SKIPPED;
        sr.skipReason = step.skipReason;
        SmokerAgent.log(step.id + " SKIPPED" + (step.skipReason == null ? "" : " (" + step.skipReason + ")"));
        return sr;
    }

    /** True when the scenario has steps and each one has {@code skip} (F-38). */
    private boolean allStepsSkipped() {
        if (scenario.steps.isEmpty()) return false;
        for (Step st : scenario.steps) if (!st.skipped()) return false;
        return true;
    }

    /** Adds a closed step and its status to the result. Ignored after the hook took the result. */
    void addStep(RunResult.StepResult sr) {
        resultLock.lock();
        try {
            if (exiting) return;
            result.steps.add(sr);
            result.status = worse(result.status, sr.status);
        } finally {
            resultLock.unlock();
        }
    }

    /** The steps after the FAIL step did not run (R-58). Ignored after the hook took the result. */
    private void warnStopOnFail(String stepId, int left) {
        if (left == 0) return;
        String w = "stopOnFail: stopped at " + stepId + ", " + left + " step(s) did not run";
        resultLock.lock();
        try {
            if (exiting) return;
            result.warnings.add(w);
        } finally {
            resultLock.unlock();
        }
        SmokerAgent.log("warning: " + w);
    }

    /** Writes the result with the closed steps and {@code currentStep}, before startup and each action (F-22). */
    void writeProgress(String stepId) {
        Exception failed = null;
        resultLock.lock();
        try {
            if (exiting || finished || noResultFile) return;
            result.currentStep = stepId;
            Json.writeAtomic(resultFile(), result);
        } catch (Exception e) {
            failed = e;
        } finally {
            resultLock.unlock();
        }
        if (failed != null) System.err.println("smoker: cannot write progress: " + failed);
    }

    /** The final write of the player. Writes nothing when the hook took the result (Review Focus 4). */
    void writeFinal(Throwable failure) {
        List<String> unnamed = new ArrayList<String>();
        List<String> duplicates = new ArrayList<String>();
        List<LintEntry> lint = new ArrayList<LintEntry>();
        List<String> autoNames = new ArrayList<String>();
        try {
            unnamed.addAll(taker.unnamedInteractive());
            duplicates.addAll(taker.duplicateNames());
            lint.addAll(taker.lintEntries());
            autoNames.addAll(taker.autoNamesUsed());
        } catch (RuntimeException e) {
            // The lint is optional: the result file must still be written.
            SmokerAgent.log("cannot collect the lint: " + e);
        }
        Exception failed = null;
        resultLock.lock();
        try {
            if (exiting) return;
            finished = true; // before the System.exit of the player: the hook then does nothing
            if (failure != null) {
                result.status = RunResult.Status.ERROR;
                result.error = String.valueOf(failure);
            } else if (stopped) {
                result.status = RunResult.Status.ERROR;
                result.error = aborted ? ABORTED_ERROR : STOPPED_ERROR;
            }
            if (result.status == RunResult.Status.PASS && allStepsSkipped()) result.status = RunResult.Status.SKIPPED;
            result.currentStep = null;
            result.finishedAt = System.currentTimeMillis();
            result.unnamedComponents.addAll(unnamed);
            result.duplicateNames.addAll(duplicates);
            result.lint.addAll(lint);
            result.autoNames.addAll(autoNames);
            Json.writeAtomic(resultFile(), result);
        } catch (Exception e) {
            failed = e;
        } finally {
            resultLock.unlock();
        }
        if (failed != null) System.err.println("smoker: cannot write result: " + failed);
    }

    /**
     * Body of the shutdown hook: the application called {@code System.exit} before the player finished (F-22).
     * Waits at most 1 s for the lock and at most 1 s for the hits. Does not touch Swing and does not print: a print
     * can block on the lock of a console stream that an application thread holds.
     */
    void onExit() {
        try {
            if (!resultLock.tryLock(1, TimeUnit.SECONDS)) return;
        } catch (InterruptedException e) {
            return;
        }
        try {
            if (finished || exiting) return;
            exiting = true;
            String stepId = result.currentStep;
            RunResult.StepResult sr = null;
            if (!result.steps.isEmpty()) {
                RunResult.StepResult last = result.steps.get(result.steps.size() - 1);
                if (last.stepId != null && last.stepId.equals(stepId)) sr = last; // the step closed: no second entry
            }
            if (sr == null) {
                sr = new RunResult.StepResult();
                sr.stepId = stepId;
                for (Step s : scenario.steps) if (s.id != null && s.id.equals(stepId)) sr.stepName = s.name;
                result.steps.add(sr);
            }
            String error = "the application exited during step " + stepId;
            sr.status = RunResult.Status.ERROR;
            sr.error = error;
            sr.logHits.addAll(hitsWithin(lastEnd, 1000));
            result.status = RunResult.Status.ERROR;
            result.error = error;
            result.finishedAt = System.currentTimeMillis();
            Json.writeAtomic(resultFile(), result);
        } catch (Throwable ignored) {
            // The JVM stops: nothing to report to. The file from before the action still names the step.
        } finally {
            resultLock.unlock();
        }
    }

    /**
     * The hits after {@code from}, taken on a helper thread: the drain takes the console stream locks, which an
     * application thread can hold. When the drain does not end within {@code maxWaitMs}, gives the hits
     * collected so far without a drain.
     */
    private List<RunResult.LogHit> hitsWithin(final long from, long maxWaitMs) throws InterruptedException {
        final AtomicReference<List<RunResult.LogHit>> hits = new AtomicReference<List<RunResult.LogHit>>();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                hits.set(obs.takeHits(from, Long.MAX_VALUE)); // the application stops: every hit is of this step
            }
        }, "smoker-exit-drain");
        t.setDaemon(true);
        t.start();
        t.join(maxWaitMs);
        List<RunResult.LogHit> got = hits.get();
        return got != null ? got : obs.takeHitsNoDrain(from, Long.MAX_VALUE);
    }

    /** Order ERROR > HANG > FAIL > NO_GOLDEN > PASS. */
    static RunResult.Status worse(RunResult.Status a, RunResult.Status b) {
        return rank(b) > rank(a) ? b : a;
    }

    private static int rank(RunResult.Status s) {
        switch (s) {
            case SKIPPED: return -1;
            case ERROR: return 4;
            case HANG: return 3;
            case FAIL: return 2;
            case NO_GOLDEN: return 1;
            default: return 0;
        }
    }

    /** R-14: main window within startupTimeoutMs, no fail-rule hits meanwhile. */
    private boolean startup() throws Exception {
        long t0 = System.currentTimeMillis();
        long deadline = t0 + scenario.startupTimeoutMs;
        while (System.currentTimeMillis() < deadline && !mainWindowShowing()) {
            if (watchdog.hangDetected()) break;
            Thread.sleep(100);
        }
        RunResult.StepResult sr = new RunResult.StepResult();
        sr.stepId = "startup";
        sr.stepName = "main window visible";
        boolean shown = mainWindowShowing();
        if (shown) Conditions.applyWindowSize(cfg); // one time for each application start (R-34)
        if (!shown) {
            sr.status = watchdog.hangDetected() ? RunResult.Status.HANG : RunResult.Status.FAIL;
            sr.threadDump = watchdog.threadDump();
            sr.error = "no frame became visible within " + scenario.startupTimeoutMs + " ms";
        }
        Quiescence.await(scenario.quietMs, scenario.stepTimeoutMs);
        // before the hits, as in runStep: no gap between takeHits and addStep where an exit loses the hits
        if (cfg.screenshots) sr.screenshot = shots.capture(outDir, "startup");
        obs.drain(); // a plain file line gets the time of reading: read before the end of the window
        long now = System.currentTimeMillis();
        sr.durationMs = now - t0;
        sr.logHits.addAll(obs.takeHits(Long.MIN_VALUE, now)); // the startup window starts at the agent start
        lastEnd = now;
        if (sr.status == RunResult.Status.PASS && !sr.logHits.isEmpty()) sr.status = RunResult.Status.FAIL;
        addStep(sr);
        if (sr.status != RunResult.Status.PASS) {
            throw new IllegalStateException("startup failed: " + (sr.error != null ? sr.error : "log hits during startup"));
        }
        return true;
    }

    /** The actual conditions at the start of the scenario and the warnings (WP-07, R-34). Ignored after the hook took the result. */
    private void describeConditions() {
        RunResult c = new RunResult();
        Conditions.describe(cfg, c); // reads on the EDT: not under the lock, which the hook waits for
        resultLock.lock();
        try {
            if (exiting) return;
            result.locale = c.locale;
            result.timeZone = c.timeZone;
            result.lookAndFeel = c.lookAndFeel;
            result.windowSize = c.windowSize;
            result.warnings.addAll(c.warnings);
        } finally {
            resultLock.unlock();
        }
        for (String w : c.warnings) SmokerAgent.log("warning: " + w);
    }

    /** The scenario that the reset step replays between two scenarios (WP-05, F-04); null for none. */
    void setResetScenario(Scenario resetScenario) {
        this.resetScenario = resetScenario;
    }

    /**
     * The first step of a scenario after an earlier one (WP-05, F-04, R-37): closes the dialogs, runs the reset
     * commands, replays the reset scenario, waits for a quiet EDT and takes the log hits since the end of the
     * player before. Any problem gives the step a status that is not PASS, and the steps do not run.
     */
    private boolean reset() throws Exception {
        long t0 = System.currentTimeMillis();
        RunResult.StepResult sr = new RunResult.StepResult();
        sr.stepId = "reset";
        sr.stepName = "reset between scenarios";
        watchdog.reset(); // a flag from a step before must not give a false HANG here
        String dialog = DialogCloser.closeAll(10, scenario.stepTimeoutMs);
        if (DialogCloser.EDT_SILENT.equals(dialog)) return resetEnds(hang(sr, t0, "reset: the EDT does not answer"));
        if (dialog != null) return resetEnds(resetError(sr, t0, "reset: a dialog stays open: " + dialog));
        for (int k = 0; k < cfg.resetCommands.size(); k++) {
            String error = runResetCommand(k);
            if (error != null) return resetEnds(resetError(sr, t0, error));
        }
        if (resetScenario != null) {
            Locators.useWindowKeys(new WindowKeys(resetScenario.windowKeys));
            AutoNames.enable(resetScenario.autoNames);
            try {
                for (Step step : resetScenario.steps) {
                    RunResult.StepResult inner = runStep(step, false, "reset", resetScenario);
                    if (stopped) return false; // the stop ended a wait of the reset scenario: no reset step
                    if (inner.status == RunResult.Status.PASS) continue;
                    sr.status = inner.status;
                    String why = inner.error != null ? inner.error
                            : !inner.differences.isEmpty() ? inner.differences.get(0) : "log hit";
                    sr.error = "reset scenario: step " + step.id + ": " + why;
                    sr.differences.addAll(inner.differences);
                    sr.logHits.addAll(inner.logHits);
                    sr.threadDump = inner.threadDump;
                    sr.durationMs = System.currentTimeMillis() - t0;
                    return resetEnds(sr);
                }
            } finally {
                Locators.useWindowKeys(new WindowKeys(scenario.windowKeys));
                AutoNames.enable(scenario.autoNames);
            }
        }
        boolean quiet = Quiescence.await(scenario.quietMs, scenario.stepTimeoutMs);
        if (!quiet && watchdog.hangDetected()) return resetEnds(hang(sr, t0, "reset: EDT blocked"));
        finish(sr, t0);
        if (!sr.logHits.isEmpty()) sr.status = RunResult.Status.FAIL;
        return resetEnds(sr);
    }

    private boolean resetEnds(RunResult.StepResult sr) {
        addStep(sr);
        return sr.status == RunResult.Status.PASS;
    }

    private RunResult.StepResult resetError(RunResult.StepResult sr, long t0, String error) {
        sr.status = RunResult.Status.ERROR;
        sr.error = error;
        finish(sr, t0);
        return sr;
    }

    /** @return the error text of reset command k (0 based), or null when the command ended with exit code 0 */
    private String runResetCommand(int k) {
        int n = k + 1;
        try {
            Process p = Processes.startForeground(Processes.split(cfg.resetCommands.get(k)), null,
                    outDir.resolve("reset-command.log"));
            if (p.waitFor(cfg.resetTimeoutS.get(k) * 1000, TimeUnit.MILLISECONDS)) {
                return p.exitValue() == 0 ? null : "reset command " + n + " failed: exit code " + p.exitValue();
            }
            boolean tree = Processes.stopTree(p);
            p.waitFor(10, TimeUnit.SECONDS);
            return "reset command " + n + " timed out"
                    + (tree ? "" : "; child processes can remain");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "reset command " + n + " failed: interrupted";
        } catch (java.io.IOException e) {
            return "reset command " + n + " failed: " + e;
        }
    }

    private boolean mainWindowShowing() {
        return mainWindowShown(1000);
    }

    /** A frame that is shown and displayable (not half built) and is not the tool's own window. */
    static boolean isMainWindow(Window w) {
        return w instanceof Frame && w.isShowing() && w.isDisplayable()
                && (w.getName() == null || !w.getName().startsWith(SnapshotTaker.SMOKER_WINDOW_PREFIX));
    }

    /** Scans the windows on the EDT. An EDT that does not answer within maxWaitMs counts as "no main window". */
    static boolean mainWindowShown(long maxWaitMs) {
        try {
            return Quiescence.onEdt(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    for (Window w : Window.getWindows()) if (isMainWindow(w)) return true;
                    return false;
                }
            }, maxWaitMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) { // timeout or failure
            return false;
        }
    }

    /** Status after the compare. A FAIL (for example a WAIT_FOR timeout) stays FAIL, also without a golden. */
    static RunResult.Status afterCompare(RunResult.Status current, boolean hasGolden, boolean hasDifferences) {
        if (current != RunResult.Status.PASS) return current;
        if (!hasGolden) return RunResult.Status.NO_GOLDEN;
        return hasDifferences ? RunResult.Status.FAIL : current;
    }

    /** True when the next step is a WAIT_FOR: this step takes no snapshot and has no golden (WP-03, decision B). */
    static boolean skipsSnapshot(Scenario s, int index) {
        if (index + 1 >= s.steps.size()) return false;
        Action next = s.steps.get(index + 1).action;
        return next != null && next.type == Action.Type.WAIT_FOR;
    }

    /**
     * Runs the wait of a WAIT_FOR step on the player thread. Sets status, error and differences.
     *
     * @return true when the step continues to settle and snapshot (MATCHED or TIMEOUT); false on HANG or ERROR
     */
    static boolean runWaitFor(Action a, RunResult.StepResult sr, java.util.function.BooleanSupplier hang) {
        return runWaitFor(a, sr, hang, null);
    }

    /**
     * As above. When {@code stop} gives true, the wait ends with the status ERROR and the error
     * {@link #STOPPED_ERROR}, with no difference (WP-11).
     */
    static boolean runWaitFor(Action a, RunResult.StepResult sr, java.util.function.BooleanSupplier hang,
            java.util.function.BooleanSupplier stop) {
        java.util.regex.Pattern p;
        try {
            p = WaitCondition.validate(a);
        } catch (IllegalArgumentException e) {
            sr.status = RunResult.Status.ERROR;
            sr.error = e.getMessage();
            return false;
        }
        WaitCondition.Outcome o = WaitCondition.await(a, p, hang, stop);
        if (Thread.currentThread().isInterrupted()) {
            sr.status = RunResult.Status.ERROR;
            sr.error = "WAIT_FOR interrupted";
            return false;
        }
        switch (o.kind) {
            case MATCHED:
                return true;
            case STOPPED:
                sr.status = RunResult.Status.ERROR;
                sr.error = STOPPED_ERROR;
                return false;
            case TIMEOUT:
                sr.status = RunResult.Status.FAIL;
                sr.differences.add(WaitCondition.timeoutMessage(a, o.lastValue));
                return true;
            default:
                sr.status = RunResult.Status.HANG;
                return false;
        }
    }

    /**
     * @param progressId the id that {@code currentStep} shows during the step
     * @param owner the scenario that holds the step: its {@code stepTimeoutMs} and {@code quietMs} apply
     */
    private RunResult.StepResult runStep(final Step step, boolean takeSnapshot, String progressId,
            Scenario owner) {
        RunResult.StepResult sr = new RunResult.StepResult();
        sr.stepId = step.id;
        sr.stepName = step.name;
        sr.group = step.group;
        writeProgress(progressId); // a System.exit or a crash in the action leaves a file that names the step
        long t0 = System.currentTimeMillis();
        watchdog.reset();
        SmokerAgent.log("step " + step.id + " " + step.action);
        try {
            if (step.action != null && step.action.type == Action.Type.WAIT_FOR) {
                // WAIT_FOR runs on the player thread; each read goes through the EDT (WP-03)
                if (!runWaitFor(step.action, sr, new java.util.function.BooleanSupplier() {
                    @Override
                    public boolean getAsBoolean() {
                        return watchdog.hangDetected();
                    }
                }, new java.util.function.BooleanSupplier() {
                    @Override
                    public boolean getAsBoolean() {
                        return stopRequested();
                    }
                })) {
                    if (sr.status == RunResult.Status.HANG) return hang(sr, t0, "WAIT_FOR: EDT blocked");
                    if (STOPPED_ERROR.equals(sr.error)) stopped = true;
                    finish(sr, t0);
                    return sr;
                }
            }
            // 1. action on the EDT, bounded so a hung EDT cannot hang the player
            ActionCall call = null;
            if (step.action != null && step.action.type == Action.Type.WAIT) {
                long ms = Long.parseLong(step.action.value);
                if (ms < 0) throw new IllegalArgumentException("WAIT needs 0 or more ms: " + ms);
                if (!pause(ms)) {
                    sr.status = RunResult.Status.ERROR;
                    sr.error = STOPPED_ERROR;
                    stopped = true;
                    finish(sr, t0);
                    return sr;
                }
            } else if (step.action == null || step.action.type != Action.Type.WAIT_FOR) {
                call = new ActionCall(step.action, step.id);
                SwingUtilities.invokeLater(call);
            }
            // A ping posted after the action is serviced when the action has finished OR when it opened a
            // modal dialog (nested event loop). Both mean "the UI is alive again"; only silence means a hang.
            if (!Quiescence.edtResponds(owner.stepTimeoutMs)) {
                Throwable late = call == null ? null : call.leave();
                return hang(sr, t0, "action did not complete within " + owner.stepTimeoutMs + " ms"
                        + (late == null ? "" : "; the action failed: " + late));
            }
            Throwable failure = null;
            if (call != null) {
                call.done.await(50, TimeUnit.MILLISECONDS);
                failure = call.leave();
            }
            if (failure != null) {
                sr.status = RunResult.Status.ERROR;
                sr.error = String.valueOf(failure);
                finish(sr, t0);
                return sr;
            }

            // 2. settle
            boolean quiet = Quiescence.await(owner.quietMs, owner.stepTimeoutMs);
            if (!quiet && watchdog.hangDetected()) return hang(sr, t0, "EDT blocked after action");
            String refusal = lateRefusal.getAndSet(null);
            if (refusal != null) {
                sr.status = RunResult.Status.ERROR;
                sr.error = refusal;
                finish(sr, t0);
                return sr;
            }

            if (!takeSnapshot) {
                SmokerAgent.log("step " + step.id + ": no snapshot, the next step is WAIT_FOR");
                finish(sr, t0);
                if (!sr.logHits.isEmpty() && sr.status != RunResult.Status.ERROR) sr.status = RunResult.Status.FAIL;
                return sr;
            }

            // 3. observe
            long limit = Math.max(owner.stepTimeoutMs, snapshotLimitMs);
            try {
                sr.actual = Quiescence.onEdt(new Callable<Snapshot>() {
                    @Override
                    public Snapshot call() {
                        return taker.take();
                    }
                }, limit);
            } catch (TimeoutException e) {
                return hang(sr, t0, "the snapshot did not complete within " + limit + " ms");
            } catch (ExecutionException e) {
                throw e.getCause();   // the step gets ERROR with the exception of the snapshot
            }
            if (cfg.screenshots) sr.screenshot = shots.capture(outDir, step.id);

            // 4. compare
            Snapshot expected = golden.get(step.id);
            if (expected != null) sr.differences.addAll(SnapshotDiff.diff(expected, sr.actual, scenario.ignore));
            sr.status = afterCompare(sr.status, expected != null, !sr.differences.isEmpty());
            finish(sr, t0);
            if (!sr.logHits.isEmpty() && sr.status != RunResult.Status.ERROR) sr.status = RunResult.Status.FAIL;
            if (!quiet && sr.status == RunResult.Status.PASS) sr.differences.add("WARN UI did not become quiet within " + owner.stepTimeoutMs + " ms");
        } catch (Throwable t) {
            sr.status = RunResult.Status.ERROR;
            sr.error = String.valueOf(t);
            finish(sr, t0);
        }
        return sr;
    }

    /** A refusal of the tool in an action that the player did not wait for any more (F-39). */
    private final AtomicReference<String> lateRefusal = new AtomicReference<String>();

    /** The least time limit of a snapshot: a large window can need longer than a short {@code stepTimeoutMs}. */
    static long snapshotLimitMs = 15_000;

    /** A WAIT step: the player waits, the application goes on. False when a stop request came. */
    private boolean pause(long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (true) {
            if (stopRequested()) return false;
            long left = end - System.currentTimeMillis();
            if (left <= 0) return true;
            Thread.sleep(Math.min(left, 100));
        }
    }

    /**
     * One action on the EDT. The player takes the exception of the action only while it waits for it. An action that
     * opened a modal dialog goes on after the player left; its exception then goes to the uncaught-exception handler,
     * as in the application without the tool, and becomes a hit of the step in work (F-39).
     */
    private final class ActionCall implements Runnable {
        private final Action action;
        private final String stepId;
        final CountDownLatch done = new CountDownLatch(1);
        private Throwable failure;
        private boolean left;

        ActionCall(Action action, String stepId) {
            this.action = action;
            this.stepId = stepId;
        }

        @Override
        public void run() {
            try {
                ActionExecutor.execute(action);
            } catch (Throwable t) {
                boolean late;
                synchronized (this) {
                    failure = t;
                    late = left;
                }
                if (!late) return;
                if (t instanceof ActionExecutor.Refused) {
                    // a refusal of the tool is no exception of the application: it gives ERROR to the step in work
                    lateRefusal.set("the action of step " + stepId + " failed after its modal dialog closed: " + t.getMessage());
                    return;
                }
                Thread edt = Thread.currentThread();
                edt.getUncaughtExceptionHandler().uncaughtException(edt, t);
            } finally {
                done.countDown();
            }
        }

        /** The player does not wait any more. Gives the exception of the action, or null when there is none yet. */
        synchronized Throwable leave() {
            left = true;
            return failure;
        }
    }

    private RunResult.StepResult hang(RunResult.StepResult sr, long t0, String why) {
        sr.status = RunResult.Status.HANG;
        sr.error = why;
        sr.threadDump = watchdog.threadDump() != null ? watchdog.threadDump() : EdtWatchdog.dumpThreads();
        finish(sr, t0);
        return sr;
    }

    private void finish(RunResult.StepResult sr, long t0) {
        obs.drain(); // a plain file line gets the time of reading: read before the end of the window
        long now = System.currentTimeMillis();
        sr.durationMs = now - t0;
        sr.logHits.addAll(obs.takeHits(lastEnd, now));
        lastEnd = now;
    }

    Path outDir() {
        return outDir;
    }
}
