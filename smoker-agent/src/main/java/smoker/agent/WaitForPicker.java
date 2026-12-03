package smoker.agent;

import smoker.core.model.Action;
import smoker.core.model.Locator;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The select mode and the dialog of the toolbar button {@code Wait for…} (WP-03, F-02, spec 6.5).
 * In select mode a transparent glass pane covers each application window: the click that selects a component does not
 * reach the application, and the recorder pauses. Only a component with a name (real or unique automatic) is accepted.
 * All methods run on the EDT.
 */
final class WaitForPicker {

    /** What the picker needs from its owner: the Swing toolbar or the browser control (WP-13). */
    interface Host {
        void showStatus(String text);
        void setRecEnabled(boolean enabled);
        void hover(Component c);
        void unhover();
        /** The click selected a named component. */
        void selected(Locator l, Component c);
    }

    private final Host host;
    private final Recorder recorder;
    /** Test seam: when set, it is called with the accepted locator after select mode ends, instead of {@code host.selected}. */
    Consumer<Locator> opener;
    /**
     * True (the toolbar): a select puts back the recording state before {@code host.selected}. False (the browser
     * control, WP-13): the recorder stays paused after the select; the host puts the state back after its form.
     */
    boolean restartOnSelect = true;

    private final List<Covered> covered = new ArrayList<Covered>();
    private boolean on;
    private boolean wasRecording;

    /** An application window under a select-mode glass pane, with its own glass pane to restore. */
    private static final class Covered {
        final RootPaneContainer window;
        final Component oldGlass;
        final boolean oldVisible;

        Covered(RootPaneContainer window) {
            this.window = window;
            this.oldGlass = window.getGlassPane();
            this.oldVisible = oldGlass.isVisible();
        }
    }

    /**
     * ESC cancels select mode. The application window has the focus: a dispatcher takes the key before the application
     * gets it (a dialog could close) and before the recorder sees it.
     */
    private final KeyEventDispatcher escape = new KeyEventDispatcher() {
        @Override
        public boolean dispatchKeyEvent(KeyEvent e) {
            if (!on || e.getID() != KeyEvent.KEY_PRESSED || e.getKeyCode() != KeyEvent.VK_ESCAPE) return false;
            cancel();
            return true;
        }
    };

    WaitForPicker(Host host, Recorder recorder) {
        this.host = host;
        this.recorder = recorder;
    }

    boolean selectModeOn() {
        return on;
    }

    /** The button action: turns select mode on, or cancels it. */
    void toggle() {
        if (on) cancel();
        else start();
    }

    private void start() {
        on = true;
        wasRecording = recorder.isRecording();
        if (wasRecording) recorder.pause();
        host.setRecEnabled(false);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(escape);
        for (Window w : Window.getWindows()) {
            if (!w.isShowing() || !(w instanceof RootPaneContainer) || Recorder.isSmokerUi(w)) continue;
            RootPaneContainer rpc = (RootPaneContainer) w;
            covered.add(new Covered(rpc));
            rpc.setGlassPane(glassPane(rpc));
            rpc.getGlassPane().setVisible(true);
        }
        host.showStatus("Wait for: click a named component (ESC cancels)");
    }

    void cancel() {
        stop(true);
        host.showStatus("Wait for: cancelled");
    }

    /** Ends the select mode without the status text "cancelled" and without a start of the recorder. */
    void endKeepPaused() {
        if (on) stop(false);
    }

    private void stop(boolean restart) {
        on = false;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(escape);
        for (Covered c : covered) {
            c.window.setGlassPane(c.oldGlass);
            c.oldGlass.setVisible(c.oldVisible);
        }
        covered.clear();
        host.unhover();
        host.setRecEnabled(true);
        if (restart && wasRecording) recorder.start();
    }

    private JComponent glassPane(final RootPaneContainer rpc) {
        final JPanel glass = new JPanel();
        glass.setOpaque(false);
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                Component c = componentAt(rpc, glass, e.getPoint());
                if (c != null) host.hover(c);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() != MouseEvent.BUTTON1) return;
                Component c = componentAt(rpc, glass, e.getPoint());
                if (c != null) select(c);
            }
        };
        glass.addMouseListener(m);
        glass.addMouseMotionListener(m);
        return glass;
    }

    private static Component componentAt(RootPaneContainer rpc, Component glass, Point p) {
        Point q = SwingUtilities.convertPoint(glass, p, rpc.getContentPane());
        return SwingUtilities.getDeepestComponentAt(rpc.getContentPane(), q.x, q.y);
    }

    private void select(Component c) {
        Locator l = Locators.resolve(c);
        String refused = RecorderToolbar.refusal(l);
        if (refused != null) {
            String proposal = proposalFor(c);
            host.showStatus(refused + ": " + (proposal != null ? proposal : l + " (give it a name with setName)"));
            return;
        }
        stop(restartOnSelect);
        if (opener != null) opener.accept(l);
        else host.selected(l, c);
    }

    /** The name that {@link NameProposer} proposes for {@code c}, as in the lint entry of the snapshot (WP-09). */
    static String proposalFor(Component c) {
        AutoNames.Hit hit = AutoNames.of(c);
        String viewClass;
        if (hit != null) {
            viewClass = hit.name.substring(1, hit.name.length() - hit.field.length() - 1);
        } else {
            Class<?> app = SnapshotTaker.applicationAncestor(c);
            if (app == null) return null;
            viewClass = AutoNames.simpleName(app);
        }
        NameProposer.Proposal p = NameProposer.propose(viewClass, c, hit == null ? null : hit.field,
                Locators.textOf(c), Locators.labelOf(c));
        return p == null ? null : p.name;
    }

    /** The timeout in ms; empty or the default gives null (the scenario then omits it). */
    static Long timeoutOf(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return null;
        long ms;
        try {
            ms = Long.parseLong(t);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("timeout \"" + t + "\" is not a number of ms");
        }
        if (ms <= 0) throw new IllegalArgumentException("timeout must be more than 0 ms");
        return ms == Action.DEFAULT_WAIT_TIMEOUT_MS ? null : ms;
    }
}
