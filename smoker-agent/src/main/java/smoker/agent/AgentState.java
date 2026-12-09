package smoker.agent;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.Callable;

/**
 * The state of the agent in a running application (WP-15, R-80, spec 6.3 and 6.4): {@code NONE}, {@code IDLE}
 * (holds the application lock), {@code JOB}. {@link #call} runs on the attach thread or on the premain thread. It
 * writes the answer and returns at once. It never waits for the EDT and loads no AWT class in the modes
 * {@code idle}, {@code leave} and {@code stop}.
 */
final class AgentState {

    enum State { NONE, IDLE, JOB }

    /** Starts a job in the running application (Tasks 3 and 4 set it). */
    interface JobStarter {
        /** Calls {@link #beginJob} itself. */
        void start(AgentConfig cfg) throws Exception;
    }

    static final String ERR_JOB = "a job is in progress";
    static final String ERR_NOT_CONNECTED = "the agent is not connected";
    static final String ERR_VERSION =
            "the application has another version of the agent. End the application and start it again.";
    static final String ERR_NO_SWING = "the process has no Swing event thread";
    static final String ERR_NO_STAY = "a job without stay cannot come through an attach call";

    private static final Object LOCK = new Object();
    private static State state = State.NONE;
    private static String agentId;
    private static FileChannel channel;
    private static FileLock fileLock;
    /** The lock file that this agent holds, or null. */
    private static Path heldPath;
    private static Runnable abort;
    private static Object jobToken;

    /** A test replaces the look for a Swing thread. */
    static volatile Callable<Boolean> swingThreadTest;
    /** A test replaces the end of the JVM. */
    static volatile AppStopper.Exit exit;
    /** A test replaces the job code. Null: {@link StayJob#STARTER}, loaded when a job call comes. */
    static volatile JobStarter jobStarter;

    private AgentState() {}

    static State state() {
        synchronized (LOCK) {
            return state;
        }
    }

    /** Moves {@code IDLE} to {@code JOB} and keeps the action that ends the job at a {@code leave} or {@code stop}. */
    static boolean beginJob(Runnable abortAction) {
        return beginJobWithToken(abortAction) != null;
    }

    /** As {@link #beginJob}. Gives the token of the job, or null. {@link #endJob(Object)} needs it. */
    static Object beginJobWithToken(Runnable abortAction) {
        synchronized (LOCK) {
            if (state != State.IDLE) return null;
            state = State.JOB;
            abort = abortAction;
            jobToken = new Object();
            return jobToken;
        }
    }

    /** Moves {@code JOB} to {@code IDLE} only when {@code token} is the job in work: a late end of an old job does nothing. */
    static void endJob(Object token) {
        synchronized (LOCK) {
            if (token != null && token == jobToken) endJob();
        }
    }

    /** Moves {@code JOB} to {@code IDLE}. After a {@code leave} the state is {@code NONE} and nothing changes. */
    static void endJob() {
        synchronized (LOCK) {
            if (state == State.JOB) {
                state = State.IDLE;
                abort = null;
                jobToken = null;
            }
        }
    }

