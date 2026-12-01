package smoker.agent;

import java.awt.Component;
import java.awt.Dialog;
import java.awt.Window;

/**
 * Tells if a modal dialog blocks a window (F-34). The replay acts on components in code, so the block that stops a real
 * mouse does not stop it. The rules are those of {@code Dialog.shouldBlock} and {@code Dialog.modalShow} of the JDK, which
 * are not public. Call on the EDT.
 */
final class ModalGuard {

    private ModalGuard() {}

    /** @throws IllegalStateException when a modal dialog blocks the window of {@code c} */
    static void check(Component c) {
        Dialog d = blockerOf(Locators.logicalWindowOf(c));
        if (d != null) throw new IllegalStateException(message(d));
    }

    static String message(Dialog d) {
        return "blocked by the dialog \"" + Locators.keyOf(d) + "\"";
    }

    /** The modal dialog that blocks {@code w}, or null. */
    static Dialog blockerOf(Window w) {
        if (w == null) return null;
        for (Window o : Window.getWindows()) {
            if (o instanceof Dialog && inScope((Dialog) o, w) && !excused((Dialog) o, w)) return (Dialog) o;
        }
        return null;
    }

    /** True when {@code w} is in the scope of the modal dialog, without a look at the other dialogs. */
    private static boolean inScope(Dialog d, Window w) {
        if (!d.isShowing() || !d.isModal() || isSmokerUi(d) || owns(d, w)) return false;
        switch (d.getModalityType()) {
            case DOCUMENT_MODAL:
                if (excluded(w, Dialog.ModalExclusionType.APPLICATION_EXCLUDE)) return owns(w, d);
                return root(d) == root(w);
            case APPLICATION_MODAL:
                return !excluded(w, Dialog.ModalExclusionType.APPLICATION_EXCLUDE);
            case TOOLKIT_MODAL:
                return !excluded(w, Dialog.ModalExclusionType.TOOLKIT_EXCLUDE);
            default:
                return false;
        }
    }

    /**
     * True when {@code w} is, or belongs to, a modal dialog that blocks {@code d}: a blocked dialog does not block the
     * windows of its blocker. Two dialogs of one owner are each in the scope of the other. The later one blocks the
     * earlier one, but the show order is not known. A blocked dialog is never active, so an active {@code d} is the later.
     */
    private static boolean excused(Dialog d, Window w) {
        for (Window o : Window.getWindows()) {
            if (o == d || !(o instanceof Dialog) || !owns(o, w)) continue;
            Dialog e = (Dialog) o;
            if (!inScope(e, d)) continue;
            if (!inScope(d, e)) return true;
            int rank = e.getModalityType().compareTo(d.getModalityType());
            if (rank > 0 || rank == 0 && !d.isActive()) return true;
        }
        return false;
    }

    /** True when {@code w} is {@code owner} or one of the windows below it. */
    private static boolean owns(Window owner, Window w) {
        for (Window o = w; o != null; o = o.getOwner()) if (o == owner) return true;
        return false;
    }

    private static Window root(Window w) {
        while (w.getOwner() != null) w = w.getOwner();
        return w;
    }

    private static boolean excluded(Window w, Dialog.ModalExclusionType type) {
        for (Window o = w; o != null; o = o.getOwner()) {
            Dialog.ModalExclusionType t = o.getModalExclusionType();
            if (t != null && t.compareTo(type) >= 0) return true;
        }
        return false;
    }

    private static boolean isSmokerUi(Window w) {
        return w.getName() != null && w.getName().startsWith(SnapshotTaker.SMOKER_WINDOW_PREFIX);
    }
}
