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
import smoker.core.model.Scenario;
import smoker.core.model.Step;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** A recording in a running application: it starts with the reset step and ends idle (WP-15, R-82). */
public class StayRecordTest {

    /** A command for the reset: {@code exit <n>}. */
    public static final class Fake {
        public static void main(String[] args) {
            System.exit(Integer.parseInt(args[0]));
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private JFrame frame;
    private JTextField field;
    private Path ack;
    private Path appLock;
    private Path dir;
    private Path events;
    private Path stop;
    private Path end;
    private final AtomicInteger exits = new AtomicInteger();

    @Before
    public void setUp() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        waitForNoSmokerThread();
        AgentState.resetForTest();
        Conditions.resetForTest();
        Path root = tmp.getRoot().toPath();
        ack = root.resolve("ack.json");
        appLock = root.resolve("app.lock");
        dir = tmp.newFolder("rec").toPath();
        events = dir.resolve("events.jsonl");
        stop = root.resolve("stop-request");
        end = root.resolve("agent-end");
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
                frame = new JFrame("stay record test");
                frame.setName("demo.frame");
                field = new JTextField(10);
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
        call(map("mode", "idle", "appLock", appLock.toString()));
        assertTrue(answer().get("ok").getAsBoolean());
    }

    private static void waitForNoSmokerThread() throws InterruptedException {
        long limit = System.currentTimeMillis() + 5000;
        boolean any = true;
        while (any && System.currentTimeMillis() < limit) {
            any = false;
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                if (t.isAlive() && t.getName().startsWith("smoker-")) any = true;
            }
            if (any) Thread.sleep(50);
        }
    }

    @After
    public void tearDown() throws Exception {
        if (end == null) return;   // setUp skipped (no display) before it changed a state
        if (!Files.exists(end) && AgentState.state() == AgentState.State.JOB) {
            Files.write(stop, new byte[0]);
            long limit = System.currentTimeMillis() + 5000;
            while (!Files.exists(end) && System.currentTimeMillis() < limit) Thread.sleep(50);
        }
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

    private static void call(AgentConfig cfg) {
        AgentState.call(cfg, false);
    }

    private JsonObject answer() throws Exception {
        assertTrue("no answer file", Files.exists(ack));
        JsonObject o = new JsonParser().parse(new String(Files.readAllBytes(ack), StandardCharsets.UTF_8)).getAsJsonObject();
        Files.delete(ack);
        return o;
    }

    private static Locator named(String name) {
        Locator l = new Locator();
        l.name = name;
        return l;
    }

    private Path scenarioFile(String name, Step... steps) throws Exception {
        Scenario sc = new Scenario();
        sc.name = name;
        sc.quietMs = 100;
        sc.stepTimeoutMs = 5000;
        for (Step s : steps) sc.steps.add(s);
        Path file = tmp.getRoot().toPath().resolve(name + ".json");
        Json.write(file, sc);
        return file;
    }

    private static String command(int exitCode) {
        String java = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        return "\"" + java + "\" -cp \"" + System.getProperty("java.class.path") + "\" "
                + Fake.class.getName() + " " + exitCode;
    }

    /** Starts the recording and checks the answer. */
    private void start(String... kv) throws Exception {
        String[] all = new String[kv.length + 16];
        String[] base = {"mode", "record", "scenario.1", dir.resolve("draft").resolve("rec.json").toString(),
                "controlDir", dir.toString(), "stopFile", stop.toString(), "stay", "true",
                "endFile", end.toString(), "screenshots", "off", "stopTimeoutMs", "200"};
        System.arraycopy(base, 0, all, 0, base.length);
        System.arraycopy(kv, 0, all, base.length, kv.length);
        call(map(all));
        JsonObject a = answer();
        assertTrue(a.toString(), a.get("ok").getAsBoolean());
        assertEquals("job", a.get("state").getAsString());
    }

    private List<JsonObject> events() throws Exception {
        List<JsonObject> list = new ArrayList<JsonObject>();
        if (!Files.exists(events)) return list;
        for (String l : Files.readAllLines(events, StandardCharsets.UTF_8)) {
            if (!l.trim().isEmpty()) list.add(Json.parse(l).getAsJsonObject());
        }
        return list;
    }

    private List<String> phases() throws Exception {
        List<String> list = new ArrayList<String>();
        for (JsonObject e : events()) if ("phase".equals(e.get("t").getAsString())) list.add(e.get("phase").getAsString());
        return list;
    }

    private void awaitPhase(String phase) throws Exception {
        long limit = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < limit) {
            if (phases().contains(phase)) return;
            Thread.sleep(50);
        }
        throw new AssertionError("no phase " + phase + " in " + phases());
    }

    private static void awaitFile(Path file, long ms) throws Exception {
        long limit = System.currentTimeMillis() + ms;
        while (!Files.exists(file) && System.currentTimeMillis() < limit) Thread.sleep(50);
        assertTrue("no file " + file, Files.exists(file));
    }

    private JsonObject lastPhase() throws Exception {
        JsonObject found = null;
        for (JsonObject e : events()) if ("phase".equals(e.get("t").getAsString())) found = e;
        assertNotNull(found);
        return found;
    }

