package smoker.cli;

import smoker.core.diff.SnapshotDiff;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.JobResult;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Approve for the web UI (WP-12, R-59): the state of a scenario or a step of a run, the lines of a new golden and the
 * write. The rules are in the design, sections 6.3 to 6.5. The files decide: no mark of an approve is stored.
 */
final class SessionApprove {

    /** The state that the pages get ({@code ApproveState}). Null fields are absent in the JSON. */
    static final class State {
        /** {@code open}, {@code done}, {@code none} or {@code refused}. */
        String state;
        /** The ids of the steps that need an approve, for {@code open}. */
        List<String> steps;
        Boolean sharedJvm;
        String reason;
    }

    /** The files of one scenario in one run. {@link #reason} is set when an approve is refused. */
    private static final class Target {
        String reason;
        JobResult.Scenario js;
        Path runDir;
        Path file;
        RunResult rr;
        Scenario sc;
        LinkedHashMap<String, Snapshot> golden;
        List<String> needed;
    }

    private SessionApprove() {
    }

    /** The state of the scenario of a run. */
    static State state(SessionFile s, String runId, String key, SessionRuns.Running runs) {
        return state(s, runId, key, runs, new SessionData.Reads());
    }

    static State state(SessionFile s, String runId, String key, SessionRuns.Running runs, SessionData.Reads reads) {
        Target t = load(s, runId, key, runs, reads);
        if (t.reason != null) return refused(t.reason);
        if (!t.needed.isEmpty()) return open(t, t.needed);
        for (RunResult.StepResult sr : t.rr.steps) {
            if (sr != null && repaired(t, sr)) return plain("done", t);
        }
        return plain("none", t);
    }

    /** The state of one step of a run: the same rules for this step. */
    static State stepState(SessionFile s, String runId, String key, String stepId, SessionRuns.Running runs) {
        return stepState(s, runId, key, stepId, runs, new SessionData.Reads());
    }

    static State stepState(SessionFile s, String runId, String key, String stepId, SessionRuns.Running runs,
                           SessionData.Reads reads) {
        Target t = load(s, runId, key, runs, reads);
        if (t.reason != null) return refused(t.reason);
        if (t.needed.contains(stepId)) return open(t, Collections.singletonList(stepId));
        for (RunResult.StepResult sr : t.rr.steps) {
            if (sr != null && stepId.equals(sr.stepId) && repaired(t, sr)) return plain("done", t);
        }
        return plain("none", t);
    }

    /** The lines of the new golden of a step that has no golden in the file, or null. */
    static List<String> newState(SessionFile s, String runId, String key, String stepId) {
        return newState(s, runId, key, stepId, new SessionData.Reads());
    }

    static List<String> newState(SessionFile s, String runId, String key, String stepId, SessionData.Reads reads) {
        Target t = new Target();
        if (!locate(s, runId, key, t, reads) || !read(t, reads)) return null;
        if (t.golden.containsKey(stepId)) return null;
        Map<String, RunResult.StepResult> byId = new LinkedHashMap<String, RunResult.StepResult>();
        for (RunResult.StepResult sr : t.rr.steps) {
            if (sr != null && sr.stepId != null) byId.put(sr.stepId, sr);
        }
        RunResult.StepResult cur = byId.get(stepId);
        if (cur == null || cur.actual == null || Approve.waitTimeout(cur)) return null;
        Snapshot earlier = null;
        for (Step st : SessionData.steps(t.sc)) {
            if (stepId.equals(st.id)) break;
            RunResult.StepResult sr = byId.get(st.id);
            if (sr != null && sr.actual != null) earlier = sr.actual;
        }
        if (earlier == null) {
            int windows = 0;
            for (NodeSnapshot n : cur.actual.nodes) {
                if (n.path != null && n.path.indexOf('/') < 0) windows++;
            }
            return new ArrayList<String>(Collections.singletonList(
                    "first golden: " + cur.actual.nodes.size() + " components in " + windows + " windows"));
        }
        return SnapshotDiff.diff(earlier, cur.actual, t.sc.ignore);
    }

