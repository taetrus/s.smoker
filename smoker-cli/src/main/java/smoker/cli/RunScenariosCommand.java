package smoker.cli;

import smoker.core.io.ConfigFile;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Action;
import smoker.core.model.JobResult;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Step;
import smoker.core.report.HtmlReportWriter;
import smoker.core.report.JUnitXmlWriter;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static smoker.cli.AppLaunch.launch;
import static smoker.cli.CommandOptions.agentConfig;
import static smoker.cli.CommandOptions.checkConditions;
import static smoker.cli.CommandOptions.checkLabel;
import static smoker.cli.CommandOptions.isWhole;
import static smoker.cli.CommandOptions.req;
import static smoker.cli.CommandOptions.stripExt;
import static smoker.cli.CommandOptions.unknownOption;
import static smoker.cli.CommandOptions.withAgentOptions;
import static smoker.cli.RunSuiteCommand.reservedName;

/** {@code run --scenarios}: one application run for each scenario, then the reports of the run. */
final class RunScenariosCommand {

    private RunScenariosCommand() {
    }

    private static final java.util.Collection<String> RUN_OPTIONS = withAgentOptions("agent", "app", "scenarios", "out", "strict", "timeout");

    /** Time limit of one application run: startup, one limit per step, plus the timeout of each WAIT_FOR and the time of each WAIT. */
    static long budgetMs(Scenario s) {
        long ms = s.startupTimeoutMs + (s.steps.size() + 1) * (s.stepTimeoutMs + 2000) + 10_000;
        for (Step st : s.steps) {
            if (st.action != null && st.action.type == Action.Type.WAIT_FOR) ms += st.action.waitTimeoutMs();
            if (st.action != null && st.action.type == Action.Type.WAIT) ms += pauseMs(st.action.value);
        }
        return ms;
    }

