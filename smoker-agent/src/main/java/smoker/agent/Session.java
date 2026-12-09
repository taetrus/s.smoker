package smoker.agent;

import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Runs the launch list of the agent in one JVM (WP-05, F-03, R-36): one player for each scenario, one shutdown
 * hook, one stop at the end. The list ends at the first scenario that is not PASS or NO_GOLDEN, or when the CLI
 * stops. Runs on the thread of the caller.
 */
final class Session implements Runnable {

    /** The log text when the alive file is old (final review M-12): with {@code stay} the application stays. */
    static String cliStoppedText(boolean stay) {
        return stay ? "the CLI stopped; the job ends" : "the CLI stopped; stopping the application";
    }

    /** The CLI touches the alive file at least each 2 s (Task 7); a file older than this means the CLI stopped. */
    static final long ALIVE_MAX_AGE_MS = 10_000;

    static final String NO_WINDOW = "no main window shows";

    private static final String STOP_LOG = "stop request; stopping the application";

    private final AgentConfig cfg;
    private final Observations obs;
    private final EdtWatchdog watchdog;
    private final AppStopper.Exit exit;
    /** The player that runs now. The hook reads it. */
    private volatile Player current;
    /** The shutdown hook of the run. A job that keeps the JVM alive removes it at its end (R-85). */
    private volatile Thread hook;
    /** A {@code leave} or {@code stop} call ended the job (WP-15). */
    private volatile boolean aborted;

    Session(AgentConfig cfg, Observations obs, EdtWatchdog watchdog, AppStopper.Exit exit) {
        this.cfg = cfg;
        this.obs = obs;
        this.watchdog = watchdog;
        this.exit = exit;
    }

    /** Ends the job: the player in work and the list stop. The error of the scenario is {@link Player#ABORTED_ERROR}. */
    void abort() {
        aborted = true;
        Player p = current;
        if (p != null) p.abort();
    }

