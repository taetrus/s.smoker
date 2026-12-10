package smoker.cli;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Action;
import smoker.core.model.JobResult;
import smoker.core.model.Locator;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** WP-12, R-59: the approve request of the server and the approve state of a run. */
public class SessionApproveTest {

    private static final long START = System.currentTimeMillis() - 50000;
    private static final RunResult.Status PASS = RunResult.Status.PASS;
    private static final RunResult.Status FAIL = RunResult.Status.FAIL;
    private static final RunResult.Status NO_GOLDEN = RunResult.Status.NO_GOLDEN;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private Path folder;
    private SessionFile session;
    private SessionUndo undo;
    private UiRuns runs;

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        folder = root.resolve("s1");
        Files.createDirectories(folder.resolve("scenarios"));
        SessionFile.write(folder, "S1", null, 20, null);
        Files.write(folder.resolve("suite.json"), ("{\"app\":\"java -jar app.jar\",\"workDir\":\""
                + folder.toString().replace("\\", "\\\\") + "\",\"scenarios\":[\"scenarios\"]}").getBytes("UTF-8"));
        session = SessionFile.read(folder);
        undo = new SessionUndo(root.resolve("home"));
        runs = new UiRuns(new SessionList(root.resolve("home")), null, UiRunsTest.REFUSE, root.resolve("home"));
    }

    // ---- fixtures ----

    private static Snapshot snap(String text) {
        Snapshot s = new Snapshot();
        for (String p : new String[] {"[#f]", "[#f]/#f.a", "[#f]/#f.b"}) {
            NodeSnapshot n = new NodeSnapshot();
            n.path = p;
            n.type = "JLabel";
            n.text = p.equals("[#f]/#f.a") ? text : "x";
            s.nodes.add(n);
        }
        return s;
    }

    private Path scenario(String key, String... ids) throws Exception {
        Scenario sc = new Scenario();
        sc.name = key;
        Locator l = new Locator();
        l.name = "f.go";
        for (String id : ids) sc.steps.add(new Step(id, id, Action.click(l)));
        Path f = folder.resolve("scenarios").resolve(key + ".json");
        Json.write(f, sc);
        Files.setLastModifiedTime(f, FileTime.fromMillis(START - 10000));
        return f;
    }

    private void golden(String key, Object... idAndText) throws Exception {
        LinkedHashMap<String, Snapshot> g = new LinkedHashMap<String, Snapshot>();
        for (int i = 0; i < idAndText.length; i += 2) g.put((String) idAndText[i], snap((String) idAndText[i + 1]));
        Path file = folder.resolve("scenarios").resolve(key + ".json");
        ScenarioFiles.writeGolden(file, key, g);
        Files.setLastModifiedTime(ScenarioFiles.goldenPath(file), FileTime.fromMillis(START - 5000));
    }

    private static RunResult.StepResult step(String id, RunResult.Status st, String text, String... diffs) {
        RunResult.StepResult sr = new RunResult.StepResult();
        sr.stepId = id;
        sr.status = st;
        sr.actual = text == null ? null : snap(text);
        sr.differences.addAll(Arrays.asList(diffs));
        return sr;
    }

    private Path run(String runId, String key, String dir, RunResult.Status st, boolean shared, RunResult.StepResult... steps)
            throws Exception {
        Path run = Files.createDirectories(folder.resolve("runs").resolve(runId));
        Path jobFile = run.resolve(JobResult.FILE);
        JobResult job = Files.exists(jobFile) ? Json.read(jobFile, JobResult.class) : new JobResult();
        job.startedAt = START;
        job.finishedAt = START + 1000;
        JobResult.Scenario js = new JobResult.Scenario();
        js.key = key;
        js.dir = dir;
        js.name = key;
        js.status = st;
        job.scenarios.add(js);
        Json.write(jobFile, job);
        if (dir != null) {
            RunResult rr = new RunResult();
            rr.status = st;
            rr.startedAt = START;
            rr.finishedAt = START + 1000;
            rr.sharedJvm = shared;
            rr.compare = "all";
            rr.steps.addAll(Arrays.asList(steps));
            Files.createDirectories(run.resolve(dir));
            Json.write(run.resolve(dir).resolve("run-result.json"), rr);
        }
        return run;
    }

    private Path run(String runId, String key, RunResult.Status st, RunResult.StepResult... steps) throws Exception {
        return run(runId, key, key, st, false, steps);
    }

    private static final String R1 = "20240101-000001";
    private static final String R2 = "20240101-000002";
    private static final String R3 = "20240101-000003";

    private Approve.Result approve(String runId, String key, String... steps) throws Exception {
        return SessionApprove.approve(session, "s1", runId, key, steps.length == 0 ? null : Arrays.asList(steps), undo, runs);
    }

    private SessionApprove.State state(String runId, String key) {
        return SessionApprove.state(session, runId, key, runs);
    }

    private void refuses(String text, String runId, String key) throws Exception {
        try {
            approve(runId, key);
            fail("Refused expected: " + text);
        } catch (SessionWrite.Refused e) {
            assertEquals(text, e.getMessage());
        }
        SessionApprove.State st = state(runId, key);
        assertEquals("refused", st.state);
        assertEquals(text, st.reason);
    }

    private static byte[] read(Path p) throws IOException {
        return Files.exists(p) ? Files.readAllBytes(p) : null;
    }

    private Path goldenOf(String key) {
        return ScenarioFiles.goldenPath(folder.resolve("scenarios").resolve(key + ".json"));
    }

    // ---- refusals ----

    @Test
    public void eachRefusalInItsSequence() throws Exception {
        // 1. a run in progress
        scenario("a", "s001");
        Path r1 = run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        Closeable lock = SessionRuns.lock(r1, 0);
        try {
            refuses("approve: a run of this session is in progress", R1, "a");
        } finally {
            lock.close();
        }
        assertFalse(Files.exists(goldenOf("a")));
        // 2. no usable result: a run with no job-result.json, and an entry without a folder
        Files.createDirectories(folder.resolve("runs").resolve("20240101-000009"));
        refuses("approve: this run has no result for the scenario", "20240101-000009", "a");
        scenario("b", "s001");
        run(R1, "b", (String) null, NO_GOLDEN, false);
        refuses("approve: this run has no result for the scenario", R1, "b");
        assertFalse(Files.exists(goldenOf("b")));
        // 3. a newer run with a result
        run(R2, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "y"));
        refuses("approve: a newer run of this scenario exists (" + R2 + ")", R1, "a");
        assertFalse(Files.exists(goldenOf("a")));
        // 4. the scenario file is newer than the start of the run
        scenario("c", "s001");
        run(R3, "c", NO_GOLDEN, step("s001", NO_GOLDEN, "z"));
        Files.setLastModifiedTime(folder.resolve("scenarios").resolve("c.json"), FileTime.fromMillis(START + 5000));
        refuses("approve: the scenario changed after this run. Run the session again.", R3, "c");
        assertFalse(Files.exists(goldenOf("c")));
        // 5. another compare mode (the text of the command line)
        scenario("d", "s001");
        Path r = run("20240101-000004", "d", NO_GOLDEN, step("s001", NO_GOLDEN, "z"));
        RunResult rr = Json.read(r.resolve("d").resolve("run-result.json"), RunResult.class);
        rr.compare = "named";
        Json.write(r.resolve("d").resolve("run-result.json"), rr);
        refuses("approve: run used compare=named, scenario has compare=all; golden would not match", "20240101-000004", "d");
        assertFalse(Files.exists(goldenOf("d")));
        assertNull(undo.info("s1", SessionUndo.scenarioSlot("d"), SessionUndo.scenarioFiles(session, "d")));
    }

    @Test
    public void aStoppedRunAsTheNewestFolderDoesNotCount() throws Exception {
        scenario("a", "s001");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        run(R2, "a", ERROR(), step("s001", NO_GOLDEN, "y"));
        Path r2 = folder.resolve("runs").resolve(R2);
        JobResult job = Json.read(r2.resolve(JobResult.FILE), JobResult.class);
        job.scenarios.get(0).stopped = Boolean.TRUE;
        Json.write(r2.resolve(JobResult.FILE), job);
        assertEquals("open", state(R1, "a").state);
        assertEquals(Arrays.asList("s001"), approve(R1, "a").approved);
        assertEquals("refused", state(R2, "a").state);
    }

    private static RunResult.Status ERROR() {
        return RunResult.Status.ERROR;
    }

    @Test
    public void theNewestRunWithAResultOfAnotherScenarioDoesNotCount() throws Exception {
        scenario("a", "s001");
        scenario("b", "s001");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        run(R2, "b", NO_GOLDEN, step("s001", NO_GOLDEN, "y"));
        assertEquals("open", state(R1, "a").state);
        assertEquals(Arrays.asList("s001"), approve(R1, "a").approved);
    }

    @Test
    public void aScenarioWithAttempt2UsesTheFolderOfDir() throws Exception {
        scenario("a", "s001");
        // the folder "a" holds the failed attempt, the folder "a.shared" the result of the list
        run(R1, "a", "a.shared", NO_GOLDEN, false, step("s001", NO_GOLDEN, "second"));
        Path wrong = Files.createDirectories(folder.resolve("runs").resolve(R1).resolve("a"));
        RunResult first = new RunResult();
        first.compare = "all";
        first.steps.add(step("s001", NO_GOLDEN, "first"));
        Json.write(wrong.resolve("run-result.json"), first);
        approve(R1, "a");
        assertEquals("second", ScenarioFiles.readGolden(folder.resolve("scenarios").resolve("a.json")).get("s001").nodes.get(1).text);
    }

    @Test
    public void aSharedJvmGivesTheWarningAndSharedJvmTrue() throws Exception {
        scenario("a", "s001");
        run(R1, "a", "a", NO_GOLDEN, true, step("s001", NO_GOLDEN, "x"));
        assertEquals(Boolean.TRUE, state(R1, "a").sharedJvm);
        Approve.Result r = approve(R1, "a");
        assertEquals(Collections.singletonList(Approve.SHARED_JVM_WARNING), r.warnings);
    }

    // ---- states ----

    @Test
    public void theStatesOpenDoneNoneAndRefused() throws Exception {
        scenario("a", "s001", "s002");
        golden("a", "s001", "x", "s002", "old");
        run(R1, "a", FAIL, step("s001", PASS, "x"), step("s002", FAIL, "new", "CHANGED [#f]/#f.a .text: expected=old actual=new"));
        SessionApprove.State open = state(R1, "a");
        assertEquals("open", open.state);
        assertEquals(Arrays.asList("s002"), open.steps);
        assertNull(open.sharedJvm);
        assertEquals("open", SessionApprove.stepState(session, R1, "a", "s002", runs).state);
        assertEquals("none", SessionApprove.stepState(session, R1, "a", "s001", runs).state);
        approve(R1, "a");
        assertEquals("done", state(R1, "a").state);
        assertEquals("done", SessionApprove.stepState(session, R1, "a", "s002", runs).state);
        assertEquals("none", SessionApprove.stepState(session, R1, "a", "s001", runs).state);

        // a log-hit FAIL with a golden that equals the snapshot, and a golden older than the run: none
        scenario("b", "s001");
        golden("b", "s001", "x");
        RunResult.StepResult hit = step("s001", FAIL, "x");
        hit.logHits.add(new RunResult.LogHit());
        run(R2, "b", FAIL, hit);
        assertEquals("none", state(R2, "b").state);
        // a PASS only: none. A WAIT_FOR timeout never counts.
        scenario("c", "s001");
        run(R3, "c", FAIL, step("s001", FAIL, "x", "WAIT_FOR timed out"));
        assertEquals("none", state(R3, "c").state);
    }

    @Test
    public void afterAnApproveTheStateIsDone() throws Exception {
        scenario("a", "s001");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        assertEquals("open", state(R1, "a").state);
        approve(R1, "a");
        assertEquals("done", state(R1, "a").state);
        // a second approve writes nothing
        byte[] before = read(goldenOf("a"));
        assertTrue(approve(R1, "a").approved.isEmpty());
        assertArrayEquals(before, read(goldenOf("a")));
    }

    @Test
    public void anApproveInTheTerminalGivesDoneToo() throws Exception {
        scenario("a", "s001");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        Approve.run(folder.resolve("runs").resolve(R1).resolve("a"), folder.resolve("scenarios").resolve("a.json"), null, false);
        assertEquals("done", state(R1, "a").state);
    }

    // ---- newState ----

    @Test
    public void newStateOfTheFirstStepAndOfALaterStep() throws Exception {
        scenario("a", "s001", "s002");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "one"), step("s002", NO_GOLDEN, "two"));
        assertEquals(Arrays.asList("first golden: 3 components in 1 windows"), SessionApprove.newState(session, R1, "a", "s001"));
        List<String> later = SessionApprove.newState(session, R1, "a", "s002");
        assertEquals(1, later.size());
        assertTrue(later.get(0), later.get(0).startsWith("CHANGED [#f]/#f.a .text:"));
    }

    @Test
    public void newStateIsNullForAStepWithAGolden() throws Exception {
        scenario("a", "s001");
        golden("a", "s001", "old");
        run(R1, "a", FAIL, step("s001", FAIL, "new", "CHANGED x"));
        assertNull(SessionApprove.newState(session, R1, "a", "s001"));
    }

    // ---- the write ----

    @Test
    public void anApproveOfAStepThatNeedsNoneGives409AndWritesNothing() throws Exception {
        scenario("a", "s001", "s002");
        golden("a", "s001", "x");
        run(R1, "a", NO_GOLDEN, step("s001", PASS, "x"), step("s002", NO_GOLDEN, "y"));
        byte[] before = read(goldenOf("a"));
        try {
            approve(R1, "a", "s001");
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("approve: step s001 needs no approve", e.getMessage());
        }
        try {
            approve(R1, "a", "s002", "s001");
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("approve: step s001 needs no approve", e.getMessage());
        }
        assertArrayEquals(before, read(goldenOf("a")));
        assertNull(undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")));
    }

    @Test
    public void anApproveOfAStepThatIsNotInTheRunGives404AndWritesNothing() throws Exception {
        scenario("a", "s001", "s002");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"), step("s002", NO_GOLDEN, "y"));
        try {
            approve(R1, "a", "s001", "s009");
            fail("NotFound expected");
        } catch (SessionData.NotFound e) {
            assertEquals("approve: no step s009", e.getMessage());
        }
        assertFalse(Files.exists(goldenOf("a")));
        assertNull(undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")));
    }

    @Test
    public void aDamagedGoldenGives409WithTheTextOfTheReader() throws Exception {
        scenario("a", "s001");
        Files.write(goldenOf("a"), "{\"steps\":[".getBytes("UTF-8"));
        byte[] before = read(goldenOf("a"));
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        SessionApprove.State st = state(R1, "a");
        assertEquals("refused", st.state);
        try {
            approve(R1, "a");
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertEquals(st.reason, e.getMessage());
            assertTrue(e.getMessage(), e.getMessage().contains("a.golden.json"));
        }
        assertArrayEquals(before, read(goldenOf("a")));
    }

    @Test
    public void aGoldenOfTheWrongFormGives409WithTheTextOfTheReader() throws Exception {
        scenario("a", "s001");
        Files.write(goldenOf("a"), "{\"schemaVersion\":2,\"steps\":null}".getBytes("UTF-8"));
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        try {
            approve(R1, "a");
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertTrue(e.getMessage(), e.getMessage().contains("\"steps\" is missing"));
            assertEquals(e.getMessage(), state(R1, "a").reason);
        }
    }

    @Test
    public void anApproveCanBeTakenBack() throws Exception {
        scenario("a", "s001", "s002", "s003", "s004");
        golden("a", "s001", "old");
        byte[] old = read(goldenOf("a"));
        run(R1, "a", FAIL, step("s001", FAIL, "new", "CHANGED x"), step("s002", NO_GOLDEN, "b"), step("s003", NO_GOLDEN, "c"),
                step("s004", NO_GOLDEN, "d"));
        approve(R1, "a", "s003");
        assertEquals("approved s003", undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")).text);
        assertEquals("approve", undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")).what);
        undo.undo("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertArrayEquals(old, read(goldenOf("a")));
        approve(R1, "a");
        assertEquals("approved 4 steps", undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a")).text);
        undo.undo("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertArrayEquals(old, read(goldenOf("a")));
    }

    @Test
    public void aFailedWriteLeavesTheGoldenAndTheOldSlot() throws Exception {
        scenario("a", "s001", "s002");
        golden("a", "s001", "old");
        byte[] old = read(goldenOf("a"));
        run(R1, "a", FAIL, step("s001", FAIL, "new", "CHANGED x"), step("s002", NO_GOLDEN, "b"));
        approve(R1, "a", "s002");
        SessionUndo.Info slot = undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        byte[] afterFirst = read(goldenOf("a"));
        // the atomic write needs the file "<golden>.tmp": a folder with a file in it makes the write fail
        Path tmpFolder = goldenOf("a").resolveSibling(goldenOf("a").getFileName() + ".tmp");
        Files.createDirectories(tmpFolder);
        Files.write(tmpFolder.resolve("x"), new byte[1]);
        try {
            approve(R1, "a", "s001");
            fail("IOException expected");
        } catch (SessionWrite.Refused e) {
            fail("no refusal expected: " + e.getMessage());
        } catch (IOException e) {
            // expected
        }
        assertArrayEquals(afterFirst, read(goldenOf("a")));
        assertFalse(java.util.Arrays.equals(old, afterFirst));
        SessionUndo.Info after = undo.info("s1", SessionUndo.scenarioSlot("a"), SessionUndo.scenarioFiles(session, "a"));
        assertEquals(slot.text, after.text);
        assertEquals(slot.at, after.at);
        assertTrue(after.can);
    }

    @Test
    public void aNewerRunWithoutAFolderForTheKeyDoesNotCount() throws Exception {
        scenario("a", "s001");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        run(R2, "a", (String) null, ERROR(), false);
        assertEquals("open", state(R1, "a").state);
        assertEquals(Arrays.asList("s001"), approve(R1, "a").approved);
        assertEquals("refused", state(R2, "a").state);
    }

    @Test
    public void aLogHitFailWithoutAGoldenIsDoneAfterTheApprove() throws Exception {
        scenario("a", "s001");
        RunResult.StepResult hit = step("s001", FAIL, "x");
        hit.logHits.add(new RunResult.LogHit());
        run(R1, "a", FAIL, hit);
        assertEquals("open", state(R1, "a").state);
        approve(R1, "a");
        Files.setLastModifiedTime(goldenOf("a"), FileTime.fromMillis(START + 1000));
        assertEquals("done", SessionApprove.stepState(session, R1, "a", "s001", runs).state);
        assertEquals("done", state(R1, "a").state);
    }

    @Test
    public void anApproveDuringARecordingGives409() throws Exception {
        scenario("a", "s001");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        Path record = Files.createDirectories(folder.resolve(RecordSession.FOLDER));
        Closeable lock = SessionRuns.lock(record, RecordSession.LOCK, 0);
        try {
            refuses("approve: a recording of this session is in progress", R1, "a");
        } finally {
            lock.close();
        }
        assertFalse(Files.exists(goldenOf("a")));
        assertEquals("open", state(R1, "a").state);
    }

    @Test
    public void aDamagedScenarioFileIsReadOneTimeAndGivesTheSameRefusal() throws Exception {
        Path f = scenario("a", "s001");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "z"));
        Files.write(f, "{\"steps\":[".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.setLastModifiedTime(f, FileTime.fromMillis(START - 10000));
        String expected = state(R1, "a").reason;
        assertTrue(expected, expected.startsWith("approve: a.json: "));
        final int[] reads = {0};
        SessionData.readHook = new java.util.function.Consumer<Path>() {
            @Override
            public void accept(Path p) {
                if (p.getFileName().toString().equals("a.json")) reads[0]++;
            }
        };
        try {
            SessionData.Reads shared = new SessionData.Reads();
            assertEquals(expected, SessionApprove.stepState(session, R1, "a", "s001", runs, shared).reason);
            assertNull(SessionApprove.newState(session, R1, "a", "s001", shared));
            assertEquals(1, reads[0]);
            assertEquals(1, shared.mostReadsOfOneFile());
        } finally {
            SessionData.readHook = null;
        }
    }

    @Test
    public void aNewerSkippedRunDoesNotBlockTheApprove() throws Exception {
        scenario("a", "s001");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        run(R2, "a", RunResult.Status.SKIPPED);
        assertEquals("open", state(R1, "a").state);
        assertEquals(Arrays.asList("s001"), approve(R1, "a").approved);
    }

    @Test
    public void aSkippedRunDoesNotNameAnOlderRunAsNewer() throws Exception {
        scenario("a", "s001");
        run(R1, "a", NO_GOLDEN, step("s001", NO_GOLDEN, "x"));
        run(R2, "a", RunResult.Status.SKIPPED);
        SessionApprove.State st = state(R2, "a");
        assertFalse(String.valueOf(st.reason), String.valueOf(st.reason).contains("a newer run"));
    }

    @Test
    public void approveKeepsTheGoldenOfASkippedStep() throws Exception {
        scenario("a", "s001", "s002");
        golden("a", "s001", "old");
        run(R1, "a", NO_GOLDEN, step("s001", RunResult.Status.SKIPPED, null), step("s002", NO_GOLDEN, "y"));
        assertEquals(Arrays.asList("s002"), approve(R1, "a").approved);
        assertTrue(ScenarioFiles.readGolden(folder.resolve("scenarios").resolve("a.json")).containsKey("s001"));
    }
}
