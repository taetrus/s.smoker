package smoker.agent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.JsonLines;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The writer of {@code events.jsonl} (WP-13, R-64, spec 7.1). One daemon thread, {@code smoker-control-out}, takes the
 * events from a queue and appends them, one JSON object on each line. No other thread touches the file, so the EDT does
 * no file access for the control channel.
 * <p>When more than one event of a topic that replaces ({@code steps}, {@code mode}, {@code hover}); a {@code phase} is never replaced (WP-15: {@code resetting} must reach the stream)
 * waits in the queue, only the last one of that topic is written, at the place of the first one. A {@code hover} equal to the last written
 * {@code hover} is not written (Review Focus 4).
 */
final class ControlEvents implements Closeable {

    private static final Set<String> REPLACING = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("steps", "mode", "hover")));
    private static final long CLOSE_WAIT_MS = 5000;

    private final Path file;
    private final LinkedList<JsonObject> queue = new LinkedList<JsonObject>();
    private final Thread thread;
    /** Guarded by {@code queue}. */
    private boolean closed;
    /** Test seam: while true, the writer waits. Guarded by {@code queue}. */
    private boolean held;
    /** The text of the last written hover. Writer thread only. */
    private String lastHover;
    /** The text of the last write error, so that the log gets each error one time. Writer thread only. */
    private String lastError;

    ControlEvents(Path eventsFile) {
        this.file = eventsFile;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                writeLoop();
            }
        }, "smoker-control-out");
        thread.setDaemon(true);
        thread.start();
    }

    /** Puts the event in the queue. Any thread; never blocks on the file. An event after {@link #close} is dropped. */
    void send(JsonObject event) {
        synchronized (queue) {
            if (closed) return;
            queue.add(event);
            queue.notifyAll();
        }
    }

    /** Sends the first event of a stream, {@code hello} with the protocol number (WP-13). */
    void sendHello() {
        JsonObject hello = new JsonObject();
        hello.addProperty("t", "hello");
        hello.addProperty("protocol", 1);
        send(hello);
    }

    /** Writes what waits, then ends the thread (at most 5 s). */
    @Override
    public void close() {
        synchronized (queue) {
            closed = true;
            queue.notifyAll();
        }
        if (Thread.currentThread() == thread) return;
        try {
            thread.join(CLOSE_WAIT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Test seam: holds the writer, so that events wait in the queue. {@link #close} writes them also when held. */
    void hold(boolean on) {
        synchronized (queue) {
            held = on;
            queue.notifyAll();
        }
    }

    private void writeLoop() {
        while (true) {
            List<JsonObject> batch;
            boolean last;
            synchronized (queue) {
                while (!closed && (queue.isEmpty() || held)) {
                    try {
                        queue.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                batch = latestOfEachTopic(queue);
                queue.clear();
                last = closed;
            }
            for (JsonObject e : batch) write(e);
            if (last) return;
        }
    }

    /**
     * The events in their order. Of a topic that replaces, only the last event is kept, at the place of the first one of
     * the topic: so an event never comes after an {@code answer} that followed an earlier event of its topic (the page
     * reads the effect of a command before its answer).
     */
    static List<JsonObject> latestOfEachTopic(List<JsonObject> events) {
        Map<String, JsonObject> last = new HashMap<String, JsonObject>();
        for (JsonObject e : events) {
            String t = topicOf(e);
            if (REPLACING.contains(t)) last.put(t, e);
        }
        Set<String> placed = new HashSet<String>();
        List<JsonObject> out = new ArrayList<JsonObject>();
        for (JsonObject e : events) {
            String t = topicOf(e);
            if (!REPLACING.contains(t)) out.add(e);
            else if (placed.add(t)) out.add(last.get(t));
        }
        return out;
    }

    private static String topicOf(JsonObject e) {
        JsonElement t = e.get("t");
        return t != null && t.isJsonPrimitive() ? t.getAsString() : "";
    }

    private void write(JsonObject e) {
        String line = e.toString();   // compact, one line, no HTML escape
        boolean hover = "hover".equals(topicOf(e));
        if (hover && line.equals(lastHover)) return;
        try {
            JsonLines.append(file, line);
            if (hover) lastHover = line;
            lastError = null;
        } catch (IOException | RuntimeException ex) {
            String text = String.valueOf(ex);
            if (!text.equals(lastError)) SmokerAgent.log("control: cannot write " + file.getFileName() + ": " + RecorderControl.ascii(text));
            lastError = text;
        }
    }
}
