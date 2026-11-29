package smoker.agent;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import smoker.core.model.Action;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.RowSorter;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** A click on a table header: the replay must click the same column as the user. Needs a display. */
public class RecorderHeaderTest {

    private JFrame frame;
    private JTable table;
    private Recorder recorder;

    @Before
    public void showFrame() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame = new JFrame("Header");
                table = new JTable(new DefaultTableModel(new Object[][] {{"b", "1", "x"}, {"a", "2", "y"}},
                        new Object[] {"Name", "Qty", "Status"}));
                table.setName("t.table");
                table.setAutoCreateRowSorter(true);
                frame.getContentPane().add(new JScrollPane(table));
                frame.setSize(600, 200);
                frame.setVisible(true);
            }
        });
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", "target/recorder-header-test.json");
        m.put("screenshots", "off");
        recorder = new Recorder(AgentConfig.fromMap(m, "test"), new Scenario(), new HashMap<String, Snapshot>());
        recorder.start();
    }

    @After
    public void dispose() throws Exception {
        if (recorder != null) {
            recorder.pause();
            recorder.close();
        }
        if (frame == null) return;
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame.dispose();
            }
        });
    }

    @Test
    public void replaySortsTheClickedFirstColumn() throws Exception {
        replaySorts(0);
    }

    @Test
    public void replaySortsTheClickedMiddleColumn() throws Exception {
        replaySorts(1);
    }

    @Test
    public void replaySortsTheClickedLastColumn() throws Exception {
        replaySorts(2);
    }

    @Test
    public void theStepNamesTheTableAndTheColumn() throws Exception {
        clickHeader(2);
        Action a = only();
        assertEquals("t.table", a.locator.name);
        assertEquals("Status", a.column);
        assertNull(a.row);
        assertNull(a.button);
        assertEquals("CLICK #t.table [header Status]", a.toString());
    }

    @Test
    public void rightClickOnAHeaderRecordsTheColumn() throws Exception {
        mouse(0, MouseEvent.BUTTON3, 1, MouseEvent.MOUSE_PRESSED);
        Action a = only();
        assertEquals("Name", a.column);
        assertEquals(Integer.valueOf(3), a.button);
    }

    @Test
    public void doubleClickOnAHeaderIsOneStep() throws Exception {
        clickHeader(2);
        mouse(2, MouseEvent.BUTTON1, 2, MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED);
        Action a = only();
        assertEquals("Status", a.column);
        assertEquals(Integer.valueOf(2), a.count);
    }

    @Test
    public void aFastClickOnAnotherHeaderIsASecondStep() throws Exception {
        clickHeader(0);
        mouse(1, MouseEvent.BUTTON1, 2, MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED);
        assertEquals(describe(recorder.scenario().steps), 2, recorder.scenario().steps.size());
        assertEquals("Name", recorder.scenario().steps.get(0).action.column);
        assertNull(recorder.scenario().steps.get(0).action.count);
    }

    @Test
    public void replayFindsTheColumnAfterAReorder() throws Exception {
        clickHeader(2);
        final Action a = only();
        recorder.pause();
        onEdt(new Callable<Void>() {
            public Void call() throws Exception {
                table.getRowSorter().setSortKeys(null);
                table.moveColumn(2, 0);
                ActionExecutor.execute(a);
                return null;
            }
        });
        assertEquals(2, sortedColumn());   // the model column
    }

    @Test
    public void replayWithoutAHeaderGivesAnError() throws Exception {
        clickHeader(2);
        final Action a = only();
        recorder.pause();
        try {
            onEdt(new Callable<Void>() {
                public Void call() throws Exception {
                    table.setTableHeader(null);
                    ActionExecutor.execute(a);
                    return null;
                }
            });
            fail("no error");
        } catch (Exception e) {
            assertTrue(String.valueOf(e), String.valueOf(e).contains("the table has no header")
                    || String.valueOf(e.getCause()).contains("the table has no header"));
        }
    }

    private Action only() {
        List<Step> steps = recorder.scenario().steps;
        assertEquals(describe(steps), 1, steps.size());
        return steps.get(0).action;
    }

    private void replaySorts(final int column) throws Exception {
        clickHeader(column);
        assertEquals("precondition: the click sorts", column, sortedColumn());
        recorder.pause();
        final List<Step> steps = new ArrayList<Step>(recorder.scenario().steps);
        assertEquals("steps " + describe(steps), 1, steps.size());
        onEdt(new Callable<Void>() {
            public Void call() throws Exception {
                table.getRowSorter().setSortKeys(null);
                ActionExecutor.execute(steps.get(0).action);
                return null;
            }
        });
        assertEquals("replay of " + describe(steps), column, sortedColumn());
    }

    private static String describe(List<Step> steps) {
        StringBuilder sb = new StringBuilder();
        for (Step s : steps) sb.append('{').append(s.action).append('}');
        return sb.toString();
    }

    private int sortedColumn() throws Exception {
        return onEdt(new Callable<Integer>() {
            public Integer call() {
                List<? extends RowSorter.SortKey> k = table.getRowSorter().getSortKeys();
                return k.isEmpty() ? -1 : k.get(0).getColumn();
            }
        });
    }

    private void clickHeader(int column) throws Exception {
        mouse(column, MouseEvent.BUTTON1, 1, MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED);
    }

    private void mouse(int column, final int button, final int count, int... ids) throws Exception {
        final JTableHeader h = table.getTableHeader();
        final int c = column;
        final Rectangle r = onEdt(new Callable<Rectangle>() {
            public Rectangle call() {
                return h.getHeaderRect(c);
            }
        });
        for (final int id : ids) {
            SwingUtilities.invokeAndWait(new Runnable() {
                public void run() {
                    h.dispatchEvent(new MouseEvent(h, id, System.currentTimeMillis(),
                            id != MouseEvent.MOUSE_PRESSED ? 0
                                    : button == MouseEvent.BUTTON3 ? InputEvent.BUTTON3_DOWN_MASK : InputEvent.BUTTON1_DOWN_MASK,
                            r.x + r.width / 2, r.y + r.height / 2, count, false, button));
                }
            });
        }
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
            }
        });
    }

    private static <T> T onEdt(Callable<T> c) throws Exception {
        return Quiescence.onEdt(c);
    }
}
