package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The session list and the shown command (WP-10, R-52). */
public class SessionListTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path home() {
        return tmp.getRoot().toPath().resolve("home");
    }

    private void text(Path f, String s) throws Exception {
        Files.createDirectories(f.getParent());
        Files.write(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private String read(Path f) throws Exception {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
    }

    @Test
    public void idComesFromTheName() {
        assertEquals("p2-product", SessionList.idOf("p2.product", Collections.<String>emptyList()));
    }

    @Test
    public void idUsesLocaleRoot() {
        assertEquals("init", SessionList.idOf("INIT", Collections.<String>emptyList()));
    }

    @Test
    public void usedIdGetsASuffix() {
        assertEquals("a-2", SessionList.idOf("a", Arrays.asList("a")));
        assertEquals("a-3", SessionList.idOf("a", Arrays.asList("a", "a-2")));
    }

    @Test
    public void newIsAUsedIdBecauseItIsARoute() {
        assertEquals("new-2", SessionList.idOf("New", Collections.<String>emptyList()));
        assertEquals("new-3", SessionList.idOf("new", Arrays.asList("new-2")));
    }

    @Test
    public void emptyNameGivesSession() {
        assertEquals("session", SessionList.idOf("...", Collections.<String>emptyList()));
        assertEquals("session-2", SessionList.idOf("", Arrays.asList("session")));
    }

    @Test
    public void addThenReadAgain() throws Exception {
        Path folder = tmp.getRoot().toPath().resolve("my sessions").resolve("ş");
        SessionList list = new SessionList(home());
        SessionList.Entry e = list.add(folder, "Demo App");
        assertEquals("demo-app", e.id);
        SessionList again = new SessionList(home());
        assertNull(again.message());
        assertEquals(1, again.entries().size());
        assertEquals("demo-app", again.find("demo-app").id);
        assertEquals(folder.toAbsolutePath().normalize().toString(), again.find("demo-app").path);
    }

    @Test
    public void samePathIsNotAddedTwice() throws Exception {
        SessionList list = new SessionList(home());
        Path folder = tmp.getRoot().toPath().resolve("x");
        SessionList.Entry first = list.add(folder, "x");
        assertSame(first, list.add(folder.resolve("..").resolve("x"), "other"));
        assertEquals(1, list.entries().size());
    }

    @Test
    public void entriesIsACopy() throws Exception {
        SessionList list = new SessionList(home());
        list.add(tmp.getRoot().toPath().resolve("x"), "x");
        list.entries().clear();
        assertEquals(1, list.entries().size());
    }

    @Test
    public void removeKeepsTheFiles() throws Exception {
        Path folder = tmp.newFolder("keep").toPath();
        text(folder.resolve("session.json"), "{}");
        SessionList list = new SessionList(home());
        SessionList.Entry e = list.add(folder, "keep");
        assertTrue(list.remove(e.id));
        assertTrue(Files.exists(folder.resolve("session.json")));
        assertNull(list.find(e.id));
        assertEquals(0, new SessionList(home()).entries().size());
        assertTrue(!list.remove(e.id));
    }

    @Test
    public void damagedFileIsKept() throws Exception {
        text(home().resolve("sessions.json"), "this is not JSON {");
        SessionList list = new SessionList(home());
        assertTrue(list.entries().isEmpty());
        assertTrue(Files.exists(home().resolve("sessions.json.damaged")));
        assertEquals("this is not JSON {", read(home().resolve("sessions.json.damaged")));
        assertTrue(list.message(), list.message().startsWith("ui: sessions.json was not readable"));
        assertTrue(!Files.exists(home().resolve("sessions.json")));
    }

    @Test
    public void wrongFormIsDamagedToo() throws Exception {
        String[] wrong = {
            "[]", "{\"version\":2,\"sessions\":[]}", "{\"version\":1,\"sessions\":{}}",
            "{\"version\":1,\"sessions\":[{\"id\":\"a\"}]}",
            "{\"version\":1,\"sessions\":[{\"path\":\"p\"}]}",
            "{\"version\":1,\"sessions\":[{\"id\":\"a\",\"path\":\"p\"},{\"id\":\"a\",\"path\":\"q\"}]}",
        };
        for (String w : wrong) {
            Path h = tmp.newFolder().toPath();
            text(h.resolve("sessions.json"), w);
            SessionList list = new SessionList(h);
            assertTrue(w, list.entries().isEmpty());
            assertNotNull(w, list.message());
            assertEquals(w, read(h.resolve("sessions.json.damaged")));
        }
    }

    @Test
    public void keptDamagedFileIsNeverOverwritten() throws Exception {
        text(home().resolve("sessions.json.damaged"), "old");
        text(home().resolve("sessions.json.damaged-2"), "older");
        text(home().resolve("sessions.json"), "bad");
        new SessionList(home());
        assertEquals("old", read(home().resolve("sessions.json.damaged")));
        assertEquals("older", read(home().resolve("sessions.json.damaged-2")));
        assertEquals("bad", read(home().resolve("sessions.json.damaged-3")));
    }

    @Test
    public void unmovableDamagedFileBlocksWrites() throws Exception {
        Path f = home().resolve("sessions.json");
        text(f, "bad");
        // A non-empty folder as the target of the move is not enough on every system, so make the target
        // a name that cannot be created: the move fails when the folder of the file is read-only.
        Path dir = home();
        if (!dir.toFile().setWritable(false)) return;
        try {
            if (dir.toFile().canWrite()) return; // running as a user that ignores the flag
            SessionList list = new SessionList(dir);
            assertTrue(list.entries().isEmpty());
            assertTrue(list.message(), list.message().contains("could not be moved away"));
            dir.toFile().setWritable(true);
            try {
                list.add(tmp.getRoot().toPath().resolve("x"), "x");
                fail("add must not overwrite the unreadable file");
            } catch (IOException expected) {
                assertEquals("bad", read(f));
            }
            assertTrue(list.entries().isEmpty());
        } finally {
            dir.toFile().setWritable(true);
        }
    }

    @Test
    public void failedWriteLeavesTheListUnchanged() throws Exception {
        Path h = home();
        SessionList list = new SessionList(h);
        list.add(tmp.getRoot().toPath().resolve("a"), "a");
        // a folder named like the temporary file makes the next write fail
        Files.createDirectories(h.resolve("sessions.json.tmp").resolve("sub"));
        try {
            list.add(tmp.getRoot().toPath().resolve("b"), "b");
            fail("expected IOException");
        } catch (IOException expected) {
            // expected
        }
        assertEquals(1, list.entries().size());
        try {
            list.remove("a");
            fail("expected IOException");
        } catch (IOException expected) {
            // expected
        }
        assertEquals(1, list.entries().size());
    }

    @Test
    public void homeThatIsAFileGivesAnIOExceptionOnAdd() throws Exception {
        Path h = tmp.newFile("homefile").toPath();
        SessionList list = new SessionList(h);
        assertTrue(list.entries().isEmpty());
        try {
            list.add(tmp.getRoot().toPath().resolve("x"), "x");
            fail("expected IOException");
        } catch (IOException expected) {
            // expected
        }
        assertTrue(list.entries().isEmpty());
    }

    @Test
    public void runCommandQuotesEachPath() {
        Path cli = Paths.get("jars", "smoker cli.jar");
        Path agent = Paths.get("jars", "smoker-agent.jar");
        Path folder = Paths.get("work", "p2", "smoke");
        String cmd = SessionList.runCommand(cli, agent, folder);
        assertEquals("java -jar \"" + cli.toAbsolutePath() + "\" run --session \"" + folder.toAbsolutePath()
                + "\" --agent \"" + agent.toAbsolutePath() + "\"", cmd);
    }

    @Test
    public void runCommandNormalizesPaths() {
        Path folder = Paths.get("work", "..", "smoke");
        String cmd = SessionList.runCommand(Paths.get("c.jar"), Paths.get("a.jar"), folder);
        assertTrue(cmd, !cmd.contains(".."));
    }

    @Test
    public void runCommandWithoutAgentHasThePlaceholder() {
        String cmd = SessionList.runCommand(Paths.get("c.jar"), null, Paths.get("f"));
        assertTrue(cmd, cmd.endsWith(" --agent \"<path of smoker-agent.jar>\""));
    }
}
