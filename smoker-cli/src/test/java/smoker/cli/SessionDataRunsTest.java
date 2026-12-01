package smoker.cli;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.model.JobResult;
import smoker.core.model.RunResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The run data of a session (WP-10, R-53). */
public class SessionDataRunsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path folder;
    private SessionFile session;

    @Before
    public void setUp() throws Exception {
        folder = tmp.getRoot().toPath().resolve("s1");
        Files.createDirectories(folder);
        SessionFile.write(folder, "S1", null, 20, null);
        session = SessionFile.read(folder);
    }

    private Path runFolder(String id) throws Exception {
        Path p = folder.resolve("runs").resolve(id);
        Files.createDirectories(p);
        return p;
    }

    private static JobResult.Scenario scenario(String key, String dir, RunResult.Status status) {
        JobResult.Scenario s = new JobResult.Scenario();
        s.key = key;
        s.dir = dir;
        s.name = "Name " + key;
        s.status = status;
        return s;
    }

    private static JobResult.Step jobStep(String id, RunResult.Status status) {
        JobResult.Step st = new JobResult.Step();
        st.id = id;
        st.name = "step " + id;
        st.status = status;
        return st;
    }

    private Path job(String id, String label, long started, JobResult.Scenario... scenarios) throws Exception {
        JobResult j = new JobResult();
        j.label = label;
        j.startedAt = started;
        j.finishedAt = started + 500;
        j.javaVersion = "1.8.0";
        j.os = "Windows 10";
        j.scenarios.addAll(Arrays.asList(scenarios));
        Path run = runFolder(id);
        Json.write(run.resolve(JobResult.FILE), j);
        return run;
    }

    private static RunResult.StepResult step(String id, RunResult.Status status) {
        RunResult.StepResult st = new RunResult.StepResult();
        st.stepId = id;
        st.stepName = "step " + id;
        st.status = status;
        st.durationMs = 12;
        return st;
    }

    private Path runResult(Path run, String dir, RunResult.Status status, RunResult.StepResult... steps) throws Exception {
        RunResult r = new RunResult();
        r.status = status;
        r.steps.addAll(Arrays.asList(steps));
        Path d = run.resolve(dir);
        Files.createDirectories(d);
        Json.write(d.resolve("run-result.json"), r);
        return d;
    }

    private static void text(Path f, String s) throws Exception {
        Files.write(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private static void expectNotFound(Runnable r) {
        try {
            r.run();
            fail("expected NotFound");
        } catch (SessionData.NotFound expected) {
            // ok
        }
    }

    @Test
    public void runsAreNewestFirst() throws Exception {
        job("20261129-100000", "a", 1, scenario("x", null, RunResult.Status.PASS));
        job("20261129-110000", "b", 2, scenario("x", null, RunResult.Status.PASS));
        job("20261129-110000-2", null, 3, scenario("x", null, RunResult.Status.PASS));
        List<SessionData.RunSummary> runs = SessionData.runs(session);
        assertEquals(Arrays.asList("20261129-110000-2", "20261129-110000", "20261129-100000"),
                Arrays.asList(runs.get(0).id, runs.get(1).id, runs.get(2).id));
        assertEquals("b", runs.get(1).label);
        assertNull(runs.get(0).label);
        assertEquals(2L, runs.get(1).startedAt);
        assertEquals(502L, runs.get(1).finishedAt);
    }

    @Test
    public void aStoppedRunHasStoppedInItsSummary() throws Exception {
        job("r1", null, 1, scenario("x", null, RunResult.Status.PASS));
        Path r2 = job("r2", null, 2, scenario("x", null, RunResult.Status.ERROR));
        JobResult j = Json.read(r2.resolve(JobResult.FILE), JobResult.class);
        j.stopped = Boolean.TRUE;
        Json.write(r2.resolve(JobResult.FILE), j);
        runFolder("r3");
        Path r4 = runFolder("r4");
        text(r4.resolve(JobResult.FILE), "{\"stopped\": false, \"scenarios\": []}");
        List<SessionData.RunSummary> runs = SessionData.runs(session);
        assertNull(runs.get(0).stopped);
        assertNull(runs.get(1).stopped);
        assertEquals(Boolean.TRUE, runs.get(2).stopped);
        assertNull(runs.get(3).stopped);
        assertEquals(Boolean.TRUE, SessionData.run(session, "r2").summary.stopped);
        assertFalse(Json.toString(runs.get(3)).contains("stopped"));
    }

    @Test
    public void statusOfARunIsTheWorstScenarioStatus() throws Exception {
        job("r1", null, 1, scenario("a", null, RunResult.Status.PASS), scenario("b", null, RunResult.Status.FAIL),
                scenario("c", null, RunResult.Status.HANG), scenario("d", null, RunResult.Status.NO_GOLDEN));
        SessionData.RunSummary r = SessionData.runs(session).get(0);
        assertEquals("HANG", r.status);
        assertEquals(4, r.total);
        assertEquals(2, r.failed);
        assertEquals("b", r.firstFailed);
    }

    @Test
    public void worstOrderAndEmptyCollection() {
        assertEquals(RunResult.Status.PASS, SessionData.worst(Collections.<RunResult.Status>emptyList()));
        assertEquals(RunResult.Status.NO_GOLDEN, SessionData.worst(Arrays.asList(RunResult.Status.PASS, RunResult.Status.NO_GOLDEN)));
        assertEquals(RunResult.Status.FAIL, SessionData.worst(Arrays.asList(RunResult.Status.NO_GOLDEN, RunResult.Status.FAIL)));
        assertEquals(RunResult.Status.HANG, SessionData.worst(Arrays.asList(RunResult.Status.FAIL, RunResult.Status.HANG)));
        assertEquals(RunResult.Status.ERROR, SessionData.worst(Arrays.asList(RunResult.Status.HANG, RunResult.Status.ERROR)));
    }

    @Test
    public void runWithNoScenarioIsPassWithTotalZero() throws Exception {
        job("r1", null, 1);
        SessionData.RunSummary r = SessionData.runs(session).get(0);
        assertEquals("PASS", r.status);
        assertEquals(0, r.total);
        assertNull(r.firstFailed);
    }

    @Test
    public void runWithoutJobResultIsNoResult() throws Exception {
        Path run = runFolder("20261129-101112-3");
        SessionData.RunSummary r = SessionData.runs(session).get(0);
        assertEquals("NO_RESULT", r.status);
        assertEquals(0L, r.finishedAt);
        assertEquals(0, r.total);
        assertEquals(0, r.failed);
        SessionData.RunDetail d = SessionData.run(session, "20261129-101112-3");
        assertEquals("NO_RESULT", d.summary.status);
        assertTrue(d.scenarios.isEmpty());
        assertTrue(Files.isDirectory(run));
    }

    @Test
    public void noResultStartedAtComesFromTheRunId() throws Exception {
        runFolder("20261129-101112-3");
        // 2026-11-29T10:11:12Z
        assertEquals(java.time.LocalDateTime.of(2026, 11, 29, 10, 11, 12).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
                SessionData.runs(session).get(0).startedAt);
    }

    @Test
    public void noResultStartedAtFallsBackToTheModificationTime() throws Exception {
        Path run = runFolder("odd-name");
        Files.setLastModifiedTime(run, java.nio.file.attribute.FileTime.fromMillis(123456000L));
        assertEquals(123456000L, SessionData.runs(session).get(0).startedAt);
    }

    @Test
    public void runWithAHalfWrittenJobResultIsNoResult() throws Exception {
        text(runFolder("r1").resolve(JobResult.FILE), "{\"scenarios\":[");
        assertEquals("NO_RESULT", SessionData.runs(session).get(0).status);
    }

    @Test
    public void runWithAWrongFormJobResultIsNoResult() throws Exception {
        text(runFolder("r1").resolve(JobResult.FILE), "null");
        text(runFolder("r2").resolve(JobResult.FILE), "{\"scenarios\":null}");
        text(runFolder("r3").resolve(JobResult.FILE), "[]");
        for (SessionData.RunSummary r : SessionData.runs(session)) assertEquals(r.id, "NO_RESULT", r.status);
    }

    @Test
    public void nullEntriesAreSkippedAndANullStatusIsError() throws Exception {
        text(runFolder("r1").resolve(JobResult.FILE),
                "{\"scenarios\":[null,{\"key\":\"a\",\"status\":null,\"steps\":[null,{\"id\":\"s001\"}]},{\"key\":\"b\",\"status\":\"PASS\"}]}");
        SessionData.RunSummary r = SessionData.runs(session).get(0);
        assertEquals("ERROR", r.status);
        assertEquals(2, r.total);
        assertEquals(1, r.failed);
        assertEquals("a", r.firstFailed);
        SessionData.RunDetail d = SessionData.run(session, "r1");
        assertEquals(2, d.scenarios.size());
        assertEquals(RunResult.Status.ERROR, d.scenarios.get(0).status);
        assertEquals(1, d.scenarios.get(0).steps);
    }

    @Test
    public void runDetailHasTheJobFieldsAndTheSuiteResult() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL), scenario("b", null, RunResult.Status.PASS));
        runResult(run, "a", RunResult.Status.FAIL, step("startup", RunResult.Status.PASS), step("s001", RunResult.Status.FAIL));
        SuiteResult sr = new SuiteResult();
        sr.applicationStarts = 3;
        sr.commandErrors.add("before failed");
        Json.write(run.resolve("suite-result.json"), sr);
        SessionData.RunDetail d = SessionData.run(session, "r1");
        assertEquals("1.8.0", d.javaVersion);
        assertEquals("Windows 10", d.os);
        assertEquals(Integer.valueOf(3), d.applicationStarts);
        assertEquals(Collections.singletonList("before failed"), d.commandErrors);
        assertEquals("a", d.scenarios.get(0).dir);
        assertNull(d.scenarios.get(1).dir);
        assertNull(d.scenarios.get(1).firstFailedStep);
        assertEquals("a", d.summary.firstFailed);
    }

    @Test
    public void damagedSuiteResultGivesNoStartsAndNoErrors() throws Exception {
        Path run = job("r1", null, 1, scenario("a", null, RunResult.Status.PASS));
        text(run.resolve("suite-result.json"), "{\"applicationStarts\":");
        SessionData.RunDetail d = SessionData.run(session, "r1");
        assertNull(d.applicationStarts);
        assertTrue(d.commandErrors.isEmpty());
    }

    @Test
    public void missingSuiteResultGivesNoStarts() throws Exception {
        job("r1", null, 1, scenario("a", null, RunResult.Status.PASS));
        assertNull(SessionData.run(session, "r1").applicationStarts);
    }

    @Test
    public void scenarioVerdictComesFromJobResult() throws Exception {
        JobResult.Scenario a = scenario("a", "a", RunResult.Status.FAIL);
        a.note = "failed in a shared JVM";
        a.warnings.add("w1");
        Path run = job("r1", null, 1, a);
        runResult(run, "a", RunResult.Status.PASS, step("s001", RunResult.Status.PASS));
        SessionData.RunScenario s = SessionData.runScenario(session, "r1", "a");
        assertEquals(RunResult.Status.FAIL, s.status);
        assertEquals("failed in a shared JVM", s.note);
        assertEquals(Collections.singletonList("w1"), s.warnings);
        assertTrue(s.hasDetails);
        assertEquals(1, s.steps.size());
        assertEquals(12L, s.steps.get(0).durationMs);
    }

    @Test
    public void scenarioWithoutDirHasNoDetails() throws Exception {
        job("r1", null, 1, scenario("a", null, RunResult.Status.PASS));
        SessionData.RunScenario s = SessionData.runScenario(session, "r1", "a");
        assertFalse(s.hasDetails);
        assertTrue(s.steps.isEmpty());
    }

    @Test
    public void scenarioWithADirThatIsNotASingleNameHasNoDetails() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "../a", RunResult.Status.PASS), scenario("b", "x/y", RunResult.Status.PASS));
        runResult(run.getParent(), "a", RunResult.Status.PASS, step("s001", RunResult.Status.PASS));
        assertFalse(SessionData.runScenario(session, "r1", "a").hasDetails);
        assertFalse(SessionData.runScenario(session, "r1", "b").hasDetails);
        assertNull(SessionData.run(session, "r1").scenarios.get(0).dir);
        expectNotFound(() -> SessionData.runStep(session, "r1", "a", "s001", "/p"));
    }

    @Test
    public void scenarioWithAHalfWrittenRunResultHasNoDetails() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.PASS));
        Files.createDirectories(run.resolve("a"));
        text(run.resolve("a").resolve("run-result.json"), "{\"steps\":[");
        SessionData.RunScenario s = SessionData.runScenario(session, "r1", "a");
        assertFalse(s.hasDetails);
        assertTrue(s.steps.isEmpty());
        assertNull(SessionData.run(session, "r1").scenarios.get(0).firstFailedStep);
    }

    @Test
    public void firstFailedStepHasItsCounts() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        RunResult.StepResult bad = step("s002", RunResult.Status.FAIL);
        bad.differences.add("CHANGED x");
        bad.differences.add("CHANGED y");
        RunResult.LogHit h = new RunResult.LogHit();
        h.source = "stdout";
        bad.logHits.add(h);
        runResult(run, "a", RunResult.Status.FAIL, step("s001", RunResult.Status.NO_GOLDEN), bad, step("s003", RunResult.Status.ERROR));
        SessionData.RunDetail.FirstFailedStep f = SessionData.run(session, "r1").scenarios.get(0).firstFailedStep;
        assertEquals("s002", f.id);
        assertEquals("step s002", f.name);
        assertEquals(2, f.differences);
        assertEquals(1, f.logHits);
    }

    @Test
    public void stepHasDifferencesLogHitsAndTheScreenshotUrl() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        RunResult.StepResult bad = step("s001", RunResult.Status.FAIL);
        bad.group = "G";
        bad.differences.add("CHANGED x");
        bad.error = "boom";
        bad.threadDump = "dump";
        bad.screenshot = "a/s001.png";
        bad.actual = new smoker.core.model.Snapshot();
        RunResult.LogHit h = new RunResult.LogHit();
        h.timestamp = 7;
        h.source = "stderr";
        h.line = "first";
        h.text = "all";
        bad.logHits.add(h);
        Path d = runResult(run, "a", RunResult.Status.FAIL, bad);
        Files.write(d.resolve("s001.png"), new byte[] {1});
        SessionData.RunStep s = SessionData.runStep(session, "r1", "a", "s001", "/api/sessions/s1/runs/r1");
        assertEquals("step s001", s.name);
        assertEquals("G", s.group);
        assertEquals(RunResult.Status.FAIL, s.status);
        assertEquals(Collections.singletonList("CHANGED x"), s.differences);
        assertEquals("boom", s.error);
        assertEquals("dump", s.threadDump);
        assertEquals(1, s.logHits.size());
        assertEquals(7L, s.logHits.get(0).timestamp);
        assertEquals("all", s.logHits.get(0).text);
        assertNull(s.action);
        assertEquals("/api/sessions/s1/runs/r1/files/a/s001.png", s.screenshot);
    }

    @Test
    public void stepWithoutScreenshotFileHasNoUrl() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        RunResult.StepResult st = step("s001", RunResult.Status.FAIL);
        st.screenshot = "a/s001.png";
        RunResult.StepResult st2 = step("s002", RunResult.Status.FAIL);
        runResult(run, "a", RunResult.Status.FAIL, st, st2);
        assertNull(SessionData.runStep(session, "r1", "a", "s001", "/p").screenshot);
        assertNull(SessionData.runStep(session, "r1", "a", "s002", "/p").screenshot);
    }

    @Test
    public void stepScreenshotWithADirectoryPartIsOnlyTheBareName() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        RunResult.StepResult st = step("s001", RunResult.Status.FAIL);
        st.screenshot = "..\\..\\s001.png";
        Path d = runResult(run, "a", RunResult.Status.FAIL, st);
        Files.write(d.resolve("s001.png"), new byte[] {1});
        assertEquals("/p/files/a/s001.png", SessionData.runStep(session, "r1", "a", "s001", "/p").screenshot);
    }

    @Test
    public void unknownRunScenarioOrStepIsNotFound() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        runResult(run, "a", RunResult.Status.FAIL, step("s001", RunResult.Status.FAIL));
        text(runFolder("r2").resolve(JobResult.FILE), "{");
        expectNotFound(() -> SessionData.run(session, "nope"));
        expectNotFound(() -> SessionData.run(session, ".."));
        expectNotFound(() -> SessionData.run(session, "r1/.."));
        expectNotFound(() -> SessionData.run(session, ""));
        expectNotFound(() -> SessionData.run(session, null));
        expectNotFound(() -> SessionData.run(session, "C:"));
        expectNotFound(() -> SessionData.runScenario(session, "r1", "zzz"));
        expectNotFound(() -> SessionData.runScenario(session, "r2", "a"));
        expectNotFound(() -> SessionData.runStep(session, "r1", "a", "s999", "/p"));
        expectNotFound(() -> SessionData.runStep(session, "r1", "zzz", "s001", "/p"));
    }

    @Test
    public void screenshotUrlEncodesEachPart() throws Exception {
        Path run = job("r1", null, 1, scenario("a b", "a b", RunResult.Status.FAIL));
        RunResult.StepResult st = step("s001", RunResult.Status.FAIL);
        st.screenshot = "s 001+ü.png";
        Path d = runResult(run, "a b", RunResult.Status.FAIL, st);
        Files.write(d.resolve("s 001+ü.png"), new byte[] {1});
        assertEquals("/p/files/a%20b/s%20001%2B%C3%BC.png", SessionData.runStep(session, "r1", "a b", "s001", "/p").screenshot);
    }

    @Test
    public void screenshotReturnsAPngInTheScenarioFolder() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        Path d = runResult(run, "a", RunResult.Status.FAIL, step("s001", RunResult.Status.FAIL));
        Files.write(d.resolve("s001.PNG"), new byte[] {1});
        assertEquals(d.resolve("s001.PNG"), SessionData.screenshot(session, "r1", "a", "s001.PNG"));
    }

    @Test
    public void screenshotRefusesAPathThatLeavesRuns() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        Path d = runResult(run, "a", RunResult.Status.FAIL, step("s001", RunResult.Status.FAIL));
        Files.write(d.resolve("s001.png"), new byte[] {1});
        Files.write(folder.resolve("x.png"), new byte[] {1});
        expectNotFound(() -> SessionData.screenshot(session, "r1", "..", "x.png"));
        expectNotFound(() -> SessionData.screenshot(session, "r1", "a", "../x.png"));
        expectNotFound(() -> SessionData.screenshot(session, "r1", "a", "run-result.json"));
        expectNotFound(() -> SessionData.screenshot(session, "r1", "a/b", "s001.png"));
        expectNotFound(() -> SessionData.screenshot(session, "r1", "a", "s001.png:stream"));
        expectNotFound(() -> SessionData.screenshot(session, "r1", "a", "missing.png"));
        expectNotFound(() -> SessionData.screenshot(session, "r1", "a", "s001\0.png"));
        expectNotFound(() -> SessionData.screenshot(session, "nope", "a", "s001.png"));
    }

    @Test
    public void screenshotRefusesALinkThatLeavesRuns() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        Path outside = tmp.getRoot().toPath().resolve("outside");
        Files.createDirectories(outside);
        Files.write(outside.resolve("secret.png"), new byte[] {1});
        Files.createDirectories(run.resolve("a"));
        try {
            Files.createSymbolicLink(run.resolve("a").resolve("link.png"), outside.resolve("secret.png"));
            Files.createSymbolicLink(run.resolve("linkdir"), outside);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            Assume.assumeNoException("no symbolic link", e);
        }
        expectNotFound(() -> SessionData.screenshot(session, "r1", "a", "link.png"));
        expectNotFound(() -> SessionData.screenshot(session, "r1", "linkdir", "secret.png"));
    }
    // ---- corrections of Task 7 ----

    @Test
    public void nullDifferencesAndLogHitsAreDroppedAndTheCountsUseTheFilteredLists() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        Files.createDirectories(run.resolve("a"));
        text(run.resolve("a").resolve("run-result.json"),
                "{\"steps\":[{\"stepId\":\"s001\",\"status\":\"FAIL\",\"differences\":[null,\"d1\"],"
                        + "\"logHits\":[null,{\"source\":\"stdout\"},null]}]}");
        SessionData.RunStep st = SessionData.runStep(session, "r1", "a", "s001", "/p");
        assertEquals(Collections.singletonList("d1"), st.differences);
        assertEquals(1, st.logHits.size());
        SessionData.RunScenario sc = SessionData.runScenario(session, "r1", "a");
        assertEquals(1, sc.steps.get(0).differences);
        assertEquals(1, sc.steps.get(0).logHits);
        SessionData.RunDetail.FirstFailedStep f = SessionData.run(session, "r1").scenarios.get(0).firstFailedStep;
        assertEquals(1, f.differences);
        assertEquals(1, f.logHits);
    }

    @Test
    public void aStepWithANullStatusIsErrorEverywhere() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        Files.createDirectories(run.resolve("a"));
        text(run.resolve("a").resolve("run-result.json"),
                "{\"steps\":[{\"stepId\":\"s001\",\"status\":\"PASS\"},{\"stepId\":\"s002\",\"status\":null}]}");
        assertEquals(RunResult.Status.ERROR, SessionData.runStep(session, "r1", "a", "s002", "/p").status);
        assertEquals(RunResult.Status.ERROR, SessionData.runScenario(session, "r1", "a").steps.get(1).status);
        assertEquals("s002", SessionData.run(session, "r1").scenarios.get(0).firstFailedStep.id);
    }

    @Test
    public void screenshotIsAbsentWhenTheNameIsNotAPng() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        RunResult.StepResult st = step("s001", RunResult.Status.FAIL);
        st.screenshot = "run-result.json";
        Path d = runResult(run, "a", RunResult.Status.FAIL, st);
        assertTrue(Files.isRegularFile(d.resolve("run-result.json")));
        assertNull(SessionData.runStep(session, "r1", "a", "s001", "/p").screenshot);
    }

    private void suiteWithScenario(String scenarioJson) throws Exception {
        Path sc = folder.resolve("scenarios");
        Files.createDirectories(sc);
        text(folder.resolve("suite.json"), "{\"app\":\"x\",\"scenarios\":[\"scenarios\"]}");
        if (scenarioJson != null) text(sc.resolve("a.json"), scenarioJson);
    }

    private SessionData.RunStep stepOfRunA() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.PASS));
        runResult(run, "a", RunResult.Status.PASS, step("s001", RunResult.Status.PASS));
        return SessionData.runStep(SessionFile.read(folder), "r1", "a", "s001", "/p");
    }

    @Test
    public void runStepHasTheActionOfTheStepWithTheSameIdInTheScenarioFile() throws Exception {
        suiteWithScenario("{\"schemaVersion\":2,\"name\":\"A\",\"steps\":[{\"id\":\"s000\",\"name\":\"x\",\"action\":{\"type\":\"KEY\",\"value\":\"F5\"}},"
                + "{\"id\":\"s001\",\"name\":\"y\",\"action\":{\"type\":\"CLICK\",\"locator\":{\"name\":\"demo.greet\"}}}]}");
        assertEquals("CLICK #demo.greet", stepOfRunA().action);
    }

    @Test
    public void runStepActionIsAbsentWhenTheScenarioOrTheStepIsMissingOrUnreadable() throws Exception {
        suiteWithScenario(null);
        assertNull(stepOfRunA().action);
        suiteWithScenario("{\"schemaVersion\":2,\"steps\":[{\"id\":\"other\",\"action\":{\"type\":\"KEY\",\"value\":\"F5\"}}]}");
        assertNull(stepOfRunA().action);
        suiteWithScenario("{\"steps\":[");
        assertNull(stepOfRunA().action);
        suiteWithScenario("{\"schemaVersion\":2,\"steps\":[{\"id\":\"s001\"}]}");
        assertNull(stepOfRunA().action);
    }
}
