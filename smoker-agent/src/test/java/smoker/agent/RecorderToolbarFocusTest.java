package smoker.agent;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import smoker.core.model.Action;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * The recorder toolbar must not take the focus from the application: a popup of the application can close when its
 * window loses the focus. Uses java.awt.Robot: a synthetic event does not activate a window. Needs a Windows desktop.
 */
public class RecorderToolbarFocusTest {

    private JFrame frame;
    private JTextField field;
    private Recorder recorder;
    private RecorderToolbar toolbar;

    @Before
    public void showFrame() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        // The smoke tests run on Windows only; the focus rules and the Robot permission differ on other platforms.
        Assume.assumeTrue("Windows only", System.getProperty("os.name", "").startsWith("Windows"));
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame = new JFrame("Focus");
                field = new JTextField("text", 20);
                field.setName("t.field");
                frame.getContentPane().add(field);
                frame.pack();
                frame.setLocation(100, 500);   // below the toolbar (20,20, height 300)
                frame.setVisible(true);
            }
        });
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", "target/recorder-toolbar-focus-test.json");
        m.put("screenshots", "off");
        recorder = new Recorder(AgentConfig.fromMap(m, "test"), new Scenario(), new HashMap<String, Snapshot>());
        Robot r = new Robot();
        Thread.sleep(500);
        click(r, field);   // a real click activates the window
        assertEquals("precondition: the application has the focus", "t.field", focusOwner());
    }

    @After
    public void dispose() throws Exception {
        if (recorder != null) recorder.close();
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                if (toolbar != null) toolbar.dispose();
                if (frame != null) frame.dispose();
            }
        });
    }

    @Test
    public void showingTheToolbarKeepsTheFocusInTheApplication() throws Exception {
        showToolbar();
        assertEquals("t.field", focusOwner());
    }

    @Test
    public void clickOnTheToolbarKeepsTheFocusInTheApplication() throws Exception {
        showToolbar();
        Robot r = new Robot();
        click(r, field);
        assertEquals("precondition: the application has the focus", "t.field", focusOwner());
        click(r, toolbar.recordToggle());
        assertEquals("the click reached the toolbar", true, onEdt(new Callable<Boolean>() {
            public Boolean call() {
                return recorder.isRecording();
            }
        }));
        assertEquals("t.field", focusOwner());
    }

    /** The field keeps the focus, so it gives no FOCUS_GAINED at Record and no FOCUS_LOST at Pause. */
    @Test
    public void textTypedBetweenRecordAndPauseIsRecorded() throws Exception {
        showToolbar();
        Robot r = new Robot();
        click(r, field);
        click(r, toolbar.recordToggle());
        key(r, KeyEvent.VK_END);
        key(r, KeyEvent.VK_1);
        click(r, toolbar.recordToggle());
        assertEquals("text1", field.getText());
        assertFalse(recorder.isRecording());
        List<Step> steps = recorder.scenario().steps;
        assertEquals(steps.size() + " steps", 1, steps.size());
        assertEquals(Action.Type.SET_TEXT, steps.get(0).action.type);
        assertEquals("t.field", steps.get(0).action.locator.name);
        assertEquals("text1", steps.get(0).action.value);
    }

    /** Text typed while the recorder is paused is not a step. */
    @Test
    public void textTypedWhilePausedIsNotRecorded() throws Exception {
        showToolbar();
        Robot r = new Robot();
        click(r, field);
        key(r, KeyEvent.VK_END);
        key(r, KeyEvent.VK_1);
        click(r, toolbar.recordToggle());
        click(r, toolbar.recordToggle());
        assertEquals("text1", field.getText());
        assertEquals(0, recorder.scenario().steps.size());
    }

    @Test
    public void aDialogOfTheToolbarTakesTheKeyboardAndGivesItBack() throws Exception {
        final Step s = onEdt(new Callable<Step>() {
            public Step call() {
                return recorder.addForTest(Action.click(Locators.resolve(field)));
            }
        });
        showToolbar();
        onEdt(new Callable<Void>() {
            public Void call() {
                toolbar.selectStep(0);
                return null;
            }
        });
        Robot r = new Robot();
        click(r, field);
        click(r, button("smoker.toolbar.group"));
        String owner = focusOwner();
        assertTrue(owner, owner.endsWith("TextField window=smoker.group"));
        key(r, KeyEvent.VK_1);
        key(r, KeyEvent.VK_ENTER);
        Thread.sleep(500);
        assertEquals("1", s.group);
        assertEquals("t.field", focusOwner());
    }

    @Test
    public void escapeCancelsTheSelectModeAndDoesNotReachTheApplication() throws Exception {
        final AtomicInteger reached = new AtomicInteger();
        onEdt(new Callable<Void>() {
            public Void call() {
                frame.getRootPane().registerKeyboardAction(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        reached.incrementAndGet();
                    }
                }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
                return null;
            }
        });
        showToolbar();
        Robot r = new Robot();
        click(r, field);
        click(r, toolbar.recordToggle());
        onEdt(new Callable<Void>() {
            public Void call() {
                toolbar.waitForPicker().toggle();
                return null;
            }
        });
        key(r, KeyEvent.VK_ESCAPE);
        assertFalse("select mode is off", toolbar.waitForPicker().selectModeOn());
        assertEquals("ESC did not reach the application", 0, reached.get());
        assertEquals("ESC is no step", 0, recorder.scenario().steps.size());
        key(r, KeyEvent.VK_ESCAPE);
        assertEquals("the next ESC reaches the application", 1, reached.get());
    }

    /** A window that takes no focus must still move with its title bar. */
    @Test
    public void theTitleBarStillMovesTheToolbar() throws Exception {
        showToolbar();
        Point before = toolbar.getLocationOnScreen();
        Robot r = new Robot();
        int x = before.x + 400, y = before.y + 12;
        r.mouseMove(x, y);
        r.delay(100);
        r.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        for (int i = 1; i <= 10; i++) {
            r.mouseMove(x + i * 5, y + i * 4);
            r.delay(30);
        }
        r.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        Thread.sleep(700);
        Point after = toolbar.getLocationOnScreen();
        assertNotEquals("the toolbar moved", before, after);
        assertEquals("t.field", focusOwner());
    }

    private Component button(String name) throws Exception {
        for (Component c : Locators.allComponents(toolbar)) if (name.equals(c.getName())) return c;
        throw new AssertionError(name + " not found");
    }

    private static void key(Robot r, int code) throws Exception {
        r.keyPress(code);
        r.delay(30);
        r.keyRelease(code);
        Thread.sleep(400);
    }

    private void showToolbar() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                toolbar = new RecorderToolbar(recorder);
                toolbar.setVisible(true);
            }
        });
        Thread.sleep(1000);
    }

    private static void click(Robot r, final Component c) throws Exception {
        Point p = onEdt(new Callable<Point>() {
            public Point call() {
                Point q = c.getLocationOnScreen();
                q.translate(c.getWidth() / 2, c.getHeight() / 2);
                return q;
            }
        });
        r.mouseMove(p.x, p.y);
        r.delay(100);
        r.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        r.delay(50);
        r.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        Thread.sleep(700);
    }

    /** The name of the focus owner, else of the active window, for a readable failure. */
    private static String focusOwner() throws Exception {
        return onEdt(new Callable<String>() {
            public String call() {
                KeyboardFocusManager k = KeyboardFocusManager.getCurrentKeyboardFocusManager();
                Component c = k.getFocusOwner();
                Window w = k.getActiveWindow();
                if (c != null && "t.field".equals(c.getName())) return c.getName();
                return "owner=" + (c == null ? null : c.getClass().getSimpleName())
                        + " window=" + (w == null ? null : w.getName());
            }
        });
    }

    private static <T> T onEdt(Callable<T> c) throws Exception {
        return Quiescence.onEdt(c);
    }
}
