package smoker.cli;

import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.io.JsonLines;

import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The state of a recording from the record folder (WP-13, R-64, R-66). */
public class SessionRecordTest {

    private static final long NOW = 1_796_285_700_000L;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path session;
    private Path rec;

    @Before
    public void setUp() throws Exception {
        session = tmp.getRoot().toPath().resolve("s1").toAbsolutePath().normalize();
        rec = session.resolve(RecordSession.FOLDER);
        Files.createDirectories(rec);
        SessionFile.write(session, "S1", null, 20, null);
    }

    private void file(String name, String text) throws Exception {
        Path f = rec.resolve(name);
        Files.createDirectories(f.getParent());
        Files.write(f, text.getBytes(StandardCharsets.UTF_8));
    }

    private void events(String... lines) throws Exception {
        StringBuilder b = new StringBuilder();
        for (String l : lines) b.append(l).append('\n');
        Files.write(rec.resolve(RecordSession.EVENTS), b.toString().getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private void recordJson() throws Exception {
        file("record.json", "{\"schemaVersion\":1,\"id\":\"20261203-081500\",\"key\":\"k1\",\"newScenario\":false,\"startedAt\":" + NOW + "}");
    }

    @Test
    public void theStateHasTheBuildOfRecordJson() throws Exception {
        file("record.json", "{\"schemaVersion\":1,\"id\":\"20261203-081500\",\"key\":\"k1\",\"newScenario\":false,\"startedAt\":"
                + NOW + ",\"build\":\"/b/4711\"}");
        assertEquals("/b/4711", state("k1", true).build);
        assertEquals("/b/4711", state("k1", true).toTree().get("build").getAsString());
        recordJson();
        assertNull(state("k1", true).build);
        assertFalse(state("k1", true).toTree().has("build"));
    }

    private SessionRecord.State state(String childKey, boolean alive) throws Exception {
        return new SessionRecord.Tail(rec).state(childKey, alive, NOW);
    }

    private static String ready() {
        return "{\"t\":\"phase\",\"phase\":\"ready\"}";
    }

    @Test
    public void noRecordJsonAndNoChildGivesNull() throws Exception {
        assertNull(state(null, false));
        assertNull(SessionRecord.read(SessionFile.read(session), null, false, NOW));
    }

    @Test
    public void aChildWithoutRecordJsonGivesStartingWithTheKey() throws Exception {
        SessionRecord.State s = state("k1", true);
        assertEquals("k1", s.key);
        assertEquals("k1", s.name);
        assertNull(s.id);
        assertTrue(s.inProgress);
        assertEquals("starting", s.phase);
        assertEquals("off", s.picking);
        assertTrue(s.steps.size() == 0);
    }

    @Test
    public void eachTopicTakesItsLastEvent() throws Exception {
        recordJson();
        events("{\"t\":\"hello\",\"protocol\":1}", "{\"t\":\"phase\",\"phase\":\"starting\"}", ready(),
                "{\"t\":\"mode\",\"recording\":false,\"picking\":\"off\"}",
                "{\"t\":\"mode\",\"recording\":true,\"picking\":\"pick\"}",
                "{\"t\":\"status\",\"n\":1,\"text\":\"a\"}", "{\"t\":\"status\",\"n\":2,\"text\":\"b\"}",
                "{\"t\":\"hover\",\"text\":\"#x\",\"named\":true}",
                "{\"t\":\"steps\",\"steps\":[{\"id\":\"s001\",\"name\":\"n\",\"type\":\"CLICK\",\"action\":\"a\",\"golden\":\"ok\"}],\"unsaved\":false}",
                "not json", "[1]", "{\"x\":1}", "{\"t\":5}", "{\"t\":\"alive\",\"at\":" + NOW + ",\"edt\":true}");
        file("record.lock", "");
        try (Closeable c = SessionRuns.lock(rec, RecordSession.LOCK, 0)) {
            SessionRecord.State s = state(null, false);
            assertEquals("20261203-081500", s.id);
            assertEquals("ready", s.phase);
            assertTrue(s.recording);
            assertEquals("pick", s.picking);
            assertEquals(2, s.status.n);
            assertEquals("b", s.status.text);
            assertEquals("#x", s.hover.text);
            assertTrue(s.hover.named);
            assertEquals(1, s.steps.size());
            assertEquals(Long.valueOf(NOW), s.startedAt);
            JsonObject tree = s.toTree();
            assertTrue(tree.get("picked").isJsonNull());
            assertTrue(tree.get("result").isJsonNull());
            assertTrue(tree.get("log").isJsonNull());
            assertEquals("pick", tree.get("picking").getAsString());
        }
    }

    /** I-1: a steps event over 64 KB (a long recording) is read. */
    @Test
    public void aStepsEventOver64KbIsRead() throws Exception {
        recordJson();
        StringBuilder b = new StringBuilder("{\"t\":\"steps\",\"unsaved\":true,\"steps\":[");
        int n = 1000;
        for (int i = 1; i <= n; i++) {
            if (i > 1) b.append(',');
            b.append("{\"id\":\"s").append(i).append("\",\"name\":\"orders.create.button.number.").append(i)
                    .append("\",\"type\":\"CLICK\",\"action\":\"CLICK #orders.create.button.number.").append(i)
                    .append("\",\"golden\":\"ok\"}");
        }
        b.append("]}");
        assertTrue(b.length() > JsonLines.MAX_LINE);
        events(b.toString());
        SessionRecord.State s = state("k1", true);
        assertEquals(n, s.steps.size());
        assertNull(s.skippedLines);
        assertFalse(s.toTree().has("skippedLines"));
    }

    /** I-1: a line over the event limit is counted in the state, and the next line comes. */
    @Test
    public void aLineOverTheEventLimitIsCountedInTheState() throws Exception {
        recordJson();
        StringBuilder big = new StringBuilder("{\"t\":\"status\",\"n\":1,\"text\":\"");
        while (big.length() <= RecordSession.EVENT_LINE_LIMIT) big.append('x');
        big.append("\"}");
        events(big.toString(), "{\"t\":\"status\",\"n\":2,\"text\":\"b\"}");
        SessionRecord.State s = state("k1", true);
        assertEquals("b", s.status.text);
        assertEquals(Integer.valueOf(1), s.skippedLines);
        assertEquals(1, s.toTree().get("skippedLines").getAsInt());
    }

    @Test
    public void aHoverWithoutTextIsNull() throws Exception {
        recordJson();
        events("{\"t\":\"hover\",\"text\":\"#x\",\"named\":true}", "{\"t\":\"hover\"}");
        SessionRecord.State s = state("k1", true);
        assertNull(s.hover);
        assertTrue(s.toTree().get("hover").isJsonNull());
    }

    @Test
    public void aHalfLineIsReadWhenItIsComplete() throws Exception {
        recordJson();
        Files.write(rec.resolve(RecordSession.EVENTS), "{\"t\":\"status\",\"n\":3,\"te".getBytes(StandardCharsets.UTF_8));
        SessionRecord.Tail tail = new SessionRecord.Tail(rec);
        assertNull(tail.state("k1", true, NOW).status);
        Files.write(rec.resolve(RecordSession.EVENTS), "xt\":\"half\"}\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        assertEquals("half", tail.state("k1", true, NOW).status.text);
    }

    @Test
    public void aRestartReadsFromByte0() throws Exception {
        recordJson();
        events(ready(), "{\"t\":\"mode\",\"recording\":true,\"picking\":\"off\"}", "{\"t\":\"status\",\"n\":4,\"text\":\"x\"}");
        SessionRecord.State a = state("k1", true);
        SessionRecord.State b = new SessionRecord.Tail(rec).state("k1", true, NOW);
        assertEquals(Json.toString(a), Json.toString(b));
        assertEquals("x", b.status.text);
    }

    @Test
    public void inProgressFollowsTheLock() throws Exception {
        recordJson();
        events(ready());
        try (Closeable c = SessionRuns.lock(rec, RecordSession.LOCK, 0)) {
            SessionRecord.State s = state(null, false);
            assertTrue(s.inProgress);
            assertEquals("ready", s.phase);
        }
        SessionRecord.State s = state(null, false);
        assertFalse(s.inProgress);
        assertEquals("ended", s.phase);
    }

    @Test
    public void phaseIsEndedWhenNotInProgress() throws Exception {
        recordJson();
        events("{\"t\":\"phase\",\"phase\":\"stopping\"}");
        assertEquals("ended", state("k1", false).phase);
        assertEquals("stopping", state("k1", true).phase);
    }

    @Test
    public void respondsIsFalseAfter6SecondsWithoutAlive() throws Exception {
        recordJson();
        events(ready(), "{\"t\":\"alive\",\"at\":" + (NOW - 6000) + ",\"edt\":true}");
        assertTrue(state("k1", true).responds);
        events("{\"t\":\"alive\",\"at\":" + (NOW - 6001) + ",\"edt\":true}");
        assertFalse(state("k1", true).responds);
    }

    @Test
    public void respondsIsFalseWithEdtFalse() throws Exception {
        recordJson();
        events(ready(), "{\"t\":\"alive\",\"at\":" + NOW + ",\"edt\":false}");
        assertFalse(state("k1", true).responds);
    }

    @Test
    public void respondsIsTrueOutsideReady() throws Exception {
        recordJson();
        events("{\"t\":\"phase\",\"phase\":\"stopping\"}", "{\"t\":\"alive\",\"at\":1,\"edt\":false}");
        assertTrue(state("k1", true).responds);
    }

    @Test
    public void unsavedIsTrueWhenTheSaveIdOfSavedJsonDiffers() throws Exception {
        recordJson();
        events("{\"t\":\"steps\",\"steps\":[],\"unsaved\":false}");
        assertFalse(state("k1", true).unsaved);
        events("{\"t\":\"steps\",\"steps\":[],\"unsaved\":false,\"saveId\":\"a1\"}");
        assertTrue(state("k1", true).unsaved);
        SessionRecord.writeSaved(rec, "a1", 77);
        SessionRecord.State s = state("k1", true);
        assertFalse(s.unsaved);
        assertEquals(Long.valueOf(77), s.savedAt);
        SessionRecord.writeSaved(rec, "b2", 78);
        assertTrue(state("k1", true).unsaved);
        events("{\"t\":\"steps\",\"steps\":[],\"unsaved\":true,\"saveId\":\"b2\"}");
        assertTrue(state("k1", true).unsaved);
    }

    @Test
    public void pickedIsNullOutsideWaitForForm() throws Exception {
        recordJson();
        events("{\"t\":\"picked\",\"locator\":{\"name\":\"x\"},\"text\":\"#x\",\"values\":{\"text\":\"a\"},\"cut\":[\"text\"]}",
                "{\"t\":\"mode\",\"recording\":true,\"picking\":\"pick\"}");
        assertNull(state("k1", true).picked);
        events("{\"t\":\"mode\",\"recording\":true,\"picking\":\"waitForForm\"}");
        SessionRecord.State s = state("k1", true);
        assertNotNull(s.picked);
        assertEquals("#x", s.picked.getAsJsonObject().get("text").getAsString());
        assertEquals("[\"text\"]", s.picked.getAsJsonObject().get("cut").toString());
    }

    @Test
    public void resultComesFromRecordResultJson() throws Exception {
        recordJson();
        events(ready());
        file("record-result.json", "{\"endedAt\":5,\"exit\":0,\"stopRequested\":true,\"forced\":false,\"error\":\"boom\"}");
        SessionRecord.State s = state(null, false);
        assertEquals("ended", s.phase);
        assertEquals("boom", s.result.getAsJsonObject().get("error").getAsString());
        assertNull(s.log);
    }

    @Test
    public void endedWithoutReadyGivesTheLogLines() throws Exception {
        recordJson();
        events("{\"t\":\"phase\",\"phase\":\"starting\"}");
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= 100; i++) b.append("line ").append(i).append('\n');
        file("cli-output.log", b.toString());
        SessionRecord.State s = state(null, false);
        assertEquals(40, s.log.size());
        assertEquals("line 100", s.log.get(39));
        assertEquals("line 61", s.log.get(0));
    }

    @Test
    public void aKilledCliGivesEndedWithoutResult() throws Exception {
        recordJson();
        file("cli-output.log", "record: starting\n");
        SessionRecord.State s = state(null, false);
        assertEquals("ended", s.phase);
        assertNull(s.result);
        assertEquals(1, s.log.size());
        assertTrue(s.toTree().get("result").isJsonNull());
    }

    @Test
    public void aFoldOf50000LinesTakesLessThan2Seconds() throws Exception {
        recordJson();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 49000; i++) b.append("{\"t\":\"hover\",\"text\":\"#a.b").append(i).append("\",\"named\":true}\n");
        for (int i = 0; i < 1000; i++) {
            b.append("{\"t\":\"steps\",\"steps\":[{\"id\":\"s001\",\"name\":\"n\",\"type\":\"CLICK\",\"action\":\"CLICK #a\",\"golden\":\"ok\"}],\"unsaved\":true}\n");
        }
        file(RecordSession.EVENTS, b.toString());
        SessionRecord.Tail tail = new SessionRecord.Tail(rec);
        long t0 = System.nanoTime();
        SessionRecord.State s = tail.state("k1", true, NOW);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertEquals("#a.b48999", s.hover.text);
        assertEquals(1, s.steps.size());
        assertTrue("fold took " + ms + " ms", ms < 2000);
    }

    @Test
    public void answerFindsTheLineById() throws Exception {
        recordJson();
        events("{\"t\":\"answer\",\"id\":\"c1\",\"ok\":true}", "{\"t\":\"answer\",\"id\":\"c2\",\"ok\":false,\"error\":\"no step s9\",\"field\":\"id\"}");
        SessionRecord.Tail tail = new SessionRecord.Tail(rec);
        assertNull(tail.answer("c1"));
        tail.state("k1", true, NOW);
        assertTrue(tail.answer("c1").get("ok").getAsBoolean());
        assertEquals("no step s9", tail.answer("c2").get("error").getAsString());
        assertNull(tail.answer("c3"));
    }

    @Test
    public void onlyThe200LastAnswersStay() throws Exception {
        recordJson();
        String[] l = new String[250];
        for (int i = 0; i < 250; i++) l[i] = "{\"t\":\"answer\",\"id\":\"c" + i + "\",\"ok\":true}";
        events(l);
        SessionRecord.Tail tail = new SessionRecord.Tail(rec);
        tail.state("k1", true, NOW);
        assertNull(tail.answer("c49"));
        assertNotNull(tail.answer("c50"));
        assertNotNull(tail.answer("c249"));
    }

    @Test
    public void aKeyWithABlankAndANonAsciiCharacter() throws Exception {
        file("record.json", "{\"schemaVersion\":1,\"id\":\"i\",\"key\":\"orders create ü\",\"newScenario\":false,\"startedAt\":1}");
        file("draft/orders create ü.json", "{\"name\":\"Orders create ü name\",\"steps\":[]}");
        assertEquals("Orders create ü name", state("orders create ü", true).name);
        Files.delete(rec.resolve("draft").resolve("orders create ü.json"));
        assertEquals("orders create ü", state("orders create ü", true).name);
    }
}
