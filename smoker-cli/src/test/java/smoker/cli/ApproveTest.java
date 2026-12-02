package smoker.cli;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.IgnoreRules;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

/** WP-12, R-59: the rule "which step needs an approve" and the write of the golden. */
public class ApproveTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static Snapshot snap(String text) {
        Snapshot s = new Snapshot();
        NodeSnapshot n = new NodeSnapshot();
        n.path = "[#f]/#f.label";
        n.type = "JLabel";
        n.name = "f.label";
        n.text = text;
        s.nodes.add(n);
        return s;
    }

    private static Scenario scenario(String... ids) {
        Scenario sc = new Scenario();
        sc.name = "greet";
        for (String id : ids) sc.steps.add(new Step(id, id, null));
        return sc;
    }

    private static RunResult.StepResult step(String id, RunResult.Status st, Snapshot actual, String... diffs) {
        RunResult.StepResult sr = new RunResult.StepResult();
        sr.stepId = id;
        sr.status = st;
        sr.actual = actual;
        sr.differences.addAll(Arrays.asList(diffs));
        return sr;
    }

    private static RunResult result(RunResult.StepResult... steps) {
        RunResult r = new RunResult();
        r.steps.addAll(Arrays.asList(steps));
        return r;
    }

    private static LinkedHashMap<String, Snapshot> golden(Object... idAndSnapshot) {
        LinkedHashMap<String, Snapshot> g = new LinkedHashMap<String, Snapshot>();
        for (int i = 0; i < idAndSnapshot.length; i += 2) g.put((String) idAndSnapshot[i], (Snapshot) idAndSnapshot[i + 1]);
        return g;
    }

    // ---- needed --------------------------------------------------------------------------------

    @Test
    public void aStepWithoutAGoldenIsNeeded() {
        RunResult r = result(step("s001", RunResult.Status.NO_GOLDEN, snap("a")));
        assertEquals(Arrays.asList("s001"), Approve.needed(r, scenario("s001"), golden()));
    }

    @Test
    public void aStepWithoutAGoldenAndALogHitIsNeeded() {
        RunResult r = result(step("s001", RunResult.Status.FAIL, snap("a")));
        r.steps.get(0).logHits.add(new RunResult.LogHit());
        assertEquals(Arrays.asList("s001"), Approve.needed(r, scenario("s001"), golden()));
    }

    @Test
    public void aStepWithAnotherGoldenIsNeeded() {
        RunResult r = result(step("s001", RunResult.Status.FAIL, snap("b"), "CHANGED x"));
        assertEquals(Arrays.asList("s001"), Approve.needed(r, scenario("s001"), golden("s001", snap("a"))));
    }

    @Test
    public void aStepWhoseGoldenIsEqualIsNotNeeded() {
        RunResult r = result(step("s001", RunResult.Status.FAIL, snap("a")));
        r.steps.get(0).logHits.add(new RunResult.LogHit());
        assertTrue(Approve.needed(r, scenario("s001"), golden("s001", snap("a"))).isEmpty());
    }

    @Test
    public void aPassedStepIsNotNeeded() {
        RunResult r = result(step("s001", RunResult.Status.PASS, snap("a")));
        assertTrue(Approve.needed(r, scenario("s001"), golden("s001", snap("a"))).isEmpty());
    }

    @Test
    public void aWaitForTimeoutIsNeverNeeded() {
        RunResult r = result(step("s001", RunResult.Status.FAIL, snap("b"), "WAIT_FOR timed out"),
                step("s002", RunResult.Status.FAIL, snap("b"), "WAIT_FOR timed out"));
        assertTrue(Approve.waitTimeout(r.steps.get(0)));
        assertTrue(Approve.needed(r, scenario("s001", "s002"), golden("s001", snap("a"))).isEmpty());
    }

    @Test
    public void aDifferenceOnlyInAnIgnoredValueIsNotNeeded() {
        Scenario sc = scenario("s001");
        sc.ignore = new IgnoreRules();
        sc.ignore.attributes = Collections.singletonList("text");
        RunResult r = result(step("s001", RunResult.Status.PASS, snap("b")));
        assertTrue(Approve.needed(r, sc, golden("s001", snap("a"))).isEmpty());
    }

    @Test
    public void startupAndARemovedStepAreNotNeeded() {
        RunResult r = result(step("startup", RunResult.Status.NO_GOLDEN, snap("a")),
                step("s009", RunResult.Status.NO_GOLDEN, snap("a")));
        assertTrue(Approve.needed(r, scenario("s001"), golden()).isEmpty());
    }

    @Test
    public void aStepWithoutASnapshotIsNotNeeded() {
        RunResult r = result(step("s001", RunResult.Status.ERROR, null));
        assertTrue(Approve.needed(r, scenario("s001"), golden()).isEmpty());
    }

    // ---- run -----------------------------------------------------------------------------------

    private Path scenarioFile(Scenario sc) throws Exception {
        Path f = tmp.getRoot().toPath().resolve("greet.json");
        Json.write(f, sc);
        return f;
    }

    private Path runDir(RunResult r) throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("run");
        Json.write(dir.resolve("run-result.json"), r);
        return dir;
    }

    @Test
    public void neededOnlyWritesOnlyTheNeededSteps() throws Exception {
        Path sc = scenarioFile(scenario("s001", "s002", "s003"));
        ScenarioFiles.writeGolden(sc, "greet", golden("s001", snap("a"), "s002", snap("b"), "s003", snap("c")));
        RunResult r = result(step("s001", RunResult.Status.PASS, snap("a")),
                step("s002", RunResult.Status.FAIL, snap("x"), "CHANGED y"),
                step("s003", RunResult.Status.PASS, snap("c")));
        Approve.Result res = Approve.run(runDir(r), sc, null, true);
        assertEquals(Arrays.asList("s002"), res.approved);
        LinkedHashMap<String, Snapshot> g = ScenarioFiles.readGolden(sc);
        assertEquals("a", g.get("s001").nodes.get(0).text);
        assertEquals("x", g.get("s002").nodes.get(0).text);
        assertEquals("c", g.get("s003").nodes.get(0).text);
        assertEquals(Collections.singletonMap("s002", 1), res.changed);
    }

    @Test
    public void onlyAndNeededOnlyTogether() throws Exception {
        Path sc = scenarioFile(scenario("s001", "s002"));
        ScenarioFiles.writeGolden(sc, "greet", golden("s001", snap("a"), "s002", snap("b")));
        RunResult r = result(step("s001", RunResult.Status.PASS, snap("a")),
                step("s002", RunResult.Status.FAIL, snap("x"), "CHANGED y"));
        Approve.Result res = Approve.run(runDir(r), sc, Arrays.asList("s001", "s002"), true);
        assertEquals(Arrays.asList("s002"), res.approved);
    }

    @Test
    public void noStepToWriteLeavesTheFileUntouched() throws Exception {
        Path sc = scenarioFile(scenario("s001"));
        ScenarioFiles.writeGolden(sc, "greet", golden("s001", snap("a")));
        Path g = ScenarioFiles.goldenPath(sc);
        FileTime old = FileTime.fromMillis(1_000_000_000_000L);
        Files.setLastModifiedTime(g, old);
        byte[] before = Files.readAllBytes(g);
        RunResult r = result(step("s001", RunResult.Status.PASS, snap("a")));
        Approve.Result res = Approve.run(runDir(r), sc, null, true);
        assertTrue(res.approved.isEmpty());
        assertEquals(old, Files.getLastModifiedTime(g));
        assertTrue(Arrays.equals(before, Files.readAllBytes(g)));
    }

    @Test
    public void theCompareModeRefusal() throws Exception {
        Scenario s = scenario("s001");
        s.compare = "named";
        Path sc = scenarioFile(s);
        RunResult r = result(step("s001", RunResult.Status.NO_GOLDEN, snap("a")));
        r.compare = "all";
        try {
            Approve.run(runDir(r), sc, null, false);
            fail("refusal expected");
        } catch (Approve.Refused e) {
            assertEquals("approve: run used compare=all, scenario has compare=named; golden would not match", e.getMessage());
        }
        assertFalse(Files.exists(ScenarioFiles.goldenPath(sc)));
    }

    @Test
    public void aMissingResultRefuses() throws Exception {
        Path sc = scenarioFile(scenario("s001"));
        Path dir = tmp.getRoot().toPath().resolve("empty");
        Files.createDirectories(dir);
        try {
            Approve.run(dir, sc, null, false);
            fail("refusal expected");
        } catch (Approve.Refused e) {
            assertEquals("approve: no run-result.json in " + dir, e.getMessage());
        }
    }

    @Test
    public void theCommandLinePathWritesTheGoldenAlsoWithZeroSteps() throws Exception {
        Path sc = scenarioFile(scenario("s001"));
        ScenarioFiles.writeGolden(sc, "greet", golden("s001", snap("a"), "s009", snap("gone")));
        RunResult r = result(step("s001", RunResult.Status.PASS, snap("a")));
        Approve.Result res = Approve.run(runDir(r), sc, Arrays.asList("s777"), false);
        assertTrue(res.approved.isEmpty());
        LinkedHashMap<String, Snapshot> g = ScenarioFiles.readGolden(sc);
        assertEquals(Arrays.asList("s001"), new java.util.ArrayList<String>(g.keySet()));
    }

    @Test
    public void theCommandLinePathCreatesTheGoldenFileWithZeroSteps() throws Exception {
        Path sc = scenarioFile(scenario("s001"));
        RunResult r = result(step("s001", RunResult.Status.ERROR, null));
        Approve.Result res = Approve.run(runDir(r), sc, null, false);
        assertTrue(res.approved.isEmpty());
        assertTrue(Files.exists(ScenarioFiles.goldenPath(sc)));
    }
}
