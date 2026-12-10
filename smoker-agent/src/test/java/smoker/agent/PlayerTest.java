package smoker.agent;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.model.Action;
import smoker.core.model.Locator;
import smoker.core.model.RunResult;
import smoker.core.model.RunResult.Status;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import javax.swing.JFrame;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** Scenario status: the worst step status, order ERROR > HANG > FAIL > NO_GOLDEN > PASS (F-21). */
public class PlayerTest {

    private static final Status[] ORDER = {Status.PASS, Status.NO_GOLDEN, Status.FAIL, Status.HANG, Status.ERROR};

    @Test
    public void worseGivesTheHigherRankInBothArgumentOrders() {
        for (int i = 0; i < ORDER.length; i++) {
            for (int j = 0; j < ORDER.length; j++) {
                Status expected = ORDER[Math.max(i, j)];
                assertEquals(ORDER[i] + " vs " + ORDER[j], expected, Player.worse(ORDER[i], ORDER[j]));
            }
        }
    }

    @Test
    public void skipsSnapshotOnlyBeforeWaitFor() {
        Locator l = new Locator();
        l.name = "x";
        Scenario sc = new Scenario();
        Action[] actions = {Action.click(l), Action.waitFor(l, "text", "a", null), Action.click(l),
                Action.waitFor(l, "text", "a", null), Action.waitFor(l, "text", "a", null), Action.click(l)};
        for (int i = 0; i < actions.length; i++) sc.steps.add(new Step("s00" + i, "n", actions[i]));
        assertTrue(Player.skipsSnapshot(sc, 0));
        assertFalse(Player.skipsSnapshot(sc, 1));
        assertTrue(Player.skipsSnapshot(sc, 2));
        assertTrue(Player.skipsSnapshot(sc, 3));
        assertFalse(Player.skipsSnapshot(sc, 4));
        assertFalse(Player.skipsSnapshot(sc, 5));
    }

    @Test
    public void afterCompareKeepsFailWithoutGolden() {
        assertEquals(Status.FAIL, Player.afterCompare(Status.FAIL, false, false));
    }

    @Test
    public void afterCompareGivesNoGoldenForPass() {
        assertEquals(Status.NO_GOLDEN, Player.afterCompare(Status.PASS, false, false));
    }

    @Test
    public void afterCompareGivesFailForDifferences() {
        assertEquals(Status.FAIL, Player.afterCompare(Status.PASS, true, true));
    }

    @Test
    public void afterCompareKeepsFailWithGoldenAndNoDifferences() {
        assertEquals(Status.FAIL, Player.afterCompare(Status.FAIL, true, false));
    }

    // --- the stop file (WP-11, R-56) ---

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private JFrame frame;
    private JTextField field;

