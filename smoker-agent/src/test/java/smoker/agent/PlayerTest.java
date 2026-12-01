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
        cfg.out = tmp.newFolder("out" + System.nanoTime()).toPath();
        cfg.exitWhenDone = false;
        cfg.screenshots = false;
        Observations obs = new Observations(cfg);
        EdtWatchdog watchdog = new EdtWatchdog(5000);
        try {
            Player p = new Player(cfg, sc, Collections.<String, Snapshot>emptyMap(), obs, watchdog);
            p.begin(Player.First.STARTUP);
            p.play(Player.First.STARTUP, Long.MIN_VALUE);
            return Json.read(cfg.out.resolve("run-result.json"), RunResult.class);
        } finally {
            watchdog.shutdown();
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
}
