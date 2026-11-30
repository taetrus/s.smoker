package smoker.cli;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Run ids and the deletion of old run folders (WP-10, R-51). */
public class SessionRunsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String R1 = "20260101-000001";
    private static final String R2 = "20260101-000002";
    private static final String R3 = "20260101-000003-2";
    private static final String R4 = "20260101-000004";
    private static final String R9 = "20260101-000009";

    private Path runs() throws Exception {
        return tmp.newFolder("runs").toPath();
    }

    private static void folders(Path runs, String... names) throws Exception {
        for (String n : names) Files.createDirectories(runs.resolve(n).resolve("sub"));
    }

    private static List<String> names(List<Path> l) {
        java.util.ArrayList<String> r = new java.util.ArrayList<String>();
        for (Path p : l) r.add(p.getFileName().toString());
        return r;
    }

    @Test
    public void runIdIsUtcTime() throws Exception {
        long now = 1795984863000L;
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        assertEquals(f.format(new Date(now)), SessionRuns.newRunId(runs(), now));
    }

    @Test
    public void runIdGetsASuffixWhenTheFolderExists() throws Exception {
        Path runs = runs();
        String id = SessionRuns.newRunId(runs, 0L);
        assertEquals("19700101-000000", id);
        folders(runs, id);
        assertEquals("19700101-000000-2", SessionRuns.newRunId(runs, 0L));
        folders(runs, "19700101-000000-2");
        assertEquals("19700101-000000-3", SessionRuns.newRunId(runs, 0L));
    }

    @Test
    public void listIgnoresFilesAndLinks() throws Exception {
        Path runs = runs();
        folders(runs, "b", "a");
        Files.write(runs.resolve("c.txt"), new byte[0]);
        try {
            Files.createSymbolicLink(runs.resolve("d"), tmp.newFolder("elsewhere").toPath());
        } catch (UnsupportedOperationException | java.io.IOException e) {
            Assume.assumeNoException(e);
        }
        assertEquals(Arrays.asList("a", "b"), names(SessionRuns.list(runs)));
    }

    @Test
    public void listOfAMissingFolderIsEmpty() throws Exception {
        assertTrue(SessionRuns.list(tmp.getRoot().toPath().resolve("none")).isEmpty());
    }

    @Test
    public void pruneKeepsTheNewest() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2, R3, R4);
        assertTrue(SessionRuns.prune(runs, 2, R4).isEmpty());
        assertEquals(Arrays.asList(R3, R4), names(SessionRuns.list(runs)));
    }

    @Test
    public void pruneNeverDeletesTheKeptRun() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2, R3);
        SessionRuns.prune(runs, 1, R1);
        assertEquals(Arrays.asList(R1), names(SessionRuns.list(runs)));
    }

    @Test
    public void pruneWithTwoKeepsTheKeptRunAndTheNewest() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2, R3);
        SessionRuns.prune(runs, 2, R1);
        assertEquals(Arrays.asList(R1, R3), names(SessionRuns.list(runs)));
    }

    @Test
    public void pruneZeroKeepsAll() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2, R3);
        assertTrue(SessionRuns.prune(runs, 0, R3).isEmpty());
        assertEquals(3, SessionRuns.list(runs).size());
    }

    @Test
    public void pruneLeavesAFileInRuns() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2);
        Files.write(runs.resolve("0.txt"), new byte[0]);
        SessionRuns.prune(runs, 1, R2);
        assertTrue(Files.exists(runs.resolve("0.txt")));
        assertEquals(Arrays.asList(R2), names(SessionRuns.list(runs)));
    }

    @Test
    public void pruneDeletesAndCountsOnlyFoldersWithTheNameOfARunId() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2, R4, "notes", "20260101-000000x", "x20260101-000000", "2026-01-01", "backup", "20260101-000000-");
        Files.write(runs.resolve("20260101-000010"), new byte[0]);
        assertTrue(SessionRuns.prune(runs, 1, R4).isEmpty());
        assertEquals(Arrays.asList("2026-01-01", "20260101-000000-", "20260101-000000x", R4, "backup", "notes", "x20260101-000000"),
                names(SessionRuns.list(runs)));
        assertTrue(Files.isRegularFile(runs.resolve("20260101-000010")));
    }

    @Test
    public void foreignFoldersDoNotCountAsKeptRuns() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2, "foreign-1", "foreign-2", "foreign-3");
        // keepRuns 2: two run folders remain although five folders exist
        assertTrue(SessionRuns.prune(runs, 2, R2).isEmpty());
        assertEquals(5, SessionRuns.list(runs).size());
        assertTrue(SessionRuns.prune(runs, 1, R2).isEmpty());
        assertEquals(Arrays.asList(R2, "foreign-1", "foreign-2", "foreign-3"), names(SessionRuns.list(runs)));
    }

    @Test
    public void aRunIdWithASuffixIsARunId() throws Exception {
        Path runs = runs();
        folders(runs, "20260101-000001-2", "20260101-000001-13", "20260101-000002");
        SessionRuns.prune(runs, 1, "20260101-000002");
        assertEquals(Arrays.asList("20260101-000002"), names(SessionRuns.list(runs)));
    }

    @Test
    public void pruneWithAMissingKeptRunIsNoError() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2, R3);
        assertTrue(SessionRuns.prune(runs, 2, R9).isEmpty());
        assertEquals(Arrays.asList(R2, R3), names(SessionRuns.list(runs)));
    }

    @Test
    public void pruneRemovesALinkInsideARunAndKeepsItsTarget() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2);
        Path target = tmp.newFolder("target").toPath();
        Files.write(target.resolve("keep.txt"), new byte[] {1});
        try {
            Files.createSymbolicLink(runs.resolve(R1).resolve("link"), target);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            Assume.assumeNoException(e);
        }
        assertTrue(SessionRuns.prune(runs, 1, R2).isEmpty());
        assertFalse(Files.exists(runs.resolve(R1)));
        assertTrue(Files.exists(target.resolve("keep.txt")));
    }

    private Path junction(Path link, Path target) throws Exception {
        Assume.assumeTrue(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows"));
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                .redirectErrorStream(true).start();
        p.getInputStream().close();
        Assume.assumeTrue(p.waitFor() == 0);
        return link;
    }

    @Test
    public void aJunctionInRunsIsNotListedAndStays() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2);
        Path target = tmp.newFolder("jtarget").toPath();
        Files.write(target.resolve("keep.txt"), new byte[] {1});
        junction(runs.resolve("0"), target);
        assertEquals(Arrays.asList(R1, R2), names(SessionRuns.list(runs)));
        assertTrue(SessionRuns.prune(runs, 1, R2).isEmpty());
        assertTrue(Files.exists(runs.resolve("0").resolve("keep.txt")));
        assertTrue(Files.exists(target.resolve("keep.txt")));
    }

    @Test
    public void pruneRemovesAJunctionInsideARunAndKeepsItsTarget() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2);
        Path target = tmp.newFolder("jtarget2").toPath();
        Files.write(target.resolve("keep.txt"), new byte[] {1});
        junction(runs.resolve(R1).resolve("junction"), target);
        assertTrue(SessionRuns.prune(runs, 1, R2).isEmpty());
        assertFalse(Files.exists(runs.resolve(R1)));
        assertTrue(Files.exists(target.resolve("keep.txt")));
    }

    @Test
    public void runsThatIsALinkIsNotListedAndNothingIsDeleted() throws Exception {
        Path real = tmp.newFolder("real").toPath();
        folders(real, R1, R2, R3);
        Path runs = tmp.getRoot().toPath().resolve("linked-runs");
        try {
            Files.createSymbolicLink(runs, real);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            Assume.assumeNoException(e);
        }
        assertTrue(SessionRuns.list(runs).isEmpty());
        assertTrue(SessionRuns.prune(runs, 1, R3).isEmpty());
        assertEquals(Arrays.asList(R1, R2, R3), names(SessionRuns.list(real)));
    }

    @Test
    public void runsThatIsAJunctionIsNotListedAndNothingIsDeleted() throws Exception {
        Path real = tmp.newFolder("jreal").toPath();
        folders(real, R1, R2, R3);
        Path runs = junction(tmp.getRoot().toPath().resolve("junction-runs"), real);
        assertTrue(SessionRuns.list(runs).isEmpty());
        assertTrue(SessionRuns.prune(runs, 1, R3).isEmpty());
        assertEquals(Arrays.asList(R1, R2, R3), names(SessionRuns.list(real)));
    }
}
