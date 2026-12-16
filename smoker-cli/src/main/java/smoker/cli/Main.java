package smoker.cli;

import smoker.core.diff.SnapshotDiff;
import smoker.core.io.ArgCode;
import smoker.core.io.ConfigFile;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Action;
import smoker.core.model.ConditionValues;
import smoker.core.model.JobResult;
import smoker.core.model.LintFile;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;
import smoker.core.proc.Processes;
import smoker.core.report.HtmlReportWriter;
import smoker.core.report.JUnitXmlWriter;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * <pre>
 * java -jar smoker-cli.jar run     --agent smoker-agent.jar --app "java -jar app.jar" --scenarios scenarios/ --out out/ [--log app.log] [--screenshots off] [--strict] [--label l]
 *     [--failRegex r] [--allowRegex r] [--logPattern p] [--failLevel L] [--logCharset c]
 *     [--locale en-US] [--timeZone UTC] [--lookAndFeel system] [--windowSize 1280x800]
 * java -jar smoker-cli.jar run     --agent smoker-agent.jar --suite suite.json [--out out/] [--strict] [--timeout s] [--label l] [--build dir]
 * java -jar smoker-cli.jar run     --agent smoker-agent.jar --session session/ [--run-id id] [--strict] [--timeout s] [--label l] [--home h] [--wait s] [--build dir] [--origin text] [--copy-to dir] [--only a,b]   (suite and run folder come from session.json)
 * java -jar smoker-cli.jar record  --agent smoker-agent.jar --app "java -jar app.jar" --scenario scenarios/new.json [--log app.log]
 *     [--logPattern p] [--failLevel L] [--logCharset c] [--locale en-US] [--timeZone UTC] [--lookAndFeel system] [--windowSize 1280x800]
 * java -jar smoker-cli.jar record  --agent smoker-agent.jar --session session/ --scenario key [--new] [--home <folder>] [--build dir] [--running]   (no toolbar; the files go to session/record/)
 * java -jar smoker-cli.jar app     start --session session/ --agent smoker-agent.jar [--build dir] [--home h] | connect ... --pid n | close [--agent smoker-agent.jar] [--home h] | disconnect [--pid n] | restart | list
 * java -jar smoker-cli.jar approve --run out/greet --scenario scenarios/greet.json [--steps s001,s002]
 * java -jar smoker-cli.jar lint    --run out/ [--emit-patch names.patch] [--baseline b.json | --write-baseline b.json]   (--run scenarios/ reads the *.lint.json files of record)
 * java -jar smoker-cli.jar lint    --session session/ [--emit-patch names.patch] [--baseline [b.json] | --write-baseline [b.json]]   (the lint files of the suite and the newest run that has a result)
 * java -jar smoker-cli.jar report  --merge out-jre8/ out-jre21/ --out merged/ [--history h.json] [--run-id id] [--ref ref]   (one page for the job-result.json files)
 * java -jar smoker-cli.jar check-release product/ [more paths]   (exit code 1: the product has the agent option in an .ini file)
 * java -jar smoker-cli.jar ui      [--port 8765] [--no-open] [--home ~/.smoker] [--session session/] [--agent smoker-agent.jar]   (web UI on 127.0.0.1 until Ctrl+C)
 * java -jar smoker-cli.jar --encoded-args &lt;command and arguments, each in the encoded form of ArgCode&gt;   (ASCII form of any command above; the server gives it to its children)
 * </pre>
 * {@code --app} is the full command line; the token {@code {agent}} marks where the -javaagent option goes.
 * Without the token it is inserted right after the first argument (the java executable).
 * For an Equinox product: {@code --app "myapp.exe -vmargs {agent}"} or add the option to eclipse.ini.
 */
public final class Main {

    public static void main(String[] argv) throws Exception {
        try {
            argv = ArgCode.decodeArgs(argv);
        } catch (IllegalArgumentException e) {
            System.err.println(ArgCode.MARK + ": " + e.getMessage());
            System.exit(2);
        }
        try {
            if (argv.length == 0) usage(1);
            if ("report".equals(argv[0])) System.exit(Report.run(Arrays.copyOfRange(argv, 1, argv.length)));
            if ("app".equals(argv[0])) {
                if (argv.length < 2) usage(1);
                Attach.Attacher attacher = Attach.available() ? Attach.jdk() : null;
                System.exit(AppCommand.run(argv[1], parse(Arrays.copyOfRange(argv, 2, argv.length)), attacher, System.out, System.err));
            }
            if ("check-release".equals(argv[0])) {
                System.exit(ReleaseCheck.run(Arrays.copyOfRange(argv, 1, argv.length), System.out, System.err));
            }
            Map<String, String> o = parse(Arrays.copyOfRange(argv, 1, argv.length));
            String cmd = argv[0];
            if ("ui".equals(cmd)) System.exit(UiCommand.run(o));
            int code;
            if ("run".equals(cmd)) code = run(o);
            else if ("record".equals(cmd)) code = record(o);
            else if ("approve".equals(cmd)) code = approve(o);
            else if ("lint".equals(cmd)) code = lint(o);
            else { usage(1); return; }
            System.exit(code);
        } catch (java.nio.file.InvalidPathException e) {
            System.err.println(e.getInput().replace('\0', '?') + " is not a path." + CodePage.questionMarkHint(e.getInput()));
            System.exit(2);
        } catch (ParseError e) {
            System.err.println(e.getMessage());
            System.exit(2);
        }
    }

    // ---- run -----------------------------------------------------------------------------------

    /** Time limit of one application run: startup, one limit per step, plus the timeout of each WAIT_FOR and the time of each WAIT. */
    static long budgetMs(Scenario s) {
        long ms = s.startupTimeoutMs + (s.steps.size() + 1) * (s.stepTimeoutMs + 2000) + 10_000;
        for (Step st : s.steps) {
            if (st.action != null && st.action.type == Action.Type.WAIT_FOR) ms += st.action.waitTimeoutMs();
            if (st.action != null && st.action.type == Action.Type.WAIT) ms += pauseMs(st.action.value);
        }
        return ms;
    }

