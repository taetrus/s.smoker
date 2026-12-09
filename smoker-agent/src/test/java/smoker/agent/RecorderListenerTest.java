package smoker.agent;

import org.junit.Test;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@link RecorderControl#close} sets the listener to null on the EDT while another thread can call
 * {@link Recorder#pause} (Windows CI run 47687607486: a NullPointerException in {@code Recorder.say}).
 */
public class RecorderListenerTest {

    @Test
    public void aListenerThatAnotherThreadClearsGivesNoError() throws Exception {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", "x.json");
        m.put("screenshots", "off");
        final Recorder r = new Recorder(AgentConfig.fromMap(m, "test"), new Scenario(), new HashMap<String, Snapshot>());
        final Recorder.Listener l = new Recorder.Listener() {
            public void stepAdded(Step s) {
            }

            public void stepUpdated(Step s) {
            }

            public void status(String s) {
            }
        };
        final AtomicBoolean stop = new AtomicBoolean();
        Thread t = new Thread("listener-toggle") {
            public void run() {
                while (!stop.get()) {
                    r.setListener(l);
                    r.setListener(null);
                }
            }
        };
        PrintStream old = System.out;
        System.setOut(new PrintStream(new OutputStream() {
            public void write(int b) {
            }
        }));
        t.start();
        try {
            // On the old code (a check, then a second read) this failed within about 10 ms on macOS.
            for (int i = 0; i < 200000; i++) r.pause();
        } finally {
            stop.set(true);
            t.join();
            System.setOut(old);
            r.close();
        }
    }

    @Test
    public void closeRemovesTheAwtListenerAndStopsRecording() throws Exception {
        org.junit.Assume.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", "x.json");
        m.put("screenshots", "off");
        JvmPicture before = JvmPicture.take();
        Recorder r = new Recorder(AgentConfig.fromMap(m, "test"), new Scenario(), new HashMap<String, Snapshot>());
        r.start();
        org.junit.Assert.assertTrue(r.isRecording());
        org.junit.Assert.assertFalse("the listener must be added", before.equals(JvmPicture.take()));
        r.close();
        org.junit.Assert.assertFalse(r.isRecording());
        // a synthetic AWT event after the close: no listener sees it, so no step comes
        final int steps = r.scenario().steps.size();
        javax.swing.SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                javax.swing.JButton b = new javax.swing.JButton("x");
                b.setName("listener.x");
                java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new java.awt.event.MouseEvent(b,
                        java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 1, 1, 1, false));
            }
        });
        javax.swing.SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
            }
        });
        org.junit.Assert.assertEquals(steps, r.scenario().steps.size());
        Thread.sleep(300); // the snapshot thread ends
        org.junit.Assert.assertEquals("", before.diff(JvmPicture.take()));
    }
}
