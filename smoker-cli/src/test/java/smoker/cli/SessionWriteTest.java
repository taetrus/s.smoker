package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/** The run rule of a write (WP-12). */
public class SessionWriteTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void noRunRefusesWithTheAreaInTheText() throws Exception {
        Path root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        Path folder = root.resolve("s1");
        Files.createDirectories(folder.resolve("scenarios"));
        SessionFile.write(folder, "S1", null, 20, null);
        UiRuns runs = new UiRuns(new SessionList(root.resolve("home")), null, UiRunsTest.REFUSE, root.resolve("home"));
        SessionFile s = SessionFile.read(folder);
        SessionWrite.noRun(s, runs, "approve");
        Path run = Files.createDirectories(folder.resolve("runs").resolve("20240101-000000"));
        java.io.Closeable lock = SessionRuns.lock(run, 0);
        try {
            SessionWrite.noRun(s, runs, "approve");
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("approve: a run of this session is in progress", e.getMessage());
        } finally {
            lock.close();
        }
        SessionWrite.noRun(s, runs, "names");
    }

    @Test
    public void noRecordingRefusesWithTheArea() throws Exception {
        Path root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        Path folder = root.resolve("s1");
        Files.createDirectories(folder.resolve("scenarios"));
        SessionFile.write(folder, "S1", null, 20, null);
        UiRuns runs = new UiRuns(new SessionList(root.resolve("home")), null, UiRunsTest.REFUSE, root.resolve("home"));
        SessionFile s = SessionFile.read(folder);
        SessionWrite.noRecording(s, runs, "approve");
        Path record = Files.createDirectories(folder.resolve(RecordSession.FOLDER));
        java.io.Closeable lock = SessionRuns.lock(record, RecordSession.LOCK, 0);
        try {
            for (String area : new String[] {"approve", "scenario", "names", "undo"}) {
                try {
                    SessionWrite.noRecording(s, runs, area);
                    fail("Refused expected");
                } catch (SessionWrite.Refused e) {
                    assertEquals(area + ": a recording of this session is in progress", e.getMessage());
                }
            }
        } finally {
            lock.close();
        }
        SessionWrite.noRecording(s, runs, "names");
    }
}
