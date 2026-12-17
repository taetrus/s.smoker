package smoker.agent;

import smoker.agent.CellEditTracker.EndKey;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Action;
import smoker.core.model.LintFile;
import smoker.core.model.Locator;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import javax.swing.AbstractButton;
import javax.swing.ButtonModel;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPasswordField;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;

/**
 * Records user actions through {@link Toolkit#addAWTEventListener} (R-20) and, after each action settles,
 * captures the golden snapshot (R-23). Steps are auto-named and can be renamed in the toolbar (R-26).
 * {@link #save()} writes the scenario and the golden file (F-06), and the lint of the session (WP-09).
 */
final class Recorder implements AWTEventListener {

    interface Listener {
        /** A new step. It is the last step, or a SET_CELL directly before the last step (spec 6.4). */
        void stepAdded(Step s);
        void stepUpdated(Step s);
        void status(String text);
    }

    private final AgentConfig cfg;
    private final Scenario scenario;
    private final SnapshotTaker taker;
    /** The golden snapshots, the pending steps and the snapshot thread. */
    final GoldenBook golden;
    /** F-37: the selections of lists, tables and trees. EDT only. */
    private final SelectionGestures selections = new SelectionGestures(this);
    private volatile boolean recording;
    /** True when the scenario or a golden changed since the last {@link #save}. */
    private volatile boolean unsaved;
    /** Set on any thread ({@link RecorderControl#close} sets null on the EDT): read it once into a local before use. */
    private volatile Listener listener;
    private int counter;

    // text editing state
    private JTextComponent editing;
    private String textAtFocusGain;
    /** The password warning was given since the last password field got the focus (F-19). */
    private boolean passwordWarned;
    /** Table cell edits (spec 6.4). EDT only. */
    private final CellEditTracker cells = new CellEditTracker();
    /** The Enter or Tab key of the running edit, until its own check ran: an earlier check can find the end first (F-28). */
    private EndKey pendingEndKey;
    /** The first step of an input that came after or with the end of an edit, until its own check ran (F-29). */
    private Step stepOfEndInput;
    /** Spinners with a custom editor that got the status text already (spec 6.5). EDT only. */
    private final Set<JSpinner> spinnersSaid = Collections.newSetFromMap(new WeakHashMap<JSpinner, Boolean>());

    /** @param golden the existing golden snapshots of {@code scenario}; empty for a new scenario */
    Recorder(AgentConfig cfg, Scenario scenario, Map<String, Snapshot> golden) {
        this.cfg = cfg;
        this.scenario = scenario;
        this.taker = new SnapshotTaker(scenario.maxRows, "named".equals(scenario.compare));
        for (Step s : scenario.steps) counter = Math.max(counter, numberOf(s.id));
        this.golden = new GoldenBook(scenario, taker, golden, new GoldenBook.Owner() {
            @Override
            public void goldenChanging() {
                unsaved = true;
            }

            @Override
            public void goldenStored(List<Step> steps) {
                Listener l = listener;
                if (l != null) for (Step s : steps) l.stepUpdated(s);
            }

            @Override
            public void say(String text) {
                Recorder.this.say(text);
            }
        });
    }

    /**
     * Stops the snapshot thread. A pending step gets no snapshot after this call. A record session has one recorder
     * for the life of the JVM; a test that makes many recorders must close each one, because each snapshot thread
     * pings the EDT while it waits, and the pings of other threads delay the quiet wait.
     */
    void close() {
        golden.markClosed();
        recording = false;
        Toolkit.getDefaultToolkit().removeAWTEventListener(this); // R-85: nothing stays in the application
        golden.stopThread();
    }

    void setListener(Listener l) {
        listener = l;
    }

    Scenario scenario() {
        return scenario;
    }

    /**
     * Starts or resumes the recording. On the EDT, before the first event: the tracker drops an edit that ended during
     * the pause (the recorder saw no event of it) and keeps an open edit watched.
     */
    void start() {
        try {
            Quiescence.onEdt(new Callable<Void>() {
                @Override
                public Void call() {
                    cells.check();
                    // The toolbar takes no focus: a field that has the focus now gives no FOCUS_GAINED.
                    Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                    beginEdit(owner != null && !isSmokerUi(owner) ? owner : null);
                    // AWT calls a listener once per registration: after pause and start, each event came twice.
                    Toolkit.getDefaultToolkit().removeAWTEventListener(Recorder.this);
                    Toolkit.getDefaultToolkit().addAWTEventListener(Recorder.this,
                            AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK | AWTEvent.FOCUS_EVENT_MASK
                                    | AWTEvent.WINDOW_EVENT_MASK);
                    recording = true;
                    return null;
                }
            });
        } catch (Exception e) {
            throw new IllegalStateException("cannot start the recorder", e);
        }
        say("recording");
    }

