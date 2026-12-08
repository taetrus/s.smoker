package smoker.agent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A play job in a running application: it runs and the agent goes idle again (WP-15, R-82). */
public class StayPlayTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private JFrame frame;
    private Path ack;
    private Path appLock;
    private Path out;
    private final AtomicInteger exits = new AtomicInteger();
    private int jobs;

    @Before
    public void setUp() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        waitForNoSmokerThread(); // the threads of the test before end a moment after its end file
        AgentState.resetForTest();
        Conditions.resetForTest();
        ack = tmp.getRoot().toPath().resolve("ack.json");
        appLock = tmp.getRoot().toPath().resolve("app.lock");
        out = tmp.newFolder("out").toPath();
        AgentState.exit = new AppStopper.Exit() {
            public void exit(int code) {
                exits.incrementAndGet();
            }

            public void halt(int code) {
                exits.incrementAndGet();
            }
        };
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame = new JFrame("stay test");
                frame.setName("demo.frame");
                JTextField field = new JTextField(10);
                field.setName("demo.name");
                JButton button = new JButton("Go");
                button.setName("demo.go");
                button.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        System.out.println("ERROR boom");
                    }
                });
                frame.getContentPane().setLayout(new java.awt.FlowLayout());
                frame.add(field);
                frame.add(button);
                frame.pack();
                frame.setVisible(true);
            }
        });
        call(idleConfig());
        assertTrue(answer().get("ok").getAsBoolean());
    }

    private static void waitForNoSmokerThread() throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        boolean any = true;
        while (any && System.currentTimeMillis() < end) {
            any = false;
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                if (t.isAlive() && t.getName().startsWith("smoker-")) any = true;
            }
            if (any) Thread.sleep(50);
        }
    }

    @After
    public void tearDown() throws Exception {
        AgentState.resetForTest();
        Locators.useWindowKeys(new WindowKeys(null));
        AutoNames.enable(true);
        if (frame == null) return;
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame.dispose();
            }
        });
    }

    private AgentConfig map(String... kv) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("ack", ack.toString());
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return AgentConfig.fromMap(m, "test");
    }

    private AgentConfig idleConfig() {
        return map("mode", "idle", "appLock", appLock.toString());
    }

    private static void call(AgentConfig cfg) {
        AgentState.call(cfg, false);
    }

    private JsonObject answer() throws Exception {
        assertTrue("no answer file", Files.exists(ack));
        JsonObject o = new JsonParser().parse(new String(Files.readAllBytes(ack), StandardCharsets.UTF_8)).getAsJsonObject();
        Files.delete(ack);
        return o;
    }

    private Path scenarioFile(String name, long startupMs, Step... steps) throws Exception {
        Scenario sc = new Scenario();
        sc.name = name;
        sc.quietMs = 100;
        sc.stepTimeoutMs = 5000;
        sc.startupTimeoutMs = startupMs;
        for (Step s : steps) sc.steps.add(s);
        Path file = tmp.getRoot().toPath().resolve(name + ".json");
        Json.write(file, sc);
        return file;
    }

    private static Locator named(String name) {
        Locator l = new Locator();
        l.name = name;
        return l;
    }

    private static Step setText(String id, String text) {
        return new Step(id, "type", Action.setText(named("demo.name"), text));
    }

    private static Step click(String id) {
        return new Step(id, "go", Action.click(named("demo.go")));
    }

    private static Step waitNever(String id) {
        return new Step(id, "wait", Action.waitFor(named("demo.name"), "text", "never", 60000L));
    }

    private Path endFile() {
        return tmp.getRoot().toPath().resolve("end-" + (++jobs));
    }

    /** Starts a job and checks the answer; the arguments are further keys. */
    private Path start(Path end, Path scenario, String... kv) throws Exception {
        String[] all = new String[kv.length + 12];
        all[0] = "mode";
        all[1] = "play";
        all[2] = "scenario.1";
        all[3] = scenario.toString();
        all[4] = "out";
        all[5] = out.toString();
        all[6] = "stay";
        all[7] = "true";
        all[8] = "endFile";
        all[9] = end.toString();
        all[10] = "screenshots";
        all[11] = "off";
        System.arraycopy(kv, 0, all, 12, kv.length);
        call(map(all));
        JsonObject a = answer();
        assertTrue(a.toString(), a.get("ok").getAsBoolean());
        assertEquals("job", a.get("state").getAsString());
        return end;
    }

    private static void awaitFile(Path file, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (!Files.exists(file) && System.currentTimeMillis() < end) Thread.sleep(50);
        assertTrue("no file " + file, Files.exists(file));
    }

    private RunResult result(String name) throws Exception {
        return Json.read(out.resolve(name).resolve("run-result.json"), RunResult.class);
    }

    private void awaitStep(String name, String stepId) throws Exception {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end) {
            Path f = out.resolve(name).resolve("run-result.json");
            if (Files.exists(f)) {
                try {
                    if (stepId.equals(Json.read(f, RunResult.class).currentStep)) return;
                } catch (Exception e) {
                    // the file is written again at this moment
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the step " + stepId + " did not start");
    }

    /** The threads of the job end a moment after the end file: wait for the picture. */
    private static void assertPicture(JvmPicture before) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        String diff = before.diff(JvmPicture.take());
        while (!diff.isEmpty() && System.currentTimeMillis() < end) {
            Thread.sleep(50);
            diff = before.diff(JvmPicture.take());
        }
        assertEquals("", diff);
    }

    private boolean lockIsHeld() throws Exception {
        FileChannel ch = FileChannel.open(appLock, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock l = ch.tryLock();
            if (l != null) {
                l.release();
                return false;
            }
            return true;
        } catch (OverlappingFileLockException e) {
            return true;
        } finally {
            ch.close();
        }
    }

    @Test
    public void theJobRunsAndTheAgentGoesIdle() throws Exception {
        Path file = scenarioFile("one", 10000, setText("s001", "Ada"));
        JvmPicture before = JvmPicture.take();
        Path end = start(endFile(), file);
        awaitFile(end, 20000);
        RunResult r = result("one");
        assertEquals(String.valueOf(r.error), RunResult.Status.NO_GOLDEN, r.status);
        assertEquals("reset", r.steps.get(0).stepId);
        for (RunResult.StepResult s : r.steps) assertFalse("startup".equals(s.stepId));
        assertTrue(r.sharedJvm);
        assertEquals(AgentState.State.IDLE, AgentState.state());
        assertEquals(0, exits.get());
        assertPicture(before);
    }

    @Test
    public void twoJobsGiveOneHitEach() throws Exception {
        Path file = scenarioFile("hit", 10000, click("s001"), setText("s002", "x"));
        for (int i = 0; i < 2; i++) {
            Path end = start(endFile(), file);
            awaitFile(end, 20000);
            RunResult r = result("hit");
            int hits = 0;
            for (RunResult.StepResult s : r.steps) {
                hits += s.logHits.size();
                if ("s001".equals(s.stepId)) assertEquals(1, s.logHits.size());
            }
            assertEquals("job " + i, 1, hits);
        }
    }

    @Test
    public void theStopFileEndsTheJobNotTheJvm() throws Exception {
        Path file = scenarioFile("stop", 10000, waitNever("s001"));
        Path stop = tmp.getRoot().toPath().resolve("stop-request");
        Path end = start(endFile(), file, "stopFile", stop.toString());
        awaitStep("stop", "s001");
        Files.write(stop, new byte[0]);
        awaitFile(end, 5000);
        assertEquals(0, exits.get());
        assertEquals("run stopped by the user", result("stop").error);
        assertEquals(AgentState.State.IDLE, AgentState.state());
    }

    @Test
    public void anOldAliveFileEndsTheJobNotTheJvm() throws Exception {
        Path one = scenarioFile("alive1", 10000, setText("s001", "a"));
        Path two = scenarioFile("alive2", 10000, setText("s001", "b"));
        Path alive = tmp.newFile("alive").toPath();
        Files.setLastModifiedTime(alive, FileTime.fromMillis(System.currentTimeMillis() - 11000));
        Path end = endFile();
        call(map("mode", "play", "scenario.1", one.toString(), "scenario.2", two.toString(), "out", out.toString(),
                "stay", "true", "endFile", end.toString(), "screenshots", "off", "aliveFile", alive.toString()));
        assertTrue(answer().get("ok").getAsBoolean());
        awaitFile(end, 20000);
        assertTrue(Files.exists(out.resolve("alive1").resolve("run-result.json")));
        assertFalse(Files.exists(out.resolve("alive2").resolve("run-result.json")));
        assertEquals(0, exits.get());
    }

    @Test
    public void aFatalErrorOfTheJobGoesToTheResult() throws Exception {
        Path file = tmp.getRoot().toPath().resolve("broken.json");
        Files.write(file, "this is not json".getBytes(StandardCharsets.UTF_8));
        Path end = start(endFile(), file);
        awaitFile(end, 20000);
        assertEquals(RunResult.Status.ERROR, result("broken").status);
        assertEquals(0, exits.get());
        assertEquals(AgentState.State.IDLE, AgentState.state());
    }

    @Test
    public void noMainWindowGivesError() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame.setVisible(false);
            }
        });
        Path file = scenarioFile("nowin", 500, setText("s001", "a"));
        Path end = start(endFile(), file);
        awaitFile(end, 20000);
        RunResult r = result("nowin");
        assertEquals(RunResult.Status.ERROR, r.status);
        assertEquals("no main window shows", r.error);
        assertEquals(0, exits.get());
    }

    @Test
    public void leaveDuringAJobEndsItAndFreesTheLock() throws Exception {
        Path file = scenarioFile("leave", 10000, waitNever("s001"));
        Path end = start(endFile(), file);
        awaitStep("leave", "s001");
        call(map("mode", "leave"));
        assertTrue(answer().get("ok").getAsBoolean());
        long limit = System.currentTimeMillis() + 2000;
        while (lockIsHeld() && System.currentTimeMillis() < limit) Thread.sleep(50);
        assertFalse(lockIsHeld());
        awaitFile(end, 5000);
        assertEquals("run stopped: the agent left", result("leave").error);
        assertEquals(0, exits.get());
    }

    @Test
    public void theEndOfAnAbortedJobDoesNotTouchTheNextJob() throws Exception {
        Path first = scenarioFile("abort1", 10000, waitNever("s001"));
        Path second = scenarioFile("abort2", 10000, waitNever("s001"));
        Path end1 = start(endFile(), first);
        awaitStep("abort1", "s001");
        call(map("mode", "leave"));
        assertTrue(answer().get("ok").getAsBoolean());
        call(idleConfig()); // at once: the old thread is still in its end
        assertTrue(answer().get("ok").getAsBoolean());
        start(endFile(), second);
        awaitStep("abort2", "s001");
        awaitFile(end1, 5000);
        Thread.sleep(300);
        assertEquals(AgentState.State.JOB, AgentState.state());
        assertTrue("the old end cleared the observations of the new job", SmokerAgent.OBS != null);
        call(map("mode", "leave"));
        assertTrue(answer().get("ok").getAsBoolean());
    }

    @Test
    public void aBadRegexRefusesTheJobAndTheAgentStaysIdle() throws Exception {
        Path file = scenarioFile("badre", 10000, setText("s001", "a"));
        call(map("mode", "play", "scenario.1", file.toString(), "out", out.toString(), "stay", "true",
                "screenshots", "off", "failRegex", "("));
        JsonObject a = answer();
        assertFalse(a.toString(), a.get("ok").getAsBoolean());
        assertFalse(a.get("error").getAsString().contains("Exception"));
        assertEquals(AgentState.State.IDLE, AgentState.state());
        awaitFile(start(endFile(), scenarioFile("after", 10000, setText("s001", "a"))), 20000);
    }

    @Test
    public void twoJobsAfterAnAbortLeaveTheJvmAsItWas() throws Exception {
        Path first = scenarioFile("pic1", 10000, waitNever("s001"));
        Path second = scenarioFile("pic2", 10000, setText("s001", "a"));
        JvmPicture before = JvmPicture.take();
        Path end1 = start(endFile(), first);
        awaitStep("pic1", "s001");
        call(map("mode", "leave"));
        assertTrue(answer().get("ok").getAsBoolean());
        call(idleConfig());
        assertTrue(answer().get("ok").getAsBoolean());
        Path end2 = start(endFile(), second);
        awaitFile(end1, 10000);
        awaitFile(end2, 20000);
        assertPicture(before);
    }

    @Test
    public void theEarlyKeysGiveWarningsAndDoNotApply() throws Exception {
        Locale old = Locale.getDefault();
        Path file = scenarioFile("early", 10000, setText("s001", "a"));
        Path end = start(endFile(), file, "locale", "tr-TR");
        awaitFile(end, 20000);
        assertEquals(old, Locale.getDefault());
        RunResult r = result("early");
        assertTrue(r.warnings.toString(), r.warnings.contains("locale: not applied, the application was already up"));
    }

    @Test
    public void windowSizeAppliesAtASecondJob() throws Exception {
        Path file = scenarioFile("size", 10000, setText("s001", "a"));
        awaitFile(start(endFile(), file, "windowSize", "800x600"), 20000);
        assertEquals("800x600", size());
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame.setSize(500, 400);
            }
        });
        assertEquals("500x400", size());
        awaitFile(start(endFile(), file, "windowSize", "800x600"), 20000);
        assertEquals("800x600", size());
    }

    private String size() throws Exception {
        final String[] s = new String[1];
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                s[0] = frame.getWidth() + "x" + frame.getHeight();
            }
        });
        return s[0];
    }

    @Test
    public void theRemovalGoesOnWhenTheEdtIsBusy() throws Exception {
        Path file = scenarioFile("busy", 10000, setText("s001", "a"));
        JvmPicture before = JvmPicture.take();
        final CountDownLatch latch = new CountDownLatch(1);
        Path end = start(endFile(), file);
        try {
            long limit = System.currentTimeMillis() + 20000;
            Path f = out.resolve("busy").resolve("run-result.json");
            while (System.currentTimeMillis() < limit) { // the last step is closed: block the EDT
                if (Files.exists(f)) {
                    try {
                        RunResult r = Json.read(f, RunResult.class);
                        if (r.currentStep == null && !r.steps.isEmpty()) break;
                    } catch (Exception e) {
                        // written again at this moment
                    }
                }
                Thread.sleep(10);
            }
            SwingUtilities.invokeLater(new Runnable() {
                public void run() {
                    try {
                        latch.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            awaitFile(end, 5000);
        } finally {
            latch.countDown();
        }
        assertEquals(AgentState.State.IDLE, AgentState.state());
        assertPicture(before);
    }
}
