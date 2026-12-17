package smoker.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;
import smoker.core.io.JsonLines;
import smoker.core.model.Action;
import smoker.core.model.Locator;
import smoker.core.model.Step;

import javax.swing.SwingUtilities;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.PatternSyntaxException;

/**
 * The browser control of the recorder (WP-13, R-64, spec 7.1 to 7.3). It replaces the Swing toolbar when the agent has
 * the key {@code controlDir}: it reads the commands of {@code commands.jsonl} and sends the events through
 * {@link ControlEvents}.
 * <p>The reader thread ({@code smoker-control}) parses each complete line and gives the command to the EDT with
 * {@code invokeLater}. It never waits for the EDT. The commands thus act in the order of the file, and each one gets
 * exactly one {@code answer}, sent from its EDT task after the effect. A modal dialog of the application does not
 * block a command: its event loop runs the {@code invokeLater} tasks.
 * <p>All fields without a note are EDT only.
 */
final class RecorderControl implements Recorder.Listener, WaitForPicker.Host, Closeable {

    static final String COMMANDS = "commands.jsonl";
    static final long POLL_MS = 100;
    static final long ALIVE_MS = 2000;
    static final int PREVIEW_MAX = 200;
    /** The most characters of a value of {@code picked} and of a preview line; a longer text gets {@code …} (I-1). */
    static final int MAX_TEXT = 2000;
    private static final long CLOSE_WAIT_MS = 2000;

    private final Path commandsFile;
    private final ControlEvents out;
    private int statusCount;   // guarded by this
    /** True while a task that sends {@code steps} waits on the EDT: more listener calls give no second task. */
    private final AtomicBoolean stepsPosted = new AtomicBoolean();
    private final PickHighlight highlight = new PickHighlight();
    private volatile boolean running;
    /** Set by {@link #stopping()}: {@link #ready} then sends nothing. */
    private volatile boolean stopped;
    private Thread reader;
    private volatile Path stopFile;
    private volatile Runnable onStop;
    /** Test seam: runs on the EDT before a command takes effect. */
    volatile Runnable commandHook;

    private Recorder recorder;
    private WaitForPicker picker;
    private boolean pickOn;
    /** The select mode of {@code Wait for…} accepted a component; the page shows the form. */
    private boolean formOpen;
    /** The recording state before the select mode, put back after the form. */
    private boolean recordingBeforeWaitFor;
    /** The id of the last {@code save} that passed, or null. */
    private String saveId;

    private final AWTEventListener pickListener = new AWTEventListener() {
        @Override
        public void eventDispatched(AWTEvent e) {
            if (e.getID() == MouseEvent.MOUSE_MOVED && e.getSource() instanceof Component) {
                onPickMove((Component) e.getSource(), (MouseEvent) e);
            }
        }
    };

    /** A command that is refused: the text for the user and, for {@code addWaitFor}, the wrong field. */
    private static final class Refused extends Exception {
        final String field;

        Refused(String error) {
            this(error, null);
        }

        Refused(String error, String field) {
            super(error);
            this.field = field;
        }
    }

    /** Starts no thread. */
    RecorderControl(Path controlDir, ControlEvents out) {
        this.commandsFile = controlDir.resolve(COMMANDS);
        this.out = out;
    }

    /**
     * Starts the reader thread {@code smoker-control}, before the recorder exists. Each 100 ms it reads the new complete
     * lines of {@code commands.jsonl}. It also looks for the stop file each 100 ms and sends {@code alive} each 2 s.
     */
    void startReader(Path stopFile, Runnable onStop) {
        this.stopFile = stopFile;
        this.onStop = onStop;
        running = true;
        reader = new Thread(new Runnable() {
            @Override
            public void run() {
                readLoop();
            }
        }, "smoker-control");
        reader.setDaemon(true);
        reader.start();
    }

