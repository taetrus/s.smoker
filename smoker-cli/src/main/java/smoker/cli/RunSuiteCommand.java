package smoker.cli;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static smoker.cli.CommandOptions.checkLabel;
import static smoker.cli.CommandOptions.reason;
import static smoker.cli.CommandOptions.req;
import static smoker.cli.CommandOptions.stripExt;

/** {@code run --suite} (WP-05) and {@code run --session} (WP-10, WP-14): the options, the machine lock and the run folder of a session. */
final class RunSuiteCommand {

    private RunSuiteCommand() {
    }

    private static final java.util.Collection<String> SUITE_OPTIONS = Arrays.asList("suite", "agent", "out", "strict", "timeout", "label", "build", "origin");

    /** The error text for the first scenario whose result folder would have the name of a file of the run folder, or null (F-49). */
    static String reservedName(List<Path> scenarioFiles) {
        for (Path p : scenarioFiles) {
            String name = stripExt(p.getFileName().toString());
            if (SessionRuns.isReserved(name)) return "run: the scenario name " + name + " is reserved";
        }
        return null;
    }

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
        int[] code = new int[1];
        Closeable machine = MachineLockTake.take(home, waitS, info, System.err, running ? MachineLock.Use.RUNNING : MachineLock.Use.FRESH,
                session.folder, AppCommand.CLEAN_UP, "run", false, code);
        if (machine == null) return code[0];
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
}