    /** True when a thread named {@code AWT-EventQueue...} lives. Names no AWT class. */
    static boolean hasSwingThread() {
        Callable<Boolean> test = swingThreadTest;
        if (test != null) {
            try {
                return test.call().booleanValue();
            } catch (Exception e) {
                return false;
            }
        }
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.getName().startsWith("AWT-EventQueue")) return true;
        }
        return false;
    }

    static void resetForTest() {
        synchronized (LOCK) {
            releaseLock();
            state = State.NONE;
            agentId = null;
            abort = null;
            jobToken = null;
        }
        swingThreadTest = null;
        exit = null;
        jobStarter = null;
    }

    /** Takes one call and writes the answer to {@code cfg.ack}. */
    static void call(AgentConfig cfg, boolean fromPremain) {
        boolean stop = false;
        Runnable abortAction = null;
        synchronized (LOCK) {
            try {
                switch (cfg.mode) {
                    case LEAVE:
                        abortAction = takeAbort();
                        break;
                    case STOP:
                        if (state == State.NONE) {
                            refuse(cfg, ERR_NOT_CONNECTED);
                            return;
                        }
                        abortAction = takeAbort();
                        stop = true;
                        break;
                    default:
                        if (!checkId(cfg)) return;
                        if (cfg.mode == AgentConfig.Mode.IDLE) {
                            idle(cfg, fromPremain);
                            return;
                        }
                        job(cfg);
                        return;
                }
            } catch (RuntimeException e) {
                refuse(cfg, String.valueOf(e.getMessage() == null ? e : e.getMessage()));
                return;
            }
        }
        // leave and stop: the abort action runs outside the lock; the lock is free for the caller afterwards.
        if (abortAction != null) {
            try {
                abortAction.run();
            } catch (RuntimeException e) {
                System.err.println("[smoker] abort of the job failed: " + e);
            }
        }
        synchronized (LOCK) {
            if (cfg.mode == AgentConfig.Mode.LEAVE) {
                releaseLock();
                state = State.NONE;
            }
            Ack.write(cfg.ack, true, "idle", agentId, null);
        }
        if (stop) startStop(cfg);
    }

    /** Under the lock: the action of a job in work, or null. */
    private static Runnable takeAbort() {
        Runnable a = abort;
        abort = null;
        jobToken = null;
        if (state == State.JOB) state = State.IDLE;
        return a;
    }

    private static boolean checkId(AgentConfig cfg) {
        if (cfg.agentId == null) return true;
        if (agentId == null) {
            agentId = cfg.agentId;
            return true;
        }
        if (agentId.equals(cfg.agentId)) return true;
        refuse(cfg, ERR_VERSION);
        return false;
    }

    private static void refuse(AgentConfig cfg, String error) {
        Ack.write(cfg.ack, false, null, agentId, error);
    }

    private static void idle(AgentConfig cfg, boolean fromPremain) {
        if (state == State.JOB) {
            refuse(cfg, ERR_JOB);
            return;
        }
        if (state == State.IDLE) {
            if (cfg.appLock != null && heldPath != null && !sameFile(heldPath, cfg.appLock)) {
                // a connection of a second home would get a record with no held lock (final review M-8a)
                refuse(cfg, "the application lock is held for another lock file: " + heldPath);
                return;
            }
            Ack.write(cfg.ack, true, "idle", agentId, null);
            return;
        }
        if (!fromPremain && !hasSwingThread()) {
            refuse(cfg, ERR_NO_SWING);
            return;
        }
        if (fromPremain) Conditions.applyEarly(cfg); // before the application main (spec 7.5)
        String error = takeLock(cfg.appLock);
        if (error != null) {
            refuse(cfg, error);
            return;
        }
        state = State.IDLE;
        Ack.write(cfg.ack, true, "idle", agentId, null);
    }

    private static void job(AgentConfig cfg) {
        if (!cfg.stay) {
            refuse(cfg, ERR_NO_STAY);
            return;
        }
        if (state == State.NONE) {
            refuse(cfg, ERR_NOT_CONNECTED);
            return;
        }
        if (state == State.JOB) {
            refuse(cfg, ERR_JOB);
            return;
        }
        JobStarter starter = jobStarter;
        if (starter == null) starter = StayJob.STARTER;
        try {
            starter.start(cfg);
        } catch (Throwable e) { // also an Error: the caller must get an answer
            if (!(e instanceof Exception)) System.err.println("[smoker] the job did not start: " + e);
            refuse(cfg, String.valueOf(e.getMessage() == null ? e : e.getMessage()));
            return;
        }
        Ack.write(cfg.ack, true, "job", agentId, null);
    }

    private static boolean sameFile(Path a, Path b) {
        try {
            return Files.isSameFile(a, b);
        } catch (IOException | RuntimeException e) {
            return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
        }
    }

    /** Tries for the lock this many times, {@link #LOCK_RETRY_MS} apart: a test of the lock by another process holds it for an instant. */
    private static final int LOCK_TRIES = 3;
    private static final long LOCK_RETRY_MS = 100;

    /** Returns an error text, or null when the lock is taken. */
    private static String takeLock(Path file) {
        for (int i = 0; i < LOCK_TRIES; i++) {
            FileChannel ch = null;
            try {
                ch = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                FileLock l = ch.tryLock();
                if (l != null) {
                    channel = ch;
                    fileLock = l;
                    heldPath = file;
                    return null;
                }
            } catch (OverlappingFileLockException e) {
                // held in this JVM
            } catch (IOException e) {
                closeQuietly(ch);
                return "cannot take the application lock " + file + ": " + e.getMessage();
            }
            closeQuietly(ch);
            if (i + 1 < LOCK_TRIES) {
                try {
                    Thread.sleep(LOCK_RETRY_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        return "the application lock is held: " + file;
    }

    private static void releaseLock() {
        FileLock l = fileLock;
        FileChannel ch = channel;
        fileLock = null;
        channel = null;
        heldPath = null;
        try {
            if (l != null) l.release();
        } catch (IOException e) {
            // the close below frees the lock
        }
        closeQuietly(ch);
    }

    private static void closeQuietly(FileChannel ch) {
        if (ch == null) return;
        try {
            ch.close();
        } catch (IOException e) {
            // nothing to do
        }
    }

    /** The answer is written. A new daemon thread stops the application: the attach thread and the EDT do not wait. */
    private static void startStop(final AgentConfig cfg) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                SmokerAgent.log("stop request of a call; stopping the application");
                AppStopper.Exit e = exit; // AppStopper loads AWT classes: only this thread resolves it
                new AppStopper(cfg.stopTimeoutMs, e != null ? e : AppStopper.SYSTEM).stop(0, !Quiescence.edtResponds(1000));
            }
        }, "smoker-stop");
        t.setDaemon(true);
        t.start();
    }
}