    /** The time of a WAIT step, at most one day; 0 for a value that is not a number (the step then gives ERROR). */
    private static long pauseMs(String value) {
        try {
            return Math.max(0, Math.min(Long.parseLong(value), 86_400_000L));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The error text for the first scenario whose result folder would have the name of a file of the run folder, or null (F-49). */
    static String reservedName(List<Path> scenarioFiles) {
        for (Path p : scenarioFiles) {
            String name = stripExt(p.getFileName().toString());
            if (SessionRuns.isReserved(name)) return "run: the scenario name " + name + " is reserved";
        }
        return null;
    }

    /** The options that become keys of the agent configuration ({@link #agentConfig}). */
    private static final java.util.List<String> AGENT_OPTIONS = Arrays.asList("log", "screenshots", "failRegex", "allowRegex",
            "logPattern", "failLevel", "logCharset", "stopTimeoutMs", "stopOnFail", "label", "locale", "timeZone", "lookAndFeel", "windowSize");
    private static final java.util.Collection<String> RUN_OPTIONS = withAgentOptions("agent", "app", "scenarios", "out", "strict", "timeout");
    private static final java.util.Collection<String> RECORD_OPTIONS = withAgentOptions("agent", "app", "scenario");
    private static final java.util.Collection<String> APPROVE_OPTIONS = Arrays.asList("run", "scenario", "steps");
    private static final java.util.Collection<String> LINT_OPTIONS = Arrays.asList("run", "session", "emit-patch", "baseline", "write-baseline");

    private static java.util.Collection<String> withAgentOptions(String... own) {
        List<String> all = new ArrayList<String>(Arrays.asList(own));
        all.addAll(AGENT_OPTIONS);
        return all;
    }

    /** The error text of the first option that the command does not know, or null (F-52). */
    static String unknownOption(Map<String, String> o, String command, java.util.Collection<String> allowed) {
        for (String k : o.keySet()) if (!allowed.contains(k)) return command + ": unknown option --" + k;
        return null;
    }

    private static final java.util.Collection<String> SUITE_OPTIONS = Arrays.asList("suite", "agent", "out", "strict", "timeout", "label", "build", "origin");

    /**
     * The checks of the options of {@code run --suite}, in this sequence: the keys, the label, the agent (a missing one ends the
     * process with the usage text) and the time limit. {@code run --session} calls it before it makes a run folder.
     *
     * @return the error text, or null
     */
    private static String suiteOptionError(Map<String, String> o) {
        for (String k : o.keySet()) {
            if ("only".equals(k)) return "run: --only needs --session"; // F-38: the session run names its scenarios
            if (!SUITE_OPTIONS.contains(k)) return "run: --" + k + " is not permitted with --suite; put it in the suite file";
        }
        if (o.containsKey("label") && checkLabel(o.get("label")) != null) return checkLabel(o.get("label"));
        req(o, "agent");
        try {
            if (o.containsKey("timeout")) Long.valueOf(o.get("timeout"));
        } catch (NumberFormatException e) {
            return "run: --timeout must be a whole number of seconds";
        }
        return null;
    }

    /** The error text of a wrong {@code --origin}, or null: 1 to 200 characters and no control character (WP-14, R-76). */
    static String checkOrigin(String text) {
        boolean ok = text != null && !text.isEmpty() && text.length() <= 200;
        for (int i = 0; ok && i < text.length(); i++) {
            if (Character.isISOControl(text.charAt(i))) ok = false;
        }
        return ok ? null : "run: --origin must have 1 to 200 characters and no control character";
    }

    /** {@code run --suite}: the suite file holds everything else (WP-05). */
    static int runSuite(Map<String, String> o) throws Exception {
        return runSuite(o, false, null, null, null, null);
    }

    /** @param session true for a session run: the {@code out} folder can get a stop request and has a progress file (WP-11) */
    private static int runSuite(Map<String, String> o, boolean session, RunningApp.Record running, Path home, Attach.Attacher attacher,
                                List<String> only) throws Exception {
        String error = suiteOptionError(o);
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        Path agent = Paths.get(req(o, "agent")).toAbsolutePath();
        String jarProblem = CodePage.agentJarProblem("run", agent);
        if (jarProblem != null) {
            System.err.println(jarProblem);
            return 2;
        }
        Path out = Paths.get(o.containsKey("out") ? o.get("out") : "smoker-out").toAbsolutePath();
        Long timeoutS = o.containsKey("timeout") ? Long.valueOf(o.get("timeout")) : null;
        SuiteFile suite;
        try {
            suite = SuiteFile.read(Paths.get(o.get("suite")));
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            return 2;
        }
        List<Path> named = new ArrayList<Path>(suite.scenarios);
        if (suite.resetScenario != null) named.add(suite.resetScenario);
        String reserved = reservedName(named);
        if (reserved != null) {
            System.err.println(reserved);
            return 2;
        }
        Path build;
        try {
            build = SessionBuild.resolve("run", suite, null, o.get("build"));
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            return 2;
        }
        suite.applyBuild(build);
        SuiteRunner runner = new SuiteRunner(suite, agent, out, o.containsKey("strict"), timeoutS, o.get("label"));
        if (only != null) runner.only(only);
        runner.describe(o.get("origin"), build == null ? null : build.toString());
        if (session) runner.sessionRun(out.resolve(SessionRuns.STOP), out.resolve(SessionRuns.PROGRESS));
        if (running != null) runner.running(running, home, attacher);
        return runner.run();
    }

    private static final java.util.Collection<String> SESSION_OPTIONS = Arrays.asList("session", "agent", "strict", "timeout", "label", "run-id", "home", "wait", "build", "origin", "copy-to", "running", "only");

    /** The exit code of a run that did not start because the machine lock was held (WP-14, R-74). */
    static final int EXIT_BUSY = 3;
    private static final long MAX_WAIT_S = 86400;

    /** {@code run --session}: {@code run --suite} with the suite and the run folder of a session (WP-10, R-51). */
    static int runSession(Map<String, String> o) throws Exception {
        return runSession(o, Attach.available() ? Attach.jdk() : null);
    }

    /** @param attacher null when the Java of the tool has no module {@code jdk.attach}; {@code --running} needs it */
    static int runSession(Map<String, String> o, Attach.Attacher attacher) throws Exception {
        boolean running = o.containsKey("running");
        for (String k : new String[] {"suite", "out", "scenarios"}) {
            if (o.containsKey(k)) {
                System.err.println("run: --session cannot be used with --" + k);
                return 2;
            }
        }
        for (String k : o.keySet()) {
            if (!SESSION_OPTIONS.contains(k)) {
                System.err.println("run: --" + k + " is not permitted with --session");
                return 2;
            }
        }
        if (o.containsKey("run-id") && !SessionRuns.isRunId(o.get("run-id"))) {
            System.err.println("run: --run-id is not a run id: " + o.get("run-id"));
            return 2;
        }
        if (running && o.containsKey("build")) {
            System.err.println("run: --build cannot be used with --running");
            return 2;
        }
        if (running && attacher == null) {
            System.err.println(AppCommand.NO_JDK);
            return 2;
        }
        long waitS = 0;
        if (o.containsKey("wait")) {
            try {
                waitS = Long.parseLong(o.get("wait"));
            } catch (NumberFormatException e) {
                waitS = -1;
            }
            if (waitS < 0 || waitS > MAX_WAIT_S) {
                System.err.println("run: --wait must be a whole number of seconds from 0 to 86400");
                return 2;
            }
            if (o.containsKey("run-id")) {
                System.err.println("run: --run-id cannot be used with --wait");
                return 2;
            }
        }
        if (o.containsKey("origin") && checkOrigin(o.get("origin")) != null) {
            System.err.println(checkOrigin(o.get("origin")));
            return 2;
        }
        SessionFile session;
        try {
            session = SessionFile.read(Paths.get(o.get("session")));
        } catch (java.nio.file.InvalidPathException e) {
            System.err.println("run: --session is not a path: " + e.getInput().replace('\0', '?') + CodePage.questionMarkHint(e.getInput()));
            return 2;
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            return 2;
        }
        Path home;
        try {
            home = MachineLock.home(o.get("home"));
        } catch (java.nio.file.InvalidPathException e) {
            System.err.println("run: --home is not a path: " + o.get("home") + CodePage.questionMarkHint(o.get("home")));
            return 2;
        }
        Path copyTo = null;
        if (o.containsKey("copy-to")) {
            try {
                copyTo = Paths.get(o.get("copy-to")).toAbsolutePath().normalize();
            } catch (java.nio.file.InvalidPathException e) {
                System.err.println("run: --copy-to is not a path: " + o.get("copy-to") + CodePage.questionMarkHint(o.get("copy-to")));
                return 2;
            }
            String copyError = checkCopyTo(copyTo, session.folder.toAbsolutePath().normalize());
            if (copyError != null) {
                System.err.println(copyError);
                return 2;
            }
        }
        Map<String, String> suiteOptions = new LinkedHashMap<String, String>(o);
        suiteOptions.remove("session");
        suiteOptions.remove("run-id");
        suiteOptions.remove("home");
        suiteOptions.remove("wait");
        suiteOptions.remove("copy-to");
        suiteOptions.remove("running");
        suiteOptions.remove("only");
        suiteOptions.put("suite", session.suite.toString());
        String error = suiteOptionError(suiteOptions);
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        // The suite is read here too, so that no folder is made for a wrong suite or a reserved scenario name.
        Path build;
        boolean buildToken;
        try {
            SuiteFile suite = SuiteFile.read(session.suite);
            buildToken = suite.buildToken;
            build = running ? null : SessionBuild.resolve("run", suite, session, o.get("build")); // a running application has its own build
            if (build != null) suiteOptions.put("build", build.toString()); // runSuite checks the folder again after the lock
            if (o.containsKey("only")) {
                List<String> only = onlyOf(o);
                List<String> keys = new ArrayList<String>();
                for (Path p : suite.scenarios) keys.add(stripExt(p.getFileName().toString()));
                for (String k : only) {
                    if (k.isEmpty()) {
                        System.err.println("run: --only needs scenario names, separated by commas");
                        return 2;
                    }
                    if (!keys.contains(k)) {
                        System.err.println("run: no scenario " + k + " in the suite");
                        return 2;
                    }
                }
            }
            List<Path> named = new ArrayList<Path>(suite.scenarios);
            if (suite.resetScenario != null) named.add(suite.resetScenario);
            String reserved = reservedName(named);
            if (reserved != null) {
                System.err.println(reserved);
                return 2;
            }
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            return 2;
        }
        MachineLock.Waiter info = new MachineLock.Waiter();
        info.session = session.folder.toAbsolutePath().normalize().toString();
        info.origin = o.get("origin");
        info.build = build == null ? null : build.toString();
        info.since = System.currentTimeMillis();
        Closeable machine;
        try {
            machine = MachineLock.take(home, waitS, info, System.err, running ? MachineLock.Use.RUNNING : MachineLock.Use.FRESH,
                    session.folder, AppCommand.CLEAN_UP, "run");
        } catch (MachineLock.Busy e) {
            System.err.println("run: " + e.getMessage());
            return EXIT_BUSY;
        } catch (MachineLock.NoRunningApp e) {
            System.err.println("run: " + e.getMessage());
            return 2;
        } catch (java.io.InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            System.err.println("run: cannot take the machine lock in " + home + ": " + reason(e));
            return 2;
        }
        try {
            RunningApp.Record record = null;
            if (running) {
                record = RunningApp.read(home);
                if (record == null) {
                    System.err.println("run: " + new MachineLock.NoRunningApp().getMessage());
                    return 2;
                }
                if (buildToken && record.build == null) {
                    System.err.println("run: the suite has " + SuiteFile.BUILD_TOKEN + ", but the running application has no build: "
                            + "start it with app start --build, or connect it with app connect --build");
                    return 2;
                }
                if (buildToken) suiteOptions.put("build", record.build);
            }
            return runWithTheMachine(o, session, suiteOptions, copyTo, record, home, attacher);
        } finally {
            machine.close();
        }
    }

    /** The keys of {@code --only} in the order given, or null for a full run (F-38). */
    private static List<String> onlyOf(Map<String, String> o) {
        if (!o.containsKey("only")) return null;
        List<String> only = new ArrayList<String>();
        for (String k : o.get("only").split(",", -1)) only.add(k.trim());
        return only;
    }

    /** The run id, the run folder and the run of {@link #runSession}, with the machine lock held (WP-14). */
    private static int runWithTheMachine(Map<String, String> o, SessionFile session, Map<String, String> suiteOptions, Path copyTo,
            RunningApp.Record record, Path home, Attach.Attacher attacher) throws Exception {
        Path runs = session.runs();
        String id = o.get("run-id");
        if (id == null) id = SessionRuns.newRunId(runs, System.currentTimeMillis());
        Path folder = runs.resolve(id);
        boolean exists = Files.exists(folder, java.nio.file.LinkOption.NOFOLLOW_LINKS);
        if (exists && !SessionRuns.isPlainDirectory(folder)) {
            System.err.println("run: runs/" + id + " is not a folder");
            return 2;
        }
        if (Files.isRegularFile(folder.resolve(SessionRuns.RESULT))) {
            System.err.println("run: the run " + id + " exists");
            return 2;
        }
        boolean created = !exists;
        Closeable lock = null;
        int code = 2;
        try {
            try {
                Files.createDirectories(folder);
                lock = SessionRuns.lock(folder, 2000);
            } catch (SessionRuns.InUse e) {
                created = false; // another run holds the folder: this call removes nothing
                System.err.println("run: the run " + id + " is in use");
                return 2;
            } catch (java.io.InterruptedIOException e) {
                created = false; // no lock: another process can hold it
                throw e;
            } catch (IOException e) {
                System.err.println("run: cannot make the run " + id + ": " + e);
                return 2;
            }
            // The holder of the lock can write its result and release it while this call waits.
            if (Files.isRegularFile(folder.resolve(SessionRuns.RESULT))) {
                System.err.println("run: the run " + id + " exists");
                return 2;
            }
            suiteOptions.put("out", folder.toString());
            code = runSuite(suiteOptions, true, record, home, attacher, onlyOf(o));
            // No result means that the run did not start: old runs stay.
            if (Files.isRegularFile(folder.resolve(SessionRuns.RESULT))) {
                for (String e : SessionRuns.prune(runs, session.keepRuns, id)) System.err.println("run: " + e);
            }
            if (copyTo != null && hasOtherEntry(folder)) {
                try {
                    SessionRuns.copyRun(folder, copyTo);
                } catch (IOException e) {
                    System.err.println("run: copy: " + reason(e));
                    code = Math.max(code, 2);
                }
            }
        } finally {
            boolean done = false;
            try {
                // First try while this call holds the lock. This keeps the window short: a process that opened the file
                // before the delete can still lock it after the release. On Windows the delete of the open file can fail
                // (not tested); then the second try runs after the release.
                if (created) done = removeIfOnlyLock(folder);
            } finally {
                if (lock != null) lock.close();
            }
            if (created && !done) removeIfOnlyLock(folder);
        }
        return code;
    }

    /** The error text of a wrong {@code --copy-to} (an absolute, normalized path), or null (WP-14, R-77). */
    /**
     * The text of a file error for a user: the file and the reason, without the class name (WP-14 final review M-2). Some
     * {@link java.nio.file.FileSystemException}s have only the file as their message; they get a word for the reason.
     */
    static String reason(IOException e) {
        if (e instanceof java.nio.file.FileSystemException) {
            java.nio.file.FileSystemException f = (java.nio.file.FileSystemException) e;
            String why = f.getReason();
            if (why == null) {
                if (e instanceof java.nio.file.AccessDeniedException) why = "access denied";
                else if (e instanceof java.nio.file.NoSuchFileException) why = "not found";
                else if (e instanceof java.nio.file.FileAlreadyExistsException) why = "already exists";
                else if (e instanceof java.nio.file.NotDirectoryException) why = "not a folder";
                else if (e instanceof java.nio.file.DirectoryNotEmptyException) why = "folder not empty";
            }
            String files = f.getFile() + (f.getOtherFile() != null ? " -> " + f.getOtherFile() : "");
            return why == null ? files : files + ": " + why;
        }
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    static String checkCopyTo(Path target, Path sessionFolder) {
        if (target.startsWith(sessionFolder)) return "run: --copy-to must not be in the session folder";
        if (Files.exists(target)) {
            boolean empty = false;
            if (Files.isDirectory(target)) {
                try (java.nio.file.DirectoryStream<Path> d = Files.newDirectoryStream(target)) {
                    empty = !d.iterator().hasNext();
                } catch (IOException e) {
                    empty = false;
                }
            }
            if (!empty) return "run: --copy-to is not an empty folder: " + target;
        }
        return null;
    }

    /** True when the folder has an entry other than {@code run.lock}. */
    private static boolean hasOtherEntry(Path folder) {
        try (java.nio.file.DirectoryStream<Path> d = Files.newDirectoryStream(folder)) {
            for (Path p : d) {
                if (!SessionRuns.LOCK.equals(p.getFileName().toString())) return true;
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    /**
     * Deletes {@code run.lock} and the folder when the folder has no other entry: the run did not start.
     * A folder with another entry stays whole.
     *
     * @return true when nothing is left to do (the folder is removed, missing, or has another entry); false after an I/O error
     */
    static boolean removeIfOnlyLock(Path folder) {
        try (java.nio.file.DirectoryStream<Path> d = Files.newDirectoryStream(folder)) {
            for (Path p : d) {
                if (!SessionRuns.LOCK.equals(p.getFileName().toString())) return true;
            }
            Files.deleteIfExists(folder.resolve(SessionRuns.LOCK));
            Files.deleteIfExists(folder);
            return true;
        } catch (java.nio.file.NoSuchFileException e) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static int run(Map<String, String> o) throws Exception {
        if (o.containsKey("session")) return runSession(o);
        if (o.containsKey("running")) {
            System.err.println("run: --running needs --session");
            return 2;
        }
        if (o.containsKey("run-id")) {
            System.err.println("run: --run-id needs --session");
            return 2;
        }
        for (String k : new String[] {"wait", "home", "origin", "copy-to", "only"}) {
            if (o.containsKey(k)) {
                System.err.println("run: --" + k + " needs --session");
                return 2;
            }
        }
        if (o.containsKey("suite")) return runSuite(o);
        String error = unknownOption(o, "run", RUN_OPTIONS);
        if (error == null && o.containsKey("timeout") && !isWhole(o.get("timeout"))) error = "run: --timeout must be a whole number of seconds";
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        String label = o.get("label");
        if (o.containsKey("label") && checkLabel(label) != null) {
            System.err.println(checkLabel(label));
            return 2;
        }
        String conditions = checkConditions(o, "run");
        if (conditions != null) {
            System.err.println(conditions);
            return 2;
        }
        Path agent = Paths.get(req(o, "agent")).toAbsolutePath();
        String jarProblem = CodePage.agentJarProblem("run", agent);
        if (jarProblem != null) {
            System.err.println(jarProblem);
            return 2;
        }
        Path out = Paths.get(o.containsKey("out") ? o.get("out") : "smoker-out").toAbsolutePath();
        List<Path> scenarios = scenarios(req(o, "scenarios"));
        boolean strict = o.containsKey("strict");
        // Check every scenario and golden file before the first application starts.
        Map<Path, Scenario> parsed = new HashMap<Path, Scenario>();
        try {
            for (Path sc : scenarios) {
                parsed.put(sc, validated(sc));
            }
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            return 2;
        }
        String reserved = reservedName(scenarios);
        if (reserved != null) {
            System.err.println(reserved);
            return 2;
        }
        Files.createDirectories(out);
        List<RunResult> results = new ArrayList<RunResult>();
        List<String> keys = new ArrayList<String>();
        List<String> dirs = new ArrayList<String>();
        int failures = 0;
        for (int index = 0; index < scenarios.size(); index++) {
            Path sc = scenarios.get(index);
            String name = stripExt(sc.getFileName().toString());
            Path runDir = out.resolve(name);
            Files.createDirectories(runDir);
            LinkedHashMap<String, String> cfg = agentConfig(o, Arrays.asList(sc.toAbsolutePath()), out);
            cfg.put("mode", "play");
            Path cfgFile = out.resolve("agent-" + (index + 1) + ".cfg");
            ConfigFile.write(cfgFile, cfg);
            Scenario scenario = parsed.get(sc);
            long budgetMs = budgetMs(scenario);
            if (o.containsKey("timeout")) budgetMs = Long.parseLong(o.get("timeout")) * 1000;   // checked in run()

            System.out.println("== " + name);
            // An old result must not look like the result of this run.
            Files.deleteIfExists(runDir.resolve("run-result.json"));
            int exit = launch(req(o, "app"), agent, cfgFile, null, runDir.resolve("app-output.log"), budgetMs);

            RunResult r = resultOf(runDir, name, sc, exit, budgetMs, "app-output.log");
            r.label = label;
            keys.add(name);
            dirs.add(Files.isDirectory(runDir) ? name : null);
            // make screenshot paths relative to the report
            for (RunResult.StepResult s : r.steps) if (s.screenshot != null) s.screenshot = name + "/" + s.screenshot;
            results.add(r);
            boolean ok = r.status == RunResult.Status.PASS || (!strict && r.status == RunResult.Status.NO_GOLDEN);
            if (!ok) failures++;
            printResult(r);
        }
        JUnitXmlWriter.write(out.resolve("junit.xml"), results);
        HtmlReportWriter.write(out.resolve("report.html"), results);
        Json.writeAtomic(out.resolve(JobResult.FILE), JobResult.of(label, keys, dirs, results));
        System.out.println("\n" + results.size() + " scenario(s), " + failures + " failed. Report: " + out.resolve("report.html"));
        return failures == 0 ? 0 : 1;
    }

    /** The error text for a wrong {@code --label}, else null. {@code "true"} is the value of parse() for an option without a value. */
    static String checkLabel(String label) {
        if (label != null && !"true".equals(label) && label.matches("[A-Za-z0-9._-]{1,40}")) return null;
        return "run: --label must have 1 to 40 characters of letters, digits, '.', '_' and '-'";
    }

    /**
     * The error text for a wrong {@code --locale}, {@code --windowSize} or {@code --stopOnFail}, else null (WP-07, R-34). The CLI does not
     * check {@code timeZone} and {@code lookAndFeel}: the JRE of the application can know other IDs and classes.
     */
    static String checkConditions(Map<String, String> o, String command) {
        try {
            if (o.containsKey("locale")) ConditionValues.locale(o.get("locale"));
            if (o.containsKey("windowSize")) ConditionValues.windowSize(o.get("windowSize"));
            if (o.containsKey("stopOnFail")) ConditionValues.flag("stopOnFail", o.get("stopOnFail"));
            return null;
        } catch (IllegalArgumentException e) {
            return command + ": " + e.getMessage();
        }
    }

    /** Prints the verdict of one scenario: status, error, the warnings and each step that did not pass. */
    static void printResult(RunResult r) {
        System.out.println("   " + r.status + (r.error != null ? " \u2014 " + r.error : ""));
        if (r.warnings != null) for (String w : r.warnings) System.out.println("   warning: " + w);
        for (RunResult.StepResult s : r.steps) {
            if (s.status != RunResult.Status.PASS) {
                System.out.println("   " + s.stepId + " " + s.status + (s.error != null ? ": " + s.error : ""));
                for (String d : s.differences) System.out.println("      " + d);
                for (RunResult.LogHit h : s.logHits) System.out.println("      [" + h.source + "] " + h.line);
            }
        }
    }

    /**
     * The agent configuration of one application run: the scenarios, the root folder of the results and the options
     * that pass through. {@code out} null leaves the key {@code out} out. The caller adds {@code mode}.
     */
    static LinkedHashMap<String, String> agentConfig(Map<String, String> o, List<Path> scenarios, Path out) {
        LinkedHashMap<String, String> c = new LinkedHashMap<String, String>();
        if (out != null) c.put("out", out.toString());
        for (int i = 0; i < scenarios.size(); i++) c.put("scenario." + (i + 1), scenarios.get(i).toAbsolutePath().toString());
        if (o.containsKey("log")) {
            String[] files = o.get("log").split(",");
            for (int i = 0; i < files.length; i++) c.put("log." + (i + 1), files[i].trim());
        }
        for (String k : new String[] {"screenshots", "failRegex", "allowRegex", "logPattern", "failLevel", "logCharset",
                "stopTimeoutMs", "stopOnFail", "label", "locale", "timeZone", "lookAndFeel", "windowSize"}) {
            if (o.containsKey(k)) c.put(k, o.get(k));
        }
        return c;
    }

    /**
     * The result of one run. {@code outputLog} is the name of the output file of the application. The file of the agent has a step in {@code currentStep} and {@code finishedAt} 0 when the
     * application stopped before the end of the run (F-22). The CLI adds the exit code to the error of the exit hook.
     */
    static RunResult resultOf(Path runDir, String name, Path scenario, int exit, long budgetMs, String outputLog)
            throws IOException {
        Path resultFile = runDir.resolve("run-result.json");
        if (!Files.exists(resultFile)) {
            RunResult r = new RunResult();
            r.scenarioName = name;
            r.scenarioFile = scenario.toString();
            r.status = exit == -999 ? RunResult.Status.HANG : RunResult.Status.ERROR;
            r.error = exit == -999 ? "application did not exit within " + budgetMs + " ms (killed)"
                    : "no run-result.json produced; app exit code " + exit + " \u2014 see " + outputLog;
            r.startedAt = r.finishedAt = System.currentTimeMillis();
            return r;
        }
        RunResult r = Json.read(resultFile, RunResult.class);
        if (r.finishedAt == 0) {
            String step = r.currentStep != null ? r.currentStep : "unknown";
            if (exit == -999) {
                r.status = RunResult.Status.HANG;
                r.error = "the application stopped during step " + step + "; killed after " + budgetMs + " ms";
            } else {
                r.status = RunResult.Status.ERROR;
                r.error = "the application stopped during step " + step + "; exit code " + exit;
            }
            r.finishedAt = System.currentTimeMillis();
        } else if (r.error != null && r.error.startsWith("the application exited during step ")) {
            r.error = r.error + "; exit code " + exit;
        }
        return r;
    }

    // ---- record --------------------------------------------------------------------------------

    static int record(Map<String, String> o) throws Exception {
        if (o.containsKey("session")) return RecordSession.run(o);
        if (o.containsKey("running")) {
            System.err.println("record: --running needs --session");
            return 2;
        }
        String error = unknownOption(o, "record", RECORD_OPTIONS);
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        String conditions = checkConditions(o, "record");
        if (conditions != null) {
            System.err.println(conditions);
            return 2;
        }
        Path agent = Paths.get(req(o, "agent")).toAbsolutePath();
        String jarProblem = CodePage.agentJarProblem("record", agent);
        if (jarProblem != null) {
            System.err.println(jarProblem);
            return 2;
        }
        Path scenario = Paths.get(req(o, "scenario")).toAbsolutePath();
        // The agent continues an existing scenario. Check it here: the agent can only log a wrong file.
        if (Files.exists(scenario)) {
            try {
                validated(scenario);
            } catch (IllegalArgumentException e) {
                System.err.println(e.getMessage());
                return 2;
            }
        }
        // The record log goes beside the scenario: the folder must exist before the application starts.
        try {
            Files.createDirectories(scenario.getParent());
        } catch (IOException e) {
            System.err.println("record: cannot create " + scenario.getParent() + ": " + e);
            return 2;
        }
        LinkedHashMap<String, String> cfg = agentConfig(o, Arrays.asList(scenario), null);
        cfg.put("mode", "record");
        Path log = scenario.getParent().resolve(stripExt(scenario.getFileName().toString()) + ".record.log");
        Path cfgFile = Files.createTempFile("smoker-agent-", ".cfg");
        long started = System.currentTimeMillis();
        int exit;
        try {
            ConfigFile.write(cfgFile, cfg);
            exit = launch(req(o, "app"), agent, cfgFile, null, log, Long.MAX_VALUE);
        } finally {
            Files.deleteIfExists(cfgFile);
        }
        System.out.println("application exited with " + exit + "; scenario file: " + scenario);
        printRecordLint(scenario, started);
        return 0;
    }

    /**
     * Prints the lint summary of the record session (WP-09). Prints nothing when the session did not save: the lint
     * file is then missing or from an earlier session.
     *
     * @param since the start of the session; 2 s less is accepted for a file system with a coarse file time
     */
    static void printRecordLint(Path scenario, long since) {
        Path f = ScenarioFiles.lintPath(scenario);
        try {
            if (!Files.isRegularFile(f) || Files.getLastModifiedTime(f).toMillis() < since - 2000) return;
            LintFile l = Json.read(f, LintFile.class);
            List<smoker.core.model.LintEntry> entries = l == null || l.lint == null
                    ? new ArrayList<smoker.core.model.LintEntry>() : l.lint;
            System.out.println("lint file: " + f);
            System.out.println(Lint.summary(entries));
            System.out.println("table and patch: lint --run " + f.getParent() + " --emit-patch <file>");
        } catch (Exception e) {
            System.err.println("lint: cannot read " + f + ": " + e.getMessage());
        }
    }

    // ---- approve -------------------------------------------------------------------------------

    static int approve(Map<String, String> o) throws Exception {
        String error = unknownOption(o, "approve", APPROVE_OPTIONS);
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        Path runDir = Paths.get(req(o, "run"));
        Path scFile = Paths.get(req(o, "scenario"));
        List<String> only = o.containsKey("steps") ? Arrays.asList(o.get("steps").split(",")) : null;
        Approve.Result res;
        try {
            res = Approve.run(runDir, scFile, only, false);
        } catch (Approve.Refused e) {
            for (String w : e.warnings) System.err.println("approve: warning: " + w);
            System.err.println(e.getMessage());
            return 2;
        }
        for (String w : res.warnings) System.err.println("approve: warning: " + w);
        for (String id : res.notInRun) System.err.println("approve: step " + id + " is not in the run");
        System.out.println("approved " + res.approved.size() + " step(s) into " + res.golden);
        System.out.println("changed " + res.changed.size() + " step(s)");
        for (Map.Entry<String, Integer> e : res.changed.entrySet()) {
            System.out.println("  " + e.getKey() + ": " + e.getValue() + " component(s) changed");
        }
        return 0;
    }

    /** Number of paths that were added, removed or changed. Without an old snapshot, all nodes count. */
    static int changedComponents(Snapshot before, Snapshot after) {
        return Approve.changedComponents(before, after);
    }

    // ---- lint ----------------------------------------------------------------------------------

    static int lint(Map<String, String> o) throws Exception {
        String error = unknownOption(o, "lint", LINT_OPTIONS);
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        SessionFile session = null;
        Path dir;
        Lint.Loaded loaded;
        if (o.containsKey("session")) {
            if (o.containsKey("run")) {
                System.err.println("lint: --session cannot be used with --run");
                return 2;
            }
            try {
                session = SessionFile.read(Paths.get(o.get("session")));
            } catch (java.nio.file.InvalidPathException e) {
                System.err.println("lint: --session is not a path: " + e.getInput().replace('\0', '?') + CodePage.questionMarkHint(e.getInput()));
                return 2;
            } catch (IllegalArgumentException e) {
                System.err.println(e.getMessage());
                return 2;
            }
            dir = session.folder;
            try {
                loaded = Lint.loadSession(session);
            } catch (IOException | java.io.UncheckedIOException e) {
                System.err.println("lint: cannot read " + dir + ": " + e.getMessage());
                return 2;
            }
        } else {
            dir = Paths.get(req(o, "run"));
            try {
                loaded = Files.isDirectory(dir) ? Lint.load(dir) : new Lint.Loaded();
            } catch (IOException | java.io.UncheckedIOException e) {
                System.err.println("lint: cannot read " + dir + ": " + e.getMessage());
                return 2;
            }
        }
        if (loaded.files == 0) {
            System.err.println("lint: no run-result.json and no *.lint.json below " + dir);
            return 2;
        }
        List<smoker.core.model.LintEntry> entries = loaded.entries;
        boolean compare = o.containsKey("baseline");
        if (compare && o.containsKey("write-baseline")) {
            System.err.println("lint: use --baseline or --write-baseline, not both");
            return 2;
        }
        for (String opt : new String[] {"baseline", "write-baseline"}) {
            if (o.containsKey(opt) && "true".equals(o.get(opt))) {   // parse() gives "true" for an option without a value
                if (session != null) {
                    o.put(opt, session.lintBaseline.toString());
                    continue;
                }
                System.err.println("lint: --" + opt + " needs a file. Use lint --run <dir> [--baseline <file> | --write-baseline <file>]");
                return 2;
            }
        }
        Set<String> baselineKeys = null;
        if (compare) {
            String b = o.get("baseline");
            try {
                baselineKeys = LintBaseline.readChecked(Paths.get(b)).keys(); // Paths.get: Windows refuses * ? "
            } catch (Exception e) {
                System.err.println("lint: cannot read the baseline " + b + ": " + e.getMessage());
                return 2;
            }
        }
        int newCount = 0;
        if (compare) {
            LintBaseline.Comparison c = LintBaseline.compare(entries, baselineKeys);
            newCount = c.newCount;
            System.out.print(Lint.table(c.newEntries));
            System.out.println();
            System.out.println(Lint.summary(c.newEntries));
            System.out.println("lint: " + c.results + " result(s), " + c.inBaseline + " in the baseline, " + c.newCount
                    + " new, " + c.notFound + " baseline entries not found");
        } else {
            System.out.print(Lint.table(entries));
            System.out.println();
            System.out.println(Lint.summary(entries));
        }
        if (o.containsKey("write-baseline")) {
            Path b = Paths.get(o.get("write-baseline"));
            try {
                LintBaseline.write(b, entries);
            } catch (IOException e) {
                System.err.println("lint: cannot write " + b + ": " + e.getMessage());
                return 2;
            }
            System.out.println("baseline written to " + b);
        }
        if (o.containsKey("emit-patch")) {
            Path f = Paths.get(o.get("emit-patch"));
            try {
                if (f.toAbsolutePath().getParent() != null) Files.createDirectories(f.toAbsolutePath().getParent());
                Files.write(f, Lint.patch(entries).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (IOException e) {
                System.err.println("lint: cannot write " + f + ": " + e.getMessage());
                return 2;
            }
            System.out.println("patch written to " + f);
        }
        return newCount > 0 ? 1 : 0;
    }

    // ---- helpers -------------------------------------------------------------------------------

    /**
     * Reads the scenario file and its golden file, so that a wrong file stops the command before the application starts.
     *
     * @throws IllegalArgumentException for the old format, a newer schemaVersion or a wrong structure
     */
    static Scenario validated(Path scenario) throws IOException {
        Scenario sc = ScenarioFiles.readScenario(scenario);
        ScenarioFiles.readGolden(scenario);
        return sc;
    }

    /**
     * The words of the application command with the agent option at {@code {agent}}, else after the first word.
     * The text after the jar is ASCII (R-86, see {@link AgentCall#argument}).
     */
    static List<String> appCommand(String appCmd, Path agentJar, Path configFile) {
        String javaagent = "-javaagent:" + agentJar + "=" + AgentCall.argument(configFile);
        List<String> cmd = new ArrayList<String>(Processes.split(appCmd));
        int at = cmd.indexOf("{agent}");
        if (at >= 0) cmd.set(at, javaagent);
        else cmd.add(1, javaagent);
        return cmd;
    }

    /** The T-2 lines for the words of the user, then the line {@code    $ <command>} (R-87). The agent word is never tested here. */
    static List<String> startLines(String appCmd, Path agentJar, Path configFile, Charset cp) {
        List<String> words = new ArrayList<String>();
        for (String w : Processes.split(appCmd)) if (!"{agent}".equals(w)) words.add(w);
        List<String> lines = new ArrayList<String>(cp == null ? new ArrayList<String>() : CodePage.commandWarnings("app", words, cp, CodePage.pcName(cp)));
        lines.add("   $ " + join(appCommand(appCmd, agentJar, configFile)));
        return lines;
    }

    /** Starts the application with the agent option. Its output goes to {@code outputLog}. */
    static Process start(String appCmd, Path agentJar, Path configFile, Path workDir, Path outputLog)
            throws IOException {
        return start(appCmd, agentJar, configFile, workDir, outputLog, false);
    }

    /**
     * As above. With {@code noInput} the input of the application is the null device ({@code NUL} on Windows, {@code /dev/null} else):
     * an application that stays up (WP-15) has no console of the tool.
     */
    static Process start(String appCmd, Path agentJar, Path configFile, Path workDir, Path outputLog, boolean noInput)
            throws IOException {
        for (String line : startLines(appCmd, agentJar, configFile, CodePage.ofThisPc())) System.out.println(line);
        List<String> cmd = appCommand(appCmd, agentJar, configFile);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        if (workDir != null) pb.directory(workDir.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(outputLog.toFile());
        if (noInput) pb.redirectInput(new File(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows") ? "NUL" : "/dev/null"));
        return pb.start();
    }

    /** @return exit code, or -999 if killed on timeout. */
    static int launch(String appCmd, Path agentJar, Path configFile, Path workDir, Path outputLog, long budgetMs)
            throws IOException, InterruptedException {
        Process p = start(appCmd, agentJar, configFile, workDir, outputLog);
        if (budgetMs == Long.MAX_VALUE) return p.waitFor();
        if (!p.waitFor(budgetMs, TimeUnit.MILLISECONDS)) {
            Processes.stopTree(p);   // the children too, as SuiteRunner.watch (F-51)
            p.waitFor(10, TimeUnit.SECONDS);
            return -999;
        }
        return p.exitValue();
    }

    static List<Path> scenarios(String spec) throws IOException {
        List<Path> out = new ArrayList<Path>();
        for (String s : spec.split(File.pathSeparator)) {
            Path p = Paths.get(s);
            if (Files.isDirectory(p)) out.addAll(scenariosIn(p));
            else out.add(p);
        }
        java.util.Collections.sort(out);
        return out;
    }

    /** The scenario files of one folder: {@code *.json} without golden files and lint files, sorted. */
    static List<Path> scenariosIn(Path dir) throws IOException {
        List<Path> out = new ArrayList<Path>();
        DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.json");
        try {
            for (Path f : ds) if (ScenarioFiles.isScenarioFile(f)) out.add(f);
        } finally {
            ds.close();
        }
        java.util.Collections.sort(out);
        return out;
    }

    /** A word of the command line that is not an option or its value (F-52). */
    static final class ParseError extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        ParseError(String message) {
            super(message);
        }
    }

    /** True for a whole number of 0 or more that fits a {@code long}. */
    static boolean isWhole(String text) {
        try {
            return Long.parseLong(text) >= 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * The options of a command: {@code --name value}, or {@code --name} alone for {@code true}.
     *
     * @throws ParseError for a word that has no option before it
     */
    static Map<String, String> parse(String[] args) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i < args.length; i++) {
            if (!args[i].startsWith("--")) {
                throw new ParseError("unexpected word: " + args[i] + " (each value needs an option --<name> before it)");
            }
            String k = args[i].substring(2);
            if (i + 1 < args.length && !args[i + 1].startsWith("--")) m.put(k, args[++i]);
            else m.put(k, "true");
        }
        return m;
    }

    static String req(Map<String, String> o, String k) {
        if (!o.containsKey(k)) {
            System.err.println("missing --" + k);
            usage(2);
        }
        return o.get(k);
    }

    static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) sb.append(s.contains(" ") ? "\"" + s + "\"" : s).append(' ');
        return sb.toString().trim();
    }

    static String stripExt(String n) {
        int i = n.lastIndexOf('.');
        return i > 0 ? n.substring(0, i) : n;
    }

    static void usage(int code) {
        System.err.println(usageText());
        System.exit(code);
    }

    static String usageText() {
        return ("usage:\n"
                + "  run     --agent smoker-agent.jar --app \"<cmd>\" --scenarios <dir|file> --out <dir> [--log <file>] [--screenshots off] [--strict] [--timeout <s>] [--label <text>]\n"
                + "          [--failRegex <r>] [--allowRegex <r>] [--logPattern <p>] [--failLevel <L>] [--logCharset <c>] [--stopTimeoutMs <ms>] [--stopOnFail true|false]\n"
                + "          [--locale <tag>] [--timeZone <id>] [--lookAndFeel <class|system|crossplatform>] [--windowSize <w>x<h>]\n"
                + "  run     --agent smoker-agent.jar --suite <suite.json> [--out <dir>] [--strict] [--timeout <s>] [--label <text>] [--build <folder>]\n"
                + "          (the suite file holds the application, the commands, the log files and the scenarios)\n"
                + "  run     --agent smoker-agent.jar --session <session folder> [--run-id <id>] [--strict] [--timeout <s>] [--label <text>]\n"
                + "          [--home <folder>] [--wait <s>] [--build <folder>] [--origin <text>] [--copy-to <folder>] [--running] [--only <key>,<key>]\n"
                + "          (suite and run folder come from session.json; the tool deletes old folders in runs/ after a run with a result;\n"
                + "          the machine lock is <home>/machine.lock, exit code 3 = the machine is busy)\n"
                + "  record  --agent smoker-agent.jar --app \"<cmd>\" --scenario <file> [--log <file>]\n"
                + "          [--logPattern <p>] [--failLevel <L>] [--logCharset <c>]\n"
                + "          [--locale <tag>] [--timeZone <id>] [--lookAndFeel <class|system|crossplatform>] [--windowSize <w>x<h>]\n"
                + "  record  --agent smoker-agent.jar --session <session folder> --scenario <key> [--new] [--home <folder>] [--build <folder>] [--running]\n"
                + "          (no toolbar: the web UI controls the recorder through <session>/record/; the file stop-request ends it)\n"
                + "  approve --run <out/scenario-dir> --scenario <file> [--steps s001,s002]\n"
                + "  lint    --run <out dir or scenario folder> [--emit-patch <file>]\n"
                + "          [--baseline <file> | --write-baseline <file>]\n"
                + "  lint    --session <session folder> [--emit-patch <file>] [--baseline [<file>] | --write-baseline [<file>]]\n"
                + "          (the lint files of the suite and the newest run that has a result; the baseline file comes from session.json)\n"
                + "  report  --merge <dir> [<dir> ...] --out <dir> [--history <file>] [--run-id <text>] [--ref <text>]\n"
                + "  check-release <path> [<path> ...]   (folder, .ini file or .zip file of a product; exit code 1 when an .ini file has the agent option)\n"
                + "  ui      [--port <n>] [--no-open] [--home <folder>] [--session <session folder>] [--agent smoker-agent.jar]\n"
                + "          (the web UI on 127.0.0.1 until Ctrl+C; the first line on stdout is ui: http://127.0.0.1:<port>/?token=<token>)\n"
                + "  app     start   --session <session folder> --agent smoker-agent.jar [--build <folder>] [--home <folder>]\n"
                + "  app     connect --session <session folder> --agent smoker-agent.jar --pid <n> [--build <folder>] [--home <folder>]\n"
                + "  app     close   [--agent smoker-agent.jar] [--home <folder>]\n"
                + "  app     disconnect [--agent smoker-agent.jar] [--home <folder>] [--pid <n>]\n"
                + "  app     restart [--agent smoker-agent.jar] [--home <folder>]\n"
                + "  app     list    [--home <folder>]\n"
                + "          (the application stays up between jobs; the Java of the tool must be a JDK; exit code 3 = the machine is busy)\n"
                + "  --encoded-args <command and arguments, each argument in the encoded form (%XX for each byte outside U+0020 to U+007E and for %)>\n"
                + "          (the ASCII form of any command above; the ui server gives it to its children)\n"
                + "  <cmd> may contain the token {agent} where -javaagent:... must be placed (default: after the first word).");
    }
}
