package smoker.agent;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import smoker.core.model.Action;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * WP-06 spec 6, 6.1, 6.2, 6.3: the recorder with tree selection, the double-click and the right-click.
 * Real Swing components get synthetic mouse events. Skipped without a display (Linux: use xvfb-run).
 */
public class RecorderPlaceTest {

    private JFrame frame;
    private JTree tree;
    private TreePath src;
    private TreePath main;
    private JTable table;
    private JList<String> list;
    private JPanel panel;
    private JButton button;
    private JPopupMenu popup;
    private JMenuItem open;
    private Recorder recorder;

    private static AgentConfig recordConfig() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", "target/recorder-place-test.json");
        m.put("screenshots", "off");
        return AgentConfig.fromMap(m, "test");
    }

    @Before
    public void showFrame() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame = new JFrame("Places");
                DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
                DefaultMutableTreeNode s = new DefaultMutableTreeNode("src");
                DefaultMutableTreeNode m = new DefaultMutableTreeNode("Main.java");
                s.add(m);
                s.add(new DefaultMutableTreeNode("Util.java"));
                root.add(s);
                tree = new JTree(root);
                tree.setName("t.tree");
                src = new TreePath(new Object[] {root, s});
                main = src.pathByAddingChild(m);
                tree.expandPath(src);
                popup = new JPopupMenu();
                open = new JMenuItem("Open");
                open.setName("t.open");
                popup.add(open);
                tree.setComponentPopupMenu(popup);
                table = new JTable(new DefaultTableModel(new Object[][] {{"a", 1}, {"b", 2}, {"c", 3}},
                        new Object[] {"Name", "Qty"}) {
                    @Override
                    public boolean isCellEditable(int row, int column) {
                        return false;
                    }
                });
                table.setName("t.table");
                list = new JList<String>(new String[] {"one", "two", "three"});
                list.setName("t.list");
                panel = new JPanel();
                panel.setName("t.panel");
                panel.setPreferredSize(new Dimension(100, 40));
                button = new JButton("Button");
                button.setName("t.button");
                JPanel p = new JPanel(new GridLayout(0, 1));
                p.add(tree);
                p.add(table);
                p.add(list);
                p.add(panel);
                p.add(button);
                frame.getContentPane().add(p);
                frame.pack();
                frame.setVisible(true);
            }
        });
        recorder = new Recorder(recordConfig(), new Scenario(), new HashMap<String, Snapshot>());
        recorder.start();
    }

    @After
    public void disposeFrame() throws Exception {
        if (recorder != null) recorder.close();
        if (recorder != null) recorder.pause();
        if (frame == null) return;
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                MenuSelectionManager.defaultManager().clearSelectedPath();
                popup.setVisible(false);
                frame.dispose();
            }
        });
    }

    // ---- 6.1 tree selection -------------------------------------------------------------------

    @Test
    public void treeClickRecordsSelectWithThePath() throws Exception {
        clickAt(tree, center(pathBounds(main)), 1, 1);
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        Action a = steps.get(0).action;
        assertEquals(Action.Type.SELECT, a.type);
        assertEquals("t.tree", a.locator.name);
        assertEquals(Arrays.asList("Root", "src", "Main.java"), a.path);
        assertNull(a.value);
    }

    @Test
    public void treeClickOutsideARowRecordsNothing() throws Exception {
        Rectangle r = pathBounds(src);
        clickAt(tree, new Point(r.x - 8, r.y + r.height / 2), 1, 1);   // the expand handle of src
        assertEquals(describe(steps()), 0, steps().size());
    }

    // ---- 6.2 double-click ---------------------------------------------------------------------

    @Test
    public void doubleClickOnATreeNode() throws Exception {
        Point p = center(pathBounds(main));
        clickAt(tree, p, 1, 1);
        clickAt(tree, p, 1, 2);
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertEquals(Action.Type.SELECT, steps.get(0).action.type);
        assertEquals(Arrays.asList("Root", "src", "Main.java"), steps.get(0).action.path);
        Action a = steps.get(1).action;
        assertEquals(Action.Type.CLICK, a.type);
        assertEquals("t.tree", a.locator.name);
        assertEquals(Arrays.asList("Root", "src", "Main.java"), a.path);
        assertEquals(Integer.valueOf(2), a.count);
        assertNull(a.button);
    }

    @Test
    public void doubleClickOnATableRow() throws Exception {
        Point p = center(cellRect(1, 0));
        clickAt(table, p, 1, 1);
        clickAt(table, p, 1, 2);
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertEquals(Action.Type.SELECT, steps.get(0).action.type);
        assertEquals("1", steps.get(0).action.value);
        Action a = steps.get(1).action;
        assertEquals(Action.Type.CLICK, a.type);
        assertEquals("t.table", a.locator.name);
        assertEquals(Integer.valueOf(1), a.row);
        assertEquals("Name", a.column);
        assertEquals(Integer.valueOf(2), a.count);
    }

    @Test
    public void doubleClickOnAListRow() throws Exception {
        Point p = center(onEdt(new Callable<Rectangle>() {
            public Rectangle call() {
                return list.getCellBounds(2, 2);
            }
        }));
        clickAt(list, p, 1, 1);
        clickAt(list, p, 1, 2);
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertEquals(Action.Type.SELECT, steps.get(0).action.type);
        assertEquals("2", steps.get(0).action.value);
        Action a = steps.get(1).action;
        assertEquals(Action.Type.CLICK, a.type);
        assertEquals("t.list", a.locator.name);
        assertEquals(Integer.valueOf(2), a.row);
        assertNull(a.column);
        assertEquals(Integer.valueOf(2), a.count);
    }

    @Test
    public void shiftClickRecordsTheRangeWithTheLeadLast() throws Exception {
        clickAt(list, cell(2), 1, 1);
        clickWith(list, cell(0), InputEvent.SHIFT_DOWN_MASK);
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals(Action.Type.SELECT, steps.get(0).action.type);
        assertNull(steps.get(0).action.value);
        assertEquals(Arrays.asList("1", "2", "0"), steps.get(0).action.values);
    }

    @Test
    public void menuShortcutClicksBuildOneStep() throws Exception {
        clickAt(list, cell(0), 1, 1);
        clickWith(list, cell(2), menuShortcutDownMask());
        clickWith(list, cell(1), menuShortcutDownMask());
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals(Arrays.asList("0", "2", "1"), steps.get(0).action.values);
        awaitSnapshot(steps.get(0), 5000);
        clickWith(list, cell(2), menuShortcutDownMask());
        steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals("the item that was taken away is gone; the lead is not selected", Arrays.asList("0", "1"),
                steps.get(0).action.values);
        assertFalse("the changed step waits for a new snapshot", recorder.hasSnapshot(steps.get(0)));
    }

    /**
     * BasicListUI moves a single selection on a drag; an application list can select the range instead. The listener
     * of the test does that. The recorder reads the end state at the release.
     */
    @Test
    public void aDragRecordsTheRange() throws Exception {
        onEdt(new Runnable() {
            public void run() {
                java.awt.event.MouseAdapter range = new java.awt.event.MouseAdapter() {
                    int from = -1;

                    @Override
                    public void mousePressed(MouseEvent e) {
                        from = list.locationToIndex(e.getPoint());
                    }

                    @Override
                    public void mouseDragged(MouseEvent e) {
                        int to = list.locationToIndex(e.getPoint());
                        if (from >= 0 && to >= 0) list.setSelectionInterval(from, to);
                    }
                };
                list.addMouseListener(range);
                list.addMouseMotionListener(range);
            }
        });
        Point from = cell(0);
        Point to = cell(2);
        dispatch(mouse(list, MouseEvent.MOUSE_PRESSED, from, 1, 1));
        dispatch(new MouseEvent(list, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK,
                cell(1).x, cell(1).y, 0, false, MouseEvent.NOBUTTON));
        dispatch(new MouseEvent(list, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK,
                to.x, to.y, 0, false, MouseEvent.NOBUTTON));
        dispatch(mouse(list, MouseEvent.MOUSE_RELEASED, to, 1, 1));
        flush();
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals(Arrays.asList("0", "1", "2"), steps.get(0).action.values);
    }

    @Test
    public void aPlainClickAfterAListSelectionIsANewStep() throws Exception {
        clickAt(list, cell(0), 1, 1);
        clickAt(list, cell(2), 1, 1);
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertEquals("0", steps.get(0).action.value);
        assertEquals("2", steps.get(1).action.value);
        assertNull(steps.get(1).action.values);
    }

    // ---- F-37 part 2: table rows, tree paths, selection keys ----------------------------------

    @Test
    public void tableShiftClickRecordsTheRows() throws Exception {
        clickAt(table, center(cellRect(0, 0)), 1, 1);
        clickWith(table, center(cellRect(2, 0)), InputEvent.SHIFT_DOWN_MASK);
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals("t.table", steps.get(0).action.locator.name);
        assertNull(steps.get(0).action.value);
        assertEquals(Arrays.asList("0", "1", "2"), steps.get(0).action.values);
    }

    @Test
    public void tableMenuShortcutClicksBuildOneStep() throws Exception {
        clickAt(table, center(cellRect(2, 0)), 1, 1);
        clickWith(table, center(cellRect(0, 0)), menuShortcutDownMask());
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals(Arrays.asList("2", "0"), steps.get(0).action.values);
    }

    /** BasicTableUI extends the selection on a drag, unlike BasicListUI. */
    @Test
    public void tableDragRecordsTheRows() throws Exception {
        Point from = center(cellRect(0, 0));
        dispatch(mouse(table, MouseEvent.MOUSE_PRESSED, from, 1, 1));
        for (int row = 1; row <= 2; row++) {
            Point p = center(cellRect(row, 0));
            dispatch(new MouseEvent(table, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK,
                    p.x, p.y, 0, false, MouseEvent.NOBUTTON));
        }
        dispatch(mouse(table, MouseEvent.MOUSE_RELEASED, center(cellRect(2, 0)), 1, 1));
        flush();
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals(Arrays.asList("0", "1", "2"), steps.get(0).action.values);
    }

    @Test
    public void treeMenuShortcutClickRecordsThePathsWithTheLeadLast() throws Exception {
        clickAt(tree, center(pathBounds(main)), 1, 1);
        clickWith(tree, center(pathBounds(src)), menuShortcutDownMask());
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        Action a = steps.get(0).action;
        assertNull(a.path);
        assertEquals(Arrays.asList(Arrays.asList("Root", "src", "Main.java"), Arrays.asList("Root", "src")), a.paths);
    }

    /** The owner (2026-12-09): a click on the selected row stays a step, as before part 2. */
    @Test
    public void aClickOnTheSelectedRowIsAStep() throws Exception {
        clickAt(table, center(cellRect(1, 0)), 1, 1);
        clickAt(panel, new Point(5, 5), 1, 1);
        clickAt(table, center(cellRect(1, 1)), 1, 1);
        clickAt(list, cell(0), 1, 1);
        clickAt(list, cell(0), 1, 1);
        List<Step> steps = steps();
        assertEquals(describe(steps), 5, steps.size());
        assertEquals(Action.Type.SELECT, steps.get(2).action.type);
        assertEquals("1", steps.get(2).action.value);
        assertEquals("0", steps.get(3).action.value);
        assertEquals("0", steps.get(4).action.value);
    }

    @Test
    public void aClickBelowTheRowsOfAListGivesNoStepWhenTheSelectionStays() throws Exception {
        onEdt(new Runnable() {
            public void run() {
                list.setPreferredSize(new Dimension(100, 200));
                frame.pack();
            }
        });
        clickAt(list, cell(2), 1, 1);
        Point below = cell(2);
        below.y += 60;
        clickAt(list, below, 1, 1);
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
    }

    /** The owner (2026-12-09): the click keeps its own step; the key moves after it give one more step. */
    @Test
    public void downKeysAfterAClickGiveOneMoreStep() throws Exception {
        clickAt(list, cell(0), 1, 1);
        key(list, KeyEvent.VK_DOWN, 0);
        key(list, KeyEvent.VK_DOWN, 0);
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertEquals("0", steps.get(0).action.value);
        assertEquals("2", steps.get(1).action.value);
    }

    @Test
    public void aKeyMoveAfterAnotherStepAddsOneSelectStep() throws Exception {
        clickAt(list, cell(0), 1, 1);
        clickAt(panel, new Point(5, 5), 1, 1);
        key(list, KeyEvent.VK_DOWN, 0);
        key(list, KeyEvent.VK_DOWN, 0);
        List<Step> steps = steps();
        assertEquals(describe(steps), 3, steps.size());
        assertEquals(Action.Type.SELECT, steps.get(2).action.type);
        assertEquals("2", steps.get(2).action.value);
    }

    @Test
    public void shiftDownOnAListExtendsTheSelection() throws Exception {
        clickAt(list, cell(0), 1, 1);
        key(list, KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK);
        key(list, KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK);
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertEquals(Arrays.asList("0", "1", "2"), steps.get(1).action.values);
    }

    @Test
    public void selectAllOnAListGivesASelectAndNoKeyStep() throws Exception {
        clickAt(list, cell(1), 1, 1);
        key(list, KeyEvent.VK_A, menuShortcutDownMask());
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertEquals(Action.Type.SELECT, steps.get(1).action.type);
        List<String> sorted = new ArrayList<String>(steps.get(1).action.values);
        java.util.Collections.sort(sorted);
        assertEquals(Arrays.asList("0", "1", "2"), sorted);
    }

    @Test
    public void aKeyThatDoesNotMoveTheSelectionGivesNoStep() throws Exception {
        clickAt(list, cell(0), 1, 1);
        key(list, KeyEvent.VK_UP, 0);
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        assertEquals("0", steps.get(0).action.value);
    }

    @Test
    public void downKeyOnATableAndOnATree() throws Exception {
        clickAt(table, center(cellRect(0, 0)), 1, 1);
        key(table, KeyEvent.VK_DOWN, 0);
        clickAt(tree, center(pathBounds(src)), 1, 1);
        key(tree, KeyEvent.VK_DOWN, 0);
        List<Step> steps = steps();
        assertEquals(describe(steps), 4, steps.size());
        assertEquals("0", steps.get(0).action.value);
        assertEquals("1", steps.get(1).action.value);
        assertEquals(Arrays.asList("Root", "src"), steps.get(2).action.path);
        assertEquals(Arrays.asList("Root", "src", "Main.java"), steps.get(3).action.path);
    }

    @Test
    public void enterOnAListStaysAKeyStep() throws Exception {
        clickAt(list, cell(0), 1, 1);
        key(list, KeyEvent.VK_ENTER, 0);
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertEquals(Action.Type.KEY, steps.get(1).action.type);
    }

    @Test
    public void doubleClickOnAPlainPanel() throws Exception {
        Point p = new Point(10, 10);
        clickAt(panel, p, 1, 1);
        clickAt(panel, p, 1, 2);
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        Step s = steps.get(0);
        assertEquals(Action.Type.CLICK, s.action.type);
        assertEquals("t.panel", s.action.locator.name);
        assertEquals(Integer.valueOf(2), s.action.count);
        assertFalse("the snapshot between the two clicks is gone", recorder.hasSnapshot(s));
        awaitSnapshot(s, 5000);
    }

    @Test
    public void doubleClickOnAButtonIsTwoClicks() throws Exception {
        Point p = new Point(5, 5);
        clickAt(button, p, 1, 1);
        clickAt(button, p, 1, 2);
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        for (Step s : steps) {
            assertEquals(Action.Type.CLICK, s.action.type);
            assertEquals("t.button", s.action.locator.name);
            assertNull(s.action.count);
        }
    }

    /** Review Focus 5: a second click that is not a double-click of the last step adds a step. */
    @Test
    public void secondClickAfterAnotherStepAddsAStep() throws Exception {
        Point p = new Point(10, 10);
        clickAt(panel, p, 1, 1);
        clickAt(button, new Point(5, 5), 1, 1);
        dispatch(mouse(panel, MouseEvent.MOUSE_CLICKED, p, 1, 2));
        flush();
        List<Step> steps = steps();
        assertEquals(describe(steps), 3, steps.size());
        assertNull(steps.get(0).action.count);
        Action a = steps.get(2).action;
        assertEquals(Action.Type.CLICK, a.type);
        assertEquals("t.panel", a.locator.name);
        assertEquals(Integer.valueOf(2), a.count);
    }

    // ---- 6.3 right-click ----------------------------------------------------------------------

    @Test
    public void rightClickOnATreeNode() throws Exception {
        Point p = center(pathBounds(src));
        dispatch(mouse(tree, MouseEvent.MOUSE_PRESSED, p, 3, 1));
        flush();
        List<Step> steps = steps();
        assertEquals("recorded at the press: " + describe(steps), 1, steps.size());
        Action a = steps.get(0).action;
        assertEquals(Action.Type.CLICK, a.type);
        assertEquals("t.tree", a.locator.name);
        assertEquals(Arrays.asList("Root", "src"), a.path);
        assertEquals(Integer.valueOf(3), a.button);
        assertNull(a.count);
        dispatch(mouse(tree, MouseEvent.MOUSE_RELEASED, p, 3, 1));
        dispatch(mouse(tree, MouseEvent.MOUSE_CLICKED, p, 3, 1));
        flush();
        assertEquals(describe(steps()), 1, steps().size());
    }

    @Test
    public void rightClickOnATableCell() throws Exception {
        clickAt(table, center(cellRect(0, 1)), 3, 1);
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        Action a = steps.get(0).action;
        assertEquals(Action.Type.CLICK, a.type);
        assertEquals("t.table", a.locator.name);
        assertEquals(Integer.valueOf(0), a.row);
        assertEquals("Qty", a.column);
        assertEquals(Integer.valueOf(3), a.button);
    }

    @Test
    public void rightClickOnAPlainPanel() throws Exception {
        clickAt(panel, new Point(10, 10), 3, 1);
        List<Step> steps = steps();
        assertEquals(describe(steps), 1, steps.size());
        Action a = steps.get(0).action;
        assertEquals(Action.Type.CLICK, a.type);
        assertEquals("t.panel", a.locator.name);
        assertEquals(Integer.valueOf(3), a.button);
        assertFalse(a.hasPlace());
    }

    @Test
    public void rightClickThenMenuItem() throws Exception {
        final Point p = center(pathBounds(src));
        clickAt(tree, p, 3, 1);
        onEdt(new Runnable() {
            public void run() {
                if (!popup.isShowing()) popup.show(tree, p.x, p.y);
                MenuSelectionManager.defaultManager().setSelectedPath(new MenuElement[] {popup, open});   // arms the item
            }
        });
        dispatch(mouse(open, MouseEvent.MOUSE_PRESSED, new Point(5, 5), 1, 1));
        dispatch(mouse(open, MouseEvent.MOUSE_RELEASED, new Point(5, 5), 1, 1));
        flush();
        final List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertEquals(Integer.valueOf(3), steps.get(0).action.button);
        Action a = steps.get(1).action;
        assertEquals(Action.Type.CLICK, a.type);
        assertEquals("t.open", a.locator.name);
        // The locator of the item resolves while the popup shows (spec 6.3).
        Component found = onEdt(new Callable<Component>() {
            public Component call() {
                if (!popup.isShowing()) popup.show(tree, p.x, p.y);
                return Locators.find(steps.get(1).action.locator);
            }
        });
        assertSame(open, found);
    }

    @Test
    public void middleButtonRecordsNothing() throws Exception {
        clickAt(panel, new Point(10, 10), 2, 1);
        clickAt(tree, center(pathBounds(main)), 2, 1);
        assertEquals(describe(steps()), 0, steps().size());
    }

    @Test
    public void rightClickTakesTheSnapshotOfTheStepBefore() throws Exception {
        clickAt(button, new Point(5, 5), 1, 1);
        dispatch(mouse(tree, MouseEvent.MOUSE_PRESSED, center(pathBounds(main)), 3, 1));
        List<Step> steps = steps();
        assertEquals(describe(steps), 2, steps.size());
        assertTrue("the press takes the snapshot of the step before", recorder.hasSnapshot(steps.get(0)));
        assertFalse("the right-click step waits for its own snapshot", recorder.hasSnapshot(steps.get(1)));
        dispatch(mouse(tree, MouseEvent.MOUSE_RELEASED, center(pathBounds(main)), 3, 1));
    }

    // ---- helpers ------------------------------------------------------------------------------

    /** Press, release and clicked at {@code p}, each through the AWT event listeners; then the EDT is flushed. */
    private static void clickAt(Component c, Point p, int button, int count) throws Exception {
        dispatch(mouse(c, MouseEvent.MOUSE_PRESSED, p, button, count));
        dispatch(mouse(c, MouseEvent.MOUSE_RELEASED, p, button, count));
        dispatch(mouse(c, MouseEvent.MOUSE_CLICKED, p, button, count));
        flush();
    }

    /** Press, release and clicked of button 1 with a key mask held, as a user who holds Shift or the menu key. */
    private static void clickWith(Component c, Point p, int keys) throws Exception {
        int[] ids = {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED};
        for (int id : ids) {
            int mods = keys | (id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0);
            dispatch(new MouseEvent(c, id, System.currentTimeMillis(), mods, p.x, p.y, 1, false, MouseEvent.BUTTON1));
        }
        flush();
    }

    /**
     * Press and release of a key on {@code c}. The focus manager would send a key to the focus owner, and a test window
     * may have no OS focus, so the events go straight to {@code c}; the AWT event listener of the recorder sees them.
     */
    private static void key(final Component c, final int code, final int mods) throws Exception {
        for (final int id : new int[] {KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED}) {
            onEdt(new Runnable() {
                public void run() {
                    KeyEvent e = new KeyEvent(c, id, System.currentTimeMillis(), mods, code, KeyEvent.CHAR_UNDEFINED);
                    java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(c, e);
                }
            });
        }
        flush();
    }

    /** The key that adds an item to a list selection: Command on macOS, Ctrl else. */
    @SuppressWarnings("deprecation")
    private static int menuShortcutDownMask() {
        return java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMask() == InputEvent.META_MASK
                ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
    }

    private Point cell(final int i) throws Exception {
        return center(onEdt(new Callable<Rectangle>() {
            public Rectangle call() {
                return list.getCellBounds(i, i);
            }
        }));
    }

    private static MouseEvent mouse(Component c, int id, Point p, int button, int count) {
        int down = button == 1 ? InputEvent.BUTTON1_DOWN_MASK : button == 2 ? InputEvent.BUTTON2_DOWN_MASK
                : InputEvent.BUTTON3_DOWN_MASK;
        int mods = id == MouseEvent.MOUSE_PRESSED ? down : 0;
        return new MouseEvent(c, id, System.currentTimeMillis(), mods, p.x, p.y, count, false, button);
    }

    private static void dispatch(final MouseEvent e) throws Exception {
        onEdt(new Runnable() {
            public void run() {
                e.getComponent().dispatchEvent(e);
            }
        });
    }

    /** Two EDT round trips: the recorder reads the state of a click in a later EDT task. */
    private static void flush() throws Exception {
        for (int i = 0; i < 2; i++) {
            onEdt(new Runnable() {
                public void run() {
                }
            });
        }
    }

    private Rectangle pathBounds(final TreePath p) throws Exception {
        return onEdt(new Callable<Rectangle>() {
            public Rectangle call() {
                return tree.getPathBounds(p);
            }
        });
    }

    private Rectangle cellRect(final int row, final int column) throws Exception {
        return onEdt(new Callable<Rectangle>() {
            public Rectangle call() {
                return table.getCellRect(row, column, false);
            }
        });
    }

    private static Point center(Rectangle r) {
        return new Point(r.x + r.width / 2, r.y + r.height / 2);
    }

    private List<Step> steps() throws Exception {
        return onEdt(new Callable<List<Step>>() {
            public List<Step> call() {
                return new ArrayList<Step>(recorder.scenario().steps);
            }
        });
    }

    private void awaitSnapshot(Step s, long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (!recorder.hasSnapshot(s)) {
            if (System.currentTimeMillis() > deadline) fail("no snapshot for " + s.id + " within " + ms + " ms");
            Thread.sleep(50);
        }
    }

    private static String describe(List<Step> steps) {
        List<String> out = new ArrayList<String>();
        for (Step s : steps) out.add(s.id + " " + s.action);
        return out.toString();
    }

    private static <T> T onEdt(Callable<T> c) throws Exception {
        return Quiescence.onEdt(c);
    }

    private static void onEdt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }
}
