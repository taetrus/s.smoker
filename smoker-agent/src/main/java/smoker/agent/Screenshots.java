package smoker.agent;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Evidence screenshots (R-24). The windows of the application paint into the picture. The screen is not copied:
 * a window of another program is not in the picture, also when it covers the application (F-27).
 * Not in the picture: the title bar of the platform (only its text) and heavyweight AWT components.
 */
final class Screenshots {

    /** A blocked EDT gives no picture. The player goes on and reports the hang. */
    private static final long PAINT_TIMEOUT_MS = 2000;

    /** @return relative file name written, or null if unavailable. */
    String capture(Path dir, String baseName) {
        try {
            if (GraphicsEnvironment.isHeadless()) return null;
            final AtomicReference<BufferedImage> result = new AtomicReference<BufferedImage>();
            final CountDownLatch done = new CountDownLatch(1);
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    try {
                        result.set(paintWindows());
                    } catch (Throwable ignored) {
                        // evidence only
                    } finally {
                        done.countDown();
                    }
                }
            });
            if (!done.await(PAINT_TIMEOUT_MS, TimeUnit.MILLISECONDS) || result.get() == null) return null;
            Files.createDirectories(dir);
            String file = baseName + ".png";
            ImageIO.write(result.get(), "png", dir.resolve(file).toFile());
            return file;
        } catch (Throwable t) {
            return null;
        }
    }

    private static BufferedImage paintWindows() {
        Rectangle area = null;
        List<Window> windows = new ArrayList<Window>();
        for (Window w : Window.getWindows()) {
            if (!w.isShowing()) continue;
            if (w.getName() != null && w.getName().startsWith(SnapshotTaker.SMOKER_WINDOW_PREFIX)) continue;
            if (w instanceof Frame && (((Frame) w).getExtendedState() & Frame.ICONIFIED) != 0) continue;
            windows.add(w);
            area = area == null ? w.getBounds() : area.union(w.getBounds());
        }
        if (area == null) return null;
        area = area.intersection(desktop());
        if (area.isEmpty()) return null;
        BufferedImage img = new BufferedImage(area.width, area.height, BufferedImage.TYPE_INT_RGB);
        for (Window w : backToFront(windows)) {
            Graphics2D g = img.createGraphics();
            try {
                g.translate(w.getX() - area.x, w.getY() - area.y);
                g.clipRect(0, 0, w.getWidth(), w.getHeight());
                paintTitle(w, g);
                g.setColor(w.getForeground());
                g.setFont(w.getFont());
                w.paint(g);
            } catch (Throwable ignored) {
                // a component that cannot paint does not hide the other windows
            } finally {
                g.dispose();
            }
        }
        return img;
    }

    /** All screens: a window can be on a second one. */
    private static Rectangle desktop() {
        Rectangle all = new Rectangle();
        for (GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            all = all.union(d.getDefaultConfiguration().getBounds());
        }
        return all;
    }

    /**
     * Java gives no order of the windows on the screen. An owner is below its windows. The windows that belong to
     * the active window are in front. The other order is the order of creation.
     */
    private static List<Window> backToFront(List<Window> windows) {
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        Window front = active == null ? null : root(active);
        List<Window> sorted = new ArrayList<Window>();
        for (int pass = 0; pass < 2; pass++) {
            for (Window w : windows) {
                boolean inFront = front != null && root(w) == front;
                if (inFront != (pass == 1) || sorted.contains(w)) continue;
                addFamily(root(w), windows, sorted);
            }
        }
        return sorted;
    }

    private static void addFamily(Window w, List<Window> windows, List<Window> sorted) {
        if (windows.contains(w)) sorted.add(w);
        for (Window owned : w.getOwnedWindows()) addFamily(owned, windows, sorted);
    }

    private static Window root(Window w) {
        while (w.getOwner() != null) w = w.getOwner();
        return w;
    }

    private static void paintTitle(Window w, Graphics2D g) {
        Insets in = w.getInsets();
        String title = w instanceof Frame ? ((Frame) w).getTitle() : w instanceof Dialog ? ((Dialog) w).getTitle() : null;
        if (in.top == 0) return;
        g.setColor(Color.LIGHT_GRAY);
        g.fillRect(0, 0, w.getWidth(), w.getHeight());
        if (title == null) return;
        g.setColor(Color.BLACK);
        g.drawString(title, in.left + 8, in.top - 8);
    }
}
