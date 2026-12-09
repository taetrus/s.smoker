package smoker.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * The running application for the server (WP-15, R-84). The state comes from {@code <home>/app/app.json} (opened only for the
 * time of one read) and from the lock of {@code app.lock}. The server writes no {@code app.json}: only the child
 * {@code app <sub>} of the CLI does. The server starts a child only on a request of the user, keeps one child at a time and
 * waits only for its own child. It never stops an application by a process id: a close is the child {@code app close}.
 */
final class UiApp {

    static final String LOG = "cli-output.log";

    /** A session that is in the list of the server. */
    static final class Ref {
        String id;
        String name;
    }

    /** The state of the running application (spec 9.2). A null field is not in the JSON. */
    static final class AppState {
        boolean available;
        /** {@code none}, {@code running}, {@code ended}, {@code held} (a lock without a record) or {@code working}. */
        String state;
        /** {@code started} or {@code connected}. */
        String kind;
        /** True when the application belongs to the session of the request. Only with a session folder. */
        Boolean own;
        /** The session of the record when it is in the list. */
        Ref session;
        /** The session folder of the record when the session is not in the list. */
        String folder;
        Long pid;
        String name;
        String java;
        String since;
        /** The name of the build folder. */
        String build;
        /** {@code start}, {@code connect}, {@code close}, {@code disconnect} or {@code restart} while a child works. */
        String busy;
        String lastError;
    }

    private static final class Child {
        final Process process;
        final String verb;

        Child(Process process, String verb) {
            this.process = process;
            this.verb = verb;
        }
    }

    private final Path home;
    private final Path agentJar;
    private final UiRuns.Starter starter;
    private final Attach.Attacher attacher;
    private final SessionList sessions;
    private volatile Child child;
    private volatile String lastError;

    /** @param attacher null when the Java of the server has no module {@code jdk.attach} */
    UiApp(Path home, Path agentJar, UiRuns.Starter starter, Attach.Attacher attacher, SessionList sessions) {
        this.home = home.toAbsolutePath().normalize();
        this.agentJar = agentJar;
        this.starter = starter;
        this.attacher = attacher;
        this.sessions = sessions;
    }

    /** The state. {@code own} is set only with a session folder. Throws no exception. */
    AppState state(Path sessionFolderOrNull) {
        AppState s = new AppState();
        s.available = attacher != null;
        Child c = child;
        boolean working = c != null;
        RunningApp.State st = RunningApp.state(home);
        s.state = working ? "working" : st == RunningApp.State.NONE ? "none" : st == RunningApp.State.RUNNING ? "running"
                : st == RunningApp.State.HELD_NO_RECORD ? "held" : "ended";
        if (working) s.busy = c.verb;
        String err = lastError;
        if (!working && err != null) s.lastError = err;
        RunningApp.Record r = st == RunningApp.State.NONE || st == RunningApp.State.HELD_NO_RECORD ? null : RunningApp.read(home);
        if (r != null) {
            s.kind = r.kind;
            s.pid = r.pid;
            s.name = r.name;
            s.java = r.java;
            s.since = r.since;
            s.build = nameOfBuild(r.build);
            s.session = refOf(r.session);
            if (s.session == null) s.folder = r.session;
        }
        if (sessionFolderOrNull != null) s.own = Boolean.valueOf(RunningApp.owns(r, sessionFolderOrNull));
        return s;
    }

    private static String nameOfBuild(String path) {
        if (path == null) return null;
        try {
            Path n = Paths.get(path).getFileName();
            return n == null ? path : n.toString();
        } catch (RuntimeException e) {
            return path;
        }
    }

    private Ref refOf(String sessionPath) {
        if (sessionPath == null) return null;
        try {
            Path key = SessionRuns.key(Paths.get(sessionPath).toAbsolutePath().normalize());
            for (SessionList.Entry e : sessions.entries()) {
                Path folder = Paths.get(e.path).toAbsolutePath().normalize();
                if (SessionRuns.key(folder).equals(key)) {
                    Ref r = new Ref();
                    r.id = e.id;
                    r.name = UiRuns.nameOf(e.id, folder);
                    return r;
                }
            }
        } catch (IOException | RuntimeException e) {
            // not a path or no list: the folder shows
        }
        return null;
    }

    /** True when a running application lives and belongs to the session. */
    boolean runningFor(Path sessionFolder) {
        return RunningApp.state(home) == RunningApp.State.RUNNING && RunningApp.owns(RunningApp.read(home), sessionFolder);
    }

    /** True when a running application lives and does not belong to the session (a damaged record counts as another). */
    boolean runningForAnother(Path sessionFolder) {
        return RunningApp.state(home) == RunningApp.State.RUNNING && !RunningApp.owns(RunningApp.read(home), sessionFolder);
    }

