package smoker.agent;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A job in the running application (WP-15, R-82, spec 7): the agent runs it on a new daemon thread and, at its end,
 * removes what it installed and goes idle again. The JVM stays. {@link #finish} holds the whole removal (spec 7.4).
 */
final class StayJob {

    /** The seam of {@link AgentState}: a play job. Task 4 adds the recording. */
    static final AgentState.JobStarter STARTER = new AgentState.JobStarter() {
        @Override
        public void start(AgentConfig cfg) {
            if (cfg.mode == AgentConfig.Mode.PLAY) startPlay(cfg);
            else throw new IllegalStateException("a recording in the running application is not available");
        }
    };

    private StayJob() {}

    /**
     * Installs the observations, takes the job (state {@code JOB}) and starts the thread {@code smoker-main}, which
     * runs the session and then {@link #finish}. Returns at once. The log tailers start at the end of each file.
     */
    static void startPlay(final AgentConfig cfg) {
        final Session[] holder = new Session[1];
        final Object token = AgentState.beginJobWithToken(new Runnable() {
            @Override
            public void run() {
                Session s = holder[0];
                if (s != null) s.abort();
            }
        });
        if (token == null) throw new IllegalStateException(AgentState.ERR_JOB);
        final Observations obs = new Observations(cfg);
        final EdtWatchdog watchdog = new EdtWatchdog(cfg.edtHangMs);
        final Session session = new Session(cfg, obs, watchdog, AppStopper.SYSTEM);
        holder[0] = session;
        try {
            SmokerAgent.OBS = obs;
            obs.install(cfg);
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        watchdog.start();
                        session.run();
                    } catch (Throwable e) { // the JVM stays: no System.exit (spec 7.1)
                        System.err.println("[smoker] fatal: " + e);
                        e.printStackTrace();
                    } finally {
                        finish(cfg, obs, watchdog, session, token);
                    }
                }
            }, "smoker-main");
            t.setDaemon(true);
            t.start();
        } catch (RuntimeException | Error e) { // no thread, no answer of success: the agent must not stay in JOB
            remove(obs, watchdog, session);
            AgentState.endJob(token);
            throw e;
        }
        SmokerAgent.log("job started in the running application, scenario=" + cfg.scenarios.get(0));
    }

    /**
     * The end of a job (spec 7.4): the removal, then the state {@code IDLE}, then {@code endFile}. Each step has its
     * own {@code try}. The steps of a play job need no EDT, so a busy EDT does not delay the end. A job that a call
     * ended earlier does not touch the next job: the state changes only for its own {@code token}, and the static
     * fields clear only while they still hold its observations.
     */
    static void finish(AgentConfig cfg, Observations obs, EdtWatchdog watchdog, Session session, Object token) {
        remove(obs, watchdog, session);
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
            session.removeHook();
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
