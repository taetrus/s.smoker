package smoker.agent;

import com.google.gson.JsonObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/** The writer thread of events.jsonl (WP-13, R-64, spec 7.1 and 7.2). */
public class ControlEventsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path file;
    private ControlEvents out;

    @Before
    public void open() throws Exception {
        file = tmp.getRoot().toPath().resolve("events.jsonl");
        out = new ControlEvents(file);
    }

    @After
    public void close() {
        if (out != null) out.close();
    }

    @Test
    public void eventsComeInTheOrderOfSend() throws Exception {
        for (int i = 1; i <= 50; i++) out.send(status(i, "text " + i));
        out.close();
        List<JsonObject> lines = lines();
        assertEquals(50, lines.size());
        for (int i = 0; i < 50; i++) assertEquals(i + 1, lines.get(i).get("n").getAsInt());
    }

    @Test
    public void twoWaitingPhaseEventsAreBothWrittenInOrder() throws Exception {
        out.hold(true);
        out.send(phase("resetting"));
        out.send(phase("ready"));
        out.hold(false);
        out.close();
        List<JsonObject> lines = lines();
        assertEquals(lines.toString(), 2, lines.size());
        assertEquals("resetting", lines.get(0).get("phase").getAsString());
        assertEquals("ready", lines.get(1).get("phase").getAsString());
    }

    private static JsonObject phase(String name) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "phase");
        o.addProperty("phase", name);
        return o;
    }

    @Test
    public void onlyTheLastWaitingEventOfAReplacingTopicIsWritten() throws Exception {
        out.hold(true);
        out.send(steps("a"));
        out.send(status(1, "one"));
        out.send(steps("b"));
        out.send(status(2, "two"));
        out.send(steps("c"));
        out.hold(false);
        out.close();
        List<JsonObject> lines = lines();
        assertEquals(lines.toString(), 3, lines.size());
        assertEquals("steps", lines.get(0).get("t").getAsString());
        assertEquals("c", lines.get(0).get("saveId").getAsString());
        assertEquals("status", lines.get(1).get("t").getAsString());
        assertEquals(1, lines.get(1).get("n").getAsInt());
        assertEquals("status", lines.get(2).get("t").getAsString());
        assertEquals(2, lines.get(2).get("n").getAsInt());
    }

    /**
     * The kept event of a replacing topic takes the place of the first waiting one: an answer never comes before the
     * steps of its effect. Before, a later steps event (a snapshot) moved it behind the answer (Windows CI run 87).
     */
    @Test
    public void anAnswerNeverComesBeforeTheStepsOfItsEffect() throws Exception {
        out.hold(true);
        out.send(steps("b"));
        JsonObject answer = new JsonObject();
        answer.addProperty("t", "answer");
        answer.addProperty("id", "x");
        out.send(answer);
        out.send(steps("b2"));
        out.hold(false);
        out.close();
        List<JsonObject> lines = lines();
        assertEquals(lines.toString(), 2, lines.size());
        assertEquals("steps", lines.get(0).get("t").getAsString());
        assertEquals("b2", lines.get(0).get("saveId").getAsString());
        assertEquals("answer", lines.get(1).get("t").getAsString());
    }

    /** Review Focus 4: a long recording with Pick on writes a hover only when its text changes. */
    @Test
    public void hoverIsWrittenOnlyWhenItsTextChanges() throws Exception {
        out.send(hover("#a.b   [JLabel]", true));
        awaitLines(1);
        out.send(hover("#a.b   [JLabel]", true));
        out.send(status(1, "marker"));
        awaitLines(2);
        out.send(hover("#a.c   [JLabel]", true));
        awaitLines(3);
        out.send(hover("#a.c   [JLabel]", false));
        awaitLines(4);
        out.close();
        List<JsonObject> lines = lines();
        assertEquals(lines.toString(), 4, lines.size());
        assertEquals("hover", lines.get(0).get("t").getAsString());
        assertEquals("status", lines.get(1).get("t").getAsString());
        assertEquals("#a.c   [JLabel]", lines.get(2).get("text").getAsString());
        assertEquals(false, lines.get(3).get("named").getAsBoolean());
    }

    @Test
    public void closeWritesWhatWaits() throws Exception {
        out.hold(true);
        out.send(status(1, "one"));
        out.send(status(2, "two"));
        out.send(status(3, "three"));
        out.close();
        assertEquals(3, lines().size());
    }

    private void awaitLines(int n) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (lines().size() < n) {
            if (System.currentTimeMillis() > deadline) fail("not " + n + " lines: " + lines());
            Thread.sleep(10);
        }
    }

    private List<JsonObject> lines() throws Exception {
        List<JsonObject> out = new ArrayList<JsonObject>();
        if (!Files.exists(file)) return out;
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        for (String l : text.split("\n")) {
            if (!l.isEmpty()) out.add(Json.parse(l).getAsJsonObject());
        }
        return out;
    }

    private static JsonObject status(int n, String text) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "status");
        o.addProperty("n", n);
        o.addProperty("text", text);
        return o;
    }

    private static JsonObject steps(String marker) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "steps");
        o.add("steps", new com.google.gson.JsonArray());
        o.addProperty("unsaved", true);
        o.addProperty("saveId", marker);
        return o;
    }

    private static JsonObject hover(String text, boolean named) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "hover");
        o.addProperty("text", text);
        o.addProperty("named", named);
        return o;
    }
}
