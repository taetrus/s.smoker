package smoker.agent;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;

import javax.swing.JFrame;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;

/**
 * The recorder toolbar must not take the focus from the application: a popup of the application can close when its
 * window loses the focus. Uses java.awt.Robot: a synthetic event does not activate a window. Needs a desktop.
 */
public class RecorderToolbarFocusTest {

    private JFrame frame;
    private JTextField field;
    private Recorder recorder;
    private RecorderToolbar toolbar;

    @Before
    public void showFrame() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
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
