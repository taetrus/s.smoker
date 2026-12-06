package smoker.cli;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.LintEntry;
import smoker.core.model.LintFile;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** WP-12, R-61: the baseline request of the server. */
public class SessionBaselineTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path root;
    private Path folder;
    private SessionFile session;
    private SessionUndo undo;
    private UiRuns runs;

    @Before
    public void setUp() throws Exception {
        root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        folder = root.resolve("s1");
        Files.createDirectories(folder.resolve("scenarios"));
        SessionFile.write(folder, "S1", null, 20, null);
        Files.write(folder.resolve("suite.json"), ("{\"app\":\"java -jar app.jar\",\"workDir\":\""
                + folder.toString().replace("\\", "\\\\") + "\",\"scenarios\":[\"scenarios\"]}").getBytes("UTF-8"));
        session = SessionFile.read(folder);
        undo = new SessionUndo(root.resolve("home"));
        runs = new UiRuns(new SessionList(root.resolve("home")), null, UiRunsTest.REFUSE, root.resolve("home"));
    }

    private static LintEntry lint(String field, String proposed) {
        LintEntry e = new LintEntry();
        e.window = "w";
        e.runtimeClass = "app.Main";
        e.declaringClass = "app.Main";
        e.field = field;
        e.type = "JButton";
        e.proposedName = proposed;
        e.source = "field";
        return e;
    }

    private Path lintFile(LintEntry... entries) throws Exception {
        Path scenario = folder.resolve("scenarios").resolve("a.json");
        Files.write(scenario, "{}".getBytes(StandardCharsets.UTF_8));
        LintFile f = new LintFile();
        f.lint.addAll(Arrays.asList(entries));
        Path file = ScenarioFiles.lintPath(scenario);
        Json.write(file, f);
        return file;
    }

    private void write() throws IOException {
        SessionBaseline.write(session, "s1", undo, runs);
    }

    @Test
    public void theFileEqualsTheFileOfTheCommandLine() throws Exception {
        lintFile(lint("okButton", "main.ok"), lint("saveButton", "main.save"));
        write();
        Path other = root.resolve("other").resolve("b.json");
        assertEquals(0, Main.lint(Main.parse(new String[] {"lint", "--session", folder.toString(), "--write-baseline", other.toString()})));
        assertArrayEquals(Files.readAllBytes(other), Files.readAllBytes(session.lintBaseline));
    }

    @Test
    public void aFirstBaselineCanBeTakenBackAndTheFileGoes() throws Exception {
        lintFile(lint("okButton", "main.ok"));
        write();
        assertTrue(Files.isRegularFile(session.lintBaseline));
        SessionUndo.Info i = undo.info("s1", SessionUndo.BASELINE, SessionUndo.baselineFiles(session));
        assertEquals("baseline", i.what);
        assertEquals("wrote the baseline", i.text);
        assertTrue(i.can);
        undo.undo("s1", SessionUndo.BASELINE, SessionUndo.baselineFiles(session));
        assertFalse(Files.exists(session.lintBaseline));
        assertNull(undo.info("s1", SessionUndo.BASELINE, SessionUndo.baselineFiles(session)));
    }

    @Test
    public void aSecondWriteCanBeTakenBackToTheFirst() throws Exception {
        lintFile(lint("okButton", "main.ok"));
        write();
        byte[] first = Files.readAllBytes(session.lintBaseline);
        lintFile(lint("okButton", "main.ok"), lint("saveButton", "main.save"));
        write();
        assertFalse(Arrays.equals(first, Files.readAllBytes(session.lintBaseline)));
        undo.undo("s1", SessionUndo.BASELINE, SessionUndo.baselineFiles(session));
        assertArrayEquals(first, Files.readAllBytes(session.lintBaseline));
    }

    @Test
    public void noLintDataGives409AndNoFile() throws Exception {
        try {
            write();
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("names: no lint data. Record a scenario or run the session.", e.getMessage());
        }
        assertFalse(Files.exists(session.lintBaseline));
        assertNull(undo.info("s1", SessionUndo.BASELINE, SessionUndo.baselineFiles(session)));
    }

    @Test
    public void aRunInProgressGives409() throws Exception {
        lintFile(lint("okButton", "main.ok"));
        Path run = Files.createDirectories(folder.resolve("runs").resolve("20240101-000000"));
        Closeable lock = SessionRuns.lock(run, 0);
        try {
            write();
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("names: a run of this session is in progress", e.getMessage());
        } finally {
            lock.close();
        }
        assertFalse(Files.exists(session.lintBaseline));
    }

    @Test
    public void aReadErrorWritesNothing() throws Exception {
        lintFile(lint("okButton", "main.ok"));
        write();
        byte[] before = Files.readAllBytes(session.lintBaseline);
        Files.write(ScenarioFiles.lintPath(folder.resolve("scenarios").resolve("a.json")), "not json".getBytes(StandardCharsets.UTF_8));
        try {
            write();
            fail("IOException expected");
        } catch (SessionWrite.Refused e) {
            fail("a read error is no refusal: " + e.getMessage());
        } catch (IOException e) {
            assertNotNull(e.getMessage());
        }
        assertArrayEquals(before, Files.readAllBytes(session.lintBaseline));
    }

    @Test
    public void aBaselineDuringARecordingGives409() throws Exception {
        lintFile(lint("okButton", "main.ok"));
        Path record = Files.createDirectories(folder.resolve(RecordSession.FOLDER));
        Closeable lock = SessionRuns.lock(record, RecordSession.LOCK, 0);
        try {
            write();
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("names: a recording of this session is in progress", e.getMessage());
        } finally {
            lock.close();
        }
        assertFalse(Files.exists(session.lintBaseline));
    }
}
