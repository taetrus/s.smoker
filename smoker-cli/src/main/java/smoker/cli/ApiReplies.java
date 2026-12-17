package smoker.cli;

import com.google.gson.JsonElement;
import smoker.core.model.LintEntry;
import smoker.core.model.RunResult;

import java.util.ArrayList;
import java.util.List;

/**
 * The reply objects of the web UI API (WP-10, R-53). The classes have the names of the JSON shapes.
 * Gson leaves out a null field and writes a list always. {@link SessionData}, {@link RunViews} and {@link ScenarioViews} fill them.
 */
final class ApiReplies {

    private ApiReplies() {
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
}
