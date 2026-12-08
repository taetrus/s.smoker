package smoker.agent;

import smoker.core.model.RunResult;

import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Frame;
import java.awt.Window;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * The stable conditions of a run (WP-07, R-34): locale, time zone, look and feel and size of the main window from
 * the agent configuration. {@link #applyEarly} runs in {@code premain} and loads no Swing or AWT class; the code
 * that touches the UI is in the nested class {@link Ui}, which loads only when it is used.
 */
final class Conditions {

    /** Time limit of one EDT task of this class. */
    private static final long EDT_WAIT_MS = 5000;

    /** The window size was applied in this JVM. */
    private static volatile boolean sizeApplied;

    private Conditions() {}

    /** On the premain thread, before the application starts: sets the defaults and the system properties. */
    static void applyEarly(AgentConfig cfg) {
        if (cfg.locale != null) {
            Locale l = cfg.locale;
            Locale.setDefault(l);
            System.setProperty("user.language", l.getLanguage());
            setOrClear("user.country", l.getCountry());
            setOrClear("user.variant", l.getVariant());
            SmokerAgent.log("locale=" + l.toLanguageTag());
        }
        if (cfg.timeZone != null) {
            TimeZone.setDefault(cfg.timeZone);
            System.setProperty("user.timezone", cfg.timeZone.getID());
            SmokerAgent.log("timeZone=" + cfg.timeZone.getID());
        }
        if (cfg.lookAndFeel != null) {
            System.setProperty("swing.defaultlaf", cfg.lookAndFeel);
            SmokerAgent.log("lookAndFeel=" + cfg.lookAndFeel);
        }
    }

    /** An empty value removes the property: the old country of the command line must not stay with a new language. */
    private static void setOrClear(String key, String value) {
        if (value.isEmpty()) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    /**
     * Sets the size of the first main window, one time for each JVM. Call off the EDT, after the main window shows.
     * Does nothing when the size is not set or no main window shows.
     */
    static void applyWindowSize(AgentConfig cfg) {
        if (cfg.windowWidth <= 0 || cfg.windowHeight <= 0 || sizeApplied) return;
        if (Ui.applySize(cfg.windowWidth, cfg.windowHeight)) {
            sizeApplied = true;
            SmokerAgent.log("windowSize=" + cfg.windowWidth + "x" + cfg.windowHeight);
        }
    }

    /**
     * A job in the running application (spec 7.3): sets the size of the first main window when the key is set and
     * the size differs, at each job. Call off the EDT, after the main window shows.
     */
    static void applyWindowSizeForJob(AgentConfig cfg) {
        if (cfg.windowWidth <= 0 || cfg.windowHeight <= 0) return;
        if (Ui.applySizeIfDiffers(cfg.windowWidth, cfg.windowHeight)) {
            SmokerAgent.log("windowSize=" + cfg.windowWidth + "x" + cfg.windowHeight);
        }
    }

    /** One text for each of {@code locale}, {@code timeZone} and {@code lookAndFeel} that is set (spec 7.3). */
    static java.util.List<String> stayWarnings(AgentConfig cfg) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (cfg.locale != null) out.add(notApplied("locale"));
        if (cfg.timeZone != null) out.add(notApplied("timeZone"));
        if (cfg.lookAndFeel != null) out.add(notApplied("lookAndFeel"));
        return out;
    }

    private static String notApplied(String key) {
        return key + ": not applied, the application was already up";
    }

    /** Writes the actual conditions to the result and a warning for each configured value that differs. Call off the EDT. */
    static void describe(AgentConfig cfg, RunResult r) {
        describe(cfg, r, Ui.read());
    }

    /** @param ui the value of {@link Ui#read}; null when the EDT gave no answer: then no look and feel or window size warning */
    static void describe(AgentConfig cfg, RunResult r, String[] ui) {
        r.locale = Locale.getDefault().toLanguageTag();
        r.timeZone = TimeZone.getDefault().getID();
        if (cfg.stay) {
            r.warnings.addAll(stayWarnings(cfg)); // the keys were not applied: no comparison
        } else {
            if (cfg.locale != null) warn(r, "locale", r.locale, cfg.locale.toLanguageTag());
            if (cfg.timeZone != null) warn(r, "time zone", r.timeZone, cfg.timeZone.getID());
        }
        if (ui == null) return;
        r.lookAndFeel = ui[0];
        r.windowSize = ui[1];
        if (cfg.lookAndFeel != null && !cfg.stay) warn(r, "look and feel", r.lookAndFeel, cfg.lookAndFeel);
        if (cfg.windowWidth > 0) warn(r, "window size", r.windowSize, cfg.windowWidth + "x" + cfg.windowHeight);
    }

    private static void warn(RunResult r, String what, String actual, String configured) {
        if (configured.equals(actual)) return;
        r.warnings.add(what + " is " + (actual == null ? "none" : actual) + ", not the configured " + configured);
    }

    /** For tests: the next {@link #applyWindowSize} sets the size again. */
    static void resetForTest() {
        sizeApplied = false;
    }

    /** The EDT part. A separate class: {@code premain} must not load AWT or Swing classes. */
    private static final class Ui {

        /** @return true when a main window got the size */
        static boolean applySize(final int w, final int h) {
            Boolean maximized = onEdt(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    Window win = mainWindow();
                    if (win == null) return null;
                    Frame f = (Frame) win; // Player.isMainWindow accepts only a Frame
                    if ((f.getExtendedState() & Frame.MAXIMIZED_BOTH) == 0) return Boolean.FALSE;
                    f.setExtendedState(Frame.NORMAL);
                    return Boolean.TRUE;
                }
            });
            if (maximized == null) return false;
            // The window manager restores the old bounds after the state change: set the size after that.
            if (maximized.booleanValue()) Quiescence.await(400, EDT_WAIT_MS);
            Boolean done = onEdt(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    Window win = mainWindow();
                    if (win == null) return Boolean.FALSE;
                    win.setSize(w, h);
                    return Boolean.TRUE;
                }
            });
            Quiescence.await(400, EDT_WAIT_MS);
            return done != null && done.booleanValue();
        }

        /** @return true when a main window got the size; false when it has the size or no main window shows */
        static boolean applySizeIfDiffers(final int w, final int h) {
            Boolean same = onEdt(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    Window win = mainWindow();
                    return win == null ? null : Boolean.valueOf(win.getWidth() == w && win.getHeight() == h);
                }
            });
            if (same == null || same.booleanValue()) return false;
            return applySize(w, h);
        }

        /** @return {class name of the look and feel or null, size of the first main window or null}; null when the EDT does not answer */
        static String[] read() {
            return onEdt(new Callable<String[]>() {
                @Override
                public String[] call() {
                    LookAndFeel laf = UIManager.getLookAndFeel();
                    Window win = mainWindow();
                    return new String[] {laf == null ? null : laf.getClass().getName(),
                            win == null ? null : win.getWidth() + "x" + win.getHeight()};
                }
            });
        }

        /** On the EDT: the first main window, or null. */
        private static Window mainWindow() {
            for (Window w : Window.getWindows()) if (Player.isMainWindow(w)) return w;
            return null;
        }

        /**
         * Runs the task on the EDT and waits at most {@link #EDT_WAIT_MS}, as {@link Player#mainWindowShown}: a
         * modal dialog of the application or a blocked EDT does not block the caller. Null on a timeout or a failure.
         */
        private static <T> T onEdt(Callable<T> c) {
            FutureTask<T> task = new FutureTask<T>(c);
            SwingUtilities.invokeLater(task);
            try {
                return task.get(EDT_WAIT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                task.cancel(false);
                Thread.currentThread().interrupt();
                return null;
            } catch (Exception e) { // timeout or failure
                task.cancel(false);
                SmokerAgent.log("conditions: no answer of the EDT: " + e);
                return null;
            }
        }
    }
}
