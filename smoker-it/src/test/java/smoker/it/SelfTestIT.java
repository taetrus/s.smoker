package smoker.it;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.BeforeClass;
import org.junit.Test;
import smoker.core.io.ArgCode;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Action;
import smoker.core.model.FieldRule;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The full record-free cycle on the demo application (replaces selftest.sh, F-15).
 * The CLI and the application run in new JVMs. They use the JVM and the locale of this test,
 * so {@code -Plocale-tr} and the JRE that runs Maven also apply to them.
 * Scenario files are copied into the work directory. The test does not change files in the repository.
 */
public class SelfTestIT {

    private static final long PROCESS_TIMEOUT_S = 300;

    private static Path work;
    private static Path cliJar;
    private static Path agentJar;
    private static Path demoJar;
    private static Path demoDir;
    private static String java;

    @BeforeClass
    public static void setUp() throws IOException {
        if (GraphicsEnvironment.isHeadless()) {
            fail("No display. On Linux without a display, run the build under xvfb-run -a.");
        }
        cliJar = existing("smoker.cliJar");
        agentJar = existing("smoker.agentJar");
        demoJar = existing("smoker.demoJar");
        demoDir = existing("smoker.demoDir");
        work = Paths.get(System.getProperty("smoker.workDir")).toAbsolutePath();
        deleteTree(work);
        Files.createDirectories(work);
        java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        String expected = System.getProperty("smoker.expectLocale", "");
        if (!expected.isEmpty()) assertEquals(expected, Locale.getDefault().toLanguageTag());
    }

    @Test
    public void greetScenarioGivesNoGoldenThenPassThenFailAfterAChange() throws Exception {
        Path dir = Files.createDirectories(work.resolve("greet"));
        Path scenario = dir.resolve("greet.json");
        Files.copy(demoDir.resolve("scenarios/greet.json"), scenario);
        Path log = dir.resolve("demo.log");

        // run1: no golden snapshot yet. NO_GOLDEN does not fail the run without --strict.
        Cli run1 = run(scenario, dir.resolve("run1"), log);
        assertEquals(run1.output, 0, run1.exit);
        RunResult r1 = result(dir.resolve("run1/greet"));
        assertEquals(run1.output, RunResult.Status.NO_GOLDEN, r1.status);
        assertStepStatus(r1, "s001", RunResult.Status.NO_GOLDEN);
        assertStepStatus(r1, "s005", RunResult.Status.NO_GOLDEN);
        assertJUnitXmlIsValid(dir.resolve("run1/junit.xml"));

        // approve: the observed state of each step becomes the golden snapshot in greet.golden.json.
        Cli approve = cli("approve", "--run", dir.resolve("run1/greet").toString(), "--scenario", scenario.toString());
        assertEquals(approve.output, 0, approve.exit);
        Path golden = dir.resolve("greet.golden.json");
        assertEquals(golden, ScenarioFiles.goldenPath(scenario));
        assertTrue(approve.output, approve.output.contains("approved 5 step(s) into " + golden));
        assertTrue("missing " + golden, Files.isRegularFile(golden));
        assertFalse("scenario contains expected", read(scenario).contains("\"expected\""));
        assertEquals(Arrays.asList("s001", "s002", "s003", "s004", "s005"), keys(ScenarioFiles.readGolden(scenario)));

        // run2: the same application state gives PASS.
        Cli run2 = run(scenario, dir.resolve("run2"), log);
        assertEquals(run2.output, 0, run2.exit);
        assertEquals(run2.output, RunResult.Status.PASS, result(dir.resolve("run2/greet")).status);
        assertJUnitXmlIsValid(dir.resolve("run2/junit.xml"));
        assertTrue(Files.isRegularFile(dir.resolve("run2/report.html")));

        // A new step has no golden. The steps before it keep their golden and pass.
        Scenario sc = ScenarioFiles.readScenario(scenario);
        sc.steps.add(new Step("s006", "press ESCAPE", Action.key("ESCAPE", 0)));
        Json.write(scenario, sc);
        Cli added = run(scenario, dir.resolve("run-added"), log);
        assertEquals(added.output, 0, added.exit);
        RunResult ra = result(dir.resolve("run-added/greet"));
        for (String id : Arrays.asList("s001", "s002", "s003", "s004", "s005")) assertStepStatus(ra, id, RunResult.Status.PASS);
        assertStepStatus(ra, "s006", RunResult.Status.NO_GOLDEN);

        // A step removed from the scenario leaves the golden file at the next approve.
        sc.steps.remove(sc.findStep("s005"));
        Json.write(scenario, sc);
        Cli approve2 = cli("approve", "--run", dir.resolve("run-added/greet").toString(), "--scenario", scenario.toString());
        assertEquals(approve2.output, 0, approve2.exit);
        LinkedHashMap<String, Snapshot> before = ScenarioFiles.readGolden(scenario);
        assertEquals(Arrays.asList("s001", "s002", "s003", "s004", "s006"), keys(before));

        // run3: select "de" in place of "tr". The golden snapshot for s002 no longer agrees.
        String text = read(scenario);
        String changed = text.replace("\"value\": \"tr\"", "\"value\": \"de\"");
        assertFalse("scenario contains the value tr", changed.equals(text));
        Path regressed = dir.resolve("greet-regressed.json");
        Files.write(regressed, changed.getBytes(StandardCharsets.UTF_8));
        Files.copy(golden, ScenarioFiles.goldenPath(regressed));
        Cli run3 = run(regressed, dir.resolve("run3"), log);
        assertEquals(run3.output, 1, run3.exit);
        RunResult r3 = result(dir.resolve("run3/greet-regressed"));
        assertEquals(run3.output, RunResult.Status.FAIL, r3.status);
        RunResult.StepResult s002 = assertStepStatus(r3, "s002", RunResult.Status.FAIL);
        assertTrue(String.valueOf(s002.differences),
                contains(s002.differences, "CHANGED [#demo.frame]/#demo.lang ", ".text: expected=\"tr\" actual=\"de\""));
        // F-21: the player continues after FAIL, so the steps after s002 also ran.
        for (String id : Arrays.asList("s003", "s004", "s006")) assertStepRan(r3, id);
        assertJUnitXmlIsValid(dir.resolve("run3/junit.xml"));

        // F-35 (R-78): a field rule for the text of the language field skips that difference. Without it s002 fails again.
        Scenario ruled = ScenarioFiles.readScenario(regressed);
        FieldRule fieldRule = new FieldRule();
        fieldRule.path = "#demo\\.lang$";
        fieldRule.attributes.add("text");
        fieldRule.attributes.add("selectedIndex");
        ruled.ignore.fields.add(fieldRule);
        // The other steps show the same language in the greeting and in the table: two more rules, so the whole scenario passes.
        FieldRule resultRule = new FieldRule();
        resultRule.path = "#demo\\.result$";
        resultRule.attributes.add("text");
        ruled.ignore.fields.add(resultRule);
        FieldRule tableRule = new FieldRule();
        tableRule.path = "#demo\\.table$";
        tableRule.attributes.add("cells");
        ruled.ignore.fields.add(tableRule);
        Path ruledFile = dir.resolve("greet-ruled.json");
        Json.write(ruledFile, ruled);
        Files.copy(golden, ScenarioFiles.goldenPath(ruledFile));
        Cli runRuled = run(ruledFile, dir.resolve("run-ruled"), log);
        assertEquals(runRuled.output, 0, runRuled.exit);
        RunResult rr = result(dir.resolve("run-ruled/greet-ruled"));
        assertEquals(runRuled.output, RunResult.Status.PASS, rr.status);
        assertStepStatus(rr, "s002", RunResult.Status.PASS);
        ruled.ignore.fields.clear();
        Json.write(ruledFile, ruled);
        Cli runUnruled = run(ruledFile, dir.resolve("run-unruled"), log);
        assertEquals(runUnruled.output, 1, runUnruled.exit);
        RunResult ru = result(dir.resolve("run-unruled/greet-ruled"));
        RunResult.StepResult s002u = assertStepStatus(ru, "s002", RunResult.Status.FAIL);
        assertTrue(String.valueOf(s002u.differences),
                contains(s002u.differences, "CHANGED [#demo.frame]/#demo.lang ", ".text: expected=\"tr\" actual=\"de\""));

        // R-58: with stopOnFail no step runs after s002, and approve keeps the goldens of the steps that did not run.
        Path guarded = dir.resolve("greet-guarded.json");
        Files.copy(regressed, guarded);
        Files.copy(golden, ScenarioFiles.goldenPath(guarded));
        Cli stop = runWithOptions(null, new String[] {"--stopOnFail", "true"}, guarded, dir.resolve("run-stop"), log);
        assertEquals(stop.output, 1, stop.exit);
        RunResult rs = result(dir.resolve("run-stop/greet-guarded"));
        assertEquals(stop.output, RunResult.Status.FAIL, rs.status);
        assertStepStatus(rs, "s002", RunResult.Status.FAIL);
        assertEquals("startup, s001, s002", 3, rs.steps.size());
        String warning = "stopOnFail: stopped at s002, 3 step(s) did not run";
        assertTrue(rs.warnings.toString(), rs.warnings.contains(warning));
        assertTrue(stop.output, stop.output.contains("warning: " + warning));
        assertTrue(read(dir.resolve("run-stop/report.html")).contains(warning));
        assertTrue(read(dir.resolve("run-stop/job-result.json")).contains(warning));
        assertJUnitXmlIsValid(dir.resolve("run-stop/junit.xml"));
        Cli approveStop = cli("approve", "--run", dir.resolve("run-stop/greet-guarded").toString(), "--scenario", guarded.toString());
        assertEquals(approveStop.output, 0, approveStop.exit);
        LinkedHashMap<String, Snapshot> kept = ScenarioFiles.readGolden(guarded);
        assertEquals(keys(before), keys(kept));
        for (String id : Arrays.asList("s003", "s004", "s006")) {
            assertEquals("golden of " + id, Json.toString(before.get(id)), Json.toString(kept.get(id)));
        }

        // approve --steps s002: only the golden of s002 changes.
        Cli approve3 = cli("approve", "--run", dir.resolve("run3/greet-regressed").toString(),
                "--scenario", regressed.toString(), "--steps", "s002");
        assertEquals(approve3.output, 0, approve3.exit);
        assertTrue(approve3.output, approve3.output.contains("approved 1 step(s) into " + ScenarioFiles.goldenPath(regressed)));
        assertTrue(approve3.output, approve3.output.contains("changed 1 step(s)"));
        assertTrue(approve3.output, approve3.output.contains("  s002: "));
        // The same approve again changes nothing: no step line.
        Cli again = cli("approve", "--run", dir.resolve("run3/greet-regressed").toString(),
                "--scenario", regressed.toString(), "--steps", "s002");
        assertEquals(again.output, 0, again.exit);
        assertTrue(again.output, again.output.contains("changed 0 step(s)"));
        assertFalse(again.output, again.output.contains(" component(s) changed"));
        LinkedHashMap<String, Snapshot> after = ScenarioFiles.readGolden(regressed);
        assertEquals(keys(before), keys(after));
        for (String id : before.keySet()) {
            boolean same = Json.toString(before.get(id)).equals(Json.toString(after.get(id)));
            assertEquals("golden of " + id + " unchanged", !"s002".equals(id), same);
        }

        // One approve of run3 corrects the golden of all steps: the next run gives PASS.
        Cli approve4 = cli("approve", "--run", dir.resolve("run3/greet-regressed").toString(), "--scenario", regressed.toString());
        assertEquals(approve4.output, 0, approve4.exit);
        Cli run5 = run(regressed, dir.resolve("run5"), log);
        assertEquals(run5.output, 0, run5.exit);
        RunResult r5 = result(dir.resolve("run5/greet-regressed"));
        assertEquals(run5.output, RunResult.Status.PASS, r5.status);
        for (String id : Arrays.asList("s001", "s002", "s003", "s004", "s006")) assertStepStatus(r5, id, RunResult.Status.PASS);
    }

    @Test
    public void failingScenariosGiveFailOnALogHitAndHangOnABlockedEdt() throws Exception {
        Path dir = Files.createDirectories(work.resolve("failing"));
        Path scenarios = dir.resolve("scenarios");
        Files.createDirectories(scenarios);
        for (String n : Arrays.asList("empty-name.json", "hang.json", "wait-timeout.json")) {
            Files.copy(demoDir.resolve("scenarios-failing").resolve(n), scenarios.resolve(n), StandardCopyOption.REPLACE_EXISTING);
        }
        Cli run4 = run(scenarios, dir.resolve("run4"), dir.resolve("demo.log"));
        assertEquals(run4.output, 1, run4.exit);

        RunResult empty = result(dir.resolve("run4/empty-name"));
        // The worst step status: s002 gives ERROR.
        assertEquals(run4.output, RunResult.Status.ERROR, empty.status);
        RunResult.StepResult s001 = assertStepStatus(empty, "s001", RunResult.Status.FAIL);
        List<String> lines = new ArrayList<String>();
        for (RunResult.LogHit h : s001.logHits) lines.add(h.source + ":" + h.line);
        assertTrue(String.valueOf(lines), contains(lines, "file:", "greet called with empty name"));
        // F-21: the player continues after the log hit of s001. The action of s002 (doClick on the EDT) throws
        // the exception of the button listener: ERROR (exception thrown by the action).
        RunResult.StepResult s002 = assertStepStatus(empty, "s002", RunResult.Status.ERROR);
        assertTrue(s002.error, s002.error.contains("IllegalStateException: demo exception on EDT"));

        RunResult hang = result(dir.resolve("run4/hang"));
        assertEquals(run4.output, RunResult.Status.HANG, hang.status);
        RunResult.StepResult h1 = assertStepStatus(hang, "s001", RunResult.Status.HANG);
        assertNotNull("thread dump", h1.threadDump);
        assertTrue("thread dump shows the EDT", h1.threadDump.contains("AWT-EventQueue"));
        assertJUnitXmlIsValid(dir.resolve("run4/junit.xml"));

        // R-23a: a WAIT_FOR that does not match in time gives FAIL, with the last value in the difference.
        RunResult timeout = result(dir.resolve("run4/wait-timeout"));
        RunResult.StepResult w2 = assertStepStatus(timeout, "s002", RunResult.Status.FAIL);
        assertTrue(String.valueOf(w2.differences), w2.differences.toString().contains("last value: \"waiting\u2026\""));
    }

    @Test
    public void waitForPassesOnADelayedAnswer() throws Exception {
        Path dir = Files.createDirectories(work.resolve("wait"));
        Path scenario = dir.resolve("wait.json");
        Files.copy(demoDir.resolve("scenarios/wait.json"), scenario);
        Path log = dir.resolve("demo.log");

        // run1: the step before a WAIT_FOR has no snapshot. The WAIT_FOR step has no golden yet.
        Cli run1 = run(scenario, dir.resolve("run1"), log);
        assertEquals(run1.output, 0, run1.exit);
        RunResult r1 = result(dir.resolve("run1/wait"));
        RunResult.StepResult c1 = assertStepStatus(r1, "s001", RunResult.Status.PASS);
        assertEquals("step before WAIT_FOR has no snapshot", null, c1.actual);
        assertStepStatus(r1, "s002", RunResult.Status.NO_GOLDEN);

        Cli approve = cli("approve", "--run", dir.resolve("run1/wait").toString(), "--scenario", scenario.toString());
        assertEquals(approve.output, 0, approve.exit);
        assertTrue(approve.output, approve.output.contains("approved 1 step(s)"));
        assertEquals(Arrays.asList("s002"), keys(ScenarioFiles.readGolden(scenario)));
        assertTrue("golden has the answer", read(ScenarioFiles.goldenPath(scenario)).contains("ready 42"));

        // run2: PASS. The wait is real: the demo answers after 3 s.
        Cli run2 = run(scenario, dir.resolve("run2"), log);
        assertEquals(run2.output, 0, run2.exit);
        RunResult r2 = result(dir.resolve("run2/wait"));
        assertEquals(run2.output, RunResult.Status.PASS, r2.status);
        RunResult.StepResult w2 = assertStepStatus(r2, "s002", RunResult.Status.PASS);
        // The 3 s of the demo start at the click of s001, which comes after the start of s001. The match comes at
        // least 3 s after the click, so the two durations together reach 2900 ms.
        RunResult.StepResult c2 = assertStepStatus(r2, "s001", RunResult.Status.PASS);
        assertTrue("s001+s002 durationMs: " + (c2.durationMs + w2.durationMs), c2.durationMs + w2.durationMs >= 2900);
    }

    @Test
    public void tableScenarioMeetsTheCompletionCriterion() throws Exception {
        Path dir = Files.createDirectories(work.resolve("table"));
        Path scenario = dir.resolve("table.json");
        Files.copy(demoDir.resolve("scenarios/table.json"), scenario);
        Path log = dir.resolve("demo.log");

        // R-25a: a scenario file with 10 steps has fewer than 80 lines.
        assertEquals(10, ScenarioFiles.readScenario(scenario).steps.size());
        assertTrue("table.json lines: " + lines(scenario), lines(scenario) < 80);

        Cli run1 = run(scenario, dir.resolve("run1"), log);
        assertEquals(run1.output, 0, run1.exit);
        Cli approve = cli("approve", "--run", dir.resolve("run1/table").toString(), "--scenario", scenario.toString());
        assertEquals(approve.output, 0, approve.exit);
        // Plan criterion: a golden file for 10 steps has fewer than 150 lines.
        Path golden = ScenarioFiles.goldenPath(scenario);
        assertTrue("table.golden.json lines: " + lines(golden), lines(golden) < 150);

        Cli base = run(scenario, dir.resolve("run-base"), log);
        assertEquals(base.output, 0, base.exit);
        assertEquals(base.output, RunResult.Status.PASS, result(dir.resolve("run-base/table")).status);

        // R-30a: a new unnamed panel causes no difference (mode all).
        // The application logs "extra panel" when it builds the wrapper panel: the PASS is not vacuous.
        Path panelLog = dir.resolve("panel.log");
        Cli panel = run(scenario, dir.resolve("run-panel"), panelLog, "-Ddemo.extraPanel=true");
        assertTrue("option extraPanel had no effect", read(panelLog).contains("extra panel"));
        assertFalse("base run built the extra panel", read(log).contains("extra panel"));
        assertEquals(panel.output, 0, panel.exit);
        assertEquals(panel.output, RunResult.Status.PASS, result(dir.resolve("run-panel/table")).status);
        // R-30a: the same in mode named.
        Path named = dir.resolve("named").resolve("table.json");
        Files.createDirectories(named.getParent());
        Scenario sc = ScenarioFiles.readScenario(scenario);
        sc.compare = "named";
        Json.write(named, sc);
        Cli namedBase = run(named, dir.resolve("run-named-base"), log);
        assertEquals(namedBase.output, 0, namedBase.exit);
        Cli namedApprove = cli("approve", "--run", dir.resolve("run-named-base/table").toString(), "--scenario", named.toString());
        assertEquals(namedApprove.output, 0, namedApprove.exit);
        Path namedLog = dir.resolve("named.log");
        Cli namedPanel = run(named, dir.resolve("run-named"), namedLog, "-Ddemo.extraPanel=true");
        assertTrue("option extraPanel had no effect", read(namedLog).contains("extra panel"));
        assertEquals(namedPanel.output, 0, namedPanel.exit);
        assertEquals(namedPanel.output, RunResult.Status.PASS, result(dir.resolve("run-named/table")).status);

        // R-23b: an incorrect cell value in row 1 causes FAIL.
        Cli bad = run(scenario, dir.resolve("run-bad"), log, "-Ddemo.badCell=true");
        assertEquals(bad.output, 1, bad.exit);
        RunResult rb = result(dir.resolve("run-bad/table"));
        assertEquals(bad.output, RunResult.Status.FAIL, rb.status);
        boolean found = false;
        for (RunResult.StepResult st : rb.steps) {
            for (String d : st.differences) if (d.startsWith("CHANGED [#demo.frame]/#demo.table .cells[0][1]: ")) found = true;
        }
        assertTrue(rb.steps.toString(), found);
    }

    @Test
    public void automaticNamesSurviveARealName() throws Exception {
        Path dir = Files.createDirectories(work.resolve("notes"));
        Path scenario = dir.resolve("notes.json");
        Files.copy(demoDir.resolve("scenarios/notes.json"), scenario);
        Path log = dir.resolve("demo.log");

        // The fields of NotesPanel have no name: the locators use the automatic names.
        Cli run1 = run(scenario, dir.resolve("run1"), log);
        assertEquals(run1.output, 0, run1.exit);
        RunResult r1 = result(dir.resolve("run1/notes"));
        assertEquals(run1.output, RunResult.Status.NO_GOLDEN, r1.status);
        assertStepStatus(r1, "s001", RunResult.Status.NO_GOLDEN);
        assertStepStatus(r1, "s002", RunResult.Status.NO_GOLDEN);
        Cli approve = cli("approve", "--run", dir.resolve("run1/notes").toString(), "--scenario", scenario.toString());
        assertEquals(approve.output, 0, approve.exit);
        assertTrue(read(ScenarioFiles.goldenPath(scenario)).contains("#@NotesPanel.saveButton"));
        Cli run2 = run(scenario, dir.resolve("run2"), log);
        assertEquals(run2.output, 0, run2.exit);
        assertEquals(run2.output, RunResult.Status.PASS, result(dir.resolve("run2/notes")).status);

        // The application adds real names. The locators still find the components.
        // The paths change: each difference is a MISSING or UNEXPECTED path with an automatic or a real name.
        Cli real = run(scenario, dir.resolve("run-real"), log, "-Ddemo.realNames=true");
        assertEquals(real.output, 1, real.exit);
        RunResult rr = result(dir.resolve("run-real/notes"));
        assertEquals(real.output, RunResult.Status.FAIL, rr.status);
        boolean differences = false;
        for (RunResult.StepResult st : rr.steps) {
            assertFalse(real.output + st.error, st.status == RunResult.Status.ERROR);
            for (String d : st.differences) {
                differences = true;
                assertTrue(d, d.startsWith("MISSING ") || d.startsWith("UNEXPECTED "));
                assertTrue(d, d.contains("@NotesPanel.") || d.contains("notes."));
            }
        }
        assertTrue("no difference", differences);
        Cli approveReal = cli("approve", "--run", dir.resolve("run-real/notes").toString(), "--scenario", scenario.toString());
        assertEquals(approveReal.output, 0, approveReal.exit);
        Cli real2 = run(scenario, dir.resolve("run-real2"), log, "-Ddemo.realNames=true");
        assertEquals(real2.output, 0, real2.exit);
        assertEquals(real2.output, RunResult.Status.PASS, result(dir.resolve("run-real2/notes")).status);

        // The lint of the first run proposes the real name that the application uses.
        Path patch = dir.resolve("notes.patch");
        Cli lint = cli("lint", "--run", dir.resolve("run1").toString(), "--emit-patch", patch.toString());
        assertEquals(lint.output, 0, lint.exit);
        assertTrue(lint.output, lint.output.contains("notes.btn.save"));
        assertTrue(lint.output, Pattern.compile("(?m)^\\d+ unnamed interactive component\\(s\\)").matcher(lint.output).find());
        assertTrue(read(patch), read(patch).contains("saveButton.setName(\"notes.btn.save\");"));
    }

