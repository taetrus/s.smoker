package smoker.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.cli.ApiReplies.RunSummary;
import smoker.cli.ApiReplies.SessionSummary;
import smoker.cli.ApiReplies.SessionInfo;
import smoker.cli.ApiReplies.Basic;
import smoker.cli.ApiReplies.SessionDetail;
import smoker.cli.ApiReplies.Names;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

/**
 * The data of a session for the web UI, read from the session folder (WP-10, R-53): the summary and the detail of a
 * session. The reply classes are in {@link ApiReplies}; the runs are in {@link RunViews}, the scenarios and names in
 * {@link ScenarioViews}.
 */
final class SessionData {

    private SessionData() {
    }

    /** The data does not exist. The API turns this exception into status 404. */
    static final class NotFound extends RuntimeException {
        private static final long serialVersionUID = 1L;

        NotFound(String message) {
            super(message);
        }
    }

    /** The summary of a listed session. The folder, the session file or the suite file can be missing or wrong. */
    static SessionSummary summary(SessionList.Entry e, SessionRuns.Running running) {
        SessionSummary r = new SessionSummary();
        r.id = e.id;
        r.name = e.id;
        r.path = e.path;
        Path folder = folderOf(e);
        if (folder == null || !Files.isRegularFile(folder.resolve(SessionFile.FILE))) {
            r.state = "missing";
            return r;
        }
        SessionFile s;
        try {
            s = SessionFile.read(folder);
        } catch (IOException ex) {
            return invalidSession(r, folder, "session: " + ex, running);
        } catch (RuntimeException ex) {
            return invalidSession(r, folder, ex.getMessage() == null ? "session: " + ex : ex.getMessage(), running);
        }
        r.name = s.name;
        r.state = "ok";
        try {
            SuiteFile.read(s.suite);
        } catch (IOException ex) {
            invalid(r, "suite: " + ex);
        } catch (SuiteFile.NoScenario ex) {
            invalid(r, ex.getMessage());
            r.noScenario = Boolean.TRUE;
        } catch (RuntimeException ex) {
            invalid(r, ex.getMessage() == null ? "suite: " + ex : ex.getMessage());
        }
        r.scenarioCount = s.scenarioFiles().size();
        r.lastRun = lastRun(s.runs(), running);
        return r;
    }

    /** The name and the last run do not need a right session file. */
    private static SessionSummary invalidSession(SessionSummary r, Path folder, String error, SessionRuns.Running running) {
        String name = SessionFile.nameOfInvalid(folder);
        if (name != null) r.name = name;
        r.lastRun = lastRun(SessionFile.runs(folder), running);
        return invalid(r, error);
    }

    private static RunSummary lastRun(Path runsFolder, SessionRuns.Running running) {
        List<Path> runs = SessionRuns.list(runsFolder);
        if (runs.isEmpty()) return null;
        Path last = runs.get(runs.size() - 1);
        return RunViews.runSummary(last, running);
    }

    private static SessionSummary invalid(SessionSummary r, String error) {
        r.state = "invalid";
        r.error = error;
        return r;
    }

    /** The folder of a listed session, or null when the path text is not a path. */
    private static Path folderOf(SessionList.Entry e) {
        try {
            return Paths.get(e.path).toAbsolutePath().normalize();
        } catch (InvalidPathException ex) {
            return null;
        }
    }

