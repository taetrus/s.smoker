package smoker.cli;

import java.awt.Desktop;
import java.io.IOException;
import java.net.BindException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

/**
 * The {@code ui} command (WP-10, R-52): it serves the API and the web UI on 127.0.0.1 until the user stops it.
 * {@link #start} checks the options and starts the server; {@link #run} adds the browser and the wait, so a test
 * starts and stops a server without a blocked thread. When the user asks for a run (WP-11), the server starts
 * {@code run --session} as a child process ({@link UiRuns}); for a recording (WP-13) it starts {@code record --session}
 * ({@link UiRecord}). It does not stop a child when it ends itself.
 */
final class UiCommand {

    private static final int DEFAULT_PORT = 8765;
    private static final Set<String> OPTIONS = new HashSet<String>(Arrays.asList(
            "port", "no-open", "home", "session", "agent"));

    private UiCommand() {
    }

    /** A running server. */
    static final class Started {
        final UiServer server;
        final int port;
        final String token;

        Started(UiServer server, int port, String token) {
            this.server = server;
            this.port = port;
            this.token = token;
        }
    }

    static int run(Map<String, String> o) throws Exception {
        final Started started = start(o);
        if (started == null) return 2;
        Runtime.getRuntime().addShutdownHook(new Thread() {
            @Override
            public void run() {
                started.server.stop();
            }
        });
        if (!o.containsKey("no-open")) open("http://127.0.0.1:" + started.port + "/?token=" + started.token);
        new CountDownLatch(1).await();
        return 0;
    }

    /**
     * Checks the options, adds the session, starts the server and prints the address line.
     *
     * @return the running server, or null after a message on stderr (exit code 2)
     */
    static Started start(Map<String, String> o) throws Exception {
        for (String k : o.keySet()) {
            if (!OPTIONS.contains(k)) return refuse("ui: unknown option --" + k);
        }
        int port = DEFAULT_PORT;
        if (o.containsKey("port")) {
            port = portOf(o.get("port"));
            if (port < 0) return refuse("ui: --port must be a number from 0 to 65535");
        }
        for (String k : new String[] {"home", "session", "agent"}) {
            if (o.containsKey(k) && "true".equals(o.get(k))) return refuse("ui: --" + k + " needs a value");
        }
        if (UiCommand.class.getClassLoader().getResource(UiServer.STATIC + "index.html") == null) {
            return refuse("ui: this jar has no web UI");
        }
        Path cliJar = cliJar();
        Path agent = null;
        Path home;
        Path folder = null;
        String bad = null;
        try {
            bad = "agent";
            if (o.containsKey("agent")) agent = Paths.get(o.get("agent")).toAbsolutePath().normalize();
            bad = "home";
            home = MachineLock.home(o.get("home"));
            bad = "session";
            if (o.containsKey("session")) folder = Paths.get(o.get("session"));
        } catch (InvalidPathException e) {
            return refuse("ui: --" + bad + " is not a valid path: " + e.getMessage().replace('\0', '?')
                + CodePage.questionMarkHint(o.get(bad)));
        }
        if (agent != null) {
            if (!Files.isRegularFile(agent)) return refuse("ui: --agent is not a file: " + o.get("agent"));
        } else if (Files.isRegularFile(cliJar)) {
            Path beside = cliJar.resolveSibling("smoker-agent.jar");
            if (Files.isRegularFile(beside)) agent = beside;
        }
        if (agent != null) {
            String jarProblem = CodePage.agentJarProblem("ui", agent);
            if (jarProblem != null) System.err.println("ui: warning: " + jarProblem.substring(jarProblem.indexOf(' ') + 1));
        }
        SessionList list;
        try {
            list = new SessionList(home);
        } catch (SessionList.ReadError e) {
            return refuse("ui: " + e.getMessage());
        } catch (IOException e) {
            return refuse("ui: cannot read " + home.resolve("sessions.json") + ": " + e);
        }
        if (list.message() != null) System.err.println(list.message());
        final SessionUndo undo = new SessionUndo(home);
        list.idAdded = undo::forget;
        if (folder != null) {
            try {
                SessionFile session = SessionFile.read(folder);
                list.add(session.folder, session.name);
            } catch (IllegalArgumentException e) {
                return refuse(e.getMessage());
            } catch (IOException e) {
                return refuse("ui: cannot write " + home.resolve("sessions.json") + ": " + e);
            }
        }
        UiRuns runs = new UiRuns(list, agent, UiRuns.PROCESS, home);
        runs.recordCheck(new UiRecord(list, agent, UiRuns.PROCESS, runs));
        runs.appCheck(new UiApp(home, agent, UiRuns.PROCESS, Attach.available() ? Attach.jdk() : null, list));
        String token = UiGuard.newToken();
        UiServer server = new UiServer(new UiApi(list, cliJar, agent, runs, undo, new UiSettings(home)), port, token);
        int bound;
        try {
            bound = server.start();
        } catch (BindException e) {
            return refuse("ui: port " + port + " is in use; give --port");
        }
        System.out.println("ui: http://127.0.0.1:" + bound + "/?token=" + token);
        System.out.flush();
        return new Started(server, bound, token);
    }

    private static Started refuse(String message) {
        System.err.println(message);
        return null;
    }

    /** @return the port, or -1 when the text is not a whole number from 0 to 65535 */
    private static int portOf(String text) {
        if (text == null || !text.matches("[0-9]{1,5}")) return -1;
        int p = Integer.parseInt(text);
        return p <= 65535 ? p : -1;
    }

    private static Path cliJar() {
        try {
            return Paths.get(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
        } catch (URISyntaxException | RuntimeException e) {
            return Paths.get("smoker-cli.jar").toAbsolutePath();
        }
    }

    /** Opens the browser when the desktop permits it. Each failure is ignored: the address line is on stdout. */
    private static void open(String url) {
        try {
            if (java.awt.GraphicsEnvironment.isHeadless() || !Desktop.isDesktopSupported()) return;
            Desktop desktop = Desktop.getDesktop();
            if (desktop.isSupported(Desktop.Action.BROWSE)) desktop.browse(URI.create(url));
        } catch (IOException | RuntimeException | LinkageError e) {
            // No browser: the user opens the address.
        }
    }
}
