package smoker.agent;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** F-27: a screenshot shows the windows of the application and nothing else. */
public class ScreenshotsTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final List<Window> windows = new ArrayList<Window>();

    @Before
    public void needsADisplay() {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
    }

    @After
    public void disposeWindows() throws Exception {
        Quiescence.onEdt(new Callable<Void>() {
            public Void call() {
                for (Window w : windows) w.dispose();
                return null;
            }
        });
    }

    @Test
    public void aWindowInFrontIsNotInThePicture() throws Exception {
        frame(Color.RED, 100, 100, 300, 200);
        Quiescence.onEdt(new Callable<Void>() {
            public Void call() {
                JWindow cover = new JWindow();
                windows.add(cover);
                cover.setName("smoker.cover"); // not a window of the application, as the window of another program
                cover.setAlwaysOnTop(true);
                cover.setContentPane(panel(Color.BLUE));
                cover.setBounds(80, 80, 400, 300);
                cover.setVisible(true);
                return null;
            }
        });
        Quiescence.await(200, 5000);
        BufferedImage img = capture();
        assertEquals(300, img.getWidth());
        assertEquals(200, img.getHeight());
        assertEquals(0, count(img, Color.BLUE));
        assertTrue("red pixels: " + count(img, Color.RED), count(img, Color.RED) > 30000);
    }

    @Test
    public void aDialogIsAboveItsOwner() throws Exception {
        final JFrame owner = frame(Color.RED, 100, 100, 400, 300);
        Quiescence.onEdt(new Callable<Void>() {
            public Void call() {
                JDialog d = new JDialog(owner, "dialog");
                windows.add(d);
                d.setContentPane(panel(Color.GREEN));
                d.setBounds(150, 150, 200, 150);
                d.setVisible(true);
                return null;
            }
        });
        Quiescence.await(200, 5000);
        BufferedImage img = capture();
        assertEquals(400, img.getWidth());
        assertEquals(Color.GREEN.getRGB(), img.getRGB(150, 130));
        assertTrue(count(img, Color.RED) > 30000);
    }

    @Test
    public void aComponentThatCannotPaintDoesNotHideTheOtherWindows() throws Exception {
        frame(Color.RED, 100, 100, 200, 150);
        Quiescence.onEdt(new Callable<Void>() {
            public Void call() {
                // shows nothing on the screen until the picture is taken: the exception stays in the capture
                JWindow w = new JWindow() {
                    @Override
                    public void paint(Graphics g) {
                        throw new IllegalStateException("paint");
                    }

                    @Override
                    public void update(Graphics g) {
                    }
                };
                windows.add(w);
                w.setBounds(400, 100, 100, 100);
                w.setIgnoreRepaint(true);
                w.setVisible(true);
                return null;
            }
        });
        assertTrue(count(capture(), Color.RED) > 15000);
    }

    @Test
    public void aBlockedEdtGivesNoPictureAndDoesNotBlockThePlayer() throws Exception {
        frame(Color.RED, 100, 100, 200, 150);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch blocked = new CountDownLatch(1);
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                blocked.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        assertTrue(blocked.await(5, TimeUnit.SECONDS));
        long t0 = System.nanoTime();
        String file;
        try {
            file = new Screenshots().capture(folder.getRoot().toPath(), "hang");
        } finally {
            release.countDown();
        }
        assertNull(file);
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0) < 10000);
        assertFalse(new java.io.File(folder.getRoot(), "hang.png").exists());
    }

    private JFrame frame(final Color color, final int x, final int y, final int width, final int height) throws Exception {
        JFrame f = Quiescence.onEdt(new Callable<JFrame>() {
            public JFrame call() {
                JFrame f = new JFrame("application");
                windows.add(f);
                f.setContentPane(panel(color));
                f.setBounds(x, y, width, height);
                f.setVisible(true);
                return f;
            }
        });
        Quiescence.await(200, 5000);
        return f;
    }

    private static JPanel panel(Color color) {
        JPanel p = new JPanel();
        p.setBackground(color);
        return p;
    }

    private BufferedImage capture() throws Exception {
        String file = new Screenshots().capture(folder.getRoot().toPath(), "shot");
        assertNotNull(file);
        return ImageIO.read(new java.io.File(folder.getRoot(), file));
    }

    private static int count(BufferedImage img, Color c) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) if (img.getRGB(x, y) == c.getRGB()) n++;
        }
        return n;
    }
}
