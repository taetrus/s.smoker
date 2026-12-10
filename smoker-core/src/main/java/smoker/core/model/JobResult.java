package smoker.core.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Summary of one job (one {@code run}), written to {@code <out>/job-result.json} beside {@code report.html}.
 * The matrix report reads this file (WP-07, F-18, R-41).
 */
public class JobResult {

    public static final String FILE = "job-result.json";

    public static class Step {
        public String id;
        public String name;
        public String group;
        public RunResult.Status status;
    }

    public static class Scenario {
        /** File name of the scenario without the extension: the name of the result folder. Unique in a job. */
        public String key;
        /** Name of the result folder in {@code <out>}, for example {@code orders} or {@code orders.shared}. Null when no folder exists. */
        public String dir;
        /** {@code scenarioName} of the result, as {@code report.html} shows it. */
        public String name;
        public RunResult.Status status;
        public String note;
        public String error;
        /** Number of skipped steps (F-38). Null when 0. */
        public Integer skippedSteps;
        /** Reason of a skipped scenario (F-38). Null when none. */
        public String skipReason;
        /** True when a stop request ended the scenario or kept it from its run (WP-11). Null in all other cases. */
        public Boolean stopped;
        public List<String> warnings = new ArrayList<String>();
        public List<Step> steps = new ArrayList<Step>();
    }

    public int version = 1;
    /** Null without {@code run --label}. */
    public String label;
    public long startedAt;
    public long finishedAt;
    public String javaVersion;
    public String os;
    public String locale;
    public String timeZone;
    public String lookAndFeel;
    /** True when a stop request ended the run before its end (WP-11). Null in all other cases. */
    public Boolean stopped;
    /** The text of {@code run --origin} (WP-14). Null without it. */
    public String origin;
    /** The absolute path of the build folder (WP-14). Null when the suite has no token {build}. */
    public String build;
    /** {@code started} or {@code connected} for a job in the running application (WP-15, R-82). Null for a fresh job. */
    public String application;
    /** Names of {@code run --only} (F-38). Null for a full run. */
    public List<String> only;
    /** Number of scenarios with the status SKIPPED (F-38). Null when 0. */
    public Integer skipped;
    public List<Scenario> scenarios = new ArrayList<Scenario>();

    /** Number of scenarios with the status SKIPPED (F-38). */
    public int skipped() {
        int n = 0;
        for (Scenario s : scenarios) if (s.status == RunResult.Status.SKIPPED) n++;
        return n;
    }

    /**
     * @param keys {@code keys.get(i)} is the key of {@code verdicts.get(i)}
     */
    public static JobResult of(String label, List<String> keys, List<RunResult> verdicts) {
        return of(label, keys, null, verdicts);
    }

    /**
     * @param dirs {@code dirs.get(i)} is the result folder of {@code verdicts.get(i)}, or null; the list can be null
     */
    public static JobResult of(String label, List<String> keys, List<String> dirs, List<RunResult> verdicts) {
        JobResult j = new JobResult();
        j.label = label;
        for (int i = 0; i < verdicts.size(); i++) {
            RunResult r = verdicts.get(i);
            if (r.startedAt > 0 && (j.startedAt == 0 || r.startedAt < j.startedAt)) j.startedAt = r.startedAt;
            if (r.finishedAt > j.finishedAt) j.finishedAt = r.finishedAt;
            if (j.javaVersion == null) j.javaVersion = r.javaVersion;
            if (j.os == null) j.os = r.os;
            if (j.locale == null) j.locale = r.locale;
            if (j.timeZone == null) j.timeZone = r.timeZone;
            if (j.lookAndFeel == null) j.lookAndFeel = r.lookAndFeel;
            Scenario s = new Scenario();
            s.key = keys.get(i);
            s.dir = dirs == null ? null : dirs.get(i);
            s.name = r.scenarioName;
            s.status = r.status;
            s.note = r.note;
            s.error = r.error;
            s.skipReason = r.skipReason;
            int skippedSteps = 0;
            if (r.warnings != null) s.warnings.addAll(r.warnings);
            for (RunResult.StepResult sr : r.steps) {
                Step st = new Step();
                st.id = sr.stepId;
                st.name = sr.stepName;
                st.group = sr.group;
                st.status = sr.status;
                s.steps.add(st);
                if (sr.status == RunResult.Status.SKIPPED) skippedSteps++;
            }
            if (skippedSteps > 0) s.skippedSteps = skippedSteps;
            j.scenarios.add(s);
        }
        int n = j.skipped();
        if (n > 0) j.skipped = n;
        return j;
    }
}
