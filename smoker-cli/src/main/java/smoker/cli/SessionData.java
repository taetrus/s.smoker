package smoker.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.diff.SnapshotDiff;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.FieldRule;
import smoker.core.model.JobResult;
import smoker.core.model.LintEntry;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Action;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.Consumer;

/**
 * The data of a session for the web UI, read from the files of the run folders (WP-10, R-53).
 * The result objects have the names of the JSON shapes. Gson leaves out a null field and writes a list always.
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

    static final class RunSummary {
        String id;
        String label;
        long startedAt;
        long finishedAt;
        /** A {@link RunResult.Status} name, or {@code NO_RESULT} when the run folder has no usable job-result.json. */
        String status;
        int total;
        int failed;
        /** Key of the first scenario with the status FAIL, HANG or ERROR. */
        String firstFailed;
        /** True when a stop request ended the run (WP-11). Null in all other cases. */
        Boolean stopped;
        /** True while the lock of the run is held, also after job-result.json is written (WP-11). Null in all other cases. */
        Boolean running;
        /** The text of {@code run --origin} (WP-14). Null when the run has none. */
        String origin;
        /** The absolute path of the build folder (WP-14). Null when the run has none. */
        String build;
        /** {@code started} or {@code connected} for a run in the running application (WP-15). Null for a fresh run. */
        String application;
        /** The keys of {@code run --only} (F-38). Null for a full run. */
        List<String> only;
        /** The number of SKIPPED scenarios (F-38). Null for 0. */
        Integer skipped;
    }

    static final class RunDetail {
        RunSummary summary;
        /** The last lines of cli-output.log. Only for a run without a result that is not in progress (WP-11). */
        String cliOutput;
        String javaVersion;
        String os;
        String locale;
        String timeZone;
        String lookAndFeel;
        Integer applicationStarts;
        List<String> commandErrors = new ArrayList<String>();
        List<Scenario> scenarios = new ArrayList<Scenario>();

        static final class FirstFailedStep {
            String id;
            String name;
            int differences;
            int logHits;
        }

        static final class Scenario {
            String key;
            String name;
            RunResult.Status status;
            String note;
            String error;
            List<String> warnings = new ArrayList<String>();
            String dir;
            /** The number of steps in job-result.json. */
            int steps;
            FirstFailedStep firstFailedStep;
            /** The steps of run-result.json; empty when the scenario has no run result (R-68). */
            List<RunScenario.Step> stepList = new ArrayList<RunScenario.Step>();
            SessionApprove.State approve;
            /** True when the run was stopped before this scenario ran. Null in all other cases. */
            Boolean notRun;
            /** The number of skipped steps (F-38). Null for 0. */
            Integer skippedSteps;
            /** The reason of a SKIPPED scenario (F-38). Null when none. */
            String skipReason;
        }
    }

    static final class RunScenario {
        String key;
        String name;
        RunResult.Status status;
        String note;
        String error;
        List<String> warnings = new ArrayList<String>();
        boolean hasDetails;
        SessionApprove.State approve;
        /** True when the run was stopped before this scenario ran. Null in all other cases. */
        Boolean notRun;
        List<Step> steps = new ArrayList<Step>();

        static final class Step {
            String id;
            String name;
            String group;
            /** The action line of the step with the same id in the present scenario file. Null when there is none. */
            String action;
            RunResult.Status status;
            long durationMs;
            int differences;
            int logHits;
            boolean needsApprove;
        }
    }

    static final class RunStep {
        String id;
        String name;
        String group;
        /** The action line of the step with the same id in the present scenario file. Null when there is none. */
        String action;
        RunResult.Status status;
        long durationMs;
        List<String> differences = new ArrayList<String>();
        List<RunResult.LogHit> logHits = new ArrayList<RunResult.LogHit>();
        String error;
        String threadDump;
        /** URL path of the file endpoint. Null when the file does not exist. */
        String screenshot;
        SessionApprove.State approve;
        /**
         * True when the ignore request can write for this run (F-35): no run or recording is in progress, and no newer
         * run of the scenario exists. A change of the file after the run does not count, so the own write keeps it true.
         */
        boolean canIgnore;
        /** The lines that the golden of the step will get (WP-12). Null for a step that has a golden. */
        List<String> newState;
        /** True for a step with a WAIT_FOR timeout; null otherwise. */
        Boolean waitTimeout;
    }

    static final class SessionSummary {
        String id;
        String name;
        String path;
        /** {@code ok}, {@code missing} or {@code invalid}. */
        String state;
        String error;
        int scenarioCount;
        /** True only when the suite file is right and names no scenario (a new session). Null, so absent, otherwise. */
        Boolean noScenario;
        RunSummary lastRun;
    }

    static final class SessionInfo {
        String name;
        /** As written in session.json (relative). */
        String suite;
        int keepRuns;
        /** As written in session.json (relative). */
        String lintBaseline;
        /** {@code build.default} as written in session.json (WP-14). Null when not set. */
        String buildDefault;
        /** {@code build.dir} as written in session.json (WP-14). Null when not set. */
        String buildDir;
    }

    static final class Basic {
        String app = "";
        String workDir = "";
        List<String> log = new ArrayList<String>();
        String failLevel = "";
    }

    static final class NameCounts {
        int unnamed;
        int newCount;
    }

    static final class SessionDetail {
        SessionSummary summary;
        SessionInfo session;
        JsonElement suite;
        Basic basic = new Basic();
        String runCommand = "";
        String scenariosDir = "";
        int withoutGolden;
        NameCounts names = new NameCounts();
        /** Whether the server can start a run (WP-11). */
        UiRuns.RunPart run;
        /** Whether the server can start a recording (WP-13). */
        RecordPart record;
        /** The running application of the machine, with {@code own} for this session (WP-15). */
        UiApp.AppState app;
        /** The last delete, rename or duplicate of a scenario that can be taken back (F-38), or null. */
        FilesUndo scenarioFilesUndo;
    }

    /** The undo slot of the scenario files of a session (F-38, spec section 9.4). */
    static final class FilesUndo {
        /** {@code delete}, {@code rename} or {@code duplicate}. */
        String what;
        /** The deleted key, or the new key of a rename or a duplicate. */
        String key;
        long at;
    }

    /** The {@code record} part of a session detail (WP-13, spec section 8.7). A null field is not in the JSON. */
    static final class RecordPart {
        boolean canRecord;
        /** {@code active}, {@code activeRun}, {@code application} (WP-15), {@code machine} (WP-14), {@code invalid} or {@code noAgent}. */
        String reason;
        UiRecord.Active activeRecord;
        /** True when a running application of this session lives (WP-15). Null, so absent, otherwise. */
        Boolean running;
    }

    static final class ScenarioSummary {
        String key;
        String name;
        String description;
        int steps;
        boolean golden;
        RunResult.Status lastStatus;
        /** The scenario has {@code skip: true} (F-38). */
        boolean skip;
        String skipReason;
    }

    static final class ScenarioDetail {
        String key;
        String name;
        String description;
        String file;
        long startupTimeoutMs;
        long quietMs;
        long stepTimeoutMs;
        /** The scenario has {@code skip: true} (F-38). */
        boolean skip;
        String skipReason;
        Ignore ignore = new Ignore();
        /** The last change of the scenario that the user can take back, or null (WP-12). */
        SessionUndo.Info undo;
        List<StepInfo> steps = new ArrayList<StepInfo>();

        static final class Ignore {
            List<String> paths = new ArrayList<String>();
            List<String> attributes = new ArrayList<String>();
            List<String> valuePatterns = new ArrayList<String>();
            /** The rules for one attribute of one component (F-35). */
            List<Field> fields = new ArrayList<Field>();
        }

        static final class Field {
            String path;
            List<String> attributes = new ArrayList<String>();
        }

        static final class StepInfo {
            String id;
            String name;
            String group;
            String action;
            /** The golden file has a snapshot for the step. */
            boolean golden;
            /** The next step is a {@code WAIT_FOR} step. */
            boolean beforeWait;
            /** The step has {@code skip: true} (F-38). */
            boolean skip;
            String skipReason;
        }
    }

    static final class ScenarioStep {
        String id;
        String name;
        String action;
        List<String> changes = new ArrayList<String>();
        /** Newest first, 20 entries at most. */
        List<Entry> history = new ArrayList<Entry>();

        static final class Entry {
            String runId;
            long startedAt;
            /** A {@link RunResult.Status} name, or {@code NONE}. */
            String status;
        }
    }

    /** A lint entry with its state against the baseline: {@code new}, {@code baseline} or {@code none}. */
    static final class LintRow extends LintEntry {
        String state;
    }

    static final class BaselineInfo {
        boolean present;
        int results;
        int inBaseline;
        int newCount;
        int notFound;
    }

    static final class Names {
        Lint.Counts counts;
        BaselineInfo baseline = new BaselineInfo();
        /** The last write of the baseline that the user can take back, or null (WP-12). */
        SessionUndo.Info undo;
        /** False when the session has no lint file and no run result, or a recording is in progress: a baseline cannot be written. */
        boolean canWrite;
        /** Why {@link #canWrite} is false while a recording of the session is in progress (WP-13), else null. */
        String reason;
        List<LintRow> entries = new ArrayList<LintRow>();
    }

    private static final String NO_RESULT = "NO_RESULT";
    private static final int HISTORY_MAX = 20;
    private static final String FIRST_GOLDEN = "first golden: no earlier step to compare";
    private static final String GOLDEN_UNREADABLE = "golden file is not readable";

    /**
     * The files that one request reads (R-68). A file is read one time; the next call for the same path gives the first
     * value, also null and an error. {@link #mostReadsOfOneFile} is for the tests.
     */
    static final class Reads {
        private final Map<Path, JobResult> jobs = new HashMap<Path, JobResult>();
        private final Map<Path, RunResult> results = new HashMap<Path, RunResult>();
        private final Map<Path, Object> scenarios = new HashMap<Path, Object>();
        private final Map<Path, Integer> counts = new HashMap<Path, Integer>();

        JobResult job(Path runFolder) {
            Path k = key(runFolder);
            if (!jobs.containsKey(k)) {
                count(k);
                jobs.put(k, readJob(runFolder));
            }
            return jobs.get(k);
        }

        RunResult runResult(Path runFolder, String dir) {
            Path k = key(runFolder.resolve(dir));
            if (!results.containsKey(k)) {
                count(k);
                results.put(k, readRunResult(runFolder, dir));
            }
            return results.get(k);
        }

        /** The scenario, or null when the file is missing, damaged or has the wrong form. */
        Scenario scenario(Path file) {
            try {
                return scenarioOrThrow(file);
            } catch (IOException e) {
                return null;
            } catch (RuntimeException e) {
                return null;
            }
        }

        /** The scenario with the error of the reader (the same error at each call). */
        Scenario scenarioOrThrow(Path file) throws IOException {
            Path k = key(file);
            if (!scenarios.containsKey(k)) {
                count(k);
                Object v;
                try {
                    v = readScenarioStrict(file);
                } catch (IOException e) {
                    v = e;
                } catch (RuntimeException e) {
                    v = e;
                }
                scenarios.put(k, v);
            }
            Object v = scenarios.get(k);
            if (v instanceof IOException) throw (IOException) v;
            if (v instanceof RuntimeException) throw (RuntimeException) v;
            return (Scenario) v;
        }

        /** The highest number of reads of one file through this object. */
        int mostReadsOfOneFile() {
            int most = 0;
            for (int n : counts.values()) most = Math.max(most, n);
            return most;
        }

        private void count(Path k) {
            Integer n = counts.get(k);
            counts.put(k, n == null ? 1 : n + 1);
        }

        private static Path key(Path p) {
            return p.toAbsolutePath().normalize();
        }
    }

    // ---- runs ----

    /** The runs of the session, newest first. */
    static List<RunSummary> runs(SessionFile s, SessionRuns.Running running) {
        List<Path> folders = SessionRuns.list(s.runs());
        List<RunSummary> out = new ArrayList<RunSummary>();
        for (int i = folders.size() - 1; i >= 0; i--) out.add(runSummary(folders.get(i), running));
        return out;
    }

    /** The lock is read first: a run gives its result before it releases the lock, so no state shows neither. */
    private static RunSummary runSummary(Path folder, SessionRuns.Running running) {
        boolean live = running.is(folder);
        return summary(folder, readJob(folder), live);
    }

    static RunDetail run(SessionFile s, String runId, SessionRuns.Running running) {
        return run(s, runId, running, new Reads());
    }

    static RunDetail run(SessionFile s, String runId, SessionRuns.Running running, Reads reads) {
        Path folder = runFolder(s, runId);
        boolean live = running.is(folder);
        JobResult job = reads.job(folder);
        RunDetail d = new RunDetail();
        d.summary = summary(folder, job, live);
        if (job == null) {
            if (!live) d.cliOutput = SessionLive.cliTail(folder);
            return d;
        }
        d.javaVersion = job.javaVersion;
        d.os = job.os;
        d.locale = job.locale;
        d.timeZone = job.timeZone;
        d.lookAndFeel = job.lookAndFeel;
        SuiteResult suite = readSuite(folder);
        Map<String, Path> files = keyedFiles(s);
        if (suite != null) {
            d.applicationStarts = suite.applicationStarts;
            if (suite.commandErrors != null) {
                for (String e : suite.commandErrors) {
                    if (e != null) d.commandErrors.add(e);
                }
            }
        }
        for (JobResult.Scenario js : job.scenarios) {
            if (!usable(js)) continue;
            RunDetail.Scenario o = new RunDetail.Scenario();
            o.key = js.key;
            o.name = js.name;
            o.status = statusOf(js);
            o.note = js.note;
            o.error = js.error;
            o.warnings = warnings(js);
            o.dir = singleName(js.dir) ? js.dir : null;
            o.steps = jobSteps(js).size();
            o.notRun = notRun(js);
            o.skippedSteps = js.skippedSteps != null && js.skippedSteps > 0 ? js.skippedSteps : null;
            o.skipReason = js.skipReason;
            RunResult rr = o.dir == null ? null : reads.runResult(folder, o.dir);
            RunResult.StepResult failed = firstFailedStep(rr);
            if (failed != null) {
                o.firstFailedStep = new RunDetail.FirstFailedStep();
                o.firstFailedStep.id = failed.stepId;
                o.firstFailedStep.name = failed.stepName;
                o.firstFailedStep.differences = differences(failed).size();
                o.firstFailedStep.logHits = logHits(failed).size();
            }
            o.approve = SessionApprove.state(s, runId, js.key, running, reads);
            o.stepList = stepList(rr, o.approve, files.get(js.key), reads);
            d.scenarios.add(o);
        }
        return d;
    }

    static RunScenario runScenario(SessionFile s, String runId, String key, SessionRuns.Running running) {
        return runScenario(s, runId, key, running, new Reads());
    }

    static RunScenario runScenario(SessionFile s, String runId, String key, SessionRuns.Running running, Reads reads) {
        Path folder = runFolder(s, runId);
        JobResult.Scenario js = detailScenario(folder, key, running, reads);
        RunScenario o = new RunScenario();
        o.key = js.key;
        o.name = js.name;
        o.status = statusOf(js);
        o.note = js.note;
        o.error = js.error;
        o.warnings = warnings(js);
        o.notRun = notRun(js);
        RunResult rr = singleName(js.dir) ? reads.runResult(folder, js.dir) : null;
        o.hasDetails = rr != null;
        o.approve = SessionApprove.state(s, runId, key, running, reads);
        o.steps = stepList(rr, o.approve, keyedFiles(s).get(key), reads);
        return o;
    }

    /** @param urlPrefix the encoded URL prefix of the run, without a trailing slash */
    static RunStep runStep(SessionFile s, String runId, String key, String stepId, String urlPrefix, SessionRuns.Running running) {
        return runStep(s, runId, key, stepId, urlPrefix, running, new Reads());
    }

    static RunStep runStep(SessionFile s, String runId, String key, String stepId, String urlPrefix, SessionRuns.Running running,
                           Reads reads) {
        Path folder = runFolder(s, runId);
        JobResult.Scenario js = detailScenario(folder, key, running, reads);
        if (!singleName(js.dir)) throw new NotFound("no details for scenario " + key);
        RunResult rr = reads.runResult(folder, js.dir);
        if (rr == null) throw new NotFound("no details for scenario " + key);
        for (RunResult.StepResult sr : steps(rr)) {
            if (stepId == null || !stepId.equals(sr.stepId)) continue;
            RunStep o = new RunStep();
            o.id = sr.stepId;
            o.name = sr.stepName;
            o.group = sr.group;
            o.status = stepStatus(sr);
            o.durationMs = sr.durationMs;
            o.differences = differences(sr);
            o.logHits = logHits(sr);
            o.error = sr.error;
            o.threadDump = sr.threadDump;
            o.action = actionOf(s, key, sr.stepId, reads);
            o.approve = SessionApprove.stepState(s, runId, key, sr.stepId, running, reads);
            o.canIgnore = !running.sessionRunning(s.runs()) && !running.sessionRecording(s.folder)
                    && SessionApprove.staleReason(s, runId, key, "ignore", false, reads) == null;
            o.newState = SessionApprove.newState(s, runId, key, sr.stepId, reads);
            if (Approve.waitTimeout(sr)) o.waitTimeout = Boolean.TRUE;
            String file = bareName(sr.screenshot);
            if (singleName(file) && file.toLowerCase(Locale.ROOT).endsWith(".png") && Files.isRegularFile(folder.resolve(js.dir).resolve(file), LinkOption.NOFOLLOW_LINKS)) {
                o.screenshot = urlPrefix + "/files/" + encode(js.dir) + "/" + encode(file);
            }
            return o;
        }
        throw new NotFound("no step " + stepId + " in scenario " + key);
    }

    /** The steps of a run result with the approve marks and the action lines of the present scenario file. */
    private static List<RunScenario.Step> stepList(RunResult rr, SessionApprove.State approve, Path scenarioFile, Reads reads) {
        List<RunScenario.Step> out = new ArrayList<RunScenario.Step>();
        if (rr == null) return out;
        Map<String, String> actions = actionsOf(scenarioFile, reads);
        for (RunResult.StepResult sr : steps(rr)) {
            RunScenario.Step st = new RunScenario.Step();
            st.id = sr.stepId;
            st.name = sr.stepName;
            st.group = sr.group;
            st.action = sr.stepId == null ? null : actions.get(sr.stepId);
            st.status = stepStatus(sr);
            st.durationMs = sr.durationMs;
            st.differences = differences(sr).size();
            st.logHits = logHits(sr).size();
            st.needsApprove = approve.steps != null && approve.steps.contains(sr.stepId);
            out.add(st);
        }
        return out;
    }

    /** The action line of each step of the scenario file by step id. Empty when the file is not readable. */
    private static Map<String, String> actionsOf(Path file, Reads reads) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        Scenario sc = file == null ? null : reads.scenario(file);
        if (sc == null) return out;
        for (Step st : steps(sc)) {
            if (st.id != null && st.action != null) out.put(st.id, ActionText.of(st.action));
        }
        return out;
    }

    private static Boolean notRun(JobResult.Scenario js) {
        return SuiteRunner.NOT_RUN.equals(js.error) ? Boolean.TRUE : null;
    }

    /**
     * The file of a screenshot: a {@code .png} file directly in {@code runs/<runId>/<dir>/}.
     *
     * @throws NotFound for each other name, for a path that leaves {@code runs/}, and for a missing file
     */
    static Path screenshot(SessionFile s, String runId, String dir, String file) {
        Path folder = runFolder(s, runId);
        if (!singleName(dir) || !singleName(file) || !file.toLowerCase(Locale.ROOT).endsWith(".png")) {
            throw new NotFound("no such file");
        }
        try {
            Path p = folder.resolve(dir).resolve(file);
            if (!Files.isRegularFile(p)) throw new NotFound("no such file");
            if (!p.toRealPath().startsWith(s.runs().toRealPath())) throw new NotFound("no such file");
            return p;
        } catch (IOException e) {
            throw new NotFound("no such file");
        } catch (InvalidPathException e) {
            throw new NotFound("no such file");
        }
    }

    /** The worst status: ERROR, HANG, FAIL, NO_GOLDEN, PASS. A null element counts as ERROR. An empty collection gives PASS. */
    static RunResult.Status worst(Collection<RunResult.Status> statuses) {
        RunResult.Status w = RunResult.Status.PASS;
        for (RunResult.Status st : statuses) {
            RunResult.Status x = st == null ? RunResult.Status.ERROR : st;
            if (rank(x) > rank(w)) w = x;
        }
        return w;
    }

    // ---- session, scenarios and names ----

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
        return runSummary(last, running);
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
            Path dir = firstFolder(d.suite.getAsJsonObject(), s.suite.getParent());
            if (dir != null) d.scenariosDir = dir.toString();
        }
        Map<String, RunResult.Status> last = lastStatuses(s);
        for (Map.Entry<String, Path> f : keyedFiles(s).entrySet()) {
            if (Files.isRegularFile(ScenarioFiles.goldenPath(f.getValue()))) continue;
            // A skipped scenario needs no golden (F-38): the file says skip, or its newest result is SKIPPED.
            Scenario sc = readScenario(f.getValue());
            if ((sc != null && sc.skipped()) || last.get(f.getKey()) == RunResult.Status.SKIPPED) continue;
            d.withoutGolden++;
        }
        Names n = names(s, null);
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

    /**
     * The first entry of {@code scenarios} that does not end in {@code .json} (compared without case), resolved
     * against the folder of the suite file. The folder does not need to exist.
     */
    static Path firstFolder(JsonObject suite, Path base) {
        JsonElement list = suite.get("scenarios");
        if (list == null || !list.isJsonArray()) return null;
        for (JsonElement e : list.getAsJsonArray()) {
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) continue;
            if (e.getAsString().toLowerCase(Locale.ROOT).endsWith(".json")) continue;
            try {
                return base.resolve(e.getAsString()).toAbsolutePath().normalize();
            } catch (InvalidPathException ex) {
                // not a path: skip it
            }
        }
        return null;
    }

    /** The scenario files of the suite by key (the file name without the extension). The first file of a key wins. */
    static Map<String, Path> keyedFiles(SessionFile s) {
        Map<String, Path> out = new LinkedHashMap<String, Path>();
        for (Path f : s.scenarioFiles()) {
            String key = Main.stripExt(f.getFileName().toString());
            if (!out.containsKey(key)) out.put(key, f);
        }
        return out;
    }

    /** The scenario, or null when the file is missing, damaged or has the wrong form. */
    static Scenario readScenario(Path file) {
        try {
            return readScenarioStrict(file);
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The scenario with the errors of the reader. */
    static Scenario readScenarioStrict(Path file) throws IOException {
        seen(file);
        return ScenarioFiles.readScenario(file);
    }

    /** Test hook: gets the path of each read of a job file, a run result or a scenario file. Null in production. */
    static volatile Consumer<Path> readHook;

    private static void seen(Path file) {
        Consumer<Path> h = readHook;
        if (h != null) h.accept(file);
    }

    static List<Step> steps(Scenario sc) {
        List<Step> out = new ArrayList<Step>();
        if (sc.steps != null) {
            for (Step st : sc.steps) {
                if (st != null) out.add(st);
            }
        }
        return out;
    }

    /** The scenarios of the suite. A damaged scenario file stays in the list with its key as the name and 0 steps. */
    static List<ScenarioSummary> scenarios(SessionFile s) {
        Map<String, RunResult.Status> last = lastStatuses(s);
        List<ScenarioSummary> out = new ArrayList<ScenarioSummary>();
        for (Map.Entry<String, Path> e : keyedFiles(s).entrySet()) {
            ScenarioSummary o = new ScenarioSummary();
            o.key = e.getKey();
            o.name = o.key;
            Scenario sc = readScenario(e.getValue());
            if (sc != null) {
                if (sc.name != null && !sc.name.trim().isEmpty()) o.name = sc.name;
                o.description = sc.description;
                o.steps = steps(sc).size();
                o.skip = sc.skipped();
                o.skipReason = sc.skipReason;
            }
            o.golden = Files.isRegularFile(ScenarioFiles.goldenPath(e.getValue()));
            o.lastStatus = last.get(o.key);
            out.add(o);
        }
        return out;
    }

    /** The status of each scenario in the newest run that has a result for it. An entry that a stop request ended does not count. */
    private static Map<String, RunResult.Status> lastStatuses(SessionFile s) {
        Map<String, RunResult.Status> out = new LinkedHashMap<String, RunResult.Status>();
        List<Path> folders = SessionRuns.list(s.runs());
        for (int i = folders.size() - 1; i >= 0; i--) {
            JobResult job = readJob(folders.get(i));
            if (job == null) continue;
            for (JobResult.Scenario js : job.scenarios) {
                if (usableResult(js) && !out.containsKey(js.key)) out.put(js.key, statusOf(js));
            }
        }
        return out;
    }

    /** @throws NotFound when the key is not in the suite or the scenario file is not readable */
    static ScenarioDetail scenario(SessionFile s, String key, SessionUndo.Info undo) {
        Path file = scenarioFile(s, key);
        Scenario sc = readScenario(file);
        if (sc == null) throw new NotFound("scenario " + key + " is not readable");
        ScenarioDetail d = new ScenarioDetail();
        d.key = key;
        d.undo = undo;
        d.name = sc.name == null || sc.name.trim().isEmpty() ? key : sc.name;
        d.description = sc.description;
        d.file = file.toString();
        d.startupTimeoutMs = sc.startupTimeoutMs;
        d.quietMs = sc.quietMs;
        d.stepTimeoutMs = sc.stepTimeoutMs;
        d.skip = sc.skipped();
        d.skipReason = sc.skipReason;
        if (sc.ignore != null) {
            d.ignore.paths = nonNull(sc.ignore.paths);
            d.ignore.attributes = nonNull(sc.ignore.attributes);
            d.ignore.valuePatterns = nonNull(sc.ignore.valuePatterns);
            if (sc.ignore.fields != null) {
                for (FieldRule rule : sc.ignore.fields) {
                    if (rule == null) continue;
                    ScenarioDetail.Field f = new ScenarioDetail.Field();
                    f.path = rule.path;
                    f.attributes = nonNull(rule.attributes);
                    d.ignore.fields.add(f);
                }
            }
        }
        Map<String, Snapshot> golden;
        try {
            golden = ScenarioFiles.readGolden(file);
        } catch (IOException | RuntimeException e) {
            golden = Collections.emptyMap();
        }
        List<Step> all = steps(sc);
        for (int i = 0; i < all.size(); i++) {
            Step st = all.get(i);
            ScenarioDetail.StepInfo o = new ScenarioDetail.StepInfo();
            o.id = st.id;
            o.name = st.name;
            o.group = st.group;
            o.action = ActionText.of(st.action);
            o.golden = st.id != null && golden.containsKey(st.id);
            Step next = i + 1 < all.size() ? all.get(i + 1) : null;
            o.beforeWait = next != null && next.action != null && next.action.type == Action.Type.WAIT_FOR;
            o.skip = st.skipped();
            o.skipReason = st.skipReason;
            d.steps.add(o);
        }
        return d;
    }

    private static Path scenarioFile(SessionFile s, String key) {
        Path file = key == null ? null : keyedFiles(s).get(key);
        if (file == null) throw new NotFound("no scenario " + key);
        return file;
    }

    private static List<String> nonNull(List<String> in) {
        List<String> out = new ArrayList<String>();
        if (in != null) {
            for (String v : in) {
                if (v != null) out.add(v);
            }
        }
        return out;
    }

    /** The golden changes of a step and its status in the newest kept runs. */
    static ScenarioStep scenarioStep(SessionFile s, String key, String stepId) {
        Path file = scenarioFile(s, key);
        Scenario sc = readScenario(file);
        if (sc == null) throw new NotFound("scenario " + key + " is not readable");
        Step step = null;
        for (Step st : steps(sc)) {
            if (stepId != null && stepId.equals(st.id)) {
                step = st;
                break;
            }
        }
        if (step == null) throw new NotFound("no step " + stepId + " in scenario " + key);
        ScenarioStep d = new ScenarioStep();
        d.id = step.id;
        d.name = step.name;
        d.action = ActionText.of(step.action);
        d.changes = changes(file, sc, step);
        List<Path> folders = SessionRuns.list(s.runs());
        for (int i = folders.size() - 1; i >= 0 && d.history.size() < HISTORY_MAX; i--) {
            JobResult job = readJob(folders.get(i));
            ScenarioStep.Entry h = new ScenarioStep.Entry();
            h.runId = folders.get(i).getFileName().toString();
            h.startedAt = summary(folders.get(i), job, false).startedAt;
            h.status = historyStatus(job, key, stepId);
            d.history.add(h);
        }
        return d;
    }

    /**
     * The differences between the golden snapshot of the step and the nearest earlier golden snapshot in the step
     * sequence. A step with no snapshot gives no lines.
     */
    private static List<String> changes(Path file, Scenario sc, Step step) {
        try {
            Map<String, Snapshot> golden = ScenarioFiles.readGolden(file);
            Snapshot present = step.id == null ? null : golden.get(step.id);
            if (present == null) return new ArrayList<String>();
            Snapshot earlier = null;
            for (Step st : steps(sc)) {
                if (st == step) break;
                Snapshot g = st.id == null ? null : golden.get(st.id);
                if (g != null) earlier = g;
            }
            if (earlier == null) return new ArrayList<String>(Collections.singletonList(FIRST_GOLDEN));
            return SnapshotDiff.diff(earlier, present, sc.ignore);
        } catch (IOException e) {
            return new ArrayList<String>(Collections.singletonList(GOLDEN_UNREADABLE));
        } catch (RuntimeException e) {
            return new ArrayList<String>(Collections.singletonList(GOLDEN_UNREADABLE));
        }
    }

    /** The status of a step in a run, or {@code NONE} when the run has no result for the scenario or the step, or a stop request ended it. */
    private static String historyStatus(JobResult job, String key, String stepId) {
        if (job == null) return "NONE";
        for (JobResult.Scenario js : job.scenarios) {
            if (!usable(js) || !js.key.equals(key)) continue;
            if (stopped(js)) return "NONE";
            for (JobResult.Step st : jobSteps(js)) {
                if (stepId.equals(st.id)) return (st.status == null ? RunResult.Status.ERROR : st.status).name();
            }
            return "NONE";
        }
        return "NONE";
    }

    /** The lint data of the session, without a failure: a wrong file gives no entries. */
    private static Lint.Loaded lintLoaded(SessionFile s) {
        try {
            return Lint.loadSession(s);
        } catch (IOException e) {
            return new Lint.Loaded();
        } catch (RuntimeException e) {
            return new Lint.Loaded();
        }
    }

    private static List<LintEntry> lintEntries(SessionFile s) {
        return lintLoaded(s).entries;
    }

    static Names names(SessionFile s, SessionUndo.Info undo) {
        Lint.Loaded loaded = lintLoaded(s);
        List<LintEntry> entries = loaded.entries;
        Names n = new Names();
        n.undo = undo;
        n.canWrite = loaded.files > 0;
        n.counts = Lint.counts(entries);
        Set<String> keys = null;
        if (Files.isRegularFile(s.lintBaseline)) {
            try {
                keys = LintBaseline.readChecked(s.lintBaseline).keys();
            } catch (IOException e) {
                keys = null;
            } catch (RuntimeException e) {
                keys = null;
            }
        }
        n.baseline.present = keys != null;
        LintBaseline.Comparison c = LintBaseline.compare(entries, keys == null ? Collections.<String>emptySet() : keys);
        n.baseline.results = c.results;
        if (keys != null) {
            n.baseline.inBaseline = c.inBaseline;
            n.baseline.newCount = c.newCount;
            n.baseline.notFound = c.notFound;
        }
        for (LintEntry e : entries) {
            LintRow r = new LintRow();
            r.window = e.window;
            r.runtimeClass = e.runtimeClass;
            r.declaringClass = e.declaringClass;
            r.field = e.field;
            r.type = e.type;
            r.text = e.text;
            r.label = e.label;
            r.autoName = e.autoName;
            r.proposedName = e.proposedName;
            r.source = e.source;
            r.state = keys == null ? "none" : keys.contains(Lint.baselineKey(e)) ? "baseline" : "new";
            n.entries.add(r);
        }
        return n;
    }

    /** The text of {@code lint --emit-patch} for the names of the session. */
    static String namesPatch(SessionFile s) {
        return Lint.patch(lintEntries(s));
    }

    /** The action line of the step with this id in the scenario file of the key, or null. */
    private static String actionOf(SessionFile s, String key, String stepId, Reads reads) {
        return actionsOf(keyedFiles(s).get(key), reads).get(stepId);
    }

    // ---- helpers ----

    private static int rank(RunResult.Status st) {
        switch (st) {
            case ERROR: return 4;
            case HANG: return 3;
            case FAIL: return 2;
            case NO_GOLDEN: return 1;
            default: return 0;
        }
    }

    private static boolean isFailure(RunResult.Status st) {
        return st == RunResult.Status.FAIL || st == RunResult.Status.HANG || st == RunResult.Status.ERROR;
    }

    /** A name without a separator: not empty, not {@code .} or {@code ..}, no {@code /}, {@code \}, {@code :} or NUL. */
    static boolean singleName(String n) {
        if (n == null || n.isEmpty() || n.equals(".") || n.equals("..")) return false;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c == 0) return false;
        }
        return true;
    }

    /** The part of a path after the last separator. Null stays null. */
    private static String bareName(String path) {
        if (path == null) return null;
        return path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
    }

    private static String encode(String part) {
        try {
            return URLEncoder.encode(part, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    static Path runFolder(SessionFile s, String runId) {
        if (!singleName(runId)) throw new NotFound("no run " + runId);
        for (Path p : SessionRuns.list(s.runs())) {
            if (p.getFileName().toString().equals(runId)) return p;
        }
        throw new NotFound("no run " + runId);
    }

    /** The job result, or null when the file is missing, damaged or has the wrong form. */
    static JobResult readJob(Path runFolder) {
        return readJobFile(runFolder, JobResult.FILE);
    }

    /** A file in the shape of the job result ({@code job-result.json}, {@code job-progress.json}), or null. */
    static JobResult readJobFile(Path runFolder, String name) {
        try {
            Path f = runFolder.resolve(name);
            if (!Files.isRegularFile(f)) return null;
            seen(f);
            JobResult j = Json.read(f, JobResult.class);
            return j == null || j.scenarios == null ? null : j;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static SuiteResult readSuite(Path runFolder) {
        try {
            Path f = runFolder.resolve("suite-result.json");
            return Files.isRegularFile(f) ? Json.read(f, SuiteResult.class) : null;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The run result of a scenario folder, or null when the file is missing or damaged. {@code dir} is a single name. */
    static RunResult readRunResult(Path runFolder, String dir) {
        try {
            Path d = runFolder.resolve(dir);
            if (!Files.isDirectory(d, LinkOption.NOFOLLOW_LINKS)) return null;
            Path f = d.resolve("run-result.json");
            if (!Files.isRegularFile(f)) return null;
            seen(f);
            RunResult r = Json.read(f, RunResult.class);
            return r == null || r.steps == null ? null : r;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean usable(JobResult.Scenario js) {
        return js != null && js.key != null;
    }

    /** A result that counts for the last status and for an approve: a key, and no stop request (WP-12). */
    static boolean usableResult(JobResult.Scenario js) {
        return usable(js) && !stopped(js);
    }

    private static boolean stopped(JobResult.Scenario js) {
        return Boolean.TRUE.equals(js.stopped);
    }

    private static RunResult.Status statusOf(JobResult.Scenario js) {
        return js.status == null ? RunResult.Status.ERROR : js.status;
    }

    private static List<String> warnings(JobResult.Scenario js) {
        List<String> out = new ArrayList<String>();
        if (js.warnings != null) {
            for (String w : js.warnings) {
                if (w != null) out.add(w);
            }
        }
        return out;
    }

    static List<JobResult.Step> jobSteps(JobResult.Scenario js) {
        List<JobResult.Step> out = new ArrayList<JobResult.Step>();
        if (js.steps != null) {
            for (JobResult.Step st : js.steps) {
                if (st != null) out.add(st);
            }
        }
        return out;
    }

    private static List<RunResult.StepResult> steps(RunResult rr) {
        List<RunResult.StepResult> out = new ArrayList<RunResult.StepResult>();
        for (RunResult.StepResult st : rr.steps) {
            if (st != null) out.add(st);
        }
        return out;
    }

    static RunResult.StepResult firstFailedStep(RunResult rr) {
        if (rr == null) return null;
        for (RunResult.StepResult st : steps(rr)) {
            if (isFailure(stepStatus(st))) return st;
        }
        return null;
    }

    /** The status of a step. A null status counts as ERROR. */
    private static RunResult.Status stepStatus(RunResult.StepResult sr) {
        return sr.status == null ? RunResult.Status.ERROR : sr.status;
    }

    private static List<String> differences(RunResult.StepResult sr) {
        List<String> out = new ArrayList<String>();
        if (sr.differences != null) {
            for (String d : sr.differences) {
                if (d != null) out.add(d);
            }
        }
        return out;
    }

    private static List<RunResult.LogHit> logHits(RunResult.StepResult sr) {
        List<RunResult.LogHit> out = new ArrayList<RunResult.LogHit>();
        if (sr.logHits != null) {
            for (RunResult.LogHit h : sr.logHits) {
                if (h != null) out.add(h);
            }
        }
        return out;
    }

    /**
     * The entry of a scenario for the pages of one scenario and one step. Without {@code job-result.json}, a run in progress
     * gives the entry of {@code job-progress.json}, else the final {@code run-result.json} of the folder of the scenario.
     * The lock is read first (see {@link #runSummary}).
     */
    private static JobResult.Scenario detailScenario(Path folder, String key, SessionRuns.Running running, Reads reads) {
        boolean live = running.is(folder);
        JobResult job = reads.job(folder);
        if (job != null) return findScenario(job, key);
        JobResult source = SessionLive.source(folder);
        if (source != null && key != null) {
            for (JobResult.Scenario js : source.scenarios) {
                if (usable(js) && js.key.equals(key)) return js;
            }
        }
        RunResult rr = singleName(key) ? reads.runResult(folder, key) : null;
        if (rr != null && rr.finishedAt != 0) {
            JobResult.Scenario js = new JobResult.Scenario();
            js.key = key;
            js.dir = key;
            js.name = rr.scenarioName;
            js.status = rr.status;
            return js;
        }
        throw new NotFound(live ? "the scenario is still in work" : "no scenario " + key);
    }

    private static JobResult.Scenario findScenario(JobResult job, String key) {
        if (job != null && key != null) {
            for (JobResult.Scenario js : job.scenarios) {
                if (usable(js) && js.key.equals(key)) return js;
            }
        }
        throw new NotFound("no scenario " + key);
    }

    private static RunSummary summary(Path folder, JobResult job, boolean live) {
        RunSummary r = new RunSummary();
        r.id = folder.getFileName().toString();
        if (live) r.running = Boolean.TRUE;
        if (job == null) {
            r.status = NO_RESULT;
            JobResult progress = readJobFile(folder, SessionRuns.PROGRESS);
            if (progress != null) {
                r.origin = progress.origin;
                r.build = progress.build;
                r.application = progress.application;
                r.only = progress.only == null || progress.only.isEmpty() ? null : progress.only;
            }
            r.startedAt = startedFromId(r.id);
            if (r.startedAt == 0) {
                try {
                    r.startedAt = Files.getLastModifiedTime(folder).toMillis();
                } catch (IOException e) {
                    r.startedAt = 0;
                }
            }
            return r;
        }
        r.label = job.label;
        r.origin = job.origin;
        r.build = job.build;
        r.application = job.application;
        r.only = job.only == null || job.only.isEmpty() ? null : job.only;
        r.skipped = job.skipped != null && job.skipped > 0 ? job.skipped : null;
        r.startedAt = job.startedAt;
        r.finishedAt = job.finishedAt;
        if (Boolean.TRUE.equals(job.stopped)) r.stopped = Boolean.TRUE;
        List<RunResult.Status> all = new ArrayList<RunResult.Status>();
        for (JobResult.Scenario js : job.scenarios) {
            if (!usable(js)) continue;
            RunResult.Status st = statusOf(js);
            all.add(st);
            if (isFailure(st)) {
                r.failed++;
                if (r.firstFailed == null) r.firstFailed = js.key;
            }
        }
        r.total = all.size();
        r.status = worst(all).name();
        return r;
    }

    /** The time of a run id {@code yyyyMMdd-HHmmss} (UTC); a suffix is ignored. 0 when the id has another form. */
    static long startedFromId(String id) {
        if (id.length() < 15) return 0;
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        f.setLenient(false);
        Date d = f.parse(id.substring(0, 15), new ParsePosition(0));
        return d == null ? 0 : d.getTime();
    }
}
