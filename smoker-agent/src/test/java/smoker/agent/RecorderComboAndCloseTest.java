package smoker.agent;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import smoker.core.model.Action;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.ComboPopup;
import javax.swing.text.JTextComponent;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * F-32: the recorder records a pick in a combo box as SELECT on the combo box, and typed text of an editable combo box as
 * SET_TEXT on the combo box. F-33: it records the close of a window. A pick in the list gives no MOUSE_CLICKED: the popup
 * closes at the release. Real Swing components get synthetic events. Skipped without a display (Linux: use xvfb-run).
 */
public class RecorderComboAndCloseTest {

    private JFrame frame;
    private JFrame second;
    private JDialog dialog;
    private JComboBox<String> plain;
    private JComboBox<String> editable;
    private JComboBox<String> numbers;
    private JButton closer;
    private JTextField dialogField;
    private KeyboardFocusManager previousFocusManager;
    private Recorder recorder;

    private static AgentConfig recordConfig() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", "target/recorder-combo-test.json");
        m.put("screenshots", "off");
        return AgentConfig.fromMap(m, "test");
    }

    @Before
    public void showFrame() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                plain = new JComboBox<String>(new String[] {"en", "tr", "de"});
                plain.setName("t.plain");
                editable = new JComboBox<String>(new String[] {"alpha", "beta", "gamma"});
                editable.setName("t.editable");
                editable.setEditable(true);
                numbers = new JComboBox<String>(new String[] {"5", "0", "1"});
                numbers.setName("t.numbers");
                frame = new JFrame("ComboTest");
                JPanel p = new JPanel();
                p.add(plain);
                p.add(editable);
                p.add(numbers);
                frame.getContentPane().add(p);
                frame.pack();
                frame.setVisible(true);
                second = new JFrame("ComboTest second");
                second.setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
                second.pack();
                second.setVisible(true);
                dialog = new JDialog(frame, "ComboTest dialog", false);
                dialog.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);
                closer = new JButton("Close");
                closer.setName("t.closer");
                closer.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
                    }
                });
                dialogField = new JTextField("x", 8);
                dialogField.setName("t.dialogField");
                JPanel d = new JPanel();
                d.add(dialogField);
                d.add(closer);
                dialog.getContentPane().add(d);
                dialog.pack();
                dialog.setVisible(true);
            }
        });
        previousFocusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        KeyboardFocusManager.setCurrentKeyboardFocusManager(new DirectFocus());
        recorder = new Recorder(recordConfig(), new Scenario(), new HashMap<String, Snapshot>());
        recorder.start();
    }

    @After
    public void disposeFrame() throws Exception {
        if (recorder != null) recorder.close();
        if (recorder != null) recorder.pause();
        if (previousFocusManager != null) KeyboardFocusManager.setCurrentKeyboardFocusManager(previousFocusManager);
        if (frame == null) return;
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                dialog.dispose();
                second.dispose();
                frame.dispose();
            }
        });
    }

    @Test
    public void pickInTheListRecordsSelectOnly() throws Exception {
        pick(plain, 2);
        one(Action.Type.SELECT, "t.plain", "de");
    }

    @Test
    public void pickInAnEditableComboRecordsSelectOnly() throws Exception {
        JTextComponent field = editor();
        dispatch(new FocusEvent(field, FocusEvent.FOCUS_GAINED));
        pick(editable, 1);
        dispatch(new FocusEvent(field, FocusEvent.FOCUS_LOST));
        one(Action.Type.SELECT, "t.editable", "beta");
    }

    @Test
    public void openAndCloseOfThePopupRecordsNothing() throws Exception {
        mouse(arrow(plain), 3, 3);
        mouse(arrow(plain), 3, 3);
        assertEquals(describe(steps()), 0, steps().size());
    }

    @Test
    public void typedTextRecordsOnTheComboAndReplays() throws Exception {
        JTextComponent field = editor();
        dispatch(new FocusEvent(field, FocusEvent.FOCUS_GAINED));
        setText(field, "new model");
        dispatch(new FocusEvent(field, FocusEvent.FOCUS_LOST));
        one(Action.Type.SET_TEXT, "t.editable", "new model");
        setSelected(editable, "alpha");
        replay(steps().get(0).action);
        assertEquals("new model", selected(editable));
    }

    @Test
    public void typedThenPickGivesBothSteps() throws Exception {
        JTextComponent field = editor();
        dispatch(new FocusEvent(field, FocusEvent.FOCUS_GAINED));
        setText(field, "ga");
        pick(editable, 2);
        assertEquals(describe(steps()), 2, steps().size());
        assertEquals(Action.Type.SET_TEXT, steps().get(0).action.type);
        assertEquals("ga", steps().get(0).action.value);
        assertEquals(Action.Type.SELECT, steps().get(1).action.type);
        assertEquals("gamma", steps().get(1).action.value);
    }

    @Test
    public void selectOfATextThatLooksLikeAnIndexTakesTheItem() throws Exception {
        pick(numbers, 2);
        one(Action.Type.SELECT, "t.numbers", "1");
        setSelected(numbers, "5");
        replay(steps().get(0).action);
        assertEquals("1", selected(numbers));
    }

    @Test
    public void selectOfATextNotInTheListReplaysOnAnEditableCombo() throws Exception {
        pick(editable, 1);
        Action a = steps().get(0).action;
        a.value = "not in the list";
        replay(a);
        assertEquals("not in the list", selected(editable));
    }

    @Test
    public void closeOfADialogRecordsCloseWindowAndReplays() throws Exception {
        close(dialog);
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals(Action.Type.CLOSE_WINDOW, steps.get(0).action.type);
        assertEquals(Locators.keyOf(dialog), steps.get(0).action.locator.windowTitle);
        show(dialog);
        replay(steps.get(0).action);
        assertFalse("the replay closes the dialog", dialog.isShowing());
    }

    @Test
    public void textBeforeTheCloseComesFirst() throws Exception {
        dispatch(new FocusEvent(dialogField, FocusEvent.FOCUS_GAINED));
        setText(dialogField, "typed");
        close(dialog);
        assertEquals(describe(steps()), 2, steps().size());
        assertEquals(Action.Type.SET_TEXT, steps().get(0).action.type);
        assertEquals(Action.Type.CLOSE_WINDOW, steps().get(1).action.type);
    }

    /** The application closes its window in the action of a button: the CLICK does it again in the replay. */
    @Test
    public void closeByTheApplicationGivesNoStep() throws Exception {
        mouse(closer, 5, 5);
        assertFalse(dialog.isShowing());
        one(Action.Type.CLICK, "t.closer", null);
    }

    /** The application closes its window in a later EDT task, as after a background job. */
    @Test
    public void closeByTheApplicationInALaterTaskGivesNoStep() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
            }
        });
        assertFalse(dialog.isShowing());
        assertEquals(describe(steps()), 0, steps().size());
    }

    @Test
    public void closeOfAFrameRecordsOnlyWhileAnotherFrameShows() throws Exception {
        close(second);
        assertEquals(describe(steps()), 1, steps().size());
        assertEquals(Action.Type.CLOSE_WINDOW, steps().get(0).action.type);
        close(frame);   // the last frame: the end of the application is not a step
        assertEquals(describe(steps()), 1, steps().size());
    }

    private void one(Action.Type type, String name, String value) throws Exception {
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals(type, steps.get(0).action.type);
        assertEquals(name, steps.get(0).action.locator.name);
        assertEquals(value, steps.get(0).action.value);
    }

    /** Opens the popup with the arrow, then press and release in the list: no MOUSE_CLICKED, as in a real pick. */
    private void pick(final JComboBox<String> cb, final int index) throws Exception {
        mouse(arrow(cb), 3, 3);
        final JList<?> list = Quiescence.onEdt(new Callable<JList<?>>() {
            public JList<?> call() {
                if (!cb.isPopupVisible()) cb.setPopupVisible(true);
                return ((ComboPopup) cb.getUI().getAccessibleChild(cb, 0)).getList();
            }
        });
        assertTrue("the list shows", list.isShowing());
        Rectangle r = Quiescence.onEdt(new Callable<Rectangle>() {
            public Rectangle call() {
                list.setSelectedIndex(index);   // the hover of a real mouse
                return list.getCellBounds(index, index);
            }
        });
        int x = r.x + 4, y = r.y + r.height / 2;
        dispatch(event(list, MouseEvent.MOUSE_PRESSED, x, y));
        dispatch(event(list, MouseEvent.MOUSE_RELEASED, x, y));
        flush();
        assertEquals("the pick of the test", cb.getItemAt(index), selected(cb));
    }

    private static MouseEvent event(Component c, int id, int x, int y) {
        int mods = id == MouseEvent.MOUSE_PRESSED ? MouseEvent.BUTTON1_DOWN_MASK : 0;
        return new MouseEvent(c, id, System.currentTimeMillis(), mods, x, y, 1, false, MouseEvent.BUTTON1);
    }

    private void mouse(Component c, int x, int y) throws Exception {
        dispatch(event(c, MouseEvent.MOUSE_PRESSED, x, y));
        dispatch(event(c, MouseEvent.MOUSE_RELEASED, x, y));
        dispatch(event(c, MouseEvent.MOUSE_CLICKED, x, y));
        flush();
    }

    private static Component arrow(final JComboBox<?> cb) throws Exception {
        return Quiescence.onEdt(new Callable<Component>() {
            public Component call() {
                for (Component c : cb.getComponents()) if (c instanceof AbstractButton) return c;
                return cb;
            }
        });
    }

    private JTextComponent editor() throws Exception {
        return Quiescence.onEdt(new Callable<JTextComponent>() {
            public JTextComponent call() {
                return (JTextComponent) editable.getEditor().getEditorComponent();
            }
        });
    }

    private static Object selected(final JComboBox<?> cb) throws Exception {
        return Quiescence.onEdt(new Callable<Object>() {
            public Object call() {
                return cb.getSelectedItem();
            }
        });
    }

    private static void setSelected(final JComboBox<?> cb, final String v) throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                cb.setSelectedItem(v);
            }
        });
    }

    private static void show(final JDialog d) throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                d.setVisible(true);
            }
        });
    }

    /** The close button of the window: AWT posts the event to the queue. */
    private static void close(java.awt.Window w) throws Exception {
        java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new WindowEvent(w, WindowEvent.WINDOW_CLOSING));
        flush();
    }

    private void replay(final Action a) throws Exception {
        recorder.pause();
        Quiescence.onEdt(new Callable<Object>() {
            public Object call() throws Exception {
                ActionExecutor.execute(a);
                return null;
            }
        });
        flush();
    }

    private void setText(final JTextComponent c, final String t) throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                c.setText(t);
            }
        });
    }

    private static void flush() throws Exception {
        for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {}
        });
    }

    private static void dispatch(final AWTEvent e) throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                ((Component) e.getSource()).dispatchEvent(e);
            }
        });
    }

    private List<Step> steps() throws Exception {
        flush();
        return recorder.scenario().steps;
    }

    private static String describe(List<Step> steps) {
        List<String> out = new ArrayList<String>();
        for (Step s : steps) out.add(s.id + " " + s.action);
        return out.toString();
    }

    /** Gives focus and key events of the test frame to the component, with no check of the focused window. */
    private final class DirectFocus extends DefaultKeyboardFocusManager {
        @Override
        public boolean dispatchEvent(AWTEvent e) {
            boolean ours = e.getSource() instanceof Component && SwingUtilities.getWindowAncestor((Component) e.getSource()) == frame;
            if (ours && (e instanceof FocusEvent)) return false;
            return super.dispatchEvent(e);
        }
    }
}
