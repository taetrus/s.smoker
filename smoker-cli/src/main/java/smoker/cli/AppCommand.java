package smoker.cli;

import smoker.core.io.ConfigFile;
import smoker.core.proc.Processes;

import java.io.Closeable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * The command {@code app}: {@code start}, {@code connect}, {@code close}, {@code disconnect}, {@code restart} and {@code list}
 * (WP-15, R-80, R-81; spec 5.2 to 5.6). The application that
 * {@code app start} makes stays up between jobs. Its agent holds {@code <home>/app/app.lock}; the record is {@code <home>/app/app.json}.
 * Each sub-command except {@code list} holds the machine lock for its whole work.
 */
final class AppCommand {

    /** Time for the answer of {@code premain} (spec 5.3 step 5). */
    static long premainLimitMs = 60_000;
    /** Test seam: when 0 or more, the wait for the free lock after the stop call (instead of {@link #waitMs}). */
    static long stopWaitMs = -1;
    /** Time for the free lock after a force stop. */
    static long forceWaitMs = 5_000;

    static long callLimitMs = 10_000;
    /** Time that {@code app disconnect --pid} waits for the free lock after the answer of the agent (final review N-7). */
    static long leaveWaitMs = 2_000;
    static final long DEFAULT_STOP_TIMEOUT_MS = 10_000;
    /** Decision of the owner (2026-12-08): the wait after the stop call is at most 30 s, then the force stop. */
    static final long MAX_WAIT_MS = 30_000;
    private static final long POLL_MS = 250;
    private static final long STOP_PROCESS_MS = 10_000;
    private static final String LOG = "app-output.log";

    static final String NO_JDK = "app: this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)";

    private static final List<String> SUBS = Arrays.asList("start", "connect", "close", "disconnect", "restart", "list");

    private AppCommand() {}

    /** The time to wait for the free lock after the stop call: {@code 3 x stopTimeoutMs}, 30 s at most. */
    static long waitMs(long stopTimeoutMs) {
        if (stopWaitMs >= 0) return stopWaitMs;
        return Math.min(3 * stopTimeoutMs, MAX_WAIT_MS);
    }

    /**
     * The clean-up of an ended application (spec 5.6): the {@code after} commands of the suite of the record, with the build of the
     * record, and the stop of each background process whose start time matches. Each step is best effort. A null record (a damaged
     * {@code app.json}) has nothing to run; a connected application has nothing to run. The caller deletes {@code app.json}.
     */
    static final RunningApp.CleanUp CLEAN_UP = new RunningApp.CleanUp() {
        @Override
        public void run(Path home, RunningApp.Record r, PrintStream log) {
            if (r == null || "connected".equals(r.kind)) return;
            if (r.suite != null) {
                try {
                    SuiteFile suite = SuiteFile.read(Paths.get(r.suite), true);
                    if (suite.buildToken && r.build == null) {
                        log.println("app: clean-up: the suite has {build} and the record has no build: the after commands did not run");
                    } else {
                        if (r.build != null) suite.applyBuild(Paths.get(r.build));
                        Path dir = RunningApp.dir(home);
                        Files.createDirectories(dir);
                        new SuiteCommands(suite, dir, new Object()).after();
                    }
                } catch (Exception e) {
                    log.println("app: clean-up: the after commands did not run: " + text(e));
                }
            }
            if (r.background != null) {
                long deadline = System.nanoTime() + backgroundWaitMs * 1000000L; // one deadline for all, as stopBackground (N-2)
                for (RunningApp.Proc b : r.background) {
                    try {
                        waitForEnd(b, deadline);
                        ProcessIds.stopTreeIfSame(b.pid, b.started);
                    } catch (RuntimeException e) {
                        log.println("app: clean-up: cannot stop the process " + b.pid + ": " + text(e));
                    }
                }
            }
        }
    };

    /** Time that the clean-up gives a background process to end by itself, as {@code SuiteCommands.stopBackground} does (final review M-7). */
    static long backgroundWaitMs = 5_000;