    /** @return false when the alive file is set and missing or older than 10 s */
    static boolean cliAlive(Path aliveFile, long nowMs) {
        if (aliveFile == null) return true;
        try {
            return nowMs - Files.getLastModifiedTime(aliveFile).toMillis() <= ALIVE_MAX_AGE_MS;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void run() {
        hook = new Thread(new Runnable() {
            @Override
            public void run() {
                Player p = current;
                if (p != null) p.onExit();
            }
        }, "smoker-exit");
        Runtime.getRuntime().addShutdownHook(hook);
        boolean bad = false;
        RunResult.Status last = null;
        long lastEnd = Long.MIN_VALUE;
        Scenario resetScenario = null;
        try {
            if (cfg.resetScenario != null && !cfg.scenarios.isEmpty()) {
                try {
                    resetScenario = ScenarioFiles.readScenario(cfg.resetScenario); // its golden is not read
                } catch (Exception e) {
                    Path first = cfg.scenarios.get(0);
                    String firstName = SmokerAgent.stripExt(first.getFileName().toString());
                    writeError(first, firstName, cfg.out.resolve(firstName), false,
                            new IllegalArgumentException("reset scenario " + cfg.resetScenario + ": " + e, e));
                    bad = true;
                    last = RunResult.Status.ERROR;
                }
            }
            for (int i = 0; !bad && i < cfg.scenarios.size(); i++) {
                if (aborted || Player.stopRequested(cfg)) { // also before the reset step of a scenario after another
                    SmokerAgent.log(STOP_LOG);
                    bad = true;
                    break;
                }
                if (i > 0 && !cliAlive(cfg.aliveFile, System.currentTimeMillis())) {
                    SmokerAgent.log(cliStoppedText(cfg.stay));
                    break;
                }
                Path file = cfg.scenarios.get(i);
                String name = SmokerAgent.stripExt(file.getFileName().toString());
                Path outDir = cfg.out.resolve(name);
                try {
                    Scenario sc;
                    Map<String, Snapshot> golden;
                    try {
                        sc = ScenarioFiles.readScenario(file);
                        golden = ScenarioFiles.readGolden(file);
                    } catch (Exception e) {
                        writeError(file, name, outDir, cfg.stay || i > 0, e);
                        bad = true;
                        last = RunResult.Status.ERROR;
                        break;
                    }
                    if (sc.name == null) sc.name = name;
                    Locators.useWindowKeys(new WindowKeys(sc.windowKeys));
                    AutoNames.enable(sc.autoNames);
                    Files.createDirectories(outDir);
                    if (cfg.stay && i == 0) { // a job in the running application: the main window is up (spec 7.2)
                        String why = waitForWindow(sc.startupTimeoutMs);
                        if (why != null) {
                            writeErrorText(file, name, outDir, true, why);
                            bad = true;
                            last = RunResult.Status.ERROR;
                            break;
                        }
                        Conditions.applyWindowSizeForJob(cfg);
                    }
                    Player player = new Player(cfg, file, sc, golden, obs, watchdog, outDir, cfg.stay || i > 0);
                    Player.First first = i == 0 && !cfg.stay ? Player.First.STARTUP : Player.First.RESET;
                    player.setResetScenario(resetScenario);
                    player.begin(first);
                    current = player;
                    if (aborted) player.abort();
                    last = player.play(first, lastEnd);
                    lastEnd = player.lastEnd();
                    if (player.stopped()) SmokerAgent.log(cfg.stay ? "stop request; the job ends" : STOP_LOG);
                } catch (Throwable t) {
                    System.err.println("[smoker] fatal: " + t);
                    t.printStackTrace();
                    writeError(file, name, outDir, cfg.stay || i > 0, t);
                    bad = true;
                    last = RunResult.Status.ERROR;
                    break;
                }
                if (last != RunResult.Status.PASS && last != RunResult.Status.NO_GOLDEN) bad = true;
                if (bad) break;
            }
        } finally {
            watchdog.shutdown();
            if (cfg.stay) {
                // the JVM stays: StayJob.finish removes the rest (spec 7.4)
            } else if (cfg.exitWhenDone) {
                obs.stop();
                new AppStopper(cfg.stopTimeoutMs, exit).stop(bad ? 1 : 0, last == RunResult.Status.HANG);
            } else {
                obs.uninstall();
                removeHook();
            }
        }
    }

    /** The hook of the run is not needed when the JVM stays. During the shutdown the call throws: ignore it. */
    void removeHook() {
        Thread h = hook;
        if (h == null) return;
        try {
            Runtime.getRuntime().removeShutdownHook(h);
        } catch (IllegalStateException e) {
            // the JVM shuts down: the hook runs, and there is nothing to remove
        }
    }

    /** The wait for the main window of a job. @return null when it shows, else the error text of the scenario */
    private String waitForWindow(long timeoutMs) {
        boolean shown = Player.waitForMainWindow(timeoutMs, new java.util.function.BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return aborted || Player.stopRequested(cfg);
            }
        });
        if (shown) return null;
        if (aborted) return Player.ABORTED_ERROR;
        return Player.stopRequested(cfg) ? Player.STOPPED_ERROR : NO_WINDOW;
    }

    /** For tests: the shutdown hook of the run. */
    Thread hook() {
        return hook;
    }

    /** A scenario that cannot be read or run gives a result with status ERROR in its folder. */
    static void writeError(Path file, String name, Path outDir, boolean shared, Throwable e) {
        writeErrorText(file, name, outDir, shared, String.valueOf(e));
    }

    /** As {@link #writeError}, with the text of the error. */
    static void writeErrorText(Path file, String name, Path outDir, boolean shared, String error) {
        RunResult r = new RunResult();
        r.scenarioName = name;
        r.scenarioFile = file.toString();
        r.startedAt = System.currentTimeMillis();
        r.finishedAt = r.startedAt;
        r.status = RunResult.Status.ERROR;
        r.error = error;
        r.sharedJvm = shared;
        SmokerAgent.log("scenario '" + name + "' ERROR: " + error);
        try {
            Files.createDirectories(outDir);
            Json.writeAtomic(outDir.resolve("run-result.json"), r);
        } catch (Exception io) {
            System.err.println("smoker: cannot write result: " + io);
        }
    }
}
