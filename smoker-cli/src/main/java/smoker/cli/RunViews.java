package smoker.cli;

import smoker.core.model.JobResult;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Step;
import smoker.cli.RunFiles.Reads;
import smoker.cli.SessionData.NotFound;
import smoker.cli.ApiReplies.RunSummary;
import smoker.cli.ApiReplies.RunDetail;
import smoker.cli.ApiReplies.RunScenario;
import smoker.cli.ApiReplies.RunStep;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The data of the run pages of the web UI, read from the files of the run folders (WP-10, R-53). */
final class RunViews {

    private RunViews() {
    }

    private static final String NO_RESULT = "NO_RESULT";

    /** The runs of the session, newest first. */
    static List<RunSummary> runs(SessionFile s, SessionRuns.Running running) {
        List<Path> folders = SessionRuns.list(s.runs());
        List<RunSummary> out = new ArrayList<RunSummary>();
        for (int i = folders.size() - 1; i >= 0; i--) out.add(runSummary(folders.get(i), running));
        return out;
    }

    /** The lock is read first: a run gives its result before it releases the lock, so no state shows neither. */
    static RunSummary runSummary(Path folder, SessionRuns.Running running) {
        boolean live = running.is(folder);
        return summary(folder, RunFiles.readJob(folder), live);
    }

    static RunDetail run(SessionFile s, String runId, SessionRuns.Running running) {
        return run(s, runId, running, new Reads());
    }