    /** True when a process holds the application lock and there is no record (final review M-2): a fresh job is refused, no start or connect. */
    boolean heldWithoutRecord() {
        return RunningApp.state(home) == RunningApp.State.HELD_NO_RECORD;
    }

    /** The Java processes that a connect can take: the list of {@code app list}. The server starts no child. */
    List<Attach.Vm> processes() throws IOException {
        if (attacher == null) throw new UiRuns.Refused(AppCommand.NO_JDK);
        return AppCommand.connectable(attacher);
    }

    synchronized void start(Path sessionFolder, Path buildOrNull) throws UiRuns.Refused {
        List<String> a = begin("start");
        a.add("--session");
        a.add(sessionFolder.toString());
        agent(a);
        build(a, buildOrNull);
        launch("start", a);
    }

    /**
     * @throws UiRecord.Invalid (400, field pid) for a process id that is not in the present list of the server
     */
    synchronized void connect(Path sessionFolder, long pid, Path buildOrNull) throws IOException {
        checkFree();
        boolean listed = false;
        for (Attach.Vm v : processes()) {
            if (v.pid == pid) listed = true;
        }
        if (!listed) throw new UiRecord.Invalid("app: no Java process " + pid + " in the list", "pid");
        List<String> a = begin("connect");
        a.add("--session");
        a.add(sessionFolder.toString());
        agent(a);
        a.add("--pid");
        a.add(Long.toString(pid));
        build(a, buildOrNull);
        launch("connect", a);
    }

    synchronized void close() throws UiRuns.Refused {
        launch("close", begin("close"));
    }

    synchronized void disconnect() throws UiRuns.Refused {
        launch("disconnect", begin("disconnect"));
    }

    synchronized void restart() throws UiRuns.Refused {
        launch("restart", begin("restart"));
    }

    private void checkFree() throws UiRuns.Refused {
        if (attacher == null) throw new UiRuns.Refused(AppCommand.NO_JDK);
        Child c = child;
        if (c != null) throw new UiRuns.Refused("app: a request is in progress");
        if (heldWithoutRecord()) throw new UiRuns.Refused("app: an application holds the application lock and has no record");
    }

    /** The start of the command line: the refusals, then the tool arguments up to {@code --home}. */
    private List<String> begin(String sub) throws UiRuns.Refused {
        checkFree();
        List<String> a = new ArrayList<String>();
        a.add("app");
        a.add(sub);
        a.add("--home");
        a.add(home.toString());
        return a;
    }

    private void agent(List<String> a) throws UiRuns.Refused {
        if (agentJar == null) throw new UiRuns.Refused("app: the server knows no agent jar; start ui with --agent");
        String jarProblem = CodePage.agentJarProblem("app", agentJar);
        if (jarProblem != null) throw new UiRuns.Refused(jarProblem);
        a.add("--agent");
        a.add(agentJar.toString());
    }

    private static void build(List<String> a, Path build) {
        if (build == null) return;
        a.add("--build");
        a.add(build.toString());
    }

    private void launch(String verb, List<String> command) throws UiRuns.Refused {
        final Path dir = RunningApp.dir(home);
        final Path log = dir.resolve(LOG);
        long offset;
        Process p;
        try {
            Files.createDirectories(dir);
            offset = Files.isRegularFile(log) ? Files.size(log) : 0;
            p = starter.start(UiRuns.childCommand(command), log);
        } catch (IOException | RuntimeException e) {
            throw new UiRuns.Refused("app: the child process did not start: " + e);
        }
        lastError = null;
        final Child c = new Child(p, verb);
        child = c;
        final long from = offset;
        Thread waiter = new Thread("ui-app-" + verb) {
            @Override
            public void run() {
                int code;
                try {
                    code = c.process.waitFor();
                } catch (InterruptedException ex) {
                    return;
                }
                if (code != 0) lastError = lastAppLine(log, from);
                if (child == c) child = null;
            }
        };
        waiter.setDaemon(true);
        waiter.start();
    }

    /** The last line of the output of one child that starts with {@code app:}, or a general text. */
    private static String lastAppLine(Path log, long from) {
        String found = null;
        try {
            byte[] all = Files.readAllBytes(log);
            int start = (int) Math.min(from, all.length);
            String text = new String(all, start, all.length - start, StandardCharsets.UTF_8);
            for (String line : text.split("\r?\n")) {
                if (line.startsWith("app:")) found = line;
            }
        } catch (IOException | RuntimeException e) {
            // no log: the general text
        }
        return found != null ? found : "app: the request failed";
    }
}
