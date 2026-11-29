package smoker.cli;

import smoker.core.io.Json;
import smoker.core.model.JobResult;
import smoker.core.model.RunResult;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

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
    }

    static final class RunDetail {
        RunSummary summary;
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
        List<Step> steps = new ArrayList<Step>();

        static final class Step {
            String id;
            String name;
            String group;
            RunResult.Status status;
            long durationMs;
            int differences;
            int logHits;
        }
    }

    static final class RunStep {
        String id;
        String name;
        String group;
        /** Filled by the caller from the scenario file (Task 7). */
        String action;
        RunResult.Status status;
        long durationMs;
        List<String> differences = new ArrayList<String>();
        List<RunResult.LogHit> logHits = new ArrayList<RunResult.LogHit>();
        String error;
        String threadDump;
        /** URL path of the file endpoint. Null when the file does not exist. */
        String screenshot;
    }

    private static final String NO_RESULT = "NO_RESULT";

    // ---- runs ----

    /** The runs of the session, newest first. */
    static List<RunSummary> runs(SessionFile s) {
        List<Path> folders = SessionRuns.list(s.runs());
        List<RunSummary> out = new ArrayList<RunSummary>();
        for (int i = folders.size() - 1; i >= 0; i--) out.add(summary(folders.get(i), readJob(folders.get(i))));
        return out;
    }

    static RunDetail run(SessionFile s, String runId) {
        Path folder = runFolder(s, runId);
        JobResult job = readJob(folder);
        RunDetail d = new RunDetail();
        d.summary = summary(folder, job);
        if (job == null) return d;
        d.javaVersion = job.javaVersion;
        d.os = job.os;
        d.locale = job.locale;
        d.timeZone = job.timeZone;
        d.lookAndFeel = job.lookAndFeel;
        SuiteResult suite = readSuite(folder);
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
            RunResult.StepResult failed = o.dir == null ? null : firstFailedStep(readRunResult(folder, o.dir));
            if (failed != null) {
                o.firstFailedStep = new RunDetail.FirstFailedStep();
                o.firstFailedStep.id = failed.stepId;
                o.firstFailedStep.name = failed.stepName;
                o.firstFailedStep.differences = failed.differences == null ? 0 : failed.differences.size();
                o.firstFailedStep.logHits = failed.logHits == null ? 0 : failed.logHits.size();
            }
            d.scenarios.add(o);
        }
        return d;
    }

    static RunScenario runScenario(SessionFile s, String runId, String key) {
        Path folder = runFolder(s, runId);
        JobResult.Scenario js = findScenario(readJob(folder), key);
        RunScenario o = new RunScenario();
        o.key = js.key;
        o.name = js.name;
        o.status = statusOf(js);
        o.note = js.note;
        o.error = js.error;
        o.warnings = warnings(js);
        RunResult rr = singleName(js.dir) ? readRunResult(folder, js.dir) : null;
        o.hasDetails = rr != null;
        if (rr != null) {
            for (RunResult.StepResult sr : steps(rr)) {
                RunScenario.Step st = new RunScenario.Step();
                st.id = sr.stepId;
                st.name = sr.stepName;
                st.group = sr.group;
                st.status = sr.status == null ? RunResult.Status.ERROR : sr.status;
                st.durationMs = sr.durationMs;
                st.differences = sr.differences == null ? 0 : sr.differences.size();
                st.logHits = sr.logHits == null ? 0 : sr.logHits.size();
                o.steps.add(st);
            }
        }
        return o;
    }

    /** @param urlPrefix the encoded URL prefix of the run, without a trailing slash */
    static RunStep runStep(SessionFile s, String runId, String key, String stepId, String urlPrefix) {
        Path folder = runFolder(s, runId);
        JobResult.Scenario js = findScenario(readJob(folder), key);
        if (!singleName(js.dir)) throw new NotFound("no details for scenario " + key);
        RunResult rr = readRunResult(folder, js.dir);
        if (rr == null) throw new NotFound("no details for scenario " + key);
        for (RunResult.StepResult sr : steps(rr)) {
            if (stepId == null || !stepId.equals(sr.stepId)) continue;
            RunStep o = new RunStep();
            o.id = sr.stepId;
            o.name = sr.stepName;
            o.group = sr.group;
            o.status = sr.status == null ? RunResult.Status.ERROR : sr.status;
            o.durationMs = sr.durationMs;
            if (sr.differences != null) o.differences.addAll(sr.differences);
            if (sr.logHits != null) {
                for (RunResult.LogHit h : sr.logHits) {
                    if (h != null) o.logHits.add(h);
                }
            }
            o.error = sr.error;
            o.threadDump = sr.threadDump;
            String file = bareName(sr.screenshot);
            if (singleName(file) && Files.isRegularFile(folder.resolve(js.dir).resolve(file), LinkOption.NOFOLLOW_LINKS)) {
                o.screenshot = urlPrefix + "/files/" + encode(js.dir) + "/" + encode(file);
            }
            return o;
        }
        throw new NotFound("no step " + stepId + " in scenario " + key);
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
    private static boolean singleName(String n) {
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

    private static Path runFolder(SessionFile s, String runId) {
        if (!singleName(runId)) throw new NotFound("no run " + runId);
        for (Path p : SessionRuns.list(s.runs())) {
            if (p.getFileName().toString().equals(runId)) return p;
        }
        throw new NotFound("no run " + runId);
    }

    /** The job result, or null when the file is missing, damaged or has the wrong form. */
    private static JobResult readJob(Path runFolder) {
        try {
            Path f = runFolder.resolve(JobResult.FILE);
            if (!Files.isRegularFile(f)) return null;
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
    private static RunResult readRunResult(Path runFolder, String dir) {
        try {
            Path d = runFolder.resolve(dir);
            if (!Files.isDirectory(d, LinkOption.NOFOLLOW_LINKS)) return null;
            Path f = d.resolve("run-result.json");
            if (!Files.isRegularFile(f)) return null;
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

    private static List<JobResult.Step> jobSteps(JobResult.Scenario js) {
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

    private static RunResult.StepResult firstFailedStep(RunResult rr) {
        if (rr == null) return null;
        for (RunResult.StepResult st : steps(rr)) {
            if (isFailure(st.status)) return st;
        }
        return null;
    }

    private static JobResult.Scenario findScenario(JobResult job, String key) {
        if (job != null && key != null) {
            for (JobResult.Scenario js : job.scenarios) {
                if (usable(js) && js.key.equals(key)) return js;
            }
        }
        throw new NotFound("no scenario " + key);
    }

    private static RunSummary summary(Path folder, JobResult job) {
        RunSummary r = new RunSummary();
        r.id = folder.getFileName().toString();
        if (job == null) {
            r.status = NO_RESULT;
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
        r.startedAt = job.startedAt;
        r.finishedAt = job.finishedAt;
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
    private static long startedFromId(String id) {
        if (id.length() < 15) return 0;
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        f.setLenient(false);
        Date d = f.parse(id.substring(0, 15), new ParsePosition(0));
        return d == null ? 0 : d.getTime();
    }
}