    /** Waits until the process of the record ends (or is another process), at most until {@code end} ({@code System.nanoTime}). */
    private static void waitForEnd(RunningApp.Proc b, long end) {
        if (b.started == null) return;
        try {
            while (b.started.equals(ProcessIds.started(b.pid)) && System.nanoTime() - end < 0) Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The Java processes that {@code app connect} can take: the list without this process and without the tool. */
    static List<Attach.Vm> connectable(Attach.Attacher a) throws IOException {
        long own = ProcessIds.ownPid();
        List<Attach.Vm> out = new ArrayList<Attach.Vm>();
        for (Attach.Vm v : a.list()) {
            if (v.pid == own || v.name.startsWith("smoker.cli.Main") || v.name.contains("smoker-cli")) continue;
            out.add(v);
        }
        return out;
    }

    /**
     * @param attacher null when the Java of the tool has no module {@code jdk.attach}
     * @return the exit code: 0, 2, or {@link Main#EXIT_BUSY}
     */
    static int run(String sub, Map<String, String> o, Attach.Attacher attacher, PrintStream out, PrintStream err) throws Exception {
        if (!SUBS.contains(sub)) {
            err.println("app: unknown sub-command " + sub + " (start, connect, close, disconnect, restart, list)");
            return 2;
        }
        if (attacher == null) {
            err.println(NO_JDK);
            return 2;
        }
        List<String> allowed = "start".equals(sub) ? Arrays.asList("session", "agent", "build", "home")
                : "connect".equals(sub) ? Arrays.asList("session", "agent", "pid", "build", "home")
                : "list".equals(sub) ? Arrays.asList("home")
                : "disconnect".equals(sub) ? Arrays.asList("agent", "home", "pid") : Arrays.asList("agent", "home");
        for (String k : o.keySet()) {
            if (!allowed.contains(k)) {
                err.println("app: --" + k + " is not permitted with " + sub);
                return 2;
            }
        }
        List<String> required = "start".equals(sub) ? Arrays.asList("session", "agent")
                : "connect".equals(sub) ? Arrays.asList("session", "agent", "pid") : new ArrayList<String>();
        for (String k : required) {
            if (!o.containsKey(k)) {
                err.println("app: --" + k + " is missing");
                return 2;
            }
        }
        if ("disconnect".equals(sub) && o.containsKey("pid") && !o.containsKey("agent")) {
            err.println("app: --agent is missing");
            return 2;
        }
        Path home;
        try {
            home = MachineLock.home(o.get("home"));
        } catch (InvalidPathException e) {
            err.println("app: --home is not a path: " + o.get("home") + CodePage.questionMarkHint(o.get("home")));
            return 2;
        }
        if ("list".equals(sub)) return list(attacher, out, err);
        Path agent = null;
        if (o.containsKey("agent")) {
            try {
                agent = Paths.get(o.get("agent")).toAbsolutePath();
            } catch (InvalidPathException e) {
                err.println("app: --agent is not a path: " + o.get("agent") + CodePage.questionMarkHint(o.get("agent")));
                return 2;
            }
            if (!Files.isRegularFile(agent)) {
                err.println("app: --agent is not a file: " + agent);
                return 2;
            }
            String jarProblem = CodePage.agentJarProblem("app", agent);
            if (jarProblem != null) {
                err.println(jarProblem);
                return 2;
            }
        }
        if ("start".equals(sub)) return start(o, home, agent, attacher, out, err);
        if ("connect".equals(sub)) return connect(o, home, agent, attacher, out, err);
        if ("disconnect".equals(sub)) return disconnect(o, home, agent, attacher, out, err);
        if ("restart".equals(sub)) return restart(home, agent, attacher, out, err);
        return close(home, agent, attacher, out, err);
    }

    private static int list(Attach.Attacher attacher, PrintStream out, PrintStream err) {
        try {
            for (Attach.Vm v : connectable(attacher)) out.println(v.pid + " " + v.name);
            return 0;
        } catch (IOException e) {
            err.println("app: " + Main.reason(e));
            return 2;
        }
    }

    /** Takes the machine lock for {@code start} and {@code close}. Null when it failed; the exit code is in {@code code[0]}. */
    private static Closeable take(Path home, RunningApp.CleanUp cleanUp, MachineLock.Use use, Path session, PrintStream err, int[] code) throws IOException {
        try {
            return MachineLock.take(home, 0, null, err, use, session, cleanUp, "app");
        } catch (MachineLock.Busy e) {
            err.println("app: " + e.getMessage());
            if (e instanceof MachineLock.AppBusy && RunningApp.NO_RECORD.equals(((MachineLock.AppBusy) e).session)) err.println(RunningApp.HELD_TEXT);
            code[0] = Main.EXIT_BUSY;
        } catch (InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            err.println("app: cannot take the machine lock in " + home + ": " + Main.reason(e));
            code[0] = 2;
        }
        return null;
    }

    // ---- app start ------------------------------------------------------------------------------

    /** The session, its suite (with the build applied) and the build of a command that names a session. */
    private static final class Prepared {
        SessionFile session;
        SuiteFile suite;
        Path build;
    }

    /** Reads the session and the suite and resolves the build as {@code run --session} does. Null when it failed (the text is printed). */
    private static Prepared prepare(Path sessionFolder, String buildOption, PrintStream err) throws IOException {
        Prepared p = new Prepared();
        try {
            p.session = SessionFile.read(sessionFolder);
            p.suite = SuiteFile.read(p.session.suite, true);
        } catch (IllegalArgumentException e) {
            err.println("app: " + e.getMessage());
            return null;
        }
        try {
            p.build = SessionBuild.resolve("app", p.suite, p.session, buildOption);
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage()); // the text has its prefix
            return null;
        }
        if (p.build != null) p.suite.applyBuild(p.build);
        return p;
    }

    private static int start(Map<String, String> o, Path home, Path agent, Attach.Attacher attacher, PrintStream out, PrintStream err)
            throws Exception {
        Prepared p = prepare(Paths.get(o.get("session")), o.get("build"), err);
        if (p == null) return 2;
        int[] code = new int[1];
        Closeable machine = take(home, CLEAN_UP, MachineLock.Use.FRESH, p.session.folder, err, code);
        if (machine == null) return code[0];
        try {
            return startWithTheMachine(p.session, p.suite, p.build, home, agent, attacher, out, err);
        } finally {
            machine.close();
        }
    }

    private static int startWithTheMachine(SessionFile session, SuiteFile suite, Path build, Path home, Path agent,
            Attach.Attacher attacher, PrintStream out, PrintStream err) throws Exception {
        Path dir = RunningApp.dir(home);
        Files.createDirectories(dir);
        SuiteCommands cmds = new SuiteCommands(suite, dir, new Object());
        boolean ok;
        try {
            ok = cmds.before(() -> false, () -> false);
        } catch (Exception e) {
            ok = cmds.fail("before: " + text(e));
        }
        if (!ok) return failed(cmds, err, null);
        Path cfgFile = dir.resolve("agent.cfg");
        Path ack = dir.resolve("ack.json");
        LinkedHashMap<String, String> cfg = new LinkedHashMap<String, String>();
        cfg.put("mode", "idle");
        cfg.put("appLock", dir.resolve(RunningApp.LOCK).toAbsolutePath().toString());
        for (String k : new String[] {"locale", "timeZone", "lookAndFeel"}) {
            if (suite.agentConfig.containsKey(k)) cfg.put(k, suite.agentConfig.get(k));
        }
        cfg.put("ack", ack.toAbsolutePath().toString());
        Process p = null;
        try {
            cfg.put("agentId", AgentCall.agentId(agent));
            ConfigFile.write(cfgFile, cfg);
            Files.deleteIfExists(ack);
            p = Main.start(suite.app, agent, cfgFile, suite.workDir, dir.resolve(LOG), true);
        } catch (IOException e) {
            cmds.fail("cannot start the application: " + Main.reason(e));
            return failed(cmds, err, null);
        }
        final Process app = p;
        try {
            return afterTheStart(session, suite, build, home, agent, attacher, out, err, cmds, cfg, ack, app);
        } catch (RuntimeException e) {
            cmds.fail(text(e));
            return failed(cmds, err, app);
        }
    }

    private static int afterTheStart(SessionFile session, SuiteFile suite, Path build, Path home, Path agent, Attach.Attacher attacher,
            PrintStream out, PrintStream err, SuiteCommands cmds, LinkedHashMap<String, String> cfg, Path ack, final Process app)
            throws Exception {
        Path dir = RunningApp.dir(home);
        AgentCall.Answer answer;
        try {
            answer = AgentCall.await(ack, premainLimitMs, () -> !app.isAlive());
        } catch (AgentCall.Failed e) {
            cmds.fail(e.getMessage());
            return failed(cmds, err, app);
        }
        String startedFirst = ProcessIds.started(answer.pid);
        long launcherPid = ProcessIds.pid(app);
        if (launcherPid > 0 && !ProcessIds.selfOrDescendant(launcherPid, answer.pid)) {
            // an answer of another process must not put a foreign pid in the record (final review I-1)
            // the process that answered holds the lock and has no record: tell its agent to leave (final review N-3)
            // only a process of the list gets the call: the pid is the content of a file (final review N-9)
            boolean left = false;
            try {
                for (Attach.Vm v : connectable(attacher)) if (v.pid == answer.pid) left = leave(attacher, answer.pid, agent, dir);
            } catch (IOException | RuntimeException e) {
                // no list: no call
            }
            cmds.fail("the agent answered for the process " + answer.pid + ", which is not the application that was started; "
                    + leaveText(left, "the agent of the process " + answer.pid));
            return failed(cmds, err, app);
        }
        RunningApp.Record r = new RunningApp.Record();
        r.schemaVersion = 1;
        r.kind = "started";
        r.session = realPath(session.folder);
        r.pid = answer.pid;
        r.pidStarted = sameStart(startedFirst, ProcessIds.started(answer.pid));
        r.launcher = proc(ProcessIds.pid(app));
        r.since = Instant.now().toString();
        r.name = nameOf(attacher, answer.pid);
        r.java = answer.java;
        r.agentId = answer.agentId != null ? answer.agentId : cfg.get("agentId");
        r.agentJar = agent.toString();
        r.build = build == null ? null : build.toString();
        r.suite = session.suite.toString();
        r.background = new ArrayList<RunningApp.Proc>();
        for (Process b : new ArrayList<Process>(cmds.background())) r.background.add(proc(ProcessIds.pid(b)));
        try {
            RunningApp.write(home, r);
        } catch (IOException e) {
            cmds.fail("cannot write the record of the application: " + Main.reason(e));
            return failed(cmds, err, app);
        }
        out.println("app: started, pid " + answer.pid + " (" + dir.resolve(LOG) + ")");
        return 0;
    }

    /** Stops the process tree of the application when given, runs {@code after}, stops the background processes. Always 2. */
    private static int failed(SuiteCommands cmds, PrintStream err, Process app) {
        if (app != null) {
            Processes.stopTree(app);
            try {
                app.waitFor(STOP_PROCESS_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        cmds.after();
        cmds.stopBackground(STOPPER);
        List<String> errors = cmds.errors();
        err.println("app: the application did not start" + (errors.isEmpty() ? "" : ": " + errors.get(0)));
        return 2;
    }

    private static final SuiteRunner.Stopper STOPPER = new SuiteRunner.Stopper() {
        @Override
        public boolean stopTree(Process p) {
            return Processes.stopTree(p);
        }
    };

    /**
     * The start time for {@code pidStarted}: only when two reads agree. A process that ended between them and an id that names a new
     * process would give the start time of that other process (final review N-5). Null: no force stop of {@code pid} later.
     */
    private static String sameStart(String first, String second) {
        return first != null && first.equals(second) ? first : null;
    }

    private static RunningApp.Proc proc(long pid) {
        RunningApp.Proc p = new RunningApp.Proc();
        p.pid = pid;
        p.started = pid > 0 ? ProcessIds.started(pid) : null;
        return p;
    }

    private static String nameOf(Attach.Attacher a, long pid) {
        try {
            for (Attach.Vm v : a.list()) if (v.pid == pid) return v.name;
        } catch (IOException | RuntimeException e) {
            // the name is for the display only
        }
        return null;
    }

    private static String realPath(Path folder) {
        try {
            return folder.toRealPath().toString();
        } catch (IOException e) {
            return folder.toAbsolutePath().normalize().toString();
        }
    }

    // ---- app connect ----------------------------------------------------------------------------

    private static int connect(Map<String, String> o, Path home, Path agent, Attach.Attacher attacher, PrintStream out, PrintStream err)
            throws Exception {
        long pid;
        try {
            pid = Long.parseLong(o.get("pid"));
        } catch (NumberFormatException e) {
            err.println("app: --pid is not a number: " + o.get("pid"));
            return 2;
        }
        Prepared p = prepare(Paths.get(o.get("session")), o.get("build"), err);
        if (p == null) return 2;
        int[] code = new int[1];
        Closeable machine = take(home, CLEAN_UP, MachineLock.Use.FRESH, p.session.folder, err, code);
        if (machine == null) return code[0];
        try {
            return connectWithTheMachine(p, pid, home, agent, attacher, out, err);
        } finally {
            machine.close();
        }
    }

    private static int connectWithTheMachine(Prepared p, long pid, Path home, Path agent, Attach.Attacher attacher, PrintStream out,
            PrintStream err) throws Exception {
        String name = null;
        boolean listed = false;
        try {
            for (Attach.Vm v : connectable(attacher)) {
                if (v.pid == pid) {
                    listed = true;
                    name = v.name;
                }
            }
        } catch (IOException e) {
            err.println("app: " + Main.reason(e));
            return 2;
        }
        if (!listed) {
            err.println("app: no Java process " + pid + " of this user");
            return 2;
        }
        Path dir = RunningApp.dir(home);
        String startedFirst = ProcessIds.started(pid);
        AgentCall.Answer answer;
        try {
            Properties props = attacher.properties(pid);
            if ("true".equals(props.getProperty("java.awt.headless"))) {
                err.println("app: the process " + pid + " is headless");
                return 2;
            }
            LinkedHashMap<String, String> cfg = new LinkedHashMap<String, String>();
            cfg.put("mode", "idle");
            cfg.put("appLock", dir.resolve(RunningApp.LOCK).toAbsolutePath().toString());
            answer = AgentCall.call(attacher, pid, agent, dir.resolve("agent.cfg"), cfg, dir.resolve("ack.json"), callLimitMs);
        } catch (IOException | RuntimeException e) {
            err.println("app: " + reasonOf(e));
            return 2;
        }
        if (answer.pid > 0 && answer.pid != pid) {
            err.println("app: the agent answered for the process " + answer.pid + ", not for the process " + pid);
            err.println("app: " + leaveText(leave(attacher, pid, agent, dir), "the agent of the process " + pid));
            return 2;
        }
        RunningApp.Record r = new RunningApp.Record();
        r.schemaVersion = 1;
        r.kind = "connected";
        r.session = realPath(p.session.folder);
        r.pid = pid;
        r.pidStarted = sameStart(startedFirst, ProcessIds.started(pid));
        r.since = Instant.now().toString();
        r.name = name;
        r.java = answer.java;
        r.agentId = answer.agentId;
        r.agentJar = agent.toString();
        r.build = p.build == null ? null : p.build.toString();
        try {
            RunningApp.write(home, r);
        } catch (IOException e) {
            err.println("app: cannot write the record of the application: " + Main.reason(e) + "; "
                    + leaveText(leave(attacher, pid, agent, dir), "the agent"));
            return 2;
        }
        out.println("app: connected, pid " + r.pid);
        return 0;
    }

    private static String reasonOf(Exception e) {
        return e instanceof IOException ? Main.reason((IOException) e) : text(e);
    }

    // ---- app disconnect -------------------------------------------------------------------------

    /** The call {@code leave} to the agent in {@code pid}: true when the agent answered ok. Never throws (the callers are on an error path). */
    private static boolean leave(Attach.Attacher attacher, long pid, Path agent, Path dir) {
        LinkedHashMap<String, String> cfg = new LinkedHashMap<String, String>();
        cfg.put("mode", "leave");
        try {
            AgentCall.call(attacher, pid, agent, dir.resolve("agent.cfg"), cfg, dir.resolve("ack.json"), callLimitMs);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** The result of a {@link #leave} for a text; {@code who} is for example {@code the agent of the process 12}. */
    private static String leaveText(boolean left, String who) {
        return left ? who + " left the application" : who + " did not answer to leave; it keeps the lock until that process ends";
    }

    /**
     * {@code app disconnect --pid <n>} for the state {@code HELD_NO_RECORD}: the agent in the process leaves. The tool stops no process.
     * The process must be in the list of {@code app connect}.
     */
    private static int disconnectHeld(Map<String, String> o, Path home, Path agent, Attach.Attacher attacher, PrintStream out, PrintStream err)
            throws IOException {
        long pid;
        try {
            pid = Long.parseLong(o.get("pid"));
        } catch (NumberFormatException e) {
            err.println("app: --pid is not a number: " + o.get("pid"));
            return 2;
        }
        boolean listed = false;
        try {
            for (Attach.Vm v : connectable(attacher)) if (v.pid == pid) listed = true;
        } catch (IOException e) {
            err.println("app: " + Main.reason(e));
            return 2;
        }
        if (!listed) {
            err.println("app: no Java process " + pid + " of this user");
            return 2;
        }
        Path dir = RunningApp.dir(home);
        Files.createDirectories(dir);
        LinkedHashMap<String, String> cfg = new LinkedHashMap<String, String>();
        cfg.put("mode", "leave");
        try {
            AgentCall.Answer answer = AgentCall.call(attacher, pid, agent, dir.resolve("agent.cfg"), cfg, dir.resolve("ack.json"), callLimitMs);
            if (answer.pid > 0 && answer.pid != pid) {
                err.println("app: the agent answered for the process " + answer.pid + ", not for the process " + pid);
                return 2;
            }
        } catch (IOException | RuntimeException e) {
            err.println("app: " + reasonOf(e));
            return 2;
        }
        // The agent answers ok also when it holds no lock (a JVM that never had the agent): the lock must go (final review N-7).
        if (!waitForFreeLock(home, leaveWaitMs)) {
            err.println("app: the process " + pid + " does not hold the application lock; the lock is still held");
            return 2;
        }
        out.println("app: disconnected");
        return 0;
    }

    private static int disconnect(Map<String, String> o, Path home, Path agentGiven, Attach.Attacher attacher, PrintStream out, PrintStream err)
            throws Exception {
        int[] code = new int[1];
        Closeable machine = take(home, CLEAN_UP, MachineLock.Use.CONTROL, null, err, code);
        if (machine == null) return code[0];
        try {
            RunningApp.State state = RunningApp.state(home);
            if (o.containsKey("pid")) {
                if (state != RunningApp.State.HELD_NO_RECORD) {
                    err.println("app: --pid is only for an application that has no record");
                    return 2;
                }
                return disconnectHeld(o, home, agentGiven, attacher, out, err);
            }
            RunningApp.Record r = recordToEnd(home, out, err);
            if (r == null) return RunningApp.state(home) == RunningApp.State.NONE ? 0 : 2;
            if ("started".equals(r.kind)) {
                err.println("app: the tool started the application. Use app close.");
                return 2;
            }
            boolean answered = true;
            if (RunningApp.alive(home)) {
                Path agent = agentOf(agentGiven, r, err);
                if (agent == null) return 2;
                Path dir = RunningApp.dir(home);
                LinkedHashMap<String, String> cfg = new LinkedHashMap<String, String>();
                cfg.put("mode", "leave");
                try {
                    AgentCall.call(attacher, r.pid, agent, dir.resolve("agent.cfg"), cfg, dir.resolve("ack.json"), callLimitMs);
                } catch (IOException | RuntimeException e) {
                    answered = false;
                }
            }
            if (!answered) {
                // owner decision N-10: the lock is still held, so the record stays (state RUNNING); a released lock is ENDED and cleaned up
                if (RunningApp.alive(home)) {
                    err.println("app: the agent did not answer; the application keeps the lock and the record stays."
                            + " End the application, or run app disconnect again.");
                    return 2;
                }
                RunningApp.delete(home);
                err.println("app: the agent did not answer; the application keeps the lock until it ends");
                return 2;
            }
            RunningApp.delete(home);
            out.println("app: disconnected");
            return 0;
        } finally {
            machine.close();
        }
    }

    /**
     * The record for a command that ends the application. Null, with the text printed, when there is no record ({@code State.NONE}) or it
     * is damaged.
     */
    private static RunningApp.Record recordToEnd(Path home, PrintStream out, PrintStream err) {
        if (RunningApp.state(home) == RunningApp.State.NONE) {
            out.println("app: no running application");
            return null;
        }
        if (RunningApp.state(home) == RunningApp.State.HELD_NO_RECORD) {
            err.println(RunningApp.HELD_TEXT);
            return null;
        }
        RunningApp.Record r = RunningApp.read(home);
        if (r == null) {
            err.println("app: the record " + RunningApp.dir(home).resolve(RunningApp.FILE) + " is damaged: end the application and delete the file");
        }
        return r;
    }

    // ---- app restart ----------------------------------------------------------------------------

    private static int restart(Path home, Path agentGiven, Attach.Attacher attacher, PrintStream out, PrintStream err) throws Exception {
        int[] code = new int[1];
        // the lock rule cleans up an ended application before the command looks: keep its record (spec 5.5, final review M-3)
        final RunningApp.Record[] ended = new RunningApp.Record[1];
        RunningApp.CleanUp keep = new RunningApp.CleanUp() {
            @Override
            public void run(Path h, RunningApp.Record r, PrintStream log) {
                ended[0] = r;
                CLEAN_UP.run(h, r, log);
            }
        };
        Closeable machine = take(home, keep, MachineLock.Use.CONTROL, null, err, code);
        if (machine == null) return code[0];
        try {
            boolean hadEnded = false;
            RunningApp.Record r;
            if (RunningApp.state(home) == RunningApp.State.NONE) {
                r = ended[0];
                if (r == null) {
                    err.println("app: no running application to restart");
                    return 2;
                }
                hadEnded = true;
                out.println("app: restart: the application had ended");
            } else {
                r = recordToEnd(home, out, err);
                if (r == null) return 2;
            }
            Path agent = agentOf(agentGiven, r, err);
            if (agent == null) return 2;
            if (r.session == null) {
                err.println("app: the record has no session");
                return 2;
            }
            // read the session before the stop: a session that cannot start the application must not end it
            Prepared p = prepare(Paths.get(r.session), r.build, err);
            if (p == null) return 2;
            if (!hadEnded) {
                int stopped = stop(home, r, agent, attacher, err);
                if (stopped != 0) return stopped;
                cleanUpAndDelete(home, r, out);
            }
            return startWithTheMachine(p.session, p.suite, p.build, home, agent, attacher, out, err);
        } finally {
            machine.close();
        }
    }

    // ---- app close ------------------------------------------------------------------------------

    private static int close(Path home, Path agent, Attach.Attacher attacher, PrintStream out, PrintStream err) throws Exception {
        int[] code = new int[1];
        Closeable machine = take(home, CLEAN_UP, MachineLock.Use.CONTROL, null, err, code);
        if (machine == null) return code[0];
        try {
            RunningApp.Record r = recordToEnd(home, out, err);
            if (r == null) return RunningApp.state(home) == RunningApp.State.NONE ? 0 : 2;
            if ("connected".equals(r.kind)) {
                err.println("app: the application is connected. Use app disconnect.");
                return 2;
            }
            return closeStarted(home, r, agent, attacher, out, err);
        } finally {
            machine.close();
        }
    }

    private static int closeStarted(Path home, RunningApp.Record r, Path agent, Attach.Attacher attacher, PrintStream out, PrintStream err)
            throws Exception {
        int code = stop(home, r, agent, attacher, err);
        if (code != 0) return code;
        cleanUpAndDelete(home, r, out);
        out.println("app: closed");
        return 0;
    }

    /** The agent jar of a call: {@code --agent}, else the jar that the record names. Null when neither is known (the text is printed). */
    private static Path agentOf(Path given, RunningApp.Record r, PrintStream err) {
        if (given != null) return given;
        if (r.agentJar != null) {
            Path jar = null;
            try {
                jar = Paths.get(r.agentJar);
            } catch (InvalidPathException e) {
                // the same text as no jar
            }
            if (jar != null) {
                if (Files.isRegularFile(jar)) return jar;
                // a call that cannot be made must not turn into a force stop (final review M-4)
                err.println("app: the agent jar of the record is not a file: " + jar + ": give --agent");
                return null;
            }
        }
        err.println("app: the record has no agent jar: give --agent");
        return null;
    }

    /**
     * Ends the application of the record: the stop call of the agent, the wait for the free lock, then the force stop. A failed stop call
     * (also a runtime error of it) goes to the force stop. The force stops the tree of {@code pid} only when its start time is exactly
     * {@code pidStarted}; a record without that field gets no force stop of {@code pid}.
     *
     * @return 0 when {@code app.lock} is free, else 2 (the text is printed)
     */
    private static int stop(Path home, RunningApp.Record r, Path agentGiven, Attach.Attacher attacher, PrintStream err) throws Exception {
        long stopTimeoutMs = stopTimeoutOf(r);
        Path dir = RunningApp.dir(home);
        boolean called = false;
        if (RunningApp.alive(home)) {
            Path agent = agentOf(agentGiven, r, err);
            if (agent == null) return 2;
            LinkedHashMap<String, String> cfg = new LinkedHashMap<String, String>();
            cfg.put("mode", "stop");
            cfg.put("stopTimeoutMs", Long.toString(stopTimeoutMs));
            try {
                AgentCall.call(attacher, r.pid, agent, dir.resolve("agent.cfg"), cfg, dir.resolve("ack.json"), callLimitMs);
                called = true;
            } catch (IOException | RuntimeException e) {
                err.println("app: the stop call failed: " + (e instanceof IOException ? Main.reason((IOException) e) : text(e)) + (r.launcher != null || r.pidStarted != null ? "; the application is stopped by force" : ""));
            }
            if (called) waitForFreeLock(home, waitMs(stopTimeoutMs));
        }
        if (RunningApp.alive(home)) {
            if (r.launcher != null) ProcessIds.stopTreeIfSame(r.launcher.pid, r.launcher.started);
            ProcessIds.stopTreeIfSame(r.pid, r.pidStarted); // a record without pidStarted gets no force stop of pid
            waitForFreeLock(home, forceWaitMs);
        }
        if (RunningApp.alive(home)) {
            err.println("app: the application did not end");
            return 2;
        }
        return 0;
    }

    private static void cleanUpAndDelete(Path home, RunningApp.Record r, PrintStream out) {
        try {
            CLEAN_UP.run(home, r, out);
        } catch (RuntimeException e) {
            out.println("app: clean-up failed: " + text(e));
        }
        RunningApp.delete(home);
    }

    /** The {@code stopTimeoutMs} of the suite of the record, else the default of the agent. */
    private static long stopTimeoutOf(RunningApp.Record r) {
        try {
            if (r.suite != null) {
                String v = SuiteFile.read(Paths.get(r.suite), true).agentConfig.get("stopTimeoutMs");
                if (v != null) return Long.parseLong(v);
            }
        } catch (Exception e) {
            // the default
        }
        return DEFAULT_STOP_TIMEOUT_MS;
    }

    /** True when the lock of {@code app.lock} is free within the limit. */
    private static boolean waitForFreeLock(Path home, long limitMs) throws InterruptedIOException {
        long end = System.nanoTime() + limitMs * 1000000L;
        while (RunningApp.alive(home)) {
            long left = (end - System.nanoTime()) / 1000000L;
            if (left <= 0) return false;
            try {
                Thread.sleep(Math.min(POLL_MS, left));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("interrupted while waiting for the application to end");
            }
        }
        return true;
    }

    private static String text(Throwable e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }
}