    private void sendCommand(String id, String cmd, String... kv) throws Exception {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("cmd", cmd);
        for (int i = 0; i < kv.length; i += 2) o.addProperty(kv[i], kv[i + 1]);
        smoker.core.io.JsonLines.append(dir.resolve("commands.jsonl"), o.toString());
    }

    private void awaitAnswer(String id) throws Exception {
        long limit = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < limit) {
            for (JsonObject e : events()) {
                if ("answer".equals(e.get("t").getAsString()) && id.equals(e.get("id").getAsString())) return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("no answer " + id);
    }

    private int stepCount() throws Exception {
        int n = 0;
        for (JsonObject e : events()) {
            if ("steps".equals(e.get("t").getAsString())) n = e.getAsJsonArray("steps").size();
        }
        return n;
    }

    private void clickGo() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                java.awt.Component b = frame.getContentPane().getComponent(1);
                int[] ids = {java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED,
                        java.awt.event.MouseEvent.MOUSE_CLICKED};
                for (int id : ids) {
                    int mods = id == java.awt.event.MouseEvent.MOUSE_PRESSED
                            ? java.awt.event.MouseEvent.BUTTON1_DOWN_MASK : 0;
                    b.dispatchEvent(new java.awt.event.MouseEvent(b, id, System.currentTimeMillis(), mods, 5, 5, 1,
                            false, java.awt.event.MouseEvent.BUTTON1));
                }
            }
        });
    }

    @Test
    public void theRecordingStartsWithTheResetStep() throws Exception {
        final javax.swing.JDialog[] dialog = new javax.swing.JDialog[1];
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                dialog[0] = new javax.swing.JDialog(frame, "open", false);
                dialog[0].setName("demo.dialog");
                dialog[0].setSize(100, 100);
                dialog[0].setVisible(true);
            }
        });
        start();
        awaitPhase("ready");
        assertEquals("[resetting, ready]", phases().toString());
        assertEquals("hello", events().get(0).get("t").getAsString());
        assertFalse(dialog[0].isShowing());
    }

    @Test
    public void aFailedResetCommandGivesPhaseFailed() throws Exception {
        start("resetCommand.1", command(1));
        awaitFile(end, 20000);
        JsonObject last = lastPhase();
        assertEquals("failed", last.get("phase").getAsString());
        assertTrue(last.get("error").getAsString(), last.get("error").getAsString().startsWith("reset: "));
        assertFalse(phases().contains("ready"));
        assertEquals(AgentState.State.IDLE, AgentState.state());
        assertEquals(0, exits.get());
    }

    @Test
    public void noMainWindowGivesPhaseFailed() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame.setVisible(false);
            }
        });
        Path scenario = dir.resolve("draft").resolve("rec.json");
        Files.createDirectories(scenario.getParent());
        Scenario sc = new Scenario();
        sc.name = "rec";
        sc.startupTimeoutMs = 500;
        Json.write(scenario, sc);
        start();
        awaitFile(end, 20000);
        JsonObject last = lastPhase();
        assertEquals("failed", last.get("phase").getAsString());
        assertEquals("no main window shows", last.get("error").getAsString());
        assertFalse(phases().contains("ready"));
        assertEquals(AgentState.State.IDLE, AgentState.state());
    }

    @Test
    public void aLogHitInTheResetStepDoesNotFail() throws Exception {
        Path reset = scenarioFile("reset", new Step("s001", "go", Action.click(named("demo.go"))));
        start("resetScenario", reset.toString());
        awaitPhase("ready");
        assertFalse(phases().contains("failed"));
    }

    @Test
    public void theStopFileEndsTheRecordingNotTheJvm() throws Exception {
        JvmPicture before = JvmPicture.take();
        start();
        awaitPhase("ready");
        sendCommand("c1", "record");
        awaitAnswer("c1");
        clickGo();
        long limit = System.currentTimeMillis() + 10000;
        while (stepCount() < 1 && System.currentTimeMillis() < limit) Thread.sleep(50);
        assertEquals(events().toString(), 1, stepCount());
        Files.write(stop, new byte[0]);
        awaitFile(end, 10000);
        assertEquals("stopping", lastPhase().get("phase").getAsString());
        assertEquals(0, exits.get());
        assertEquals(AgentState.State.IDLE, AgentState.state());
        long after = events().size();
        clickGo();
        Thread.sleep(500);
        assertEquals(after, events().size());
        long wait = System.currentTimeMillis() + 5000;
        String diff = before.diff(JvmPicture.take());
        while (!diff.isEmpty() && System.currentTimeMillis() < wait) {
            Thread.sleep(50);
            diff = before.diff(JvmPicture.take());
        }
        assertEquals("", diff);
    }

    @Test
    public void leaveEndsARecordingAndTheNextJobStarts() throws Exception {
        JvmPicture before = JvmPicture.take();
        start();
        awaitPhase("ready");
        call(map("mode", "leave"));
        assertTrue(answer().get("ok").getAsBoolean());
        awaitFile(end, 10000);
        assertEquals(0, exits.get());
        long wait = System.currentTimeMillis() + 5000;
        String diff = before.diff(JvmPicture.take());
        while (!diff.isEmpty() && System.currentTimeMillis() < wait) {
            Thread.sleep(50);
            diff = before.diff(JvmPicture.take());
        }
        assertEquals("", diff);
    }
}
