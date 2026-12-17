package smoker.cli;

import smoker.core.io.ConfigFile;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.LintFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static smoker.cli.AppLaunch.launch;
import static smoker.cli.CommandOptions.agentConfig;
import static smoker.cli.CommandOptions.checkConditions;
import static smoker.cli.CommandOptions.req;
import static smoker.cli.CommandOptions.stripExt;
import static smoker.cli.CommandOptions.unknownOption;
import static smoker.cli.CommandOptions.withAgentOptions;
import static smoker.cli.RunScenariosCommand.validated;

/** {@code record}: one record session of the application ({@code record --session} is {@link RecordSession}). */
final class RecordCommand {

    private RecordCommand() {
    }

    private static final java.util.Collection<String> RECORD_OPTIONS = withAgentOptions("agent", "app", "scenario");

    static int run(Map<String, String> o) throws Exception {
        if (o.containsKey("session")) return RecordSession.run(o);
        if (o.containsKey("running")) {
            System.err.println("record: --running needs --session");
            return 2;
        }
        String error = unknownOption(o, "record", RECORD_OPTIONS);
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        String conditions = checkConditions(o, "record");
        if (conditions != null) {
            System.err.println(conditions);
            return 2;
        }
        Path agent = Paths.get(req(o, "agent")).toAbsolutePath();
        String jarProblem = CodePage.agentJarProblem("record", agent);
        if (jarProblem != null) {
            System.err.println(jarProblem);
            return 2;
        }
        Path scenario = Paths.get(req(o, "scenario")).toAbsolutePath();
        // The agent continues an existing scenario. Check it here: the agent can only log a wrong file.
        if (Files.exists(scenario)) {
            try {
                validated(scenario);
            } catch (IllegalArgumentException e) {
                System.err.println(e.getMessage());
                return 2;
            }
        }
        // The record log goes beside the scenario: the folder must exist before the application starts.
        try {
            Files.createDirectories(scenario.getParent());
        } catch (IOException e) {
            System.err.println("record: cannot create " + scenario.getParent() + ": " + e);
            return 2;
        }
        LinkedHashMap<String, String> cfg = agentConfig(o, Arrays.asList(scenario), null);
        cfg.put("mode", "record");
        Path log = scenario.getParent().resolve(stripExt(scenario.getFileName().toString()) + ".record.log");
        Path cfgFile = Files.createTempFile("smoker-agent-", ".cfg");
        long started = System.currentTimeMillis();
        int exit;
        try {
            ConfigFile.write(cfgFile, cfg);
            exit = launch(req(o, "app"), agent, cfgFile, null, log, Long.MAX_VALUE);
        } finally {
            Files.deleteIfExists(cfgFile);
        }
        System.out.println("application exited with " + exit + "; scenario file: " + scenario);
        printRecordLint(scenario, started);
        return 0;
    }

    /**
     * Prints the lint summary of the record session (WP-09). Prints nothing when the session did not save: the lint
     * file is then missing or from an earlier session.
     *
     * @param since the start of the session; 2 s less is accepted for a file system with a coarse file time
     */
    static void printRecordLint(Path scenario, long since) {
        Path f = ScenarioFiles.lintPath(scenario);
        try {
            if (!Files.isRegularFile(f) || Files.getLastModifiedTime(f).toMillis() < since - 2000) return;
            LintFile l = Json.read(f, LintFile.class);
            List<smoker.core.model.LintEntry> entries = l == null || l.lint == null
                    ? new ArrayList<smoker.core.model.LintEntry>() : l.lint;
            System.out.println("lint file: " + f);
            System.out.println(Lint.summary(entries));
            System.out.println("table and patch: lint --run " + f.getParent() + " --emit-patch <file>");
        } catch (Exception e) {
            System.err.println("lint: cannot read " + f + ": " + e.getMessage());
        }
    }
}
