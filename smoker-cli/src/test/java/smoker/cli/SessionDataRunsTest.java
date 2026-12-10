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
        List<SessionData.RunSummary> runs = SessionData.runs(session, SessionRuns.LOCKED);
        assertEquals(Arrays.asList("20261129-110000-2", "20261129-110000", "20261129-100000"),
                Arrays.asList(runs.get(0).id, runs.get(1).id, runs.get(2).id));
        assertEquals("b", runs.get(1).label);
        assertNull(runs.get(0).label);
        assertEquals(2L, runs.get(1).startedAt);
        assertEquals(502L, runs.get(1).finishedAt);
    }

    @Test
    public void originAndBuildComeFromTheResult() throws Exception {
        JobResult j = new JobResult();
        j.origin = "pipeline 7";
        j.build = "/b/4711";
        Json.write(runFolder("20261207-100000").resolve(JobResult.FILE), j);
        SessionData.RunSummary r = SessionData.runs(session, SessionRuns.LOCKED).get(0);
        assertEquals("pipeline 7", r.origin);
        assertEquals("/b/4711", r.build);
        assertEquals("pipeline 7", SessionData.run(session, "20261207-100000", SessionRuns.LOCKED).summary.origin);
    }

    @Test
    public void originAndBuildOfARunInProgressComeFromTheProgressFile() throws Exception {
        JobResult j = new JobResult();
        j.origin = "pipeline 8";
        j.build = "/b/4712";
        Json.write(runFolder("20261207-110000").resolve(SessionRuns.PROGRESS), j);
        SessionData.RunSummary r = SessionData.runs(session, SessionRuns.LOCKED).get(0);
        assertEquals("NO_RESULT", r.status);
        assertEquals("pipeline 8", r.origin);
        assertEquals("/b/4712", r.build);
    }

    @Test
    public void onlyOfARunInProgressComesFromTheProgressFile() throws Exception {
        JobResult j = new JobResult();
        j.only = java.util.Arrays.asList("b");
        Json.write(runFolder("20261207-110001").resolve(SessionRuns.PROGRESS), j);
        assertEquals(java.util.Arrays.asList("b"), SessionData.runs(session, SessionRuns.LOCKED).get(0).only);
    }

    @Test
    public void anOldRunHasNoField() throws Exception {
        job("20261207-120000", null, 1, scenario("x", null, RunResult.Status.PASS));
        SessionData.RunSummary r = SessionData.runs(session, SessionRuns.LOCKED).get(0);
        assertNull(r.origin);
        assertNull(r.build);
        String text = Json.toString(r);
        assertFalse(text.contains("origin"));
        assertFalse(text.contains("build"));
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
        List<SessionData.RunSummary> runs = SessionData.runs(session, SessionRuns.LOCKED);
        assertNull(runs.get(0).stopped);
        assertNull(runs.get(1).stopped);
        assertEquals(Boolean.TRUE, runs.get(2).stopped);
        assertNull(runs.get(3).stopped);
        assertEquals(Boolean.TRUE, SessionData.run(session, "r2", SessionRuns.LOCKED).summary.stopped);
        assertFalse(Json.toString(runs.get(3)).contains("stopped"));
    }

    @Test
    public void statusOfARunIsTheWorstScenarioStatus() throws Exception {
        job("r1", null, 1, scenario("a", null, RunResult.Status.PASS), scenario("b", null, RunResult.Status.FAIL),
                scenario("c", null, RunResult.Status.HANG), scenario("d", null, RunResult.Status.NO_GOLDEN));
        SessionData.RunSummary r = SessionData.runs(session, SessionRuns.LOCKED).get(0);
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
        SessionData.RunSummary r = SessionData.runs(session, SessionRuns.LOCKED).get(0);
        assertEquals("PASS", r.status);
        assertEquals(0, r.total);
        assertNull(r.firstFailed);
    }

    @Test
    public void runWithoutJobResultIsNoResult() throws Exception {
        Path run = runFolder("20261129-101112-3");
        SessionData.RunSummary r = SessionData.runs(session, SessionRuns.LOCKED).get(0);
        assertEquals("NO_RESULT", r.status);
        assertEquals(0L, r.finishedAt);
        assertEquals(0, r.total);
        assertEquals(0, r.failed);
        SessionData.RunDetail d = SessionData.run(session, "20261129-101112-3", SessionRuns.LOCKED);
        assertEquals("NO_RESULT", d.summary.status);
        assertTrue(d.scenarios.isEmpty());
        assertTrue(Files.isDirectory(run));
    }

    @Test
    public void noResultStartedAtComesFromTheRunId() throws Exception {
        runFolder("20261129-101112-3");
        // 2026-11-29T10:11:12Z
        assertEquals(java.time.LocalDateTime.of(2026, 11, 29, 10, 11, 12).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
                SessionData.runs(session, SessionRuns.LOCKED).get(0).startedAt);
    }

    @Test
    public void noResultStartedAtFallsBackToTheModificationTime() throws Exception {
        Path run = runFolder("odd-name");
        Files.setLastModifiedTime(run, java.nio.file.attribute.FileTime.fromMillis(123456000L));
        assertEquals(123456000L, SessionData.runs(session, SessionRuns.LOCKED).get(0).startedAt);
    }

    @Test
    public void runWithAHalfWrittenJobResultIsNoResult() throws Exception {
        text(runFolder("r1").resolve(JobResult.FILE), "{\"scenarios\":[");
        assertEquals("NO_RESULT", SessionData.runs(session, SessionRuns.LOCKED).get(0).status);
    }

    @Test
    public void runWithAWrongFormJobResultIsNoResult() throws Exception {
        text(runFolder("r1").resolve(JobResult.FILE), "null");
        text(runFolder("r2").resolve(JobResult.FILE), "{\"scenarios\":null}");
        text(runFolder("r3").resolve(JobResult.FILE), "[]");
        for (SessionData.RunSummary r : SessionData.runs(session, SessionRuns.LOCKED)) assertEquals(r.id, "NO_RESULT", r.status);
    }

    @Test
    public void nullEntriesAreSkippedAndANullStatusIsError() throws Exception {
        text(runFolder("r1").resolve(JobResult.FILE),
                "{\"scenarios\":[null,{\"key\":\"a\",\"status\":null,\"steps\":[null,{\"id\":\"s001\"}]},{\"key\":\"b\",\"status\":\"PASS\"}]}");
        SessionData.RunSummary r = SessionData.runs(session, SessionRuns.LOCKED).get(0);
        assertEquals("ERROR", r.status);
        assertEquals(2, r.total);
        assertEquals(1, r.failed);
        assertEquals("a", r.firstFailed);
        SessionData.RunDetail d = SessionData.run(session, "r1", SessionRuns.LOCKED);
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
        SessionData.RunDetail d = SessionData.run(session, "r1", SessionRuns.LOCKED);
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
        SessionData.RunDetail d = SessionData.run(session, "r1", SessionRuns.LOCKED);
        assertNull(d.applicationStarts);
        assertTrue(d.commandErrors.isEmpty());
    }

    @Test
    public void missingSuiteResultGivesNoStarts() throws Exception {
        job("r1", null, 1, scenario("a", null, RunResult.Status.PASS));
        assertNull(SessionData.run(session, "r1", SessionRuns.LOCKED).applicationStarts);
    }

    @Test
    public void scenarioVerdictComesFromJobResult() throws Exception {
        JobResult.Scenario a = scenario("a", "a", RunResult.Status.FAIL);
        a.note = "failed in a shared JVM";
        a.warnings.add("w1");
        Path run = job("r1", null, 1, a);
        runResult(run, "a", RunResult.Status.PASS, step("s001", RunResult.Status.PASS));
        SessionData.RunScenario s = SessionData.runScenario(session, "r1", "a", SessionRuns.LOCKED);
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
        SessionData.RunScenario s = SessionData.runScenario(session, "r1", "a", SessionRuns.LOCKED);
        assertFalse(s.hasDetails);
        assertTrue(s.steps.isEmpty());
    }

    @Test
    public void scenarioWithADirThatIsNotASingleNameHasNoDetails() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "../a", RunResult.Status.PASS), scenario("b", "x/y", RunResult.Status.PASS));
        runResult(run.getParent(), "a", RunResult.Status.PASS, step("s001", RunResult.Status.PASS));
        assertFalse(SessionData.runScenario(session, "r1", "a", SessionRuns.LOCKED).hasDetails);
        assertFalse(SessionData.runScenario(session, "r1", "b", SessionRuns.LOCKED).hasDetails);
        assertNull(SessionData.run(session, "r1", SessionRuns.LOCKED).scenarios.get(0).dir);
        expectNotFound(() -> SessionData.runStep(session, "r1", "a", "s001", "/p", SessionRuns.LOCKED));
    }

    @Test
    public void scenarioWithAHalfWrittenRunResultHasNoDetails() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.PASS));
        Files.createDirectories(run.resolve("a"));
        text(run.resolve("a").resolve("run-result.json"), "{\"steps\":[");
        SessionData.RunScenario s = SessionData.runScenario(session, "r1", "a", SessionRuns.LOCKED);
        assertFalse(s.hasDetails);
        assertTrue(s.steps.isEmpty());
        assertNull(SessionData.run(session, "r1", SessionRuns.LOCKED).scenarios.get(0).firstFailedStep);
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
        SessionData.RunDetail.FirstFailedStep f = SessionData.run(session, "r1", SessionRuns.LOCKED).scenarios.get(0).firstFailedStep;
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
        SessionData.RunStep s = SessionData.runStep(session, "r1", "a", "s001", "/api/sessions/s1/runs/r1", SessionRuns.LOCKED);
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
        assertNull(SessionData.runStep(session, "r1", "a", "s001", "/p", SessionRuns.LOCKED).screenshot);
        assertNull(SessionData.runStep(session, "r1", "a", "s002", "/p", SessionRuns.LOCKED).screenshot);
    }

    @Test
    public void stepScreenshotWithADirectoryPartIsOnlyTheBareName() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        RunResult.StepResult st = step("s001", RunResult.Status.FAIL);
        st.screenshot = "..\\..\\s001.png";
        Path d = runResult(run, "a", RunResult.Status.FAIL, st);
        Files.write(d.resolve("s001.png"), new byte[] {1});
        assertEquals("/p/files/a/s001.png", SessionData.runStep(session, "r1", "a", "s001", "/p", SessionRuns.LOCKED).screenshot);
    }

    @Test
    public void unknownRunScenarioOrStepIsNotFound() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        runResult(run, "a", RunResult.Status.FAIL, step("s001", RunResult.Status.FAIL));
        text(runFolder("r2").resolve(JobResult.FILE), "{");
        expectNotFound(() -> SessionData.run(session, "nope", SessionRuns.LOCKED));
        expectNotFound(() -> SessionData.run(session, "..", SessionRuns.LOCKED));
        expectNotFound(() -> SessionData.run(session, "r1/..", SessionRuns.LOCKED));
        expectNotFound(() -> SessionData.run(session, "", SessionRuns.LOCKED));
        expectNotFound(() -> SessionData.run(session, null, SessionRuns.LOCKED));
        expectNotFound(() -> SessionData.run(session, "C:", SessionRuns.LOCKED));
        expectNotFound(() -> SessionData.runScenario(session, "r1", "zzz", SessionRuns.LOCKED));
        expectNotFound(() -> SessionData.runScenario(session, "r2", "a", SessionRuns.LOCKED));
        expectNotFound(() -> SessionData.runStep(session, "r1", "a", "s999", "/p", SessionRuns.LOCKED));
        expectNotFound(() -> SessionData.runStep(session, "r1", "zzz", "s001", "/p", SessionRuns.LOCKED));
    }

    @Test
    public void screenshotUrlEncodesEachPart() throws Exception {
        Path run = job("r1", null, 1, scenario("a b", "a b", RunResult.Status.FAIL));
        RunResult.StepResult st = step("s001", RunResult.Status.FAIL);
        st.screenshot = "s 001+ü.png";
        Path d = runResult(run, "a b", RunResult.Status.FAIL, st);
        Files.write(d.resolve("s 001+ü.png"), new byte[] {1});
        assertEquals("/p/files/a%20b/s%20001%2B%C3%BC.png", SessionData.runStep(session, "r1", "a b", "s001", "/p", SessionRuns.LOCKED).screenshot);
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
        SessionData.RunStep st = SessionData.runStep(session, "r1", "a", "s001", "/p", SessionRuns.LOCKED);
        assertEquals(Collections.singletonList("d1"), st.differences);
        assertEquals(1, st.logHits.size());
        SessionData.RunScenario sc = SessionData.runScenario(session, "r1", "a", SessionRuns.LOCKED);
        assertEquals(1, sc.steps.get(0).differences);
        assertEquals(1, sc.steps.get(0).logHits);
        SessionData.RunDetail.FirstFailedStep f = SessionData.run(session, "r1", SessionRuns.LOCKED).scenarios.get(0).firstFailedStep;
        assertEquals(1, f.differences);
        assertEquals(1, f.logHits);
    }

    @Test
    public void aStepWithANullStatusIsErrorEverywhere() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        Files.createDirectories(run.resolve("a"));
        text(run.resolve("a").resolve("run-result.json"),
                "{\"steps\":[{\"stepId\":\"s001\",\"status\":\"PASS\"},{\"stepId\":\"s002\",\"status\":null}]}");
        assertEquals(RunResult.Status.ERROR, SessionData.runStep(session, "r1", "a", "s002", "/p", SessionRuns.LOCKED).status);
        assertEquals(RunResult.Status.ERROR, SessionData.runScenario(session, "r1", "a", SessionRuns.LOCKED).steps.get(1).status);
        assertEquals("s002", SessionData.run(session, "r1", SessionRuns.LOCKED).scenarios.get(0).firstFailedStep.id);
    }

    @Test
    public void screenshotIsAbsentWhenTheNameIsNotAPng() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.FAIL));
        RunResult.StepResult st = step("s001", RunResult.Status.FAIL);
        st.screenshot = "run-result.json";
        Path d = runResult(run, "a", RunResult.Status.FAIL, st);
        assertTrue(Files.isRegularFile(d.resolve("run-result.json")));
        assertNull(SessionData.runStep(session, "r1", "a", "s001", "/p", SessionRuns.LOCKED).screenshot);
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
        return SessionData.runStep(SessionFile.read(folder), "r1", "a", "s001", "/p", SessionRuns.LOCKED);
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

    // ---- a run in progress (WP-11, R-55) ----

    private static SessionRuns.Running running(final boolean value) {
        return new SessionRuns.Running() {
            @Override
            public boolean is(Path runFolder) {
                return value;
            }
        };
    }

    private void progressFile(Path run, JobResult.Scenario... entries) throws Exception {
        JobResult j = new JobResult();
        j.scenarios.addAll(Arrays.asList(entries));
        Json.write(run.resolve(SessionRuns.PROGRESS), j);
    }

    @Test
    public void aRunInProgressHasRunningInItsSummary() throws Exception {
        job("r1", null, 1, scenario("x", null, RunResult.Status.PASS));
        runFolder("r2");
        List<SessionData.RunSummary> on = SessionData.runs(session, running(true));
        assertEquals("r2", on.get(0).id);
        assertEquals("NO_RESULT", on.get(0).status);
        assertEquals(Boolean.TRUE, on.get(0).running);
        assertEquals("the lock decides, also with a result", Boolean.TRUE, on.get(1).running);
        assertEquals(Boolean.TRUE, SessionData.run(session, "r2", running(true)).summary.running);
        assertNull(SessionData.runs(session, running(false)).get(0).running);
        assertFalse(Json.toString(SessionData.runs(session, running(false)).get(0)).contains("running"));
    }

    @Test
    public void aDoneScenarioOfARunInProgressOpensFromTheProgressFile() throws Exception {
        Path run = runFolder("r1");
        runResult(run, "x", RunResult.Status.FAIL, step("s001", RunResult.Status.PASS), step("s002", RunResult.Status.FAIL));
        progressFile(run, scenario("x", "x", RunResult.Status.FAIL));
        SessionData.RunScenario o = SessionData.runScenario(session, "r1", "x", running(true));
        assertEquals("x", o.key);
        assertEquals(RunResult.Status.FAIL, o.status);
        assertEquals(2, o.steps.size());
        assertEquals("s002", SessionData.runStep(session, "r1", "x", "s002", "/p", running(true)).id);
    }

    @Test
    public void aDoneScenarioOfARunInProgressOpensFromItsResultFile() throws Exception {
        Path run = runFolder("r1");
        Path dir = runResult(run, "x", RunResult.Status.PASS, step("s001", RunResult.Status.PASS));
        RunResult rr = Json.read(dir.resolve("run-result.json"), RunResult.class);
        rr.finishedAt = 5;
        rr.scenarioName = "The X";
        Json.write(dir.resolve("run-result.json"), rr);
        SessionData.RunScenario o = SessionData.runScenario(session, "r1", "x", running(true));
        assertEquals("The X", o.name);
        assertEquals(RunResult.Status.PASS, o.status);
        assertEquals(1, o.steps.size());
    }

    @Test
    public void aScenarioInWorkGives404() throws Exception {
        Path run = runFolder("r1");
        runResult(run, "x", RunResult.Status.PASS, step("s001", RunResult.Status.PASS));
        try {
            SessionData.runScenario(session, "r1", "x", running(true));
            fail("expected NotFound");
        } catch (SessionData.NotFound e) {
            assertEquals("the scenario is still in work", e.getMessage());
        }
        try {
            SessionData.runStep(session, "r1", "y", "s001", "/p", running(true));
            fail("expected NotFound");
        } catch (SessionData.NotFound e) {
            assertEquals("the scenario is still in work", e.getMessage());
        }
        expectNotFound(new Runnable() {
            @Override
            public void run() {
                SessionData.runScenario(session, "r1", "x", running(false));
            }
        });
    }

    private static String lines(int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i <= to; i++) b.append("line ").append(i).append('\n');
        return b.toString();
    }

    @Test
    public void aRunWithoutAResultGivesTheLastLinesOfTheCliOutput() throws Exception {
        Path run = runFolder("r1");
        text(run.resolve(SessionRuns.CLI_OUTPUT), lines(1, 50));
        String out = SessionData.run(session, "r1", running(false)).cliOutput;
        assertEquals(lines(11, 50).trim(), out);
        assertNull("in progress", SessionData.run(session, "r1", running(true)).cliOutput);
        runFolder("r2");
        assertNull("no file", SessionData.run(session, "r2", running(false)).cliOutput);
        job("r3", null, 3, scenario("x", null, RunResult.Status.PASS));
        text(folder.resolve("runs").resolve("r3").resolve(SessionRuns.CLI_OUTPUT), lines(1, 5));
        assertNull("a run with a result", SessionData.run(session, "r3", running(false)).cliOutput);
    }

    @Test
    public void theCliOutputHas8KbAtMostAndStartsAtALine() throws Exception {
        Path run = runFolder("r1");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 20; i++) b.append("0123456789012345678901234567890123456789012345678901234567890123456789\n");
        b.append(lines(1, 3));
        text(run.resolve(SessionRuns.CLI_OUTPUT), b.toString());
        String out = SessionData.run(session, "r1", running(false)).cliOutput;
        assertTrue(out.length() <= 8192);
        assertTrue(out.endsWith("line 3"));
        text(run.resolve(SessionRuns.CLI_OUTPUT), repeat("0123456789", 2200) + "\nlast\n");
        out = SessionData.run(session, "r1", running(false)).cliOutput;
        assertEquals("last", out);
        text(run.resolve(SessionRuns.CLI_OUTPUT), "");
        assertNull(SessionData.run(session, "r1", running(false)).cliOutput);
    }

    @Test
    public void bytesThatAreNotInTheCharsetDoNotThrow() throws Exception {
        Path run = runFolder("r1");
        Files.write(run.resolve(SessionRuns.CLI_OUTPUT), new byte[] {'a', '\n', (byte) 0xff, (byte) 0xfe, 'b', '\n'});
        assertTrue(SessionData.run(session, "r1", running(false)).cliOutput.endsWith("b"));
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(s);
        return b.toString();
    }

    /** The CLI ends its run while the page reads: the lock test is the point after which the files are final. */
    @Test
    public void aRunThatEndsRightAfterTheLockTestKeepsItsVerdict() throws Exception {
        final Path run = runFolder("r1");
        progressFile(run, scenario("x", "x", RunResult.Status.FAIL));
        SessionRuns.Running ends = new SessionRuns.Running() {
            @Override
            public boolean is(Path runFolder) {
                try {
                    JobResult j = new JobResult();
                    j.scenarios.add(scenario("x", "x", RunResult.Status.FAIL));
                    Json.write(run.resolve(JobResult.FILE), j);
                    Files.delete(run.resolve(SessionRuns.PROGRESS));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                return true;
            }
        };
        SessionData.RunSummary r = SessionData.runs(session, ends).get(0);
        assertEquals("FAIL", r.status);
        assertEquals(Boolean.TRUE, r.running);
    }

    @Test
    public void aResultWithTheLockHeldIsStillRunning() throws Exception {
        job("r1", null, 1, scenario("x", null, RunResult.Status.FAIL));
        SessionData.RunSummary on = SessionData.runs(session, running(true)).get(0);
        assertEquals(Boolean.TRUE, on.running);
        assertEquals("FAIL", on.status);
        assertEquals(1, on.failed);
        SessionData.RunDetail d = SessionData.run(session, "r1", running(true));
        assertEquals(Boolean.TRUE, d.summary.running);
        assertEquals("FAIL", d.summary.status);
        assertNull(d.cliOutput);
        assertNull(SessionData.runs(session, running(false)).get(0).running);
        assertNull(SessionData.run(session, "r1", running(false)).summary.running);
    }

    @Test
    public void theCliOutputOfALinkIsNotRead() throws Exception {
        Path run = runFolder("r1");
        Path real = run.resolve("real.txt");
        text(real, "secret\n");
        try {
            Files.createSymbolicLink(run.resolve(SessionRuns.CLI_OUTPUT), real);
        } catch (Exception | Error e) {
            Assume.assumeNoException(e);
        }
        assertNull(SessionData.run(session, "r1", running(false)).cliOutput);
    }

    @Test
    public void theCliOutputOfAFifoIsNotRead() throws Exception {
        Assume.assumeFalse(System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win"));
        Path run = runFolder("r1");
        Process p = new ProcessBuilder("mkfifo", run.resolve(SessionRuns.CLI_OUTPUT).toString()).start();
        Assume.assumeTrue(p.waitFor() == 0);
        assertNull(SessionData.run(session, "r1", running(false)).cliOutput);
    }

    @Test
    public void aWindowWithoutALineBreakDoesNotStartInsideACharacter() throws Exception {
        Path run = runFolder("r1");
        text(run.resolve(SessionRuns.CLI_OUTPUT), repeat("\u20ac", 3000)); // UTF-8
        String out = SessionLive.cliTail(run, StandardCharsets.UTF_8);
        assertFalse(out.contains("\ufffd"));
        assertTrue(out.startsWith("\u20ac"));
    }

    // ---- WP-12, R-59: the approve state in the data of a run ----

    @Test
    public void aRunScenarioAndItsStepsCarryTheApproveState() throws Exception {
        suiteWithScenario(null);
        smoker.core.model.Scenario sc = new smoker.core.model.Scenario();
        sc.name = "a";
        sc.steps.add(new smoker.core.model.Step("s001", "s001", smoker.core.model.Action.click(new smoker.core.model.Locator())));
        sc.steps.add(new smoker.core.model.Step("s002", "s002", smoker.core.model.Action.click(new smoker.core.model.Locator())));
        Path scFile = folder.resolve("scenarios").resolve("a.json");
        Json.write(scFile, sc);
        Files.setLastModifiedTime(scFile, java.nio.file.attribute.FileTime.fromMillis(1000));
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.NO_GOLDEN));
        RunResult.StepResult s1 = step("s001", RunResult.Status.NO_GOLDEN);
        s1.actual = new smoker.core.model.Snapshot();
        RunResult.StepResult s2 = step("s002", RunResult.Status.FAIL);
        s2.actual = new smoker.core.model.Snapshot();
        s2.differences.add("WAIT_FOR timed out");
        runResult(run, "a", RunResult.Status.NO_GOLDEN, s1, s2);
        SessionFile sf = SessionFile.read(folder);
        SessionData.RunScenario o = SessionData.runScenario(sf, "r1", "a", SessionRuns.LOCKED);
        assertEquals("open", o.approve.state);
        assertEquals(Collections.singletonList("s001"), o.approve.steps);
        assertTrue(o.steps.get(0).needsApprove);
        assertFalse(o.steps.get(1).needsApprove);
        SessionData.RunStep a = SessionData.runStep(sf, "r1", "a", "s001", "/p", SessionRuns.LOCKED);
        assertEquals("open", a.approve.state);
        assertEquals(Collections.singletonList("first golden: 0 components in 0 windows"), a.newState);
        assertNull(a.waitTimeout);
        SessionData.RunStep b = SessionData.runStep(sf, "r1", "a", "s002", "/p", SessionRuns.LOCKED);
        assertEquals("none", b.approve.state);
        assertEquals(Boolean.TRUE, b.waitTimeout);
    }

    @Test
    public void aRunWithoutAScenarioFileGivesARefusedApproveState() throws Exception {
        Path run = job("r1", null, 1, scenario("a", "a", RunResult.Status.PASS));
        runResult(run, "a", RunResult.Status.PASS, step("s001", RunResult.Status.PASS));
        SessionData.RunScenario o = SessionData.runScenario(session, "r1", "a", SessionRuns.LOCKED);
        assertEquals("refused", o.approve.state);
        assertFalse(o.steps.get(0).needsApprove);
        assertNull(SessionData.runStep(session, "r1", "a", "s001", "/p", SessionRuns.LOCKED).newState);
    }

    // ---- the step list, the approve state, notRun and one read for each file (WP-16, R-68) ----

    private static final String ONE_STEP_SCENARIO = "{\"schemaVersion\":2,\"name\":\"A\",\"steps\":["
            + "{\"id\":\"s001\",\"name\":\"y\",\"action\":{\"type\":\"CLICK\",\"locator\":{\"name\":\"a.b\"}}}]}";

    private Path runWithSteps(String id, String key) throws Exception {
        JobResult.Scenario js = scenario(key, key, RunResult.Status.FAIL);
        js.steps.add(jobStep("s001", RunResult.Status.PASS));
        js.steps.add(jobStep("s002", RunResult.Status.FAIL));
        Path run = job(id, null, 1, js);
        RunResult.StepResult failed = step("s002", RunResult.Status.FAIL);
        failed.differences = Collections.singletonList("CHANGED [#a]/#b text");
        runResult(run, key, RunResult.Status.FAIL, step("s001", RunResult.Status.PASS), failed);
        return run;
    }

    @Test
    public void runGivesTheStepListOfEachScenario() throws Exception {
        runWithSteps("r1", "x");
        SessionData.RunDetail.Scenario o = SessionData.run(session, "r1", running(false)).scenarios.get(0);
        assertEquals(2, o.steps);
        assertEquals(2, o.stepList.size());
        assertEquals("s002", o.stepList.get(1).id);
        assertEquals(RunResult.Status.FAIL, o.stepList.get(1).status);
        assertEquals(1, o.stepList.get(1).differences);
    }

    @Test
    public void theStepListHasTheActionOfThePresentScenarioFile() throws Exception {
        suiteWithScenario(ONE_STEP_SCENARIO);
        runWithSteps("r1", "a");
        SessionData.RunDetail.Scenario o = SessionData.run(session, "r1", running(false)).scenarios.get(0);
        String fromStep = SessionData.runStep(session, "r1", "a", "s001", "/p", running(false)).action;
        assertEquals("CLICK #a.b", fromStep);
        assertEquals(fromStep, o.stepList.get(0).action);
        assertNull(o.stepList.get(1).action);
        assertEquals(fromStep, SessionData.runScenario(session, "r1", "a", running(false)).steps.get(0).action);
    }

    @Test
    public void runGivesTheApproveStateOfEachScenario() throws Exception {
        suiteWithScenario(ONE_STEP_SCENARIO);
        runWithSteps("r1", "a");
        SessionData.RunDetail.Scenario o = SessionData.run(session, "r1", running(false)).scenarios.get(0);
        assertEquals(SessionApprove.state(session, "r1", "a", running(false)).state, o.approve.state);
    }

    @Test
    public void aScenarioThatDidNotRunHasNotRun() throws Exception {
        JobResult.Scenario js = scenario("x", null, RunResult.Status.ERROR);
        js.error = SuiteRunner.NOT_RUN;
        job("r1", null, 1, js);
        assertEquals(Boolean.TRUE, SessionData.run(session, "r1", running(false)).scenarios.get(0).notRun);
        assertEquals(Boolean.TRUE, SessionData.runScenario(session, "r1", "x", running(false)).notRun);
        js.error = "boom";
        job("r1", null, 1, js);
        assertNull(SessionData.run(session, "r1", running(false)).scenarios.get(0).notRun);
        assertNull(SessionData.runScenario(session, "r1", "x", running(false)).notRun);
    }

    /** Three scenarios with files and run results in three runs: the approve rules read the newer runs too. */
    private void threeScenariosInThreeRuns() throws Exception {
        Path sc = folder.resolve("scenarios");
        Files.createDirectories(sc);
        text(folder.resolve("suite.json"), "{\"app\":\"x\",\"scenarios\":[\"scenarios\"]}");
        for (String key : new String[] {"a", "b", "c"}) text(sc.resolve(key + ".json"), ONE_STEP_SCENARIO);
        for (String id : new String[] {"r1", "r2", "r3"}) {
            Path run = job(id, null, 1, scenario("a", "a", RunResult.Status.PASS), scenario("b", "b", RunResult.Status.PASS),
                    scenario("c", "c", RunResult.Status.PASS));
            for (String key : new String[] {"a", "b", "c"}) runResult(run, key, RunResult.Status.PASS, step("s001", RunResult.Status.PASS));
        }
    }

    /** The count is made at the readers, so a call that bypasses {@code Reads} shows too. */
    private static java.util.Map<Path, Integer> countReads() {
        final java.util.Map<Path, Integer> counts = new java.util.HashMap<Path, Integer>();
        SessionData.readHook = new java.util.function.Consumer<Path>() {
            @Override
            public void accept(Path p) {
                Path k = p.toAbsolutePath().normalize();
                Integer n = counts.get(k);
                counts.put(k, n == null ? 1 : n + 1);
            }
        };
        return counts;
    }

    private static void assertEachFileOneTime(java.util.Map<Path, Integer> counts) {
        boolean runResultSeen = false;
        for (java.util.Map.Entry<Path, Integer> e : counts.entrySet()) {
            assertEquals(e.getKey().toString(), Integer.valueOf(1), e.getValue());
            if (e.getKey().getFileName().toString().equals("run-result.json")) runResultSeen = true;
        }
        assertTrue("no run-result.json was read", runResultSeen);
    }

    @Test
    public void aRunRequestReadsEachFileOneTime() throws Exception {
        threeScenariosInThreeRuns();
        java.util.Map<Path, Integer> counts = countReads();
        try {
            SessionData.Reads reads = new SessionData.Reads();
            SessionData.RunDetail d = SessionData.run(SessionFile.read(folder), "r1", running(false), reads);
            assertEquals(3, d.scenarios.size());
            assertEquals(1, reads.mostReadsOfOneFile());
            assertEachFileOneTime(counts);
            assertTrue("files read: " + counts.size(), counts.size() >= 1 + 3 + 3);
        } finally {
            SessionData.readHook = null;
        }
    }

    @Test
    public void aRunRequestForTheNewestRunReadsEachFileOneTimeAlsoForTheApproveRules() throws Exception {
        threeScenariosInThreeRuns();
        java.util.Map<Path, Integer> counts = countReads();
        try {
            SessionData.Reads reads = new SessionData.Reads();
            SessionData.RunDetail d = SessionData.run(SessionFile.read(folder), "r3", running(false), reads);
            assertFalse(d.scenarios.get(0).approve.reason, "refused".equals(d.scenarios.get(0).approve.state));
            assertEquals(1, reads.mostReadsOfOneFile());
            assertEachFileOneTime(counts);
            for (String key : new String[] {"a", "b", "c"}) {
                assertEquals(Integer.valueOf(1), counts.get(folder.resolve("scenarios").resolve(key + ".json").toAbsolutePath().normalize()));
            }
        } finally {
            SessionData.readHook = null;
        }
    }

    @Test
    public void aStepRequestReadsEachFileOneTime() throws Exception {
        threeScenariosInThreeRuns();
        java.util.Map<Path, Integer> counts = countReads();
        try {
            SessionData.Reads reads = new SessionData.Reads();
            assertEquals("CLICK #a.b", SessionData.runStep(SessionFile.read(folder), "r1", "a", "s001", "/p", running(false), reads).action);
            assertEquals(1, reads.mostReadsOfOneFile());
            assertEachFileOneTime(counts);
            reads = new SessionData.Reads();
            counts.clear();
            SessionData.runScenario(SessionFile.read(folder), "r1", "a", running(false), reads);
            assertEquals(1, reads.mostReadsOfOneFile());
            assertEachFileOneTime(counts);
        } finally {
            SessionData.readHook = null;
        }
    }

    @Test
    public void applicationComesFromTheResult() throws Exception {
        JobResult j = new JobResult();
        j.application = "connected";
        Json.write(runFolder("20261208-100000").resolve(JobResult.FILE), j);
        SessionData.RunSummary r = SessionData.runs(session, SessionRuns.LOCKED).get(0);
        assertEquals("connected", r.application);
        assertEquals("connected", SessionData.run(session, "20261208-100000", SessionRuns.LOCKED).summary.application);
        job("20261208-110000", null, 1, scenario("x", null, RunResult.Status.PASS));
        assertNull(SessionData.runs(session, SessionRuns.LOCKED).get(0).application);
        assertFalse(Json.toString(SessionData.runs(session, SessionRuns.LOCKED).get(0)).contains("application"));
    }

    // ---- F-38, task 8: only and skip data of a run ----

    @Test
    public void anOnlyRunWithASkippedScenarioCarriesTheSkipData() throws Exception {
        JobResult j = new JobResult();
        j.startedAt = 1;
        j.finishedAt = 2;
        j.only = Arrays.asList("a", "b");
        j.skipped = 1;
        JobResult.Scenario a = scenario("a", "a", RunResult.Status.SKIPPED);
        a.skipReason = "flaky";
        JobResult.Scenario b = scenario("b", "b", RunResult.Status.PASS);
        b.skippedSteps = 2;
        j.scenarios.add(a);
        j.scenarios.add(b);
        Json.write(runFolder("r1").resolve(JobResult.FILE), j);
        SessionData.RunSummary r = SessionData.runs(session, SessionRuns.LOCKED).get(0);
        assertEquals(Arrays.asList("a", "b"), r.only);
        assertEquals(Integer.valueOf(1), r.skipped);
        SessionData.RunDetail d = SessionData.run(session, "r1", SessionRuns.LOCKED);
        assertEquals("flaky", d.scenarios.get(0).skipReason);
        assertNull(d.scenarios.get(0).skippedSteps);
        assertEquals(Integer.valueOf(2), d.scenarios.get(1).skippedSteps);
        assertNull(d.scenarios.get(1).skipReason);
        // A full run has neither field.
        job("r0", null, 0, scenario("a", "a", RunResult.Status.PASS));
        SessionData.RunSummary full = SessionData.runs(session, SessionRuns.LOCKED).get(1);
        assertNull(full.only);
        assertNull(full.skipped);
    }
}
