package smoker.agent;

import smoker.core.model.Action;
import smoker.core.model.Step;

import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.table.JTableHeader;
import javax.swing.text.JTextComponent;
import javax.swing.tree.TreePath;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * F-37: the recording of the selection of a list, table or tree at the end of a gesture (a click, a drag, a key move),
 * and the components of combo box and table header clicks. The {@link Recorder} calls it on the EDT; the steps go
 * through the recorder. All state is EDT only.
 */
final class SelectionGestures {

    private final Recorder recorder;
    /** F-37: the selection of a list, table or tree before the press of the mouse on it. EDT only. */
    private Selection pressSelection;
    /** F-37: the selection of a list, table or tree before the first selection key of a key move on it. EDT only. */
    private Selection keySelection;
    /** F-37: the last step that a key move added or changed; the next key move changes only this step. EDT only. */
    private Step keyStep;

    SelectionGestures(Recorder recorder) {
        this.recorder = recorder;
    }

    /** F-37: a click ends a key move. */
    void endKeyMove() {
        keySelection = null;
    }

    /**
     * F-37: a key that can move the selection (or a letter of the search of a list or tree) on {@code src}. The first
     * key of a key move keeps the selection before it; the release reads the new one.
     */
    void keyPressed(Component src) {
        if (keySelection == null || keySelection.component != src) keySelection = new Selection(src, selectionOf(src));
    }

    /** F-37: the press of the mouse on a list, table or tree: keeps the selection before the gesture. */
    void pressed(Component target) {
        pressSelection = new Selection(target, selectionOf(target));
    }

    /** True when the last press was on {@code target} and its release did not come yet. */
    boolean pressedOn(Component target) {
        return pressSelection != null && pressSelection.component == target;
    }

