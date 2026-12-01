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
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** F-34: the replay does not act on a window that a modal dialog blocks: no user can do it. Needs a display. */
public class ModalGuardTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private JFrame frame;
    private JTextField field;
    private final List<Window> windows = new ArrayList<Window>();
    private int saves;

    @Before
    public void show() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame = new JFrame("ModalGuardTest main");
                field = new JTextField("old", 10);
                field.setName("g.field");
                JButton save = new JButton("Save");
                save.setName("g.save");
                save.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        saves++;
                    }
                });
                JPanel p = new JPanel();
                p.add(field);
                p.add(save);
                frame.getContentPane().add(p);
                frame.pack();
                frame.setVisible(true);
                windows.add(frame);
            }
        });
    }

    @After
    public void dispose() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                for (int i = windows.size() - 1; i >= 0; i--) windows.get(i).dispose();
            }
        });
    }

    @Test
    public void actionsBehindAModalDialogGiveAnErrorAndDoNothing() throws Exception {
        dialog("Settings", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.ok");
        Locator l = loc("g.field");
        Action key = Action.key("ENTER", 0);
        key.locator = l;
        assertBlocked(Action.click(loc("g.save")), "Settings");
        assertBlocked(Action.setText(l, "new"), "Settings");
        assertBlocked(key, "Settings");
        assertBlocked(close("ModalGuardTest main"), "Settings");
        assertEquals(0, saves);
        assertEquals("old", field.getText());
        assertTrue(frame.isShowing());
    }

    @Test
    public void theDialogItselfAndItsOwnWindowsAreAllowed() throws Exception {
        JDialog d = dialog("Settings", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.ok");
        dialog("Help", d, Dialog.ModalityType.MODELESS, "g.help");
        assertAllowed(Action.click(loc("g.ok")));
        assertAllowed(Action.click(loc("g.help")));
        assertAllowed(close("Settings"));
        assertFalse(d.isShowing());
        assertAllowed(Action.click(loc("g.save")));
        assertEquals(1, saves);
    }

    @Test
    public void aComboBoxOfTheDialogIsAllowed() throws Exception {
        dialog("Settings", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.ok");
        Action a = new Action();
        a.type = Action.Type.SELECT;
        a.locator = loc("g.ok.combo");
        a.value = "two";
        assertAllowed(a);
    }

    @Test
    public void aDialogWithoutAnOwnerBlocksAlso() throws Exception {
        dialog("Alone", null, Dialog.ModalityType.APPLICATION_MODAL, "g.ok");
        assertBlocked(Action.click(loc("g.save")), "Alone");
        assertAllowed(Action.click(loc("g.ok")));
    }

    /** An error box and Settings belong to the same frame: the box is the later one, and both must not block each other. */
    @Test
    public void theLaterOfTwoModalDialogsOfOneFrameIsAllowed() throws Exception {
        dialog("Settings", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.first");
        dialog("Error", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.second");
        assertAllowed(Action.click(loc("g.second")));
        assertBlocked(Action.click(loc("g.save")), null);
    }

    @Test
    public void aModalDialogOfADialogBlocksTheFirstDialog() throws Exception {
        JDialog d = dialog("Settings", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.first");
        dialog("Confirm", d, Dialog.ModalityType.APPLICATION_MODAL, "g.second");
        assertBlocked(Action.click(loc("g.first")), "Confirm");
        assertAllowed(Action.click(loc("g.second")));
    }

    @Test
    public void aModelessDialogAndAHiddenModalDialogDoNotBlock() throws Exception {
        dialog("Find", frame, Dialog.ModalityType.MODELESS, "g.find");
        JDialog d = dialog("Settings", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.ok");
        hide(d);
        assertAllowed(Action.click(loc("g.save")));
    }

    @Test
    public void aDocumentModalDialogBlocksItsDocumentOnly() throws Exception {
        JFrame other = frame("ModalGuardTest other", null, "g.other");
        dialog("Doc", other, Dialog.ModalityType.DOCUMENT_MODAL, "g.ok");
        assertAllowed(Action.click(loc("g.save")));
        assertBlocked(Action.click(loc("g.other")), "Doc");
    }

    @Test
    public void anExcludedWindowIsAllowed() throws Exception {
        frame("ModalGuardTest free", Dialog.ModalExclusionType.APPLICATION_EXCLUDE, "g.free");
        dialog("Settings", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.ok");
        assertAllowed(Action.click(loc("g.free")));
    }

    @Test
    public void aDialogOfTheToolDoesNotBlock() throws Exception {
        final JDialog d = dialog("Tool", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.ok");
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                d.setName(SnapshotTaker.SMOKER_WINDOW_PREFIX + "test");
            }
        });
        assertAllowed(Action.click(loc("g.save")));
    }

    @Test
    public void waitIsNotChanged() throws Exception {
        dialog("Settings", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.ok");
        Action a = new Action();
        a.type = Action.Type.WAIT;
        a.value = "1";
        assertAllowed(a);
    }

    /** The player: the step that opens the dialog passes the guard, the next step gives ERROR, the last does not run. */
    @Test
    public void thePlayerStopsAtTheBlockedStep() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                JButton open = new JButton("Open");
                open.setName("g.open");
                open.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        make("Settings", frame, Dialog.ModalityType.APPLICATION_MODAL, "g.ok").setVisible(true);
                    }
                });
                frame.getContentPane().add(open, java.awt.BorderLayout.SOUTH);
                frame.pack();
            }
        });
        Scenario sc = new Scenario();
        sc.name = "guard";
        sc.quietMs = 100;
        sc.stepTimeoutMs = 5000;
        sc.startupTimeoutMs = 10000;
        sc.steps.add(new Step("s001", "open", Action.click(loc("g.open"))));
        sc.steps.add(new Step("s002", "save", Action.click(loc("g.save"))));
        sc.steps.add(new Step("s003", "type", Action.setText(loc("g.field"), "new")));
        AgentConfig cfg = new AgentConfig();
        cfg.out = tmp.newFolder("out").toPath();
        cfg.exitWhenDone = false;
        cfg.screenshots = false;
        EdtWatchdog watchdog = new EdtWatchdog(5000);
        RunResult r;
        try {
            Player p = new Player(cfg, sc, Collections.<String, Snapshot>emptyMap(), new Observations(cfg), watchdog);
            p.begin(Player.First.STARTUP);
            p.play(Player.First.STARTUP, Long.MIN_VALUE);
            r = Json.read(cfg.out.resolve("run-result.json"), RunResult.class);
        } finally {
            watchdog.shutdown();
        }
        assertEquals(Status.ERROR, r.status);
        assertEquals("startup, s001, s002", 3, r.steps.size());
        assertEquals(Status.NO_GOLDEN, r.steps.get(1).status);
        assertEquals(Status.ERROR, r.steps.get(2).status);
        assertTrue(r.steps.get(2).error, r.steps.get(2).error.contains("blocked by the dialog \"Settings\""));
        assertEquals(0, saves);
        assertEquals("old", field.getText());
    }

    private void assertBlocked(Action a, String title) throws Exception {
        Throwable t = run(a);
        assertNotNull(a + " must be blocked", t);
        String want = "blocked by the dialog \"" + (title == null ? "" : title + "\"");
        assertTrue(String.valueOf(t), String.valueOf(t.getMessage()).contains(want));
    }

    private void assertAllowed(Action a) throws Exception {
        Throwable t = run(a);
        assertEquals(a + " must be allowed", null, t);
    }

    private Throwable run(final Action a) throws Exception {
        return Quiescence.onEdt(new Callable<Throwable>() {
            public Throwable call() {
                try {
                    ActionExecutor.execute(a);
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }
        });
    }

    private static Locator loc(String name) {
        Locator l = new Locator();
        l.name = name;
        return l;
    }

    private static Action close(String title) {
        Action a = new Action();
        a.type = Action.Type.CLOSE_WINDOW;
        a.locator = new Locator();
        a.locator.windowTitle = title;
        return a;
    }

    private JDialog make(String title, Window owner, Dialog.ModalityType type, String button) {
        JDialog d = new JDialog(owner, title, type);
        d.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);
        JButton b = new JButton(button);
        b.setName(button);
        JComboBox<String> cb = new JComboBox<String>(new String[] {"one", "two"});
        cb.setName(button + ".combo");
        JPanel p = new JPanel();
        p.add(b);
        p.add(cb);
        d.getContentPane().add(p);
        d.pack();
        windows.add(d);
        return d;
    }

    /** setVisible of a modal dialog returns only when it closes: not on the test thread. */
    private JDialog dialog(final String title, final Window owner, final Dialog.ModalityType type, final String button)
            throws Exception {
        final JDialog d = Quiescence.onEdt(new Callable<JDialog>() {
            public JDialog call() {
                return make(title, owner, type, button);
            }
        });
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                d.setVisible(true);
            }
        });
        long end = System.currentTimeMillis() + 5000;
        while (!d.isShowing() && System.currentTimeMillis() < end) Thread.sleep(20);
        assertTrue(Quiescence.edtResponds(5000));
        assertTrue("the dialog shows", d.isShowing());
        return d;
    }

    private JFrame frame(final String title, final Dialog.ModalExclusionType exclude, final String button) throws Exception {
        return Quiescence.onEdt(new Callable<JFrame>() {
            public JFrame call() {
                JFrame f = new JFrame(title);
                if (exclude != null) f.setModalExclusionType(exclude);
                JButton b = new JButton(button);
                b.setName(button);
                f.getContentPane().add(b);
                f.pack();
                f.setVisible(true);
                windows.add(f);
                return f;
            }
        });
    }

    private static void hide(final JDialog d) throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                d.setVisible(false);
            }
        });
    }
}
