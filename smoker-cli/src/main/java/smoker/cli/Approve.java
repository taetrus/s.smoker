package smoker.cli;

import smoker.core.diff.SnapshotDiff;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The state of a run becomes the golden of a scenario. The CLI command {@code approve} and the UI server call it (WP-12, R-59). */
final class Approve {

    static final String SHARED_JVM_WARNING =
            "the run used a shared JVM; the golden holds the state after other scenarios";

    /** The approve cannot run. {@link #getMessage()} is the line for stderr. */
    static final class Refused extends Exception {
        private static final long serialVersionUID = 1L;
        /** Warnings found before the refusal, in the sequence of the check. */
        final List<String> warnings;

        Refused(String message, List<String> warnings) {
            super(message);
            this.warnings = warnings;
        }
    }

    static final class Result {
        /** Ids of the steps written into the golden file, in the sequence of the run. */
        List<String> approved = new ArrayList<String>();
        /** Step id to the number of changed components, only above 0. */
        LinkedHashMap<String, Integer> changed = new LinkedHashMap<String, Integer>();
        List<String> warnings = new ArrayList<String>();
        /** Ids of {@code only} that are not in the run. */
        List<String> notInRun = new ArrayList<String>();
        Path golden;
    }

    private Approve() {}

    /**
     * @param only       null for all steps
     * @param neededOnly true: only the steps that {@link #needed} gives
     */
    static Result run(Path runDir, Path scenarioFile, List<String> only, boolean neededOnly)
            throws IOException, Refused {
        Result res = new Result();
        res.golden = ScenarioFiles.goldenPath(scenarioFile);
        if (!Files.exists(runDir.resolve("run-result.json"))) {
            throw new Refused("approve: no run-result.json in " + runDir, res.warnings);
        }
        RunResult r = Json.read(runDir.resolve("run-result.json"), RunResult.class);
        if (r.sharedJvm) res.warnings.add(SHARED_JVM_WARNING);
        Scenario sc;
        LinkedHashMap<String, Snapshot> old;
        try {
            sc = ScenarioFiles.readScenario(scenarioFile);
            old = ScenarioFiles.readGolden(scenarioFile);
        } catch (IllegalArgumentException e) {
            throw new Refused(e.getMessage(), res.warnings);
        }
        // A golden of the other compare mode has other nodes: every later run would fail.
        String compareText = compareRefusal(r, sc);
        if (compareText != null) throw new Refused(compareText, res.warnings);
        if (only != null) {
            Set<String> inRun = new HashSet<String>();
            for (RunResult.StepResult sr : r.steps) inRun.add(sr.stepId);
            for (String id : only) {
                if (!inRun.contains(id)) res.notInRun.add(id);
            }
        }
        Set<String> needed = neededOnly ? new HashSet<String>(needed(r, sc, old)) : null;
        Map<String, Snapshot> merged = new HashMap<String, Snapshot>(old);
        for (RunResult.StepResult sr : r.steps) {
            if (sr.actual == null) continue;
            if (only != null && !only.contains(sr.stepId)) continue;
            if (needed != null && !needed.contains(sr.stepId)) continue;
            if (sc.findStep(sr.stepId) == null) continue; // "startup" and steps removed from the scenario
            merged.put(sr.stepId, sr.actual);
            res.approved.add(sr.stepId);
        }
        // The server path writes nothing for 0 steps. The command line keeps its old write (it normalizes the file).
        if (neededOnly && res.approved.isEmpty()) return res;
        // The golden file has the steps of the scenario, in scenario order. Removed steps drop out.
        LinkedHashMap<String, Snapshot> golden = new LinkedHashMap<String, Snapshot>();
        for (Step s : sc.steps) {
            if (merged.containsKey(s.id)) golden.put(s.id, merged.get(s.id));
        }
        String name = sc.name != null ? sc.name : CommandOptions.stripExt(scenarioFile.getFileName().toString());
        ScenarioFiles.writeGoldenAtomic(scenarioFile, name, golden);
        // Spec 4.5: how many steps changed and, for each step, the number of changed components.
        for (String id : res.approved) {
            int k = changedComponents(old.get(id), golden.get(id));
            if (k > 0) res.changed.put(id, k);
        }
        return res;
    }

    /** The text of the refusal for another compare mode, or null. */
    static String compareRefusal(RunResult r, Scenario sc) {
        String runCompare = r.compare != null ? r.compare : "all";
        if (runCompare.equals(sc.compare)) return null;
        return "approve: run used compare=" + runCompare + ", scenario has compare=" + sc.compare
                + "; golden would not match";
    }

    /** The ids of the steps that need an approve (spec section 6.3), in scenario order. */
    static List<String> needed(RunResult r, Scenario sc, Map<String, Snapshot> golden) {
        Map<String, RunResult.StepResult> byId = new HashMap<String, RunResult.StepResult>();
        for (RunResult.StepResult sr : r.steps) byId.put(sr.stepId, sr);
        List<String> out = new ArrayList<String>();
        for (Step s : sc.steps) {
            RunResult.StepResult sr = byId.get(s.id);
            if (sr == null || sr.actual == null || waitTimeout(sr)) continue;
            Snapshot g = golden.get(s.id);
            if (g == null || !SnapshotDiff.diff(g, sr.actual, sc.ignore).isEmpty()) out.add(s.id);
        }
        return out;
    }

    /** True when the step has a difference line that starts with {@code WAIT_FOR }. */
    static boolean waitTimeout(RunResult.StepResult sr) {
        if (sr.differences == null) return false;
        for (String d : sr.differences) {
            if (d != null && d.startsWith("WAIT_FOR ")) return true;
        }
        return false;
    }

    /** Number of paths that were added, removed or changed. Without an old snapshot, all nodes count. */
    static int changedComponents(Snapshot before, Snapshot after) {
        Map<String, NodeSnapshot> a = SnapshotDiff.byPath(before);
        Map<String, NodeSnapshot> b = SnapshotDiff.byPath(after);
        Set<String> paths = new HashSet<String>(a.keySet());
        paths.addAll(b.keySet());
        int n = 0;
        for (String p : paths) {
            NodeSnapshot x = a.get(p);
            NodeSnapshot y = b.get(p);
            if (x == null || y == null || !Json.toString(x).equals(Json.toString(y))) n++;
        }
        return n;
    }
}
