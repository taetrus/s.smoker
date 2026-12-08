package smoker.agent;

import com.google.gson.JsonObject;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A job in the running application (WP-15, R-82, spec 7): the agent runs it on a new daemon thread and, at its end,
 * removes what it installed and goes idle again. The JVM stays. {@link #finish} holds the whole removal (spec 7.4).
 */
final class StayJob {

    /** The seam of {@link AgentState}: a play job or a recording. */
    static final AgentState.JobStarter STARTER = new AgentState.JobStarter() {
        @Override
        public void start(AgentConfig cfg) {
            if (cfg.mode == AgentConfig.Mode.PLAY) startPlay(cfg);
            else try {
                startRecord(cfg);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    };

    private StayJob() {}

    /**
     * Installs the observations, takes the job (state {@code JOB}) and starts the thread {@code smoker-main}, which
     * runs the session and then {@link #finish}. Returns at once. The log tailers start at the end of each file.
     */
    static void startPlay(final AgentConfig cfg) {
        final AtomicReference<Session> holder = new AtomicReference<Session>();
        final AtomicBoolean early = new AtomicBoolean(); // an abort before the session is published
        final Object token = AgentState.beginJobWithToken(new Runnable() {
            @Override
            public void run() {
                early.set(true);
                Session s = holder.get();
                if (s != null) s.abort();
            }
        });
        if (token == null) throw new IllegalStateException(AgentState.ERR_JOB);
        Observations obs = null;
        EdtWatchdog watchdog = null;
        Session session = null;
        try {
            obs = new Observations(cfg); // a bad regex throws here: the caller gets the refusal
            watchdog = new EdtWatchdog(cfg.edtHangMs);
            session = new Session(cfg, obs, watchdog, AppStopper.SYSTEM);
            holder.set(session);
            final Observations o = obs;
            final EdtWatchdog w = watchdog;
            final Session sn = session;
            final Thread previous = lastThread;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        joinPrevious(previous); // the end of an aborted job must not meet this install (spec 7.4)
                        SmokerAgent.OBS = o;
                        o.install(cfg);
                        if (early.get()) sn.abort();
                        w.start();
                        sn.run();
                    } catch (Throwable e) { // the JVM stays: no System.exit (spec 7.1)
                        System.err.println("[smoker] fatal: " + e);
                        e.printStackTrace();
                    } finally {
                        finish(cfg, o, w, sn, token);
                    }
                }
            }, "smoker-main");
            t.setDaemon(true);
            lastThread = t;
            t.start();
        } catch (Throwable e) { // no thread: the agent must not stay in JOB
            if (obs != null && watchdog != null && session != null) remove(obs, watchdog, session);
            AgentState.endJob(token);
            if (e instanceof RuntimeException) throw (RuntimeException) e;
            if (e instanceof Error) throw (Error) e;
            throw new IllegalStateException(e);
        }
        SmokerAgent.log("job started in the running application, scenario=" + cfg.scenarios.get(0));
    }

    private static final long EDT_PING_MS = 2000;

    /**
     * Starts a recording in the running application (spec 7.2, 8.3): the job thread waits for the main window, runs
     * the reset step, then gives the recorder to the control. The stop file ends the recording, not the JVM. A failed
     * reset ends it with {@code phase failed}.
     */
    static void startRecord(final AgentConfig cfg) throws Exception {
        Path file = cfg.scenarios.get(0);
        final Scenario sc;
        LinkedHashMap<String, Snapshot> g = new LinkedHashMap<String, Snapshot>();
        if (Files.exists(file)) {
            sc = ScenarioFiles.readScenario(file);
            g = ScenarioFiles.readGolden(file);
        } else {
            sc = new Scenario();
            sc.name = SmokerAgent.stripExt(file.getFileName().toString());
        }
        final LinkedHashMap<String, Snapshot> golden = g;
        final RecordJob job = new RecordJob();
        final Object token = AgentState.beginJobWithToken(job.abortAction());
        if (token == null) throw new IllegalStateException(AgentState.ERR_JOB);
        Observations obs = null;
        EdtWatchdog watchdog = null;
        try {
            obs = new Observations(cfg);
            watchdog = new EdtWatchdog(cfg.edtHangMs);
            final Observations o = obs;
            final EdtWatchdog w = watchdog;
            final Thread previous = lastThread;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    job.run(cfg, sc, golden, o, w, token, previous);
                }
            }, "smoker-main");
            t.setDaemon(true);
            lastThread = t;
            t.start();
        } catch (Throwable e) {
            if (obs != null && watchdog != null) remove(obs, watchdog, null);
            AgentState.endJob(token);
            if (e instanceof RuntimeException) throw (RuntimeException) e;
            if (e instanceof Error) throw (Error) e;
            throw new IllegalStateException(e);
        }
        SmokerAgent.log("recording started in the running application, scenario=" + file);
    }

    /** One recording job. */
    private static final class RecordJob {
        private final CountDownLatch ended = new CountDownLatch(1);
        private final AtomicReference<Player> player = new AtomicReference<Player>();
        private volatile boolean interrupted;
        private volatile RecorderControl control;

        Runnable abortAction() {
            return new Runnable() {
                @Override
                public void run() {
                    interrupted = true;
                    Player p = player.get();
                    if (p != null) p.abort();
                    RecorderControl c = control;
                    if (c != null) c.stopping();
                    ended.countDown();
                }
            };
        }

        void run(final AgentConfig cfg, Scenario sc, Map<String, Snapshot> golden, Observations obs,
                EdtWatchdog watchdog, Object token, Thread previous) {
            ControlEvents out = null;
            Recorder rec = null;
            try {
                joinPrevious(previous);
                SmokerAgent.OBS = obs;
                obs.install(cfg);
                if (interrupted) return;
                watchdog.start();
                out = new ControlEvents(cfg.controlDir.resolve("events.jsonl"));
                JsonObject hello = new JsonObject();
                hello.addProperty("t", "hello");
                hello.addProperty("protocol", 1);
                out.send(hello);
                final RecorderControl c = new RecorderControl(cfg.controlDir, out);
                control = c;
                c.phase("resetting", null);
                c.startReader(cfg.stopFile, new Runnable() {
                    @Override
                    public void run() {
                        interrupted = true;
                        SmokerAgent.log("stop request; the recording ends");
                        c.stopping();
                        ended.countDown();
                    }
                });
                String error = setup(cfg, sc, obs, watchdog);
                if (error != null) {
                    c.phase("failed", error);
                } else if (!interrupted) {
                    rec = new Recorder(cfg, sc, golden);
                    c.ready(rec);
                    ended.await();
                }
            } catch (Throwable e) { // the JVM stays
                System.err.println("[smoker] fatal: " + e);
                e.printStackTrace();
                RecorderControl c = control;
                if (c != null) c.phase("failed", String.valueOf(e));
            } finally {
                finishRecord(cfg, obs, watchdog, control, rec, out, token);
            }
        }

        /** @return null when the recorder can start (or a call ended the job), else the text of the error */
        private String setup(final AgentConfig cfg, Scenario sc, Observations obs, EdtWatchdog watchdog) {
            boolean shown = Player.waitForMainWindow(sc.startupTimeoutMs, new java.util.function.BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                    return interrupted || Player.stopRequested(cfg);
                }
            });
            if (!shown) return interrupted || Player.stopRequested(cfg) ? null : Session.NO_WINDOW;
            Conditions.applyWindowSizeForJob(cfg);
            Scenario reset = null;
            if (cfg.resetScenario != null) {
                try {
                    reset = ScenarioFiles.readScenario(cfg.resetScenario);
                } catch (Exception e) {
                    return "reset: reset scenario " + cfg.resetScenario + ": " + e;
                }
            }
            String error = Player.runResetOnly(cfg, reset, obs, watchdog, player);
            Locators.useWindowKeys(new WindowKeys(sc.windowKeys));
            AutoNames.enable(sc.autoNames);
            return error;
        }
    }

    /** The removal of a recording (spec 7.4). It never waits for the EDT longer than {@link #EDT_PING_MS}. */
    private static void finishRecord(AgentConfig cfg, Observations obs, EdtWatchdog watchdog, RecorderControl control,
            Recorder rec, ControlEvents out, Object token) {
        if (control != null) {
            try {
                control.close(); // the reader thread ends; the parts that need the EDT are posted to it
            } catch (Throwable e) {
                report("control", e);
            }
        }
        if (rec != null) {
            try {
                rec.close();
            } catch (Throwable e) {
                report("recorder", e);
            }
        }
        remove(obs, watchdog, null);
        if (out != null) {
            try {
                out.close(); // writes the last events
            } catch (Throwable e) {
                report("events", e);
            }
        }
        try {
            Quiescence.edtResponds(EDT_PING_MS); // the posted steps ran, or the EDT is busy: go on
        } catch (Throwable e) {
            report("EDT ping", e);
        }
        markEnd(cfg, token);
    }

    /** The thread of the last job. A new job waits for it, so two jobs never install and remove at once. */
    private static volatile Thread lastThread;

    private static void joinPrevious(Thread previous) {
        if (previous == null || previous == Thread.currentThread()) return;
        try {
            previous.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * The end of a job (spec 7.4): the removal, then the state {@code IDLE}, then {@code endFile}. Each step has its
     * own {@code try}. The steps of a play job need no EDT, so a busy EDT does not delay the end. A job that a call
     * ended earlier does not touch the next job: the state changes only for its own {@code token}, and the static
     * fields clear only while they still hold its observations.
     */
    static void finish(AgentConfig cfg, Observations obs, EdtWatchdog watchdog, Session session, Object token) {
        remove(obs, watchdog, session);
        markEnd(cfg, token);
    }

    /** The state {@code IDLE} for the job of {@code token}, then {@code endFile}. */
    private static void markEnd(AgentConfig cfg, Object token) {
        AgentState.endJob(token); // before endFile: a caller that sees the file finds the agent idle
        if (cfg.endFile == null) return;
        try {
            Path parent = cfg.endFile.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.write(cfg.endFile, new byte[0]);
        } catch (Exception e) {
            System.err.println("[smoker] cannot make the end file " + cfg.endFile + ": " + e);
        }
    }

    /** Tailers and watchdog, the observations, the shutdown hook, the static fields. */
    private static void remove(Observations obs, EdtWatchdog watchdog, Session session) {
        try {
            obs.stop();
        } catch (Throwable e) {
            report("tailers", e);
        }
        try {
            watchdog.shutdown();
        } catch (Throwable e) {
            report("watchdog", e);
        }
        try {
            obs.uninstall();
        } catch (Throwable e) {
            report("observations", e);
        }
        try {
            if (session != null) session.removeHook();
        } catch (Throwable e) {
            report("shutdown hook", e);
        }
        try {
            if (SmokerAgent.OBS == obs) SmokerAgent.clearStatics(); // else a new job owns them
        } catch (Throwable e) {
            report("static fields", e);
        }
    }

    private static void report(String what, Throwable e) {
        System.err.println("[smoker] removal of the " + what + " failed: " + e);
    }
}