    /**
     * F-37: a key of the selection of a list, table or tree: an arrow, Home, End, Page Up or Page Down (with or without
     * Shift, Ctrl or Command), Space with a key, and Ctrl+A or Command+A.
     */
    static boolean selectionKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean menu = (e.getModifiersEx() & (KeyEvent.CTRL_DOWN_MASK | KeyEvent.META_DOWN_MASK)) != 0;
        switch (code) {
            case KeyEvent.VK_UP: case KeyEvent.VK_DOWN: case KeyEvent.VK_LEFT: case KeyEvent.VK_RIGHT:
            case KeyEvent.VK_KP_UP: case KeyEvent.VK_KP_DOWN: case KeyEvent.VK_KP_LEFT: case KeyEvent.VK_KP_RIGHT:
            case KeyEvent.VK_HOME: case KeyEvent.VK_END: case KeyEvent.VK_PAGE_UP: case KeyEvent.VK_PAGE_DOWN:
                return true;
            case KeyEvent.VK_SPACE:
                return e.getModifiersEx() != 0;
            case KeyEvent.VK_A:
                return menu;
            default:
                return false;
        }
    }

    /**
     * F-37: the end of a key on the component of a key move. A selection that differs from the one before the first key
     * gives a SELECT. It changes the last step when that is a SELECT of the same component, so five presses of Down give
     * one step.
     */
    void onSelectionKeyRelease(Component src) {
        final Selection keys = keySelection;
        if (keys == null || keys.component != src) return;
        keySelection = null;
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (!recorder.isRecording()) return;
                Action a = selectionOf(keys.component);
                if (a == null || sameSelection(keys.before, a)) return;
                // A click before the keys keeps its own step (the owner, 2026-12-09): merge only into a step of keys.
                List<Step> steps = recorder.scenario().steps;
                Step last = steps.isEmpty() ? null : steps.get(steps.size() - 1);
                keyStep = recordSelection(a, last != null && last == keyStep);
            }
        });
    }

    /** F-37: a component whose selection the recorder reads at the end of a gesture: a list, a table or a tree. */
    static boolean selects(Component c) {
        return c instanceof JList || c instanceof JTable || c instanceof JTree;
    }

    /** True when {@code p} is on a row of a list, table or tree (not on the expand handle of a tree or below the rows). */
    static boolean onRow(Component c, Point p) {
        if (c instanceof JList) {
            JList<?> l = (JList<?>) c;
            int i = l.locationToIndex(p);
            Rectangle r = i < 0 ? null : l.getCellBounds(i, i);
            return r != null && r.contains(p);
        }
        if (c instanceof JTable) return ((JTable) c).rowAtPoint(p) >= 0;
        return c instanceof JTree && ((JTree) c).getPathForLocation(p.x, p.y) != null;
    }

    /** The selection of a component before a gesture: null when it had no selected item. */
    private static final class Selection {
        final Component component;
        final Action before;

        Selection(Component component, Action before) {
            this.component = component;
            this.before = before;
        }
    }

    /**
     * F-37: the selection after a release on a list, table or tree, read after Swing processed it. A selection that is
     * the same as before the press gives no step (the expand handle of a tree, a click outside the rows, the second click
     * of a double-click), except a single plain click on a row ({@code onRow}): it gives a new step, as a click on the
     * selected row did before (the owner, 2026-12-09). With Shift, Ctrl or Command held, the new selection replaces that
     * of the last step when it is a SELECT of the same component, so a series of clicks that builds a selection gives
     * one step. A plain click or a drag gives a new step. An empty selection gives no step.
     */
    void onSelectionRelease(final Component c, final boolean adds, final boolean onRow) {
        final Selection press = pressSelection != null && pressSelection.component == c ? pressSelection : null;
        pressSelection = null;
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (!recorder.isRecording()) return;
                Action a = selectionOf(c);
                if (a == null) return;
                if (press != null && sameSelection(press.before, a)) {
                    if (onRow && !adds) recorder.add(a);
                    return;
                }
                recordSelection(a, adds);
            }
        });
    }

    /**
     * Adds {@code a}, or with {@code merge} changes the last step when it is a SELECT of the same component. A selection
     * equal to that of the last step adds no step. Gives the step that holds the selection now.
     */
    private Step recordSelection(Action a, boolean merge) {
        List<Step> steps = recorder.scenario().steps;
        Step last = steps.isEmpty() ? null : steps.get(steps.size() - 1);
        boolean same = last != null && last.action != null && last.action.type == Action.Type.SELECT
                && Recorder.sameLocator(last.action.locator, a.locator);
        if (same && sameSelection(last.action, a)) return last;
        if (same && merge) {
            String before = last.action.toString();
            last.action.value = a.value;
            last.action.values = a.values;
            last.action.path = a.path;
            last.action.paths = a.paths;
            recorder.changed(last, before);
            return last;
        }
        recorder.add(a);
        return steps.get(steps.size() - 1);
    }

    static boolean sameSelection(Action a, Action b) {
        if (a == null || b == null) return a == b;
        return Locators.eq(a.value, b.value) && Locators.eq(a.values, b.values) && Locators.eq(a.path, b.path)
                && Locators.eq(a.paths, b.paths);
    }

    /**
     * A SELECT with the selection of a list, table (rows) or tree. One item as {@code value} (a tree: {@code path}), more
     * as {@code values} (a tree: {@code paths}): the others in ascending order (a tree: by row), the lead at the end. A
     * lead that is not selected is not in it. Null for an empty selection or another component.
     */
    static Action selectionOf(Component c) {
        Action a = new Action();
        a.type = Action.Type.SELECT;
        if (c instanceof JList) {
            JList<?> l = (JList<?>) c;
            if (!indices(a, l.getSelectedIndices(), l.getLeadSelectionIndex())) return null;
        } else if (c instanceof JTable) {
            JTable t = (JTable) c;
            if (!indices(a, t.getSelectedRows(), t.getSelectionModel().getLeadSelectionIndex())) return null;
        } else if (c instanceof JTree) {
            if (!paths(a, (JTree) c)) return null;
        } else {
            return null;
        }
        a.locator = Locators.resolve(c);
        return a;
    }

    private static boolean indices(Action a, int[] sel, int lead) {
        if (sel.length == 0) return false;
        if (sel.length == 1) {
            a.value = String.valueOf(sel[0]);
            return true;
        }
        List<String> values = new ArrayList<String>();
        boolean leadSelected = false;
        for (int i : sel) {
            if (i == lead) leadSelected = true;
            else values.add(String.valueOf(i));
        }
        if (leadSelected) values.add(String.valueOf(lead));
        a.values = values;
        return true;
    }

    private static boolean paths(Action a, final JTree tree) {
        TreePath[] sel = tree.getSelectionPaths();
        if (sel == null || sel.length == 0) return false;
        if (sel.length == 1) {
            a.path = Places.labels(tree, sel[0]);
            return true;
        }
        TreePath lead = tree.getLeadSelectionPath();
        List<TreePath> others = new ArrayList<TreePath>();
        boolean leadSelected = false;
        for (TreePath p : sel) {
            if (p.equals(lead)) leadSelected = true;
            else others.add(p);
        }
        Collections.sort(others, new java.util.Comparator<TreePath>() {
            @Override
            public int compare(TreePath x, TreePath y) {
                // A node below a collapsed parent has no row (-1): it comes last.
                int rx = tree.getRowForPath(x), ry = tree.getRowForPath(y);
                return Integer.compare(rx < 0 ? Integer.MAX_VALUE : rx, ry < 0 ? Integer.MAX_VALUE : ry);
            }
        });
        if (leadSelected) others.add(lead);
        a.paths = new ArrayList<List<String>>();
        for (TreePath p : others) a.paths.add(Places.labels(tree, p));
        return true;
    }

    /** The combo box whose arrow, body or popup the mouse is on, or null. The editor field is typing, not a click. */
    static JComboBox<?> comboOfClick(Component src) {
        JComboBox<?> cb = comboOf(src);
        if (cb != null) return cb;
        if (src instanceof JComboBox) return (JComboBox<?>) src;
        return src instanceof JTextComponent ? null : (JComboBox<?>) SwingUtilities.getAncestorOfClass(JComboBox.class, src);
    }

    static JComboBox<?> comboOfEditor(Component c) {
        return (JComboBox<?>) SwingUtilities.getAncestorOfClass(JComboBox.class, c);
    }

    /**
     * Opening the popup is not a step; the pick is. A release in the list that closes the popup is a pick, also of the
     * same item. A drag from the arrow to the list has the arrow as source: then a changed item is the pick.
     */
    void onComboRelease(final JComboBox<?> cb, final boolean inList) {
        final Object before = cb.getSelectedItem();
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (!recorder.isRecording()) return;
                Object now = cb.getSelectedItem();
                if (now == null || !(inList && !cb.isPopupVisible()) && Locators.eq(before, now)) return;
                Action a = new Action();
                a.type = Action.Type.SELECT;
                a.locator = Locators.resolve(cb);
                a.value = String.valueOf(now);
                recorder.add(a);
                // The pick sets the text of the editor: no SET_TEXT at the focus loss.
                recorder.comboPicked(cb);
            }
        });
    }

    /** The combo box whose popup holds {@code c}, or null. */
    static JComboBox<?> comboOf(Component c) {
        JPopupMenu popup = (JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, c);
        return popup != null && popup.getInvoker() instanceof JComboBox ? (JComboBox<?>) popup.getInvoker() : null;
    }

    /** A click on the column of a table header: a CLICK on the table with the column and no row. Null for another component. */
    static Action headerClick(Component src, Point p) {
        if (!(src instanceof JTableHeader)) return null;
        JTableHeader h = (JTableHeader) src;
        JTable t = h.getTable();
        int col = h.columnAtPoint(p);
        // The replay finds the header through the table.
        if (t == null || t.getTableHeader() != h || col < 0) return null;
        Action a = Action.click(Locators.resolve(t));
        a.column = Places.columnKey(t, col);
        return a;
    }
}
