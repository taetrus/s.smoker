package smoker.cli;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Action;
import smoker.core.model.JobResult;
import smoker.core.model.LintEntry;
import smoker.core.model.LintFile;
import smoker.core.model.Locator;
import smoker.core.model.NodeSnapshot;
import smoker.core.model.RunResult;
import smoker.core.model.FieldRule;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The session, scenario and name data of a session (WP-10, R-53). */
public class SessionDataTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path folder;
    private Path scenarios;
    private SessionList.Entry entry;

    @Before
    public void setUp() throws Exception {
        folder = tmp.getRoot().toPath().resolve("s1").toAbsolutePath().normalize();
        scenarios = folder.resolve("scenarios");
        Files.createDirectories(scenarios);
        SessionFile.write(folder, "S1", null, 20, null);
        suite("{\"app\":\"java -jar app.jar\",\"workDir\":\"" + esc(folder.toString()) + "\",\"scenarios\":[\"scenarios\"]}");
        entry = new SessionList.Entry("s1", folder.toString());
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\");
    }

    private void suite(String json) throws Exception {
        text(folder.resolve("suite.json"), json);
    }

    private static void text(Path f, String s) throws Exception {
        Files.createDirectories(f.getParent());
        Files.write(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private SessionFile session() throws Exception {
        return SessionFile.read(folder);
    }

    private Path scenario(Path dir, String key, String... stepIds) throws Exception {
        Scenario sc = new Scenario();
        sc.name = "Name " + key;
        sc.description = "about " + key;
        for (String id : stepIds) {
            Locator l = new Locator();
            l.name = "demo." + id;
            sc.steps.add(new Step(id, "step " + id, Action.click(l)));
        }
        Path f = dir.resolve(key + ".json");
        Files.createDirectories(dir);
        Json.write(f, sc);
        return f;
    }

    private static Snapshot snap(String text) {
        Snapshot s = new Snapshot();
        NodeSnapshot n = new NodeSnapshot();
        n.path = "[w]/#a";
        n.type = "JLabel";
        n.text = text;
        s.nodes.add(n);
        return s;
    }

    private static void golden(Path scenario, String... idAndText) throws Exception {
        LinkedHashMap<String, Snapshot> m = new LinkedHashMap<String, Snapshot>();
        for (int i = 0; i < idAndText.length; i += 2) m.put(idAndText[i], snap(idAndText[i + 1]));
        ScenarioFiles.writeGolden(scenario, "n", m);
    }

    private Path run(String id, JobResult.Scenario... list) throws Exception {
        JobResult j = new JobResult();
        j.startedAt = 1000;
        j.finishedAt = 1500;
        j.scenarios.addAll(Arrays.asList(list));
        Path p = folder.resolve("runs").resolve(id);
        Files.createDirectories(p);
        Json.write(p.resolve(JobResult.FILE), j);
        return p;
    }

    private static JobResult.Scenario job(String key, RunResult.Status status, String... stepAndStatus) {
        JobResult.Scenario s = new JobResult.Scenario();
        s.key = key;
        s.name = key;
        s.status = status;
        for (int i = 0; i < stepAndStatus.length; i += 2) {
            JobResult.Step st = new JobResult.Step();
            st.id = stepAndStatus[i];
            st.status = RunResult.Status.valueOf(stepAndStatus[i + 1]);
            s.steps.add(st);
        }
        return s;
    }

    private static void assertNotFound(Runnable r) {
        try {
            r.run();
            fail("expected NotFound");
        } catch (SessionData.NotFound expected) {
            // ok
        }
    }

    // ---- summary ----

    @Test
    public void missingFolderIsMissing() {
        ApiReplies.SessionSummary s = SessionData.summary(new SessionList.Entry("gone", tmp.getRoot().toPath().resolve("nope").toString()), SessionRuns.LOCKED);
        assertEquals("missing", s.state);
        assertEquals("gone", s.name);
        assertEquals(0, s.scenarioCount);
        assertNull(s.lastRun);
    }

    @Test
    public void folderWithoutSessionJsonIsMissing() throws Exception {
        Files.delete(folder.resolve("session.json"));
        assertEquals("missing", SessionData.summary(entry, SessionRuns.LOCKED).state);
    }

    @Test
    public void invalidSessionJsonGivesTheIdAsName() throws Exception {
        text(folder.resolve("session.json"), "{\"schemaVersion\":1}");
        ApiReplies.SessionSummary s = SessionData.summary(entry, SessionRuns.LOCKED);
        assertEquals("invalid", s.state);
        assertEquals("s1", s.name);
        assertTrue(s.error, s.error.startsWith("session: "));
    }

    @Test
    public void invalidSessionJsonKeepsTheNameAndTheLastRun() throws Exception {
        text(folder.resolve("session.json"), "{\"oops\":1,\"schemaVersion\":1,\"name\":\"S1\"}");
        text(folder.resolve("runs/20261130-170707/job-result.json"), "{");
        ApiReplies.SessionSummary s = SessionData.summary(entry, SessionRuns.LOCKED);
        assertEquals("invalid", s.state);
        assertEquals("session: unknown field 'oops'", s.error);
        assertEquals("S1", s.name);
        assertEquals("20261130-170707", s.lastRun.id);
    }

    @Test
    public void aNameThatIsNoTextGivesTheIdAsName() throws Exception {
        for (String json : new String[] {"{", "[]", "{\"name\":1}", "{\"name\":\" \"}", "{\"name\":null}"}) {
            text(folder.resolve("session.json"), json);
            ApiReplies.SessionSummary s = SessionData.summary(entry, SessionRuns.LOCKED);
            assertEquals(json, "invalid", s.state);
            assertEquals(json, "s1", s.name);
            assertNull(json, s.lastRun);
        }
    }

    @Test
    public void newSessionIsInvalidWithTheSuiteTextAndTheNoScenarioFlag() throws Exception {
        ApiReplies.SessionSummary s = SessionData.summary(entry, SessionRuns.LOCKED);
        assertEquals("invalid", s.state);
        assertEquals("S1", s.name);
        assertEquals("suite: 'scenarios' has no scenario", s.error);
        assertEquals(0, s.scenarioCount);
        assertEquals(Boolean.TRUE, s.noScenario);
        assertTrue(Json.toString(s).contains("\"noScenario\": true"));
    }

    @Test
    public void otherDamageGivesNoNoScenarioFlag() throws Exception {
        suite("{\"app\":\"x\",\"scenarios\":[\"gone.json\"]}");
        ApiReplies.SessionSummary missingFile = SessionData.summary(entry, SessionRuns.LOCKED);
        assertEquals("invalid", missingFile.state);
        assertNull(missingFile.noScenario);
        assertEquals(0, missingFile.scenarioCount);
        assertFalse(Json.toString(missingFile).contains("noScenario"));
        suite("{");
        assertNull(SessionData.summary(entry, SessionRuns.LOCKED).noScenario);
        suite("{\"app\":\"x\",\"scenarios\":[\"scenarios\"]}");
        text(folder.resolve("session.json"), "{\"schemaVersion\":1,\"name\":\"S1\",\"extra\":1}");
        ApiReplies.SessionSummary unknownField = SessionData.summary(entry, SessionRuns.LOCKED);
        assertEquals("invalid", unknownField.state);
        assertNull(unknownField.noScenario);
    }

    @Test
    public void aSessionWithAScenarioIsNotFlagged() throws Exception {
        scenario(scenarios, "a", "s001");
        ApiReplies.SessionSummary s = SessionData.summary(entry, SessionRuns.LOCKED);
        assertEquals("ok", s.state);
        assertNull(s.noScenario);
    }

    @Test
    public void suiteThatIsNotJsonIsInvalid() throws Exception {
        suite("{");
        ApiReplies.SessionSummary s = SessionData.summary(entry, SessionRuns.LOCKED);
        assertEquals("invalid", s.state);
        assertTrue(s.error, s.error.startsWith("suite: "));
    }

    @Test
    public void summaryHasTheLastRun() throws Exception {
        scenario(scenarios, "a", "s001");
        scenario(scenarios, "b", "s001");
        run("20261129-100000", job("a", RunResult.Status.PASS));
        run("20261129-110000", job("a", RunResult.Status.FAIL), job("b", RunResult.Status.PASS));
        ApiReplies.SessionSummary s = SessionData.summary(entry, SessionRuns.LOCKED);
        assertEquals("ok", s.state);
        assertNull(s.error);
        assertEquals(2, s.scenarioCount);
        assertEquals("20261129-110000", s.lastRun.id);
        assertEquals("FAIL", s.lastRun.status);
    }

    // ---- scenarios ----

    @Test
    public void scenarioKeyIsTheFileNameWithoutExtension() throws Exception {
        scenario(scenarios, "greet", "s001", "s002");
        List<ApiReplies.ScenarioSummary> list = ScenarioViews.scenarios(session());
        assertEquals(1, list.size());
        assertEquals("greet", list.get(0).key);
        assertEquals("Name greet", list.get(0).name);
        assertEquals("about greet", list.get(0).description);
        assertEquals(2, list.get(0).steps);
    }

    @Test
    public void scenarioListHasGoldenAndLastStatus() throws Exception {
        Path a = scenario(scenarios, "a", "s001");
        scenario(scenarios, "b", "s001");
        scenario(scenarios, "c", "s001");
        golden(a, "s001", "x");
        run("r1", job("a", RunResult.Status.FAIL), job("b", RunResult.Status.PASS));
        run("r2", job("a", RunResult.Status.PASS));
        List<ApiReplies.ScenarioSummary> list = ScenarioViews.scenarios(session());
        assertTrue(list.get(0).golden);
        assertFalse(list.get(1).golden);
        assertEquals(RunResult.Status.PASS, list.get(0).lastStatus);
        assertEquals(RunResult.Status.PASS, list.get(1).lastStatus);
        assertNull(list.get(2).lastStatus);
    }

    private static JobResult.Scenario stopped(JobResult.Scenario s) {
        s.stopped = Boolean.TRUE;
        return s;
    }

    @Test
    public void theLastStatusIgnoresAStoppedEntry() throws Exception {
        scenario(scenarios, "a", "s001");
        scenario(scenarios, "b", "s001");
        scenario(scenarios, "c", "s001");
        run("r1", job("a", RunResult.Status.FAIL), job("b", RunResult.Status.FAIL));
        run("r2", job("a", RunResult.Status.PASS), stopped(job("b", RunResult.Status.ERROR)), stopped(job("c", RunResult.Status.ERROR)));
        List<ApiReplies.ScenarioSummary> list = ScenarioViews.scenarios(session());
        assertEquals(RunResult.Status.PASS, list.get(0).lastStatus);
        assertEquals(RunResult.Status.FAIL, list.get(1).lastStatus);
        assertNull(list.get(2).lastStatus);
    }

    @Test
    public void firstOfTwoScenariosWithTheSameKeyWins() throws Exception {
        scenario(folder.resolve("one"), "a", "s001");
        scenario(folder.resolve("two"), "a", "s001", "s002");
        suite("{\"app\":\"x\",\"scenarios\":[\"one\",\"two\"]}");
        List<ApiReplies.ScenarioSummary> list = ScenarioViews.scenarios(session());
        assertEquals(1, list.size());
        assertEquals(1, list.get(0).steps);
        assertEquals(folder.resolve("one").resolve("a.json").toString(), ScenarioViews.scenario(session(), "a", null).file);
    }

    @Test
    public void damagedScenarioStaysInTheListWithItsKey() throws Exception {
        text(scenarios.resolve("bad.json"), "{\"steps\":[");
        text(scenarios.resolve("old.json"), "[]");
        List<ApiReplies.ScenarioSummary> list = ScenarioViews.scenarios(session());
        assertEquals(2, list.size());
        assertEquals("bad", list.get(0).name);
        assertEquals(0, list.get(0).steps);
        assertEquals("old", list.get(1).name);
        final SessionFile sf = session();
        assertNotFound(new Runnable() {
            public void run() {
                ScenarioViews.scenario(sf, "bad", null);
            }
        });
    }

    @Test
    public void unknownScenarioIsNotFound() throws Exception {
        final SessionFile s = session();
        assertNotFound(new Runnable() {
            public void run() {
                ScenarioViews.scenario(s, "none", null);
            }
        });
        assertNotFound(new Runnable() {
            public void run() {
                ScenarioViews.scenarioStep(s, "none", "s001");
            }
        });
    }

    @Test
    public void scenarioDetailHasStepsAndIgnoreRules() throws Exception {
        Scenario sc = new Scenario();
        sc.name = "N";
        sc.quietMs = 123;
        sc.ignore.paths.add("p.*");
        sc.ignore.attributes.add("title");
        sc.ignore.valuePatterns.add("[0-9]+");
        Step st = new Step("s001", "first", Action.setText(named("demo.name"), "K"));
        st.group = "G";
        sc.steps.add(st);
        Json.write(scenarios.resolve("n.json"), sc);
        ApiReplies.ScenarioDetail d = ScenarioViews.scenario(session(), "n", null);
        assertEquals("n", d.key);
        assertEquals(scenarios.resolve("n.json").toString(), d.file);
        assertEquals(123L, d.quietMs);
        assertEquals(60000L, d.startupTimeoutMs);
        assertEquals(15000L, d.stepTimeoutMs);
        assertEquals(Collections.singletonList("p.*"), d.ignore.paths);
        assertEquals(Collections.singletonList("title"), d.ignore.attributes);
        assertEquals(Collections.singletonList("[0-9]+"), d.ignore.valuePatterns);
        assertEquals("s001", d.steps.get(0).id);
        assertEquals("G", d.steps.get(0).group);
        assertEquals("SET_TEXT #demo.name = \"K\"", d.steps.get(0).action);
    }

    @Test
    public void theScenarioDetailHasTheFieldRules() throws Exception {
        Scenario sc = new Scenario();
        sc.name = "F";
        FieldRule rule = new FieldRule();
        rule.path = "#f$";
        rule.attributes = new java.util.ArrayList<String>(java.util.Arrays.asList("text", "enabled"));
        sc.ignore.fields = new java.util.ArrayList<FieldRule>(Collections.singletonList(rule));
        Json.write(scenarios.resolve("f.json"), sc);
        Json.write(scenarios.resolve("g.json"), new Scenario());
        ApiReplies.ScenarioDetail d = ScenarioViews.scenario(session(), "f", null);
        assertEquals(1, d.ignore.fields.size());
        assertEquals("#f$", d.ignore.fields.get(0).path);
        assertEquals(java.util.Arrays.asList("text", "enabled"), d.ignore.fields.get(0).attributes);
        assertEquals(Collections.emptyList(), ScenarioViews.scenario(session(), "g", null).ignore.fields);
    }

    private static Locator named(String n) {
        Locator l = new Locator();
        l.name = n;
        return l;
    }

    // ---- steps ----

    @Test
    public void goldenChangesCompareWithTheNearestEarlierSnapshot() throws Exception {
        Path f = scenario(scenarios, "a", "s001", "s002", "s003");
        golden(f, "s001", "one", "s003", "three");
        ApiReplies.ScenarioStep s3 = ScenarioViews.scenarioStep(session(), "a", "s003");
        assertEquals(Collections.singletonList("CHANGED [w]/#a .text: expected=\"one\" actual=\"three\""), s3.changes);
        assertEquals("CLICK #demo.s003", s3.action);
        assertEquals("step s003", s3.name);
    }

    @Test
    public void stepWithoutGoldenSnapshotHasNoChanges() throws Exception {
        Path f = scenario(scenarios, "a", "s001", "s002", "s003");
        golden(f, "s001", "one", "s003", "three");
        assertTrue(ScenarioViews.scenarioStep(session(), "a", "s002").changes.isEmpty());
    }

    @Test
    public void firstStepSaysFirstGolden() throws Exception {
        Path f = scenario(scenarios, "a", "s001", "s002");
        golden(f, "s001", "one", "s002", "two");
        assertEquals(Collections.singletonList("first golden: no earlier step to compare"),
                ScenarioViews.scenarioStep(session(), "a", "s001").changes);
    }

    @Test
    public void noGoldenFileGivesNoChanges() throws Exception {
        scenario(scenarios, "a", "s001");
        assertTrue(ScenarioViews.scenarioStep(session(), "a", "s001").changes.isEmpty());
    }

    @Test
    public void damagedGoldenFileGivesOneLine() throws Exception {
        Path f = scenario(scenarios, "a", "s001", "s002");
        text(ScenarioFiles.goldenPath(f), "{\"steps\":");
        assertEquals(Collections.singletonList("golden file is not readable"), ScenarioViews.scenarioStep(session(), "a", "s002").changes);
        text(ScenarioFiles.goldenPath(f), "[]");
        assertEquals(Collections.singletonList("golden file is not readable"), ScenarioViews.scenarioStep(session(), "a", "s002").changes);
    }

    @Test
    public void unknownStepIsNotFound() throws Exception {
        scenario(scenarios, "a", "s001");
        final SessionFile s = session();
        assertNotFound(new Runnable() {
            public void run() {
                ScenarioViews.scenarioStep(s, "a", "s009");
            }
        });
    }

    @Test
    public void stepHistoryComesFromTheKeptRuns() throws Exception {
        scenario(scenarios, "a", "s001", "s002");
        run("r1", job("a", RunResult.Status.PASS, "s001", "PASS", "s002", "PASS"));
        run("r2", job("a", RunResult.Status.FAIL, "s001", "PASS"));
        Files.createDirectories(folder.resolve("runs").resolve("r3"));
        List<ApiReplies.ScenarioStep.Entry> h = ScenarioViews.scenarioStep(session(), "a", "s002").history;
        assertEquals(3, h.size());
        assertEquals("r3", h.get(0).runId);
        assertEquals("NONE", h.get(0).status);
        assertEquals("r2", h.get(1).runId);
        assertEquals("NONE", h.get(1).status);
        assertEquals("r1", h.get(2).runId);
        assertEquals("PASS", h.get(2).status);
        assertEquals(1000L, h.get(2).startedAt);
    }

    /** The entry of the run stays, as for a run without a result of the scenario. */
    @Test
    public void theStepHistoryIgnoresAStoppedEntry() throws Exception {
        scenario(scenarios, "a", "s001");
        run("r1", job("a", RunResult.Status.PASS, "s001", "PASS"));
        run("r2", stopped(job("a", RunResult.Status.ERROR, "s001", "FAIL")));
        List<ApiReplies.ScenarioStep.Entry> h = ScenarioViews.scenarioStep(session(), "a", "s001").history;
        assertEquals(2, h.size());
        assertEquals("r2", h.get(0).runId);
        assertEquals("NONE", h.get(0).status);
        assertEquals("PASS", h.get(1).status);
    }

    @Test
    public void stepHistoryHasTwentyEntriesAtMost() throws Exception {
        scenario(scenarios, "a", "s001");
        for (int i = 10; i < 35; i++) run("r" + i, job("a", RunResult.Status.PASS, "s001", "PASS"));
        List<ApiReplies.ScenarioStep.Entry> h = ScenarioViews.scenarioStep(session(), "a", "s001").history;
        assertEquals(20, h.size());
        assertEquals("r34", h.get(0).runId);
        assertEquals("r15", h.get(19).runId);
    }

    @Test
    public void nullStepStatusInHistoryIsError() throws Exception {
        scenario(scenarios, "a", "s001");
        text(folder.resolve("runs").resolve("r1").resolve(JobResult.FILE),
                "{\"scenarios\":[{\"key\":\"a\",\"status\":\"PASS\",\"steps\":[null,{\"id\":\"s001\"}]}]}");
        assertEquals("ERROR", ScenarioViews.scenarioStep(session(), "a", "s001").history.get(0).status);
    }

    // ---- names ----

    private static LintEntry lint(String field, String proposed) {
        LintEntry e = new LintEntry();
        e.window = "w";
        e.runtimeClass = "app.Main";
        e.declaringClass = "app.Main";
        e.field = field;
        e.type = "JButton";
        e.proposedName = proposed;
        e.source = "field";
        return e;
    }

    private void lintFile(Path scenario, LintEntry... entries) throws Exception {
        LintFile f = new LintFile();
        f.lint.addAll(Arrays.asList(entries));
        Json.write(ScenarioFiles.lintPath(scenario), f);
    }

    @Test
    public void namesMarkNewAgainstTheBaseline() throws Exception {
        Path f = scenario(scenarios, "a", "s001");
        LintEntry old = lint("okButton", "main.ok");
        LintEntry fresh = lint("saveButton", "main.save");
        lintFile(f, old, fresh);
        Json.write(folder.resolve("lint-baseline.json"), LintBaseline.of(Arrays.asList(old, lint("gone", "main.gone"))));
        ApiReplies.Names n = ScenarioViews.names(session(), null);
        assertEquals(2, n.counts.unnamed);
        assertEquals(2, n.counts.proposed);
        assertTrue(n.baseline.present);
        assertEquals(2, n.baseline.results);
        assertEquals(1, n.baseline.inBaseline);
        assertEquals(1, n.baseline.newCount);
        assertEquals(1, n.baseline.notFound);
        assertEquals("baseline", n.entries.get(0).state);
        assertEquals("okButton", n.entries.get(0).field);
        assertEquals("new", n.entries.get(1).state);
    }

    @Test
    public void theNamesPageReadsTheNewestRunThatHasAResult() throws Exception {
        scenario(scenarios, "a", "s001");
        Path old = run("20250101-000000", job("a", RunResult.Status.PASS, "s001", "PASS"));
        RunResult r = new RunResult();
        r.lint.add(lint("oldButton", "main.old"));
        Json.write(old.resolve("run-result.json"), r);
        Path fresh = folder.resolve("runs").resolve("20250102-000000");
        Files.createDirectories(fresh);
        Files.write(fresh.resolve(SessionRuns.LOCK), new byte[0]);
        ApiReplies.Names n = ScenarioViews.names(session(), null);
        assertEquals(1, n.entries.size());
        assertEquals("oldButton", n.entries.get(0).field);
    }

    @Test
    public void namesWithoutBaselineFile() throws Exception {
        Path f = scenario(scenarios, "a", "s001");
        lintFile(f, lint("okButton", "main.ok"));
        ApiReplies.Names n = ScenarioViews.names(session(), null);
        assertFalse(n.baseline.present);
        assertEquals(0, n.baseline.newCount);
        assertEquals("none", n.entries.get(0).state);
    }

    @Test
    public void damagedBaselineFileCountsAsNotPresent() throws Exception {
        Path f = scenario(scenarios, "a", "s001");
        lintFile(f, lint("okButton", "main.ok"));
        text(folder.resolve("lint-baseline.json"), "{\"entries\":");
        assertFalse(ScenarioViews.names(session(), null).baseline.present);
        text(folder.resolve("lint-baseline.json"), "[]");
        assertFalse(ScenarioViews.names(session(), null).baseline.present);
        text(folder.resolve("lint-baseline.json"), "{\"version\":1}");
        assertFalse(ScenarioViews.names(session(), null).baseline.present);
    }

    @Test
    public void namesPatchIsTheLintPatch() throws Exception {
        Path f = scenario(scenarios, "a", "s001");
        lintFile(f, lint("okButton", "main.ok"));
        assertTrue(ScenarioViews.namesPatch(session()).contains("okButton.setName(\"main.ok\");"));
    }

    // ---- detail ----

    /** The detail with a server that starts no process. */
    private ApiReplies.SessionDetail detail(SessionList.Entry e, java.nio.file.Path cli, java.nio.file.Path agent) throws Exception {
        SessionList sessions = new SessionList(tmp.newFolder().toPath());
        return SessionData.detail(e, cli, agent, new UiRuns(sessions, agent, UiRunsTest.REFUSE, tmp.newFolder().toPath()));
    }

    @Test
    public void detailOfAnOkSession() throws Exception {
        Path f = scenario(scenarios, "a", "s001");
        scenario(scenarios, "b", "s001");
        golden(f, "s001", "x");
        lintFile(f, lint("okButton", "main.ok"));
        suite("{\"app\":\"java -jar app.jar\",\"workDir\":\"/w\",\"agentConfig\":{\"log\":[\"a.log\",\"b.log\"],\"failLevel\":\"WARN\"},"
                + "\"scenarios\":[\"scenarios\"]}");
        Path cli = Paths.get("cli.jar").toAbsolutePath();
        ApiReplies.SessionDetail d = detail(entry, cli, null);
        assertEquals("ok", d.summary.state);
        assertEquals("S1", d.session.name);
        assertEquals("suite.json", d.session.suite);
        assertEquals(20, d.session.keepRuns);
        assertEquals("lint-baseline.json", d.session.lintBaseline);
        assertTrue(d.suite.isJsonObject());
        assertEquals("java -jar app.jar", d.basic.app);
        assertEquals("/w", d.basic.workDir);
        assertEquals(Arrays.asList("a.log", "b.log"), d.basic.log);
        assertEquals("WARN", d.basic.failLevel);
        assertEquals(SessionList.runCommand(cli, null, folder), d.runCommand);
        assertEquals(scenarios.toString(), d.scenariosDir);
        assertEquals(1, d.withoutGolden);
        assertEquals(1, d.names.unnamed);
        assertEquals(0, d.names.newCount);
    }

    @Test
    public void detailTakesALogThatIsOneString() throws Exception {
        suite("{\"app\":\"x\",\"agentConfig\":{\"log\":\"one.log\"},\"scenarios\":[\"scenarios\"]}");
        assertEquals(Collections.singletonList("one.log"), detail(entry, Paths.get("c.jar"), null).basic.log);
    }

    @Test
    public void detailOfANewSessionHasTheSessionAndTheBasicFields() throws Exception {
        ApiReplies.SessionDetail d = detail(entry, Paths.get("c.jar").toAbsolutePath(), null);
        assertEquals("invalid", d.summary.state);
        assertEquals("S1", d.session.name);
        assertEquals("java -jar app.jar", d.basic.app);
        assertEquals("", d.basic.failLevel);
        assertTrue(d.basic.log.isEmpty());
        assertEquals(scenarios.toString(), d.scenariosDir);
    }

    @Test
    public void scenariosDirIsTheFirstFolderOfTheSuiteResolvedAgainstTheSuite() throws Exception {
        Files.createDirectories(folder.resolve("sub").resolve("sc"));
        suite("{\"app\":\"x\",\"scenarios\":[\"one.json\",\"sub/sc\"]}");
        assertEquals(folder.resolve("sub").resolve("sc").toString(),
                detail(entry, Paths.get("c.jar"), null).scenariosDir);
    }

    @Test
    public void scenariosDirIsTheFirstNonJsonEntryAlsoWhenTheFolderIsMissing() throws Exception {
        suite("{\"app\":\"x\",\"scenarios\":[\"ONE.JSON\",\"later/none\"]}");
        assertEquals(folder.resolve("later").resolve("none").toString(),
                detail(entry, Paths.get("c.jar"), null).scenariosDir);
    }

    @Test
    public void scenariosDirWithOnlyJsonEntriesIsTheScenariosFolderOfTheSession() throws Exception {
        suite("{\"app\":\"x\",\"scenarios\":[\"one.json\"]}");
        assertEquals(folder.resolve("scenarios").toString(), detail(entry, Paths.get("c.jar"), null).scenariosDir);
    }

    @Test
    public void detailWithASuiteThatIsNotJson() throws Exception {
        suite("{");
        ApiReplies.SessionDetail d = detail(entry, Paths.get("c.jar"), null);
        assertEquals("invalid", d.summary.state);
        assertEquals("S1", d.session.name);
        assertNull(d.suite);
        assertEquals("", d.basic.app);
        assertEquals(0, d.withoutGolden);
    }

    @Test
    public void detailOfAMissingSession() throws Exception {
        ApiReplies.SessionDetail d = detail(new SessionList.Entry("gone", tmp.getRoot().toPath().resolve("nope").toString()),
                Paths.get("c.jar"), null);
        assertEquals("missing", d.summary.state);
        assertNull(d.session);
        assertNull(d.suite);
        assertEquals("", d.runCommand);
        assertEquals("", d.scenariosDir);
        assertEquals("", d.basic.app);
        assertEquals(0, d.withoutGolden);
        assertEquals(0, d.names.unnamed);
    }

    @Test
    public void detailOfAnInvalidSessionJson() throws Exception {
        text(folder.resolve("session.json"), "{\"schemaVersion\":1}");
        ApiReplies.SessionDetail d = detail(entry, Paths.get("c.jar"), null);
        assertEquals("invalid", d.summary.state);
        assertNull(d.session);
        assertNull(d.suite);
    }

    // ---- no exception from a GET method ----

    @Test
    public void wrongFilesGiveNoException() throws Exception {
        Path f = scenario(scenarios, "a", "s001");
        text(ScenarioFiles.lintPath(f), "[1]");
        text(folder.resolve("lint-baseline.json"), "5");
        text(ScenarioFiles.goldenPath(f), "null");
        SessionFile s = session();
        ScenarioViews.scenarios(s);
        ScenarioViews.scenarioStep(s, "a", "s001");
        ScenarioViews.names(s, null);
        ScenarioViews.namesPatch(s);
        detail(entry, Paths.get("c.jar"), null);
        SessionData.summary(entry, SessionRuns.LOCKED);
    }

    // ---- WP-12: undo, canWrite, golden, beforeWait ----

    @Test
    public void namesHasCanWriteFalseWithoutLintData() throws Exception {
        assertFalse(ScenarioViews.names(session(), null).canWrite);
        Path f = scenario(scenarios, "a", "s001");
        lintFile(f, lint("okButton", "main.ok"));
        assertTrue(ScenarioViews.names(session(), null).canWrite);
    }

    @Test
    public void aScenarioStepSaysIfItHasAGolden() throws Exception {
        Path f = scenario(scenarios, "a", "s001", "s002");
        golden(f, "s001", "x");
        ApiReplies.ScenarioDetail d = ScenarioViews.scenario(session(), "a", null);
        assertTrue(d.steps.get(0).golden);
        assertFalse(d.steps.get(1).golden);
    }

    @Test
    public void theStepBeforeAWaitForSaysBeforeWait() throws Exception {
        Scenario sc = new Scenario();
        Locator l = new Locator();
        l.name = "demo.x";
        sc.steps.add(new Step("s001", "one", Action.click(l)));
        sc.steps.add(new Step("s002", "two", Action.waitFor(l, "text", "x", null)));
        sc.steps.add(new Step("s003", "three", Action.click(l)));
        Json.write(scenarios.resolve("w.json"), sc);
        ApiReplies.ScenarioDetail d = ScenarioViews.scenario(session(), "w", null);
        assertTrue(d.steps.get(0).beforeWait);
        assertFalse(d.steps.get(1).beforeWait);
        assertFalse(d.steps.get(2).beforeWait);
    }

    @Test
    public void theScenarioHasTheUndoOfItsSlot() throws Exception {
        scenario(scenarios, "a", "s001");
        assertNull(ScenarioViews.scenario(session(), "a", null).undo);
        SessionUndo.Info i = new SessionUndo.Info();
        i.what = "approve";
        i.text = "approved s001";
        i.can = true;
        assertEquals("approved s001", ScenarioViews.scenario(session(), "a", i).undo.text);
        assertEquals("approved s001", ScenarioViews.names(session(), i).undo.text);
    }

    @Test
    public void aSkippedResultIsTheStatusOfTheScenario() throws Exception {
        scenario(scenarios, "a", "s001");
        run("r1", job("a", RunResult.Status.PASS, "s001", "PASS"));
        run("r2", job("a", RunResult.Status.SKIPPED));
        assertEquals(RunResult.Status.SKIPPED, ScenarioViews.scenarios(session()).get(0).lastStatus);
    }

    @Test
    public void aRunWithoutTheScenarioKeepsItsOlderStatus() throws Exception {
        scenario(scenarios, "a", "s001");
        scenario(scenarios, "b", "s001");
        run("r1", job("a", RunResult.Status.FAIL), job("b", RunResult.Status.PASS));
        run("r2", job("b", RunResult.Status.SKIPPED));
        List<ApiReplies.ScenarioSummary> list = ScenarioViews.scenarios(session());
        assertEquals(RunResult.Status.FAIL, list.get(0).lastStatus);
        assertEquals(RunResult.Status.SKIPPED, list.get(1).lastStatus);
    }

    @Test
    public void theSummaryAndTheDetailShowTheSkipFields() throws Exception {
        Path a = scenario(scenarios, "a", "s001", "s002");
        scenario(scenarios, "b", "s001");
        Scenario sc = Json.read(a, Scenario.class);
        sc.skip = true;
        sc.skipReason = "ticket 1";
        sc.steps.get(1).skip = true;
        sc.steps.get(1).skipReason = "later";
        Json.write(a, sc);
        List<ApiReplies.ScenarioSummary> list = ScenarioViews.scenarios(session());
        assertTrue(list.get(0).skip);
        assertEquals("ticket 1", list.get(0).skipReason);
        assertFalse(list.get(1).skip);
        ApiReplies.ScenarioDetail d = ScenarioViews.scenario(session(), "a", null);
        assertTrue(d.skip);
        assertEquals("ticket 1", d.skipReason);
        assertFalse(d.steps.get(0).skip);
        assertTrue(d.steps.get(1).skip);
        assertEquals("later", d.steps.get(1).skipReason);
    }

    @Test
    public void theHistoryOfASkippedStepIsSkipped() throws Exception {
        Path a = scenario(scenarios, "a", "s001");
        golden(a, "s001", "x");
        run("r1", job("a", RunResult.Status.PASS, "s001", "SKIPPED"));
        assertEquals("SKIPPED", ScenarioViews.scenarioStep(session(), "a", "s001").history.get(0).status);
    }

    @Test
    public void aSkippedScenarioWithoutAGoldenIsNotWithoutGolden() throws Exception {
        Path a = scenario(scenarios, "a", "s001");
        smoker.core.model.Scenario sc = Json.read(a, Scenario.class);
        sc.skip = true;
        Json.write(a, sc);
        Path b = scenario(scenarios, "b", "s001");
        scenario(scenarios, "c", "s001");
        Path run = folder.resolve("runs").resolve("20261210-100000");
        Files.createDirectories(run);
        smoker.core.model.JobResult j = new smoker.core.model.JobResult();
        smoker.core.model.JobResult.Scenario js = new smoker.core.model.JobResult.Scenario();
        js.key = "b";
        js.dir = "b";
        js.status = smoker.core.model.RunResult.Status.SKIPPED;
        j.scenarios.add(js);
        Json.write(run.resolve(smoker.core.model.JobResult.FILE), j);
        ApiReplies.SessionDetail d = detail(entry, Paths.get("cli.jar").toAbsolutePath(), null);
        assertEquals(1, d.withoutGolden); // only c
    }
}
