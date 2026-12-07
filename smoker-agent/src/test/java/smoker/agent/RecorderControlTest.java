package smoker.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.io.JsonLines;
import smoker.core.model.Action;
import smoker.core.model.Locator;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.border.LineBorder;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The browser control of the recorder through the files of the record folder (WP-13, R-64, spec 7.2 and 7.3).
 * Skipped without a display (Linux: use xvfb-run).
 */
public class RecorderControlTest {

    private static final long ANSWER_MS = 5000;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path dir;
    private Path commands;
    private Path events;
    private JFrame frame;
    private JButton go;
    private JTextField field;
    private JLabel status;
    private JPasswordField pw;
    private JDialog dialog;
    private Recorder recorder;
    private ControlEvents out;
    private RecorderControl control;
    private KeyboardFocusManager previousFocusManager;
    private PrintStream previousOut;
    private ByteArrayOutputStream log;

    @Before
    public void setUp() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        dir = tmp.getRoot().toPath();
        commands = dir.resolve("commands.jsonl");
        events = dir.resolve("events.jsonl");
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame = new JFrame("Control");
                JPanel p = new JPanel();
                go = new JButton("Go");
                go.setName("t.go");
                go.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        status.setText("went");
                    }
                });
                field = new JTextField(10);
                field.setName("t.name");
                status = new JLabel("idle");
                status.setName("t.status");
                pw = new JPasswordField("secret42", 10);
                pw.setName("t.pw");
                p.add(go);
                p.add(field);
                p.add(status);
                p.add(pw);
                frame.getContentPane().add(p, BorderLayout.NORTH);
                frame.pack();
                frame.setVisible(true);
            }
        });
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", dir.resolve("draft").resolve("control.json").toString());
        m.put("screenshots", "off");
        recorder = new Recorder(AgentConfig.fromMap(m, "test"), new Scenario(), new HashMap<String, Snapshot>());
        out = new ControlEvents(events);
        control = new RecorderControl(dir, out);
        control.startReader(null, null);
    }

    @After
    public void tearDown() throws Exception {
        // Each step runs also when an earlier step throws: a frame that stays open, a focus manager or a System.out
        // that is not put back makes later test classes fail (Windows CI run 47687607486).
        try {
            if (control != null) control.close();
        } finally {
            try {
                if (recorder != null) {
                    recorder.close();
                    recorder.pause();
                }
            } finally {
                try {
                    if (out != null) out.close();
                } finally {
                    if (previousFocusManager != null) KeyboardFocusManager.setCurrentKeyboardFocusManager(previousFocusManager);
                    if (previousOut != null) System.setOut(previousOut);
                    if (frame != null) {
                        SwingUtilities.invokeAndWait(new Runnable() {
                            public void run() {
                                if (dialog != null) dialog.dispose();
                                frame.dispose();
                            }
                        });
                    }
                }
            }
        }
    }

    // ---- tests ---------------------------------------------------------------------------------

    @Test
    public void aCommandBeforeReadyIsRefused() throws Exception {
        JsonObject a = answer(send(cmd("record")));
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("the application still starts", a.get("error").getAsString());
        assertFalse(recorder.isRecording());
    }

    @Test
    public void recordAndPauseChangeTheMode() throws Exception {
        ready();
        JsonObject mode = last("mode");
        assertFalse(mode.get("recording").getAsBoolean());
        assertEquals("off", mode.get("picking").getAsString());
        assertOk(answer(send(cmd("record"))));
        assertTrue(recorder.isRecording());
        assertTrue(last("mode").get("recording").getAsBoolean());
        assertOk(answer(send(cmd("pause"))));
        assertFalse(recorder.isRecording());
        assertFalse(last("mode").get("recording").getAsBoolean());
    }

    @Test
    public void eachCommandGetsOneAnswer() throws Exception {
        ready();
        addStep("t.go");
        List<String> ids = new ArrayList<String>();
        ids.add(send(cmd("record")));
        ids.add(send(cmd("pause")));
        ids.add(send(cmd("rename", "step", "s001", "name", "first")));
        ids.add(send(cmd("nonsense")));
        ids.add(send(cmd("preview", "step", "s001")));
        ids.add(send(cmd("delete", "step", "s099")));
        for (String id : ids) answer(id);
        for (String id : ids) {
            int n = 0;
            for (JsonObject e : events()) {
                if ("answer".equals(e.get("t").getAsString()) && id.equals(e.get("id").getAsString())) n++;
            }
            assertEquals("answers of " + id, 1, n);
        }
    }

    @Test
    public void anErrorInACommandStillGetsAnAnswer() throws Exception {
        ready();
        control.commandHook = new Runnable() {
            public void run() {
                throw new AssertionError("boom");
            }
        };
        JsonObject a = answer(send(cmd("record")));
        assertFalse(a.toString(), a.get("ok").getAsBoolean());
        assertTrue(a.toString(), a.get("error").getAsString().contains("boom"));
        control.commandHook = null;
        assertOk(answer(send(cmd("pause"))));   // the EDT and the reader go on
    }

    @Test
    public void anUnknownCommandIsRefused() throws Exception {
        ready();
        JsonObject a = answer(send(cmd("fly")));
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("unknown command fly", a.get("error").getAsString());
    }

    @Test
    public void aWrongFieldTypeIsRefused() throws Exception {
        ready();
        addStep("t.go");
        addStep("t.status");
        JsonObject a = answer(send(cmd("move", "step", "s001", "delta", "x")));
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("delta must be -1 or 1", a.get("error").getAsString());
        assertEquals("s001", recorder.scenario().steps.get(0).id);
    }

    @Test
    public void aStepIdThatIsNotInTheListIsRefused() throws Exception {
        ready();
        addStep("t.go");
        JsonObject a = answer(send(cmd("rename", "step", "s099", "name", "x")));
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("no step s099", a.get("error").getAsString());
    }

    @Test
    public void aLineWithoutAnIdGetsNoAnswerAndALogLine() throws Exception {
        captureLog();
        ready();
        JsonLines.append(commands, "{\"cmd\":\"record\"}");
        JsonLines.append(commands, "not json");
        String id = send(cmd("pause"));
        answer(id);
        int answers = 0;
        for (JsonObject e : events()) if ("answer".equals(e.get("t").getAsString())) answers++;
        assertEquals("only the line with an id gets an answer", 1, answers);
        assertFalse("the line without an id did not act", recorder.isRecording());
        String text = new String(log.toByteArray(), StandardCharsets.UTF_8);
        int dropped = 0;
        for (String l : text.split("\n")) if (l.startsWith("[smoker] control: dropped")) dropped++;
        assertEquals(text, 2, dropped);
    }

    @Test
    public void aLineWithoutALineEndActsWhenItIsComplete() throws Exception {
        ready();
        String id = UUID.randomUUID().toString().replace("-", "");
        String line = "{\"id\":\"" + id + "\",\"cmd\":\"record\"}";
        Files.write(commands, line.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        Thread.sleep(400);   // four polls of the reader
        assertNull("no answer before the line end", findAnswer(id));
        assertFalse(recorder.isRecording());
        Files.write(commands, "\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        assertOk(answer(id));
        assertTrue(recorder.isRecording());
    }

    @Test
    public void commandsActInTheOrderOfTheFile() throws Exception {
        ready();
        addStep("t.go");
        send(cmd("rename", "step", "s001", "name", "a"));
        String second = send(cmd("rename", "step", "s001", "name", "b"));
        assertOk(answer(second));
        assertEquals("b", recorder.scenario().steps.get(0).name);
        assertEquals("b", stepEntry(last("steps"), "s001").get("name").getAsString());
    }

    @Test
    public void renameGroupMoveDeleteChangeTheSteps() throws Exception {
        ready();
        addStep("t.go");
        addStep("t.status");
        addStep("t.name");
        assertOk(answer(send(cmd("rename", "step", "s001", "name", "Open"))));
        assertEquals("Open", stepEntry(last("steps"), "s001").get("name").getAsString());
        assertOk(answer(send(cmd("group", "step", "s001", "group", "Start"))));
        assertEquals("Start", stepEntry(last("steps"), "s001").get("group").getAsString());
        assertOk(answer(send(cmd("move", "step", "s001", "delta", 1))));
        assertEquals("[s002, s001, s003]", ids(last("steps")).toString());
        assertOk(answer(send(cmd("delete", "step", "s003"))));
        assertEquals("[s002, s001]", ids(last("steps")).toString());
        assertOk(answer(send(cmd("group", "step", "s001", "group", ""))));
        assertNull(stepEntry(last("steps"), "s001").get("group"));
        JsonObject refused = answer(send(cmd("rename", "step", "s001", "name", "  ")));
        assertEquals("the name is empty", refused.get("error").getAsString());
        JsonObject border = answer(send(cmd("move", "step", "s002", "delta", -1)));
        assertFalse(border.get("ok").getAsBoolean());
        assertEquals("[s002, s001]", ids(last("steps")).toString());
    }

    @Test
    public void aRecordedClickGivesAStepsEventAndThenItsGoldenOk() throws Exception {
        ready();
        assertOk(answer(send(cmd("record"))));
        click(go);
        JsonObject first = awaitEvent("steps", new Predicate<JsonObject>() {
            public boolean test(JsonObject e) {
                return e.getAsJsonArray("steps").size() == 1;
            }
        });
        JsonObject entry = first.getAsJsonArray("steps").get(0).getAsJsonObject();
        assertEquals("CLICK", entry.get("type").getAsString());
        assertTrue(entry.get("action").getAsString(), entry.get("action").getAsString().contains("t.go"));
        awaitEvent("steps", new Predicate<JsonObject>() {
            public boolean test(JsonObject e) {
                JsonArray a = e.getAsJsonArray("steps");
                return a.size() == 1 && "ok".equals(a.get(0).getAsJsonObject().get("golden").getAsString());
            }
        });
    }

    @Test
    public void unsavedIsTrueAfterAStepAndFalseAfterSave() throws Exception {
        ready();
        assertFalse(last("steps").get("unsaved").getAsBoolean());
        Step s = addStep("t.go");
        awaitSnapshot(s);
        awaitEvent("steps", new Predicate<JsonObject>() {
            public boolean test(JsonObject e) {
                return e.get("unsaved").getAsBoolean() && e.getAsJsonArray("steps").size() == 1;
            }
        });
        String id = send(cmd("save"));
        JsonObject a = answer(id);
        assertOk(a);
        JsonObject data = a.getAsJsonObject("data");
        assertEquals(1, data.get("steps").getAsInt());
        assertEquals(1, data.get("snapshots").getAsInt());
        assertNotNull(data.get("lint"));
        assertTrue(data.get("message").getAsString(), data.get("message").getAsString().startsWith("saved "));
        JsonObject steps = last("steps");
        assertFalse(steps.get("unsaved").getAsBoolean());
        assertEquals(id, steps.get("saveId").getAsString());
        assertTrue(Files.exists(dir.resolve("draft").resolve("control.json")));
    }

    @Test
    public void pauseKeepsTheTypedText() throws Exception {
        previousFocusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        KeyboardFocusManager.setCurrentKeyboardFocusManager(new DirectFocus());
        ready();
        assertOk(answer(send(cmd("record"))));
        dispatch(new FocusEvent(field, FocusEvent.FOCUS_GAINED));
        dispatch(new KeyEvent(field, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_K, 'K'));
        onEdt(new Runnable() {
            public void run() {
                field.setText("Kerem");
            }
        });
        assertTrue("no step before the pause", recorder.scenario().steps.isEmpty());
        assertOk(answer(send(cmd("pause"))));
        List<Step> steps = recorder.scenario().steps;
        assertEquals(1, steps.size());
        assertEquals(Action.Type.SET_TEXT, steps.get(0).action.type);
        assertEquals("Kerem", steps.get(0).action.value);
    }

    @Test
    public void textSetWhilePausedGivesNoStep() throws Exception {
        previousFocusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        KeyboardFocusManager.setCurrentKeyboardFocusManager(new DirectFocus());
        ready();
        assertOk(answer(send(cmd("record"))));
        dispatch(new FocusEvent(field, FocusEvent.FOCUS_GAINED));
        onEdt(new Runnable() {
            public void run() {
                field.setText("Kerem");
            }
        });
        assertOk(answer(send(cmd("pause"))));
        assertEquals(1, recorder.scenario().steps.size());
        // C-1: the user changes the application by hand while the recorder is paused
        onEdt(new Runnable() {
            public void run() {
                field.setText("Bob");
            }
        });
        assertOk(answer(send(cmd("rename", "step", "s001", "name", "first"))));
        assertEquals("no step after rename", 1, recorder.scenario().steps.size());
        assertOk(answer(send(cmd("save"))));
        assertEquals("no step after save", 1, recorder.scenario().steps.size());
        assertOk(answer(send(cmd("record"))));
        assertEquals("no step after record", 1, recorder.scenario().steps.size());
        assertEquals("Kerem", recorder.scenario().steps.get(0).action.value);
    }

    @Test
    public void textTypedInTheWaitForFormGivesNoStep() throws Exception {
        previousFocusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        KeyboardFocusManager.setCurrentKeyboardFocusManager(new DirectFocus());
        ready();
        assertOk(answer(send(cmd("record"))));
        dispatch(new FocusEvent(field, FocusEvent.FOCUS_GAINED));
        assertOk(answer(send(cmd("waitFor", "on", true))));
        clickOnGlassPane(status);
        awaitEvent("mode", new Predicate<JsonObject>() {
            public boolean test(JsonObject e) {
                return "waitForForm".equals(e.get("picking").getAsString());
            }
        });
        onEdt(new Runnable() {
            public void run() {
                field.setText("Bob");
            }
        });
        assertOk(answer(send(cmd("waitFor", "on", false))));
        assertTrue(recorder.isRecording());
        assertTrue("spec 7.3: the input of the form is not recorded", recorder.scenario().steps.isEmpty());
    }

    @Test
    public void previewGivesTheLinesOfTheToolbar() throws Exception {
        ready();
        Step a = addStep("t.go");
        awaitSnapshot(a);
        onEdt(new Runnable() {
            public void run() {
                status.setText("changed");
            }
        });
        final Step b = addStep("t.status");
        awaitSnapshot(b);
        List<String> expected = onEdt(new Callable<List<String>>() {
            public List<String> call() {
                return RecorderToolbar.previewLines(recorder.previousSnapshot(b), recorder.snapshot(b),
                        recorder.scenario().ignore, "unused");
            }
        });
        JsonObject ans = answer(send(cmd("preview", "step", b.id)));
        assertOk(ans);
        assertEquals(expected, lines(ans));
        assertFalse(expected.isEmpty());
    }

    @Test
    public void aPreviewOver200LinesEndsWithTheMoreLine() throws Exception {
        final JLabel[] labels = new JLabel[250];
        onEdt(new Runnable() {
            public void run() {
                JPanel grid = new JPanel(new GridLayout(25, 10));
                for (int i = 0; i < labels.length; i++) {
                    labels[i] = new JLabel("v" + i);
                    labels[i].setName(String.format(java.util.Locale.ROOT, "t.l%03d", i));
                    grid.add(labels[i]);
                }
                frame.getContentPane().add(grid, BorderLayout.CENTER);
                frame.pack();
            }
        });
        ready();
        Step a = addStep("t.go");
        awaitSnapshot(a);
        onEdt(new Runnable() {
            public void run() {
                for (JLabel l : labels) l.setText(l.getText() + "x");
            }
        });
        final Step b = addStep("t.status");
        awaitSnapshot(b);
        List<String> full = onEdt(new Callable<List<String>>() {
            public List<String> call() {
                return RecorderToolbar.previewLines(recorder.previousSnapshot(b), recorder.snapshot(b),
                        recorder.scenario().ignore, "unused");
            }
        });
        assertTrue("more than 200 lines: " + full.size(), full.size() > 200);
        List<String> got = lines(answer(send(cmd("preview", "step", b.id))));
        assertEquals(201, got.size());
        assertEquals(full.subList(0, 200), got.subList(0, 200));
        assertEquals("… " + (full.size() - 200) + " more lines", got.get(200));
    }

    @Test
    public void pickSendsHoverAndOffRemovesTheBorder() throws Exception {
        ready();
        final Border old = onEdt(new Callable<Border>() {
            public Border call() {
                return status.getBorder();
            }
        });
        assertOk(answer(send(cmd("pick", "on", true))));
        assertEquals("pick", last("mode").get("picking").getAsString());
        dispatch(new MouseEvent(status, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, 2, 2, 0, false));
        JsonObject h = awaitEvent("hover", new Predicate<JsonObject>() {
            public boolean test(JsonObject e) {
                return e.has("text") && e.get("text").getAsString().contains("t.status");
            }
        });
        assertTrue(h.get("named").getAsBoolean());
        Border red = onEdt(new Callable<Border>() {
            public Border call() {
                return status.getBorder();
            }
        });
        assertTrue(red instanceof LineBorder);
        assertEquals(Color.RED, ((LineBorder) red).getLineColor());
        assertOk(answer(send(cmd("pick", "on", false))));
        assertEquals("off", last("mode").get("picking").getAsString());
        assertFalse(last("hover").has("text"));
        assertSame(old, onEdt(new Callable<Border>() {
            public Border call() {
                return status.getBorder();
            }
        }));
    }

    @Test
    public void waitForSelectSendsPickedAndModeWaitForForm() throws Exception {
        ready();
        assertOk(answer(send(cmd("waitFor", "on", true))));
        assertMode(false, "waitFor");   // awaited: the mode of a batch can follow the answer
        clickOnGlassPane(status);
        JsonObject picked = awaitEvent("picked", null);
        assertEquals("t.status", picked.getAsJsonObject("locator").get("name").getAsString());
        assertEquals("#t.status", picked.get("text").getAsString());
        assertEquals("idle", picked.getAsJsonObject("values").get("text").getAsString());
        assertEquals("true", picked.getAsJsonObject("values").get("visible").getAsString());
        assertNull("no value was shortened", picked.get("cut"));
        JsonObject mode = awaitEvent("mode", new Predicate<JsonObject>() {
            public boolean test(JsonObject e) {
                return "waitForForm".equals(e.get("picking").getAsString());
            }
        });
        assertFalse(mode.get("recording").getAsBoolean());
        assertFalse(recorder.isRecording());
    }

    @Test
    public void pickedValuesOfAPasswordFieldHaveTheMask() throws Exception {
        ready();
        assertOk(answer(send(cmd("waitFor", "on", true))));
        clickOnGlassPane(pw);
        JsonObject picked = awaitEvent("picked", null);
        assertEquals("t.pw", picked.getAsJsonObject("locator").get("name").getAsString());
        JsonElement text = picked.getAsJsonObject("values").get("text");
        assertNotNull(text);
        assertFalse(text.getAsString().contains("secret42"));
        String all = new String(Files.readAllBytes(events), StandardCharsets.UTF_8);
        assertFalse("F-19: no event holds the password", all.contains("secret42"));
    }

    /** I-1: a value of 100 KB arrives shortened, so the line stays far below the read limit of the server. */
    @Test
    public void aPickedValueOf100KbArrivesShortened() throws Exception {
        final String big = repeat('a', 100 * 1024);
        onEdt(new Runnable() {
            public void run() {
                field.setText(big);   // a field keeps its size; a label would grow out of the window
            }
        });
        ready();
        assertOk(answer(send(cmd("waitFor", "on", true))));
        clickOnGlassPane(field);
        JsonObject picked = awaitEvent("picked", null);
        String text = picked.getAsJsonObject("values").get("text").getAsString();
        assertEquals(RecorderControl.MAX_TEXT + 1, text.length());
        assertEquals(repeat('a', RecorderControl.MAX_TEXT) + "…", text);
        assertEquals("[\"text\"]", picked.get("cut").toString());
    }

    /** I-1: the preview of a step that changed a long text arrives, each line shortened. */
    @Test
    public void aPreviewWithLongLinesArrives() throws Exception {
        ready();
        Step a = addStep("t.go");
        awaitSnapshot(a);
        final String big = repeat('b', 100 * 1024);
        onEdt(new Runnable() {
            public void run() {
                status.setText(big);
            }
        });
        Step b = addStep("t.status");
        awaitSnapshot(b);
        JsonObject ans = answer(send(cmd("preview", "step", b.id)));
        assertOk(ans);
        boolean cut = false;
        for (String l : lines(ans)) {
            assertTrue(l.length() <= RecorderControl.MAX_TEXT + 1);
            if (l.endsWith("b…")) cut = true;
        }
        assertTrue(lines(ans).toString(), cut);
    }

    private static String repeat(char c, int n) {
        StringBuilder b = new StringBuilder(n);
        for (int i = 0; i < n; i++) b.append(c);
        return b.toString();
    }

    @Test
    public void addWaitForWithAWrongRegexGivesFieldMatches() throws Exception {
        ready();
        JsonObject a = answer(send(waitForCmd("(", null)));
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("matches", a.get("field").getAsString());
        assertTrue(a.get("error").getAsString(), a.get("error").getAsString().startsWith("WAIT_FOR \"matches\" is not a valid"));
        JsonObject t = answer(send(waitForCmd("idle", 0L)));
        assertEquals("timeoutMs", t.get("field").getAsString());
        assertTrue(recorder.scenario().steps.isEmpty());
    }

    @Test
    public void addWaitForAddsTheStepAndThePreviousStepIsBeforeWait() throws Exception {
        ready();
        Step a = addStep("t.go");
        awaitSnapshot(a);
        assertOk(answer(send(waitForCmd("idle", 5000L))));
        JsonObject steps = last("steps");
        assertEquals("[s001, s002]", ids(steps).toString());
        assertEquals("beforeWait", stepEntry(steps, "s001").get("golden").getAsString());
        assertEquals("WAIT_FOR", stepEntry(steps, "s002").get("type").getAsString());
        Step w = recorder.scenario().steps.get(1);
        assertEquals("idle", w.action.matches);
        assertEquals(Long.valueOf(5000L), w.action.timeoutMs);
    }

    @Test
    public void cancelOfWaitForPutsBackTheRecordingState() throws Exception {
        ready();
        assertOk(answer(send(cmd("record"))));
        // cancel in the select mode
        assertOk(answer(send(cmd("waitFor", "on", true))));
        assertFalse(recorder.isRecording());
        // The picker posts a second mode task. ControlEvents keeps only the last mode of a batch, and it can write it after
        // the answer. The mode is thus awaited, not read at once.
        assertMode(false, "waitFor");
        assertOk(answer(send(cmd("waitFor", "on", false))));
        assertTrue(recorder.isRecording());
        assertMode(true, "off");
        // cancel in the form state
        assertOk(answer(send(cmd("waitFor", "on", true))));
        clickOnGlassPane(status);
        awaitEvent("mode", new Predicate<JsonObject>() {
            public boolean test(JsonObject e) {
                return "waitForForm".equals(e.get("picking").getAsString());
            }
        });
        assertFalse(recorder.isRecording());
        assertOk(answer(send(cmd("waitFor", "on", false))));
        assertTrue(recorder.isRecording());
        assertMode(true, "off");
        assertTrue("the select mode records nothing", recorder.scenario().steps.isEmpty());
    }

    @Test
    public void aCommandActsWhileAModalDialogShows() throws Exception {
        ready();
        addStep("t.go");
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                dialog = new JDialog(frame, "Modal", true);
                dialog.getContentPane().add(new JLabel("modal"));
                dialog.pack();
                dialog.setVisible(true);   // a secondary loop until the test disposes it
            }
        });
        long deadline = System.currentTimeMillis() + ANSWER_MS;
        while (dialog == null || !onEdt(new Callable<Boolean>() {
            public Boolean call() {
                return dialog.isShowing();
            }
        })) {
            if (System.currentTimeMillis() > deadline) fail("the dialog did not show");
            Thread.sleep(20);
        }
        assertOk(answer(send(cmd("rename", "step", "s001", "name", "behind the dialog"))));
        assertEquals("behind the dialog", recorder.scenario().steps.get(0).name);
        assertTrue(onEdt(new Callable<Boolean>() {
            public Boolean call() {
                return dialog.isShowing();
            }
        }));
    }

    @Test
    public void noWindowNamedSmokerToolbarExists() throws Exception {
        ready();
        for (Window w : Window.getWindows()) {
            assertFalse("a toolbar window", "smoker.toolbar".equals(w.getName()) && w.isDisplayable());
        }
    }

    // ---- helpers -------------------------------------------------------------------------------

    private void ready() throws Exception {
        control.ready(recorder);
        awaitEvent("phase", new Predicate<JsonObject>() {
            public boolean test(JsonObject e) {
                return "ready".equals(e.get("phase").getAsString());
            }
        });
        awaitEvent("steps", null);
    }

    private static JsonObject cmd(String name, Object... kv) {
        JsonObject o = new JsonObject();
        o.addProperty("cmd", name);
        for (int i = 0; i < kv.length; i += 2) {
            String k = (String) kv[i];
            Object v = kv[i + 1];
            if (v instanceof Boolean) o.addProperty(k, (Boolean) v);
            else if (v instanceof Number) o.addProperty(k, (Number) v);
            else if (v instanceof JsonElement) o.add(k, (JsonElement) v);
            else o.addProperty(k, (String) v);
        }
        return o;
    }

    private static JsonObject waitForCmd(String matches, Long timeoutMs) {
        JsonObject loc = new JsonObject();
        loc.addProperty("name", "t.status");
        JsonObject o = cmd("addWaitFor", "locator", loc, "attribute", "text", "matches", matches);
        if (timeoutMs != null) o.addProperty("timeoutMs", timeoutMs);
        return o;
    }

    /** Appends the command with a new id and returns the id. */
    private String send(JsonObject c) throws Exception {
        String id = UUID.randomUUID().toString().replace("-", "");
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        for (Map.Entry<String, JsonElement> e : c.entrySet()) o.add(e.getKey(), e.getValue());
        JsonLines.append(commands, o.toString());
        return id;
    }

    private JsonObject answer(String id) throws Exception {
        long deadline = System.currentTimeMillis() + ANSWER_MS;
        while (true) {
            JsonObject a = findAnswer(id);
            if (a != null) return a;
            if (System.currentTimeMillis() > deadline) fail("no answer for " + id + " within " + ANSWER_MS + " ms: " + events());
            Thread.sleep(20);
        }
    }

    private JsonObject findAnswer(String id) throws Exception {
        for (JsonObject e : events()) {
            if ("answer".equals(e.get("t").getAsString()) && id.equals(e.get("id").getAsString())) return e;
        }
        return null;
    }

    private static void assertOk(JsonObject answer) {
        assertTrue(answer.toString(), answer.get("ok").getAsBoolean());
    }

    private void assertMode(boolean recording, String picking) throws Exception {
        long deadline = System.currentTimeMillis() + ANSWER_MS;
        while (true) {
            JsonObject m = last("mode");
            if (m.get("recording").getAsBoolean() == recording && picking.equals(m.get("picking").getAsString())) return;
            if (System.currentTimeMillis() > deadline) fail("mode " + recording + " " + picking + ": " + m);
            Thread.sleep(20);
        }
    }

    private List<JsonObject> events() throws Exception {
        List<JsonObject> list = new ArrayList<JsonObject>();
        if (!Files.exists(events)) return list;
        String text = new String(Files.readAllBytes(events), StandardCharsets.UTF_8);
        for (String l : text.split("\n")) {
            if (!l.isEmpty()) list.add(Json.parse(l).getAsJsonObject());
        }
        return list;
    }

    private JsonObject last(String t) throws Exception {
        JsonObject found = null;
        for (JsonObject e : events()) if (t.equals(e.get("t").getAsString())) found = e;
        assertNotNull("no event " + t, found);
        return found;
    }

    private JsonObject awaitEvent(String t, Predicate<JsonObject> p) throws Exception {
        long deadline = System.currentTimeMillis() + 10000;
        while (true) {
            for (JsonObject e : events()) {
                if (t.equals(e.get("t").getAsString()) && (p == null || p.test(e))) return e;
            }
            if (System.currentTimeMillis() > deadline) fail("no event " + t + ": " + events());
            Thread.sleep(20);
        }
    }

    private static JsonObject stepEntry(JsonObject steps, String id) {
        for (JsonElement e : steps.getAsJsonArray("steps")) {
            if (id.equals(e.getAsJsonObject().get("id").getAsString())) return e.getAsJsonObject();
        }
        fail("no step " + id + " in " + steps);
        return null;
    }

    private static List<String> ids(JsonObject steps) {
        List<String> l = new ArrayList<String>();
        for (JsonElement e : steps.getAsJsonArray("steps")) l.add(e.getAsJsonObject().get("id").getAsString());
        return l;
    }

    private static List<String> lines(JsonObject answer) {
        List<String> l = new ArrayList<String>();
        for (JsonElement e : answer.getAsJsonObject("data").getAsJsonArray("lines")) l.add(e.getAsString());
        return l;
    }

    private Step addStep(final String name) throws Exception {
        return onEdt(new Callable<Step>() {
            public Step call() {
                Locator l = new Locator();
                l.name = name;
                return recorder.addForTest(Action.click(l));
            }
        });
    }

    private void awaitSnapshot(Step s) throws Exception {
        long deadline = System.currentTimeMillis() + 10000;
        while (!recorder.hasSnapshot(s)) {
            if (System.currentTimeMillis() > deadline) fail("no snapshot for " + s.id);
            Thread.sleep(20);
        }
    }

    private void captureLog() {
        previousOut = System.out;
        log = new ByteArrayOutputStream();
        final PrintStream tee = new PrintStream(log, true);
        System.setOut(new PrintStream(new java.io.OutputStream() {
            @Override
            public void write(int b) {
                tee.write(b);
                previousOut.write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                tee.write(b, off, len);
                previousOut.write(b, off, len);
            }
        }, true));
    }

    private static <T> T onEdt(Callable<T> c) throws Exception {
        return Quiescence.onEdt(c);
    }

    private static void onEdt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    private static void dispatch(final AWTEvent e) throws Exception {
        onEdt(new Runnable() {
            public void run() {
                ((Component) e.getSource()).dispatchEvent(e);
            }
        });
    }

    /** PRESSED, RELEASED and CLICKED. Each event goes through the AWT event listeners. */
    private static void click(final JComponent b) throws Exception {
        for (final int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
            onEdt(new Runnable() {
                public void run() {
                    int mods = id == MouseEvent.MOUSE_PRESSED ? MouseEvent.BUTTON1_DOWN_MASK : 0;
                    b.dispatchEvent(new MouseEvent(b, id, System.currentTimeMillis(), mods, 5, 5, 1, false, MouseEvent.BUTTON1));
                }
            });
        }
    }

    /** PRESSED, RELEASED and CLICKED on the glass pane of the frame, over the center of {@code over}. */
    private void clickOnGlassPane(final Component over) throws Exception {
        for (final int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
            onEdt(new Runnable() {
                public void run() {
                    Component glass = frame.getGlassPane();
                    java.awt.Point p = SwingUtilities.convertPoint(over, over.getWidth() / 2, over.getHeight() / 2, glass);
                    int mods = id == MouseEvent.MOUSE_PRESSED ? MouseEvent.BUTTON1_DOWN_MASK : 0;
                    glass.dispatchEvent(new MouseEvent(glass, id, System.currentTimeMillis(), mods, p.x, p.y, 1, false,
                            MouseEvent.BUTTON1));
                }
            });
        }
    }

    /** Gives focus and key events of the test frame to the component, with no check of the focused window. */
    private final class DirectFocus extends DefaultKeyboardFocusManager {
        @Override
        public boolean dispatchEvent(AWTEvent e) {
            boolean ours = e.getSource() instanceof Component && SwingUtilities.getWindowAncestor((Component) e.getSource()) == frame;
            if (ours && (e instanceof FocusEvent || e instanceof KeyEvent)) return false;
            return super.dispatchEvent(e);
        }
    }
}