    /** WP-07 (F-18, R-41): the baseline fails only for a result that it does not hold. */
    @Test
    public void lintBaselineFailsOnlyForANewResult() throws Exception {
        Path dir = Files.createDirectories(work.resolve("lint-baseline"));
        Path scenario = dir.resolve("notes.json");
        Files.copy(demoDir.resolve("scenarios/notes.json"), scenario);
        Cli run1 = run(scenario, dir.resolve("run1"), dir.resolve("demo.log"));
        assertEquals(run1.output, 0, run1.exit);
        Path baseline = dir.resolve("lint-baseline.json");
        Cli write = cli("lint", "--run", dir.resolve("run1").toString(), "--write-baseline", baseline.toString());
        assertEquals(write.output, 0, write.exit);
        Cli same = cli("lint", "--run", dir.resolve("run1").toString(), "--baseline", baseline.toString());
        assertEquals(same.output, 0, same.exit);
        assertTrue(same.output, same.output.contains(" 0 new, 0 baseline entries not found"));
        JsonObject tree = Json.readTree(baseline).getAsJsonObject();
        JsonArray entries = tree.getAsJsonArray("entries");
        assertTrue(tree.toString(), entries.size() > 1);
        entries.remove(0);
        Json.write(baseline, tree);
        Cli fewer = cli("lint", "--run", dir.resolve("run1").toString(), "--baseline", baseline.toString());
        assertEquals(fewer.output, 1, fewer.exit);
        assertTrue(fewer.output, fewer.output.contains(" 1 new, 0 baseline entries not found"));
    }

    @Test
    public void recorderTypesReplayOnTheDemo() throws Exception {
        Path dir = Files.createDirectories(work.resolve("recorder"));
        Path scenario = dir.resolve("recorder.json");
        Files.copy(demoDir.resolve("scenarios-recorder/recorder.json"), scenario);
        Path log = dir.resolve("demo.log");
        String panel = "-Ddemo.recorderPanel=true";

        Cli run1 = run(scenario, dir.resolve("run1"), log, panel);
        assertEquals(run1.output, 0, run1.exit);
        RunResult r1 = result(dir.resolve("run1/recorder"));
        for (int i = 1; i <= 9; i++) assertStepStatus(r1, String.format("s%03d", i), RunResult.Status.NO_GOLDEN);
        Cli approve = cli("approve", "--run", dir.resolve("run1/recorder").toString(), "--scenario", scenario.toString());
        assertEquals(approve.output, 0, approve.exit);

        LinkedHashMap<String, Snapshot> golden = ScenarioFiles.readGolden(scenario);
        assertEquals("opened Main.java", nodeText(golden.get("s002"), "demo.picked"));
        assertEquals("menu docs", nodeText(golden.get("s004"), "demo.picked"));
        assertEquals("total 10", nodeText(golden.get("s005"), "demo.total"));
        assertEquals("total 0", nodeText(golden.get("s008"), "demo.total"));
        boolean selected = false;
        for (NodeSnapshot n : golden.get("s001").nodes) {
            if ("demo.tree".equals(n.name) && Integer.valueOf(2).equals(n.selectedIndex)) selected = true;
        }
        assertTrue("tree selectedIndex 2 in s001", selected);
        // The snapshot of a spinner has its text (README, "Scenario file": spinner node).
        assertEquals("7", nodeText(golden.get("s009"), "demo.count"));

        Cli run2 = run(scenario, dir.resolve("run2"), log, panel);
        assertEquals(run2.output, 0, run2.exit);
        RunResult r2 = result(dir.resolve("run2/recorder"));
        assertEquals(run2.output, RunResult.Status.PASS, r2.status);
        for (int i = 1; i <= 9; i++) assertStepStatus(r2, String.format("s%03d", i), RunResult.Status.PASS);
        String report = read(dir.resolve("run2/report.html"));
        assertEquals(3, countOf(report, "<tr class='group'>"));
        assertTrue(report.contains("Tree"));
        assertTrue(report.contains("Table"));
        assertTrue(report.contains("Spinner"));

        // A changed value in s005 gives a difference in demo.total.
        Path changed = dir.resolve("changed").resolve("recorder.json");
        Files.createDirectories(changed.getParent());
        Scenario sc = ScenarioFiles.readScenario(scenario);
        sc.findStep("s005").action.value = "9";
        Json.write(changed, sc);
        Files.copy(ScenarioFiles.goldenPath(scenario), ScenarioFiles.goldenPath(changed));
        Cli run3 = run(changed, dir.resolve("run3"), log, panel);
        assertEquals(run3.output, 1, run3.exit);
        RunResult.StepResult s005 = assertStepStatus(result(dir.resolve("run3/recorder")), "s005", RunResult.Status.FAIL);
        boolean total = false;
        for (String d : s005.differences) if (d.contains("demo.total")) total = true;
        assertTrue(s005.differences.toString(), total);

        // A value that the cell editor refuses gives ERROR.
        Path bad = dir.resolve("bad-cell.json");
        Files.copy(demoDir.resolve("scenarios-failing-recorder/bad-cell.json"), bad);
        Cli runBad = run(bad, dir.resolve("run-bad"), log, panel);
        RunResult.StepResult b = assertStepStatus(result(dir.resolve("run-bad/bad-cell")), "s001", RunResult.Status.ERROR);
        assertTrue(runBad.output + b.error, b.error.contains("the cell editor refused the value \"abc\""));
    }

    @Test
    public void localeAndTimeZoneFromTheConfiguration() throws Exception {
        Path dir = Files.createDirectories(work.resolve("locale"));
        Path scenario = dir.resolve("locale.json");
        Files.copy(demoDir.resolve("scenarios-locale/locale.json"), scenario);
        Files.copy(ScenarioFiles.goldenPath(demoDir.resolve("scenarios-locale/locale.json")), ScenarioFiles.goldenPath(scenario));
        assertEquals("1 January 1970 14:00  1,234,567", nodeText(ScenarioFiles.readGolden(scenario).get("s001"), "demo.localeText"));
        Path log = dir.resolve("demo.log");
        String panel = "-Ddemo.localePanel=true";
        // The OS locale of the PC: the demo JVM gets tr_TR and Istanbul. The options of the test JVM come first; these come last.
        String[] turkishPc = {panel, "-Duser.language=tr", "-Duser.country=TR", "-Duser.timezone=Europe/Istanbul"};
        String[] enUtc = {"--locale", "en-US", "--timeZone", "UTC"};

        // The keys give the same text on the default PC and on a Turkish PC.
        Cli run1 = runWithOptions(null, enUtc, scenario, dir.resolve("run1"), log, panel);
        assertEquals(run1.output, 0, run1.exit);
        RunResult r1 = result(dir.resolve("run1/locale"));
        assertEquals(run1.output, RunResult.Status.PASS, r1.status);
        assertEquals("en-US", r1.locale);
        assertEquals("UTC", r1.timeZone);
        assertTrue(String.valueOf(r1.warnings), r1.warnings.isEmpty());
        Cli run2 = runWithOptions(null, enUtc, scenario, dir.resolve("run2"), log, turkishPc);
        assertEquals(run2.output, 0, run2.exit);
        assertEquals(run2.output, RunResult.Status.PASS, result(dir.resolve("run2/locale")).status);

        // Without the keys a Turkish PC gives another text: the keys are what makes the run independent of the PC.
        Cli run3 = runWithOptions(null, new String[0], scenario, dir.resolve("run3"), log, turkishPc);
        assertEquals(run3.output, 1, run3.exit);
        RunResult.StepResult s001 = assertStepStatus(result(dir.resolve("run3/locale")), "s001", RunResult.Status.FAIL);
        assertTrue(s001.differences.toString(), s001.differences.toString().contains("demo.localeText"));
        // The keys reach the application: tr-TR and Istanbul give a difference on a PC with en-US.
        Cli run4 = runWithOptions(null, new String[] {"--locale", "tr-TR", "--timeZone", "Europe/Istanbul"}, scenario,
                dir.resolve("run4"), log, panel);
        assertEquals(run4.output, 1, run4.exit);
        RunResult.StepResult s4 = assertStepStatus(result(dir.resolve("run4/locale")), "s001", RunResult.Status.FAIL);
        assertTrue(s4.differences.toString(), s4.differences.toString().contains("demo.localeText"));

        // A wrong time zone reaches the agent: the scenario gives ERROR. A wrong window size stops the CLI.
        Cli badZone = runWithOptions(null, new String[] {"--locale", "en-US", "--timeZone", "Mars/Phobos"}, scenario,
                dir.resolve("run-zone"), log, panel);
        assertEquals(badZone.output, 1, badZone.exit);
        // The agent stops the application with exit code 2, so the scenario has no run-result.json.
        String zoneJob = read(dir.resolve("run-zone/job-result.json"));
        assertTrue(zoneJob, zoneJob.contains("\"status\": \"ERROR\"") && zoneJob.contains("app exit code 2"));
        assertTrue(read(dir.resolve("run-zone/locale/app-output.log")), read(dir.resolve("run-zone/locale/app-output.log")).contains("[smoker] fatal:"));
        Cli badSize = runWithOptions(null, new String[] {"--windowSize", "big"}, scenario, dir.resolve("run-size"), log, panel);
        assertEquals(badSize.output, 2, badSize.exit);
    }

    /** WP-07, R-40a: the release guard finds the agent option of the smoke tester in an .ini file. */
    @Test
    public void checkReleaseFindsTheAgentOption() throws Exception {
        Path dir = Files.createTempDirectory(work, "release");
        Path product = Files.createDirectories(dir.resolve("product"));
        Path ini = product.resolve("eclipse.ini");
        Files.write(ini, Arrays.asList("-vmargs", "-Xmx1g", "-javaagent:" + agentJar + "=config=x.cfg"), StandardCharsets.ISO_8859_1);
        Cli hit = cli("check-release", product.toString());
        assertEquals(hit.output, 1, hit.exit);
        assertTrue(hit.output, hit.output.contains("eclipse.ini:3: -javaagent:"));
        Files.write(ini, Arrays.asList("-vmargs", "-Xmx1g"), StandardCharsets.ISO_8859_1);
        Cli clean = cli("check-release", product.toString());
        assertEquals(clean.output, 0, clean.exit);
        assertTrue(clean.output, clean.output.contains("1 file(s) checked, no agent option"));
    }

    private static String nodeText(Snapshot s, String name) {
        assertNotNull("no golden snapshot", s);
        for (NodeSnapshot n : s.nodes) if (name.equals(n.name)) return n.text;
        fail("no node " + name);
        return null;
    }

