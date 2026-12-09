package smoker.agent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AckTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void theAnswerHasThePidAndTheJavaVersion() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("ack.json");
        Ack.write(f, true, "idle", "ab", null);
        JsonObject o = new JsonParser().parse(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(o.get("ok").getAsBoolean());
        assertEquals("idle", o.get("state").getAsString());
        assertEquals("ab", o.get("agentId").getAsString());
        assertEquals(System.getProperty("java.version"), o.get("java").getAsString());
        String name = ManagementFactory.getRuntimeMXBean().getName();
        assertEquals(Long.parseLong(name.substring(0, name.indexOf('@'))), o.get("pid").getAsLong());
        assertFalse(o.has("error"));
    }

    @Test
    public void anErrorAnswerHasTheText() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("ack.json");
        Ack.write(f, false, null, null, "a job is in progress");
        JsonObject o = new JsonParser().parse(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)).getAsJsonObject();
        assertFalse(o.get("ok").getAsBoolean());
        assertEquals("a job is in progress", o.get("error").getAsString());
        assertFalse(o.has("state"));
    }

    @Test
    public void theTemporaryFileIsGone() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("ack.json");
        Ack.write(f, true, "idle", null, null);
        assertTrue(Files.exists(f));
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("ack.json.tmp")));
    }

    @Test
    public void aNullFileDoesNothing() {
        Ack.write(null, true, "idle", null, null);
    }
}