    /**
     * Writes the golden of the steps that need an approve.
     *
     * @param steps null for each step that needs an approve
     * @throws SessionWrite.Refused (409) for a case of the design, section 6.4, and for a step that needs none
     */
    static Approve.Result approve(SessionFile s, String sessionId, String runId, String key, List<String> steps,
                                  SessionUndo undo, UiRuns runs) throws IOException {
        SessionWrite.noRun(s, runs, "approve");
        SessionWrite.noRecording(s, runs, "approve");
        if (SessionData.keyedFiles(s).get(key) == null) throw new SessionData.NotFound("scenario: no scenario " + key);
        Target t = load(s, runId, key, runs, new SessionData.Reads());
        if (t.reason != null) throw new SessionWrite.Refused(t.reason);
        List<String> ids = new ArrayList<String>();
        if (steps == null) {
            ids.addAll(t.needed);
        } else {
            Set<String> inRun = new HashSet<String>();
            for (RunResult.StepResult sr : t.rr.steps) {
                if (sr != null && sr.stepId != null) inRun.add(sr.stepId);
            }
            for (String id : steps) {
                if (!inRun.contains(id)) throw new SessionData.NotFound("approve: no step " + id);
            }
            for (String id : steps) {
                if (!t.needed.contains(id)) throw new SessionWrite.Refused("approve: step " + id + " needs no approve");
                if (!ids.contains(id)) ids.add(id);
            }
        }
        if (ids.isEmpty()) return runApprove(t, ids);
        String text = ids.size() == 1 ? "approved " + ids.get(0) : "approved " + ids.size() + " steps";
        SessionUndo.Pending pending = undo.begin(sessionId, SessionUndo.scenarioSlot(key), "approve", text,
                Collections.singletonList(ScenarioFiles.goldenPath(t.file)));
        try {
            Approve.Result r = runApprove(t, ids);
            pending.commit();
            return r;
        } catch (IOException | RuntimeException e) {
            try {
                pending.rollback();
            } catch (RuntimeException second) {
                e.addSuppressed(second);
            }
            throw e;
        }
    }

    private static Approve.Result runApprove(Target t, List<String> ids) throws IOException {
        try {
            return Approve.run(t.runDir, t.file, ids, true);
        } catch (Approve.Refused e) {
            throw new SessionWrite.Refused(e.getMessage());
        }
    }

    // ---- the rules ----

    private static State refused(String reason) {
        State o = new State();
        o.state = "refused";
        o.reason = reason;
        return o;
    }

    private static State open(Target t, List<String> steps) {
        State o = plain("open", t);
        o.steps = new ArrayList<String>(steps);
        return o;
    }

    private static State plain(String state, Target t) {
        State o = new State();
        o.state = state;
        if (t.rr.sharedJvm) o.sharedJvm = Boolean.TRUE;
        return o;
    }