    void pause() {
        recording = false;
        say("paused");
    }

    boolean isRecording() {
        return recording;
    }

    /** True when a step or a golden changed since the last save (WP-13). Any thread. */
    boolean unsaved() {
        return unsaved;
    }

    /**
     * Ends the text input of the focused field: gives its SET_TEXT step now (WP-13). Only while the recorder records:
     * text set while paused (or in the form of {@code Wait for…}) gives no step, as with the toolbar (C-1). Must run on the EDT.
     */
    void endTextInput() {
        if (!recording) return;
        flushText();
    }

    /** Sets the name of {@code s}. Must run on the EDT. */
    void rename(Step s, String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) throw new IllegalArgumentException("the name is empty");
        s.name = n;
        unsaved = true;
    }

    /**
     * The golden state of {@code s}: {@code ok} (has a snapshot), {@code pending} (the snapshot comes), {@code beforeWait}
     * (a WAIT_FOR step follows, so it gets none) or {@code none} (spec 7.2).
     */
    String goldenMark(Step s) {
        if (hasSnapshot(s)) return "ok";
        if (isPending(s)) return "pending";
        int i = scenario.steps.indexOf(s);
        if (i >= 0 && i + 1 < scenario.steps.size() && isWaitFor(scenario.steps.get(i + 1))) return "beforeWait";
        return "none";
    }

    boolean hasSnapshot(Step s) {
        return golden.hasSnapshot(s);
    }

    /** The golden snapshot of {@code s}, or null while it is pending. */
    Snapshot snapshot(Step s) {
        return golden.snapshot(s);
    }

    /**
     * Writes the scenario and its golden file, then the lint file {@code <scenario>.lint.json}. The golden file has
     * the steps in scenario order. A lint failure does not stop the save: the scenario is already written.
     *
     * @return the counts and the status text of the save (WP-13: the answer of the command {@code save})
     */
    SaveResult save() throws Exception {
        Files.createDirectories(cfg.scenarios.get(0).toAbsolutePath().getParent());
        unsaved = false;   // a change during the write sets it again
        LinkedHashMap<String, Snapshot> goldens = golden.inOrder(scenario.steps);
        try {
            Json.writeAtomic(cfg.scenarios.get(0), scenario);
            ScenarioFiles.writeGoldenAtomic(cfg.scenarios.get(0), scenario.name, goldens);
        } catch (Exception | Error e) {
            unsaved = true;
            throw e;
        }
        String saved = "saved " + cfg.scenarios.get(0) + " (" + scenario.steps.size() + " steps, " + goldens.size() + " snapshots)";
        // A save without steps while paused: the person can think that the clicks were recorded (WP-09 Windows check).
        String hint = scenario.steps.isEmpty() && !recording ? "; no steps: the recorder is paused, click Record to record the clicks" : "";
        Path lintFile = ScenarioFiles.lintPath(cfg.scenarios.get(0));
        String message;
        Integer lintCount = null;
        try {
            LintFile lint = lint();
            Json.writeAtomic(lintFile, lint);
            lintCount = lint.lint.size();
            message = saved + "; " + lint.lint.size() + " component(s) without a real name in " + lintFile + hint;
        } catch (Exception e) {
            message = saved + "; cannot write " + lintFile + ": " + e + hint;
        }
        say(message);
        return new SaveResult(scenario.steps.size(), goldens.size(), lintCount, message);
    }

    /** What {@link #save} wrote (WP-13). */
    static final class SaveResult {
        final int steps;
        final int snapshots;
        /** The number of lint entries; null when the lint file was not written. */
        final Integer lint;
        final String message;

        SaveResult(int steps, int snapshots, Integer lint, String message) {
            this.steps = steps;
            this.snapshots = snapshots;
            this.lint = lint;
            this.message = message;
        }
    }

    /**
     * The lint of this session: all snapshots of the session and one more snapshot now, so that the windows that show
     * at the save count too. That snapshot is for the lint only: no step gets it.
     */
    private LintFile lint() throws Exception {
        Quiescence.onEdt(new Callable<Void>() {
            @Override
            public Void call() {
                taker.take();
                return null;
            }
        });
        LintFile f = new LintFile();
        f.scenarioName = scenario.name;
        f.lint.addAll(taker.lintEntries());
        return f;
    }

    /** True after a move removed the golden of {@code s}, until {@link #changed} clears the mark (spec 7.3). */
    boolean goldenRemoved(Step s) {
        return golden.goldenRemoved(s);
    }

    /** The snapshot of the nearest earlier step that has one, or null. Must run on the EDT. */
    Snapshot previousSnapshot(Step s) {
        int i = scenario.steps.indexOf(s);
        for (int k = i - 1; k >= 0; k--) {
            Snapshot snap = snapshot(scenario.steps.get(k));
            if (snap != null) return snap;
        }
        return null;
    }

    /**
     * The action of {@code s} changed in place (spec 6, Events). The step gets a new name only when its name was the
     * default name before the change. Its golden goes and the step is pending again, unless a WAIT_FOR step follows
     * (the player takes no snapshot there). A quiet wait that started before this call does not take the snapshot.
     * Call it for the last step only (Tasks 5 and 7): a step in the middle would get a snapshot of a later state.
     * Must run on the EDT.
     *
     * @param nameBefore {@code s.action.toString()} as it was before the caller changed the action
     */
    void changed(Step s, String nameBefore) {
        unsaved = true;
        if (s.name == null || s.name.equals(nameBefore)) s.name = s.action.toString();
        int i = scenario.steps.indexOf(s);
        boolean beforeWait = i >= 0 && i + 1 < scenario.steps.size() && isWaitFor(scenario.steps.get(i + 1));
        golden.changed(s, beforeWait);
        Listener l = listener;
        if (l != null) l.stepUpdated(s);
    }

    /**
     * Swaps {@code s} with its neighbour (spec 7.3). The golden of both steps is wrong now: it goes, also a pending
     * snapshot. The mark "golden removed" means that a step needs a golden and has none because of the move. Both
     * swapped steps get it, and so does the step before them when it has no golden and is not pending. A checked step
     * that is directly before a WAIT_FOR step loses its golden and gets no mark: the player takes no snapshot there.
     * No effect at the list border. Must run on the EDT.
     *
     * @param delta -1 (up) or +1 (down)
     */
    void move(Step s, int delta) {
        unsaved = true;
        int i = scenario.steps.indexOf(s);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= scenario.steps.size()) return;
        Step other = scenario.steps.get(j);
        scenario.steps.set(i, other);
        scenario.steps.set(j, s);
        int low = Math.min(i, j);
        List<Step> checked = new ArrayList<Step>();
        if (low > 0) checked.add(scenario.steps.get(low - 1));
        checked.add(scenario.steps.get(low));
        checked.add(scenario.steps.get(low + 1));
        for (Step c : checked) {
            int k = scenario.steps.indexOf(c);
            boolean beforeWait = k + 1 < scenario.steps.size() && isWaitFor(scenario.steps.get(k + 1));
            boolean swapped = c == s || c == other;
            if (beforeWait) {
                golden.dropGolden(c, false);
            } else if (swapped) {
                golden.dropGolden(c, true);
            } else if (!hasSnapshot(c) && !isPending(c)) {
                golden.markRemoved(c);
            }
        }
        Listener l = listener;
        if (l != null) for (Step c : checked) l.stepUpdated(c);
    }

    boolean isPending(Step s) {
        return golden.isPending(s);
    }

    private static boolean isWaitFor(Step s) {
        return s.action != null && s.action.type == Action.Type.WAIT_FOR;
    }

    /** Sets the group label of {@code s}; blank text or null removes it. Must run on the EDT. */
    void setGroup(Step s, String group) {
        unsaved = true;
        String g = group == null ? "" : group.trim();
        s.group = g.isEmpty() ? null : g;
        Listener l = listener;
        if (l != null) l.stepUpdated(s);
    }

    /** Test hook: adds a step as the recorder does for a recorded action. Must run on the EDT. */
    Step addForTest(Action a) {
        add(a);
        return scenario.steps.get(scenario.steps.size() - 1);
    }

    void remove(Step s) {
        unsaved = true;
        scenario.steps.remove(s);
        golden.remove(s);
    }

    // ---- AWT events --------------------------------------------------------------------------

    @Override
    public void eventDispatched(AWTEvent event) {
        if (!recording || !(event.getSource() instanceof Component)) return;
        Component src = (Component) event.getSource();
        int id = event.getID();
        if (isSmokerUi(src)) {
            // The toolbar takes no focus, so the field gives no FOCUS_LOST: Pause and Save must not lose the typed text.
            if (id == MouseEvent.MOUSE_PRESSED && editing != null) flushText();
            return;
        }

        if (event instanceof WindowEvent) {
            if (id == WindowEvent.WINDOW_CLOSING) onWindowClosing((Window) src);
            return;
        }

        // An event of a cell edit records no other step; the edit gives one SET_CELL at its end (spec 6.4).
        final boolean cellEdit = cells.event(event, src);
        int stepsBefore = scenario.steps.size();
        final Step[] own = new Step[1];   // the first step that this event adds
        final EndKey endKey = cellEdit ? EndKey.of(event, src) : null;
        if (id == MouseEvent.MOUSE_PRESSED && editing != null && !SwingUtilities.isDescendingFrom(src, editing)) {
            // A target that takes no focus (menu item, toolbar button) gives the field no FOCUS_LOST.
            // Flush the typed text now, so that SET_TEXT comes before the click and has its own snapshot (F-21).
            flushText();
        }
        if (id == MouseEvent.MOUSE_PRESSED) selections.endKeyMove();   // F-37: a click ends a key move
        if (id == MouseEvent.MOUSE_PRESSED || id == KeyEvent.KEY_PRESSED || id == FocusEvent.FOCUS_GAINED) {
            // First input of the next step: the component has not processed it yet (F-21).
            golden.takePendingSnapshots(id == FocusEvent.FOCUS_GAINED);
        }
        boolean watched = cells.active();
        if (watched) {
            if (endKey != null) pendingEndKey = endKey;
            // The table processes the event after this listener: read the end of the edit in a later EDT task.
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    EndKey key = endKey != null ? endKey : pendingEndKey;
                    if (pendingEndKey == endKey) pendingEndKey = null;
                    endOfCellEdit(key);
                    if (stepOfEndInput == own[0]) stepOfEndInput = null;
                }
            });
        }
        if (cellEdit) return;
        if (event instanceof FocusEvent) {
            onFocus((FocusEvent) event, src);
        } else if (event instanceof KeyEvent) {
            onKey((KeyEvent) event, src);
        } else if (event instanceof MouseEvent) {
            onMouse((MouseEvent) event, src);
        }
        if (watched && scenario.steps.size() > stepsBefore) {
            own[0] = scenario.steps.get(stepsBefore);
            if (stepOfEndInput == null) stepOfEndInput = own[0];
        }
    }

    /** Watches the text of {@code c} from now on. Any other component, also a password field (F-19), gives no watch. */
    private void beginEdit(Component c) {
        editing = c instanceof JTextComponent && !(c instanceof JPasswordField) ? (JTextComponent) c : null;
        textAtFocusGain = editing == null ? null : editing.getText();
    }

    private void onFocus(FocusEvent e, Component src) {
        if (e.getID() == FocusEvent.FOCUS_GAINED && src instanceof JPasswordField) {
            // Do not record a password: the scenario file would contain it in plain text (F-19).
            // The warning comes at the first key that edits the field (onKey), not here: a dialog can give the
            // focus to a password field without input (Windows check of WP-09, 2026-11-23).
            if (editing != null) flushText();
            beginEdit(src);
            passwordWarned = false;
        } else if (e.getID() == FocusEvent.FOCUS_GAINED && src instanceof JTextComponent) {
            beginEdit(src);
        } else if (e.getID() == FocusEvent.FOCUS_LOST && src == editing) {
            flushText();
        }
    }

    /**
     * Adds SET_CELL when a cell edit ended with a new value (spec 6.4). A password field as editor gives the
     * warning and no step (F-19).
     *
     * <p>SET_CELL never gets a golden at record time (Ruling 7). The input that ends the edit acts before this task
     * runs: a check box toggles, Enter moves the selection, a button acts. So SET_CELL gets the mark "golden removed"
     * (run and approve), and the replay gives its golden.
     * <p>The input of a step can end the edit in its own action, for example a button whose action listener stops the
     * edit at the release. Its step is already in the list: SET_CELL goes directly before it (spec 6.4).
     * <p>Enter or Tab of the edit that moved the selection of the table comes after SET_CELL as a KEY step with the
     * normal snapshot, so that the replay moves the selection too.
     *
     * <p>An earlier event of the same EDT task can find the end first (F-28, F-29), so the place comes from
     * {@link #stepOfEndInput} and not from the event of this check.
     *
     * @param endKey the Enter or Tab key of the edit, or null
     */
    private void endOfCellEdit(EndKey endKey) {
        if (!recording) return;   // start() drops an edit that ended during the pause
        CellEditTracker.Edit e = cells.check();
        if (e == null) return;
        if (e.password) {
            say("password field: a table cell edit is not recorded. Add a SET_CELL step by hand, or set the value outside the scenario.");
            return;
        }
        Step s = newStep(Action.setCell(Locators.resolve(e.table), e.row, e.column, e.value));
        int at = stepOfEndInput == null ? -1 : scenario.steps.indexOf(stepOfEndInput);
        boolean last = at < 0;
        if (last) at = scenario.steps.size();
        addWithoutGolden(at, s);
        if (endKey == null || endKey.table != e.table || !endKey.moved()) return;
        if (last) add(endKey.key);
        else addWithoutGolden(at + 1, newStep(endKey.key));   // a later input acted already: its state is gone
    }

    private void addWithoutGolden(int at, Step s) {
        unsaved = true;
        scenario.steps.add(at, s);
        golden.markRemoved(s);
        Listener l = listener;
        if (l != null) l.stepAdded(s);
    }

    /** Emits SET_TEXT if the focused text component changed since focus gain. */
    private void flushText() {
        if (editing == null) return;
        String now = editing.getText();
        if (!Locators.eq(now, textAtFocusGain)) {
            JSpinner spinner = spinnerOf(editing);
            if (spinner == null) {
                JComboBox<?> cb = SelectionGestures.comboOfEditor(editing);   // F-32: the inner field does not commit its text
                add(Action.setText(Locators.resolve(cb != null ? cb : editing), now));
            } else if (spinner.getEditor() instanceof JSpinner.DefaultEditor) {
                spinnerValue(spinner, now, false);    // the locator is the spinner, not the field (spec 6.5)
            } else {
                customSpinner(spinner);
            }
            textAtFocusGain = now;
        }
    }

    private static JSpinner spinnerOf(Component c) {
        return (JSpinner) SwingUtilities.getAncestorOfClass(JSpinner.class, c);
    }

    /**
     * Records the value of a spinner as SET_TEXT. With {@code merge} (arrow click), the recorder changes the last step
     * when it is a SET_TEXT on the same spinner; else it adds a step.
     */
    private void spinnerValue(JSpinner spinner, String text, boolean merge) {
        Locator l = Locators.resolve(spinner);
        int n = scenario.steps.size();
        Step last = n == 0 ? null : scenario.steps.get(n - 1);
        if (merge && last != null && last.action.type == Action.Type.SET_TEXT && last.action.locator != null
                && last.action.locator.toString().equals(l.toString())) {
            if (Locators.eq(last.action.value, text)) return;
            String nameBefore = last.action.toString();
            last.action.value = text;
            changed(last, nameBefore);
            return;
        }
        add(Action.setText(l, text));
    }

    /**
     * An arrow button of a spinner (spec 6.5): no CLICK. The editor field has the new text after Swing processed the
     * event, so the recorder reads it in a later EDT task.
     */
    private void onSpinnerArrow(final JSpinner spinner) {
        if (!(spinner.getEditor() instanceof JSpinner.DefaultEditor)) {
            customSpinner(spinner);
            return;
        }
        final JTextComponent field = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
        final String before = field.getText();
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (!recording) return;
                String now = field.getText();
                if (Locators.eq(now, before)) return;     // for example an arrow at the limit
                if (field == editing) textAtFocusGain = now;     // no second step at the focus loss
                spinnerValue(spinner, now, true);
            }
        });
    }

    /** A spinner with a custom editor: the replay cannot set its value (spec 6.5). The status text comes once. */
    private void customSpinner(JSpinner spinner) {
        if (spinnersSaid.add(spinner)) say("spinner with a custom editor: the value is not recorded");
    }

    private void onKey(KeyEvent e, Component src) {
        if (e.getID() == KeyEvent.KEY_RELEASED) {
            selections.onSelectionKeyRelease(src);
            return;
        }
        if (e.getID() != KeyEvent.KEY_PRESSED) return;
        int code = e.getKeyCode();
        boolean modifier = (e.getModifiersEx() & (KeyEvent.CTRL_DOWN_MASK | KeyEvent.ALT_DOWN_MASK | KeyEvent.META_DOWN_MASK)) != 0;
        if (src instanceof JPasswordField && !passwordWarned && editsText(e, modifier)) {
            passwordWarned = true;
            say("password field: typing is not recorded. Add a SET_TEXT step by hand, or set the value outside the scenario.");
        }
        boolean special = code == KeyEvent.VK_ENTER || code == KeyEvent.VK_ESCAPE || code == KeyEvent.VK_TAB
                || code == KeyEvent.VK_DELETE || (code >= KeyEvent.VK_F1 && code <= KeyEvent.VK_F12);
        boolean modifierKey = code == KeyEvent.VK_CONTROL || code == KeyEvent.VK_ALT || code == KeyEvent.VK_SHIFT || code == KeyEvent.VK_META;
        if (SelectionGestures.selects(src) && !modifierKey && (SelectionGestures.selectionKey(e) || !modifier && !special)) {
            // F-37: a key that can move the selection (or a letter of the search of a list or tree) gives no KEY step.
            // The release reads the selection; a changed one gives a SELECT.
            selections.keyPressed(src);
            return;
        }
        if (!modifier && !special) return;
        if (modifierKey) return;
        if (src == editing) {
            flushText();               // text first, then the key (e.g. ENTER in a field)
            golden.takePendingSnapshots(false);    // the field has not processed the key yet: this is the state after typing
        }
        // Only a named component (real or automatic name) is a KEY target; else the key goes to the focus owner.
        Locator target = Locators.nameOf(src) != null ? Locators.resolve(src) : null;
        String vk = vkName(code);
        if (vk == null) return;
        Action a = Action.key(vk, e.getModifiersEx());
        a.locator = target;
        add(a);
    }

    /** True for a key that changes the text of a field: a printable character, Backspace or Delete. */
    static boolean editsText(KeyEvent e, boolean modifier) {
        int code = e.getKeyCode();
        if (code == KeyEvent.VK_BACK_SPACE || code == KeyEvent.VK_DELETE) return true;
        char ch = e.getKeyChar();
        return !modifier && ch != KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(ch);
    }

    private static java.util.Map<Integer, String> VK_NAMES;

    /** "ENTER", "F5", … — the names KeyStroke.getKeyStroke("pressed X") understands (locale independent). */
    static synchronized String vkName(int code) {
        if (VK_NAMES == null) {
            VK_NAMES = new java.util.HashMap<Integer, String>();
            for (java.lang.reflect.Field f : KeyEvent.class.getFields()) {
                if (f.getName().startsWith("VK_") && f.getType() == int.class) {
                    try {
                        Integer v = f.getInt(null);
                        if (!VK_NAMES.containsKey(v)) VK_NAMES.put(v, f.getName().substring(3));
                    } catch (IllegalAccessException ignored) {
                    }
                }
            }
        }
        return VK_NAMES.get(code);
    }

    private void onMouse(MouseEvent e, Component src) {
        final Component target = interactiveAncestor(src);
        if (e.getButton() == MouseEvent.BUTTON3) {
            // Spec 6.3: the press records the right-click on each platform; isPopupTrigger is not read.
            if (e.getID() != MouseEvent.MOUSE_PRESSED) return;
            Component on = target != null ? target : src;
            Action a = target == null ? SelectionGestures.headerClick(src, e.getPoint()) : null;
            if (a != null) {
                a.button = 3;
                add(a);
                return;
            }
            a = Action.click(Locators.resolve(on));
            a.button = 3;
            Places.fill(a, on, SwingUtilities.convertPoint(src, e.getPoint(), on));
            add(a);
            return;
        }
        if (e.getButton() != MouseEvent.BUTTON1) return;
        if (src instanceof AbstractButton && spinnerOf(src) != null) {
            // The spinner changes its value in the button action at the release; auto-repeat changes it while the
            // button stays pressed (spec 6.5). The recorder reads the value after the press and after the release.
            if (e.getID() == MouseEvent.MOUSE_PRESSED || e.getID() == MouseEvent.MOUSE_RELEASED) onSpinnerArrow(spinnerOf(src));
            return;
        }
        JComboBox<?> combo = SelectionGestures.comboOfClick(src);
        if (combo != null) {
            // F-32: the popup closes at the release, so a pick in the list gives no MOUSE_CLICKED.
            if (e.getID() == MouseEvent.MOUSE_RELEASED) selections.onComboRelease(combo, src instanceof JList);
            return;
        }
        if (actsOnRelease(target)) {
            if (firesActionOnRelease(e, target)) add(Action.click(Locators.resolve(target)));
            return;
        }
        if (SelectionGestures.selects(target)) {
            // F-37: a drag gives no MOUSE_CLICKED, and Shift or the menu key change the selection at the press. The
            // release sees the end state of each. Only the second click of a double-click goes on (spec 6.2).
            if (e.getID() == MouseEvent.MOUSE_PRESSED) selections.pressed(target);
            boolean adds = e.isShiftDown() || e.isControlDown() || e.isMetaDown();
            boolean onRow = e.getClickCount() == 1
                    && SelectionGestures.onRow(target, SwingUtilities.convertPoint(src, e.getPoint(), target));
            if (e.getID() == MouseEvent.MOUSE_RELEASED) selections.onSelectionRelease(target, adds, onRow);
            // A cell edit that starts at the press (a check box cell) takes the release: the click reads the selection.
            if (e.getID() == MouseEvent.MOUSE_CLICKED && selections.pressedOn(target)) {
                selections.onSelectionRelease(target, adds, onRow);
            }
            if (e.getID() != MouseEvent.MOUSE_CLICKED || e.getClickCount() != 2) return;
        }
        if (e.getID() != MouseEvent.MOUSE_CLICKED) return;
        boolean second = e.getClickCount() == 2;
        if (target == null) {
            Action a = SelectionGestures.headerClick(src, e.getPoint());
            if (a == null) a = Action.click(Locators.resolve(src));
            if (second) doubleClick(a);
            else add(a);
            return;
        }
        if (target instanceof JTextComponent) return;          // typing is captured as SET_TEXT
        if (target instanceof AbstractButton) {
            add(Action.click(Locators.resolve(target)));
            return;
        }
        Point p = SwingUtilities.convertPoint(src, e.getPoint(), target);
        if (target instanceof JTable || target instanceof JList || target instanceof JTree) {
            if (second) {
                // Spec 6.2: the second click adds a CLICK with the place; the first click gave the SELECT.
                final Action a = Action.click(Locators.resolve(target));
                a.count = 2;
                if (!Places.fill(a, target, p)) return;
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        if (target instanceof JTable && ((JTable) target).isEditing()) return;   // SET_CELL replaces it (6.4)
                        add(a);
                    }
                });
                return;
            }
        }
        // Selections: read the new state after Swing has processed the click.
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                Action a = new Action();
                a.type = Action.Type.SELECT;
                if (target instanceof JTabbedPane) {
                    a.locator = Locators.resolve(target);
                    a.value = String.valueOf(((JTabbedPane) target).getSelectedIndex());
                } else {
                    a = Action.click(Locators.resolve(target));
                }
                if (a.value == null || !"-1".equals(a.value)) add(a);
            }
        });
    }

    /** The pick of a combo box sets the text of its editor: no SET_TEXT at the focus loss. Must run on the EDT. */
    void comboPicked(JComboBox<?> cb) {
        if (editing != null && SelectionGestures.comboOfEditor(editing) == cb) textAtFocusGain = editing.getText();
    }

    /**
     * F-33: the user closes a window. A close that the application does in code gives no step: the step before it does the
     * close again. The last frame ends the application: no step.
     */
    private void onWindowClosing(Window w) {
        if (!sentByTheQueue(new Throwable().getStackTrace())) return;
        if (!(w instanceof Dialog) && !anotherFrameShows(w)) return;
        if (editing != null) flushText();
        golden.takePendingSnapshots(false);
        Action a = new Action();
        a.type = Action.Type.CLOSE_WINDOW;
        a.locator = new Locator();
        a.locator.windowTitle = Locators.keyOf(w);
        add(a);
    }

    /**
     * True when the event queue sent the event itself, as for the close button. Application code that sends it runs in
     * the dispatch of another component event or of an InvocationEvent. EventQueue.getCurrentEvent does not tell: a
     * nested dispatch sets it. Code that posts the event to the queue looks like the close button.
     */
    static boolean sentByTheQueue(StackTraceElement[] stack) {
        int dispatches = 0;
        for (StackTraceElement f : stack) {
            String c = f.getClassName(), m = f.getMethodName();
            if (c.equals("java.awt.event.InvocationEvent")) return false;
            if (c.equals("java.awt.EventQueue") && m.equals("dispatchEvent")) return dispatches == 1;
            if (c.equals("java.awt.Component") && m.equals("dispatchEvent")) dispatches++;
        }
        return false;
    }

    private static boolean anotherFrameShows(Window w) {
        for (Window o : Window.getWindows()) {
            if (o != w && o instanceof Frame && o.isShowing() && !isSmokerUi(o)) return true;
        }
        return false;
    }

    /**
     * The second click on a component with no interactive ancestor (spec 6.2). If the last step is the plain click of
     * the first click, it becomes a double-click and is pending again: its snapshot showed the state between the two
     * clicks. Else a new step comes; no earlier step changes.
     */
    private void doubleClick(Action a) {
        Step last = scenario.steps.isEmpty() ? null : scenario.steps.get(scenario.steps.size() - 1);
        if (last != null && last.action != null && last.action.type == Action.Type.CLICK && last.action.count == null
                && last.action.button == null && !last.action.hasPlace() && Locators.eq(last.action.column, a.column)
                && sameLocator(last.action.locator, a.locator)) {
            String before = last.action.toString();
            last.action.count = 2;
            changed(last, before);
            return;
        }
        a.count = 2;
        add(a);
    }

    static boolean sameLocator(Locator a, Locator b) {
        if (a == null || b == null) return a == b;
        return Locators.eq(a.name, b.name) && Locators.eq(a.windowTitle, b.windowTitle)
                && Locators.eq(a.className, b.className) && Locators.eq(a.text, b.text)
                && Locators.eq(a.index, b.index) && Locators.eq(a.x, b.x) && Locators.eq(a.y, b.y);
    }

    /**
     * Buttons and menu items fire their action on MOUSE_RELEASED. If the action opens or closes a modal dialog,
     * no MOUSE_CLICKED arrives for the button (F-20), so the recorder records these on the release.
     * A JMenu only opens its menu and stays on MOUSE_CLICKED.
     */
    static boolean actsOnRelease(Component target) {
        return target instanceof AbstractButton && !(target instanceof JMenu);
    }

    /**
     * True if Swing fires the action of the button for this event. The AWT event listener sees the event before
     * the button, so the model still has the state of before the release. Must run on the EDT.
     */
    static boolean firesActionOnRelease(MouseEvent e, Component target) {
        if (e.getID() != MouseEvent.MOUSE_RELEASED || e.getButton() != MouseEvent.BUTTON1) return false;
        if (!actsOnRelease(target) || !target.isEnabled()) return false;
        ButtonModel m = ((AbstractButton) target).getModel();
        if (target instanceof JMenuItem) return m.isArmed();
        return m.isArmed() && m.isPressed();
    }

    private static Component interactiveAncestor(Component c) {
        for (Component p = c; p != null && !(p instanceof Window); p = p.getParent()) {
            if (Locators.isInteractive(p)) return p;
        }
        return null;
    }

    static boolean isSmokerUi(Component c) {
        return Locators.isSmokerUi(c);
    }

    // ---- steps -------------------------------------------------------------------------------

    void add(Action a) {
        unsaved = true;
        Step s = newStep(a);
        scenario.steps.add(s);
        Listener l = listener;
        if (l != null) l.stepAdded(s);
        golden.addPending(s);
    }

    private Step newStep(Action a) {
        return new Step(String.format(Locale.ROOT, "s%03d", ++counter), a.toString(), a);
    }

    /**
     * Adds a WAIT_FOR step (WP-03, F-02). The player takes no snapshot of the step directly before a WAIT_FOR
     * (spec 6.4), so the recorder removes the snapshot of the current last step, taken or pending. Must run on the EDT.
     */
    void addWaitFor(Action a) {
        unsaved = true;
        if (!scenario.steps.isEmpty()) {
            Step last = scenario.steps.get(scenario.steps.size() - 1);
            golden.dropBeforeWaitFor(last);
            Listener l = listener;
            if (l != null) l.stepUpdated(last);
        }
        add(a);
    }

    private void say(String s) {
        SmokerAgent.log(s);
        Listener l = listener;
        if (l != null) l.status(s);
    }

    private static int numberOf(String id) {
        try {
            return Integer.parseInt(id.replaceAll("\\D", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