    /** The time of a WAIT step, at most one day; 0 for a value that is not a number (the step then gives ERROR). */
    private static long pauseMs(String value) {
        try {
            return Math.max(0, Math.min(Long.parseLong(value), 86_400_000L));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static int run(Map<String, String> o) throws Exception {
        String error = unknownOption(o, "run", RUN_OPTIONS);
        if (error == null && o.containsKey("timeout") && !isWhole(o.get("timeout"))) error = "run: --timeout must be a whole number of seconds";
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        String label = o.get("label");
        if (o.containsKey("label") && checkLabel(label) != null) {
            System.err.println(checkLabel(label));
            return 2;
        }
        String conditions = checkConditions(o, "run");
        if (conditions != null) {
            System.err.println(conditions);
            return 2;
        }
        Path agent = Paths.get(req(o, "agent")).toAbsolutePath();
        String jarProblem = CodePage.agentJarProblem("run", agent);
        if (jarProblem != null) {
            System.err.println(jarProblem);
            return 2;
        }
        Path out = Paths.get(o.containsKey("out") ? o.get("out") : "smoker-out").toAbsolutePath();
        List<Path> scenarios = scenarios(req(o, "scenarios"));
        boolean strict = o.containsKey("strict");
        // Check every scenario and golden file before the first application starts.
        Map<Path, Scenario> parsed = new HashMap<Path, Scenario>();
        try {
            for (Path sc : scenarios) {
                parsed.put(sc, validated(sc));
            }
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            return 2;
        }
        String reserved = reservedName(scenarios);
        if (reserved != null) {
            System.err.println(reserved);
            return 2;
        }
        Files.createDirectories(out);
        List<RunResult> results = new ArrayList<RunResult>();
        List<String> keys = new ArrayList<String>();
        List<String> dirs = new ArrayList<String>();
        int failures = 0;
        for (int index = 0; index < scenarios.size(); index++) {
            Path sc = scenarios.get(index);
            String name = stripExt(sc.getFileName().toString());
            Path runDir = out.resolve(name);
            Files.createDirectories(runDir);
            LinkedHashMap<String, String> cfg = agentConfig(o, Arrays.asList(sc.toAbsolutePath()), out);
            cfg.put("mode", "play");
            Path cfgFile = out.resolve("agent-" + (index + 1) + ".cfg");
            ConfigFile.write(cfgFile, cfg);
            Scenario scenario = parsed.get(sc);
            long budgetMs = budgetMs(scenario);
            if (o.containsKey("timeout")) budgetMs = Long.parseLong(o.get("timeout")) * 1000;   // checked in run()

            System.out.println("== " + name);
            // An old result must not look like the result of this run.
            Files.deleteIfExists(runDir.resolve("run-result.json"));
            int exit = launch(req(o, "app"), agent, cfgFile, null, runDir.resolve("app-output.log"), budgetMs);

            RunResult r = resultOf(runDir, name, sc, exit, budgetMs, "app-output.log");
            r.label = label;
            keys.add(name);
            dirs.add(Files.isDirectory(runDir) ? name : null);
            // make screenshot paths relative to the report
            for (RunResult.StepResult s : r.steps) if (s.screenshot != null) s.screenshot = name + "/" + s.screenshot;
            results.add(r);
            boolean ok = r.status == RunResult.Status.PASS || (!strict && r.status == RunResult.Status.NO_GOLDEN);
            if (!ok) failures++;
            printResult(r);
        }
        JUnitXmlWriter.write(out.resolve("junit.xml"), results);
        HtmlReportWriter.write(out.resolve("report.html"), results);
        Json.writeAtomic(out.resolve(JobResult.FILE), JobResult.of(label, keys, dirs, results));
        System.out.println("\n" + results.size() + " scenario(s), " + failures + " failed. Report: " + out.resolve("report.html"));
        return failures == 0 ? 0 : 1;
    }

    /** Prints the verdict of one scenario: status, error, the warnings and each step that did not pass. */
    static void printResult(RunResult r) {
        System.out.println("   " + r.status + (r.error != null ? " \u2014 " + r.error : ""));
        if (r.warnings != null) for (String w : r.warnings) System.out.println("   warning: " + w);
        for (RunResult.StepResult s : r.steps) {
            if (s.status != RunResult.Status.PASS) {
                System.out.println("   " + s.stepId + " " + s.status + (s.error != null ? ": " + s.error : ""));
                for (String d : s.differences) System.out.println("      " + d);
                for (RunResult.LogHit h : s.logHits) System.out.println("      [" + h.source + "] " + h.line);
            }
        }
    }

    /**
     * The result of one run. {@code outputLog} is the name of the output file of the application. The file of the agent has a step in {@code currentStep} and {@code finishedAt} 0 when the
     * application stopped before the end of the run (F-22). The CLI adds the exit code to the error of the exit hook.
     */
    static RunResult resultOf(Path runDir, String name, Path scenario, int exit, long budgetMs, String outputLog)
            throws IOException {
        Path resultFile = runDir.resolve("run-result.json");
        if (!Files.exists(resultFile)) {
            RunResult r = new RunResult();
            r.scenarioName = name;
            r.scenarioFile = scenario.toString();
            r.status = exit == -999 ? RunResult.Status.HANG : RunResult.Status.ERROR;
            r.error = exit == -999 ? "application did not exit within " + budgetMs + " ms (killed)"
                    : "no run-result.json produced; app exit code " + exit + " \u2014 see " + outputLog;
            r.startedAt = r.finishedAt = System.currentTimeMillis();
            return r;
        }
        RunResult r = Json.read(resultFile, RunResult.class);
        if (r.finishedAt == 0) {
            String step = r.currentStep != null ? r.currentStep : "unknown";
            if (exit == -999) {
                r.status = RunResult.Status.HANG;
                r.error = "the application stopped during step " + step + "; killed after " + budgetMs + " ms";
            } else {
                r.status = RunResult.Status.ERROR;
                r.error = "the application stopped during step " + step + "; exit code " + exit;
            }
            r.finishedAt = System.currentTimeMillis();
        } else if (r.error != null && r.error.startsWith("the application exited during step ")) {
            r.error = r.error + "; exit code " + exit;
        }
        return r;
    }

    /**
     * Reads the scenario file and its golden file, so that a wrong file stops the command before the application starts.
     *
     * @throws IllegalArgumentException for the old format, a newer schemaVersion or a wrong structure
     */
    static Scenario validated(Path scenario) throws IOException {
        Scenario sc = ScenarioFiles.readScenario(scenario);
        ScenarioFiles.readGolden(scenario);
        return sc;
    }

    static List<Path> scenarios(String spec) throws IOException {
        List<Path> out = new ArrayList<Path>();
        for (String s : spec.split(File.pathSeparator)) {
            Path p = Paths.get(s);
            if (Files.isDirectory(p)) out.addAll(scenariosIn(p));
            else out.add(p);
        }
        java.util.Collections.sort(out);
        return out;
    }

    /** The scenario files of one folder: {@code *.json} without golden files and lint files, sorted. */
    static List<Path> scenariosIn(Path dir) throws IOException {
        List<Path> out = new ArrayList<Path>();
        DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.json");
        try {
            for (Path f : ds) if (ScenarioFiles.isScenarioFile(f)) out.add(f);
        } finally {
            ds.close();
        }
        java.util.Collections.sort(out);
        return out;
    }
}
