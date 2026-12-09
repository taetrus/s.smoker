package smoker.cli;

import java.nio.charset.Charset;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AgentCallTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    interface Body { void run(Path ack, String argument) throws IOException; }

    private static final class Fake implements Attach.Attacher {
        final Path ack;
        final Body body;
        String argument;
        Fake(Path ack, Body body) { this.ack = ack; this.body = body; }
        public List<Attach.Vm> list() { return Collections.<Attach.Vm>emptyList(); }
        public Properties properties(long pid) { return new Properties(); }
        public void load(long pid, Path agentJar, String argument) throws IOException {
            this.argument = argument;
            body.run(ack, argument);
        }
    }

    private static void write(Path f, String text) throws IOException {
        Files.write(f, text.getBytes(StandardCharsets.UTF_8));
    }

    private Path jar() throws IOException {
        Path j = tmp.newFile("agent.jar").toPath();
        write(j, "bytes");
        return j;
    }

    @Test
    public void aGoodAnswerIsReturned() throws Exception {
        Path ack = tmp.getRoot().toPath().resolve("ack.json");
        Fake f = new Fake(ack, (a, arg) -> write(a, "{\"ok\":true,\"state\":\"idle\",\"agentId\":\"x\",\"java\":\"1.8.0_341\",\"pid\":4321}"));
        AgentCall.Answer r = AgentCall.call(f, Long.MAX_VALUE - 5, jar(), tmp.getRoot().toPath().resolve("a.cfg"),
                new LinkedHashMap<String, String>(), ack, 2000);
        assertTrue(r.ok);
        assertEquals("idle", r.state);
        assertEquals("1.8.0_341", r.java);
        assertEquals(4321L, r.pid);
    }

    @Test
    public void theCodeZeroWithAGoodAnswerIsASuccess() throws Exception {
        Path ack = tmp.getRoot().toPath().resolve("ack.json");
        Fake f = new Fake(ack, (a, arg) -> {
            write(a, "{\"ok\":true,\"state\":\"idle\",\"pid\":9223372036854775802}");
            throw new Attach.NoAnswerCode();
        });
        AgentCall.Answer r = AgentCall.call(f, Long.MAX_VALUE - 5, jar(), tmp.getRoot().toPath().resolve("a.cfg"),
                new LinkedHashMap<String, String>(), ack, 2000);
        assertTrue(r.ok);
    }

    @Test
    public void anotherLoadErrorWithoutAnAnswerIsAFailure() throws Exception {
        Path ack = tmp.getRoot().toPath().resolve("ack.json");
        Fake f = new Fake(ack, (a, arg) -> { throw new IOException("no such process"); });
        try {
            AgentCall.call(f, Long.MAX_VALUE - 5, jar(), tmp.getRoot().toPath().resolve("a.cfg"),
                    new LinkedHashMap<String, String>(), ack, 500);
            fail();
        } catch (AgentCall.Failed e) {
            assertEquals("no such process", e.getMessage());
        }
    }

    @Test
    public void aRefusalHasTheTextOfTheAgent() throws Exception {
        Path ack = tmp.getRoot().toPath().resolve("ack.json");
        Fake f = new Fake(ack, (a, arg) -> write(a, "{\"ok\":false,\"error\":\"a job is in progress\"}"));
        try {
            AgentCall.call(f, Long.MAX_VALUE - 5, jar(), tmp.getRoot().toPath().resolve("a.cfg"),
                    new LinkedHashMap<String, String>(), ack, 2000);
            fail();
        } catch (AgentCall.Failed e) {
            assertEquals("a job is in progress", e.getMessage());
        }
    }

    @Test
    public void anOldAnswerFileIsNotRead() throws Exception {
        Path ack = tmp.getRoot().toPath().resolve("ack.json");
        write(ack, "{\"ok\":true,\"state\":\"idle\"}");
        Fake f = new Fake(ack, (a, arg) -> { });
        try {
            AgentCall.call(f, Long.MAX_VALUE - 5, jar(), tmp.getRoot().toPath().resolve("a.cfg"),
                    new LinkedHashMap<String, String>(), ack, 1000);
            fail();
        } catch (AgentCall.Failed e) {
            assertEquals("no answer of the agent in 1 s", e.getMessage());
        }
    }

    @Test
    public void aLateAnswerIsAFailure() throws Exception {
        final Path ack = tmp.getRoot().toPath().resolve("ack.json");
        Fake f = new Fake(ack, (a, arg) -> {
            new Thread(() -> {
                try {
                    Thread.sleep(1500);
                    write(a, "{\"ok\":true,\"state\":\"idle\"}");
                } catch (Exception e) { /* test thread */ }
            }).start();
        });
        try {
            AgentCall.call(f, Long.MAX_VALUE - 5, jar(), tmp.getRoot().toPath().resolve("a.cfg"),
                    new LinkedHashMap<String, String>(), ack, 500);
            fail();
        } catch (AgentCall.Failed e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("no answer of the agent in "));
        }
        Thread.sleep(1200);
    }

    @Test
    public void aHalfWrittenAnswerIsReadAgain() throws Exception {
        final Path ack = tmp.getRoot().toPath().resolve("ack.json");
        Fake f = new Fake(ack, (a, arg) -> {
            write(a, "{\"ok\":tr");
            new Thread(() -> {
                try {
                    Thread.sleep(200);
                    write(a, "{\"ok\":true,\"state\":\"idle\"}");
                } catch (Exception e) { /* test thread */ }
            }).start();
        });
        AgentCall.Answer r = AgentCall.call(f, Long.MAX_VALUE - 5, jar(), tmp.getRoot().toPath().resolve("a.cfg"),
                new LinkedHashMap<String, String>(), ack, 3000);
        assertTrue(r.ok);
    }

    @Test
    public void theArgumentKeepsABlankAndANonAsciiCharacter() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("Çağrı Ö");
        Files.createDirectories(dir);
        Path ack = dir.resolve("ack.json");
        Path cfgFile = dir.resolve("agent.cfg");
        Fake f = new Fake(ack, (a, arg) -> write(a, "{\"ok\":true,\"state\":\"idle\"}"));
        Map<String, String> cfg = new LinkedHashMap<String, String>();
        cfg.put("mode", "idle");
        AgentCall.call(f, Long.MAX_VALUE - 5, jar(), cfgFile, cfg, ack, 2000);
        assertTrue(f.argument, f.argument.startsWith("configEncoded="));
        assertTrue(smoker.core.io.ArgCode.plain(f.argument));
        assertEquals(cfgFile.toAbsolutePath().toString(),
                smoker.core.io.ArgCode.decode(f.argument.substring("configEncoded=".length())));
        assertTrue(cfg.containsKey("ack"));
        assertTrue(cfg.containsKey("agentId"));
        assertEquals(64, cfg.get("agentId").length());
        assertTrue(Files.exists(cfgFile));
    }

    @Test
    public void aPlainFolderKeepsTheArgument() throws Exception {
        org.junit.Assume.assumeTrue(smoker.core.io.ArgCode.plain(tmp.getRoot().getAbsolutePath()));
        Path dir = tmp.getRoot().toPath().resolve("plain dir");
        Files.createDirectories(dir);
        Path ack = dir.resolve("ack.json");
        Path cfgFile = dir.resolve("agent.cfg");
        Fake f = new Fake(ack, (a, arg) -> write(a, "{\"ok\":true,\"state\":\"idle\"}"));
        Map<String, String> cfg = new LinkedHashMap<String, String>();
        cfg.put("mode", "idle");
        AgentCall.call(f, Long.MAX_VALUE - 5, jar(), cfgFile, cfg, ack, 2000);
        assertEquals("config=" + cfgFile.toAbsolutePath(), f.argument);
    }

    @Test
    public void agentIdIs64HexAndChangesWithTheBytes() throws Exception {
        Path j = tmp.newFile("a.jar").toPath();
        write(j, "one");
        String a = AgentCall.agentId(j);
        assertTrue(a, a.matches("[0-9a-f]{64}"));
        write(j, "two");
        assertFalse(a.equals(AgentCall.agentId(j)));
    }

    @Test
    public void aCallThatIsTooLongIsRefusedBeforeTheLoad() throws Exception {
        Path ack = tmp.getRoot().toPath().resolve("ack.json");
        Fake f = new Fake(ack, (a, arg) -> write(a, "{\"ok\":true}"));
        StringBuilder dir = new StringBuilder();
        for (int i = 0; i < 200; i++) dir.append('x');
        Path cfg = tmp.getRoot().toPath();
        for (int i = 0; i < 5; i++) cfg = cfg.resolve(dir.toString());
        cfg = cfg.resolve("a.cfg");
        CodePage.testCharset = Charset.forName("windows-1252");
        try {
            AgentCall.call(f, Long.MAX_VALUE - 5, jar(), cfg, new LinkedHashMap<String, String>(), ack, 2000);
            fail("Failed expected");
        } catch (AgentCall.Failed e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("the call of the agent has "));
            assertTrue(e.getMessage(), e.getMessage().endsWith(" bytes and the limit is 1000: use a shorter folder path (" + cfg + ")"));
        } finally {
            CodePage.testCharset = null;
        }
        assertNull(f.argument);
    }
}
