package smoker.agent;

import com.google.gson.JsonObject;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;

import javax.swing.SwingUtilities;
import java.io.Closeable;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Entry point: {@code -javaagent:smoker-agent.jar=config=<file>} (R-04).
 * No bytecode instrumentation is performed; the agent only needs to be in the JVM early to install hooks.
 * Works unchanged inside an Equinox/Felix launch because Swing lives on the bootstrap classpath.
 */
public final class SmokerAgent {

    static volatile Observations OBS;
    private static volatile EdtWatchdog WATCHDOG;

    private SmokerAgent() {}

    public static void premain(String args, Instrumentation inst) {
        AgentConfig cfg;
        try {
            cfg = parseConfig(args);
        } catch (IllegalArgumentException e) {
            System.exit(2); // as the fatal path of start: the run cannot start
            return;
        }
        if (cfg.mode != AgentConfig.Mode.PLAY && cfg.mode != AgentConfig.Mode.RECORD) {
            AgentState.call(cfg, true); // a started application waits for a job (WP-15, spec 7.5)
            return;
        }
        Conditions.applyEarly(cfg); // before the application main: it sees the values from its first line (R-34)
        start(cfg);
    }

    /** Dynamic attach entry (Java 9+ needs {@code -Djdk.attach.allowAttachSelf} on the attaching side). */
    public static void agentmain(String args, Instrumentation inst) {
        AgentState.call(parseConfig(args), false); // a bad configuration: the attach call fails, the application continues
    }

    /** Parses the agent arguments. A bad argument gives one line {@code [smoker] fatal: <message>} on System.err. */
    static AgentConfig parseConfig(String args) {
        try {
            return AgentConfig.fromArgs(args);
        } catch (IllegalArgumentException e) {
            System.err.println("[smoker] fatal: " + e.getMessage());
            throw e;
        }
    }

    /**
     * Clears what a job leaves in static fields (R-85): the observations, the window keys, the automatic names and
     * their cache. A job in the running application calls it at its end.
     */
    static void clearStatics() {
        OBS = null;
        Locators.useWindowKeys(null);
        AutoNames.enable(false);
        AutoNames.clearCache();
    }

    static Observations observations() {
        return OBS;
    }

    static void log(String s) {
        System.out.println("[smoker] " + s);
    }

    private static void start(final AgentConfig cfg) {
        final Observations obs = new Observations(cfg);
        OBS = obs;
        obs.install(cfg);
        final EdtWatchdog watchdog = new EdtWatchdog(cfg.edtHangMs);
        WATCHDOG = watchdog;

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // The EDT may not exist yet when premain runs; touching Swing here starts it lazily.
                    watchdog.start();
                    if (cfg.mode == AgentConfig.Mode.RECORD) record(cfg);
                    else play(cfg, obs, watchdog);
                } catch (Throwable e) {
                    System.err.println("[smoker] fatal: " + e);
                    e.printStackTrace();
                    if (cfg.mode == AgentConfig.Mode.PLAY && cfg.exitWhenDone) System.exit(2);
                }
            }
        }, "smoker-main");
        t.setDaemon(true);
        t.start();
        log("agent started, mode=" + cfg.mode + ", scenario=" + cfg.scenarios.get(0));
    }

    private static void play(AgentConfig cfg, Observations obs, EdtWatchdog watchdog) {
        new Session(cfg, obs, watchdog, AppStopper.SYSTEM).run();
        if (!cfg.exitWhenDone) clearStatics(); // the JVM stays: the job leaves nothing in the static fields (R-85)
    }

    static Closeable record(final AgentConfig cfg) throws Exception {
        final Scenario sc;
        Path file = cfg.scenarios.get(0);
        LinkedHashMap<String, Snapshot> golden = new LinkedHashMap<String, Snapshot>();
        if (Files.exists(file)) {
            sc = ScenarioFiles.readScenario(file); // continue an existing scenario and keep its snapshots
            golden = ScenarioFiles.readGolden(file);
        } else {
            sc = new Scenario();
            sc.name = stripExt(file.getFileName().toString());
        }
        Locators.useWindowKeys(new WindowKeys(sc.windowKeys));
        AutoNames.enable(sc.autoNames);
        if (cfg.controlDir != null) {
            return recordWithControl(cfg, sc, golden, AppStopper.SYSTEM);
        }
        // show the toolbar once the app's first frame is up, so it floats above it
        long deadline = System.currentTimeMillis() + sc.startupTimeoutMs;
        while (System.currentTimeMillis() < deadline && !Player.mainWindowShown(1000)) Thread.sleep(200);
        Conditions.applyWindowSize(cfg); // a recording and its replays have the same window size (R-34)
        final Recorder rec = new Recorder(cfg, sc, golden);
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                new RecorderToolbar(rec).setVisible(true);
            }
        });
        return new Closeable() {
            @Override
            public void close() {
                rec.close();
            }
        };
    }

    /**
     * The recording that the web UI controls (WP-13, spec 7.1): no toolbar. The reader thread starts first, so a stop
     * file or a command is seen while the application still starts. The result closes the control; the agent itself
     * closes it after the stop.
     */
    static Closeable recordWithControl(final AgentConfig cfg, Scenario sc, Map<String, Snapshot> golden,
                                       final AppStopper.Exit exit) throws Exception {
        final ControlEvents out = new ControlEvents(cfg.controlDir.resolve("events.jsonl"));
        final RecorderControl control = new RecorderControl(cfg.controlDir, out);
        final AtomicBoolean stopped = new AtomicBoolean();
        final Recorder[] recorder = new Recorder[1];
        final Closeable handle = new Closeable() {
            @Override
            public void close() {
                control.close();
                Observations o = OBS;
                if (o != null) o.stop();          // R-85: the tailers and the watchdog end with the recording
                EdtWatchdog w = WATCHDOG;
                if (w != null) w.shutdown();
                Recorder r;
                synchronized (recorder) {
                    r = recorder[0];
                }
                if (r != null) r.close();
                out.close();
            }
        };
        JsonObject hello = new JsonObject();
        hello.addProperty("t", "hello");
        hello.addProperty("protocol", 1);
        out.send(hello);
        JsonObject starting = new JsonObject();
        starting.addProperty("t", "phase");
        starting.addProperty("phase", "starting");
        out.send(starting);
        control.startReader(cfg.stopFile, new Runnable() {
            @Override
            public void run() {
                stopped.set(true);
                log("stop request; stopping the application");
                control.stopping();
                out.close();   // writes 'stopping' before the application ends
                try {
                    new AppStopper(cfg.stopTimeoutMs, exit).stop(0, !Quiescence.edtResponds(1000));
                } finally {
                    control.close();
                }
            }
        });
        long deadline = System.currentTimeMillis() + sc.startupTimeoutMs;
        while (!stopped.get() && System.currentTimeMillis() < deadline && !Player.mainWindowShown(1000)) Thread.sleep(200);
        if (stopped.get()) return handle;
        Conditions.applyWindowSize(cfg);
        Recorder rec = new Recorder(cfg, sc, golden);
        synchronized (recorder) {
            recorder[0] = rec;
        }
        control.ready(rec);
        return handle;
    }

    static String stripExt(String n) {
        int i = n.lastIndexOf('.');
        return i > 0 ? n.substring(0, i) : n;
    }
}