    static RunDetail run(SessionFile s, String runId, SessionRuns.Running running, Reads reads) {
        Path folder = RunFiles.runFolder(s, runId);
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
        SuiteResult suite = RunFiles.readSuite(folder);
        Map<String, Path> files = ScenarioViews.keyedFiles(s);
        if (suite != null) {
            d.applicationStarts = suite.applicationStarts;
            if (suite.commandErrors != null) {
                for (String e : suite.commandErrors) {
                    if (e != null) d.commandErrors.add(e);
                }
            }
        }
        for (JobResult.Scenario js : job.scenarios) {
            if (!RunFiles.usable(js)) continue;
            RunDetail.Scenario o = new RunDetail.Scenario();
            o.key = js.key;
            o.name = js.name;
            o.status = RunFiles.statusOf(js);
            o.note = js.note;
            o.error = js.error;
            o.warnings = RunFiles.warnings(js);
            o.dir = RunFiles.singleName(js.dir) ? js.dir : null;
            o.steps = RunFiles.jobSteps(js).size();
            o.notRun = notRun(js);
            o.skippedSteps = js.skippedSteps != null && js.skippedSteps > 0 ? js.skippedSteps : null;
            o.skipReason = js.skipReason;
            RunResult rr = o.dir == null ? null : reads.runResult(folder, o.dir);
            RunResult.StepResult failed = RunFiles.firstFailedStep(rr);
            if (failed != null) {
                o.firstFailedStep = new RunDetail.FirstFailedStep();
                o.firstFailedStep.id = failed.stepId;
                o.firstFailedStep.name = failed.stepName;
                o.firstFailedStep.differences = RunFiles.differences(failed).size();
                o.firstFailedStep.logHits = RunFiles.logHits(failed).size();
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
        Path folder = RunFiles.runFolder(s, runId);
        JobResult.Scenario js = detailScenario(folder, key, running, reads);
        RunScenario o = new RunScenario();
        o.key = js.key;
        o.name = js.name;
        o.status = RunFiles.statusOf(js);
        o.note = js.note;
        o.error = js.error;
        o.warnings = RunFiles.warnings(js);
        o.notRun = notRun(js);
        RunResult rr = RunFiles.singleName(js.dir) ? reads.runResult(folder, js.dir) : null;
        o.hasDetails = rr != null;
        o.approve = SessionApprove.state(s, runId, key, running, reads);
        o.steps = stepList(rr, o.approve, ScenarioViews.keyedFiles(s).get(key), reads);
        return o;
    }

    /** @param urlPrefix the encoded URL prefix of the run, without a trailing slash */
    static RunStep runStep(SessionFile s, String runId, String key, String stepId, String urlPrefix, SessionRuns.Running running) {
        return runStep(s, runId, key, stepId, urlPrefix, running, new Reads());
    }

    static RunStep runStep(SessionFile s, String runId, String key, String stepId, String urlPrefix, SessionRuns.Running running,
                           Reads reads) {
        Path folder = RunFiles.runFolder(s, runId);
        JobResult.Scenario js = detailScenario(folder, key, running, reads);
        if (!RunFiles.singleName(js.dir)) throw new NotFound("no details for scenario " + key);
        RunResult rr = reads.runResult(folder, js.dir);
        if (rr == null) throw new NotFound("no details for scenario " + key);
        for (RunResult.StepResult sr : RunFiles.steps(rr)) {
            if (stepId == null || !stepId.equals(sr.stepId)) continue;
            RunStep o = new RunStep();
            o.id = sr.stepId;
            o.name = sr.stepName;
            o.group = sr.group;
            o.status = RunFiles.stepStatus(sr);
            o.durationMs = sr.durationMs;
            o.differences = RunFiles.differences(sr);
            o.logHits = RunFiles.logHits(sr);
            o.error = sr.error;
            o.threadDump = sr.threadDump;
            o.action = actionOf(s, key, sr.stepId, reads);
            o.approve = SessionApprove.stepState(s, runId, key, sr.stepId, running, reads);
            o.canIgnore = !running.sessionRunning(s.runs()) && !running.sessionRecording(s.folder)
                    && SessionApprove.staleReason(s, runId, key, "ignore", false, reads) == null;
            o.newState = SessionApprove.newState(s, runId, key, sr.stepId, reads);
            if (Approve.waitTimeout(sr)) o.waitTimeout = Boolean.TRUE;
            String file = bareName(sr.screenshot);
            if (RunFiles.singleName(file) && file.toLowerCase(Locale.ROOT).endsWith(".png") && Files.isRegularFile(folder.resolve(js.dir).resolve(file), LinkOption.NOFOLLOW_LINKS)) {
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
        for (RunResult.StepResult sr : RunFiles.steps(rr)) {
            RunScenario.Step st = new RunScenario.Step();
            st.id = sr.stepId;
            st.name = sr.stepName;
            st.group = sr.group;
            st.action = sr.stepId == null ? null : actions.get(sr.stepId);
            st.status = RunFiles.stepStatus(sr);
            st.durationMs = sr.durationMs;
            st.differences = RunFiles.differences(sr).size();
            st.logHits = RunFiles.logHits(sr).size();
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
        for (Step st : ScenarioViews.steps(sc)) {
            if (st.id != null && st.action != null) out.put(st.id, ActionText.of(st.action));
        }
        return out;
    }

    private static Boolean notRun(JobResult.Scenario js) {
        return SuiteRunner.NOT_RUN.equals(js.error) ? Boolean.TRUE : null;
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

    /** The action line of the step with this id in the scenario file of the key, or null. */
    private static String actionOf(SessionFile s, String key, String stepId, Reads reads) {
        return actionsOf(ScenarioViews.keyedFiles(s).get(key), reads).get(stepId);
    }

    private static int rank(RunResult.Status st) {
        switch (st) {
            case ERROR: return 4;
            case HANG: return 3;
            case FAIL: return 2;
            case NO_GOLDEN: return 1;
            default: return 0;
        }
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
                if (RunFiles.usable(js) && js.key.equals(key)) return js;
            }
        }
        RunResult rr = RunFiles.singleName(key) ? reads.runResult(folder, key) : null;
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
                if (RunFiles.usable(js) && js.key.equals(key)) return js;
            }
        }
        throw new NotFound("no scenario " + key);
    }

    static RunSummary summary(Path folder, JobResult job, boolean live) {
        RunSummary r = new RunSummary();
        r.id = folder.getFileName().toString();
        if (live) r.running = Boolean.TRUE;
        if (job == null) {
            r.status = NO_RESULT;
            JobResult progress = RunFiles.readJobFile(folder, SessionRuns.PROGRESS);
            if (progress != null) {
                r.origin = progress.origin;
                r.build = progress.build;
                r.application = progress.application;
                r.only = progress.only == null || progress.only.isEmpty() ? null : progress.only;
            }
            r.startedAt = RunFiles.startedFromId(r.id);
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
            if (!RunFiles.usable(js)) continue;
            RunResult.Status st = RunFiles.statusOf(js);
            all.add(st);
            if (RunFiles.isFailure(st)) {
                r.failed++;
                if (r.firstFailed == null) r.firstFailed = js.key;
            }
        }
        r.total = all.size();
        r.status = worst(all).name();
        return r;
    }
}