    /** The recorder exists: sends {@code phase} {@code ready}, {@code mode} and {@code steps}. Commands from now on act. */
    void ready(final Recorder r) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (stopped) return;   // 'ready' after 'stopping' would show a stopped recording as ready
                recorder = r;
                picker = new WaitForPicker(RecorderControl.this, r);
                picker.restartOnSelect = false;
                r.setListener(RecorderControl.this);
                sendPhase("ready");
                sendMode();
                sendSteps();
            }
        });
    }

    /** Sends {@code phase} with the text {@code error} when it is not null (WP-15: {@code failed}). Any thread. */
    void phase(String phase, String error) {
        JsonObject e = new JsonObject();
        e.addProperty("t", "phase");
        e.addProperty("phase", phase);
        if (error != null) e.addProperty("error", error);
        out.send(e);
    }

    /** Sends {@code phase} {@code stopping}. Any thread. */
    void stopping() {
        stopped = true;
        sendPhase("stopping");
    }

    /** Ends the reader thread and the pick mode. Does not close the {@link ControlEvents}: its owner does. */
    @Override
    public void close() {
        running = false;
        Thread t = reader;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try {
                t.join(CLOSE_WAIT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        Toolkit.getDefaultToolkit().removeAWTEventListener(pickListener);
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                pickOn = false;
                formOpen = false;
                if (picker != null && picker.selectModeOn()) picker.endKeepPaused();
                highlight.unhover();
                if (recorder != null) recorder.setListener(null);
            }
        });
    }

    // ---- reader thread -------------------------------------------------------------------------

    private void readLoop() {
        JsonLines.Reader lines = new JsonLines.Reader(commandsFile);
        int skipped = 0;
        String lastError = null;
        long nextAlive = 0;
        boolean stopSent = false;
        String lastFault = null;
        while (running) {
            try {
                if (!stopSent && stopRequested()) {
                    stopSent = true;
                    Runnable r = onStop;
                    if (r != null) r.run();   // ends the application; may take a while
                    continue;
                }
                if (System.currentTimeMillis() >= nextAlive) {
                    sendAlive();
                    nextAlive = System.currentTimeMillis() + ALIVE_MS;
                }
                try {
                    for (String line : lines.readNew()) handleLine(line);
                    lastError = null;
                } catch (IOException e) {
                    String text = String.valueOf(e);
                    if (!text.equals(lastError)) SmokerAgent.log("control: cannot read " + COMMANDS + ": " + ascii(text));
                    lastError = text;
                }
                lastFault = null;
            } catch (RuntimeException e) {   // the reader goes on: a lost thread would leave the page without answers
                String text = String.valueOf(e);
                if (!text.equals(lastFault)) SmokerAgent.log("control: the reader thread failed: " + ascii(text));
                lastFault = text;
            }
            if (lines.skipped() > skipped) {
                SmokerAgent.log("control: dropped " + (lines.skipped() - skipped) + " line(s) over 64 KB");
                skipped = lines.skipped();
            }
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private boolean stopRequested() {
        Path f = stopFile;
        if (f == null) return false;
        try {
            return Files.exists(f);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The EDT ping has a limit of 1 s, so a hang of the EDT delays the commands, not the {@code alive} line. */
    private void sendAlive() {
        boolean edt = Quiescence.edtResponds(1000);
        JsonObject e = new JsonObject();
        e.addProperty("t", "alive");
        e.addProperty("at", System.currentTimeMillis());
        e.addProperty("edt", edt);
        out.send(e);
    }

    /** Parses one line on the reader thread and gives the command to the EDT. A line without an id is dropped. */
    private void handleLine(String line) {
        JsonElement e;
        try {
            e = Json.parse(line);
        } catch (RuntimeException ex) {
            SmokerAgent.log("control: dropped a line that is not JSON");
            return;
        }
        if (e == null || !e.isJsonObject() || !isString(e.getAsJsonObject().get("id"))) {
            SmokerAgent.log("control: dropped a line that is not a JSON object with an id");
            return;
        }
        final JsonObject o = e.getAsJsonObject();
        final String id = o.get("id").getAsString();
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                runCommand(id, o);
            }
        });
    }

    // ---- commands (EDT) ------------------------------------------------------------------------

    private void runCommand(String id, JsonObject o) {
        String cmd = isString(o.get("cmd")) ? o.get("cmd").getAsString() : null;
        String name = cmd == null ? "?" : cmd;
        try {
            if (recorder == null) throw new Refused("the application still starts");
            if (!"preview".equals(cmd)) recorder.endTextInput();
            Runnable hook = commandHook;
            if (hook != null) hook.run();
            JsonElement data = execute(id, cmd, o);
            answer(id, name, true, null, null, data);
        } catch (Refused r) {
            answer(id, name, false, r.getMessage(), r.field, null);
        } catch (RuntimeException ex) {
            answer(id, name, false, name + " failed: " + ex, null, null);
        } catch (Error err) {
            answer(id, name, false, name + " failed: " + err, null, null);
            SmokerAgent.log(ascii("control: " + name + " " + id + " threw " + err));
            throw err;
        }
    }

    private JsonElement execute(String id, String cmd, JsonObject o) throws Refused {
        if (cmd == null) throw new Refused("cmd must be a string");
        if ("record".equals(cmd)) {
            noWaitFor();
            recorder.start();
            sendMode();
        } else if ("pause".equals(cmd)) {
            noWaitFor();
            recorder.pause();
            sendMode();
        } else if ("pick".equals(cmd)) {
            boolean on = bool(o, "on");
            if (on) {
                endWaitFor();
                if (!pickOn) {
                    Toolkit.getDefaultToolkit().addAWTEventListener(pickListener, AWTEvent.MOUSE_MOTION_EVENT_MASK);
                    pickOn = true;
                }
            } else {
                pickOff();
            }
            sendMode();
        } else if ("waitFor".equals(cmd)) {
            boolean on = bool(o, "on");
            if (on) {
                if (!picker.selectModeOn() && !formOpen) {
                    pickOff();
                    recordingBeforeWaitFor = recorder.isRecording();
                    picker.toggle();
                }
            } else {
                endWaitFor();
            }
            sendMode();
        } else if ("addWaitFor".equals(cmd)) {
            Action a = waitForAction(o);
            recorder.addWaitFor(a);
            if (picker.selectModeOn()) {
                picker.endKeepPaused();
                putBackRecording();
            } else if (formOpen) {
                formOpen = false;
                putBackRecording();
            }
            sendSteps();
            sendMode();
        } else if ("rename".equals(cmd)) {
            Step s = step(o);
            String n = str(o, "name");
            try {
                recorder.rename(s, n);
            } catch (IllegalArgumentException e) {
                throw new Refused(e.getMessage());
            }
            sendSteps();
        } else if ("group".equals(cmd)) {
            Step s = step(o);
            recorder.setGroup(s, str(o, "group"));
            sendSteps();
        } else if ("move".equals(cmd)) {
            Step s = step(o);
            int delta = delta(o);
            int i = recorder.scenario().steps.indexOf(s);
            int j = i + delta;
            if (j < 0) throw new Refused("step " + s.id + " is the first step");
            if (j >= recorder.scenario().steps.size()) throw new Refused("step " + s.id + " is the last step");
            recorder.move(s, delta);
            sendSteps();
        } else if ("delete".equals(cmd)) {
            recorder.remove(step(o));
            sendSteps();
        } else if ("preview".equals(cmd)) {
            JsonObject data = new JsonObject();
            JsonArray lines = new JsonArray();
            for (String l : preview(step(o))) lines.add(l);
            data.add("lines", lines);
            return data;
        } else if ("save".equals(cmd)) {
            Recorder.SaveResult r;
            try {
                r = recorder.save();
            } catch (Exception e) {
                throw new Refused("save failed: " + e);
            }
            saveId = id;
            sendSteps();
            JsonObject data = new JsonObject();
            data.addProperty("steps", r.steps);
            data.addProperty("snapshots", r.snapshots);
            if (r.lint != null) data.addProperty("lint", r.lint);
            data.addProperty("message", r.message);
            return data;
        } else {
            throw new Refused("unknown command " + cmd);
        }
        return null;
    }

    /** Record and pause wait for the end of {@code Wait for…}, as the disabled Record button of the toolbar does. */
    private void noWaitFor() throws Refused {
        if (picker.selectModeOn() || formOpen) throw new Refused("Wait for is active: add the step or cancel it");
    }

    private void pickOff() {
        if (!pickOn) return;
        Toolkit.getDefaultToolkit().removeAWTEventListener(pickListener);
        pickOn = false;
        unhover();
    }

    /** Cancels the select mode or the form of {@code Wait for…}, and puts back the recording state of before. */
    private void endWaitFor() {
        if (picker.selectModeOn()) {
            picker.cancel();   // puts back the recording state itself
        } else if (formOpen) {
            formOpen = false;
            showStatus("Wait for: cancelled");
            putBackRecording();
        }
    }

    private void putBackRecording() {
        if (recordingBeforeWaitFor && !recorder.isRecording()) recorder.start();
    }

    /** The lines of the preview pane of the toolbar, at most {@value #PREVIEW_MAX}, then {@code … <n> more lines}. */
    private List<String> preview(Step s) {
        String mark = recorder.goldenMark(s);
        String reason = "pending".equals(mark) ? "snapshot pending…"
                : "beforeWait".equals(mark) ? "no snapshot: WAIT_FOR follows" : "no golden: run and approve";
        List<String> lines = RecorderToolbar.previewLines(recorder.previousSnapshot(s), recorder.snapshot(s),
                recorder.scenario().ignore, reason);
        List<String> cut = new java.util.ArrayList<String>();
        for (String l : lines.size() <= PREVIEW_MAX ? lines : lines.subList(0, PREVIEW_MAX)) cut.add(shorten(l));
        if (lines.size() > PREVIEW_MAX) cut.add("… " + (lines.size() - PREVIEW_MAX) + " more lines");
        return cut;
    }

    /**
     * {@code s} with at most {@link #MAX_TEXT} characters, then {@code …} when it was longer (I-1).
     * The cut does not split a surrogate pair: it then keeps one character less.
     */
    static String shorten(String s) {
        if (s == null || s.length() <= MAX_TEXT) return s;
        int end = Character.isHighSurrogate(s.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT;
        return s.substring(0, end) + "\u2026";
    }

    private Action waitForAction(JsonObject o) throws Refused {
        JsonElement le = o.get("locator");
        if (le == null || !le.isJsonObject()) throw new Refused("locator must be an object");
        Locator l;
        try {
            l = Json.fromTree(le, Locator.class);
        } catch (RuntimeException e) {
            throw new Refused("locator is not valid: " + e.getMessage());
        }
        String attribute = str(o, "attribute");
        if (!isString(o.get("matches"))) throw new Refused("matches must be a string", "matches");
        String matches = o.get("matches").getAsString();
        Long timeout = null;
        JsonElement te = o.get("timeoutMs");
        if (te != null && !te.isJsonNull()) {
            if (!te.isJsonPrimitive() || !te.getAsJsonPrimitive().isNumber()
                    || te.getAsDouble() != Math.rint(te.getAsDouble())) {
                throw new Refused("timeoutMs must be a number of ms", "timeoutMs");
            }
            try {
                timeout = WaitForPicker.timeoutOf(String.valueOf(te.getAsLong()));
            } catch (IllegalArgumentException e) {
                throw new Refused(e.getMessage(), "timeoutMs");
            }
        }
        Action a = Action.waitFor(l, attribute, matches, timeout);
        try {
            WaitCondition.validate(a);
        } catch (IllegalArgumentException e) {
            throw new Refused(e.getMessage(), e.getCause() instanceof PatternSyntaxException ? "matches" : null);
        }
        return a;
    }

    private Step step(JsonObject o) throws Refused {
        String id = str(o, "step");
        for (Step s : recorder.scenario().steps) if (id.equals(s.id)) return s;
        throw new Refused("no step " + id);
    }

    private static String str(JsonObject o, String field) throws Refused {
        if (!isString(o.get(field))) throw new Refused(field + " must be a string");
        return o.get(field).getAsString();
    }

    private static boolean bool(JsonObject o, String field) throws Refused {
        JsonElement e = o.get(field);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
            throw new Refused(field + " must be true or false");
        }
        return e.getAsBoolean();
    }

    private static int delta(JsonObject o) throws Refused {
        JsonElement e = o.get("delta");
        if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
            double d = e.getAsDouble();
            if (d == -1 || d == 1) return (int) d;
        }
        throw new Refused("delta must be -1 or 1");
    }

    private static boolean isString(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString();
    }

    private void answer(String id, String cmd, boolean ok, String error, String field, JsonElement data) {
        JsonObject a = new JsonObject();
        a.addProperty("t", "answer");
        a.addProperty("id", id);
        a.addProperty("ok", ok);
        if (error != null) a.addProperty("error", error);
        if (field != null) a.addProperty("field", field);
        if (data != null) a.add("data", data);
        out.send(a);
        SmokerAgent.log(ascii("control: " + cmd + " " + id + (ok ? " ok" : " refused: " + error)));
    }

    // ---- events --------------------------------------------------------------------------------

    private void sendPhase(String phase) {
        JsonObject e = new JsonObject();
        e.addProperty("t", "phase");
        e.addProperty("phase", phase);
        out.send(e);
    }

    /** Must run on the EDT. */
    private void sendMode() {
        if (recorder == null) return;
        JsonObject e = new JsonObject();
        e.addProperty("t", "mode");
        e.addProperty("recording", recorder.isRecording());
        String picking = picker.selectModeOn() ? "waitFor" : formOpen ? "waitForForm" : pickOn ? "pick" : "off";
        e.addProperty("picking", picking);
        out.send(e);
    }

    /** The full list of steps with their golden marks. Must run on the EDT. */
    private void sendSteps() {
        if (recorder == null) return;
        JsonArray list = new JsonArray();
        for (Step s : recorder.scenario().steps) {
            JsonObject j = new JsonObject();
            j.addProperty("id", s.id);
            j.addProperty("name", s.name);
            if (s.group != null) j.addProperty("group", s.group);
            j.addProperty("type", s.action == null || s.action.type == null ? "" : s.action.type.name());
            j.addProperty("action", String.valueOf(s.action));
            j.addProperty("golden", recorder.goldenMark(s));
            list.add(j);
        }
        JsonObject e = new JsonObject();
        e.addProperty("t", "steps");
        e.add("steps", list);
        e.addProperty("unsaved", recorder.unsaved());
        if (saveId != null) e.addProperty("saveId", saveId);
        out.send(e);
    }

    /** Sends {@code steps} from a later EDT task: the recorder can call its listener before its own state is complete. */
    private void postSteps() {
        if (!stepsPosted.compareAndSet(false, true)) return;
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                stepsPosted.set(false);
                sendSteps();
            }
        });
    }

    /** The count and the send are one step: two threads cannot queue n=6 before n=5. */
    private synchronized void sendStatus(String text) {
        JsonObject e = new JsonObject();
        e.addProperty("t", "status");
        e.addProperty("n", ++statusCount);
        e.addProperty("text", text);
        out.send(e);
    }

    private void onPickMove(Component c, MouseEvent e) {
        // In select mode the glass pane gets the mouse: the picker calls hover itself.
        if (!pickOn || Recorder.isSmokerUi(c) || (picker != null && picker.selectModeOn())) return;
        Component deepest = SwingUtilities.getDeepestComponentAt(c, e.getX(), e.getY());
        hover(deepest == null ? c : deepest);
    }

    // ---- Recorder.Listener (any thread) --------------------------------------------------------

    @Override
    public void stepAdded(Step s) {
        postSteps();
    }

    @Override
    public void stepUpdated(Step s) {
        postSteps();
    }

    /** The recorder wrote the text to the record log already. */
    @Override
    public void status(String text) {
        sendStatus(text);
    }

    // ---- WaitForPicker.Host (EDT) --------------------------------------------------------------

    @Override
    public void showStatus(String text) {
        SmokerAgent.log(ascii("status: " + text));
        sendStatus(text);
    }

    /** The picker ends or starts its select mode (also ESC in the application): the mode goes out after this task. */
    @Override
    public void setRecEnabled(boolean enabled) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                sendMode();
            }
        });
    }

    @Override
    public void hover(Component c) {
        String text = highlight.hover(c);
        Locator l = Locators.resolve(c);
        JsonObject e = new JsonObject();
        e.addProperty("t", "hover");
        e.addProperty("text", text);
        e.addProperty("named", l.isNamed() && !l.name.startsWith("@"));
        out.send(e);
    }

    @Override
    public void unhover() {
        highlight.unhover();
        JsonObject e = new JsonObject();
        e.addProperty("t", "hover");
        out.send(e);
    }

    /** The select mode accepted a named component: {@code picked}, then the mode {@code waitForForm}. No dialog opens. */
    @Override
    public void selected(Locator l, Component c) {
        formOpen = true;
        JsonObject values = new JsonObject();
        JsonArray cut = new JsonArray();
        for (String attribute : Action.WAIT_FOR_ATTRIBUTES) {
            String v = WaitCondition.valueOf(c, attribute);   // the mask for a password field (F-19)
            if (v == null) continue;
            String sent = shorten(v);
            values.addProperty(attribute, sent);
            if (!sent.equals(v)) cut.add(attribute);   // the page then builds a default that matches the full value
        }
        JsonObject e = new JsonObject();
        e.addProperty("t", "picked");
        e.add("locator", Json.parse(Json.toString(l)));
        e.addProperty("text", l.toString());
        e.add("values", values);
        if (cut.size() > 0) e.add("cut", cut);
        out.send(e);
        SmokerAgent.log(ascii("control: picked " + l));
        sendMode();
    }

    /** {@code s} with each character outside printable ASCII as {@code ?}: the record log is in the console charset. */
    static String ascii(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            sb.append(ch >= 0x20 && ch < 0x7f ? ch : '?');
        }
        return sb.toString();
    }
}
