package smoker.cli;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.model.Action;
import smoker.core.model.JobResult;
import smoker.core.model.Locator;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Step;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The live state of a run from its files (WP-11, R-55). */
public class SessionLiveTest {

    private static final String RUN = "20261130-201500";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path folder;
    private Path scenarios;
    private Path run;

    @Before
    public void setUp() throws Exception {
        folder = tmp.getRoot().toPath().resolve("s1").toAbsolutePath().normalize();
        scenarios = folder.resolve("scenarios");
        Files.createDirectories(scenarios);
        SessionFile.write(folder, "S1", null, 20, null);
        suite("[\"scenarios\"]");
        run = folder.resolve("runs").resolve(RUN);
        Files.createDirectories(run);
    }

    private void suite(String scenarioList) throws Exception {
        text(folder.resolve("suite.json"), "{\"app\":\"java -jar app.jar\",\"scenarios\":" + scenarioList + "}");
    }

    private static void text(Path f, String s) throws Exception {
        Files.createDirectories(f.getParent());
        Files.write(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private void scenario(String key, String... stepIds) throws Exception {
        Scenario sc = new Scenario();
        sc.name = "Name " + key;
        for (String id : stepIds) {
            Locator l = new Locator();
            l.name = "demo." + id;
            sc.steps.add(new Step(id, "step " + id, Action.click(l)));
        }
        Json.write(scenarios.resolve(key + ".json"), sc);
    }

    private SessionLive.Live state(final boolean running) throws Exception {
        return SessionLive.state(SessionFile.read(folder), RUN, new SessionRuns.Running() {
            @Override
            public boolean is(Path runFolder) {
                return running;
            }
        });
    }

    private void runResult(String dir, long finishedAt, String currentStep, RunResult.Status status, String... doneStepIds) throws Exception {
        RunResult r = new RunResult();
        r.finishedAt = finishedAt;
        r.currentStep = currentStep;
        r.status = status;
        for (String id : doneStepIds) {
            RunResult.StepResult st = new RunResult.StepResult();
            st.stepId = id;
            st.stepName = id;
            st.status = id.equals("s004") ? RunResult.Status.FAIL : RunResult.Status.PASS;
            r.steps.add(st);
        }
        Json.write(run.resolve(dir).resolve("run-result.json"), r);
    }

    private void progress(String file, JobResult.Scenario... entries) throws Exception {
        JobResult j = new JobResult();
        j.scenarios.addAll(Arrays.asList(entries));
        Json.write(run.resolve(file), j);
    }

    private static JobResult.Scenario entry(String key, String dir, RunResult.Status status) {
        JobResult.Scenario s = new JobResult.Scenario();
        s.key = key;
        s.dir = dir;
        s.name = "Name " + key;
        s.status = status;
        return s;
    }

    @Test
    public void anOnlyRunShowsOnlyItsScenarios() throws Exception {
        scenario("a", "s001");
        scenario("b", "s001");
        scenario("c", "s001");
        JobResult j = new JobResult();
        j.only = Arrays.asList("b");
        Json.write(run.resolve(SessionRuns.PROGRESS), j);
        SessionLive.Live l = state(true);
        assertEquals(1, l.scenarios.size());
        assertEquals("b", l.scenarios.get(0).key);
        assertEquals("waiting", l.scenarios.get(0).state);
    }

    @Test
    public void aScenarioWithoutAFolderIsWaiting() throws Exception {
        scenario("a", "s001", "s002");
        SessionLive.Live l = state(true);
        assertEquals(RUN, l.id);
        assertTrue(l.running);
        assertEquals(1, l.scenarios.size());
        SessionLive.Live.Scenario s = l.scenarios.get(0);
        assertEquals("a", s.key);
        assertEquals("Name a", s.name);
        assertEquals("waiting", s.state);
        assertEquals(2, s.steps);
        assertEquals(0, s.doneSteps);
        assertEquals(1, s.attempt);
        assertNull(s.status);
        assertNull(s.currentStep);
    }

    @Test
    public void aResultFileThatIsNotFinalIsRunning() throws Exception {
        scenario("a", "s001", "s002", "s003");
        runResult("a", 0, "s002", RunResult.Status.PASS, "startup", "s001");
        SessionLive.Live.Scenario s = state(true).scenarios.get(0);
        assertEquals("running", s.state);
        assertEquals("s002", s.currentStep.id);
        assertEquals("step s002", s.currentStep.name);
        assertEquals(1, s.doneSteps);
        assertEquals(3, s.steps);
        assertNull(s.status);
    }

    @Test
    public void doneStepsNeverExceedSteps() throws Exception {
        scenario("a", "s001");
        runResult("a", 0, "s009", RunResult.Status.PASS, "startup", "s001", "s002", "s003");
        assertEquals(1, state(true).scenarios.get(0).doneSteps);
    }

    @Test
    public void theStepIdsStartupAndResetHaveTheirTexts() throws Exception {
        scenario("a", "s001");
        runResult("a", 0, "startup", RunResult.Status.PASS);
        assertEquals("application start", state(true).scenarios.get(0).currentStep.name);
        assertEquals("startup", state(true).scenarios.get(0).currentStep.id);
        runResult("a", 0, "reset", RunResult.Status.PASS, "startup");
        assertEquals("reset", state(true).scenarios.get(0).currentStep.name);
        assertEquals(0, state(true).scenarios.get(0).doneSteps);
    }

    @Test
    public void aFinalResultFileIsDone() throws Exception {
        scenario("a", "s001", "s002", "s003", "s004");
        runResult("a", 5, null, RunResult.Status.FAIL, "startup", "s001", "s002", "s003", "s004");
        SessionLive.Live.Scenario s = state(true).scenarios.get(0);
        assertEquals("done", s.state);
        assertEquals(RunResult.Status.FAIL, s.status);
        assertEquals("s004", s.firstFailedStep);
        assertEquals(4, s.doneSteps);
        assertNull(s.currentStep);
    }

    @Test
    public void anEntryOfTheProgressFileWinsOverTheFolder() throws Exception {
        scenario("a", "s001");
        runResult("a", 0, "s001", RunResult.Status.PASS, "startup", "s001");
        progress(SessionRuns.PROGRESS, entry("a", "a", RunResult.Status.HANG));
        SessionLive.Live.Scenario s = state(true).scenarios.get(0);
        assertEquals("done", s.state);
        assertEquals(RunResult.Status.HANG, s.status);
        assertEquals(1, s.doneSteps);
    }

    @Test
    public void theJobResultSubstitutesAProgressFileThatIsGone() throws Exception {
        scenario("a", "s001");
        JobResult j = new JobResult();
        j.scenarios.add(entry("a", "a", RunResult.Status.ERROR));
        Json.write(run.resolve(JobResult.FILE), j);
        SessionLive.Live.Scenario s = state(true).scenarios.get(0);
        assertEquals("done", s.state);
        assertEquals(RunResult.Status.ERROR, s.status);
    }

    @Test
    public void aScenarioOfTheProgressFileThatIsNotInTheSuiteStaysInTheList() throws Exception {
        scenario("a", "s001");
        progress(SessionRuns.PROGRESS, entry("gone", "gone", RunResult.Status.PASS));
        SessionLive.Live l = state(true);
        assertEquals(2, l.scenarios.size());
        assertEquals("gone", l.scenarios.get(1).key);
        assertEquals("done", l.scenarios.get(1).state);
        assertEquals(RunResult.Status.PASS, l.scenarios.get(1).status);
    }

    @Test
    public void aSharedFolderGivesAttemptTwo() throws Exception {
        scenario("a", "s001");
        runResult("a.shared", 5, null, RunResult.Status.FAIL, "startup", "s001");
        SessionLive.Live.Scenario s = state(true).scenarios.get(0);
        assertEquals("waiting", s.state);
        assertEquals(2, s.attempt);
        runResult("a", 0, "s001", RunResult.Status.PASS, "startup");
        s = state(true).scenarios.get(0);
        assertEquals("running", s.state);
        assertEquals(2, s.attempt);
    }

    @Test
    public void aResultFileThatCannotBeReadIsRunning() throws Exception {
        scenario("a", "s001");
        text(run.resolve("a").resolve("run-result.json"), "{\"scenarioName\": \"a\", \"steps\": [{\"stepI");
        SessionLive.Live.Scenario s = state(true).scenarios.get(0);
        assertEquals("running", s.state);
        assertEquals(0, s.doneSteps);
        assertNull(s.currentStep);
    }

    @Test
    public void stopRequestedComesFromTheFile() throws Exception {
        scenario("a", "s001");
        assertFalse(state(true).stopRequested);
        text(run.resolve(SessionRuns.STOP), "");
        assertTrue(state(true).stopRequested);
        assertFalse(state(false).running);
    }

    @Test
    public void theSequenceIsTheSequenceOfTheSuite() throws Exception {
        scenario("a", "s001");
        scenario("b", "s001");
        scenario("c", "s001");
        suite("[\"scenarios/c.json\", \"scenarios/a.json\", \"scenarios/b.json\"]");
        SessionLive.Live l = state(true);
        assertEquals("c", l.scenarios.get(0).key);
        assertEquals("a", l.scenarios.get(1).key);
        assertEquals("b", l.scenarios.get(2).key);
    }

    @Test
    public void startedAtComesFromTheRunId() throws Exception {
        scenario("a", "s001");
        // 2026-11-30 20:15:00 UTC
        assertEquals(1796069700000L, state(true).startedAt);
    }

    @Test
    public void aBrokenSuiteGivesTheStateWithoutScenarios() throws Exception {
        text(folder.resolve("suite.json"), "{ broken");
        SessionLive.Live l = state(true);
        assertTrue(l.scenarios.isEmpty());
        assertTrue(l.running);
    }

    @Test
    public void aMissingRunFolderIsNotFound() throws Exception {
        try {
            SessionLive.state(SessionFile.read(folder), "nope", SessionRuns.LOCKED);
            fail("expected NotFound");
        } catch (SessionData.NotFound expected) {
            // ok
        }
    }

    @Test
    public void aRunThatEndsRightAfterTheLockTestKeepsItsVerdict() throws Exception {
        scenario("a", "s001");
        progress(SessionRuns.PROGRESS, entry("a", "a", RunResult.Status.FAIL));
        SessionRuns.Running ends = new SessionRuns.Running() {
            @Override
            public boolean is(Path runFolder) {
                try {
                    JobResult j = new JobResult();
                    j.scenarios.add(entry("a", "a", RunResult.Status.FAIL));
                    Json.write(run.resolve(JobResult.FILE), j);
                    Files.delete(run.resolve(SessionRuns.PROGRESS));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                return true;
            }
        };
        SessionLive.Live.Scenario s = SessionLive.state(SessionFile.read(folder), RUN, ends).scenarios.get(0);
        assertEquals("done", s.state);
        assertEquals(RunResult.Status.FAIL, s.status);
    }

    @Test
    public void aDoneScenarioCountsOnlyTheStepsThatRan() throws Exception {
        scenario("a", "s001", "s002", "s003", "s004", "s005");
        runResult("a", 5, null, RunResult.Status.HANG, "startup", "s001", "s002");
        progress(SessionRuns.PROGRESS, entry("a", "a", RunResult.Status.HANG));
        SessionLive.Live.Scenario s = state(true).scenarios.get(0);
        assertEquals(5, s.steps);
        assertEquals(2, s.doneSteps);
        Files.delete(run.resolve(SessionRuns.PROGRESS));
        s = state(true).scenarios.get(0);
        assertEquals("done", s.state);
        assertEquals(2, s.doneSteps);
    }

    @Test
    public void doneStepsOfAnEntryWithoutAResultFileComeFromTheEntry() throws Exception {
        scenario("a", "s001", "s002", "s003");
        JobResult.Scenario e = entry("a", null, RunResult.Status.ERROR);
        for (String id : new String[] {"startup", "s001"}) {
            JobResult.Step st = new JobResult.Step();
            st.id = id;
            e.steps.add(st);
        }
        progress(SessionRuns.PROGRESS, e);
        assertEquals(1, state(true).scenarios.get(0).doneSteps);
    }

    @Test
    public void aRunWithAResultAndALockIsRunning() throws Exception {
        scenario("a", "s001");
        JobResult j = new JobResult();
        j.scenarios.add(entry("a", "a", RunResult.Status.PASS));
        Json.write(run.resolve(JobResult.FILE), j);
        assertTrue(state(true).running);
        assertFalse(state(false).running);
    }

    @Test
    public void logCharsetTakesTheNativeEncodingWhenItIsSupported() {
        assertEquals(java.nio.charset.Charset.forName("windows-1252"), SessionLive.logCharset("windows-1252"));
        assertEquals(java.nio.charset.Charset.forName("windows-1254"), SessionLive.logCharset(" windows-1254 "));
        assertEquals(java.nio.charset.Charset.defaultCharset(), SessionLive.logCharset(null));
        assertEquals(java.nio.charset.Charset.defaultCharset(), SessionLive.logCharset(""));
        assertEquals(java.nio.charset.Charset.defaultCharset(), SessionLive.logCharset("no-such-charset"));
        assertEquals(java.nio.charset.Charset.defaultCharset(), SessionLive.logCharset("bad name!"));
    }

    @Test
    public void theLogTailDecodesWithTheGivenCharset() throws Exception {
        Files.write(run.resolve(SessionRuns.CLI_OUTPUT), "path \u00fc\u015f\n".getBytes(java.nio.charset.Charset.forName("windows-1254")));
        assertEquals("path \u00fc\u015f", SessionLive.cliTail(run, java.nio.charset.Charset.forName("windows-1254")));
    }
}
