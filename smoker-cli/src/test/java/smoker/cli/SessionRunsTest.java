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

    /** Makes a junction with {@code mklink /J}; the test is skipped on another system (Windows only). */
    static Path junction(Path link, Path target) throws Exception {
        Assume.assumeTrue(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows"));
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                .redirectErrorStream(true).start();
        p.getInputStream().close();
        assertEquals("mklink /J", 0, p.waitFor()); // on Windows a failed mklink is a failure, not a skip (F-60 review)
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

    // ---- WP-11: run lock (R-54) ------------------------------------------------------------------

    private Path runFolder() throws Exception {
        return tmp.newFolder("runs", "20260101-000001").toPath();
    }

    @Test
    public void aHeldLockMeansRunning() throws Exception {
        Path run = runFolder();
        assertFalse(SessionRuns.isRunning(run));
        java.io.Closeable lock = SessionRuns.lock(run, 0);
        try {
            assertTrue(SessionRuns.isRunning(run));
            assertTrue(Files.exists(run.resolve(SessionRuns.LOCK)));
        } finally {
            lock.close();
        }
        assertFalse(SessionRuns.isRunning(run));
        assertTrue("the file stays", Files.exists(run.resolve(SessionRuns.LOCK)));
        lock.close();
    }

    @Test
    public void aFolderWithoutTheLockFileIsNotRunningAndGetsNoFile() throws Exception {
        Path run = runFolder();
        assertFalse(SessionRuns.isRunning(run));
        assertFalse(Files.exists(run.resolve(SessionRuns.LOCK)));
        assertFalse(SessionRuns.isRunning(run.resolve("missing")));
    }

    @Test
    public void aSecondLockThrowsInUseAfterTheWait() throws Exception {
        Path run = runFolder();
        java.io.Closeable lock = SessionRuns.lock(run, 0);
        try {
            long t = System.currentTimeMillis();
            try {
                SessionRuns.lock(run, 200);
                org.junit.Assert.fail("InUse expected");
            } catch (SessionRuns.InUse e) {
                assertTrue(System.currentTimeMillis() - t >= 150);
            }
        } finally {
            lock.close();
        }
        SessionRuns.lock(run, 0).close();
    }

    /** WP-13: the lock of another file name in the same folder is a lock of its own (record.lock). */
    @Test
    public void lockWithAFileNameAndIsLocked() throws Exception {
        Path folder = runFolder();
        assertFalse(SessionRuns.isLocked(folder, "record.lock"));
        assertFalse("the test makes no file", Files.exists(folder.resolve("record.lock")));
        java.io.Closeable lock = SessionRuns.lock(folder, "record.lock", 0);
        try {
            assertTrue(SessionRuns.isLocked(folder, "record.lock"));
            assertTrue(Files.exists(folder.resolve("record.lock")));
            assertFalse("the run lock is another lock", SessionRuns.isRunning(folder));
            assertFalse(SessionRuns.isLocked(folder, SessionRuns.LOCK));
            try {
                SessionRuns.lock(folder, "record.lock", 100);
                org.junit.Assert.fail("InUse expected");
            } catch (SessionRuns.InUse e) {
                // expected
            }
            SessionRuns.lock(folder, 0).close();
            assertEquals("running=false", answerOfAChild(folder));
        } finally {
            lock.close();
        }
        assertFalse(SessionRuns.isLocked(folder, "record.lock"));
        SessionRuns.lock(folder, "record.lock", 0).close();
    }

    /** A child process that runs {@link LockChild}; the caller ends it in a {@code finally}. */
    private static Process child(String... args) throws Exception {
        java.util.List<String> cmd = new java.util.ArrayList<String>();
        cmd.add(System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(LockChild.class.getName());
        cmd.addAll(Arrays.asList(args));
        return new ProcessBuilder(cmd).redirectErrorStream(true).start();
    }

    private static String firstLine(Process p) throws Exception {
        return new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), "UTF-8")).readLine();
    }

    private static boolean ends(Process p, long ms) throws Exception {
        return p.waitFor(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    static String answerOfAChild(Path run) throws Exception {
        Process c = child("check", run.toString());
        try {
            assertTrue("the check child ends", ends(c, 30000));
            return firstLine(c);
        } finally {
            c.destroyForcibly();
        }
    }

    @Test
    public void aRunOfAnotherProcessIsRunning() throws Exception {
        Path run = runFolder();
        Process c = child("hold", run.toString());
        try {
            java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor();
            String line;
            try {
                final Process cc = c;
                line = ex.submit(new java.util.concurrent.Callable<String>() {
                    public String call() throws Exception {
                        return firstLine(cc);
                    }
                }).get(30, java.util.concurrent.TimeUnit.SECONDS);
            } finally {
                ex.shutdownNow();
            }
            assertEquals("locked", line);
            assertTrue(SessionRuns.isRunning(run));
            try {
                SessionRuns.lock(run, 100);
                org.junit.Assert.fail("InUse expected");
            } catch (SessionRuns.InUse e) {
                // expected
            }
            c.getOutputStream().write('\n');
            c.getOutputStream().flush();
            assertTrue("the child ends", ends(c, 30000));
        } finally {
            c.destroyForcibly();
        }
        assertFalse(SessionRuns.isRunning(run));
    }

    /** A check in the same JVM must not release the lock: on macOS and Linux, a close of any channel of the file releases it. */
    @Test
    public void aCheckInTheSameJvmKeepsTheLockForOtherProcesses() throws Exception {
        Path run = runFolder();
        java.io.Closeable lock = SessionRuns.lock(run, 0);
        try {
            assertEquals("running=true", answerOfAChild(run));
            assertTrue(SessionRuns.isRunning(run));
            try {
                SessionRuns.lock(run, 100);
                org.junit.Assert.fail("InUse expected");
            } catch (SessionRuns.InUse e) {
                // expected
            }
            assertEquals("another process still sees the run", "running=true", answerOfAChild(run));
        } finally {
            lock.close();
        }
        assertEquals("running=false", answerOfAChild(run));
    }

    @Test
    public void pruneKeepsARunInProgress() throws Exception {
        Path runs = runs();
        folders(runs, R1, R2, R4);
        java.io.Closeable lock = SessionRuns.lock(runs.resolve(R1), 0);
        try {
            assertEquals(java.util.Collections.<String>emptyList(), SessionRuns.prune(runs, 1, R4));
            assertEquals(Arrays.asList(R1, R4), names(SessionRuns.list(runs)));
        } finally {
            lock.close();
        }
    }

    @Test
    public void newestWithResultSkipsAFolderWithoutAResult() throws Exception {
        Path runs = runs();
        assertEquals(null, SessionRuns.newestWithResult(runs));
        folders(runs, R1, R2, R4);
        assertEquals(null, SessionRuns.newestWithResult(runs));
        Files.write(runs.resolve(R2).resolve("job-result.json"), new byte[0]);
        Files.write(runs.resolve(R4).resolve(SessionRuns.LOCK), new byte[0]);
        assertEquals(runs.resolve(R2), SessionRuns.newestWithResult(runs));
        assertEquals(null, SessionRuns.newestWithResult(runs.resolve("missing")));
    }

    @Test
    public void copyRunCopiesFilesAndFoldersWithoutTheTwoControlFiles() throws Exception {
        Path run = tmp.newFolder("run-copy").toPath();
        for (String f : new String[] {"job-result.json", "junit.xml", "report.html", "a/run-result.json", "a/screenshots/s001.png", "run.lock", "stop-request"}) {
            Path p = run.resolve(f);
            Files.createDirectories(p.getParent());
            Files.write(p, f.getBytes("UTF-8"));
        }
        Path target = tmp.getRoot().toPath().resolve("copy-target").resolve("x");
        SessionRuns.copyRun(run, target);
        for (String f : new String[] {"job-result.json", "junit.xml", "report.html", "a/run-result.json", "a/screenshots/s001.png"}) {
            assertEquals(f, new String(Files.readAllBytes(target.resolve(f)), "UTF-8"));
        }
        assertFalse(Files.exists(target.resolve("run.lock")));
        assertFalse(Files.exists(target.resolve("stop-request")));
    }

    @Test
    public void copyRunDoesNotFollowALink() throws Exception {
        Assume.assumeTrue(Files.getFileStore(tmp.getRoot().toPath()).supportsFileAttributeView("posix"));
        Path run = tmp.newFolder("run-link").toPath();
        Path outside = tmp.newFolder("outside").toPath();
        Files.write(outside.resolve("secret.txt"), new byte[] {1});
        Files.write(run.resolve("job-result.json"), new byte[] {2});
        Files.createSymbolicLink(run.resolve("dirlink"), outside);
        Files.createSymbolicLink(run.resolve("filelink"), outside.resolve("secret.txt"));
        Path target = tmp.getRoot().toPath().resolve("link-target");
        SessionRuns.copyRun(run, target);
        assertTrue(Files.exists(target.resolve("job-result.json")));
        assertFalse(Files.exists(target.resolve("dirlink").resolve("secret.txt")));
        assertTrue(Files.isSymbolicLink(target.resolve("dirlink")) || !Files.exists(target.resolve("dirlink")));
        assertTrue(Files.isSymbolicLink(target.resolve("filelink")) || !Files.exists(target.resolve("filelink")));
    }

    /** WP-14 final review I-5: a junction inside the run folder is not followed and not copied (Windows only). */
    @Test
    public void copyRunSkipsAJunction() throws Exception {
        Path run = tmp.newFolder("run-junction").toPath();
        Path outside = tmp.newFolder("junction-outside").toPath();
        Files.write(outside.resolve("secret.txt"), new byte[] {1});
        Files.write(run.resolve("job-result.json"), new byte[] {2});
        junction(run.resolve("j"), outside);
        Path target = tmp.getRoot().toPath().resolve("junction-target");
        SessionRuns.copyRun(run, target);
        assertTrue(Files.exists(target.resolve("job-result.json")));
        assertFalse(Files.exists(target.resolve("j"), java.nio.file.LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.exists(outside.resolve("secret.txt")));
    }
}