    /**
     * The detail of a session. A missing session has no session part, no suite and empty texts. A session file that
     * is not readable has no session part and no suite.
     */
    static SessionDetail detail(SessionList.Entry e, Path cliJar, Path agentJar, UiRuns runs) throws IOException {
        SessionDetail d = new SessionDetail();
        d.summary = summary(e, runs);
        d.run = runs.runPart(d.summary);
        UiRecord rec = runs.record();
        if (rec != null) d.record = rec.recordPart(d.summary);
        UiApp appState = runs.app();
        if (appState != null) d.app = appState.state(UiRuns.folderOfPath(e.path));
        if ("missing".equals(d.summary.state)) return d;
        Path folder = folderOf(e);
        d.runCommand = SessionList.runCommand(cliJar, agentJar, folder);
        d.scenariosDir = folder.resolve("scenarios").toString();
        SessionFile s;
        try {
            s = SessionFile.read(folder);
        } catch (IOException ex) {
            return d;
        } catch (RuntimeException ex) {
            return d;
        }
        d.session = new SessionInfo();
        d.session.name = s.name;
        d.session.keepRuns = s.keepRuns;
        d.session.suite = rawString(folder.resolve(SessionFile.FILE), "suite", "suite.json");
        d.session.lintBaseline = rawString(folder.resolve(SessionFile.FILE), "lintBaseline", "lint-baseline.json");
        JsonElement tree = suiteTree(folder.resolve(SessionFile.FILE));
        if (tree != null && tree.isJsonObject() && tree.getAsJsonObject().has("build")
                && tree.getAsJsonObject().get("build").isJsonObject()) {
            JsonObject b = tree.getAsJsonObject().getAsJsonObject("build");
            d.session.buildDefault = rawString(b, "default");
            d.session.buildDir = rawString(b, "dir");
        }
        d.suite = suiteTree(s.suite);
        if (d.suite != null && d.suite.isJsonObject()) {
            fillBasic(d.basic, d.suite.getAsJsonObject());
            Path dir = ScenarioViews.firstFolder(d.suite.getAsJsonObject(), s.suite.getParent());
            if (dir != null) d.scenariosDir = dir.toString();
        }
        Map<String, RunResult.Status> last = ScenarioViews.lastStatuses(s);
        for (Map.Entry<String, Path> f : ScenarioViews.keyedFiles(s).entrySet()) {
            if (Files.isRegularFile(ScenarioFiles.goldenPath(f.getValue()))) continue;
            // A skipped scenario needs no golden (F-38): the file says skip, or its newest result is SKIPPED.
            Scenario sc = ScenarioViews.readScenario(f.getValue());
            if ((sc != null && sc.skipped()) || last.get(f.getKey()) == RunResult.Status.SKIPPED) continue;
            d.withoutGolden++;
        }
        Names n = ScenarioViews.names(s, null);
        d.names.unnamed = n.counts.unnamed;
        d.names.newCount = n.baseline.newCount;
        return d;
    }

    /** A string value of a JSON object file, or the default when the file or the value is not usable. */
    private static String rawString(Path file, String key, String dflt) {
        JsonElement tree = suiteTree(file);
        if (tree != null && tree.isJsonObject()) {
            JsonElement v = tree.getAsJsonObject().get(key);
            if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) return v.getAsString();
        }
        return dflt;
    }

    /** A string value of an object, or null. */
    private static String rawString(JsonObject o, String key) {
        JsonElement v = o.get(key);
        return v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isString() ? v.getAsString() : null;
    }

    /** The JSON tree of a file, or null when the file is missing or is not JSON. */
    private static JsonElement suiteTree(Path file) {
        try {
            return Files.isRegularFile(file) ? Json.readTree(file) : null;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String text(JsonElement v) {
        return v != null && v.isJsonPrimitive() ? v.getAsString() : "";
    }

    private static void fillBasic(Basic b, JsonObject suite) {
        b.app = text(suite.get("app"));
        b.workDir = text(suite.get("workDir"));
        JsonElement ac = suite.get("agentConfig");
        if (ac == null || !ac.isJsonObject()) return;
        b.failLevel = text(ac.getAsJsonObject().get("failLevel"));
        JsonElement log = ac.getAsJsonObject().get("log");
        if (log == null) return;
        if (log.isJsonPrimitive()) {
            b.log.add(log.getAsString());
        } else if (log.isJsonArray()) {
            for (JsonElement l : log.getAsJsonArray()) {
                if (l.isJsonPrimitive()) b.log.add(l.getAsString());
            }
        }
    }
}
