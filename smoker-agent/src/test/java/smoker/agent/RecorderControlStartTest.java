package smoker.agent;

import com.google.gson.JsonObject;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.JsonLines;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The start of a recording with the key {@code controlDir} (WP-13, R-64, spec 7.1). Skipped without a display. */
public class RecorderControlStartTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path dir;
    private Path events;
    private Path stopFile;
    private AgentConfig cfg;
    private JFrame frame;
    private Closeable handle;
    private final List<String> exits = Collections.synchronizedList(new ArrayList<String>());
    private final AppStopper.Exit exit = new AppStopper.Exit() {
        public void exit(int code) {
            exits.add("exit(" + code + ")");
        }

        public void halt(int code) {
            exits.add("halt(" + code + ")");
        }
    };

    @Before
    public void setUp() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        dir = tmp.getRoot().toPath();
        events = dir.resolve("events.jsonl");
        stopFile = dir.resolve("stop-request");
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", dir.resolve("draft").resolve("start.json").toString());
        m.put("screenshots", "off");
        m.put("controlDir", dir.toString());
        m.put("stopFile", stopFile.toString());
        m.put("stopTimeoutMs", "200");
        cfg = AgentConfig.fromMap(m, "test");
    }

    @After
    public void tearDown() throws Exception {
        if (handle != null) handle.close();
        Locators.useWindowKeys(new WindowKeys(null));
        AutoNames.enable(true);
        if (frame != null) {
            SwingUtilities.invokeAndWait(new Runnable() {
                public void run() {
                    frame.dispose();
                }
            });
        }
    }

    private void showFrame() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame = new JFrame("App");
                frame.setSize(200, 100);
                frame.setVisible(true);
            }
        });
    }

    private Scenario scenario(long startupMs) {
        Scenario sc = new Scenario();
        sc.name = "start";
        sc.startupTimeoutMs = startupMs;
        return sc;
    }

    /** Runs the start on its own thread (as {@code smoker-main} does) and keeps the handle for the clean-up. */
    private Thread start(final long startupMs) {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    handle = SmokerAgent.recordWithControl(cfg, scenario(startupMs), new HashMap<String, Snapshot>(), exit);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        }, "test-start");
        t.start();
        return t;
    }

    private List<JsonObject> events() throws Exception {
        List<JsonObject> list = new ArrayList<JsonObject>();
        if (!Files.exists(events)) return list;
        for (String l : Files.readAllLines(events, StandardCharsets.UTF_8)) {
            if (!l.trim().isEmpty()) list.add(smoker.core.io.Json.parse(l).getAsJsonObject());
        }
        return list;
    }

    private List<JsonObject> eventsOf(String t) throws Exception {
        List<JsonObject> list = new ArrayList<JsonObject>();
        for (JsonObject e : events()) if (t.equals(e.get("t").getAsString())) list.add(e);
        return list;
    }

    private boolean hasPhase(String phase) throws Exception {
        for (JsonObject e : eventsOf("phase")) if (phase.equals(e.get("phase").getAsString())) return true;
        return false;
    }

    private void await(String what, long ms, java.util.concurrent.Callable<Boolean> c) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (!c.call()) {
            if (System.currentTimeMillis() > end) fail("not within " + ms + " ms: " + what + " " + events());
            Thread.sleep(25);
        }
    }

    private static boolean toolbarShows() {
        for (Window w : Window.getWindows()) {
            if (w.isShowing() && "smoker.toolbar".equals(w.getName())) return true;
        }
        return false;
    }

    @Test
    public void helloAndStartingComeBeforeTheFirstWindow() throws Exception {
        Thread t = start(60_000);   // no window shows: the start waits
        await("hello and starting", 1000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return !eventsOf("hello").isEmpty() && hasPhase("starting");
            }
        });
        assertEquals(1, eventsOf("hello").get(0).get("protocol").getAsInt());
        assertTrue(t.isAlive());
        Files.write(stopFile, new byte[0]);   // ends the wait
        t.join(5000);
    }

    @Test
    public void helloIsTheFirstLineOfTheFile() throws Exception {
        showFrame();
        start(5000);
        await("ready", 10_000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return hasPhase("ready");
            }
        });
        List<JsonObject> all = events();
        assertEquals("hello", all.get(0).get("t").getAsString());
        assertEquals("starting", all.get(1).get("phase").getAsString());
    }

    @Test
    public void aStopBeforeReadySendsNoReady() throws Exception {
        showFrame();
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", dir.resolve("draft").resolve("x.json").toString());
        m.put("screenshots", "off");
        m.put("controlDir", dir.toString());
        ControlEvents out = new ControlEvents(events);
        RecorderControl control = new RecorderControl(dir, out);
        try {
            control.stopping();
            Recorder r = new Recorder(AgentConfig.fromMap(m, "test"), new Scenario(), new HashMap<String, Snapshot>());
            try {
                control.ready(r);
                SwingUtilities.invokeAndWait(new Runnable() {
                    public void run() {
                    }
                });
            } finally {
                r.close();
            }
        } finally {
            control.close();
            out.close();
        }
        assertFalse(hasPhase("ready"));
    }

    @Test
    public void aStopFileBeforeTheFirstWindowStopsThroughAppStopper() throws Exception {
        Thread t = start(60_000);
        await("starting", 1000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return hasPhase("starting");
            }
        });
        Files.write(stopFile, new byte[0]);
        await("exit(0)", 5000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() {
                return exits.contains("exit(0)");
            }
        });
        await("phase stopping", 2000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return hasPhase("stopping");
            }
        });
        t.join(5000);
        assertFalse(t.isAlive());
    }

    @Test
    public void aStopFileAfterReadyStops() throws Exception {
        showFrame();
        Thread t = start(5000);
        await("ready", 10_000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return hasPhase("ready");
            }
        });
        t.join(5000);
        assertTrue(exits.isEmpty());
        Files.write(stopFile, new byte[0]);
        await("exit(0)", 5000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() {
                return exits.contains("exit(0)");
            }
        });
        await("phase stopping", 2000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return hasPhase("stopping");
            }
        });
    }

    @Test
    public void aliveComesEach2Seconds() throws Exception {
        showFrame();
        start(5000);
        await("two alive lines", 5000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return eventsOf("alive").size() >= 2;
            }
        });
        JsonObject a = eventsOf("alive").get(0);
        assertTrue(a.get("at").getAsLong() > 0);
        assertTrue(a.get("edt").getAsBoolean());
    }

    @Test
    public void aliveEdtIsFalseWhileTheEdtIsBusy() throws Exception {
        showFrame();
        start(5000);
        await("ready", 10_000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return hasPhase("ready");
            }
        });
        final int before = eventsOf("alive").size();
        final CountDownLatch busy = new CountDownLatch(1);
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                busy.countDown();
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        busy.await();
        await("alive with edt false", 6000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                List<JsonObject> a = eventsOf("alive");
                for (int i = before; i < a.size(); i++) if (!a.get(i).get("edt").getAsBoolean()) return true;
                return false;
            }
        });
    }

    @Test
    public void withControlDirNoToolbarShows() throws Exception {
        showFrame();
        start(5000);
        await("ready", 10_000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return hasPhase("ready");
            }
        });
        Thread.sleep(300);
        assertFalse(toolbarShows());
    }

    @Test
    public void withoutControlDirTheToolbarShows() throws Exception {
        showFrame();
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", dir.resolve("draft").resolve("plain.json").toString());
        m.put("screenshots", "off");
        AgentConfig plain = AgentConfig.fromMap(m, "test");
        handle = SmokerAgent.record(plain);
        await("toolbar", 5000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() {
                return toolbarShows();
            }
        });
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                for (Window w : Window.getWindows()) if ("smoker.toolbar".equals(w.getName())) w.dispose();
            }
        });
    }

    /** The present behavior of a fresh recording (WP-15 pins it): no main window at the time limit still gives ready. */
    @Test
    public void aFreshRecordingWithNoMainWindowStillGoesToReady() throws Exception {
        Thread t = start(300);
        t.join(10_000);
        await("ready", 10_000, new java.util.concurrent.Callable<Boolean>() {
            public Boolean call() throws Exception {
                return hasPhase("ready");
            }
        });
        assertTrue(hasPhase("ready"));
    }
}
