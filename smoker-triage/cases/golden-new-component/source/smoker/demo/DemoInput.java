package smoker.demo;

import java.awt.Component;
import java.awt.EventQueue;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.Charset;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Test input of the demo application (WP-13, R-64): {@code -Ddemo.inputFile=<file>}.
 * A daemon thread reads the file every 100 ms, from the last read position. It acts only on complete lines (UTF-8, tab-separated):
 * {@code click<TAB>name} and {@code type<TAB>name<TAB>text}. A click goes to the system event queue; the events of
 * {@code type} are given to the component on the EDT. The recorder of the agent sees both as input of a user.
 */
final class DemoInput implements Runnable {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final long FIND_WAIT_MS = 2000;

    private final File file;
    private long offset;
    private int lineNumber;

    DemoInput(File file) {
        this.file = file;
    }

    static void start(String path) {
        Thread t = new Thread(new DemoInput(new File(path)), "demo-input");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void run() {
        while (true) {
            try {
                poll();
                Thread.sleep(100);
            } catch (InterruptedException e) {
                return;
            } catch (IOException e) {
                System.err.println("[demo] input: " + e);
            }
        }
    }

    /** Reads the new complete lines and runs them. */
    void poll() throws IOException, InterruptedException {
        if (!file.isFile()) return;
        byte[] chunk;
        RandomAccessFile raf = new RandomAccessFile(file, "r");
        try {
            long len = raf.length();
            if (len <= offset) return;
            chunk = new byte[(int) (len - offset)];
            raf.seek(offset);
            raf.readFully(chunk);
        } finally {
            raf.close();
        }
        int end = -1;
        for (int i = chunk.length - 1; i >= 0; i--) {
            if (chunk[i] == '\n') {
                end = i;
                break;
            }
        }
        if (end < 0) return;
        offset += end + 1;
        String[] lines = new String(chunk, 0, end + 1, UTF8).split("\n", -1);
        for (int i = 0; i < lines.length - 1; i++) {
            String line = lines[i];
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            lineNumber++;
            if (line.isEmpty()) continue;
            try {
                if (runLine(line)) System.out.println("[demo] input: " + lineNumber + " done");
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                System.err.println("[demo] input: " + lineNumber + " failed: " + e);
            }
        }
    }

    /** Returns false when the line gave a message of its own. */
    private boolean runLine(String line) throws Exception {
        String[] f = line.split("\t", -1);
        if ("click".equals(f[0]) && f.length == 2) return click(f[1]);
        if ("type".equals(f[0]) && f.length == 3) return type(f[1], f[2]);
        System.err.println("[demo] input: " + lineNumber + " unknown line");
        return false;
    }

    private boolean click(String name) throws Exception {
        final Component c = find(name);
        if (c == null) return false;
        // The events go to the window, at the center of the component: Swing gives them to the component under the point,
        // as for a real click. So a visible glass pane (the select mode of Wait for) gets them first.
        final Window[] w = new Window[1];
        Point center = onEdt(new Callable<Point>() {
            @Override
            public Point call() {
                w[0] = javax.swing.SwingUtilities.getWindowAncestor(c);
                return w[0] == null ? null
                        : javax.swing.SwingUtilities.convertPoint(c, c.getWidth() / 2, c.getHeight() / 2, w[0]);
            }
        });
        if (center == null) {
            System.out.println("[demo] input: " + lineNumber + " no window " + name);
            return false;
        }
        EventQueue q = Toolkit.getDefaultToolkit().getSystemEventQueue();
        long now = System.currentTimeMillis();
        q.postEvent(new MouseEvent(w[0], MouseEvent.MOUSE_PRESSED, now, InputEvent.BUTTON1_DOWN_MASK, center.x, center.y, 1, false, MouseEvent.BUTTON1));
        q.postEvent(new MouseEvent(w[0], MouseEvent.MOUSE_RELEASED, now + 20, 0, center.x, center.y, 1, false, MouseEvent.BUTTON1));
        q.postEvent(new MouseEvent(w[0], MouseEvent.MOUSE_CLICKED, now + 20, 0, center.x, center.y, 1, false, MouseEvent.BUTTON1));
        return true;
    }

    /**
     * Gives the component the events of a user who types into it: {@code FOCUS_GAINED}, key pressed, typed and released for each
     * character, then {@code FOCUS_LOST}. They go through {@link KeyboardFocusManager#redispatchEvent}, so they reach the component
     * and the AWT event listeners (the recorder) without the keyboard focus of the OS. A JVM that a background process started
     * (Maven under Rex, a hosted runner job) does not always get that focus, not even after a real click.
     */
    private boolean type(String name, final String text) throws Exception {
        final Component c = find(name);
        if (c == null) return false;
        onEdt(new Callable<Void>() {
            @Override
            public Void call() {
                KeyboardFocusManager k = KeyboardFocusManager.getCurrentKeyboardFocusManager();
                k.redispatchEvent(c, new FocusEvent(c, FocusEvent.FOCUS_GAINED));
                for (int i = 0; i < text.length(); i++) {
                    char ch = text.charAt(i);
                    int code = KeyEvent.getExtendedKeyCodeForChar(ch);
                    long now = System.currentTimeMillis();
                    k.redispatchEvent(c, new KeyEvent(c, KeyEvent.KEY_PRESSED, now, 0, code, ch));
                    k.redispatchEvent(c, new KeyEvent(c, KeyEvent.KEY_TYPED, now, 0, KeyEvent.VK_UNDEFINED, ch));
                    k.redispatchEvent(c, new KeyEvent(c, KeyEvent.KEY_RELEASED, now, 0, code, ch));
                }
                k.redispatchEvent(c, new FocusEvent(c, FocusEvent.FOCUS_LOST));
                return null;
            }
        });
        return true;
    }

    /** The first showing component with this name; it retries for 2 s. Null gives a message on stdout. */
    private Component find(final String name) throws Exception {
        long end = System.currentTimeMillis() + FIND_WAIT_MS;
        while (true) {
            Component c = onEdt(new Callable<Component>() {
                @Override
                public Component call() {
                    for (Window w : Window.getWindows()) {
                        if (!w.isShowing()) continue;
                        if (w.getName() != null && w.getName().startsWith("smoker.")) continue;
                        Component hit = search(w, name);
                        if (hit != null) return hit;
                    }
                    return null;
                }
            });
            if (c != null) return c;
            if (System.currentTimeMillis() > end) break;
            Thread.sleep(50);
        }
        System.out.println("[demo] input: " + lineNumber + " no component " + name);
        return null;
    }

    private static Component search(Component c, String name) {
        if (name.equals(c.getName()) && c.isShowing()) return c;
        if (c instanceof java.awt.Container) {
            for (Component k : ((java.awt.Container) c).getComponents()) {
                Component hit = search(k, name);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private static <T> T onEdt(final Callable<T> call) throws InterruptedException, InvocationTargetException {
        final AtomicReference<T> out = new AtomicReference<T>();
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                try {
                    out.set(call.call());
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        return out.get();
    }
}
