package smoker.agent;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.model.Action;
import smoker.core.model.Locator;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Step;

import javax.swing.JFrame;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** R-85: what a job installs, the job removes. */
public class RemovalTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private PrintStream savedOut;
    private PrintStream savedErr;
    private Thread.UncaughtExceptionHandler savedHandler;
    private String savedProp;

    /** A tailer of an earlier test ends at its next poll: wait, so the first picture has no foreign thread. */
    private static void waitForNoTailer() throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        boolean any = true;
        while (any && System.currentTimeMillis() < end) {
            any = false;
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                if (t.isAlive() && t.getName().startsWith("smoker-tail-")) any = true;
            }
            if (any) Thread.sleep(50);
        }
    }

    @Before
    public void save() throws Exception {
        waitForNoTailer();
        savedOut = System.out;
        savedErr = System.err;
        savedHandler = Thread.getDefaultUncaughtExceptionHandler();
        savedProp = System.getProperty("sun.awt.exception.handler");
    }

    @After
    public void restore() {
        System.setOut(savedOut);
        System.setErr(savedErr);
        Thread.setDefaultUncaughtExceptionHandler(savedHandler);
        if (savedProp == null) System.clearProperty("sun.awt.exception.handler");
        else System.setProperty("sun.awt.exception.handler", savedProp);
    }

    private AgentConfig config() throws Exception {
        AgentConfig cfg = new AgentConfig();
        cfg.logFiles.add(tmp.newFile("app.log").toPath());
        cfg.out = tmp.newFolder("out").toPath();
        cfg.screenshots = false;
        cfg.exitWhenDone = false;
        return cfg;
    }

    @Test
    public void installThenUninstallLeavesTheJvmAsItWas() throws Exception {
        AgentConfig cfg = config();
        JvmPicture before = JvmPicture.take();
        Observations obs = new Observations(cfg);
        obs.install(cfg);
        assertFalse("the install must change something", before.equals(JvmPicture.take()));
        obs.uninstall();
        waitForNoTailer(); // the tailer thread ends at its next poll
        assertEquals("", before.diff(JvmPicture.take()));
    }

    @Test
    public void aTeeThatTheApplicationReplacedIsNotPutBack() throws Exception {
        AgentConfig cfg = config();
        Observations obs = new Observations(cfg);
        obs.install(cfg);
        PrintStream tee = System.out;
        PrintStream other = new PrintStream(new ByteArrayOutputStream());
        System.setOut(other);
        obs.uninstall();
        assertSame(other, System.out);
        tee.println("ERROR something broke");
        tee.flush();
        assertTrue(obs.takeHits(Long.MIN_VALUE, Long.MAX_VALUE).isEmpty());
    }

    @Test
    public void anUncaughtHandlerThatTheApplicationReplacedStays() throws Exception {
        AgentConfig cfg = config();
        Observations obs = new Observations(cfg);
        obs.install(cfg);
        Thread.UncaughtExceptionHandler other = new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
            }
        };
        Thread.setDefaultUncaughtExceptionHandler(other);
        obs.uninstall();
        assertSame(other, Thread.getDefaultUncaughtExceptionHandler());
    }

    @Test
    public void theOldValueOfTheAwtPropertyComesBack() throws Exception {
        AgentConfig cfg = config();
        System.setProperty("sun.awt.exception.handler", "x.Y");
        Observations obs = new Observations(cfg);
        obs.install(cfg);
        assertEquals(Observations.EdtExceptionHandler.class.getName(), System.getProperty("sun.awt.exception.handler"));
        obs.uninstall();
        assertEquals("x.Y", System.getProperty("sun.awt.exception.handler"));
        System.clearProperty("sun.awt.exception.handler");
        Observations second = new Observations(cfg);
        second.install(cfg);
        second.uninstall();
        assertNull(System.getProperty("sun.awt.exception.handler"));
    }

    @Test
    public void aTeeInPassThroughKeepsTheBytes() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Observations obs = new Observations(new AgentConfig());
        ConsoleTee tee = obs.tee(new PrintStream(bytes, true, "UTF-8"), StandardCharsets.UTF_8, "stdout");
        tee.passThrough();
        tee.println("ERROR x");
        assertEquals("ERROR x" + System.lineSeparator(), new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        assertEquals(0, tee.threads());
        assertTrue(obs.takeHits(Long.MIN_VALUE, Long.MAX_VALUE).isEmpty());
    }

    @Test
    public void clearStaticsResetsTheStatics() throws Exception {
        Locators.useWindowKeys(new WindowKeys(java.util.Collections.singletonList(new smoker.core.model.WindowKey("A.*", "fixed"))));
        assertEquals("fixed", Locators.keyOfTitle("Abc"));
        AutoNames.enable(true);
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                AutoNames.of(new nametest.BarPanel().okButton()); // fills the cache
            }
        });
        assertTrue("the cache must hold an entry", AutoNames.cacheSize() > 0);
        SmokerAgent.OBS = new Observations(new AgentConfig());
        SmokerAgent.clearStatics();
        try {
            assertNull(SmokerAgent.observations());
            assertFalse(AutoNames.enabled());
            assertEquals(0, AutoNames.cacheSize());
            assertEquals("Abc", Locators.keyOfTitle("Abc"));
        } finally {
            AutoNames.enable(true);
            SmokerAgent.OBS = null;
        }
    }

    @Test
    public void aFreshPlayJobWithoutExitLeavesNoHook() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        final JFrame[] frame = new JFrame[1];
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame[0] = new JFrame("removal");
                JTextField f = new JTextField(10);
                f.setName("removal.field");
                frame[0].add(f);
                frame[0].pack();
                frame[0].setVisible(true);
            }
        });
        try {
            AgentConfig cfg = config();
            Scenario sc = new Scenario();
            sc.name = "one";
            sc.quietMs = 100;
            sc.stepTimeoutMs = 5000;
            sc.startupTimeoutMs = 10000;
            Locator l = new Locator();
            l.name = "removal.field";
            sc.steps.add(new Step("s001", "type", Action.setText(l, "a")));
            Path file = tmp.getRoot().toPath().resolve("one.json");
            Json.write(file, sc);
            cfg.scenarios.add(file);
            JvmPicture before = JvmPicture.take();
            Observations obs = new Observations(cfg);
            obs.install(cfg);
            EdtWatchdog watchdog = new EdtWatchdog(5000);
            Session session = new Session(cfg, obs, watchdog, AppStopper.SYSTEM);
            session.run();
            Thread.sleep(1000);
            RunResult r = Json.read(cfg.out.resolve("one").resolve("run-result.json"), RunResult.class);
            assertTrue(String.valueOf(r.status), r.status == RunResult.Status.PASS || r.status == RunResult.Status.NO_GOLDEN);
            assertEquals("", before.diff(JvmPicture.take()));
            assertFalse("the hook must be gone", Runtime.getRuntime().removeShutdownHook(session.hook()));
        } finally {
            Locators.useWindowKeys(new WindowKeys(null));
            AutoNames.enable(true);
            SwingUtilities.invokeAndWait(new Runnable() {
                public void run() {
                    frame[0].dispose();
                }
            });
        }
    }
}
