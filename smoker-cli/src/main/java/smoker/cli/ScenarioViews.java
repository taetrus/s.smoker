package smoker.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.diff.SnapshotDiff;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.FieldRule;
import smoker.core.model.JobResult;
import smoker.core.model.LintEntry;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Action;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;
import smoker.cli.SessionData.NotFound;
import smoker.cli.ApiReplies.ScenarioSummary;
import smoker.cli.ApiReplies.ScenarioDetail;
import smoker.cli.ApiReplies.ScenarioStep;
import smoker.cli.ApiReplies.LintRow;
import smoker.cli.ApiReplies.Names;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The data of the scenario and names pages of the web UI, read from the suite, the scenario files and the lint data (WP-10, R-53). */
final class ScenarioViews {

    private ScenarioViews() {
    }

    private static final int HISTORY_MAX = 20;
    private static final String FIRST_GOLDEN = "first golden: no earlier step to compare";
    private static final String GOLDEN_UNREADABLE = "golden file is not readable";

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
            String key = CommandOptions.stripExt(f.getFileName().toString());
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
        RunFiles.seen(file);
        return ScenarioFiles.readScenario(file);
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
    static Map<String, RunResult.Status> lastStatuses(SessionFile s) {
        Map<String, RunResult.Status> out = new LinkedHashMap<String, RunResult.Status>();
        List<Path> folders = SessionRuns.list(s.runs());
        for (int i = folders.size() - 1; i >= 0; i--) {
            JobResult job = RunFiles.readJob(folders.get(i));
            if (job == null) continue;
            for (JobResult.Scenario js : job.scenarios) {
                if (RunFiles.usableResult(js) && !out.containsKey(js.key)) out.put(js.key, RunFiles.statusOf(js));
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
            JobResult job = RunFiles.readJob(folders.get(i));
            ScenarioStep.Entry h = new ScenarioStep.Entry();
            h.runId = folders.get(i).getFileName().toString();
            h.startedAt = RunViews.summary(folders.get(i), job, false).startedAt;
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
            if (!RunFiles.usable(js) || !js.key.equals(key)) continue;
            if (RunFiles.stopped(js)) return "NONE";
            for (JobResult.Step st : RunFiles.jobSteps(js)) {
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
}
