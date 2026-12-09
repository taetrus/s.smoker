package smoker.cli;

import smoker.core.proc.Processes;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * The commands around a suite: {@code before}, {@code reset} and {@code after}, and the background processes of
 * {@code before} (WP-05, R-37; WP-13, R-63). {@code run --suite}, {@code run --session} and {@code record --session}
 * use the same rules and the same texts. A command writes its output to {@code before-<n>.log}, {@code after-<n>.log}
 * or {@code <prefix>-<n>.log} in the log folder.
 */
final class SuiteCommands {

    private static final long BACKGROUND_WAIT_MS = 5000;

    private final SuiteFile suite;
    private final Path logDir;
    /** The lock of the caller: it guards the stop of the caller and the start of a background process. */
    private final Object lock;
    private final List<Process> background = Collections.synchronizedList(new ArrayList<Process>());
    private final List<String> errors = Collections.synchronizedList(new ArrayList<String>());

    SuiteCommands(SuiteFile suite, Path logDir, Object lock) {
        this.suite = suite;
        this.logDir = logDir;
        this.lock = lock;
    }

    /** Prints the T-2 lines for the command (a warning only, the command starts) and the line {@code $ <command>}. */
    private static void dollar(String field, SuiteFile.Command c) {
        for (String line : CodePage.commandWarnings(field, c.command)) System.out.println(line);
        System.out.println("   $ " + c.command);
    }

    /** The background processes that {@link #before} started. */
    List<Process> background() {
        return background;
    }

    /** The texts of the failures, in the order of their time. */
    List<String> errors() {
        return errors;
    }

    /**
     * Runs the {@code before} commands. False at the first failure. A stop request before a command ends the loop with
     * true: the caller looks at the stop request first. {@code stopping} is true when the caller was stopped (the CLI
     * ends); it is read inside {@code lock} before a background process starts.
     */
    boolean before(BooleanSupplier stopRequested, BooleanSupplier stopping) throws Exception {
        int n = 0;
        for (SuiteFile.Command c : suite.before) {
            if (stopRequested.getAsBoolean()) return true;
            n++;
            String where = "before[" + n + "]";
            Path log = logDir.resolve("before-" + n + ".log");
            dollar(where, c);
            if (!c.background) {
                if (stopping.getAsBoolean()) return fail(where + ": not started: the CLI was stopped");
                if (!runOne(c, log, where)) return false;
                continue;
            }
            Process p;
            try {
                synchronized (lock) {
                    if (stopping.getAsBoolean()) return fail(where + ": not started: the CLI was stopped");
                    p = Processes.start(Processes.split(c.command), suite.workDir, log);
                    background.add(p);
                }
            } catch (IOException e) {
                return fail(where + ": cannot start: " + e.getMessage());
            }
            if (c.readyPort != null && !SuiteRunner.waitForPort(c.readyPort, c.readyTimeoutS * 1000, p)) {
                return fail(where + ": port " + c.readyPort + " did not open (the process ended or " + c.readyTimeoutS + " s passed)");
            }
        }
        return true;
    }

    /** Runs the commands in sequence; stops at the first failure. Used for {@code reset}. */
    boolean runCommands(List<SuiteFile.Command> list, String logPrefix, BooleanSupplier stopRequested,
                        BooleanSupplier stopping) throws Exception {
        int n = 0;
        for (SuiteFile.Command c : list) {
            if (stopRequested.getAsBoolean()) return true;
            n++;
            if (stopping.getAsBoolean()) return fail(logPrefix + "[" + n + "]: not started: the CLI was stopped");
            dollar(logPrefix + "[" + n + "]", c);
            if (!runOne(c, logDir.resolve(logPrefix + "-" + n + ".log"), logPrefix + "[" + n + "]")) return false;
        }
        return true;
    }

    /** Runs each {@code after} command, also after the failure of one. */
    void after() {
        int n = 0;
        for (SuiteFile.Command c : suite.after) {
            n++;
            dollar("after[" + n + "]", c);
            try {
                runOne(c, logDir.resolve("after-" + n + ".log"), "after[" + n + "]");
            } catch (Exception e) {
                fail("after[" + n + "]: " + e);
            }
        }
    }

    /** Waits up to 5 s for the background processes, then stops each that lives. */
    void stopBackground(SuiteRunner.Stopper stopper) {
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
                    errors.add(m);
                }
            }
        }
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

    /** Prints and records a failure of a command or of the run. Always false. */
    boolean fail(String message) {
        System.err.println("suite: " + message);
        errors.add(message);
        return false;
    }
}