    private static int countOf(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length())) n++;
        return n;
    }

    @Test
    public void logScenarioGivesOneHitForEachEvent() throws Exception {
        Path dir = Files.createDirectories(work.resolve("log"));
        Path scenario = dir.resolve("log.json");
        Files.copy(demoDir.resolve("scenarios-log/log.json"), scenario);
        Cli run1 = run(scenario, dir.resolve("run1"), dir.resolve("demo.log"), "-Ddemo.logPanel=true");
        RunResult r = result(dir.resolve("run1/log"));
        // R-12a: a JUL error with a 40-line stack trace is one hit with the whole text.
        RunResult.StepResult s001 = assertStepStatus(r, "s001", RunResult.Status.FAIL);
        assertEquals(run1.output + s001.logHits, 1, s001.logHits.size());
        RunResult.LogHit h = s001.logHits.get(0);
        assertEquals("file:demo.log", h.source);
        assertTrue(h.text, h.text.contains("trace demo"));
        assertEquals(h.text, 40, countTraceLines(h.text));
        // R-10a: "Error count 0 of 3" and "Exception handler ready" are no hits.
        RunResult.StepResult s002 = assertStepStatus(r, "s002", RunResult.Status.NO_GOLDEN);
        assertEquals(String.valueOf(s002.logHits), 0, s002.logHits.size());
        // printStackTrace writes to stderr: one hit for the whole trace.
        RunResult.StepResult s003 = assertStepStatus(r, "s003", RunResult.Status.FAIL);
        assertEquals(run1.output + s003.logHits, 1, s003.logHits.size());
        assertEquals("stderr", s003.logHits.get(0).source);
    }

    @Test
    public void exitInAStepNamesTheStep() throws Exception {
        Path dir = Files.createDirectories(work.resolve("exit"));
        Path scenario = dir.resolve("exit.json");
        Files.copy(demoDir.resolve("scenarios-log/exit.json"), scenario);
        Cli run1 = run(scenario, dir.resolve("run1"), dir.resolve("demo.log"), "-Ddemo.logPanel=true");
        assertEquals(run1.output, 1, run1.exit);
        assertTrue(run1.output, run1.output.contains("exit code 7"));
        RunResult r = result(dir.resolve("run1/exit"));
        assertEquals(run1.output, RunResult.Status.ERROR, r.status);
        assertEquals("s001", r.currentStep);
        assertTrue(r.error, r.error.contains("during step s001"));
        RunResult.StepResult s001 = assertStepStatus(r, "s001", RunResult.Status.ERROR);
        boolean found = false;
        for (RunResult.LogHit h : s001.logHits) {
            if (h.source.endsWith("file:demo.log") && h.text.contains("exit on purpose")) found = true;
        }
        assertTrue(String.valueOf(s001.logHits), found);
    }

    @Test
    public void equinoxErrorAtStartupGivesFail() throws Exception {
        Path dir = Files.createDirectories(work.resolve("equinox"));
        Path scenario = dir.resolve("greet.json");
        Files.copy(demoDir.resolve("scenarios/greet.json"), scenario);
        Cli run1 = run(scenario, dir.resolve("run1"), dir.resolve("demo.log"), "-Ddemo.equinoxError=true");
        RunResult r = result(dir.resolve("run1/greet"));
        RunResult.StepResult startup = assertStepStatus(r, "startup", RunResult.Status.FAIL);
        assertEquals(run1.output + startup.logHits, 4, startup.logHits.size());
        int frameworkEvents = 0;
        for (RunResult.LogHit h : startup.logHits) {
            assertEquals("stdout", h.source);
            if (h.text.contains("FrameworkEvent ERROR")) frameworkEvents++;
        }
        assertEquals(String.valueOf(startup.logHits), 2, frameworkEvents);
        for (RunResult.StepResult s : r.steps) assertFalse("s001 ran", "s001".equals(s.stepId));
    }

    /** R-39: the configuration file carries a folder name with ';', ' ' and '='. The compare itself is not the point. */
    @Test
    public void outFolderWithSemicolonAndSpacesWorks() throws Exception {
        Path dir = Files.createDirectories(work.resolve("odd-out"));
        Path scenario = dir.resolve("greet.json");
        Files.copy(demoDir.resolve("scenarios/greet.json"), scenario);
        Path out = dir.resolve("out;1 a=b");
        Cli run1 = run(scenario, out, dir.resolve("demo.log"));
        Path resultFile = out.resolve("greet/run-result.json");
        assertTrue(run1.output, Files.exists(resultFile));
        assertTrue(run1.output, Files.exists(out.resolve("agent-1.cfg")));
        RunResult.Status status = result(out.resolve("greet")).status;
        assertTrue(run1.output, status == RunResult.Status.PASS || status == RunResult.Status.NO_GOLDEN);
    }

    /** WP-05, F-10: the stage 1 closes the frame, the demo deletes its lock file, and the stop ends without System.exit. */
    @Test
    public void cleanStopRemovesTheLockFile() throws Exception {
        Path dir = Files.createDirectories(work.resolve("stop-clean"));
        Path scenario = dir.resolve("greet.json");
        Files.copy(demoDir.resolve("scenarios/greet.json"), scenario);
        Path lock = dir.resolve("lock");
        Cli run1 = run(scenario, dir.resolve("run1"), dir.resolve("demo.log"), "-Ddemo.lockFile=" + quote(lock.toString()));
        assertFalse(run1.output, Files.exists(lock));
        String appOutput = read(dir.resolve("run1/greet/app-output.log"));
        assertTrue(appOutput, appOutput.contains("[smoker] stop: closing the windows"));
        assertFalse(appOutput, appOutput.contains("stop: System.exit"));
    }

    /** WP-05, F-10: the application ignores WINDOW_CLOSING. The stop ends with System.exit, and the result stays complete. */
    @Test
    public void blockedCloseEndsWithExit() throws Exception {
        Path dir = Files.createDirectories(work.resolve("stop-blocked"));
        Path scenario = dir.resolve("greet.json");
        Files.copy(demoDir.resolve("scenarios/greet.json"), scenario);
        Path lock = dir.resolve("lock");
        Cli run1 = runWithStopTimeout("1000", scenario, dir.resolve("run1"), dir.resolve("demo.log"),
                "-Ddemo.lockFile=" + quote(lock.toString()), "-Ddemo.ignoreClose=true");
        assertTrue(run1.output, Files.exists(lock));
        assertTrue(run1.output, result(dir.resolve("run1/greet")).finishedAt > 0);
        String appOutput = read(dir.resolve("run1/greet/app-output.log"));
        assertTrue(appOutput, appOutput.contains("[smoker] stop: System.exit("));
    }

    @Test
    public void approveWithoutRunResultGivesExitCode2() throws Exception {
        Path dir = Files.createDirectories(work.resolve("approve-empty"));
        Path scenario = dir.resolve("greet.json");
        Files.copy(demoDir.resolve("scenarios/greet.json"), scenario);
        Path empty = Files.createDirectories(dir.resolve("empty-run"));
        Cli approve = cli("approve", "--run", empty.toString(), "--scenario", scenario.toString());
        assertEquals(approve.output, 2, approve.exit);
    }


    // ---- WP-05: suite mode (R-36, R-37) -------------------------------------------------------

    /** R-36: 20 scenarios run in one application start; a reset scenario puts the state back between them. */
    @Test
    public void suiteOfTwentyUsesOneStart() throws Exception {
        Path dir = Files.createDirectories(work.resolve("suite-twenty"));
        Path scenarios = Files.createDirectories(dir.resolve("scenarios"));
        List<String> names = new ArrayList<String>();
        for (int i = 1; i <= 20; i++) {
            String name = String.format(Locale.ROOT, "copy-%02d", i);
            names.add(name);
            String text = read(demoDir.resolve("suite/short.json")).replace("\"name\": \"short\"", "\"name\": \"" + name + "\"");
            Files.write(scenarios.resolve(name + ".json"), text.getBytes(StandardCharsets.UTF_8));
        }
        Path reset = dir.resolve("reset.json");
        Files.copy(demoDir.resolve("suite/reset.json"), reset);
        Map<String, Object> suite = suiteBase(dir, suiteApp(dir), "screenshots", "off");
        suite.put("resetScenario", reset.toString());
        suite.put("scenarios", Arrays.asList(scenarios.toString()));
        Path suiteFile = writeSuite(dir.resolve("suite.json"), suite);

        long t0 = System.currentTimeMillis();
        Cli run1 = cli("run", "--agent", agentJar.toString(), "--suite", suiteFile.toString(), "--out", dir.resolve("out").toString());
        assertEquals(run1.output, 0, run1.exit);
        JsonObject r1 = suiteResult(dir.resolve("out"));
        assertEquals(run1.output, 1, r1.get("applicationStarts").getAsInt());
        for (String n : names) assertEntry(run1.output, r1, n, "NO_GOLDEN", 1, null);
        for (String n : names) {
            Cli approve = cli("approve", "--run", dir.resolve("out").resolve(n).toString(), "--scenario", scenarios.resolve(n + ".json").toString());
            assertEquals(approve.output, 0, approve.exit);
        }

        Cli run2 = cli("run", "--agent", agentJar.toString(), "--suite", suiteFile.toString(), "--out", dir.resolve("out").toString());
        assertEquals(run2.output, 0, run2.exit);
        JsonObject r2 = suiteResult(dir.resolve("out"));
        assertEquals(run2.output, 1, r2.get("applicationStarts").getAsInt());
        for (String n : names) assertEntry(run2.output, r2, n, "PASS", 1, null);
        assertTrue(run2.output, run2.output.contains("application starts: 1"));
        System.out.println("suiteOfTwentyUsesOneStart: " + (System.currentTimeMillis() - t0) + " ms");
    }

    /** F-03: a scenario that fails in a shared JVM runs again in a new JVM; the PASS there is the verdict, with a note. */
    @Test
    public void sharedFailureIsRetriedInANewJvm() throws Exception {
        Path dir = Files.createDirectories(work.resolve("suite-retry"));
        Path a = dir.resolve("a.json");
        Path b = dir.resolve("b.json");
        Files.copy(demoDir.resolve("suite/shared-a.json"), a);
        Files.copy(demoDir.resolve("suite/shared-b.json"), b);
        // The golden of b comes from a run of b alone: the name field is empty.
        Cli alone = run(b, dir.resolve("alone"), dir.resolve("alone.log"));
        assertEquals(alone.output, 0, alone.exit);
        Cli approve = cli("approve", "--run", dir.resolve("alone/b").toString(), "--scenario", b.toString());
        assertEquals(approve.output, 0, approve.exit);

        Map<String, Object> suite = suiteBase(dir, suiteApp(dir), "screenshots", "off");
        suite.put("scenarios", Arrays.asList(a.toString(), b.toString()));
        Path suiteFile = writeSuite(dir.resolve("suite.json"), suite);
        long t0 = System.currentTimeMillis();
        Cli run = cli("run", "--agent", agentJar.toString(), "--suite", suiteFile.toString(), "--out", dir.resolve("out").toString());
        assertEquals(run.output, 0, run.exit);
        JsonObject r = suiteResult(dir.resolve("out"));
        assertEquals(run.output, 2, r.get("applicationStarts").getAsInt());
        assertEntry(run.output, r, "a", "NO_GOLDEN", 1, null);
        assertEntry(run.output, r, "b", "PASS", 2, "failed in a shared JVM, passed in a new JVM");
        assertTrue(run.output, Files.isDirectory(dir.resolve("out/b.shared")));
        assertEquals(RunResult.Status.FAIL, result(dir.resolve("out/b.shared")).status);
        assertEquals(RunResult.Status.PASS, result(dir.resolve("out/b")).status);
        assertTrue(run.output, run.output.contains("application starts: 2"));
        System.out.println("sharedFailureIsRetriedInANewJvm: " + (System.currentTimeMillis() - t0) + " ms");
    }

    /** R-37: the simulator starts before the scenarios, the reset command resets it, the after commands end it. */
    @Test
    public void simulatorRunsBeforeResetAndAfter() throws Exception {
        List<Integer> ports = new ArrayList<Integer>();
        try {
            simulatorCheck(ports);
        } finally {
            // A CLI timeout must not leave the simulator JVM: it locks smoker-demo.jar on the Windows runner.
            for (int port : ports) quitSimulator(port);
        }
    }

    private void simulatorCheck(List<Integer> ports) throws Exception {
        Path dir = Files.createDirectories(work.resolve("suite-sim"));
        Path scenarios = Files.createDirectories(dir.resolve("scenarios"));
        Files.copy(demoDir.resolve("suite/sim-a.json"), scenarios.resolve("sim-a.json"));
        Files.copy(demoDir.resolve("suite/sim-b.json"), scenarios.resolve("sim-b.json"));
        Files.write(scenarios.resolve("bad.json"),
                read(demoDir.resolve("suite/sim-a.json")).replace("\"name\": \"sim-a\"", "\"name\": \"bad\"").getBytes(StandardCharsets.UTF_8));
        Path marker = dir.resolve("after-marker");
        Path out = dir.resolve("out");

        // run1: no golden. The counter is 1 for each scenario, because the reset command runs between them.
        int port1 = freePort();
        ports.add(port1);
        Cli run1 = cli("run", "--agent", agentJar.toString(), "--suite", simSuite(dir, scenarios, port1, marker).toString(), "--out", out.toString());
        assertEquals(run1.output, 0, run1.exit);
        assertEquals(run1.output, 1, suiteResult(out).get("applicationStarts").getAsInt());
        for (String n : Arrays.asList("sim-a", "sim-b", "bad")) {
            assertEntry(run1.output, suiteResult(out), n, "NO_GOLDEN", 1, null);
            Cli approve = cli("approve", "--run", out.resolve(n).toString(), "--scenario", scenarios.resolve(n + ".json").toString());
            assertEquals(approve.output, 0, approve.exit);
        }
        assertTrue("after marker of run1", Files.exists(marker));
        assertSimulatorStopped(port1);
        // The golden of bad expects the counter 9: the scenario fails in each JVM.
        Path badGolden = ScenarioFiles.goldenPath(scenarios.resolve("bad.json"));
        String golden = read(badGolden);
        String changed = golden.replaceFirst("\"text\": \"1\"", "\"text\": \"9\"");
        assertFalse("golden of bad has no text 1: " + golden, changed.equals(golden));
        Files.write(badGolden, changed.getBytes(StandardCharsets.UTF_8));
        Files.delete(marker);

        long t0 = System.currentTimeMillis();
        int port2 = freePort();
        ports.add(port2);
        Cli run2 = cli("run", "--agent", agentJar.toString(), "--suite", simSuite(dir, scenarios, port2, marker).toString(), "--out", out.toString());
        assertEquals(run2.output, 1, run2.exit);
        JsonObject r = suiteResult(out);
        assertEntry(run2.output, r, "sim-a", "PASS", 1, null);
        assertEntry(run2.output, r, "bad", "FAIL", 2, "failed in a shared JVM and in a new JVM");
        assertEntry(run2.output, r, "sim-b", "PASS", 1, null);
        // Start 1: sim-a, bad (fails). Start 2: the retry of bad (fails again). Start 3: sim-b. The CLI resets the
        // simulator before starts 2 and 3: without it sim-b would read the counter 2 and fail.
        assertEquals(run2.output, 3, r.get("applicationStarts").getAsInt());
        assertEquals(run2.output, 0, r.getAsJsonArray("commandErrors").size());
        assertTrue("after marker of run2", Files.exists(marker));
        assertSimulatorStopped(port2);
        System.out.println("simulatorRunsBeforeResetAndAfter run2: " + (System.currentTimeMillis() - t0) + " ms");
    }

    /** A before command with exit code 1 stops the suite with exit code 2. The after commands still run. */
    @Test
    public void failingBeforeGivesExitCode2() throws Exception {
        Path dir = Files.createDirectories(work.resolve("suite-before"));
        Path a = dir.resolve("a.json");
        Files.copy(demoDir.resolve("suite/shared-a.json"), a);
        Path marker = dir.resolve("after-marker");
        Map<String, Object> suite = suiteBase(dir, suiteApp(dir), "screenshots", "off");
        suite.put("before", Arrays.asList(command(simulator("--exit 1"))));
        suite.put("after", Arrays.asList(command(simulator("--touch " + quote(marker.toString())))));
        suite.put("scenarios", Arrays.asList(a.toString()));
        Path out = dir.resolve("out");
        Cli run = cli("run", "--agent", agentJar.toString(), "--suite", writeSuite(dir.resolve("suite.json"), suite).toString(), "--out", out.toString());
        assertEquals(run.output, 2, run.exit);
        assertFalse(run.output, Files.exists(out.resolve("agent-1.cfg")));
        assertTrue(run.output, Files.exists(marker));
        assertEquals(run.output, 0, suiteResult(out).get("applicationStarts").getAsInt());
        assertTrue(run.output, suiteResult(out).getAsJsonArray("commandErrors").toString().contains("before[1]"));
    }

    /** WP-07 (R-41, R-42): two labeled jobs, merged three times into one page with a history of 3 runs. */
    @Test
    public void matrixReportJoinsTwoJobs() throws Exception {
        Path dir = Files.createDirectories(work.resolve("matrix"));
        Path scenario = dir.resolve("greet.json");
        Files.copy(demoDir.resolve("scenarios/greet.json"), scenario);
        Path log = dir.resolve("demo.log");
        Cli first = run(scenario, dir.resolve("first"), log);
        assertEquals(first.output, 0, first.exit);
        Cli approve = cli("approve", "--run", dir.resolve("first/greet").toString(), "--scenario", scenario.toString());
        assertEquals(approve.output, 0, approve.exit);

        for (String label : Arrays.asList("a", "b")) {
            Cli job = runLabeled(label, scenario, dir.resolve(label), log);
            assertEquals(job.output, 0, job.exit);
            JsonObject jobResult = Json.readTree(dir.resolve(label).resolve("job-result.json")).getAsJsonObject();
            assertEquals(label, jobResult.get("label").getAsString());
        }

        Path merged = dir.resolve("merged");
        Path history = dir.resolve("h.json");
        for (String id : Arrays.asList("1", "2", "3")) {
            Cli merge = cli("report", "--merge", dir.resolve("a").toString(), dir.resolve("b").toString(),
                    "--out", merged.toString(), "--history", history.toString(), "--run-id", id, "--ref", "master");
            assertEquals(merge.output, 0, merge.exit);
        }
        String html = read(merged.resolve("report.html"));
        assertTrue(html, html.contains("<th>a</th>"));
        assertTrue(html, html.contains("<th>b</th>"));
        assertTrue(html, html.contains("href='../a/report.html#"));
        assertTrue(html, html.contains("href='../b/report.html#"));
        assertTrue(html, html.contains("Last 20 runs: a"));
        assertEquals(3, Json.readTree(history).getAsJsonObject().getAsJsonArray("runs").size());
        // Column a, first step s001: one letter for each of the 3 runs, all P.
        java.util.regex.Matcher row = Pattern.compile("<td class='step'>s001[^<]*</td><td class='PASS'>.*?</td><td>((?:<span[^>]*>P</span>){3})</td>")
                .matcher(html);
        assertTrue(html, row.find());
    }

    /**
     * WP-10 (R-50 to R-53): a session keeps its runs, the ui command shows them and keeps its protection,
     * and a third run with keepRuns 1 leaves one run folder.
     */
    @Test
    public void sessionKeepsRunsAndTheUiShowsThem() throws Exception {
        Path session = Files.createDirectories(work.resolve("session-demo"));
        Path scenario = Files.createDirectories(session.resolve("scenarios")).resolve("short.json");
        Files.copy(demoDir.resolve("suite/short.json"), scenario);
        Map<String, Object> suite = suiteBase(session, suiteApp(session), "screenshots", "off");
        suite.put("scenarios", Arrays.asList("scenarios"));
        writeSuite(session.resolve("suite.json"), suite);
        writeSession(session, 20);
        Path runs = session.resolve("runs");

        Path home = Files.createDirectories(work.resolve("ui-home"));
        Set<String> none = new HashSet<String>();
        Cli run1 = runSession(session, home);
        assertEquals(run1.output, 0, run1.exit);
        Path first = newRunFolder(runs, none);
        assertEquals(run1.output, "NO_GOLDEN", Json.readTree(first.resolve("short").resolve("run-result.json"))
                .getAsJsonObject().get("status").getAsString());
        Cli approve = cli("approve", "--run", first.resolve("short").toString(), "--scenario", scenario.toString());
        assertEquals(approve.output, 0, approve.exit);

        Set<String> afterFirst = folderNames(runs);
        Cli run2 = runSession(session, home);
        assertEquals(run2.output, 0, run2.exit);
        Path second = newRunFolder(runs, afterFirst);
        assertEquals(run2.output, "PASS", Json.readTree(second.resolve("short").resolve("run-result.json"))
                .getAsJsonObject().get("status").getAsString());
        assertEquals(2, folderNames(runs).size());
        for (Path r : Arrays.asList(first, second)) {
            JsonArray scenarios = Json.readTree(r.resolve("job-result.json")).getAsJsonObject().getAsJsonArray("scenarios");
            boolean found = false;
            for (JsonElement e : scenarios) {
                if ("short".equals(e.getAsJsonObject().get("name").getAsString())) {
                    assertEquals("short", e.getAsJsonObject().get("dir").getAsString());
                    found = true;
                }
            }
            assertTrue("scenario short in " + r, found);
        }
        Cli lint = cli("lint", "--session", session.toString());
        assertEquals(lint.output, 0, lint.exit);

        int[] port = new int[1];
        String[] token = new String[1];
        Process ui = startUi(home, session, port, token);
        try {
            String tokenHeader = "X-Smoker-Token: " + token[0];
            String[] noToken = http(port[0], "GET", "/api/v1/sessions", null);
            assertEquals(noToken[1], "401", noToken[0]);
            String[] list = http(port[0], "GET", "/api/v1/sessions", null, tokenHeader);
            assertEquals(list[1], "200", list[0]);
            JsonArray sessions = new com.google.gson.JsonParser().parse(list[1]).getAsJsonArray();
            assertEquals(list[1], 1, sessions.size());
            JsonObject entry = sessions.get(0).getAsJsonObject();
            assertEquals(list[1], "demo", entry.get("name").getAsString());
            assertEquals(list[1], "PASS", entry.getAsJsonObject("lastRun").get("status").getAsString());

            String[] step = http(port[0], "GET", "/api/v1/sessions/demo/scenarios/short/steps/s001", null, tokenHeader);
            assertEquals(step[1], "200", step[0]);
            assertEquals(step[1], 2, new com.google.gson.JsonParser().parse(step[1]).getAsJsonObject()
                    .getAsJsonArray("history").size());

            String[] root = http(port[0], "GET", "/", null);
            String[] route = http(port[0], "GET", "/sessions/x/runs", null);
            assertEquals(root[1], "200", root[0]);
            assertEquals(route[1], "200", route[0]);
            assertTrue(root[1], root[1].contains("id=\"root\""));
            assertEquals(root[1], route[1]);

            String[] foreign = http(port[0], "GET", "/api/v1/sessions", null, tokenHeader, "Host: example.org");
            assertEquals(foreign[1], "403", foreign[0]);

            String json = "Content-Type: application/json";
            String[] wrongOrigin = http(port[0], "DELETE", "/api/v1/sessions/demo", null, tokenHeader, json, "Origin: http://example.org");
            assertEquals(wrongOrigin[1], "403", wrongOrigin[0]);
            String[] deleted = http(port[0], "DELETE", "/api/v1/sessions/demo", null, tokenHeader, json, "Origin: http://127.0.0.1:" + port[0]);
            assertEquals(deleted[1], "204", deleted[0]);
            assertTrue("the folder stays", Files.isRegularFile(session.resolve("session.json")));
            assertTrue("the folder stays", Files.isDirectory(runs));
        } finally {
            ui.destroy();
            if (!ui.waitFor(30, TimeUnit.SECONDS)) {
                ui.destroyForcibly();
                ui.waitFor(30, TimeUnit.SECONDS);
            }
        }

        writeSession(session, 1);
        Set<String> before = folderNames(runs);
        Cli run3 = runSession(session, home);
        assertEquals(run3.output, 0, run3.exit);
        Path third = newRunFolder(runs, before);
        assertEquals(Arrays.asList(third.getFileName().toString()), new ArrayList<String>(folderNames(runs)));
    }

    /**
     * F-36 (R-86): a session folder and a home folder with letters outside ASCII (and outside most code pages).
     * The test starts the CLI as a pipeline does: {@code cli} gives the arguments through {@link ArgCode#encodeArgs}.
     * The agent option and the CLI children of the server carry the path in the encoded form ({@code configEncoded=}).
     */
    @Test
    public void aSessionInAFolderOutsideAsciiRunsFromTheCommandLineAndFromTheUi() throws Exception {
        Path session = Files.createDirectories(work.resolve("oturum \u00C7a\u011Fr\u0131 \u00D6 \u0160"));
        Path scenario = Files.createDirectories(session.resolve("scenarios")).resolve("short.json");
        Files.copy(demoDir.resolve("suite/short.json"), scenario);
        // No word of the app command holds the folder (spec 7.3): the demo log is relative to the work folder.
        String app = quote(java) + " " + localeArgs() + " -Ddemo.log=demo.log -jar " + quote(demoJar.toString());
        Map<String, Object> suite = suiteBase(session, app, "screenshots", "off");
        suite.put("scenarios", Arrays.asList("scenarios"));
        writeSuite(session.resolve("suite.json"), suite);
        writeSession(session, 20);
        Path runs = session.resolve("runs");
        Path home = Files.createDirectories(work.resolve("ev \u00C7a\u011Fr\u0131 \u00D6"));

        Cli run1 = runSession(session, home);
        assertEquals(run1.output, 0, run1.exit);
        Path first = newRunFolder(runs, new HashSet<String>());
        assertEquals(run1.output, "NO_GOLDEN", Json.readTree(first.resolve("short").resolve("run-result.json"))
                .getAsJsonObject().get("status").getAsString());
        Cli approve = cli("approve", "--run", first.resolve("short").toString(), "--scenario", scenario.toString());
        assertEquals(approve.output, 0, approve.exit);

        Set<String> afterFirst = folderNames(runs);
        Cli run2 = runSession(session, home);
        assertEquals(run2.output, 0, run2.exit);
        Path second = newRunFolder(runs, afterFirst);
        assertEquals(run2.output, "PASS", Json.readTree(second.resolve("short").resolve("run-result.json"))
                .getAsJsonObject().get("status").getAsString());
        assertFalse("no code page warning: " + run1.output, run1.output.contains("warning: app:"));
        assertFalse("no code page warning: " + run2.output, run2.output.contains("warning: app:"));
        assertTrue("the agent option has configEncoded=: " + run2.output, run2.output.contains("configEncoded="));
        assertFalse("the agent option has no config=: " + run2.output, run2.output.contains("config="));

        int[] port = new int[1];
        String[] token = new String[1];
        Process ui = startUi(home, session, port, token, "--agent", agentJar.toString());
        try {
            Path folder = uiRun(port[0], token[0], runs, "run from the ui");
            assertEquals("PASS", Json.readTree(folder.resolve("short").resolve("run-result.json"))
                    .getAsJsonObject().get("status").getAsString());
            Path log = home.resolve("cli-output.log");
            if (!Files.isRegularFile(log)) log = folder.resolve("cli-output.log");
            assertTrue("cli-output.log of the run: " + folder, Files.isRegularFile(log));
            String text = read(log);
            assertTrue(text, text.contains("configEncoded="));
            assertFalse(text, text.contains("config="));
        } finally {
            ui.destroy();
            if (!ui.waitFor(30, TimeUnit.SECONDS)) {
                ui.destroyForcibly();
                ui.waitFor(30, TimeUnit.SECONDS);
            }
        }
    }

    /**
     * WP-11 (R-54 to R-57): the ui command starts a run, shows it live and stops it; a run of the command line shows live too.
     * The test ends each run before it ends ui: the end of ui alone does not stop a run.
     * The demo application holds an exclusive lock on {@code app.lock} while its JVM lives ({@code demo.holdLock}).
     * The test sees with {@code tryLock} that the lock is held while a scenario is in work, and free after each run.
     */
    @Test
    public void uiStartsARunShowsItLiveAndStopsIt() throws Exception {
        Path session = Files.createDirectories(work.resolve("session-live"));
        Path scenarioDir = Files.createDirectories(session.resolve("scenarios"));
        Files.copy(demoDir.resolve("suite/short.json"), scenarioDir.resolve("short.json"));
        Files.copy(demoDir.resolve("scenarios/wait.json"), scenarioDir.resolve("wait.json"));
        // A third scenario after wait: a stop during wait leaves it unrun.
        String tail = read(demoDir.resolve("suite/short.json")).replace("\"name\": \"short\"", "\"name\": \"xtail\"");
        assertTrue(tail, tail.contains("\"name\": \"xtail\""));
        Files.write(scenarioDir.resolve("xtail.json"), tail.getBytes(StandardCharsets.UTF_8));
        Path marker = session.resolve("after.marker");
        Path appLock = session.resolve("app.lock");
        Map<String, Object> suite = suiteBase(session, suiteApp(session, "-Ddemo.holdLock=" + quote(appLock.toString()),
                "-Ddemo.queryDelayMs=5000"), "screenshots", "off");
        suite.put("scenarios", Arrays.asList("scenarios"));
        suite.put("after", Arrays.asList(command(simulator("--touch " + quote(marker.toString())))));
        writeSuite(session.resolve("suite.json"), suite);
        writeSession(session, 20);
        Path runs = session.resolve("runs");

        Path home = Files.createDirectories(work.resolve("ui-home-live"));
        int[] port = new int[1];
        String[] token = new String[1];
        Process ui = startUi(home, session, port, token, "--agent", agentJar.toString());
        Process cliRun = null;
        try {
            String tokenHeader = "X-Smoker-Token: " + token[0];
            String json = "Content-Type: application/json";
            String origin = "Origin: http://127.0.0.1:" + port[0];
            String[] noToken = http(port[0], "GET", "/api/v1/sessions", null);
            assertEquals(noToken[1], "401", noToken[0]);
            assertTrue("no application JVM before the first run", lockIsFree(appLock));

            // Run 1: to its end.
            String[] start1 = http(port[0], "POST", "/api/v1/sessions/demo/runs", "{}", tokenHeader, json, origin);
            assertEquals(start1[1], "201", start1[0]);
            String run1 = new com.google.gson.JsonParser().parse(start1[1]).getAsJsonObject().get("id").getAsString();
            assertTrue("run folder " + run1, Files.isDirectory(runs.resolve(run1)));
            String[] second = http(port[0], "POST", "/api/v1/sessions/demo/runs", "{}", tokenHeader, json, origin);
            assertEquals(second[1], "409", second[0]);
            assertTrue(second[1], second[1].contains("run: a run is in progress"));

            Events events1 = new Events("run 1", port[0], "/api/v1/sessions/demo/runs/" + run1 + "/events?token=" + token[0], 180);
            boolean sawRunning = false;
            boolean held1 = false;
            boolean ended = false;
            try {
                String[] ev;
                int n = 0;
                while ((ev = events1.next()) != null) {
                    if (n++ == 0) assertEquals("the first event is a state", "state", ev[0]);
                    if ("end".equals(ev[0])) {
                        ended = true;
                        break;
                    }
                    JsonObject live = new com.google.gson.JsonParser().parse(ev[1]).getAsJsonObject();
                    assertEquals(run1, live.get("id").getAsString());
                    JsonObject current = runningScenario(live);
                    if (current != null && current.has("currentStep")) sawRunning = true;
                    if (current != null && !held1 && stepsAreInWork(current)) {
                        held1 = true;
                        assertFalse("the application JVM holds app.lock while a scenario is in work", lockIsFree(appLock));
                    }
                }
            } finally {
                events1.close();
            }
            assertTrue("the stream ends with an end event", ended);
            assertTrue("a state shows a scenario that runs, with its current step", sawRunning);
            assertTrue("the lock was probed at least one time, after the startup", held1);
            Path folder1 = runs.resolve(run1);
            Map<String, String> statuses1 = statuses(folder1);
            assertEquals(statuses1.toString(), "NO_GOLDEN", statuses1.get("short"));
            assertEquals(statuses1.toString(), "NO_GOLDEN", statuses1.get("wait"));
            assertEquals(statuses1.toString(), "NO_GOLDEN", statuses1.get("xtail"));
            assertTrue("run.lock is free", lockIsFree(folder1.resolve("run.lock")));
            assertFalse("job-progress.json is deleted", Files.exists(folder1.resolve("job-progress.json")));
            assertTrue("the after marker", Files.isRegularFile(marker));
            Files.delete(marker);
            assertAppLockFreeSoon(appLock, "run 1");

            // Run 2: a stop while the scenario wait is in work.
            String[] start2 = http(port[0], "POST", "/api/v1/sessions/demo/runs", "{}", tokenHeader, json, origin);
            assertEquals(start2[1], "201", start2[0]);
            String run2 = new com.google.gson.JsonParser().parse(start2[1]).getAsJsonObject().get("id").getAsString();
            Events events2 = new Events("run 2", port[0], "/api/v1/sessions/demo/runs/" + run2 + "/events?token=" + token[0], 180);
            boolean stopSent = false;
            ended = false;
            try {
                String[] ev;
                while ((ev = events2.next()) != null) {
                    if ("end".equals(ev[0])) {
                        ended = true;
                        break;
                    }
                    JsonObject live = new com.google.gson.JsonParser().parse(ev[1]).getAsJsonObject();
                    JsonObject current = runningScenario(live);
                    if (!stopSent && current != null && "wait".equals(current.get("key").getAsString())
                            && current.get("doneSteps").getAsInt() >= 1) {
                        assertFalse("the application JVM holds app.lock while wait is in work", lockIsFree(appLock));
                        String[] stop = http(port[0], "POST", "/api/v1/sessions/demo/runs/" + run2 + "/stop", "{}",
                                tokenHeader, json, origin);
                        assertEquals(stop[1], "202", stop[0]);
                        stopSent = true;
                    }
                }
            } finally {
                events2.close();
            }
            assertTrue("the scenario wait ran and got the stop request", stopSent);
            assertTrue("the stream ends with an end event", ended);
            Path folder2 = runs.resolve(run2);
            assertTrue("run.lock is free", lockIsFree(folder2.resolve("run.lock")));
            assertTrue("the application output has the stop line: " + appOutput(folder2),
                    appOutput(folder2).contains("stop request; stopping the application"));
            RunResult stopped = Json.read(folder2.resolve("wait").resolve("run-result.json"), RunResult.class);
            assertEquals(RunResult.Status.ERROR, stopped.status);
            assertEquals("run stopped by the user", stopped.error);
            assertStepStatus(stopped, "s001", RunResult.Status.PASS);
            JsonObject job2 = Json.readTree(folder2.resolve("job-result.json")).getAsJsonObject();
            assertTrue(job2.toString(), job2.has("stopped") && job2.get("stopped").getAsBoolean());
            assertTrue("the after marker after a stop", Files.isRegularFile(marker));
            JsonObject waitEntry = scenarioEntry(job2, "wait");
            assertTrue(waitEntry.toString(), waitEntry.get("stopped").getAsBoolean());
            JsonObject tailEntry = scenarioEntry(job2, "xtail");
            assertEquals(tailEntry.toString(), "ERROR", tailEntry.get("status").getAsString());
            assertEquals(tailEntry.toString(), "not run: the run was stopped", tailEntry.get("error").getAsString());
            assertTrue(tailEntry.toString(), tailEntry.get("stopped").getAsBoolean());
            // F-30: junit.xml shows the error of a scenario that has finished steps.
            assertJUnitXmlIsValid(folder2.resolve("junit.xml"));
            String junit2 = read(folder2.resolve("junit.xml"));
            assertEquals(junit2, 2, junit2.split("<error message=\"run stopped by the user\"|<error message=\"not run: the run was stopped\"", -1).length - 1);
            JsonObject summary2 = runEntry(listRuns(port[0], tokenHeader), run2);
            assertTrue(summary2.toString(), summary2.has("stopped") && summary2.get("stopped").getAsBoolean());
            assertFalse(summary2.toString(), summary2.has("running"));
            // The Scenarios data keep the status of the run before for a scenario that a stop ended or that did not run.
            String[] scenarios = http(port[0], "GET", "/api/v1/sessions/demo/scenarios", null, tokenHeader);
            assertEquals(scenarios[1], "200", scenarios[0]);
            JsonArray scenarioList = new com.google.gson.JsonParser().parse(scenarios[1]).getAsJsonArray();
            assertEquals(scenarios[1], 3, scenarioList.size());
            for (JsonElement e : scenarioList) {
                JsonObject o = e.getAsJsonObject();
                assertEquals(o.toString(), "NO_GOLDEN", o.get("lastStatus").getAsString());
            }
            assertAppLockFreeSoon(appLock, "run 2");

            // Run 3: from the command line. The server shows it as running, and the stream follows it.
            Files.delete(marker);
            Set<String> known = folderNames(runs);
            cliRun = startCli(work.resolve("cli-live.log"), "run", "--agent", agentJar.toString(), "--session", session.toString(),
                    "--home", home.toString());
            String run3 = null;
            long end3 = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
            while (run3 == null && System.nanoTime() < end3) {
                JsonArray list = listRuns(port[0], tokenHeader);
                for (JsonElement e : list) {
                    JsonObject o = e.getAsJsonObject();
                    if (!known.contains(o.get("id").getAsString()) && o.has("running") && o.get("running").getAsBoolean()) {
                        run3 = o.get("id").getAsString();
                    }
                }
                if (run3 == null) Thread.sleep(100);
            }
            assertNotNull("GET runs gives running for the run of the command line", run3);
            Events events3 = new Events("run 3", port[0], "/api/v1/sessions/demo/runs/" + run3 + "/events?token=" + token[0], 180);
            boolean state3 = false;
            boolean held3 = false;
            boolean end3seen = false;
            try {
                String[] ev;
                while ((ev = events3.next()) != null) {
                    if ("state".equals(ev[0])) {
                        state3 = true;
                        JsonObject live = new com.google.gson.JsonParser().parse(ev[1]).getAsJsonObject();
                        JsonObject current3 = runningScenario(live);
                        if (!held3 && current3 != null && stepsAreInWork(current3)) {
                            held3 = true;
                            assertFalse("the application JVM holds app.lock while a scenario is in work", lockIsFree(appLock));
                        }
                    }
                    if ("end".equals(ev[0])) {
                        end3seen = true;
                        break;
                    }
                }
            } finally {
                events3.close();
            }
            assertTrue("a state of the run of the command line", state3);
            assertTrue("a state with a scenario that runs", held3);
            assertTrue("an end of the run of the command line", end3seen);
            assertTrue("the command line run ends", cliRun.waitFor(120, TimeUnit.SECONDS));
            assertEquals(0, cliRun.exitValue());
            assertEquals(statuses1, statuses(runs.resolve(run3)));
            assertTrue("the after marker of the command line run", Files.isRegularFile(marker));
            assertAppLockFreeSoon(appLock, "run 3");
        } finally {
            cleanUpLive(port[0], token[0], runs, appLock, cliRun, ui);
        }
    }

    /**
     * WP-12 (R-59 to R-62): the ui command approves a run, saves the editor with the golden rule, adds a step on a component of
     * the list, writes the lint baseline and takes changes back. Each run starts with {@code POST .../runs}.
     */
    @Test
    public void uiApprovesEditsAndWritesTheBaseline() throws Exception {
        Path session = Files.createDirectories(work.resolve("session-edit"));
        Path scenario = Files.createDirectories(session.resolve("scenarios")).resolve("greet.json");
        Files.copy(demoDir.resolve("scenarios/greet.json"), scenario);
        Path golden = ScenarioFiles.goldenPath(scenario);
        Map<String, Object> suite = suiteBase(session, suiteApp(session), "screenshots", "off");
        suite.put("scenarios", Arrays.asList("scenarios"));
        writeSuite(session.resolve("suite.json"), suite);
        writeSession(session, 20);
        Path runs = session.resolve("runs");
        Path baseline = session.resolve("lint-baseline.json");
        String base = "/api/v1/sessions/demo";

        Path home = Files.createDirectories(work.resolve("ui-home-edit"));
        int[] port = new int[1];
        String[] token = new String[1];
        Process ui = startUi(home, session, port, token, "--agent", agentJar.toString());
        try {
            // 1. Run 1 gives NO_GOLDEN; an approve of the scenario writes the golden of the 5 steps.
            Path run1 = uiRun(port[0], token[0], runs, "run 1");
            assertEquals("NO_GOLDEN", statuses(run1).get("greet"));
            String scenario1 = base + "/runs/" + run1.getFileName() + "/scenarios/greet";
            JsonObject approve1 = tree(get(port[0], token[0], scenario1)).getAsJsonObject("approve");
            assertEquals(approve1.toString(), "open", approve1.get("state").getAsString());
            assertEquals(approve1.toString(), 5, approve1.getAsJsonArray("steps").size());
            String[] approved1 = send(port[0], token[0], "POST", scenario1 + "/approve", "{}");
            assertEquals(approved1[1], "200", approved1[0]);
            assertEquals(approved1[1], 5, tree(approved1[1]).getAsJsonArray("approved").size());
            assertTrue("the golden file", Files.isRegularFile(golden));
            JsonObject done1 = tree(get(port[0], token[0], scenario1)).getAsJsonObject("approve");
            assertEquals(done1.toString(), "done", done1.get("state").getAsString());

            // 2. Run 2 gives PASS. Run 1 is not the newest run now.
            Path run2 = uiRun(port[0], token[0], runs, "run 2");
            assertEquals("PASS", statuses(run2).get("greet"));
            String[] old = send(port[0], token[0], "POST", scenario1 + "/approve", "{}");
            assertEquals(old[1], "409", old[0]);
            assertTrue(old[1], old[1].contains("a newer run of this scenario exists"));

            // 3. The editor: a dry run of a changed value names the golden that goes; the save removes it.
            JsonObject edit1 = tree(get(port[0], token[0], base + "/scenarios/greet/edit"));
            String version1 = edit1.get("version").getAsString();
            assertTrue(version1, version1.matches("[0-9a-f]{64}"));
            JsonArray steps = edit1.getAsJsonObject("scenario").getAsJsonArray("steps").deepCopy();
            JsonObject s001 = steps.get(0).getAsJsonObject();
            assertEquals("s001", s001.get("id").getAsString());
            s001.getAsJsonObject("action").addProperty("value", "Ada");
            byte[] scenarioBytes = Files.readAllBytes(scenario);
            byte[] goldenBytes = Files.readAllBytes(golden);
            String[] dry = send(port[0], token[0], "PUT", base + "/scenarios/greet", saveBody(edit1, steps, true));
            assertEquals(dry[1], "200", dry[0]);
            JsonObject dryResult = tree(dry[1]);
            assertEquals(dry[1], "[\"s001\"]", dryResult.getAsJsonArray("goldenRemoved").toString());
            assertFalse(dry[1], dryResult.get("saved").getAsBoolean());
            assertTrue("a dry run changes no scenario byte", Arrays.equals(scenarioBytes, Files.readAllBytes(scenario)));
            assertTrue("a dry run changes no golden byte", Arrays.equals(goldenBytes, Files.readAllBytes(golden)));
            String[] saved = send(port[0], token[0], "PUT", base + "/scenarios/greet", saveBody(edit1, steps, false));
            assertEquals(saved[1], "200", saved[0]);
            assertTrue(saved[1], tree(saved[1]).get("saved").getAsBoolean());
            assertFalse("the golden of s001 is removed", ScenarioFiles.readGolden(scenario).containsKey("s001"));
            assertTrue(read(scenario), read(scenario).contains("\"Ada\""));

            // 4. A stale version and a bad regex are refused.
            String[] stale = send(port[0], token[0], "PUT", base + "/scenarios/greet", saveBody(edit1, steps, false));
            assertEquals(stale[1], "409", stale[0]);
            assertTrue(stale[1], stale[1].contains("the file changed on the disk"));
            JsonObject edit2 = tree(get(port[0], token[0], base + "/scenarios/greet/edit"));
            JsonArray badSteps = edit2.getAsJsonObject("scenario").getAsJsonArray("steps").deepCopy();
            badSteps.add(tree("{\"name\": \"wait\", \"action\": {\"type\": \"WAIT_FOR\", \"locator\": {\"name\": \"demo.greet\"},"
                    + " \"attribute\": \"text\", \"matches\": \"(\", \"timeoutMs\": 1000}}"));
            String[] bad = send(port[0], token[0], "PUT", base + "/scenarios/greet", saveBody(edit2, badSteps, false));
            assertEquals(bad[1], "400", bad[0]);
            boolean matchesField = false;
            for (JsonElement f : tree(bad[1]).getAsJsonArray("fields")) {
                if ("matches".equals(f.getAsJsonObject().get("field").getAsString())) matchesField = true;
            }
            assertTrue(bad[1], matchesField);

            // 5. Run 2 started before the save.
            String[] changed = send(port[0], token[0], "POST", base + "/runs/" + run2.getFileName() + "/scenarios/greet/approve", "{}");
            assertEquals(changed[1], "409", changed[0]);
            assertTrue(changed[1], changed[1].contains("the scenario changed after this run"));

            // 6. Run 3 gives NO_GOLDEN for s001; after an approve, run 4 gives PASS.
            Path run3 = uiRun(port[0], token[0], runs, "run 3");
            assertStepStatus(result(run3.resolve("greet")), "s001", RunResult.Status.NO_GOLDEN);
            String[] approved3 = send(port[0], token[0], "POST", base + "/runs/" + run3.getFileName() + "/scenarios/greet/approve", "{}");
            assertEquals(approved3[1], "200", approved3[0]);
            Path run4 = uiRun(port[0], token[0], runs, "run 4");
            assertEquals("PASS", statuses(run4).get("greet"));

            // 7. The component list before s004 comes from the golden of s003; a new step on demo.greet gets the id s006.
            JsonObject components = tree(get(port[0], token[0], base + "/scenarios/greet/components?before=s004"));
            assertEquals(components.toString(), "golden", components.get("source").getAsString());
            assertEquals(components.toString(), "s003", components.get("step").getAsString());
            boolean greetButton = false;
            for (JsonElement c : components.getAsJsonArray("components")) {
                if ("demo.greet".equals(c.getAsJsonObject().get("name").getAsString())) greetButton = true;
            }
            assertTrue(components.toString(), greetButton);
            JsonObject edit3 = tree(get(port[0], token[0], base + "/scenarios/greet/edit"));
            JsonArray added = edit3.getAsJsonObject("scenario").getAsJsonArray("steps").deepCopy();
            assertEquals("s003", added.get(2).getAsJsonObject().get("id").getAsString());
            JsonArray withNew = new JsonArray();
            for (int i = 0; i < added.size(); i++) {
                withNew.add(added.get(i));
                if (i == 2) {
                    withNew.add(tree("{\"name\": \"greet again\", \"action\": {\"type\": \"CLICK\", \"locator\": {\"name\": \"demo.greet\"}}}"));
                }
            }
            String[] savedNew = send(port[0], token[0], "PUT", base + "/scenarios/greet", saveBody(edit3, withNew, false));
            assertEquals(savedNew[1], "200", savedNew[0]);
            JsonArray ids = tree(savedNew[1]).getAsJsonArray("ids");
            assertEquals(savedNew[1], 1, ids.size());
            assertEquals(savedNew[1], "s006", ids.get(0).getAsJsonObject().get("id").getAsString());

            // 8. Run 5 gives NO_GOLDEN for s006. An approve of s006 and of each other step that needs it; run 6 gives PASS.
            Path run5 = uiRun(port[0], token[0], runs, "run 5");
            assertStepStatus(result(run5.resolve("greet")), "s006", RunResult.Status.NO_GOLDEN);
            String scenario5 = base + "/runs/" + run5.getFileName() + "/scenarios/greet";
            JsonObject approve5 = tree(get(port[0], token[0], scenario5)).getAsJsonObject("approve");
            assertEquals(approve5.toString(), "open", approve5.get("state").getAsString());
            assertTrue(approve5.toString(), approve5.getAsJsonArray("steps").toString().contains("\"s006\""));
            String[] approved5 = send(port[0], token[0], "POST", scenario5 + "/approve", "{\"steps\":[\"s006\"]}");
            assertEquals(approved5[1], "200", approved5[0]);
            assertEquals(approved5[1], "[\"s006\"]", tree(approved5[1]).getAsJsonArray("approved").toString());
            // The new step changes the state of the steps after it: s004 and s005 need an approve too.
            JsonObject rest = tree(get(port[0], token[0], scenario5)).getAsJsonObject("approve");
            assertEquals(rest.toString(), "open", rest.get("state").getAsString());
            assertEquals(rest.toString(), "[\"s004\",\"s005\"]", rest.getAsJsonArray("steps").toString());
            byte[] beforeLast = Files.readAllBytes(golden);
            String[] approvedRest = send(port[0], token[0], "POST", scenario5 + "/approve",
                    "{\"steps\":" + rest.getAsJsonArray("steps") + "}");
            assertEquals(approvedRest[1], "200", approvedRest[0]);
            Path run6 = uiRun(port[0], token[0], runs, "run 6");
            assertEquals("PASS", statuses(run6).get("greet"));

            // 9. The undo of the last change puts back the golden file byte for byte.
            String[] undone = send(port[0], token[0], "POST", base + "/scenarios/greet/undo", "{}");
            assertEquals(undone[1], "200", undone[0]);
            assertTrue("the golden has the bytes before the last approve", Arrays.equals(beforeLast, Files.readAllBytes(golden)));

            // 10. The baseline of the UI equals the baseline of lint --session; its undo deletes it.
            assertFalse(Files.exists(baseline));
            String[] written = send(port[0], token[0], "POST", base + "/names/baseline", "{}");
            assertEquals(written[1], "200", written[0]);
            Path other = work.resolve("session-edit-baseline.json");
            Cli lint = cli("lint", "--session", session.toString(), "--write-baseline", other.toString());
            assertEquals(lint.output, 0, lint.exit);
            assertTrue("the baseline of the UI equals the baseline of lint", Arrays.equals(Files.readAllBytes(other), Files.readAllBytes(baseline)));
            String[] baselineUndo = send(port[0], token[0], "POST", base + "/names/baseline/undo", "{}");
            assertEquals(baselineUndo[1], "200", baselineUndo[0]);
            assertFalse("the undo deletes the baseline", Files.exists(baseline));
        } finally {
            cleanUpLive(port[0], token[0], runs, session.resolve("app.lock"), null, ui);
        }
    }

    /**
     * WP-13 (R-63 to R-66): the ui command records a new scenario of a session, controls the recorder through the record
     * folder, saves the scenario into the session, shows the recording again after a restart of ui, and the first run of the
     * scenario passes. The demo application reads its input from a file ({@code demo.inputFile}): the events go through the
     * system event queue, so the recorder sees them as input of a user. An answer of the recorder can come before the state
     * of its effect, so the test waits for each state.
     */
    @Test
    public void uiRecordsAScenarioAndItsRunPasses() throws Exception {
        Path session = Files.createDirectories(work.resolve("session-record"));
        Path scenarioDir = Files.createDirectories(session.resolve("scenarios"));
        Path input = session.resolve("input.txt");
        Path appLock = session.resolve("app.lock");
        Path beforeMarker = session.resolve("before.marker");
        Path afterMarker = session.resolve("after.marker");
        Map<String, Object> suite = suiteBase(session, suiteApp(session, "-Ddemo.holdLock=" + quote(appLock.toString()),
                "-Ddemo.inputFile=" + quote(input.toString())), "screenshots", "off");
        suite.put("scenarios", Arrays.asList("scenarios"));
        suite.put("before", Arrays.asList(command(simulator("--touch " + quote(beforeMarker.toString())))));
        suite.put("after", Arrays.asList(command(simulator("--touch " + quote(afterMarker.toString())))));
        writeSuite(session.resolve("suite.json"), suite);
        writeSession(session, 20);
        Path runs = session.resolve("runs");
        Path record = session.resolve("record");
        String base = "/api/v1/sessions/demo";
        String name = "rec-greet";
        Path scenario = scenarioDir.resolve(name + ".json");

        Path home = Files.createDirectories(work.resolve("ui-home-record"));
        final int[] port = new int[1];
        final String[] token = new String[1];
        Process[] ui = {startUi(home, session, port, token, "--agent", agentJar.toString())};
        try {
            // 1. A new scenario: 201. A second recording and a run are refused.
            String[] start = send(port[0], token[0], "POST", base + "/record", "{\"newScenario\": \"" + name + "\"}");
            assertEquals(start[1], "201", start[0]);
            assertEquals(start[1], name, tree(start[1]).get("key").getAsString());
            String[] second = send(port[0], token[0], "POST", base + "/record", "{\"newScenario\": \"other\"}");
            assertEquals(second[1], "409", second[0]);
            assertTrue(second[1], second[1].contains("record: a recording is in progress"));
            String[] run = send(port[0], token[0], "POST", base + "/runs", "{}");
            assertEquals(run[1], "409", run[0]);
            assertTrue(run[1], run[1].contains("run: a recording is in progress"));

            // 2. The stream gives the state ready: paused, no step.
            JsonObject ready = null;
            Events events = new Events("recording 1", port[0], base + "/record/events?token=" + token[0], 180);
            try {
                String[] ev;
                while (ready == null && (ev = events.next()) != null) {
                    if ("end".equals(ev[0])) fail("the recording ended before ready: " + events.lastState + recordLogs(record));
                    JsonObject st = tree(ev[1]);
                    if ("ready".equals(st.get("phase").getAsString())) ready = st;
                }
            } finally {
                events.close();
            }
            assertNotNull("no state ready" + recordLogs(record), ready);
            assertFalse(ready.toString(), ready.get("recording").getAsBoolean());
            assertEquals(ready.toString(), 0, ready.getAsJsonArray("steps").size());
            assertTrue("the before command ran", Files.isRegularFile(beforeMarker));
            assertFalse("the application JVM holds app.lock", lockIsFree(appLock));

            // 3. Record, a text input and a click: SET_TEXT and CLICK, each with its golden.
            assertCommand(port[0], token[0], "{\"cmd\": \"record\"}");
            awaitRecord(port[0], token[0], record, "recording on", 10, st -> st.get("recording").getAsBoolean());
            appendLine(input, "type\tdemo.name\tAda");
            appendLine(input, "click\tdemo.greet");
            JsonObject two = awaitRecord(port[0], token[0], record, "two steps with goldens", 60,
                    st -> steps(st).size() == 2 && "ok".equals(golden(st, 0)) && "ok".equals(golden(st, 1)));
            assertEquals(two.toString(), "SET_TEXT", stepOf(two, 0).get("type").getAsString());
            assertEquals(two.toString(), "CLICK", stepOf(two, 1).get("type").getAsString());
            final String s1 = stepOf(two, 0).get("id").getAsString();
            final String s2 = stepOf(two, 1).get("id").getAsString();

            // 4. A rename shows in the state. The preview of the click names the label that the click changed.
            assertCommand(port[0], token[0], "{\"cmd\": \"rename\", \"step\": \"" + s1 + "\", \"name\": \"enter Ada\"}");
            awaitRecord(port[0], token[0], record, "the new name", 10, st -> "enter Ada".equals(stepOf(st, 0).get("name").getAsString()));
            JsonObject preview = tree(assertCommand(port[0], token[0], "{\"cmd\": \"preview\", \"step\": \"" + s2 + "\"}"));
            String lines = preview.getAsJsonObject("data").getAsJsonArray("lines").toString();
            assertTrue(lines, lines.contains("demo.result"));

            // 5. Wait for: the click on the label gives the form state with its text. A bad regex names the field.
            assertCommand(port[0], token[0], "{\"cmd\": \"waitFor\", \"on\": true}");
            awaitRecord(port[0], token[0], record, "select mode", 10, st -> "waitFor".equals(st.get("picking").getAsString()));
            appendLine(input, "click\tdemo.result");
            JsonObject form = awaitRecord(port[0], token[0], record, "the form state", 30,
                    st -> "waitForForm".equals(st.get("picking").getAsString()) && st.has("picked") && st.get("picked").isJsonObject());
            JsonObject picked = form.getAsJsonObject("picked");
            String text = picked.getAsJsonObject("values").get("text").getAsString();
            assertTrue(picked.toString(), text.contains("Ada"));
            String[] bad = send(port[0], token[0], "POST", base + "/record/commands", addWaitFor(picked, "("));
            assertEquals(bad[1], "409", bad[0]);
            assertEquals(bad[1], "matches", tree(bad[1]).get("field").getAsString());
            assertCommand(port[0], token[0], addWaitFor(picked, Pattern.quote(text)));
            JsonObject three = awaitRecord(port[0], token[0], record, "the WAIT_FOR step with its golden", 30,
                    st -> steps(st).size() == 3 && "ok".equals(golden(st, 2)));
            assertEquals(three.toString(), "WAIT_FOR", stepOf(three, 2).get("type").getAsString());
            assertEquals(three.toString(), "beforeWait", golden(three, 1));
            assertTrue(three.toString(), three.get("unsaved").getAsBoolean());

            // 6. The save puts the scenario, its golden file and its lint file into the session.
            assertEquals("no scenario file before the save", new java.util.TreeSet<String>(), fileNames(scenarioDir));
            String[] saved = send(port[0], token[0], "POST", base + "/record/save", "{}");
            assertEquals(saved[1], "200", saved[0]);
            assertTrue(saved[1], tree(saved[1]).get("saved").getAsBoolean());
            assertEquals(saved[1], 3, tree(saved[1]).get("steps").getAsInt());
            assertTrue("the scenario file", Files.isRegularFile(scenario));
            assertTrue("the golden file", Files.isRegularFile(ScenarioFiles.goldenPath(scenario)));
            assertTrue("the lint file", Files.isRegularFile(ScenarioFiles.lintPath(scenario)));
            byte[] scenario6 = Files.readAllBytes(scenario);
            byte[] golden6 = Files.readAllBytes(ScenarioFiles.goldenPath(scenario));
            String list = get(port[0], token[0], base + "/scenarios");
            assertTrue(list, list.contains("\"" + name + "\""));
            awaitRecord(port[0], token[0], record, "saved", 10, st -> !st.get("unsaved").getAsBoolean());

            // 7. A new ui with the same home shows the recording and controls it (R-66).
            String oldToken = token[0];
            endUi(ui[0]);
            ui[0] = startUi(home, session, port, token, "--agent", agentJar.toString());
            assertFalse("a new ui has a new token", oldToken.equals(token[0]));
            JsonObject again = tree(get(port[0], token[0], base + "/record"));
            assertTrue(again.toString(), again.get("inProgress").getAsBoolean());
            assertEquals(again.toString(), 3, steps(again).size());
            assertCommand(port[0], token[0], "{\"cmd\": \"rename\", \"step\": \"" + s1 + "\", \"name\": \"after restart\"}");
            awaitRecord(port[0], token[0], record, "the name after the restart", 10,
                    st -> "after restart".equals(stepOf(st, 0).get("name").getAsString()));

            // 8. The stop ends the application and runs the after command.
            endRecording(port[0], token[0], record, "recording 1");
            assertTrue("record.lock is free", lockIsFree(record.resolve("record.lock")));
            assertAppLockFreeSoon(appLock, "recording 1");
            assertTrue("the after marker", Files.isRegularFile(afterMarker));
            JsonObject result = Json.readTree(record.resolve("record-result.json")).getAsJsonObject();
            assertTrue(result.toString(), result.get("stopRequested").getAsBoolean());
            assertFalse(result.toString(), result.get("forced").getAsBoolean());
            // The next application must not act on the old input lines.
            Files.delete(input);

            // 9. The first run passes. The scenario file has the steps of the save, without the rename after it.
            Path run1 = uiRun(port[0], token[0], runs, "run 1");
            assertEquals(statuses(run1).toString(), "PASS", statuses(run1).get(name));
            Scenario file = ScenarioFiles.readScenario(scenario);
            assertEquals(3, file.steps.size());
            assertEquals("enter Ada", file.steps.get(0).name);
            assertEquals(Action.Type.WAIT_FOR, file.steps.get(2).action.type);
            assertTrue("the run changes no scenario byte", Arrays.equals(scenario6, Files.readAllBytes(scenario)));

            // 10. More steps at the end of the scenario; the undo puts back the file of item 6.
            String[] more = send(port[0], token[0], "POST", base + "/record", "{\"scenario\": \"" + name + "\"}");
            assertEquals(more[1], "201", more[0]);
            awaitRecord(port[0], token[0], record, "recording 2 ready with the three steps", 180,
                    st -> "ready".equals(st.get("phase").getAsString()) && steps(st).size() == 3);
            assertCommand(port[0], token[0], "{\"cmd\": \"record\"}");
            awaitRecord(port[0], token[0], record, "recording 2 on", 10, st -> st.get("recording").getAsBoolean());
            appendLine(input, "click\tdemo.greet");
            awaitRecord(port[0], token[0], record, "the fourth step with its golden", 60,
                    st -> steps(st).size() == 4 && "ok".equals(golden(st, 3)));
            String[] saved2 = send(port[0], token[0], "POST", base + "/record/save", "{}");
            assertEquals(saved2[1], "200", saved2[0]);
            assertEquals(saved2[1], 4, tree(saved2[1]).get("steps").getAsInt());
            assertEquals(4, ScenarioFiles.readScenario(scenario).steps.size());
            endRecording(port[0], token[0], record, "recording 2");
            assertAppLockFreeSoon(appLock, "recording 2");
            String[] undone = send(port[0], token[0], "POST", base + "/scenarios/" + name + "/undo", "{}");
            assertEquals(undone[1], "200", undone[0]);
            assertTrue("the undo puts back the scenario file of item 6", Arrays.equals(scenario6, Files.readAllBytes(scenario)));
            assertTrue("the undo puts back the golden file of item 6",
                    Arrays.equals(golden6, Files.readAllBytes(ScenarioFiles.goldenPath(scenario))));
        } finally {
            cleanUpRecord(port[0], token[0], record, runs, appLock, ui[0]);
        }
    }

    /**
     * WP-14 (R-73 to R-77): a job waits for the machine, shows its wait line, runs after a recording ends, and the builds.
     * Session {@code demo} ({@code session-shared}) has {@code {build}} in {@code app}, {@code workDir} and the log of the agent,
     * a default build and a build list. Session {@code other} ({@code session-other}) has a short suite without the token.
     * The wait scenario of the demo takes about 25 s, so a run of {@code demo} lasts long enough for the steps 5 and 6.
     */
    @Test
    public void aJobWaitsForTheMachineAndUsesItsBuild() throws Exception {
        Path builds = Files.createDirectories(work.resolve("shared-builds"));
        Path defaultBuild = Files.createDirectories(builds.resolve("default"));
        Path listDir = Files.createDirectories(builds.resolve("list"));
        Path secondBuild = Files.createDirectories(listDir.resolve("second"));
        Files.copy(demoJar, defaultBuild.resolve("smoker-demo.jar"));
        Files.copy(demoJar, secondBuild.resolve("smoker-demo.jar"));

        Path shared = Files.createDirectories(work.resolve("session-shared"));
        Path sharedScenarios = Files.createDirectories(shared.resolve("scenarios"));
        Files.copy(demoDir.resolve("suite/short.json"), sharedScenarios.resolve("short.json"));
        String waitJson = read(demoDir.resolve("scenarios/wait.json")).replace("10000", "60000");
        Files.write(sharedScenarios.resolve("wait.json"), waitJson.getBytes(StandardCharsets.UTF_8));
        String sharedApp = quote(java) + " " + localeArgs() + " -Ddemo.queryDelayMs=25000 -Ddemo.log=" + quote("{build}/demo.log")
                + " -jar " + quote("{build}/smoker-demo.jar");
        Map<String, Object> sharedSuite = suiteBase(shared, sharedApp, "screenshots", "off");
        sharedSuite.put("workDir", "{build}");
        @SuppressWarnings("unchecked")
        Map<String, Object> sharedAgent = (Map<String, Object>) sharedSuite.get("agentConfig");
        sharedAgent.put("log", "{build}/demo.log");
        sharedSuite.put("scenarios", Arrays.asList("scenarios"));
        writeSuite(shared.resolve("suite.json"), sharedSuite);
        Map<String, Object> sharedFile = new LinkedHashMap<String, Object>();
        sharedFile.put("schemaVersion", 1);
        sharedFile.put("name", "demo");
        sharedFile.put("keepRuns", 20);
        Map<String, Object> buildField = new LinkedHashMap<String, Object>();
        buildField.put("default", defaultBuild.toString());
        buildField.put("dir", listDir.toString());
        sharedFile.put("build", buildField);
        Json.write(shared.resolve("session.json"), sharedFile);

        Path other = Files.createDirectories(work.resolve("session-other"));
        Path otherScenarios = Files.createDirectories(other.resolve("scenarios"));
        Files.copy(demoDir.resolve("suite/short.json"), otherScenarios.resolve("short.json"));
        Map<String, Object> otherSuite = suiteBase(other, suiteApp(other), "screenshots", "off");
        otherSuite.put("scenarios", Arrays.asList("scenarios"));
        writeSuite(other.resolve("suite.json"), otherSuite);
        Map<String, Object> otherFile = new LinkedHashMap<String, Object>();
        otherFile.put("schemaVersion", 1);
        otherFile.put("name", "other");
        otherFile.put("keepRuns", 20);
        Json.write(other.resolve("session.json"), otherFile);

        Path sharedRuns = shared.resolve("runs");
        Path otherRuns = other.resolve("runs");
        Path record = shared.resolve("record");
        Path home = Files.createDirectories(work.resolve("ui-home-shared"));
        Path copyTo = Files.createDirectories(work.resolve("copy-to-shared"));
        String base = "/api/v1/sessions/demo";
        List<Process> jobs = new ArrayList<Process>();
        int[] port = new int[1];
        String[] token = new String[1];
        Process ui = startUi(home, shared, port, token, "--agent", agentJar.toString());
        try {
            String[] added = send(port[0], token[0], "POST", "/api/v1/sessions", "{\"mode\": \"add\", \"path\": \""
                    + other.toString().replace("\\", "\\\\") + "\"}");
            assertEquals(added[1], "201", added[0]);
            assertEquals(added[1], "other", tree(added[1]).get("id").getAsString());

            // 1. A recording holds the machine. Two commands without --wait give exit code 3 and no run folder.
            String[] start = send(port[0], token[0], "POST", base + "/record", "{\"newScenario\": \"rec\"}");
            assertEquals(start[1], "201", start[0]);
            awaitRecord(port[0], token[0], record, "the recording is ready", 180, st -> "ready".equals(st.get("phase").getAsString()));
            Cli busyShared = cli("run", "--agent", agentJar.toString(), "--session", shared.toString(), "--home", home.toString());
            assertEquals(busyShared.output, 3, busyShared.exit);
            assertTrue(busyShared.output, busyShared.output.contains("run: the machine is busy"));
            Cli busyOther = cli("run", "--agent", agentJar.toString(), "--session", other.toString(), "--home", home.toString());
            assertEquals(busyOther.output, 3, busyOther.exit);
            assertTrue(busyOther.output, busyOther.output.contains("run: the machine is busy"));
            assertEquals("no run folder of demo", new java.util.TreeSet<String>(), folderNames(sharedRuns));
            assertEquals("no run folder of other", new java.util.TreeSet<String>(), folderNames(otherRuns));

            // 2. A job with --wait: both sessions show one waiting entry with its origin.
            Process job = startCli(work.resolve("cli-shared-job.log"), "run", "--agent", agentJar.toString(),
                    "--session", shared.toString(), "--home", home.toString(), "--wait", "60", "--origin", "pipeline 1",
                    "--copy-to", copyTo.toString());
            jobs.add(job);
            for (String id : Arrays.asList("demo", "other")) {
                JsonArray waiting = awaitWaiting(port[0], token[0], id, 1, 30);
                assertEquals(waiting.toString(), "pipeline 1", waiting.get(0).getAsJsonObject().get("origin").getAsString());
            }
            assertTrue("the job waits", job.isAlive());

            // 3. The end of the recording lets the job run. Its result has the origin and the default build.
            endRecording(port[0], token[0], record, "recording");
            assertTrue("the job ends", job.waitFor(180, TimeUnit.SECONDS));
            assertEquals(read(work.resolve("cli-shared-job.log")), 0, job.exitValue());
            Path jobRun = newRunFolder(sharedRuns, new HashSet<String>());
            JsonObject jobResult = Json.readTree(jobRun.resolve("job-result.json")).getAsJsonObject();
            assertEquals(jobResult.toString(), "pipeline 1", jobResult.get("origin").getAsString());
            assertEquals(jobResult.toString(), defaultBuild.toRealPath(), Paths.get(jobResult.get("build").getAsString()).toRealPath());
            for (String f : Arrays.asList("junit.xml", "report.html", "job-result.json")) {
                assertTrue(f + " in the copy folder", Files.isRegularFile(copyTo.resolve(f)));
            }
            assertFalse("no run.lock in the copy folder", Files.exists(copyTo.resolve("run.lock")));
            assertEquals("the wait folder is empty", new java.util.TreeSet<String>(), fileNames(home.resolve("wait")));
            assertTrue("the application of the job logged in the default build", Files.isRegularFile(defaultBuild.resolve("demo.log")));
            assertFalse("the second build is not used yet", Files.exists(secondBuild.resolve("demo.log")));

            // 4. The build list, a run with the second build, and the refused name.
            JsonObject builds4 = tree(get(port[0], token[0], base + "/builds"));
            assertTrue(builds4.toString(), builds4.get("token").getAsBoolean());
            assertEquals(builds4.toString(), "default", builds4.getAsJsonObject("default").get("name").getAsString());
            assertTrue(builds4.toString(), builds4.getAsJsonObject("default").get("exists").getAsBoolean());
            JsonArray names = builds4.getAsJsonArray("list");
            assertEquals(builds4.toString(), 1, names.size());
            assertEquals(builds4.toString(), "second", names.get(0).getAsJsonObject().get("name").getAsString());
            String[] dots = send(port[0], token[0], "POST", base + "/runs", "{\"build\": \"..\"}");
            assertEquals(dots[1], "400", dots[0]);
            Set<String> beforeRun4 = folderNames(sharedRuns);
            String[] run4 = send(port[0], token[0], "POST", base + "/runs", "{\"build\": \"second\"}");
            assertEquals(run4[1], "201", run4[0]);
            String id4 = tree(run4[1]).get("id").getAsString();
            Path folder4 = sharedRuns.resolve(id4);
            assertEquals(Arrays.asList(id4), new ArrayList<String>(newNames(folderNames(sharedRuns), beforeRun4)));

            // The child process of run 4 takes the machine lock a short time after the 201. job-progress.json comes after the
            // lock, and the test needs no probe that takes the machine lock itself.
            long progressEnd = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (!Files.exists(folder4.resolve("job-progress.json")) && System.nanoTime() < progressEnd) Thread.sleep(50);
            assertTrue("run 4 holds the machine: job-progress.json", Files.exists(folder4.resolve("job-progress.json")));

            // 5. While run 4 is in progress, a command with --wait 1 gives exit code 3 after 1 s or more.
            long t5 = System.nanoTime();
            Cli short5 = cli("run", "--agent", agentJar.toString(), "--session", other.toString(), "--home", home.toString(),
                    "--wait", "1");
            long took5 = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t5);
            assertEquals(short5.output, 3, short5.exit);
            assertTrue(short5.output, short5.output.contains("run: the machine is busy"));
            assertTrue("the command waited 1 s: " + took5 + " ms", took5 >= 1000);
            assertFalse("run 4 is still in progress after step 5", Files.exists(folder4.resolve("job-result.json")));
            assertEquals("no run folder of other", new java.util.TreeSet<String>(), folderNames(otherRuns));

            // 6. Two jobs, one for each session, start while run 4 is in progress. Both run after it, one after the other.
            Set<String> beforeSharedJob = folderNames(sharedRuns);
            Process job6a = startCli(work.resolve("cli-job6a.log"), "run", "--agent", agentJar.toString(),
                    "--session", shared.toString(), "--home", home.toString(), "--wait", "120", "--origin", "job a");
            jobs.add(job6a);
            Process job6b = startCli(work.resolve("cli-job6b.log"), "run", "--agent", agentJar.toString(),
                    "--session", other.toString(), "--home", home.toString(), "--wait", "120", "--origin", "job b");
            jobs.add(job6b);
            awaitWaiting(port[0], token[0], "demo", 2, 30);
            assertFalse("run 4 is still in progress when both jobs wait", Files.exists(folder4.resolve("job-result.json")));
            assertTrue("the jobs end", job6a.waitFor(180, TimeUnit.SECONDS));
            assertTrue("the jobs end", job6b.waitFor(180, TimeUnit.SECONDS));
            assertEquals(read(work.resolve("cli-job6a.log")), 0, job6a.exitValue());
            assertEquals(read(work.resolve("cli-job6b.log")), 0, job6b.exitValue());
            assertTrue("run 4 has a result", Files.isRegularFile(folder4.resolve("job-result.json")));
            JsonObject result4 = Json.readTree(folder4.resolve("job-result.json")).getAsJsonObject();
            assertEquals(result4.toString(), "ui", result4.get("origin").getAsString());
            assertEquals(result4.toString(), secondBuild.toRealPath(), Paths.get(result4.get("build").getAsString()).toRealPath());
            assertTrue("the application of run 4 logged in the second build", Files.isRegularFile(secondBuild.resolve("demo.log")));
            JsonObject summary4 = runEntry(listRuns(port[0], "X-Smoker-Token: " + token[0]), id4);
            assertEquals(summary4.toString(), "ui", summary4.get("origin").getAsString());
            JsonObject result6a = Json.readTree(newRunFolder(sharedRuns, beforeSharedJob).resolve("job-result.json")).getAsJsonObject();
            JsonObject result6b = Json.readTree(newRunFolder(otherRuns, new HashSet<String>()).resolve("job-result.json")).getAsJsonObject();
            assertEquals(result6a.toString(), "job a", result6a.get("origin").getAsString());
            assertEquals(result6b.toString(), "job b", result6b.get("origin").getAsString());
            long finished4 = result4.get("finishedAt").getAsLong();
            long startA = result6a.get("startedAt").getAsLong();
            long endA = result6a.get("finishedAt").getAsLong();
            long startB = result6b.get("startedAt").getAsLong();
            long endB = result6b.get("finishedAt").getAsLong();
            assertTrue("job a starts after run 4: " + startA + " " + finished4, startA >= finished4);
            assertTrue("job b starts after run 4: " + startB + " " + finished4, startB >= finished4);
            assertTrue("the two runs do not overlap: a " + startA + ".." + endA + ", b " + startB + ".." + endB,
                    endA <= startB || endB <= startA);
            assertEquals("the wait folder is empty", new java.util.TreeSet<String>(), fileNames(home.resolve("wait")));
        } finally {
            cleanUpShared(port[0], token[0], record, Arrays.asList(sharedRuns, otherRuns), jobs, ui, home);
        }
    }

    /**
     * WP-15 (R-80 to R-85): a running application serves jobs and holds the machine. The home folder has non-ASCII characters
     * and a space. The CLI and the server run on the Java of Maven ({@code smoker.toolJava}, a JDK); the demo runs on the Java of
     * this test (the JRE of {@code -Djvm}). Session {@code demo} (A) has the markers, the lock of the demo, a reset scenario and
     * the input file of the demo; session {@code other} (B) is a plain short suite. The test stops only the processes that it
     * started: the demo that it holds as a {@link Process}, its CLI processes and its ui. The tool stops the others (app close).
     */
    @Test
    public void aRunningApplicationServesJobsAndHoldsTheMachine() throws Exception {
        final String toolJava = System.getProperty("smoker.toolJava");
        assertNotNull("smoker.toolJava", toolJava);
        Path a = Files.createDirectories(work.resolve("session-running-a"));
        Path aScenarios = Files.createDirectories(a.resolve("scenarios"));
        Path aLock = a.resolve("demo.lock");
        Path input = a.resolve("input.txt");
        Path beforeMarker = a.resolve("before.marker");
        Path afterMarker = a.resolve("after.marker");
        Files.copy(demoDir.resolve("suite/short.json"), aScenarios.resolve("short.json"));
        Files.copy(demoDir.resolve("suite/reset.json"), a.resolve("reset.json"));
        String[] demoOptions = {"-Ddemo.holdLock=" + quote(aLock.toString()), "-Ddemo.logPanel=true",
                "-Ddemo.inputFile=" + quote(input.toString())};
        Map<String, Object> aSuite = suiteBase(a, suiteApp(a, demoOptions), "screenshots", "off");
        aSuite.put("scenarios", Arrays.asList("scenarios"));
        aSuite.put("resetScenario", "reset.json");
        aSuite.put("before", Arrays.asList(command(simulator("--touch " + quote(beforeMarker.toString())))));
        aSuite.put("after", Arrays.asList(command(simulator("--touch " + quote(afterMarker.toString())))));
        writeSuite(a.resolve("suite.json"), aSuite);
        writeSession(a, 40);
        Path b = Files.createDirectories(work.resolve("session-running-b"));
        Files.copy(demoDir.resolve("suite/short.json"), Files.createDirectories(b.resolve("scenarios")).resolve("short.json"));
        Map<String, Object> bSuite = suiteBase(b, suiteApp(b), "screenshots", "off");
        bSuite.put("scenarios", Arrays.asList("scenarios"));
        writeSuite(b.resolve("suite.json"), bSuite);
        Map<String, Object> bFile = new LinkedHashMap<String, Object>();
        bFile.put("schemaVersion", 1);
        bFile.put("name", "other");
        bFile.put("keepRuns", 40);
        Json.write(b.resolve("session.json"), bFile);

        Path aRuns = a.resolve("runs");
        Path bRuns = b.resolve("runs");
        Path record = a.resolve("record");
        Path home = Files.createDirectories(work.resolve("home \u00C7a\u011Fr\u0131 \u00D6"));
        Path appDir = home.resolve("app");
        String base = "/api/v1/sessions/demo";
        String[] homeOpt = {"--home", home.toString()};
        List<Process> jobs = new ArrayList<Process>();
        List<Process> demos = new ArrayList<Process>();
        int[] port = new int[1];
        String[] token = new String[1];
        Process ui = startUiWith(toolJava, home, a, port, token, "--agent", agentJar.toString());
        try {
            String[] added = send(port[0], token[0], "POST", "/api/v1/sessions", "{\"mode\": \"add\", \"path\": \""
                    + b.toString().replace("\\", "\\\\") + "\"}");
            assertEquals(added[1], "201", added[0]);

            // 1. Connected: the test starts the demo without the agent. app list shows its id. app connect gives exit code 0.
            Path demoOut1 = work.resolve("running-demo-1.log");
            Path pid1 = work.resolve("running-demo-1.pid");
            Process demo1 = startDemo(demoOut1, a, pid1, demoOptions);
            demos.add(demo1);
            long demoPid1 = awaitPid(pid1, demo1);
            assertFalse("the demo holds its lock", lockIsFree(aLock));
            Cli list = cliWith(toolJava, "app", "list", homeOpt[0], homeOpt[1]);
            assertEquals(list.output, 0, list.exit);
            assertTrue(list.output, Pattern.compile("(?m)^" + demoPid1 + " ").matcher(list.output).find());
            Cli connect = cliWith(toolJava, "app", "connect", "--session", a.toString(), "--agent", agentJar.toString(),
                    "--pid", String.valueOf(demoPid1), homeOpt[0], homeOpt[1]);
            assertEquals(connect.output, 0, connect.exit);
            JsonObject rec1 = Json.readTree(appDir.resolve("app.json")).getAsJsonObject();
            assertEquals(rec1.toString(), "connected", rec1.get("kind").getAsString());
            assertEquals(rec1.toString(), demoPid1, rec1.get("pid").getAsLong());
            assertEquals(rec1.toString(), System.getProperty("java.version"), rec1.get("java").getAsString());

            // 2. A fresh job of each session gives exit code 3 and makes no run folder.
            for (Path session : Arrays.asList(a, b)) {
                Cli busy = cliWith(toolJava, "run", "--agent", agentJar.toString(), "--session", session.toString(), homeOpt[0], homeOpt[1]);
                assertEquals(busy.output, 3, busy.exit);
                assertTrue(busy.output, busy.output.contains("the machine is busy"));
            }
            assertEquals("no run folder of A", new java.util.TreeSet<String>(), folderNames(aRuns));
            assertEquals("no run folder of B", new java.util.TreeSet<String>(), folderNames(bRuns));

            // 3. Run 1 gives NO_GOLDEN; after approve, run 2 gives PASS in the connected application, with the step reset.
            Path run1 = runningRun(toolJava, agentJar, a, aRuns, homeOpt, new HashSet<String>(), 0);
            JsonObject job1 = Json.readTree(run1.resolve("job-result.json")).getAsJsonObject();
            assertEquals(job1.toString(), "NO_GOLDEN", scenarioEntry(job1, "short").get("status").getAsString());
            assertEquals(job1.toString(), 0, suiteResult(run1).get("applicationStarts").getAsInt());
            assertEquals(job1.toString(), "connected", job1.get("application").getAsString());
            assertFalse("the demo holds its lock", lockIsFree(aLock));
            Cli approve = cliWith(toolJava, "approve", "--run", run1.resolve("short").toString(), "--scenario",
                    aScenarios.resolve("short.json").toString());
            assertEquals(approve.output, 0, approve.exit);
            Path run2 = runningRun(toolJava, agentJar, a, aRuns, homeOpt, folderNames(aRuns), 0);
            JsonObject job2 = Json.readTree(run2.resolve("job-result.json")).getAsJsonObject();
            assertEquals(job2.toString(), "PASS", scenarioEntry(job2, "short").get("status").getAsString());
            assertEquals(job2.toString(), 0, suiteResult(run2).get("applicationStarts").getAsInt());
            assertEquals(job2.toString(), "connected", job2.get("application").getAsString());
            List<String> ids2 = stepIds(result(run2.resolve("short")));
            assertTrue(ids2.toString(), ids2.contains("reset"));
            assertFalse(ids2.toString(), ids2.contains("startup"));
            assertFalse("the demo holds its lock", lockIsFree(aLock));

            // 4. A scenario with a log hit runs two times: each result has one hit.
            String log1 = "{\"schemaVersion\": 2, \"name\": \"log1\", \"startupTimeoutMs\": 30000, \"quietMs\": 300, \"stepTimeoutMs\": 10000,\n"
                    + "\"ignore\": {\"paths\": [], \"attributes\": [], \"valuePatterns\": []},\n"
                    + "\"steps\": [{\"id\": \"s001\", \"name\": \"log an error\", \"action\": {\"type\": \"CLICK\", \"locator\": {\"name\": \"demo.logTrace\"}}}]}\n";
            Files.write(aScenarios.resolve("log1.json"), log1.getBytes(StandardCharsets.UTF_8));
            for (int i = 0; i < 2; i++) {
                Path logRun = runningRun(toolJava, agentJar, a, aRuns, homeOpt, folderNames(aRuns), 1);
                RunResult r = result(logRun.resolve("log1"));
                RunResult.StepResult s1 = assertStepStatus(r, "s001", RunResult.Status.FAIL);
                assertEquals("run " + i + ": " + s1.logHits, 1, s1.logHits.size());
                JsonObject jl = Json.readTree(logRun.resolve("job-result.json")).getAsJsonObject();
                assertEquals(jl.toString(), "PASS", scenarioEntry(jl, "short").get("status").getAsString());
            }
            Files.delete(aScenarios.resolve("log1.json"));

            // 5. A wrong golden in the first scenario: FAIL with the note; the second scenario passes; no start.
            String wrong = read(aScenarios.resolve("short.json")).replace("\"Kerem\"", "\"Zed\"").replace("\"short\"", "\"aa-wrong\"");
            Files.write(aScenarios.resolve("aa-wrong.json"), wrong.getBytes(StandardCharsets.UTF_8));
            Files.copy(ScenarioFiles.goldenPath(aScenarios.resolve("short.json")), ScenarioFiles.goldenPath(aScenarios.resolve("aa-wrong.json")));
            Path run5 = runningRun(toolJava, agentJar, a, aRuns, homeOpt, folderNames(aRuns), 1);
            JsonObject job5 = Json.readTree(run5.resolve("job-result.json")).getAsJsonObject();
            JsonObject wrong5 = scenarioEntry(suiteResult(run5), "aa-wrong");
            assertEquals(job5.toString(), "FAIL", wrong5.get("status").getAsString());
            assertEquals(job5.toString(), "ran in a running application", wrong5.get("note").getAsString());
            assertEquals(job5.toString(), "PASS", scenarioEntry(job5, "short").get("status").getAsString());
            assertEquals(job5.toString(), 0, suiteResult(run5).get("applicationStarts").getAsInt());
            Files.delete(aScenarios.resolve("aa-wrong.json"));
            Files.delete(ScenarioFiles.goldenPath(aScenarios.resolve("aa-wrong.json")));

            // 6. A recording through the server: resetting, ready, one step, save, stop. The application lives.
            String[] start = send(port[0], token[0], "POST", base + "/record", "{\"newScenario\": \"rec-greet\"}");
            assertEquals(start[1], "201", start[0]);
            List<String> phases = new ArrayList<String>();
            Events events = new Events("record in the running application", port[0], base + "/record/events?token=" + token[0], 180);
            try {
                String[] ev;
                while (!phases.contains("ready") && (ev = events.next()) != null) {
                    if ("end".equals(ev[0])) fail("the recording ended before ready: " + events.lastState + recordLogs(record));
                    String phase = tree(ev[1]).get("phase").getAsString();
                    if (phases.isEmpty() || !phases.get(phases.size() - 1).equals(phase)) phases.add(phase);
                }
            } finally {
                events.close();
            }
            assertTrue("the phases " + phases + recordLogs(record), phases.contains("ready"));
            assertTrue("the phases " + phases, phases.contains("resetting"));
            assertTrue("resetting comes before ready: " + phases, phases.indexOf("resetting") < phases.indexOf("ready"));
            assertCommand(port[0], token[0], "{\"cmd\": \"record\"}");
            awaitRecord(port[0], token[0], record, "recording on", 10, st -> st.get("recording").getAsBoolean());
            appendLine(input, "type\tdemo.name\tAda");
            JsonObject one = awaitRecord(port[0], token[0], record, "one step with its golden", 60,
                    st -> steps(st).size() == 1 && "ok".equals(golden(st, 0)));
            assertEquals(one.toString(), "SET_TEXT", stepOf(one, 0).get("type").getAsString());
            String[] saved = send(port[0], token[0], "POST", base + "/record/save", "{}");
            assertEquals(saved[1], "200", saved[0]);
            assertEquals(saved[1], 1, tree(saved[1]).get("steps").getAsInt());
            assertTrue("the scenario file", Files.isRegularFile(aScenarios.resolve("rec-greet.json")));
            endRecording(port[0], token[0], record, "recording");
            assertTrue("record.lock is free", lockIsFree(record.resolve("record.lock")));
            JsonObject recResult = Json.readTree(record.resolve("record-result.json")).getAsJsonObject();
            assertTrue(recResult.toString(), recResult.get("left").getAsBoolean());
            assertTrue("the demo lives", demo1.isAlive());
            assertFalse("the demo holds its lock", lockIsFree(aLock));
            for (String n : fileNames(aScenarios)) if (n.startsWith("rec-greet")) Files.delete(aScenarios.resolve(n));

            // 7. app disconnect: the lock is free, the record is gone, the demo lives and has no exception in its output.
            int outBefore7 = read(demoOut1).length();
            Cli disconnect = cliWith(toolJava, "app", "disconnect", homeOpt[0], homeOpt[1]);
            assertEquals(disconnect.output, 0, disconnect.exit);
            assertTrue("app.lock is free", lockIsFree(appDir.resolve("app.lock")));
            assertFalse("app.json is gone", Files.exists(appDir.resolve("app.json")));
            assertTrue("the demo lives", demo1.isAlive());
            String out7 = read(demoOut1).substring(outBefore7);
            assertFalse("no exception in the output of the demo after the disconnect: " + out7, out7.contains("Exception"));
            Path bRun1 = runningFreshRun(toolJava, agentJar, b, bRuns, homeOpt, new HashSet<String>());
            JsonObject bJob1 = Json.readTree(bRun1.resolve("job-result.json")).getAsJsonObject();
            assertEquals(bJob1.toString(), "NO_GOLDEN", scenarioEntry(bJob1, "short").get("status").getAsString());
            // The demo of item 1 holds the lock that the suite of A needs: the test ends its own process.
            demo1.destroy();
            assertTrue("the first demo ends", demo1.waitFor(60, TimeUnit.SECONDS));
            assertAppLockFreeSoon(aLock, "the first demo");
            Files.deleteIfExists(input);

            // 8. Started: app start, the before marker, two runs with --running, a run from the UI, a waiting job.
            Cli start8 = cliWith(toolJava, "app", "start", "--session", a.toString(), "--agent", agentJar.toString(), homeOpt[0], homeOpt[1]);
            assertEquals(start8.output, 0, start8.exit);
            assertTrue("the before marker", Files.isRegularFile(beforeMarker));
            JsonObject rec8 = Json.readTree(appDir.resolve("app.json")).getAsJsonObject();
            assertEquals(rec8.toString(), "started", rec8.get("kind").getAsString());
            for (int i = 0; i < 2; i++) {
                Path r8 = runningRun(toolJava, agentJar, a, aRuns, homeOpt, folderNames(aRuns), 0);
                JsonObject j8 = Json.readTree(r8.resolve("job-result.json")).getAsJsonObject();
                assertEquals(j8.toString(), "PASS", scenarioEntry(j8, "short").get("status").getAsString());
                assertEquals(j8.toString(), "started", j8.get("application").getAsString());
            }
            Path uiRun8 = uiRun(port[0], token[0], aRuns, "run from the UI");
            JsonObject uiJob = Json.readTree(uiRun8.resolve("job-result.json")).getAsJsonObject();
            assertEquals(uiJob.toString(), "PASS", scenarioEntry(uiJob, "short").get("status").getAsString());
            assertEquals(uiJob.toString(), "started", uiJob.get("application").getAsString());
            assertEquals(uiJob.toString(), 0, suiteResult(uiRun8).get("applicationStarts").getAsInt());
            JsonObject appState = tree(get(port[0], token[0], "/api/v1/app"));
            assertEquals(appState.toString(), "running", appState.get("state").getAsString());
            assertEquals(appState.toString(), "started", appState.get("kind").getAsString());
            Set<String> bBefore = folderNames(bRuns);
            Process bJob = startCliWith(toolJava, work.resolve("running-b-job.log"), "run", "--agent", agentJar.toString(),
                    "--session", b.toString(), homeOpt[0], homeOpt[1], "--wait", "60", "--origin", "job b");
            jobs.add(bJob);
            awaitWaiting(port[0], token[0], "other", 1, 30);
            assertTrue("the job waits", bJob.isAlive());

            // 9. app close: the lock is free, the after marker, the record is gone. Then the job runs.
            Cli close9 = cliWith(toolJava, "app", "close", homeOpt[0], homeOpt[1]);
            assertEquals(close9.output, 0, close9.exit);
            assertAppLockFreeSoon(aLock, "the started demo");
            assertTrue("the after marker", Files.isRegularFile(afterMarker));
            assertFalse("app.json is gone", Files.exists(appDir.resolve("app.json")));
            assertTrue("the job ends", bJob.waitFor(180, TimeUnit.SECONDS));
            assertEquals(read(work.resolve("running-b-job.log")), 0, bJob.exitValue());
            newRunFolder(bRuns, bBefore);

            // 10. Restart of a started application: a new process id, the markers again, a run passes.
            Files.deleteIfExists(beforeMarker);
            Files.deleteIfExists(afterMarker);
            Files.deleteIfExists(input);
            Cli start10 = cliWith(toolJava, "app", "start", "--session", a.toString(), "--agent", agentJar.toString(), homeOpt[0], homeOpt[1]);
            assertEquals(start10.output, 0, start10.exit);
            long pid10 = Json.readTree(appDir.resolve("app.json")).getAsJsonObject().get("pid").getAsLong();
            Files.delete(beforeMarker);
            Cli restart10 = cliWith(toolJava, "app", "restart", homeOpt[0], homeOpt[1]);
            assertEquals(restart10.output, 0, restart10.exit);
            long newPid10 = Json.readTree(appDir.resolve("app.json")).getAsJsonObject().get("pid").getAsLong();
            assertTrue("a new process id: " + pid10 + " " + newPid10, pid10 != newPid10);
            assertTrue("the after marker again", Files.isRegularFile(afterMarker));
            assertTrue("the before marker again", Files.isRegularFile(beforeMarker));
            Path r10 = runningRun(toolJava, agentJar, a, aRuns, homeOpt, folderNames(aRuns), 0);
            assertEquals("PASS", scenarioEntry(Json.readTree(r10.resolve("job-result.json")).getAsJsonObject(), "short").get("status").getAsString());
            Cli close10 = cliWith(toolJava, "app", "close", homeOpt[0], homeOpt[1]);
            assertEquals(close10.output, 0, close10.exit);
            assertAppLockFreeSoon(aLock, "the restarted demo");
            // A connected application: app restart ends the process of the test, and the suite starts the product.
            Path demoOut2 = work.resolve("running-demo-2.log");
            Path pid2 = work.resolve("running-demo-2.pid");
            Files.deleteIfExists(pid2);
            Process demo2 = startDemo(demoOut2, a, pid2, demoOptions);
            demos.add(demo2);
            long demoPid2 = awaitPid(pid2, demo2);
            Cli connect2 = cliWith(toolJava, "app", "connect", "--session", a.toString(), "--agent", agentJar.toString(),
                    "--pid", String.valueOf(demoPid2), homeOpt[0], homeOpt[1]);
            assertEquals(connect2.output, 0, connect2.exit);
            Cli restart2 = cliWith(toolJava, "app", "restart", homeOpt[0], homeOpt[1]);
            assertEquals(restart2.output, 0, restart2.exit);
            assertFalse("the process of the test is gone", demo2.isAlive());
            JsonObject rec2 = Json.readTree(appDir.resolve("app.json")).getAsJsonObject();
            assertEquals(rec2.toString(), "started", rec2.get("kind").getAsString());
            assertTrue(rec2.toString(), rec2.get("pid").getAsLong() != demoPid2);
            Path r10b = runningRun(toolJava, agentJar, a, aRuns, homeOpt, folderNames(aRuns), 0);
            assertEquals("PASS", scenarioEntry(Json.readTree(r10b.resolve("job-result.json")).getAsJsonObject(), "short").get("status").getAsString());
            Cli close10b = cliWith(toolJava, "app", "close", homeOpt[0], homeOpt[1]);
            assertEquals(close10b.output, 0, close10b.exit);
            assertAppLockFreeSoon(aLock, "the second restart");

            // 11. Ended: app start, the demo ends on its own (the exit button), the state is ended, and the next job cleans up.
            Files.deleteIfExists(input);
            Files.deleteIfExists(afterMarker);
            Cli start11 = cliWith(toolJava, "app", "start", "--session", a.toString(), "--agent", agentJar.toString(), homeOpt[0], homeOpt[1]);
            assertEquals(start11.output, 0, start11.exit);
            Path r11 = runningRun(toolJava, agentJar, a, aRuns, homeOpt, folderNames(aRuns), 0); // the window shows
            assertTrue(r11.toString(), Files.isRegularFile(r11.resolve("job-result.json")));
            appendLine(input, "click\tdemo.exit");
            long end11 = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            String state11 = "";
            while (System.nanoTime() < end11) {
                state11 = tree(get(port[0], token[0], "/api/v1/app")).get("state").getAsString();
                if ("ended".equals(state11)) break;
                Thread.sleep(300);
            }
            assertEquals("the application ended", "ended", state11);
            assertFalse("the after marker comes with the clean-up", Files.exists(afterMarker));
            Set<String> bBefore11 = folderNames(bRuns);
            Cli fresh11 = runSessionWith(toolJava, b, home);
            assertEquals(fresh11.output, 0, fresh11.exit);
            assertTrue(fresh11.output, fresh11.output.contains("clean-up of the ended application of"));
            assertTrue("the after marker", Files.isRegularFile(afterMarker));
            Path bRun11 = newRunFolder(bRuns, bBefore11);
            assertTrue(Files.isRegularFile(bRun11.resolve("job-result.json")));
            assertFalse("app.json is gone", Files.exists(appDir.resolve("app.json")));
        } finally {
            cleanUpRunning(toolJava, port[0], token[0], record, Arrays.asList(aRuns, bRuns), jobs, demos, ui, home);
        }
    }

    /**
     * F-38 (R-88 to R-92): a skipped scenario and a skipped step, a run of one scenario, and delete, rename and duplicate
     * of a scenario through the server, each with an undo that puts back the bytes. The suite names each scenario file
     * (file entries), so rename, delete and duplicate change the suite file too.
     */
    @Test
    public void scenarioManagementSkipsRunsOneAndUndoes() throws Exception {
        Path session = Files.createDirectories(work.resolve("session-manage"));
        Path scenarioDir = Files.createDirectories(session.resolve("scenarios"));
        String shortText = read(demoDir.resolve("suite/short.json"));
        String asleepText = shortText.replace("\"name\": \"short\",",
                "\"name\": \"asleep\", \"skip\": true, \"skipReason\": \"known failure\",");
        String partialText = shortText.replace("\"name\": \"short\"", "\"name\": \"partial\"").replace(
                "{ \"id\": \"s002\", \"name\": \"clear name\",",
                "{ \"id\": \"s002\", \"name\": \"clear name\", \"skip\": true, \"skipReason\": \"fails until fixed\",");
        String thirdText = shortText.replace("\"name\": \"short\"", "\"name\": \"third\"");
        assertTrue(asleepText, asleepText.contains("\"skip\": true"));
        assertTrue(partialText, partialText.contains("\"skip\": true"));
        assertTrue(thirdText, thirdText.contains("\"name\": \"third\""));
        Path asleep = scenarioDir.resolve("asleep.json");
        Path partial = scenarioDir.resolve("partial.json");
        Path third = scenarioDir.resolve("third.json");
        Files.write(asleep, asleepText.getBytes(StandardCharsets.UTF_8));
        Files.write(partial, partialText.getBytes(StandardCharsets.UTF_8));
        Files.write(third, thirdText.getBytes(StandardCharsets.UTF_8));
        Path suiteFile = session.resolve("suite.json");
        Map<String, Object> suite = suiteBase(session, suiteApp(session), "screenshots", "off");
        suite.put("scenarios", Arrays.asList("scenarios/asleep.json", "scenarios/partial.json", "scenarios/third.json"));
        writeSuite(suiteFile, suite);
        writeSession(session, 20);
        Path runs = session.resolve("runs");
        Path home = Files.createDirectories(work.resolve("ui-home-manage"));
        String base = "/api/v1/sessions/demo";

        // 1. A skipped scenario and a skipped step. Run 1 gives the goldens; run 2 shows the skips in each output.
        Cli run1 = runSession(session, home);
        assertEquals(run1.output, 0, run1.exit);
        assertTrue(run1.output, run1.output.contains("scenario 'asleep' SKIPPED (known failure)"));
        Path first = newRunFolder(runs, new HashSet<String>());
        for (String key : Arrays.asList("partial", "third")) {
            Cli approve = cli("approve", "--run", first.resolve(key).toString(), "--scenario", scenarioDir.resolve(key + ".json").toString());
            assertEquals(approve.output, 0, approve.exit);
        }
        assertFalse("a skipped step gets no golden", ScenarioFiles.readGolden(partial).containsKey("s002"));

        Set<String> afterFirst = folderNames(runs);
        Cli run2 = runSession(session, home);
        assertEquals(run2.output, 0, run2.exit);
        Path second = newRunFolder(runs, afterFirst);
        Map<String, String> status2 = statuses(second);
        assertEquals(status2.toString(), "SKIPPED", status2.get("asleep"));
        assertEquals(status2.toString(), "PASS", status2.get("partial"));
        assertEquals(status2.toString(), "PASS", status2.get("third"));
        JsonObject job2 = Json.readTree(second.resolve("job-result.json")).getAsJsonObject();
        assertEquals(job2.toString(), 1, job2.get("skipped").getAsInt());
        assertFalse(job2.toString(), job2.has("only"));
        assertEquals(job2.toString(), "known failure", scenarioEntry(job2, "asleep").get("skipReason").getAsString());
        assertEquals(job2.toString(), 1, scenarioEntry(job2, "partial").get("skippedSteps").getAsInt());
        assertStepStatus(result(second.resolve("partial")), "s002", RunResult.Status.SKIPPED);
        assertTrue(appOutput(second), appOutput(second).contains("s002 SKIPPED (fails until fixed)"));
        Path junit = second.resolve("junit.xml");
        assertJUnitXmlIsValid(junit);
        String junitText = read(junit);
        assertTrue(junitText, junitText.contains("<skipped message=\"known failure\"/>"));
        assertTrue(junitText, junitText.contains("<skipped message=\"fails until fixed\"/>"));
        String report = read(second.resolve("report.html"));
        assertTrue(report, report.contains("Passed, 2 skipped"));
        assertTrue(report, report.contains("Skipped: known failure"));

        // 2. A run of one scenario: only its folder, the field only; the other scenarios keep the status of run 2.
        Set<String> afterSecond = folderNames(runs);
        Cli wrong = cli("run", "--agent", agentJar.toString(), "--session", session.toString(), "--home", home.toString(),
                "--only", "nope");
        assertEquals(wrong.output, 2, wrong.exit);
        assertTrue(wrong.output, wrong.output.contains("run: no scenario nope in the suite"));
        assertEquals("a refused --only makes no run folder", afterSecond, folderNames(runs));
        Cli only = cli("run", "--agent", agentJar.toString(), "--session", session.toString(), "--home", home.toString(),
                "--only", "partial");
        assertEquals(only.output, 0, only.exit);
        Path onlyRun = newRunFolder(runs, afterSecond);
        assertEquals(Arrays.asList("partial"), new ArrayList<String>(folderNames(onlyRun)));
        JsonObject onlyJob = Json.readTree(onlyRun.resolve("job-result.json")).getAsJsonObject();
        assertEquals(onlyJob.toString(), "[\"partial\"]", onlyJob.getAsJsonArray("only").toString());
        assertEquals(onlyJob.toString(), 1, onlyJob.getAsJsonArray("scenarios").size());

        int[] port = new int[1];
        String[] token = new String[1];
        Process ui = startUi(home, session, port, token, "--agent", agentJar.toString());
        try {
            Map<String, String> listed = scenarioStatuses(port[0], token[0]);
            assertEquals(listed.toString(), "SKIPPED", listed.get("asleep"));
            assertEquals(listed.toString(), "PASS", listed.get("partial"));
            assertEquals(listed.toString(), "PASS", listed.get("third"));
            JsonObject onlyEntry = runEntry(listRuns(port[0], "X-Smoker-Token: " + token[0]), onlyRun.getFileName().toString());
            assertEquals(onlyEntry.toString(), "[\"partial\"]", onlyEntry.getAsJsonArray("only").toString());

            // 3a. Duplicate: a new key and a file entry after the source; its run passes at once (the golden is copied).
            byte[] suite0 = Files.readAllBytes(suiteFile);
            String[] dup = send(port[0], token[0], "POST", base + "/scenarios/third/duplicate", "{\"name\": \"third-copy\"}");
            assertEquals(dup[1], "201", dup[0]);
            assertEquals(dup[1], "third-copy", tree(dup[1]).get("key").getAsString());
            assertTrue(dup[1], tree(dup[1]).get("suiteChanged").getAsBoolean());
            Path copy = scenarioDir.resolve("third-copy.json");
            assertTrue("the golden is copied", Arrays.equals(Files.readAllBytes(ScenarioFiles.goldenPath(third)),
                    Files.readAllBytes(ScenarioFiles.goldenPath(copy))));
            assertEquals("third-copy", ScenarioFiles.readScenario(copy).name);
            assertEquals("[\"scenarios/asleep.json\",\"scenarios/partial.json\",\"scenarios/third.json\",\"scenarios/third-copy.json\"]",
                    Json.readTree(suiteFile).getAsJsonObject().getAsJsonArray("scenarios").toString());
            Path copyRun = uiRun(port[0], token[0], runs, "run of the copy", "{\"only\": [\"third-copy\"]}");
            assertEquals(Arrays.asList("third-copy"), new ArrayList<String>(folderNames(copyRun)));
            assertEquals("PASS", statuses(copyRun).get("third-copy"));
            String[] dupUndo = send(port[0], token[0], "POST", base + "/scenario-files/undo", "{}");
            assertEquals(dupUndo[1], "200", dupUndo[0]);
            assertFalse("the undo deletes the copy", Files.exists(copy));
            assertFalse("the undo deletes the golden of the copy", Files.exists(ScenarioFiles.goldenPath(copy)));
            assertTrue("the suite has its bytes before the duplicate", Arrays.equals(suite0, Files.readAllBytes(suiteFile)));

            // 3b. Rename: all files move, the name field and the file entry follow; the undo puts back each byte.
            byte[] third0 = Files.readAllBytes(third);
            byte[] thirdGolden0 = Files.readAllBytes(ScenarioFiles.goldenPath(third));
            String[] ren = send(port[0], token[0], "POST", base + "/scenarios/third/rename", "{\"name\": \"renamed\"}");
            assertEquals(ren[1], "200", ren[0]);
            assertEquals(ren[1], "renamed", tree(ren[1]).get("key").getAsString());
            assertTrue(ren[1], tree(ren[1]).get("suiteChanged").getAsBoolean());
            Path renamed = scenarioDir.resolve("renamed.json");
            assertFalse(Files.exists(third));
            assertFalse(Files.exists(ScenarioFiles.goldenPath(third)));
            assertTrue("the golden moves", Arrays.equals(thirdGolden0, Files.readAllBytes(ScenarioFiles.goldenPath(renamed))));
            assertEquals("renamed", ScenarioFiles.readScenario(renamed).name);
            assertEquals("[\"scenarios/asleep.json\",\"scenarios/partial.json\",\"scenarios/renamed.json\"]",
                    Json.readTree(suiteFile).getAsJsonObject().getAsJsonArray("scenarios").toString());
            JsonObject afterRename = tree(get(port[0], token[0], base)).getAsJsonObject("scenarioFilesUndo");
            assertEquals(afterRename.toString(), "rename", afterRename.get("what").getAsString());
            String[] renUndo = send(port[0], token[0], "POST", base + "/scenario-files/undo", "{}");
            assertEquals(renUndo[1], "200", renUndo[0]);
            assertEquals(renUndo[1], "third", tree(renUndo[1]).get("key").getAsString());
            assertTrue("third.json has its bytes again", Arrays.equals(third0, Files.readAllBytes(third)));
            assertTrue("third.golden.json has its bytes again", Arrays.equals(thirdGolden0, Files.readAllBytes(ScenarioFiles.goldenPath(third))));
            assertTrue("the suite has its bytes before the rename", Arrays.equals(suite0, Files.readAllBytes(suiteFile)));
            assertFalse(Files.exists(renamed));
            assertFalse(Files.exists(ScenarioFiles.goldenPath(renamed)));

            // 3c. Delete: the files and the file entry go; the undo puts back each byte.
            byte[] partial0 = Files.readAllBytes(partial);
            byte[] partialGolden0 = Files.readAllBytes(ScenarioFiles.goldenPath(partial));
            String[] del = send(port[0], token[0], "DELETE", base + "/scenarios/partial", null);
            assertEquals(del[1], "200", del[0]);
            assertEquals(del[1], "partial", tree(del[1]).get("deleted").getAsString());
            assertTrue(del[1], tree(del[1]).get("suiteChanged").getAsBoolean());
            assertFalse(Files.exists(partial));
            assertFalse(Files.exists(ScenarioFiles.goldenPath(partial)));
            assertEquals("[\"scenarios/asleep.json\",\"scenarios/third.json\"]",
                    Json.readTree(suiteFile).getAsJsonObject().getAsJsonArray("scenarios").toString());
            assertFalse("the list has no partial", scenarioStatuses(port[0], token[0]).containsKey("partial"));
            JsonObject afterDelete = tree(get(port[0], token[0], base)).getAsJsonObject("scenarioFilesUndo");
            assertEquals(afterDelete.toString(), "delete", afterDelete.get("what").getAsString());
            assertEquals(afterDelete.toString(), "partial", afterDelete.get("key").getAsString());
            String[] delUndo = send(port[0], token[0], "POST", base + "/scenario-files/undo", "{}");
            assertEquals(delUndo[1], "200", delUndo[0]);
            assertEquals(delUndo[1], "partial", tree(delUndo[1]).get("key").getAsString());
            assertTrue("partial.json has its bytes again", Arrays.equals(partial0, Files.readAllBytes(partial)));
            assertTrue("partial.golden.json has its bytes again", Arrays.equals(partialGolden0, Files.readAllBytes(ScenarioFiles.goldenPath(partial))));
            assertTrue("the suite has its bytes before the delete", Arrays.equals(suite0, Files.readAllBytes(suiteFile)));
            assertFalse("the slot is empty after the undo", tree(get(port[0], token[0], base)).has("scenarioFilesUndo"));

            // 3d. The skip request sets the root skip; the undo of the scenario puts back its bytes.
            String[] skip = send(port[0], token[0], "PUT", base + "/scenarios/third/skip", "{\"skip\": true, \"reason\": \"later\"}");
            assertEquals(skip[1], "200", skip[0]);
            Scenario skipped = ScenarioFiles.readScenario(third);
            assertTrue(skipped.skipped());
            assertEquals("later", skipped.skipReason);
            String[] skipUndo = send(port[0], token[0], "POST", base + "/scenarios/third/undo", "{}");
            assertEquals(skipUndo[1], "200", skipUndo[0]);
            assertTrue("third.json has its bytes before the skip", Arrays.equals(third0, Files.readAllBytes(third)));

            // 4. A delete during a run is refused and changes no file.
            String[] start = send(port[0], token[0], "POST", base + "/runs", "{}");
            assertEquals(start[1], "201", start[0]);
            String[] busy = send(port[0], token[0], "DELETE", base + "/scenarios/third", null);
            assertEquals(busy[1], "409", busy[0]);
            assertTrue(busy[1], busy[1].contains("delete: a run of this session is in progress"));
            assertTrue("third.json stays", Arrays.equals(third0, Files.readAllBytes(third)));
            assertTrue("the suite stays", Arrays.equals(suite0, Files.readAllBytes(suiteFile)));
            awaitUiRun(port[0], token[0], runs, "the run during the delete", tree(start[1]).get("id").getAsString());
        } finally {
            cleanUpLive(port[0], token[0], runs, session.resolve("app.lock"), null, ui);
        }
    }

    /** The {@code lastStatus} of each scenario of {@code GET .../scenarios} of the session {@code demo}; absent for none. */
    private static Map<String, String> scenarioStatuses(int port, String token) throws IOException {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (JsonElement e : com.google.gson.JsonParser.parseString(get(port, token, "/api/v1/sessions/demo/scenarios")).getAsJsonArray()) {
            JsonObject o = e.getAsJsonObject();
            m.put(o.get("key").getAsString(), o.has("lastStatus") ? o.get("lastStatus").getAsString() : null);
        }
        return m;
    }

    /** Starts the demo without the agent, on the Java of this test. Its output goes to {@code out}. */
    private static Process startDemo(Path out, Path workDir, Path pidFile, String... demoOptions) throws IOException {
        List<String> cmd = new ArrayList<String>();
        cmd.add(java);
        cmd.addAll(Arrays.asList(localeArgs().split(" ")));
        // The options are written for a suite file (a value in quotes). Here each one is one argument of ProcessBuilder: drop the quotes
        // and do not escape for Windows (an escape before the drop left a backslash before and after the path, and the demo could not
        // open it; Windows CI run 48219326702).
        for (String o : demoOptions) cmd.add(o.replace("\"", ""));
        cmd.add("-Ddemo.pidFile=" + pidFile);
        cmd.add("-Ddemo.log=" + workDir.resolve("demo.log"));
        cmd.add("-jar");
        cmd.add(demoJar.toString());
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(workDir.toFile()).redirectErrorStream(true).redirectOutput(out.toFile());
        pb.environment().remove("JAVA_TOOL_OPTIONS");
        return pb.start();
    }

    /** Waits for the process id file of a demo that the test started. The id is the id of {@code process}. */
    private static long awaitPid(Path pidFile, Process process) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < end) {
            assertTrue("the demo ended: " + process.isAlive(), process.isAlive());
            if (Files.isRegularFile(pidFile) && Files.size(pidFile) > 0) {
                return Long.parseLong(read(pidFile).trim());
            }
            Thread.sleep(100);
        }
        fail("no pid file " + pidFile);
        return 0;
    }

    /** {@code run --session --running}; the exit code must be {@code exit}. @return the new run folder */
    private static Path runningRun(String toolJava, Path agent, Path session, Path runs, String[] homeOpt, Set<String> before, int exit)
            throws Exception {
        Cli c = cliWith(toolJava, "run", "--agent", agent.toString(), "--session", session.toString(), "--running", homeOpt[0], homeOpt[1]);
        assertEquals(c.output, exit, c.exit);
        return newRunFolder(runs, before);
    }

    /** {@code run --session} (a fresh application). @return the new run folder */
    private static Path runningFreshRun(String toolJava, Path agent, Path session, Path runs, String[] homeOpt, Set<String> before)
            throws Exception {
        Cli c = cliWith(toolJava, "run", "--agent", agent.toString(), "--session", session.toString(), homeOpt[0], homeOpt[1]);
        assertEquals(c.output, 0, c.exit);
        return newRunFolder(runs, before);
    }

    private static Cli runSessionWith(String toolJava, Path session, Path home) throws Exception {
        return cliWith(toolJava, "run", "--agent", agentJar.toString(), "--session", session.toString(), "--home", home.toString());
    }

    private static List<String> stepIds(RunResult r) {
        List<String> ids = new ArrayList<String>();
        for (RunResult.StepResult s : r.steps) ids.add(s.stepId);
        return ids;
    }

    /**
     * The clean-up of the running-application test, also after a failure. It stops a recording and the runs without a result, ends
     * the CLI processes that the test started (with force after 60 s), asks the tool to close or disconnect the application of this
     * home (the tool stops what it started), ends the demo processes that the test holds, and ends ui. It stops no other process.
     */
    private static void cleanUpRunning(String toolJava, int port, String token, Path record, List<Path> runFolders, List<Process> jobs,
            List<Process> demos, Process ui, Path home) throws Exception {
        try {
            if (Files.isDirectory(record) && Files.exists(record.resolve("record.json")) && !Files.exists(record.resolve("record-result.json"))) {
                Files.write(record.resolve("stop-request"), new byte[0]);
            }
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (System.nanoTime() < end) {
                boolean alive = false;
                for (Path runs : runFolders) {
                    if (!Files.isDirectory(runs)) continue;
                    String sessionId = runs.getParent().getFileName().toString().endsWith("-b") ? "other" : "demo";
                    for (String id : folderNames(runs)) {
                        Path folder = runs.resolve(id);
                        if (Files.exists(folder.resolve("job-result.json"))) continue;
                        if (port != 0) {
                            http(port, "POST", "/api/v1/sessions/" + sessionId + "/runs/" + id + "/stop", "{}",
                                    "X-Smoker-Token: " + token, "Content-Type: application/json", "Origin: http://127.0.0.1:" + port);
                        }
                        Files.write(folder.resolve("stop-request"), new byte[0]);
                        if (Files.exists(folder.resolve("job-progress.json"))) alive = true;
                    }
                }
                for (Process p : jobs) alive |= p.isAlive();
                if (!alive) break;
                Thread.sleep(500);
            }
        } catch (Throwable t) {
            System.err.println("clean-up of the running-application test: " + t);
        } finally {
            try {
                for (Process p : jobs) {
                    if (p.isAlive()) {
                        System.err.println("clean-up of the running-application test: a job process lives and is ended with force");
                        p.destroyForcibly();
                        p.waitFor(30, TimeUnit.SECONDS);
                    }
                }
                if (Files.exists(home.resolve("app").resolve("app.json"))) {
                    Cli close = cliWith(toolJava, "app", "close", "--home", home.toString());
                    if (close.exit == 3) { // the machine was busy: the job processes ended above, so try once more (final review M-15)
                        Thread.sleep(2000);
                        close = cliWith(toolJava, "app", "close", "--home", home.toString());
                    }
                    if (close.exit != 0) cliWith(toolJava, "app", "disconnect", "--agent", agentJar.toString(), "--home", home.toString());
                    if (Files.exists(home.resolve("app").resolve("app.json"))) {
                        System.err.println("clean-up of the running-application test: the record of the application stays in " + home
                                + "; a demo application can live");
                    }
                }
            } catch (Throwable t) {
                System.err.println("clean-up of the running-application test: " + t);
            } finally {
                for (Process p : demos) {
                    if (p.isAlive()) {
                        p.destroyForcibly();
                        p.waitFor(30, TimeUnit.SECONDS);
                    }
                }
                endUi(ui);
            }
        }
    }

    /** The names in {@code now} that are not in {@code before}. */
    private static Set<String> newNames(Set<String> now, Set<String> before) {
        Set<String> r = new java.util.TreeSet<String>(now);
        r.removeAll(before);
        return r;
    }

    /** Waits until {@code run.waiting} of the session has {@code count} entries. @return the entries */
    private static JsonArray awaitWaiting(int port, String token, String sessionId, int count, long limitS) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(limitS);
        String last = "(none)";
        while (System.nanoTime() < end) {
            JsonObject run = tree(get(port, token, "/api/v1/sessions/" + sessionId)).getAsJsonObject("run");
            last = run.toString();
            if (run.has("waiting") && run.getAsJsonArray("waiting").size() == count) return run.getAsJsonArray("waiting");
            Thread.sleep(200);
        }
        fail("session " + sessionId + ": no " + count + " waiting entries in " + limitS + " s; the last run part: " + last);
        return null;
    }

    /**
     * The clean-up of the shared-machine test, also after a failure. It asks the recording and each run without a result to
     * stop until each job process of the test ended (60 s at most), ends the processes that live, and ends ui.
     * It kills no process that the test did not start.
     */
    private static void cleanUpShared(int port, String token, Path record, List<Path> runFolders, List<Process> jobs, Process ui, Path home)
            throws Exception {
        try {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (System.nanoTime() < end) {
                boolean alive = false;
                for (Process p : jobs) alive |= p.isAlive();
                if (Files.isDirectory(record) && Files.exists(record.resolve("record.json")) && !Files.exists(record.resolve("record-result.json"))) {
                    Files.write(record.resolve("stop-request"), new byte[0]);
                    alive = true;
                }
                for (Path runs : runFolders) {
                    if (!Files.isDirectory(runs)) continue;
                    String sessionId = runs.getParent().getFileName().toString().endsWith("other") ? "other" : "demo";
                    for (String id : folderNames(runs)) {
                        Path folder = runs.resolve(id);
                        if (Files.exists(folder.resolve("job-result.json"))) continue;
                        if (port != 0) {
                            http(port, "POST", "/api/v1/sessions/" + sessionId + "/runs/" + id + "/stop", "{}",
                                    "X-Smoker-Token: " + token, "Content-Type: application/json", "Origin: http://127.0.0.1:" + port);
                        }
                        if (Files.exists(folder.resolve("job-progress.json"))) alive = true;
                    }
                }
                if (!alive) break;
                Thread.sleep(500);
            }
        } catch (Throwable t) {
            System.err.println("clean-up of the shared-machine test: " + t);
        } finally {
            try {
                for (Process p : jobs) {
                    if (p.isAlive()) {
                        System.err.println("clean-up of the shared-machine test: a job process lives and is ended with force");
                        p.destroyForcibly();
                        p.waitFor(30, TimeUnit.SECONDS);
                    }
                }
            } finally {
                endUi(ui);
                // All children of the test ended (or must have): the machine lock must be free for the next test.
                try {
                    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                    while (!lockIsFree(home.resolve("machine.lock")) && System.nanoTime() < end) Thread.sleep(200);
                    if (!lockIsFree(home.resolve("machine.lock"))) {
                        System.err.println("clean-up of the shared-machine test: machine.lock is still held (a child of the test lives)");
                    }
                } catch (Throwable t) {
                    System.err.println("clean-up of the shared-machine test: " + t);
                }
            }
        }
    }

    /** A check of a recording state. */
    private interface StateCheck {
        boolean ok(JsonObject state);
    }

    /**
     * Reads {@code GET .../record} each 200 ms until the check passes. A failure names the last state and the logs of the
     * record folder. @return the state that passed
     */
    private static JsonObject awaitRecord(int port, String token, Path record, String what, long limitS, StateCheck check)
            throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(limitS);
        String last = "(none)";
        while (true) {
            String[] r = http(port, "GET", "/api/v1/sessions/demo/record", null, "X-Smoker-Token: " + token);
            if ("200".equals(r[0])) {
                JsonObject st = tree(r[1]);
                try {
                    if (check.ok(st)) return st;
                } catch (RuntimeException e) {
                    // a member that is not there yet: not reached
                }
            }
            last = r[0] + " " + r[1];
            if (System.nanoTime() > end) fail(what + ": not reached in " + limitS + " s; the last answer: " + last + recordLogs(record));
            Thread.sleep(200);
        }
    }

    /** Sends a recorder command; the status must be 200. @return the body */
    private static String assertCommand(int port, String token, String body) throws IOException {
        String[] r = send(port, token, "POST", "/api/v1/sessions/demo/record/commands", body);
        assertEquals(body + ": " + r[1], "200", r[0]);
        return r[1];
    }

    private static String addWaitFor(JsonObject picked, String matches) {
        JsonObject o = new JsonObject();
        o.addProperty("cmd", "addWaitFor");
        o.add("locator", picked.get("locator"));
        o.addProperty("attribute", "text");
        o.addProperty("matches", matches);
        o.addProperty("timeoutMs", 10000);
        return o.toString();
    }

    private static JsonArray steps(JsonObject state) {
        return state.getAsJsonArray("steps");
    }

    private static JsonObject stepOf(JsonObject state, int i) {
        return steps(state).get(i).getAsJsonObject();
    }

    private static String golden(JsonObject state, int i) {
        return stepOf(state, i).get("golden").getAsString();
    }

    /** Appends one line of test input for the demo application ({@code demo.inputFile}). */
    private static void appendLine(Path input, String line) throws IOException {
        Files.write(input, (line + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    /** The names of the plain files of a folder. */
    private static Set<String> fileNames(Path dir) throws IOException {
        Set<String> names = new java.util.TreeSet<String>();
        Stream<Path> s = Files.list(dir);
        try {
            for (Object o : s.toArray()) {
                if (Files.isRegularFile((Path) o)) names.add(((Path) o).getFileName().toString());
            }
        } finally {
            s.close();
        }
        return names;
    }

    /** The logs of the record folder for a failure message: the output of the child and of the application. */
    private static String recordLogs(Path record) {
        StringBuilder sb = new StringBuilder();
        for (String f : Arrays.asList("cli-output.log", "app-output.log")) {
            try {
                Path p = record.resolve(f);
                sb.append("\n--- ").append(f).append(":\n").append(Files.exists(p) ? read(p) : "(no file)");
            } catch (IOException e) {
                sb.append("\n--- ").append(f).append(": ").append(e);
            }
        }
        return sb.toString();
    }

    /** {@code POST .../record/stop} gives 202, and the stream of the recording ends with {@code end}. */
    private static void endRecording(int port, String token, Path record, String what) throws Exception {
        String[] stop = send(port, token, "POST", "/api/v1/sessions/demo/record/stop", "{}");
        assertEquals(stop[1], "202", stop[0]);
        Events events = new Events(what, port, "/api/v1/sessions/demo/record/events?token=" + token, 180);
        boolean ended = false;
        try {
            String[] ev;
            while ((ev = events.next()) != null) {
                if ("end".equals(ev[0])) {
                    ended = true;
                    break;
                }
            }
        } finally {
            events.close();
        }
        assertTrue(what + ": the stream ends with an end event" + recordLogs(record), ended);
    }

    /** Ends a ui process: first a normal end, after 30 s with force. */
    private static void endUi(Process ui) throws InterruptedException {
        ui.destroy();
        if (!ui.waitFor(30, TimeUnit.SECONDS)) {
            ui.destroyForcibly();
            ui.waitFor(30, TimeUnit.SECONDS);
        }
    }

    /**
     * The clean-up of the record test, also after a failure. When the folder {@code record/} exists, it makes
     * {@code stop-request}, also when no process holds {@code record.lock} yet: a child that starts later keeps the file
     * (it clears the folder only when {@code record.json} exists) and stops before its {@code before} commands and before
     * the application start. After a normal end the file does no harm: the next start clears the folder. Then it waits up
     * to 30 s until {@code record.lock} is free and ui gives {@code inProgress} false (or 404), or {@code app.lock} is free.
     * Then {@link #cleanUpLive} stops the runs, waits for {@code app.lock} and ends ui. The child {@code record --session}
     * is not a process of the test; the stop file ends it.
     */
    private static void cleanUpRecord(int port, String token, Path record, Path runs, Path appLock, Process ui) throws Exception {
        try {
            if (Files.isDirectory(record)) {
                Files.write(record.resolve("stop-request"), new byte[0]);
                Path lock = record.resolve("record.lock");
                long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                while (System.nanoTime() < end) {
                    if (lockIsFree(lock) && (!recordInProgress(port, token) || lockIsFree(appLock))) break;
                    Thread.sleep(200);
                }
            }
        } catch (Throwable ignored) {
            // the first failure of the test counts
        } finally {
            cleanUpLive(port, token, runs, appLock, null, ui);
        }
    }

    /** True when ui gives a recording of the session {@code demo} with {@code inProgress} true. */
    private static boolean recordInProgress(int port, String token) throws IOException {
        if (port == 0) return false;
        String[] r = http(port, "GET", "/api/v1/sessions/demo/record", null, "X-Smoker-Token: " + token);
        return "200".equals(r[0]) && tree(r[1]).get("inProgress").getAsBoolean();
    }

    /**
     * Starts a run of the session {@code demo} with {@code POST .../runs}, follows its stream to the end and waits until the
     * server starts no run and no child of it lives. @return the run folder
     */
    private static Path uiRun(int port, String token, Path runs, String what) throws Exception {
        return uiRun(port, token, runs, what, "{}");
    }

    /** As {@link #uiRun(int, String, Path, String)}, with the body {@code body} of the run request. */
    private static Path uiRun(int port, String token, Path runs, String what, String body) throws Exception {
        String[] start = send(port, token, "POST", "/api/v1/sessions/demo/runs", body);
        assertEquals(start[1], "201", start[0]);
        return awaitUiRun(port, token, runs, what, tree(start[1]).get("id").getAsString());
    }

    /** Follows the stream of the run {@code id} to the end, as {@link #uiRun(int, String, Path, String)}. @return the run folder */
    private static Path awaitUiRun(int port, String token, Path runs, String what, String id) throws Exception {
        Events events = new Events(what, port, "/api/v1/sessions/demo/runs/" + id + "/events?token=" + token, 180);
        boolean ended = false;
        try {
            String[] ev;
            while ((ev = events.next()) != null) {
                if ("end".equals(ev[0])) {
                    ended = true;
                    break;
                }
            }
        } finally {
            events.close();
        }
        assertTrue(what + ": the stream ends with an end event", ended);
        Path folder = runs.resolve(id);
        assertTrue(what + ": job-result.json", Files.isRegularFile(folder.resolve("job-result.json")));
        // The child process of the run can live a short time after its lock is free; a write waits for its end.
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (true) {
            JsonObject detail = tree(get(port, token, "/api/v1/sessions/demo"));
            if (detail.getAsJsonObject("run").get("canRun").getAsBoolean()) break;
            assertTrue(what + ": the run did not end in 60 s: " + detail, System.nanoTime() < end);
            Thread.sleep(100);
        }
        return folder;
    }

    /** The body of a {@code GET} with the token; the status must be 200. */
    private static String get(int port, String token, String path) throws IOException {
        String[] r = http(port, "GET", path, null, "X-Smoker-Token: " + token);
        assertEquals(path + ": " + r[1], "200", r[0]);
        return r[1];
    }

    /** A request that writes, with the token, the JSON type and the own origin. @return status and body */
    private static String[] send(int port, String token, String method, String path, String body) throws IOException {
        return http(port, method, path, body, "X-Smoker-Token: " + token, "Content-Type: application/json",
                "Origin: http://127.0.0.1:" + port);
    }

    private static JsonObject tree(String json) {
        return com.google.gson.JsonParser.parseString(json).getAsJsonObject();
    }

    /** The body of {@code PUT .../scenarios/{key}}: the editable fields of the loaded file with {@code steps}. */
    private static String saveBody(JsonObject edit, JsonArray steps, boolean dryRun) {
        JsonObject file = edit.getAsJsonObject("scenario");
        JsonObject scenario = new JsonObject();
        for (String k : Arrays.asList("description", "startupTimeoutMs", "quietMs", "stepTimeoutMs", "ignore")) {
            if (file.has(k)) scenario.add(k, file.get(k));
        }
        scenario.add("steps", steps);
        JsonObject body = new JsonObject();
        body.addProperty("version", edit.get("version").getAsString());
        body.addProperty("dryRun", dryRun);
        body.add("scenario", scenario);
        return body.toString();
    }

    /** True when the scenario has a done step or a current step that is not the startup: the application holds its lock then. */
    private static boolean stepsAreInWork(JsonObject scenario) {
        if (scenario.get("doneSteps").getAsInt() >= 1) return true;
        return scenario.has("currentStep")
                && !"startup".equals(scenario.getAsJsonObject("currentStep").get("id").getAsString());
    }

    /** The scenario of a live state that runs, or null. */
    private static JsonObject runningScenario(JsonObject live) {
        for (JsonElement e : live.getAsJsonArray("scenarios")) {
            JsonObject o = e.getAsJsonObject();
            if ("running".equals(o.get("state").getAsString())) return o;
        }
        return null;
    }

    private static JsonObject scenarioEntry(JsonObject job, String name) {
        for (JsonElement e : job.getAsJsonArray("scenarios")) {
            if (name.equals(e.getAsJsonObject().get("name").getAsString())) return e.getAsJsonObject();
        }
        fail("job-result.json has no scenario " + name + ": " + job);
        return null;
    }

    private static Map<String, String> statuses(Path runFolder) throws IOException {
        Map<String, String> m = new java.util.TreeMap<String, String>();
        JsonObject job = Json.readTree(runFolder.resolve("job-result.json")).getAsJsonObject();
        for (JsonElement e : job.getAsJsonArray("scenarios")) {
            m.put(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject().get("status").getAsString());
        }
        return m;
    }

    private static JsonArray listRuns(int port, String tokenHeader) throws IOException {
        String[] r = http(port, "GET", "/api/v1/sessions/demo/runs", null, tokenHeader);
        assertEquals(r[1], "200", r[0]);
        return new com.google.gson.JsonParser().parse(r[1]).getAsJsonArray();
    }

    private static JsonObject runEntry(JsonArray list, String id) {
        for (JsonElement e : list) if (id.equals(e.getAsJsonObject().get("id").getAsString())) return e.getAsJsonObject();
        fail("no run " + id + " in " + list);
        return null;
    }

    /** The text of all application output files of a run folder. */
    private static String appOutput(Path runFolder) throws IOException {
        StringBuilder sb = new StringBuilder();
        Stream<Path> s = Files.list(runFolder);
        try {
            for (Object o : s.toArray()) {
                Path p = (Path) o;
                String n = p.getFileName().toString();
                if (n.startsWith("app-output") && n.endsWith(".log")) sb.append(read(p)).append('\n');
            }
        } finally {
            s.close();
        }
        return sb.toString();
    }

    /** True when no process holds the lock of {@code run.lock}. */
    private static boolean lockIsFree(Path lockFile) throws IOException {
        if (!Files.exists(lockFile)) return true;
        FileChannel ch = FileChannel.open(lockFile, StandardOpenOption.WRITE);
        try {
            FileLock l = ch.tryLock();
            if (l == null) return false;
            l.release();
            return true;
        } finally {
            ch.close();
        }
    }

    /** The application JVM holds {@code appLock} while it lives: the lock must be free within 30 s after the run ended. */
    private static void assertAppLockFreeSoon(Path appLock, String run) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!lockIsFree(appLock) && System.nanoTime() < end) Thread.sleep(200);
        assertTrue("an application JVM of " + run + " still holds " + appLock, lockIsFree(appLock));
    }

    /**
     * The clean-up of the test, also after a failure. It asks each run folder without a result to stop (a 409 does no harm),
     * waits for the end, kills the CLI process of the test if it lives, and ends ui. A failure here does not hide the first one.
     */
    private static void cleanUpLive(int port, String token, Path runs, Path appLock, Process cliRun, Process ui) throws Exception {
        try {
            if (port != 0 && Files.isDirectory(runs)) {
                String tokenHeader = "X-Smoker-Token: " + token;
                for (String id : folderNames(runs)) {
                    Path folder = runs.resolve(id);
                    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
                    int refused = 0;
                    while (!Files.exists(folder.resolve("job-result.json")) && System.nanoTime() < end) {
                        String[] r = http(port, "POST", "/api/v1/sessions/demo/runs/" + id + "/stop", "{}", tokenHeader,
                                "Content-Type: application/json", "Origin: http://127.0.0.1:" + port);
                        refused = "409".equals(r[0]) ? refused + 1 : 0;
                        if (refused >= 20 && Files.exists(folder.resolve("run.lock")) && lockIsFree(folder.resolve("run.lock"))) break;
                        Thread.sleep(500);
                    }
                }
            }
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            while (!lockIsFree(appLock) && System.nanoTime() < end) Thread.sleep(200);
        } catch (Throwable ignored) {
            // the first failure of the test counts
        } finally {
            try {
                if (cliRun != null && cliRun.isAlive()) {
                    cliRun.destroyForcibly();
                    cliRun.waitFor(30, TimeUnit.SECONDS);
                }
            } finally {
                ui.destroy();
                if (!ui.waitFor(30, TimeUnit.SECONDS)) {
                    ui.destroyForcibly();
                    ui.waitFor(30, TimeUnit.SECONDS);
                }
            }
        }
    }

    /** The CLI as a process that the test does not wait for. */
    private static Process startCli(Path outFile, String... args) throws IOException {
        return startCliWith(java, outFile, args);
    }

    /** As {@link #startCli}, on the Java {@code javaBin}. */
    private static Process startCliWith(String javaBin, Path outFile, String... args) throws IOException {
        List<String> cmd = new ArrayList<String>();
        cmd.add(javaBin);
        cmd.addAll(Arrays.asList(localeArgs().split(" ")));
        cmd.add("-jar");
        cmd.add(cliJar.toString());
        for (String a : ArgCode.encodeArgs(Arrays.asList(args))) cmd.add(windowsArg(a));
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(outFile.toFile());
        pb.environment().remove("JAVA_TOOL_OPTIONS");
        pb.environment().put("SMOKER_JAVA", javaBin);
        return pb.start();
    }

    /**
     * A client of an event stream. {@link #next} gives {event, data}, or null at the end of the stream.
     * The deadline counts for the whole stream and is checked on each line, so the comment lines that the server sends each 15 s
     * cannot keep a stream open for ever. A failure names the last state.
     */
    private static final class Events {
        private final String what;
        private final Socket socket = new Socket();
        private final java.io.BufferedReader in;
        private final long deadline;
        private String lastState = "(none)";

        Events(String what, int port, String path, long limitS) throws IOException {
            this.what = what;
            this.deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(limitS);
            try {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 10000);
                // The server sends a state at once and a comment each 15 s: a silence of 30 s is a defect.
                socket.setSoTimeout(30000);
                String req = "GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + port
                        + "\r\nAccept: text/event-stream\r\nConnection: close\r\n\r\n";
                socket.getOutputStream().write(req.getBytes(StandardCharsets.ISO_8859_1));
                socket.getOutputStream().flush();
                in = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                String status = in.readLine();
                assertNotNull("no response to the stream request", status);
                assertTrue(status, status.startsWith("HTTP/1.1 200"));
                String line;
                while ((line = in.readLine()) != null && !line.isEmpty()) {
                    // skip the headers
                }
            } catch (IOException e) {
                socket.close();
                throw e;
            }
        }

        private String readLine() throws IOException {
            try {
                return in.readLine();
            } catch (java.net.SocketTimeoutException e) {
                fail(what + ": the stream did not end in time (no data for 30 s); the last state: " + lastState);
                return null;
            }
        }

        String[] next() throws IOException {
            String event = null;
            String line;
            while ((line = readLine()) != null) {
                if (System.nanoTime() > deadline) fail(what + ": the stream did not end in time; the last state: " + lastState);
                if (line.startsWith("event: ")) {
                    event = line.substring(7);
                } else if (line.startsWith("data: ") && event != null) {
                    if ("state".equals(event)) lastState = line.substring(6);
                    return new String[] {event, line.substring(6)};
                }
            }
            return null;
        }

        void close() throws IOException {
            socket.close();
        }
    }

    private static void writeSession(Path session, int keepRuns) throws IOException {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("schemaVersion", 1);
        o.put("name", "demo");
        o.put("keepRuns", keepRuns);
        Json.write(session.resolve("session.json"), o);
    }

    private static Cli runSession(Path session, Path home) throws Exception {
        return cli("run", "--agent", agentJar.toString(), "--session", session.toString(), "--home", home.toString());
    }

    private static Set<String> folderNames(Path dir) throws IOException {
        Set<String> names = new java.util.TreeSet<String>();
        if (!Files.isDirectory(dir)) return names;
        Stream<Path> s = Files.list(dir);
        try {
            for (Object o : s.toArray()) {
                Path p = (Path) o;
                if (Files.isDirectory(p)) names.add(p.getFileName().toString());
            }
        } finally {
            s.close();
        }
        return names;
    }

    /** The one folder of {@code runs} that is not in {@code before}. The test does not depend on the time between runs. */
    private static Path newRunFolder(Path runs, Set<String> before) throws IOException {
        List<String> added = new ArrayList<String>();
        for (String n : folderNames(runs)) if (!before.contains(n)) added.add(n);
        assertEquals("new run folders: " + added, 1, added.size());
        return runs.resolve(added.get(0));
    }

    /**
     * Starts {@code ui --port 0}, reads the first line {@code ui: http://127.0.0.1:<port>/?token=<token>} and puts the port into
     * {@code port[0]} and the token into {@code token[0]}. A thread reads the output, so a full pipe cannot block the process.
     */
    private static Process startUi(Path home, Path session, int[] port, String[] token, String... extra) throws Exception {
        return startUiWith(java, home, session, port, token, extra);
    }

    /** As {@link #startUi}, on the Java {@code javaBin}. */
    private static Process startUiWith(String javaBin, Path home, Path session, int[] port, String[] token, String... extra)
            throws Exception {
        List<String> cmd = new ArrayList<String>();
        cmd.add(javaBin);
        cmd.addAll(Arrays.asList(localeArgs().split(" ")));
        List<String> uiArgs = new ArrayList<String>(Arrays.asList("ui", "--port", "0", "--no-open",
                "--home", home.toString(), "--session", session.toString()));
        uiArgs.addAll(Arrays.asList(extra));
        cmd.addAll(Arrays.asList("-jar", cliJar.toString()));
        for (String a : ArgCode.encodeArgs(uiArgs)) cmd.add(windowsArg(a));
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().remove("JAVA_TOOL_OPTIONS");
        final Process p = pb.start();
        final java.util.concurrent.BlockingQueue<String> lines = new java.util.concurrent.LinkedBlockingQueue<String>();
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    java.io.BufferedReader in = new java.io.BufferedReader(
                            new java.io.InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                    String line;
                    while ((line = in.readLine()) != null) lines.add(line);
                } catch (IOException ignored) {
                    // the process ended
                }
            }
        }, "ui-output");
        reader.setDaemon(true);
        reader.start();
        try {
            String first = lines.poll(60, TimeUnit.SECONDS);
            assertNotNull("no output line of the ui command: " + cmd, first);
            java.util.regex.Matcher m = Pattern.compile("ui: http://127\\.0\\.0\\.1:(\\d+)/\\?token=([0-9a-f]{32})").matcher(first);
            assertTrue(first, m.matches());
            port[0] = Integer.parseInt(m.group(1));
            token[0] = m.group(2);
            return p;
        } catch (Throwable t) {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
            throw t;
        }
    }

    /** One HTTP/1.1 request over a socket. {@code headers} replace the default {@code Host}. @return status and body */
    private static String[] http(int port, String method, String path, String body, String... headers) throws IOException {
        StringBuilder req = new StringBuilder(method).append(' ').append(path).append(" HTTP/1.1\r\n");
        boolean host = false;
        for (String h : headers) if (h.toLowerCase(Locale.ROOT).startsWith("host:")) host = true;
        if (!host) req.append("Host: 127.0.0.1:").append(port).append("\r\n");
        for (String h : headers) req.append(h).append("\r\n");
        byte[] content = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        req.append("Content-Length: ").append(content.length).append("\r\nConnection: close\r\n\r\n");
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 10000);
            socket.setSoTimeout(30000);
            java.io.OutputStream out = socket.getOutputStream();
            out.write(req.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.write(content);
            out.flush();
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            java.io.InputStream in = socket.getInputStream();
            int n;
            while ((n = in.read(buf)) > 0) all.write(buf, 0, n);
            String text = new String(all.toByteArray(), StandardCharsets.UTF_8);
            int end = text.indexOf("\r\n\r\n");
            assertTrue("no HTTP response: " + text, text.startsWith("HTTP/1.1 ") && end > 0);
            return new String[] {text.substring(9, 12), text.substring(end + 4)};
        } finally {
            socket.close();
        }
    }

    // ---- helpers for the suite checks ---------------------------------------------------------

    /** The application command line of a suite: the CLI puts the agent option after the first word. */
    private static String suiteApp(Path dir, String... demoOptions) {
        StringBuilder extra = new StringBuilder();
        for (String o : demoOptions) extra.append(o).append(' ');
        return quote(java) + " " + localeArgs() + " " + extra + "-Ddemo.log=" + quote(dir.resolve("demo.log").toString())
                + " -jar " + quote(demoJar.toString());
    }

    private static Map<String, Object> suiteBase(Path dir, String app, String... agentConfig) {
        Map<String, Object> suite = new LinkedHashMap<String, Object>();
        suite.put("app", app);
        suite.put("workDir", dir.toString());
        Map<String, Object> cfg = new LinkedHashMap<String, Object>();
        cfg.put("log", dir.resolve("demo.log").toString());
        for (int i = 0; i + 1 < agentConfig.length; i += 2) cfg.put(agentConfig[i], agentConfig[i + 1]);
        suite.put("agentConfig", cfg);
        return suite;
    }

    private static Path writeSuite(Path file, Map<String, Object> suite) throws IOException {
        Json.write(file, suite);
        return file;
    }

    private static Map<String, Object> command(String command) {
        Map<String, Object> c = new LinkedHashMap<String, Object>();
        c.put("command", command);
        c.put("timeoutS", 30);
        return c;
    }

    /** A command line of the demo simulator class, with the JVM of this test. */
    private static String simulator(String args) {
        return quote(java) + " -cp " + quote(demoJar.toString()) + " smoker.demo.DemoSimulator " + args;
    }

    /** The suite of the simulator check: the script starts the simulator, the reset command resets it. */
    private static Path simSuite(Path dir, Path scenarios, int port, Path marker) throws IOException {
        Map<String, Object> suite = suiteBase(dir, suiteApp(dir, "-Ddemo.simPort=" + port), "screenshots", "off");
        String script = demoDir.resolve(WINDOWS ? "sim/start-sim.bat" : "sim/start-sim.sh").toString();
        Map<String, Object> before = command((WINDOWS ? "" : "sh ") + quote(script) + " " + quote(demoJar.toString()) + " " + port);
        before.put("background", true);
        before.put("readyPort", port);
        before.put("readyTimeoutS", 30);
        suite.put("before", Arrays.asList(before));
        suite.put("reset", Arrays.asList(command(simulator("--send " + port + " RESET"))));
        suite.put("after", Arrays.asList(command(simulator("--touch " + quote(marker.toString()))),
                command(simulator("--send " + port + " QUIT"))));
        // The order matters: a scenario that fails first in a JVM is not retried, and sim-b after bad needs a retry launch.
        suite.put("scenarios", Arrays.asList(scenarios.resolve("sim-a.json").toString(),
                scenarios.resolve("bad.json").toString(), scenarios.resolve("sim-b.json").toString()));
        return writeSuite(dir.resolve("suite-" + port + ".json"), suite);
    }

    /** Sends QUIT to the simulator. Errors are ignored: the simulator is usually stopped already. */
    private static void quitSimulator(int port) {
        try {
            java.net.Socket sock = new java.net.Socket();
            try {
                sock.connect(new java.net.InetSocketAddress("127.0.0.1", port), 1000);
                sock.getOutputStream().write("QUIT\n".getBytes(StandardCharsets.US_ASCII));
                sock.getOutputStream().flush();
            } finally {
                sock.close();
            }
        } catch (IOException e) {
            // ignored
        }
    }

    private static int freePort() throws IOException {
        ServerSocket s = new ServerSocket(0);
        try {
            return s.getLocalPort();
        } finally {
            s.close();
        }
    }

    private static void assertSimulatorStopped(int port) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (true) {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress("127.0.0.1", port), 500);
            } catch (IOException e) {
                return; // nobody listens
            } finally {
                s.close();
            }
            if (System.currentTimeMillis() > end) fail("the simulator still listens on port " + port);
            Thread.sleep(200);
        }
    }

    private static JsonObject suiteResult(Path out) throws IOException {
        Path f = out.resolve("suite-result.json");
        assertTrue("missing " + f, Files.isRegularFile(f));
        return Json.readTree(f).getAsJsonObject();
    }

    private static void assertEntry(String output, JsonObject suiteResult, String name, String status, int attempts, String note) {
        JsonArray list = suiteResult.getAsJsonArray("scenarios");
        for (JsonElement e : list) {
            JsonObject o = e.getAsJsonObject();
            if (!name.equals(o.get("name").getAsString())) continue;
            assertEquals(output + name, status, o.get("status").getAsString());
            assertEquals(output + name, attempts, o.get("attempts").getAsInt());
            String actual = o.has("note") && !o.get("note").isJsonNull() ? o.get("note").getAsString() : null;
            assertEquals(output + name, note, actual);
            return;
        }
        fail(output + "suite-result.json has no scenario " + name + ": " + list);
    }

    private static int countTraceLines(String text) {
        int n = 0;
        for (String l : text.split("\n")) if (l.startsWith("\tat ")) n++;
        return n;
    }

    private static long lines(Path f) throws IOException {
        return Files.readAllLines(f, StandardCharsets.UTF_8).size();
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static final class Cli {
        int exit;
        String output;
    }

    /** Runs the CLI command {@code run} with the demo application. */
    private static Cli run(Path scenarios, Path out, Path log, String... demoOptions) throws Exception {
        return runWithStopTimeout(null, scenarios, out, log, demoOptions);
    }

    /** As {@link #run}; a non-null {@code stopTimeoutMs} goes to the CLI as {@code --stopTimeoutMs}. */
    private static Cli runWithStopTimeout(String stopTimeoutMs, Path scenarios, Path out, Path log, String... demoOptions)
            throws Exception {
        return runWithOptions(stopTimeoutMs, new String[0], scenarios, out, log, demoOptions);
    }

    /** As {@link #runWithStopTimeout}; {@code cliOptions} go to the CLI after the standard options. */
    private static Cli runWithOptions(String stopTimeoutMs, String[] cliOptions, Path scenarios, Path out, Path log,
            String... demoOptions) throws Exception {
        StringBuilder extra = new StringBuilder();
        for (String o : demoOptions) extra.append(o).append(' ');
        String app = quote(java) + " " + localeArgs() + " " + extra + "-Ddemo.log=" + quote(log.toString()) + " -jar " + quote(demoJar.toString());
        List<String> args = new ArrayList<String>(Arrays.asList("run", "--agent", agentJar.toString(), "--app", app,
                "--scenarios", scenarios.toString(), "--out", out.toString(), "--log", log.toString()));
        if (stopTimeoutMs != null) args.addAll(Arrays.asList("--stopTimeoutMs", stopTimeoutMs));
        args.addAll(Arrays.asList(cliOptions));
        return cli(args.toArray(new String[0]));
    }

    /** As {@link #run}, with {@code --label}. */
    private static Cli runLabeled(String label, Path scenarios, Path out, Path log) throws Exception {
        String app = quote(java) + " " + localeArgs() + " -Ddemo.log=" + quote(log.toString()) + " -jar " + quote(demoJar.toString());
        return cli("run", "--agent", agentJar.toString(), "--app", app, "--scenarios", scenarios.toString(),
                "--out", out.toString(), "--log", log.toString(), "--label", label);
    }

    private static Cli cli(String... args) throws Exception {
        return cliWith(java, args);
    }

    /** As {@link #cli}, on the Java {@code javaBin}. */
    private static Cli cliWith(String javaBin, String... args) throws Exception {
        List<String> cmd = new ArrayList<String>();
        cmd.add(javaBin);
        cmd.addAll(Arrays.asList(localeArgs().split(" ")));
        cmd.add("-jar");
        cmd.add(cliJar.toString());
        for (String a : ArgCode.encodeArgs(Arrays.asList(args))) cmd.add(windowsArg(a));
        File outFile = Files.createTempFile(work, "cli-", ".log").toFile();
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(outFile);
        pb.environment().remove("JAVA_TOOL_OPTIONS");
        pb.environment().put("SMOKER_JAVA", javaBin); // start-sim.sh and start-sim.bat use the JVM of this test
        Process p = pb.start();
        Cli c = new Cli();
        if (!p.waitFor(PROCESS_TIMEOUT_S, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            fail("CLI did not stop within " + PROCESS_TIMEOUT_S + " s: " + cmd);
        }
        c.exit = p.exitValue();
        c.output = "CLI " + cmd + "\n" + new String(Files.readAllBytes(outFile.toPath()), StandardCharsets.UTF_8);
        return c;
    }

    /** The child JVMs get the locale of this JVM. */
    private static String localeArgs() {
        return "-Duser.language=" + System.getProperty("user.language") + " -Duser.country=" + System.getProperty("user.country", "");
    }

    private static String quote(String s) {
        return "\"" + s + "\"";
    }

    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    /**
     * On Windows, ProcessBuilder joins the arguments into one command line and does not escape inner quotes.
     * An argument that starts and ends with a quote goes through unchanged, and the C runtime of the child
     * splits it into many arguments. This method escapes each quote as the C runtime expects:
     * 2n backslashes before a quote become 2n + 1 backslashes and the quote.
     * On other systems, and without a quote, the argument does not change.
     */
    static String windowsArg(String s) {
        if (!WINDOWS || s.indexOf('"') < 0) return s;
        StringBuilder sb = new StringBuilder();
        int backslashes = 0;
        for (char c : s.toCharArray()) {
            if (c == '\\') {
                backslashes++;
            } else if (c == '"') {
                for (int i = 0; i < 2 * backslashes + 1; i++) sb.append('\\');
                backslashes = 0;
            } else {
                for (int i = 0; i < backslashes; i++) sb.append('\\');
                backslashes = 0;
            }
            if (c != '\\') sb.append(c);
        }
        // Trailing backslashes stay as they are. The arguments of this test do not end with a backslash.
        for (int i = 0; i < backslashes; i++) sb.append('\\');
        return sb.toString();
    }

    private static String read(Path f) throws IOException {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
    }

    private static List<String> keys(LinkedHashMap<String, Snapshot> m) {
        return new ArrayList<String>(m.keySet());
    }

    private static RunResult result(Path runDir) throws IOException {
        Path f = runDir.resolve("run-result.json");
        assertTrue("missing " + f, Files.isRegularFile(f));
        return Json.read(f, RunResult.class);
    }

    private static RunResult.StepResult assertStepStatus(RunResult r, String stepId, RunResult.Status status) {
        for (RunResult.StepResult s : r.steps) {
            if (stepId.equals(s.stepId)) {
                assertEquals(r.scenarioName + " " + stepId + " " + s.differences + " " + s.error, status, s.status);
                return s;
            }
        }
        fail(r.scenarioName + " has no step " + stepId);
        return null;
    }

    private static void assertStepRan(RunResult r, String stepId) {
        for (RunResult.StepResult s : r.steps) if (stepId.equals(s.stepId)) return;
        fail(r.scenarioName + " has no step " + stepId + ": the player stopped early");
    }

    private static boolean contains(List<String> lines, String prefix, String part) {
        for (String l : lines) if (l.startsWith(prefix) && l.contains(part)) return true;
        return false;
    }

    /** The report must parse as XML, and each time attribute must be a decimal number with a point. */
    private static void assertJUnitXmlIsValid(Path f) throws Exception {
        org.w3c.dom.NodeList all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f.toFile())
                .getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            String time = ((org.w3c.dom.Element) all.item(i)).getAttribute("time");
            if (!time.isEmpty()) assertTrue(f + " time=\"" + time + "\"", time.matches("\\d+\\.\\d+"));
        }
    }

    private static Path existing(String property) {
        String v = System.getProperty(property);
        assertNotNull("system property " + property, v);
        Path p = Paths.get(v).toAbsolutePath().normalize();
        assertTrue("missing " + p + " — build with mvn verify, not only the IT module", Files.exists(p));
        return p;
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        Stream<Path> s = Files.walk(root);
        try {
            Object[] paths = s.sorted(Comparator.reverseOrder()).toArray();
            for (Object p : paths) Files.delete((Path) p);
        } finally {
            s.close();
        }
    }
}