    /**
     * True for a step that an approve could have repaired and that needs none now: a difference line of the kind
     * CHANGED, MISSING or UNEXPECTED, the status NO_GOLDEN, or a log-hit FAIL with a snapshot whose golden file is
     * newer than the start of the run (the run result does not say whether a golden existed; the file time does).
     * A WAIT_FOR timeout never counts.
     */
    private static boolean repaired(Target t, RunResult.StepResult sr) {
        if (sr.actual == null || sr.stepId == null || t.sc.findStep(sr.stepId) == null || Approve.waitTimeout(sr)) return false;
        if (sr.status == RunResult.Status.NO_GOLDEN) return true;
        if (sr.differences != null) {
            for (String d : sr.differences) {
                if (d != null && (d.startsWith("CHANGED ") || d.startsWith("MISSING ") || d.startsWith("UNEXPECTED "))) return true;
            }
        }
        if (sr.status != RunResult.Status.FAIL) return false;
        try {
            Path g = ScenarioFiles.goldenPath(t.file);
            return t.rr.startedAt > 0 && Files.isRegularFile(g) && Files.getLastModifiedTime(g).toMillis() >= t.rr.startedAt;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * The refusals of a write that depends on a run: the key has no scenario file, the run has no result for the
     * scenario, a newer run of it exists, or (only with {@code checkFileTime}) the file changed after the run.
     *
     * @return null, or the reason with the prefix {@code <area>: }
     */
    static String staleReason(SessionFile s, String runId, String key, String area, boolean checkFileTime,
                              SessionData.Reads reads) {
        return stale(s, runId, key, area, checkFileTime, reads, new Target());
    }

    private static String stale(SessionFile s, String runId, String key, String area, boolean checkFileTime,
                                SessionData.Reads reads, Target t) {
        if (SessionData.keyedFiles(s).get(key) == null) {
            return area + ": the session has no scenario file for the key " + key;
        }
        if (!locate(s, runId, key, t, reads)) {
            return area + ": this run has no result for the scenario";
        }
        List<Path> folders = SessionRuns.list(s.runs());
        for (int i = folders.size() - 1; i >= 0; i--) {
            String id = folders.get(i).getFileName().toString();
            if (id.equals(runId)) break; // F-38: a SKIPPED result of this run is not usable, and no older run is newer
            JobResult job = reads.job(folders.get(i));
            if (job == null || !hasUsable(folders.get(i), job, key, reads)) continue;
            return area + ": a newer run of this scenario exists (" + id + ")";
        }
        if (!checkFileTime) return null;
        try {
            if (t.rr.startedAt > 0 && Files.getLastModifiedTime(t.file).toMillis() > t.rr.startedAt) {
                return area + ": the scenario changed after this run. Run the session again.";
            }
        } catch (IOException e) {
            return area + ": " + e.getMessage();
        }
        return null;
    }

    /** The refusals of the design, section 6.4, in their sequence, then the steps that need an approve. */
    private static Target load(SessionFile s, String runId, String key, SessionRuns.Running runs, SessionData.Reads reads) {
        Target t = new Target();
        if (runs.sessionRunning(s.runs())) {
            t.reason = "approve: a run of this session is in progress";
            return t;
        }
        if (runs.sessionRecording(s.folder)) {
            t.reason = SessionWrite.recordingText("approve");
            return t;
        }
        t.reason = stale(s, runId, key, "approve", true, reads, t);
        if (t.reason != null) return t;
        if (!read(t, reads)) {
            return t;
        }
        String compare = Approve.compareRefusal(t.rr, t.sc);
        if (compare != null) {
            t.reason = compare;
            return t;
        }
        t.needed = Approve.needed(t.rr, t.sc, t.golden);
        return t;
    }

    /** The one test of a usable result: a key, no stop request, a folder name in {@code dir} and its run-result.json. */
    static boolean usableEntry(Path runFolder, JobResult.Scenario js) {
        return usableEntry(runFolder, js, new SessionData.Reads());
    }

    static boolean usableEntry(Path runFolder, JobResult.Scenario js, SessionData.Reads reads) {
        return SessionData.usableResult(js) && SessionData.singleName(js.dir)
                && reads.runResult(runFolder, js.dir) != null;
    }

    private static boolean hasUsable(Path runFolder, JobResult job, String key, SessionData.Reads reads) {
        for (JobResult.Scenario js : job.scenarios) {
            if (SessionData.usableResult(js) && js.status != RunResult.Status.SKIPPED && js.key.equals(key)
                    && usableEntry(runFolder, js, reads)) return true;
        }
        return false;
    }

    /** Finds the entry, the run result and the scenario file. False when the run has no usable result for the key. */
    private static boolean locate(SessionFile s, String runId, String key, Target t, SessionData.Reads reads) {
        t.file = SessionData.keyedFiles(s).get(key);
        if (t.file == null) return false;
        Path folder = SessionData.runFolder(s, runId);
        JobResult job = reads.job(folder);
        if (job == null) return false;
        for (JobResult.Scenario js : job.scenarios) {
            if (SessionData.usableResult(js) && js.key.equals(key)) {
                t.js = js;
                break;
            }
        }
        if (t.js == null || !SessionData.singleName(t.js.dir)) return false;
        t.runDir = folder.resolve(t.js.dir);
        t.rr = reads.runResult(folder, t.js.dir);
        return t.rr != null;
    }

    /** Reads the scenario and the golden file. A reader error gives the reason with its text. */
    private static boolean read(Target t, SessionData.Reads reads) {
        Path file = t.file;
        try {
            t.sc = reads.scenarioOrThrow(file);
            file = ScenarioFiles.goldenPath(t.file);
            t.golden = ScenarioFiles.readGolden(t.file);
            return true;
        } catch (IllegalArgumentException e) {
            t.reason = e.getMessage();
        } catch (RuntimeException e) {
            // a JSON syntax error of a damaged file
            t.reason = "approve: " + file.getFileName() + ": " + e.getMessage();
        } catch (IOException e) {
            t.reason = "approve: " + file.getFileName() + ": " + e;
        }
        return false;
    }
}
