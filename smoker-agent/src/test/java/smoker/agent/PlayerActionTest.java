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

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.nio.file.Files;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** How the player runs one action: F-39 (a late exception), F-41 (WAIT) and F-45 (the snapshot has a time limit). */
public class PlayerActionTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private JFrame frame;
    private JPanel panel;
    private JDialog dialog;
    private final AtomicInteger ticks = new AtomicInteger();
    private Timer timer;

    @Before
    public void show() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame = new JFrame("PlayerActionTest");
                panel = new JPanel();
                frame.getContentPane().add(panel);
                frame.setSize(300, 120);
                frame.setVisible(true);
            }
        });
    }

    @After
    public void dispose() throws Exception {
        if (frame == null) return;
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                if (timer != null) timer.stop();
                if (dialog != null) dialog.dispose();
                frame.dispose();
            }
        });
    }

    /** The listener shows a modal dialog and throws after it closes. A user sees a stack trace in the log. */
    @Test
    public void anExceptionAfterAModalDialogIsAHitOfTheStepThatClosesIt() throws Exception {
        button("p.open", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                dialog = new JDialog(frame, "Ask", true);
                JButton ok = new JButton("OK");
                ok.setName("p.ok");
                ok.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e2) {
                        dialog.dispose();
                    }
                });
                dialog.getContentPane().add(ok);
                dialog.pack();
                dialog.setVisible(true);
                throw new IllegalStateException("thrown after the dialog");
            }
        });
        RunResult r = play(new Step("s001", "open", Action.click(loc("p.open"))), new Step("s002", "ok", Action.click(loc("p.ok"))));
        assertEquals(Status.NO_GOLDEN, r.steps.get(1).status);
        RunResult.StepResult ok = r.steps.get(2);
        assertEquals(Status.FAIL, ok.status);
        int uncaught = 0;   // the handler also prints the trace: stderr gives a second hit, as for each uncaught exception
        for (RunResult.LogHit h : ok.logHits) {
            assertTrue(h.line, h.line.contains("thrown after the dialog"));
            if (h.source.endsWith("uncaught")) uncaught++;
        }
        assertEquals(1, uncaught);
    }

    /**
     * A refusal of the tool after a modal dialog is no exception of the application: it gives ERROR to the step in
     * work and no uncaught hit. Here a listener asks "Discard?" and puts the old selection back.
     */
    @Test
    public void aRefusalOfTheToolAfterAModalDialogIsAnErrorAndNoHit() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                final javax.swing.JList<String> list = new javax.swing.JList<String>(new String[] {"a", "b", "c"});
                list.setName("p.list");
                list.setSelectedIndex(0);
                final boolean[] asked = {false};
                list.addListSelectionListener(new javax.swing.event.ListSelectionListener() {
                    public void valueChanged(javax.swing.event.ListSelectionEvent e) {
                        if (e.getValueIsAdjusting() || asked[0]) return;
                        asked[0] = true;
                        dialog = new JDialog(frame, "Discard?", true);
                        JButton ok = new JButton("OK");
                        ok.setName("p.ok");
                        ok.addActionListener(new ActionListener() {
                            public void actionPerformed(ActionEvent e2) {
                                dialog.dispose();
                            }
                        });
                        dialog.getContentPane().add(ok);
                        dialog.pack();
                        dialog.setVisible(true);
                        list.setSelectedIndex(0);
                    }
                });
                panel.add(list);
                panel.validate();
            }
        });
        Action select = new Action();
        select.type = Action.Type.SELECT;
        select.locator = loc("p.list");
        select.values = java.util.Arrays.asList("1", "2");
        RunResult r = play(new Step("s001", "select", select), new Step("s002", "ok", Action.click(loc("p.ok"))));
        RunResult.StepResult ok = r.steps.get(2);
        assertEquals(ok.error, Status.ERROR, ok.status);
        assertTrue(ok.error, ok.error.startsWith("the action of step s001 failed after its modal dialog closed: the list did not take"));
        for (RunResult.LogHit h : ok.logHits) assertTrue(h.line, !h.source.endsWith("uncaught"));
    }

    /** WAIT holds the player, not the application: its timers run. */
    @Test
    public void waitDoesNotBlockTheApplication() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                timer = new Timer(50, new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        ticks.incrementAndGet();
                    }
                });
            }
        });
        button("p.start", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                timer.start();
            }
        });
        final int[] during = new int[1];
        button("p.stop", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                timer.stop();
                during[0] = ticks.get();
            }
        });
        Scenario sc = scenario(new Step("s001", "start", Action.click(loc("p.start"))), new Step("s002", "wait", pause("4000")),
                new Step("s003", "stop", Action.click(loc("p.stop"))));
        sc.stepTimeoutMs = 3000;   // the wait is longer than the limit of a step: it is not a hang
        long t0 = System.currentTimeMillis();
        RunResult r = play(sc, null);
        assertEquals(String.valueOf(r.steps.get(r.steps.size() - 1).error), 4, r.steps.size());
        assertEquals(Status.NO_GOLDEN, r.steps.get(2).status);
        assertTrue("the step takes the time of the WAIT", System.currentTimeMillis() - t0 >= 4000);
        assertTrue("ticks during the wait: " + during[0], during[0] >= 40);
    }

    @Test
    public void aStopRequestEndsAWait() throws Exception {
        final AgentConfig cfg = config();
        cfg.stopFile = tmp.getRoot().toPath().resolve("stop-request");
        Thread stopper = new Thread() {
            @Override
            public void run() {
                try {
                    Thread.sleep(1500);
                    Files.write(cfg.stopFile, new byte[0]);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        stopper.start();
        long t0 = System.currentTimeMillis();
        RunResult r = play(scenario(new Step("s001", "wait", pause("60000"))), cfg);
        long took = System.currentTimeMillis() - t0;
        assertTrue("the wait ended at the stop request: " + took, took < 20_000);
        assertTrue("the stop came during the WAIT, not before it: " + took, took >= 1500);
        assertEquals(Status.ERROR, r.status);
        assertEquals("a stopped WAIT is no step, as for WAIT_FOR", 1, r.steps.size());
        assertEquals(Player.STOPPED_ERROR, r.error);
        stopper.join(5000);
    }

    @Test
    public void aWaitThatIsNotANumberGivesAnError() throws Exception {
        RunResult r = play(new Step("s001", "wait", pause("soon")));
        assertEquals(Status.ERROR, r.steps.get(1).status);
        assertTrue(r.steps.get(1).error, r.steps.get(1).error.contains("soon"));
    }

    /** The EDT blocks inside the snapshot: the player gives HANG and does not wait without a limit. */
    @Test(timeout = 60_000)
    public void aSnapshotThatDoesNotEndGivesHang() throws Exception {
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                JLabel l = new JLabel("x") {
                    @Override
                    public String getText() {
                        for (StackTraceElement e : new Throwable().getStackTrace()) {
                            if (!e.getClassName().equals(SnapshotTaker.class.getName())) continue;
                            try {
                                release.await(30, TimeUnit.SECONDS);
                            } catch (InterruptedException ignored) {
                                Thread.currentThread().interrupt();
                            }
                            break;
                        }
                        return super.getText();
                    }
                };
                panel.add(l);
                panel.validate();
            }
        });
        long limit = Player.snapshotLimitMs;
        Player.snapshotLimitMs = 500;
        try {
            Scenario sc = scenario(new Step("s001", "wait", pause("1")));
            sc.stepTimeoutMs = 3000;
            RunResult r = play(sc, null);
            assertEquals(Status.HANG, r.status);
            RunResult.StepResult last = r.steps.get(r.steps.size() - 1);
            assertTrue(last.error, last.error.contains("the snapshot did not complete within 3000 ms"));
            assertNotNull(last.threadDump);
        } finally {
            Player.snapshotLimitMs = limit;
            release.countDown();
        }
        assertTrue(Quiescence.edtResponds(10_000));
    }

    private void button(final String name, final ActionListener l) throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                JButton b = new JButton(name);
                b.setName(name);
                b.addActionListener(l);
                panel.add(b);
                panel.validate();
            }
        });
    }

    private static Action pause(String ms) {
        Action a = new Action();
        a.type = Action.Type.WAIT;
        a.value = ms;
        return a;
    }

    private static Locator loc(String name) {
        Locator l = new Locator();
        l.name = name;
        return l;
    }

    private static Scenario scenario(Step... steps) {
        Scenario sc = new Scenario();
        sc.name = "action";
        sc.quietMs = 100;
        sc.stepTimeoutMs = 5000;
        sc.startupTimeoutMs = 10_000;
        Collections.addAll(sc.steps, steps);
        return sc;
    }

    private AgentConfig config() throws Exception {
        AgentConfig cfg = new AgentConfig();
        cfg.out = tmp.newFolder().toPath();
        cfg.exitWhenDone = false;
        cfg.screenshots = false;
        return cfg;
    }

    private RunResult play(Step... steps) throws Exception {
        return play(scenario(steps), null);
    }

    private RunResult play(Scenario sc, AgentConfig given) throws Exception {
        AgentConfig cfg = given != null ? given : config();
        Observations obs = new Observations(cfg);
        obs.install(cfg);
        EdtWatchdog watchdog = new EdtWatchdog(5000);
        try {
            Player p = new Player(cfg, sc, Collections.<String, Snapshot>emptyMap(), obs, watchdog);
            p.begin(Player.First.STARTUP);
            p.play(Player.First.STARTUP, Long.MIN_VALUE);
            return Json.read(cfg.out.resolve("run-result.json"), RunResult.class);
        } finally {
            watchdog.shutdown();
            obs.stop();
            obs.uninstall();
        }
    }
}