    @After
    public void disposeFrame() throws Exception {
        Locators.useWindowKeys(new WindowKeys(null));
        AutoNames.enable(true);
        if (frame == null) return;
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame.dispose();
            }
        });
    }

    private void showFrame(final Path createOnEdit) throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("player stop test");
                frame.setName("pstop.frame");
                field = new JTextField(10);
                field.setName("pstop.field");
                if (createOnEdit != null) {
                    field.getDocument().addDocumentListener(new DocumentListener() {
                        @Override
                        public void insertUpdate(DocumentEvent e) {
                            create();
                        }

                        @Override
                        public void removeUpdate(DocumentEvent e) {
                            create();
                        }

                        @Override
                        public void changedUpdate(DocumentEvent e) {
                            create();
                        }

                        private void create() {
                            try {
                                if (!Files.exists(createOnEdit)) Files.createFile(createOnEdit);
                            } catch (java.io.IOException ex) {
                                throw new IllegalStateException(ex);
                            }
                        }
                    });
                }
                frame.add(field);
                frame.pack();
                frame.setVisible(true);
            }
        });
    }

    private Scenario threeSteps() {
        Scenario sc = new Scenario();
        sc.name = "stoppable";
        sc.quietMs = 100;
        sc.stepTimeoutMs = 5000;
        sc.startupTimeoutMs = 10000;
        Locator l = new Locator();
        l.name = "pstop.field";
        sc.steps.add(new Step("s001", "one", Action.setText(l, "a")));
        sc.steps.add(new Step("s002", "two", Action.setText(l, "b")));
        sc.steps.add(new Step("s003", "three", Action.setText(l, "c")));
        return sc;
    }

    private RunResult play(AgentConfig cfg, Scenario sc) throws Exception {
        return play(cfg, sc, Collections.<String, Snapshot>emptyMap());
    }

    private RunResult play(AgentConfig cfg, Scenario sc, Map<String, Snapshot> golden) throws Exception {
        cfg.out = tmp.newFolder("out" + System.nanoTime()).toPath();
        cfg.exitWhenDone = false;
        cfg.screenshots = false;
        Observations obs = new Observations(cfg);
        for (Path log : cfg.logFiles) obs.tail(log, cfg.logCharset);
        EdtWatchdog watchdog = new EdtWatchdog(5000);
        try {
            Player p = new Player(cfg, sc, golden, obs, watchdog);
            p.begin(Player.First.STARTUP);
            p.play(Player.First.STARTUP, Long.MIN_VALUE);
            return Json.read(cfg.out.resolve("run-result.json"), RunResult.class);
        } finally {
            watchdog.shutdown();
            obs.stop();
        }
    }

    @Test
    public void aStopFileBeforeAStepEndsTheScenario() throws Exception {
        Path stop = tmp.getRoot().toPath().resolve("stop-request");
        showFrame(stop);
        AgentConfig cfg = new AgentConfig();
        cfg.stopFile = stop;
        RunResult r = play(cfg, threeSteps());
        assertEquals(Status.ERROR, r.status);
        assertEquals("run stopped by the user", r.error);
        assertNotEquals(0L, r.finishedAt);
        assertEquals(null, r.currentStep);
        // the step of the startup and step s001; s002 and s003 did not run
        assertEquals(2, r.steps.size());
        assertEquals("startup", r.steps.get(0).stepId);
        assertEquals("s001", r.steps.get(1).stepId);
        assertEquals(Status.NO_GOLDEN, r.steps.get(1).status);
    }

    @Test
    public void withoutTheKeyAFileOfThatNameChangesNothing() throws Exception {
        Path stop = tmp.getRoot().toPath().resolve("stop-request");
        showFrame(stop);
        RunResult r = play(new AgentConfig(), threeSteps());
        assertTrue(Files.exists(stop));
        assertEquals(Status.NO_GOLDEN, r.status);
        assertEquals(null, r.error);
        assertEquals(4, r.steps.size());
    }

    // --- the key stopOnFail (R-58) ---

    /** Plays the three steps; the golden of each step in {@code wrong} is a snapshot that cannot agree. */
    private RunResult playStopOnFail(boolean key, Scenario sc, String... wrong) throws Exception {
        showFrame(null);
        AgentConfig cfg = new AgentConfig();
        cfg.stopOnFail = key;
        Map<String, Snapshot> golden = new HashMap<String, Snapshot>();
        for (String id : wrong) golden.put(id, new Snapshot());
        return play(cfg, sc, golden);
    }

    private String fieldText() throws Exception {
        return Quiescence.onEdt(new java.util.concurrent.Callable<String>() {
            @Override
            public String call() {
                return field.getText();
            }
        });
    }

    @Test
    public void stopOnFailEndsTheScenarioAfterTheFailStep() throws Exception {
        RunResult r = playStopOnFail(true, threeSteps(), "s001");
        assertEquals(Status.FAIL, r.status);
        assertEquals(null, r.error);
        assertEquals("startup, s001", 2, r.steps.size());
        assertEquals(Status.FAIL, r.steps.get(1).status);
        assertEquals("a", fieldText());
        assertTrue(r.warnings.toString(), r.warnings.contains("stopOnFail: stopped at s001, 2 step(s) did not run"));
    }

    @Test
    public void withoutStopOnFailAllStepsRun() throws Exception {
        RunResult r = playStopOnFail(false, threeSteps(), "s001");
        assertEquals(Status.FAIL, r.status);
        assertEquals(4, r.steps.size());
        assertEquals("c", fieldText());
        assertFalse(r.warnings.toString(), r.warnings.toString().contains("stopOnFail"));
    }

    @Test
    public void stopOnFailRunsAllStepsWithoutGoldens() throws Exception {
        RunResult r = playStopOnFail(true, threeSteps());
        assertEquals(Status.NO_GOLDEN, r.status);
        assertEquals(4, r.steps.size());
        assertFalse(r.warnings.toString(), r.warnings.toString().contains("stopOnFail"));
    }

    @Test
    public void stopOnFailGivesNoWarningForTheLastStep() throws Exception {
        RunResult r = playStopOnFail(true, threeSteps(), "s003");
        assertEquals(Status.FAIL, r.status);
        assertEquals(4, r.steps.size());
        assertFalse(r.warnings.toString(), r.warnings.toString().contains("stopOnFail"));
    }

    @Test
    public void stopOnFailEndsTheScenarioAfterAWaitForTimeout() throws Exception {
        Scenario sc = threeSteps();
        sc.steps.get(1).action = Action.waitFor(sc.steps.get(0).action.locator, "text", "never", 300L);
        RunResult r = playStopOnFail(true, sc);
        assertEquals(Status.FAIL, r.status);
        assertEquals("startup, s001, s002", 3, r.steps.size());
        assertEquals("a", fieldText());
        assertTrue(r.warnings.toString(), r.warnings.contains("stopOnFail: stopped at s002, 1 step(s) did not run"));
    }

    @Test
    public void stopOnFailEndsTheScenarioAfterALogHit() throws Exception {
        Path log = tmp.newFile("app.log").toPath();
        AgentConfig cfg = new AgentConfig();
        cfg.stopOnFail = true;
        cfg.logFiles.add(log);
        showFrame(null);
        final Path file = log;
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                field.getDocument().addDocumentListener(new DocumentListener() {
                    @Override
                    public void insertUpdate(DocumentEvent e) {
                        try {
                            Files.write(file, "ERROR boom\n".getBytes("UTF-8"), java.nio.file.StandardOpenOption.APPEND);
                        } catch (java.io.IOException ex) {
                            throw new IllegalStateException(ex);
                        }
                    }

                    @Override
                    public void removeUpdate(DocumentEvent e) {
                    }

                    @Override
                    public void changedUpdate(DocumentEvent e) {
                    }
                });
            }
        });
        RunResult r = play(cfg, threeSteps(), Collections.<String, Snapshot>emptyMap());
        assertEquals(Status.FAIL, r.status);
        assertEquals("startup, s001", 2, r.steps.size());
        assertFalse(r.steps.get(1).logHits.isEmpty());
        assertEquals("a", fieldText());
    }

    // --- skipped steps (F-38) ---

    private Scenario skipScenario() {
        Scenario sc = threeSteps();
        sc.steps.get(1).skip = true;
        sc.steps.get(1).skipReason = "flaky";
        return sc;
    }

    @Test
    public void aSkippedStepDoesNotRunAndTheNextStepRuns() throws Exception {
        showFrame(null);
        Scenario sc = skipScenario();
        RunResult r = play(new AgentConfig(), sc);
        assertEquals("startup, s001, s002, s003", 4, r.steps.size());
        RunResult.StepResult s2 = r.steps.get(2);
        assertEquals("s002", s2.stepId);
        assertEquals(Status.SKIPPED, s2.status);
        assertEquals(0L, s2.durationMs);
        assertEquals("flaky", s2.skipReason);
        assertEquals(null, s2.actual);
        assertTrue(s2.differences.isEmpty());
        assertEquals(Status.NO_GOLDEN, r.steps.get(3).status);
        assertEquals("c", fieldText());
        assertEquals(Status.NO_GOLDEN, r.status);
    }

    @Test
    public void aSkippedStepLeavesTheFieldAsItWas() throws Exception {
        showFrame(null);
        Scenario sc = threeSteps();
        sc.steps.remove(2);
        sc.steps.get(1).skip = true;
        RunResult r = play(new AgentConfig(), sc);
        assertEquals("a", fieldText());
        assertEquals(Status.SKIPPED, r.steps.get(2).status);
    }

    @Test
    public void allStepsSkippedGivesSkipped() throws Exception {
        showFrame(null);
        Scenario sc = threeSteps();
        for (Step st : sc.steps) st.skip = true;
        RunResult r = play(new AgentConfig(), sc);
        assertEquals(Status.SKIPPED, r.status);
        assertEquals("", fieldText());
    }

    @Test
    public void aSkippedWaitForStillMeansNoSnapshotBefore() throws Exception {
        showFrame(null);
        Scenario sc = new Scenario();
        sc.name = "skipwait";
        sc.quietMs = 100;
        sc.stepTimeoutMs = 5000;
        sc.startupTimeoutMs = 10000;
        Locator l = new Locator();
        l.name = "pstop.field";
        sc.steps.add(new Step("s001", "one", Action.setText(l, "a")));
        Step w = new Step("s002", "two", Action.waitFor(l, "text", "never", 300L));
        w.skip = true;
        sc.steps.add(w);
        RunResult r = play(new AgentConfig(), sc);
        assertEquals(null, r.steps.get(1).actual);
        assertEquals(Status.PASS, r.steps.get(1).status);
        assertEquals(Status.SKIPPED, r.steps.get(2).status);
        assertEquals(Status.PASS, r.status);
    }

    @Test
    public void aStopFileStillEndsTheScenarioBeforeASkippedStep() throws Exception {
        Path stop = tmp.getRoot().toPath().resolve("stop-request");
        showFrame(stop);
        AgentConfig cfg = new AgentConfig();
        cfg.stopFile = stop;
        Scenario sc = skipScenario();
        RunResult r = play(cfg, sc);
        assertEquals(Status.ERROR, r.status);
        assertEquals(2, r.steps.size()); // startup, s001: the stop file came before s002
    }
}
